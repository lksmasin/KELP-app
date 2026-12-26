package page.kelp.core.search

import kotlinx.serialization.Serializable
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.KelpStrings
import kotlin.math.roundToInt

@Serializable
enum class StreamSourceTier(
    val rank: Int,
    val badgeLabel: String,
    val isLowQualityCam: Boolean = false
) {
    REMUX(rank = 7, badgeLabel = "REMUX"),
    BLURAY(rank = 6, badgeLabel = "BluRay"),
    WEB_DL(rank = 5, badgeLabel = "WEB-DL"),
    WEB_RIP(rank = 4, badgeLabel = "WEBRip"),
    BDRIP(rank = 4, badgeLabel = "BDRip"),
    HDTV(rank = 3, badgeLabel = "HDTV"),
    DVDRIP(rank = 2, badgeLabel = "DVDRip"),
    UNKNOWN(rank = 0, badgeLabel = ""),
    CAM_TS(rank = -5, badgeLabel = "CAM", isLowQualityCam = true)
}

@Serializable
enum class StreamSortMode {
    RECOMMENDED,
    ADDON_ORDER,
    RESOLUTION,
    LANGUAGE,
    SIZE_DESC,
    SIZE_ASC;

    fun localizedLabel(strings: KelpStrings = KelpI18n.current): String = when (this) {
        RECOMMENDED -> strings.streamSortRecommended
        ADDON_ORDER -> strings.streamSortAddonOrder
        RESOLUTION -> strings.streamSortResolution
        LANGUAGE -> strings.streamSortLanguage
        SIZE_DESC -> strings.streamSortSizeDesc
        SIZE_ASC -> strings.streamSortSizeAsc
    }

    val label: String
        get() = localizedLabel()
}

@Serializable
enum class StreamQuickFilter {
    ALL,
    CZ_DUB,
    CZ_SK,
    UHD_4K,
    FHD_1080P,
    HDR_DV;

    fun localizedLabel(strings: KelpStrings = KelpI18n.current): String = when (this) {
        ALL -> strings.streamFilterAll
        CZ_DUB -> strings.streamFilterCzDub
        CZ_SK -> strings.streamFilterCzSk
        UHD_4K -> strings.streamFilter4k
        FHD_1080P -> strings.streamFilter1080p
        HDR_DV -> strings.streamFilterHdrDv
    }

    val label: String
        get() = localizedLabel()

    fun matches(tags: MediaTags, isOfflineCopy: Boolean = false): Boolean {
        if (isOfflineCopy) return true
        return when (this) {
            ALL -> true
            CZ_DUB -> tags.hasCzAudio
            CZ_SK -> tags.hasCzOrSkAudio || tags.hasCzOrSkSubtitles
            UHD_4K -> tags.resolutionRank >= 5
            FHD_1080P -> tags.resolutionRank == 3
            HDR_DV -> tags.isHdr
        }
    }
}

@Serializable
data class MediaTags(
    val resolution: String = "?",
    val quality: String = "?",
    val codecs: String = "?",
    val language: String = "?",
    val sourceTier: StreamSourceTier = StreamSourceTier.UNKNOWN,
    val sourceDisplayLabel: String = "",
    val videoCodec: String = "",
    val bitDepth: String = "",
    val hdrTags: List<String> = emptyList(),
    val audioCodec: String = "",
    val audioChannels: String = "",
    val audioLanguages: List<String> = emptyList(),
    val subtitleLanguages: List<String> = emptyList(),
    val isMultiLanguage: Boolean = false,
    val isDualAudio: Boolean = false,
    val editions: List<String> = emptyList(),
    val is3D: Boolean = false,
    val container: String = ""
) {
    val resolutionRank: Int
        get() = MediaTagParser.resolutionRank(resolution)

    val shortResolutionLabel: String
        get() = when {
            resolution.contains("4320") -> "8K"
            resolution.contains("2160") -> "4K"
            resolution.contains("1440") -> "2K"
            resolution.contains("1080") -> "1080p"
            resolution.contains("720") -> "720p"
            resolution.contains("576") || resolution.contains("480") || resolution.contains("360") -> "SD"
            else -> "?"
        }

    val isHdr: Boolean
        get() = hdrTags.isNotEmpty() || run {
            val upper = codecs.uppercase()
            upper.contains("HDR") || upper.contains("DOLBY VISION") || upper.contains("HLG")
        }

    val isDolbyVision: Boolean
        get() = hdrTags.any { it.equals("DV", ignoreCase = true) }

    val isLowQualityCam: Boolean
        get() = sourceTier.isLowQualityCam

    val hasCzAudio: Boolean
        get() = "CZ" in audioLanguages

    val hasSkAudio: Boolean
        get() = "SK" in audioLanguages

    val hasCzOrSkAudio: Boolean
        get() = hasCzAudio || hasSkAudio

    val hasCzSubtitles: Boolean
        get() = "CZ" in subtitleLanguages

    val hasSkSubtitles: Boolean
        get() = "SK" in subtitleLanguages

    val hasCzOrSkSubtitles: Boolean
        get() = hasCzSubtitles || hasSkSubtitles

    val primaryLanguageBadge: String
        get() = localizedLanguageBadge(KelpI18n.current)

    fun localizedLanguageBadge(strings: KelpStrings): String {
        val dub = strings.streamBadgeDub
        val sub = strings.streamBadgeSub
        return when {
            hasCzAudio && hasSkAudio -> "CZ+SK $dub"
            hasCzAudio && "EN" in audioLanguages -> "CZ+EN"
            hasCzAudio -> "CZ $dub"
            hasSkAudio && "EN" in audioLanguages -> "SK+EN"
            hasSkAudio -> "SK $dub"
            hasCzSubtitles && hasSkSubtitles -> "CZ/SK $sub"
            hasCzSubtitles -> if ("EN" in audioLanguages) "EN • CZ $sub" else "CZ $sub"
            hasSkSubtitles -> if ("EN" in audioLanguages) "EN • SK $sub" else "SK $sub"
            isMultiLanguage -> "MULTI"
            audioLanguages.isNotEmpty() -> audioLanguages.take(2).joinToString("+")
            subtitleLanguages.isNotEmpty() -> "${subtitleLanguages.first()} $sub"
            else -> ""
        }
    }

    val hdrDisplayLabel: String
        get() = hdrTags.joinToString(" / ")

    val audioDisplayLabel: String
        get() = listOf(audioCodec, audioChannels)
            .filter { it.isNotBlank() }
            .joinToString(" ")

    val sourceBadge: String
        get() = sourceDisplayLabel.ifBlank { sourceTier.badgeLabel }

    fun formattedQualityLabel(): String =
        listOf(resolution, quality, codecs).filter { it != "?" && it.isNotBlank() }.joinToString(" ")
}

object MediaTagParser {

    // Token boundary lookarounds that treat underscores, dots, slashes, dashes, brackets, spaces, and emojis as separators.
    private const val LB = "(?<![A-Za-z0-9])"
    private const val RB = "(?![A-Za-z0-9])"

    private val TRAILING_CONTAINER_REGEX = Regex(
        """\.(mkv|mp4|avi|m4v|mov|wmv|flv|webm|mpg|mpeg|ts|m2ts|mts|vob|ogm|ogv|divx|rmvb|f4v|3gp|m3u8)\s*$""",
        RegexOption.IGNORE_CASE
    )

    private val LEADING_BRACKETS_REGEX = Regex("""^(?:\s*[\[(][^\]()]{1,32}[\])]\s*)+""")

    // Release boundary markers separating title portion from technical metadata (prevents "Cam.2018" or "Bring.It.On.2000" false tags)
    private val RELEASE_METADATA_BOUNDARY_REGEX = Regex(
        """$LB(?:(?:19|20)\d{2}|s\d{1,2}\s*[._/\-]?\s*e\d{1,3}|\d{1,2}x\d{1,3}|4320p|2160p|1440p|1080[pi]|720p|576p|480p|360p|8k|4k|2k|uhd|fhd|full[- .]?hd|web[- .]?dl|webdl|web[- .]?rip|webrip|blu[- .]?ray|bd[- .]?remux|uhd[- .]?remux|remux|bd[- .]?rip|br[- .]?rip|dvd[- .]?rip|hd[- .]?rip|hdtv|hevc|h\.?265|x\.?265|h\.?264|x\.?264|av1|xvid|divx)$RB""",
        RegexOption.IGNORE_CASE
    )

    // Resolution patterns including standard, cinemascope, ultrawide (2560x1080 -> 1080p), and DCI (4096x2160 -> 2160p)
    private val RESOLUTION_REGEX = Regex(
        """$LB(?:(4320p|8k|7680x\d{3,4})|(2160p|4k|uhd|uhd2160p?|4k2160p?|3840x\d{3,4}|4096x\d{3,4})|(1440p|2k|2560x(?:1[2-9]\d{2}|2\d{3}))|(1080p|1080i|fhd|full[- .]?hd|hd1080p?|fhd1080p?|1920x\d{3,4}|2560x10\d{2}|2048x\d{3,4})|(720p|hd720p?|1280x\d{3,4})|(576p|480p|360p|sd))$RB""",
        RegexOption.IGNORE_CASE
    )

    // Standalone "HD" matched only as fallback when not part of HDTV/HDR/HDCAM/HDTS/HDRip/DTS-HD/TrueHD
    private val STANDALONE_HD_REGEX = Regex(
        """(?<![A-Za-z0-9-])HD(?![A-Za-z0-9-])""",
        RegexOption.IGNORE_CASE
    )

    // Generic, provider-neutral source/release tier patterns with strict token boundaries
    private val REMUX_REGEX = Regex("""$LB(?:bd[- .]?remux|uhd[- .]?remux|remux)$RB""", RegexOption.IGNORE_CASE)
    private val BLURAY_REGEX = Regex("""$LB(?:blu[- .]?ray|bd50|bd25)$RB""", RegexOption.IGNORE_CASE)
    private val BDRIP_REGEX = Regex("""$LB(?:bd[- .]?rip|br[- .]?rip)$RB""", RegexOption.IGNORE_CASE)
    private val WEB_DL_REGEX = Regex("""$LB(?:web[- .]?dl|webdl)$RB""", RegexOption.IGNORE_CASE)
    private val WEB_RIP_REGEX = Regex("""$LB(?:web[- .]?rip|webrip)$RB""", RegexOption.IGNORE_CASE)
    private val WEB_GENERIC_REGEX = Regex("""${LB}web$RB""", RegexOption.IGNORE_CASE)
    private val HDTV_REGEX = Regex("""$LB(?:hdtv|pdtv|sat[- .]?rip|tv[- .]?rip|dvb[- .]?rip)$RB""", RegexOption.IGNORE_CASE)
    private val HDRIP_REGEX = Regex("""$LB(?:hd[- .]?rip)$RB""", RegexOption.IGNORE_CASE)
    private val DVDRIP_REGEX = Regex("""$LB(?:dvd[- .]?rip|dvd5|dvd9|dvd)$RB""", RegexOption.IGNORE_CASE)
    private val CAM_TS_REGEX = Regex(
        """$LB(?:hd[- .]?cam|cam[- .]?rip|cam|hd[- .]?ts|telesync|telecine|ts[- .]?rip|ts|dvd[- .]?scr|screener|scr|kinorip|workprint|r5)$RB""",
        RegexOption.IGNORE_CASE
    )

    // Legacy compatibility match order for `MediaTags.quality`
    private val LEGACY_QUALITY_REGEX = Regex(
        """$LB(WEB[- ]?(?:DL|Rip)|Blu[- ]?Ray|BD(?:Rip|Remux)?|DVDRip|DVD|HDRip|HDCAM|CAMRip|CAM|HDTS|TELESYNC|TS|SATRip|TVRip|HDTV|WEB|Remux|BRRip)$RB""",
        RegexOption.IGNORE_CASE
    )

    // Video codecs & bit depth
    private val AV1_REGEX = Regex("""${LB}av1$RB""", RegexOption.IGNORE_CASE)
    private val HEVC_REGEX = Regex("""$LB(?:hevc|h\.?265|x\.?265)$RB""", RegexOption.IGNORE_CASE)
    private val AVC_REGEX = Regex("""$LB(?:avc|h\.?264|x\.?264)$RB""", RegexOption.IGNORE_CASE)
    private val VP9_REGEX = Regex("""${LB}vp9$RB""", RegexOption.IGNORE_CASE)
    private val MPEG2_REGEX = Regex("""$LB(?:mpeg[- .]?2|vc[- .]?1)$RB""", RegexOption.IGNORE_CASE)
    private val XVID_REGEX = Regex("""$LB(?:xvid|divx)$RB""", RegexOption.IGNORE_CASE)
    private val BIT_DEPTH_REGEX = Regex("""$LB(12|10|8)[- ]?bit$RB|${LB}hi10p$RB""", RegexOption.IGNORE_CASE)

    // Dynamic Range / HDR — strict token boundaries so DVDRip, DVD, HDRip, Dolby Digital NEVER trigger HDR/DV,
    // while `HDR10+DV` cleanly detects both `HDR10+` and `DV`
    private val DOLBY_VISION_REGEX = Regex("""$LB(?:dolby[- .]?vision|dovi|dv)$RB""", RegexOption.IGNORE_CASE)
    private val HDR10_PLUS_REGEX = Regex("""$LB(?:hdr10\+|hdr10plus|hdr10\s*plus)(?![0-9])""", RegexOption.IGNORE_CASE)
    private val HDR10_REGEX = Regex("""${LB}hdr10(?![0-9+])""", RegexOption.IGNORE_CASE)
    private val HLG_REGEX = Regex("""${LB}hlg$RB""", RegexOption.IGNORE_CASE)
    private val HDR_GENERIC_REGEX = Regex("""${LB}hdr$RB""", RegexOption.IGNORE_CASE)

    // Audio codecs & channels
    private val ATMOS_REGEX = Regex("""$LB(?:dolby[- .]?atmos|atmos)$RB""", RegexOption.IGNORE_CASE)
    private val TRUEHD_REGEX = Regex("""$LB(?:true[- .]?hd)$RB""", RegexOption.IGNORE_CASE)
    private val DTS_X_REGEX = Regex("""$LB(?:dts[- .:]?x)$RB""", RegexOption.IGNORE_CASE)
    private val DTS_HD_REGEX = Regex("""$LB(?:dts[- .]?hd(?:[- .]?ma|[- .]?hra)?|dtshd(?:ma)?)$RB""", RegexOption.IGNORE_CASE)
    private val DTS_REGEX = Regex("""${LB}dts$RB""", RegexOption.IGNORE_CASE)
    private val DDP_REGEX = Regex("""$LB(?:ddp|dd\+|e[- .]?ac[- .]?3|ec3)(?:[.\s_-]*(?:7[.\s]1|5[.\s]1|2[.\s]0))?$RB""", RegexOption.IGNORE_CASE)
    private val DD_AC3_REGEX = Regex("""$LB(?:ac[- .]?3|dolby[- .]?digital|dd)(?:[.\s_-]*(?:5[.\s]1|2[.\s]0))?$RB""", RegexOption.IGNORE_CASE)
    private val FLAC_REGEX = Regex("""${LB}flac$RB""", RegexOption.IGNORE_CASE)
    private val LPCM_REGEX = Regex("""$LB(?:lpcm|pcm)$RB""", RegexOption.IGNORE_CASE)
    private val OPUS_REGEX = Regex("""${LB}opus$RB""", RegexOption.IGNORE_CASE)
    private val AAC_REGEX = Regex("""${LB}aac(?:[.\s_-]*(?:5[.\s]1|2[.\s]0))?$RB""", RegexOption.IGNORE_CASE)
    private val MP3_REGEX = Regex("""${LB}mp3$RB""", RegexOption.IGNORE_CASE)
    private val AUDIO_CHANNELS_REGEX = Regex("""(?:$LB|(?<=[A-Za-z+]))(7\.1|5\.1|2\.0)(?:ch)?$RB""", RegexOption.IGNORE_CASE)
    private val AUDIO_CHANNELS_SPACED_REGEX = Regex(
        """$LB(?:ddp|dd\+|dd|ac[- .]?3|e[- .]?ac[- .]?3|ec3|dts|aac|true[- .]?hd|atmos)[._\s-]?(7\s+1|5\s+1|2\s+0)(?:ch)?$RB""",
        RegexOption.IGNORE_CASE
    )

    // Editions & 3D
    private val EDITION_IMAX_REGEX = Regex("""${LB}imax$RB""", RegexOption.IGNORE_CASE)
    private val EDITION_EXTENDED_REGEX = Regex("""$LB(?:extended(?:[- .]?cut|[- .]?edition)?)$RB""", RegexOption.IGNORE_CASE)
    private val EDITION_DIRECTORS_REGEX = Regex("""$LB(?:director'?s[- .]?cut)$RB""", RegexOption.IGNORE_CASE)
    private val EDITION_REMASTERED_REGEX = Regex("""${LB}remastered$RB""", RegexOption.IGNORE_CASE)
    private val EDITION_UNCUT_REGEX = Regex("""$LB(?:uncut|unrated)$RB""", RegexOption.IGNORE_CASE)
    private val EDITION_OPEN_MATTE_REGEX = Regex("""$LB(?:open[- .]?matte)$RB""", RegexOption.IGNORE_CASE)
    private val EDITION_FINAL_CUT_REGEX = Regex("""$LB(?:final[- .]?cut)$RB""", RegexOption.IGNORE_CASE)
    private val THREE_D_REGEX = Regex("""$LB(?:3d|h[- .]?sbs|half[- .]?sbs|sbs|h[- .]?ou|half[- .]?ou)$RB""", RegexOption.IGNORE_CASE)

    // Negated subtitle hints ("bez titulku" / "no subs") masked out before scanning subtitle tags
    private val NO_SUBS_REGEX = Regex(
        """$LB(?:bez[- ._]+titul(?:ku|ek|ky)|no[- ._]+subs?)$RB""",
        RegexOption.IGNORE_CASE
    )

    private const val SUB_LANG_TOKEN = "(?:cz|cs|cze|ces|sk|slk|slo|en|eng|pl|pol|de|ger|fr|fre|es|spa|it|ita|hu|hun|ru|rus|ua|ukr)"
    private const val CZ_SK_SUB_HEAD = "(?:cz|cs|cze|ces|sk|slk|slo|czsk|skcz)"

    // Multi-language subtitle spans starting with CZ/SK (e.g. "CZ.SK.EN.titulky", "CZ.EN.titulky", "CZ/SK.tit")
    // Leaves leading "EN" untouched in "EN.CZ.titulky" or "EN.CZ.SK.titulky" where EN is the original audio track!
    private val SUB_MULTI_LANG_PREFIX_REGEX = Regex(
        """$LB($CZ_SK_SUB_HEAD(?:[- ._/+&,]+$SUB_LANG_TOKEN){1,4})[- ._]*(?:subs?|tit(?:ulky)?|st|hardsub|softsub)$RB""",
        RegexOption.IGNORE_CASE
    )
    private val SUB_MULTI_LANG_SUFFIX_REGEX = Regex(
        """$LB(?:subs?|tit(?:ulky)?|hardsub|softsub)[- ._]*($SUB_LANG_TOKEN(?:[- ._/+&,]+$SUB_LANG_TOKEN){1,4})$RB""",
        RegexOption.IGNORE_CASE
    )
    private val SUB_COMPOUND_CZSK_REGEX = Regex(
        """$LB(?:(?:czsk|skcz)[- ._]*(?:subs?|tit(?:ulky)?|st|hardsub|softsub)|(?:subs?|tit(?:ulky)?|hardsub|softsub)[- ._]*(?:czsk|skcz))$RB""",
        RegexOption.IGNORE_CASE
    )

    // Explicit single-language subtitle tags (parsed BEFORE bare audio language tokens!)
    private val SUB_CZ_REGEX = Regex(
        """$LB(?:(?:cz|cs|cze|ces)[- ._]*(?:subs?|tit(?:ulky)?|st|hardsub|softsub)|cesk(?:e|ymi)[- ._]+titulky|vypalene[- ._]+(?:cz|ceske)[- ._]+titulky|(?:subs?|tit|titulky|hardsub|softsub)[- ._]*(?:cz|cs|cze|ces))$RB""",
        RegexOption.IGNORE_CASE
    )
    private val SUB_SK_REGEX = Regex(
        """$LB(?:(?:sk|slk|slo)[- ._]*(?:subs?|tit(?:ulky)?|st|hardsub|softsub)|slovensk(?:e|ymi)[- ._]+titulky|(?:subs?|tit|titulky|hardsub|softsub)[- ._]*(?:sk|slk|slo))$RB""",
        RegexOption.IGNORE_CASE
    )
    private val SUB_EN_REGEX = Regex(
        """$LB(?:en(?:g)?[- ._]*(?:subs?|tit(?:ulky)?)|(?:subs?|titulky)[- ._]*en(?:g)?)$RB""",
        RegexOption.IGNORE_CASE
    )

    // Multi-language explicit dub/audio groups
    private val DUB_MULTI_CZ_SK_REGEX = Regex(
        """$LB(?:(?:cz[- ._/+&,]+sk|sk[- ._/+&,]+cz|czsk|skcz)[- ._]*(?:dab(?:ing)?|dub(?:b?ed)?|audio)|(?:dab(?:ing)?|dub(?:b?ed)?|audio)[- ._]*(?:cz[- ._/+&,]+sk|sk[- ._/+&,]+cz|czsk|skcz))$RB""",
        RegexOption.IGNORE_CASE
    )

    // Explicit dub/audio language tags
    private val DUB_CZ_REGEX = Regex(
        """$LB(?:(?:cz|cs)[- ._]?dab(?:ing)?|(?:cz|cs)[- ._]?dub(?:b?ed)?|(?:cz|cs)[- ._]?audio|cesky[- ._]?dabing|dabing[- ._]?cz|czdab|czdub)$RB""",
        RegexOption.IGNORE_CASE
    )
    private val DUB_SK_REGEX = Regex(
        """$LB(?:sk[- ._]?dab(?:ing)?|sk[- ._]?dub(?:b?ed)?|sk[- ._]?audio|slovensky[- ._]?dabing|dabing[- ._]?sk|skdab|skdub)$RB""",
        RegexOption.IGNORE_CASE
    )
    private val DUB_EN_REGEX = Regex(
        """$LB(?:en(?:g)?[- ._]?dub(?:b?ed)?|en(?:g)?[- ._]?audio)$RB""",
        RegexOption.IGNORE_CASE
    )

    // Compound bare language tokens common in Central European release filenames
    private val COMPOUND_CZ_SK_REGEX = Regex("""$LB(?:czsk|skcz)$RB""", RegexOption.IGNORE_CASE)
    private val COMPOUND_CZ_EN_REGEX = Regex("""$LB(?:czen|encz|czeng|engcz)$RB""", RegexOption.IGNORE_CASE)
    private val COMPOUND_SK_EN_REGEX = Regex("""$LB(?:sken|ensk|skeng|engsk)$RB""", RegexOption.IGNORE_CASE)
    private val COMPOUND_MULTI_CZ_REGEX = Regex("""$LB(?:multicz|czmulti)$RB""", RegexOption.IGNORE_CASE)

    // Bare standalone language tokens (evaluated on text with explicit subtitle spans masked out)
    private val BARE_CZ_REGEX = Regex("""$LB(?:cz|cze|ces|cesky|cestina|czech)$RB""", RegexOption.IGNORE_CASE)
    private val BARE_SK_REGEX = Regex("""$LB(?:sk|slk|slo|slovak|slovensky|slovencina)$RB""", RegexOption.IGNORE_CASE)
    private val BARE_EN_REGEX = Regex("""$LB(?:en|eng|english)$RB""", RegexOption.IGNORE_CASE)
    private val BARE_OTHER_LANG_REGEX = Regex(
        """$LB(pl|pol|de|ger|fr|fre|es|spa|it|ita|jp|jpn|ua|ukr|ru|rus|hu|hun)$RB""",
        RegexOption.IGNORE_CASE
    )
    private val MULTI_REGEX = Regex("""$LB(?:multi|multilang)$RB""", RegexOption.IGNORE_CASE)
    private val DUAL_AUDIO_REGEX = Regex("""$LB(?:dual[- .]?audio|dual)$RB""", RegexOption.IGNORE_CASE)
    private val GENERIC_CZ_DABING_REGEX = Regex("""$LB(?:dabing|dabovano)$RB""", RegexOption.IGNORE_CASE)
    private val GENERIC_CZ_TITULKY_REGEX = Regex("""${LB}titulky$RB""", RegexOption.IGNORE_CASE)

    private val LANG_SPLIT_REGEX = Regex("""[- ._/+&,]+""")

    fun parse(
        filenameOrTitle: String,
        extraMetadata: String = "",
        externalSubtitleLanguages: List<String> = emptyList()
    ): MediaTags {
        val rawCombined = if (extraMetadata.isBlank()) {
            filenameOrTitle
        } else {
            "$filenameOrTitle $extraMetadata"
        }

        // 1. Extract trailing video container first so `.ts` extension is never misread as Telesync (TS)
        val containerMatch = TRAILING_CONTAINER_REGEX.find(filenameOrTitle.trim())
        val container = containerMatch?.groupValues?.get(1)?.uppercase().orEmpty()
        val cleanedPrimary = if (containerMatch != null) {
            filenameOrTitle.trim().removeRange(containerMatch.range)
        } else {
            filenameOrTitle
        }
        val combinedWithoutExt = if (extraMetadata.isBlank()) {
            cleanedPrimary
        } else {
            "$cleanedPrimary $extraMetadata"
        }
        val asciiText = QueryNormalizer.stripDiacritics(combinedWithoutExt)

        // Isolate metadata tail after the title portion so title words like "Cam" (2018) or "Bring It On" (2000)
        // never contaminate CAM/TS, 3D, or bare non-CZ/SK language detection.
        val metadataOnlyAscii = extractMetadataTailAscii(cleanedPrimary, extraMetadata)

        // 2. Resolution
        val resolution = detectResolution(asciiText)

        // 3. Source / Release Tier (CAM/TS evaluated on metadata tail so "Cam.2018.1080p.WEB-DL.mkv" -> WEB-DL)
        val (sourceTier, sourceDisplayLabel) = detectSourceTier(metadataOnlyAscii)
        val legacyQuality = normalizeLegacyQuality(LEGACY_QUALITY_REGEX.find(metadataOnlyAscii)?.value.orEmpty())
            .ifBlank { sourceDisplayLabel }

        // 4. Video codec & bit depth
        val videoCodec = when {
            AV1_REGEX.containsMatchIn(asciiText) -> "AV1"
            HEVC_REGEX.containsMatchIn(asciiText) -> "HEVC"
            AVC_REGEX.containsMatchIn(asciiText) -> "H.264"
            VP9_REGEX.containsMatchIn(asciiText) -> "VP9"
            MPEG2_REGEX.containsMatchIn(asciiText) -> "MPEG-2"
            XVID_REGEX.containsMatchIn(asciiText) -> "XviD"
            else -> ""
        }
        val bitDepthMatch = BIT_DEPTH_REGEX.find(asciiText)
        val bitDepth = when {
            bitDepthMatch == null -> ""
            bitDepthMatch.value.equals("hi10p", ignoreCase = true) -> "10bit"
            else -> "${bitDepthMatch.groupValues[1]}bit"
        }

        // 5. HDR / Dynamic range (zero false positives from DVDRip / HDRip / Dolby Digital)
        val hdrTags = buildList {
            if (DOLBY_VISION_REGEX.containsMatchIn(metadataOnlyAscii)) add("DV")
            when {
                HDR10_PLUS_REGEX.containsMatchIn(metadataOnlyAscii) -> add("HDR10+")
                HDR10_REGEX.containsMatchIn(metadataOnlyAscii) -> add("HDR10")
                HDR_GENERIC_REGEX.containsMatchIn(metadataOnlyAscii) -> add("HDR")
            }
            if (HLG_REGEX.containsMatchIn(metadataOnlyAscii)) add("HLG")
        }

        // 6. Audio codec & channels
        val hasAtmos = ATMOS_REGEX.containsMatchIn(asciiText)
        val hasTrueHd = TRUEHD_REGEX.containsMatchIn(asciiText)
        val hasDtsX = DTS_X_REGEX.containsMatchIn(asciiText)
        val hasDtsHd = DTS_HD_REGEX.containsMatchIn(asciiText)
        val hasDts = DTS_REGEX.containsMatchIn(asciiText)
        val hasDdp = DDP_REGEX.containsMatchIn(asciiText)
        val hasDd = DD_AC3_REGEX.containsMatchIn(asciiText)
        val audioCodec = when {
            hasTrueHd && hasAtmos -> "TrueHD Atmos"
            hasAtmos && hasDdp -> "DD+ Atmos"
            hasAtmos -> "Atmos"
            hasTrueHd -> "TrueHD"
            hasDtsX -> "DTS:X"
            hasDtsHd -> "DTS-HD"
            hasDts -> "DTS"
            hasDdp -> "DD+"
            hasDd -> "DD"
            FLAC_REGEX.containsMatchIn(asciiText) -> "FLAC"
            LPCM_REGEX.containsMatchIn(asciiText) -> "LPCM"
            OPUS_REGEX.containsMatchIn(asciiText) -> "Opus"
            AAC_REGEX.containsMatchIn(asciiText) -> "AAC"
            MP3_REGEX.containsMatchIn(asciiText) -> "MP3"
            else -> ""
        }
        val audioChannels = AUDIO_CHANNELS_REGEX.find(asciiText)?.groupValues?.get(1)
            ?: AUDIO_CHANNELS_SPACED_REGEX.find(asciiText)?.groupValues?.get(1)?.replace(Regex("""\s+"""), ".")
            ?: ""

        // 7. Editions & 3D
        val editions = buildList {
            if (EDITION_IMAX_REGEX.containsMatchIn(metadataOnlyAscii)) add("IMAX")
            if (EDITION_EXTENDED_REGEX.containsMatchIn(metadataOnlyAscii)) add("Extended")
            if (EDITION_DIRECTORS_REGEX.containsMatchIn(metadataOnlyAscii)) add("Director's Cut")
            if (EDITION_FINAL_CUT_REGEX.containsMatchIn(metadataOnlyAscii)) add("Final Cut")
            if (EDITION_OPEN_MATTE_REGEX.containsMatchIn(metadataOnlyAscii)) add("Open Matte")
            if (EDITION_REMASTERED_REGEX.containsMatchIn(metadataOnlyAscii)) add("Remastered")
            if (EDITION_UNCUT_REGEX.containsMatchIn(metadataOnlyAscii)) add("Uncut")
        }
        val is3D = THREE_D_REGEX.containsMatchIn(metadataOnlyAscii)

        // 8. Languages (Audio vs Subtitles + Emoji flags + External subtitles)
        val audioLangs = linkedSetOf<String>()
        val subLangs = linkedSetOf<String>()
        var isMulti = false

        // 8a. Flag emojis from original unicode text
        extractEmojiFlagLanguages(rawCombined, audioLangs)

        // 8b. External subtitle tracks attached by addon
        for (extLang in externalSubtitleLanguages) {
            normalizeAnyLangCode(extLang)?.let { subLangs.add(it) }
        }

        // 8c. Explicit negated subtitle phrases ("bez titulku") and multi-language subtitle spans
        var maskedForAudio = NO_SUBS_REGEX.replace(asciiText, " ")
        var maskedMetadataTail = NO_SUBS_REGEX.replace(metadataOnlyAscii, " ")

        fun maskSubtitleSpan(regex: Regex, extractor: (MatchResult) -> Unit) {
            if (regex.containsMatchIn(maskedForAudio)) {
                regex.findAll(maskedForAudio).forEach(extractor)
                maskedForAudio = regex.replace(maskedForAudio, " ")
                maskedMetadataTail = regex.replace(maskedMetadataTail, " ")
            }
        }

        maskSubtitleSpan(SUB_MULTI_LANG_PREFIX_REGEX) { m ->
            extractLanguagesFromListToken(m.groupValues[1], subLangs)
        }
        maskSubtitleSpan(SUB_MULTI_LANG_SUFFIX_REGEX) { m ->
            extractLanguagesFromListToken(m.groupValues[1], subLangs)
        }
        maskSubtitleSpan(SUB_COMPOUND_CZSK_REGEX) {
            subLangs.add("CZ")
            subLangs.add("SK")
        }
        maskSubtitleSpan(SUB_CZ_REGEX) { subLangs.add("CZ") }
        maskSubtitleSpan(SUB_SK_REGEX) { subLangs.add("SK") }
        maskSubtitleSpan(SUB_EN_REGEX) { subLangs.add("EN") }

        // 8d. Explicit multi-language and single-language dub/audio tokens
        if (DUB_MULTI_CZ_SK_REGEX.containsMatchIn(maskedForAudio)) {
            audioLangs.add("CZ")
            audioLangs.add("SK")
            maskedForAudio = DUB_MULTI_CZ_SK_REGEX.replace(maskedForAudio, " ")
            maskedMetadataTail = DUB_MULTI_CZ_SK_REGEX.replace(maskedMetadataTail, " ")
        }
        if (DUB_CZ_REGEX.containsMatchIn(maskedForAudio)) {
            audioLangs.add("CZ")
            maskedForAudio = DUB_CZ_REGEX.replace(maskedForAudio, " ")
            maskedMetadataTail = DUB_CZ_REGEX.replace(maskedMetadataTail, " ")
        }
        if (DUB_SK_REGEX.containsMatchIn(maskedForAudio)) {
            audioLangs.add("SK")
            maskedForAudio = DUB_SK_REGEX.replace(maskedForAudio, " ")
            maskedMetadataTail = DUB_SK_REGEX.replace(maskedMetadataTail, " ")
        }
        if (DUB_EN_REGEX.containsMatchIn(maskedForAudio)) {
            audioLangs.add("EN")
            maskedForAudio = DUB_EN_REGEX.replace(maskedForAudio, " ")
            maskedMetadataTail = DUB_EN_REGEX.replace(maskedMetadataTail, " ")
        }

        // 8e. Compound language tokens (CZSK, CZEN, SKEN, MULTICZ)
        if (COMPOUND_CZ_SK_REGEX.containsMatchIn(maskedForAudio)) {
            audioLangs.add("CZ")
            audioLangs.add("SK")
        }
        if (COMPOUND_CZ_EN_REGEX.containsMatchIn(maskedForAudio)) {
            audioLangs.add("CZ")
            audioLangs.add("EN")
        }
        if (COMPOUND_SK_EN_REGEX.containsMatchIn(maskedForAudio)) {
            audioLangs.add("SK")
            audioLangs.add("EN")
        }
        if (COMPOUND_MULTI_CZ_REGEX.containsMatchIn(maskedForAudio)) {
            audioLangs.add("CZ")
            isMulti = true
        }

        // 8f. Bare language tokens
        // CZ/SK tokens rarely appear in titles, while bare EN / IT / DE / ES / FR collide with common title words
        // ("Bring It On", "It", "En Garde") and are therefore scanned only on the metadata tail when a boundary exists.
        if (BARE_CZ_REGEX.containsMatchIn(maskedForAudio)) audioLangs.add("CZ")
        if (BARE_SK_REGEX.containsMatchIn(maskedForAudio)) audioLangs.add("SK")
        if (BARE_EN_REGEX.containsMatchIn(maskedMetadataTail)) audioLangs.add("EN")
        for (m in BARE_OTHER_LANG_REGEX.findAll(maskedMetadataTail)) {
            normalizeIsoLangCode(m.groupValues[1])?.let { audioLangs.add(it) }
        }

        isMulti = isMulti || MULTI_REGEX.containsMatchIn(maskedMetadataTail)
        val isDual = DUAL_AUDIO_REGEX.containsMatchIn(maskedMetadataTail)

        // Czech standalone words like "Dabing" or "Titulky" when no explicit code accompanied them
        if ("CZ" !in audioLangs && "SK" !in audioLangs && GENERIC_CZ_DABING_REGEX.containsMatchIn(maskedForAudio)) {
            audioLangs.add("CZ")
        }
        if ("CZ" !in subLangs && "SK" !in subLangs && GENERIC_CZ_TITULKY_REGEX.containsMatchIn(maskedForAudio)) {
            subLangs.add("CZ")
        }

        val sortedAudioLangs = audioLangs.sortedBy { langSortKey(it) }
        val sortedSubLangs = subLangs.sortedBy { langSortKey(it) }
        val languageSummary = composeLanguageSummary(sortedAudioLangs, sortedSubLangs, isMulti)

        val codecsJoined = buildList {
            if (videoCodec.isNotBlank()) add(videoCodec)
            if (bitDepth.isNotBlank()) add(bitDepth)
            addAll(hdrTags)
            if (audioCodec.isNotBlank()) add(audioCodec)
            if (audioChannels.isNotBlank()) add(audioChannels)
        }.distinct().joinToString(" ")

        return MediaTags(
            resolution = resolution.ifEmpty { "?" },
            quality = legacyQuality.ifEmpty { "?" },
            codecs = codecsJoined.ifEmpty { "?" },
            language = languageSummary.ifEmpty { "?" },
            sourceTier = sourceTier,
            sourceDisplayLabel = sourceDisplayLabel,
            videoCodec = videoCodec,
            bitDepth = bitDepth,
            hdrTags = hdrTags,
            audioCodec = audioCodec,
            audioChannels = audioChannels,
            audioLanguages = sortedAudioLangs,
            subtitleLanguages = sortedSubLangs,
            isMultiLanguage = isMulti,
            isDualAudio = isDual,
            editions = editions,
            is3D = is3D,
            container = container
        )
    }

    private fun extractMetadataTailAscii(cleanedPrimary: String, extraMetadata: String): String {
        val primaryAscii = QueryNormalizer.stripDiacritics(cleanedPrimary)
        val leadingMatch = LEADING_BRACKETS_REGEX.find(primaryAscii)
        val leadingBrackets = leadingMatch?.value.orEmpty()
        val body = if (leadingMatch != null) primaryAscii.removeRange(leadingMatch.range) else primaryAscii

        val boundary = RELEASE_METADATA_BOUNDARY_REGEX.findAll(body).firstOrNull { it.range.first > 0 }
        val primaryMeta = if (boundary != null) {
            "$leadingBrackets ${body.substring(boundary.range.first)}".trim()
        } else {
            primaryAscii
        }
        return if (extraMetadata.isBlank()) {
            primaryMeta
        } else {
            "$primaryMeta ${QueryNormalizer.stripDiacritics(extraMetadata)}".trim()
        }
    }

    private fun extractLanguagesFromListToken(rawSpan: String, target: MutableSet<String>) {
        for (part in rawSpan.split(LANG_SPLIT_REGEX)) {
            val clean = part.trim().lowercase()
            if (clean.isEmpty()) continue
            when (clean) {
                "czsk", "skcz" -> {
                    target.add("CZ")
                    target.add("SK")
                }
                else -> normalizeAnyLangCode(clean)?.let { target.add(it) }
            }
        }
    }

    fun resolutionRank(resolution: String): Int {
        val r = resolution.lowercase()
        return when {
            r.contains("4320") || r.contains("8k") -> 6
            r.contains("2160") || r.contains("4k") || r.contains("uhd") -> 5
            r.contains("1440") || r.contains("2k") -> 4
            r.contains("1080") || r.contains("fhd") -> 3
            r.contains("720") -> 2
            r.contains("576") || r.contains("480") || r.contains("360") || r == "sd" -> 1
            else -> 0
        }
    }

    fun estimateBitrateMbps(sizeBytes: Long, runtimeMinutes: Int?): Double? {
        if (sizeBytes <= 0L || runtimeMinutes == null || runtimeMinutes <= 0) return null
        val seconds = runtimeMinutes.toDouble() * 60.0
        val mbps = (sizeBytes.toDouble() * 8.0) / (seconds * 1_000_000.0)
        return if (mbps in 0.1..250.0) mbps else null
    }

    fun formatBitrateMbps(mbps: Double): String {
        val roundedTenths = (mbps * 10.0).roundToInt() / 10.0
        return if (roundedTenths >= 100.0) {
            "${roundedTenths.roundToInt()} Mbps"
        } else {
            val whole = roundedTenths.toInt()
            val tenths = ((roundedTenths - whole) * 10.0).roundToInt().coerceIn(0, 9)
            "$whole.$tenths Mbps"
        }
    }

    private fun detectResolution(asciiText: String): String {
        val match = RESOLUTION_REGEX.find(asciiText)
        if (match != null) {
            return when {
                match.groupValues[1].isNotEmpty() -> "4320p"
                match.groupValues[2].isNotEmpty() -> "2160p"
                match.groupValues[3].isNotEmpty() -> "1440p"
                match.groupValues[4].isNotEmpty() -> "1080p"
                match.groupValues[5].isNotEmpty() -> "720p"
                match.groupValues[6].isNotEmpty() -> when {
                    match.groupValues[6].equals("576p", ignoreCase = true) -> "576p"
                    match.groupValues[6].equals("360p", ignoreCase = true) -> "360p"
                    else -> "480p"
                }
                else -> ""
            }
        }
        if (STANDALONE_HD_REGEX.containsMatchIn(asciiText)) return "720p"
        return ""
    }

    private fun detectSourceTier(asciiText: String): Pair<StreamSourceTier, String> {
        if (CAM_TS_REGEX.containsMatchIn(asciiText)) {
            val raw = CAM_TS_REGEX.find(asciiText)?.value?.uppercase().orEmpty()
            val label = when {
                raw.contains("SCR") -> "SCR"
                raw.contains("TS") || raw.contains("TELE") -> "TS"
                else -> "CAM"
            }
            return StreamSourceTier.CAM_TS to label
        }
        return when {
            REMUX_REGEX.containsMatchIn(asciiText) -> StreamSourceTier.REMUX to "REMUX"
            BLURAY_REGEX.containsMatchIn(asciiText) -> StreamSourceTier.BLURAY to "BluRay"
            WEB_DL_REGEX.containsMatchIn(asciiText) -> StreamSourceTier.WEB_DL to "WEB-DL"
            WEB_RIP_REGEX.containsMatchIn(asciiText) -> StreamSourceTier.WEB_RIP to "WEBRip"
            BDRIP_REGEX.containsMatchIn(asciiText) -> StreamSourceTier.BDRIP to "BDRip"
            HDRIP_REGEX.containsMatchIn(asciiText) -> StreamSourceTier.BDRIP to "HDRip"
            HDTV_REGEX.containsMatchIn(asciiText) -> StreamSourceTier.HDTV to "HDTV"
            WEB_GENERIC_REGEX.containsMatchIn(asciiText) -> StreamSourceTier.WEB_DL to "WEB-DL"
            DVDRIP_REGEX.containsMatchIn(asciiText) -> StreamSourceTier.DVDRIP to "DVDRip"
            else -> StreamSourceTier.UNKNOWN to ""
        }
    }

    private fun normalizeLegacyQuality(raw: String): String {
        val cleaned = raw.uppercase().replace("-", "").replace(" ", "")
        return when {
            cleaned.startsWith("WEBRIP") -> "WEBRip"
            cleaned.startsWith("WEBDL") || cleaned == "WEB" -> "WEB-DL"
            cleaned.startsWith("BLURAY") || cleaned.startsWith("BRRIP") -> "BluRay"
            cleaned.startsWith("BDREMUX") || cleaned.startsWith("REMUX") -> "Remux"
            cleaned.startsWith("BDRIP") -> "BDRip"
            cleaned.startsWith("DVDRIP") || cleaned == "DVD" -> "DVDRip"
            cleaned.startsWith("HDRIP") -> "HDRip"
            cleaned == "HDTV" -> "HDTV"
            cleaned == "CAM" || cleaned == "HDCAM" || cleaned == "CAMRIP" -> cleaned
            cleaned == "TS" || cleaned == "HDTS" || cleaned == "TELESYNC" -> "TS"
            cleaned.endsWith("RIP") -> cleaned
            else -> ""
        }
    }

    private fun extractEmojiFlagLanguages(text: String, target: MutableSet<String>) {
        if (text.contains("\uD83C\uDDE8\uD83C\uDDFF")) target.add("CZ") // Czechia
        if (text.contains("\uD83C\uDDF8\uD83C\uDDF0")) target.add("SK") // Slovakia
        if (text.contains("\uD83C\uDDEC\uD83C\uDDE7") || text.contains("\uD83C\uDDFA\uD83C\uDDF8")) target.add("EN") // UK/US
        if (text.contains("\uD83C\uDDF5\uD83C\uDDF1")) target.add("PL") // Poland
        if (text.contains("\uD83C\uDDE9\uD83C\uDDEA") || text.contains("\uD83C\uDDE6\uD83C\uDDF9")) target.add("DE") // DE/AT
        if (text.contains("\uD83C\uDDEB\uD83C\uDDF7")) target.add("FR") // France
        if (text.contains("\uD83C\uDDEA\uD83C\uDDF8")) target.add("ES") // Spain
        if (text.contains("\uD83C\uDDEE\uD83C\uDDF9")) target.add("IT") // Italy
        if (text.contains("\uD83C\uDDEF\uD83C\uDDF5")) target.add("JP") // Japan
        if (text.contains("\uD83C\uDDFA\uD83C\uDDE6")) target.add("UA") // Ukraine
        if (text.contains("\uD83C\uDDF7\uD83C\uDDFA")) target.add("RU") // Russia
        if (text.contains("\uD83C\uDDED\uD83C\uDDFA")) target.add("HU") // Hungary
    }

    private fun normalizeIsoLangCode(raw: String): String? = when (raw.uppercase()) {
        "PL", "POL" -> "PL"
        "DE", "GER", "DEU" -> "DE"
        "FR", "FRE", "FRA" -> "FR"
        "ES", "SPA" -> "ES"
        "IT", "ITA" -> "IT"
        "JP", "JPN" -> "JP"
        "UA", "UKR" -> "UA"
        "RU", "RUS" -> "RU"
        "HU", "HUN" -> "HU"
        else -> null
    }

    private fun normalizeAnyLangCode(raw: String): String? {
        val norm = raw.trim().lowercase().substringBefore('-').substringBefore('_')
        return when (norm) {
            "cs", "cz", "cze", "ces", "czech" -> "CZ"
            "sk", "slk", "slo", "slovak" -> "SK"
            "en", "eng", "english" -> "EN"
            "pl", "pol" -> "PL"
            "de", "ger", "deu" -> "DE"
            "fr", "fre", "fra" -> "FR"
            "es", "spa" -> "ES"
            "it", "ita" -> "IT"
            "uk", "ua", "ukr" -> "UA"
            "ru", "rus" -> "RU"
            "hu", "hun" -> "HU"
            else -> null
        }
    }

    private fun langSortKey(code: String): String = when (code) {
        "CZ" -> "0CZ"
        "SK" -> "1SK"
        "EN" -> "2EN"
        else -> "9$code"
    }

    private fun composeLanguageSummary(
        audioList: List<String>,
        subList: List<String>,
        isMulti: Boolean
    ): String {
        val subsOnly = subList.filterNot { it in audioList }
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
        if (isMulti) return "MULTI"
        return ""
    }
}
