package page.kelp

import page.kelp.updater.SideloadApkUpdater

internal object DistributionBootstrap {
    fun init() {
        SideloadApkUpdater.register()
    }
}
