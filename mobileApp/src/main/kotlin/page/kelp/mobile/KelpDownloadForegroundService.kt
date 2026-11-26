package page.kelp.mobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.model.OfflineDownloadItem
import page.kelp.core.model.OfflineDownloadLiveProgress
import page.kelp.core.model.formatOfflineBytes
import kotlin.math.roundToInt

/**
 * Android Foreground Service keeping [page.kelp.core.offline.OfflineDownloadManager] alive
 * when the phone screen locks or the user switches apps, with live notification progress
 * and Pause/Open actions.
 */
class KelpDownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val controller = MobileAppHolder.getOrCreateController(this)

        if (intent?.action == ACTION_PAUSE_ALL) {
            controller.offlineDownloads.value
                .filter { it.isActive }
                .forEach { controller.offlineManager.pauseDownload(it.id) }
            stopSelfSafely()
            return START_NOT_STICKY
        }

        val s = KelpI18n.current
        val initialNotification = buildNotification(
            title = s.notifPreparingTitle,
            text = s.notifBackgroundText,
            progressPercent = -1
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                initialNotification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, initialNotification)
        }

        observeJob?.cancel()
        observeJob = serviceScope.launch {
            combine(
                controller.offlineDownloads,
                controller.offlineLiveProgress
            ) { downloads, progressMap ->
                downloads to progressMap
            }.collect { (downloads, progressMap) ->
                val active = downloads.filter { it.isActive }
                if (active.isEmpty()) {
                    stopSelfSafely()
                    return@collect
                }
                val primary = active.first()
                val live = progressMap[primary.id]
                val notification = buildActiveNotification(primary, active.size, live)
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIFICATION_ID, notification)
            }
        }

        return START_STICKY
    }

    private fun buildActiveNotification(
        primary: OfflineDownloadItem,
        activeCount: Int,
        live: OfflineDownloadLiveProgress?
    ): Notification {
        val fraction = live?.fraction ?: primary.progressFraction
        val pct = (fraction * 100f).roundToInt().coerceIn(0, 100)
        val title = if (activeCount > 1) {
            KelpI18n.current.notifMoreActive(primary.displayTitle, activeCount - 1)
        } else {
            primary.displayTitle
        }
        val speedPart = live?.speedLabel?.takeIf { it.isNotBlank() }?.let { "  •  $it" }.orEmpty()
        val sizePart = if (live != null && live.totalBytes > 0L) {
            "${formatOfflineBytes(live.downloadedBytes)} / ${formatOfflineBytes(live.totalBytes)}"
        } else {
            "$pct %"
        }
        return buildNotification(
            title = title,
            text = "$sizePart$speedPart",
            progressPercent = pct
        )
    }

    private fun buildNotification(
        title: String,
        text: String,
        progressPercent: Int
    ): Notification {
        val openIntent = Intent(this, MobileActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            this,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseIntent = Intent(this, KelpDownloadForegroundService::class.java).apply {
            action = ACTION_PAUSE_ALL
        }
        val pausePi = PendingIntent.getService(
            this,
            101,
            pauseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openPi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, progressPercent.coerceAtLeast(0), progressPercent < 0)
            .addAction(0, KelpI18n.current.offlinePauseAll, pausePi)
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val s = KelpI18n.current
            val channel = NotificationChannel(
                CHANNEL_ID,
                s.notifChannelName,
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = s.notifChannelDesc
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun stopSelfSafely() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+ enforces a 6-hour quota on dataSync foreground services; pause gracefully instead of crashing.
        MobileAppHolder.getControllerOrNull()?.let { ctrl ->
            ctrl.offlineDownloads.value
                .filter { it.isActive }
                .forEach { ctrl.offlineManager.pauseDownload(it.id) }
        }
        stopSelfSafely()
    }

    override fun onDestroy() {
        observeJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "kelp_offline_downloads"
        private const val NOTIFICATION_ID = 4815
        private const val ACTION_PAUSE_ALL = "page.kelp.mobile.action.PAUSE_ALL_DOWNLOADS"

        fun syncServiceState(context: Context, hasActiveDownloads: Boolean) {
            val appCtx = context.applicationContext
            if (hasActiveDownloads) {
                runCatching {
                    ContextCompat.startForegroundService(
                        appCtx,
                        Intent(appCtx, KelpDownloadForegroundService::class.java)
                    )
                }
            } else {
                runCatching {
                    appCtx.stopService(Intent(appCtx, KelpDownloadForegroundService::class.java))
                }
            }
        }
    }
}
