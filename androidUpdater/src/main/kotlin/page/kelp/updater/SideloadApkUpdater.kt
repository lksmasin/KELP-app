package page.kelp.updater

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import page.kelp.core.diagnostics.KelpLogger
import page.kelp.core.platform.PlatformRuntimeHints
import page.kelp.core.platform.PlatformUpdateHandler
import page.kelp.core.storage.AndroidSqlDriverContext
import page.kelp.core.update.UpdateLaunchResult
import java.io.File

/**
 * Registers Android sideload APK self-update capabilities into [PlatformRuntimeHints].
 * Linked exclusively into the `sideload` flavor so Google Play builds never bundle
 * `REQUEST_INSTALL_PACKAGES` or APK installer intents.
 */
object SideloadApkUpdater {

    fun register() {
        PlatformRuntimeHints.distributionChannelOverride = "sideload"
        PlatformRuntimeHints.androidInAppUpdaterEnabled = true
        PlatformRuntimeHints.androidUpdateHandler = PlatformUpdateHandler { filePath, fallbackUrl ->
            installOrOpenApkUpdate(filePath, fallbackUrl)
        }
        AndroidSideloadP2pRegistrar.register()
    }

    private fun installOrOpenApkUpdate(filePath: String?, fallbackUrl: String): UpdateLaunchResult {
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
                        return UpdateLaunchResult(false, UNKNOWN_SOURCES_PERMISSION_REQUIRED)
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

    const val UNKNOWN_SOURCES_PERMISSION_REQUIRED = "UNKNOWN_SOURCES_PERMISSION_REQUIRED"
}
