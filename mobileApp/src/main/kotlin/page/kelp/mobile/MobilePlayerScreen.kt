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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.model.MediaType
import page.kelp.core.player.ExoPlayerSurfaceBackend
import page.kelp.core.player.PlatformVideoSurface
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class MobilePlayerModal {
    NONE, AUDIO, SUBTITLES, EPISODES, SPEED, OPTIONS
}

private enum class PlayerGestureAxis {
    NONE, BRIGHTNESS, VOLUME, SEEK
}

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobilePlayerScreen(
    controller: KelpAppController,
    stream: ResolvedStream,
    onRequestEnterPip: () -> Unit,
    onToggleOrientation: () -> Unit,
    onSetWindowBrightness: (Float) -> Unit
) {
    val s = LocalKelpStrings.current
    val context = LocalContext.current
    val rawPlayerState by controller.playerBackend.state.collectAsState()
    val p2pState by controller.p2pSessionState.collectAsState()
    val p2pError by controller.p2pStartupError.collectAsState()
    val playerState = remember(rawPlayerState, p2pState, p2pError) {
        rawPlayerState.copy(
            errorMessage = p2pError ?: rawPlayerState.errorMessage,
            isBuffering = rawPlayerState.isBuffering || p2pState.isConnecting
        )
    }
    val selectedMedia by controller.selectedMedia.collectAsState()
    val detailState by controller.detailState.collectAsState()
    val nextEpisode by controller.nextEpisodeTarget.collectAsState()
    val settings by controller.appSettings.collectAsState()
    val isInPip by MobileAppHolder.isInPipMode.collectAsState()

    val exoBackend = controller.playerBackend as? ExoPlayerSurfaceBackend
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    var osdVisible by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var activeModal by remember { mutableStateOf(MobilePlayerModal.NONE) }
    var dismissedIntroStartSec by remember(stream.id) { mutableStateOf<Double?>(null) }
    var upNextDismissed by remember(stream.id) { mutableStateOf(false) }
    var upNextCountdown by remember(stream.id) { mutableIntStateOf(12) }
    var resizeMode by remember { mutableIntStateOf(exoBackend?.videoResizeMode ?: AspectRatioFrameLayout.RESIZE_MODE_FIT) }

    // Gesture HUD feedback state
    var gestureHudLabel by remember { mutableStateOf<String?>(null) }
    var gestureHudIcon by remember { mutableStateOf<KelpIconType?>(null) }
    var brightnessLevel by remember { mutableFloatStateOf(0.55f) }
    var isHold2xActive by remember { mutableStateOf(false) }
    var speedBeforeHold by remember { mutableFloatStateOf(1.0f) }
    var lastInteractionTick by remember { mutableLongStateOf(0L) }

    val currentSeason = detailState?.selectedSeason ?: 1
    val currentEpisode = detailState?.selectedEpisode ?: 1

    // Periodic progress persistence every 10 seconds while playing (off UI thread)
    LaunchedEffect(stream.id, playerState.isPlaying) {
        while (playerState.isPlaying) {
            delay(10_000L)
            withContext(Dispatchers.IO) {
                controller.saveCurrentPlaybackProgress(currentSeason, currentEpisode, periodic = true)
            }
        }
    }

    DisposableEffect(stream.id) {
        onDispose {
            controller.saveCurrentPlaybackProgress(currentSeason, currentEpisode, periodic = false)
        }
    }

    // Auto-hide OSD after 5s while playing
    LaunchedEffect(osdVisible, playerState.isPlaying, activeModal, lastInteractionTick) {
        if (osdVisible && playerState.isPlaying && activeModal == MobilePlayerModal.NONE) {
            delay(5_000L)
            osdVisible = false
        }
    }

    // Up Next auto-play countdown & skip intro auto mode
    val seekStepSec = settings.seekStepSeconds.coerceIn(5, 60)
    val seekStepMs = seekStepSec * 1_000L
    val configuredCountdown = settings.upNextCountdownSeconds.coerceIn(5, 30)
    val skipIntroMode = settings.effectiveSkipIntroMode
    var autoSkippedIntroStartSec by remember(stream.id) { mutableStateOf<Double?>(null) }

    LaunchedEffect(stream.id, skipIntroMode, playerState.activeIntroChapter?.startSeconds) {
        val intro = playerState.activeIntroChapter
        if (!isInPip &&
            skipIntroMode == "auto" &&
            intro != null &&
            intro.endSeconds != null &&
            playerState.errorMessage == null &&
            autoSkippedIntroStartSec?.let { abs(it - intro.startSeconds) < 3.0 } != true
        ) {
            autoSkippedIntroStartSec = intro.startSeconds
            controller.playerBackend.skipIntro()
        }
    }

    val shouldShowUpNext = settings.upNextPopupEnabled &&
        selectedMedia?.type == MediaType.SERIES &&
        (playerState.showUpNextPrompt || playerState.isCompleted) &&
        nextEpisode != null &&
        !upNextDismissed &&
        !isInPip
    val latestIsPlaying by rememberUpdatedState(playerState.isPlaying)
    val latestIsCompleted by rememberUpdatedState(playerState.isCompleted)
    LaunchedEffect(stream.id, shouldShowUpNext, settings.autoPlayNextEpisodeEnabled, configuredCountdown) {
        if (shouldShowUpNext) {
            upNextCountdown = configuredCountdown
            if (settings.autoPlayNextEpisodeEnabled) {
                while (upNextCountdown > 0 && !upNextDismissed) {
                    delay(1_000L)
                    if (latestIsPlaying || latestIsCompleted) {
                        upNextCountdown--
                    }
                }
                if (upNextCountdown <= 0 && !upNextDismissed && settings.autoPlayNextEpisodeEnabled) {
                    controller.playNextEpisodeImmediate(currentSeason, currentEpisode)
                }
            }
        }
    }

    // Clear brief double-tap HUD after 900ms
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
        // 1. Hardware Video Surface
        PlatformVideoSurface(
            backend = controller.playerBackend,
            modifier = Modifier.fillMaxSize()
        )

        // 2. Touch Gesture Layer (disabled in PiP)
        if (!isInPip) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(isLocked, settings.mobilePlayerGesturesEnabled) {
                        detectTapGestures(
                            onTap = {
                                osdVisible = !osdVisible
                                lastInteractionTick++
                            },
                            onDoubleTap = { offset ->
                                if (isLocked) return@detectTapGestures
                                val w = size.width.toFloat().coerceAtLeast(1f)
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
                                    else -> {
                                        controller.playerBackend.togglePlayPause()
                                    }
                                }
                            },
                            onPress = {
                                // Restore normal speed when releasing 2x long-press hold
                                if (!isLocked && settings.mobilePlayerGesturesEnabled) {
                                    tryAwaitRelease()
                                    if (isHold2xActive) {
                                        controller.playerBackend.setPlaybackSpeed(speedBeforeHold)
                                        isHold2xActive = false
                                        gestureHudLabel = null
                                    }
                                }
                            },
                            onLongPress = {
                                if (!isLocked && settings.mobilePlayerGesturesEnabled) {
                                    speedBeforeHold = playerState.playbackSpeed
                                    isHold2xActive = true
                                    controller.playerBackend.setPlaybackSpeed(2.0f)
                                    gestureHudIcon = KelpIconType.SPEED
                                    gestureHudLabel = s.playerSpeed2x
                                }
                            }
                        )
                    }
                    .pointerInput(isLocked, settings.mobilePlayerGesturesEnabled) {
                        if (isLocked || !settings.mobilePlayerGesturesEnabled) return@pointerInput
                        var axis = PlayerGestureAxis.NONE
                        var startPosMs = 0L
                        var targetSeekMs = 0L
                        var startVol = 0f
                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

                        detectDragGestures(
                            onDragStart = { startOffset ->
                                axis = PlayerGestureAxis.NONE
                                startPosMs = playerState.positionMs
                                targetSeekMs = startPosMs
                                startVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol.toFloat()
                            },
                            onDrag = { change, dragAmount ->
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                if (axis == PlayerGestureAxis.NONE) {
                                    axis = if (abs(dragAmount.x) > abs(dragAmount.y) * 1.25f) {
                                        PlayerGestureAxis.SEEK
                                    } else if (change.position.x < w * 0.5f) {
                                        PlayerGestureAxis.BRIGHTNESS
                                    } else {
                                        PlayerGestureAxis.VOLUME
                                    }
                                }
                                when (axis) {
                                    PlayerGestureAxis.BRIGHTNESS -> {
                                        brightnessLevel = (brightnessLevel - dragAmount.y / (h * 0.8f)).coerceIn(0.02f, 1.0f)
                                        onSetWindowBrightness(brightnessLevel)
                                        gestureHudIcon = KelpIconType.BRIGHTNESS
                                        gestureHudLabel = s.playerBrightnessOverlay((brightnessLevel * 100f).roundToInt())
                                    }
                                    PlayerGestureAxis.VOLUME -> {
                                        startVol = (startVol - dragAmount.y / (h * 0.8f)).coerceIn(0f, 1f)
                                        val volIdx = (startVol * maxVol).roundToInt().coerceIn(0, maxVol)
                                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volIdx, 0)
                                        gestureHudIcon = if (volIdx == 0) KelpIconType.VOLUME_MUTE else KelpIconType.VOLUME
                                        gestureHudLabel = s.playerVolumeOverlay((startVol * 100f).roundToInt())
                                    }
                                    PlayerGestureAxis.SEEK -> {
                                        val deltaMs = (dragAmount.x / w * 90_000f).toLong()
                                        val dur = playerState.durationMs.coerceAtLeast(1L)
                                        targetSeekMs = (targetSeekMs + deltaMs).coerceIn(0L, dur)
                                        gestureHudIcon = if (targetSeekMs >= startPosMs) KelpIconType.SKIP_FORWARD else KelpIconType.SKIP_BACK
                                        gestureHudLabel = "${formatPlayerTime((targetSeekMs / 1000L).toInt())} / ${formatPlayerTime((dur / 1000L).toInt())}"
                                    }
                                    PlayerGestureAxis.NONE -> {}
                                }
                            },
                            onDragEnd = {
                                if (axis == PlayerGestureAxis.SEEK) {
                                    controller.playerBackend.seekTo(targetSeekMs)
                                }
                                axis = PlayerGestureAxis.NONE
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

        // 3. External Subtitles Overlay
        val activeSub = playerState.activeSubtitleText
        if (!activeSub.isNullOrBlank()) {
            val subFontSize = settings.subtitleFontSizeSp.coerceIn(14, 34)
            val subPadH = settings.subtitlePaddingDp.coerceIn(6, 24).dp
            val subPadV = (settings.subtitlePaddingDp / 2).coerceIn(4, 14).dp
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        horizontal = 28.dp,
                        vertical = if (osdVisible && !isInPip) 118.dp else settings.subtitleBottomOffsetDp.coerceIn(16, 96).dp
                    )
                    .clip(RoundedCornerShape(6.dp))
                    .background(parseHexColorSafe(settings.subtitleBgColorHex, Color.Black).copy(alpha = settings.subtitleBgOpacity.coerceIn(0f, 1f)))
                    .padding(horizontal = subPadH, vertical = subPadV)
            ) {
                Text(
                    text = activeSub,
                    color = parseHexColorSafe(settings.subtitleColorHex, Color.White),
                    fontSize = subFontSize.sp,
                    lineHeight = (subFontSize * settings.subtitleLineHeightMultiplier.coerceIn(1.05f, 1.8f)).sp,
                    fontWeight = if (settings.subtitleFontWeight == "bold") FontWeight.Bold else FontWeight.Normal,
                    textAlign = TextAlign.Center
                )
            }
        }

        // 4. Buffering Indicator (+ live P2P HUD when streaming a BitTorrent source)
        if (playerState.isBuffering && playerState.errorMessage == null) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(42.dp)
                )
                if (p2pState.isActive) {
                    val p2pPercent = (p2pState.bufferProgress * 100f).toInt().coerceIn(0, 100)
                    val hudText = if (!p2pState.statusMessage.isNullOrBlank() && p2pState.peers == 0) {
                        p2pState.statusMessage!!
                    } else {
                        s.p2pBufferingHud(p2pPercent, p2pState.peers, p2pState.formattedSpeed())
                    }
                    Text(
                        text = hudText,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.78f))
                            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // 5. Gesture HUD Pill (Brightness / Volume / Seek / 2x Speed)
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
                Text(
                    text = gestureHudLabel!!,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // 6. Skip Intro / Recap Floating Pill
        val activeIntro = playerState.activeIntroChapter
        val isCurrentIntroDismissed = activeIntro != null &&
            dismissedIntroStartSec?.let { abs(it - activeIntro.startSeconds) < 3.0 } == true
        if (!isInPip && !isLocked && skipIntroMode == "button" && activeIntro != null &&
            activeIntro.endSeconds != null && !isCurrentIntroDismissed && !shouldShowUpNext
        ) {
            val isRecap = activeIntro.title.contains("recap", ignoreCase = true) ||
                activeIntro.title.contains("shrnut", ignoreCase = true) ||
                activeIntro.title.contains("rekapitul", ignoreCase = true)
            MobilePrimaryButton(
                text = if (isRecap) s.playerSkipRecap else s.playerSkipIntro,
                icon = KelpIconType.SKIP_NEXT,
                onClick = {
                    dismissedIntroStartSec = activeIntro.startSeconds
                    controller.playerBackend.skipIntro()
                },
                height = 40.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 20.dp, bottom = if (osdVisible) 132.dp else 28.dp)
            )
        }

        // 7. Up Next Floating Card
        if (shouldShowUpNext && nextEpisode != null) {
            val nxt = nextEpisode!!
            val epTag = "S${nxt.seasonNumber.toString().padStart(2, '0')}E${nxt.episodeNumber.toString().padStart(2, '0')}"
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 0.dp)
                    .padding(bottom = if (osdVisible) 132.dp else 24.dp)
                    .widthIn(min = 280.dp, max = 356.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xF5141414))
                    .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(s.playerNextEpisodeUpper, color = MobilePalette.TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "$epTag  •  ${nxt.episodeTitle ?: nxt.summary.title}",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    MobilePrimaryButton(
                        text = if (settings.autoPlayNextEpisodeEnabled) s.playerNextEpisodeCountdown(upNextCountdown) else s.playerPlay,
                        icon = KelpIconType.PLAY,
                        onClick = { controller.playNextEpisodeImmediate(currentSeason, currentEpisode) },
                        height = 38.dp,
                        modifier = Modifier.weight(1f)
                    )
                    MobileSecondaryButton(
                        text = s.playerOtherStream,
                        onClick = { controller.openNextEpisodeStreamSelection(currentSeason, currentEpisode) },
                        height = 38.dp
                    )
                    MobileSecondaryButton(
                        text = s.commonCancel,
                        onClick = { upNextDismissed = true },
                        height = 38.dp
                    )
                }
            }
        }

        // 8. Touch OSD Overlay (hidden in PiP)
        AnimatedVisibility(
            visible = osdVisible && !isInPip,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            if (isLocked) {
                // Screen Lock mode: only Unlock button visible
                Box(modifier = Modifier.fillMaxSize()) {
                    MobilePrimaryButton(
                        text = s.playerUnlock,
                        icon = KelpIconType.UNLOCK,
                        onClick = { isLocked = false },
                        height = 42.dp,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 24.dp)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Black.copy(alpha = 0.72f),
                                0.28f to Color.Transparent,
                                0.65f to Color.Transparent,
                                1.0f to Color.Black.copy(alpha = 0.90f)
                            )
                        )
                ) {
                    // Top Bar: Back, Title/Episode, PiP, Rotate, Lock
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        PlayerIconCircleButton(
                            icon = KelpIconType.ARROW_LEFT,
                            onClick = { controller.stopPlaybackAndSaveProgress(currentSeason, currentEpisode) }
                        )

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = selectedMedia?.title ?: stream.title,
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val subLine = if (selectedMedia?.type == MediaType.SERIES) {
                                "S$currentSeason, E$currentEpisode  •  ${stream.quality}"
                            } else {
                                listOf(selectedMedia?.year.orEmpty(), stream.resolution, stream.codecs)
                                    .filter { it.isNotBlank() && it != "?" }
                                    .joinToString("  •  ")
                            }
                            if (subLine.isNotBlank()) {
                                Text(
                                    text = subLine,
                                    color = MobilePalette.TextSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (settings.mobilePipEnabled) {
                            PlayerIconCircleButton(icon = KelpIconType.PIP, onClick = onRequestEnterPip)
                        }
                        PlayerIconCircleButton(icon = KelpIconType.ROTATE, onClick = onToggleOrientation)
                        PlayerIconCircleButton(icon = KelpIconType.LOCK, onClick = { isLocked = true })
                    }

                    // Center Transport Controls: -10s, Play/Pause, +10s
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(32.dp)
                    ) {
                        PlayerIconCircleButton(
                            icon = KelpIconType.SKIP_BACK,
                            size = 48.dp,
                            iconSize = 22.dp,
                            onClick = {
                                controller.playerBackend.seekTo((playerState.positionMs - seekStepMs).coerceAtLeast(0L))
                                lastInteractionTick++
                            }
                        )
                        Box(
                            modifier = Modifier
                                .size(62.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                                .clickable {
                                    controller.playerBackend.togglePlayPause()
                                    lastInteractionTick++
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            KelpIcon(
                                icon = if (playerState.isPlaying) KelpIconType.PAUSE else KelpIconType.PLAY,
                                color = Color.Black,
                                size = 26.dp
                            )
                        }
                        PlayerIconCircleButton(
                            icon = KelpIconType.SKIP_FORWARD,
                            size = 48.dp,
                            iconSize = 22.dp,
                            onClick = {
                                controller.playerBackend.seekTo(playerState.positionMs + seekStepMs)
                                lastInteractionTick++
                            }
                        )
                    }

                    // Bottom Timeline + Action Pills
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Interactive Canvas Chapter Timeline
                        MobileChapterTimeline(
                            positionMs = playerState.positionMs,
                            durationMs = playerState.durationMs,
                            chapters = playerState.chapters,
                            onSeekToMs = { target ->
                                controller.playerBackend.seekTo(target)
                                lastInteractionTick++
                            }
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = formatPlayerTime(playerState.positionSeconds),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            val remaining = (playerState.durationSeconds - playerState.positionSeconds).coerceAtLeast(0)
                            Text(
                                text = "-${formatPlayerTime(remaining)}",
                                color = MobilePalette.TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        // Bottom Quick Action Pills
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MobilePill(
                                text = s.playerSpeedChip("${playerState.playbackSpeed}"),
                                selected = playerState.playbackSpeed != 1.0f,
                                icon = KelpIconType.SPEED,
                                onClick = { activeModal = MobilePlayerModal.SPEED }
                            )
                            MobilePill(
                                text = s.playerAudio,
                                selected = false,
                                icon = KelpIconType.AUDIO_WAVE,
                                onClick = { activeModal = MobilePlayerModal.AUDIO }
                            )
                            MobilePill(
                                text = s.playerSubtitles,
                                selected = playerState.selectedSubtitleIndex >= 0,
                                icon = KelpIconType.SUBTITLES,
                                onClick = { activeModal = MobilePlayerModal.SUBTITLES }
                            )
                            if (selectedMedia?.type == MediaType.SERIES && detailState?.episodes?.isNotEmpty() == true) {
                                MobilePill(
                                    text = s.playerEpisodes,
                                    selected = false,
                                    icon = KelpIconType.TIMELINE_LIST,
                                    onClick = { activeModal = MobilePlayerModal.EPISODES }
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            PlayerIconCircleButton(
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

        // 9. Error Overlay
        playerState.errorMessage?.let { err ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.85f))
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    KelpIcon(icon = KelpIconType.WARNING, color = Color.White, size = 32.dp)
                    Text(s.playerPlaybackFailed, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text(err, color = MobilePalette.TextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MobilePrimaryButton(
                            text = s.commonClose,
                            onClick = { controller.stopPlaybackAndSaveProgress(currentSeason, currentEpisode) }
                        )
                    }
                }
            }
        }
    }

    // Player Bottom Sheets (Audio, Subtitles, Speed, Episodes)
    if (activeModal != MobilePlayerModal.NONE) {
        ModalBottomSheet(
            onDismissRequest = { activeModal = MobilePlayerModal.NONE },
            containerColor = MobilePalette.Sheet,
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (activeModal) {
                    MobilePlayerModal.AUDIO -> {
                        Text(s.playerAudioTrack, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        if (playerState.audioTracks.isEmpty()) {
                            Text(s.playerNoMoreAudioTracks, color = MobilePalette.TextSecondary, fontSize = 13.sp)
                        } else {
                            playerState.audioTracks.forEach { track ->
                                MobileSheetActionRow(
                                    title = track.title,
                                    subtitle = listOf(track.language.uppercase(), track.codec, "${track.channels}ch")
                                        .filter { it.isNotBlank() }.joinToString("  •  "),
                                    trailingIcon = if (track.index == playerState.selectedAudioIndex) KelpIconType.CHECK else null,
                                    onClick = {
                                        controller.playerBackend.selectAudioTrack(track.index)
                                        activeModal = MobilePlayerModal.NONE
                                    }
                                )
                            }
                        }
                    }

                    MobilePlayerModal.SUBTITLES -> {
                        Text(s.playerSubtitles, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = s.playerSubDelayTitle(s.settingsSubDelayValue(playerState.subtitleDelayMs)),
                                color = MobilePalette.TextSecondary,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f)
                            )
                            MobilePill(
                                text = "-0,25 s",
                                selected = false,
                                onClick = {
                                    controller.playerBackend.setSubtitleDelayMs(playerState.subtitleDelayMs - 250)
                                }
                            )
                            MobilePill(
                                text = "0 s",
                                selected = playerState.subtitleDelayMs == 0,
                                onClick = {
                                    controller.playerBackend.setSubtitleDelayMs(0)
                                }
                            )
                            MobilePill(
                                text = "+0,25 s",
                                selected = false,
                                onClick = {
                                    controller.playerBackend.setSubtitleDelayMs(playerState.subtitleDelayMs + 250)
                                }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = s.settingsSubEncodingTitle,
                                color = MobilePalette.TextSecondary,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f)
                            )
                            listOf(
                                "auto" to "Auto",
                                "utf-8" to "UTF-8",
                                "windows-1250" to "CP1250",
                                "iso-8859-2" to "Latin-2"
                            ).forEach { (code, shortLabel) ->
                                MobilePill(
                                    text = shortLabel,
                                    selected = settings.subtitleEncoding.equals(code, ignoreCase = true),
                                    onClick = {
                                        controller.updateSettings { it.copy(subtitleEncoding = code) }
                                    }
                                )
                            }
                        }
                        MobileSheetActionRow(
                            title = s.commonOff,
                            trailingIcon = if (playerState.selectedSubtitleIndex < 0) KelpIconType.CHECK else null,
                            onClick = {
                                controller.playerBackend.selectSubtitleTrack(-1)
                                activeModal = MobilePlayerModal.NONE
                            }
                        )
                        playerState.subtitleTracks.forEach { sub ->
                            MobileSheetActionRow(
                                title = sub.title,
                                subtitle = sub.language.uppercase(),
                                trailingIcon = if (sub.index == playerState.selectedSubtitleIndex) KelpIconType.CHECK else null,
                                onClick = {
                                    controller.playerBackend.selectSubtitleTrack(sub.index)
                                    activeModal = MobilePlayerModal.NONE
                                }
                            )
                        }
                    }

                    MobilePlayerModal.SPEED -> {
                        Text(s.playerPlaybackSpeed, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f).forEach { spd ->
                            MobileSheetActionRow(
                                title = if (spd == 1.0f) s.playerSpeedNormal else "${spd}×",
                                trailingIcon = if (abs(playerState.playbackSpeed - spd) < 0.02f) KelpIconType.CHECK else null,
                                onClick = {
                                    controller.playerBackend.setPlaybackSpeed(spd)
                                    activeModal = MobilePlayerModal.NONE
                                }
                            )
                        }
                    }

                    MobilePlayerModal.EPISODES -> {
                        Text(s.playerEpisodesSheetTitle(currentSeason), color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        val eps = detailState?.episodes.orEmpty()
                        LazyColumn(
                            modifier = Modifier.fillMaxHeight(0.55f),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(eps, key = { idx, e -> "pl_ep_${e.episodeNumber}_$idx" }) { _, ep ->
                                MobileSheetActionRow(
                                    title = "${ep.episodeNumber}. ${ep.name}",
                                    subtitle = ep.runtime?.let { s.durationMinutes(it) },
                                    trailingIcon = if (ep.episodeNumber == currentEpisode) KelpIconType.PLAY else null,
                                    onClick = {
                                        activeModal = MobilePlayerModal.NONE
                                        controller.stopPlaybackAndSaveProgress(currentSeason, currentEpisode)
                                        selectedMedia?.let { summary ->
                                            controller.playOfflineOrOpenPicker(summary, currentSeason, ep.episodeNumber)
                                        }
                                    }
                                )
                            }
                        }
                    }

                    MobilePlayerModal.OPTIONS, MobilePlayerModal.NONE -> {}
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun PlayerIconCircleButton(
    icon: KelpIconType,
    onClick: () -> Unit,
    size: androidx.compose.ui.unit.Dp = 38.dp,
    iconSize: androidx.compose.ui.unit.Dp = 18.dp
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.56f))
            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        KelpIcon(icon = icon, color = Color.White, size = iconSize)
    }
}

@Composable
private fun MobileChapterTimeline(
    positionMs: Long,
    durationMs: Long,
    chapters: List<page.kelp.core.player.VideoChapter>,
    onSeekToMs: (Long) -> Unit
) {
    val safeDur = durationMs.coerceAtLeast(1L)
    val fraction = (positionMs.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(safeDur) {
                detectTapGestures { offset ->
                    val ratio = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    onSeekToMs((ratio * safeDur).toLong())
                }
            }
            .pointerInput(safeDur) {
                detectDragGestures { change, _ ->
                    val ratio = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                    onSeekToMs((ratio * safeDur).toLong())
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(16.dp)) {
            val barH = 5.dp.toPx()
            val y = (size.height - barH) / 2f
            val r = CornerRadius(barH / 2f, barH / 2f)

            drawRoundRect(
                color = Color.White.copy(alpha = 0.25f),
                topLeft = Offset(0f, y),
                size = Size(size.width, barH),
                cornerRadius = r
            )
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(0f, y),
                size = Size(size.width * fraction, barH),
                cornerRadius = r
            )

            // Chapter ticks
            val durSec = safeDur / 1000.0
            chapters.forEach { ch ->
                val chFrac = (ch.startSeconds / durSec).toFloat()
                if (chFrac in 0.02f..0.98f) {
                    val x = chFrac * size.width
                    drawRect(
                        color = Color.Black,
                        topLeft = Offset(x - 1.2.dp.toPx(), y),
                        size = Size(2.4.dp.toPx(), barH)
                    )
                }
            }

            // Circular playhead
            drawCircle(
                color = Color.White,
                radius = 7.dp.toPx(),
                center = Offset(size.width * fraction, size.height / 2f)
            )
        }
    }
}
