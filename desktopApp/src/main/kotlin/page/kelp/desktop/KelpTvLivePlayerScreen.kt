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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.model.EpgProgram
import page.kelp.core.model.LiveChannel
import page.kelp.core.platform.formatEpochClockHm
import page.kelp.core.player.LibMpvJnaBackend
import page.kelp.core.player.PlatformVideoSurface
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpAsyncImage
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import page.kelp.ui.LivePlaybackMode
import page.kelp.ui.LivePlaybackSession
import page.kelp.ui.LiveTvViewState
import page.kelp.ui.ScreensaverEngine
import kotlin.math.abs

private enum class DesktopLivePlayerModal {
    NONE,
    CHANNELS,
    AUDIO,
    SUBTITLES,
    OPTIONS
}

private data class DesktopLiveControlItem(
    val id: String,
    val label: String,
    val icon: KelpIconType,
    val emphasized: Boolean = false,
    val onClick: () -> Unit
)

private data class DesktopLiveModalEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val selected: Boolean,
    val onSelect: () -> Unit
)

private const val LIVE_RESIZE_FIT = 0
private const val LIVE_RESIZE_ZOOM = 1
private const val LIVE_RESIZE_FILL = 2

/**
 * Dedicated Desktop (Mouse + Keyboard + Touch) Live TV & Archive Player.
 * Strict 3-mode OSD (Non-seekable Live / DVR Timeshift / Archive), PageUp/PageDown zapping,
 * in-player Channels & EPG side overlay, deinterlace control, and dedicated Live error screen.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun TvLivePlayerScreen(
    controller: KelpAppController,
    session: LivePlaybackSession,
    isGlobalScreensaverActive: Boolean = false,
    onEscalatePauseToScreensaver: () -> Unit = {}
) {
    val s = LocalKelpStrings.current
    val playerState by controller.playerBackend.state.collectAsState()
    val liveTvState by controller.liveTvState.collectAsState()
    val settings by controller.appSettings.collectAsState()
    val nowSec by controller.nowEpochSeconds.collectAsState()

    val mpvBackend = controller.playerBackend as? LibMpvJnaBackend
    val channel = session.channel
    val isCatchup = session.mode == LivePlaybackMode.CATCHUP
    val canSeek = playerState.canSeek
    val isFavorite = liveTvState.channelPreferences[channel.preferenceKey]?.isFavorite == true

    val channelPrograms = remember(liveTvState.epgByChannel, liveTvState.epgAliasToChannelId, liveTvState.channelPreferences, channel) {
        controller.resolveProgramsForChannel(channel, liveTvState)
    }
    val currentLiveProg = remember(channelPrograms, nowSec, session.catchupProgram, isCatchup) {
        if (isCatchup) session.catchupProgram else channelPrograms.firstOrNull { it.isRunningAt(nowSec) }
    }
    val nextProg = remember(channelPrograms, nowSec, currentLiveProg) {
        val refStop = currentLiveProg?.stopEpochSeconds ?: nowSec
        channelPrograms.firstOrNull { it.startEpochSeconds >= refStop }
    }

    var osdVisible by remember { mutableStateOf(true) }
    var isPauseShowcaseActive by remember(channel.id, isCatchup) { mutableStateOf(false) }
    var wasGlobalScreensaverActive by remember { mutableStateOf(false) }
    var lastPointerPos by remember(channel.id, isCatchup) { mutableStateOf<Offset?>(null) }
    var osdRevealedByPointerMoveAtMs by remember { mutableLongStateOf(0L) }
    var scrubbingFraction by remember(channel.id, isCatchup) { mutableStateOf<Float?>(null) }
    var activeModal by remember { mutableStateOf(DesktopLivePlayerModal.NONE) }
    var lastInteractionTick by remember { mutableLongStateOf(0L) }
    var resizeMode by remember {
        mutableIntStateOf(mpvBackend?.videoResizeMode ?: LIVE_RESIZE_FIT)
    }

    val rootFocusRequester = remember { FocusRequester() }
    val seekBarRequester = remember { FocusRequester() }
    val seekStepMs = settings.seekStepSeconds.coerceIn(5, 60) * 1_000L

    LaunchedEffect(channel.id, session.mode, session.catchupProgram?.startEpochSeconds) {
        osdVisible = true
        lastInteractionTick++
        controller.refreshLiveClockNow()
        controller.fetchXtreamShortEpgIfMissing(channel)
    }

    BackHandler {
        when {
            activeModal != DesktopLivePlayerModal.NONE -> activeModal = DesktopLivePlayerModal.NONE
            isPauseShowcaseActive -> {
                isPauseShowcaseActive = false
                osdVisible = true
                lastInteractionTick++
            }
            osdVisible && playerState.errorMessage == null -> osdVisible = false
            else -> controller.stopPlaybackAndSaveProgress()
        }
    }

    LaunchedEffect(osdVisible, activeModal, scrubbingFraction != null, playerState.isPlaying, playerState.errorMessage, lastInteractionTick) {
        if (osdVisible && activeModal == DesktopLivePlayerModal.NONE && scrubbingFraction == null && playerState.isPlaying && playerState.errorMessage == null) {
            delay(5_000L)
            osdVisible = false
        }
    }

    val pauseScreensaverSec = settings.playerPauseScreensaverSeconds
    val canEnterPauseShowcase = pauseScreensaverSec > 0 &&
        !playerState.isPlaying &&
        !playerState.isBuffering &&
        !playerState.isReconnecting &&
        playerState.errorMessage == null &&
        activeModal == DesktopLivePlayerModal.NONE &&
        scrubbingFraction == null &&
        !isGlobalScreensaverActive

    LaunchedEffect(canEnterPauseShowcase, pauseScreensaverSec, lastInteractionTick) {
        if (!canEnterPauseShowcase) {
            isPauseShowcaseActive = false
        } else {
            delay(pauseScreensaverSec.coerceIn(5, 300) * 1_000L)
            isPauseShowcaseActive = true
            osdVisible = false
        }
    }

    val longPauseEscalationSec = ScreensaverEngine.computeLongPauseEscalationSeconds(
        menuScreensaverMinutes = settings.menuScreensaverMinutes,
        pauseShowcaseSeconds = settings.playerPauseScreensaverSeconds
    )
    LaunchedEffect(isPauseShowcaseActive, longPauseEscalationSec, isGlobalScreensaverActive) {
        if (isPauseShowcaseActive && longPauseEscalationSec != null && !isGlobalScreensaverActive) {
            delay(longPauseEscalationSec * 1_000L)
            onEscalatePauseToScreensaver()
        }
    }

    LaunchedEffect(isGlobalScreensaverActive) {
        if (wasGlobalScreensaverActive && !isGlobalScreensaverActive) {
            isPauseShowcaseActive = false
            osdVisible = true
            lastInteractionTick++
        }
        wasGlobalScreensaverActive = isGlobalScreensaverActive
    }

    val bottomControls = remember(
        playerState.isPlaying,
        canSeek,
        isCatchup,
        playerState.isBehindLiveEdge,
        isFavorite,
        seekStepMs,
        channel.id,
        s
    ) {
        val seekSec = (seekStepMs / 1_000L).toInt()
        buildList {
            if (canSeek) {
                add(
                    DesktopLiveControlItem(
                        id = "rewind",
                        label = "-$seekSec s",
                        icon = KelpIconType.SKIP_BACK,
                        onClick = { controller.playerBackend.seekTo((playerState.positionMs - seekStepMs).coerceAtLeast(0L)) }
                    )
                )
            } else {
                add(
                    DesktopLiveControlItem(
                        id = "prev_ch",
                        label = s.liveTvPrevChannel,
                        icon = KelpIconType.ARROW_UP,
                        onClick = { controller.zapLiveChannel(-1) }
                    )
                )
            }

            add(
                DesktopLiveControlItem(
                    id = "play_pause",
                    label = when {
                        playerState.isPlaying -> s.playerPause
                        !isCatchup && !canSeek -> s.liveTvResumeLive
                        else -> s.playerPlay
                    },
                    icon = if (playerState.isPlaying) KelpIconType.PAUSE else KelpIconType.PLAY,
                    onClick = {
                        if (!playerState.isPlaying && !isCatchup && !canSeek) {
                            controller.switchLiveSessionToLiveEdge()
                        } else {
                            controller.playerBackend.togglePlayPause()
                        }
                    }
                )
            )

            if (canSeek) {
                add(
                    DesktopLiveControlItem(
                        id = "forward",
                        label = "+$seekSec s",
                        icon = KelpIconType.SKIP_FORWARD,
                        onClick = { controller.playerBackend.seekTo(playerState.positionMs + seekStepMs) }
                    )
                )
            } else {
                add(
                    DesktopLiveControlItem(
                        id = "next_ch",
                        label = s.liveTvNextChannel,
                        icon = KelpIconType.ARROW_DOWN,
                        onClick = { controller.zapLiveChannel(+1) }
                    )
                )
            }

            if (isCatchup || playerState.isBehindLiveEdge) {
                add(
                    DesktopLiveControlItem(
                        id = "go_live",
                        label = s.liveTvGoLive,
                        icon = KelpIconType.RADIO_LIVE,
                        emphasized = true,
                        onClick = { controller.switchLiveSessionToLiveEdge() }
                    )
                )
            }

            if (isCatchup) {
                add(
                    DesktopLiveControlItem(
                        id = "next_archive",
                        label = s.liveTvNextInArchive,
                        icon = KelpIconType.SKIP_NEXT,
                        onClick = { controller.playNextArchiveProgram() }
                    )
                )
            }

            add(
                DesktopLiveControlItem(
                    id = "channels",
                    label = s.liveTvChannelsAndEpg,
                    icon = KelpIconType.EPG_GRID,
                    onClick = { activeModal = DesktopLivePlayerModal.CHANNELS }
                )
            )

            add(
                DesktopLiveControlItem(
                    id = "favorite",
                    label = if (isFavorite) s.liveTvFavoritesGroup else s.liveTvAddToFavorites,
                    icon = KelpIconType.STAR,
                    emphasized = isFavorite,
                    onClick = { controller.toggleLiveChannelFavorite(channel) }
                )
            )

            add(
                DesktopLiveControlItem(
                    id = "options",
                    label = s.playerOptions,
                    icon = KelpIconType.SLIDERS,
                    onClick = { activeModal = DesktopLivePlayerModal.OPTIONS }
                )
            )

            add(
                DesktopLiveControlItem(
                    id = "stop",
                    label = s.commonBack,
                    icon = KelpIconType.STOP,
                    onClick = { controller.stopPlaybackAndSaveProgress() }
                )
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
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
                    } else if (!osdVisible && playerState.errorMessage == null && activeModal == DesktopLivePlayerModal.NONE) {
                        osdVisible = true
                        osdRevealedByPointerMoveAtMs = System.currentTimeMillis()
                    }
                }
            }
            .onPreviewKeyEvent { event ->
                if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                lastInteractionTick++
                val keyCode = event.nativeKeyEvent.keyCode

                if (activeModal != DesktopLivePlayerModal.NONE) {
                    if (keyCode == KeyEvent.KEYCODE_ESCAPE || keyCode == KeyEvent.KEYCODE_BACK) {
                        activeModal = DesktopLivePlayerModal.NONE
                        return@onPreviewKeyEvent true
                    }
                    return@onPreviewKeyEvent false
                }

                if (isPauseShowcaseActive) {
                    isPauseShowcaseActive = false
                    if (keyCode == KeyEvent.KEYCODE_SPACE || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                        if (!playerState.isPlaying && !isCatchup && !canSeek) {
                            controller.switchLiveSessionToLiveEdge()
                        } else {
                            controller.playerBackend.togglePlayPause()
                        }
                    }
                    osdVisible = true
                    return@onPreviewKeyEvent true
                }

                when (keyCode) {
                    KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_CHANNEL_UP -> {
                        controller.zapLiveChannel(+1)
                        true
                    }
                    KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                        controller.zapLiveChannel(-1)
                        true
                    }
                    KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_TV -> {
                        activeModal = DesktopLivePlayerModal.CHANNELS
                        true
                    }
                    KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        if (!playerState.isPlaying && !isCatchup && !canSeek) {
                            controller.switchLiveSessionToLiveEdge()
                        } else {
                            controller.playerBackend.togglePlayPause()
                        }
                        osdVisible = true
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (!osdVisible) {
                            controller.zapLiveChannel(+1)
                            true
                        } else false
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (!osdVisible) {
                            controller.zapLiveChannel(-1)
                            true
                        } else false
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (!osdVisible && canSeek) {
                            controller.playerBackend.seekTo((playerState.positionMs - seekStepMs).coerceAtLeast(0L))
                            osdVisible = true
                            true
                        } else false
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (!osdVisible && canSeek) {
                            controller.playerBackend.seekTo(playerState.positionMs + seekStepMs)
                            osdVisible = true
                            true
                        } else false
                    }
                    else -> false
                }
            }
    ) {
        // 1. libmpv Video Surface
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
                        if (activeModal != DesktopLivePlayerModal.NONE) {
                            activeModal = DesktopLivePlayerModal.NONE
                        } else if (!osdVisible) {
                            osdVisible = true
                        } else if (shouldTogglePlayPauseOnVideoTap(osdVisible, nowMs, osdRevealedByPointerMoveAtMs)) {
                            if (!playerState.isPlaying && !isCatchup && !canSeek) {
                                controller.switchLiveSessionToLiveEdge()
                            } else {
                                controller.playerBackend.togglePlayPause()
                            }
                        }
                    }
                )
        )

        // 2. External / DVB Subtitles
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
                        vertical = if (osdVisible) 216.dp else settings.subtitleBottomOffsetDp.dp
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
                    fontWeight = if (settings.subtitleFontWeight.equals("bold", ignoreCase = true)) FontWeight.Bold else FontWeight.Normal,
                    textAlign = TextAlign.Center
                )
            }
        }

        // 3. Reconnecting / Buffering / Live Error Status
        if (playerState.errorMessage != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.86f))
                    .padding(48.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.widthIn(max = 640.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    KelpIcon(icon = KelpIconType.WARNING, color = Color.White, size = 32.dp)
                    Text(
                        text = "${s.liveTvErrorPlaybackTitle}  •  ${channel.name}",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = playerState.errorMessage ?: s.playerPlaybackError,
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DesktopLiveOsdPill(
                            label = s.commonRetry,
                            icon = KelpIconType.REFRESH,
                            emphasized = true,
                            onClick = { controller.retryCurrentLiveChannel() }
                        )
                        DesktopLiveOsdPill(
                            label = s.liveTvNextChannel,
                            icon = KelpIconType.SKIP_NEXT,
                            onClick = { controller.zapLiveChannel(+1) }
                        )
                        DesktopLiveOsdPill(
                            label = s.liveTvChannelsAndEpg,
                            icon = KelpIconType.EPG_GRID,
                            onClick = { activeModal = DesktopLivePlayerModal.CHANNELS }
                        )
                        DesktopLiveOsdPill(
                            label = s.liveTvErrorBackToGuide,
                            icon = KelpIconType.ARROW_LEFT,
                            onClick = { controller.stopPlaybackAndSaveProgress() }
                        )
                    }
                }
            }
        } else if (playerState.isReconnecting || playerState.isBuffering) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KelpIcon(icon = KelpIconType.RADIO_LIVE, color = Color.White, size = 15.dp)
                Text(
                    text = if (playerState.isReconnecting) s.liveTvReconnecting else s.playerLoadingStream,
                    color = Color.White.copy(alpha = 0.90f),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // 4. Bottom-Gradient Desktop Live TV OSD
        if (osdVisible && !isPauseShowcaseActive && playerState.errorMessage == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .focusProperties { canFocus = activeModal == DesktopLivePlayerModal.NONE }
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.42f to Color.Transparent,
                            0.66f to Color.Black.copy(alpha = 0.50f),
                            0.86f to Color.Black.copy(alpha = 0.85f),
                            1.0f to Color.Black.copy(alpha = 0.94f)
                        )
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 56.dp, vertical = 26.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // ROW 1: Channel Logo + Status Badge + Name + Real Codec/Res | Subtitles & Audio
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).padding(end = 28.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF161616))
                                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!channel.logo.isNullOrBlank()) {
                                    KelpAsyncImage(
                                        url = channel.logo,
                                        contentDescription = channel.name,
                                        httpClient = controller.httpClient,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize().padding(6.dp),
                                        fallbackContent = {
                                            Text(channel.name.take(3).uppercase(), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                        }
                                    )
                                } else {
                                    Text(channel.name.take(3).uppercase(), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val badgeLabel = when {
                                        isCatchup -> s.liveTvArchiveBadge
                                        playerState.isBehindLiveEdge -> s.liveTvBehindLiveOffset(formatDesktopLiveMs(playerState.liveOffsetMs))
                                        else -> s.liveTvLiveBadge
                                    }
                                    val isSolidWhite = !playerState.isBehindLiveEdge
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(if (isSolidWhite) Color.White else Color.White.copy(alpha = 0.14f))
                                            .then(
                                                if (!isSolidWhite) Modifier.border(1.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                                                else Modifier
                                            )
                                            .padding(horizontal = 7.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        KelpIcon(
                                            icon = if (isCatchup) KelpIconType.ARCHIVE else KelpIconType.RADIO_LIVE,
                                            color = if (isSolidWhite) Color.Black else Color.White,
                                            size = 10.dp
                                        )
                                        Text(
                                            text = badgeLabel,
                                            color = if (isSolidWhite) Color.Black else Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                    }

                                    val metaSubline = listOfNotNull(
                                        channel.channelNumber?.let { "#$it" },
                                        channel.group?.takeIf { it.isNotBlank() },
                                        playerState.technicalSummaryLine.takeIf { it.isNotBlank() }
                                    ).joinToString("  •  ")
                                    if (metaSubline.isNotBlank()) {
                                        Text(
                                            text = metaSubline,
                                            color = Color.White.copy(alpha = 0.72f),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Text(
                                    text = channel.name,
                                    color = Color.White,
                                    fontSize = 28.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DesktopLiveOsdCircleButton(
                                icon = KelpIconType.SUBTITLES,
                                onClick = { activeModal = DesktopLivePlayerModal.SUBTITLES }
                            )
                            DesktopLiveOsdCircleButton(
                                icon = KelpIconType.AUDIO_WAVE,
                                onClick = { activeModal = DesktopLivePlayerModal.AUDIO }
                            )
                        }
                    }

                    // ROW 2: Pure informational EPG bar (non-seekable live) OR Interactive seekbar (DVR / Archive)
                    if (!canSeek) {
                        DesktopLiveInfoEpgBar(
                            currentProgram = currentLiveProg,
                            nextProgram = nextProg,
                            nowEpochSeconds = nowSec,
                            isCatchup = isCatchup
                        )
                    } else {
                        val totalDurMs = if (!isCatchup && playerState.liveWindowDurationMs > 0L) {
                            playerState.liveWindowDurationMs
                        } else {
                            playerState.durationMs.coerceAtLeast(1L)
                        }
                        val displayFrac = scrubbingFraction ?: (playerState.positionMs.toFloat() / totalDurMs.toFloat()).coerceIn(0f, 1f)
                        val displayPosMs = (displayFrac * totalDurMs).toLong()
                        val remainingMs = (totalDurMs - displayPosMs).coerceAtLeast(0L)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(seekBarRequester)
                                .focusable(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (currentLiveProg != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${formatEpochClockHm(currentLiveProg.startEpochSeconds)} – ${formatEpochClockHm(currentLiveProg.stopEpochSeconds)}   ${currentLiveProg.title}",
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (nextProg != null) {
                                        Text(
                                            text = s.liveTvNextUpLine(formatEpochClockHm(nextProg.startEpochSeconds), nextProg.title),
                                            color = Color.White.copy(alpha = 0.62f),
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(start = 16.dp)
                                        )
                                    }
                                }
                            }

                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(22.dp)
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .pointerInput(totalDurMs) {
                                        awaitEachGesture {
                                            val down = awaitFirstDown(requireUnconsumed = false)
                                            down.consume()
                                            lastInteractionTick++
                                            val widthPx = size.width.toFloat().coerceAtLeast(1f)
                                            var currentFrac = (down.position.x / widthPx).coerceIn(0f, 1f)
                                            scrubbingFraction = currentFrac
                                            while (true) {
                                                val ev = awaitPointerEvent()
                                                val change = ev.changes.firstOrNull() ?: break
                                                if (!change.pressed) {
                                                    change.consume()
                                                    break
                                                }
                                                change.consume()
                                                lastInteractionTick++
                                                currentFrac = (change.position.x / widthPx).coerceIn(0f, 1f)
                                                scrubbingFraction = currentFrac
                                            }
                                            controller.playerBackend.seekTo((currentFrac * totalDurMs).toLong())
                                            scrubbingFraction = null
                                        }
                                    }
                            ) {
                                val w = size.width
                                val h = size.height
                                val barH = 6.dp.toPx()
                                val barTop = (h - barH) / 2f
                                val corner = CornerRadius(barH / 2f, barH / 2f)

                                drawRoundRect(
                                    color = Color.White.copy(alpha = 0.26f),
                                    topLeft = Offset(0f, barTop),
                                    size = Size(w, barH),
                                    cornerRadius = corner
                                )
                                val fillW = (w * displayFrac).coerceIn(0f, w)
                                if (fillW > 0f) {
                                    drawRoundRect(
                                        color = Color.White,
                                        topLeft = Offset(0f, barTop),
                                        size = Size(fillW, barH),
                                        cornerRadius = corner
                                    )
                                }
                                val phW = 3.dp.toPx()
                                val phH = 14.dp.toPx()
                                val phX = fillW.coerceIn(phW / 2f, (w - phW / 2f).coerceAtLeast(0f))
                                drawRoundRect(
                                    color = Color.White,
                                    topLeft = Offset(phX - phW / 2f, (h - phH) / 2f),
                                    size = Size(phW, phH),
                                    cornerRadius = CornerRadius(phW / 2f, phW / 2f)
                                )
                            }

                            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                val leftLabel = if (!isCatchup) {
                                    if (playerState.isBehindLiveEdge) "-${formatDesktopLiveMs(playerState.liveOffsetMs)}" else s.liveTvLiveBadge
                                } else {
                                    formatDesktopLiveMs(displayPosMs)
                                }
                                val rightLabel = if (!isCatchup) s.liveTvLiveBadge else "-${formatDesktopLiveMs(remainingMs)}"
                                Text(leftLabel, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterStart))
                                Text(rightLabel, color = Color.White.copy(alpha = 0.80f), fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterEnd))
                            }
                        }
                    }

                    // ROW 3: Desktop Transport Controls (always expanded, zero dimming)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        bottomControls.forEach { item ->
                            DesktopLiveOsdPill(
                                label = item.label,
                                icon = item.icon,
                                emphasized = item.emphasized,
                                onClick = item.onClick
                            )
                        }
                    }
                }
            }
        }

        // 4b. Desktop Live TV Pause Showcase (Channel + EPG details on pause inactivity)
        AnimatedVisibility(
            visible = isPauseShowcaseActive && !isGlobalScreensaverActive && playerState.errorMessage == null && activeModal == DesktopLivePlayerModal.NONE,
            enter = fadeIn(animationSpec = tween(durationMillis = 450)),
            exit = fadeOut(animationSpec = tween(durationMillis = 220)),
            modifier = Modifier.fillMaxSize()
        ) {
            DesktopLivePauseShowcaseOverlay(
                controller = controller,
                channel = channel,
                isCatchup = isCatchup,
                canSeek = canSeek,
                currentProgram = currentLiveProg,
                nextProgram = nextProg,
                playerState = playerState,
                showClock = settings.screensaverShowClock,
                onResumePlayback = {
                    lastInteractionTick++
                    isPauseShowcaseActive = false
                    osdVisible = true
                    if (!playerState.isPlaying && !isCatchup && !canSeek) {
                        controller.switchLiveSessionToLiveEdge()
                    } else {
                        controller.playerBackend.togglePlayPause()
                    }
                }
            )
        }

        // 5. In-Player Channels & Mini-EPG Overlay
        if (activeModal == DesktopLivePlayerModal.CHANNELS) {
            DesktopLiveInPlayerChannelDrawer(
                controller = controller,
                activeChannel = channel,
                onSelectChannel = { chosen, prog ->
                    activeModal = DesktopLivePlayerModal.NONE
                    controller.playLiveChannel(chosen, catchupProgram = prog)
                },
                onDismiss = { activeModal = DesktopLivePlayerModal.NONE }
            )
        }

        // 6. Audio / Subtitles / Live Options Modal
        if (activeModal == DesktopLivePlayerModal.AUDIO ||
            activeModal == DesktopLivePlayerModal.SUBTITLES ||
            activeModal == DesktopLivePlayerModal.OPTIONS
        ) {
            val resizeLabel = when (resizeMode) {
                LIVE_RESIZE_ZOOM -> s.playerResizeFillCrop
                LIVE_RESIZE_FILL -> s.playerResizeStretch
                else -> s.playerResizeFit
            }
            val deintLabel = when (settings.deinterlaceMode.lowercase()) {
                "yes", "on" -> s.commonOn
                "no", "off" -> s.commonOff
                else -> s.commonAuto
            }
            val modalTitle = when (activeModal) {
                DesktopLivePlayerModal.AUDIO -> s.playerAudioTrack
                DesktopLivePlayerModal.SUBTITLES -> s.playerSubtitles
                DesktopLivePlayerModal.OPTIONS -> s.playerOptions
                else -> ""
            }
            val entries = remember(
                activeModal,
                playerState.audioTracks,
                playerState.subtitleTracks,
                playerState.selectedAudioIndex,
                playerState.selectedSubtitleIndex,
                playerState.playbackSpeed,
                playerState.subtitleDelayMs,
                playerState.technicalSummaryLine,
                resizeMode,
                settings.deinterlaceMode,
                isFavorite,
                isCatchup,
                canSeek,
                s
            ) {
                when (activeModal) {
                    DesktopLivePlayerModal.AUDIO -> playerState.audioTracks.map { tr ->
                        val sub = listOfNotNull(
                            tr.language.uppercase().takeIf { it.isNotBlank() && it != "UND" },
                            tr.codec.takeIf { it.isNotBlank() },
                            "${tr.channels}ch"
                        ).joinToString("  •  ")
                        DesktopLiveModalEntry(
                            id = "aud_${tr.index}",
                            title = tr.title,
                            subtitle = sub,
                            selected = playerState.selectedAudioIndex == tr.index,
                            onSelect = {
                                controller.playerBackend.selectAudioTrack(tr.index)
                                activeModal = DesktopLivePlayerModal.NONE
                            }
                        )
                    }
                    DesktopLivePlayerModal.SUBTITLES -> buildList {
                        add(
                            DesktopLiveModalEntry(
                                id = "sub_off",
                                title = s.playerSubtitlesOff,
                                subtitle = s.playerSubtitlesOffDesc,
                                selected = playerState.selectedSubtitleIndex < 0,
                                onSelect = {
                                    controller.playerBackend.selectSubtitleTrack(-1)
                                    activeModal = DesktopLivePlayerModal.NONE
                                }
                            )
                        )
                        playerState.subtitleTracks.forEach { sub ->
                            add(
                                DesktopLiveModalEntry(
                                    id = "sub_${sub.index}",
                                    title = sub.title,
                                    subtitle = sub.language.uppercase().takeIf { it != "UND" } ?: sub.format.name,
                                    selected = playerState.selectedSubtitleIndex == sub.index,
                                    onSelect = {
                                        controller.playerBackend.selectSubtitleTrack(sub.index)
                                        activeModal = DesktopLivePlayerModal.NONE
                                    }
                                )
                            )
                        }
                    }
                    DesktopLivePlayerModal.OPTIONS -> buildList {
                        add(
                            DesktopLiveModalEntry(
                                id = "opt_aspect",
                                title = s.playerAspectRatioTitle(resizeLabel),
                                subtitle = s.playerAspectRatioDesc,
                                selected = false,
                                onSelect = {
                                    val next = when (resizeMode) {
                                        LIVE_RESIZE_FIT -> LIVE_RESIZE_ZOOM
                                        LIVE_RESIZE_ZOOM -> LIVE_RESIZE_FILL
                                        else -> LIVE_RESIZE_FIT
                                    }
                                    resizeMode = next
                                    mpvBackend?.setResizeMode(next)
                                }
                            )
                        )
                        add(
                            DesktopLiveModalEntry(
                                id = "opt_deint",
                                title = "${s.liveTvDeinterlaceTitle}: $deintLabel",
                                subtitle = "1080i / 576i DVB",
                                selected = !settings.deinterlaceMode.equals("no", ignoreCase = true),
                                onSelect = {
                                    val next = when (settings.deinterlaceMode.lowercase()) {
                                        "auto" -> "yes"
                                        "yes", "on" -> "no"
                                        else -> "auto"
                                    }
                                    controller.updateSettings { it.copy(deinterlaceMode = next) }
                                }
                            )
                        )
                        add(
                            DesktopLiveModalEntry(
                                id = "opt_fav",
                                title = if (isFavorite) s.liveTvRemoveFromFavorites else s.liveTvAddToFavorites,
                                subtitle = channel.name,
                                selected = isFavorite,
                                onSelect = { controller.toggleLiveChannelFavorite(channel) }
                            )
                        )
                        if (isCatchup && canSeek) {
                            add(
                                DesktopLiveModalEntry(
                                    id = "opt_speed",
                                    title = s.playerSpeedOptionTitle("${playerState.playbackSpeed}×"),
                                    subtitle = s.playerSpeedOptionDesc,
                                    selected = abs(playerState.playbackSpeed - 1.0f) > 0.02f,
                                    onSelect = {
                                        val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
                                        val idx = speeds.indexOfFirst { abs(it - playerState.playbackSpeed) < 0.05f }
                                        controller.playerBackend.setPlaybackSpeed(speeds[(idx + 1) % speeds.size])
                                    }
                                )
                            )
                        }
                        add(
                            DesktopLiveModalEntry(
                                id = "opt_reload",
                                title = s.commonRefresh,
                                subtitle = playerState.technicalSummaryLine.ifBlank { controller.playerBackend.getDiagnosticSummary() },
                                selected = false,
                                onSelect = {
                                    activeModal = DesktopLivePlayerModal.NONE
                                    controller.retryCurrentLiveChannel()
                                }
                            )
                        )
                    }
                    else -> emptyList()
                }
            }

            DesktopLiveSimpleModalOverlay(
                title = modalTitle,
                entries = entries,
                emptyLabel = s.playerNoItemsForStream,
                onDismiss = { activeModal = DesktopLivePlayerModal.NONE }
            )
        }
    }
}

@Composable
private fun DesktopLiveInfoEpgBar(
    currentProgram: EpgProgram?,
    nextProgram: EpgProgram?,
    nowEpochSeconds: Long,
    isCatchup: Boolean
) {
    val s = LocalKelpStrings.current
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (currentProgram != null) {
            val progFrac = if (isCatchup) 1f else currentProgram.progressAt(nowEpochSeconds).toFloat().coerceIn(0f, 1f)
            val remainingMin = ((currentProgram.stopEpochSeconds - nowEpochSeconds).coerceAtLeast(0L) / 60L).toInt()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${formatEpochClockHm(currentProgram.startEpochSeconds)} – ${formatEpochClockHm(currentProgram.stopEpochSeconds)}   ${currentProgram.title}",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (!isCatchup && remainingMin > 0) {
                    Text(
                        text = "-${remainingMin} min",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 14.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.18f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progFrac)
                        .background(Color.White.copy(alpha = 0.90f))
                )
            }
            if (nextProgram != null) {
                Text(
                    text = s.liveTvNextUpLine(formatEpochClockHm(nextProgram.startEpochSeconds), nextProgram.title),
                    color = Color.White.copy(alpha = 0.64f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.14f)))
            Text(s.liveTvNoEpgForChannelShort, color = Color.White.copy(alpha = 0.56f), fontSize = 12.sp)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DesktopLiveInPlayerChannelDrawer(
    controller: KelpAppController,
    activeChannel: LiveChannel,
    onSelectChannel: (LiveChannel, EpgProgram?) -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalKelpStrings.current
    val liveState by controller.liveTvState.collectAsState()
    val nowSec by controller.nowEpochSeconds.collectAsState()
    var filterGroup by remember { mutableStateOf(liveState.selectedGroup) }

    val availableGroups = remember(liveState.channels, liveState.channelPreferences, liveState.hiddenGroups) {
        buildList {
            if (liveState.channelPreferences.values.any { it.isFavorite }) add(LiveTvViewState.FAVORITES_GROUP)
            add(LiveTvViewState.ALL_CHANNELS_GROUP)
            liveState.channels.mapNotNull { it.group?.takeIf { g -> g.isNotBlank() && g !in liveState.hiddenGroups } }.distinct().forEach { add(it) }
        }
    }
    val filteredChannels = remember(liveState, filterGroup) {
        controller.getVisibleLiveChannels(liveState.copy(selectedGroup = filterGroup, searchQuery = ""))
    }
    val listState = rememberLazyListState()

    LaunchedEffect(filterGroup) {
        val idx = filteredChannels.indexOfFirst { it.id == activeChannel.id }
        if (idx >= 0) listState.scrollToItem(idx)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.60f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.CenterEnd
    ) {
        Column(
            modifier = Modifier
                .width(480.dp)
                .fillMaxHeight()
                .background(Color(0xFF0E0E0E))
                .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                .padding(horizontal = 22.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(s.liveTvChannelsAndEpg, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                DesktopLiveOsdPill(label = s.commonClose, icon = KelpIconType.CLOSE, onClick = onDismiss)
            }

            DesktopLazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                itemsIndexed(availableGroups, key = { _, g -> "desk_inpl_grp_$g" }) { _, grp ->
                    val label = when (grp) {
                        LiveTvViewState.FAVORITES_GROUP -> s.liveTvFavoritesGroup
                        LiveTvViewState.ALL_CHANNELS_GROUP -> s.liveTvAllChannels
                        else -> grp
                    }
                    DesktopLiveOsdPill(
                        label = label,
                        icon = if (grp == LiveTvViewState.FAVORITES_GROUP) KelpIconType.STAR else null,
                        emphasized = grp == filterGroup,
                        onClick = { filterGroup = grp }
                    )
                }
            }

            DesktopLazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                itemsIndexed(filteredChannels, key = { idx, ch -> "desk_inpl_ch_${ch.id}_$idx" }) { _, ch ->
                    var active by remember { mutableStateOf(false) }
                    val isCurrent = ch.id == activeChannel.id
                    val chFav = liveState.channelPreferences[ch.preferenceKey]?.isFavorite == true
                    val nowProg = remember(liveState.epgByChannel, ch, nowSec) {
                        controller.resolveProgramsForChannel(ch, liveState).firstOrNull { it.isRunningAt(nowSec) }
                    }

                    ListItem(
                        selected = isCurrent,
                        onClick = { onSelectChannel(ch, null) },
                        modifier = Modifier.fillMaxWidth().tvActiveState { active = it },
                        colors = ListItemDefaults.colors(
                            containerColor = Color.White.copy(alpha = 0.05f),
                            focusedContainerColor = Color.White,
                            selectedContainerColor = Color.White.copy(alpha = 0.16f),
                            focusedSelectedContainerColor = Color.White,
                            contentColor = Color.White,
                            focusedContentColor = Color.Black,
                            selectedContentColor = Color.White,
                            focusedSelectedContentColor = Color.Black
                        ),
                        leadingContent = {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (active) Color(0xFFE6E6E6) else Color(0xFF1A1A1A)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!ch.logo.isNullOrBlank()) {
                                    KelpAsyncImage(
                                        url = ch.logo,
                                        contentDescription = ch.name,
                                        httpClient = controller.httpClient,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize().padding(3.dp),
                                        fallbackContent = {
                                            Text(ch.name.take(3).uppercase(), color = if (active) Color.Black else Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    )
                                } else {
                                    Text(ch.name.take(3).uppercase(), color = if (active) Color.Black else Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        },
                        headlineContent = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = ch.channelNumber?.let { "$it. ${ch.name}" } ?: ch.name,
                                    fontSize = 14.sp,
                                    fontWeight = if (active || isCurrent) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (chFav) {
                                    KelpIcon(icon = KelpIconType.STAR, color = if (active) Color.Black else Color.White, size = 12.dp)
                                }
                            }
                        },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = nowProg?.let { "${formatEpochClockHm(it.startEpochSeconds)}  ${it.title}" }
                                        ?: (ch.group ?: s.liveTvLiveBroadcast),
                                    color = if (active) Color(0xFF333333) else Color(0xFF9A9A9A),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (nowProg != null) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(2.dp)
                                            .background(if (active) Color.Black.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.16f))
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxHeight()
                                                .fillMaxWidth(nowProg.progressAt(nowSec).toFloat())
                                                .background(if (active) Color.Black else Color.White)
                                        )
                                    }
                                }
                            }
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DesktopLiveSimpleModalOverlay(
    title: String,
    entries: List<DesktopLiveModalEntry>,
    emptyLabel: String,
    onDismiss: () -> Unit
) {
    val s = LocalKelpStrings.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.90f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = 580.dp)
                .fillMaxWidth()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                .padding(horizontal = 36.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                DesktopLiveOsdPill(label = s.commonClose, icon = KelpIconType.CLOSE, onClick = onDismiss)
            }
            if (entries.isEmpty()) {
                Text(emptyLabel, color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
            } else {
                DesktopLazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    itemsIndexed(entries, key = { _, e -> e.id }) { _, entry ->
                        ListItem(
                            selected = entry.selected,
                            onClick = entry.onSelect,
                            headlineContent = {
                                Text(entry.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            supportingContent = if (entry.subtitle.isNotBlank()) {
                                { Text(entry.subtitle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            } else null,
                            trailingContent = if (entry.selected) {
                                { Text(s.commonActive, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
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
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DesktopLiveOsdCircleButton(
    icon: KelpIconType,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var active by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0xFF181818).copy(alpha = 0.80f),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.20f))),
            focusedBorder = Border.None
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        modifier = modifier.size(44.dp).tvActiveState { active = it }
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            KelpIcon(icon = icon, color = if (active) Color.Black else Color.White, size = 18.dp)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DesktopLiveOsdPill(
    label: String,
    icon: KelpIconType?,
    emphasized: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var active by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (emphasized) Color.White.copy(alpha = 0.18f) else Color(0xFF161616).copy(alpha = 0.90f),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, if (emphasized) Color.White.copy(alpha = 0.50f) else Color.White.copy(alpha = 0.18f))),
            focusedBorder = Border.None
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        modifier = modifier.tvActiveState { active = it }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                KelpIcon(icon = icon, color = if (active) Color.Black else Color.White, size = 14.dp)
            }
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (active || emphasized) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

private fun formatDesktopLiveMs(ms: Long): String {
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
