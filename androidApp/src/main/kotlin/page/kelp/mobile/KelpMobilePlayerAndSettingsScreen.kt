package page.kelp.mobile

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.media.AudioManager
import android.util.Rational
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import page.kelp.core.addon.InstalledAddonEntry
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.model.MediaType
import page.kelp.core.player.PlatformVideoSurface
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import page.kelp.ui.SettingsCategory
import kotlin.math.roundToInt

/**
 * Native Android Mobile/Tablet Video Player Screen.
 * Supports:
 * - Native `SurfaceView` Media3 ExoPlayer rendering
 * - Touch gestures: single tap OSD toggle, double tap left/right +/- 10s seek,
 *   vertical drag on left side for screen brightness (`Window.attributes.screenBrightness`),
 *   vertical drag on right side for audio volume (`AudioManager.STREAM_MUSIC`)
 * - Native Android Picture-in-Picture (`enterPictureInPictureMode`)
 * - Material 3 `Slider` timeline & `ModalBottomSheet` for Audio/Subtitle track selection.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobilePlayerScreen(
    controller: KelpAppController,
    stream: ResolvedStream
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    val playerState by controller.playerBackend.state.collectAsState()
    val selectedMedia by controller.selectedMedia.collectAsState()
    val detail by controller.detailState.collectAsState()

    val isTvEpisode = selectedMedia?.type == MediaType.SERIES
    val currentSeason = detail?.selectedSeason ?: 1
    val currentEpisode = detail?.selectedEpisode ?: 1
    val mainTitle = selectedMedia?.title ?: stream.title

    var osdVisible by remember { mutableStateOf(true) }
    var showTracksSheet by remember { mutableStateOf(false) }
    var gestureHudText by remember { mutableStateOf<String?>(null) }
    var brightnessLevel by remember {
        mutableFloatStateOf(
            activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: 0.7f
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        osdVisible = !osdVisible
                        gestureHudText = null
                    },
                    onDoubleTap = { offset ->
                        val isRightSide = offset.x > size.width / 2f
                        if (isRightSide) {
                            controller.playerBackend.seekTo(playerState.positionMs + 10_000L)
                            gestureHudText = "Posun +10 s"
                        } else {
                            controller.playerBackend.seekTo((playerState.positionMs - 10_000L).coerceAtLeast(0L))
                            gestureHudText = "Posun -10 s"
                        }
                    }
                )
            }
            .pointerInput(activity, audioManager) {
                var isLeftDrag = true
                detectVerticalDragGestures(
                    onDragStart = { startOffset ->
                        isLeftDrag = startOffset.x < size.width / 2f
                    },
                    onDragEnd = {
                        gestureHudText = null
                    },
                    onVerticalDrag = { _, dragAmount ->
                        val delta = -dragAmount / size.height.coerceAtLeast(1)
                        if (isLeftDrag) {
                            brightnessLevel = (brightnessLevel + delta).coerceIn(0.05f, 1.0f)
                            activity?.window?.let { win ->
                                val lp = win.attributes
                                lp.screenBrightness = brightnessLevel
                                win.attributes = lp
                            }
                            gestureHudText = "Jas: ${(brightnessLevel * 100).roundToInt()} %"
                        } else if (audioManager != null) {
                            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                            val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                            val step = if (delta > 0.02f) 1 else if (delta < -0.02f) -1 else 0
                            val nextVol = (curVol + step).coerceIn(0, maxVol)
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                            val pct = ((nextVol.toFloat() / maxVol.toFloat()) * 100).roundToInt()
                            gestureHudText = "Hlasitost: $pct %"
                        }
                    }
                )
            }
    ) {
        // 1. Hardware SurfaceView Video
        PlatformVideoSurface(
            backend = controller.playerBackend,
            modifier = Modifier.fillMaxSize()
        )

        // 2. Subtitle Overlay
        val subtitleText = playerState.activeSubtitleText
        if (!subtitleText.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = if (osdVisible) 110.dp else 28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xB8000000))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = subtitleText,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            }
        }

        // 3. Touch Gesture Feedback Pill (Brightness / Volume / Double-Tap Seek)
        if (gestureHudText != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xD90B0B0E))
                    .padding(horizontal = 22.dp, vertical = 12.dp)
            ) {
                Text(
                    text = gestureHudText!!,
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Black
                )
            }
        }

        // 4. Floating Skip Intro & Next Episode Buttons
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = if (osdVisible) 130.dp else 28.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (playerState.activeIntroChapter != null) {
                FilledTonalButton(
                    onClick = { controller.playerBackend.skipIntro() },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MobilePalette.Crimson,
                        contentColor = Color.White
                    )
                ) {
                    Text("Přeskočit úvod", fontWeight = FontWeight.Bold)
                }
            }
            if (playerState.showUpNextPrompt && isTvEpisode) {
                FilledTonalButton(
                    onClick = {
                        controller.stopPlaybackAndSaveProgress(currentSeason, currentEpisode)
                        controller.openStreamSelectModal(currentSeason, currentEpisode + 1)
                    },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MobilePalette.MatchGreen,
                        contentColor = Color.Black
                    )
                ) {
                    Text("Další díl", fontWeight = FontWeight.Bold)
                }
            }
        }

        // 5. Mobile Touch OSD Overlay
        if (osdVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x88000000))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        FilledTonalIconButton(
                            onClick = { controller.stopPlaybackAndSaveProgress(currentSeason, currentEpisode) }
                        ) {
                            KelpIcon(icon = KelpIconType.ARROW_LEFT, color = Color.White, size = 18.dp)
                        }
                        Column {
                            Text(
                                text = mainTitle,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${stream.sourceAddonName} • ${stream.resolution}",
                                color = MobilePalette.TextSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = {
                                runCatching {
                                    val params = PictureInPictureParams.Builder()
                                        .setAspectRatio(Rational(16, 9))
                                        .build()
                                    activity?.enterPictureInPictureMode(params)
                                }
                            }
                        ) {
                            Text("PiP", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        FilledTonalButton(onClick = { showTracksSheet = true }) {
                            KelpIcon(icon = KelpIconType.SUBTITLES, color = Color.White, size = 16.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("Stopy", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }

                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(28.dp)
                ) {
                    FilledTonalIconButton(
                        onClick = {
                            controller.playerBackend.seekTo((playerState.positionMs - 10_000L).coerceAtLeast(0L))
                        }
                    ) {
                        KelpIcon(icon = KelpIconType.SKIP_BACK, color = Color.White, size = 22.dp)
                    }

                    Button(
                        onClick = { controller.playerBackend.togglePlayPause() },
                        colors = ButtonDefaults.buttonColors(containerColor = MobilePalette.Crimson),
                        shape = RoundedCornerShape(50)
                    ) {
                        KelpIcon(
                            icon = if (playerState.isPlaying) KelpIconType.PAUSE else KelpIconType.PLAY,
                            color = Color.White,
                            size = 24.dp
                        )
                    }

                    FilledTonalIconButton(
                        onClick = {
                            controller.playerBackend.seekTo(playerState.positionMs + 10_000L)
                        }
                    ) {
                        KelpIcon(icon = KelpIconType.SKIP_FORWARD, color = Color.White, size = 22.dp)
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    val durMs = playerState.durationMs.coerceAtLeast(1L)
                    Slider(
                        value = playerState.positionMs.toFloat().coerceIn(0f, durMs.toFloat()),
                        onValueChange = { controller.playerBackend.seekTo(it.toLong()) },
                        valueRange = 0f..durMs.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = MobilePalette.Crimson,
                            activeTrackColor = MobilePalette.Crimson
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatMobileTimeMs(playerState.positionMs),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = formatMobileTimeMs(playerState.durationMs),
                            color = MobilePalette.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        // 6. Native Material 3 ModalBottomSheet for Audio & Subtitle Tracks
        if (showTracksSheet) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { showTracksSheet = false },
                sheetState = sheetState,
                containerColor = MobilePalette.Surface
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Text("Zvukové stopy", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Black)
                    }
                    items(
                        items = playerState.audioTracks,
                        key = { "mob_aud_${it.index}" }
                    ) { track ->
                        FilterChip(
                            selected = playerState.selectedAudioIndex == track.index,
                            onClick = { controller.playerBackend.selectAudioTrack(track.index) },
                            label = { Text("${track.title} (${track.language.uppercase()})") }
                        )
                    }

                    item {
                        HorizontalDivider(color = MobilePalette.SurfaceVariant)
                        Text("Titulky (SRT / VTT / ASS)", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Black)
                    }

                    item {
                        FilterChip(
                            selected = playerState.selectedSubtitleIndex < 0,
                            onClick = { controller.playerBackend.selectSubtitleTrack(-1) },
                            label = { Text("Vypnout titulky") }
                        )
                    }

                    items(
                        items = playerState.subtitleTracks,
                        key = { "mob_sub_${it.index}_${it.id}" }
                    ) { sub ->
                        FilterChip(
                            selected = playerState.selectedSubtitleIndex == sub.index,
                            onClick = { controller.playerBackend.selectSubtitleTrack(sub.index) },
                            label = { Text("${sub.title} (${sub.language.uppercase()})") }
                        )
                    }

                    item { Spacer(Modifier.height(20.dp)) }
                }
            }
        }
    }
}

/**
 * Native Android Mobile/Tablet Settings Screen using Material 3 `ScrollableTabRow`,
 * `Switch`, `Slider`, `FilterChip`, `OutlinedTextField`, `Button`, and `ModalBottomSheet` for Addon Login.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileSettingsScreen(
    controller: KelpAppController
) {
    val activeCategory by controller.selectedSettingsCategory.collectAsState()
    val settings by controller.appSettings.collectAsState()
    val addons by controller.addonRegistry.installedAddons.collectAsState()
    val qrSession by controller.qrSession.collectAsState()
    val qrStatus by controller.qrSyncStatusMessage.collectAsState()

    val categories = remember { SettingsCategory.entries }
    val selectedCatIdx = categories.indexOf(activeCategory).coerceAtLeast(0)

    var statusBanner by remember { mutableStateOf<String?>(null) }
    var selectedAddonForSheet by remember { mutableStateOf<InstalledAddonEntry?>(null) }
    var importUrl by remember { mutableStateOf("") }
    var importRawJson by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize()) {
        ScrollableTabRow(
            selectedTabIndex = selectedCatIdx,
            containerColor = MobilePalette.Background,
            contentColor = Color.White,
            edgePadding = 12.dp
        ) {
            categories.forEachIndexed { idx, cat ->
                Tab(
                    selected = idx == selectedCatIdx,
                    onClick = { controller.selectSettingsCategory(cat) },
                    text = { Text(cat.label, fontWeight = FontWeight.Bold) }
                )
            }
        }

        if (!statusBanner.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MobilePalette.MatchGreen.copy(alpha = 0.16f))
                    .padding(12.dp)
            ) {
                Text(statusBanner!!, color = MobilePalette.MatchGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            when (activeCategory) {
                SettingsCategory.ADDONS -> {
                    item {
                        Text("Import doplňku (Původní KELP JSON / Stremio v3)", color = Color.White, fontWeight = FontWeight.Black, fontSize = 18.sp)
                    }
                    item {
                        OutlinedTextField(
                            value = importUrl,
                            onValueChange = { importUrl = it },
                            label = { Text("URL doplňku (.json nebo manifest.json)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                val target = importUrl.trim()
                                if (target.isNotBlank()) {
                                    controller.scope.launch {
                                        runCatching {
                                            controller.addonRegistry.installAddonAutoDetectFromUrl(target)
                                        }.onSuccess { entry ->
                                            statusBanner = "Doplněk '${entry.manifest.name}' byl nainstalován."
                                        }.onFailure { err ->
                                            statusBanner = "Chyba instalace: ${err.message}"
                                        }
                                    }
                                    importUrl = ""
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = MobilePalette.Crimson)
                        ) {
                            Text("Nainstalovat z URL (Auto-detekce)", fontWeight = FontWeight.Bold)
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = importRawJson,
                            onValueChange = { importRawJson = it },
                            label = { Text("Nebo vložte cestu k .json souboru či JSON text") },
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                val trimmed = importRawJson.trim()
                                if (trimmed.isNotBlank()) {
                                    controller.scope.launch {
                                        runCatching {
                                            if (trimmed.startsWith("{")) {
                                                controller.addonRegistry.installDeclarativeJsonAddon(trimmed)
                                            } else {
                                                controller.addonRegistry.installKelpJsonAddonFromFile(trimmed)
                                            }
                                        }.onSuccess { entry ->
                                            statusBanner = "KELP JSON doplněk '${entry.manifest.name}' nainstalován."
                                        }.onFailure { err ->
                                            statusBanner = "Chyba: ${err.message}"
                                        }
                                    }
                                    importRawJson = ""
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Nahrát KELP JSON doplněk ze souboru / textu")
                        }
                    }

                    item {
                        HorizontalDivider(color = MobilePalette.SurfaceVariant)
                        Text("Nainstalované doplňky (${addons.size})", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }

                    items(
                        items = addons,
                        key = { "mob_addon_${it.manifest.id}" }
                    ) { entry ->
                        val needsAuth = entry.manifest.authFields.isNotEmpty() && !entry.isAuthenticated
                        OutlinedCard(
                            onClick = { selectedAddonForSheet = entry },
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.outlinedCardColors(containerColor = MobilePalette.Surface)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(entry.manifest.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    Text(
                                        text = when {
                                            !entry.enabled -> "Vypnuto"
                                            needsAuth -> "Vyžaduje přihlášení (klepněte pro přihlášení)"
                                            else -> "Aktivní • v${entry.manifest.version}"
                                        },
                                        color = if (needsAuth) MobilePalette.Gold else MobilePalette.MatchGreen,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Switch(
                                    checked = entry.enabled,
                                    onCheckedChange = { enabled ->
                                        controller.scope.launch {
                                            controller.addonRegistry.setAddonEnabled(entry.manifest.id, enabled)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                SettingsCategory.PLAYER -> {
                    item {
                        Text("Nastavení přehrávače a obrazu", color = Color.White, fontWeight = FontWeight.Black, fontSize = 18.sp)
                    }
                    item {
                        MobileSwitchSettingCard(
                            title = "Auto Frame Rate (AFR)",
                            subtitle = "Přizpůsobení obnovovací frekvence displeje videu",
                            checked = settings.autoFrameRateEnabled,
                            onCheckedChange = { v -> controller.updateSettings { it.copy(autoFrameRateEnabled = v) } }
                        )
                    }
                    item {
                        MobileSwitchSettingCard(
                            title = "Hardwarová akcelerace MediaCodec",
                            subtitle = "Plynulé dekódování HEVC / AV1 na čipsetu",
                            checked = settings.hwAccelerationEnabled,
                            onCheckedChange = { v -> controller.updateSettings { it.copy(hwAccelerationEnabled = v) } }
                        )
                    }
                    item {
                        MobileSwitchSettingCard(
                            title = "Audio Passthrough",
                            subtitle = "Digitální průchod prostorového zvuku",
                            checked = settings.audioPassthroughEnabled,
                            onCheckedChange = { v -> controller.updateSettings { it.copy(audioPassthroughEnabled = v) } }
                        )
                    }
                }

                SettingsCategory.SUBTITLES -> {
                    item {
                        Text("Vzhled a velikost titulků", color = Color.White, fontWeight = FontWeight.Black, fontSize = 18.sp)
                    }
                    item {
                        Text("Velikost písma titulků: ${settings.subtitleFontSizeSp} sp", color = Color.White, fontWeight = FontWeight.Bold)
                        Slider(
                            value = settings.subtitleFontSizeSp.toFloat(),
                            onValueChange = { v -> controller.updateSettings { it.copy(subtitleFontSizeSp = v.roundToInt()) } },
                            valueRange = 16f..42f
                        )
                    }
                }

                SettingsCategory.APPEARANCE, SettingsCategory.APP -> {
                    item {
                        Text("Vzhled a přepnutí do Android TV režimu", color = Color.White, fontWeight = FontWeight.Black, fontSize = 18.sp)
                    }
                    item {
                        MobileSwitchSettingCard(
                            title = "Přepnout do nativního Android TV (10-Foot) rozhraní",
                            subtitle = "Aktivuje samostatné televizní rozhraní ovládané D-padem",
                            checked = settings.tvModeEnabled,
                            onCheckedChange = { v -> controller.updateSettings { it.copy(tvModeEnabled = v) } }
                        )
                    }
                }

                SettingsCategory.QR_SYNC -> {
                    item {
                        Text("Rychlý přenos do Android TV (E2EE QR Sync)", color = Color.White, fontWeight = FontWeight.Black, fontSize = 18.sp)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Vygenerujte šifrovaný balíček nastavení a doplňků pro spárování s televizorem.",
                            color = MobilePalette.TextSecondary,
                            fontSize = 13.sp
                        )
                    }
                    item {
                        Button(
                            onClick = { controller.runSelfTestQrBlindRelaySync() },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = MobilePalette.Crimson)
                        ) {
                            Text("Odeslat nastavení a doplňky do TV", fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(qrSession.qrUri, color = MobilePalette.MatchGreen, fontSize = 12.sp)
                        Text(qrStatus, color = MobilePalette.TextSecondary, fontSize = 12.sp)
                    }
                }

                else -> {
                    item {
                        Text(activeCategory.label, color = Color.White, fontWeight = FontWeight.Black, fontSize = 18.sp)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = { controller.clearSearchHistory() }) {
                                Text("Smazat hledání")
                            }
                            OutlinedButton(onClick = { controller.clearWatchedHistory() }) {
                                Text("Smazat historii")
                            }
                        }
                    }
                }
            }
        }
    }

    // Native Material 3 ModalBottomSheet for Addon Detail & Credentials Login
    val addonSheetTarget = selectedAddonForSheet?.let { sel ->
        addons.firstOrNull { it.manifest.id == sel.manifest.id } ?: sel
    }
    if (addonSheetTarget != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val authFields = addonSheetTarget.manifest.authFields
        val creds = remember(addonSheetTarget.manifest.id, addonSheetTarget.credentials) {
            mutableStateMapOf<String, String>().apply { putAll(addonSheetTarget.credentials) }
        }

        ModalBottomSheet(
            onDismissRequest = { selectedAddonForSheet = null },
            sheetState = sheetState,
            containerColor = MobilePalette.Surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(addonSheetTarget.manifest.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black)
                Text(addonSheetTarget.manifest.description, color = MobilePalette.TextSecondary, fontSize = 13.sp)

                if (authFields.isNotEmpty()) {
                    HorizontalDivider(color = MobilePalette.SurfaceVariant)
                    Text(
                        text = if (addonSheetTarget.isAuthenticated) "Účet je přihlášen" else "Přihlášení k doplňku",
                        color = if (addonSheetTarget.isAuthenticated) MobilePalette.MatchGreen else MobilePalette.Gold,
                        fontWeight = FontWeight.Bold
                    )

                    authFields.forEach { field ->
                        OutlinedTextField(
                            value = creds[field.key].orEmpty(),
                            onValueChange = { creds[field.key] = it },
                            label = { Text(field.label) },
                            singleLine = true,
                            visualTransformation = if (field.isSecret) PasswordVisualTransformation() else VisualTransformation.None,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                controller.scope.launch {
                                    val ok = controller.addonRegistry.authenticateAddon(
                                        addonSheetTarget.manifest.id,
                                        creds.toMap()
                                    )
                                    statusBanner = if (ok) "Přihlášení úspěšné." else "Přihlášení selhalo."
                                }
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = MobilePalette.Crimson)
                        ) {
                            Text("Přihlásit účet", fontWeight = FontWeight.Bold)
                        }
                        if (addonSheetTarget.isAuthenticated) {
                            OutlinedButton(
                                onClick = {
                                    controller.scope.launch {
                                        controller.addonRegistry.logoutAddon(addonSheetTarget.manifest.id)
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Odhlásit")
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        controller.scope.launch {
                            controller.addonRegistry.uninstallAddon(addonSheetTarget.manifest.id)
                        }
                        selectedAddonForSheet = null
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Odinstalovat doplněk")
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun MobileSwitchSettingCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    OutlinedCard(
        onClick = { onCheckedChange(!checked) },
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MobilePalette.Surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(subtitle, color = MobilePalette.TextSecondary, fontSize = 12.sp)
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

private fun formatMobileTimeMs(ms: Long): String {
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
