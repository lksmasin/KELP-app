package page.kelp.tv

import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.model.MediaType
import page.kelp.core.player.ExoPlayerSurfaceBackend
import page.kelp.core.player.PlatformVideoSurface
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpIconType

private enum class TvPlayerModal {
    NONE,
    TRACKS,
    CHAPTERS,
    VIDEO_SETTINGS,
    STATS
}

/**
 * Standalone Native Android TV 10-Foot Video Player & OSD.
 * Renders Media3 ExoPlayer directly into a hardware `SurfaceView` with Android 11+ Auto Frame Rate (`Surface.setFrameRate`)
 * and full D-pad remote control navigation (`DPAD_LEFT/RIGHT` seek, `MEDIA_PLAY_PAUSE`, `CAPTIONS`, `INFO`, `BACK`).
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvPlayerScreen(
    controller: KelpAppController,
    stream: ResolvedStream
) {
    val playerState by controller.playerBackend.state.collectAsState()
    val settings by controller.appSettings.collectAsState()
    val selectedMedia by controller.selectedMedia.collectAsState()
    val detail by controller.detailState.collectAsState()

    val isTvEpisode = selectedMedia?.type == MediaType.SERIES
    val currentSeason = detail?.selectedSeason ?: 1
    val currentEpisode = detail?.selectedEpisode ?: 1
    val mainTitle = selectedMedia?.title ?: stream.title

    var osdVisible by remember { mutableStateOf(true) }
    var activeModal by remember { mutableStateOf(TvPlayerModal.NONE) }
    var lastInteractionTick by remember { mutableLongStateOf(0L) }
    val rootFocusRequester = remember { FocusRequester() }

    LaunchedEffect(settings.autoFrameRateEnabled) {
        (controller.playerBackend as? ExoPlayerSurfaceBackend)?.autoFrameRateEnabled = settings.autoFrameRateEnabled
    }

    LaunchedEffect(Unit) {
        runCatching { rootFocusRequester.requestFocus() }
    }

    LaunchedEffect(osdVisible, activeModal, playerState.isPlaying, lastInteractionTick) {
        if (osdVisible && activeModal == TvPlayerModal.NONE && playerState.isPlaying) {
            delay(4500L)
            osdVisible = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) {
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

                when (keyCode) {
                    KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                        if (osdVisible) {
                            osdVisible = false
                        } else {
                            controller.stopPlaybackAndSaveProgress(currentSeason, currentEpisode)
                        }
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        controller.playerBackend.togglePlayPause()
                        osdVisible = true
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        controller.playerBackend.seekTo(playerState.positionMs + 30_000L)
                        osdVisible = true
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        controller.playerBackend.seekTo((playerState.positionMs - 30_000L).coerceAtLeast(0L))
                        osdVisible = true
                        true
                    }
                    KeyEvent.KEYCODE_CAPTIONS -> {
                        osdVisible = true
                        activeModal = TvPlayerModal.TRACKS
                        true
                    }
                    KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_MENU -> {
                        osdVisible = !osdVisible
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (!osdVisible) {
                            controller.playerBackend.seekTo((playerState.positionMs - 10_000L).coerceAtLeast(0L))
                            osdVisible = true
                            true
                        } else false
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (!osdVisible) {
                            controller.playerBackend.seekTo(playerState.positionMs + 10_000L)
                            osdVisible = true
                            true
                        } else false
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (!osdVisible) {
                            if (playerState.activeIntroChapter != null) {
                                controller.playerBackend.skipIntro()
                            } else {
                                osdVisible = true
                            }
                            true
                        } else false
                    }
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (!osdVisible) {
                            osdVisible = true
                            true
                        } else false
                    }
                    else -> false
                }
            }
    ) {
        // 1. Hardware SurfaceView Video Layer
        PlatformVideoSurface(
            backend = controller.playerBackend,
            modifier = Modifier.fillMaxSize()
        )

        // 2. External Subtitle Overlay
        val subtitleText = playerState.activeSubtitleText
        if (!subtitleText.isNullOrBlank()) {
            val subColor = when (settings.subtitleColorHex.uppercase()) {
                "#FACC15", "#FFFF00" -> Color(0xFFFACC15)
                "#38BDF8", "#00FFFF" -> Color(0xFF38BDF8)
                "#4ADE80", "#00FF00" -> Color(0xFF4ADE80)
                else -> Color.White
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        horizontal = 72.dp,
                        vertical = if (osdVisible) 150.dp else settings.subtitleBottomOffsetDp.dp
                    )
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = settings.subtitleBgOpacity.coerceIn(0f, 1f)))
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            ) {
                Text(
                    text = subtitleText,
                    color = subColor,
                    fontSize = settings.subtitleFontSizeSp.coerceIn(18, 42).sp,
                    fontWeight = if (settings.subtitleFontWeight == "bold") FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center
                )
            }
        }

        // 3. Prominent 10-Foot Skip Intro & Up Next Floating Action Prompts
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 48.dp, bottom = if (osdVisible) 185.dp else 52.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (playerState.activeIntroChapter != null) {
                TvActionButton(
                    text = "Přeskočit úvod (OK)",
                    iconType = KelpIconType.SKIP_FORWARD,
                    onClick = { controller.playerBackend.skipIntro() }
                )
            }
            if (playerState.showUpNextPrompt && isTvEpisode) {
                TvActionButton(
                    text = "Další epizoda S${currentSeason.toString().padStart(2, '0')}E${(currentEpisode + 1).toString().padStart(2, '0')}",
                    iconType = KelpIconType.SKIP_NEXT,
                    containerColor = TvPalette.MatchGreen,
                    contentColor = Color.Black,
                    onClick = {
                        controller.stopPlaybackAndSaveProgress(currentSeason, currentEpisode)
                        controller.openStreamSelectModal(currentSeason, currentEpisode + 1)
                    }
                )
            }
        }

        // 4. Full 10-Foot TV Transport OSD
        if (osdVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color(0xD9050508),
                            0.25f to Color.Transparent,
                            0.65f to Color.Transparent,
                            1.0f to Color(0xEB050508)
                        )
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 48.dp, vertical = 28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        TvSecondaryButton(
                            text = "Zpět do detailu",
                            iconType = KelpIconType.ARROW_LEFT,
                            onClick = { controller.stopPlaybackAndSaveProgress(currentSeason, currentEpisode) }
                        )
                        Column {
                            Text(
                                text = mainTitle,
                                color = Color.White,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${stream.sourceAddonName} (${stream.resolution}) • ${controller.playerBackend.backendName}",
                                color = TvPalette.TextSecondary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (settings.autoFrameRateEnabled) {
                            TvSpecPill("AFR 24p AKTIVNÍ", TvPalette.MatchGreen)
                        }
                        TvSpecPill("HW SURFACE", TvPalette.Gold4K)
                        TvSpecPill(settings.hdrToneMappingMode.uppercase(), TvPalette.CyanHdr)
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 48.dp, vertical = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    val durationMs = playerState.durationMs.coerceAtLeast(1L)
                    val progressFraction = (playerState.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = formatTvDurationMs(playerState.positionMs),
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(10.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.22f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(progressFraction)
                                    .background(TvPalette.Crimson)
                            )
                        }
                        Text(
                            text = formatTvDurationMs(playerState.durationMs),
                            color = TvPalette.TextSecondary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            TvActionButton(
                                text = if (playerState.isPlaying) "Pozastavit" else "Přehrát",
                                iconType = if (playerState.isPlaying) KelpIconType.PAUSE else KelpIconType.PLAY,
                                onClick = { controller.playerBackend.togglePlayPause() }
                            )
                            TvSecondaryButton(
                                text = "-10s",
                                iconType = KelpIconType.SKIP_BACK,
                                onClick = {
                                    controller.playerBackend.seekTo((playerState.positionMs - 10_000L).coerceAtLeast(0L))
                                }
                            )
                            TvSecondaryButton(
                                text = "+10s",
                                iconType = KelpIconType.SKIP_FORWARD,
                                onClick = {
                                    controller.playerBackend.seekTo(playerState.positionMs + 10_000L)
                                }
                            )
                            if (isTvEpisode) {
                                TvSecondaryButton(
                                    text = "Další díl",
                                    iconType = KelpIconType.SKIP_NEXT,
                                    onClick = {
                                        controller.stopPlaybackAndSaveProgress(currentSeason, currentEpisode)
                                        controller.openStreamSelectModal(currentSeason, currentEpisode + 1)
                                    }
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TvSecondaryButton(
                                text = "Zvuk a titulky",
                                iconType = KelpIconType.SUBTITLES,
                                isHighlighted = activeModal == TvPlayerModal.TRACKS,
                                onClick = { activeModal = TvPlayerModal.TRACKS }
                            )
                            TvSecondaryButton(
                                text = "Kapitoly (${playerState.chapters.size})",
                                iconType = KelpIconType.CHAPTERS,
                                isHighlighted = activeModal == TvPlayerModal.CHAPTERS,
                                onClick = { activeModal = TvPlayerModal.CHAPTERS }
                            )
                            TvSecondaryButton(
                                text = "Obraz & AFR",
                                iconType = KelpIconType.SLIDERS,
                                isHighlighted = activeModal == TvPlayerModal.VIDEO_SETTINGS,
                                onClick = { activeModal = TvPlayerModal.VIDEO_SETTINGS }
                            )
                            TvSecondaryButton(
                                text = "Statistiky",
                                iconType = KelpIconType.INFO,
                                isHighlighted = activeModal == TvPlayerModal.STATS,
                                onClick = { activeModal = TvPlayerModal.STATS }
                            )
                        }
                    }
                }
            }
        }

        // 5. TV Player Modal Panels (Audio/Subtitles, Chapters, Video Settings, Stats)
        if (activeModal != TvPlayerModal.NONE) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xD9050508))
                    .padding(horizontal = 88.dp, vertical = 48.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(TvPalette.Surface)
                        .border(1.5.dp, TvPalette.Crimson, RoundedCornerShape(20.dp))
                        .padding(28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = when (activeModal) {
                                TvPlayerModal.TRACKS -> "Zvukové stopy a titulky (SRT / VTT / ASS)"
                                TvPlayerModal.CHAPTERS -> "Kapitoly videa"
                                TvPlayerModal.VIDEO_SETTINGS -> "Nastavení obrazu, AFR a titulků"
                                TvPlayerModal.STATS -> "Technické informace o přehrávání"
                                TvPlayerModal.NONE -> ""
                            },
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black
                        )
                        TvSecondaryButton(
                            text = "Zavřít (ZPĚT)",
                            iconType = KelpIconType.CLOSE,
                            onClick = { activeModal = TvPlayerModal.NONE }
                        )
                    }

                    when (activeModal) {
                        TvPlayerModal.TRACKS -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(24.dp)
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Zvukové stopy (${playerState.audioTracks.size})",
                                        color = TvPalette.CrimsonBright,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    LazyColumn(
                                        modifier = Modifier.height(230.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        items(
                                            items = playerState.audioTracks,
                                            key = { "tv_aud_${it.index}" }
                                        ) { track ->
                                            val selected = playerState.selectedAudioIndex == track.index
                                            TvModalOptionRow(
                                                title = track.title,
                                                subtitle = "${track.language.uppercase()} • ${track.codec} • ${track.channels}ch",
                                                selected = selected,
                                                onClick = { controller.playerBackend.selectAudioTrack(track.index) }
                                            )
                                        }
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Titulky (${playerState.subtitleTracks.size})",
                                        color = TvPalette.CrimsonBright,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    LazyColumn(
                                        modifier = Modifier.height(230.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        item(key = "tv_sub_off") {
                                            TvModalOptionRow(
                                                title = "Vypnout titulky",
                                                subtitle = "Bez zobrazení titulků",
                                                selected = playerState.selectedSubtitleIndex < 0,
                                                onClick = { controller.playerBackend.selectSubtitleTrack(-1) }
                                            )
                                        }
                                        items(
                                            items = playerState.subtitleTracks,
                                            key = { "tv_sub_${it.index}_${it.id}" }
                                        ) { sub ->
                                            TvModalOptionRow(
                                                title = sub.title,
                                                subtitle = "${sub.language.uppercase()} • ${sub.format.name}",
                                                selected = playerState.selectedSubtitleIndex == sub.index,
                                                onClick = { controller.playerBackend.selectSubtitleTrack(sub.index) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        TvPlayerModal.CHAPTERS -> {
                            LazyColumn(
                                modifier = Modifier.height(260.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(
                                    items = playerState.chapters,
                                    key = { "tv_chap_${it.startSeconds}" }
                                ) { chap ->
                                    TvModalOptionRow(
                                        title = chap.title.ifBlank { "Kapitola" },
                                        subtitle = "${formatTvDurationMs((chap.startSeconds * 1000).toLong())} – ${formatTvDurationMs(((chap.endSeconds ?: 0.0) * 1000).toLong())}",
                                        selected = false,
                                        onClick = {
                                            controller.playerBackend.seekTo((chap.startSeconds * 1000.0).toLong())
                                            activeModal = TvPlayerModal.NONE
                                        }
                                    )
                                }
                            }
                        }

                        TvPlayerModal.VIDEO_SETTINGS -> {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    TvFilterChipWidget(
                                        label = "Auto Frame Rate (AFR): ${if (settings.autoFrameRateEnabled) "ZAPNUTO" else "VYPNUTO"}",
                                        selected = settings.autoFrameRateEnabled,
                                        onClick = { controller.updateSettings { it.copy(autoFrameRateEnabled = !it.autoFrameRateEnabled) } }
                                    )
                                    TvFilterChipWidget(
                                        label = "Audio Passthrough: ${if (settings.audioPassthroughEnabled) "ZAPNUTO" else "VYPNUTO"}",
                                        selected = settings.audioPassthroughEnabled,
                                        onClick = { controller.updateSettings { it.copy(audioPassthroughEnabled = !it.audioPassthroughEnabled) } }
                                    )
                                    TvFilterChipWidget(
                                        label = "Velikost titulků: ${settings.subtitleFontSizeSp} sp",
                                        selected = true,
                                        onClick = {
                                            val next = if (settings.subtitleFontSizeSp >= 38) 20 else settings.subtitleFontSizeSp + 4
                                            controller.updateSettings { it.copy(subtitleFontSizeSp = next) }
                                        }
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    listOf("auto", "bt.2390", "hable", "reinhard").forEach { mode ->
                                        TvFilterChipWidget(
                                            label = "HDR: $mode",
                                            selected = settings.hdrToneMappingMode == mode,
                                            onClick = { controller.updateSettings { it.copy(hdrToneMappingMode = mode) } }
                                        )
                                    }
                                }
                            }
                        }

                        TvPlayerModal.STATS -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Jádro přehrávače: ${controller.playerBackend.backendName}", color = Color.White, fontSize = 14.sp)
                                Text("Zdroj: ${stream.sourceAddonName} (${stream.title})", color = TvPalette.TextSecondary, fontSize = 13.sp)
                                Text("Pozice: ${formatTvDurationMs(playerState.positionMs)} / ${formatTvDurationMs(playerState.durationMs)}", color = TvPalette.TextSecondary, fontSize = 13.sp)
                                Text("HW Dekodér: ${settings.hwDecMode} • AFR: ${if (settings.autoFrameRateEnabled) "Aktivní (${settings.afrTargetMode})" else "Vypnuto"}", color = TvPalette.MatchGreen, fontSize = 13.sp)
                            }
                        }

                        TvPlayerModal.NONE -> Unit
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvModalOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) TvPalette.Crimson.copy(alpha = 0.24f) else TvPalette.SurfaceElevated,
            focusedContainerColor = TvPalette.Crimson
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                BorderStroke(1.dp, if (selected) TvPalette.Crimson else TvPalette.CardBorder),
                shape = RoundedCornerShape(10.dp)
            ),
            focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = RoundedCornerShape(10.dp))
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = TvPalette.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (selected) {
                Text(
                    text = "AKTIVNÍ",
                    color = TvPalette.MatchGreen,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black
                )
            }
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
