package page.kelp.mobile

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.session.MediaSession
import page.kelp.core.diagnostics.installKelpCrashReporter
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.player.ExoPlayerSurfaceBackend

/**
 * Dedicated Android Phone & Tablet Entry Activity.
 * Provides OLED edge-to-edge chrome, dynamic player orientation, Picture-in-Picture with media controls,
 * Media3 MediaSession integration, deep-link `kelp://pair` handling, and Foreground offline download sync.
 */
class MobileActivity : ComponentActivity() {

    private var mediaSession: MediaSession? = null
    private var pipReceiverRegistered: Boolean = false

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val controller = MobileAppHolder.getControllerOrNull() ?: return
            val backend = controller.playerBackend
            when (intent?.action) {
                ACTION_PIP_TOGGLE_PLAY -> {
                    val liveSession = controller.activeLiveSession.value
                    if (liveSession != null && !backend.state.value.isPlaying && !backend.state.value.canSeek) {
                        controller.switchLiveSessionToLiveEdge()
                    } else {
                        backend.togglePlayPause()
                    }
                }
                ACTION_PIP_BACK_10 -> {
                    if (controller.activeLiveSession.value != null && !backend.state.value.canSeek) {
                        controller.zapLiveChannel(-1)
                    } else {
                        backend.seekTo((backend.state.value.positionMs - 10_000L).coerceAtLeast(0L))
                    }
                }
                ACTION_PIP_FWD_10 -> {
                    if (controller.activeLiveSession.value != null && !backend.state.value.canSeek) {
                        controller.zapLiveChannel(+1)
                    } else {
                        backend.seekTo(backend.state.value.positionMs + 10_000L)
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val controller = MobileAppHolder.getOrCreateController(this)
        installKelpCrashReporter()

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        handleDeepLinkIntent(intent)
        registerPipReceiver()

        setContent {
            val activeStream by controller.activeStream.collectAsState()
            val activeLiveSession by controller.activeLiveSession.collectAsState()
            val playerState by controller.playerBackend.state.collectAsState()
            val appSettings by controller.appSettings.collectAsState()
            val downloads by controller.offlineDownloads.collectAsState()

            val hasActiveDownloads = downloads.any { it.isActive }
            LaunchedEffect(hasActiveDownloads) {
                KelpDownloadForegroundService.syncServiceState(this@MobileActivity, hasActiveDownloads)
            }

            LaunchedEffect(appSettings.autoFrameRateEnabled) {
                (controller.playerBackend as? ExoPlayerSurfaceBackend)?.autoFrameRateEnabled =
                    appSettings.autoFrameRateEnabled
            }

            // Manage MediaSession, keep-screen-on, immersive system bars, and auto-landscape during playback
            LaunchedEffect(activeStream != null, appSettings.mobilePlayerAutoLandscape) {
                val isPlayingScreen = activeStream != null
                val insetsController = WindowInsetsControllerCompat(window, window.decorView)
                if (isPlayingScreen) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    insetsController.hide(WindowInsetsCompat.Type.systemBars())
                    insetsController.systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    if (appSettings.mobilePlayerAutoLandscape) {
                        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    }
                    attachMediaSession(controller.playerBackend as? ExoPlayerSurfaceBackend)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    window.attributes = window.attributes.apply {
                        screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    }
                    insetsController.show(WindowInsetsCompat.Type.systemBars())
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    releaseMediaSession()
                }
            }

            LaunchedEffect(activeStream != null, activeLiveSession != null, playerState.isPlaying, playerState.canSeek, appSettings.mobilePipEnabled, appSettings.language) {
                KelpI18n.setLanguageCode(appSettings.language)
                if (activeStream != null && appSettings.mobilePipEnabled) {
                    updatePipParams(
                        isPlaying = playerState.isPlaying,
                        isNonSeekableLive = activeLiveSession != null && !playerState.canSeek
                    )
                } else {
                    disablePipAutoEnter()
                }
            }

            KelpMobileRootApp(
                controller = controller,
                onRequestEnterPip = { enterPipIfPossible() },
                onToggleOrientation = { togglePlayerOrientation() },
                onSetWindowBrightness = { brightness ->
                    val lp = window.attributes
                    lp.screenBrightness = brightness.coerceIn(0.02f, 1.0f)
                    window.attributes = lp
                }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLinkIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        MobileAppHolder.getControllerOrNull()?.syncCoordinator?.scheduleAutoSync(delayMs = 1_000L)
    }

    override fun onStop() {
        super.onStop()
        val controller = MobileAppHolder.getControllerOrNull()
        if (controller != null && controller.activeStream.value != null) {
            controller.saveCurrentPlaybackProgress(periodic = false)
            if (!isInPictureInPictureMode && controller.playerBackend.state.value.isPlaying) {
                controller.playerBackend.pause()
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val controller = MobileAppHolder.getControllerOrNull() ?: return
        if (controller.activeStream.value != null && controller.appSettings.value.mobilePipEnabled) {
            enterPipIfPossible()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        MobileAppHolder.setInPipMode(isInPictureInPictureMode)
    }

    override fun onDestroy() {
        releaseMediaSession()
        if (pipReceiverRegistered) {
            runCatching { unregisterReceiver(pipActionReceiver) }
            pipReceiverRegistered = false
        }
        super.onDestroy()
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        val uriStr = intent?.dataString ?: return
        if (uriStr.startsWith("kelp://pair", ignoreCase = true)) {
            MobileAppHolder.getOrCreateController(this)
                .syncCoordinator
                .pairFromQrOrCode(uriStr)
        }
    }

    private fun registerPipReceiver() {
        if (pipReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(ACTION_PIP_BACK_10)
            addAction(ACTION_PIP_TOGGLE_PLAY)
            addAction(ACTION_PIP_FWD_10)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(pipActionReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(pipActionReceiver, filter)
        }
        pipReceiverRegistered = true
    }

    private fun togglePlayerOrientation() {
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    private fun enterPipIfPossible() {
        val controller = MobileAppHolder.getControllerOrNull() ?: return
        if (controller.activeStream.value == null) return
        val st = controller.playerBackend.state.value
        val params = buildPipParams(
            isPlaying = st.isPlaying,
            isNonSeekableLive = controller.activeLiveSession.value != null && !st.canSeek
        )
        runCatching {
            enterPictureInPictureMode(params)
        }
    }

    private fun updatePipParams(isPlaying: Boolean, isNonSeekableLive: Boolean = false) {
        runCatching {
            setPictureInPictureParams(buildPipParams(isPlaying, isNonSeekableLive))
        }
    }

    private fun disablePipAutoEnter() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                setPictureInPictureParams(
                    PictureInPictureParams.Builder()
                        .setAutoEnterEnabled(false)
                        .build()
                )
            }
        }
    }

    private fun buildPipParams(isPlaying: Boolean, isNonSeekableLive: Boolean = false): PictureInPictureParams {
        val s = KelpI18n.current
        val backAction = RemoteAction(
            Icon.createWithResource(
                this,
                if (isNonSeekableLive) android.R.drawable.ic_media_previous else android.R.drawable.ic_media_rew
            ),
            if (isNonSeekableLive) s.pipPrevChannel else s.pipBack10,
            if (isNonSeekableLive) s.pipPrevChannel else s.pipBack10Desc,
            PendingIntent.getBroadcast(
                this,
                201,
                Intent(ACTION_PIP_BACK_10).setPackage(packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
        val playPauseAction = RemoteAction(
            Icon.createWithResource(
                this,
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            ),
            if (isPlaying) s.pipPause else s.pipPlay,
            if (isPlaying) s.pipPauseDesc else s.pipPlayDesc,
            PendingIntent.getBroadcast(
                this,
                202,
                Intent(ACTION_PIP_TOGGLE_PLAY).setPackage(packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
        val fwdAction = RemoteAction(
            Icon.createWithResource(
                this,
                if (isNonSeekableLive) android.R.drawable.ic_media_next else android.R.drawable.ic_media_ff
            ),
            if (isNonSeekableLive) s.pipNextChannel else s.pipForward10,
            if (isNonSeekableLive) s.pipNextChannel else s.pipForward10Desc,
            PendingIntent.getBroadcast(
                this,
                203,
                Intent(ACTION_PIP_FWD_10).setPackage(packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )

        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setActions(listOf(backAction, playPauseAction, fwdAction))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(true)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun attachMediaSession(exoBackend: ExoPlayerSurfaceBackend?) {
        val player = exoBackend?.ensurePlayerInitialized() ?: return
        if (mediaSession != null) return
        runCatching {
            mediaSession = MediaSession.Builder(this, player)
                .setId("kelp_mobile_media_session")
                .build()
        }
    }

    private fun releaseMediaSession() {
        runCatching { mediaSession?.release() }
        mediaSession = null
    }

    companion object {
        private const val ACTION_PIP_BACK_10 = "page.kelp.mobile.PIP_BACK_10"
        private const val ACTION_PIP_TOGGLE_PLAY = "page.kelp.mobile.PIP_TOGGLE_PLAY"
        private const val ACTION_PIP_FWD_10 = "page.kelp.mobile.PIP_FWD_10"
    }
}
