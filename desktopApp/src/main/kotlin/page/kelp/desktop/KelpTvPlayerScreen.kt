package page.kelp.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlin.math.abs
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.i18n.kelpStrings
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.WatchedStatus
import page.kelp.core.model.WatchedType
import page.kelp.core.player.LibMpvJnaBackend
import page.kelp.core.player.PlatformVideoSurface
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import page.kelp.ui.ScreensaverEngine

private enum class TvPlayerModal {
    NONE,
    AUDIO,
    SUBTITLES,
    EPISODES,
    OPTIONS
}

private data class TvPlayerModalEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val selected: Boolean,
    val onSelect: () -> Unit
)

private data class TvPlayerChapter(
    val index: Int,
    val title: String,
    val startMs: Long,
    val fraction: Float
)

private data class TvBottomControlItem(
    val id: String,
    val label: String,
    val icon: KelpIconType,
    val onClick: () -> Unit
)

private const val RESIZE_MODE_FIT = 0
private const val RESIZE_MODE_ZOOM = 1
private const val RESIZE_MODE_FILL = 2

/**
 * Minimalist bottom-gradient Desktop TV Video Player & OSD (Mouse + Keyboard):
 * - Subtle dark gradient from the bottom of the screen only.
 * - Top of OSD: Left-aligned smaller episode tag (`S1, E1 • Název epizody`) + large Movie/Series title below it;
 *   Right-aligned circular icon buttons for Subtitles and Audio Track.
 * - Center of OSD: Segmented timeline with chapter markers, vertical playhead, playhead-aligned current time
 *   + play/pause state icon (`04:33 (||)`), and right-aligned remaining time (`-54:08`). Clicking the timeline seeks directly.
 * - Bottom of OSD: Secondary transport & player controls (`-10 s`, `Pauza`, `+10 s`, `Stop`, `Díly`, `Možnosti přehrávače`)
 *   that peek halfway from the bottom edge in a dark state until focused or hovered with the mouse, when they smoothly slide up into full view.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun TvPlayerScreen(
    controller: KelpAppController,
    stream: ResolvedStream,
    isGlobalScreensaverActive: Boolean = false,
    onEscalatePauseToScreensaver: () -> Unit = {},
    onToggleFullscreen: () -> Unit = {}
) {
    val s = kelpStrings()
    val rawPlayerState by controller.playerBackend.state.collectAsState()
    val p2pState by controller.p2pSessionState.collectAsState()
    val p2pError by controller.p2pStartupError.collectAsState()
    val playerState = remember(rawPlayerState, p2pState, p2pError) {
        rawPlayerState.copy(
            errorMessage = p2pError ?: rawPlayerState.errorMessage,
            isBuffering = rawPlayerState.isBuffering || p2pState.isConnecting
        )
    }
    val settings by controller.appSettings.collectAsState()
    val selectedMedia by controller.selectedMedia.collectAsState()
    val detail by controller.detailState.collectAsState()
    val nextEpisodeTarget by controller.nextEpisodeTarget.collectAsState()

    val mpvBackend = controller.playerBackend as? LibMpvJnaBackend
    val isTvEpisode = selectedMedia?.type == MediaType.SERIES
    val currentSeason = detail?.selectedSeason ?: 1
    val currentEpisode = detail?.selectedEpisode ?: 1
    val mainTitle = selectedMedia?.title ?: stream.title

    val currentEpisodeObj = remember(detail?.episodes, currentEpisode) {
        detail?.episodes?.firstOrNull { it.episodeNumber == currentEpisode }
    }

    val topHeaderSubline = remember(isTvEpisode, currentSeason, currentEpisode, currentEpisodeObj, selectedMedia, stream) {
        if (isTvEpisode) {
            val epName = currentEpisodeObj?.name?.takeIf { it.isNotBlank() }
            if (epName != null) {
                "S$currentSeason, E$currentEpisode  •  $epName"
            } else {
                "S$currentSeason, E$currentEpisode"
            }
        } else {
            listOfNotNull(
                selectedMedia?.year?.takeIf { it.isNotBlank() },
                stream.resolution.takeIf { it.isNotBlank() },
                stream.codecs.takeIf { it.isNotBlank() }
            ).joinToString("  •  ")
        }
    }

    var osdVisible by remember { mutableStateOf(true) }
    var isPauseShowcaseActive by remember(stream.id) { mutableStateOf(false) }
    var wasGlobalScreensaverActive by remember { mutableStateOf(false) }
    var lastPointerPos by remember(stream.id) { mutableStateOf<Offset?>(null) }
    var osdRevealedByPointerMoveAtMs by remember { mutableLongStateOf(0L) }
    var scrubbingFraction by remember(stream.id) { mutableStateOf<Float?>(null) }
    var activeModal by remember { mutableStateOf(TvPlayerModal.NONE) }
    var lastInteractionTick by remember { mutableLongStateOf(0L) }
    var volumeHudText by remember { mutableStateOf<String?>(null) }
    var volumeHudTick by remember { mutableLongStateOf(0L) }
    var resizeMode by remember {
        mutableIntStateOf(mpvBackend?.videoResizeMode ?: RESIZE_MODE_FIT)
    }

    LaunchedEffect(volumeHudTick) {
        if (volumeHudText != null) {
            delay(1600L)
            volumeHudText = null
        }
    }

    fun adjustVolume(delta: Int) {
        val currentVol = controller.playerBackend.state.value.volumePercent
        val nextVol = (currentVol + delta).coerceIn(0, 150)
        controller.playerBackend.setVolume(nextVol)
        volumeHudText = if (nextVol == 0) s.playerMutedLabel else s.playerVolumeLabel(nextVol)
        volumeHudTick++
    }

    fun toggleMuteWithHud() {
        controller.playerBackend.toggleMute()
        val st = controller.playerBackend.state.value
        volumeHudText = if (st.isMuted) s.playerMutedLabel else s.playerVolumeLabel(st.volumePercent)
        volumeHudTick++
    }

    val rootFocusRequester = remember { FocusRequester() }
    val volumeBtnFocusRequester = remember { FocusRequester() }
    val subtitlesBtnFocusRequester = remember { FocusRequester() }
    val audioBtnFocusRequester = remember { FocusRequester() }
    val seekBarFocusRequester = remember { FocusRequester() }
    val errorExitFocusRequester = remember { FocusRequester() }
    val skipIntroFocusRequester = remember { FocusRequester() }
    val upNextPlayFocusRequester = remember { FocusRequester() }
    val upNextStreamFocusRequester = remember { FocusRequester() }
    val upNextCancelFocusRequester = remember { FocusRequester() }

    var dismissedIntroStartSec by remember(stream.id) { mutableStateOf<Double?>(null) }
    var autoSkippedIntroStartSec by remember(stream.id) { mutableStateOf<Double?>(null) }
    var upNextAutoPlayCancelled by remember(stream.id) { mutableStateOf(false) }

    val seekStepMs = settings.seekStepSeconds.coerceIn(5, 60) * 1_000L
    val configuredCountdownSec = settings.upNextCountdownSeconds.coerceIn(5, 30)
    val skipIntroMode = settings.effectiveSkipIntroMode
    val activeIntro = playerState.activeIntroChapter
    val isCurrentIntroDismissed = activeIntro != null &&
        dismissedIntroStartSec?.let { abs(it - activeIntro.startSeconds) < 3.0 } == true

    LaunchedEffect(stream.id, skipIntroMode, activeIntro?.startSeconds) {
        if (skipIntroMode == "auto" &&
            activeIntro != null &&
            activeIntro.endSeconds != null &&
            playerState.errorMessage == null &&
            autoSkippedIntroStartSec?.let { abs(it - activeIntro.startSeconds) < 3.0 } != true
        ) {
            autoSkippedIntroStartSec = activeIntro.startSeconds
            controller.playerBackend.skipIntro()
        }
    }

    val showSkipIntroButton = skipIntroMode == "button" &&
        activeIntro != null &&
        activeIntro.endSeconds != null &&
        !isCurrentIntroDismissed &&
        !isPauseShowcaseActive &&
        playerState.errorMessage == null &&
        activeModal == TvPlayerModal.NONE

    val showUpNextCard = settings.upNextPopupEnabled &&
        isTvEpisode &&
        nextEpisodeTarget != null &&
        (playerState.showUpNextPrompt || playerState.isCompleted) &&
        playerState.errorMessage == null &&
        activeModal == TvPlayerModal.NONE

    val isUpNextCountdownActive = showUpNextCard &&
        settings.autoPlayNextEpisodeEnabled &&
        !upNextAutoPlayCancelled

    var upNextCountdownSec by remember(stream.id, showUpNextCard, configuredCountdownSec) {
        mutableIntStateOf(configuredCountdownSec)
    }
    val latestIsPlaying by rememberUpdatedState(playerState.isPlaying)
    val latestIsCompleted by rememberUpdatedState(playerState.isCompleted)

    LaunchedEffect(stream.id, isUpNextCountdownActive, configuredCountdownSec) {
        if (isUpNextCountdownActive) {
            upNextCountdownSec = configuredCountdownSec
            while (upNextCountdownSec > 0 && !upNextAutoPlayCancelled) {
                delay(1000L)
                if (latestIsPlaying || latestIsCompleted) {
                    upNextCountdownSec--
                }
            }
            if (upNextCountdownSec <= 0 && !upNextAutoPlayCancelled && settings.autoPlayNextEpisodeEnabled) {
                controller.playNextEpisodeImmediate(currentSeason, currentEpisode)
            }
        }
    }

    var isSeekBarFocused by remember { mutableStateOf(false) }
    var focusedBottomIndex by remember { mutableIntStateOf(-1) }
    var lastFocusedBottomIndex by remember { mutableIntStateOf(1) }
    val isBottomRowFocused = focusedBottomIndex >= 0

    BackHandler {
        if (activeModal != TvPlayerModal.NONE) {
            activeModal = TvPlayerModal.NONE
        } else if (isPauseShowcaseActive) {
            isPauseShowcaseActive = false
            osdVisible = true
            lastInteractionTick++
        } else if (isUpNextCountdownActive) {
            upNextAutoPlayCancelled = true
            runCatching { upNextPlayFocusRequester.requestFocus() }
        } else if (showSkipIntroButton && !osdVisible) {
            dismissedIntroStartSec = activeIntro.startSeconds
            runCatching { rootFocusRequester.requestFocus() }
        } else if (osdVisible && playerState.errorMessage == null) {
            if (isBottomRowFocused) {
                focusedBottomIndex = -1
                runCatching { seekBarFocusRequester.requestFocus() }
            } else {
                osdVisible = false
            }
        } else {
            controller.stopPlaybackAndSaveProgress(currentSeason, currentEpisode)
        }
    }

    LaunchedEffect(settings.autoFrameRateEnabled) {
        mpvBackend?.autoFrameRateEnabled = settings.autoFrameRateEnabled
    }

    // Periodically save playback progress every 10 seconds while playing (off UI thread, lightweight periodic update)
    LaunchedEffect(playerState.isPlaying, currentSeason, currentEpisode) {
        while (playerState.isPlaying) {
            delay(10_000L)
            withContext(Dispatchers.IO) {
                controller.saveCurrentPlaybackProgress(currentSeason, currentEpisode, periodic = true)
            }
        }
    }

    // Auto-hide OSD after 5s of inactivity during active playback
    LaunchedEffect(osdVisible, activeModal, scrubbingFraction != null, playerState.isPlaying, playerState.errorMessage, lastInteractionTick) {
        if (osdVisible && activeModal == TvPlayerModal.NONE && scrubbingFraction == null && playerState.isPlaying && playerState.errorMessage == null) {
            delay(5000L)
            osdVisible = false
            focusedBottomIndex = -1
        }
    }

    // Pause Showcase (player screensaver) when paused and inactive: hides OSD & displays Clear Art + synopsis
    val pauseScreensaverSec = settings.playerPauseScreensaverSeconds
    val canEnterPauseShowcase = pauseScreensaverSec > 0 &&
        !playerState.isPlaying &&
        !playerState.isBuffering &&
        !playerState.isCompleted &&
        playerState.errorMessage == null &&
        activeModal == TvPlayerModal.NONE &&
        scrubbingFraction == null &&
        !showUpNextCard &&
        !isGlobalScreensaverActive

    LaunchedEffect(canEnterPauseShowcase, pauseScreensaverSec, lastInteractionTick) {
        if (!canEnterPauseShowcase) {
            isPauseShowcaseActive = false
        } else {
            delay(pauseScreensaverSec.coerceIn(5, 300) * 1_000L)
            isPauseShowcaseActive = true
            osdVisible = false
            focusedBottomIndex = -1
        }
    }

    // Menu screensaver runs exclusively in menus and never escalates from playback pause.

    LaunchedEffect(isGlobalScreensaverActive) {
        if (wasGlobalScreensaverActive && !isGlobalScreensaverActive) {
            isPauseShowcaseActive = false
            osdVisible = true
            lastInteractionTick++
        }
        wasGlobalScreensaverActive = isGlobalScreensaverActive
    }

    // Focus management when switching between hidden OSD, visible OSD, pause showcase, error state, Skip Intro, Up Next, and modal
    LaunchedEffect(osdVisible, isPauseShowcaseActive, activeModal, playerState.errorMessage != null, showSkipIntroButton, showUpNextCard) {
        delay(40)
        when {
            playerState.errorMessage != null -> {
                runCatching { errorExitFocusRequester.requestFocus() }
            }
            activeModal != TvPlayerModal.NONE -> {
                // Modal handles its own internal focus
            }
            isPauseShowcaseActive -> {
                focusedBottomIndex = -1
                runCatching { rootFocusRequester.requestFocus() }
            }
            showUpNextCard -> {
                focusedBottomIndex = -1
                runCatching { upNextPlayFocusRequester.requestFocus() }
            }
            showSkipIntroButton -> {
                focusedBottomIndex = -1
                runCatching { skipIntroFocusRequester.requestFocus() }
            }
            osdVisible -> {
                focusedBottomIndex = -1
                runCatching { seekBarFocusRequester.requestFocus() }
            }
            else -> {
                focusedBottomIndex = -1
                runCatching { rootFocusRequester.requestFocus() }
            }
        }
    }

    val resizeModeLabel = when (resizeMode) {
        RESIZE_MODE_ZOOM -> s.playerResizeFillCrop
        RESIZE_MODE_FILL -> s.playerResizeStretch
        else -> s.playerResizeFit
    }

    // Compute chapter markers along the timeline (prefers real chapters from container/IntroDB)
    val chapters = remember(playerState.durationMs, playerState.chapters, s) {
        val dur = playerState.durationMs
        if (playerState.chapters.isNotEmpty() && dur > 0L) {
            playerState.chapters.mapIndexed { idx, ch ->
                val startMs = (ch.startSeconds * 1000.0).toLong().coerceIn(0L, dur)
                TvPlayerChapter(
                    index = idx + 1,
                    title = ch.title.ifBlank { s.playerChapterNumber(idx + 1) },
                    startMs = startMs,
                    fraction = (startMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                )
            }
        } else if (dur <= 120_000L) {
            emptyList()
        } else {
            val targetCount = (dur / 480_000L).toInt().coerceIn(4, 10)
            val stepMs = dur / targetCount
            (0 until targetCount).map { idx ->
                val start = idx * stepMs
                TvPlayerChapter(
                    index = idx + 1,
                    title = s.playerChapterNumber(idx + 1),
                    startMs = start,
                    fraction = (start.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                )
            }
        }
    }

    val activeChapter = remember(chapters, playerState.positionMs) {
        chapters.lastOrNull { playerState.positionMs >= it.startMs }
    }

    val bottomControls = remember(
        playerState.isPlaying,
        isTvEpisode,
        currentSeason,
        currentEpisode,
        seekStepMs,
        s
    ) {
        val seekSecLabel = (seekStepMs / 1_000L).toInt()
        buildList {
            add(
                TvBottomControlItem(
                    id = "rewind",
                    label = "-$seekSecLabel s",
                    icon = KelpIconType.SKIP_BACK,
                    onClick = {
                        controller.playerBackend.seekTo((playerState.positionMs - seekStepMs).coerceAtLeast(0L))
                    }
                )
            )
            add(
                TvBottomControlItem(
                    id = "play_pause",
                    label = if (playerState.isPlaying) s.playerPause else s.playerPlay,
                    icon = if (playerState.isPlaying) KelpIconType.PAUSE else KelpIconType.PLAY,
                    onClick = {
                        controller.playerBackend.togglePlayPause()
                    }
                )
            )
            add(
                TvBottomControlItem(
                    id = "forward",
                    label = "+$seekSecLabel s",
                    icon = KelpIconType.SKIP_FORWARD,
                    onClick = {
                        controller.playerBackend.seekTo(playerState.positionMs + seekStepMs)
                    }
                )
            )
            add(
                TvBottomControlItem(
                    id = "stop",
                    label = s.playerStop,
                    icon = KelpIconType.STOP,
                    onClick = {
                        controller.stopPlaybackAndSaveProgress(currentSeason, currentEpisode)
                    }
                )
            )
            if (isTvEpisode) {
                add(
                    TvBottomControlItem(
                        id = "episodes",
                        label = s.playerEpisodes,
                        icon = KelpIconType.SERIES,
                        onClick = {
                            activeModal = TvPlayerModal.EPISODES
                        }
                    )
                )
            }
            add(
                TvBottomControlItem(
                    id = "options",
                    label = s.playerOptions,
                    icon = KelpIconType.SLIDERS,
                    onClick = {
                        activeModal = TvPlayerModal.OPTIONS
                    }
                )
            )
        }
    }

    val bottomControlRequesters = remember(bottomControls.size) {
        List(bottomControls.size) { FocusRequester() }
    }

    val isGpuOverlay = LocalDesktopGpuOverlayActive.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isGpuOverlay) Color.Transparent else Color.Black)
            .focusRequester(rootFocusRequester)
            .focusable()
            .onPointerEvent(PointerEventType.Move) { pointerEvent ->
                val pos = pointerEvent.changes.firstOrNull()?.position
                val significantMove = if (pos == null) {
                    true
                } else {
                    val prev = lastPointerPos
                    if (prev == null) {
                        lastPointerPos = pos
                        false
                    } else if (ScreensaverEngine.isPointerMovementWake(pos.x - prev.x, pos.y - prev.y)) {
                        lastPointerPos = pos
                        true
                    } else {
                        false
                    }
                }
                if (significantMove) {
                    lastInteractionTick++
                    if (isPauseShowcaseActive) {
                        isPauseShowcaseActive = false
                        osdVisible = true
                        osdRevealedByPointerMoveAtMs = System.currentTimeMillis()
                    } else if (!osdVisible && playerState.errorMessage == null) {
                        osdVisible = true
                        osdRevealedByPointerMoveAtMs = System.currentTimeMillis()
                    }
                }
            }
            .onPointerEvent(PointerEventType.Scroll) { pointerEvent ->
                if (activeModal == TvPlayerModal.NONE && playerState.errorMessage == null && !isPauseShowcaseActive) {
                    val scrollY = pointerEvent.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                    if (scrollY != 0f) {
                        lastInteractionTick++
                        adjustVolume(if (scrollY < 0f) +5 else -5)
                    }
                }
            }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown && event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) {
                    return@onPreviewKeyEvent false
                }
                lastInteractionTick++
                val keyCode = event.nativeKeyEvent.keyCode

                if (activeModal != TvPlayerModal.NONE) {
                    if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
                        activeModal = TvPlayerModal.NONE
                        return@onPreviewKeyEvent true
                    }
                    return@onPreviewKeyEvent false
                }

                if (isPauseShowcaseActive) {
                    isPauseShowcaseActive = false
                    if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || keyCode == KeyEvent.KEYCODE_SPACE || event.key == Key.K) {
                        controller.playerBackend.togglePlayPause()
                    }
                    osdVisible = true
                    return@onPreviewKeyEvent true
                }

                if (playerState.errorMessage == null && event.type == KeyEventType.KeyDown) {
                    when (event.key) {
                        Key.K -> {
                            controller.playerBackend.togglePlayPause()
                            osdVisible = true
                            return@onPreviewKeyEvent true
                        }
                        Key.J -> {
                            controller.playerBackend.seekTo((playerState.positionMs - seekStepMs).coerceAtLeast(0L))
                            osdVisible = true
                            return@onPreviewKeyEvent true
                        }
                        Key.L -> {
                            controller.playerBackend.seekTo(playerState.positionMs + seekStepMs)
                            osdVisible = true
                            return@onPreviewKeyEvent true
                        }
                        Key.M -> {
                            toggleMuteWithHud()
                            return@onPreviewKeyEvent true
                        }
                        Key.F -> {
                            onToggleFullscreen()
                            return@onPreviewKeyEvent true
                        }
                        else -> Unit
                    }
                }

                when (keyCode) {
                    KeyEvent.KEYCODE_BACK,
                    KeyEvent.KEYCODE_ESCAPE -> {
                        if (osdVisible && playerState.errorMessage == null) {
                            if (isBottomRowFocused) {
                                focusedBottomIndex = -1
                                runCatching { seekBarFocusRequester.requestFocus() }
                            } else {
                                osdVisible = false
                            }
                            true
                        } else {
                            controller.stopPlaybackAndSaveProgress(currentSeason, currentEpisode)
                            true
                        }
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                    KeyEvent.KEYCODE_SPACE -> {
                        controller.playerBackend.togglePlayPause()
                        osdVisible = true
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER -> {
                        if (!osdVisible && playerState.errorMessage == null) {
                            osdVisible = true
                            true
                        } else false
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (!osdVisible && playerState.errorMessage == null) {
                            controller.playerBackend.seekTo((playerState.positionMs - seekStepMs).coerceAtLeast(0L))
                            osdVisible = true
                            true
                        } else false
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (!osdVisible && playerState.errorMessage == null) {
                            controller.playerBackend.seekTo(playerState.positionMs + seekStepMs)
                            osdVisible = true
                            true
                        } else false
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (!osdVisible && playerState.errorMessage == null) {
                            adjustVolume(+5)
                            true
                        } else false
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (!osdVisible && playerState.errorMessage == null) {
                            adjustVolume(-5)
                            true
                        } else false
                    }
                    else -> false
                }
            }
    ) {
        // 1. Desktop Video Layer (libmpv JNA or preview surface)
        PlatformVideoSurface(
            backend = controller.playerBackend,
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {
                        lastInteractionTick++
                        val nowMs = System.currentTimeMillis()
                        if (!osdVisible) {
                            osdVisible = true
                        } else if (shouldTogglePlayPauseOnVideoTap(osdVisible, nowMs, osdRevealedByPointerMoveAtMs)) {
                            controller.playerBackend.togglePlayPause()
                        }
                    }
                )
        )

        // 2. External Subtitle Overlay (for custom parsed cues)
        val subtitleText = playerState.activeSubtitleText
        if (!subtitleText.isNullOrBlank() && !isPauseShowcaseActive) {
            val subFontSize = settings.subtitleFontSizeSp.coerceIn(18, 42)
            val subPadH = settings.subtitlePaddingDp.coerceIn(6, 28).dp
            val subPadV = (settings.subtitlePaddingDp / 2).coerceIn(4, 16).dp
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        horizontal = 72.dp,
                        vertical = if (osdVisible) 210.dp else settings.subtitleBottomOffsetDp.dp
                    )
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        page.kelp.ui.parseKelpHexColor(settings.subtitleBgColorHex, Color.Black)
                            .copy(alpha = settings.subtitleBgOpacity.coerceIn(0f, 1f))
                    )
                    .padding(horizontal = subPadH, vertical = subPadV)
            ) {
                Text(
                    text = subtitleText,
                    color = page.kelp.ui.parseKelpHexColor(settings.subtitleColorHex, Color.White),
                    fontSize = subFontSize.sp,
                    lineHeight = (subFontSize * settings.subtitleLineHeightMultiplier.coerceIn(1.05f, 1.8f)).sp,
                    fontWeight = if (settings.subtitleFontWeight.equals("bold", ignoreCase = true)) {
                        FontWeight.Bold
                    } else {
                        FontWeight.Normal
                    },
                    textAlign = TextAlign.Center
                )
            }
        }

        // 3. Center Buffering or Error Status
        if (playerState.errorMessage != null) {
            val errorExternalFocusRequester = remember { FocusRequester() }
            val errorBackFocusRequester = remember { FocusRequester() }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.85f))
                    .padding(48.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.widthIn(max = 640.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    Text(
                        text = playerState.errorMessage ?: s.playerPlaybackError,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TvPlayerPillButton(
                            label = s.playerSelectOtherStream,
                            icon = KelpIconType.MOVIE,
                            dimmed = false,
                            onClick = {
                                controller.stopPlaybackAndSaveProgress(currentSeason, currentEpisode)
                                controller.openStreamSelectModal(currentSeason, currentEpisode, forceManualPicker = true)
                            },
                            modifier = Modifier
                                .focusRequester(errorExitFocusRequester)
                                .onPreviewKeyEvent { event ->
                                    if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (event.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP,
                                        KeyEvent.KEYCODE_DPAD_DOWN,
                                        KeyEvent.KEYCODE_DPAD_LEFT -> true
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            runCatching { errorExternalFocusRequester.requestFocus() }
                                            true
                                        }
                                        else -> false
                                    }
                                }
                        )
                        TvPlayerPillButton(
                            label = s.externalPlayerErrorRescue,
                            icon = KelpIconType.EXTERNAL_OPEN,
                            dimmed = false,
                            onClick = {
                                val summary = selectedMedia ?: MediaSummary(
                                    id = stream.id,
                                    title = mainTitle,
                                    type = MediaType.MOVIE
                                )
                                controller.stopPlaybackAndSaveProgress(currentSeason, currentEpisode)
                                controller.openStreamInExternalPlayer(
                                    summary = summary,
                                    stream = stream,
                                    targetAppId = null,
                                    season = currentSeason,
                                    episode = currentEpisode
                                )
                            },
                            modifier = Modifier
                                .focusRequester(errorExternalFocusRequester)
                                .onPreviewKeyEvent { event ->
                                    if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (event.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP,
                                        KeyEvent.KEYCODE_DPAD_DOWN -> true
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            runCatching { errorExitFocusRequester.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            runCatching { errorBackFocusRequester.requestFocus() }
                                            true
                                        }
                                        else -> false
                                    }
                                }
                        )
                        TvPlayerPillButton(
                            label = s.commonBack,
                            icon = KelpIconType.ARROW_LEFT,
                            dimmed = false,
                            onClick = { controller.stopPlaybackAndSaveProgress(currentSeason, currentEpisode) },
                            modifier = Modifier
                                .focusRequester(errorBackFocusRequester)
                                .onPreviewKeyEvent { event ->
                                    if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (event.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP,
                                        KeyEvent.KEYCODE_DPAD_DOWN,
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            runCatching { errorExternalFocusRequester.requestFocus() }
                                            true
                                        }
                                        else -> false
                                    }
                                }
                        )
                    }
                }
            }
        } else if (playerState.isBuffering) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = if (p2pState.isActive) 0.78f else 0f))
                    .then(
                        if (p2pState.isActive) Modifier.border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(12.dp))
                        else Modifier
                    )
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val p2pPercent = (p2pState.bufferProgress * 100f).toInt().coerceIn(0, 100)
                val primaryText = when {
                    p2pState.isActive && !p2pState.statusMessage.isNullOrBlank() && p2pState.peers == 0 ->
                        p2pState.statusMessage!!
                    p2pState.isActive ->
                        s.p2pBufferingHud(p2pPercent, p2pState.peers, p2pState.formattedSpeed())
                    else -> s.playerLoadingStream
                }
                Text(
                    text = primaryText,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // 3b. Monochrome Desktop Volume HUD Pill (mouse wheel / Up-Down / M mute)
        volumeHudText?.let { volMsg ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 28.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xE6101010))
                    .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(50))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    KelpIcon(
                        icon = if (playerState.isMuted || playerState.volumePercent == 0) KelpIconType.VOLUME_MUTE else KelpIconType.VOLUME,
                        color = Color.White,
                        size = 15.dp
                    )
                    Text(
                        text = volMsg,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // 4. Bottom-Gradient OSD (Inspired by Reference + Bottom Controls Row)
        if (osdVisible && !isPauseShowcaseActive && playerState.errorMessage == null) {
            val isDrawerExpanded = !DesktopInputMode.isKeyboard || isBottomRowFocused
            val drawerSlideOffset by animateDpAsState(
                targetValue = if (isDrawerExpanded) 0.dp else 22.dp,
                animationSpec = tween(durationMillis = 220),
                label = "drawerSlideOffset"
            )
            val drawerRowAlpha by animateFloatAsState(
                targetValue = if (isDrawerExpanded) 1.0f else 0.42f,
                animationSpec = tween(durationMillis = 220),
                label = "drawerRowAlpha"
            )
            val bottomGradientAlpha by animateFloatAsState(
                targetValue = if (isDrawerExpanded) 0.92f else 0.78f,
                animationSpec = tween(durationMillis = 220),
                label = "bottomGradientAlpha"
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .focusProperties {
                        canFocus = activeModal == TvPlayerModal.NONE
                    }
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.42f to Color.Transparent,
                            0.68f to Color.Black.copy(alpha = 0.45f),
                            0.86f to Color.Black.copy(alpha = bottomGradientAlpha * 0.82f),
                            1.0f to Color.Black.copy(alpha = bottomGradientAlpha)
                        )
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .offset(y = drawerSlideOffset)
                        .padding(horizontal = 56.dp)
                        .padding(bottom = if (isDrawerExpanded) 26.dp else 0.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // ROW 1: Left-aligned Episode/Metadata + Main Title | Right-aligned Subtitles & Audio Circular Buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 32.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (topHeaderSubline.isNotBlank()) {
                                Text(
                                    text = topHeaderSubline,
                                    color = Color.White.copy(alpha = 0.86f),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = mainTitle,
                                color = Color.White,
                                fontSize = 30.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TvPlayerPillButton(
                                label = if (playerState.isMuted || playerState.volumePercent == 0) s.playerMutedLabel else "${playerState.volumePercent} %",
                                icon = if (playerState.isMuted || playerState.volumePercent == 0) KelpIconType.VOLUME_MUTE else KelpIconType.VOLUME,
                                dimmed = false,
                                onClick = { toggleMuteWithHud() },
                                modifier = Modifier
                                    .focusRequester(volumeBtnFocusRequester)
                                    .onFocusChanged { if (it.isFocused) focusedBottomIndex = -1 }
                                    .onPreviewKeyEvent { event ->
                                        if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                        when (event.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                adjustVolume(+5)
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_LEFT -> true
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                runCatching { subtitlesBtnFocusRequester.requestFocus() }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                runCatching { seekBarFocusRequester.requestFocus() }
                                                true
                                            }
                                            else -> false
                                        }
                                    }
                            )

                            TvPlayerCircleIconButton(
                                icon = KelpIconType.SUBTITLES,
                                onClick = { activeModal = TvPlayerModal.SUBTITLES },
                                modifier = Modifier
                                    .focusRequester(subtitlesBtnFocusRequester)
                                    .onFocusChanged { if (it.isFocused) focusedBottomIndex = -1 }
                                    .onPreviewKeyEvent { event ->
                                        if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                        when (event.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                if (showUpNextCard) {
                                                    runCatching { upNextPlayFocusRequester.requestFocus() }
                                                } else if (showSkipIntroButton) {
                                                    runCatching { skipIntroFocusRequester.requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                runCatching { volumeBtnFocusRequester.requestFocus() }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                runCatching { audioBtnFocusRequester.requestFocus() }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                runCatching { seekBarFocusRequester.requestFocus() }
                                                true
                                            }
                                            else -> false
                                        }
                                    }
                            )

                            TvPlayerCircleIconButton(
                                icon = KelpIconType.AUDIO_WAVE,
                                onClick = { activeModal = TvPlayerModal.AUDIO },
                                modifier = Modifier
                                    .focusRequester(audioBtnFocusRequester)
                                    .onFocusChanged { if (it.isFocused) focusedBottomIndex = -1 }
                                    .onPreviewKeyEvent { event ->
                                        if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                        when (event.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                if (showUpNextCard) {
                                                    runCatching { upNextPlayFocusRequester.requestFocus() }
                                                } else if (showSkipIntroButton) {
                                                    runCatching { skipIntroFocusRequester.requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                runCatching { subtitlesBtnFocusRequester.requestFocus() }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                runCatching { seekBarFocusRequester.requestFocus() }
                                                true
                                            }
                                            else -> false
                                        }
                                    }
                            )
                        }
                    }

                    // ROW 2: Timeline with Chapter Markers, Playhead, Current Time + Playback Status Icon, and Remaining Time
                    val durationMs = playerState.durationMs.coerceAtLeast(1L)
                    val playbackProgressFraction = if (playerState.durationMs > 0L) {
                        (playerState.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    val progressFraction = scrubbingFraction ?: playbackProgressFraction
                    val displayedPositionMs = scrubbingFraction?.let { (durationMs * it).toLong() } ?: playerState.positionMs
                    val remainingMs = (playerState.durationMs - displayedPositionMs).coerceAtLeast(0L)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(seekBarFocusRequester)
                            .onFocusChanged { state ->
                                isSeekBarFocused = state.isFocused
                                if (state.isFocused) {
                                    focusedBottomIndex = -1
                                }
                            }
                            .focusable()
                            .onPreviewKeyEvent { event ->
                                if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                when (event.nativeKeyEvent.keyCode) {
                                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                                        controller.playerBackend.seekTo((playerState.positionMs - seekStepMs).coerceAtLeast(0L))
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                        controller.playerBackend.seekTo(playerState.positionMs + seekStepMs)
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                        if (showUpNextCard) {
                                            runCatching { upNextPlayFocusRequester.requestFocus() }
                                        } else if (showSkipIntroButton) {
                                            runCatching { skipIntroFocusRequester.requestFocus() }
                                        } else {
                                            runCatching { subtitlesBtnFocusRequester.requestFocus() }
                                        }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                                        val targetIdx = lastFocusedBottomIndex.coerceIn(0, bottomControlRequesters.lastIndex)
                                        focusedBottomIndex = targetIdx
                                        runCatching { bottomControlRequesters[targetIdx].requestFocus() }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_CENTER,
                                    KeyEvent.KEYCODE_ENTER -> {
                                        controller.playerBackend.togglePlayPause()
                                        true
                                    }
                                    else -> false
                                }
                            },
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // Custom Canvas Timeline Track with Chapter Gaps, Playhead Line & Touch/Mouse Tap + Drag-to-Scrub
                        val isTimelineEngaged = isSeekBarFocused || scrubbingFraction != null
                        val latestDurationMs by rememberUpdatedState(playerState.durationMs)
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(28.dp)
                                .pointerHoverIcon(PointerIcon.Hand)
                                .pointerInput(stream.id) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        down.consume()
                                        lastInteractionTick++
                                        runCatching { seekBarFocusRequester.requestFocus() }
                                        val widthPx = size.width.toFloat().coerceAtLeast(1f)
                                        var currentFraction = (down.position.x / widthPx).coerceIn(0f, 1f)
                                        scrubbingFraction = currentFraction

                                        var finishedWithRelease = false
                                        try {
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                val change = event.changes.firstOrNull { it.id == down.id }
                                                    ?: event.changes.firstOrNull()
                                                    ?: break
                                                currentFraction = (change.position.x / widthPx).coerceIn(0f, 1f)
                                                scrubbingFraction = currentFraction
                                                lastInteractionTick++
                                                change.consume()
                                                if (!change.pressed) {
                                                    finishedWithRelease = true
                                                    break
                                                }
                                            }

                                            val activeDurationMs = latestDurationMs
                                            if (finishedWithRelease && activeDurationMs > 0L) {
                                                controller.playerBackend.seekTo((activeDurationMs * currentFraction).toLong())
                                            }
                                        } finally {
                                            scrubbingFraction = null
                                        }
                                    }
                                }
                        ) {
                            val w = size.width
                            val h = size.height
                            val barHeight = if (isTimelineEngaged) 7.dp.toPx() else 5.dp.toPx()
                            val barTop = (h - barHeight) / 2f
                            val corner = CornerRadius(barHeight / 2f, barHeight / 2f)

                            // Base Track
                            drawRoundRect(
                                color = Color.White.copy(alpha = if (isTimelineEngaged) 0.32f else 0.22f),
                                topLeft = Offset(0f, barTop),
                                size = Size(w, barHeight),
                                cornerRadius = corner
                            )

                            // Filled Progress Track
                            val fillW = (w * progressFraction).coerceIn(0f, w)
                            if (fillW > 0f) {
                                drawRoundRect(
                                    color = if (isTimelineEngaged) Color.White else Color.White.copy(alpha = 0.82f),
                                    topLeft = Offset(0f, barTop),
                                    size = Size(fillW, barHeight),
                                    cornerRadius = corner
                                )
                            }

                            // Chapter Markers (Crisp dark segment gaps along the timeline)
                            val gapWidth = 2.5.dp.toPx()
                            chapters.drop(1).forEach { chapter ->
                                val cx = (w * chapter.fraction).coerceIn(0f, w)
                                drawRect(
                                    color = Color.Black.copy(alpha = 0.88f),
                                    topLeft = Offset((cx - gapWidth / 2f).coerceAtLeast(0f), barTop - 1f),
                                    size = Size(gapWidth, barHeight + 2f)
                                )
                            }

                            // Playhead Vertical Indicator
                            val playheadWidth = if (isTimelineEngaged) 3.dp.toPx() else 2.dp.toPx()
                            val playheadHeight = if (isTimelineEngaged) 15.dp.toPx() else 11.dp.toPx()
                            val playheadX = fillW.coerceIn(playheadWidth / 2f, (w - playheadWidth / 2f).coerceAtLeast(0f))
                            drawRoundRect(
                                color = Color.White,
                                topLeft = Offset(playheadX - playheadWidth / 2f, (h - playheadHeight) / 2f),
                                size = Size(playheadWidth, playheadHeight),
                                cornerRadius = CornerRadius(playheadWidth / 2f, playheadWidth / 2f)
                            )
                        }

                        // Below Timeline: Playhead-aligned Current Time + Play/Pause Badge & Right-aligned Remaining Time
                        BoxWithConstraints(
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val indicatorOffset = (maxWidth * progressFraction - 34.dp)
                                .coerceIn(0.dp, (maxWidth - 190.dp).coerceAtLeast(0.dp))

                            Row(
                                modifier = Modifier.offset(x = indicatorOffset),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text(
                                    text = formatTvDurationMs(displayedPositionMs),
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )

                                // Circular Playback Status Badge (Pause / Play icon)
                                Box(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .border(1.5.dp, Color.White, CircleShape)
                                        .pointerHoverIcon(PointerIcon.Hand)
                                        .clickable { controller.playerBackend.togglePlayPause() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    KelpIcon(
                                        icon = if (playerState.isPlaying) KelpIconType.PAUSE else KelpIconType.PLAY,
                                        color = Color.White,
                                        size = 9.dp
                                    )
                                }

                                val displayedChapter = remember(chapters, displayedPositionMs) {
                                    chapters.lastOrNull { displayedPositionMs >= it.startMs }
                                }
                                if (displayedChapter != null && (isTimelineEngaged || !DesktopInputMode.isKeyboard)) {
                                    Text(
                                        text = "•  ${displayedChapter.title}",
                                        color = Color.White.copy(alpha = 0.68f),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }

                            Text(
                                text = "-${formatTvDurationMs(remainingMs)}",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.align(Alignment.CenterEnd)
                            )
                        }
                    }

                    // ROW 3: Half-Hidden Dark Controls Row that Slides Up & Illuminates When Focused or Hovered
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(drawerRowAlpha),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        bottomControls.forEachIndexed { idx, item ->
                            TvPlayerPillButton(
                                label = item.label,
                                icon = item.icon,
                                dimmed = !isDrawerExpanded,
                                onClick = item.onClick,
                                modifier = Modifier
                                    .focusRequester(bottomControlRequesters[idx])
                                    .onFocusChanged { state ->
                                        if (state.isFocused) {
                                            focusedBottomIndex = idx
                                            lastFocusedBottomIndex = idx
                                        }
                                    }
                                    .onPreviewKeyEvent { event ->
                                        if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                        when (event.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                focusedBottomIndex = -1
                                                runCatching { seekBarFocusRequester.requestFocus() }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> true
                                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                if (idx > 0) {
                                                    runCatching { bottomControlRequesters[idx - 1].requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                if (idx < bottomControls.lastIndex) {
                                                    runCatching { bottomControlRequesters[idx + 1].requestFocus() }
                                                }
                                                true
                                            }
                                            else -> false
                                        }
                                    }
                            )
                        }
                    }
                }
            }
        }

        // 4b. Foreground Floating "Skip Intro" Button & "Up Next" Card (rendered ABOVE the OSD gradient)
        if (showSkipIntroButton && !showUpNextCard) {
            val skipLabel = if (activeIntro.title.equals("Recap", ignoreCase = true)) {
                s.playerSkipRecap
            } else {
                s.playerSkipIntro
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(
                        end = 56.dp,
                        bottom = if (osdVisible) 224.dp else 52.dp
                    )
            ) {
                TvPlayerPillButton(
                    label = skipLabel,
                    icon = KelpIconType.SKIP_FORWARD,
                    dimmed = false,
                    onClick = {
                        dismissedIntroStartSec = activeIntro.startSeconds
                        controller.playerBackend.skipIntro()
                    },
                    modifier = Modifier
                        .focusRequester(skipIntroFocusRequester)
                        .onPreviewKeyEvent { event ->
                            if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                            when (event.nativeKeyEvent.keyCode) {
                                KeyEvent.KEYCODE_BACK,
                                KeyEvent.KEYCODE_ESCAPE -> {
                                    dismissedIntroStartSec = activeIntro.startSeconds
                                    if (osdVisible) {
                                        runCatching { seekBarFocusRequester.requestFocus() }
                                    } else {
                                        runCatching { rootFocusRequester.requestFocus() }
                                    }
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_DOWN -> {
                                    if (!osdVisible) {
                                        osdVisible = true
                                    }
                                    runCatching { seekBarFocusRequester.requestFocus() }
                                    true
                                }
                                else -> false
                            }
                        }
                )
            }
        }

        val currentNextTarget = nextEpisodeTarget
        if (showUpNextCard && currentNextTarget != null) {
            val matched = currentNextTarget.matchedStream
            val streamSubline = when {
                matched != null -> listOfNotNull(
                    matched.resolution.takeIf { it != "?" && it.isNotBlank() },
                    matched.language.takeIf { it != "?" && it.isNotBlank() },
                    matched.sizeLabel.takeIf { it.isNotBlank() },
                    matched.sourceAddonName.takeIf { it.isNotBlank() }
                ).joinToString("  •  ")
                currentNextTarget.isSearchingStream -> s.playerSearchingBestNextStream
                else -> s.playerSelectStreamManual
            }

            val playButtonLabel = if (isUpNextCountdownActive) {
                s.playerNextEpisodeCountdown(upNextCountdownSec)
            } else {
                s.playerPlayNextEpisode
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(
                        end = 56.dp,
                        bottom = if (osdVisible) 224.dp else 48.dp
                    )
                    .widthIn(min = 380.dp, max = 520.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF141414).copy(alpha = 0.96f))
                    .border(1.5.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = s.playerNextEpisodeHeader(currentNextTarget.seasonNumber, currentNextTarget.episodeNumber),
                    color = Color.White.copy(alpha = 0.76f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = currentNextTarget.episodeTitle?.takeIf { it.isNotBlank() }
                        ?: s.episodeNumberLabel(currentNextTarget.episodeNumber),
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = streamSubline,
                    color = Color.White.copy(alpha = 0.82f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvPlayerPillButton(
                        label = playButtonLabel,
                        icon = KelpIconType.PLAY,
                        dimmed = false,
                        onClick = {
                            controller.playNextEpisodeImmediate(currentSeason, currentEpisode)
                        },
                        modifier = Modifier
                            .focusRequester(upNextPlayFocusRequester)
                            .onPreviewKeyEvent { event ->
                                if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                when (event.nativeKeyEvent.keyCode) {
                                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                        runCatching { upNextStreamFocusRequester.requestFocus() }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_LEFT -> true
                                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                                        if (!osdVisible) {
                                            osdVisible = true
                                        }
                                        runCatching { seekBarFocusRequester.requestFocus() }
                                        true
                                    }
                                    KeyEvent.KEYCODE_BACK,
                                    KeyEvent.KEYCODE_ESCAPE -> {
                                        if (isUpNextCountdownActive) {
                                            upNextAutoPlayCancelled = true
                                        } else if (osdVisible) {
                                            runCatching { seekBarFocusRequester.requestFocus() }
                                        } else {
                                            runCatching { rootFocusRequester.requestFocus() }
                                        }
                                        true
                                    }
                                    else -> false
                                }
                            }
                    )

                    TvPlayerPillButton(
                        label = s.playerOtherStream,
                        icon = KelpIconType.SLIDERS,
                        dimmed = false,
                        onClick = {
                            controller.openNextEpisodeStreamSelection(currentSeason, currentEpisode)
                        },
                        modifier = Modifier
                            .focusRequester(upNextStreamFocusRequester)
                            .onPreviewKeyEvent { event ->
                                if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                when (event.nativeKeyEvent.keyCode) {
                                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                                        runCatching { upNextPlayFocusRequester.requestFocus() }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                        if (isUpNextCountdownActive) {
                                            runCatching { upNextCancelFocusRequester.requestFocus() }
                                        }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                                        if (!osdVisible) {
                                            osdVisible = true
                                        }
                                        runCatching { seekBarFocusRequester.requestFocus() }
                                        true
                                    }
                                    KeyEvent.KEYCODE_BACK,
                                    KeyEvent.KEYCODE_ESCAPE -> {
                                        if (isUpNextCountdownActive) {
                                            upNextAutoPlayCancelled = true
                                            runCatching { upNextPlayFocusRequester.requestFocus() }
                                        } else if (osdVisible) {
                                            runCatching { seekBarFocusRequester.requestFocus() }
                                        }
                                        true
                                    }
                                    else -> false
                                }
                            }
                    )

                    if (isUpNextCountdownActive) {
                        TvPlayerPillButton(
                            label = s.commonCancel,
                            icon = KelpIconType.CLOSE,
                            dimmed = false,
                            onClick = {
                                // Stops the automatic countdown while keeping the popup on screen so the user
                                // can finish the scene and click "Přehrát další díl" manually whenever ready.
                                upNextAutoPlayCancelled = true
                                runCatching { upNextPlayFocusRequester.requestFocus() }
                            },
                            modifier = Modifier
                                .focusRequester(upNextCancelFocusRequester)
                                .onPreviewKeyEvent { event ->
                                    if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (event.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            runCatching { upNextStreamFocusRequester.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            if (!osdVisible) {
                                                osdVisible = true
                                            }
                                            runCatching { seekBarFocusRequester.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_BACK,
                                        KeyEvent.KEYCODE_ESCAPE -> {
                                            upNextAutoPlayCancelled = true
                                            runCatching { upNextPlayFocusRequester.requestFocus() }
                                            true
                                        }
                                        else -> false
                                    }
                                }
                        )
                    }
                }
            }
        }

        // 4b. Cinematic Pause Showcase (Clear Art + Synopsis + Technical Details on pause inactivity)
        AnimatedVisibility(
            visible = isPauseShowcaseActive && !isGlobalScreensaverActive && playerState.errorMessage == null && activeModal == TvPlayerModal.NONE,
            enter = fadeIn(animationSpec = tween(durationMillis = 450)),
            exit = fadeOut(animationSpec = tween(durationMillis = 220)),
            modifier = Modifier.fillMaxSize()
        ) {
            DesktopVodPauseShowcaseOverlay(
                controller = controller,
                stream = stream,
                playerState = playerState,
                selectedMedia = selectedMedia,
                detail = detail,
                currentSeason = currentSeason,
                currentEpisode = currentEpisode,
                currentEpisodeObj = currentEpisodeObj,
                showClock = settings.screensaverShowClock,
                onResumePlayback = {
                    lastInteractionTick++
                    isPauseShowcaseActive = false
                    osdVisible = true
                    controller.playerBackend.togglePlayPause()
                }
            )
        }

        // 5. Modal Overlay for Audio, Subtitles, Episodes, and Player Options
        if (activeModal != TvPlayerModal.NONE) {
            val watchedItems by controller.storage.watchedItems.collectAsState()
            val modalTitle = when (activeModal) {
                TvPlayerModal.AUDIO -> s.playerAudioTrack
                TvPlayerModal.SUBTITLES -> s.playerSubtitles
                TvPlayerModal.EPISODES -> s.playerEpisodesModalTitle(currentSeason)
                TvPlayerModal.OPTIONS -> s.playerOptions
                TvPlayerModal.NONE -> ""
            }

            val modalEntries = remember(
                activeModal,
                playerState.audioTracks,
                playerState.subtitleTracks,
                playerState.selectedAudioIndex,
                playerState.selectedSubtitleIndex,
                detail?.episodes,
                watchedItems,
                selectedMedia?.tmdbId,
                currentSeason,
                currentEpisode,
                resizeMode,
                resizeModeLabel,
                settings.autoFrameRateEnabled,
                settings.subtitleEncoding,
                playerState.playbackSpeed,
                playerState.subtitleDelayMs,
                chapters,
                activeChapter,
                s
            ) {
                when (activeModal) {
                    TvPlayerModal.AUDIO -> {
                        playerState.audioTracks.map { track ->
                            val details = listOfNotNull(
                                track.language.uppercase().takeIf { it.isNotBlank() && it != "UND" },
                                track.codec.takeIf { it.isNotBlank() },
                                "${track.channels}ch"
                            ).joinToString("  •  ")
                            TvPlayerModalEntry(
                                id = "aud_${track.index}",
                                title = track.title,
                                subtitle = details,
                                selected = playerState.selectedAudioIndex == track.index,
                                onSelect = {
                                    controller.playerBackend.selectAudioTrack(track.index)
                                    activeModal = TvPlayerModal.NONE
                                }
                            )
                        }
                    }
                    TvPlayerModal.SUBTITLES -> {
                        buildList {
                            add(
                                TvPlayerModalEntry(
                                    id = "sub_off",
                                    title = s.playerSubtitlesOff,
                                    subtitle = s.playerSubtitlesOffDesc,
                                    selected = playerState.selectedSubtitleIndex < 0,
                                    onSelect = {
                                        controller.playerBackend.selectSubtitleTrack(-1)
                                        activeModal = TvPlayerModal.NONE
                                    }
                                )
                            )
                            playerState.subtitleTracks.forEach { sub ->
                                add(
                                    TvPlayerModalEntry(
                                        id = "sub_${sub.index}",
                                        title = sub.title,
                                        subtitle = sub.language.uppercase().takeIf { it != "UND" } ?: sub.format.name,
                                        selected = playerState.selectedSubtitleIndex == sub.index,
                                        onSelect = {
                                            controller.playerBackend.selectSubtitleTrack(sub.index)
                                            activeModal = TvPlayerModal.NONE
                                        }
                                    )
                                )
                            }
                            val encModes = listOf(
                                "auto" to s.settingsSubEncodingAuto,
                                "utf-8" to s.settingsSubEncodingUtf8,
                                "windows-1250" to s.settingsSubEncodingCp1250,
                                "iso-8859-2" to s.settingsSubEncodingIso2
                            )
                            val curEncIdx = encModes.indexOfFirst { it.first.equals(settings.subtitleEncoding, ignoreCase = true) }.coerceAtLeast(0)
                            add(
                                TvPlayerModalEntry(
                                    id = "sub_encoding",
                                    title = s.playerSubEncodingTitle(encModes[curEncIdx].second),
                                    subtitle = s.playerSubEncodingDesc,
                                    selected = curEncIdx != 0,
                                    onSelect = {
                                        val nextMode = encModes[(curEncIdx + 1) % encModes.size].first
                                        controller.updateSettings { it.copy(subtitleEncoding = nextMode) }
                                    }
                                )
                            )
                        }
                    }
                    TvPlayerModal.EPISODES -> {
                        val episodes = detail?.episodes.orEmpty()
                        val targetShowId = selectedMedia?.tmdbId ?: selectedMedia?.id?.hashCode()
                        if (episodes.isNotEmpty()) {
                            episodes.map { ep ->
                                val epProgress = watchedItems.firstOrNull {
                                    it.type == WatchedType.EPISODE &&
                                        (it.showTmdbId == targetShowId || it.tmdbId == targetShowId) &&
                                        it.seasonNumber == currentSeason &&
                                        it.episodeNumber == ep.episodeNumber
                                }
                                val epStatusLabel = when {
                                    epProgress?.status == WatchedStatus.IN_PROGRESS && (epProgress.watchedDurationSeconds ?: 0) > 0 ->
                                        s.playerInProgressClock(formatTvDurationMs((epProgress.watchedDurationSeconds ?: 0) * 1000L))
                                    epProgress?.status == WatchedStatus.WATCHED -> s.mediaWatched
                                    else -> null
                                }
                                val epRuntime = ep.runtime
                                val epSubtitle = buildString {
                                    if (epStatusLabel != null) {
                                        append(epStatusLabel)
                                    }
                                    if (epRuntime != null && epRuntime > 0) {
                                        if (isNotEmpty()) append("  •  ")
                                        append(s.durationMinutes(epRuntime))
                                    }
                                    if (ep.overview.isNotBlank()) {
                                        if (isNotEmpty()) append("  •  ")
                                        append(ep.overview)
                                    }
                                }
                                TvPlayerModalEntry(
                                    id = "ep_${ep.seasonNumber}_${ep.episodeNumber}",
                                    title = "E${ep.episodeNumber}  •  ${ep.name.ifBlank { s.episodeNumberLabel(ep.episodeNumber) }}",
                                    subtitle = epSubtitle,
                                    selected = ep.episodeNumber == currentEpisode,
                                    onSelect = {
                                        activeModal = TvPlayerModal.NONE
                                        if (ep.episodeNumber != currentEpisode) {
                                            controller.stopPlaybackAndSaveProgress(currentSeason, currentEpisode)
                                            controller.openStreamSelectModal(currentSeason, ep.episodeNumber)
                                        }
                                    }
                                )
                            }
                        } else {
                            listOf(
                                TvPlayerModalEntry(
                                    id = "ep_next",
                                    title = s.playerPlayNextEpisodeTarget(currentSeason, currentEpisode + 1),
                                    subtitle = s.playerSearchNextEpisodeStreams,
                                    selected = false,
                                    onSelect = {
                                        activeModal = TvPlayerModal.NONE
                                        controller.stopPlaybackAndSaveProgress(currentSeason, currentEpisode)
                                        controller.openStreamSelectModal(currentSeason, currentEpisode + 1)
                                    }
                                )
                            )
                        }
                    }
                    TvPlayerModal.OPTIONS -> {
                        buildList {
                            add(
                                TvPlayerModalEntry(
                                    id = "opt_aspect",
                                    title = s.playerAspectRatioTitle(resizeModeLabel),
                                    subtitle = s.playerAspectRatioDesc,
                                    selected = false,
                                    onSelect = {
                                        val nextMode = when (resizeMode) {
                                            RESIZE_MODE_FIT -> RESIZE_MODE_ZOOM
                                            RESIZE_MODE_ZOOM -> RESIZE_MODE_FILL
                                            else -> RESIZE_MODE_FIT
                                        }
                                        resizeMode = nextMode
                                        mpvBackend?.setResizeMode(nextMode)
                                    }
                                )
                            )
                            add(
                                TvPlayerModalEntry(
                                    id = "opt_afr",
                                    title = s.playerAfrLabel,
                                    subtitle = if (settings.autoFrameRateEnabled) s.commonOn else s.commonOff,
                                    selected = settings.autoFrameRateEnabled,
                                    onSelect = {
                                        controller.updateSettings { current ->
                                            current.copy(autoFrameRateEnabled = !current.autoFrameRateEnabled)
                                        }
                                    }
                                )
                            )
                            add(
                                TvPlayerModalEntry(
                                    id = "opt_speed",
                                    title = s.playerSpeedOptionTitle("${playerState.playbackSpeed}×"),
                                    subtitle = s.playerSpeedOptionDesc,
                                    selected = abs(playerState.playbackSpeed - 1.0f) > 0.02f,
                                    onSelect = {
                                        val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
                                        val curIdx = speeds.indexOfFirst { abs(it - playerState.playbackSpeed) < 0.05f }
                                        val nextSpeed = speeds[(curIdx + 1) % speeds.size]
                                        controller.playerBackend.setPlaybackSpeed(nextSpeed)
                                    }
                                )
                            )
                            add(
                                TvPlayerModalEntry(
                                    id = "opt_sub_delay",
                                    title = s.playerSubDelayTitle(s.settingsSubDelayValue(playerState.subtitleDelayMs)),
                                    subtitle = s.playerSubDelayDesc,
                                    selected = playerState.subtitleDelayMs != 0,
                                    onSelect = {
                                        val nextDelay = if (playerState.subtitleDelayMs >= 2000) {
                                            -1000
                                        } else {
                                            playerState.subtitleDelayMs + 250
                                        }
                                        controller.playerBackend.setSubtitleDelayMs(nextDelay)
                                    }
                                )
                            )
                            add(
                                TvPlayerModalEntry(
                                    id = "opt_change_stream",
                                    title = s.playerSelectOtherStream,
                                    subtitle = listOfNotNull(
                                        stream.resolution.takeIf { it.isNotBlank() },
                                        stream.codecs.takeIf { it.isNotBlank() },
                                        stream.sizeLabel.takeIf { it.isNotBlank() }
                                    ).joinToString("  •  ").ifBlank { stream.title },
                                    selected = false,
                                    onSelect = {
                                        activeModal = TvPlayerModal.NONE
                                        controller.stopPlaybackAndSaveProgress(currentSeason, currentEpisode)
                                        controller.openStreamSelectModal(currentSeason, currentEpisode, forceManualPicker = true)
                                    }
                                )
                            )
                            chapters.forEach { chapter ->
                                add(
                                    TvPlayerModalEntry(
                                        id = "opt_chap_${chapter.index}",
                                        title = chapter.title,
                                        subtitle = s.playerJumpToChapter(formatTvDurationMs(chapter.startMs)),
                                        selected = activeChapter?.index == chapter.index,
                                        onSelect = {
                                            controller.playerBackend.seekTo(chapter.startMs)
                                            activeModal = TvPlayerModal.NONE
                                        }
                                    )
                                )
                            }
                        }
                    }
                    TvPlayerModal.NONE -> emptyList()
                }
            }

            val closeModalFocusRequester = remember { FocusRequester() }
            val entryFocusRequesters = remember(modalEntries.size) { List(modalEntries.size) { FocusRequester() } }

            LaunchedEffect(activeModal, modalEntries.size) {
                delay(40)
                if (modalEntries.isNotEmpty()) {
                    val selectedIdx = modalEntries.indexOfFirst { it.selected }.coerceAtLeast(0)
                    runCatching { entryFocusRequesters[selectedIdx].requestFocus() }
                } else {
                    runCatching { closeModalFocusRequester.requestFocus() }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.90f)),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .widthIn(max = 580.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 36.dp, vertical = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = modalTitle,
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )

                        TvPlayerPillButton(
                            label = s.commonClose,
                            icon = KelpIconType.CLOSE,
                            dimmed = false,
                            onClick = { activeModal = TvPlayerModal.NONE },
                            modifier = Modifier
                                .focusRequester(closeModalFocusRequester)
                                .onPreviewKeyEvent { event ->
                                    if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (event.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP,
                                        KeyEvent.KEYCODE_DPAD_LEFT,
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            if (entryFocusRequesters.isNotEmpty()) {
                                                runCatching { entryFocusRequesters[0].requestFocus() }
                                            }
                                            true
                                        }
                                        else -> false
                                    }
                                }
                        )
                    }

                    if (modalEntries.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp)
                        ) {
                            Text(
                                text = s.playerNoItemsForStream,
                                color = Color.White.copy(alpha = 0.7f),
                                fontSize = 14.sp
                            )
                        }
                    } else {
                        DesktopLazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            itemsIndexed(modalEntries, key = { _, item -> item.id }) { index, entry ->
                                ListItem(
                                    selected = entry.selected,
                                    onClick = entry.onSelect,
                                    headlineContent = {
                                        Text(
                                            text = entry.title,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    supportingContent = if (entry.subtitle.isNotBlank()) {
                                        {
                                            Text(
                                                text = entry.subtitle,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    } else null,
                                    trailingContent = if (entry.selected) {
                                        {
                                            Text(
                                                text = s.commonActive,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    } else null,
                                    colors = ListItemDefaults.colors(
                                        containerColor = Color.White.copy(alpha = 0.08f),
                                        contentColor = Color.White,
                                        focusedContainerColor = Color.White,
                                        focusedContentColor = Color.Black,
                                        selectedContainerColor = Color.White.copy(alpha = 0.18f),
                                        selectedContentColor = Color.White,
                                        focusedSelectedContainerColor = Color.White,
                                        focusedSelectedContentColor = Color.Black
                                    ),
                                    scale = ListItemDefaults.scale(focusedScale = 1.0f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(entryFocusRequesters[index])
                                        .onPreviewKeyEvent { event ->
                                            if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                            when (event.nativeKeyEvent.keyCode) {
                                                KeyEvent.KEYCODE_DPAD_UP -> {
                                                    if (index > 0) {
                                                        runCatching { entryFocusRequesters[index - 1].requestFocus() }
                                                    } else {
                                                        runCatching { closeModalFocusRequester.requestFocus() }
                                                    }
                                                    true
                                                }
                                                KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                    if (index < modalEntries.lastIndex) {
                                                        runCatching { entryFocusRequesters[index + 1].requestFocus() }
                                                    }
                                                    true
                                                }
                                                KeyEvent.KEYCODE_DPAD_LEFT,
                                                KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                                else -> false
                                            }
                                        }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Circular icon button used on the right side of the title row for Subtitles and Audio Track.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvPlayerCircleIconButton(
    icon: KelpIconType,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0xFF181818).copy(alpha = 0.78f),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))),
            focusedBorder = Border.None
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        modifier = modifier.size(44.dp)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            KelpIcon(
                icon = icon,
                color = LocalContentColor.current,
                size = 18.dp
            )
        }
    }
}

/**
 * Pill-shaped control button used in the peeking bottom drawer and modals.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvPlayerPillButton(
    label: String,
    icon: KelpIconType?,
    dimmed: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (dimmed) Color(0xFF121212).copy(alpha = 0.85f) else Color(0xFF1A1A1A).copy(alpha = 0.88f),
            contentColor = if (dimmed) Color.White.copy(alpha = 0.65f) else Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                BorderStroke(
                    1.dp,
                    if (dimmed) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.22f)
                )
            ),
            focusedBorder = Border.None
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                KelpIcon(
                    icon = icon,
                    color = LocalContentColor.current,
                    size = 14.dp
                )
            }
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

private fun formatTvDurationMs(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "${hours}:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    } else {
        "${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    }
}
