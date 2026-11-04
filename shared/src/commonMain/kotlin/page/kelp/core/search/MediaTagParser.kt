package page.kelp.core.search

import kotlinx.serialization.Serializable

@Serializable
data class MediaTags(
    val resolution: String = "?",
    val quality: String = "?",
    val codecs: String = "?",
    val language: String = "?"
) {
    val isHdr: Boolean
        get() {
            val upper = codecs.uppercase()
            return upper.contains("HDR") || upper.contains("DV") || upper.contains("VISION") || upper.contains("HLG")
        }

    fun formattedQualityLabel(): String =
        listOf(resolution, quality, codecs).filter { it != "?" && it.isNotBlank() }.joinToString(" ")
}

object MediaTagParser {

    private val RESOLUTION_REGEX = Regex(
        """(?:\b(2160p|1080p|720p|480p|4320p)\b|\b(4k)\b|\b(UHD)\b|\b(FHD)\b|\b(HD)\b)""",
        RegexOption.IGNORE_CASE
    )

    private val QUALITY_REGEX = Regex(
        """(WEB[- ]?(?:DL|Rip)|Blu[- ]?Ray|BD(?:Rip|Remux)?|DVDRip|DVD|HDRip|CAM|HDCAM|TS|HDTS|SATRip|TVRip|WEB|Remux|BRRip)""",
        RegexOption.IGNORE_CASE
    )

    private val CODEC_REGEX = Regex(
        """(HEVC|H\.265|H265|x265|AV1|H\.264|H264|x264|VP9|MPEG-2|MPEG2|VC-1|VC1)""",
        RegexOption.IGNORE_CASE
    )

    private val BIT_DEPTH_REGEX = Regex("""(8bit|10bit|12bit)""", RegexOption.IGNORE_CASE)

    private val HDR_REGEX = Regex("""(HDR10\+?|HDR|HLG|Dolby[ .-]?Vision|\bDV\b)""", RegexOption.IGNORE_CASE)

    private val AUDIO_REGEX = Regex(
        """(Atmos|TrueHD|DTS[- ]?HD|DTS|DDP|\bDD\b|EAC3|AC3|AAC|FLAC|MP3|2\.0|5\.1|7\.1)""",
        RegexOption.IGNORE_CASE
    )

    private val LANG_REGEX = Regex(
        """(\bCZ(?:SUB|SUBS|TITULKY|DAB|DABING|DUB|DUBB?ED)?\b|\bCZE?\b|\bCESKY\b|\bSK(?:SUB|SUBS|TITULKY|DAB|DABING|DUB|DUBB?ED)?\b|\bSLOVAK\b|\bEN(?:G|GLISH)?(?:SUB|SUBS|DUB|DUBB?ED)?\b|\bMULTI\b|\bPL\b|\bDE\b|\bES\b|\bIT\b)""",
        RegexOption.IGNORE_CASE
    )

    fun parse(filenameOrTitle: String): MediaTags {
        val rawRes = RESOLUTION_REGEX.find(filenameOrTitle)?.value.orEmpty()
        val rawQual = QUALITY_REGEX.find(filenameOrTitle)?.value.orEmpty()

        val codecTokens = mutableListOf<String>()
        CODEC_REGEX.findAll(filenameOrTitle).forEach { codecTokens.add(it.value) }
        BIT_DEPTH_REGEX.findAll(filenameOrTitle).forEach { codecTokens.add(it.value) }
        HDR_REGEX.findAll(filenameOrTitle).forEach { codecTokens.add(it.value) }
        AUDIO_REGEX.findAll(filenameOrTitle).forEach { codecTokens.add(it.value) }

        val seenUpper = mutableSetOf<String>()
        val codecsJoined = codecTokens.filter { seenUpper.add(it.uppercase()) }.joinToString(" ")

        val rawLangs = LANG_REGEX.findAll(filenameOrTitle).map { it.value.uppercase() }.toList()

        val resolution = normalizeResolution(rawRes)
        val quality = normalizeQuality(rawQual)
        val language = composeLanguages(rawLangs)

        return MediaTags(
            resolution = resolution.ifEmpty { "?" },
            quality = quality.ifEmpty { "?" },
            codecs = codecsJoined.ifEmpty { "?" },
            language = language.ifEmpty { "?" }
        )
    }

    fun resolutionRank(resolution: String): Int {
        val r = resolution.lowercase()
        return when {
            r.contains("4320") || r.contains("8k") -> 5
            r.contains("2160") || r.contains("4k") -> 4
            r.contains("1080") -> 3
            r.contains("720") -> 2
            r.contains("480") -> 1
            else -> 0
        }
    }

    private fun normalizeResolution(raw: String): String = when (raw.uppercase()) {
        "UHD", "4K" -> "2160p"
        "FHD" -> "1080p"
        "HD" -> "720p"
        else -> raw.lowercase()
    }

    private fun normalizeQuality(raw: String): String {
        val cleaned = raw.uppercase().replace("-", "").replace(" ", "")
        return when {
            cleaned.startsWith("WEBRIP") -> "WEBRip"
            cleaned.startsWith("WEBDL") || cleaned == "WEB" -> "WEB-DL"
            cleaned.startsWith("BLURAY") || cleaned.startsWith("BRRIP") -> "BluRay"
            cleaned.startsWith("BDREMUX") || cleaned.startsWith("REMUX") -> "Remux"
            cleaned.startsWith("BDRIP") -> "BDRip"
            cleaned.startsWith("DVDRIP") || cleaned == "DVD" -> "DVDRip"
            cleaned.startsWith("HDRIP") -> "HDRip"
            cleaned == "CAM" || cleaned == "HDCAM" -> cleaned
            cleaned == "TS" || cleaned == "HDTS" -> cleaned
            cleaned.endsWith("RIP") -> cleaned
            else -> ""
        }
    }

    private fun composeLanguages(tokens: List<String>): String {
        if (tokens.isEmpty()) return ""
        if (tokens.any { it.contains("MULTI") }) return "MULTI"

        fun baseCode(token: String): String = when {
            token.contains("CZ") || token.contains("CES") -> "CZ"
            token.contains("SK") || token.contains("SLOVAK") -> "SK"
            token.contains("EN") -> "EN"
            token.contains("PL") -> "PL"
            token.contains("DE") -> "DE"
            token.contains("ES") -> "ES"
            token.contains("IT") -> "IT"
            else -> token
        }

        fun isSub(token: String): Boolean = token.contains("SUB") || token.contains("TITULKY")

        fun sortKey(code: String): String = when (code) {
            "CZ" -> "0CZ"
            "SK" -> "1SK"
            "EN" -> "2EN"
            else -> "9$code"
        }

        val audio = linkedSetOf<String>()
        val subs = linkedSetOf<String>()
        for (token in tokens) {
            val code = baseCode(token)
            if (code.isEmpty()) continue
            if (isSub(token)) subs.add(code) else audio.add(code)
        }

        val audioList = audio.sortedBy { sortKey(it) }
        val subsOnly = (subs - audio).sortedBy { sortKey(it) }

        if (audioList.isNotEmpty()) {
            val base = audioList.joinToString("+")
            return if (subsOnly.isNotEmpty()) {
                "$base+${subsOnly.joinToString("+") { "${it}sub" }}"
            } else {
                base
            }
        }
        if (subsOnly.isNotEmpty()) {
            return subsOnly.joinToString("+") { "${it}sub" }
        }
        return tokens.distinct().take(3).joinToString("+")
    }
}
