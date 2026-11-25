package page.kelp.mobile

import android.content.Context
import android.media.AudioManager
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import kotlinx.coroutines.delay
import page.kelp.core.i18n.LocalKelpStrings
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
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class MobileLiveModal {
    NONE, CHANNELS, AUDIO, SUBTITLES, SPEED
}

private enum class MobileLiveGestureAxis {
    NONE, BRIGHTNESS, VOLUME, SEEK
}

/**
 * Touch-first Android Mobile & Tablet Live TV & Archive Player:
 * - Non-seekable live streams NEVER show a seekbar, +/-10s buttons, horizontal seek gesture, or 2x hold speed.
 *   Instead: Prev/Next channel zapping controls, pure informational EPG broadcast progress bar, and an
 *   in-player `Channels & EPG` sheet.
 * - Seekable DVR / Catchup streams smoothly enable seek gestures, DVR/archive scrubber, and `Go Live`.
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileLivePlayerScreen(
    controller: KelpAppController,
    session: LivePlaybackSession,
    onRequestEnterPip: () -> Unit,
    onToggleOrientation: () -> Unit,
    onSetWindowBrightness: (Float) -> Unit
) {
    val s = LocalKelpStrings.current
    val context = LocalContext.current
    val playerState by controller.playerBackend.state.collectAsState()
    val liveTvState by controller.liveTvState.collectAsState()
    val settings by controller.appSettings.collectAsState()
    val nowSec by controller.nowEpochSeconds.collectAsState()
    val isInPip by MobileAppHolder.isInPipMode.collectAsState()

    val exoBackend = controller.playerBackend as? ExoPlayerSurfaceBackend
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    val channel = session.channel
    val isCatchup = session.mode == LivePlaybackMode.CATCHUP
    val canSeek = playerState.canSeek
    val isFavorite = liveTvState.channelPreferences[channel.preferenceKey]?.isFavorite == true

    val channelPrograms = remember(liveTvState.epgByChannel, liveTvState.epgAliasToChannelId, liveTvState.channelPreferences, channel) {
        controller.resolveProgramsForChannel(channel, liveTvState)
    }
    val currentProg = remember(channelPrograms, nowSec, session.catchupProgram, isCatchup) {
        if (isCatchup) session.catchupProgram else channelPrograms.firstOrNull { it.isRunningAt(nowSec) }
    }
    val nextProg = remember(channelPrograms, nowSec, currentProg) {
        val refStop = currentProg?.stopEpochSeconds ?: nowSec
        channelPrograms.firstOrNull { it.startEpochSeconds >= refStop }
    }

    var osdVisible by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var activeModal by remember { mutableStateOf(MobileLiveModal.NONE) }
    var resizeMode by remember { mutableIntStateOf(exoBackend?.videoResizeMode ?: AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var gestureHudLabel by remember { mutableStateOf<String?>(null) }
    var gestureHudIcon by remember { mutableStateOf<KelpIconType?>(null) }
    var brightnessLevel by remember { mutableFloatStateOf(0.55f) }
    var isHold2xActive by remember { mutableStateOf(false) }
    var speedBeforeHold by remember { mutableFloatStateOf(1.0f) }
    var lastInteractionTick by remember { mutableLongStateOf(0L) }

    val seekStepSec = settings.seekStepSeconds.coerceIn(5, 60)
    val seekStepMs = seekStepSec * 1_000L

    LaunchedEffect(channel.id, session.mode, session.catchupProgram?.startEpochSeconds) {
        osdVisible = true
        lastInteractionTick++
        controller.refreshLiveClockNow()
        controller.fetchXtreamShortEpgIfMissing(channel)
    }

    LaunchedEffect(osdVisible, playerState.isPlaying, activeModal, lastInteractionTick) {
        if (osdVisible && playerState.isPlaying && activeModal == MobileLiveModal.NONE) {
            delay(5_000L)
            osdVisible = false
        }
    }

    LaunchedEffect(gestureHudLabel, isHold2xActive) {
        if (gestureHudLabel != null && !isHold2xActive) {
            delay(900L)
            gestureHudLabel = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        PlatformVideoSurface(
            backend = controller.playerBackend,
            modifier = Modifier.fillMaxSize()
        )

        // Touch Gesture Layer (strictly disables seek & 2x hold on non-seekable live streams!)
        if (!isInPip) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(isLocked, settings.mobilePlayerGesturesEnabled, canSeek, isCatchup) {
                        detectTapGestures(
                            onTap = {
                                osdVisible = !osdVisible
                                lastInteractionTick++
                            },
                            onDoubleTap = { offset ->
                                if (isLocked) return@detectTapGestures
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                if (canSeek) {
                                    when {
                                        offset.x < w * 0.35f -> {
                                            controller.playerBackend.seekTo((playerState.positionMs - seekStepMs).coerceAtLeast(0L))
                                            gestureHudIcon = KelpIconType.SKIP_BACK
                                            gestureHudLabel = "-$seekStepSec s"
                                        }
                                        offset.x > w * 0.65f -> {
                                            controller.playerBackend.seekTo(playerState.positionMs + seekStepMs)
                                            gestureHudIcon = KelpIconType.SKIP_FORWARD
                                            gestureHudLabel = "+$seekStepSec s"
                                        }
                                        else -> controller.playerBackend.togglePlayPause()
                                    }
                                } else {
                                    // Non-seekable live: double-tap center toggles pause/resume live edge
                                    if (!playerState.isPlaying) {
                                        controller.switchLiveSessionToLiveEdge()
                                    } else {
                                        controller.playerBackend.pause()
                                    }
                                }
                            },
                            onPress = {
                                if (!isLocked && settings.mobilePlayerGesturesEnabled && isCatchup && canSeek) {
                                    tryAwaitRelease()
                                    if (isHold2xActive) {
                                        controller.playerBackend.setPlaybackSpeed(speedBeforeHold)
                                        isHold2xActive = false
                                        gestureHudLabel = null
                                    }
                                }
                            },
                            onLongPress = {
                                if (!isLocked && settings.mobilePlayerGesturesEnabled && isCatchup && canSeek) {
                                    speedBeforeHold = playerState.playbackSpeed
                                    isHold2xActive = true
                                    controller.playerBackend.setPlaybackSpeed(2.0f)
                                    gestureHudIcon = KelpIconType.SPEED
                                    gestureHudLabel = s.playerSpeed2x
                                }
                            }
                        )
                    }
                    .pointerInput(isLocked, settings.mobilePlayerGesturesEnabled, canSeek) {
                        if (isLocked || !settings.mobilePlayerGesturesEnabled) return@pointerInput
                        var axis = MobileLiveGestureAxis.NONE
                        var startPosMs = 0L
                        var targetSeekMs = 0L
                        var startVol = 0f
                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

                        detectDragGestures(
                            onDragStart = {
                                axis = MobileLiveGestureAxis.NONE
                                startPosMs = playerState.positionMs
                                targetSeekMs = startPosMs
                                startVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol.toFloat()
                            },
                            onDrag = { change, dragAmount ->
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                if (axis == MobileLiveGestureAxis.NONE) {
                                    axis = if (abs(dragAmount.x) > abs(dragAmount.y) * 1.25f) {
                                        if (canSeek) MobileLiveGestureAxis.SEEK else MobileLiveGestureAxis.NONE
                                    } else if (change.position.x < w * 0.5f) {
                                        MobileLiveGestureAxis.BRIGHTNESS
                                    } else {
                                        MobileLiveGestureAxis.VOLUME
                                    }
                                }
                                when (axis) {
                                    MobileLiveGestureAxis.BRIGHTNESS -> {
                                        brightnessLevel = (brightnessLevel - dragAmount.y / (h * 0.8f)).coerceIn(0.02f, 1.0f)
                                        onSetWindowBrightness(brightnessLevel)
                                        gestureHudIcon = KelpIconType.BRIGHTNESS
                                        gestureHudLabel = s.playerBrightnessOverlay((brightnessLevel * 100f).roundToInt())
                                    }
                                    MobileLiveGestureAxis.VOLUME -> {
                                        startVol = (startVol - dragAmount.y / (h * 0.8f)).coerceIn(0f, 1f)
                                        val volIdx = (startVol * maxVol).roundToInt().coerceIn(0, maxVol)
                                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volIdx, 0)
                                        gestureHudIcon = if (volIdx == 0) KelpIconType.VOLUME_MUTE else KelpIconType.VOLUME
                                        gestureHudLabel = s.playerVolumeOverlay((startVol * 100f).roundToInt())
                                    }
                                    MobileLiveGestureAxis.SEEK -> {
                                        val dur = (if (!isCatchup && playerState.liveWindowDurationMs > 0L) playerState.liveWindowDurationMs else playerState.durationMs).coerceAtLeast(1L)
                                        val deltaMs = (dragAmount.x / w * 90_000f).toLong()
                                        targetSeekMs = (targetSeekMs + deltaMs).coerceIn(0L, dur)
                                        gestureHudIcon = if (targetSeekMs >= startPosMs) KelpIconType.SKIP_FORWARD else KelpIconType.SKIP_BACK
                                        gestureHudLabel = "${formatPlayerTime((targetSeekMs / 1000L).toInt())} / ${formatPlayerTime((dur / 1000L).toInt())}"
                                    }
                                    MobileLiveGestureAxis.NONE -> {}
                                }
                            },
                            onDragEnd = {
                                if (axis == MobileLiveGestureAxis.SEEK && canSeek) {
                                    controller.playerBackend.seekTo(targetSeekMs)
                                }
                                axis = MobileLiveGestureAxis.NONE
                            }
                        )
                    }
                    .pointerInput(isLocked) {
                        if (isLocked) return@pointerInput
                        detectTransformGestures { _, _, zoom, _ ->
                            if (zoom > 1.08f && resizeMode != AspectRatioFrameLayout.RESIZE_MODE_ZOOM) {
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                exoBackend?.setResizeMode(resizeMode)
                                gestureHudIcon = KelpIconType.ASPECT_RATIO
                                gestureHudLabel = s.playerResizeFillScreen
                            } else if (zoom < 0.92f && resizeMode != AspectRatioFrameLayout.RESIZE_MODE_FIT) {
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                exoBackend?.setResizeMode(resizeMode)
                                gestureHudIcon = KelpIconType.ASPECT_RATIO
                                gestureHudLabel = s.playerResizeFit
                            }
                        }
                    }
            )
        }

        // Subtitles overlay
        val activeSub = playerState.activeSubtitleText
        if (!activeSub.isNullOrBlank()) {
            val subFontSize = settings.subtitleFontSizeSp.coerceIn(14, 34)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 28.dp, vertical = if (osdVisible && !isInPip) 128.dp else settings.subtitleBottomOffsetDp.coerceIn(16, 96).dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(parseHexColorSafe(settings.subtitleBgColorHex, Color.Black).copy(alpha = settings.subtitleBgOpacity.coerceIn(0f, 1f)))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = activeSub,
                    color = parseHexColorSafe(settings.subtitleColorHex, Color.White),
                    fontSize = subFontSize.sp,
                    fontWeight = if (settings.subtitleFontWeight == "bold") FontWeight.Bold else FontWeight.Normal,
                    textAlign = TextAlign.Center
                )
            }
        }

        // Buffering / Reconnecting
        if ((playerState.isBuffering || playerState.isReconnecting) && playerState.errorMessage == null) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(38.dp))
                if (playerState.isReconnecting) {
                    Text(s.liveTvReconnecting, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        // Gesture HUD Pill
        if (!isInPip && gestureHudLabel != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 56.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.82f))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                gestureHudIcon?.let { KelpIcon(icon = it, color = Color.White, size = 16.dp) }
                Text(gestureHudLabel!!, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Touch OSD Overlay
        AnimatedVisibility(
            visible = osdVisible && !isInPip && playerState.errorMessage == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            if (isLocked) {
                Box(modifier = Modifier.fillMaxSize()) {
                    MobilePrimaryButton(
                        text = s.playerUnlock,
                        icon = KelpIconType.UNLOCK,
                        onClick = { isLocked = false },
                        height = 42.dp,
                        modifier = Modifier.align(Alignment.CenterStart).padding(start = 24.dp)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Black.copy(alpha = 0.74f),
                                0.28f to Color.Transparent,
                                0.62f to Color.Transparent,
                                1.0f to Color.Black.copy(alpha = 0.92f)
                            )
                        )
                ) {
                    // Top Bar: Back, Logo + Channel + LIVE/ARCHIVE Badge + Real Stream Info, Favorite, PiP, Rotate, Lock
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LiveMobileCircleBtn(icon = KelpIconType.ARROW_LEFT, onClick = { controller.stopPlaybackAndSaveProgress() })

                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(MobilePalette.Surface),
                            contentAlignment = Alignment.Center
                        ) {
                            if (!channel.logo.isNullOrBlank()) {
                                KelpAsyncImage(
                                    url = channel.logo,
                                    contentDescription = channel.name,
                                    httpClient = controller.httpClient,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize().padding(3.dp),
                                    fallbackContent = { Text(channel.name.take(2).uppercase(), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                )
                            } else {
                                Text(channel.name.take(2).uppercase(), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                val badgeText = when {
                                    isCatchup -> s.liveTvArchiveBadge
                                    playerState.isBehindLiveEdge -> s.liveTvBehindLiveBadge
                                    else -> s.liveTvLiveBadge
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(if (!playerState.isBehindLiveEdge) Color.White else Color.White.copy(alpha = 0.16f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = badgeText,
                                        color = if (!playerState.isBehindLiveEdge) Color.Black else Color.White,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                }
                                Text(
                                    text = channel.name,
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            val sub = listOfNotNull(
                                channel.group?.takeIf { it.isNotBlank() },
                                playerState.technicalSummaryLine.takeIf { it.isNotBlank() }
                            ).joinToString("  •  ")
                            if (sub.isNotBlank()) {
                                Text(sub, color = MobilePalette.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        LiveMobileCircleBtn(
                            icon = KelpIconType.STAR,
                            highlighted = isFavorite,
                            onClick = { controller.toggleLiveChannelFavorite(channel) }
                        )
                        if (settings.mobilePipEnabled) {
                            LiveMobileCircleBtn(icon = KelpIconType.PIP, onClick = onRequestEnterPip)
                        }
                        LiveMobileCircleBtn(icon = KelpIconType.ROTATE, onClick = onToggleOrientation)
                        LiveMobileCircleBtn(icon = KelpIconType.LOCK, onClick = { isLocked = true })
                    }

                    // Center Controls: Prev/Next Channel (non-seekable live) OR -10s/+10s (seekable DVR/Archive)
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(28.dp)
                    ) {
                        LiveMobileCircleBtn(
                            icon = if (canSeek) KelpIconType.SKIP_BACK else KelpIconType.ARROW_UP,
                            size = 48.dp,
                            iconSize = 20.dp,
                            onClick = {
                                if (canSeek) {
                                    controller.playerBackend.seekTo((playerState.positionMs - seekStepMs).coerceAtLeast(0L))
                                } else {
                                    controller.zapLiveChannel(-1)
                                }
                                lastInteractionTick++
                            }
                        )
                        Box(
                            modifier = Modifier
                                .size(60.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                                .clickable {
                                    if (!playerState.isPlaying && !isCatchup && !canSeek) {
                                        controller.switchLiveSessionToLiveEdge()
                                    } else {
                                        controller.playerBackend.togglePlayPause()
                                    }
                                    lastInteractionTick++
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            KelpIcon(
                                icon = if (playerState.isPlaying) KelpIconType.PAUSE else KelpIconType.PLAY,
                                color = Color.Black,
                                size = 25.dp
                            )
                        }
                        LiveMobileCircleBtn(
                            icon = if (canSeek) KelpIconType.SKIP_FORWARD else KelpIconType.ARROW_DOWN,
                            size = 48.dp,
                            iconSize = 20.dp,
                            onClick = {
                                if (canSeek) {
                                    controller.playerBackend.seekTo(playerState.positionMs + seekStepMs)
                                } else {
                                    controller.zapLiveChannel(+1)
                                }
                                lastInteractionTick++
                            }
                        )
                    }

                    // Bottom EPG Info / DVR Scrubber + Action Pills
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!canSeek) {
                            // Pure informational EPG broadcast bar — zero scrub bar!
                            if (currentProg != null) {
                                val frac = if (isCatchup) 1f else currentProg.progressAt(nowSec).toFloat().coerceIn(0f, 1f)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${formatEpochClockHm(currentProg.startEpochSeconds)}–${formatEpochClockHm(currentProg.stopEpochSeconds)}  ${currentProg.title}",
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (nextProg != null) {
                                        Text(
                                            text = "${s.liveTvNextUpPrefix}: ${nextProg.title}",
                                            color = MobilePalette.TextSecondary,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(start = 10.dp)
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.White.copy(alpha = 0.20f))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .fillMaxWidth(frac)
                                            .background(Color.White)
                                    )
                                }
                            }
                        } else {
                            // Interactive DVR / Archive scrubber
                            val totalDurMs = if (!isCatchup && playerState.liveWindowDurationMs > 0L) {
                                playerState.liveWindowDurationMs
                            } else {
                                playerState.durationMs.coerceAtLeast(1L)
                            }
                            val frac = (playerState.positionMs.toFloat() / totalDurMs.toFloat()).coerceIn(0f, 1f)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(26.dp)
                                    .pointerInput(totalDurMs) {
                                        detectTapGestures { offset ->
                                            val r = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                            controller.playerBackend.seekTo((r * totalDurMs).toLong())
                                            lastInteractionTick++
                                        }
                                    }
                                    .pointerInput(totalDurMs) {
                                        detectDragGestures { change, _ ->
                                            val r = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                            controller.playerBackend.seekTo((r * totalDurMs).toLong())
                                            lastInteractionTick++
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Canvas(modifier = Modifier.fillMaxWidth().height(16.dp)) {
                                    val barH = 5.dp.toPx()
                                    val y = (size.height - barH) / 2f
                                    val r = CornerRadius(barH / 2f, barH / 2f)
                                    drawRoundRect(Color.White.copy(alpha = 0.25f), Offset(0f, y), Size(size.width, barH), r)
                                    drawRoundRect(Color.White, Offset(0f, y), Size(size.width * frac, barH), r)
                                    drawCircle(Color.White, 7.dp.toPx(), Offset(size.width * frac, size.height / 2f))
                                }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    text = if (!isCatchup && playerState.isBehindLiveEdge) "-${formatPlayerTime((playerState.liveOffsetMs / 1000L).toInt())}"
                                    else if (!isCatchup) s.liveTvLiveBadge
                                    else formatPlayerTime(playerState.positionSeconds),
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (!isCatchup) s.liveTvLiveBadge
                                    else "-${formatPlayerTime(((totalDurMs - playerState.positionMs).coerceAtLeast(0L) / 1000L).toInt())}",
                                    color = MobilePalette.TextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        // Action pills row
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            item {
                                MobilePill(
                                    text = s.liveTvChannelsAndEpg,
                                    selected = false,
                                    icon = KelpIconType.EPG_GRID,
                                    onClick = { activeModal = MobileLiveModal.CHANNELS }
                                )
                            }
                            if (isCatchup || playerState.isBehindLiveEdge) {
                                item {
                                    MobilePill(
                                        text = s.liveTvGoLive,
                                        selected = true,
                                        icon = KelpIconType.RADIO_LIVE,
                                        onClick = { controller.switchLiveSessionToLiveEdge() }
                                    )
                                }
                            }
                            if (isCatchup && canSeek) {
                                item {
                                    MobilePill(
                                        text = s.playerSpeedChip("${playerState.playbackSpeed}"),
                                        selected = playerState.playbackSpeed != 1.0f,
                                        icon = KelpIconType.SPEED,
                                        onClick = { activeModal = MobileLiveModal.SPEED }
                                    )
                                }
                            }
                            item {
                                MobilePill(
                                    text = s.playerAudio,
                                    selected = false,
                                    icon = KelpIconType.AUDIO_WAVE,
                                    onClick = { activeModal = MobileLiveModal.AUDIO }
                                )
                            }
                            item {
                                MobilePill(
                                    text = s.playerSubtitles,
                                    selected = playerState.selectedSubtitleIndex >= 0,
                                    icon = KelpIconType.SUBTITLES,
                                    onClick = { activeModal = MobileLiveModal.SUBTITLES }
                                )
                            }
                            item {
                                LiveMobileCircleBtn(
                                    icon = KelpIconType.ASPECT_RATIO,
                                    size = 36.dp,
                                    iconSize = 16.dp,
                                    onClick = {
                                        resizeMode = when (resizeMode) {
                                            AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                                        }
                                        exoBackend?.setResizeMode(resizeMode)
                                        gestureHudIcon = KelpIconType.ASPECT_RATIO
                                        gestureHudLabel = when (resizeMode) {
                                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> s.playerResizeFill
                                            AspectRatioFrameLayout.RESIZE_MODE_FILL -> s.playerResizeStretch
                                            else -> s.playerResizeFit
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Dedicated Live TV Error Overlay
        playerState.errorMessage?.let { err ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.86f))
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    KelpIcon(icon = KelpIconType.WARNING, color = Color.White, size = 32.dp)
                    Text("${s.liveTvErrorPlaybackTitle}  •  ${channel.name}", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Text(err, color = MobilePalette.TextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MobilePrimaryButton(text = s.commonRetry, icon = KelpIconType.REFRESH, onClick = { controller.retryCurrentLiveChannel() }, height = 42.dp)
                        MobileSecondaryButton(text = s.liveTvNextChannel, icon = KelpIconType.SKIP_NEXT, onClick = { controller.zapLiveChannel(+1) }, height = 42.dp)
                        MobileSecondaryButton(text = s.commonClose, onClick = { controller.stopPlaybackAndSaveProgress() }, height = 42.dp)
                    }
                }
            }
        }
    }

    // Bottom Sheets (Channels & EPG, Audio, Subtitles, Speed)
    if (activeModal != MobileLiveModal.NONE) {
        ModalBottomSheet(
            onDismissRequest = { activeModal = MobileLiveModal.NONE },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MobilePalette.Sheet,
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (activeModal) {
                    MobileLiveModal.CHANNELS -> {
                        var sheetGroup by remember { mutableStateOf(liveTvState.selectedGroup) }
                        val sheetGroups = remember(liveTvState.channels, liveTvState.channelPreferences, liveTvState.hiddenGroups) {
                            buildList {
                                if (liveTvState.channelPreferences.values.any { it.isFavorite }) add(LiveTvViewState.FAVORITES_GROUP)
                                add(LiveTvViewState.ALL_CHANNELS_GROUP)
                                liveTvState.channels.mapNotNull { it.group?.takeIf { g -> g.isNotBlank() && g !in liveTvState.hiddenGroups } }.distinct().forEach { add(it) }
                            }
                        }
                        val sheetChannels = remember(liveTvState, sheetGroup) {
                            controller.getVisibleLiveChannels(liveTvState.copy(selectedGroup = sheetGroup, searchQuery = ""))
                        }
                        Text(s.liveTvChannelsAndEpg, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(sheetGroups, key = { _, g -> "mob_inpl_g_$g" }) { _, grp ->
                                MobilePill(
                                    text = when (grp) {
                                        LiveTvViewState.FAVORITES_GROUP -> s.liveTvFavoritesGroup
                                        LiveTvViewState.ALL_CHANNELS_GROUP -> s.liveTvAllChannels
                                        else -> grp
                                    },
                                    selected = grp == sheetGroup,
                                    onClick = { sheetGroup = grp }
                                )
                            }
                        }
                        LazyColumn(
                            modifier = Modifier.fillMaxHeight(0.62f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 12.dp)
                        ) {
                            itemsIndexed(sheetChannels, key = { idx, ch -> "mob_inpl_ch_${ch.id}_$idx" }) { _, ch ->
                                val nowP = controller.resolveProgramsForChannel(ch, liveTvState).firstOrNull { it.isRunningAt(nowSec) }
                                MobileSheetActionRow(
                                    title = ch.channelNumber?.let { "$it. ${ch.name}" } ?: ch.name,
                                    subtitle = nowP?.let { "${formatEpochClockHm(it.startEpochSeconds)}  ${it.title}" } ?: (ch.group ?: s.liveTvLiveBroadcast),
                                    icon = KelpIconType.LIVE_TV,
                                    trailingIcon = if (ch.id == channel.id) KelpIconType.CHECK else null,
                                    onClick = {
                                        activeModal = MobileLiveModal.NONE
                                        controller.playLiveChannel(ch)
                                    }
                                )
                            }
                        }
                    }
                    MobileLiveModal.AUDIO -> {
                        Text(s.playerAudioTrack, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        if (playerState.audioTracks.isEmpty()) {
                            Text(s.playerNoMoreAudioTracks, color = MobilePalette.TextSecondary, fontSize = 13.sp)
                        } else {
                            playerState.audioTracks.forEach { tr ->
                                MobileSheetActionRow(
                                    title = tr.title,
                                    subtitle = listOf(tr.language.uppercase(), tr.codec, "${tr.channels}ch").filter { it.isNotBlank() }.joinToString("  •  "),
                                    trailingIcon = if (tr.index == playerState.selectedAudioIndex) KelpIconType.CHECK else null,
                                    onClick = {
                                        controller.playerBackend.selectAudioTrack(tr.index)
                                        activeModal = MobileLiveModal.NONE
                                    }
                                )
                            }
                        }
                    }
                    MobileLiveModal.SUBTITLES -> {
                        Text(s.playerSubtitles, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        MobileSheetActionRow(
                            title = s.commonOff,
                            trailingIcon = if (playerState.selectedSubtitleIndex < 0) KelpIconType.CHECK else null,
                            onClick = {
                                controller.playerBackend.selectSubtitleTrack(-1)
                                activeModal = MobileLiveModal.NONE
                            }
                        )
                        playerState.subtitleTracks.forEach { sub ->
                            MobileSheetActionRow(
                                title = sub.title,
                                subtitle = sub.language.uppercase(),
                                trailingIcon = if (sub.index == playerState.selectedSubtitleIndex) KelpIconType.CHECK else null,
                                onClick = {
                                    controller.playerBackend.selectSubtitleTrack(sub.index)
                                    activeModal = MobileLiveModal.NONE
                                }
                            )
                        }
                    }
                    MobileLiveModal.SPEED -> {
                        Text(s.playerPlaybackSpeed, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f).forEach { spd ->
                            MobileSheetActionRow(
                                title = if (spd == 1.0f) s.playerSpeedNormal else "${spd}×",
                                trailingIcon = if (abs(playerState.playbackSpeed - spd) < 0.02f) KelpIconType.CHECK else null,
                                onClick = {
                                    controller.playerBackend.setPlaybackSpeed(spd)
                                    activeModal = MobileLiveModal.NONE
                                }
                            )
                        }
                    }
                    MobileLiveModal.NONE -> {}
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun LiveMobileCircleBtn(
    icon: KelpIconType,
    onClick: () -> Unit,
    size: androidx.compose.ui.unit.Dp = 38.dp,
    iconSize: androidx.compose.ui.unit.Dp = 18.dp,
    highlighted: Boolean = false
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (highlighted) Color.White else Color.Black.copy(alpha = 0.56f))
            .border(1.dp, if (highlighted) Color.White else Color.White.copy(alpha = 0.18f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        KelpIcon(icon = icon, color = if (highlighted) Color.Black else Color.White, size = iconSize)
    }
}
