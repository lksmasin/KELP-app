package page.kelp.tv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Switch
import androidx.tv.material3.SwitchDefaults
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import page.kelp.core.addon.InstalledAddonEntry
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import page.kelp.ui.SettingsCategory
import page.kelp.ui.ThemeModeStyle

/**
 * Standalone Native Android TV 10-Foot Two-Pane Settings Screen.
 * Built with `androidx.tv.material3` widgets (`Surface`, `Switch`, `FilterChip`, `Button`)
 * for effortless D-pad configuration of Addons, Player (AFR, Passthrough, HDR), Subtitles, and QR Sync.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvSettingsScreen(
    controller: KelpAppController
) {
    val activeCategory by controller.selectedSettingsCategory.collectAsState()
    val settings by controller.appSettings.collectAsState()
    val addons by controller.addonRegistry.installedAddons.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val qrSession by controller.qrSession.collectAsState()
    val qrStatus by controller.qrSyncStatusMessage.collectAsState()
    val traktStatus by controller.traktStatusMessage.collectAsState()

    var statusBanner by remember { mutableStateOf<String?>(null) }
    var selectedAddonForDetail by remember { mutableStateOf<InstalledAddonEntry?>(null) }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 40.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(26.dp)
    ) {
        // Left Pane: 10 Categories (`androidx.tv.material3.Surface`)
        LazyColumn(
            modifier = Modifier
                .width(300.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(18.dp))
                .background(TvPalette.Surface)
                .border(1.dp, TvPalette.CardBorder, RoundedCornerShape(18.dp)),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(
                items = SettingsCategory.entries,
                key = { "tv_set_cat_${it.name}" }
            ) { category ->
                val isSelected = category == activeCategory
                Surface(
                    onClick = {
                        selectedAddonForDetail = null
                        controller.selectSettingsCategory(category)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (isSelected) TvPalette.Crimson.copy(alpha = 0.24f) else TvPalette.SurfaceElevated,
                        focusedContainerColor = TvPalette.Crimson
                    ),
                    border = ClickableSurfaceDefaults.border(
                        border = Border(
                            BorderStroke(1.dp, if (isSelected) TvPalette.Crimson else TvPalette.CardBorder),
                            shape = RoundedCornerShape(12.dp)
                        ),
                        focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = RoundedCornerShape(12.dp))
                    ),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        KelpIcon(
                            icon = category.iconType,
                            color = if (isSelected) TvPalette.CrimsonBright else TvPalette.TextSecondary,
                            size = 17.dp
                        )
                        Text(
                            text = category.label,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Right Pane: Active Category Content
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(18.dp))
                .background(TvPalette.Surface)
                .border(1.dp, TvPalette.CardBorder, RoundedCornerShape(18.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!statusBanner.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(TvPalette.MatchGreen.copy(alpha = 0.16f))
                        .border(1.dp, TvPalette.MatchGreen.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = statusBanner!!,
                        color = TvPalette.MatchGreen,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            when (activeCategory) {
                SettingsCategory.ADDONS -> {
                    val activeAddonDetail = selectedAddonForDetail?.let { sel ->
                        addons.firstOrNull { it.manifest.id == sel.manifest.id } ?: sel
                    }
                    if (activeAddonDetail != null) {
                        TvAddonDetailAndAuthPane(
                            entry = activeAddonDetail,
                            controller = controller,
                            onStatusMessage = { statusBanner = it },
                            onBack = { selectedAddonForDetail = null }
                        )
                    } else {
                        TvAddonsListPane(
                            addons = addons,
                            controller = controller,
                            onStatusMessage = { statusBanner = it },
                            onSelectAddon = { selectedAddonForDetail = it }
                        )
                    }
                }

                SettingsCategory.PLAYER -> {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            Text("Přehrávač, Auto Frame Rate (AFR) a Zvuk", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                        }
                        item {
                            TvSettingsSwitchRow(
                                title = "Auto Frame Rate (AFR – 24p synchronizace obrazovky)",
                                subtitle = "Automaticky přizpůsobí obnovovací frekvenci TV (Surface.setFrameRate) snímkové frekvenci videa",
                                checked = settings.autoFrameRateEnabled,
                                onToggle = { controller.updateSettings { it.copy(autoFrameRateEnabled = !it.autoFrameRateEnabled) } }
                            )
                        }
                        item {
                            TvSettingsChipSelectorRow(
                                title = "Režim Auto Frame Rate",
                                options = listOf("24p" to "Pouze 24p", "24p_50_60" to "24p + 50/60 Hz", "auto" to "Všechny frekvence"),
                                selectedValue = settings.afrTargetMode,
                                onSelect = { mode -> controller.updateSettings { it.copy(afrTargetMode = mode) } }
                            )
                        }
                        item {
                            TvSettingsChipSelectorRow(
                                title = "Hardwarová akcelerace dekodéru",
                                options = listOf("mediacodec" to "MediaCodec HW", "auto-safe" to "Auto-Safe", "auto" to "Auto", "off" to "Softwarové"),
                                selectedValue = settings.hwDecMode,
                                onSelect = { mode -> controller.updateSettings { it.copy(hwDecMode = mode) } }
                            )
                        }
                        item {
                            TvSettingsSwitchRow(
                                title = "Audio Passthrough (HDMI Bitstream AC3/EAC3/DTS/TrueHD)",
                                subtitle = "Předá komprimovaný prostorový zvuk přímo do AV receiveru / soundbaru",
                                checked = settings.audioPassthroughEnabled,
                                onToggle = { controller.updateSettings { it.copy(audioPassthroughEnabled = !it.audioPassthroughEnabled) } }
                            )
                        }
                        item {
                            TvSettingsChipSelectorRow(
                                title = "HDR Tone Mapping",
                                options = listOf("auto" to "Auto", "bt.2390" to "BT.2390", "hable" to "Hable", "reinhard" to "Reinhard"),
                                selectedValue = settings.hdrToneMappingMode,
                                onSelect = { mode -> controller.updateSettings { it.copy(hdrToneMappingMode = mode) } }
                            )
                        }
                    }
                }

                SettingsCategory.SUBTITLES -> {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            Text("Titulky (SRT / VTT / ASS) a typografie na TV", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                        }
                        item {
                            TvSettingsChipSelectorRow(
                                title = "Velikost písma titulků na TV",
                                options = listOf("20" to "Menší (20)", "24" to "Standardní (24)", "30" to "Velké (30)", "36" to "Extra velké (36)"),
                                selectedValue = settings.subtitleFontSizeSp.toString(),
                                onSelect = { sz -> controller.updateSettings { it.copy(subtitleFontSizeSp = sz.toIntOrNull() ?: 24) } }
                            )
                        }
                        item {
                            TvSettingsChipSelectorRow(
                                title = "Barva titulků",
                                options = listOf("#FFFFFF" to "Bílá", "#FACC15" to "Žlutá", "#38BDF8" to "Azurová", "#4ADE80" to "Zelená"),
                                selectedValue = settings.subtitleColorHex,
                                onSelect = { col -> controller.updateSettings { it.copy(subtitleColorHex = col) } }
                            )
                        }
                        item {
                            TvSettingsChipSelectorRow(
                                title = "Svislý posun titulků od spodního okraje",
                                options = listOf("32" to "Nízko (32 dp)", "48" to "Standardní (48 dp)", "72" to "Výše (72 dp)"),
                                selectedValue = settings.subtitleBottomOffsetDp.toString(),
                                onSelect = { off -> controller.updateSettings { it.copy(subtitleBottomOffsetDp = off.toIntOrNull() ?: 48) } }
                            )
                        }
                    }
                }

                SettingsCategory.APPEARANCE, SettingsCategory.APP -> {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            Text("Aplikace, Vzhled a TV rozhraní", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                        }
                        item {
                            TvSettingsSwitchRow(
                                title = "Nativní Android TV 10-Foot režim",
                                subtitle = "Když vypnete, přepne se rozhraní do dotykového mobilního režimu",
                                checked = settings.tvModeEnabled,
                                onToggle = { controller.updateSettings { it.copy(tvModeEnabled = !it.tvModeEnabled) } }
                            )
                        }
                        item {
                            TvSettingsSwitchRow(
                                title = "Režim Media Center (Kodi / HTPC rozložení)",
                                subtitle = "Alternativní 10-foot obrazovka s vertikálním menu na levé straně",
                                checked = settings.themeMode == ThemeModeStyle.CLASSIC_MC,
                                onToggle = {
                                    val next = if (settings.themeMode == ThemeModeStyle.CLASSIC_MC) ThemeModeStyle.MODERN else ThemeModeStyle.CLASSIC_MC
                                    controller.updateSettings { it.copy(themeMode = next) }
                                }
                            )
                        }
                        item {
                            TvSettingsChipSelectorRow(
                                title = "Měřítko TV rozhraní",
                                options = listOf("90" to "90 %", "100" to "100 %", "110" to "110 %", "120" to "120 %"),
                                selectedValue = settings.uiScalePercent.toString(),
                                onSelect = { sc -> controller.updateSettings { it.copy(uiScalePercent = sc.toIntOrNull() ?: 100) } }
                            )
                        }
                    }
                }

                SettingsCategory.QR_SYNC -> {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(
                            text = "Rychlý přenos nastavení a doplňků do TV (QR Sync)",
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = "Vygenerujte šifrovanou relaci (AES-256-GCM) a naskenujte kód telefonem pro okamžitý import doplňků, přihlášení a účtů bez psaní na dálkovém ovladači.",
                            color = TvPalette.TextSecondary,
                            fontSize = 14.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            TvActionButton(
                                text = "Obnovit párovací QR relaci",
                                iconType = KelpIconType.QR_CODE,
                                onClick = { controller.regenerateQrOnboardingSession() }
                            )
                            TvSecondaryButton(
                                text = "Otestovat E2EE přenos",
                                iconType = KelpIconType.CHECK,
                                onClick = { controller.runSelfTestQrBlindRelaySync() }
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(TvPalette.SurfaceElevated)
                                .border(1.5.dp, TvPalette.Crimson, RoundedCornerShape(14.dp))
                                .padding(20.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Párovací URI relace (E2EE AES-256-GCM):", color = TvPalette.MatchGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text(qrSession.qrUri, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text(qrStatus, color = TvPalette.TextSecondary, fontSize = 12.sp)
                            }
                        }
                    }
                }

                SettingsCategory.TRAKT -> {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        item {
                            Text("Účty, Profily a Trakt.tv synchronizace", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                        }
                        item {
                            Text(
                                text = "Aktivní profil: ${activeProfile.name} • Trakt: ${activeProfile.traktUsername ?: "Nepřipojeno"}",
                                color = TvPalette.MatchGreen,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (!traktStatus.isNullOrBlank()) {
                            item {
                                Text(traktStatus!!, color = TvPalette.Gold4K, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TvActionButton(
                                    text = "Spárovat s Trakt.tv (Device Code)",
                                    iconType = KelpIconType.CLOUD_TRAKT,
                                    onClick = { controller.startTraktDeviceAuth() }
                                )
                                TvSecondaryButton(
                                    text = "Exportovat na Trakt",
                                    iconType = KelpIconType.ARROW_UP,
                                    onClick = { controller.exportHistoryToTrakt() }
                                )
                                TvSecondaryButton(
                                    text = "Importovat z Traktu",
                                    iconType = KelpIconType.ARROW_DOWN,
                                    onClick = { controller.importHistoryFromTrakt() }
                                )
                            }
                        }
                    }
                }

                SettingsCategory.LIVE_TV -> {
                    var m3uUrl by remember { mutableStateOf("") }
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text("Živá TV (M3U8 & XMLTV EPG)", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedTextField(
                                value = m3uUrl,
                                onValueChange = { m3uUrl = it },
                                placeholder = { androidx.compose.material3.Text("https://.../playlist.m3u8") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            TvActionButton(
                                text = "Přidat M3U playlist",
                                iconType = KelpIconType.PLUS,
                                onClick = {
                                    if (m3uUrl.isNotBlank()) {
                                        controller.addLiveTvM3uSource("M3U TV", m3uUrl)
                                        m3uUrl = ""
                                    }
                                }
                            )
                        }
                    }
                }

                SettingsCategory.LOCAL_STORAGE, SettingsCategory.DATA -> {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text("Úložiště, lokální složky a správa dat", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TvSecondaryButton(
                                text = "Vymazat historii hledání",
                                iconType = KelpIconType.TRASH,
                                onClick = { controller.clearSearchHistory() }
                            )
                            TvSecondaryButton(
                                text = "Vymazat zhlédnutou historii",
                                iconType = KelpIconType.TRASH,
                                onClick = { controller.clearWatchedHistory() }
                            )
                            TvSecondaryButton(
                                text = "Obnovit tovární nastavení",
                                iconType = KelpIconType.REFRESH,
                                onClick = { controller.factoryResetToDefaults() }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvAddonsListPane(
    addons: List<InstalledAddonEntry>,
    controller: KelpAppController,
    onStatusMessage: (String) -> Unit,
    onSelectAddon: (InstalledAddonEntry) -> Unit
) {
    var importUrl by remember { mutableStateOf("") }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text(
                text = "Správa doplňků (Původní KELP JSON & Stremio v3)",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Black
            )
            Text(
                text = "Zadejte URL adresu původního KELP JSON doplňku nebo Stremio v3 manifest.json. Pro přihlášení klikněte na nainstalovaný doplněk níže.",
                color = TvPalette.TextSecondary,
                fontSize = 13.sp
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = importUrl,
                    onValueChange = { importUrl = it },
                    placeholder = {
                        androidx.compose.material3.Text("https://.../addon.json nebo manifest.json", color = TvPalette.TextMuted)
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = TvPalette.Crimson,
                        unfocusedBorderColor = TvPalette.CardBorder
                    ),
                    modifier = Modifier.weight(1f)
                )
                TvActionButton(
                    text = "Instalovat z URL",
                    iconType = KelpIconType.PLUS,
                    onClick = {
                        val targetUrl = importUrl.trim()
                        if (targetUrl.isNotBlank()) {
                            controller.scope.launch {
                                runCatching {
                                    controller.addonRegistry.installAddonAutoDetectFromUrl(targetUrl)
                                }.onSuccess { entry ->
                                    onStatusMessage("Doplněk '${entry.manifest.name}' byl nainstalován.")
                                }.onFailure { err ->
                                    onStatusMessage("Chyba instalace: ${err.message}")
                                }
                            }
                            importUrl = ""
                        }
                    }
                )
            }
        }

        items(
            items = addons,
            key = { "tv_addon_entry_${it.manifest.id}" }
        ) { entry ->
            val needsAuth = entry.manifest.authFields.isNotEmpty() && !entry.isAuthenticated
            Surface(
                onClick = { onSelectAddon(entry) },
                modifier = Modifier.fillMaxWidth(),
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = TvPalette.SurfaceElevated,
                    focusedContainerColor = TvPalette.SurfaceFocused
                ),
                border = ClickableSurfaceDefaults.border(
                    border = Border(BorderStroke(1.dp, TvPalette.CardBorder), shape = RoundedCornerShape(14.dp)),
                    focusedBorder = Border(BorderStroke(2.5.dp, TvPalette.Crimson), shape = RoundedCornerShape(14.dp))
                ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = entry.manifest.name,
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "v${entry.manifest.version}",
                                color = TvPalette.TextMuted,
                                fontSize = 12.sp
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(
                                        when {
                                            !entry.enabled -> TvPalette.TextMuted.copy(alpha = 0.25f)
                                            needsAuth -> TvPalette.Gold4K.copy(alpha = 0.22f)
                                            else -> TvPalette.MatchGreen.copy(alpha = 0.22f)
                                        }
                                    )
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = when {
                                        !entry.enabled -> "VYPNUTO"
                                        needsAuth -> "VYŽADUJE PŘIHLÁŠENÍ"
                                        else -> "AKTIVNÍ"
                                    },
                                    color = when {
                                        !entry.enabled -> TvPalette.TextSecondary
                                        needsAuth -> TvPalette.Gold4K
                                        else -> TvPalette.MatchGreen
                                    },
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                        }
                        Text(
                            text = entry.manifest.description,
                            color = TvPalette.TextSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Text(
                        text = "OK Nastavit / Přihlásit",
                        color = TvPalette.CrimsonBright,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun TvAddonDetailAndAuthPane(
    entry: InstalledAddonEntry,
    controller: KelpAppController,
    onStatusMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    val authFields = entry.manifest.authFields
    val credentialValues = remember(entry.manifest.id, entry.credentials) {
        mutableStateMapOf<String, String>().apply {
            putAll(entry.credentials)
        }
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TvSecondaryButton(
                    text = "Zpět na seznam doplňků",
                    iconType = KelpIconType.ARROW_LEFT,
                    onClick = onBack
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvSecondaryButton(
                        text = if (entry.enabled) "Zakázat doplněk" else "Povolit doplněk",
                        iconType = KelpIconType.CHECK,
                        isHighlighted = entry.enabled,
                        onClick = {
                            controller.scope.launch {
                                controller.addonRegistry.setAddonEnabled(entry.manifest.id, !entry.enabled)
                            }
                        }
                    )
                    TvSecondaryButton(
                        text = "Odinstalovat",
                        iconType = KelpIconType.TRASH,
                        onClick = {
                            controller.scope.launch {
                                controller.addonRegistry.uninstallAddon(entry.manifest.id)
                            }
                            onBack()
                        }
                    )
                }
            }
        }

        item {
            Text(entry.manifest.name, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Black)
            Text(entry.manifest.description, color = TvPalette.TextSecondary, fontSize = 13.sp)
        }

        if (authFields.isNotEmpty()) {
            item {
                Text(
                    text = if (entry.isAuthenticated) "Přihlášení k účtu doplňku (Přihlášeno)" else "Přihlášení k účtu doplňku",
                    color = if (entry.isAuthenticated) TvPalette.MatchGreen else TvPalette.Gold4K,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            items(
                items = authFields,
                key = { "tv_auth_field_${it.key}" }
            ) { field ->
                OutlinedTextField(
                    value = credentialValues[field.key].orEmpty(),
                    onValueChange = { credentialValues[field.key] = it },
                    label = { androidx.compose.material3.Text(field.label) },
                    singleLine = true,
                    visualTransformation = if (field.isSecret) PasswordVisualTransformation() else VisualTransformation.None,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = TvPalette.Crimson,
                        unfocusedBorderColor = TvPalette.CardBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvActionButton(
                        text = "Přihlásit a ověřit účet",
                        iconType = KelpIconType.KEY,
                        onClick = {
                            controller.scope.launch {
                                val ok = controller.addonRegistry.authenticateAddon(
                                    entry.manifest.id,
                                    credentialValues.toMap()
                                )
                                onStatusMessage(
                                    if (ok) "Přihlášení k '${entry.manifest.name}' bylo úspěšné."
                                    else "Přihlášení selhalo – zkontrolujte jméno a heslo."
                                )
                            }
                        }
                    )
                    if (entry.isAuthenticated) {
                        TvSecondaryButton(
                            text = "Odhlásit účet",
                            iconType = KelpIconType.CLOSE,
                            onClick = {
                                controller.scope.launch {
                                    controller.addonRegistry.logoutAddon(entry.manifest.id)
                                    onStatusMessage("Účet doplňku byl odhlášen.")
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvSettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        onClick = onToggle,
        modifier = Modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = TvPalette.SurfaceElevated,
            focusedContainerColor = TvPalette.SurfaceFocused
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, TvPalette.CardBorder), shape = RoundedCornerShape(14.dp)),
            focusedBorder = Border(BorderStroke(2.dp, TvPalette.Crimson), shape = RoundedCornerShape(14.dp))
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(subtitle, color = TvPalette.TextSecondary, fontSize = 12.sp)
            }
            Spacer(Modifier.width(16.dp))
            Switch(
                checked = checked,
                onCheckedChange = { onToggle() },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = TvPalette.Crimson
                )
            )
        }
    }
}

@Composable
private fun TvSettingsChipSelectorRow(
    title: String,
    options: List<Pair<String, String>>,
    selectedValue: String,
    onSelect: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(TvPalette.SurfaceElevated)
            .border(1.dp, TvPalette.CardBorder, RoundedCornerShape(14.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(
                items = options,
                key = { "tv_opt_${title}_${it.first}" }
            ) { (value, label) ->
                TvFilterChipWidget(
                    label = label,
                    selected = value == selectedValue,
                    onClick = { onSelect(value) }
                )
            }
        }
    }
}
