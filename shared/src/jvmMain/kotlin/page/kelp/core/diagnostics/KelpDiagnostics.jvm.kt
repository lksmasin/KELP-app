package page.kelp.core.diagnostics

import page.kelp.KelpVersion
import page.kelp.core.platform.currentPlatformKind
import page.kelp.core.platform.currentTimeMillis
import java.awt.Desktop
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

actual fun getPlatformOsSummary(): String {
    val osName = System.getProperty("os.name").orEmpty()
    val osVer = System.getProperty("os.version").orEmpty()
    val osArch = System.getProperty("os.arch").orEmpty()
    val javaVer = System.getProperty("java.version").orEmpty()
    return "$osName $osVer ($osArch)  •  JVM $javaVer"
}

actual fun shareOrRevealDiagnosticFile(filePath: String, reportSummary: String): Boolean {
    val file = File(filePath)
    if (!file.isFile) return false
    val dir = file.parentFile ?: file
    return runCatching {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        when {
            Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN) -> {
                Desktop.getDesktop().open(dir)
                true
            }
            os.contains("linux") -> {
                ProcessBuilder("xdg-open", dir.absolutePath).start()
                true
            }
            os.contains("win") -> {
                ProcessBuilder("explorer.exe", "/select,${file.absolutePath}").start()
                true
            }
            else -> false
        }
    }.getOrDefault(false)
}
