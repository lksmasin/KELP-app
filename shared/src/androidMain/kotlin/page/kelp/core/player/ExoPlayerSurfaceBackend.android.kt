package page.kelp.core.player

import android.net.Uri
import android.os.Build
import android.view.Surface
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import page.kelp.core.addon.ExternalSubtitleTrack
import page.kelp.core.storage.AndroidSqlDriverContext

@OptIn(UnstableApi::class)
class ExoPlayerSurfaceBackend : MediaPlayerBackend {

    override val backendName: String = "Media3 ExoPlayer (Native SurfaceView)"

    private val _state = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = _state.asStateFlow()

    internal var exoPlayer: ExoPlayer? = null
        private set

    internal var attachedSurfaceView: SurfaceView? = null
    var autoFrameRateEnabled: Boolean = true

    private var loadedCues: List<SubtitleCue> = emptyList()
    private var isTvEpisodeMode: Boolean = false

    fun applySurfaceFrameRate(frameRate: Float) {
        if (!autoFrameRateEnabled || frameRate <= 0f) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val surface = attachedSurfaceView?.holder?.surface
                if (surface != null && surface.isValid) {
                    surface.setFrameRate(frameRate, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
                }
            }
        }
    }

    fun ensurePlayerInitialized(): ExoPlayer? {
        exoPlayer?.let { return it }
        val ctx = AndroidSqlDriverContext.appContext ?: return null
        return ExoPlayer.Builder(ctx).build().also { player ->
            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    syncPlayerState(player)
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    syncPlayerState(player)
                }

                override fun onTracksChanged(tracks: Tracks) {
                    updateTrackLists(player, tracks)
                }
            })
            exoPlayer = player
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
        _state.value = _state.value.copy(
            isPlaying = true,
            isBuffering = true,
            positionMs = startPositionMs,
            subtitleTracks = mappedSubs,
            chapters = chapters,
            activeIntroChapter = ChapterDetector.findActiveIntroChapter(
                chapters = chapters,
                currentPositionSeconds = startPositionMs / 1000.0,
                isTvEpisode = isTvEpisode
            ),
            errorMessage = null
        )

        val player = ensurePlayerInitialized() ?: return
        val ctx = AndroidSqlDriverContext.appContext ?: return

        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers)
        val dataSourceFactory = DefaultDataSource.Factory(ctx, httpFactory)

        val subtitleConfigs = externalSubtitles.map { sub ->
            val mimeType = when (SubtitleFormat.fromFilenameOrFormat(sub.format)) {
                SubtitleFormat.VTT -> MimeTypes.TEXT_VTT
                SubtitleFormat.ASS -> MimeTypes.TEXT_SSA
                SubtitleFormat.SRT -> MimeTypes.APPLICATION_SUBRIP
            }
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                .setMimeType(mimeType)
                .setLanguage(sub.language)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
        }

        val mediaItem = MediaItem.Builder()
            .setUri(Uri.parse(url))
            .setSubtitleConfigurations(subtitleConfigs)
            .build()

        val mediaSource = DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(mediaItem)
        player.setMediaSource(mediaSource)
        player.prepare()
        if (startPositionMs > 0L) {
            player.seekTo(startPositionMs)
        }
        player.playWhenReady = true
    }

    override fun play() {
        exoPlayer?.play()
        _state.value = _state.value.copy(isPlaying = true)
    }

    override fun pause() {
        exoPlayer?.pause()
        _state.value = _state.value.copy(isPlaying = false)
    }

    override fun togglePlayPause() {
        if (_state.value.isPlaying) pause() else play()
    }

    override fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        exoPlayer?.seekTo(clamped)
        updatePositionEvaluations(clamped)
    }

    override fun skipIntro() {
        val intro = _state.value.activeIntroChapter ?: return
        val endSec = intro.endSeconds ?: return
        seekTo((endSec * 1000.0).toLong())
    }

    override fun selectAudioTrack(index: Int) {
        _state.value = _state.value.copy(selectedAudioIndex = index)
        val player = exoPlayer ?: return
        val audioGroups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val group = audioGroups.getOrNull(index) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
            .build()
    }

    override fun selectSubtitleTrack(index: Int) {
        _state.value = _state.value.copy(selectedSubtitleIndex = index)
        val player = exoPlayer ?: return
        if (index < 0) {
            player.trackSelectionParameters = player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            return
        }
        val textGroups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        val group = textGroups.getOrNull(index) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
            .build()
    }

    override fun addExternalSubtitle(track: ExternalSubtitleTrack, rawSubtitleContent: String?) {
        val fmt = SubtitleFormat.fromFilenameOrFormat(track.format)
        if (!rawSubtitleContent.isNullOrBlank()) {
            loadedCues = SubtitleParser.parse(rawSubtitleContent, fmt)
        }
        val newIdx = _state.value.subtitleTracks.size
        val info = SubtitleTrackInfo(
            index = newIdx,
            id = track.id,
            title = "${track.language.uppercase()} (${fmt.name})",
            language = track.language,
            format = fmt,
            isExternal = true,
            externalUrl = track.url
        )
        _state.value = _state.value.copy(
            subtitleTracks = _state.value.subtitleTracks + info,
            selectedSubtitleIndex = newIdx
        )
    }

    override fun release() {
        exoPlayer?.release()
        exoPlayer = null
    }

    private fun syncPlayerState(player: ExoPlayer) {
        val pos = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.takeIf { it > 0L } ?: _state.value.durationMs
        _state.value = _state.value.copy(
            isPlaying = player.isPlaying,
            isBuffering = player.playbackState == Player.STATE_BUFFERING,
            isCompleted = player.playbackState == Player.STATE_ENDED,
            positionMs = pos,
            durationMs = dur
        )
        updatePositionEvaluations(pos)
    }

    private fun updatePositionEvaluations(positionMs: Long) {
        val sec = positionMs / 1000.0
        val durSec = _state.value.durationMs / 1000.0
        val intro = ChapterDetector.findActiveIntroChapter(_state.value.chapters, sec, isTvEpisodeMode)
        val outroStart = ChapterDetector.findOutroStartSeconds(_state.value.chapters, durSec)
        val showUpNext = isTvEpisodeMode && outroStart != null && sec >= outroStart
        val activeCue = if (loadedCues.isNotEmpty() && _state.value.selectedSubtitleIndex >= 0) {
            SubtitleParser.findActiveSubtitleText(loadedCues, positionMs)
        } else {
            null
        }
        _state.value = _state.value.copy(
            positionMs = positionMs,
            activeIntroChapter = intro,
            showUpNextPrompt = showUpNext,
            activeSubtitleText = activeCue
        )
    }

    private fun updateTrackLists(player: ExoPlayer, tracks: Tracks) {
        val audios = mutableListOf<AudioTrackInfo>()
        val subs = mutableListOf<SubtitleTrackInfo>()

        tracks.groups.forEach { group ->
            val fmt = group.getTrackFormat(0)
            when (group.type) {
                C.TRACK_TYPE_VIDEO -> {
                    if (fmt.frameRate > 0f) {
                        applySurfaceFrameRate(fmt.frameRate)
                    }
                }
                C.TRACK_TYPE_AUDIO -> {
                    val idx = audios.size
                    audios.add(
                        AudioTrackInfo(
                            index = idx,
                            id = fmt.id ?: "audio_$idx",
                            title = fmt.label ?: fmt.language?.uppercase() ?: "Stopa ${idx + 1}",
                            language = fmt.language ?: "und",
                            codec = fmt.sampleMimeType.orEmpty(),
                            channels = fmt.channelCount.takeIf { it > 0 } ?: 2
                        )
                    )
                }
                C.TRACK_TYPE_TEXT -> {
                    val idx = subs.size
                    subs.add(
                        SubtitleTrackInfo(
                            index = idx,
                            id = fmt.id ?: "sub_$idx",
                            title = fmt.label ?: fmt.language?.uppercase() ?: "Titulky ${idx + 1}",
                            language = fmt.language ?: "und"
                        )
                    )
                }
            }
        }
        _state.value = _state.value.copy(
            audioTracks = audios,
            subtitleTracks = if (subs.isNotEmpty()) subs else _state.value.subtitleTracks,
            durationMs = player.duration.takeIf { it > 0L } ?: _state.value.durationMs
        )
    }
}

actual fun createPlatformPlayerBackend(): MediaPlayerBackend = ExoPlayerSurfaceBackend()

@Composable
actual fun PlatformVideoSurface(
    backend: MediaPlayerBackend,
    modifier: Modifier
) {
    val context = LocalContext.current
    DisposableEffect(context) {
        if (AndroidSqlDriverContext.appContext == null) {
            AndroidSqlDriverContext.appContext = context.applicationContext
        }
        onDispose {}
    }

    val exoBackend = backend as? ExoPlayerSurfaceBackend
    if (exoBackend != null) {
        AndroidView(
            modifier = modifier.fillMaxSize().background(Color.Black),
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    keepScreenOn = true
                    exoBackend.attachedSurfaceView = this
                    exoBackend.ensurePlayerInitialized()?.setVideoSurfaceView(this)
                }
            },
            update = { surfaceView ->
                exoBackend.attachedSurfaceView = surfaceView
                exoBackend.exoPlayer?.setVideoSurfaceView(surfaceView)
            }
        )
    } else {
        Box(modifier = modifier.fillMaxSize().background(Color.Black))
    }
}
