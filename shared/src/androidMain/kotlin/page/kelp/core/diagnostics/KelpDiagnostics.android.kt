package page.kelp.core.diagnostics

import android.content.Intent
import android.os.Build
import android.os.Environment
import androidx.core.content.FileProvider
import page.kelp.KelpVersion
import page.kelp.core.platform.currentPlatformKind
import page.kelp.core.platform.currentTimeMillis
import page.kelp.core.storage.AndroidSqlDriverContext
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.concurrent.atomic.AtomicBoolean

private val crashReporterInstalled = AtomicBoolean(false)

actual fun installKelpCrashReporter() {
    if (!crashReporterInstalled.compareAndSet(false, true)) return
    val previous = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
        runCatching {
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            KelpDiagnosticsStore.saveCrashReport(
                KelpCrashReport(
                    timestampMs = currentTimeMillis(),
                    appVersion = KelpVersion.NAME,
                    platform = currentPlatformKind(),
                    osInfo = getPlatformOsSummary(),
                    threadName = thread.name,
                    exceptionType = throwable::class.java.name,
                    message = throwable.message.orEmpty(),
                    stackTrace = sw.toString(),
                    recentLogs = KelpLogger.snapshot(limit = 60)
                )
            )
        }
        previous?.uncaughtException(thread, throwable)
    }
}

actual fun getPlatformOsSummary(): String =
    "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})  •  ${Build.MANUFACTURER} ${Build.MODEL}  •  ABI=${Build.SUPPORTED_ABIS.firstOrNull().orEmpty()}"

actual fun shareOrRevealDiagnosticFile(filePath: String, reportSummary: String): Boolean {
    val ctx = AndroidSqlDriverContext.appContext ?: return false
    val sourceFile = File(filePath)
    if (!sourceFile.isFile) return false

    // Also mirror a copy into app-specific external Downloads so TV/ADB users can pull it easily
    runCatching {
        val extDir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        if (extDir != null) {
            extDir.mkdirs()
            sourceFile.copyTo(File(extDir, sourceFile.name), overwrite = true)
        }
    }

    // On Android Mobile launch native Share Sheet via FileProvider; on Android TV skip chooser if unavailable
    if (currentPlatformKind() == "ANDROID_MOBILE") {
        return runCatching {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", sourceFile)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "KELP ${KelpVersion.NAME} Diagnostic Report")
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(sendIntent, "KELP Diagnostics").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(chooser)
            true
        }.getOrDefault(false)
    }
    return true
}
