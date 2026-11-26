package page.kelp.core.update

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import page.kelp.core.diagnostics.KelpLogger
import page.kelp.core.platform.currentPlatformKind
import page.kelp.core.storage.AndroidSqlDriverContext
import java.io.File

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
    val ctx = AndroidSqlDriverContext.appContext
        ?: return UpdateLaunchResult(false, "Android context unavailable")

    if (!filePath.isNullOrBlank()) {
        val apkFile = File(filePath)
        if (apkFile.isFile && apkFile.name.endsWith(".apk", ignoreCase = true)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ctx.packageManager.canRequestPackageInstalls()) {
                val permOpened = runCatching {
                    val settingsIntent = Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${ctx.packageName}")
                    ).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    ctx.startActivity(settingsIntent)
                    true
                }.getOrDefault(false)
                if (permOpened) {
                    return UpdateLaunchResult(false, "UNKNOWN_SOURCES_PERMISSION_REQUIRED")
                }
            }
            val launched = runCatching {
                val contentUri = FileProvider.getUriForFile(
                    ctx,
                    "${ctx.packageName}.fileprovider",
                    apkFile
                )
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(contentUri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                ctx.startActivity(installIntent)
                true
            }.onFailure { err ->
                KelpLogger.error("UPDATE", "Failed to launch APK installer", err)
            }.getOrDefault(false)
            if (launched) {
                return UpdateLaunchResult(true)
            }
        }
    }

    val browserOpened = runCatching {
        val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(viewIntent)
        true
    }.getOrDefault(false)
    return UpdateLaunchResult(browserOpened)
}
