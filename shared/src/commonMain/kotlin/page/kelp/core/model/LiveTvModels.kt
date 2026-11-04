package page.kelp.core.model

import kotlinx.serialization.Serializable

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
        epochSeconds in startEpochSeconds..stopEpochSeconds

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
                    val name = displayName.ifEmpty { attrs["tvg-name"] ?: "Neznámý kanál" }
                    val id = attrs["tvg-id"]?.takeIf { it.isNotBlank() } ?: "ch_${channels.size}_${name.hashCode()}"
                    val catchupDays = attrs["catchup-days"]?.toIntOrNull()
                        ?: attrs["tvg-rec"]?.toIntOrNull()
                        ?: 0
                    channels += LiveChannel(
                        id = id,
                        name = name,
                        logo = attrs["tvg-logo"]?.takeIf { it.isNotBlank() },
                        url = streamUrl,
                        group = attrs["group-title"]?.takeIf { it.isNotBlank() } ?: "Ostatní",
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
