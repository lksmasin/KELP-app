package page.kelp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.platform.currentClockHmString
import page.kelp.core.player.PlatformVideoSurface

private enum class ActiveOsdModal {
    NONE,
    TRACK_PICKER,
    CHAPTERS,
    STREAM_INFO
}

/**
 * KelpPlayerScreen & TransportOsd ported from `puvodni/lib/player/player_screen.dart`,
 * `transport_osd.dart`, `track_picker_osd.dart`, and `up_next_osd.dart` with vector icons.
 */
@Composable
fun KelpPlayerScreen(
    controller: KelpAppController,
    media: MediaSummary,
    stream: ResolvedStream
) {
    val playerState by controller.playerBackend.state.collectAsState()
    val detailState by controller.detailState.collectAsState()
    val settings by controller.appSettings.collectAsState()

    var activeModal by remember { mutableStateOf(ActiveOsdModal.NONE) }
    var aspectModeIndex by remember { mutableStateOf(0) }
    val aspectModes = listOf("Přizpůsobit", "Vyplnit", "16:9", "21:9")

    val season = detailState?.selectedSeason ?: 1
    val episode = detailState?.selectedEpisode ?: 1
    val remainingSec = (playerState.durationSeconds - playerState.positionSeconds).coerceAtLeast(0).toLong()
    val nowTimeText = currentClockHmString(0L)
    val endsAtTimeText = currentClockHmString(remainingSec)
    val progressFraction = if (playerState.durationMs > 0L) {
        (playerState.positionMs.toFloat() / playerState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val subTextColor = remember(settings.subtitleColorHex) {
        when (settings.subtitleColorHex.uppercase()) {
            "#FFFF00" -> Color(0xFFFFEA00)
            "#00FFFF" -> Color(0xFF00E5FF)
            "#4ADE80" -> Color(0xFF4ADE80)
            "#F472B6" -> Color(0xFFF472B6)
            else -> Color.White
        }
    }
    val subWeight = remember(settings.subtitleFontWeight) {
        when (settings.subtitleFontWeight.lowercase()) {
            "normal" -> FontWeight.Normal
            "extrabold" -> FontWeight.Black
            else -> FontWeight.Bold
        }
    }
    val subAlign = remember(settings.subtitleTextAlign) {
        when (settings.subtitleTextAlign.lowercase()) {
            "left" -> TextAlign.Start
            "right" -> TextAlign.End
            else -> TextAlign.Center
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Native Video Surface (ExoPlayer SurfaceView on Android/TV, libmpv JNA on Desktop)
        PlatformVideoSurface(
            backend = controller.playerBackend,
            modifier = Modifier.fillMaxSize()
        )

        // Active External/Internal Subtitle Overlay respecting all Subtitle Settings
        playerState.activeSubtitleText?.let { cueText ->
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = (settings.subtitleBottomOffsetDp + 110).dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = settings.subtitleBgOpacity))
                    .padding(
                        horizontal = (settings.subtitlePaddingDp + 8).dp,
                        vertical = (settings.subtitlePaddingDp / 2 + 4).dp
                    )
            ) {
                Text(
                    text = cueText,
                    color = subTextColor,
                    fontSize = settings.subtitleFontSizeSp.sp,
                    fontWeight = subWeight,
                    textAlign = subAlign,
                    letterSpacing = settings.subtitleLetterSpacingSp.sp,
                    lineHeight = (settings.subtitleFontSizeSp * settings.subtitleLineHeightMultiplier).sp
                )
            }
        }

        // Top OSD Bar (Back button, ClearLogo/Title + SxxEyy on left; Clock + "Končí v HH:mm" on right)
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(CinemaBlack.copy(alpha = 0.88f), Color.Transparent)
                    )
                )
                .padding(horizontal = 36.dp, vertical = 22.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                KelpSecondaryButton(
                    text = "Zpět",
                    leadingIcon = KelpIconType.ARROW_LEFT,
                    onClick = { controller.stopPlaybackAndSaveProgress(season, episode) }
                )
                Column {
                    Text(
                        text = media.title,
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    val subLabel = if (media.type == MediaType.SERIES) {
                        "S${season.toString().padStart(2, '0')}E${episode.toString().padStart(2, '0')}  •  ${stream.resolution} ${stream.quality}"
                    } else {
                        "${media.year}  •  ${stream.resolution} ${stream.quality}"
                    }
                    Text(
                        text = subLabel,
                        color = CinemaTextSecondary,
                        fontSize = 13.sp
                    )
                }
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = nowTimeText,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Končí v $endsAtTimeText",
                    color = CinemaTextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Floating "Přeskočit úvod" (Skip Intro) Overlay Button
        if (playerState.activeIntroChapter != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 40.dp, bottom = 158.dp)
            ) {
                KelpWhitePillButton(
                    text = "Přeskočit úvod",
                    leadingIcon = KelpIconType.SKIP_NEXT,
                    onClick = { controller.playerBackend.skipIntro() }
                )
            }
        }

        // Floating UpNextOsd Card (ported from `puvodni/lib/player/osd/up_next_osd.dart`)
        if (playerState.showUpNextPrompt) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 40.dp, bottom = 158.dp)
                    .width(340.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(CinemaSettingsPane.copy(alpha = 0.96f))
                    .border(1.5.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "DALŠÍ EPIZODA ZA ${playerState.upNextCountdownSeconds} S",
                    color = CinemaTextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.2.sp
                )
                Text(
                    text = "${media.title} • S${season.toString().padStart(2, '0')}E${(episode + 1).toString().padStart(2, '0')}",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KelpWhitePillButton(
                        text = "Přehrát hned",
                        leadingIcon = KelpIconType.PLAY,
                        onClick = {
                            controller.stopPlaybackAndSaveProgress(season, episode)
                            controller.openMediaDetail(
                                summary = media,
                                season = season,
                                episode = episode + 1,
                                autoOpenStreamDialog = true
                            )
                        }
                    )
                }
            }
        }

        // Bottom Transport OSD Bar (ported from `puvodni/lib/player/osd/transport_osd.dart`)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, CinemaBlack.copy(alpha = 0.92f), CinemaBlack)
                    )
                )
                .padding(horizontal = 36.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Seek Bar Row with Elapsed & Remaining Time
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = formatDurationHms(playerState.positionSeconds.toLong()),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.White.copy(alpha = 0.22f))
                        .clickable {
                            val jumpMs = (playerState.positionMs + 60_000L).coerceAtMost(playerState.durationMs)
                            controller.playerBackend.seekTo(jumpMs)
                        }
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progressFraction.coerceIn(0.02f, 1f))
                            .height(8.dp)
                            .background(CinemaRed)
                    )
                }

                Text(
                    text = "-${formatDurationHms(remainingSec)}",
                    color = CinemaTextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            // Transport Controls & OSD Panel Buttons with vector icons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left: Playback Transport Buttons
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    KelpSecondaryButton(
                        text = "-10s",
                        leadingIcon = KelpIconType.SKIP_BACK,
                        onClick = {
                            controller.playerBackend.seekTo((playerState.positionMs - 10_000L).coerceAtLeast(0L))
                        }
                    )
                    KelpWhitePillButton(
                        text = if (playerState.isPlaying) "Pauza" else "Přehrát",
                        leadingIcon = if (playerState.isPlaying) KelpIconType.PAUSE else KelpIconType.PLAY,
                        onClick = { controller.playerBackend.togglePlayPause() }
                    )
                    KelpSecondaryButton(
                        text = "+30s",
                        leadingIcon = KelpIconType.SKIP_FORWARD,
                        onClick = {
                            controller.playerBackend.seekTo(playerState.positionMs + 30_000L)
                        }
                    )
                    if (media.type == MediaType.SERIES) {
                        KelpSecondaryButton(
                            text = "Další epizoda",
                            leadingIcon = KelpIconType.SKIP_NEXT,
                            onClick = {
                                controller.playerBackend.seekTo(3_430_000L)
                            }
                        )
                    }
                }

                // Right: OSD Panels (Zvuk a titulky, Kapitoly, Informace, Formát obrazu)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    KelpSecondaryButton(
                        text = "Zvuk a titulky",
                        leadingIcon = KelpIconType.SUBTITLES,
                        selected = activeModal == ActiveOsdModal.TRACK_PICKER,
                        onClick = {
                            activeModal = if (activeModal == ActiveOsdModal.TRACK_PICKER) ActiveOsdModal.NONE else ActiveOsdModal.TRACK_PICKER
                        }
                    )
                    KelpSecondaryButton(
                        text = "Kapitoly (${playerState.chapters.size})",
                        leadingIcon = KelpIconType.CHAPTERS,
                        selected = activeModal == ActiveOsdModal.CHAPTERS,
                        onClick = {
                            activeModal = if (activeModal == ActiveOsdModal.CHAPTERS) ActiveOsdModal.NONE else ActiveOsdModal.CHAPTERS
                        }
                    )
                    KelpSecondaryButton(
                        text = "Informace",
                        leadingIcon = KelpIconType.INFO,
                        selected = activeModal == ActiveOsdModal.STREAM_INFO,
                        onClick = {
                            activeModal = if (activeModal == ActiveOsdModal.STREAM_INFO) ActiveOsdModal.NONE else ActiveOsdModal.STREAM_INFO
                        }
                    )
                    KelpSecondaryButton(
                        text = aspectModes[aspectModeIndex],
                        leadingIcon = KelpIconType.ASPECT_RATIO,
                        onClick = {
                            aspectModeIndex = (aspectModeIndex + 1) % aspectModes.size
                        }
                    )
                }
            }
        }

        // OSD Modal Panels (TrackPickerOsd / Chapters / Technical Info)
        when (activeModal) {
            ActiveOsdModal.TRACK_PICKER -> {
                TrackPickerOsdModal(
                    audioTracks = playerState.audioTracks,
                    selectedAudioIndex = playerState.selectedAudioIndex,
                    subtitleTracks = playerState.subtitleTracks,
                    selectedSubtitleIndex = playerState.selectedSubtitleIndex,
                    onSelectAudio = { controller.playerBackend.selectAudioTrack(it) },
                    onSelectSubtitle = { controller.playerBackend.selectSubtitleTrack(it ?: -1) },
                    onClose = { activeModal = ActiveOsdModal.NONE }
                )
            }

            ActiveOsdModal.CHAPTERS -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.65f))
                        .clickable { activeModal = ActiveOsdModal.NONE },
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .width(460.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(CinemaSettingsPane)
                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
                            .clickable(enabled = false) {}
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Kapitoly videa", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            KelpSecondaryButton(
                                text = "Zavřít",
                                leadingIcon = KelpIconType.CLOSE,
                                onClick = { activeModal = ActiveOsdModal.NONE }
                            )
                        }
                        playerState.chapters.forEach { ch ->
                            val endSec = (ch.endSeconds ?: ch.startSeconds).toLong()
                            KelpSecondaryButton(
                                text = "${ch.title}  (${formatDurationHms(ch.startSeconds.toLong())} – ${formatDurationHms(endSec)})",
                                leadingIcon = KelpIconType.PLAY,
                                onClick = {
                                    controller.playerBackend.seekTo((ch.startSeconds * 1000.0).toLong())
                                    activeModal = ActiveOsdModal.NONE
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            ActiveOsdModal.STREAM_INFO -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.65f))
                        .clickable { activeModal = ActiveOsdModal.NONE },
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .width(520.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(CinemaSettingsPane)
                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
                            .clickable(enabled = false) {}
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Technické informace o streamu", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            KelpSecondaryButton(
                                text = "Zavřít",
                                leadingIcon = KelpIconType.CLOSE,
                                onClick = { activeModal = ActiveOsdModal.NONE }
                            )
                        }
                        Text("Přehrávač: ${controller.playerBackend.backendName}", color = Color.White, fontSize = 14.sp)
                        Text("Název souboru: ${stream.title}", color = CinemaTextSecondary, fontSize = 13.sp)
                        Text("Zdrojový doplněk: ${stream.sourceAddonName}", color = CinemaTextSecondary, fontSize = 13.sp)
                        Text("Rozlišení a kvalita: ${stream.resolution} • ${stream.quality}", color = CinemaTextSecondary, fontSize = 13.sp)
                        Text("Kodeky: ${stream.codecs.ifBlank { "HEVC / AAC" }}", color = CinemaTextSecondary, fontSize = 13.sp)
                        Text("Jazyk: ${stream.language} • Velikost: ${stream.sizeLabel}", color = CinemaTextSecondary, fontSize = 13.sp)
                    }
                }
            }

            ActiveOsdModal.NONE -> Unit
        }
    }
}

/**
 * TrackPickerOsdModal ported from `puvodni/lib/player/osd/track_picker_osd.dart`
 * Side-by-side Audio & Subtitle track columns.
 */
@Composable
private fun TrackPickerOsdModal(
    audioTracks: List<page.kelp.core.player.AudioTrackInfo>,
    selectedAudioIndex: Int,
    subtitleTracks: List<page.kelp.core.player.SubtitleTrackInfo>,
    selectedSubtitleIndex: Int?,
    onSelectAudio: (Int) -> Unit,
    onSelectSubtitle: (Int?) -> Unit,
    onClose: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.76f))
            .clickable { onClose() },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(680.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(CinemaSettingsPane)
                .border(1.5.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(20.dp))
                .clickable(enabled = false) {}
                .padding(26.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Zvuk a titulky",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                KelpSecondaryButton(
                    text = "Zavřít",
                    leadingIcon = KelpIconType.CLOSE,
                    onClick = onClose
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                // Left Column: Audio Tracks
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        KelpIcon(KelpIconType.AUDIO_WAVE, color = CinemaRed, size = 16.dp)
                        Text(
                            text = "ZVUKOVÁ STOPA",
                            color = CinemaTextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.2.sp
                        )
                    }
                    audioTracks.forEach { track ->
                        val active = track.index == selectedAudioIndex
                        TrackOptionItem(
                            label = "${track.title} (${track.language.uppercase()})",
                            subLabel = "${track.codec} • ${track.channels}ch",
                            selected = active,
                            onClick = { onSelectAudio(track.index) }
                        )
                    }
                }

                // Right Column: Subtitle Tracks (Internal + External SRT/VTT/ASS)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        KelpIcon(KelpIconType.SUBTITLES, color = CinemaRed, size = 16.dp)
                        Text(
                            text = "TITULKY (SRT / VTT / ASS)",
                            color = CinemaTextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.2.sp
                        )
                    }
                    TrackOptionItem(
                        label = "Vypnuto",
                        subLabel = "Skrýt titulky",
                        selected = selectedSubtitleIndex == null,
                        onClick = { onSelectSubtitle(null) }
                    )
                    subtitleTracks.forEach { sub ->
                        val active = sub.index == selectedSubtitleIndex
                        TrackOptionItem(
                            label = sub.title,
                            subLabel = "${sub.language.uppercase()} • ${if (sub.isExternal) "Externí (${sub.format.name})" else "Interní"}",
                            selected = active,
                            onClick = { onSelectSubtitle(sub.index) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackOptionItem(
    label: String,
    subLabel: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    isFocused -> Color.White
                    selected -> Color.White.copy(alpha = 0.14f)
                    else -> CinemaSurface
                }
            )
            .border(
                width = 1.dp,
                color = if (isFocused) Color.White else if (selected) CinemaRed else Color.White.copy(alpha = 0.08f),
                shape = RoundedCornerShape(10.dp)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(
                text = label,
                color = if (isFocused) CinemaBlack else Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            Text(
                text = subLabel,
                color = if (isFocused) CinemaBlack.copy(alpha = 0.7f) else CinemaTextSecondary,
                fontSize = 11.sp
            )
        }
        if (selected) {
            KelpIcon(
                icon = KelpIconType.CHECK,
                color = if (isFocused) CinemaBlack else CinemaRed,
                size = 16.dp
            )
        }
    }
}

private fun formatDurationHms(totalSeconds: Long): String {
    val sec = totalSeconds.coerceAtLeast(0L)
    val h = sec / 3600L
    val m = (sec % 3600L) / 60L
    val s = sec % 60L
    return if (h > 0L) {
        "${h}:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    } else {
        "${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    }
}
