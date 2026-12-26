package page.kelp.core.player

import page.kelp.core.diagnostics.KelpLogger
import java.io.File

private data class DesktopExternalPlayerCandidate(
    val id: String,
    val displayName: String,
    val binaryNames: List<String>,
    val windowsPaths: List<String> = emptyList()
)

private val DESKTOP_PLAYER_CANDIDATES = listOf(
    DesktopExternalPlayerCandidate(
        id = "mpv",
        displayName = "mpv",
        binaryNames = listOf("mpv", "mpv.exe"),
        windowsPaths = listOf(
            """C:\Program Files\mpv\mpv.exe""",
            """C:\Program Files\mpv.net\mpvnet.exe"""
        )
    ),
    DesktopExternalPlayerCandidate(
        id = "vlc",
        displayName = "VLC",
        binaryNames = listOf("vlc", "vlc.exe"),
        windowsPaths = listOf(
            """C:\Program Files\VideoLAN\VLC\vlc.exe""",
            """C:\Program Files (x86)\VideoLAN\VLC\vlc.exe"""
        )
    ),
    DesktopExternalPlayerCandidate(
        id = "celluloid",
        displayName = "Celluloid",
        binaryNames = listOf("celluloid")
    ),
    DesktopExternalPlayerCandidate(
        id = "haruna",
        displayName = "Haruna",
        binaryNames = listOf("haruna")
    ),
    DesktopExternalPlayerCandidate(
        id = "smplayer",
        displayName = "SMPlayer",
        binaryNames = listOf("smplayer", "smplayer.exe"),
        windowsPaths = listOf(
            """C:\Program Files\SMPlayer\smplayer.exe""",
            """C:\Program Files (x86)\SMPlayer\smplayer.exe"""
        )
    ),
    DesktopExternalPlayerCandidate(
        id = "mpc_hc",
        displayName = "MPC-HC",
        binaryNames = listOf("mpc-hc64.exe", "mpc-hc.exe"),
        windowsPaths = listOf(
            """C:\Program Files\MPC-HC\mpc-hc64.exe""",
            """C:\Program Files (x86)\MPC-HC\mpc-hc.exe""",
            """C:\Program Files (x86)\K-Lite Codec Pack\MPC-HC64\mpc-hc64.exe"""
        )
    ),
    DesktopExternalPlayerCandidate(
        id = "potplayer",
        displayName = "PotPlayer",
        binaryNames = listOf("PotPlayerMini64.exe", "PotPlayerMini.exe"),
        windowsPaths = listOf(
            """C:\Program Files\DAUM\PotPlayer\PotPlayerMini64.exe""",
            """C:\Program Files (x86)\DAUM\PotPlayer\PotPlayerMini.exe"""
        )
    )
)

private fun findExecutableInPath(binaryNames: List<String>, windowsPaths: List<String>): String? {
    val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")
    val pathEnv = System.getenv("PATH").orEmpty()
    val pathDirs = pathEnv.split(File.pathSeparatorChar).filter { it.isNotBlank() }

    for (dir in pathDirs) {
        for (bin in binaryNames) {
            if (!isWindows && bin.endsWith(".exe", ignoreCase = true)) continue
            val f = File(dir, bin)
            if (f.isFile && f.canExecute()) return f.absolutePath
        }
    }
    if (isWindows) {
        val localAppData = System.getenv("LOCALAPPDATA").orEmpty()
        val extra = buildList {
            addAll(windowsPaths)
            if (localAppData.isNotBlank()) {
                add("""$localAppData\Programs\mpv\mpv.exe""")
            }
        }
        for (p in extra) {
            val f = File(p)
            if (f.isFile) return f.absolutePath
        }
    }
    return null
}

actual fun detectInstalledExternalPlayers(): List<ExternalPlayerApp> =
    DESKTOP_PLAYER_CANDIDATES.mapNotNull { candidate ->
        val resolved = findExecutableInPath(candidate.binaryNames, candidate.windowsPaths)
            ?: return@mapNotNull null
        ExternalPlayerApp(
            id = candidate.id,
            displayName = candidate.displayName,
            packageOrCommand = resolved
        )
    }

internal fun buildDesktopExternalPlayerCommand(
    player: ExternalPlayerApp,
    request: ExternalPlayerRequest
): List<String> {
    val cmd = mutableListOf(player.packageOrCommand)
    val startSec = (request.startPositionMs / 1000L).coerceAtLeast(0L)
    val userAgent = request.headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
    val referer = request.headers.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
    val otherHeaders = request.headers.entries.filterNot { it.key.equals("User-Agent", ignoreCase = true) }

    when (player.id) {
        "mpv", "celluloid" -> {
            val prefix = if (player.id == "celluloid") "--mpv-" else "--"
            if (player.id == "mpv") {
                // Prevent mpv from writing continuous terminal status lines or touching TTY when spawned from KELP.
                cmd.add("--terminal=no")
            }
            if (request.title.isNotBlank()) {
                cmd.add("${prefix}force-media-title=${request.title}")
            }
            if (startSec > 0L) {
                cmd.add("${prefix}start=$startSec")
            }
            if (!userAgent.isNullOrBlank()) {
                cmd.add("${prefix}user-agent=$userAgent")
            }
            if (otherHeaders.isNotEmpty()) {
                val joined = otherHeaders.joinToString(",") { "${it.key}: ${it.value}" }
                cmd.add("${prefix}http-header-fields=$joined")
            }
            cmd.add(request.url)
        }
        "vlc" -> {
            if (request.title.isNotBlank()) {
                cmd.add("--meta-title=${request.title}")
            }
            if (startSec > 0L) {
                cmd.add("--start-time=$startSec")
            }
            if (!userAgent.isNullOrBlank()) {
                cmd.add("--http-user-agent=$userAgent")
            }
            if (!referer.isNullOrBlank()) {
                cmd.add("--http-referrer=$referer")
            }
            cmd.add(request.url)
        }
        "mpc_hc" -> {
            cmd.add(request.url)
            if (startSec > 0L) {
                cmd.add("/start")
                cmd.add("${request.startPositionMs}")
            }
        }
        else -> {
            cmd.add(request.url)
        }
    }
    return cmd
}

private fun nullDeviceFile(): File {
    val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")
    return File(if (isWindows) "NUL" else "/dev/null")
}

private fun startDetachedProcess(command: List<String>): Process {
    val pb = ProcessBuilder(command)
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
    val nullDev = nullDeviceFile()
    if (nullDev.exists()) {
        pb.redirectInput(ProcessBuilder.Redirect.from(nullDev))
    }
    return pb.start()
}

actual fun launchExternalPlayer(request: ExternalPlayerRequest): ExternalPlayerResult {
    val cleanUrl = request.url.trim()
    if (cleanUrl.isBlank()) {
        return ExternalPlayerResult(false, errorMessage = "Empty stream URL")
    }
    if (cleanUrl.startsWith("magnet:", ignoreCase = true) && request.targetAppId == null) {
        return runCatching {
            val os = System.getProperty("os.name").orEmpty().lowercase()
            val cmd = when {
                os.contains("win") -> listOf("cmd", "/c", "start", "", cleanUrl)
                os.contains("mac") -> listOf("open", cleanUrl)
                else -> listOf("xdg-open", cleanUrl)
            }
            startDetachedProcess(cmd)
            KelpLogger.info("PLAYER", "Opened magnet URI via system handler")
            ExternalPlayerResult(launched = true, playerName = "BitTorrent")
        }.onFailure { err ->
            KelpLogger.error("PLAYER", "Failed to open magnet URI via system handler", err)
        }.getOrElse { err ->
            ExternalPlayerResult(false, errorMessage = err.message ?: err::class.simpleName)
        }
    }
    val installed = detectInstalledExternalPlayers()
    val chosen = request.targetAppId?.let { id -> installed.firstOrNull { it.id == id } }
        ?: installed.firstOrNull()
        ?: return ExternalPlayerResult(false, errorMessage = "No supported external player found (mpv, VLC, SMPlayer, Celluloid, Haruna)")

    return runCatching {
        val command = buildDesktopExternalPlayerCommand(chosen, request.copy(url = cleanUrl))
        startDetachedProcess(command)
        KelpLogger.info("PLAYER", "Launched desktop external player=${chosen.displayName}")
        ExternalPlayerResult(launched = true, playerName = chosen.displayName)
    }.onFailure { err ->
        KelpLogger.error("PLAYER", "Failed to launch external player ${chosen.displayName}", err)
    }.getOrElse { err ->
        ExternalPlayerResult(false, errorMessage = err.message ?: err::class.simpleName)
    }
}
