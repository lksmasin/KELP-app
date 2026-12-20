package page.kelp.mobile

import page.kelp.core.platform.PlatformRuntimeHints

internal object DistributionBootstrap {
    fun init() {
        PlatformRuntimeHints.distributionChannelOverride = "play"
        PlatformRuntimeHints.androidInAppUpdaterEnabled = false
        PlatformRuntimeHints.androidUpdateHandler = null
    }
}
