package page.kelp.core.player

import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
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
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.metadata.Chapter
import androidx.media3.extractor.metadata.id3.ChapterFrame
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.Subtitle
import androidx.media3.extractor.text.SubtitleParser as Media3SubtitleParser
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import page.kelp.core.addon.ExternalSubtitleTrack
import page.kelp.core.storage.AndroidSqlDriverContext

@OptIn(UnstableApi::class)
class ExoPlayerSurfaceBackend : MediaPlayerBackend {

    override val backendName: String = "Media3 ExoPlayer"

    private val _state = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())

    internal var exoPlayer: ExoPlayer? = null
        private set

    val currentExoPlayer: ExoPlayer?
        get() = exoPlayer

    internal var attachedPlayerView: PlayerView? = null
    var autoFrameRateEnabled: Boolean = true
    var handleAudioFocus: Boolean = true
    var videoResizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT
        private set

    private var engineConfig: PlayerEngineConfig = PlayerEngineConfig()
    private var subtitleDelayMs: Int = 0
    private var loudnessEnhancer: LoudnessEnhancer? = null

    private var loadedCues: List<SubtitleCue> = emptyList()
    private var isTvEpisodeMode: Boolean = false
    private var isLiveStreamMode: Boolean = false
    private var builtForLiveMode: Boolean = false
    private var liveReconnectAttempts: Int = 0
    private var liveReconnectRunnable: Runnable? = null
    private var rawExternalChapters: List<VideoChapter> = emptyList()
    private var containerChapters: List<VideoChapter> = emptyList()
    private var detectedVideoFrameRate: Float = 0f
    private var lastResolvedDurationSec: Double = -1.0
    private var lastResolvedFps: Float = -1f
    private var chaptersDirty: Boolean = false

    // Decoder resilience state: tracks broken codecs (such as c2.goldfish.hevc.decoder on emulator)
    // and automatically falls back to software decoders (c2.android.* / OMX.google.*).
    private val blacklistedDecoders = mutableSetOf<String>()
    private var preferSoftwareDecoders: Boolean = false
    private var decoderRetryCount: Int = 0
    private var lastOpenUrl: String = ""
    private var lastOpenHeaders: Map<String, String> = emptyMap()
    private var lastOpenSubs: List<ExternalSubtitleTrack> = emptyList()
    private var lastOpenChapters: List<VideoChapter> = emptyList()

    private fun mapResizeModeSetting(mode: String): Int = when (mode.lowercase()) {
        "zoom", "crop" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        "fill", "stretch" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    override fun applyEngineConfig(config: PlayerEngineConfig) {
        val prev = engineConfig
        engineConfig = config
        autoFrameRateEnabled = config.autoFrameRateEnabled
        preferSoftwareDecoders = config.decoderMode.equals("sw", ignoreCase = true)
        subtitleDelayMs = config.subtitleDelayMs.coerceIn(-5_000, 5_000)

        val needsRebuildWhenIdle = prev.bufferProfile != config.bufferProfile ||
            prev.decoderMode != config.decoderMode ||
            prev.tunnelingEnabled != config.tunnelingEnabled ||
            prev.audioPassthroughEnabled != config.audioPassthroughEnabled
        val encodingChanged = prev.subtitleEncoding != config.subtitleEncoding

        runOnMain {
            val player = exoPlayer
            if (player != null) {
                if (needsRebuildWhenIdle && !player.isPlaying && lastOpenUrl.isBlank()) {
                    releaseLoudnessEnhancer()
                    attachedPlayerView?.player = null
                    player.stop()
                    player.release()
                    exoPlayer = null
                } else if (encodingChanged && lastOpenUrl.isNotBlank() && !isLiveStreamMode) {
                    val resumePos = player.currentPosition.coerceAtLeast(_state.value.positionMs)
                    prepareAndPlayOnMain(
                        url = lastOpenUrl,
                        headers = lastOpenHeaders,
                        startPositionMs = resumePos,
                        validExternalSubs = lastOpenSubs
                    )
                } else {
                    applyTrackSelectionPreferences(player)
                    applyLoudnessNormalization(player)
                }
            }
            _state.value = _state.value.copy(subtitleDelayMs = subtitleDelayMs)
        }
    }

    override fun setSubtitleDelayMs(delayMs: Int) {
        val clamped = delayMs.coerceIn(-5_000, 5_000)
        subtitleDelayMs = clamped
        runOnMain {
            val cur = _state.value
            val activeCue = if (loadedCues.isNotEmpty() && cur.selectedSubtitleIndex >= 0) {
                SubtitleParser.findActiveSubtitleText(loadedCues, (cur.positionMs - clamped).coerceAtLeast(0L))
            } else {
                cur.activeSubtitleText
            }
            _state.value = cur.copy(subtitleDelayMs = clamped, activeSubtitleText = activeCue)
        }
    }

    override fun clearBlacklistedDecoders(): Int {
        val count = blacklistedDecoders.size
        blacklistedDecoders.clear()
        decoderRetryCount = 0
        preferSoftwareDecoders = engineConfig.decoderMode.equals("sw", ignoreCase = true)
        return count
    }

    override fun getDiagnosticSummary(): String =
        "$backendName  •  ${engineConfig.decoderMode.uppercase()}  •  buffer=${engineConfig.bufferProfile}  •  blacklist=${blacklistedDecoders.size}"

    private fun releaseLoudnessEnhancer() {
        runCatching {
            loudnessEnhancer?.enabled = false
            loudnessEnhancer?.release()
        }
        loudnessEnhancer = null
    }

    private fun applyLoudnessNormalization(player: ExoPlayer) {
        if (!engineConfig.audioLoudnessNormEnabled) {
            releaseLoudnessEnhancer()
            return
        }
        runCatching {
            val sessionId = player.audioSessionId
            if (sessionId != C.AUDIO_SESSION_ID_UNSET && sessionId > 0) {
                releaseLoudnessEnhancer()
                loudnessEnhancer = LoudnessEnhancer(sessionId).apply {
                    setTargetGain(600) // +6 dB gentle dialog boost
                    enabled = true
                }
            }
        }
    }

    private fun applyTrackSelectionPreferences(player: ExoPlayer) {
        val audioLangs = engineConfig.resolvedAudioLanguageCodes()
        val subLangs = engineConfig.resolvedSubtitleLanguageCodes()
        val offloadMode = if (engineConfig.audioPassthroughEnabled) {
            TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
        } else {
            TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
        }
        val builder = player.trackSelectionParameters
            .buildUpon()
            .setMaxAudioChannelCount(if (engineConfig.audioChannelMode.equals("stereo", ignoreCase = true)) 2 else Int.MAX_VALUE)
            .setAudioOffloadPreferences(
                TrackSelectionParameters.AudioOffloadPreferences.Builder()
                    .setAudioOffloadMode(offloadMode)
                    .build()
            )
        if (audioLangs.isNotEmpty()) {
            builder.setPreferredAudioLanguages(*audioLangs.toTypedArray())
        } else {
            builder.setPreferredAudioLanguages()
        }
        if (subLangs.isEmpty()) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            builder.setPreferredTextLanguages(*subLangs.toTypedArray())
        }
        player.trackSelectionParameters = builder.build()
    }

    private fun buildLoadControl(forLive: Boolean): DefaultLoadControl {
        if (forLive) {
            return DefaultLoadControl.Builder()
                .setBufferDurationsMs(3_000, 15_000, 1_000, 2_000)
                .setTargetBufferBytes(16 * 1024 * 1024)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build()
        }
        val (minMs, maxMs, playMs, rebufMs, targetBytes) = when (engineConfig.bufferProfile.lowercase()) {
            "low" -> listOf(10_000, 25_000, 1_500, 3_000, 32 * 1024 * 1024)
            "high" -> listOf(30_000, 90_000, 3_000, 6_000, 128 * 1024 * 1024)
            "max" -> listOf(45_000, 120_000, 4_000, 8_000, 256 * 1024 * 1024)
            else -> listOf(15_000, 50_000, 2_500, 5_000, 64 * 1024 * 1024)
        }
        return DefaultLoadControl.Builder()
            .setBufferDurationsMs(minMs, maxMs, playMs, rebufMs)
            .setTargetBufferBytes(targetBytes)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
    }

    private val progressRunnable = object : Runnable {
        override fun run() {
            val player = exoPlayer
            if (player != null) {
                syncPlayerState(player)
                if (player.isPlaying || player.playbackState == Player.STATE_BUFFERING) {
                    mainHandler.postDelayed(this, 350L)
                }
            }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    fun setResizeMode(mode: Int) {
        videoResizeMode = mode
        runOnMain {
            attachedPlayerView?.resizeMode = mode
        }
    }

    fun applySurfaceFrameRate(frameRate: Float) {
        if (!autoFrameRateEnabled || frameRate <= 0f) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runOnMain {
                runCatching {
                    val surfaceView = attachedPlayerView?.videoSurfaceView as? SurfaceView
                    val surface = surfaceView?.holder?.surface
                    if (surface != null && surface.isValid) {
                        surface.setFrameRate(frameRate, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
                    }
                }
            }
        }
    }

    private fun buildResilientCodecSelector(): MediaCodecSelector {
        return MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
            val defaultList = MediaCodecUtil.getDecoderInfos(
                mimeType,
                requiresSecureDecoder,
                requiresTunnelingDecoder
            )
            if (defaultList.isEmpty()) {
                emptyList()
            } else {
                val withoutBlacklisted = defaultList.filterNot { info ->
                    blacklistedDecoders.contains(info.name.lowercase())
                }.ifEmpty { defaultList }

                val isVideo = mimeType.startsWith("video/", ignoreCase = true)
                if (isVideo) {
                    // Android Emulator's c2.goldfish.* / OMX.goldfish.* / ranchu video decoders
                    // crash on 10-bit HEVC (Main10) and high-profile streams. Exclude them whenever
                    // standard c2.android.* / OMX.google.* or hardware decoders are available.
                    val withoutBrokenEmulatorCodecs = withoutBlacklisted.filterNot { info ->
                        val lower = info.name.lowercase()
                        lower.contains("goldfish") || lower.contains("ranchu")
                    }
                    val candidates = withoutBrokenEmulatorCodecs.ifEmpty { withoutBlacklisted }
                    if (preferSoftwareDecoders) {
                        candidates.sortedByDescending { info ->
                            val lower = info.name.lowercase()
                            info.softwareOnly ||
                                lower.startsWith("c2.android.") ||
                                lower.startsWith("omx.google.")
                        }
                    } else if (engineConfig.decoderMode.equals("hw", ignoreCase = true)) {
                        candidates.sortedByDescending { info ->
                            val lower = info.name.lowercase()
                            !info.softwareOnly &&
                                !lower.startsWith("c2.android.") &&
                                !lower.startsWith("omx.google.")
                        }
                    } else {
                        candidates
                    }
                } else {
                    withoutBlacklisted
                }
            }
        }
    }

    fun ensurePlayerInitialized(): ExoPlayer? {
        val existing = exoPlayer
        if (existing != null && builtForLiveMode == isLiveStreamMode) return existing
        if (existing != null) {
            releaseLoudnessEnhancer()
            attachedPlayerView?.player = null
            existing.stop()
            existing.release()
            exoPlayer = null
        }
        val ctx = AndroidSqlDriverContext.appContext ?: return null
        builtForLiveMode = isLiveStreamMode

        val renderersFactory = DefaultRenderersFactory(ctx)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setMediaCodecSelector(buildResilientCodecSelector())

        val audioLangs = engineConfig.resolvedAudioLanguageCodes()
        val subLangs = engineConfig.resolvedSubtitleLanguageCodes()
        val offloadMode = if (engineConfig.audioPassthroughEnabled) {
            TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
        } else {
            TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
        }
        val trackSelector = DefaultTrackSelector(ctx).apply {
            val builder = buildUponParameters()
                .setExceedVideoConstraintsIfNecessary(true)
                .setExceedRendererCapabilitiesIfNecessary(true)
                .setExceedAudioConstraintsIfNecessary(true)
                .setTunnelingEnabled(engineConfig.tunnelingEnabled)
                .setMaxAudioChannelCount(if (engineConfig.audioChannelMode.equals("stereo", ignoreCase = true)) 2 else Int.MAX_VALUE)
                .setAudioOffloadPreferences(
                    TrackSelectionParameters.AudioOffloadPreferences.Builder()
                        .setAudioOffloadMode(offloadMode)
                        .build()
                )
            if (audioLangs.isNotEmpty()) {
                builder.setPreferredAudioLanguages(*audioLangs.toTypedArray())
            }
            if (subLangs.isEmpty()) {
                builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            } else {
                builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                builder.setPreferredTextLanguages(*subLangs.toTypedArray())
            }
            parameters = builder.build()
        }

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        return ExoPlayer.Builder(ctx, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(buildLoadControl(forLive = isLiveStreamMode))
            .setAudioAttributes(audioAttributes, handleAudioFocus)
            .setHandleAudioBecomingNoisy(handleAudioFocus)
            .build()
            .also { player ->
                applyLoudnessNormalization(player)
                player.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        syncPlayerState(player)
                        if (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING) {
                            mainHandler.removeCallbacks(progressRunnable)
                            mainHandler.post(progressRunnable)
                        }
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        syncPlayerState(player)
                        mainHandler.removeCallbacks(progressRunnable)
                        if (isPlaying) {
                            mainHandler.post(progressRunnable)
                        }
                    }

                    override fun onTracksChanged(tracks: Tracks) {
                        updateTrackLists(player, tracks)
                    }

                    override fun onMetadata(metadata: Metadata) {
                        val extracted = extractChaptersFromMetadata(
                            listOf(metadata),
                            durationMs = player.duration.takeIf { it > 0L } ?: _state.value.durationMs
                        )
                        if (extracted.isNotEmpty() && extracted != containerChapters) {
                            containerChapters = extracted
                            chaptersDirty = true
                            syncPlayerState(player)
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        mainHandler.removeCallbacks(progressRunnable)

                        val isDecoderError = error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                            error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                            error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ||
                            error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
                            (error.cause is MediaCodecDecoderException) ||
                            (error.cause is MediaCodecRenderer.DecoderInitializationException)

                        if (isDecoderError && decoderRetryCount < 2 && lastOpenUrl.isNotBlank()) {
                            val failedCodecName = when (val cause = error.cause) {
                                is MediaCodecDecoderException -> cause.codecInfo?.name
                                is MediaCodecRenderer.DecoderInitializationException -> cause.codecInfo?.name
                                else -> null
                            }
                            if (!failedCodecName.isNullOrBlank()) {
                                blacklistedDecoders.add(failedCodecName.lowercase())
                            }
                            preferSoftwareDecoders = true
                            decoderRetryCount++
                            val resumePos = if (isLiveStreamMode) 0L else player.currentPosition.coerceAtLeast(_state.value.positionMs)
                            retryWithFallbackDecoderOnMain(resumePos)
                            return
                        }

                        // Resilient auto-reconnect for Live TV streams on transient network/EOF drops
                        if (isLiveStreamMode && !isDecoderError && liveReconnectAttempts < 2 && lastOpenUrl.isNotBlank()) {
                            liveReconnectAttempts++
                            val backoffMs = if (liveReconnectAttempts == 1) 1_500L else 3_000L
                            _state.value = _state.value.copy(
                                isPlaying = false,
                                isBuffering = true,
                                isReconnecting = true,
                                errorMessage = null
                            )
                            cancelPendingLiveReconnect()
                            val reconnectTask = Runnable {
                                if (isLiveStreamMode && lastOpenUrl.isNotBlank()) {
                                    prepareAndPlayOnMain(
                                        url = lastOpenUrl,
                                        headers = lastOpenHeaders,
                                        startPositionMs = 0L,
                                        validExternalSubs = lastOpenSubs
                                    )
                                }
                            }
                            liveReconnectRunnable = reconnectTask
                            mainHandler.postDelayed(reconnectTask, backoffMs)
                            return
                        }

                        val detailMsg = error.cause?.localizedMessage
                            ?: error.localizedMessage
                            ?: error.errorCodeName
                        _state.value = _state.value.copy(
                            isPlaying = false,
                            isBuffering = false,
                            isReconnecting = false,
                            errorMessage = page.kelp.core.i18n.KelpI18n.current.playerErrPlayback(detailMsg)
                        )
                    }
                })
                exoPlayer = player
                attachedPlayerView?.player = player
            }
    }

    private fun cancelPendingLiveReconnect() {
        liveReconnectRunnable?.let { mainHandler.removeCallbacks(it) }
        liveReconnectRunnable = null
    }

    private fun retryWithFallbackDecoderOnMain(resumePositionMs: Long) {
        runOnMain {
            attachedPlayerView?.player = null
            exoPlayer?.stop()
            exoPlayer?.release()
            exoPlayer = null

            _state.value = _state.value.copy(
                isPlaying = false,
                isBuffering = true,
                errorMessage = null
            )

            prepareAndPlayOnMain(
                url = lastOpenUrl,
                headers = lastOpenHeaders,
                startPositionMs = resumePositionMs,
                validExternalSubs = lastOpenSubs
            )
        }
    }

    private fun prepareAndPlayOnMain(
        url: String,
        headers: Map<String, String>,
        startPositionMs: Long,
        validExternalSubs: List<ExternalSubtitleTrack>
    ) {
        runCatching {
            val player = ensurePlayerInitialized()
                ?: throw IllegalStateException(page.kelp.core.i18n.KelpI18n.current.playerErrContextNotInit)
            val ctx = AndroidSqlDriverContext.appContext
                ?: throw IllegalStateException(page.kelp.core.i18n.KelpI18n.current.playerErrAppContextUnavailable)

            val safeHeaders = headers.filterKeys { it.isNotBlank() }
            val timeoutMs = (engineConfig.networkTimeoutSec.coerceIn(10, 120)) * 1_000
            val httpFactory = DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(timeoutMs)
                .setReadTimeoutMs(timeoutMs)
                .setUserAgent(
                    safeHeaders["User-Agent"]
                        ?: "${page.kelp.KelpVersion.USER_AGENT_PRODUCT} (${page.kelp.core.platform.currentPlatformKind()}; ExoPlayer)"
                )
                .setDefaultRequestProperties(safeHeaders)

            val dataSourceFactory = DefaultDataSource.Factory(ctx, httpFactory)

            val subtitleConfigs = validExternalSubs.map { sub ->
                val mimeType = when (SubtitleFormat.fromFilenameOrFormat(sub.format)) {
                    SubtitleFormat.VTT -> MimeTypes.TEXT_VTT
                    SubtitleFormat.ASS -> MimeTypes.TEXT_SSA
                    SubtitleFormat.SRT -> MimeTypes.APPLICATION_SUBRIP
                }
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                    .setMimeType(mimeType)
                    .setLanguage(sub.language)
                    .build()
            }

            val mediaItemBuilder = MediaItem.Builder()
                .setUri(Uri.parse(url))

            if (subtitleConfigs.isNotEmpty()) {
                mediaItemBuilder.setSubtitleConfigurations(subtitleConfigs)
            }

            val subtitleParserFactory = TranscodingSubtitleParserFactory { engineConfig.subtitleEncoding }
            val extractorsFactory = DefaultExtractorsFactory()
                .setSubtitleParserFactory(subtitleParserFactory)

            val mediaSource = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory, subtitleParserFactory)
                .createMediaSource(mediaItemBuilder.build())

            attachedPlayerView?.player = player
            val targetResize = mapResizeModeSetting(engineConfig.defaultResizeMode)
            videoResizeMode = targetResize
            attachedPlayerView?.resizeMode = targetResize
            val targetSpeed = if (isLiveStreamMode) 1.0f else engineConfig.defaultPlaybackSpeed.coerceIn(0.25f, 3.0f)
            player.stop()
            player.clearMediaItems()
            player.setMediaSource(mediaSource)
            player.setPlaybackSpeed(targetSpeed)
            applyTrackSelectionPreferences(player)
            applyLoudnessNormalization(player)
            player.prepare()
            if (!isLiveStreamMode && startPositionMs > 0L) {
                player.seekTo(startPositionMs)
            }
            player.playWhenReady = true
            _state.value = _state.value.copy(
                playbackSpeed = targetSpeed,
                subtitleDelayMs = subtitleDelayMs
            )
            mainHandler.removeCallbacks(progressRunnable)
            mainHandler.post(progressRunnable)
        }.onFailure { err ->
            val s = page.kelp.core.i18n.KelpI18n.current
            _state.value = _state.value.copy(
                isPlaying = false,
                isBuffering = false,
                errorMessage = s.playerErrCannotOpenStream(err.localizedMessage ?: s.playerErrInvalidAddress)
            )
        }
    }

    override suspend fun open(
        url: String,
        headers: Map<String, String>,
        startPositionMs: Long,
        externalSubtitles: List<ExternalSubtitleTrack>,
        chapters: List<VideoChapter>,
        isTvEpisode: Boolean,
        isLiveStream: Boolean
    ) {
        val validExternalSubs = externalSubtitles.filter { sub ->
            sub.url.startsWith("http://", ignoreCase = true) ||
                sub.url.startsWith("https://", ignoreCase = true) ||
                sub.url.startsWith("file://", ignoreCase = true) ||
                sub.url.startsWith("content://", ignoreCase = true)
        }

        val mappedSubs = validExternalSubs.mapIndexed { idx, sub ->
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

        val trimmedUrl = url.trim()

        withContext(Dispatchers.Main.immediate) {
            cancelPendingLiveReconnect()
            isTvEpisodeMode = isTvEpisode
            isLiveStreamMode = isLiveStream
            liveReconnectAttempts = 0
            loadedCues = emptyList()
            decoderRetryCount = 0
            rawExternalChapters = chapters
            containerChapters = emptyList()
            detectedVideoFrameRate = 0f
            lastResolvedDurationSec = -1.0
            lastResolvedFps = -1f
            chaptersDirty = true
            lastOpenUrl = trimmedUrl
            lastOpenHeaders = headers
            lastOpenSubs = validExternalSubs
            lastOpenChapters = chapters

            if (trimmedUrl.isBlank()) {
                _state.value = PlayerState(
                    isPlaying = false,
                    isBuffering = false,
                    isLiveStream = isLiveStream,
                    isSeekable = !isLiveStream,
                    errorMessage = page.kelp.core.i18n.KelpI18n.current.playerErrResolveStreamCheckSettings
                )
                return@withContext
            }

            _state.value = PlayerState(
                isPlaying = false,
                isBuffering = true,
                positionMs = if (isLiveStream) 0L else startPositionMs,
                subtitleTracks = mappedSubs,
                chapters = if (isLiveStream) emptyList() else chapters,
                activeIntroChapter = if (isLiveStream) null else ChapterDetector.findActiveIntroChapter(
                    chapters = chapters,
                    currentPositionSeconds = startPositionMs / 1000.0,
                    isTvEpisode = isTvEpisode
                ),
                isLiveStream = isLiveStream,
                isSeekable = !isLiveStream,
                isReconnecting = false,
                errorMessage = null
            )

            prepareAndPlayOnMain(
                url = trimmedUrl,
                headers = headers,
                startPositionMs = if (isLiveStream) 0L else startPositionMs,
                validExternalSubs = validExternalSubs
            )
        }
    }

    override fun setExternalChapters(chapters: List<VideoChapter>) {
        runOnMain {
            if (lastOpenUrl.isBlank()) return@runOnMain
            lastOpenChapters = chapters
            rawExternalChapters = chapters
            chaptersDirty = true
            val cur = _state.value
            val sec = cur.positionMs / 1000.0
            val durSec = cur.durationMs / 1000.0
            val resolved = resolveChaptersIfNeeded(cur.chapters, durSec)
            val intro = ChapterDetector.findActiveIntroChapter(resolved, sec, isTvEpisodeMode)
            val outroStart = ChapterDetector.findOutroStartSeconds(resolved, durSec, isTvEpisodeMode)
            val showUpNext = isTvEpisodeMode && (cur.isCompleted || (outroStart != null && sec >= outroStart))
            _state.value = cur.copy(
                chapters = resolved,
                activeIntroChapter = intro,
                showUpNextPrompt = showUpNext
            )
        }
    }

    override fun play() {
        runOnMain {
            val player = exoPlayer ?: return@runOnMain
            if (isLiveStreamMode && !_state.value.canSeek &&
                (player.playbackState == Player.STATE_ENDED || player.playbackState == Player.STATE_IDLE) &&
                lastOpenUrl.isNotBlank()
            ) {
                prepareAndPlayOnMain(lastOpenUrl, lastOpenHeaders, 0L, lastOpenSubs)
                return@runOnMain
            }
            if (player.playbackState == Player.STATE_ENDED && !isLiveStreamMode) {
                player.seekTo(0L)
            }
            player.play()
            _state.value = _state.value.copy(isPlaying = true)
            mainHandler.removeCallbacks(progressRunnable)
            mainHandler.post(progressRunnable)
        }
    }

    override fun pause() {
        runOnMain {
            exoPlayer?.pause()
            _state.value = _state.value.copy(isPlaying = false)
            mainHandler.removeCallbacks(progressRunnable)
        }
    }

    override fun stop() {
        runOnMain {
            cancelPendingLiveReconnect()
            mainHandler.removeCallbacks(progressRunnable)
            exoPlayer?.stop()
            exoPlayer?.clearMediaItems()
            loadedCues = emptyList()
            isLiveStreamMode = false
            liveReconnectAttempts = 0
            lastOpenUrl = ""
            lastOpenHeaders = emptyMap()
            lastOpenSubs = emptyList()
            lastOpenChapters = emptyList()
            rawExternalChapters = emptyList()
            containerChapters = emptyList()
            detectedVideoFrameRate = 0f
            lastResolvedDurationSec = -1.0
            lastResolvedFps = -1f
            chaptersDirty = false
            _state.value = PlayerState()
        }
    }

    override fun togglePlayPause() {
        runOnMain {
            val player = exoPlayer ?: return@runOnMain
            if (player.isPlaying) {
                pause()
            } else {
                play()
            }
        }
    }

    override fun setVolume(percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        runOnMain {
            exoPlayer?.volume = clamped / 100f
            _state.value = _state.value.copy(volumePercent = clamped, isMuted = clamped == 0)
        }
    }

    override fun toggleMute() {
        runOnMain {
            val cur = _state.value
            val nextMuted = !cur.isMuted
            exoPlayer?.volume = if (nextMuted) 0f else (cur.volumePercent.coerceIn(1, 100) / 100f)
            _state.value = cur.copy(isMuted = nextMuted)
        }
    }

    override fun seekTo(positionMs: Long) {
        runOnMain {
            val player = exoPlayer ?: return@runOnMain
            if (isLiveStreamMode && !_state.value.canSeek) {
                return@runOnMain
            }
            val duration = player.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: _state.value.durationMs
            val clamped = if (duration > 0L) {
                positionMs.coerceIn(0L, duration)
            } else {
                positionMs.coerceAtLeast(0L)
            }
            player.seekTo(clamped)
            updatePositionEvaluations(clamped)
        }
    }

    override fun seekToLiveEdge() {
        runOnMain {
            cancelPendingLiveReconnect()
            val player = exoPlayer
            if (player != null && player.isCurrentMediaItemSeekable && player.playbackState == Player.STATE_READY) {
                player.seekToDefaultPosition()
                player.play()
                mainHandler.removeCallbacks(progressRunnable)
                mainHandler.post(progressRunnable)
            } else if (lastOpenUrl.isNotBlank()) {
                liveReconnectAttempts = 0
                _state.value = _state.value.copy(isBuffering = true, isReconnecting = false, errorMessage = null)
                prepareAndPlayOnMain(lastOpenUrl, lastOpenHeaders, 0L, lastOpenSubs)
            }
        }
    }

    override fun skipIntro() {
        val intro = _state.value.activeIntroChapter ?: return
        val endSec = intro.endSeconds ?: return
        seekTo((endSec * 1000.0).toLong())
    }

    override fun selectAudioTrack(index: Int) {
        runOnMain {
            _state.value = _state.value.copy(selectedAudioIndex = index)
            val player = exoPlayer ?: return@runOnMain
            var currentIndex = 0
            for (trackGroup in player.currentTracks.groups) {
                if (trackGroup.type == C.TRACK_TYPE_AUDIO) {
                    val group = trackGroup.mediaTrackGroup
                    for (i in 0 until group.length) {
                        if (currentIndex == index) {
                            player.trackSelectionParameters = player.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                .setOverrideForType(TrackSelectionOverride(group, i))
                                .build()
                            return@runOnMain
                        }
                        currentIndex++
                    }
                }
            }
        }
    }

    override fun selectSubtitleTrack(index: Int) {
        runOnMain {
            _state.value = _state.value.copy(selectedSubtitleIndex = index)
            val player = exoPlayer ?: return@runOnMain
            if (index < 0) {
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
                return@runOnMain
            }
            var currentIndex = 0
            for (trackGroup in player.currentTracks.groups) {
                if (trackGroup.type == C.TRACK_TYPE_TEXT) {
                    val group = trackGroup.mediaTrackGroup
                    for (i in 0 until group.length) {
                        if (currentIndex == index) {
                            player.trackSelectionParameters = player.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                .setOverrideForType(TrackSelectionOverride(group, i))
                                .build()
                            return@runOnMain
                        }
                        currentIndex++
                    }
                }
            }
        }
    }

    override fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 3.0f)
        runOnMain {
            exoPlayer?.setPlaybackSpeed(clamped)
            _state.value = _state.value.copy(playbackSpeed = clamped)
        }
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
        runOnMain {
            cancelPendingLiveReconnect()
            mainHandler.removeCallbacks(progressRunnable)
            releaseLoudnessEnhancer()
            attachedPlayerView?.player = null
            attachedPlayerView = null
            exoPlayer?.stop()
            exoPlayer?.release()
            exoPlayer = null
            loadedCues = emptyList()
            _state.value = PlayerState()
        }
    }

    private fun resolveChaptersIfNeeded(currentChapters: List<VideoChapter>, durationSec: Double): List<VideoChapter> {
        val durChanged = durationSec > 0.0 && abs(durationSec - lastResolvedDurationSec) >= 0.5
        val fpsChanged = detectedVideoFrameRate > 0f && abs(detectedVideoFrameRate - lastResolvedFps) >= 0.05f
        if (!chaptersDirty && !durChanged && !fpsChanged) {
            return currentChapters
        }
        chaptersDirty = false
        if (durationSec > 0.0) {
            lastResolvedDurationSec = durationSec
        }
        if (detectedVideoFrameRate > 0f) {
            lastResolvedFps = detectedVideoFrameRate
        }
        return ChapterDetector.resolveEffectiveChapters(
            onlineChapters = rawExternalChapters,
            containerChapters = containerChapters,
            totalDurationSeconds = durationSec,
            videoFrameRate = detectedVideoFrameRate
        )
    }

    private fun extractChaptersFromMetadata(
        metadataList: List<Metadata>,
        durationMs: Long
    ): List<VideoChapter> {
        val raw = mutableListOf<Triple<String, Double, Double?>>()
        for (meta in metadataList) {
            for (i in 0 until meta.length()) {
                when (val entry = meta.get(i)) {
                    is Chapter -> {
                        if (entry.isHidden) continue
                        val startMs = entry.startTimeMs
                        if (startMs < 0L) continue
                        val endMs = entry.endTimeMs.takeIf { it > startMs && it != C.TIME_UNSET }
                        val title = entry.title?.value?.trim().orEmpty()
                        raw.add(Triple(title, startMs / 1000.0, endMs?.div(1000.0)))
                    }
                    is ChapterFrame -> {
                        val startMs = entry.startTimeMs.toLong()
                        if (startMs < 0L) continue
                        val endMs = entry.endTimeMs.toLong().takeIf { it > startMs }
                        val title = entry.chapterId.trim()
                        raw.add(Triple(title, startMs / 1000.0, endMs?.div(1000.0)))
                    }
                }
            }
        }
        if (raw.isEmpty()) return emptyList()
        val sorted = raw.sortedBy { it.second }.distinctBy { (it.second * 10.0).toLong() }
        val durSec = durationMs.takeIf { it > 0L }?.div(1000.0)
        return sorted.mapIndexed { idx, (rawTitle, startSec, explicitEnd) ->
            val fallbackTitle = page.kelp.core.i18n.KelpI18n.current.playerChapterNumber(idx + 1)
            val resolvedEnd = explicitEnd ?: sorted.getOrNull(idx + 1)?.second ?: durSec
            VideoChapter(
                title = rawTitle.ifBlank { fallbackTitle },
                startSeconds = startSec,
                endSeconds = resolvedEnd
            )
        }
    }

    private fun syncPlayerState(player: ExoPlayer) {
        val cur = _state.value
        val pos = player.currentPosition.coerceAtLeast(0L)
        val rawDur = player.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
        val mediaLive = player.isCurrentMediaItemLive
        val mediaSeekable = player.isCurrentMediaItemSeekable
        val mediaDynamic = player.isCurrentMediaItemDynamic
        val effectiveLive = isLiveStreamMode || mediaLive

        val seekableWindowMs = if (effectiveLive && mediaSeekable && rawDur > 15_000L) rawDur else 0L
        val effectiveSeekable = if (effectiveLive) seekableWindowMs > 15_000L else (mediaSeekable || rawDur > 0L)
        val effectiveDur = if (effectiveLive) seekableWindowMs else (rawDur.takeIf { it > 0L } ?: cur.durationMs)
        val liveOffset = if (effectiveLive && effectiveSeekable) {
            player.currentLiveOffset.takeIf { it != C.TIME_UNSET && it >= 0L }
                ?: (seekableWindowMs - pos).coerceAtLeast(0L)
        } else {
            0L
        }

        val vFmt = player.videoFormat
        val aFmt = player.audioFormat
        val videoFps = vFmt?.frameRate?.takeIf { it > 1f } ?: 0f
        if (videoFps > 1f && abs(videoFps - detectedVideoFrameRate) >= 0.05f) {
            detectedVideoFrameRate = videoFps
        }
        val isReadyAndPlaying = player.playbackState == Player.STATE_READY && player.isPlaying
        if (isReadyAndPlaying) {
            liveReconnectAttempts = 0
        }
        val isCompleted = !effectiveLive && player.playbackState == Player.STATE_ENDED
        val sec = pos / 1000.0
        val durSec = effectiveDur / 1000.0
        val effectiveChapters = if (effectiveLive) emptyList() else resolveChaptersIfNeeded(cur.chapters, durSec)
        val intro = if (effectiveLive) null else ChapterDetector.findActiveIntroChapter(effectiveChapters, sec, isTvEpisodeMode)
        val outroStart = if (effectiveLive) null else ChapterDetector.findOutroStartSeconds(effectiveChapters, durSec, isTvEpisodeMode)
        val showUpNext = !effectiveLive && isTvEpisodeMode && (isCompleted || (outroStart != null && sec >= outroStart))
        val activeCue = if (loadedCues.isNotEmpty() && cur.selectedSubtitleIndex >= 0) {
            SubtitleParser.findActiveSubtitleText(loadedCues, (pos - subtitleDelayMs).coerceAtLeast(0L))
        } else {
            null
        }
        _state.value = cur.copy(
            isPlaying = player.isPlaying,
            isBuffering = player.playbackState == Player.STATE_BUFFERING,
            isCompleted = isCompleted,
            positionMs = pos,
            durationMs = effectiveDur,
            chapters = effectiveChapters,
            activeIntroChapter = intro,
            showUpNextPrompt = showUpNext,
            activeSubtitleText = activeCue,
            isLiveStream = effectiveLive,
            isSeekable = effectiveSeekable,
            isDynamicLiveWindow = effectiveLive && mediaDynamic,
            liveWindowDurationMs = seekableWindowMs,
            liveOffsetMs = liveOffset,
            streamVideoWidth = vFmt?.width?.takeIf { it > 0 } ?: cur.streamVideoWidth,
            streamVideoHeight = vFmt?.height?.takeIf { it > 0 } ?: cur.streamVideoHeight,
            streamVideoFps = videoFps.takeIf { it > 1f } ?: cur.streamVideoFps,
            streamVideoCodec = vFmt?.sampleMimeType?.substringAfter('/')?.takeIf { it.isNotBlank() } ?: cur.streamVideoCodec,
            streamAudioCodec = aFmt?.sampleMimeType?.substringAfter('/')?.takeIf { it.isNotBlank() } ?: cur.streamAudioCodec,
            streamAudioChannels = aFmt?.channelCount?.takeIf { it > 0 } ?: cur.streamAudioChannels,
            isReconnecting = if (isReadyAndPlaying) false else cur.isReconnecting
        )
    }

    private fun updatePositionEvaluations(positionMs: Long) {
        val cur = _state.value
        val sec = positionMs / 1000.0
        val durSec = cur.durationMs / 1000.0
        val effectiveChapters = resolveChaptersIfNeeded(cur.chapters, durSec)
        val intro = ChapterDetector.findActiveIntroChapter(effectiveChapters, sec, isTvEpisodeMode)
        val outroStart = ChapterDetector.findOutroStartSeconds(effectiveChapters, durSec, isTvEpisodeMode)
        val showUpNext = isTvEpisodeMode && (cur.isCompleted || (outroStart != null && sec >= outroStart))
        val activeCue = if (loadedCues.isNotEmpty() && cur.selectedSubtitleIndex >= 0) {
            SubtitleParser.findActiveSubtitleText(loadedCues, (positionMs - subtitleDelayMs).coerceAtLeast(0L))
        } else {
            null
        }
        _state.value = cur.copy(
            positionMs = positionMs,
            chapters = effectiveChapters,
            activeIntroChapter = intro,
            showUpNextPrompt = showUpNext,
            activeSubtitleText = activeCue
        )
    }

    private fun updateTrackLists(player: ExoPlayer, tracks: Tracks) {
        val audios = mutableListOf<AudioTrackInfo>()
        val subs = mutableListOf<SubtitleTrackInfo>()
        val collectedMeta = mutableListOf<Metadata>()
        var selectedAudio = _state.value.selectedAudioIndex
        var selectedSub = _state.value.selectedSubtitleIndex

        for (trackGroup in tracks.groups) {
            val group = trackGroup.mediaTrackGroup
            for (i in 0 until group.length) {
                group.getFormat(i).metadata?.let { collectedMeta.add(it) }
            }
            when (trackGroup.type) {
                C.TRACK_TYPE_VIDEO -> {
                    if (group.length > 0) {
                        val fmt = group.getFormat(0)
                        if (fmt.frameRate > 1f) {
                            detectedVideoFrameRate = fmt.frameRate
                            applySurfaceFrameRate(fmt.frameRate)
                        }
                    }
                }
                C.TRACK_TYPE_AUDIO -> {
                    for (i in 0 until group.length) {
                        val fmt = group.getFormat(i)
                        val idx = audios.size
                        if (trackGroup.isTrackSelected(i)) {
                            selectedAudio = idx
                        }
                        val langLabel = fmt.language?.uppercase()?.takeIf { it != "UND" }
                            ?: page.kelp.core.i18n.KelpI18n.current.playerTrackFallback(idx + 1)
                        val title = fmt.label?.takeIf { it.isNotBlank() } ?: langLabel
                        audios.add(
                            AudioTrackInfo(
                                index = idx,
                                id = fmt.id ?: "audio_$idx",
                                title = title,
                                language = fmt.language ?: "und",
                                codec = fmt.sampleMimeType?.substringAfter('/')?.uppercase().orEmpty(),
                                channels = fmt.channelCount.takeIf { it > 0 } ?: 2
                            )
                        )
                    }
                }
                C.TRACK_TYPE_TEXT -> {
                    for (i in 0 until group.length) {
                        val fmt = group.getFormat(i)
                        val idx = subs.size
                        if (trackGroup.isTrackSelected(i)) {
                            selectedSub = idx
                        }
                        val langLabel = fmt.language?.uppercase()?.takeIf { it != "UND" }
                            ?: page.kelp.core.i18n.KelpI18n.current.playerSubtitleTrackFallback(idx + 1)
                        val title = fmt.label?.takeIf { it.isNotBlank() } ?: langLabel
                        subs.add(
                            SubtitleTrackInfo(
                                index = idx,
                                id = fmt.id ?: "sub_$idx",
                                title = title,
                                language = fmt.language ?: "und"
                            )
                        )
                    }
                }
            }
        }

        val durMs = player.duration.takeIf { it > 0L } ?: _state.value.durationMs
        if (collectedMeta.isNotEmpty()) {
            val extracted = extractChaptersFromMetadata(collectedMeta, durMs)
            if (extracted.isNotEmpty() && extracted != containerChapters) {
                containerChapters = extracted
                chaptersDirty = true
            }
        }

        val cur = _state.value
        val durSec = durMs / 1000.0
        val posSec = player.currentPosition.coerceAtLeast(0L) / 1000.0
        val effectiveChapters = resolveChaptersIfNeeded(cur.chapters, durSec)
        val intro = ChapterDetector.findActiveIntroChapter(effectiveChapters, posSec, isTvEpisodeMode)
        val outroStart = ChapterDetector.findOutroStartSeconds(effectiveChapters, durSec, isTvEpisodeMode)
        val showUpNext = isTvEpisodeMode && (cur.isCompleted || (outroStart != null && posSec >= outroStart))

        _state.value = cur.copy(
            audioTracks = audios,
            subtitleTracks = if (subs.isNotEmpty()) subs else cur.subtitleTracks,
            selectedAudioIndex = selectedAudio.coerceAtLeast(0),
            selectedSubtitleIndex = selectedSub,
            durationMs = durMs,
            chapters = effectiveChapters,
            activeIntroChapter = intro,
            showUpNextPrompt = showUpNext
        )
    }
}

actual fun createPlatformPlayerBackend(): MediaPlayerBackend = ExoPlayerSurfaceBackend()

@OptIn(UnstableApi::class)
private class TranscodingSubtitleParserFactory(
    private val encodingModeProvider: () -> String
) : Media3SubtitleParser.Factory {
    private val delegate = DefaultSubtitleParserFactory()

    private fun isTextSubtitleMime(mimeType: String?): Boolean = when (mimeType) {
        MimeTypes.APPLICATION_SUBRIP,
        MimeTypes.TEXT_SSA,
        MimeTypes.TEXT_VTT,
        MimeTypes.APPLICATION_TTML,
        MimeTypes.APPLICATION_TX3G,
        MimeTypes.APPLICATION_MP4VTT -> true
        else -> false
    }

    override fun supportsFormat(format: Format): Boolean = delegate.supportsFormat(format)

    override fun getCueReplacementBehavior(format: Format): Int = delegate.getCueReplacementBehavior(format)

    override fun create(format: Format): Media3SubtitleParser {
        if (!isTextSubtitleMime(format.sampleMimeType)) {
            return delegate.create(format)
        }
        val effectiveFormat = if (format.initializationData.isNotEmpty() && format.sampleMimeType == MimeTypes.TEXT_SSA) {
            val mode = encodingModeProvider()
            val transcodedInit = format.initializationData.map { chunk ->
                SubtitleCharsetDecoder.transcodeToUtf8Bytes(chunk, mode = mode)
            }
            format.buildUpon().setInitializationData(transcodedInit).build()
        } else {
            format
        }
        val inner = delegate.create(effectiveFormat)
        return object : Media3SubtitleParser {
            override fun parse(
                data: ByteArray,
                offset: Int,
                length: Int,
                outputOptions: Media3SubtitleParser.OutputOptions,
                output: Consumer<CuesWithTiming>
            ) {
                val utf8 = SubtitleCharsetDecoder.transcodeToUtf8Bytes(
                    bytes = data,
                    offset = offset,
                    length = length,
                    mode = encodingModeProvider()
                )
                inner.parse(utf8, 0, utf8.size, outputOptions, output)
            }

            override fun parseToLegacySubtitle(data: ByteArray, offset: Int, length: Int): Subtitle {
                val utf8 = SubtitleCharsetDecoder.transcodeToUtf8Bytes(
                    bytes = data,
                    offset = offset,
                    length = length,
                    mode = encodingModeProvider()
                )
                return inner.parseToLegacySubtitle(utf8, 0, utf8.size)
            }

            override fun reset() {
                inner.reset()
            }

            override fun getCueReplacementBehavior(): Int = inner.cueReplacementBehavior
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
actual fun PlatformVideoSurface(
    backend: MediaPlayerBackend,
    modifier: Modifier
) {
    val context = LocalContext.current
    val exoBackend = backend as? ExoPlayerSurfaceBackend
    DisposableEffect(context, exoBackend) {
        if (AndroidSqlDriverContext.appContext == null) {
            AndroidSqlDriverContext.appContext = context.applicationContext
        }
        onDispose {
            exoBackend?.attachedPlayerView?.player = null
            exoBackend?.attachedPlayerView = null
        }
    }

    if (exoBackend != null) {
        AndroidView(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    setBackgroundColor(android.graphics.Color.BLACK)
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    resizeMode = exoBackend.videoResizeMode
                    keepScreenOn = true
                    isFocusable = false
                    isFocusableInTouchMode = false
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    exoBackend.attachedPlayerView = this
                    player = exoBackend.ensurePlayerInitialized()
                }
            },
            update = { playerView ->
                exoBackend.attachedPlayerView = playerView
                playerView.resizeMode = exoBackend.videoResizeMode
                val currentPlayer = exoBackend.exoPlayer
                if (playerView.player !== currentPlayer) {
                    playerView.player = currentPlayer
                }
            }
        )
    } else {
        Box(modifier = modifier.fillMaxSize().background(Color.Black))
    }
}
