package page.kelp.core.player

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import page.kelp.core.diagnostics.KelpLogger
import page.kelp.core.storage.AndroidSqlDriverContext
import java.io.File

private val KNOWN_ANDROID_PLAYERS = listOf(
    ExternalPlayerApp("vlc", "VLC", "org.videolan.vlc"),
    ExternalPlayerApp("mx_pro", "MX Player Pro", "com.mxtech.videoplayer.pro"),
    ExternalPlayerApp("mx", "MX Player", "com.mxtech.videoplayer.ad"),
    ExternalPlayerApp("nova", "Nova Video Player", "org.courville.nova"),
    ExternalPlayerApp("mpv", "mpv", "is.xyz.mpv"),
    ExternalPlayerApp("just", "Just Player", "com.brouken.player")
)

actual fun detectInstalledExternalPlayers(): List<ExternalPlayerApp> {
    val ctx = AndroidSqlDriverContext.appContext ?: return emptyList()
    val pm = ctx.packageManager
    return KNOWN_ANDROID_PLAYERS.filter { app ->
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(app.packageOrCommand, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(app.packageOrCommand, 0)
            }
            true
        }.getOrDefault(false)
    }
}

actual fun launchExternalPlayer(request: ExternalPlayerRequest): ExternalPlayerResult {
    val ctx = AndroidSqlDriverContext.appContext
        ?: return ExternalPlayerResult(false, errorMessage = "Android context unavailable")
    val rawUrl = request.url.trim()
    if (rawUrl.isBlank()) {
        return ExternalPlayerResult(false, errorMessage = "Empty stream URL")
    }

    val isMagnet = rawUrl.startsWith("magnet:", ignoreCase = true)
    val isLocalFile = !isMagnet && (rawUrl.startsWith("/") || rawUrl.startsWith("file://", ignoreCase = true))
    val targetUri: Uri = if (isLocalFile) {
        val localPath = rawUrl.removePrefix("file://")
        val file = File(localPath)
        runCatching {
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        }.getOrElse {
            Uri.fromFile(file)
        }
    } else {
        Uri.parse(rawUrl)
    }

    val targetApp = if (isMagnet) null else request.targetAppId?.let { id ->
        KNOWN_ANDROID_PLAYERS.firstOrNull { it.id == id }
    }

    val intent = Intent(Intent.ACTION_VIEW).apply {
        if (isMagnet) {
            data = targetUri
        } else {
            setDataAndType(targetUri, "video/*")
        }
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (isLocalFile) {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        putExtra("title", request.title)
        putExtra("android.intent.extra.TITLE", request.title)
        if (request.startPositionMs > 0L) {
            // Standard extra understood by MX Player, Nova, VLC, Just Player
            putExtra("position", request.startPositionMs.toInt())
            putExtra("from_start", false)
        }
        if (request.headers.isNotEmpty()) {
            val flatHeaders = ArrayList<String>(request.headers.size * 2)
            request.headers.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) {
                    flatHeaders.add(k)
                    flatHeaders.add(v)
                }
            }
            if (flatHeaders.isNotEmpty()) {
                putExtra("headers", flatHeaders.toTypedArray())
            }
        }
        if (targetApp != null) {
            setPackage(targetApp.packageOrCommand)
        }
    }

    return runCatching {
        val finalIntent = if (targetApp != null) {
            intent
        } else {
            Intent.createChooser(intent, request.title).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        ctx.startActivity(finalIntent)
        KelpLogger.info("PLAYER", "Launched external player=${targetApp?.displayName ?: "system chooser"}")
        ExternalPlayerResult(launched = true, playerName = targetApp?.displayName)
    }.onFailure { err ->
        KelpLogger.error("PLAYER", "External player launch failed", err)
    }.getOrElse { err ->
        ExternalPlayerResult(false, errorMessage = err.message ?: err::class.simpleName)
    }
}
