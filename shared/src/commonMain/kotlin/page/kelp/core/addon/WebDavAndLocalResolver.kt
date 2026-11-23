package page.kelp.core.addon

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.decodeURLPart
import io.ktor.http.isSuccess
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.platform.scanLocalMediaDirectory
import page.kelp.core.search.QueryNormalizer
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Neutral resolver for user-provided HTTP / WebDAV servers (RFC 4918 PROPFIND & directory indexes).
 */
class WebDavMediaSourceResolver(
    private val httpClient: HttpClient,
    val serverId: String,
    val displayName: String,
    val baseUrl: String,
    override val priority: Int = 90,
    private val username: String? = null,
    private val password: String? = null,
    private val bearerToken: String? = null
) : MediaSourceResolver {

    override val manifest: AddonManifest
        get() {
            val s = page.kelp.core.i18n.KelpI18n.current
            return AddonManifest(
                id = serverId,
                name = displayName,
                version = "1.0.0",
                description = s.webDavDesc,
                protocolType = AddonProtocolType.WEBDAV,
                endpointUrl = baseUrl,
                capabilities = setOf(AddonCapability.STREAM, AddonCapability.SEARCH, AddonCapability.AUTH),
                authFields = listOf(
                    AddonAuthField("username", s.liveTvUsername, required = false),
                    AddonAuthField("password", s.liveTvPassword, isSecret = true, required = false)
                )
            )
        }

    private var activeUser: String? = username
    private var activePass: String? = password
    private var activeToken: String? = bearerToken

    override suspend fun authenticate(credentials: Map<String, String>): Boolean {
        activeUser = credentials["username"]?.takeIf { it.isNotBlank() }
        activePass = credentials["password"]?.takeIf { it.isNotBlank() }
        activeToken = credentials["token"]?.takeIf { it.isNotBlank() }
        return true
    }

    @OptIn(ExperimentalEncodingApi::class)
    override suspend fun getPlaybackHeaders(): Map<String, String> {
        val u = activeUser
        val p = activePass
        val t = activeToken
        return when {
            !t.isNullOrBlank() -> mapOf(HttpHeaders.Authorization to "Bearer $t")
            !u.isNullOrBlank() && p != null -> {
                val encoded = Base64.encode("$u:$p".encodeToByteArray())
                mapOf(HttpHeaders.Authorization to "Basic $encoded")
            }
            else -> emptyMap()
        }
    }

    override suspend fun fetchCatalog(
        type: MediaType,
        catalogId: String,
        searchQuery: String?,
        skip: Int
    ): List<MediaSummary> = emptyList()

    override suspend fun resolveStreams(
        request: StreamResolveRequest,
        normalizedQueries: List<String>
    ): List<RawStreamCandidate> {
        val entries = listRemoteEntries()
        if (entries.isEmpty()) return emptyList()

        val queriesToMatch = (normalizedQueries.ifEmpty { listOf(request.title) })
            .map { QueryNormalizer.normalizeText(it) }
            .filter { it.isNotBlank() }

        val videoEntries = entries.filter { isSupportedVideoFile(it.name) }
        val subtitleEntries = entries.filter { isSupportedSubtitleFile(it.name) }
        val headers = getPlaybackHeaders()

        return videoEntries.filter { entry ->
            val normFile = QueryNormalizer.normalizeText(entry.name)
            queriesToMatch.any { q ->
                val words = q.split(' ').filter { it.length >= 2 }
                words.isNotEmpty() && words.all { normFile.contains(it) }
            }
        }.map { entry ->
            val baseStem = entry.name.substringBeforeLast('.')
            val matchingSubs = subtitleEntries.filter {
                it.name.startsWith(baseStem, ignoreCase = true)
            }.mapIndexed { idx, sub ->
                val ext = sub.name.substringAfterLast('.', "srt").lowercase()
                ExternalSubtitleTrack(
                    id = "${serverId}_sub_$idx",
                    url = sub.fullUrl,
                    language = extractLanguageHintFromFilename(sub.name),
                    format = ext
                )
            }

            RawStreamCandidate(
                name = entry.name,
                sizeBytes = entry.sizeBytes,
                sizeLabel = StremioStream.formatByteSize(entry.sizeBytes),
                identifierOrUrl = entry.fullUrl,
                sourceId = serverId,
                sourceName = displayName,
                directUrl = entry.fullUrl,
                headers = headers,
                externalSubtitles = matchingSubs
            )
        }
    }

    override suspend fun searchByQuery(query: String, page: Int): List<RawStreamCandidate> {
        val normQuery = QueryNormalizer.normalizeText(query)
        val headers = getPlaybackHeaders()
        return listRemoteEntries()
            .filter { isSupportedVideoFile(it.name) && QueryNormalizer.normalizeText(it.name).contains(normQuery) }
            .map { entry ->
                RawStreamCandidate(
                    name = entry.name,
                    sizeBytes = entry.sizeBytes,
                    sizeLabel = StremioStream.formatByteSize(entry.sizeBytes),
                    identifierOrUrl = entry.fullUrl,
                    sourceId = serverId,
                    sourceName = displayName,
                    directUrl = entry.fullUrl,
                    headers = headers
                )
            }
    }

    internal data class WebDavEntry(
        val name: String,
        val fullUrl: String,
        val sizeBytes: Long
    )

    internal suspend fun listRemoteEntries(): List<WebDavEntry> {
        val normalizedBase = baseUrl.trimEnd('/')
        val headers = getPlaybackHeaders()
        return runCatching {
            val response = httpClient.request("$normalizedBase/") {
                method = HttpMethod("PROPFIND")
                header("Depth", "1")
                headers.forEach { (k, v) -> header(k, v) }
                contentType(ContentType.Text.Xml)
                setBody(PROPFIND_REQUEST_XML)
            }
            if (response.status.isSuccess() || response.status.value == 207) {
                parsePropfindXml(response.bodyAsText(), normalizedBase)
            } else {
                emptyList()
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        private const val PROPFIND_REQUEST_XML =
            """<?xml version="1.0" encoding="utf-8" ?><D:propfind xmlns:D="DAV:"><D:prop><D:displayname/><D:getcontentlength/></D:prop></D:propfind>"""

        private val RESPONSE_BLOCK_REGEX = Regex(
            """<(?:\w+:)?response\b[^>]*>(.*?)</(?:\w+:)?response>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val HREF_REGEX = Regex(
            """<(?:\w+:)?href\b[^>]*>(.*?)</(?:\w+:)?href>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val LENGTH_REGEX = Regex(
            """<(?:\w+:)?getcontentlength\b[^>]*>(\d+)</(?:\w+:)?getcontentlength>""",
            RegexOption.IGNORE_CASE
        )

        val VIDEO_EXTENSIONS = setOf(
            "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "mpg", "mpeg", "ts"
        )
        val SUBTITLE_EXTENSIONS = setOf("srt", "vtt", "ass", "ssa")

        fun isSupportedVideoFile(filename: String): Boolean {
            val ext = filename.substringAfterLast('.', "").lowercase()
            return ext in VIDEO_EXTENSIONS
        }

        fun isSupportedSubtitleFile(filename: String): Boolean {
            val ext = filename.substringAfterLast('.', "").lowercase()
            return ext in SUBTITLE_EXTENSIONS
        }

        fun extractLanguageHintFromFilename(filename: String): String {
            val tokens = filename.lowercase().split('.', '_', '-', ' ')
            return when {
                tokens.any { it in setOf("cz", "cs", "ces", "cze") } -> "cs"
                tokens.any { it in setOf("sk", "slk", "slo") } -> "sk"
                tokens.any { it in setOf("en", "eng") } -> "en"
                else -> "und"
            }
        }

        internal fun parsePropfindXml(xml: String, baseUrl: String): List<WebDavEntry> {
            val hostRoot = Regex("""^(https?://[^/]+)""").find(baseUrl)?.groupValues?.get(1) ?: baseUrl
            return RESPONSE_BLOCK_REGEX.findAll(xml).mapNotNull { blockMatch ->
                val block = blockMatch.groupValues[1]
                val rawHref = HREF_REGEX.find(block)?.groupValues?.get(1)?.trim() ?: return@mapNotNull null
                if (rawHref.endsWith("/")) return@mapNotNull null
                val decodedPath = runCatching { rawHref.decodeURLPart() }.getOrDefault(rawHref)
                val filename = decodedPath.substringAfterLast('/').takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val size = LENGTH_REGEX.find(block)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                val fullUrl = when {
                    rawHref.startsWith("http://") || rawHref.startsWith("https://") -> rawHref
                    rawHref.startsWith("/") -> "$hostRoot$rawHref"
                    else -> "${baseUrl.trimEnd('/')}/$rawHref"
                }
                WebDavEntry(name = filename, fullUrl = fullUrl, sizeBytes = size)
            }.toList()
        }
    }
}

/**
 * Resolver for local directories and external USB / NAS mounted drives.
 */
class LocalDiskMediaSourceResolver(
    val sourceId: String = "local_disk",
    val displayName: String = page.kelp.core.i18n.KelpI18n.current.localStorageName,
    var directoryPaths: List<String>,
    override val priority: Int = 110
) : MediaSourceResolver {

    override val manifest: AddonManifest
        get() = AddonManifest(
            id = sourceId,
            name = displayName,
            version = "1.0.0",
            description = page.kelp.core.i18n.KelpI18n.current.localStorageDesc,
            protocolType = AddonProtocolType.LOCAL_DISK,
            endpointUrl = directoryPaths.firstOrNull().orEmpty(),
            capabilities = setOf(AddonCapability.STREAM, AddonCapability.SEARCH, AddonCapability.SUBTITLES)
        )

    override suspend fun fetchCatalog(
        type: MediaType,
        catalogId: String,
        searchQuery: String?,
        skip: Int
    ): List<MediaSummary> = emptyList()

    override suspend fun resolveStreams(
        request: StreamResolveRequest,
        normalizedQueries: List<String>
    ): List<RawStreamCandidate> {
        val allExtensions = WebDavMediaSourceResolver.VIDEO_EXTENSIONS + WebDavMediaSourceResolver.SUBTITLE_EXTENSIONS
        val allFiles = directoryPaths.flatMap { path ->
            scanLocalMediaDirectory(path, allExtensions, maxDepth = 5)
        }
        if (allFiles.isEmpty()) return emptyList()

        val videoFiles = allFiles.filter { WebDavMediaSourceResolver.isSupportedVideoFile(it.name) }
        val subtitleFiles = allFiles.filter { WebDavMediaSourceResolver.isSupportedSubtitleFile(it.name) }

        val queries = (normalizedQueries.ifEmpty { listOf(request.title) })
            .map { QueryNormalizer.normalizeText(it) }
            .filter { it.isNotBlank() }

        return videoFiles.filter { file ->
            val normName = QueryNormalizer.normalizeText(file.name)
            queries.any { q ->
                val words = q.split(' ').filter { it.length >= 2 }
                words.isNotEmpty() && words.all { normName.contains(it) }
            }
        }.map { video ->
            val stem = video.name.substringBeforeLast('.')
            val companionSubs = subtitleFiles.filter { sub ->
                sub.parentDirPath == video.parentDirPath &&
                    sub.name.startsWith(stem, ignoreCase = true)
            }.mapIndexed { idx, sub ->
                val ext = sub.name.substringAfterLast('.', "srt").lowercase()
                ExternalSubtitleTrack(
                    id = "${sourceId}_sub_$idx",
                    url = "file://${sub.absolutePath}",
                    language = WebDavMediaSourceResolver.extractLanguageHintFromFilename(sub.name),
                    format = ext
                )
            }

            RawStreamCandidate(
                name = video.name,
                sizeBytes = video.sizeBytes,
                sizeLabel = StremioStream.formatByteSize(video.sizeBytes),
                identifierOrUrl = "file://${video.absolutePath}",
                sourceId = sourceId,
                sourceName = displayName,
                directUrl = "file://${video.absolutePath}",
                externalSubtitles = companionSubs
            )
        }
    }

    override suspend fun searchByQuery(query: String, page: Int): List<RawStreamCandidate> {
        val normQuery = QueryNormalizer.normalizeText(query)
        return directoryPaths.flatMap { path ->
            scanLocalMediaDirectory(path, WebDavMediaSourceResolver.VIDEO_EXTENSIONS, maxDepth = 5)
        }.filter { file ->
            QueryNormalizer.normalizeText(file.name).contains(normQuery)
        }.map { video ->
            RawStreamCandidate(
                name = video.name,
                sizeBytes = video.sizeBytes,
                sizeLabel = StremioStream.formatByteSize(video.sizeBytes),
                identifierOrUrl = "file://${video.absolutePath}",
                sourceId = sourceId,
                sourceName = displayName,
                directUrl = "file://${video.absolutePath}"
            )
        }
    }
}
