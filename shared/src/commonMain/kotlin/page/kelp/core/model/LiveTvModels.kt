package page.kelp.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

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
    val password: String? = null
)

@Serializable
data class EpgProgram(
    val channelId: String,
    val title: String,
    val description: String? = null,
    val startEpochSeconds: Long,
    val stopEpochSeconds: Long
) {
    fun isRunningAt(epochSeconds: Long): Boolean =
        epochSeconds in startEpochSeconds until stopEpochSeconds.coerceAtLeast(startEpochSeconds + 1L)

    fun progressAt(epochSeconds: Long): Double {
        val total = (stopEpochSeconds - startEpochSeconds).coerceAtLeast(1L)
        return ((epochSeconds - startEpochSeconds).toDouble() / total.toDouble()).coerceIn(0.0, 1.0)
    }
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
    val catchupSource: String? = null
) {
    val hasCatchup: Boolean
        get() = catchupDays > 0 && (!catchupType.isNullOrBlank() || !catchupSource.isNullOrBlank())

    fun buildCatchupUrl(program: EpgProgram, nowEpochSeconds: Long): String {
        val durationSeconds = (program.stopEpochSeconds - program.startEpochSeconds).coerceAtLeast(60L)
        val durationMinutes = (durationSeconds / 60L).coerceAtLeast(1L)

        val srcTemplate = catchupSource
        if (!srcTemplate.isNullOrBlank()) {
            val resolved = srcTemplate
                .replace("{utc}", program.startEpochSeconds.toString())
                .replace("{lutc}", nowEpochSeconds.toString())
                .replace("{duration}", durationSeconds.toString())
            return when {
                resolved.startsWith("http://") || resolved.startsWith("https://") -> resolved
                resolved.startsWith("?") -> url.substringBefore("?") + resolved
                else -> if (url.contains("?")) "$url&$resolved" else "$url?$resolved"
            }
        }

        if (catchupType.equals("append", ignoreCase = true) ||
            catchupType.equals("shift", ignoreCase = true)
        ) {
            val separator = if (url.contains("?")) "&" else "?"
            return "${url}${separator}utc=${program.startEpochSeconds}&lutc=$nowEpochSeconds"
        }

        if (catchupType.equals("xtream", ignoreCase = true)) {
            val regex = Regex("""^(https?://[^/]+)/live/([^/]+)/([^/]+)/([^.]+)\.(\w+)$""")
            val match = regex.find(url)
            if (match != null) {
                val (host, user, pass, streamId, ext) = match.destructured
                return "$host/timeshift/$user/$pass/$durationMinutes/${program.startEpochSeconds}/$streamId.$ext"
            }
        }
        return url
    }
}

object M3uParser {
    private val attrRegex = Regex("""([a-zA-Z0-9_-]+)="([^"]*)"""")

    /**
     * Extracts `url-tvg` or `x-tvg-url` from the `#EXTM3U` header if present.
     */
    fun extractHeaderEpgUrl(content: String): String? {
        val firstLine = content.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        if (!firstLine.startsWith("#EXTM3U", ignoreCase = true)) return null
        val attrs = mutableMapOf<String, String>()
        attrRegex.findAll(firstLine).forEach { match ->
            attrs[match.groupValues[1].lowercase()] = match.groupValues[2]
        }
        return (attrs["url-tvg"] ?: attrs["x-tvg-url"] ?: attrs["tvg-url"])
            ?.split(",")
            ?.map { it.trim() }
            ?.firstOrNull { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
    }

    fun parse(content: String): List<LiveChannel> {
        val channels = mutableListOf<LiveChannel>()
        val lines = content.lines().map { it.trim() }.filter { it.isNotEmpty() }
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                val attrs = mutableMapOf<String, String>()
                attrRegex.findAll(line).forEach { match ->
                    attrs[match.groupValues[1].lowercase()] = match.groupValues[2]
                }
                val displayName = line.substringAfterLast(',', "").trim()
                var streamUrl = ""
                var j = i + 1
                while (j < lines.size) {
                    val nextLine = lines[j]
                    if (!nextLine.startsWith("#")) {
                        streamUrl = nextLine
                        break
                    }
                    j++
                }
                if (streamUrl.isNotEmpty()) {
                    val strings = page.kelp.core.i18n.KelpI18n.current
                    val name = displayName.ifEmpty { attrs["tvg-name"] ?: strings.liveTvUnknownChannel }
                    val id = attrs["tvg-id"]?.takeIf { it.isNotBlank() } ?: "ch_${channels.size}_${name.hashCode()}"
                    val catchupDays = attrs["catchup-days"]?.toIntOrNull()
                        ?: attrs["tvg-rec"]?.toIntOrNull()
                        ?: 0
                    channels += LiveChannel(
                        id = id,
                        name = name,
                        logo = attrs["tvg-logo"]?.takeIf { it.isNotBlank() },
                        url = streamUrl,
                        group = attrs["group-title"]?.takeIf { it.isNotBlank() } ?: strings.liveTvOtherGroup,
                        epgId = attrs["tvg-id"]?.takeIf { it.isNotBlank() },
                        catchupType = attrs["catchup"],
                        catchupDays = catchupDays,
                        catchupSource = attrs["catchup-source"]
                    )
                    i = j
                }
            }
            i++
        }
        return channels
    }
}

/**
 * Parser for Xtream Codes API (`player_api.php`) categories and live streams.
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
        categoriesById: Map<String, String>
    ): List<LiveChannel> {
        val base = normalizeServerBaseUrl(serverBaseUrl)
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

                val streamUrl = "$base/live/$username/$password/$streamId.ts"
                channels += LiveChannel(
                    id = "xtream_${streamId}",
                    name = name,
                    logo = icon,
                    url = streamUrl,
                    group = groupName,
                    epgId = epgChannelId ?: streamId,
                    catchupType = if (tvArchive == 1 && tvArchiveDuration > 0) "xtream" else null,
                    catchupDays = if (tvArchive == 1) tvArchiveDuration else 0
                )
            }
        }
        return channels
    }
}

/**
 * Lightweight, streaming-friendly XMLTV EPG parser supporting `<channel>` display-name aliases
 * and `<programme start="YYYYMMDDHHMMSS +ZZZZ" stop="..." channel="...">` entries.
 */
object XmlTvParser {
    private val channelBlockRegex = Regex("""<channel\b[^>]*id="([^"]+)"[^>]*>(.*?)</channel>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val displayNameRegex = Regex("""<display-name[^>]*>(.*?)</display-name>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val programmeBlockRegex = Regex("""<programme\b([^>]*)>(.*?)</programme>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val attrRegex = Regex("""([a-zA-Z0-9_-]+)="([^"]*)"""")
    private val titleRegex = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val descRegex = Regex("""<desc[^>]*>(.*?)</desc>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

    data class ParsedXmlTv(
        val programsByChannelKey: Map<String, List<EpgProgram>>,
        val aliasToChannelId: Map<String, String>
    )

    fun parse(xmlContent: String): ParsedXmlTv {
        val aliasMap = mutableMapOf<String, String>()
        channelBlockRegex.findAll(xmlContent).forEach { match ->
            val chId = decodeXmlEntities(match.groupValues[1].trim())
            val body = match.groupValues[2]
            if (chId.isNotEmpty()) {
                aliasMap[chId.lowercase()] = chId
                displayNameRegex.findAll(body).forEach { dnMatch ->
                    val displayName = decodeXmlEntities(dnMatch.groupValues[1].trim())
                    if (displayName.isNotEmpty()) {
                        aliasMap[displayName.lowercase()] = chId
                    }
                }
            }
        }

        val programsMap = mutableMapOf<String, MutableList<EpgProgram>>()
        programmeBlockRegex.findAll(xmlContent).forEach { match ->
            val attrText = match.groupValues[1]
            val body = match.groupValues[2]
            val attrs = mutableMapOf<String, String>()
            attrRegex.findAll(attrText).forEach { a ->
                attrs[a.groupValues[1].lowercase()] = a.groupValues[2]
            }
            val channelId = attrs["channel"]?.trim()?.takeIf { it.isNotEmpty() } ?: return@forEach
            val startRaw = attrs["start"] ?: return@forEach
            val stopRaw = attrs["stop"] ?: return@forEach
            val startSec = parseXmlTvTimestampToEpochSeconds(startRaw) ?: return@forEach
            val stopSec = parseXmlTvTimestampToEpochSeconds(stopRaw) ?: return@forEach
            val title = titleRegex.find(body)?.groupValues?.get(1)?.let { decodeXmlEntities(it.trim()) }
                ?.takeIf { it.isNotEmpty() } ?: return@forEach
            val desc = descRegex.find(body)?.groupValues?.get(1)?.let { decodeXmlEntities(it.trim()) }
                ?.takeIf { it.isNotEmpty() }

            val program = EpgProgram(
                channelId = channelId,
                title = title,
                description = desc,
                startEpochSeconds = startSec,
                stopEpochSeconds = stopSec
            )
            programsMap.getOrPut(channelId) { mutableListOf() }.add(program)
        }

        val sortedMap = programsMap.mapValues { (_, list) ->
            list.sortedBy { it.startEpochSeconds }
        }
        return ParsedXmlTv(
            programsByChannelKey = sortedMap,
            aliasToChannelId = aliasMap
        )
    }

    /**
     * Resolves the EPG program list for a [LiveChannel] using its `epgId`, `id`, or `name`.
     */
    fun findProgramsForChannel(
        channel: LiveChannel,
        epgByChannel: Map<String, List<EpgProgram>>
    ): List<EpgProgram> {
        val epgId = channel.epgId?.trim()
        if (!epgId.isNullOrEmpty()) {
            epgByChannel[epgId]?.let { return it }
            epgByChannel[epgId.lowercase()]?.let { return it }
        }
        epgByChannel[channel.id]?.let { return it }
        epgByChannel[channel.id.lowercase()]?.let { return it }
        epgByChannel[channel.name]?.let { return it }
        epgByChannel[channel.name.lowercase()]?.let { return it }
        return emptyList()
    }

    /**
     * Converts XMLTV timestamp format `YYYYMMDDHHMMSS +0100` (or `YYYYMMDDHHMMSS`) to UTC epoch seconds.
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

        val daysSinceEpoch = daysFromCivil(year, month, day)
        var utcSeconds = daysSinceEpoch * 86_400L + hour * 3600L + minute * 60L + second

        val rest = trimmed.substring(digits.length).trim()
        if (rest.length >= 5 && (rest[0] == '+' || rest[0] == '-')) {
            val sign = if (rest[0] == '+') 1 else -1
            val tzHours = rest.substring(1, 3).toIntOrNull() ?: 0
            val tzMinutes = rest.substring(3, 5).toIntOrNull() ?: 0
            val offsetSeconds = sign * (tzHours * 3600L + tzMinutes * 60L)
            utcSeconds -= offsetSeconds
        }
        return utcSeconds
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

    private fun decodeXmlEntities(input: String): String = input
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("<![CDATA[", "")
        .replace("]]>", "")
}
