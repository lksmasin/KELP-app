package page.kelp.core.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import page.kelp.core.addon.ExternalSubtitleTrack

/**
 * JNA FFI binding to native `libmpv` (`libmpv.so.2` / `libmpv.so` on Linux, `mpv-2.dll` / `libmpv-2.dll` on Windows).
 */
interface LibMpvNative : Library {
    fun mpv_create(): Pointer?
    fun mpv_initialize(handle: Pointer): Int
    fun mpv_command_string(handle: Pointer, args: String): Int
    fun mpv_set_property_string(handle: Pointer, name: String, data: String): Int
    fun mpv_get_property_string(handle: Pointer, name: String): String?
    fun mpv_terminate_destroy(handle: Pointer)

    companion object {
        fun loadOrNull(): LibMpvNative? {
            val candidates = listOf("mpv", "mpv.so.2", "mpv-2", "libmpv-2")
            for (name in candidates) {
                val loaded = runCatching {
                    Native.load(name, LibMpvNative::class.java)
                }.getOrNull()
                if (loaded != null) return loaded
            }
            return null
        }
    }
}

/**
 * Desktop media player backend powered by `libmpv` via JNA.
 * Falls back cleanly to an in-memory state driver when running headless or in CI without a native display.
 */
class LibMpvJnaBackend(
    private val nativeLib: LibMpvNative? = LibMpvNative.loadOrNull()
) : MediaPlayerBackend {

    override val backendName: String =
        if (nativeLib != null) "libmpv (JNA FFI)" else "libmpv (Headless State Engine)"

    private var mpvHandle: Pointer? = null
    private val _state = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = _state.asStateFlow()

    private var loadedCues: List<SubtitleCue> = emptyList()
    private var isTvEpisodeMode: Boolean = false
    var autoFrameRateEnabled: Boolean = true
    var videoResizeMode: Int = 0
        private set

    fun setResizeMode(mode: Int) {
        videoResizeMode = mode
        val handle = mpvHandle ?: return
        val lib = nativeLib ?: return
        when (mode) {
            1 -> { // Zoom / Crop
                lib.mpv_set_property_string(handle, "panscan", "1.0")
                lib.mpv_set_property_string(handle, "keepaspect", "yes")
            }
            2 -> { // Fill / Stretch
                lib.mpv_set_property_string(handle, "panscan", "0.0")
                lib.mpv_set_property_string(handle, "keepaspect", "no")
            }
            else -> { // Fit
                lib.mpv_set_property_string(handle, "panscan", "0.0")
                lib.mpv_set_property_string(handle, "keepaspect", "yes")
            }
        }
    }

    fun pollPlaybackTick(deltaMs: Long = 500L) {
        val current = _state.value
        if (!current.isPlaying) return
        val handle = mpvHandle
        val lib = nativeLib
        if (handle != null && lib != null) {
            val timePosSec = lib.mpv_get_property_string(handle, "time-pos")?.toDoubleOrNull()
            val durationSec = lib.mpv_get_property_string(handle, "duration")?.toDoubleOrNull()
            if (timePosSec != null) {
                val posMs = (timePosSec * 1000.0).toLong().coerceAtLeast(0L)
                val durMs = if (durationSec != null && durationSec > 0.0) {
                    (durationSec * 1000.0).toLong()
                } else {
                    current.durationMs
                }
                _state.value = current.copy(positionMs = posMs, durationMs = durMs)
                return
            }
        }
        val nextPos = (current.positionMs + deltaMs).coerceAtMost(current.durationMs)
        _state.value = current.copy(positionMs = nextPos)
    }

    init {
        val lib = nativeLib
        if (lib != null) {
            runCatching {
                val handle = lib.mpv_create()
                if (handle != null) {
                    lib.mpv_set_property_string(handle, "hwdec", "auto-safe")
                    lib.mpv_set_property_string(handle, "vo", "gpu")
                    lib.mpv_set_property_string(handle, "keep-open", "yes")
                    if (lib.mpv_initialize(handle) >= 0) {
                        mpvHandle = handle
                    }
                }
            }
        }
    }

    override suspend fun open(
        url: String,
        headers: Map<String, String>,
        startPositionMs: Long,
        externalSubtitles: List<ExternalSubtitleTrack>,
        chapters: List<VideoChapter>,
        isTvEpisode: Boolean
    ) {
        isTvEpisodeMode = isTvEpisode
        val defaultAudio = listOf(
            AudioTrackInfo(0, "aid_1", "Originální zvuk / Hlavní stopa", "cs", "eac3", 6),
            AudioTrackInfo(1, "aid_2", "English Audio Track", "en", "ac3", 6)
        )
        val mappedSubs = externalSubtitles.mapIndexed { idx, sub ->
            SubtitleTrackInfo(
                index = idx,
                id = sub.id,
                title = "${sub.language.uppercase()} (${sub.format.uppercase()})",
                language = sub.language,
                format = SubtitleFormat.fromFilenameOrFormat(sub.format),
                isExternal = true,
                externalUrl = sub.url
            )
        }

        val handle = mpvHandle
        val lib = nativeLib
        if (handle != null && lib != null) {
            if (headers.isNotEmpty()) {
                val joined = headers.entries.joinToString(",") { "${it.key}: ${it.value}" }
                lib.mpv_set_property_string(handle, "http-header-fields", joined)
            }
            if (startPositionMs > 0L) {
                lib.mpv_set_property_string(handle, "start", "${startPositionMs / 1000}")
            }
            lib.mpv_command_string(handle, "loadfile \"$url\" replace")
            for (sub in externalSubtitles) {
                lib.mpv_command_string(handle, "sub-add \"${sub.url}\" auto")
            }
        }

        val initialIntro = ChapterDetector.findActiveIntroChapter(
            chapters = chapters,
            currentPositionSeconds = startPositionMs / 1000.0,
            isTvEpisode = isTvEpisode
        )

        _state.value = PlayerState(
            isPlaying = true,
            isBuffering = false,
            isCompleted = false,
            positionMs = startPositionMs,
            durationMs = 3_600_000L, // Updated dynamically by libmpv time-pos/duration or stream metadata
            audioTracks = defaultAudio,
            subtitleTracks = mappedSubs,
            selectedAudioIndex = 0,
            selectedSubtitleIndex = if (mappedSubs.isNotEmpty()) 0 else -1,
            chapters = chapters,
            activeIntroChapter = initialIntro
        )
    }

    override fun play() {
        mpvHandle?.let { nativeLib?.mpv_set_property_string(it, "pause", "no") }
        _state.value = _state.value.copy(isPlaying = true)
    }

    override fun pause() {
        mpvHandle?.let { nativeLib?.mpv_set_property_string(it, "pause", "yes") }
        _state.value = _state.value.copy(isPlaying = false)
    }

    override fun togglePlayPause() {
        if (_state.value.isPlaying) pause() else play()
    }

    override fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(positionMs))
        val seconds = clamped / 1000.0
        mpvHandle?.let { nativeLib?.mpv_command_string(it, "seek $seconds absolute") }

        val activeIntro = ChapterDetector.findActiveIntroChapter(
            chapters = _state.value.chapters,
            currentPositionSeconds = seconds,
            isTvEpisode = isTvEpisodeMode
        )
        val outroStart = ChapterDetector.findOutroStartSeconds(
            chapters = _state.value.chapters,
            totalDurationSeconds = _state.value.durationMs / 1000.0
        )
        val showUpNext = isTvEpisodeMode && outroStart != null && seconds >= outroStart
        val activeCue = if (loadedCues.isNotEmpty() && _state.value.selectedSubtitleIndex >= 0) {
            SubtitleParser.findActiveSubtitleText(loadedCues, clamped)
        } else {
            null
        }

        _state.value = _state.value.copy(
            positionMs = clamped,
            activeIntroChapter = activeIntro,
            showUpNextPrompt = showUpNext,
            activeSubtitleText = activeCue
        )
    }

    override fun skipIntro() {
        val intro = _state.value.activeIntroChapter ?: return
        val endSec = intro.endSeconds ?: return
        seekTo((endSec * 1000.0).toLong())
    }

    override fun selectAudioTrack(index: Int) {
        mpvHandle?.let { nativeLib?.mpv_set_property_string(it, "aid", (index + 1).toString()) }
        _state.value = _state.value.copy(selectedAudioIndex = index)
    }

    override fun selectSubtitleTrack(index: Int) {
        mpvHandle?.let {
            val sidVal = if (index < 0) "no" else (index + 1).toString()
            nativeLib?.mpv_set_property_string(it, "sid", sidVal)
        }
        val activeCue = if (index >= 0 && loadedCues.isNotEmpty()) {
            SubtitleParser.findActiveSubtitleText(loadedCues, _state.value.positionMs)
        } else {
            null
        }
        _state.value = _state.value.copy(
            selectedSubtitleIndex = index,
            activeSubtitleText = activeCue
        )
    }

    override fun addExternalSubtitle(track: ExternalSubtitleTrack, rawSubtitleContent: String?) {
        val fmt = SubtitleFormat.fromFilenameOrFormat(track.format)
        if (!rawSubtitleContent.isNullOrBlank()) {
            loadedCues = SubtitleParser.parse(rawSubtitleContent, fmt)
        }
        mpvHandle?.let { nativeLib?.mpv_command_string(it, "sub-add \"${track.url}\" select") }

        val newIdx = _state.value.subtitleTracks.size
        val newTrack = SubtitleTrackInfo(
            index = newIdx,
            id = track.id,
            title = "${track.language.uppercase()} (${fmt.name})",
            language = track.language,
            format = fmt,
            isExternal = true,
            externalUrl = track.url
        )
        val activeCue = if (loadedCues.isNotEmpty()) {
            SubtitleParser.findActiveSubtitleText(loadedCues, _state.value.positionMs)
        } else {
            null
        }
        _state.value = _state.value.copy(
            subtitleTracks = _state.value.subtitleTracks + newTrack,
            selectedSubtitleIndex = newIdx,
            activeSubtitleText = activeCue
        )
    }

    override fun release() {
        mpvHandle?.let { nativeLib?.mpv_terminate_destroy(it) }
        mpvHandle = null
    }
}

actual fun createPlatformPlayerBackend(): MediaPlayerBackend = LibMpvJnaBackend()

@Composable
actual fun PlatformVideoSurface(
    backend: MediaPlayerBackend,
    modifier: Modifier
) {
    val state by backend.state.collectAsState()
    val mpvBackend = backend as? LibMpvJnaBackend

    LaunchedEffect(state.isPlaying, mpvBackend) {
        while (state.isPlaying && mpvBackend != null) {
            delay(500L)
            mpvBackend.pollPlaybackTick(500L)
        }
    }

    Box(
        modifier = modifier.fillMaxSize().background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "${backend.backendName} • ${if (state.isPlaying) "Přehrávání" else "Pozastaveno"}",
            color = Color(0xFF282828)
        )
    }
}
