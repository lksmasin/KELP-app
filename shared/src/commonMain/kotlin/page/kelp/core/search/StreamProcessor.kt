package page.kelp.core.search

import page.kelp.core.addon.RawStreamCandidate
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.addon.StremioStream
import page.kelp.core.model.HdrFilterMode
import page.kelp.core.model.MediaType
import page.kelp.core.model.StreamFilterPreferences
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min

/**
 * Multi-stage stream filter, fuzzy matcher, and quality scorer.
 */
object StreamProcessor {

    private val JUNK_EXTENSIONS = setOf(
        ".rar", ".zip", ".7z", ".tar", ".gz", ".part", ".sample",
        ".exe", ".bat", ".apk", ".txt", ".nfo", ".srt", ".sub", ".url", ".lnk",
        ".iso", ".img", ".bin"
    )

    private val VALID_VIDEO_EXTENSIONS = setOf(
        ".mkv", ".mp4", ".avi", ".m4v", ".mov", ".wmv", ".flv", ".webm", ".mpg", ".mpeg", ".ts", ".3gp"
    )

    private val STOP_WORDS = setOf(
        "a", "an", "the", "and", "or", "of", "in", "on", "at", "to", "for", "is", "vs", "by",
        "na", "ve", "se", "ze", "do", "za", "po", "ke", "od", "pro", "pri", "nad", "pod",
        "jak", "ale", "tak", "aby"
    )

    private val VERSION_WORDS = setOf(
        "cut", "final", "directors", "director", "extended", "unrated", "theatrical",
        "special", "edition", "ultimate", "anniversary", "criterion", "uncut", "imax",
        "remastered", "restored", "redux", "deluxe", "proper", "repack", "limited",
        "complete", "bonus", "internal"
    )

    private val ROMAN_NUMERALS = setOf("ii", "iii", "iv", "vi", "vii", "viii", "ix", "xi", "xii")

    private val TECH_WORDS = setOf(
        "1080p", "720p", "480p", "2160p", "4k", "uhd", "fhd", "hd", "1080", "720", "480", "2160",
        "web", "dl", "rip", "webrip", "webdl", "bluray", "bdrip", "bdremux", "remux",
        "dvdrip", "dvd", "hdrip", "hdtv", "cam", "hdcam", "ts", "hdts", "satrip", "tvrip", "brrip",
        "x264", "x265", "h264", "h265", "hevc", "avc", "av1", "vp9", "mpeg2", "vc1", "divx", "xvid",
        "aac", "ac3", "dts", "dtshd", "truehd", "atmos", "flac", "mp3", "ddp", "dd", "eac3",
        "10bit", "8bit", "12bit", "hdr", "hdr10", "dv", "dolby", "vision", "hlg", "sdr",
        "20", "51", "71",
        "cz", "sk", "en", "eng", "cze", "cesky", "slovak", "de", "pl", "es", "it", "fr", "multi", "hun", "ru", "nl",
        "sub", "subs", "dub", "dubbed", "dab", "dabing", "titulky",
        "czdab", "czsub", "cztitulky", "czdubb", "skdab", "sksub", "ensub", "engsub",
        "mkv", "mp4", "avi", "mov", "wmv", "flv", "webm", "mpg", "mpeg", "m4v",
        "proper", "repack", "internal", "extended", "unrated", "directors", "cut",
        "imax", "remastered", "limited", "complete", "theatrical", "uncut"
    )

    // Strict episode marker regexes with non-digit lookbehind/lookahead so S01E01 never matches S01E10..S01E19
    private val SXX_EYY_MARKER_REGEX = Regex(
        """(?<![a-z0-9])s0*(\d{1,2})\s*[._-]?\s*e0*(\d{1,3})(?:(?:\s*[-~]\s*(?:s0*\d{1,2}\s*[._-]?\s*)?e?|\s*[._-]?\s*e)0*(\d{1,3}))?(?![0-9])""",
        RegexOption.IGNORE_CASE
    )

    private val NX_M_MARKER_REGEX = Regex(
        """(?<![a-z0-9])0*(\d{1,2})x0*(\d{1,3})(?:\s*[-~]\s*(?:0*\d{1,2}x)?0*(\d{1,3}))?(?![0-9])""",
        RegexOption.IGNORE_CASE
    )

    private val VERBOSE_SE_MARKER_REGEX = Regex(
        """(?<![a-z0-9])(?:season|serie|série|rada|řada)\s*0*(\d{1,2})\b[^\d\n]{0,16}?\b(?:episode|epizoda|ep|dil|díl)\s*0*(\d{1,3})(?![0-9])""",
        RegexOption.IGNORE_CASE
    )

    // Movie rejection regex: rejects any file containing TV episode or season-pack markers
    private val MOVIE_TV_TAG_REGEX = Regex(
        """(?:\bs\d{1,2}\s*[._-]?\s*e\d{1,3}\b|\b\d{1,2}x\d{1,3}\b|\b(?:season|serie|série|rada|řada)\s*\d{1,2}\b|\bs0\d\b|\b(?:ep|epizoda|dil|díl)\s*0*\d{1,3}\b)""",
        RegexOption.IGNORE_CASE
    )

    private val SEASON_START_NORMALIZED_REGEX = Regex(
        """\b(?:s\d{1,2}\s*e\d{1,3}|s\d{1,2}|\d{1,2}x\d{1,3}|(?:season|serie|rada)\s+\d{1,2})\b""",
        RegexOption.IGNORE_CASE
    )

    private val YEAR_REGEX = Regex("""\b((?:19|20)\d{2})\b""")

    fun filterAndScore(
        candidates: List<RawStreamCandidate>,
        mediaType: MediaType,
        candidateTitles: Set<String>,
        year: String = "",
        seasonNumber: Int = 0,
        episodeNumber: Int = 0,
        preferences: StreamFilterPreferences? = null,
        trustedIdResolvedSources: Set<String> = emptySet()
    ): List<ResolvedStream> {
        val seenKeys = mutableSetOf<String>()
        val results = mutableListOf<ResolvedStream>()

        for (raw in candidates) {
            val nameLower = raw.name.lowercase()
            if (isJunkFile(nameLower)) continue

            val dedupKey = "${raw.name.trim()}|${raw.sizeBytes}|${raw.sourceId}"
            if (!seenKeys.add(dedupKey)) continue

            val trustedById = raw.sourceId in trustedIdResolvedSources

            if (!trustedById && hasExplicitNonVideoExtension(nameLower)) continue

            val matchQuality = if (mediaType == MediaType.SERIES) {
                val epMatches = matchesEpisodeNumbers(raw.name, seasonNumber, episodeNumber)
                if (!epMatches && !trustedById) continue
                val titleOk = checkEpisodeTitleMatchesAny(raw.name, candidateTitles)
                if (!titleOk && !trustedById) continue
                if (titleOk && epMatches) 5 else 3
            } else {
                val mq = matchMovieStrict(raw.name, candidateTitles, year)
                if (mq == 0 && !trustedById) continue
                if (mq > 0) mq else 3
            }

            val tags = MediaTagParser.parse(raw.name)
            if (preferences != null && !matchesUserPreferences(raw.sizeBytes, tags, preferences)) {
                continue
            }

            val score = calculateScore(raw.sizeBytes, tags, preferences, matchQuality)
            val sizeLabel = raw.sizeLabel.ifBlank { StremioStream.formatByteSize(raw.sizeBytes) }

            results.add(
                ResolvedStream(
                    id = "${raw.sourceId}:${raw.identifierOrUrl.hashCode()}",
                    url = raw.directUrl ?: raw.identifierOrUrl,
                    title = raw.name,
                    sourceAddonId = raw.sourceId,
                    sourceAddonName = raw.sourceName,
                    quality = tags.formattedQualityLabel(),
                    resolution = tags.resolution,
                    codecs = tags.codecs,
                    language = tags.language,
                    sizeBytes = raw.sizeBytes,
                    sizeLabel = sizeLabel,
                    isMkv = nameLower.endsWith(".mkv") || raw.identifierOrUrl.lowercase().endsWith(".mkv"),
                    headers = raw.headers,
                    externalSubtitles = raw.externalSubtitles,
                    bingeGroup = raw.bingeGroup,
                    score = score
                )
            )
        }

        return results.sortedByDescending { it.score }
    }

    internal fun isJunkFile(nameLower: String): Boolean =
        JUNK_EXTENSIONS.any { nameLower.endsWith(it) || nameLower.contains("$it.") }

    internal fun hasExplicitNonVideoExtension(nameLower: String): Boolean {
        val lastDot = nameLower.lastIndexOf('.')
        if (lastDot <= 0 || lastDot < nameLower.length - 5) return false
        val ext = nameLower.substring(lastDot)
        if (ext.all { it == '.' || it.isDigit() }) return false
        return ext !in VALID_VIDEO_EXTENSIONS
    }

    /**
     * Strictly verifies that the filename refers to the exact `(season, episode)` requested,
     * rejecting `S01E10` when looking for `S01E01`, rejecting other episodes (`S01E02`),
     * and rejecting multi-episode season packs (`S01E01-E10`).
     */
    internal fun matchesEpisodeNumbers(rawName: String, season: Int, episode: Int): Boolean {
        if (season <= 0 || episode <= 0) return false
        val text = QueryNormalizer.stripDiacritics(rawName).lowercase()

        data class EpSpan(val s: Int, val eStart: Int, val eEnd: Int)

        val spans = mutableListOf<EpSpan>()

        for (m in SXX_EYY_MARKER_REGEX.findAll(text)) {
            val s = m.groupValues[1].toIntOrNull() ?: continue
            val e1 = m.groupValues[2].toIntOrNull() ?: continue
            val e2 = m.groupValues.getOrNull(3)?.takeIf { it.isNotBlank() }?.toIntOrNull() ?: e1
            spans.add(EpSpan(s, e1, e2))
        }

        if (spans.isEmpty()) {
            for (m in NX_M_MARKER_REGEX.findAll(text)) {
                val s = m.groupValues[1].toIntOrNull() ?: continue
                val e1 = m.groupValues[2].toIntOrNull() ?: continue
                // Guard against resolution strings like 1920x1080 or 720x576
                if (s > 40 || e1 > 250) continue
                val e2 = m.groupValues.getOrNull(3)?.takeIf { it.isNotBlank() }?.toIntOrNull() ?: e1
                spans.add(EpSpan(s, e1, e2))
            }
        }

        if (spans.isEmpty()) {
            for (m in VERBOSE_SE_MARKER_REGEX.findAll(text)) {
                val s = m.groupValues[1].toIntOrNull() ?: continue
                val e1 = m.groupValues[2].toIntOrNull() ?: continue
                spans.add(EpSpan(s, e1, e1))
            }
        }

        if (spans.isEmpty()) return false

        // Reject season packs spanning more than 2 episodes (e.g., S01E01-E10)
        if (spans.any { it.eEnd - it.eStart > 1 || it.eEnd < it.eStart }) {
            return false
        }

        // Every extracted season/episode marker in the filename must match the target season and episode
        return spans.all { span ->
            span.s == season && episode in span.eStart..span.eEnd
        }
    }

    internal fun checkEpisodeTitleMatchesAny(filename: String, candidateTitles: Set<String>): Boolean {
        if (candidateTitles.isEmpty()) return false
        val allAllowedWords = buildAllowedTitleWords(candidateTitles)
        return candidateTitles.any { candidate ->
            checkEpisodeTitleMatchStrict(filename, candidate, allAllowedWords)
        }
    }

    internal fun checkEpisodeTitleMatchStrict(
        filename: String,
        queryTitle: String,
        allowedTitleWords: Set<String> = buildAllowedTitleWords(setOf(queryTitle))
    ): Boolean {
        val normName = QueryNormalizer.normalizeText(filename)
        val normQuery = QueryNormalizer.normalizeText(queryTitle)
        if (normName.isBlank() || normQuery.isBlank()) return false

        val seasonMatch = SEASON_START_NORMALIZED_REGEX.find(normName)
        val showPortion = if (seasonMatch != null && seasonMatch.range.first > 0) {
            normName.substring(0, seasonMatch.range.first).trim()
        } else {
            normName
        }

        // Require exact word boundary match for 1-2 word titles, or strict word match for longer titles
        val qWords = normQuery.split(' ').filter { it.isNotBlank() }
        if (qWords.isEmpty()) return false

        val matchesCandidate = if (qWords.size <= 2) {
            wordBoundaryContains(showPortion, normQuery)
        } else {
            wordBoundaryContains(showPortion, normQuery) || fuzzyWordMatch(showPortion, normQuery, 0.85)
        }
        if (!matchesCandidate) return false

        // Verify that the show title portion before SxxEyy does not contain extra words from a different show
        // (e.g., reject "Fear the Walking Dead S01E01" when searching for "The Walking Dead",
        // or "From Dusk Till Dawn S01E01" when searching for "From").
        val showWords = showPortion.split(' ').filter { it.isNotBlank() }
        for (sw in showWords) {
            if (sw.length < 2) continue
            if (sw in STOP_WORDS || sw in VERSION_WORDS || sw in TECH_WORDS) continue
            val asNum = sw.toIntOrNull()
            if (asNum != null && asNum in 1900..2099) continue

            if (asNum != null && asNum in 2..20 && sw !in allowedTitleWords) {
                return false
            }
            if (sw in ROMAN_NUMERALS && sw !in allowedTitleWords) {
                return false
            }

            val wordAllowed = allowedTitleWords.any { aw ->
                sw == aw || (sw.length >= 5 && aw.length >= 5 && levenshteinDistance(sw, aw) <= 1)
            }
            if (!wordAllowed) return false
        }

        return true
    }

    internal fun matchMovieStrict(filename: String, titleCandidates: Set<String>, year: String): Int {
        val normName = QueryNormalizer.normalizeText(filename)
        val asciiLower = QueryNormalizer.stripDiacritics(filename).lowercase()

        if (MOVIE_TV_TAG_REGEX.containsMatchIn(asciiLower)) return 0

        val fileYears = YEAR_REGEX.findAll(normName).mapNotNull { it.groupValues[1].toIntOrNull() }.toList()
        val queryYear = year.trim().take(4).toIntOrNull()

        if (fileYears.isNotEmpty() && queryYear != null) {
            val anyYearMatches = fileYears.any { fy -> abs(fy - queryYear) <= 1 }
            if (!anyYearMatches) return 0
        }

        val yearMatches = queryYear != null && fileYears.any { fy -> abs(fy - queryYear) <= 1 }
        val allAllowedWords = buildAllowedTitleWords(titleCandidates)

        var bestQuality = 0
        for (candidate in titleCandidates) {
            val q = evaluateMovieTitleCandidate(normName, candidate, yearMatches, allAllowedWords)
            if (q > bestQuality) bestQuality = q
        }
        return bestQuality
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
        candidate: String,
        yearMatches: Boolean,
        allAllowedWords: Set<String>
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
            if (hasMovieTitleMismatch(normName, normQuery, allAllowedWords)) return 0
            return if (yearMatches) 5 else 3
        }

        if (queryWords.size >= 3 && fuzzyWordMatch(normName, normQuery, threshold)) {
            if (hasMovieTitleMismatch(normName, normQuery, allAllowedWords)) return 0
            return if (yearMatches) 4 else 2
        }

        return 0
    }

    private fun hasMovieTitleMismatch(
        normName: String,
        normQuery: String,
        allAllowedWords: Set<String>
    ): Boolean {
        val extractedTitle = extractMovieTitlePortion(normName)
        if (extractedTitle.isBlank()) return false

        val queryWords = normQuery.split(' ').filter { it.isNotBlank() }.toSet()
        val allowedWords = if (allAllowedWords.isNotEmpty()) allAllowedWords + queryWords else queryWords
        val titleWords = extractedTitle.split(' ').filter { it.isNotBlank() }

        for (tw in titleWords) {
            if (tw.length < 2) continue
            if (tw in STOP_WORDS || tw in VERSION_WORDS || tw in TECH_WORDS) continue

            val num = tw.toIntOrNull()
            if (num != null && num in 2..20) {
                if (tw !in queryWords) return true
                continue
            }
            if (tw in ROMAN_NUMERALS && tw !in queryWords) return true

            val matchesAnyAllowedWord = allowedWords.any { qw ->
                tw == qw || (tw.length >= 5 && qw.length >= 5 && levenshteinDistance(tw, qw) <= 1)
            }
            if (!matchesAnyAllowedWord) return true
        }
        return false
    }

    private fun extractMovieTitlePortion(normName: String): String {
        val words = normName.split(' ').filter { it.isNotBlank() }
        for (i in words.indices) {
            val num = words[i].toIntOrNull()
            if (num != null && num in 1900..2099 && i > 0) {
                return words.subList(0, i).joinToString(" ")
            }
        }
        for (i in words.indices) {
            if (words[i] in setOf("1080p", "720p", "480p", "2160p", "4k", "uhd", "fhd", "webrip", "webdl", "bluray", "bdrip", "dvdrip") && i > 0) {
                return words.subList(0, i).joinToString(" ")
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
        return true
    }

    internal fun calculateScore(
        sizeBytes: Long,
        tags: MediaTags,
        prefs: StreamFilterPreferences?,
        matchQuality: Int
    ): Int {
        var score = matchQuality * 1000
        score += MediaTagParser.resolutionRank(tags.resolution) * 500

        val codecsUpper = tags.codecs.uppercase()
        if (codecsUpper.contains("X265") || codecsUpper.contains("HEVC") || codecsUpper.contains("H265")) {
            score += 100
        }
        if (codecsUpper.contains("AV1")) {
            score += 150
        }

        val sizeMb = (sizeBytes / (1024L * 1024L)).toInt()
        score += sizeMb.coerceIn(0, 300)

        val langUpper = tags.language.uppercase()
        val preferredLangs = prefs?.preferredAudioLanguages ?: listOf("CZ", "SK", "EN")
        val matchedLangIdx = preferredLangs.indexOfFirst { pref ->
            langUpper.contains(pref.uppercase())
        }
        if (matchedLangIdx >= 0) {
            score += (2000 - matchedLangIdx * 300).coerceAtLeast(200)
        } else if (langUpper.contains("CZ") || langUpper.contains("SK")) {
            score += 200
        }

        return score
    }
}
