package page.kelp.core.addon

import kotlinx.serialization.Serializable
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.search.MediaTagParser
import page.kelp.core.search.MediaTags

@Serializable
enum class AddonProtocolType {
    STREMIO_V3,
    WEBDAV,
    LOCAL_DISK,
    DECLARATIVE_JSON
}

@Serializable
enum class AddonCapability {
    CATALOG,
    META,
    STREAM,
    SEARCH,
    SUBTITLES,
    AUTH
}

@Serializable
data class AddonAuthField(
    val key: String,
    val label: String,
    val hint: String = "",
    val isSecret: Boolean = false,
    val required: Boolean = true
)

@Serializable
data class AddonManifest(
    val id: String,
    val name: String,
    val version: String = "1.0.0",
    val description: String = "",
    val author: String = "",
    val addonType: String = "api",
    val homeUrl: String? = null,
    val protocolType: AddonProtocolType = AddonProtocolType.STREMIO_V3,
    val endpointUrl: String = "",
    val capabilities: Set<AddonCapability> = setOf(AddonCapability.STREAM),
    val supportedTypes: Set<MediaType> = setOf(MediaType.MOVIE, MediaType.SERIES),
    val idPrefixes: Set<String> = setOf("tt", "tmdb:"),
    val authFields: List<AddonAuthField> = emptyList(),
    val iconUrl: String? = null
)

@Serializable
data class ExternalSubtitleTrack(
    val id: String,
    val url: String,
    val language: String,
    val format: String = "srt"
)

@Serializable
data class RawStreamCandidate(
    val name: String,
    val sizeBytes: Long = 0L,
    val sizeLabel: String = "",
    val identifierOrUrl: String,
    val sourceId: String,
    val sourceName: String = sourceId,
    val directUrl: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val externalSubtitles: List<ExternalSubtitleTrack> = emptyList(),
    val bingeGroup: String? = null,
    val extraMetadata: String = "",
    val positiveVotes: Int = 0,
    val negativeVotes: Int = 0,
    val isProtected: Boolean = false,
    val trustedById: Boolean = false,
    val isP2pTorrent: Boolean = false,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val trackers: List<String> = emptyList(),
    val seeders: Int = 0
)

@Serializable
data class ResolvedStream(
    val id: String,
    val url: String,
    val title: String,
    val sourceAddonId: String,
    val sourceAddonName: String,
    val quality: String,
    val resolution: String,
    val codecs: String,
    val language: String,
    val sizeBytes: Long = 0L,
    val sizeLabel: String = "",
    val isMkv: Boolean = false,
    val headers: Map<String, String> = emptyMap(),
    val externalSubtitles: List<ExternalSubtitleTrack> = emptyList(),
    val bingeGroup: String? = null,
    val score: Int = 0,
    val parsedTags: MediaTags? = null,
    val estimatedBitrateMbps: Double? = null,
    val isP2pTorrent: Boolean = false,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val trackers: List<String> = emptyList(),
    val seeders: Int = 0
) {
    fun resolvedTags(): MediaTags = parsedTags ?: MediaTagParser.parse(
        filenameOrTitle = title,
        extraMetadata = listOf(resolution, quality, codecs, language, sourceAddonName)
            .filter { it.isNotBlank() && it != "?" }
            .joinToString(" "),
        externalSubtitleLanguages = externalSubtitles.map { it.language }
    )

    val isVeryHighBitrate: Boolean
        get() = (estimatedBitrateMbps != null && estimatedBitrateMbps >= 45.0) ||
            sizeBytes >= 45L * 1024L * 1024L * 1024L
}

@Serializable
data class StreamResolveRequest(
    val mediaType: MediaType,
    val title: String,
    val originalTitle: String? = null,
    val year: String = "",
    val tmdbId: Int? = null,
    val imdbId: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
    val alternativeTitles: List<String> = emptyList(),
    val runtimeMinutes: Int? = null
) {
    /**
     * Builds the canonical Stremio v3 resource identifier (e.g., `tt1160419` or `tt0903747:1:1`).
     */
    fun toStremioId(): String? {
        val baseId = when {
            !imdbId.isNullOrBlank() -> imdbId.trim()
            tmdbId != null -> "tmdb:$tmdbId"
            else -> null
        } ?: return null

        return if (mediaType == MediaType.SERIES && seasonNumber != null && episodeNumber != null) {
            "$baseId:$seasonNumber:$episodeNumber"
        } else {
            baseId
        }
    }
}

/**
 * Neutral interface for catalog discovery sources (Stremio v3 catalogs, custom feeds, etc.).
 */
interface CatalogProvider {
    val id: String
    val name: String
    val priority: Int

    suspend fun fetchCatalog(
        type: MediaType,
        catalogId: String = "top",
        searchQuery: String? = null,
        skip: Int = 0
    ): List<MediaSummary>

    suspend fun fetchMeta(type: MediaType, itemId: String): MediaSummary? = null
}

/**
 * Neutral interface for direct stream resolution by canonical media request or normalized query.
 */
interface StreamProvider {
    val id: String
    val name: String
    val priority: Int

    suspend fun resolveStreams(
        request: StreamResolveRequest,
        normalizedQueries: List<String> = emptyList()
    ): List<RawStreamCandidate>
}

/**
 * Universal media source resolver interface combining lifecycle, authentication,
 * search, and lazy stream URL resolution.
 */
interface MediaSourceResolver : StreamProvider, CatalogProvider {
    val manifest: AddonManifest

    override val id: String
        get() = manifest.id

    override val name: String
        get() = manifest.name

    suspend fun initialize(): Boolean = true

    fun dispose() {}

    suspend fun authenticate(credentials: Map<String, String>): Boolean = true

    suspend fun isAuthenticated(): Boolean = true

    suspend fun logout() {}

    suspend fun searchByQuery(query: String, page: Int = 1): List<RawStreamCandidate> = emptyList()

    suspend fun resolvePlayableUrl(identifierOrUrl: String): String? = identifierOrUrl

    suspend fun getPlaybackHeaders(): Map<String, String> = emptyMap()
}
