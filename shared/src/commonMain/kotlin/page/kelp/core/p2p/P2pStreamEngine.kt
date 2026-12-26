package page.kelp.core.p2p

import io.ktor.http.encodeURLQueryComponent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.concurrent.Volatile

/**
 * Live P2P BitTorrent buffering & peer status exposed to player HUD overlays.
 */
data class P2pSessionState(
    val isActive: Boolean = false,
    val isConnecting: Boolean = false,
    val peers: Int = 0,
    val seeders: Int = 0,
    val downloadSpeedBytesPerSec: Long = 0L,
    val bufferProgress: Float = 0f,
    val statusMessage: String? = null
) {
    fun formattedSpeed(): String {
        val bps = downloadSpeedBytesPerSec.coerceAtLeast(0L)
        return when {
            bps >= 1024L * 1024L -> {
                val mb = (bps * 10L) / (1024L * 1024L)
                "${mb / 10}.${mb % 10} MB/s"
            }
            bps >= 1024L -> "${bps / 1024L} KB/s"
            else -> "$bps B/s"
        }
    }
}

/**
 * Protocol-neutral BitTorrent playback request built from any standard Stremio v3
 * `infoHash` / `fileIdx` / `sources` or `magnet:` stream.
 */
data class P2pStreamRequest(
    val magnetUri: String,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val trackers: List<String> = emptyList(),
    val displayName: String = ""
)

/**
 * Active P2P playback session exposing a sequential HTTP Range URL playable by ExoPlayer or libmpv.
 */
interface P2pStreamSession {
    val playableHttpUrl: String
    val state: StateFlow<P2pSessionState>
    fun stop()
}

/**
 * Platform-registered embedded BitTorrent engine (available on Desktop JVM and Android `sideload` APK;
 * intentionally omitted from Google Play `play` AAB builds).
 */
interface EmbeddedP2pEngine {
    suspend fun openStream(
        request: P2pStreamRequest,
        onProgress: (P2pSessionState) -> Unit
    ): P2pStreamSession

    fun shutdown()
}

/**
 * Runtime registry for the optional embedded BitTorrent engine.
 */
object P2pEngineRegistry {
    @Volatile
    var embeddedEngineFactory: (() -> EmbeddedP2pEngine)? = null

    fun isEmbeddedSupported(): Boolean = embeddedEngineFactory != null
}

/**
 * Ensures any platform with a built-in JVM engine registers it once during startup.
 */
expect fun ensurePlatformP2pEngineRegistered()

/**
 * Neutral helpers for BitTorrent magnet URIs and user-hosted TorrServer HTTP bridges.
 */
object P2pMagnetHelper {
    private val BTIH_REGEX = Regex("""xt=urn:btih:([A-Za-z0-9]{32,40})""", RegexOption.IGNORE_CASE)

    /**
     * Public open BitTorrent DHT / UDP bootstrap trackers appended only when a stream
     * does not already specify its own trackers, so peer discovery works reliably.
     */
    val DEFAULT_PUBLIC_TRACKERS = listOf(
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://open.stealth.si:80/announce",
        "udp://tracker.torrent.eu.org:451/announce",
        "udp://explodie.org:6969/announce",
        "udp://exodus.desync.com:6969/announce"
    )

    fun extractInfoHash(urlOrHash: String?): String? {
        val trimmed = urlOrHash?.trim().orEmpty()
        if (trimmed.isBlank()) return null
        if (trimmed.matches(Regex("^[A-Fa-f0-9]{40}$")) || trimmed.matches(Regex("^[A-Za-z2-7]{32}$"))) {
            return trimmed.lowercase()
        }
        return BTIH_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.trim()?.lowercase()
    }

    fun buildCanonicalMagnetUri(request: P2pStreamRequest): String {
        val raw = request.magnetUri.trim()
        val hash = request.infoHash?.trim()?.takeIf { it.isNotBlank() } ?: extractInfoHash(raw)
        if (raw.startsWith("magnet:", ignoreCase = true)) {
            val missingTrackers = (request.trackers.ifEmpty { DEFAULT_PUBLIC_TRACKERS }).filter { tr ->
                !raw.contains(tr, ignoreCase = true) && !raw.contains(tr.encodeURLQueryComponent(), ignoreCase = true)
            }
            if (missingTrackers.isEmpty()) return raw
            return buildString {
                append(raw)
                missingTrackers.take(10).forEach { tr ->
                    append("&tr=")
                    append(tr.encodeURLQueryComponent())
                }
            }
        }
        if (hash == null) return raw
        val trackers = request.trackers.ifEmpty { DEFAULT_PUBLIC_TRACKERS }
        return buildString {
            append("magnet:?xt=urn:btih:")
            append(hash.lowercase())
            if (request.displayName.isNotBlank()) {
                append("&dn=")
                append(request.displayName.take(120).encodeURLQueryComponent())
            }
            if (request.fileIdx != null) {
                append("&so=")
                append(request.fileIdx)
            }
            trackers.take(12).forEach { tr ->
                append("&tr=")
                append(tr.encodeURLQueryComponent())
            }
        }
    }

    /**
     * Builds a standard TorrServer HTTP playback URL (`$base/stream?link=...&index=...&play`).
     * Works identically on all platforms including Google Play AABs.
     */
    fun buildTorrServerStreamUrl(baseUrl: String, request: P2pStreamRequest): String? {
        val cleanBase = baseUrl.trim().trimEnd('/')
        if (!cleanBase.startsWith("http://", ignoreCase = true) &&
            !cleanBase.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        val link = buildCanonicalMagnetUri(request)
        if (link.isBlank()) return null
        val indexParam = if (request.fileIdx != null && request.fileIdx >= 0) {
            "&index=${request.fileIdx + 1}"
        } else {
            "&index=1"
        }
        return "$cleanBase/stream?link=${link.encodeURLQueryComponent(encodeFull = true)}$indexParam&play"
    }

    fun createStaticBridgeSession(playableUrl: String): P2pStreamSession {
        val flow = MutableStateFlow(P2pSessionState(isActive = false))
        return object : P2pStreamSession {
            override val playableHttpUrl: String = playableUrl
            override val state: StateFlow<P2pSessionState> = flow
            override fun stop() {
                flow.value = P2pSessionState(isActive = false)
            }
        }
    }
}
