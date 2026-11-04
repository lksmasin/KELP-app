package page.kelp.core.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import page.kelp.core.addon.ExternalSubtitleTrack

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
 * Detects Intro ("Skip Intro") and Outro ("Auto-Play Next Episode") chapters from media chapter lists.
 */
object ChapterDetector {
    private val INTRO_KEYWORDS = listOf(
        "intro", "opening", "znělka", "znelka", "op1", "op2", "start", "úvod", "uvod", "předehra", "predehra"
    )
    private val OUTRO_KEYWORDS = listOf(
        "credits", "ending", "outro", "titulky", "závěr", "zaver", "ed1", "ed2", "end credits", "preview", "next episode"
    )
    private val GENERIC_CHAPTER_REGEX = Regex(
        """^(?:kapitola|chapter|part|část|cast|\d+)[\s.\d]*$""",
        RegexOption.IGNORE_CASE
    )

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
            val matchesKeyword = INTRO_KEYWORDS.any { titleLower.contains(it) } ||
                titleLower == "op" || titleLower.startsWith("op ")

            if (matchesKeyword) {
                return chapter.copy(endSeconds = nextStart)
            }

            // Fallback heuristic for TV episodes: first chapter at 0:00 with generic name lasting 60s..300s
            if (isTvEpisode && i == 0 && chapter.startSeconds <= 5.0) {
                val lengthSec = nextStart - chapter.startSeconds
                if (lengthSec in 55.0..300.0 && GENERIC_CHAPTER_REGEX.matches(titleLower)) {
                    return chapter.copy(endSeconds = nextStart)
                }
            }
        }
        return null
    }

    fun findOutroStartSeconds(
        chapters: List<VideoChapter>,
        totalDurationSeconds: Double
    ): Double? {
        if (totalDurationSeconds <= 120.0) return null
        val sorted = chapters.sortedBy { it.startSeconds }

        for (i in sorted.indices) {
            val chapter = sorted[i]
            val titleLower = chapter.title.trim().lowercase()
            val matchesKeyword = OUTRO_KEYWORDS.any { titleLower.contains(it) } ||
                titleLower == "ed" || titleLower.startsWith("ed ")
            if (matchesKeyword && chapter.startSeconds > totalDurationSeconds * 0.7) {
                return chapter.startSeconds
            }
        }

        // Fallback: if >= 3 chapters, check if last chapter starts in the final 3 minutes
        if (sorted.size >= 3) {
            val last = sorted.last()
            val remaining = totalDurationSeconds - last.startSeconds
            if (remaining in 15.0..180.0) {
                return last.startSeconds
            }
        }

        // Default trigger 35 seconds before end
        return (totalDurationSeconds - 35.0).coerceAtLeast(totalDurationSeconds * 0.92)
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

    fun play()
    fun pause()
    fun togglePlayPause()
    fun seekTo(positionMs: Long)
    fun skipIntro()
    fun selectAudioTrack(index: Int)
    fun selectSubtitleTrack(index: Int)
    fun addExternalSubtitle(track: ExternalSubtitleTrack, rawSubtitleContent: String? = null)
    fun release()
}

expect fun createPlatformPlayerBackend(): MediaPlayerBackend

@Composable
expect fun PlatformVideoSurface(
    backend: MediaPlayerBackend,
    modifier: Modifier = Modifier
)
