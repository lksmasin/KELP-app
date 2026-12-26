package page.kelp.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import page.kelp.core.platform.gzipDecompress
import page.kelp.core.platform.localTimeZoneOffsetSecondsAt
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@Serializable
enum class LiveTvSourceType {
    M3U,
    EPG,
    XTREAM
}

@Serializable
data class LiveTvSource(
    val id: String,
    val name: String,
    val url: String,
    val isLocal: Boolean = false,
    val type: LiveTvSourceType = LiveTvSourceType.M3U,
    val username: String? = null,
    val password: String? = null,
    val enabled: Boolean = true,
    val epgUrlOverride: String? = null,
    val epgShiftMinutes: Int = 0,
    val userAgent: String? = null,
    val xtreamOutputFormat: String = "ts",
    val lastRefreshEpochMs: Long = 0L,
    val lastChannelCount: Int = 0,
    val lastEpgChannelCount: Int = 0,
    val lastError: String? = null
)

enum class LiveTvSourceSyncState {
    IDLE,
    LOADING,
    OK,
    ERROR,
    DISABLED
}

data class LiveTvSourceDiagnostics(
    val sourceId: String,
    val state: LiveTvSourceSyncState = LiveTvSourceSyncState.IDLE,
    val channelCount: Int = 0,
    val matchedEpgChannels: Int = 0,
    val programCount: Int = 0,
    val updatedAtEpochMs: Long = 0L,
    val errorMessage: String? = null
)

@Serializable
data class LiveChannelEpgChannelMeta(
    val id: String,
    val displayNames: List<String> = emptyList(),
    val iconUrl: String? = null
) {
    val primaryLabel: String
        get() = displayNames.firstOrNull()?.takeIf { it.isNotBlank() } ?: id
}

@Serializable
data class LiveChannelPreference(
    val channelKey: String,
    val isFavorite: Boolean = false,
    val favoriteOrder: Int = 0,
    val isHidden: Boolean = false,
    val lastWatchedAtMs: Long = 0L,
    val epgOverrideChannelId: String? = null,
    val epgShiftMinutes: Int = 0
)

@Serializable
data class EpgProgram(
    val channelId: String,
    val title: String,
    val description: String? = null,
    val startEpochSeconds: Long,
    val stopEpochSeconds: Long,
    val subtitle: String? = null,
    val category: String? = null,
    val iconUrl: String? = null,
    val episodeNum: String? = null,
    val rating: String? = null
) {
    fun isRunningAt(epochSeconds: Long): Boolean =
        epochSeconds in startEpochSeconds until stopEpochSeconds.coerceAtLeast(startEpochSeconds + 1L)

    fun progressAt(epochSeconds: Long): Double {
        val total = (stopEpochSeconds - startEpochSeconds).coerceAtLeast(1L)
        return ((epochSeconds - startEpochSeconds).toDouble() / total.toDouble()).coerceIn(0.0, 1.0)
    }

    val durationMinutes: Int
        get() = ((stopEpochSeconds - startEpochSeconds).coerceAtLeast(60L) / 60L).toInt()

    fun shifted(shiftSeconds: Long): EpgProgram =
        if (shiftSeconds == 0L) this
        else copy(
            startEpochSeconds = startEpochSeconds + shiftSeconds,
            stopEpochSeconds = stopEpochSeconds + shiftSeconds
        )
}

@Serializable
data class LiveChannel(
    val id: String,
    val name: String,
    val logo: String? = null,
    val url: String,
    val group: String? = null,
    val epgId: String? = null,
    val catchupType: String? = null,
    val catchupDays: Int = 0,
    val catchupSource: String? = null,
    val sourceId: String = "",
    val channelNumber: Int? = null,
    val tvgName: String? = null,
    val epgShiftMinutes: Int = 0,
    val headers: Map<String, String> = emptyMap()
) {
    val hasCatchup: Boolean
        get() = catchupDays > 0 && (!catchupType.isNullOrBlank() || !catchupSource.isNullOrBlank())

    /**
     * Stable key for storing per-channel favorites, history, hidden state, and EPG overrides
     * across playlist refreshes.
     */
    val preferenceKey: String
        get() {
            val base = (epgId?.takeIf { it.isNotBlank() } ?: XmlTvParser.normalizeChannelKey(name).ifBlank { id })
                .lowercase()
            return if (sourceId.isNotBlank()) "$sourceId::$base" else base
        }

    fun buildCatchupUrl(program: EpgProgram, nowEpochSeconds: Long): String {
        val startSec = program.startEpochSeconds
        val stopSec = program.stopEpochSeconds.coerceAtLeast(startSec + 60L)
        val durationSeconds = (stopSec - startSec).coerceAtLeast(60L)
        val durationMinutes = (durationSeconds / 60L).coerceAtLeast(1L)
        val offsetSeconds = (nowEpochSeconds - startSec).coerceAtLeast(0L)
        val utcStart = XmlTvParser.epochSecondsToUtcDateTime(startSec)
        val utcEnd = XmlTvParser.epochSecondsToUtcDateTime(stopSec)

        fun expandTemplate(template: String): String = template
            .replace("\${start}", startSec.toString())
            .replace("\${timestamp}", startSec.toString())
            .replace("{utc}", startSec.toString())
            .replace("{start}", startSec.toString())
            .replace("\${end}", stopSec.toString())
            .replace("{utcend}", stopSec.toString())
            .replace("{end}", stopSec.toString())
            .replace("\${now}", nowEpochSeconds.toString())
            .replace("{lutc}", nowEpochSeconds.toString())
            .replace("{now}", nowEpochSeconds.toString())
            .replace("\${duration}", durationSeconds.toString())
            .replace("{duration}", durationSeconds.toString())
            .replace("\${offset}", offsetSeconds.toString())
            .replace("{offset}", offsetSeconds.toString())
            .replace("\${(b)yyyyMMddHHmmss}", utcStart.compactYmdHms)
            .replace("\${(e)yyyyMMddHHmmss}", utcEnd.compactYmdHms)
            .replace("{Y}", utcStart.yearStr)
            .replace("{m}", utcStart.monthStr)
            .replace("{d}", utcStart.dayStr)
            .replace("{H}", utcStart.hourStr)
            .replace("{M}", utcStart.minuteStr)
            .replace("{S}", utcStart.secondStr)

        val srcTemplate = catchupSource
        if (!srcTemplate.isNullOrBlank()) {
            val resolved = expandTemplate(srcTemplate.trim())
            return when {
                resolved.startsWith("http://", ignoreCase = true) ||
                    resolved.startsWith("https://", ignoreCase = true) -> resolved
                resolved.startsWith("?") -> url.substringBefore("?") + resolved
                resolved.startsWith("&") -> if (url.contains("?")) "$url$resolved" else "${url}?${resolved.removePrefix("&")}"
                else -> if (url.contains("?")) "$url&$resolved" else "$url?$resolved"
            }
        }

        val typeLower = catchupType?.trim()?.lowercase().orEmpty()
        when (typeLower) {
            "append", "shift", "default" -> {
                val separator = if (url.contains("?")) "&" else "?"
                return "${url}${separator}utc=$startSec&lutc=$nowEpochSeconds"
            }
            "flussonic", "flussonic-hls", "flussonic-ts", "fs" -> {
                val baseNoQuery = url.substringBefore("?")
                val query = url.substringAfter("?", "")
                val qSuffix = if (query.isNotEmpty()) "?$query" else ""
                val rewritten = when {
                    baseNoQuery.endsWith("/index.m3u8", ignoreCase = true) ->
                        baseNoQuery.dropLast("/index.m3u8".length) + "/archive-$startSec-$durationSeconds.m3u8"
                    baseNoQuery.endsWith("/mono.m3u8", ignoreCase = true) ->
                        baseNoQuery.dropLast("/mono.m3u8".length) + "/archive-$startSec-$durationSeconds.m3u8"
                    baseNoQuery.endsWith("/mpegts", ignoreCase = true) ->
                        baseNoQuery.dropLast("/mpegts".length) + "/timeshift_abs-$startSec.ts"
                    baseNoQuery.endsWith(".m3u8", ignoreCase = true) ->
                        baseNoQuery.substringBeforeLast("/") + "/archive-$startSec-$durationSeconds.m3u8"
                    else -> "$baseNoQuery/timeshift_abs-$startSec.ts"
                }
                return "$rewritten$qSuffix"
            }
            "xtream" -> {
                val regex = Regex("""^(https?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/([^.?/]+)(?:\.(\w+))?(?:\?.*)?$""")
                val match = regex.find(url)
                if (match != null) {
                    val (host, user, pass, streamId, extRaw) = match.destructured
                    val ext = extRaw.ifBlank { "ts" }
                    val xtreamStart = utcStart.xtreamTimeshiftFormat
                    return "$host/timeshift/$user/$pass/$durationMinutes/$xtreamStart/$streamId.$ext"
                }
            }
        }
        return url
    }
}

object M3uParser {
    private val attrRegex = Regex("""([a-zA-Z0-9_-]+)="([^"]*)"""")

    /**
     * Extracts all `url-tvg`, `x-tvg-url`, or `tvg-url` entries from the `#EXTM3U` header if present.
     */
    fun extractHeaderEpgUrls(content: String): List<String> {
        val cleaned = content.removePrefix("\uFEFF")
        val firstLine = cleaned.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return emptyList()
        if (!firstLine.startsWith("#EXTM3U", ignoreCase = true)) return emptyList()
        val attrs = mutableMapOf<String, String>()
        attrRegex.findAll(firstLine).forEach { match ->
            attrs[match.groupValues[1].lowercase()] = match.groupValues[2]
        }
        val raw = attrs["url-tvg"] ?: attrs["x-tvg-url"] ?: attrs["tvg-url"] ?: return emptyList()
        return raw
            .split(',', ';', ' ')
            .map { it.trim() }
            .filter { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
            .distinct()
    }

    /**
     * Extracts the first `url-tvg` or `x-tvg-url` from the `#EXTM3U` header if present.
     */
    fun extractHeaderEpgUrl(content: String): String? = extractHeaderEpgUrls(content).firstOrNull()

    /**
     * Extracts optional `tvg-shift` (in hours, may be decimal like `1.5` or `-2`) from `#EXTM3U` header.
     */
    fun extractHeaderShiftMinutes(content: String): Int {
        val cleaned = content.removePrefix("\uFEFF")
        val firstLine = cleaned.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return 0
        if (!firstLine.startsWith("#EXTM3U", ignoreCase = true)) return 0
        val attrs = mutableMapOf<String, String>()
        attrRegex.findAll(firstLine).forEach { match ->
            attrs[match.groupValues[1].lowercase()] = match.groupValues[2]
        }
        val hours = attrs["tvg-shift"]?.trim()?.replace(',', '.')?.toDoubleOrNull() ?: return 0
        return (hours * 60.0).toInt().coerceIn(-720, 720)
    }

    fun parse(
        content: String,
        sourceId: String = "",
        defaultUserAgent: String? = null
    ): List<LiveChannel> {
        val cleaned = content.removePrefix("\uFEFF")
        val headerShiftMin = extractHeaderShiftMinutes(cleaned)
        val channels = mutableListOf<LiveChannel>()
        val usedIds = mutableMapOf<String, Int>()
        val lines = cleaned.lines().map { it.trim() }.filter { it.isNotEmpty() }
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                val attrs = mutableMapOf<String, String>()
                attrRegex.findAll(line).forEach { match ->
                    attrs[match.groupValues[1].lowercase()] = match.groupValues[2]
                }
                val displayName = extractExtInfDisplayName(line)
                var extGrpName: String? = null
                val extraHeaders = mutableMapOf<String, String>()
                if (!defaultUserAgent.isNullOrBlank()) {
                    extraHeaders["User-Agent"] = defaultUserAgent.trim()
                }

                var rawStreamUrl = ""
                var j = i + 1
                while (j < lines.size) {
                    val nextLine = lines[j]
                    when {
                        nextLine.startsWith("#EXTINF:", ignoreCase = true) -> {
                            j--
                            break
                        }
                        nextLine.startsWith("#EXTGRP:", ignoreCase = true) -> {
                            extGrpName = nextLine.substringAfter(':').trim().takeIf { it.isNotBlank() }
                        }
                        nextLine.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                            val opt = nextLine.substringAfter(':').trim()
                            val key = opt.substringBefore('=').trim().lowercase()
                            val value = opt.substringAfter('=', "").trim()
                            if (value.isNotEmpty()) {
                                when (key) {
                                    "http-user-agent" -> extraHeaders["User-Agent"] = value
                                    "http-referrer", "http-referer" -> extraHeaders["Referer"] = value
                                    "http-origin" -> extraHeaders["Origin"] = value
                                }
                            }
                        }
                        nextLine.startsWith("#KODIPROP:", ignoreCase = true) -> {
                            val opt = nextLine.substringAfter(':').trim()
                            val key = opt.substringBefore('=').trim().lowercase()
                            val value = opt.substringAfter('=', "").trim()
                            if (key == "inputstream.adaptive.stream_headers" && value.isNotEmpty()) {
                                parsePipeHeaderString(value, extraHeaders)
                            }
                        }
                        !nextLine.startsWith("#") -> {
                            rawStreamUrl = nextLine
                            break
                        }
                    }
                    j++
                }
                if (rawStreamUrl.isNotEmpty()) {
                    val (cleanUrl, pipeHeaders) = splitUrlAndPipeHeaders(rawStreamUrl)
                    extraHeaders.putAll(pipeHeaders)

                    val strings = page.kelp.core.i18n.KelpI18n.current
                    val tvgName = attrs["tvg-name"]?.trim()?.takeIf { it.isNotBlank() }
                    val name = displayName.ifEmpty { tvgName ?: strings.liveTvUnknownChannel }
                    val epgId = attrs["tvg-id"]?.trim()?.takeIf { it.isNotBlank() }
                    val baseId = epgId ?: "ch_${channels.size}_${name.hashCode()}"
                    val dupCount = (usedIds[baseId] ?: 0) + 1
                    usedIds[baseId] = dupCount
                    val uniqueId = if (dupCount == 1) baseId else "${baseId}__$dupCount"

                    val catchupDays = attrs["catchup-days"]?.toIntOrNull()
                        ?: attrs["tvg-rec"]?.toIntOrNull()
                        ?: attrs["timeshift"]?.toIntOrNull()
                        ?: 0
                    val channelNumber = attrs["tvg-chno"]?.trim()?.toIntOrNull()
                        ?: attrs["chno"]?.trim()?.toIntOrNull()
                        ?: attrs["channel-number"]?.trim()?.toIntOrNull()
                    val channelShiftHours = attrs["tvg-shift"]?.trim()?.replace(',', '.')?.toDoubleOrNull()
                    val shiftMinutes = channelShiftHours?.let { (it * 60.0).toInt().coerceIn(-720, 720) } ?: headerShiftMin
                    val groupName = attrs["group-title"]?.trim()?.takeIf { it.isNotBlank() }
                        ?: extGrpName
                        ?: strings.liveTvOtherGroup

                    channels += LiveChannel(
                        id = uniqueId,
                        name = name,
                        logo = attrs["tvg-logo"]?.trim()?.takeIf { it.isNotBlank() },
                        url = cleanUrl,
                        group = groupName,
                        epgId = epgId,
                        catchupType = attrs["catchup"]?.trim()?.takeIf { it.isNotBlank() },
                        catchupDays = catchupDays,
                        catchupSource = attrs["catchup-source"]?.trim()?.takeIf { it.isNotBlank() },
                        sourceId = sourceId,
                        channelNumber = channelNumber,
                        tvgName = tvgName,
                        epgShiftMinutes = shiftMinutes,
                        headers = extraHeaders.toMap()
                    )
                    i = j
                }
            }
            i++
        }
        return channels
    }

    private fun extractExtInfDisplayName(extInfLine: String): String {
        // Find the last comma that is NOT inside double-quoted attribute values
        var inQuotes = false
        var lastComma = -1
        for (idx in extInfLine.indices) {
            when (extInfLine[idx]) {
                '"' -> inQuotes = !inQuotes
                ',' -> if (!inQuotes) lastComma = idx
            }
        }
        return if (lastComma >= 0 && lastComma < extInfLine.lastIndex) {
            extInfLine.substring(lastComma + 1).trim()
        } else {
            ""
        }
    }

    private fun splitUrlAndPipeHeaders(rawUrl: String): Pair<String, Map<String, String>> {
        val pipeIdx = rawUrl.indexOf('|')
        if (pipeIdx <= 0) return rawUrl to emptyMap()
        val urlPart = rawUrl.substring(0, pipeIdx).trim()
        val headerPart = rawUrl.substring(pipeIdx + 1).trim()
        val parsed = mutableMapOf<String, String>()
        parsePipeHeaderString(headerPart, parsed)
        return urlPart to parsed
    }

    private fun parsePipeHeaderString(raw: String, out: MutableMap<String, String>) {
        raw.split('&').forEach { pair ->
            val eqIdx = pair.indexOf('=')
            if (eqIdx > 0 && eqIdx < pair.lastIndex) {
                val k = pair.substring(0, eqIdx).trim()
                val v = decodeUrlComponentBasic(pair.substring(eqIdx + 1).trim())
                if (k.isNotEmpty() && v.isNotEmpty()) {
                    val canonicalKey = when (k.lowercase()) {
                        "user-agent", "useragent" -> "User-Agent"
                        "referer", "referrer" -> "Referer"
                        "origin" -> "Origin"
                        "cookie" -> "Cookie"
                        else -> k
                    }
                    out[canonicalKey] = v
                }
            }
        }
    }

    private fun decodeUrlComponentBasic(input: String): String {
        if (!input.contains('%') && !input.contains('+')) return input
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c == '%' && i + 2 < input.length) {
                val hex = input.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex != null) {
                    sb.append(hex.toChar())
                    i += 3
                    continue
                }
            } else if (c == '+') {
                sb.append(' ')
                i++
                continue
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }
}

/**
 * Parser for Xtream Codes API (`player_api.php`) categories, live streams, and short EPG listings.
 */
object XtreamCodesParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun normalizeServerBaseUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().removeSuffix("/")
        return if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    fun parseCategoriesJson(rawJson: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        runCatching {
            val array = json.parseToJsonElement(rawJson) as? JsonArray ?: return emptyMap()
            for (element in array) {
                val obj = element as? JsonObject ?: continue
                val id = obj["category_id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: continue
                val name = obj["category_name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: continue
                result[id] = name
            }
        }
        return result
    }

    fun parseLiveStreamsJson(
        rawJson: String,
        serverBaseUrl: String,
        username: String,
        password: String,
        categoriesById: Map<String, String>,
        sourceId: String = "",
        outputExtension: String = "ts",
        defaultUserAgent: String? = null
    ): List<LiveChannel> {
        val base = normalizeServerBaseUrl(serverBaseUrl)
        val ext = outputExtension.trim().lowercase().removePrefix(".").takeIf { it == "m3u8" || it == "ts" } ?: "ts"
        val headers = defaultUserAgent?.trim()?.takeIf { it.isNotBlank() }?.let { mapOf("User-Agent" to it) } ?: emptyMap()
        val channels = mutableListOf<LiveChannel>()
        runCatching {
            val array = json.parseToJsonElement(rawJson) as? JsonArray ?: return emptyList()
            for (element in array) {
                val obj = element.jsonObject
                val streamId = obj["stream_id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: continue
                val strings = page.kelp.core.i18n.KelpI18n.current
                val name = obj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: strings.liveTvChannelNumber(streamId)
                val icon = obj["stream_icon"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                val epgChannelId = obj["epg_channel_id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                val catId = obj["category_id"]?.jsonPrimitive?.contentOrNull
                val groupName = (catId?.let { categoriesById[it] })?.takeIf { it.isNotBlank() } ?: strings.liveTvTitle
                val tvArchive = obj["tv_archive"]?.jsonPrimitive?.intOrNull ?: 0
                val tvArchiveDuration = obj["tv_archive_duration"]?.jsonPrimitive?.intOrNull ?: 0
                val num = obj["num"]?.jsonPrimitive?.intOrNull

                val streamUrl = "$base/live/$username/$password/$streamId.$ext"
                val idPrefix = if (sourceId.isNotBlank()) "${sourceId}_" else ""
                channels += LiveChannel(
                    id = "${idPrefix}xtream_${streamId}",
                    name = name,
                    logo = icon,
                    url = streamUrl,
                    group = groupName,
                    epgId = epgChannelId ?: streamId,
                    catchupType = if (tvArchive == 1 && tvArchiveDuration > 0) "xtream" else null,
                    catchupDays = if (tvArchive == 1) tvArchiveDuration else 0,
                    sourceId = sourceId,
                    channelNumber = num,
                    tvgName = name,
                    headers = headers
                )
            }
        }
        return channels
    }

    /**
     * Parses Xtream `player_api.php?action=get_short_epg&stream_id=...` response as a fast fallback
     * when full XMLTV is absent or doesn't include a channel.
     */
    @OptIn(ExperimentalEncodingApi::class)
    fun parseShortEpgJson(rawJson: String, channelId: String): List<EpgProgram> {
        val result = mutableListOf<EpgProgram>()
        runCatching {
            val root = json.parseToJsonElement(rawJson) as? JsonObject ?: return emptyList()
            val listings = root["epg_listings"] as? JsonArray ?: return emptyList()
            for (el in listings) {
                val obj = el as? JsonObject ?: continue
                val startSec = obj["start_timestamp"]?.jsonPrimitive?.longOrNull?.takeIf { it > 0L }
                    ?: obj["start_timestamp"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()?.takeIf { it > 0L }
                    ?: obj["start"]?.jsonPrimitive?.contentOrNull?.let { parseIsoOrSpaceDateTimeToEpoch(it) }
                    ?: continue
                val stopSec = obj["stop_timestamp"]?.jsonPrimitive?.longOrNull?.takeIf { it > startSec }
                    ?: obj["stop_timestamp"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()?.takeIf { it > startSec }
                    ?: obj["end"]?.jsonPrimitive?.contentOrNull?.let { parseIsoOrSpaceDateTimeToEpoch(it) }?.takeIf { it > startSec }
                    ?: (startSec + 3600L)
                val rawTitle = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val rawDesc = obj["description"]?.jsonPrimitive?.contentOrNull
                val title = decodeMaybeBase64(rawTitle).trim()
                if (title.isEmpty()) continue
                val desc = rawDesc?.let { decodeMaybeBase64(it).trim() }?.takeIf { it.isNotEmpty() }
                result += EpgProgram(
                    channelId = channelId,
                    title = title,
                    description = desc,
                    startEpochSeconds = startSec,
                    stopEpochSeconds = stopSec.coerceAtLeast(startSec + 60L)
                )
            }
        }
        return result.sortedBy { it.startEpochSeconds }
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun decodeMaybeBase64(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        // Xtream short EPG encodes title/description as Base64 UTF-8
        val looksBase64 = trimmed.length >= 4 && trimmed.length % 4 == 0 &&
            trimmed.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '/' || it == '=' }
        if (!looksBase64) return trimmed
        return runCatching {
            val decoded = Base64.decode(trimmed).decodeToString()
            if (decoded.any { it.code in 0..8 || it.code == 0xFFFD }) trimmed else decoded
        }.getOrDefault(trimmed)
    }

    private fun parseIsoOrSpaceDateTimeToEpoch(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val compact = trimmed
            .replace("-", "")
            .replace(":", "")
            .replace("T", "")
            .replace(" ", "")
        return XmlTvParser.parseXmlTvTimestampToEpochSeconds(compact)
    }
}

/**
 * Fast, single-pass streaming XMLTV EPG parser with `.xml.gz` support, full numeric entity decoding,
 * complete timezone handling (`+0100`, `+01:00`, `Z`, bare local), rich metadata extraction
 * (`<sub-title>`, `<category>`, `<icon>`, `<episode-num>`, `<rating>`), and fuzzy channel matching.
 */
object XmlTvParser {
    private val attrRegex = Regex("""([a-zA-Z0-9_:-]+)\s*=\s*"([^"]*)"""")
    private val singleQuoteAttrRegex = Regex("""([a-zA-Z0-9_:-]+)\s*=\s*'([^']*)'""")
    private val numericEntityRegex = Regex("""&#(x[0-9a-fA-F]+|\d+);""")
    private val bracketTagRegex = Regex("""(\[[^\]]*]|\([^)]*\)|\|[^|]*\|)""")
    private val prefixRegionRegex = Regex("""^(cz\s*/\s*sk|sk\s*/\s*cz|czsk|skcz|cz|sk|en|de|pl|hu|at|uk|us|eu)\s*[:|\-]\s*""", RegexOption.IGNORE_CASE)
    private val trailingQualityTokenRegex = Regex(
        """(?:\s+|[-_./|])(uhd|4k|fhd|fullhd|1080p|720p|hd|sd|hevc|h265|h\.265|h264|h\.264|50fps|60fps|25fps|raw|vip|backup|bak|cz|sk|tv|czsk|skcz)$""",
        RegexOption.IGNORE_CASE
    )
    private val nonAlphaNumRegex = Regex("""[^a-z0-9]""")

    data class UtcDateTime(
        val year: Int,
        val month: Int,
        val day: Int,
        val hour: Int,
        val minute: Int,
        val second: Int
    ) {
        val yearStr: String get() = year.toString().padStart(4, '0')
        val monthStr: String get() = month.toString().padStart(2, '0')
        val dayStr: String get() = day.toString().padStart(2, '0')
        val hourStr: String get() = hour.toString().padStart(2, '0')
        val minuteStr: String get() = minute.toString().padStart(2, '0')
        val secondStr: String get() = second.toString().padStart(2, '0')
        val compactYmdHms: String get() = "$yearStr$monthStr$dayStr$hourStr$minuteStr$secondStr"
        val xtreamTimeshiftFormat: String get() = "$yearStr-$monthStr-$dayStr:$hourStr-$minuteStr"
    }

    data class ParsedXmlTv(
        val programsByChannelKey: Map<String, List<EpgProgram>>,
        val aliasToChannelId: Map<String, String>,
        val channelsMeta: List<LiveChannelEpgChannelMeta> = emptyList(),
        val normalizedKeyToChannelId: Map<String, String> = emptyMap(),
        val channelIconsByKey: Map<String, String> = emptyMap()
    )

    fun isGzipBytes(bytes: ByteArray): Boolean =
        bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()

    /**
     * Decodes raw XMLTV bytes, transparently decompressing `.xml.gz` (GZIP) payloads and stripping UTF-8 BOM.
     */
    fun decodeXmlTvBytes(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val raw = if (isGzipBytes(bytes)) {
            runCatching { gzipDecompress(bytes) }.getOrDefault(bytes)
        } else {
            bytes
        }
        return raw.decodeToString().removePrefix("\uFEFF")
    }

    /**
     * Normalizes a channel name or EPG ID for resilient cross-source matching:
     * strips Czech/Slovak/European diacritics, bracketed region tags (`[CZ]`, `(SK)`),
     * quality suffixes (`HD`, `FHD`, `4K`, `HEVC`, `.cz`), and punctuation.
     */
    fun normalizeChannelKey(raw: String): String {
        if (raw.isBlank()) return ""
        var s = stripDiacritics(raw.trim()).lowercase()
        s = bracketTagRegex.replace(s, " ").trim()
        s = prefixRegionRegex.replace(s, "").trim()
        s = s.replace("&", "and").replace("+", "plus")
        // Strip repeated trailing quality / country tokens (e.g. "ČT1 HD CZ 50fps" -> "ct1")
        var guard = 0
        while (guard < 6) {
            val next = trailingQualityTokenRegex.replace(s.trim(), "").trim()
            if (next == s || next.isEmpty()) break
            s = next
            guard++
        }
        return nonAlphaNumRegex.replace(s, "")
    }

    internal fun formatEpisodeNumValue(system: String, value: String): String? {
        val clean = value.trim()
        if (clean.isEmpty()) return null
        return when (system.trim().lowercase()) {
            "xmltv_ns" -> {
                val parts = clean.split('.')
                val season = parts.getOrNull(0)?.substringBefore('/')?.trim()?.toIntOrNull()?.plus(1)
                val episode = parts.getOrNull(1)?.substringBefore('/')?.trim()?.toIntOrNull()?.plus(1)
                when {
                    season != null && episode != null -> "S${season.toString().padStart(2, '0')}E${episode.toString().padStart(2, '0')}"
                    episode != null -> "E${episode.toString().padStart(2, '0')}"
                    else -> null
                }
            }
            "onscreen" -> clean
            else -> clean
        }
    }

    /**
     * Streaming accumulator used by platform pull parsers (Android XmlPullParser / JVM StAX)
     * so 50-300 MB XMLTV feeds are parsed in constant memory without loading the document as a String.
     */
    class XmlTvStreamAccumulator(
        preferredLang: String = "cs",
        private val allowedNormalizedKeys: Set<String>? = null,
        private val minStopEpochSec: Long? = null,
        private val maxStartEpochSec: Long? = null
    ) {
        val langShort: String = preferredLang.trim().lowercase().substringBefore('-').ifBlank { "cs" }
        private val aliasMap = mutableMapOf<String, String>()
        private val normalizedMap = mutableMapOf<String, String>()
        private val iconsMap = mutableMapOf<String, String>()
        private val channelsMetaList = mutableListOf<LiveChannelEpgChannelMeta>()
        private val allowedChannelIds = if (allowedNormalizedKeys != null) mutableSetOf<String>() else null
        private val rawProgramsByChannel = mutableMapOf<String, MutableList<RawProgrammeEntry>>()
        var acceptedProgramCount: Int = 0
            private set

        fun onChannel(chId: String, displayNames: List<String>, iconUrl: String?) {
            val cleanId = chId.trim()
            if (cleanId.isEmpty()) return
            channelsMetaList += LiveChannelEpgChannelMeta(
                id = cleanId,
                displayNames = displayNames,
                iconUrl = iconUrl
            )
            val chIdLower = cleanId.lowercase()
            val chIdNorm = normalizeChannelKey(cleanId)
            aliasMap[chIdLower] = cleanId
            if (chIdNorm.isNotEmpty()) normalizedMap.putIfAbsent(chIdNorm, cleanId)
            if (!iconUrl.isNullOrBlank()) {
                iconsMap[cleanId] = iconUrl
                iconsMap[chIdLower] = iconUrl
                if (chIdNorm.isNotEmpty()) iconsMap.putIfAbsent(chIdNorm, iconUrl)
            }
            var matchesAllowed = allowedNormalizedKeys == null ||
                chIdLower in allowedNormalizedKeys ||
                (chIdNorm.isNotEmpty() && chIdNorm in allowedNormalizedKeys)

            for (dn in displayNames) {
                val dnLower = dn.lowercase()
                val dnNorm = normalizeChannelKey(dn)
                aliasMap.putIfAbsent(dnLower, cleanId)
                if (dnNorm.isNotEmpty()) normalizedMap.putIfAbsent(dnNorm, cleanId)
                if (!iconUrl.isNullOrBlank()) {
                    iconsMap.putIfAbsent(dnLower, iconUrl)
                    if (dnNorm.isNotEmpty()) iconsMap.putIfAbsent(dnNorm, iconUrl)
                }
                if (!matchesAllowed && allowedNormalizedKeys != null) {
                    if (dnLower in allowedNormalizedKeys || (dnNorm.isNotEmpty() && dnNorm in allowedNormalizedKeys)) {
                        matchesAllowed = true
                    }
                }
            }
            if (matchesAllowed && allowedChannelIds != null) {
                allowedChannelIds += cleanId
            }
        }

        fun shouldAcceptProgrammeChannel(channelId: String): Boolean {
            if (allowedNormalizedKeys == null) return true
            if (allowedChannelIds != null && channelId in allowedChannelIds) return true
            val lower = channelId.lowercase()
            if (lower in allowedNormalizedKeys) return true
            val norm = normalizeChannelKey(channelId)
            return norm.isNotEmpty() && norm in allowedNormalizedKeys
        }

        fun onProgramme(
            channelId: String,
            startRaw: String?,
            stopRaw: String?,
            title: String?,
            subtitle: String?,
            description: String?,
            category: String?,
            iconUrl: String?,
            episodeNum: String?,
            rating: String?
        ) {
            val cleanCh = channelId.trim()
            val cleanTitle = title?.trim().orEmpty()
            if (cleanCh.isEmpty() || cleanTitle.isEmpty() || startRaw.isNullOrBlank()) return
            if (!shouldAcceptProgrammeChannel(cleanCh)) return
            val startSec = parseXmlTvTimestampToEpochSeconds(startRaw) ?: return
            val stopSec = stopRaw?.let { parseXmlTvTimestampToEpochSeconds(it) }
            if (maxStartEpochSec != null && startSec > maxStartEpochSec) return
            if (minStopEpochSec != null && stopSec != null && stopSec < minStopEpochSec) return
            rawProgramsByChannel.getOrPut(cleanCh) { mutableListOf() }.add(
                RawProgrammeEntry(
                    channelId = cleanCh,
                    title = cleanTitle,
                    subtitle = subtitle?.trim()?.takeIf { it.isNotEmpty() },
                    description = description?.trim()?.takeIf { it.isNotEmpty() },
                    category = category?.trim()?.takeIf { it.isNotEmpty() },
                    iconUrl = iconUrl?.trim()?.takeIf {
                        it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
                    },
                    episodeNum = episodeNum?.trim()?.takeIf { it.isNotEmpty() },
                    rating = rating?.trim()?.takeIf { it.isNotEmpty() },
                    startEpochSeconds = startSec,
                    stopEpochSeconds = stopSec
                )
            )
            acceptedProgramCount++
        }

        fun build(): ParsedXmlTv {
            val sortedMap = mutableMapOf<String, List<EpgProgram>>()
            for ((chKey, rawList) in rawProgramsByChannel) {
                rawList.sortBy { it.startEpochSeconds }
                val resolved = ArrayList<EpgProgram>(rawList.size)
                for (i in rawList.indices) {
                    val entry = rawList[i]
                    val inferredStop = entry.stopEpochSeconds
                        ?: rawList.getOrNull(i + 1)?.startEpochSeconds?.takeIf { it > entry.startEpochSeconds }
                        ?: (entry.startEpochSeconds + 3600L)
                    if (minStopEpochSec != null && inferredStop < minStopEpochSec) continue
                    resolved += EpgProgram(
                        channelId = entry.channelId,
                        title = entry.title,
                        description = entry.description,
                        startEpochSeconds = entry.startEpochSeconds,
                        stopEpochSeconds = inferredStop.coerceAtLeast(entry.startEpochSeconds + 60L),
                        subtitle = entry.subtitle,
                        category = entry.category,
                        iconUrl = entry.iconUrl,
                        episodeNum = entry.episodeNum,
                        rating = entry.rating
                    )
                }
                if (resolved.isNotEmpty()) {
                    sortedMap[chKey] = resolved
                }
            }
            return ParsedXmlTv(
                programsByChannelKey = sortedMap,
                aliasToChannelId = aliasMap,
                channelsMeta = channelsMetaList,
                normalizedKeyToChannelId = normalizedMap,
                channelIconsByKey = iconsMap
            )
        }
    }

    fun parse(
        xmlContent: String,
        preferredLang: String = "cs",
        allowedNormalizedKeys: Set<String>? = null,
        minStopEpochSec: Long? = null,
        maxStartEpochSec: Long? = null
    ): ParsedXmlTv {
        val text = xmlContent.removePrefix("\uFEFF")
        val len = text.length
        if (len == 0) {
            return ParsedXmlTv(emptyMap(), emptyMap())
        }

        val aliasMap = mutableMapOf<String, String>()
        val normalizedMap = mutableMapOf<String, String>()
        val iconsMap = mutableMapOf<String, String>()
        val channelsMetaList = mutableListOf<LiveChannelEpgChannelMeta>()
        val allowedChannelIds = if (allowedNormalizedKeys != null) mutableSetOf<String>() else null

        // Pass 1: Scan <channel ...>...</channel> blocks in single linear pass
        var pos = 0
        while (pos < len) {
            val startIdx = indexOfTagIgnoreCase(text, "<channel", pos)
            if (startIdx < 0) break
            val openEnd = text.indexOf('>', startIdx + 8)
            if (openEnd < 0) break

            val isSelfClosing = openEnd > startIdx && text[openEnd - 1] == '/'
            val openAttrs = text.substring(startIdx + 8, if (isSelfClosing) openEnd - 1 else openEnd)
            val attrs = parseAttributes(openAttrs)
            val chId = attrs["id"]?.let { decodeXmlEntities(it.trim()) }.orEmpty()

            val body: String
            if (isSelfClosing) {
                body = ""
                pos = openEnd + 1
            } else {
                val closeIdx = indexOfIgnoreCase(text, "</channel>", openEnd + 1)
                if (closeIdx < 0) break
                body = text.substring(openEnd + 1, closeIdx)
                pos = closeIdx + 10
            }

            if (chId.isNotEmpty()) {
                val displayNames = extractAllElementTexts(body, "display-name")
                val iconUrl = extractIconSrc(body)
                channelsMetaList += LiveChannelEpgChannelMeta(
                    id = chId,
                    displayNames = displayNames,
                    iconUrl = iconUrl
                )

                val chIdLower = chId.lowercase()
                val chIdNorm = normalizeChannelKey(chId)
                aliasMap[chIdLower] = chId
                if (chIdNorm.isNotEmpty()) {
                    normalizedMap.putIfAbsent(chIdNorm, chId)
                }
                if (!iconUrl.isNullOrBlank()) {
                    iconsMap[chId] = iconUrl
                    iconsMap[chIdLower] = iconUrl
                    if (chIdNorm.isNotEmpty()) iconsMap.putIfAbsent(chIdNorm, iconUrl)
                }

                var matchesAllowed = allowedNormalizedKeys == null ||
                    chIdLower in allowedNormalizedKeys ||
                    (chIdNorm.isNotEmpty() && chIdNorm in allowedNormalizedKeys)

                for (dn in displayNames) {
                    val dnLower = dn.lowercase()
                    val dnNorm = normalizeChannelKey(dn)
                    aliasMap.putIfAbsent(dnLower, chId)
                    if (dnNorm.isNotEmpty()) {
                        normalizedMap.putIfAbsent(dnNorm, chId)
                    }
                    if (!iconUrl.isNullOrBlank()) {
                        iconsMap.putIfAbsent(dnLower, iconUrl)
                        if (dnNorm.isNotEmpty()) iconsMap.putIfAbsent(dnNorm, iconUrl)
                    }
                    if (!matchesAllowed && allowedNormalizedKeys != null) {
                        if (dnLower in allowedNormalizedKeys || (dnNorm.isNotEmpty() && dnNorm in allowedNormalizedKeys)) {
                            matchesAllowed = true
                        }
                    }
                }
                if (matchesAllowed && allowedChannelIds != null) {
                    allowedChannelIds += chId
                }
            }
        }

        // Pass 2: Scan <programme ...>...</programme> blocks in single linear pass
        val rawProgramsByChannel = mutableMapOf<String, MutableList<RawProgrammeEntry>>()
        val langShort = preferredLang.trim().lowercase().substringBefore('-').ifBlank { "cs" }
        pos = 0
        while (pos < len) {
            val startIdx = indexOfTagIgnoreCase(text, "<programme", pos)
            if (startIdx < 0) break
            val openEnd = text.indexOf('>', startIdx + 10)
            if (openEnd < 0) break

            val isSelfClosing = openEnd > startIdx && text[openEnd - 1] == '/'
            val openAttrs = text.substring(startIdx + 10, if (isSelfClosing) openEnd - 1 else openEnd)
            val body: String
            if (isSelfClosing) {
                body = ""
                pos = openEnd + 1
            } else {
                val closeIdx = indexOfIgnoreCase(text, "</programme>", openEnd + 1)
                if (closeIdx < 0) break
                body = text.substring(openEnd + 1, closeIdx)
                pos = closeIdx + 12
            }

            val attrs = parseAttributes(openAttrs)
            val channelId = attrs["channel"]?.let { decodeXmlEntities(it.trim()) }?.takeIf { it.isNotEmpty() } ?: continue

            if (allowedNormalizedKeys != null && allowedChannelIds != null) {
                if (channelId !in allowedChannelIds) {
                    val chLower = channelId.lowercase()
                    val chNorm = normalizeChannelKey(channelId)
                    if (chLower !in allowedNormalizedKeys && chNorm !in allowedNormalizedKeys) {
                        continue
                    }
                }
            }

            val startRaw = attrs["start"] ?: continue
            val startSec = parseXmlTvTimestampToEpochSeconds(startRaw) ?: continue
            val stopSec = attrs["stop"]?.let { parseXmlTvTimestampToEpochSeconds(it) }

            if (maxStartEpochSec != null && startSec > maxStartEpochSec) continue
            if (minStopEpochSec != null && stopSec != null && stopSec < minStopEpochSec) continue

            val title = extractPreferredLocalizedText(body, "title", langShort)?.takeIf { it.isNotEmpty() } ?: continue
            val subtitle = extractPreferredLocalizedText(body, "sub-title", langShort)?.takeIf { it.isNotEmpty() }
            val desc = extractPreferredLocalizedText(body, "desc", langShort)?.takeIf { it.isNotEmpty() }
            val category = extractPreferredLocalizedText(body, "category", langShort)?.takeIf { it.isNotEmpty() }
            val iconUrl = extractIconSrc(body)
            val episodeNum = extractEpisodeNum(body)
            val rating = extractRatingValue(body)

            rawProgramsByChannel.getOrPut(channelId) { mutableListOf() }.add(
                RawProgrammeEntry(
                    channelId = channelId,
                    title = title,
                    subtitle = subtitle,
                    description = desc,
                    category = category,
                    iconUrl = iconUrl,
                    episodeNum = episodeNum,
                    rating = rating,
                    startEpochSeconds = startSec,
                    stopEpochSeconds = stopSec
                )
            )
        }

        // Resolve missing stop times from next programme's start time and sort cleanly
        val sortedMap = mutableMapOf<String, List<EpgProgram>>()
        for ((chKey, rawList) in rawProgramsByChannel) {
            rawList.sortBy { it.startEpochSeconds }
            val resolved = ArrayList<EpgProgram>(rawList.size)
            for (i in rawList.indices) {
                val entry = rawList[i]
                val inferredStop = entry.stopEpochSeconds
                    ?: rawList.getOrNull(i + 1)?.startEpochSeconds?.takeIf { it > entry.startEpochSeconds }
                    ?: (entry.startEpochSeconds + 3600L)
                if (minStopEpochSec != null && inferredStop < minStopEpochSec) continue
                resolved += EpgProgram(
                    channelId = entry.channelId,
                    title = entry.title,
                    description = entry.description,
                    startEpochSeconds = entry.startEpochSeconds,
                    stopEpochSeconds = inferredStop.coerceAtLeast(entry.startEpochSeconds + 60L),
                    subtitle = entry.subtitle,
                    category = entry.category,
                    iconUrl = entry.iconUrl,
                    episodeNum = entry.episodeNum,
                    rating = entry.rating
                )
            }
            if (resolved.isNotEmpty()) {
                sortedMap[chKey] = resolved
            }
        }

        return ParsedXmlTv(
            programsByChannelKey = sortedMap,
            aliasToChannelId = aliasMap,
            channelsMeta = channelsMetaList,
            normalizedKeyToChannelId = normalizedMap,
            channelIconsByKey = iconsMap
        )
    }

    private data class RawProgrammeEntry(
        val channelId: String,
        val title: String,
        val subtitle: String?,
        val description: String?,
        val category: String?,
        val iconUrl: String?,
        val episodeNum: String?,
        val rating: String?,
        val startEpochSeconds: Long,
        val stopEpochSeconds: Long?
    )

    /**
     * Backwards-compatible EPG lookup using exact + normalized fallback.
     */
    fun findProgramsForChannel(
        channel: LiveChannel,
        epgByChannel: Map<String, List<EpgProgram>>
    ): List<EpgProgram> = findProgramsForChannel(
        channel = channel,
        epgByChannel = epgByChannel,
        aliasToChannelId = emptyMap(),
        overrideEpgChannelId = null,
        extraShiftMinutes = 0
    )

    /**
     * Full multi-tier channel ↔ EPG matcher supporting manual overrides, exact IDs, XMLTV aliases,
     * diacritic/quality-stripped normalized keys, and combined channel + source + user time shifts.
     */
    fun findProgramsForChannel(
        channel: LiveChannel,
        epgByChannel: Map<String, List<EpgProgram>>,
        aliasToChannelId: Map<String, String> = emptyMap(),
        overrideEpgChannelId: String? = null,
        extraShiftMinutes: Int = 0
    ): List<EpgProgram> {
        if (epgByChannel.isEmpty()) return emptyList()

        fun lookupDirect(key: String?): List<EpgProgram>? {
            val clean = key?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            epgByChannel[clean]?.takeIf { it.isNotEmpty() }?.let { return it }
            val lower = clean.lowercase()
            epgByChannel[lower]?.takeIf { it.isNotEmpty() }?.let { return it }
            aliasToChannelId[lower]?.let { target ->
                epgByChannel[target]?.takeIf { it.isNotEmpty() }?.let { return it }
                epgByChannel[target.lowercase()]?.takeIf { it.isNotEmpty() }?.let { return it }
            }
            val norm = normalizeChannelKey(clean)
            if (norm.isNotEmpty()) {
                epgByChannel[norm]?.takeIf { it.isNotEmpty() }?.let { return it }
                aliasToChannelId[norm]?.let { target ->
                    epgByChannel[target]?.takeIf { it.isNotEmpty() }?.let { return it }
                    epgByChannel[target.lowercase()]?.takeIf { it.isNotEmpty() }?.let { return it }
                }
            }
            return null
        }

        val rawPrograms = lookupDirect(overrideEpgChannelId)
            ?: lookupDirect(channel.epgId)
            ?: lookupDirect(channel.id)
            ?: lookupDirect(channel.tvgName)
            ?: lookupDirect(channel.name)
            ?: return emptyList()

        val totalShiftSec = (channel.epgShiftMinutes + extraShiftMinutes) * 60L
        return if (totalShiftSec == 0L) rawPrograms else rawPrograms.map { it.shifted(totalShiftSec) }
    }

    /**
     * Converts XMLTV timestamp formats (`YYYYMMDDHHMMSS +0100`, `YYYYMMDDHHMMSS +01:00`,
     * `YYYYMMDDHHMMSS Z`, `YYYYMMDDHHMMSS UTC`, or bare local `YYYYMMDDHHMMSS`) to UTC epoch seconds.
     */
    fun parseXmlTvTimestampToEpochSeconds(raw: String): Long? {
        val trimmed = raw.trim()
        val digits = trimmed.takeWhile { it.isDigit() }
        if (digits.length < 12) return null

        val year = digits.substring(0, 4).toIntOrNull() ?: return null
        val month = digits.substring(4, 6).toIntOrNull() ?: return null
        val day = digits.substring(6, 8).toIntOrNull() ?: return null
        val hour = digits.substring(8, 10).toIntOrNull() ?: return null
        val minute = digits.substring(10, 12).toIntOrNull() ?: return null
        val second = if (digits.length >= 14) digits.substring(12, 14).toIntOrNull() ?: 0 else 0

        if (month !in 1..12 || day !in 1..31 || hour !in 0..24 || minute !in 0..59 || second !in 0..60) {
            return null
        }

        val daysSinceEpoch = daysFromCivil(year, month, day)
        var utcSeconds = daysSinceEpoch * 86_400L + hour * 3600L + minute * 60L + second

        val rest = trimmed.substring(digits.length).trim()
        when {
            rest.isEmpty() -> {
                // Bare XMLTV timestamp without zone: interpret in device local timezone
                val localOffset = localTimeZoneOffsetSecondsAt(utcSeconds)
                utcSeconds -= localOffset
            }
            rest.equals("Z", ignoreCase = true) || rest.equals("UTC", ignoreCase = true) || rest.equals("GMT", ignoreCase = true) -> {
                // Already UTC
            }
            rest[0] == '+' || rest[0] == '-' -> {
                val sign = if (rest[0] == '+') 1 else -1
                val tzDigits = rest.substring(1).filter { it.isDigit() }
                val tzHours = tzDigits.take(2).toIntOrNull() ?: 0
                val tzMinutes = if (tzDigits.length >= 4) tzDigits.substring(2, 4).toIntOrNull() ?: 0 else 0
                val offsetSeconds = sign * (tzHours * 3600L + tzMinutes * 60L)
                utcSeconds -= offsetSeconds
            }
        }
        return utcSeconds
    }

    /**
     * Inverse of [daysFromCivil]: converts UTC epoch seconds into civil UTC date/time fields.
     */
    fun epochSecondsToUtcDateTime(epochSeconds: Long): UtcDateTime {
        val days = floorDiv(epochSeconds, 86_400L)
        val secsOfDay = (epochSeconds - days * 86_400L).toInt()
        val z = days + 719_468L
        val era = (if (z >= 0L) z else z - 146_096L) / 146_097L
        val doe = z - era * 146_097L
        val yoe = (doe - doe / 1460L + doe / 36524L - doe / 146_096L) / 365L
        val y = yoe + era * 400L
        val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
        val mp = (5L * doy + 2L) / 153L
        val d = doy - (153L * mp + 2L) / 5L + 1L
        val m = mp + (if (mp < 10L) 3L else -9L)
        val finalYear = (y + if (m <= 2L) 1L else 0L).toInt()
        val hour = secsOfDay / 3600
        val minute = (secsOfDay % 3600) / 60
        val second = secsOfDay % 60
        return UtcDateTime(finalYear, m.toInt(), d.toInt(), hour, minute, second)
    }

    private fun floorDiv(a: Long, b: Long): Long {
        var q = a / b
        if ((a xor b) < 0L && q * b != a) q--
        return q
    }

    /**
     * Howard Hinnant's civil-to-days algorithm (days since 1970-01-01 UTC).
     */
    private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
        val y = (if (month <= 2) year - 1 else year).toLong()
        val era = if (y >= 0) y / 400 else (y - 399) / 400
        val yoe = y - era * 400
        val m = month.toLong()
        val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }

    private fun parseAttributes(attrText: String): Map<String, String> {
        if (attrText.isBlank()) return emptyMap()
        val attrs = mutableMapOf<String, String>()
        attrRegex.findAll(attrText).forEach { m ->
            attrs[m.groupValues[1].lowercase()] = m.groupValues[2]
        }
        if (attrText.contains('\'')) {
            singleQuoteAttrRegex.findAll(attrText).forEach { m ->
                attrs.putIfAbsent(m.groupValues[1].lowercase(), m.groupValues[2])
            }
        }
        return attrs
    }

    private fun indexOfTagIgnoreCase(text: String, tagPrefix: String, fromIndex: Int): Int {
        var idx = fromIndex
        val len = text.length
        val tagLen = tagPrefix.length
        while (idx < len) {
            val found = indexOfIgnoreCase(text, tagPrefix, idx)
            if (found < 0) return -1
            val after = found + tagLen
            if (after >= len) return -1
            val ch = text[after]
            if (ch == ' ' || ch == '\t' || ch == '\n' || ch == '\r' || ch == '>' || ch == '/') {
                return found
            }
            idx = found + 1
        }
        return -1
    }

    private fun indexOfIgnoreCase(text: String, needle: String, fromIndex: Int): Int =
        text.indexOf(needle, startIndex = fromIndex, ignoreCase = true)

    private fun extractAllElementTexts(body: String, tagName: String): List<String> {
        val results = mutableListOf<String>()
        val openNeedle = "<$tagName"
        val closeNeedle = "</$tagName>"
        var pos = 0
        while (pos < body.length) {
            val start = indexOfTagIgnoreCase(body, openNeedle, pos)
            if (start < 0) break
            val openEnd = body.indexOf('>', start + openNeedle.length)
            if (openEnd < 0) break
            if (body[openEnd - 1] == '/') {
                pos = openEnd + 1
                continue
            }
            val close = indexOfIgnoreCase(body, closeNeedle, openEnd + 1)
            if (close < 0) break
            val content = decodeXmlEntities(body.substring(openEnd + 1, close).trim())
            if (content.isNotEmpty()) results += content
            pos = close + closeNeedle.length
        }
        return results
    }

    private fun extractPreferredLocalizedText(body: String, tagName: String, preferredLang: String): String? {
        val openNeedle = "<$tagName"
        val closeNeedle = "</$tagName>"
        var firstFound: String? = null
        var pos = 0
        while (pos < body.length) {
            val start = indexOfTagIgnoreCase(body, openNeedle, pos)
            if (start < 0) break
            val openEnd = body.indexOf('>', start + openNeedle.length)
            if (openEnd < 0) break
            if (body[openEnd - 1] == '/') {
                pos = openEnd + 1
                continue
            }
            val close = indexOfIgnoreCase(body, closeNeedle, openEnd + 1)
            if (close < 0) break
            val content = decodeXmlEntities(body.substring(openEnd + 1, close).trim())
            if (content.isNotEmpty()) {
                val attrText = body.substring(start + openNeedle.length, openEnd)
                val lang = parseAttributes(attrText)["lang"]?.lowercase()?.substringBefore('-')
                if (lang == preferredLang) return content
                if (firstFound == null) firstFound = content
            }
            pos = close + closeNeedle.length
        }
        return firstFound
    }

    private fun extractIconSrc(body: String): String? {
        val start = indexOfTagIgnoreCase(body, "<icon", 0)
        if (start < 0) return null
        val end = body.indexOf('>', start + 5)
        if (end < 0) return null
        val attrs = parseAttributes(body.substring(start + 5, end))
        return attrs["src"]?.let { decodeXmlEntities(it.trim()) }?.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        }
    }

    private fun extractEpisodeNum(body: String): String? {
        val openNeedle = "<episode-num"
        val closeNeedle = "</episode-num>"
        var pos = 0
        var fallback: String? = null
        while (pos < body.length) {
            val start = indexOfTagIgnoreCase(body, openNeedle, pos)
            if (start < 0) break
            val openEnd = body.indexOf('>', start + openNeedle.length)
            if (openEnd < 0) break
            val close = indexOfIgnoreCase(body, closeNeedle, openEnd + 1)
            if (close < 0) break
            val attrs = parseAttributes(body.substring(start + openNeedle.length, openEnd))
            val system = attrs["system"]?.lowercase().orEmpty()
            val value = decodeXmlEntities(body.substring(openEnd + 1, close).trim())
            pos = close + closeNeedle.length
            if (value.isEmpty()) continue
            if (system == "xmltv_ns") {
                val parts = value.split('.')
                val season = parts.getOrNull(0)?.substringBefore('/')?.trim()?.toIntOrNull()?.plus(1)
                val episode = parts.getOrNull(1)?.substringBefore('/')?.trim()?.toIntOrNull()?.plus(1)
                if (season != null && episode != null) {
                    return "S${season.toString().padStart(2, '0')}E${episode.toString().padStart(2, '0')}"
                } else if (episode != null) {
                    return "E${episode.toString().padStart(2, '0')}"
                }
            } else if (system == "onscreen") {
                return value
            } else if (fallback == null) {
                fallback = value
            }
        }
        return fallback
    }

    private fun extractRatingValue(body: String): String? {
        val start = indexOfTagIgnoreCase(body, "<rating", 0)
        if (start < 0) return null
        val close = indexOfIgnoreCase(body, "</rating>", start + 7)
        if (close < 0) return null
        val inner = body.substring(start, close)
        return extractAllElementTexts(inner, "value").firstOrNull()?.takeIf { it.isNotBlank() }
    }

    internal fun decodeXmlEntities(input: String): String {
        if (!input.contains('&') && !input.contains("<![CDATA[")) return input
        var out = input
            .replace("<![CDATA[", "")
            .replace("]]>", "")
            .replace("&nbsp;", " ")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
        if (out.contains("&#")) {
            out = numericEntityRegex.replace(out) { m ->
                val raw = m.groupValues[1]
                val codePoint = if (raw.startsWith("x", ignoreCase = true)) {
                    raw.substring(1).toIntOrNull(16)
                } else {
                    raw.toIntOrNull(10)
                }
                if (codePoint != null && codePoint in 1..0xFFFF) {
                    if (codePoint == 160) " " else codePoint.toChar().toString()
                } else {
                    m.value
                }
            }
        }
        return out.replace("&amp;", "&")
    }

    private fun stripDiacritics(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                'á', 'à', 'â', 'ä', 'ã', 'å', 'ā', 'ă', 'ą' -> sb.append('a')
                'Á', 'À', 'Â', 'Ä', 'Ã', 'Å', 'Ā', 'Ă', 'Ą' -> sb.append('A')
                'č', 'ć', 'ç', 'ĉ' -> sb.append('c')
                'Č', 'Ć', 'Ç', 'Ĉ' -> sb.append('C')
                'ď', 'đ' -> sb.append('d')
                'Ď', 'Đ' -> sb.append('D')
                'é', 'ě', 'è', 'ê', 'ë', 'ē', 'ę' -> sb.append('e')
                'É', 'Ě', 'È', 'Ê', 'Ë', 'Ē', 'Ę' -> sb.append('E')
                'í', 'ì', 'î', 'ï', 'ī' -> sb.append('i')
                'Í', 'Ì', 'Î', 'Ï', 'Ī' -> sb.append('I')
                'ĺ', 'ľ', 'ł' -> sb.append('l')
                'Ĺ', 'Ľ', 'Ł' -> sb.append('L')
                'ň', 'ń', 'ñ' -> sb.append('n')
                'Ň', 'Ń', 'Ñ' -> sb.append('N')
                'ó', 'ô', 'ö', 'ò', 'õ', 'ő', 'ø', 'ō' -> sb.append('o')
                'Ó', 'Ô', 'Ö', 'Ò', 'Õ', 'Ő', 'Ø', 'Ō' -> sb.append('O')
                'ř', 'ŕ' -> sb.append('r')
                'Ř', 'Ŕ' -> sb.append('R')
                'š', 'ś', 'ş', 'ŝ' -> sb.append('s')
                'Š', 'Ś', 'Ş', 'Ŝ' -> sb.append('S')
                'ť', 'ţ' -> sb.append('t')
                'Ť', 'Ţ' -> sb.append('T')
                'ú', 'ů', 'ü', 'ù', 'û', 'ű', 'ū' -> sb.append('u')
                'Ú', 'Ů', 'Ü', 'Ù', 'Û', 'Ű', 'Ū' -> sb.append('U')
                'ý', 'ÿ' -> sb.append('y')
                'Ý', 'Ÿ' -> sb.append('Y')
                'ž', 'ź', 'ż' -> sb.append('z')
                'Ž', 'Ź', 'Ż' -> sb.append('Z')
                'ß' -> sb.append("ss")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
