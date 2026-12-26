package page.kelp.core.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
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
    val endSeconds: Double? = null,
    val referenceDurationSeconds: Double? = null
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
    val subtitleDelayMs: Int = 0,
    val errorMessage: String? = null,
    val isLiveStream: Boolean = false,
    val isSeekable: Boolean = true,
    val isDynamicLiveWindow: Boolean = false,
    val liveWindowDurationMs: Long = 0L,
    val liveOffsetMs: Long = 0L,
    val streamVideoWidth: Int = 0,
    val streamVideoHeight: Int = 0,
    val streamVideoFps: Float = 0f,
    val streamVideoCodec: String = "",
    val streamAudioCodec: String = "",
    val streamAudioChannels: Int = 0,
    val isReconnecting: Boolean = false,
    val volumePercent: Int = 100,
    val isMuted: Boolean = false
) {
    val progress: Double
        get() = if (durationMs > 0L) (positionMs.toDouble() / durationMs.toDouble()).coerceIn(0.0, 1.0) else 0.0

    val positionSeconds: Int
        get() = (positionMs / 1000L).toInt()

    val durationSeconds: Int
        get() = (durationMs / 1000L).toInt()

    val canSeek: Boolean
        get() = if (isLiveStream) {
            isSeekable && (liveWindowDurationMs > 15_000L || durationMs > 15_000L)
        } else {
            isSeekable && durationMs > 0L
        }

    val isBehindLiveEdge: Boolean
        get() = isLiveStream && canSeek && liveOffsetMs > 15_000L

    val detectedResolutionLabel: String
        get() = when {
            streamVideoHeight >= 2000 || streamVideoWidth >= 3600 -> "4K"
            streamVideoHeight >= 1350 || streamVideoWidth >= 2400 -> "1440p"
            streamVideoHeight >= 1000 || streamVideoWidth >= 1800 -> "1080p"
            streamVideoHeight >= 680 || streamVideoWidth >= 1200 -> "720p"
            streamVideoHeight >= 520 -> "576p"
            streamVideoHeight >= 400 -> "480p"
            streamVideoHeight > 0 -> "${streamVideoHeight}p"
            else -> ""
        }

    val technicalSummaryLine: String
        get() {
            val resPart = buildString {
                if (detectedResolutionLabel.isNotEmpty()) {
                    append(detectedResolutionLabel)
                    if (streamVideoFps >= 20f) {
                        append(" ")
                        append(streamVideoFps.roundToInt())
                        append("fps")
                    }
                }
            }
            val vCodec = formatShortCodecLabel(streamVideoCodec)
            val aCodec = buildString {
                val shortA = formatShortCodecLabel(streamAudioCodec)
                if (shortA.isNotEmpty()) {
                    append(shortA)
                    when {
                        streamAudioChannels >= 8 -> append(" 7.1")
                        streamAudioChannels >= 6 -> append(" 5.1")
                        streamAudioChannels == 2 -> append(" 2.0")
                    }
                }
            }
            return listOf(resPart, vCodec, aCodec).filter { it.isNotEmpty() }.joinToString("  •  ")
        }

    companion object {
        fun formatShortCodecLabel(raw: String): String {
            val lower = raw.trim().lowercase()
            if (lower.isEmpty()) return ""
            return when {
                lower.contains("hevc") || lower.contains("h265") || lower.contains("h.265") -> "HEVC"
                lower.contains("avc") || lower.contains("h264") || lower.contains("h.264") -> "H.264"
                lower.contains("av01") || lower.contains("av1") -> "AV1"
                lower.contains("vp9") -> "VP9"
                lower.contains("mpeg2") || lower.contains("mp2v") -> "MPEG-2"
                lower.contains("eac3") || lower.contains("ec-3") -> "DD+"
                lower.contains("ac3") || lower.contains("ac-3") -> "AC3"
                lower.contains("mp4a") || lower.contains("aac") -> "AAC"
                lower.contains("mp2") || lower.contains("mpeg-l2") -> "MP2"
                lower.contains("opus") -> "Opus"
                lower.contains("dts") -> "DTS"
                lower.contains("truehd") -> "TrueHD"
                lower.contains("flac") -> "FLAC"
                else -> raw.trim().uppercase().take(10)
            }
        }
    }
}

/**
 * Detects Intro ("Skip Intro"), Recap, and Outro ("Auto-Play Next Episode") chapters
 * from both online segment APIs and embedded MKV/MP4 container chapters, and aligns
 * online timestamps to the currently playing file's frame rate (e.g. PAL 25 fps vs
 * NTSC 23.976 fps speedup), cut duration, and embedded chapters.
 */
object ChapterDetector {
    const val NTSC_FILM_FPS: Double = 24000.0 / 1001.0 // ~23.976024 fps
    const val PAL_FPS: Double = 25.0
    const val PAL_FROM_NTSC_SCALE: Double = NTSC_FILM_FPS / PAL_FPS // ~0.959041 (-4.096%)
    const val NTSC_FROM_PAL_SCALE: Double = PAL_FPS / NTSC_FILM_FPS // ~1.042708 (+4.271%)

    private val RECAP_KEYWORDS = listOf(
        "recap", "previously", "minule", "shrnutí", "shrnuti", "rekapitul"
    )
    private val INTRO_KEYWORDS = listOf(
        "intro", "opening", "znělka", "znelka", "op1", "op2", "úvod", "uvod",
        "předehra", "predehra", "theme", "title sequence", "main titles",
        "recap", "previously", "minule", "shrnutí", "shrnuti", "rekapitul"
    )
    private val OUTRO_KEYWORDS = listOf(
        "credits", "ending", "outro", "titulky", "závěr", "zaver", "ed1", "ed2",
        "end credits", "closing", "preview", "next episode", "epilog"
    )
    private val GENERIC_CHAPTER_REGEX = Regex(
        """^(?:kapitola|chapter|part|část|cast|scene|scéna|\d+|\d{2}:\d{2}(?::\d{2})?(?:\.\d+)?)[\s.\-_:\d]*$""",
        RegexOption.IGNORE_CASE
    )

    fun isPalFrameRate(fps: Float): Boolean =
        fps in 24.75f..25.25f || fps in 49.5f..50.5f

    fun isNtscFilmFrameRate(fps: Float): Boolean =
        fps in 23.75f..24.25f || fps in 29.75f..30.25f || fps in 59.5f..60.5f

    fun isRecapTitle(title: String): Boolean {
        val lower = title.trim().lowercase()
        return RECAP_KEYWORDS.any { lower.contains(it) }
    }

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
        val hasExplicitIntro = sorted.any { isIntroTitle(it.title) }

        for (i in sorted.indices) {
            val chapter = sorted[i]
            val nextStart = chapter.endSeconds ?: sorted.getOrNull(i + 1)?.startSeconds ?: continue
            val titleLower = chapter.title.trim().lowercase()

            if (isIntroTitle(titleLower)) {
                val effectiveStart = (chapter.startSeconds - 0.5).coerceAtLeast(0.0)
                val effectiveEnd = (nextStart - 0.75).coerceAtLeast(effectiveStart + 0.5)
                if (currentPositionSeconds >= effectiveStart && currentPositionSeconds < effectiveEnd) {
                    return chapter.copy(endSeconds = nextStart)
                }
                continue
            }

            if (hasExplicitIntro) continue

            if (currentPositionSeconds < chapter.startSeconds || currentPositionSeconds >= nextStart - 1.0) {
                continue
            }

            if (isTvEpisode && (titleLower.isBlank() || GENERIC_CHAPTER_REGEX.matches(titleLower))) {
                val lengthSec = nextStart - chapter.startSeconds
                // Heuristic 1: First chapter at 0:00 lasting 15s..130s (direct opening credits, never a long cold open)
                if (i == 0 && chapter.startSeconds <= 8.0 && lengthSec in 15.0..130.0) {
                    return chapter.copy(
                        title = "Intro",
                        endSeconds = nextStart
                    )
                }
                // Heuristic 2: Second chapter after a 25s..420s cold open, lasting 10s..135s
                if (i == 1 && sorted.size >= 3) {
                    val prev = sorted[0]
                    val coldOpenLen = chapter.startSeconds - prev.startSeconds
                    if (prev.startSeconds <= 8.0 && coldOpenLen in 25.0..420.0 && lengthSec in 10.0..135.0) {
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
        val maxPlausibleStart = totalDurationSeconds - 3.0

        for (chapter in sorted) {
            if (isOutroTitle(chapter.title) &&
                chapter.startSeconds > totalDurationSeconds * 0.65 &&
                chapter.startSeconds < maxPlausibleStart
            ) {
                return chapter.startSeconds
            }
        }

        // Structural heuristic for unnamed MKV chapters: check last (or second-to-last before a short preview)
        val nonIntroChapters = sorted.filterNot { isIntroTitle(it.title) }
        if (nonIntroChapters.size >= 3) {
            val last = nonIntroChapters.last()
            val remainingLast = totalDurationSeconds - last.startSeconds
            if (last.startSeconds > totalDurationSeconds * 0.70 && remainingLast in 15.0..190.0) {
                val secondLast = nonIntroChapters.getOrNull(nonIntroChapters.size - 2)
                if (secondLast != null && remainingLast <= 35.0) {
                    val remainingSecondLast = totalDurationSeconds - secondLast.startSeconds
                    if (secondLast.startSeconds > totalDurationSeconds * 0.70 && remainingSecondLast in 45.0..210.0) {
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
     * Aligns online community segments (IntroDB / TheIntroDB) to the actual playing video's
     * duration, frame rate (PAL 25/50 fps speedup vs NTSC 23.976 fps), missing opening recap,
     * and embedded container chapter boundaries.
     */
    fun alignOnlineChapters(
        onlineChapters: List<VideoChapter>,
        totalDurationSeconds: Double,
        videoFrameRate: Float = 0f,
        containerChapters: List<VideoChapter> = emptyList()
    ): List<VideoChapter> {
        if (onlineChapters.isEmpty()) return emptyList()
        if (totalDurationSeconds <= 120.0) return onlineChapters.sortedBy { it.startSeconds }

        val explicitRefDur = onlineChapters
            .mapNotNull { it.referenceDurationSeconds }
            .filter { it > 120.0 }
            .maxOrNull()
        val primaryOutro = onlineChapters
            .filter { isOutroTitle(it.title) }
            .maxByOrNull { it.startSeconds }
        val outroEndDur = primaryOutro?.endSeconds?.takeIf { it > 120.0 }
        val refDuration = explicitRefDur ?: outroEndDur

        val openingRecap = onlineChapters.firstOrNull {
            isRecapTitle(it.title) && it.startSeconds <= 15.0 && it.endSeconds != null
        }
        val recapDuration = openingRecap
            ?.let { it.endSeconds!! - it.startSeconds }
            ?.takeIf { it in 10.0..180.0 }
        val primaryIntro = onlineChapters.firstOrNull {
            isIntroTitle(it.title) && !isRecapTitle(it.title)
        }

        fun matchesContainerBoundary(timeSec: Double, toleranceSec: Double = 3.5): Boolean =
            containerChapters.any { abs(it.startSeconds - timeSec) <= toleranceSec }

        val palFps = isPalFrameRate(videoFrameRate)
        val ntscFps = isNtscFilmFrameRate(videoFrameRate)
        val unknownFps = videoFrameRate <= 0f

        var dropRecap = false
        var shiftBeforeScale = 0.0
        var scaleFactor = 1.0

        if (refDuration != null) {
            val ratio = totalDurationSeconds / refDuration
            val delta = totalDurationSeconds - refDuration

            // 1. Combined missing opening recap + PAL 25 fps speedup (e.g. 25 fps cut without "Previously on...")
            if (recapDuration != null && (refDuration - recapDuration) > 120.0) {
                val ratioNoRecap = totalDurationSeconds / (refDuration - recapDuration)
                val palNoRecapMatch = (palFps && ratioNoRecap in 0.940..0.976) ||
                    (unknownFps && ratioNoRecap in 0.950..0.967)
                if (palNoRecapMatch &&
                    abs(ratioNoRecap - PAL_FROM_NTSC_SCALE) < abs(ratio - PAL_FROM_NTSC_SCALE) - 0.008
                ) {
                    dropRecap = true
                    shiftBeforeScale = -recapDuration
                    scaleFactor = PAL_FROM_NTSC_SCALE
                }
            }

            if (scaleFactor == 1.0 && !dropRecap) {
                // 2. Direct PAL 25/50 fps speedup vs 23.976 fps reference (~0.95904x duration)
                val palMatch = (palFps && ratio in 0.935..0.978) ||
                    (unknownFps && ratio in 0.948..0.968 &&
                        (recapDuration == null || abs(delta + recapDuration) > 12.0))

                // 3. Reverse NTSC 23.976/24 fps slowdown vs 25 fps PAL reference (~1.04271x duration)
                val ntscMatch = (ntscFps && ratio in 1.024..1.062) ||
                    (unknownFps && ratio in 1.033..1.052)

                when {
                    palMatch -> {
                        scaleFactor = PAL_FROM_NTSC_SCALE
                    }
                    ntscMatch -> {
                        scaleFactor = NTSC_FROM_PAL_SCALE
                    }
                    // 4. Same FPS, missing opening recap (actualDuration ≈ refDuration - recapDuration)
                    recapDuration != null && delta < -10.0 && abs(delta + recapDuration) <= 10.0 -> {
                        dropRecap = true
                        shiftBeforeScale = delta
                    }
                    // 5. Same FPS, different cut confirmed by embedded MKV/MP4 chapter boundary
                    abs(delta) in 8.0..180.0 &&
                        primaryIntro != null &&
                        primaryIntro.startSeconds >= 20.0 &&
                        containerChapters.size >= 2 -> {
                        val shiftedIntro = primaryIntro.startSeconds + delta
                        if (shiftedIntro >= 0.0 &&
                            !matchesContainerBoundary(primaryIntro.startSeconds, 4.0) &&
                            matchesContainerBoundary(shiftedIntro, 3.5)
                        ) {
                            shiftBeforeScale = delta
                        }
                    }
                }
            }
        } else if (palFps) {
            // Fallback when API omitted outro end time / group_duration_ms (e.g. open-ended credits):
            // detect PAL speedup via out-of-bounds outro or container chapter alignment.
            val outroPastEnd = primaryOutro != null &&
                primaryOutro.startSeconds >= totalDurationSeconds - 8.0 &&
                (primaryOutro.startSeconds * PAL_FROM_NTSC_SCALE) in (totalDurationSeconds * 0.78)..(totalDurationSeconds - 8.0)
            val introMatchesPalChapter = primaryIntro != null &&
                primaryIntro.startSeconds >= 60.0 &&
                containerChapters.size >= 2 &&
                !matchesContainerBoundary(primaryIntro.startSeconds, 5.0) &&
                matchesContainerBoundary(primaryIntro.startSeconds * PAL_FROM_NTSC_SCALE, 3.5)
            if (outroPastEnd || introMatchesPalChapter) {
                scaleFactor = PAL_FROM_NTSC_SCALE
            }
        }

        val aligned = mutableListOf<VideoChapter>()
        for (ch in onlineChapters) {
            if (dropRecap && openingRecap != null && ch == openingRecap) continue

            val newStart = ((ch.startSeconds + shiftBeforeScale) * scaleFactor).coerceAtLeast(0.0)
            val newEnd = ch.endSeconds?.let { ((it + shiftBeforeScale) * scaleFactor).coerceAtLeast(0.0) }

            if (isOutroTitle(ch.title)) {
                val outOfBounds = newStart >= totalDurationSeconds - 3.0 ||
                    (newEnd != null && newEnd > totalDurationSeconds + 10.0 && (totalDurationSeconds - newStart) < 12.0)
                if (outOfBounds) {
                    val creditsLen = newEnd?.let { (it - newStart).coerceIn(15.0, 150.0) }
                    if (creditsLen != null) {
                        val anchoredStart = (totalDurationSeconds - creditsLen)
                            .coerceAtLeast(totalDurationSeconds * 0.75)
                        aligned.add(
                            ch.copy(
                                startSeconds = anchoredStart,
                                endSeconds = totalDurationSeconds,
                                referenceDurationSeconds = totalDurationSeconds
                            )
                        )
                    }
                    // If endSeconds is null and startSeconds is past EOF, drop it so findOutroStartSeconds falls back safely.
                } else {
                    val clampedEnd = newEnd?.coerceAtMost(totalDurationSeconds)
                    aligned.add(
                        ch.copy(
                            startSeconds = newStart,
                            endSeconds = clampedEnd,
                            referenceDurationSeconds = totalDurationSeconds
                        )
                    )
                }
            } else {
                if (newStart >= totalDurationSeconds - 3.0) continue
                val clampedEnd = newEnd?.coerceAtMost(totalDurationSeconds)
                if (clampedEnd != null && clampedEnd <= newStart + 3.0) continue
                aligned.add(
                    ch.copy(
                        startSeconds = newStart,
                        endSeconds = clampedEnd,
                        referenceDurationSeconds = totalDurationSeconds
                    )
                )
            }
        }

        return aligned.sortedBy { it.startSeconds }
    }

    /**
     * Aligns online segments to the active video stream and merges them with embedded container chapters.
     */
    fun resolveEffectiveChapters(
        onlineChapters: List<VideoChapter>,
        containerChapters: List<VideoChapter>,
        totalDurationSeconds: Double,
        videoFrameRate: Float = 0f
    ): List<VideoChapter> {
        val alignedOnline = alignOnlineChapters(
            onlineChapters = onlineChapters,
            totalDurationSeconds = totalDurationSeconds,
            videoFrameRate = videoFrameRate,
            containerChapters = containerChapters
        )
        return mergeChapters(
            onlineChapters = alignedOnline,
            containerChapters = containerChapters,
            totalDurationSeconds = totalDurationSeconds
        )
    }

    /**
     * Merges online API segments (`Intro`, `Recap`, `Outro`) with embedded container chapters.
     * Explicitly named Intro/Outro chapters embedded in the container file take precedence over
     * online segments of the same category because container chapters are native to that exact encode.
     */
    fun mergeChapters(
        onlineChapters: List<VideoChapter>,
        containerChapters: List<VideoChapter>,
        totalDurationSeconds: Double = 0.0
    ): List<VideoChapter> {
        if (onlineChapters.isEmpty()) return containerChapters.sortedBy { it.startSeconds }
        if (containerChapters.isEmpty()) return onlineChapters.sortedBy { it.startSeconds }

        val containerHasExplicitIntro = containerChapters.any { ch ->
            if (!isIntroTitle(ch.title) || isRecapTitle(ch.title)) return@any false
            val end = ch.endSeconds ?: return@any false
            (end - ch.startSeconds) in 4.0..240.0
        }
        val containerHasExplicitOutro = containerChapters.any { ch ->
            if (!isOutroTitle(ch.title)) return@any false
            totalDurationSeconds <= 120.0 ||
                (ch.startSeconds > totalDurationSeconds * 0.65 && ch.startSeconds < totalDurationSeconds - 3.0)
        }

        val filteredOnline = onlineChapters.filter { ch ->
            when {
                containerHasExplicitIntro && isIntroTitle(ch.title) && !isRecapTitle(ch.title) -> false
                containerHasExplicitOutro && isOutroTitle(ch.title) -> false
                else -> true
            }
        }

        val merged = mutableListOf<VideoChapter>()
        merged.addAll(filteredOnline)

        for (cont in containerChapters) {
            val isExplicitContainerSpecial = (containerHasExplicitIntro && isIntroTitle(cont.title) && !isRecapTitle(cont.title)) ||
                (containerHasExplicitOutro && isOutroTitle(cont.title))
            val overlapsOnline = filteredOnline.any { online ->
                abs(online.startSeconds - cont.startSeconds) < 12.0
            }
            if (isExplicitContainerSpecial || !overlapsOnline) {
                merged.add(cont)
            }
        }
        return merged.sortedBy { it.startSeconds }
    }
}

/**
 * Online Intro / Recap / Outro timestamp resolver querying community segment APIs
 * (`TheIntroDB v4` / `IntroDB`) by TVDB ID / IMDb ID / TMDb ID, season, episode, and optional duration.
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
        episodeNumber: Int,
        tvdbId: Int? = null,
        durationMs: Long? = null
    ): List<VideoChapter> = withTimeoutOrNull(5000L) {
        coroutineScope {
            val durationParam = durationMs?.takeIf { it > 60_000L }?.let { "&duration_ms=$it" }.orEmpty()
            val theIntroDbUrl = when {
                tvdbId != null && tvdbId > 0 ->
                    "https://api.theintrodb.org/v4/media?tvdb_id=$tvdbId&season=$seasonNumber&episode=$episodeNumber$durationParam"
                !imdbId.isNullOrBlank() ->
                    "https://api.theintrodb.org/v4/media?imdb_id=${imdbId.trim()}&season=$seasonNumber&episode=$episodeNumber$durationParam"
                tmdbId != null && tmdbId > 0 ->
                    "https://api.theintrodb.org/v4/media?tmdb_id=$tmdbId&season=$seasonNumber&episode=$episodeNumber$durationParam"
                else -> null
            }

            val theIntroDbJob = theIntroDbUrl?.let { url ->
                async { fetchFromUrl(httpClient, url) }
            }
            val introDbJob = if (!imdbId.isNullOrBlank()) {
                async {
                    fetchFromUrl(
                        httpClient,
                        "https://api.introdb.app/segments?imdb_id=${imdbId.trim()}&season=$seasonNumber&episode=$episodeNumber"
                    )
                }
            } else {
                null
            }

            // Prefer TheIntroDB v4 segments first when available (supports duration_ms version matching),
            // then fill any missing categories from IntroDB without creating duplicate overlapping segments.
            val fromTheIntroDb = theIntroDbJob?.let { runCatching { it.await() }.getOrDefault(emptyList()) }.orEmpty()
            val fromIntroDb = introDbJob?.let { runCatching { it.await() }.getOrDefault(emptyList()) }.orEmpty()

            deduplicateOnlineSegments(fromTheIntroDb + fromIntroDb)
        }
    } ?: emptyList()

    internal fun deduplicateOnlineSegments(segments: List<VideoChapter>): List<VideoChapter> {
        val valid = segments.filter {
            it.startSeconds >= 0.0 && (it.endSeconds == null || it.endSeconds > it.startSeconds + 4.0)
        }
        val kept = mutableListOf<VideoChapter>()
        for (cand in valid) {
            val candCategory = segmentCategory(cand.title)
            val existingIdx = kept.indexOfFirst { existing ->
                segmentCategory(existing.title) == candCategory &&
                    (candCategory == "Outro" ||
                        abs(existing.startSeconds - cand.startSeconds) < 30.0 ||
                        rangesOverlap(existing, cand))
            }
            if (existingIdx < 0) {
                kept.add(cand)
            } else {
                val existing = kept[existingIdx]
                // Upgrade existing entry if the new candidate provides endSeconds or referenceDurationSeconds that were missing.
                val enrichedEnd = existing.endSeconds ?: cand.endSeconds
                val enrichedRef = existing.referenceDurationSeconds ?: cand.referenceDurationSeconds
                if (enrichedEnd != existing.endSeconds || enrichedRef != existing.referenceDurationSeconds) {
                    kept[existingIdx] = existing.copy(
                        endSeconds = enrichedEnd,
                        referenceDurationSeconds = enrichedRef
                    )
                }
            }
        }
        return kept.sortedBy { it.startSeconds }
    }

    private fun segmentCategory(title: String): String = when {
        ChapterDetector.isRecapTitle(title) -> "Recap"
        ChapterDetector.isOutroTitle(title) -> "Outro"
        else -> "Intro"
    }

    private fun rangesOverlap(a: VideoChapter, b: VideoChapter): Boolean {
        val aEnd = a.endSeconds ?: (a.startSeconds + 30.0)
        val bEnd = b.endSeconds ?: (b.startSeconds + 30.0)
        return a.startSeconds <= bEnd && b.startSeconds <= aEnd
    }

    private suspend fun fetchFromUrl(httpClient: HttpClient, url: String): List<VideoChapter> {
        val response = runCatching {
            httpClient.get(url) {
                header(HttpHeaders.UserAgent, "${page.kelp.KelpVersion.USER_AGENT_PRODUCT} (MediaCenter)")
            }
        }.getOrNull() ?: return emptyList()
        if (!response.status.isSuccess()) return emptyList()
        val body = runCatching { response.bodyAsText() }.getOrNull().orEmpty()
        if (body.isBlank()) return emptyList()
        return parseSegmentsJson(body)
    }

    internal fun parseSegmentsJson(rawJson: String): List<VideoChapter> {
        val root = runCatching { lenientJson.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
        val chapters = mutableListOf<VideoChapter>()
        var explicitRefDurationSec: Double? = null
        var postCreditsEndSec: Double? = null

        fun readTimestampSec(obj: JsonObject, msKeys: List<String>, secKeys: List<String>, genericKeys: List<String>): Double? {
            for (k in msKeys) {
                val v = (obj[k] as? JsonPrimitive)?.doubleOrNull
                if (v != null) return v / 1000.0
            }
            for (k in secKeys) {
                val v = (obj[k] as? JsonPrimitive)?.doubleOrNull
                if (v != null) return v
            }
            for (k in genericKeys) {
                val v = (obj[k] as? JsonPrimitive)?.doubleOrNull
                if (v != null) return if (v > 15_000.0) v / 1000.0 else v
            }
            return null
        }

        fun extractTimePair(obj: JsonObject, defaultTitle: String): VideoChapter? {
            val startParsed = readTimestampSec(
                obj,
                msKeys = listOf("start_ms", "startMs"),
                secKeys = listOf("start_sec", "startSec"),
                genericKeys = listOf("start", "startTime")
            )
            val endSec = readTimestampSec(
                obj,
                msKeys = listOf("end_ms", "endMs"),
                secKeys = listOf("end_sec", "endSec"),
                genericKeys = listOf("end", "endTime")
            )

            // In TheIntroDB v4, start_ms: null indicates the segment starts at 0:00 (beginning of file).
            val startSec = startParsed ?: if (endSec != null && !ChapterDetector.isOutroTitle(defaultTitle)) {
                0.0
            } else {
                return null
            }

            if (startSec < 0.0) return null
            if (endSec != null && endSec <= startSec + 3.0) return null
            // Intro/Recap segments require an end timestamp so Skip knows where to seek.
            if (endSec == null && !ChapterDetector.isOutroTitle(defaultTitle)) return null

            return VideoChapter(
                title = defaultTitle,
                startSeconds = startSec,
                endSeconds = endSec
            )
        }

        fun inspectElement(el: JsonElement) {
            when (el) {
                is JsonObject -> {
                    val rootDurSec = readTimestampSec(
                        el,
                        msKeys = listOf("group_duration_ms", "duration_ms", "durationMs"),
                        secKeys = listOf("group_duration_sec", "duration_sec", "durationSec"),
                        genericKeys = emptyList()
                    )
                    if (rootDurSec != null && rootDurSec > 120.0) {
                        explicitRefDurationSec = max(explicitRefDurationSec ?: 0.0, rootDurSec)
                    }

                    // Track post_credits end timestamp as a reference duration hint without treating it as Outro start.
                    val postCredits = el["post_credits"]
                    if (postCredits is JsonObject) {
                        val pcEnd = readTimestampSec(
                            postCredits,
                            msKeys = listOf("end_ms", "endMs"),
                            secKeys = listOf("end_sec", "endSec"),
                            genericKeys = listOf("end", "endTime")
                        )
                        if (pcEnd != null && pcEnd > 120.0) {
                            postCreditsEndSec = max(postCreditsEndSec ?: 0.0, pcEnd)
                        }
                    }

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
                            for (entry in sub) {
                                if (entry is JsonObject) {
                                    extractTimePair(entry, title)?.let { chapters.add(it) }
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
        val inferredRefDuration = explicitRefDurationSec
            ?: max(
                postCreditsEndSec ?: 0.0,
                chapters.filter { ChapterDetector.isOutroTitle(it.title) }
                    .mapNotNull { it.endSeconds }
                    .maxOrNull() ?: 0.0
            ).takeIf { it > 120.0 }

        val result = if (inferredRefDuration != null) {
            chapters.map { it.copy(referenceDurationSeconds = inferredRefDuration) }
        } else {
            chapters
        }
        return result.sortedBy { it.startSeconds }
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
 * Platform-neutral player engine configuration pushed from `KelpAppSettings` into ExoPlayer / libmpv.
 */
data class PlayerEngineConfig(
    val autoFrameRateEnabled: Boolean = false,
    val decoderMode: String = "auto",              // "auto", "hw", "sw"
    val tunnelingEnabled: Boolean = false,          // Android TV Media3 tunneling
    val bufferProfile: String = "balanced",         // "low", "balanced", "high", "max"
    val networkTimeoutSec: Int = 25,                // 15, 25, 45
    val preferredAudioLanguage: String = "app",     // "app", "cs", "sk", "en", "original"
    val preferredSubtitleLanguage: String = "off",  // "off", "app", "cs", "sk", "en"
    val appLanguageCode: String = "cs-CZ",
    val audioChannelMode: String = "auto",          // "auto", "stereo"
    val audioPassthroughEnabled: Boolean = false,
    val audioExclusiveEnabled: Boolean = false,     // Desktop libmpv
    val audioLoudnessNormEnabled: Boolean = false,
    val deinterlaceMode: String = "auto",           // "auto", "yes", "no" (Desktop libmpv)
    val desktopRenderResolution: String = "1080p",  // "720p", "1080p", "1440p", "2160p" (Desktop SW fallback)
    val desktopVideoOutput: String = "auto",        // "auto", "gpu", "gpu-next", "sw"
    val desktopGpuApi: String = "auto",             // "auto", "vulkan", "opengl", "d3d11"
    val desktopGpuProfile: String = "auto",         // "auto", "fast", "default", "high-quality"
    val desktopHdrToneMapping: String = "auto",     // "auto", "hable", "bt.2390", "spline", "reinhard", "clip"
    val desktopFastSeek: Boolean = true,            // hr-seek=no for instant 4K seeking
    val defaultResizeMode: String = "fit",          // "fit", "zoom", "fill"
    val defaultPlaybackSpeed: Float = 1.0f,         // 0.75..2.0
    val subtitleDelayMs: Int = 0,                   // -5000..+5000 ms
    val subtitleEncoding: String = "auto",          // "auto", "utf-8", "windows-1250", "iso-8859-2"
    val allowInsecureTls: Boolean = false           // Opt-in for self-signed WebDAV/LAN streams
) {
    fun resolvedAudioLanguageCodes(): List<String> =
        resolveLanguageCodes(preferredAudioLanguage, appLanguageCode)

    fun resolvedSubtitleLanguageCodes(): List<String> =
        if (preferredSubtitleLanguage.equals("off", ignoreCase = true)) {
            emptyList()
        } else {
            resolveLanguageCodes(preferredSubtitleLanguage, appLanguageCode)
        }

    companion object {
        fun resolveLanguageCodes(pref: String, appLanguageCode: String): List<String> {
            val effective = when (pref.trim().lowercase()) {
                "original", "none", "off" -> return emptyList()
                "app", "" -> appLanguageCode.trim().lowercase().substringBefore('-')
                else -> pref.trim().lowercase()
            }
            return when (effective) {
                "cs", "cz", "ces", "cze" -> listOf("cs", "ces", "cze", "sk", "slk", "slo")
                "sk", "slk", "slo" -> listOf("sk", "slk", "slo", "cs", "ces", "cze")
                "en", "eng" -> listOf("en", "eng")
                else -> listOf(effective)
            }
        }
    }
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
        isTvEpisode: Boolean = false,
        isLiveStream: Boolean = false
    )

    fun applyEngineConfig(config: PlayerEngineConfig) {}
    fun setSubtitleDelayMs(delayMs: Int) {}
    fun clearBlacklistedDecoders(): Int = 0
    fun getDiagnosticSummary(): String = backendName

    fun setExternalChapters(chapters: List<VideoChapter>) {}
    fun play()
    fun pause()
    fun stop() {
        pause()
    }
    fun togglePlayPause()
    fun seekTo(positionMs: Long)
    fun seekToLiveEdge() {}
    fun skipIntro()
    fun selectAudioTrack(index: Int)
    fun selectSubtitleTrack(index: Int)
    fun setPlaybackSpeed(speed: Float) {}
    fun setVolume(percent: Int) {}
    fun toggleMute() {}
    fun addExternalSubtitle(track: ExternalSubtitleTrack, rawSubtitleContent: String? = null)
    fun release()
}

expect fun createPlatformPlayerBackend(): MediaPlayerBackend

@Composable
expect fun PlatformVideoSurface(
    backend: MediaPlayerBackend,
    modifier: Modifier = Modifier
)
