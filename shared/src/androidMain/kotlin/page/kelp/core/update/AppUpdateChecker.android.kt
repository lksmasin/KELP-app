package page.kelp.core.update

import page.kelp.core.platform.PlatformRuntimeHints
import page.kelp.core.platform.currentPlatformKind
import page.kelp.core.storage.AndroidSqlDriverContext
import java.io.File

actual fun supportsInAppUpdater(): Boolean =
    PlatformRuntimeHints.androidInAppUpdaterEnabled

actual fun detectUpdatePlatformTarget(): UpdatePlatformTarget =
    if (currentPlatformKind() == "ANDROID_MOBILE") {
        UpdatePlatformTarget.ANDROID_MOBILE
    } else {
        UpdatePlatformTarget.ANDROID_TV
    }

actual fun resolveUpdateDownloadFilePath(fileName: String): String {
    val ctx = AndroidSqlDriverContext.appContext
    val baseDir = ctx?.cacheDir ?: File(System.getProperty("java.io.tmpdir") ?: "/data/local/tmp")
    val updatesDir = File(baseDir, "updates").apply { mkdirs() }
    val safeName = fileName.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
    return File(updatesDir, safeName).absolutePath
}

actual fun installOrOpenUpdate(filePath: String?, fallbackUrl: String): UpdateLaunchResult {
    if (!PlatformRuntimeHints.androidInAppUpdaterEnabled) {
        return UpdateLaunchResult(false)
    }
    return PlatformRuntimeHints.androidUpdateHandler?.installOrOpenUpdate(filePath, fallbackUrl)
        ?: UpdateLaunchResult(false, "In-app updater unavailable")
}
