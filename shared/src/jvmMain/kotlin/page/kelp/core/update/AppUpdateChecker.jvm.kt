package page.kelp.core.update

import page.kelp.core.diagnostics.KelpLogger
import java.awt.Desktop
import java.io.File
import java.net.URI

actual fun supportsInAppUpdater(): Boolean = true

actual fun detectUpdatePlatformTarget(): UpdatePlatformTarget {
    val os = System.getProperty("os.name").orEmpty().lowercase()
    return when {
        os.contains("win") -> UpdatePlatformTarget.DESKTOP_WINDOWS
        os.contains("mac") -> UpdatePlatformTarget.DESKTOP_MACOS
        else -> UpdatePlatformTarget.DESKTOP_LINUX
    }
}

actual fun resolveUpdateDownloadFilePath(fileName: String): String {
    val home = System.getProperty("user.home") ?: "."
    val downloadsDir = File(home, "Downloads").let { dl ->
        if (dl.isDirectory) dl else File(home, ".kelp_data/updates").apply { mkdirs() }
    }
    val safeName = fileName.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
    return File(downloadsDir, safeName).absolutePath
}

actual fun installOrOpenUpdate(filePath: String?, fallbackUrl: String): UpdateLaunchResult {
    val os = System.getProperty("os.name").orEmpty().lowercase()
    if (!filePath.isNullOrBlank()) {
        val file = File(filePath)
        if (file.isFile) {
            val opened = runCatching {
                when {
                    os.contains("win") && file.name.endsWith(".msi", ignoreCase = true) -> {
                        ProcessBuilder("msiexec", "/i", file.absolutePath).start()
                        true
                    }
                    Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN) -> {
                        val target = if (file.name.endsWith(".tar.gz", ignoreCase = true) || file.name.endsWith(".zip", ignoreCase = true)) {
                            file.parentFile ?: file
                        } else {
                            file
                        }
                        Desktop.getDesktop().open(target)
                        true
                    }
                    os.contains("linux") -> {
                        val target = if (file.name.endsWith(".tar.gz", ignoreCase = true) || file.name.endsWith(".zip", ignoreCase = true)) {
                            file.parentFile ?: file
                        } else {
                            file
                        }
                        ProcessBuilder("xdg-open", target.absolutePath).start()
                        true
                    }
                    else -> false
                }
            }.onFailure { err ->
                KelpLogger.error("UPDATE", "Failed to open downloaded update file", err)
            }.getOrDefault(false)
            if (opened) return UpdateLaunchResult(true)
        }
    }

    val browsed = runCatching {
        when {
            Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE) -> {
                Desktop.getDesktop().browse(URI(fallbackUrl))
                true
            }
            os.contains("linux") -> {
                ProcessBuilder("xdg-open", fallbackUrl).start()
                true
            }
            os.contains("win") -> {
                ProcessBuilder("cmd", "/c", "start", "", fallbackUrl).start()
                true
            }
            else -> false
        }
    }.getOrDefault(false)
    return UpdateLaunchResult(browsed)
}
