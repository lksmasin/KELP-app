package page.kelp.tv

import android.view.KeyEvent
import androidx.annotation.OptIn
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
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.model.EpgProgram
import page.kelp.core.model.LiveChannel
import page.kelp.core.platform.formatEpochClockHm
import page.kelp.core.player.ExoPlayerSurfaceBackend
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

private enum class TvLivePlayerModal {
    NONE,
    CHANNELS,
    AUDIO,
    SUBTITLES,
    OPTIONS
}

private data class TvLiveControlButton(
    val id: String,
    val label: String,
    val icon: KelpIconType,
    val emphasized: Boolean = false,
    val onClick: () -> Unit
)

private data class TvLiveModalEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val selected: Boolean,
    val onSelect: () -> Unit
)

/**
 * Dedicated 10-foot Android TV Live TV & Archive Player:
 * - Strictly distinguishes 3 modes:
 *   1. Non-seekable Live (`LIVE` + `!canSeek`): NO seekbar, NO +/-10s, NO speed; shows pure informational
 *      EPG broadcast progress bar (`20:00 — progress — 21:45`) + Next Up + channel zapping controls.
 *   2. Timeshift / DVR Live (`LIVE` + `canSeek`): interactive DVR window seekbar (`-XX:XX -> ŽIVĚ`) + `Přejít na živě`.
 *   3. Archive / Catchup (`CATCHUP`): seekable program playback + `Přejít na živě` + `Další v archivu`.
 * - Full TV zapping: `CH+/CH-`, `DPAD_UP/DOWN` (when OSD hidden), numeric `0-9` dialer, and an isolated
 *   in-player `Channels & EPG` side overlay over the live video.
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalTvMaterial3Api::class)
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

    val exoBackend = controller.playerBackend as? ExoPlayerSurfaceBackend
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
    var activeModal by remember { mutableStateOf(TvLivePlayerModal.NONE) }
    var lastInteractionTick by remember { mutableLongStateOf(0L) }
    var numericDialBuffer by remember { mutableStateOf("") }
    var resizeMode by remember {
        mutableIntStateOf(exoBackend?.videoResizeMode ?: AspectRatioFrameLayout.RESIZE_MODE_FIT)
    }

    val rootFocusRequester = remember { FocusRequester() }
    val subtitlesBtnRequester = remember { FocusRequester() }
    val audioBtnRequester = remember { FocusRequester() }
    val seekBarRequester = remember { FocusRequester() }
    val errorRetryRequester = remember { FocusRequester() }

    val seekStepMs = settings.seekStepSeconds.coerceIn(5, 60) * 1_000L
    var isSeekBarFocused by remember { mutableStateOf(false) }
    var focusedBottomIndex by remember { mutableIntStateOf(-1) }
    var lastFocusedBottomIndex by remember { mutableIntStateOf(1) }

    // Flash OSD briefly whenever channel switches
    LaunchedEffect(channel.id, session.mode, session.catchupProgram?.startEpochSeconds) {
        osdVisible = true
        lastInteractionTick++
        controller.refreshLiveClockNow()
        controller.fetchXtreamShortEpgIfMissing(channel)
    }

    // Numeric channel dialer auto-commit after 1.1s
    LaunchedEffect(numericDialBuffer) {
        if (numericDialBuffer.isNotEmpty()) {
            delay(1_150L)
            val num = numericDialBuffer.toIntOrNull()
            numericDialBuffer = ""
            if (num != null && num > 0) {
                controller.zapToChannelNumber(num)
            }
        }
    }

    // Auto-hide OSD after 5s of inactivity while playing
    LaunchedEffect(osdVisible, activeModal, playerState.isPlaying, playerState.errorMessage, lastInteractionTick) {
        if (osdVisible && activeModal == TvLivePlayerModal.NONE && playerState.isPlaying && playerState.errorMessage == null) {
            delay(5_000L)
            osdVisible = false
            focusedBottomIndex = -1
        }
    }

    // Live TV Pause Showcase when paused (DVR / Timeshift / Archive) and inactive
    val pauseScreensaverSec = settings.playerPauseScreensaverSeconds
    val canEnterPauseShowcase = pauseScreensaverSec > 0 &&
        !playerState.isPlaying &&
        !playerState.isBuffering &&
        !playerState.isReconnecting &&
        playerState.errorMessage == null &&
        activeModal == TvLivePlayerModal.NONE &&
        numericDialBuffer.isEmpty() &&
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
                    TvLiveControlButton(
                        id = "rewind",
                        label = "-$seekSec s",
                        icon = KelpIconType.SKIP_BACK,
                        onClick = { controller.playerBackend.seekTo((playerState.positionMs - seekStepMs).coerceAtLeast(0L)) }
                    )
                )
            } else {
                add(
                    TvLiveControlButton(
                        id = "prev_ch",
                        label = s.liveTvPrevChannel,
                        icon = KelpIconType.ARROW_UP,
                        onClick = { controller.zapLiveChannel(-1) }
                    )
                )
            }

            add(
                TvLiveControlButton(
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
                    TvLiveControlButton(
                        id = "forward",
                        label = "+$seekSec s",
                        icon = KelpIconType.SKIP_FORWARD,
                        onClick = { controller.playerBackend.seekTo(playerState.positionMs + seekStepMs) }
                    )
                )
            } else {
                add(
                    TvLiveControlButton(
                        id = "next_ch",
                        label = s.liveTvNextChannel,
                        icon = KelpIconType.ARROW_DOWN,
                        onClick = { controller.zapLiveChannel(+1) }
                    )
                )
            }

            if (isCatchup || playerState.isBehindLiveEdge) {
                add(
                    TvLiveControlButton(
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
                    TvLiveControlButton(
                        id = "next_archive",
                        label = s.liveTvNextInArchive,
                        icon = KelpIconType.SKIP_NEXT,
                        onClick = { controller.playNextArchiveProgram() }
                    )
                )
            }

            add(
                TvLiveControlButton(
                    id = "channels",
                    label = s.liveTvChannelsAndEpg,
                    icon = KelpIconType.EPG_GRID,
                    onClick = { activeModal = TvLivePlayerModal.CHANNELS }
                )
            )

            add(
                TvLiveControlButton(
                    id = "favorite",
                    label = if (isFavorite) s.liveTvFavoritesGroup else s.liveTvAddToFavorites,
                    icon = KelpIconType.STAR,
                    emphasized = isFavorite,
                    onClick = { controller.toggleLiveChannelFavorite(channel) }
                )
            )

            add(
                TvLiveControlButton(
                    id = "options",
                    label = s.playerOptions,
                    icon = KelpIconType.SLIDERS,
                    onClick = { activeModal = TvLivePlayerModal.OPTIONS }
                )
            )

            add(
                TvLiveControlButton(
                    id = "stop",
                    label = s.commonBack,
                    icon = KelpIconType.STOP,
                    onClick = { controller.stopPlaybackAndSaveProgress() }
                )
            )
        }
    }

    val bottomControlRequesters = remember(bottomControls.size) {
        List(bottomControls.size) { FocusRequester() }
    }

    // Focus management when switching between hidden OSD, visible OSD, pause showcase, error, and modals
    LaunchedEffect(osdVisible, isPauseShowcaseActive, activeModal, playerState.errorMessage != null, canSeek, bottomControls.size) {
        delay(40)
        when {
            playerState.errorMessage != null -> {
                runCatching { errorRetryRequester.requestFocus() }
            }
            activeModal != TvLivePlayerModal.NONE -> {
                // Modal / Dialog manages its own focus
            }
            isPauseShowcaseActive -> {
                focusedBottomIndex = -1
                runCatching { rootFocusRequester.requestFocus() }
            }
            osdVisible -> {
                if (canSeek) {
                    focusedBottomIndex = -1
                    runCatching { seekBarRequester.requestFocus() }
                } else {
                    val targetIdx = lastFocusedBottomIndex.coerceIn(0, bottomControlRequesters.lastIndex)
                    focusedBottomIndex = targetIdx
                    runCatching { bottomControlRequesters[targetIdx].requestFocus() }
                }
            }
            else -> {
                focusedBottomIndex = -1
                runCatching { rootFocusRequester.requestFocus() }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                lastInteractionTick++
                val keyCode = event.nativeKeyEvent.keyCode

                if (activeModal != TvLivePlayerModal.NONE) {
                    if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
                        activeModal = TvLivePlayerModal.NONE
                        return@onPreviewKeyEvent true
                    }
                    return@onPreviewKeyEvent false
                }

                if (isPauseShowcaseActive) {
                    isPauseShowcaseActive = false
                    if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || keyCode == KeyEvent.KEYCODE_SPACE) {
                        if (!playerState.isPlaying && !isCatchup && !canSeek) {
                            controller.switchLiveSessionToLiveEdge()
                        } else {
                            controller.playerBackend.togglePlayPause()
                        }
                    }
                    osdVisible = true
                    return@onPreviewKeyEvent true
                }

                // Numeric keypad channel zapping (0..9)
                val digit = when (keyCode) {
                    KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> '0'
                    KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_NUMPAD_1 -> '1'
                    KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_NUMPAD_2 -> '2'
                    KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_NUMPAD_3 -> '3'
                    KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_NUMPAD_4 -> '4'
                    KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_NUMPAD_5 -> '5'
                    KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_NUMPAD_6 -> '6'
                    KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_NUMPAD_7 -> '7'
                    KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_NUMPAD_8 -> '8'
                    KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_NUMPAD_9 -> '9'
                    else -> null
                }
                if (digit != null && playerState.errorMessage == null) {
                    if (numericDialBuffer.length < 4) {
                        numericDialBuffer += digit
                    }
                    return@onPreviewKeyEvent true
                }

                when (keyCode) {
                    KeyEvent.KEYCODE_BACK,
                    KeyEvent.KEYCODE_ESCAPE -> {
                        if (numericDialBuffer.isNotEmpty()) {
                            numericDialBuffer = ""
                            true
                        } else if (osdVisible && playerState.errorMessage == null) {
                            osdVisible = false
                            true
                        } else {
                            controller.stopPlaybackAndSaveProgress()
                            true
                        }
                    }
                    KeyEvent.KEYCODE_CHANNEL_UP -> {
                        controller.zapLiveChannel(+1)
                        true
                    }
                    KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                        controller.zapLiveChannel(-1)
                        true
                    }
                    KeyEvent.KEYCODE_GUIDE,
                    KeyEvent.KEYCODE_TV -> {
                        if (playerState.errorMessage == null) {
                            activeModal = TvLivePlayerModal.CHANNELS
                            true
                        } else false
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                    KeyEvent.KEYCODE_SPACE -> {
                        if (!playerState.isPlaying && !isCatchup && !canSeek) {
                            controller.switchLiveSessionToLiveEdge()
                        } else {
                            controller.playerBackend.togglePlayPause()
                        }
                        osdVisible = true
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER -> {
                        if (numericDialBuffer.isNotEmpty()) {
                            val num = numericDialBuffer.toIntOrNull()
                            numericDialBuffer = ""
                            if (num != null && num > 0) controller.zapToChannelNumber(num)
                            true
                        } else if (!osdVisible && playerState.errorMessage == null) {
                            osdVisible = true
                            true
                        } else false
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (!osdVisible && playerState.errorMessage == null) {
                            controller.zapLiveChannel(+1)
                            true
                        } else false
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (!osdVisible && playerState.errorMessage == null) {
                            controller.zapLiveChannel(-1)
                            true
                        } else false
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (!osdVisible && playerState.errorMessage == null) {
                            if (canSeek) {
                                controller.playerBackend.seekTo((playerState.positionMs - seekStepMs).coerceAtLeast(0L))
                                osdVisible = true
                            } else {
                                activeModal = TvLivePlayerModal.CHANNELS
                            }
                            true
                        } else false
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (!osdVisible && playerState.errorMessage == null) {
                            if (canSeek) {
                                controller.playerBackend.seekTo(playerState.positionMs + seekStepMs)
                            }
                            osdVisible = true
                            true
                        } else false
                    }
                    else -> false
                }
            }
    ) {
        // 1. Hardware Video Surface
        PlatformVideoSurface(
            backend = controller.playerBackend,
            modifier = Modifier.fillMaxSize()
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

        // 3. Top-right numeric channel dialer HUD
        if (numericDialBuffer.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 36.dp, end = 56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xE6121212))
                    .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                Text(
                    text = numericDialBuffer,
                    color = Color.White,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 2.sp
                )
            }
        }

        // 4. Center Reconnecting / Buffering / Live Error Status
        if (playerState.errorMessage != null) {
            val errorNextRequester = remember { FocusRequester() }
            val errorChannelsRequester = remember { FocusRequester() }
            val errorBackRequester = remember { FocusRequester() }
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
                    Spacer(Modifier.height(4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TvLiveOsdPillButton(
                            label = s.commonRetry,
                            icon = KelpIconType.REFRESH,
                            emphasized = true,
                            onClick = { controller.retryCurrentLiveChannel() },
                            modifier = Modifier
                                .focusRequester(errorRetryRequester)
                                .onPreviewKeyEvent { ev ->
                                    if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT -> true
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            runCatching { errorNextRequester.requestFocus() }; true
                                        }
                                        else -> false
                                    }
                                }
                        )
                        TvLiveOsdPillButton(
                            label = s.liveTvNextChannel,
                            icon = KelpIconType.SKIP_NEXT,
                            onClick = { controller.zapLiveChannel(+1) },
                            modifier = Modifier
                                .focusRequester(errorNextRequester)
                                .onPreviewKeyEvent { ev ->
                                    if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> true
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            runCatching { errorRetryRequester.requestFocus() }; true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            runCatching { errorChannelsRequester.requestFocus() }; true
                                        }
                                        else -> false
                                    }
                                }
                        )
                        TvLiveOsdPillButton(
                            label = s.liveTvChannelsAndEpg,
                            icon = KelpIconType.EPG_GRID,
                            onClick = { activeModal = TvLivePlayerModal.CHANNELS },
                            modifier = Modifier
                                .focusRequester(errorChannelsRequester)
                                .onPreviewKeyEvent { ev ->
                                    if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> true
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            runCatching { errorNextRequester.requestFocus() }; true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            runCatching { errorBackRequester.requestFocus() }; true
                                        }
                                        else -> false
                                    }
                                }
                        )
                        TvLiveOsdPillButton(
                            label = s.liveTvErrorBackToGuide,
                            icon = KelpIconType.ARROW_LEFT,
                            onClick = { controller.stopPlaybackAndSaveProgress() },
                            modifier = Modifier
                                .focusRequester(errorBackRequester)
                                .onPreviewKeyEvent { ev ->
                                    if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            runCatching { errorChannelsRequester.requestFocus() }; true
                                        }
                                        else -> false
                                    }
                                }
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

        // 5. Bottom-Gradient Live TV OSD
        if (osdVisible && !isPauseShowcaseActive && playerState.errorMessage == null) {
            val isBottomFocused = focusedBottomIndex >= 0 || !canSeek
            val drawerSlideOffset by animateDpAsState(
                targetValue = if (isBottomFocused) 0.dp else 18.dp,
                animationSpec = tween(durationMillis = 200),
                label = "liveDrawerSlide"
            )
            val drawerRowAlpha by animateFloatAsState(
                targetValue = if (isBottomFocused) 1.0f else 0.55f,
                animationSpec = tween(durationMillis = 200),
                label = "liveDrawerAlpha"
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .focusProperties { canFocus = activeModal == TvLivePlayerModal.NONE }
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.40f to Color.Transparent,
                            0.66f to Color.Black.copy(alpha = 0.52f),
                            0.85f to Color.Black.copy(alpha = 0.84f),
                            1.0f to Color.Black.copy(alpha = 0.94f)
                        )
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .offset(y = drawerSlideOffset)
                        .padding(horizontal = 56.dp)
                        .padding(bottom = 26.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // ROW 1: Channel Identity + Status Badge + Real Stream Info | Subtitles & Audio Buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 28.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            // Channel Logo Box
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
                                            Text(
                                                text = channel.name.take(3).uppercase(),
                                                color = Color.White,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    )
                                } else {
                                    Text(
                                        text = channel.name.take(3).uppercase(),
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                // Monochrome LIVE / TIMESHIFT / ARCHIV badge + real detected codec/res info
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val badgeLabel = when {
                                        isCatchup -> s.liveTvArchiveBadge
                                        playerState.isBehindLiveEdge -> s.liveTvBehindLiveOffset(formatLiveDurationMs(playerState.liveOffsetMs))
                                        else -> s.liveTvLiveBadge
                                    }
                                    val isSolidWhiteBadge = !playerState.isBehindLiveEdge
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(if (isSolidWhiteBadge) Color.White else Color.White.copy(alpha = 0.14f))
                                            .then(
                                                if (!isSolidWhiteBadge) Modifier.border(1.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                                                else Modifier
                                            )
                                            .padding(horizontal = 7.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        KelpIcon(
                                            icon = if (isCatchup) KelpIconType.ARCHIVE else KelpIconType.RADIO_LIVE,
                                            color = if (isSolidWhiteBadge) Color.Black else Color.White,
                                            size = 10.dp
                                        )
                                        Text(
                                            text = badgeLabel,
                                            color = if (isSolidWhiteBadge) Color.Black else Color.White,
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
                            TvLiveOsdCircleButton(
                                icon = KelpIconType.SUBTITLES,
                                onClick = { activeModal = TvLivePlayerModal.SUBTITLES },
                                modifier = Modifier
                                    .focusRequester(subtitlesBtnRequester)
                                    .onFocusChanged { if (it.isFocused) focusedBottomIndex = -1 }
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                        when (ev.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT -> true
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                runCatching { audioBtnRequester.requestFocus() }; true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                if (canSeek) {
                                                    runCatching { seekBarRequester.requestFocus() }
                                                } else {
                                                    val idx = lastFocusedBottomIndex.coerceIn(0, bottomControlRequesters.lastIndex)
                                                    focusedBottomIndex = idx
                                                    runCatching { bottomControlRequesters[idx].requestFocus() }
                                                }
                                                true
                                            }
                                            else -> false
                                        }
                                    }
                            )
                            TvLiveOsdCircleButton(
                                icon = KelpIconType.AUDIO_WAVE,
                                onClick = { activeModal = TvLivePlayerModal.AUDIO },
                                modifier = Modifier
                                    .focusRequester(audioBtnRequester)
                                    .onFocusChanged { if (it.isFocused) focusedBottomIndex = -1 }
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                        when (ev.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                runCatching { subtitlesBtnRequester.requestFocus() }; true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                if (canSeek) {
                                                    runCatching { seekBarRequester.requestFocus() }
                                                } else {
                                                    val idx = lastFocusedBottomIndex.coerceIn(0, bottomControlRequesters.lastIndex)
                                                    focusedBottomIndex = idx
                                                    runCatching { bottomControlRequesters[idx].requestFocus() }
                                                }
                                                true
                                            }
                                            else -> false
                                        }
                                    }
                            )
                        }
                    }

                    // ROW 2:
                    // - Non-seekable Live -> Pure informational EPG broadcast bar (NO seekbar!)
                    // - Seekable Timeshift / Archive -> Interactive seekbar
                    if (!canSeek) {
                        TvLiveInformationalEpgBar(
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
                        val progressFrac = (playerState.positionMs.toFloat() / totalDurMs.toFloat()).coerceIn(0f, 1f)
                        val remainingMs = (totalDurMs - playerState.positionMs).coerceAtLeast(0L)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(seekBarRequester)
                                .onFocusChanged { st ->
                                    isSeekBarFocused = st.isFocused
                                    if (st.isFocused) focusedBottomIndex = -1
                                }
                                .focusable()
                                .onPreviewKeyEvent { ev ->
                                    if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            controller.playerBackend.seekTo((playerState.positionMs - seekStepMs).coerceAtLeast(0L))
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            controller.playerBackend.seekTo(playerState.positionMs + seekStepMs)
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                            runCatching { subtitlesBtnRequester.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            val idx = lastFocusedBottomIndex.coerceIn(0, bottomControlRequesters.lastIndex)
                                            focusedBottomIndex = idx
                                            runCatching { bottomControlRequesters[idx].requestFocus() }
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
                                    .height(16.dp)
                            ) {
                                val w = size.width
                                val h = size.height
                                val barH = if (isSeekBarFocused) 7.dp.toPx() else 5.dp.toPx()
                                val barTop = (h - barH) / 2f
                                val corner = CornerRadius(barH / 2f, barH / 2f)

                                drawRoundRect(
                                    color = Color.White.copy(alpha = if (isSeekBarFocused) 0.34f else 0.22f),
                                    topLeft = Offset(0f, barTop),
                                    size = Size(w, barH),
                                    cornerRadius = corner
                                )
                                val fillW = (w * progressFrac).coerceIn(0f, w)
                                if (fillW > 0f) {
                                    drawRoundRect(
                                        color = if (isSeekBarFocused) Color.White else Color.White.copy(alpha = 0.85f),
                                        topLeft = Offset(0f, barTop),
                                        size = Size(fillW, barH),
                                        cornerRadius = corner
                                    )
                                }
                                val phW = if (isSeekBarFocused) 3.dp.toPx() else 2.dp.toPx()
                                val phH = if (isSeekBarFocused) 15.dp.toPx() else 11.dp.toPx()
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
                                    if (playerState.isBehindLiveEdge) "-${formatLiveDurationMs(playerState.liveOffsetMs)}" else s.liveTvLiveBadge
                                } else {
                                    formatLiveDurationMs(playerState.positionMs)
                                }
                                val rightLabel = if (!isCatchup) {
                                    s.liveTvLiveBadge
                                } else {
                                    "-${formatLiveDurationMs(remainingMs)}"
                                }
                                Text(
                                    text = leftLabel,
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.align(Alignment.CenterStart)
                                )
                                Text(
                                    text = rightLabel,
                                    color = Color.White.copy(alpha = 0.80f),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.align(Alignment.CenterEnd)
                                )
                            }
                        }
                    }

                    // ROW 3: Live TV Transport & Action Controls
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(drawerRowAlpha),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        bottomControls.forEachIndexed { idx, item ->
                            TvLiveOsdPillButton(
                                label = item.label,
                                icon = item.icon,
                                emphasized = item.emphasized,
                                onClick = item.onClick,
                                modifier = Modifier
                                    .focusRequester(bottomControlRequesters[idx])
                                    .onFocusChanged { st ->
                                        if (st.isFocused) {
                                            focusedBottomIndex = idx
                                            lastFocusedBottomIndex = idx
                                        }
                                    }
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                        when (ev.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                focusedBottomIndex = -1
                                                if (canSeek) {
                                                    runCatching { seekBarRequester.requestFocus() }
                                                } else {
                                                    runCatching { subtitlesBtnRequester.requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> true
                                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                if (idx > 0) runCatching { bottomControlRequesters[idx - 1].requestFocus() }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                if (idx < bottomControls.lastIndex) runCatching { bottomControlRequesters[idx + 1].requestFocus() }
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

        // 5b. Live TV Pause Showcase (Channel + EPG details on pause inactivity)
        AnimatedVisibility(
            visible = isPauseShowcaseActive && !isGlobalScreensaverActive && playerState.errorMessage == null && activeModal == TvLivePlayerModal.NONE,
            enter = fadeIn(animationSpec = tween(durationMillis = 450)),
            exit = fadeOut(animationSpec = tween(durationMillis = 220)),
            modifier = Modifier.fillMaxSize()
        ) {
            TvLivePauseShowcaseOverlay(
                controller = controller,
                channel = channel,
                isCatchup = isCatchup,
                canSeek = canSeek,
                currentProgram = currentLiveProg,
                nextProgram = nextProg,
                playerState = playerState,
                showClock = settings.screensaverShowClock
            )
        }

        // 6. In-Player Channels & Mini-EPG Side Sheet Overlay (OS Dialog = 100% trapped focus)
        if (activeModal == TvLivePlayerModal.CHANNELS) {
            TvLiveInPlayerChannelSwitcherDialog(
                controller = controller,
                activeChannel = channel,
                onSelectChannel = { chosen, archiveProg ->
                    activeModal = TvLivePlayerModal.NONE
                    controller.playLiveChannel(chosen, catchupProgram = archiveProg)
                },
                onDismiss = { activeModal = TvLivePlayerModal.NONE }
            )
        }

        // 7. Audio / Subtitles / Live Options Modal
        if (activeModal == TvLivePlayerModal.AUDIO ||
            activeModal == TvLivePlayerModal.SUBTITLES ||
            activeModal == TvLivePlayerModal.OPTIONS
        ) {
            val resizeLabel = when (resizeMode) {
                AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> s.playerResizeFillCrop
                AspectRatioFrameLayout.RESIZE_MODE_FILL -> s.playerResizeStretch
                else -> s.playerResizeFit
            }
            val modalTitle = when (activeModal) {
                TvLivePlayerModal.AUDIO -> s.playerAudioTrack
                TvLivePlayerModal.SUBTITLES -> s.playerSubtitles
                TvLivePlayerModal.OPTIONS -> s.playerOptions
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
                isFavorite,
                isCatchup,
                canSeek,
                s
            ) {
                when (activeModal) {
                    TvLivePlayerModal.AUDIO -> playerState.audioTracks.map { tr ->
                        val sub = listOfNotNull(
                            tr.language.uppercase().takeIf { it.isNotBlank() && it != "UND" },
                            tr.codec.takeIf { it.isNotBlank() },
                            "${tr.channels}ch"
                        ).joinToString("  •  ")
                        TvLiveModalEntry(
                            id = "aud_${tr.index}",
                            title = tr.title,
                            subtitle = sub,
                            selected = playerState.selectedAudioIndex == tr.index,
                            onSelect = {
                                controller.playerBackend.selectAudioTrack(tr.index)
                                activeModal = TvLivePlayerModal.NONE
                            }
                        )
                    }
                    TvLivePlayerModal.SUBTITLES -> buildList {
                        add(
                            TvLiveModalEntry(
                                id = "sub_off",
                                title = s.playerSubtitlesOff,
                                subtitle = s.playerSubtitlesOffDesc,
                                selected = playerState.selectedSubtitleIndex < 0,
                                onSelect = {
                                    controller.playerBackend.selectSubtitleTrack(-1)
                                    activeModal = TvLivePlayerModal.NONE
                                }
                            )
                        )
                        playerState.subtitleTracks.forEach { sub ->
                            add(
                                TvLiveModalEntry(
                                    id = "sub_${sub.index}",
                                    title = sub.title,
                                    subtitle = sub.language.uppercase().takeIf { it != "UND" } ?: sub.format.name,
                                    selected = playerState.selectedSubtitleIndex == sub.index,
                                    onSelect = {
                                        controller.playerBackend.selectSubtitleTrack(sub.index)
                                        activeModal = TvLivePlayerModal.NONE
                                    }
                                )
                            )
                        }
                    }
                    TvLivePlayerModal.OPTIONS -> buildList {
                        add(
                            TvLiveModalEntry(
                                id = "opt_aspect",
                                title = s.playerAspectRatioTitle(resizeLabel),
                                subtitle = s.playerAspectRatioDesc,
                                selected = false,
                                onSelect = {
                                    val next = when (resizeMode) {
                                        AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    }
                                    resizeMode = next
                                    exoBackend?.setResizeMode(next)
                                }
                            )
                        )
                        add(
                            TvLiveModalEntry(
                                id = "opt_fav",
                                title = if (isFavorite) s.liveTvRemoveFromFavorites else s.liveTvAddToFavorites,
                                subtitle = channel.name,
                                selected = isFavorite,
                                onSelect = { controller.toggleLiveChannelFavorite(channel) }
                            )
                        )
                        if (isCatchup && canSeek) {
                            add(
                                TvLiveModalEntry(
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
                            TvLiveModalEntry(
                                id = "opt_sub_delay",
                                title = s.playerSubDelayTitle(s.settingsSubDelayValue(playerState.subtitleDelayMs)),
                                subtitle = s.playerSubDelayDesc,
                                selected = playerState.subtitleDelayMs != 0,
                                onSelect = {
                                    val next = if (playerState.subtitleDelayMs >= 2000) -1000 else playerState.subtitleDelayMs + 250
                                    controller.playerBackend.setSubtitleDelayMs(next)
                                }
                            )
                        )
                        add(
                            TvLiveModalEntry(
                                id = "opt_reload",
                                title = s.commonRefresh,
                                subtitle = playerState.technicalSummaryLine.ifBlank { controller.playerBackend.getDiagnosticSummary() },
                                selected = false,
                                onSelect = {
                                    activeModal = TvLivePlayerModal.NONE
                                    controller.retryCurrentLiveChannel()
                                }
                            )
                        )
                    }
                    else -> emptyList()
                }
            }

            TvLiveSimpleModalDialog(
                title = modalTitle,
                entries = entries,
                emptyLabel = s.playerNoItemsForStream,
                onDismiss = { activeModal = TvLivePlayerModal.NONE }
            )
        }
    }
}

@Composable
private fun TvLiveInformationalEpgBar(
    currentProgram: EpgProgram?,
    nextProgram: EpgProgram?,
    nowEpochSeconds: Long,
    isCatchup: Boolean
) {
    val s = LocalKelpStrings.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (currentProgram != null) {
            val progFraction = if (isCatchup) 1f else currentProgram.progressAt(nowEpochSeconds).toFloat().coerceIn(0f, 1f)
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
            // Purely informational (non-interactive) EPG broadcast progress bar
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
                        .fillMaxWidth(progFraction)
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
            // No EPG loaded for this channel -> clean divider, zero fake progress bar or 00:00 timers
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.14f))
            )
            Text(
                text = s.liveTvNoEpgForChannelShort,
                color = Color.White.copy(alpha = 0.56f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@kotlin.OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvLiveInPlayerChannelSwitcherDialog(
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
            if (liveState.channelPreferences.values.any { it.isFavorite }) {
                add(LiveTvViewState.FAVORITES_GROUP)
            }
            add(LiveTvViewState.ALL_CHANNELS_GROUP)
            liveState.channels
                .mapNotNull { it.group?.takeIf { g -> g.isNotBlank() && g !in liveState.hiddenGroups } }
                .distinct()
                .forEach { add(it) }
        }
    }
    val filteredChannels = remember(liveState, filterGroup) {
        controller.getVisibleLiveChannels(liveState.copy(selectedGroup = filterGroup, searchQuery = ""))
    }
    val listState = rememberLazyListState()
    val groupRequesters = remember(availableGroups.size) { List(availableGroups.size.coerceAtLeast(1)) { FocusRequester() } }
    val channelRequesters = remember(filteredChannels.size) { List(filteredChannels.size.coerceAtLeast(1)) { FocusRequester() } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = true)
    ) {
        LaunchedEffect(filteredChannels.size, filterGroup) {
            if (filteredChannels.isNotEmpty()) {
                val activeIdx = filteredChannels.indexOfFirst { it.id == activeChannel.id }.coerceAtLeast(0)
                listState.scrollToItem(activeIdx)
                withFrameNanos { }
                delay(30)
                runCatching { channelRequesters[activeIdx].requestFocus() }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f)),
            contentAlignment = Alignment.CenterEnd
        ) {
            Column(
                modifier = Modifier
                    .width(480.dp)
                    .fillMaxHeight()
                    .background(Color(0xFF0E0E0E))
                    .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)))
                    .padding(horizontal = 22.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s.liveTvChannelsAndEpg,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = s.commonBackToClose,
                        color = Color.White.copy(alpha = 0.45f),
                        fontSize = 11.sp
                    )
                }

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    itemsIndexed(availableGroups, key = { _, g -> "inpl_grp_$g" }) { gIdx, grp ->
                        val label = when (grp) {
                            LiveTvViewState.FAVORITES_GROUP -> s.liveTvFavoritesGroup
                            LiveTvViewState.ALL_CHANNELS_GROUP -> s.liveTvAllChannels
                            else -> grp
                        }
                        TvLiveOsdPillButton(
                            label = label,
                            icon = if (grp == LiveTvViewState.FAVORITES_GROUP) KelpIconType.STAR else null,
                            emphasized = grp == filterGroup,
                            onClick = { filterGroup = grp },
                            modifier = Modifier
                                .focusRequester(groupRequesters[gIdx])
                                .onPreviewKeyEvent { ev ->
                                    if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP -> true
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            if (filteredChannels.isNotEmpty()) {
                                                runCatching { channelRequesters[0].requestFocus() }
                                            }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            if (gIdx > 0) runCatching { groupRequesters[gIdx - 1].requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            if (gIdx < availableGroups.lastIndex) runCatching { groupRequesters[gIdx + 1].requestFocus() }
                                            true
                                        }
                                        else -> false
                                    }
                                }
                        )
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    itemsIndexed(filteredChannels, key = { idx, ch -> "inpl_ch_${ch.id}_$idx" }) { idx, ch ->
                        var focused by remember { mutableStateOf(false) }
                        val isCurrent = ch.id == activeChannel.id
                        val chFav = liveState.channelPreferences[ch.preferenceKey]?.isFavorite == true
                        val nowProg = remember(liveState.epgByChannel, ch, nowSec) {
                            controller.resolveProgramsForChannel(ch, liveState).firstOrNull { it.isRunningAt(nowSec) }
                        }

                        ListItem(
                            selected = isCurrent,
                            onClick = { onSelectChannel(ch, null) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(channelRequesters[idx])
                                .onFocusChanged { focused = it.isFocused }
                                .onPreviewKeyEvent { ev ->
                                    if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                            if (idx == 0) {
                                                runCatching { groupRequesters[0].requestFocus() }
                                                true
                                            } else false
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> idx == filteredChannels.lastIndex
                                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                        else -> false
                                    }
                                },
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
                            scale = ListItemDefaults.scale(focusedScale = 1.0f),
                            leadingContent = {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (focused) Color(0xFFE6E6E6) else Color(0xFF1A1A1A)),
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
                                                Text(ch.name.take(3).uppercase(), color = if (focused) Color.Black else Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            }
                                        )
                                    } else {
                                        Text(ch.name.take(3).uppercase(), color = if (focused) Color.Black else Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            },
                            headlineContent = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = ch.channelNumber?.let { "$it. ${ch.name}" } ?: ch.name,
                                        fontSize = 14.sp,
                                        fontWeight = if (focused || isCurrent) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (chFav) {
                                        KelpIcon(icon = KelpIconType.STAR, color = if (focused) Color.Black else Color.White, size = 12.dp)
                                    }
                                }
                            },
                            supportingContent = {
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = nowProg?.let { "${formatEpochClockHm(it.startEpochSeconds)}  ${it.title}" }
                                            ?: (ch.group ?: s.liveTvLiveBroadcast),
                                        color = if (focused) Color(0xFF333333) else Color(0xFF9A9A9A),
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (nowProg != null) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(2.dp)
                                                .background(if (focused) Color.Black.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.16f))
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxHeight()
                                                    .fillMaxWidth(nowProg.progressAt(nowSec).toFloat())
                                                    .background(if (focused) Color.Black else Color.White)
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
}

@kotlin.OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvLiveSimpleModalDialog(
    title: String,
    entries: List<TvLiveModalEntry>,
    emptyLabel: String,
    onDismiss: () -> Unit
) {
    val s = LocalKelpStrings.current
    val closeRequester = remember { FocusRequester() }
    val itemRequesters = remember(entries.size) { List(entries.size.coerceAtLeast(1)) { FocusRequester() } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = true)
    ) {
        LaunchedEffect(entries.size) {
            delay(35)
            if (entries.isNotEmpty()) {
                val selIdx = entries.indexOfFirst { it.selected }.coerceAtLeast(0)
                runCatching { itemRequesters[selIdx].requestFocus() }
            } else {
                runCatching { closeRequester.requestFocus() }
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
                    Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    TvLiveOsdPillButton(
                        label = s.commonClose,
                        icon = KelpIconType.CLOSE,
                        onClick = onDismiss,
                        modifier = Modifier
                            .focusRequester(closeRequester)
                            .onPreviewKeyEvent { ev ->
                                if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                when (ev.nativeKeyEvent.keyCode) {
                                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                                        if (entries.isNotEmpty()) runCatching { itemRequesters[0].requestFocus() }
                                        true
                                    }
                                    else -> false
                                }
                            }
                    )
                }

                if (entries.isEmpty()) {
                    Text(emptyLabel, color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        itemsIndexed(entries, key = { _, e -> e.id }) { idx, entry ->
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
                                scale = ListItemDefaults.scale(focusedScale = 1.0f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(itemRequesters[idx])
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                        when (ev.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                if (idx > 0) runCatching { itemRequesters[idx - 1].requestFocus() }
                                                else runCatching { closeRequester.requestFocus() }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                if (idx < entries.lastIndex) runCatching { itemRequesters[idx + 1].requestFocus() }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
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

@kotlin.OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvLiveOsdCircleButton(
    icon: KelpIconType,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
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
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        modifier = modifier.size(44.dp).onFocusChanged { focused = it.isFocused }
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            KelpIcon(icon = icon, color = if (focused) Color.Black else Color.White, size = 18.dp)
        }
    }
}

@kotlin.OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvLiveOsdPillButton(
    label: String,
    icon: KelpIconType?,
    emphasized: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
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
        modifier = modifier.onFocusChanged { focused = it.isFocused }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                KelpIcon(icon = icon, color = if (focused) Color.Black else Color.White, size = 14.dp)
            }
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (focused || emphasized) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

private fun formatLiveDurationMs(ms: Long): String {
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
