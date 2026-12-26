package page.kelp.core.search

import page.kelp.core.addon.RawStreamCandidate
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.addon.StremioStream
import page.kelp.core.model.HdrFilterMode
import page.kelp.core.model.MediaType
import page.kelp.core.model.StreamFilterPreferences
import page.kelp.core.platform.sha1Hex
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Multi-stage stream filter, fuzzy matcher, and quality scorer.
 */
object StreamProcessor {

    private val JUNK_EXTENSIONS = setOf(
        ".rar", ".zip", ".7z", ".tar", ".gz", ".bz2", ".xz", ".cab", ".ace",
        ".part", ".crdownload", ".tmp", ".bak", ".sample",
        ".exe", ".msi", ".bat", ".cmd", ".sh", ".apk", ".ipa", ".dmg", ".pkg", ".deb", ".rpm",
        ".txt", ".nfo", ".pdf", ".doc", ".docx", ".epub", ".mobi", ".rtf",
        ".srt", ".sub", ".idx", ".ass", ".ssa", ".vtt", ".sup", ".smi", ".lrc",
        ".url", ".lnk", ".webloc", ".desktop", ".torrent", ".nzb",
        ".iso", ".img", ".bin", ".cue", ".nrg", ".mds", ".mdf",
        ".par", ".par2", ".sfv", ".md5", ".sha1",
        ".jpg", ".jpeg", ".png", ".gif", ".bmp", ".webp", ".svg", ".ico", ".tiff", ".psd",
        ".mp3", ".flac", ".wav", ".ogg", ".opus", ".m4a", ".wma",
        ".html", ".htm", ".xml", ".json", ".css", ".js"
    )

    // Ambiguous audio-codec suffixes that can appear at the end of extensionless video release titles
    // (e.g. "Dune.2021.1080p.WEB-DL.AAC") vs actual standalone audio files ("Soundtrack.aac")
    private val AMBIGUOUS_AUDIO_CODEC_EXTENSIONS = setOf(".aac", ".ac3", ".dts")

    private val SPLIT_ARCHIVE_REGEX = Regex(
        """\.(?:r\d{2}|z\d{2}|part\d+\.(?:rar|zip|7z)|(?:zip|7z|rar|tar)\.\d{3})$""",
        RegexOption.IGNORE_CASE
    )

    private val VIDEO_RELEASE_SIGNAL_REGEX = Regex(
        """(?<![a-z0-9])(?:2160p|1440p|1080[pi]|720p|576p|480p|4k|uhd|fhd|web[- .]?dl|webrip|bluray|blu[- .]?ray|bdrip|brrip|remux|dvdrip|hdtv|hdrip|x264|x265|h\.?264|h\.?265|hevc|avc|av1|xvid|s\d{1,2}e\d{1,3}|\d{1,2}x\d{1,3})(?![a-z0-9])""",
        RegexOption.IGNORE_CASE
    )

    private val EXTRA_JUNK_KEYWORDS = listOf(
        "trailer", "teaser", "sample", "featurette", "making of", "behind the scenes",
        "deleted scenes", "bloopers", "gag reel", "tv spot", "sneak peek",
        "soundtrack", "ost", "audiobook", "audiokniha", "recenze", "ukazka", "upoutavka"
    )

    private val VALID_VIDEO_EXTENSIONS = setOf(
        ".mkv", ".mp4", ".avi", ".m4v", ".mov", ".wmv", ".flv", ".webm",
        ".mpg", ".mpeg", ".ts", ".m2ts", ".mts", ".vob", ".ogm", ".ogv",
        ".divx", ".rmvb", ".asf", ".f4v", ".3gp", ".m3u8"
    )

    private val STOP_WORDS = setOf(
        "a", "an", "the", "and", "or", "of", "in", "on", "at", "to", "for", "is", "vs", "by",
        "na", "ve", "se", "ze", "do", "za", "po", "ke", "od", "pro", "pri", "nad", "pod",
        "jak", "ale", "tak", "aby", "s", "z", "k", "u", "o", "i"
    )

    // Czech/Slovak context tokens that legitimately follow lowercase preposition "v" ("Duna v CZ", "Film v cestine")
    private val CZECH_V_PREPOSITION_FOLLOWERS = setOf(
        "cz", "sk", "cestine", "slovencine", "dabingu", "titulcich", "hd", "4k", "uhd", "fhd"
    )

    private val VERSION_WORDS = setOf(
        "cut", "final", "directors", "director", "extended", "unrated", "theatrical",
        "special", "edition", "ultimate", "anniversary", "criterion", "uncut", "imax",
        "remastered", "restored", "redux", "deluxe", "proper", "repack", "limited",
        "complete", "bonus", "internal", "hybrid", "open", "matte", "real", "sync", "synced"
    )

    private val ROMAN_NUMERALS = setOf("ii", "iii", "iv", "vi", "vii", "viii", "ix", "xi", "xii")

    private val UPPERCASE_ROMAN_V_REGEX = Regex("""(?<![A-Za-z0-9])V(?![A-Za-z0-9])""")

    // Strictly provider-neutral technical, format, codec, language, and edition tokens
    private val TECH_WORDS = setOf(
        "4320p", "2160p", "1440p", "1080p", "1080i", "720p", "576p", "480p", "360p",
        "8k", "4k", "2k", "uhd", "fhd", "fullhd", "hd", "sd", "hd1080p", "hd720p", "uhd2160p",
        "2160", "1440", "1080", "720", "576", "480",
        "web", "dl", "rip", "webrip", "webdl", "bluray", "bdrip", "bdremux", "remux", "bd", "br",
        "dvdrip", "dvd", "dvd5", "dvd9", "hdrip", "hdtv", "hdtvrip", "pdtv", "dvbrip",
        "cam", "hdcam", "camrip", "ts", "hdts", "telesync", "telecine", "screener", "scr", "dvdscr",
        "kinorip", "workprint", "r5", "satrip", "tvrip", "brrip", "hq", "lq",
        "x264", "x265", "h264", "h265", "hevc", "avc", "av1", "vp9", "mpeg2", "vc1", "divx", "xvid",
        "aac", "ac3", "dts", "dtshd", "dtshdma", "hdma", "ma", "hra", "truehd", "atmos",
        "flac", "lpcm", "pcm", "opus", "mp3", "ddp", "dd", "eac3", "ec3", "dd51", "ddp51", "dd20", "ch",
        "dd5", "dd2", "ddp5", "ddp7", "ddp2", "aac2", "aac5", "ac35",
        "10bit", "8bit", "12bit", "hi10p", "hdr", "hdr10", "hdr10plus", "dv", "dovi", "dolby", "vision", "hlg", "sdr",
        "20", "51", "71", "60fps", "50fps", "30fps", "24fps", "fps",
        "3d", "hsbs", "sbs", "hou",
        "cz", "sk", "cs", "en", "eng", "cze", "ces", "cesky", "ceske", "cestina", "cestine", "czech",
        "slk", "slo", "slovak", "slovensky", "slovenske", "slovencina", "slovencine", "english",
        "czsk", "skcz", "czen", "encz", "sken", "ensk", "multicz", "czmulti",
        "de", "ger", "pl", "pol", "es", "spa", "it", "ita", "fr", "fre", "multi", "multilang",
        "multisub", "dual", "audio", "hun", "hu", "ru", "rus", "nl", "ua", "ukr", "jp", "jpn", "kor",
        "sub", "subs", "subbed", "hardsub", "softsub", "forced", "sdh", "vostfr",
        "dub", "dubbed", "dab", "dabing", "dabingu", "dabovano", "tit", "titulky", "titulcich", "st", "bez",
        "czdab", "czdub", "czdubb", "czsub", "czsubs", "cztit", "cztitulky", "czst",
        "skdab", "skdub", "sksub", "sksubs", "sktit", "sktitulky", "skst",
        "ensub", "engsub", "esub", "esubs",
        "mkv", "mp4", "avi", "mov", "wmv", "flv", "webm", "mpg", "mpeg", "m4v", "m2ts", "vob", "ogm",
        "proper", "repack", "internal", "extended", "unrated", "directors", "cut",
        "imax", "remastered", "limited", "complete", "theatrical", "uncut", "hybrid", "open", "matte",
        "v1", "v2", "fix", "fixed", "new"
    )

    // High-confidence provider-neutral boundary tokens separating title portion from release metadata
    private val TITLE_END_BOUNDARY_TOKENS = setOf(
        "4320p", "2160p", "1440p", "1080p", "1080i", "720p", "576p", "480p", "360p",
        "8k", "4k", "2k", "uhd", "fhd", "fullhd", "hd1080p", "hd720p", "uhd2160p", "hd", "sd",
        "webrip", "webdl", "web", "bluray", "bdrip", "brrip", "bdremux", "remux", "dvdrip",
        "hdrip", "hdtv", "hdtvrip", "satrip", "tvrip", "pdtv", "hdcam", "camrip", "cam", "hdts",
        "telesync", "telecine", "screener", "dvdscr", "kinorip",
        "x264", "x265", "h264", "h265", "hevc", "avc", "av1", "vp9", "xvid", "divx",
        "ac3", "eac3", "ec3", "dd", "ddp", "dd5", "dd2", "ddp5", "ddp7", "ddp2", "dd51", "ddp51", "dd20",
        "dts", "dtshd", "dtshdma", "aac", "aac2", "aac5", "flac", "opus", "lpcm", "pcm", "mp3", "truehd", "atmos",
        "hdr", "hdr10", "hdr10plus", "dovi", "10bit",
        "cz", "sk", "czsk", "skcz", "czen", "encz", "czdab", "czdub", "czsub", "cztit", "cztitulky",
        "skdab", "skdub", "sksub", "sktit", "sktitulky", "dabing", "dabovano", "titulky",
        "cesky", "slovensky", "multi", "multilang", "dual", "eng", "cze",
        "extended", "unrated", "directors", "remastered", "imax", "uncut", "proper", "repack",
        "mkv", "mp4", "avi", "m4v", "mov", "webm", "m2ts"
    )

    // Strict episode marker regex capturing chained multi-episodes (e.g., S01E01E02E03 or S01E01-E10)
    // with non-digit lookbehind/lookahead so S01E01 never matches S01E10..S01E19
    private val SXX_EYY_MARKER_REGEX = Regex(
        """(?<![a-z0-9])s0*(\d{1,2})\s*[._/\-]?\s*e0*(\d{1,3})((?:(?:\s*[-~+]\s*(?:s0*\d{1,2}\s*[._/\-]?\s*)?e?|\s*[._\-]?\s*e)0*\d{1,3})*)(?![0-9])""",
        RegexOption.IGNORE_CASE
    )
    private val EXTRA_EPISODE_NUM_REGEX = Regex("""(?:e|[-~+]\s*)0*(\d{1,3})(?![0-9])""", RegexOption.IGNORE_CASE)

    private val NX_M_MARKER_REGEX = Regex(
        """(?<![a-z0-9])0*(\d{1,2})x0*(\d{1,3})(?:\s*[-~+]\s*(?:0*\d{1,2}x)?0*(\d{1,3}))?(?![0-9])""",
        RegexOption.IGNORE_CASE
    )

    private val VERBOSE_SE_MARKER_REGEX = Regex(
        """(?<![a-z0-9])(?:season|serie|série|rada|řada|sezona|sezóna)\s*0*(\d{1,2})\b[^\d\n]{0,16}?\b(?:episode|epizoda|ep|dil|díl|cast|časť)\s*0*(\d{1,3})(?![0-9])""",
        RegexOption.IGNORE_CASE
    )

    // Czech/Slovak ordinal season+episode notation: "1. série 5. díl", "01. rada - 05. epizoda", "1. sezona 5. cast"
    private val ORDINAL_SE_MARKER_REGEX = Regex(
        """(?<![a-z0-9])0*(\d{1,2})\s*\.\s*(?:serie|série|rada|řada|sezona|sezóna|s)\b[^\d\n]{0,16}?0*(\d{1,3})\s*\.\s*(?:dil|díl|epizoda|ep|cast|časť|d)\b""",
        RegexOption.IGNORE_CASE
    )

    // Explicit season indicator used to prevent season-1 episode-only fallback from matching season 2+ files
    private val HAS_EXPLICIT_SEASON_REGEX = Regex(
        """(?<![a-z0-9])(?:s0*\d{1,2}(?![0-9])|(?:season|serie|série|rada|řada|sezona|sezóna)[\s._\-]*0*\d{1,2}\b|\b0*\d{1,2}\s*\.\s*(?:serie|série|rada|řada|sezona|sezóna)\b)""",
        RegexOption.IGNORE_CASE
    )

    // Season-1 fallback episode-only markers for miniseries/anime (e.g. "Chernobyl E03 1080p", "Most - 05. dil.mp4")
    private val SEASON1_EP_WORD_REGEX = Regex(
        """(?<![a-z0-9])(?:epizoda|episode|ep|dil|díl)\s*[._\-]?\s*0*(\d{1,3})(?:\s*[-~+]\s*(?:ep|e)?0*(\d{1,3}))?(?![0-9])""",
        RegexOption.IGNORE_CASE
    )
    private val SEASON1_EP_ORDINAL_REGEX = Regex(
        """(?<![a-z0-9])0*(\d{1,3})\s*\.\s*(?:dil|díl|epizoda)\b""",
        RegexOption.IGNORE_CASE
    )
    private val SEASON1_EP_SHORT_E_REGEX = Regex(
        """(?:^|[\s.\-_(\[])e0*(\d{1,3})(?:\s*[-~+]\s*e?0*(\d{1,3}))?(?![a-z0-9])""",
        RegexOption.IGNORE_CASE
    )

    // Movie rejection regex: rejects any file containing TV episode or season-pack markers
    private val MOVIE_TV_TAG_REGEX = Regex(
        """(?:\bs\d{1,2}\s*[._/\-]?\s*e\d{1,3}\b|\b\d{1,2}x\d{1,3}\b|\b(?:season|serie|série|rada|řada|sezona|sezóna)\s*\d{1,2}\b|\b\d{1,2}\s*\.\s*(?:serie|série|rada|řada|sezona|sezóna)\b|\bs0\d\b|\b(?:ep|epizoda|dil|díl)\s*0*\d{1,3}\b)""",
        RegexOption.IGNORE_CASE
    )

    private val SEASON_START_NORMALIZED_REGEX = Regex(
        """\b(?:s\d{1,2}\s*e\d{1,3}|s\d{1,2}|\d{1,2}x\d{1,3}|(?:season|serie|rada|sezona)\s+\d{1,2}|\d{1,2}\s+(?:serie|rada|sezona)\s+\d{1,3}\s+(?:dil|epizoda|cast|ep)|(?:epizoda|episode|ep|dil)\s+\d{1,3}|\d{1,3}\s+(?:dil|epizoda)|e\d{2,3})\b""",
        RegexOption.IGNORE_CASE
    )

    private val LEADING_BRACKET_PREFIX_REGEX = Regex("""^(?:\s*[\[(][^\]()]{1,28}[\])]\s*)+""")

    private val YEAR_REGEX = Regex("""\b((?:19|20)\d{2})\b""")
    private val AUDIO_CODEC_DIGIT_REGEX = Regex("""^(?:dd|ddp|aac|ac3|ec3|eac3|dts)\d+$""")
    private val EXPLICIT_SEASON_NUMBER_REGEX = Regex(
        """(?<![a-z0-9])(?:s0*(\d{1,2})(?![0-9])|(?:season|serie|série|rada|řada|sezona|sezóna)[\s._\-]*0*(\d{1,2})\b|\b0*(\d{1,2})\s*\.\s*(?:serie|série|rada|řada|sezona|sezóna)\b)""",
        RegexOption.IGNORE_CASE
    )

    fun filterAndScore(
        candidates: List<RawStreamCandidate>,
        mediaType: MediaType,
        candidateTitles: Set<String>,
        year: String = "",
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferences: StreamFilterPreferences? = null,
        trustedIdResolvedSources: Set<String> = emptySet(),
        runtimeMinutes: Int? = null,
        addonPriorityById: Map<String, Int> = emptyMap()
    ): List<ResolvedStream> {
        val seenKeys = mutableSetOf<String>()
        val seenIdentifiers = mutableSetOf<String>()
        val seenDirectUrls = mutableSetOf<String>()
        val results = mutableListOf<ResolvedStream>()

        val titleYears = extractYearsFromTitles(candidateTitles)
        val queryYear = year.trim().take(4).toIntOrNull()
        val normalizedCandidateTitles = candidateTitles.map { QueryNormalizer.normalizeText(it) }

        for (raw in candidates) {
            if (raw.isProtected) continue
            if (raw.negativeVotes >= 5 && raw.positiveVotes == 0) continue

            val nameLower = raw.name.lowercase()
            if (isJunkFile(nameLower)) continue

            val idKey = "${raw.sourceId}|${raw.identifierOrUrl.trim()}"
            if (!seenIdentifiers.add(idKey)) continue

            val dedupKey = "${QueryNormalizer.normalizeText(raw.name)}|${raw.sizeBytes}|${raw.sourceId}"
            if (!seenKeys.add(dedupKey)) continue

            val directUrlNorm = raw.directUrl?.trim()?.takeIf {
                it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
            }
            if (directUrlNorm != null && !seenDirectUrls.add(directUrlNorm)) continue

            val trustedById = raw.trustedById || raw.sourceId in trustedIdResolvedSources

            if (!trustedById && hasExplicitNonVideoExtension(nameLower)) continue
            if (!trustedById && isNonFeatureExtra(raw.name, normalizedCandidateTitles)) continue
            if (!trustedById && isSuspiciouslyTinyFile(raw, mediaType, runtimeMinutes)) continue

            val matchQuality = if (mediaType == MediaType.SERIES) {
                val epMatches = matchesEpisodeNumbers(raw.name, seasonNumber, episodeNumber)
                if (!epMatches && !trustedById) continue
                // Even for ID-resolved sources, reject files carrying an explicit contradicting SxxEyy / season-pack marker
                if (trustedById && !epMatches && hasContradictingEpisodeMarker(raw.name, seasonNumber, episodeNumber)) {
                    continue
                }
                if (!trustedById && hasImpossibleSeriesYear(raw.name, queryYear, titleYears)) continue
                val titleOk = checkEpisodeTitleMatchesAny(raw.name, candidateTitles)
                if (!titleOk && !trustedById) continue
                if (titleOk && epMatches) 5 else 3
            } else {
                val mq = matchMovieStrict(raw.name, candidateTitles, year)
                if (mq == 0 && !trustedById) continue
                if (mq > 0) mq else 3
            }

            val tags = MediaTagParser.parse(
                filenameOrTitle = raw.name,
                extraMetadata = raw.extraMetadata,
                externalSubtitleLanguages = raw.externalSubtitles.map { it.language }
            )
            if (preferences != null && !matchesUserPreferences(raw.sizeBytes, tags, preferences)) {
                continue
            }

            val estimatedBitrate = MediaTagParser.estimateBitrateMbps(raw.sizeBytes, runtimeMinutes)
            val addonPriorityTieBreaker = computeAddonPriorityTieBreaker(raw.sourceId, addonPriorityById)
            val p2pSeederBonus = if (raw.isP2pTorrent && raw.seeders > 0) {
                (ln(1.0 + raw.seeders.toDouble()) * 25.0).roundToInt().coerceIn(0, 120)
            } else {
                0
            }
            val score = calculateScore(
                sizeBytes = raw.sizeBytes,
                tags = tags,
                prefs = preferences,
                matchQuality = matchQuality,
                estimatedBitrateMbps = estimatedBitrate,
                externalSubtitleCount = raw.externalSubtitles.size,
                positiveVotes = raw.positiveVotes,
                negativeVotes = raw.negativeVotes
            ) + addonPriorityTieBreaker + p2pSeederBonus
            val sizeLabel = raw.sizeLabel.ifBlank { StremioStream.formatByteSize(raw.sizeBytes) }
            val resolvedUrl = raw.directUrl ?: raw.identifierOrUrl
            val isP2p = raw.isP2pTorrent || resolvedUrl.startsWith("magnet:", ignoreCase = true)

            results.add(
                ResolvedStream(
                    id = buildStableStreamId(raw.sourceId, raw.identifierOrUrl),
                    url = resolvedUrl,
                    title = raw.name,
                    sourceAddonId = raw.sourceId,
                    sourceAddonName = raw.sourceName,
                    quality = tags.formattedQualityLabel(),
                    resolution = tags.resolution,
                    codecs = tags.codecs,
                    language = tags.language,
                    sizeBytes = raw.sizeBytes,
                    sizeLabel = sizeLabel,
                    isMkv = tags.container == "MKV" || nameLower.endsWith(".mkv") || raw.identifierOrUrl.lowercase().endsWith(".mkv"),
                    headers = raw.headers,
                    externalSubtitles = raw.externalSubtitles,
                    bingeGroup = raw.bingeGroup,
                    score = score,
                    parsedTags = tags,
                    estimatedBitrateMbps = estimatedBitrate,
                    isP2pTorrent = isP2p,
                    infoHash = raw.infoHash,
                    fileIdx = raw.fileIdx,
                    trackers = raw.trackers,
                    seeders = raw.seeders
                )
            )
        }

        // TODO(auto-select): Once an "Automatic stream selection" setting is added, the top-ranked
        // non-CAM stream from this list (sorted by intelligent score) can be picked directly without
        // requiring manual selection in the picker dialog.
        return results.sortedByDescending { it.score }
    }

    /**
     * Filters and ranks free-text file search results (supporting both movies and TV episodes
     * without rejecting `SxxEyy` episode filenames).
     */
    fun filterAndScoreRawFileSearch(
        candidates: List<RawStreamCandidate>,
        rawQuery: String,
        preferences: StreamFilterPreferences? = null
    ): List<ResolvedStream> {
        val normQuery = QueryNormalizer.normalizeText(rawQuery)
        val queryTokens = normQuery.split(' ').filter { it.length >= 2 }
        val seenIdentifiers = mutableSetOf<String>()
        val seenKeys = mutableSetOf<String>()
        val seenDirectUrls = mutableSetOf<String>()
        val results = mutableListOf<ResolvedStream>()

        for (raw in candidates) {
            if (raw.isProtected) continue
            if (raw.negativeVotes >= 5 && raw.positiveVotes == 0) continue

            val nameLower = raw.name.lowercase()
            if (isJunkFile(nameLower)) continue
            if (hasExplicitNonVideoExtension(nameLower)) continue

            val idKey = "${raw.sourceId}|${raw.identifierOrUrl.trim()}"
            if (!seenIdentifiers.add(idKey)) continue
            val dedupKey = "${QueryNormalizer.normalizeText(raw.name)}|${raw.sizeBytes}|${raw.sourceId}"
            if (!seenKeys.add(dedupKey)) continue
            val directUrlNorm = raw.directUrl?.trim()?.takeIf {
                it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
            }
            if (directUrlNorm != null && !seenDirectUrls.add(directUrlNorm)) continue

            val normName = QueryNormalizer.normalizeText(raw.name)
            val nameTokens = normName.split(' ').filter { it.isNotBlank() }
            val matchedTokens = if (queryTokens.isEmpty()) 1 else queryTokens.count { qt ->
                nameTokens.any { nt ->
                    nt == qt || nt.startsWith(qt) || (qt.length >= 5 && nt.length >= 5 && levenshteinDistance(qt, nt) <= 1)
                }
            }
            if (queryTokens.isNotEmpty() && matchedTokens == 0) continue

            val tags = MediaTagParser.parse(
                filenameOrTitle = raw.name,
                extraMetadata = raw.extraMetadata,
                externalSubtitleLanguages = raw.externalSubtitles.map { it.language }
            )
            if (preferences != null && !matchesUserPreferences(raw.sizeBytes, tags, preferences)) {
                continue
            }

            val overlapRatio = if (queryTokens.isEmpty()) 1.0 else matchedTokens.toDouble() / queryTokens.size.toDouble()
            val matchQuality = when {
                normQuery.isNotBlank() && wordBoundaryContains(normName, normQuery) -> 5
                overlapRatio >= 0.9 -> 4
                overlapRatio >= 0.6 -> 3
                else -> 2
            }
            val score = calculateScore(
                sizeBytes = raw.sizeBytes,
                tags = tags,
                prefs = preferences,
                matchQuality = matchQuality,
                estimatedBitrateMbps = null,
                externalSubtitleCount = raw.externalSubtitles.size,
                positiveVotes = raw.positiveVotes,
                negativeVotes = raw.negativeVotes
            ) + (overlapRatio * 800.0).roundToInt()

            val sizeLabel = raw.sizeLabel.ifBlank { StremioStream.formatByteSize(raw.sizeBytes) }
            val resolvedUrl = raw.directUrl ?: raw.identifierOrUrl
            val isP2p = raw.isP2pTorrent || resolvedUrl.startsWith("magnet:", ignoreCase = true)
            results.add(
                ResolvedStream(
                    id = buildStableStreamId(raw.sourceId, raw.identifierOrUrl),
                    url = resolvedUrl,
                    title = raw.name,
                    sourceAddonId = raw.sourceId,
                    sourceAddonName = raw.sourceName,
                    quality = tags.formattedQualityLabel(),
                    resolution = tags.resolution,
                    codecs = tags.codecs,
                    language = tags.language,
                    sizeBytes = raw.sizeBytes,
                    sizeLabel = sizeLabel,
                    isMkv = tags.container == "MKV" || nameLower.endsWith(".mkv") || raw.identifierOrUrl.lowercase().endsWith(".mkv"),
                    headers = raw.headers,
                    externalSubtitles = raw.externalSubtitles,
                    bingeGroup = raw.bingeGroup,
                    score = score,
                    parsedTags = tags,
                    isP2pTorrent = isP2p,
                    infoHash = raw.infoHash,
                    fileIdx = raw.fileIdx,
                    trackers = raw.trackers,
                    seeders = raw.seeders
                )
            )
        }
        return results.sortedByDescending { it.score }
    }

    internal fun buildStableStreamId(sourceId: String, identifierOrUrl: String): String {
        val clean = identifierOrUrl.trim()
        return if (clean.length <= 96 && !clean.contains('\n')) {
            "$sourceId:$clean"
        } else {
            "$sourceId:${sha1Hex(clean).take(20)}"
        }
    }

    /**
     * Checks only trailing file extensions and split-archive suffixes — NEVER matches interior
     * dotted release tokens like `Dune.Part.Two`, `Kick.Ass`, `Magnum.Opus`, or `.CZ.sub.mkv`.
     */
    internal fun isJunkFile(nameLower: String): Boolean {
        val trimmed = nameLower.trim()
        if (SPLIT_ARCHIVE_REGEX.containsMatchIn(trimmed)) return true
        return JUNK_EXTENSIONS.any { ext -> trimmed.endsWith(ext) }
    }

    /**
     * Rejects known non-video trailing extensions without falsely rejecting extensionless dotted
     * release names ending in codec/language/group tokens (e.g. `.x265`, `.hevc`, `.cz`, `.hdr`, `.flux`).
     */
    internal fun hasExplicitNonVideoExtension(nameLower: String): Boolean {
        val trimmed = nameLower.trim()
        if (SPLIT_ARCHIVE_REGEX.containsMatchIn(trimmed)) return true
        val lastDot = trimmed.lastIndexOf('.')
        if (lastDot <= 0 || lastDot < trimmed.length - 6) return false
        val ext = trimmed.substring(lastDot)
        if (ext in VALID_VIDEO_EXTENSIONS) return false
        if (ext in JUNK_EXTENSIONS) return true
        if (ext in AMBIGUOUS_AUDIO_CODEC_EXTENSIONS) {
            return !VIDEO_RELEASE_SIGNAL_REGEX.containsMatchIn(trimmed.substring(0, lastDot))
        }
        return false
    }

    internal fun isNonFeatureExtra(rawName: String, normalizedCandidateTitles: List<String>): Boolean {
        val normName = QueryNormalizer.normalizeText(rawName)
        if (normName.isBlank()) return false
        for (keyword in EXTRA_JUNK_KEYWORDS) {
            if (wordBoundaryContains(normName, keyword)) {
                val expectedInTitle = normalizedCandidateTitles.any { wordBoundaryContains(it, keyword) }
                if (!expectedInTitle) return true
            }
        }
        return false
    }

    private fun isSuspiciouslyTinyFile(
        raw: RawStreamCandidate,
        mediaType: MediaType,
        runtimeMinutes: Int?
    ): Boolean {
        if (raw.sizeBytes <= 0L) return false
        val urlLower = (raw.directUrl ?: raw.identifierOrUrl).lowercase().substringBefore('?')
        if (urlLower.endsWith(".m3u8")) return false
        val minBytes = if (mediaType == MediaType.SERIES) {
            val minMb = if (runtimeMinutes != null && runtimeMinutes <= 10) 3L else 10L
            minMb * 1024L * 1024L
        } else {
            val minMb = if (runtimeMinutes != null && runtimeMinutes <= 15) 5L else 25L
            minMb * 1024L * 1024L
        }
        return raw.sizeBytes < minBytes
    }

    private fun extractYearsFromTitles(candidateTitles: Set<String>): Set<Int> = buildSet {
        for (t in candidateTitles) {
            val norm = QueryNormalizer.normalizeText(t)
            for (m in YEAR_REGEX.findAll(norm)) {
                m.groupValues[1].toIntOrNull()?.let { add(it) }
            }
        }
    }

    private fun subtractTitleYears(fileYears: List<Int>, titleYears: Set<Int>): List<Int> {
        if (titleYears.isEmpty() || fileYears.isEmpty()) return fileYears
        val remaining = mutableListOf<Int>()
        val consumedTitleYears = mutableSetOf<Int>()
        for (fy in fileYears) {
            if (fy in titleYears && consumedTitleYears.add(fy)) {
                continue
            }
            remaining.add(fy)
        }
        return remaining
    }

    private fun hasImpossibleSeriesYear(rawName: String, showFirstAirYear: Int?, titleYears: Set<Int>): Boolean {
        if (showFirstAirYear == null) return false
        val normName = QueryNormalizer.normalizeText(rawName)
        val allYears = YEAR_REGEX.findAll(normName).mapNotNull { it.groupValues[1].toIntOrNull() }.toList()
        val releaseYears = subtractTitleYears(allYears, titleYears)
        if (releaseYears.isEmpty()) return false
        // Episodes can air in the premiere year or any subsequent year, never more than 1 year BEFORE premiere
        return releaseYears.all { it < showFirstAirYear - 1 }
    }

    private data class EpSpan(val s: Int, val eStart: Int, val eEnd: Int, val count: Int)

    private fun extractEpisodeSpans(text: String, allowSeason1Fallback: Boolean): List<EpSpan> {
        val spans = mutableListOf<EpSpan>()

        for (m in SXX_EYY_MARKER_REGEX.findAll(text)) {
            val s = m.groupValues[1].toIntOrNull() ?: continue
            val e1 = m.groupValues[2].toIntOrNull() ?: continue
            val tail = m.groupValues.getOrNull(3).orEmpty()
            val extraNums = if (tail.isNotBlank()) {
                EXTRA_EPISODE_NUM_REGEX.findAll(tail).mapNotNull { it.groupValues[1].toIntOrNull() }.toList()
            } else {
                emptyList()
            }
            val eEnd = extraNums.lastOrNull() ?: e1
            val epCount = 1 + extraNums.size
            spans.add(EpSpan(s, e1, eEnd, epCount))
        }

        if (spans.isEmpty()) {
            for (m in NX_M_MARKER_REGEX.findAll(text)) {
                val s = m.groupValues[1].toIntOrNull() ?: continue
                val e1 = m.groupValues[2].toIntOrNull() ?: continue
                // Guard against resolution strings like 1920x1080 or 720x576
                if (s > 40 || e1 > 250) continue
                val e2 = m.groupValues.getOrNull(3)?.takeIf { it.isNotBlank() }?.toIntOrNull() ?: e1
                spans.add(EpSpan(s, e1, e2, if (e2 > e1) (e2 - e1 + 1) else 1))
            }
        }

        if (spans.isEmpty()) {
            for (m in VERBOSE_SE_MARKER_REGEX.findAll(text)) {
                val s = m.groupValues[1].toIntOrNull() ?: continue
                val e1 = m.groupValues[2].toIntOrNull() ?: continue
                spans.add(EpSpan(s, e1, e1, 1))
            }
        }

        if (spans.isEmpty()) {
            for (m in ORDINAL_SE_MARKER_REGEX.findAll(text)) {
                val s = m.groupValues[1].toIntOrNull() ?: continue
                val e1 = m.groupValues[2].toIntOrNull() ?: continue
                if (s > 40 || e1 > 250) continue
                spans.add(EpSpan(s, e1, e1, 1))
            }
        }

        // Season-1 fallback for miniseries / single-season uploads without explicit season prefix
        if (spans.isEmpty() && allowSeason1Fallback && !HAS_EXPLICIT_SEASON_REGEX.containsMatchIn(text)) {
            for (m in SEASON1_EP_WORD_REGEX.findAll(text)) {
                val e1 = m.groupValues[1].toIntOrNull() ?: continue
                if (e1 > 250) continue
                val e2 = m.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() }?.toIntOrNull() ?: e1
                spans.add(EpSpan(1, e1, e2, if (e2 > e1) (e2 - e1 + 1) else 1))
            }
            if (spans.isEmpty()) {
                for (m in SEASON1_EP_ORDINAL_REGEX.findAll(text)) {
                    val e1 = m.groupValues[1].toIntOrNull() ?: continue
                    if (e1 > 250) continue
                    spans.add(EpSpan(1, e1, e1, 1))
                }
            }
            if (spans.isEmpty()) {
                for (m in SEASON1_EP_SHORT_E_REGEX.findAll(text)) {
                    val e1 = m.groupValues[1].toIntOrNull() ?: continue
                    if (e1 > 250) continue
                    val e2 = m.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() }?.toIntOrNull() ?: e1
                    spans.add(EpSpan(1, e1, e2, if (e2 > e1) (e2 - e1 + 1) else 1))
                }
            }
        }
        return spans
    }

    /**
     * Strictly verifies that the filename refers to the exact `(season, episode)` requested,
     * rejecting `S01E10` when looking for `S01E01`, rejecting other episodes (`S01E02`),
     * and rejecting multi-episode season packs (`S01E01-E10`, `S01E01E02E03`).
     * Supports `S01E05`, `1x05`, `Season 1 Episode 5`, Czech/Slovak ordinals (`1. série 5. díl`),
     * and season-1 miniseries episode-only markers (`E05`, `Epizoda 5`, `5. díl`).
     */
    internal fun matchesEpisodeNumbers(rawName: String, season: Int, episode: Int): Boolean {
        if (season <= 0 || episode <= 0) return false
        val text = QueryNormalizer.stripDiacritics(rawName).lowercase()
        val spans = extractEpisodeSpans(text, allowSeason1Fallback = season == 1)
        if (spans.isEmpty()) return false

        // Reject season packs spanning more than 2 episodes (e.g., S01E01-E10 or S01E01E02E03)
        if (spans.any { it.eEnd - it.eStart > 1 || it.eEnd < it.eStart || it.count > 2 }) {
            return false
        }

        // Every extracted season/episode marker in the filename must match the target season and episode
        return spans.all { span ->
            span.s == season && episode in span.eStart..span.eEnd
        }
    }

    /**
     * Returns `true` when [rawName] carries an EXPLICIT season/episode marker (or season pack) that
     * contradicts the requested `(season, episode)`. Files with NO episode markers return `false`
     * so ID-resolved streams whose display title omits `SxxEyy` (e.g., `"2160p.WEB-DL.CZ.mkv"`) stay accepted.
     */
    internal fun hasContradictingEpisodeMarker(rawName: String, season: Int, episode: Int): Boolean {
        if (season <= 0 || episode <= 0) return false
        val text = QueryNormalizer.stripDiacritics(rawName).lowercase()
        val explicitSpans = extractEpisodeSpans(text, allowSeason1Fallback = false)
        if (explicitSpans.isNotEmpty()) {
            if (explicitSpans.any { it.eEnd - it.eStart > 1 || it.eEnd < it.eStart || it.count > 2 }) {
                return true
            }
            return explicitSpans.any { span -> span.s != season || episode !in span.eStart..span.eEnd }
        }
        // Reject explicit wrong-season pack markers (e.g., "Season 2 Complete" when requesting S01E01)
        val explicitSeasons = EXPLICIT_SEASON_NUMBER_REGEX.findAll(text).mapNotNull { m ->
            (m.groupValues[1].ifBlank { m.groupValues[2].ifBlank { m.groupValues[3] } }).toIntOrNull()
        }.toList()
        if (explicitSeasons.isNotEmpty() && explicitSeasons.any { it != season }) {
            return true
        }
        return false
    }

    internal fun checkEpisodeTitleMatchesAny(filename: String, candidateTitles: Set<String>): Boolean {
        if (candidateTitles.isEmpty()) return false
        val allAllowedWords = buildAllowedTitleWords(candidateTitles)
        val titleYears = extractYearsFromTitles(candidateTitles)
        return candidateTitles.any { candidate ->
            checkEpisodeTitleMatchStrict(filename, candidate, allAllowedWords, titleYears)
        }
    }

    internal fun checkEpisodeTitleMatchStrict(
        filename: String,
        queryTitle: String,
        allowedTitleWords: Set<String> = buildAllowedTitleWords(setOf(queryTitle)),
        titleYears: Set<Int> = emptySet()
    ): Boolean {
        val strippedFilename = stripLeadingBracketedNoise(filename, allowedTitleWords)
        val normName = QueryNormalizer.normalizeText(strippedFilename)
        val normQuery = QueryNormalizer.normalizeText(queryTitle)
        if (normName.isBlank() || normQuery.isBlank()) return false

        val seasonMatch = SEASON_START_NORMALIZED_REGEX.find(normName)
        val showPortion = when {
            seasonMatch != null && seasonMatch.range.first > 0 -> {
                normName.substring(0, seasonMatch.range.first).trim()
            }
            seasonMatch != null && seasonMatch.range.first == 0 -> {
                // Handle leading episode tag like "S01E01 - Breaking Bad 1080p CZ.mkv"
                val afterMarker = normName.substring(seasonMatch.range.last + 1).trim()
                extractMovieTitlePortion(afterMarker, allowedTitleWords, titleYears)
            }
            else -> extractMovieTitlePortion(normName, allowedTitleWords, titleYears)
        }
        if (showPortion.isBlank()) return false

        // Require exact word boundary match for 1-2 word titles, or strict word match for longer titles
        val qWords = normQuery.split(' ').filter { it.isNotBlank() }
        if (qWords.isEmpty()) return false

        val matchesCandidate = if (qWords.size <= 2) {
            wordBoundaryContains(showPortion, normQuery)
        } else {
            wordBoundaryContains(showPortion, normQuery) || fuzzyWordMatch(showPortion, normQuery, 0.85)
        }
        if (!matchesCandidate) return false

        // Verify that the show title portion does not contain extra words or sequel numerals from a different show
        // (e.g., reject "Fear the Walking Dead S01E01" for "The Walking Dead", or "Fargo 2 S01E01" for "Fargo").
        val showWords = showPortion.split(' ').filter { it.isNotBlank() }
        val allNormWords = normName.split(' ').filter { it.isNotBlank() }
        for ((idx, sw) in showWords.withIndex()) {
            if (isUnexpectedSequelToken(sw, idx, showWords, allNormWords, strippedFilename, allowedTitleWords)) {
                return false
            }
            if (sw.length < 2) continue
            if (sw in STOP_WORDS || sw in VERSION_WORDS || sw in TECH_WORDS) continue
            val asNum = sw.toIntOrNull()
            if (asNum != null && asNum in 1900..2099) continue

            val wordAllowed = allowedTitleWords.any { aw ->
                sw == aw || (sw.length >= 5 && aw.length >= 5 && levenshteinDistance(sw, aw) <= 1)
            }
            if (!wordAllowed) return false
        }

        return true
    }

    internal fun matchMovieStrict(filename: String, titleCandidates: Set<String>, year: String): Int {
        val asciiLower = QueryNormalizer.stripDiacritics(filename).lowercase()
        if (MOVIE_TV_TAG_REGEX.containsMatchIn(asciiLower)) return 0

        val allAllowedWords = buildAllowedTitleWords(titleCandidates)
        val titleYears = extractYearsFromTitles(titleCandidates)
        val strippedFilename = stripLeadingBracketedNoise(filename, allAllowedWords)
        val normName = QueryNormalizer.normalizeText(strippedFilename)
        if (normName.isBlank()) return 0

        val allFileYears = YEAR_REGEX.findAll(normName).mapNotNull { it.groupValues[1].toIntOrNull() }.toList()
        val releaseYears = subtractTitleYears(allFileYears, titleYears)
        val queryYear = year.trim().take(4).toIntOrNull()

        if (releaseYears.isNotEmpty() && queryYear != null) {
            val anyYearMatches = releaseYears.any { fy -> abs(fy - queryYear) <= 1 }
            if (!anyYearMatches) return 0
        }

        val yearMatches = queryYear != null && (
            releaseYears.any { fy -> abs(fy - queryYear) <= 1 } ||
                (queryYear in titleYears && queryYear in allFileYears)
            )

        var bestQuality = 0
        for (candidate in titleCandidates) {
            val q = evaluateMovieTitleCandidate(normName, strippedFilename, candidate, yearMatches, allAllowedWords, titleYears)
            if (q > bestQuality) bestQuality = q
        }
        return bestQuality
    }

    private fun stripLeadingBracketedNoise(filename: String, allowedTitleWords: Set<String>): String {
        val match = LEADING_BRACKET_PREFIX_REGEX.find(filename) ?: return filename
        val prefix = match.value
        val prefixWords = QueryNormalizer.normalizeText(prefix).split(' ').filter { it.isNotBlank() }
        if (prefixWords.isEmpty()) return filename.removeRange(match.range).trim()
        val allNoise = prefixWords.all { w ->
            w !in allowedTitleWords && (
                w in TECH_WORDS ||
                    w in VERSION_WORDS ||
                    (w.toIntOrNull()?.let { it in 1900..2099 } == true)
                )
        }
        return if (allNoise) {
            filename.removeRange(match.range).trim().ifBlank { filename }
        } else {
            filename
        }
    }

    private fun buildAllowedTitleWords(candidates: Set<String>): Set<String> = buildSet {
        for (c in candidates) {
            val norm = QueryNormalizer.normalizeText(c)
            for (w in norm.split(' ')) {
                if (w.isNotBlank()) add(w)
            }
        }
    }

    private fun evaluateMovieTitleCandidate(
        normName: String,
        rawStrippedFilename: String,
        candidate: String,
        yearMatches: Boolean,
        allAllowedWords: Set<String>,
        titleYears: Set<Int>
    ): Int {
        val normQuery = QueryNormalizer.normalizeText(candidate)
        val queryWords = normQuery.split(' ').filter { it.length >= 2 }
        if (queryWords.isEmpty()) return 0

        val threshold = when {
            queryWords.size <= 2 -> 1.0
            queryWords.size <= 4 -> 0.9
            else -> 0.8
        }

        val isExactBoundary = wordBoundaryContains(normName, normQuery)
        if (isExactBoundary) {
            if (hasMovieTitleMismatch(normName, rawStrippedFilename, normQuery, allAllowedWords, titleYears)) return 0
            return if (yearMatches) 5 else 3
        }

        if (queryWords.size >= 3 && fuzzyWordMatch(normName, normQuery, threshold)) {
            if (hasMovieTitleMismatch(normName, rawStrippedFilename, normQuery, allAllowedWords, titleYears)) return 0
            return if (yearMatches) 4 else 2
        }

        return 0
    }

    /**
     * Detects single-digit/multi-digit sequel numerals (`2..20`) and Roman numerals (`II..XII`, `X`, and `V`)
     * BEFORE the `length < 2` skip, while avoiding false rejections of lowercase Czech preposition `"v"`
     * in phrases such as `"Duna v CZ 1080p.mkv"`.
     */
    private fun isUnexpectedSequelToken(
        token: String,
        tokenIndexInPortion: Int,
        portionWords: List<String>,
        allNormWords: List<String>,
        rawFilename: String,
        allowedWords: Set<String>
    ): Boolean {
        val num = token.toIntOrNull()
        if (num != null && num in 2..20) {
            return token !in allowedWords
        }
        if (token in ROMAN_NUMERALS || token == "x") {
            return token !in allowedWords
        }
        if (token == "v" && token !in allowedWords) {
            // Uppercase "V" (e.g., "Rocky.V.CZ.1080p.mkv") is unambiguously Roman numeral 5
            if (UPPERCASE_ROMAN_V_REGEX.containsMatchIn(rawFilename)) return true
            // Lowercase "v": allow as Czech preposition only when followed by a Czech/Slovak language phrase
            val nextInPortion = portionWords.getOrNull(tokenIndexInPortion + 1)
            val nextInAll = allNormWords.getOrNull(tokenIndexInPortion + 1)
            val isCzechPreposition = nextInPortion in CZECH_V_PREPOSITION_FOLLOWERS ||
                nextInAll in CZECH_V_PREPOSITION_FOLLOWERS
            if (!isCzechPreposition) return true
        }
        return false
    }

    private fun hasMovieTitleMismatch(
        normName: String,
        rawStrippedFilename: String,
        normQuery: String,
        allAllowedWords: Set<String>,
        titleYears: Set<Int>
    ): Boolean {
        val extractedTitle = extractMovieTitlePortion(normName, allAllowedWords, titleYears)
        if (extractedTitle.isBlank()) return false

        val queryWords = normQuery.split(' ').filter { it.isNotBlank() }.toSet()
        val allowedWords = if (allAllowedWords.isNotEmpty()) allAllowedWords + queryWords else queryWords
        val titleWords = extractedTitle.split(' ').filter { it.isNotBlank() }
        val allNormWords = normName.split(' ').filter { it.isNotBlank() }

        for ((idx, tw) in titleWords.withIndex()) {
            // Check single-digit & Roman sequel tokens BEFORE skipping length < 2!
            if (isUnexpectedSequelToken(tw, idx, titleWords, allNormWords, rawStrippedFilename, allowedWords)) {
                return true
            }
            if (tw.length < 2) continue
            if (tw in STOP_WORDS || tw in VERSION_WORDS || tw in TECH_WORDS) continue

            val num = tw.toIntOrNull()
            if (num != null && num in 1900..2099) {
                continue
            }

            val matchesAnyAllowedWord = allowedWords.any { qw ->
                tw == qw || (tw.length >= 5 && qw.length >= 5 && levenshteinDistance(tw, qw) <= 1)
            }
            if (!matchesAnyAllowedWord) return true
        }
        return false
    }

    private fun extractMovieTitlePortion(
        normName: String,
        allowedTitleWords: Set<String> = emptySet(),
        titleYears: Set<Int> = emptySet()
    ): String {
        val words = normName.split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return ""

        val consumedTitleYears = mutableSetOf<Int>()
        for (i in words.indices) {
            val w = words[i]
            val num = w.toIntOrNull()
            if (num != null && num in 1900..2099) {
                if (num in titleYears && consumedTitleYears.add(num)) {
                    continue
                }
                if (i > 0) {
                    return words.subList(0, i).joinToString(" ")
                }
            }
        }
        for (i in words.indices) {
            val w = words[i]
            if (i > 0 && w !in allowedTitleWords) {
                if (w in TITLE_END_BOUNDARY_TOKENS || AUDIO_CODEC_DIGIT_REGEX.matches(w)) {
                    return words.subList(0, i).joinToString(" ")
                }
                // Stop before audio channel layouts like "5 1", "7 1", "2 0" (e.g., "Gladiator.5.1.1080p.mkv")
                val next = words.getOrNull(i + 1)
                val isAudioChannelPair = (w == "5" && next == "1") ||
                    (w == "7" && next == "1") ||
                    (w == "2" && next == "0")
                if (isAudioChannelPair) {
                    return words.subList(0, i).joinToString(" ")
                }
            }
        }
        val limit = ceil(words.size * 0.6).toInt().coerceIn(1, words.size)
        return words.subList(0, limit).joinToString(" ")
    }

    private fun wordBoundaryContains(haystack: String, needle: String): Boolean {
        if (needle.isBlank()) return false
        val paddedHaystack = " $haystack "
        val paddedNeedle = " $needle "
        return paddedHaystack.contains(paddedNeedle)
    }

    internal fun fuzzyWordMatch(text: String, query: String, ratioThreshold: Double = 0.8): Boolean {
        val normText = QueryNormalizer.normalizeText(text)
        val normQuery = QueryNormalizer.normalizeText(query)
        if (wordBoundaryContains(normText, normQuery)) return true

        val qWords = normQuery.split(' ').filter { it.length >= 2 }
        if (qWords.isEmpty()) return false
        val tWords = normText.split(' ').filter { it.isNotBlank() }

        var matched = 0
        for (qw in qWords) {
            // Only allow 1-char typo tolerance on words of 5+ characters so 4-letter words like "Dark" never match "Park"
            val maxDist = if (qw.length >= 5) 1 else 0
            val found = tWords.any { tw -> levenshteinDistance(qw, tw) <= maxDist }
            if (found) matched++
        }
        return matched >= ceil(qWords.size * ratioThreshold).toInt()
    }

    internal fun levenshteinDistance(s: String, t: String): Int {
        if (s == t) return 0
        if (s.isEmpty()) return t.length
        if (t.isEmpty()) return s.length

        var v0 = IntArray(t.length + 1) { it }
        var v1 = IntArray(t.length + 1)

        for (i in s.indices) {
            v1[0] = i + 1
            for (j in t.indices) {
                val cost = if (s[i] == t[j]) 0 else 1
                v1[j + 1] = min(v1[j] + 1, min(v0[j + 1] + 1, v0[j] + cost))
            }
            val tmp = v0
            v0 = v1
            v1 = tmp
        }
        return v0[t.length]
    }

    private fun matchesUserPreferences(
        sizeBytes: Long,
        tags: MediaTags,
        prefs: StreamFilterPreferences
    ): Boolean {
        if (sizeBytes > 0L) {
            val sizeMb = sizeBytes / (1024L * 1024L)
            if (prefs.minSizeMb != null && sizeMb < prefs.minSizeMb) return false
            if (prefs.maxSizeMb != null && sizeMb > prefs.maxSizeMb) return false
        }
        if (prefs.minResolution != null) {
            if (MediaTagParser.resolutionRank(tags.resolution) < MediaTagParser.resolutionRank(prefs.minResolution)) {
                return false
            }
        }
        if (prefs.hdrMode == HdrFilterMode.HDR_ONLY && !tags.isHdr) return false
        if (prefs.hdrMode == HdrFilterMode.SDR_ONLY && tags.isHdr) return false
        if (prefs.excludeCam && tags.isLowQualityCam) return false
        if (prefs.exclude3D && tags.is3D) return false
        if (prefs.requiredLanguages.isNotEmpty()) {
            val reqUpper = prefs.requiredLanguages.map { it.uppercase() }.toSet()
            val streamLangs = (tags.audioLanguages + tags.subtitleLanguages).map { it.uppercase() }.toSet()
            if (streamLangs.none { it in reqUpper } && !tags.isMultiLanguage) {
                return false
            }
        }
        return true
    }

    internal fun calculateScore(
        sizeBytes: Long,
        tags: MediaTags,
        prefs: StreamFilterPreferences?,
        matchQuality: Int,
        estimatedBitrateMbps: Double? = null,
        externalSubtitleCount: Int = 0,
        positiveVotes: Int = 0,
        negativeVotes: Int = 0
    ): Int {
        // Confidence bonus for verified match strength (kept calibrated so year-less 1080p CZ
        // cleanly outranks year-tagged 720p EN while explicit year still breaks ties)
        var score = when {
            matchQuality >= 5 -> 450
            matchQuality == 4 -> 320
            matchQuality == 3 -> 180
            matchQuality == 2 -> 80
            else -> 0
        }

        // 1. Strongly penalize camrips / telesyncs / 3D rips so they never rank above clean releases
        if (tags.isLowQualityCam) {
            score -= 8500
        }
        if (tags.is3D) {
            score -= 3500
        }

        // 2. Resolution & Release Source hierarchy
        val resRank = tags.resolutionRank
        score += resRank * 550
        score += tags.sourceTier.rank * 130

        // 3. Video codec, bit-depth, HDR/Dolby Vision, Audio fidelity & container modernity
        score += when (tags.videoCodec) {
            "AV1" -> 180
            "HEVC" -> 140
            "VP9" -> 90
            "H.264" -> 40
            "XviD" -> -110
            else -> 0
        }
        if (tags.bitDepth == "10bit" || tags.bitDepth == "12bit") {
            score += 60
        }
        score += when {
            tags.isDolbyVision && tags.hdrTags.size > 1 -> 260
            tags.isDolbyVision -> 230
            tags.hdrTags.any { it.equals("HDR10+", ignoreCase = true) } -> 200
            tags.isHdr -> 150
            else -> 0
        }
        score += when {
            tags.audioCodec.contains("Atmos", ignoreCase = true) || tags.audioCodec == "DTS:X" -> 180
            tags.audioCodec == "TrueHD" || tags.audioCodec == "DTS-HD" -> 140
            tags.audioCodec == "DD+" || tags.audioCodec == "DTS" -> 95
            tags.audioCodec == "DD" || tags.audioCodec == "FLAC" || tags.audioCodec == "LPCM" || tags.audioCodec == "Opus" -> 50
            else -> 0
        }
        score += when (tags.audioChannels) {
            "7.1" -> 70
            "5.1" -> 50
            else -> 0
        }
        score += when (tags.container) {
            "MKV", "MP4" -> 40
            "AVI", "WMV", "FLV", "RMVB" -> -120
            else -> 0
        }

        // 4. Smart Bitrate / File Size sweet-spot scoring (avoids blind caps and detects suspiciously low bitrates)
        if (estimatedBitrateMbps != null) {
            score += when {
                resRank >= 5 -> when { // 4K / 8K
                    estimatedBitrateMbps in 10.0..42.0 -> 420
                    estimatedBitrateMbps > 42.0 -> 280
                    estimatedBitrateMbps >= 6.0 -> 260
                    estimatedBitrateMbps >= 3.5 -> 100
                    estimatedBitrateMbps < 1.0 -> -650
                    else -> -280
                }
                resRank == 3 || resRank == 4 -> when { // 1080p / 2K
                    estimatedBitrateMbps in 4.0..18.0 -> 380
                    estimatedBitrateMbps > 18.0 -> 280
                    estimatedBitrateMbps >= 2.0 -> 210
                    estimatedBitrateMbps >= 1.2 -> 60
                    estimatedBitrateMbps < 0.5 -> -500
                    else -> -240
                }
                else -> when {
                    estimatedBitrateMbps in 1.5..8.0 -> 240
                    estimatedBitrateMbps > 8.0 -> 180
                    else -> 60
                }
            }
        } else if (sizeBytes > 0L) {
            val sizeGb = sizeBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
            score += (ln(1.0 + sizeGb * 4.0) * 145.0).roundToInt().coerceIn(0, 420)
        }

        // 5. Nuanced Language Priority: Native Audio > Preferred Subtitles (incl. EN+CZsub) > Multi > English
        val preferredLangs = (prefs?.preferredAudioLanguages?.takeIf { it.isNotEmpty() } ?: listOf("CZ", "SK", "EN"))
            .map { it.uppercase() }
        val audioUpper = tags.audioLanguages.map { it.uppercase() }
        val subUpper = tags.subtitleLanguages.map { it.uppercase() }

        val audioMatchIdx = preferredLangs.indexOfFirst { pref -> pref in audioUpper }
        val subMatchIdx = preferredLangs.indexOfFirst { pref -> pref in subUpper }

        val audioLangScore = when {
            audioMatchIdx == 0 -> 2600
            audioMatchIdx == 1 -> 2200
            audioMatchIdx >= 2 -> (1600 - (audioMatchIdx - 2) * 300).coerceAtLeast(600)
            tags.isMultiLanguage -> 950
            "CZ" in audioUpper || "SK" in audioUpper -> 400
            else -> 0
        }
        val subLangScore = when {
            subMatchIdx == 0 -> if (audioMatchIdx >= 0) 1950 else 1800
            subMatchIdx == 1 -> if (audioMatchIdx >= 0) 1750 else 1600
            subMatchIdx >= 2 -> 900
            else -> 0
        }
        score += maxOf(audioLangScore, subLangScore)

        // Bonus for dual-audio (e.g., CZ + EN) so user can switch tracks in player
        if ("CZ" in audioUpper && "EN" in audioUpper) {
            score += 150
        }

        if (externalSubtitleCount > 0) {
            score += 120
        }

        // 6. Optional community vote signal from metadata-bearing addons
        if (negativeVotes >= 3 && negativeVotes > positiveVotes * 2) {
            score -= 1500
        } else if (positiveVotes >= 3 && negativeVotes == 0) {
            score += (positiveVotes * 20).coerceAtMost(120)
        }

        return score
    }

    /**
     * Sorts streams for display in the Stream Picker according to the user's chosen [StreamSortMode].
     * Local offline copies (`kelp_offline`) are always pinned at the very top.
     */
    fun sortStreams(
        streams: List<ResolvedStream>,
        sortMode: StreamSortMode,
        isDownloadMode: Boolean = false,
        addonPriorityById: Map<String, Int> = emptyMap()
    ): List<ResolvedStream> {
        if (streams.size <= 1) return streams
        val (offlinePinned, onlineStreams) = streams.partition { it.sourceAddonId == "kelp_offline" }

        val sortedOnline = when (sortMode) {
            StreamSortMode.RECOMMENDED -> {
                if (!isDownloadMode) {
                    onlineStreams.sortedByDescending { it.score }
                } else {
                    // In offline download mode, mildly favor efficient HEVC & storage-friendly sizes
                    onlineStreams.sortedByDescending { s ->
                        val t = s.resolvedTags()
                        var dlScore = s.score
                        if (t.videoCodec == "HEVC" || t.videoCodec == "AV1") dlScore += 220
                        val sizeGb = s.sizeBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
                        if (sizeGb > 25.0) dlScore -= 450
                        else if (sizeGb in 0.8..12.0) dlScore += 180
                        dlScore
                    }
                }
            }
            StreamSortMode.ADDON_ORDER -> onlineStreams.sortedWith(
                compareByDescending<ResolvedStream> { addonPriorityById[it.sourceAddonId] ?: Int.MIN_VALUE }
                    .thenByDescending { it.score }
            )
            StreamSortMode.RESOLUTION -> onlineStreams.sortedWith(
                compareByDescending<ResolvedStream> { it.resolvedTags().resolutionRank }
                    .thenByDescending { it.resolvedTags().sourceTier.rank }
                    .thenByDescending { it.score }
            )
            StreamSortMode.LANGUAGE -> onlineStreams.sortedWith(
                compareByDescending<ResolvedStream> { languagePriorityTier(it.resolvedTags()) }
                    .thenByDescending { it.score }
            )
            StreamSortMode.SIZE_DESC -> onlineStreams.sortedWith(
                compareByDescending<ResolvedStream> { it.sizeBytes > 0L }
                    .thenByDescending { it.sizeBytes }
                    .thenByDescending { it.score }
            )
            StreamSortMode.SIZE_ASC -> onlineStreams.sortedWith(
                compareByDescending<ResolvedStream> { it.sizeBytes > 0L }
                    .thenBy { if (it.sizeBytes > 0L) it.sizeBytes else Long.MAX_VALUE }
                    .thenByDescending { it.score }
            )
        }

        return offlinePinned + sortedOnline
    }

    private fun languagePriorityTier(tags: MediaTags): Int = when {
        tags.hasCzAudio -> 6
        tags.hasSkAudio -> 5
        tags.hasCzSubtitles -> 4
        tags.hasSkSubtitles -> 3
        tags.isMultiLanguage -> 2
        "EN" in tags.audioLanguages -> 1
        else -> 0
    }

    /**
     * Gentle tie-breaker bonus (0..220 pts) honoring the user's custom addon ordering without
     * overriding major resolution, language, or CAM quality differences.
     */
    private fun computeAddonPriorityTieBreaker(
        sourceId: String,
        addonPriorityById: Map<String, Int>
    ): Int {
        if (addonPriorityById.size <= 1) return 0
        val prio = addonPriorityById[sourceId] ?: return 0
        val sortedUnique = addonPriorityById.values.distinct().sortedDescending()
        if (sortedUnique.size <= 1) return 0
        val rankIdx = sortedUnique.indexOf(prio).takeIf { it >= 0 } ?: return 0
        val fraction = 1.0 - (rankIdx.toDouble() / (sortedUnique.size - 1).toDouble())
        return (fraction * 220.0).roundToInt()
    }
}
