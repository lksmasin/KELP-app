package page.kelp.mobile

import page.kelp.updater.SideloadApkUpdater

internal object DistributionBootstrap {
    fun init() {
        SideloadApkUpdater.register()
    }
}
