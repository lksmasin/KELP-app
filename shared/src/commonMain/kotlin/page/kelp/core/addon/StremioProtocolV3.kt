package page.kelp.core.addon

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.encodeURLPathPart
import io.ktor.http.encodeURLQueryComponent
import io.ktor.http.isSuccess
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import kotlin.math.roundToLong

/**
 * Stremio Addon Protocol v3 resource descriptor.
 * In Stremio v3 `manifest.json`, elements of `resources` may be plain strings
 * (e.g. `"catalog"`, `"stream"`) or JSON objects (`{"name": "stream", "types": ["movie"], "idPrefixes": ["tt"]}`).
 */
@Serializable(with = StremioResourceSerializer::class)
data class StremioResourceDescriptor(
    val name: String,
    val types: List<String> = emptyList(),
    val idPrefixes: List<String> = emptyList()
)

object StremioResourceSerializer : KSerializer<StremioResourceDescriptor> {
    override val descriptor: SerialDescriptor =
        buildClassSerialDescriptor("StremioResourceDescriptor")

    override fun deserialize(decoder: Decoder): StremioResourceDescriptor {
        val jsonDecoder = decoder as? JsonDecoder
            ?: return StremioResourceDescriptor(decoder.decodeString())
        return when (val element = jsonDecoder.decodeJsonElement()) {
            is JsonPrimitive -> StremioResourceDescriptor(name = element.content)
            is JsonObject -> {
                val name = element["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val types = element["types"]?.jsonArray
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                    .orEmpty()
                val idPrefixes = element["idPrefixes"]?.jsonArray
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                    .orEmpty()
                StremioResourceDescriptor(name = name, types = types, idPrefixes = idPrefixes)
            }
            else -> StremioResourceDescriptor(name = "")
        }
    }

    override fun serialize(encoder: Encoder, value: StremioResourceDescriptor) {
        val jsonEncoder = encoder as? JsonEncoder
        if (jsonEncoder != null && value.types.isEmpty() && value.idPrefixes.isEmpty()) {
            jsonEncoder.encodeJsonElement(JsonPrimitive(value.name))
        } else {
            encoder.encodeString(value.name)
        }
    }
}

@Serializable
data class StremioExtraProp(
    val name: String,
    val isRequired: Boolean = false,
    val options: List<String> = emptyList()
)

@Serializable
data class StremioCatalogDescriptor(
    val type: String,
    val id: String,
    val name: String = id,
    val extra: List<StremioExtraProp> = emptyList(),
    val extraSupported: List<String> = emptyList()
) {
    fun supportsSearch(): Boolean =
        extra.any { it.name == "search" } || extraSupported.contains("search")
}

@Serializable
data class StremioManifestBehaviorHints(
    val adult: Boolean = false,
    val p2p: Boolean = false,
    val configurable: Boolean = false,
    val configurationRequired: Boolean = false
)

@Serializable
data class StremioManifest(
    val id: String,
    val version: String = "1.0.0",
    val name: String,
    val description: String = "",
    val logo: String? = null,
    val background: String? = null,
    val types: List<String> = emptyList(),
    val resources: List<StremioResourceDescriptor> = emptyList(),
    val catalogs: List<StremioCatalogDescriptor> = emptyList(),
    val idPrefixes: List<String> = emptyList(),
    val behaviorHints: StremioManifestBehaviorHints? = null
) {
    fun toAddonManifest(endpointUrl: String): AddonManifest {
        val capabilities = buildSet {
            val resourceNames = resources.map { it.name.lowercase() }.toSet()
            if ("catalog" in resourceNames || catalogs.isNotEmpty()) add(AddonCapability.CATALOG)
            if ("meta" in resourceNames) add(AddonCapability.META)
            if ("stream" in resourceNames) add(AddonCapability.STREAM)
            if ("subtitles" in resourceNames) add(AddonCapability.SUBTITLES)
            if (catalogs.any { it.supportsSearch() }) add(AddonCapability.SEARCH)
        }.ifEmpty { setOf(AddonCapability.STREAM) }

        val mediaTypes = buildSet {
            types.forEach { t ->
                when (t.lowercase()) {
                    "movie" -> add(MediaType.MOVIE)
                    "series", "tv" -> add(MediaType.SERIES)
                }
            }
        }.ifEmpty { setOf(MediaType.MOVIE, MediaType.SERIES) }

        val prefixes = buildSet {
            addAll(idPrefixes)
            resources.forEach { addAll(it.idPrefixes) }
        }.ifEmpty { setOf("tt", "tmdb:") }

        return AddonManifest(
            id = id,
            name = name,
            version = version,
            description = description,
            protocolType = AddonProtocolType.STREMIO_V3,
            endpointUrl = StremioAddonClient.normalizeBaseUrl(endpointUrl),
            capabilities = capabilities,
            supportedTypes = mediaTypes,
            idPrefixes = prefixes,
            iconUrl = logo
        )
    }
}

@Serializable
data class StremioCatalogResponse(
    val metas: List<StremioMetaPreview> = emptyList()
)

@Serializable
data class StremioMetaResponse(
    val meta: StremioMetaPreview? = null
)

@Serializable
data class StremioMetaPreview(
    val id: String,
    val type: String = "movie",
    val name: String,
    val poster: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val description: String = "",
    val releaseInfo: String? = null,
    val imdbRating: String? = null,
    val genres: List<String> = emptyList()
) {
    fun toMediaSummary(sourceAddonId: String): MediaSummary {
        val mediaType = if (type.equals("series", ignoreCase = true) || type.equals("tv", ignoreCase = true)) {
            MediaType.SERIES
        } else {
            MediaType.MOVIE
        }
        val imdbId = id.takeIf { it.startsWith("tt") }?.substringBefore(":")
        val tmdbId = id.removePrefix("tmdb:").toIntOrNull()
        val year = releaseInfo?.take(4)?.filter { it.isDigit() }.orEmpty()
        val rating = imdbRating?.toDoubleOrNull() ?: 0.0

        return MediaSummary(
            id = id,
            tmdbId = tmdbId,
            imdbId = imdbId,
            title = name,
            originalTitle = name,
            type = mediaType,
            year = year,
            posterUrl = poster,
            backdropUrl = background,
            overview = description,
            voteAverage = rating,
            genres = genres,
            catalogSourceId = sourceAddonId
        )
    }
}

@Serializable
data class StremioStreamResponse(
    val streams: List<StremioStream> = emptyList()
)

@Serializable
data class StremioSubtitleDto(
    val id: String = "",
    val url: String,
    val lang: String = "und"
)

@Serializable
data class StremioProxyHeaders(
    val request: Map<String, String> = emptyMap(),
    val response: Map<String, String> = emptyMap()
)

@Serializable
data class StremioStreamBehaviorHints(
    val notWebReady: Boolean = false,
    val bingeGroup: String? = null,
    val videoHash: String? = null,
    val videoSize: Long? = null,
    val filename: String? = null,
    val proxyHeaders: StremioProxyHeaders? = null
)

@Serializable
data class StremioStream(
    val url: String? = null,
    val ytId: String? = null,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val sources: List<String> = emptyList(),
    val externalUrl: String? = null,
    val name: String? = null,
    val title: String? = null,
    val description: String? = null,
    val subtitles: List<StremioSubtitleDto> = emptyList(),
    val behaviorHints: StremioStreamBehaviorHints? = null
) {
    fun extractedTrackers(): List<String> {
        val out = LinkedHashSet<String>()
        sources.forEach { raw ->
            val trimmed = raw.trim()
            if (trimmed.startsWith("tracker:", ignoreCase = true)) {
                val trackerUrl = trimmed.substring("tracker:".length).trim()
                if (trackerUrl.startsWith("udp://", ignoreCase = true) ||
                    trackerUrl.startsWith("http://", ignoreCase = true) ||
                    trackerUrl.startsWith("https://", ignoreCase = true) ||
                    trackerUrl.startsWith("ws://", ignoreCase = true) ||
                    trackerUrl.startsWith("wss://", ignoreCase = true)
                ) {
                    out.add(trackerUrl)
                }
            }
        }
        val magnetSource = url?.takeIf { it.startsWith("magnet:", ignoreCase = true) }
            ?: externalUrl?.takeIf { it.startsWith("magnet:", ignoreCase = true) }
        if (magnetSource != null) {
            MAGNET_TRACKER_REGEX.findAll(magnetSource).forEach { m ->
                val rawTr = m.groupValues[1].trim()
                if (rawTr.isNotBlank()) {
                    out.add(decodeMagnetParam(rawTr))
                }
            }
        }
        return out.toList()
    }

    fun resolvedInfoHash(): String? {
        val direct = infoHash?.trim()?.takeIf { it.isNotBlank() }
        if (direct != null) return direct.lowercase()
        val magnetSource = url?.takeIf { it.startsWith("magnet:", ignoreCase = true) }
            ?: externalUrl?.takeIf { it.startsWith("magnet:", ignoreCase = true) }
            ?: return null
        return MAGNET_BTIH_REGEX.find(magnetSource)?.groupValues?.getOrNull(1)?.trim()?.lowercase()
    }

    fun isP2pStream(): Boolean =
        !infoHash.isNullOrBlank() ||
            url?.startsWith("magnet:", ignoreCase = true) == true ||
            externalUrl?.startsWith("magnet:", ignoreCase = true) == true

    fun resolvePlayableTarget(): String? = when {
        !url.isNullOrBlank() -> url
        !infoHash.isNullOrBlank() -> {
            val hash = infoHash.trim()
            val trackers = extractedTrackers()
            buildString {
                append("magnet:?xt=urn:btih:")
                append(hash)
                val dn = (behaviorHints?.filename ?: title ?: name)
                    ?.lines()?.firstOrNull()?.trim()?.take(120)
                if (!dn.isNullOrBlank()) {
                    append("&dn=")
                    append(dn.encodeURLQueryComponent())
                }
                if (fileIdx != null) {
                    append("&so=")
                    append(fileIdx)
                }
                trackers.take(12).forEach { tr ->
                    append("&tr=")
                    append(tr.encodeURLQueryComponent())
                }
            }
        }
        !externalUrl.isNullOrBlank() -> externalUrl
        !ytId.isNullOrBlank() -> "https://www.youtube.com/watch?v=$ytId"
        else -> null
    }

    fun toRawCandidate(addonId: String, addonName: String): RawStreamCandidate? {
        val targetUrl = resolvePlayableTarget() ?: return null
        val displayTitle = buildString {
            val filenameHint = behaviorHints?.filename
            val detail = title ?: description ?: ""
            if (!filenameHint.isNullOrBlank()) {
                append(filenameHint)
                if (detail.isNotBlank() && !detail.contains(filenameHint)) {
                    append(" ")
                    append(detail.replace('\n', ' '))
                }
            } else if (detail.isNotBlank()) {
                append(detail.replace('\n', ' '))
            } else if (!name.isNullOrBlank()) {
                append(name.replace('\n', ' '))
            } else {
                append(targetUrl.substringAfterLast('/'))
            }
        }.trim()

        val combinedText = listOfNotNull(name, title, description, behaviorHints?.filename).joinToString(" ")
        val sizeBytes = behaviorHints?.videoSize ?: extractSizeBytesFromText(combinedText)
        val sizeLabel = formatByteSize(sizeBytes)
        val headers = behaviorHints?.proxyHeaders?.request.orEmpty()
        val mappedSubs = subtitles.mapIndexed { index, sub ->
            val ext = sub.url.substringAfterLast('.', "srt").lowercase().take(4)
            ExternalSubtitleTrack(
                id = sub.id.ifBlank { "${addonId}_sub_$index" },
                url = sub.url,
                language = sub.lang,
                format = if (ext in setOf("srt", "vtt", "ass", "ssa")) ext else "srt"
            )
        }
        val p2p = isP2pStream()
        val resolvedHash = if (p2p) resolvedInfoHash() else null
        val resolvedTrackers = if (p2p) extractedTrackers() else emptyList()
        val parsedSeeders = if (p2p) extractSeedersFromText(combinedText) else 0

        return RawStreamCandidate(
            name = displayTitle,
            sizeBytes = sizeBytes,
            sizeLabel = sizeLabel,
            identifierOrUrl = targetUrl,
            sourceId = addonId,
            sourceName = if (!name.isNullOrBlank()) "$addonName (${name.lines().first()})" else addonName,
            directUrl = targetUrl,
            headers = headers,
            externalSubtitles = mappedSubs,
            bingeGroup = behaviorHints?.bingeGroup,
            extraMetadata = listOfNotNull(name, title, description)
                .joinToString(" ")
                .replace('\n', ' '),
            isP2pTorrent = p2p,
            infoHash = resolvedHash,
            fileIdx = fileIdx,
            trackers = resolvedTrackers,
            seeders = parsedSeeders
        )
    }

    companion object {
        private val SIZE_REGEX = Regex("""(\d+(?:[.,]\d+)?)\s*(GB|GiB|MB|MiB)""", RegexOption.IGNORE_CASE)
        private val MAGNET_BTIH_REGEX = Regex("""xt=urn:btih:([A-Za-z0-9]{32,40})""", RegexOption.IGNORE_CASE)
        private val MAGNET_TRACKER_REGEX = Regex("""(?:^|[?&])tr=([^&]+)""", RegexOption.IGNORE_CASE)
        private val SEEDERS_TEXT_PATTERNS = listOf(
            Regex("""(?:seeders?|seeds?)\s*[:=]\s*(\d{1,6})""", RegexOption.IGNORE_CASE),
            Regex("""(\d{1,6})\s*(?:seeders?|seeds?)\b""", RegexOption.IGNORE_CASE),
            Regex("""\bS\s*:\s*(\d{1,6})\b"""),
            Regex("""\uD83D\uDC64\s*(\d{1,6})""")
        )

        private fun decodeMagnetParam(encoded: String): String {
            val out = StringBuilder(encoded.length)
            var i = 0
            while (i < encoded.length) {
                val c = encoded[i]
                if (c == '%' && i + 2 < encoded.length) {
                    val hex = encoded.substring(i + 1, i + 3).toIntOrNull(16)
                    if (hex != null) {
                        out.append(hex.toChar())
                        i += 3
                        continue
                    }
                }
                out.append(if (c == '+') ' ' else c)
                i++
            }
            return out.toString()
        }

        fun extractSeedersFromText(text: String): Int {
            for (pattern in SEEDERS_TEXT_PATTERNS) {
                val value = pattern.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (value != null && value >= 0) return value
            }
            return 0
        }

        fun extractSizeBytesFromText(text: String): Long {
            val match = SIZE_REGEX.find(text) ?: return 0L
            val number = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return 0L
            val unit = match.groupValues[2].uppercase()
            val multiplier = if (unit.startsWith("G")) 1024.0 * 1024.0 * 1024.0 else 1024.0 * 1024.0
            return (number * multiplier).roundToLong()
        }

        fun formatByteSize(bytes: Long): String {
            if (bytes <= 0L) return ""
            val mb = bytes.toDouble() / (1024.0 * 1024.0)
            return if (mb >= 1024.0) {
                val gb = ((mb / 1024.0) * 100.0).roundToLong() / 100.0
                "$gb GB"
            } else {
                "${mb.roundToLong()} MB"
            }
        }
    }
}

/**
 * Full Stremio Addon Protocol v3 client and resolver.
 */
class StremioAddonClient(
    private val httpClient: HttpClient,
    val baseUrl: String,
    private var stremioManifest: StremioManifest,
    override val priority: Int = 100,
    private val json: Json = DefaultStremioJson
) : MediaSourceResolver {

    override val manifest: AddonManifest
        get() = stremioManifest.toAddonManifest(baseUrl)

    val rawStremioManifest: StremioManifest
        get() = stremioManifest

    override suspend fun initialize(): Boolean = true

    override suspend fun fetchCatalog(
        type: MediaType,
        catalogId: String,
        searchQuery: String?,
        skip: Int
    ): List<MediaSummary> {
        val stremioType = if (type == MediaType.SERIES) "series" else "movie"
        val matchingCatalog = stremioManifest.catalogs.firstOrNull {
            it.type.equals(stremioType, ignoreCase = true) &&
                (it.id == catalogId || catalogId == "top")
        } ?: stremioManifest.catalogs.firstOrNull {
            it.type.equals(stremioType, ignoreCase = true)
        }

        val resolvedCatalogId = matchingCatalog?.id ?: catalogId
        val extraParts = mutableListOf<String>()
        if (!searchQuery.isNullOrBlank()) {
            extraParts.add("search=${searchQuery.encodeURLPathPart()}")
        }
        if (skip > 0) {
            extraParts.add("skip=$skip")
        }
        val extraSegment = if (extraParts.isEmpty()) "" else "/${extraParts.joinToString("&")}"
        val url = "${normalizeBaseUrl(baseUrl)}/catalog/$stremioType/$resolvedCatalogId$extraSegment.json"

        return runCatching {
            val response = httpClient.get(url)
            if (!response.status.isSuccess()) return emptyList()
            val parsed = json.decodeFromString<StremioCatalogResponse>(response.bodyAsText())
            parsed.metas.map { it.toMediaSummary(manifest.id) }
        }.getOrDefault(emptyList())
    }

    override suspend fun fetchMeta(type: MediaType, itemId: String): MediaSummary? {
        val stremioType = if (type == MediaType.SERIES) "series" else "movie"
        val encodedId = itemId.encodeURLPathPart()
        val url = "${normalizeBaseUrl(baseUrl)}/meta/$stremioType/$encodedId.json"
        return runCatching {
            val response = httpClient.get(url)
            if (!response.status.isSuccess()) return null
            val parsed = json.decodeFromString<StremioMetaResponse>(response.bodyAsText())
            parsed.meta?.toMediaSummary(manifest.id)
        }.getOrNull()
    }

    override suspend fun resolveStreams(
        request: StreamResolveRequest,
        normalizedQueries: List<String>
    ): List<RawStreamCandidate> {
        val results = mutableListOf<RawStreamCandidate>()
        val stremioId = request.toStremioId()
        val stremioType = if (request.mediaType == MediaType.SERIES) "series" else "movie"

        if (stremioId != null) {
            val byId = fetchStreamsByStremioId(stremioType, stremioId)
            results.addAll(byId)
        }

        // If the addon also supports search catalogs and no streams were returned by ID,
        // try discovering matching items from the catalog search endpoint.
        if (results.isEmpty() && stremioManifest.catalogs.any { it.supportsSearch() }) {
            val query = normalizedQueries.firstOrNull() ?: request.title
            val catalogHits = fetchCatalog(request.mediaType, searchQuery = query)
            val firstHit = catalogHits.firstOrNull()
            if (firstHit != null && firstHit.id != stremioId) {
                val targetId = if (
                    request.mediaType == MediaType.SERIES &&
                    request.seasonNumber != null &&
                    request.episodeNumber != null &&
                    !firstHit.id.contains(":")
                ) {
                    "${firstHit.id}:${request.seasonNumber}:${request.episodeNumber}"
                } else {
                    firstHit.id
                }
                results.addAll(fetchStreamsByStremioId(stremioType, targetId))
            }
        }

        return results
    }

    suspend fun fetchStreamsByStremioId(stremioType: String, stremioId: String): List<RawStreamCandidate> {
        val base = normalizeBaseUrl(baseUrl)
        val encodedId = stremioId.encodeURLPathPart()
        val candidateUrls = listOf(
            "$base/stream/$stremioType/$encodedId.json",
            "$base/stream/$stremioType/$stremioId.json"
        ).distinct()

        for (url in candidateUrls) {
            val streams = runCatching {
                val response = httpClient.get(url)
                if (!response.status.isSuccess()) return@runCatching emptyList()
                val parsed = json.decodeFromString<StremioStreamResponse>(response.bodyAsText())
                parsed.streams.mapNotNull { it.toRawCandidate(manifest.id, manifest.name) }
            }.getOrDefault(emptyList())

            if (streams.isNotEmpty()) return streams
        }
        return emptyList()
    }

    override suspend fun searchByQuery(query: String, page: Int): List<RawStreamCandidate> {
        val skip = ((page - 1).coerceAtLeast(0)) * 20
        val movies = fetchCatalog(MediaType.MOVIE, searchQuery = query, skip = skip)
        val series = fetchCatalog(MediaType.SERIES, searchQuery = query, skip = skip)
        return (movies + series).map { summary ->
            RawStreamCandidate(
                name = "${summary.title} (${summary.year})",
                identifierOrUrl = summary.id,
                sourceId = manifest.id,
                sourceName = manifest.name
            )
        }
    }

    companion object {
        val DefaultStremioJson = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }

        /**
         * Normalizes any Stremio addon URL (`stremio://.../manifest.json` or `https://.../manifest.json`)
         * to its base HTTP(S) URL without trailing `/manifest.json` or slash.
         */
        fun normalizeBaseUrl(rawUrl: String): String {
            var cleaned = rawUrl.trim()
            if (cleaned.startsWith("stremio://", ignoreCase = true)) {
                cleaned = "https://" + cleaned.substring("stremio://".length)
            }
            if (cleaned.endsWith("/manifest.json", ignoreCase = true)) {
                cleaned = cleaned.dropLast("/manifest.json".length)
            }
            return cleaned.trimEnd('/')
        }

        fun toManifestUrl(rawUrl: String): String {
            val base = normalizeBaseUrl(rawUrl)
            return "$base/manifest.json"
        }

        suspend fun fetchAndCreate(
            httpClient: HttpClient,
            manifestOrBaseUrl: String,
            priority: Int = 100,
            json: Json = DefaultStremioJson
        ): StremioAddonClient {
            val manifestUrl = toManifestUrl(manifestOrBaseUrl)
            val response = httpClient.get(manifestUrl)
            if (!response.status.isSuccess()) {
                throw IllegalStateException("Failed to fetch Stremio manifest from $manifestUrl (HTTP ${response.status.value})")
            }
            val parsedManifest = parseManifestJson(response.bodyAsText(), json)
            return StremioAddonClient(
                httpClient = httpClient,
                baseUrl = normalizeBaseUrl(manifestOrBaseUrl),
                stremioManifest = parsedManifest,
                priority = priority,
                json = json
            )
        }

        fun parseManifestJson(rawJson: String, json: Json = DefaultStremioJson): StremioManifest =
            json.decodeFromString<StremioManifest>(rawJson)
    }
}
