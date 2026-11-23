package page.kelp.core.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import page.kelp.core.addon.ExternalSubtitleTrack
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.search.QueryNormalizer

@Serializable
enum class SubtitleFormat(val mimeType: String) {
    SRT("application/x-subrip"),
    VTT("text/vtt"),
    ASS("text/x-ssa");

    companion object {
        fun fromFilenameOrFormat(value: String): SubtitleFormat {
            val lower = value.lowercase().substringAfterLast('.')
            return when {
                lower.endsWith("vtt") -> VTT
                lower.endsWith("ass") || lower.endsWith("ssa") -> ASS
                else -> SRT
            }
        }
    }
}

@Serializable
data class AudioTrackInfo(
    val index: Int,
    val id: String,
    val title: String,
    val language: String = "und",
    val codec: String = "",
    val channels: Int = 2
)

@Serializable
data class SubtitleTrackInfo(
    val index: Int,
    val id: String,
    val title: String,
    val language: String = "und",
    val format: SubtitleFormat = SubtitleFormat.SRT,
    val isExternal: Boolean = false,
    val externalUrl: String? = null
)

@Serializable
data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

@Serializable
data class VideoChapter(
    val title: String,
    val startSeconds: Double,
    val endSeconds: Double? = null
)

@Serializable
data class PlayerState(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isCompleted: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val audioTracks: List<AudioTrackInfo> = emptyList(),
    val subtitleTracks: List<SubtitleTrackInfo> = emptyList(),
    val selectedAudioIndex: Int = 0,
    val selectedSubtitleIndex: Int = -1,
    val activeSubtitleText: String? = null,
    val chapters: List<VideoChapter> = emptyList(),
    val activeIntroChapter: VideoChapter? = null,
    val showUpNextPrompt: Boolean = false,
    val upNextCountdownSeconds: Int = 10,
    val playbackSpeed: Float = 1.0f,
    val errorMessage: String? = null
) {
    val progress: Double
        get() = if (durationMs > 0L) (positionMs.toDouble() / durationMs.toDouble()).coerceIn(0.0, 1.0) else 0.0

    val positionSeconds: Int
        get() = (positionMs / 1000L).toInt()

    val durationSeconds: Int
        get() = (durationMs / 1000L).toInt()
}

/**
 * Detects Intro ("Skip Intro"), Recap, and Outro ("Auto-Play Next Episode") chapters
 * from both online segment APIs and embedded MKV/MP4 container chapters.
 */
object ChapterDetector {
    private val INTRO_KEYWORDS = listOf(
        "intro", "opening", "znělka", "znelka", "op1", "op2", "úvod", "uvod",
        "předehra", "predehra", "theme", "title sequence", "main titles",
        "recap", "previously", "minule", "shrnutí", "shrnuti"
    )
    private val OUTRO_KEYWORDS = listOf(
        "credits", "ending", "outro", "titulky", "závěr", "zaver", "ed1", "ed2",
        "end credits", "closing", "preview", "next episode", "epilog"
    )
    private val GENERIC_CHAPTER_REGEX = Regex(
        """^(?:kapitola|chapter|part|část|cast|scene|scéna|\d+|\d{2}:\d{2}(?::\d{2})?(?:\.\d+)?)[\s.\-_:\d]*$""",
        RegexOption.IGNORE_CASE
    )

    fun isIntroTitle(title: String): Boolean {
        val lower = title.trim().lowercase()
        return INTRO_KEYWORDS.any { lower.contains(it) } || lower == "op" || lower.startsWith("op ")
    }

    fun isOutroTitle(title: String): Boolean {
        val lower = title.trim().lowercase()
        return OUTRO_KEYWORDS.any { lower.contains(it) } || lower == "ed" || lower.startsWith("ed ")
    }

    fun findActiveIntroChapter(
        chapters: List<VideoChapter>,
        currentPositionSeconds: Double,
        isTvEpisode: Boolean
    ): VideoChapter? {
        if (chapters.isEmpty()) return null
        val sorted = chapters.sortedBy { it.startSeconds }

        for (i in sorted.indices) {
            val chapter = sorted[i]
            val nextStart = chapter.endSeconds ?: sorted.getOrNull(i + 1)?.startSeconds ?: continue
            if (currentPositionSeconds < chapter.startSeconds || currentPositionSeconds >= nextStart - 1.0) {
                continue
            }

            val titleLower = chapter.title.trim().lowercase()
            if (isIntroTitle(titleLower)) {
                return chapter.copy(endSeconds = nextStart)
            }

            if (isTvEpisode && (titleLower.isBlank() || GENERIC_CHAPTER_REGEX.matches(titleLower))) {
                val lengthSec = nextStart - chapter.startSeconds
                // Heuristic 1: First chapter at 0:00 lasting 35s..300s (direct opening credits)
                if (i == 0 && chapter.startSeconds <= 8.0 && lengthSec in 35.0..300.0) {
                    return chapter.copy(
                        title = "Intro",
                        endSeconds = nextStart
                    )
                }
                // Heuristic 2: Second chapter after a 25s..420s cold open, lasting 35s..135s
                if (i == 1 && sorted.size >= 3) {
                    val prev = sorted[0]
                    val coldOpenLen = chapter.startSeconds - prev.startSeconds
                    if (prev.startSeconds <= 8.0 && coldOpenLen in 25.0..420.0 && lengthSec in 35.0..135.0) {
                        return chapter.copy(
                            title = "Intro",
                            endSeconds = nextStart
                        )
                    }
                }
            }
        }
        return null
    }

    fun findOutroStartSeconds(
        chapters: List<VideoChapter>,
        totalDurationSeconds: Double,
        isTvEpisode: Boolean = true
    ): Double? {
        if (totalDurationSeconds <= 120.0) return null
        val sorted = chapters.sortedBy { it.startSeconds }

        for (chapter in sorted) {
            if (isOutroTitle(chapter.title) && chapter.startSeconds > totalDurationSeconds * 0.65) {
                return chapter.startSeconds
            }
        }

        // Structural heuristic for unnamed MKV chapters: check last (or second-to-last before a short preview)
        if (sorted.size >= 3) {
            val last = sorted.last()
            val remainingLast = totalDurationSeconds - last.startSeconds
            if (remainingLast in 15.0..190.0) {
                val secondLast = sorted.getOrNull(sorted.size - 2)
                if (secondLast != null && remainingLast <= 35.0) {
                    val remainingSecondLast = totalDurationSeconds - secondLast.startSeconds
                    if (remainingSecondLast in 45.0..210.0) {
                        return secondLast.startSeconds
                    }
                }
                return last.startSeconds
            }
        }

        if (!isTvEpisode) return null

        // Default fallback when no DB or chapter marker is found: trigger earlier (~115s before end for 35m+ episodes,
        // ~85s for 18-35m sitcoms/anime) so the popup appears at the start of credits rather than after them.
        val leadSeconds = when {
            totalDurationSeconds >= 2100.0 -> 115.0
            totalDurationSeconds >= 1080.0 -> 85.0
            else -> 55.0
        }
        return (totalDurationSeconds - leadSeconds).coerceAtLeast(totalDurationSeconds * 0.85)
    }

    /**
     * Merges online API segments (`Intro`, `Recap`, `Outro`) with embedded container chapters.
     */
    fun mergeChapters(
        onlineChapters: List<VideoChapter>,
        containerChapters: List<VideoChapter>
    ): List<VideoChapter> {
        if (onlineChapters.isEmpty()) return containerChapters.sortedBy { it.startSeconds }
        if (containerChapters.isEmpty()) return onlineChapters.sortedBy { it.startSeconds }

        val merged = mutableListOf<VideoChapter>()
        merged.addAll(onlineChapters)

        for (cont in containerChapters) {
            val overlapsOnline = onlineChapters.any { online ->
                abs(online.startSeconds - cont.startSeconds) < 12.0
            }
            if (!overlapsOnline) {
                merged.add(cont)
            }
        }
        return merged.sortedBy { it.startSeconds }
    }
}

/**
 * Online Intro / Recap / Outro timestamp resolver querying community segment APIs
 * (`TheIntroDB` / `IntroDB`) by TMDb ID / IMDb ID, season, and episode number.
 */
object IntroSkipClient {
    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    suspend fun fetchEpisodeSegments(
        httpClient: HttpClient,
        tmdbId: Int?,
        imdbId: String?,
        seasonNumber: Int,
        episodeNumber: Int
    ): List<VideoChapter> = withTimeoutOrNull(3500L) {
        coroutineScope {
            val jobs = buildList {
                if (tmdbId != null && tmdbId > 0) {
                    add(
                        async {
                            fetchFromUrl(
                                httpClient,
                                "https://api.theintrodb.org/v1/media?tmdb_id=$tmdbId&season=$seasonNumber&episode=$episodeNumber"
                            )
                        }
                    )
                }
                if (!imdbId.isNullOrBlank()) {
                    add(
                        async {
                            fetchFromUrl(
                                httpClient,
                                "https://api.introdb.app/segments?imdb_id=${imdbId.trim()}&season=$seasonNumber&episode=$episodeNumber"
                            )
                        }
                    )
                    add(
                        async {
                            fetchFromUrl(
                                httpClient,
                                "https://api.theintrodb.org/v1/media?imdb_id=${imdbId.trim()}&season=$seasonNumber&episode=$episodeNumber"
                            )
                        }
                    )
                }
            }
            val allFound = jobs.flatMap { runCatching { it.await() }.getOrDefault(emptyList()) }
            allFound
                .filter { it.startSeconds >= 0.0 && (it.endSeconds == null || it.endSeconds > it.startSeconds + 5.0) }
                .distinctBy { "${it.title}_${it.startSeconds.roundToInt()}" }
                .sortedBy { it.startSeconds }
        }
    } ?: emptyList()

    private suspend fun fetchFromUrl(httpClient: HttpClient, url: String): List<VideoChapter> {
        val response = runCatching { httpClient.get(url) }.getOrNull() ?: return emptyList()
        if (!response.status.isSuccess()) return emptyList()
        val body = runCatching { response.bodyAsText() }.getOrNull().orEmpty()
        if (body.isBlank()) return emptyList()
        return parseSegmentsJson(body)
    }

    internal fun parseSegmentsJson(rawJson: String): List<VideoChapter> {
        val root = runCatching { lenientJson.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
        val chapters = mutableListOf<VideoChapter>()

        fun extractTimePair(obj: JsonObject, defaultTitle: String): VideoChapter? {
            val startRaw = obj["start_ms"]?.let { (it as? JsonPrimitive)?.doubleOrNull?.div(1000.0) }
                ?: obj["startMs"]?.let { (it as? JsonPrimitive)?.doubleOrNull?.div(1000.0) }
                ?: obj["start_sec"]?.let { (it as? JsonPrimitive)?.doubleOrNull }
                ?: obj["start"]?.let { (it as? JsonPrimitive)?.doubleOrNull }
                ?: obj["startTime"]?.let { (it as? JsonPrimitive)?.doubleOrNull }
                ?: return null

            val endRaw = obj["end_ms"]?.let { (it as? JsonPrimitive)?.doubleOrNull?.div(1000.0) }
                ?: obj["endMs"]?.let { (it as? JsonPrimitive)?.doubleOrNull?.div(1000.0) }
                ?: obj["end_sec"]?.let { (it as? JsonPrimitive)?.doubleOrNull }
                ?: obj["end"]?.let { (it as? JsonPrimitive)?.doubleOrNull }
                ?: obj["endTime"]?.let { (it as? JsonPrimitive)?.doubleOrNull }

            // Handle millisecond values passed in generic start/end fields
            val startSec = if (startRaw > 15_000.0) startRaw / 1000.0 else startRaw
            val endSec = endRaw?.let { if (it > 15_000.0) it / 1000.0 else it }

            if (endSec != null && endSec <= startSec + 3.0) return null
            return VideoChapter(
                title = defaultTitle,
                startSeconds = startSec,
                endSeconds = endSec
            )
        }

        fun inspectElement(el: JsonElement) {
            when (el) {
                is JsonObject -> {
                    // Direct keys: "intro", "recap", "outro", "credits", "ending"
                    val keyMapping = listOf(
                        "intro" to "Intro",
                        "opening" to "Intro",
                        "recap" to "Recap",
                        "outro" to "Outro",
                        "credits" to "Outro",
                        "ending" to "Outro"
                    )
                    for ((key, title) in keyMapping) {
                        val sub = el[key]
                        if (sub is JsonObject) {
                            extractTimePair(sub, title)?.let { chapters.add(it) }
                        } else if (sub is JsonArray) {
                            sub.firstOrNull()?.let { first ->
                                if (first is JsonObject) {
                                    extractTimePair(first, title)?.let { chapters.add(it) }
                                }
                            }
                        }
                    }

                    // Segment item with "type" / "segmentType" field
                    val typeStr = (el["type"] as? JsonPrimitive)?.contentOrNull?.lowercase()
                        ?: (el["segmentType"] as? JsonPrimitive)?.contentOrNull?.lowercase()
                        ?: (el["category"] as? JsonPrimitive)?.contentOrNull?.lowercase()
                    if (typeStr != null) {
                        val mappedTitle = when {
                            typeStr.contains("intro") || typeStr == "op" || typeStr.contains("opening") -> "Intro"
                            typeStr.contains("recap") -> "Recap"
                            typeStr.contains("outro") || typeStr.contains("credit") || typeStr == "ed" || typeStr.contains("ending") -> "Outro"
                            else -> null
                        }
                        if (mappedTitle != null) {
                            extractTimePair(el, mappedTitle)?.let { chapters.add(it) }
                        }
                    }

                    // Nested containers ("segments", "data", "results", "timestamps")
                    for (containerKey in listOf("segments", "data", "results", "timestamps")) {
                        el[containerKey]?.let { inspectElement(it) }
                    }
                }
                is JsonArray -> {
                    el.forEach { inspectElement(it) }
                }
                else -> {}
            }
        }

        inspectElement(root)
        return chapters
    }
}

/**
 * Selects the best stream for the next episode based on the stream the user is currently watching,
 * prioritizing matching addon source, bingeGroup, language, resolution, codec, and file size (`sizeBytes`) similarity.
 */
object NextEpisodeStreamMatcher {
    private val EPISODE_TOKEN_STRIP_REGEX = Regex(
        """\b(?:s\d{1,2}\s*[._-]?\s*e\d{1,3}|\d{1,2}x\d{1,3}|e\d{1,3}|ep\d{1,3})\b""",
        RegexOption.IGNORE_CASE
    )

    fun selectBestNextEpisodeStream(
        currentStream: ResolvedStream?,
        candidates: List<ResolvedStream>
    ): ResolvedStream? {
        if (candidates.isEmpty()) return null
        if (currentStream == null) return candidates.first()

        val currentTokens = extractReleaseTokens(currentStream.title)

        return candidates.maxByOrNull { cand ->
            scoreCandidateSimilarity(currentStream, currentTokens, cand)
        }
    }

    internal fun scoreCandidateSimilarity(
        currentStream: ResolvedStream,
        currentTokens: Set<String>,
        candidate: ResolvedStream
    ): Int {
        var score = candidate.score / 5

        // 1. Same addon source
        if (candidate.sourceAddonId == currentStream.sourceAddonId) {
            score += 3000
        }

        // 2. Same Stremio bingeGroup
        if (!currentStream.bingeGroup.isNullOrBlank() &&
            currentStream.bingeGroup == candidate.bingeGroup
        ) {
            score += 4500
        }

        // 3. Language match
        if (currentStream.language != "?" && candidate.language == currentStream.language) {
            score += 2500
        } else if (
            (currentStream.language.contains("CZ") && candidate.language.contains("CZ")) ||
            (currentStream.language.contains("SK") && candidate.language.contains("SK"))
        ) {
            score += 1600
        }

        // 4. Resolution match
        if (currentStream.resolution != "?" && candidate.resolution == currentStream.resolution) {
            score += 2200
        }

        // 5. Container & Codec family match
        if (candidate.isMkv == currentStream.isMkv) {
            score += 600
        }
        val curHevc = currentStream.codecs.contains("HEVC", ignoreCase = true) ||
            currentStream.codecs.contains("265", ignoreCase = true)
        val candHevc = candidate.codecs.contains("HEVC", ignoreCase = true) ||
            candidate.codecs.contains("265", ignoreCase = true)
        if (curHevc == candHevc) {
            score += 900
        }

        // 6. File size similarity (episodes from the same rip/encode have very similar file sizes)
        val curSize = currentStream.sizeBytes
        val candSize = candidate.sizeBytes
        if (curSize > 0L && candSize > 0L) {
            val minSize = min(curSize, candSize).toDouble()
            val maxSize = max(curSize, candSize).toDouble()
            val sizeRatio = (minSize / maxSize).coerceIn(0.0, 1.0)

            score += when {
                sizeRatio >= 0.92 -> 4200 // Within 8% of current episode's file size
                sizeRatio >= 0.85 -> 3400 // Within 15% of current episode's file size
                sizeRatio >= 0.75 -> 2400 // Within 25% of current episode's file size
                sizeRatio >= 0.65 -> 1400 // Within 35% of current episode's file size
                else -> 0
            }
            score += (sizeRatio * 1000.0).roundToInt()
        }

        // 7. Release filename token overlap (matching release group / ripper / audio tags)
        if (currentTokens.isNotEmpty()) {
            val candTokens = extractReleaseTokens(candidate.title)
            val shared = currentTokens.intersect(candTokens).size
            val overlapRatio = shared.toDouble() / currentTokens.size.toDouble()
            score += (overlapRatio * 1800.0).roundToInt()
        }

        return score
    }

    private fun extractReleaseTokens(title: String): Set<String> {
        val withoutEp = EPISODE_TOKEN_STRIP_REGEX.replace(title, " ")
        return QueryNormalizer.normalizeText(withoutEp)
            .split(' ')
            .filter { it.length >= 2 }
            .toSet()
    }
}

/**
 * Multi-format external subtitle parser supporting SRT, WebVTT, and SubStation Alpha (ASS/SSA).
 */
object SubtitleParser {
    private val SRT_VTT_TIMECODE_REGEX = Regex(
        """(?:(\d{1,2}):)?(\d{2}):(\d{2})[.,](\d{3})\s*-->\s*(?:(\d{1,2}):)?(\d{2}):(\d{2})[.,](\d{3})"""
    )
    private val ASS_TIMECODE_REGEX = Regex("""(\d+):(\d{2}):(\d{2})\.(\d{2})""")
    private val ASS_TAG_STRIP_REGEX = Regex("""\{[^}]*\}""")
    private val HTML_TAG_STRIP_REGEX = Regex("""<[^>]*>""")

    fun parse(content: String, format: SubtitleFormat): List<SubtitleCue> = when (format) {
        SubtitleFormat.ASS -> parseAss(content)
        SubtitleFormat.SRT, SubtitleFormat.VTT -> parseSrtOrVtt(content)
    }

    fun findActiveSubtitleText(cues: List<SubtitleCue>, positionMs: Long): String? =
        cues.firstOrNull { positionMs in it.startMs..it.endMs }?.text

    private fun parseSrtOrVtt(content: String): List<SubtitleCue> {
        val normalized = content.replace("\r\n", "\n").replace("\r", "\n")
        val blocks = normalized.split(Regex("""\n\s*\n"""))
        val cues = mutableListOf<SubtitleCue>()

        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty() || lines.first().startsWith("WEBVTT", ignoreCase = true)) continue

            val timeLineIdx = lines.indexOfFirst { SRT_VTT_TIMECODE_REGEX.containsMatchIn(it) }
            if (timeLineIdx < 0) continue

            val match = SRT_VTT_TIMECODE_REGEX.find(lines[timeLineIdx]) ?: continue
            val startMs = toMillis(
                match.groupValues[1].toLongOrNull() ?: 0L,
                match.groupValues[2].toLong(),
                match.groupValues[3].toLong(),
                match.groupValues[4].toLong()
            )
            val endMs = toMillis(
                match.groupValues[5].toLongOrNull() ?: 0L,
                match.groupValues[6].toLong(),
                match.groupValues[7].toLong(),
                match.groupValues[8].toLong()
            )
            val text = lines.subList(timeLineIdx + 1, lines.size)
                .joinToString("\n") { it.replace(HTML_TAG_STRIP_REGEX, "") }
                .trim()

            if (text.isNotEmpty()) {
                cues.add(SubtitleCue(startMs = startMs, endMs = endMs, text = text))
            }
        }
        return cues
    }

    private fun parseAss(content: String): List<SubtitleCue> {
        val cues = mutableListOf<SubtitleCue>()
        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (!line.startsWith("Dialogue:", ignoreCase = true)) continue
            val parts = line.substringAfter("Dialogue:").split(',', limit = 10)
            if (parts.size < 10) continue
            val startMs = parseAssTime(parts[1].trim()) ?: continue
            val endMs = parseAssTime(parts[2].trim()) ?: continue
            val cleanText = parts[9]
                .replace(ASS_TAG_STRIP_REGEX, "")
                .replace("\\N", "\n")
                .replace("\\n", "\n")
                .trim()
            if (cleanText.isNotEmpty()) {
                cues.add(SubtitleCue(startMs = startMs, endMs = endMs, text = cleanText))
            }
        }
        return cues
    }

    private fun parseAssTime(raw: String): Long? {
        val match = ASS_TIMECODE_REGEX.find(raw) ?: return null
        val h = match.groupValues[1].toLong()
        val m = match.groupValues[2].toLong()
        val s = match.groupValues[3].toLong()
        val cs = match.groupValues[4].toLong()
        return ((h * 3600L + m * 60L + s) * 1000L) + (cs * 10L)
    }

    private fun toMillis(h: Long, m: Long, s: Long, ms: Long): Long =
        ((h * 3600L + m * 60L + s) * 1000L) + ms
}

/**
 * Multiplatform player backend contract (ExoPlayer on Android/TV, libmpv via JNA on Desktop).
 */
interface MediaPlayerBackend {
    val backendName: String
    val state: StateFlow<PlayerState>

    suspend fun open(
        url: String,
        headers: Map<String, String> = emptyMap(),
        startPositionMs: Long = 0L,
        externalSubtitles: List<ExternalSubtitleTrack> = emptyList(),
        chapters: List<VideoChapter> = emptyList(),
        isTvEpisode: Boolean = false
    )

    fun setExternalChapters(chapters: List<VideoChapter>) {}
    fun play()
    fun pause()
    fun stop() {
        pause()
    }
    fun togglePlayPause()
    fun seekTo(positionMs: Long)
    fun skipIntro()
    fun selectAudioTrack(index: Int)
    fun selectSubtitleTrack(index: Int)
    fun setPlaybackSpeed(speed: Float) {}
    fun addExternalSubtitle(track: ExternalSubtitleTrack, rawSubtitleContent: String? = null)
    fun release()
}

expect fun createPlatformPlayerBackend(): MediaPlayerBackend

@Composable
expect fun PlatformVideoSurface(
    backend: MediaPlayerBackend,
    modifier: Modifier = Modifier
)
