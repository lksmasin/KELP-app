package page.kelp.mobile

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import page.kelp.core.platform.AndroidAppContextHolder
import page.kelp.core.platform.PlatformRuntimeHints
import page.kelp.core.player.ExoPlayerSurfaceBackend
import page.kelp.core.storage.AndroidSqlDriverContext
import page.kelp.ui.KelpAppController

/**
 * Process-scoped holder keeping [KelpAppController] alive across Activity recreations,
 * PiP transitions, orientation switches, and [KelpDownloadForegroundService].
 */
object MobileAppHolder {
    private val lock = Any()

    @Volatile
    private var controllerInstance: KelpAppController? = null

    @Volatile
    private var connectivityRegistered: Boolean = false

    private val _isInPipMode = MutableStateFlow(false)
    val isInPipMode: StateFlow<Boolean> = _isInPipMode.asStateFlow()

    private val _isOnWifi = MutableStateFlow(true)
    val isOnWifi: StateFlow<Boolean> = _isOnWifi.asStateFlow()

    fun getOrCreateController(context: Context): KelpAppController {
        val appCtx = context.applicationContext
        AndroidSqlDriverContext.appContext = appCtx
        AndroidAppContextHolder.filesDirPath = appCtx.filesDir.absolutePath
        PlatformRuntimeHints.devicePlatformKindOverride = "ANDROID_MOBILE"
        DistributionBootstrap.init()

        val existing = controllerInstance
        if (existing != null) {
            ensureConnectivityMonitor(appCtx)
            return existing
        }

        return synchronized(lock) {
            controllerInstance ?: KelpAppController().also { ctrl ->
                // On mobile phones/tablets keep AFR respecting user setting (default false for LTPO OLED smoothness)
                (ctrl.playerBackend as? ExoPlayerSurfaceBackend)?.apply {
                    autoFrameRateEnabled = ctrl.appSettings.value.autoFrameRateEnabled
                    handleAudioFocus = true
                }
                controllerInstance = ctrl
                ensureConnectivityMonitor(appCtx)
            }
        }
    }

    fun getControllerOrNull(): KelpAppController? = controllerInstance

    fun setInPipMode(inPip: Boolean) {
        _isInPipMode.value = inPip
    }

    private fun ensureConnectivityMonitor(appCtx: Context) {
        if (connectivityRegistered) return
        synchronized(lock) {
            if (connectivityRegistered) return
            connectivityRegistered = true
            runCatching {
                val cm = appCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
                _isOnWifi.value = queryIsUnmeteredOrWifi(cm)
                cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        _isOnWifi.value = queryIsUnmeteredOrWifi(cm)
                    }

                    override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                        val wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                        _isOnWifi.value = wifi
                        handleWifiPolicyChange(wifi)
                    }

                    override fun onLost(network: Network) {
                        val wifi = queryIsUnmeteredOrWifi(cm)
                        _isOnWifi.value = wifi
                        handleWifiPolicyChange(wifi)
                    }
                })
            }
        }
    }

    private fun queryIsUnmeteredOrWifi(cm: ConnectivityManager): Boolean {
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun handleWifiPolicyChange(isWifi: Boolean) {
        val ctrl = controllerInstance ?: return
        if (!isWifi && ctrl.appSettings.value.mobileDownloadWifiOnly) {
            val activeItems = ctrl.offlineDownloads.value.filter { it.isActive }
            if (activeItems.isNotEmpty()) {
                activeItems.forEach { ctrl.offlineManager.pauseDownload(it.id) }
            }
        }
    }
}
