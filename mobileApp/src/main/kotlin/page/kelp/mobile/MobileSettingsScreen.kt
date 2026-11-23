package page.kelp.mobile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import page.kelp.core.addon.InstalledAddonEntry
import page.kelp.core.model.formatOfflineBytes
import page.kelp.core.sync.SyncConfig
import page.kelp.core.sync.SyncPlatformKind
import page.kelp.core.sync.SyncRunState
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import page.kelp.ui.KelpQrCodeCanvas

enum class MobileSettingsPage(val title: String, val subtitle: String, val icon: KelpIconType) {
    ROOT("Nastavení", "", KelpIconType.SETTINGS),
    SYNC("Synchronizace a zařízení", "QR párování, domácí Wi-Fi i vzdálená šifrovaná schránka", KelpIconType.SYNC),
    ADDONS("Doplňky", "Stremio v3, deklarativní JSON a WebDAV zdroje", KelpIconType.EXTENSION_ADDON),
    PLAYER("Přehrávač", "Gesta, PiP, orientace, Skip Intro a Další díl", KelpIconType.PLAY),
    SUBTITLES("Titulky", "Velikost, barva, podklad a živý náhled", KelpIconType.SUBTITLES),
    OFFLINE("Offline a záloha", "Wi-Fi režim, limity úložiště a export knihovny", KelpIconType.HARD_DRIVE),
    APP("Vzhled a aplikace", "Jazyk katalogu TMDb, velikost písma, historie", KelpIconType.SETTINGS)
}

@Composable
fun MobileSettingsScreen(
    controller: KelpAppController,
    initialPage: MobileSettingsPage = MobileSettingsPage.ROOT,
    onOpenQrScanner: () -> Unit,
    onClose: () -> Unit
) {
    var currentPage by rememberSaveable(initialPage) { mutableStateOf(initialPage) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MobilePalette.Background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f))
                    .clickable {
                        if (currentPage == MobileSettingsPage.ROOT || currentPage == initialPage && initialPage != MobileSettingsPage.ROOT) {
                            onClose()
                        } else {
                            currentPage = MobileSettingsPage.ROOT
                            statusBanner = null
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                KelpIcon(icon = KelpIconType.ARROW_LEFT, color = Color.White, size = 18.dp)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = currentPage.title,
                    color = Color.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold
                )
                if (!statusBanner.isNullOrBlank()) {
                    Text(
                        text = statusBanner!!,
                        color = MobilePalette.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        HorizontalDivider(color = MobilePalette.Divider)

        when (currentPage) {
            MobileSettingsPage.ROOT -> {
                val syncStatus by controller.syncStatus.collectAsState()
                val addons by controller.addonRegistry.installedAddons.collectAsState()
                val storageStats by controller.offlineStorageStats.collectAsState()

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val pages = listOf(
                        MobileSettingsPage.SYNC to syncStatus.statusText,
                        MobileSettingsPage.ADDONS to "Nainstalováno doplňků: ${addons.size}",
                        MobileSettingsPage.PLAYER to MobileSettingsPage.PLAYER.subtitle,
                        MobileSettingsPage.SUBTITLES to MobileSettingsPage.SUBTITLES.subtitle,
                        MobileSettingsPage.OFFLINE to "Offline: ${storageStats.completedCount} (${formatOfflineBytes(storageStats.usedBytes)})",
                        MobileSettingsPage.APP to MobileSettingsPage.APP.subtitle
                    )
                    pages.forEach { (page, sub) ->
                        item(key = "set_${page.name}") {
                            MobileSheetActionRow(
                                title = page.title,
                                subtitle = sub,
                                icon = page.icon,
                                trailingIcon = KelpIconType.CHEVRON_RIGHT,
                                onClick = {
                                    statusBanner = null
                                    currentPage = page
                                }
                            )
                        }
                    }
                }
            }

            MobileSettingsPage.SYNC -> MobileSyncSettingsSection(
                controller = controller,
                onOpenQrScanner = onOpenQrScanner,
                onStatus = { statusBanner = it }
            )

            MobileSettingsPage.ADDONS -> MobileAddonsSettingsSection(
                controller = controller,
                onStatus = { statusBanner = it }
            )

            MobileSettingsPage.PLAYER -> MobilePlayerSettingsSection(controller = controller)

            MobileSettingsPage.SUBTITLES -> MobileSubtitlesSettingsSection(controller = controller)

            MobileSettingsPage.OFFLINE -> MobileOfflineSettingsSection(
                controller = controller,
                onStatus = { statusBanner = it }
            )

            MobileSettingsPage.APP -> MobileAppSettingsSection(
                controller = controller,
                onRestartOnboarding = {
                    onClose()
                    controller.restartOnboarding()
                },
                onStatus = { statusBanner = it }
            )
        }
    }
}

@Composable
private fun MobileSyncSettingsSection(
    controller: KelpAppController,
    onOpenQrScanner: () -> Unit,
    onStatus: (String) -> Unit
) {
    val syncConfig by controller.syncConfig.collectAsState()
    val syncStatus by controller.syncStatus.collectAsState()
    val syncPeers by controller.syncPeers.collectAsState()
    val clipboard = LocalClipboardManager.current

    var manualPairInput by remember { mutableStateOf("") }
    var deviceNameEdit by remember(syncConfig.deviceName) { mutableStateOf(syncConfig.deviceName) }
    var relayUrlEdit by remember(syncConfig.relayBaseUrl) { mutableStateOf(syncConfig.relayBaseUrl) }
    var showAdvanced by remember { mutableStateOf(false) }

    val pairingQrUri = remember(syncConfig.syncKeyBase64Url, syncConfig.relayBaseUrl, syncStatus.lanPort, syncStatus.lanIps) {
        controller.syncCoordinator.buildCurrentPairingQrUri()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Status & Primary Action Card
        item(key = "sync_status_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MobilePalette.Elevated)
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    KelpIcon(icon = KelpIconType.SYNC, color = Color.White, size = 22.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (syncConfig.isConfigured) "Synchronizace aktivní (E2EE)" else "Synchronizace vypnutá",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = syncStatus.statusText,
                            color = MobilePalette.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }

                if (!syncConfig.isConfigured) {
                    Text(
                        text = "Bez účtů a bez hesel. Všechna data jsou šifrována klíčem AES-256-GCM přímo ve vašem zařízení — synchronizuje se přes domácí Wi-Fi i vzdáleně přes slepou šifrovanou schránku.",
                        color = MobilePalette.TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                    MobilePrimaryButton(
                        text = "Naskenovat QR kód z TV / PC",
                        icon = KelpIconType.QR_SCAN,
                        onClick = onOpenQrScanner,
                        modifier = Modifier.fillMaxWidth()
                    )
                    MobileSecondaryButton(
                        text = "Zapnout novou synchronizaci na tomto telefonu",
                        icon = KelpIconType.SYNC,
                        onClick = {
                            controller.syncCoordinator.enableNewSyncGroup()
                            onStatus("Synchronizace zapnuta. Naskenujte QR kód na dalším zařízení nebo vygenerujte 6znakový kód.")
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        MobilePrimaryButton(
                            text = if (syncStatus.runState == SyncRunState.SYNCING) "Synchronizuji…" else "Synchronizovat",
                            icon = KelpIconType.SYNC,
                            onClick = { controller.syncCoordinator.syncNow() },
                            height = 42.dp,
                            modifier = Modifier.weight(1f)
                        )
                        MobileSecondaryButton(
                            text = "Skenovat QR",
                            icon = KelpIconType.QR_SCAN,
                            onClick = onOpenQrScanner,
                            height = 42.dp
                        )
                    }
                }
            }
        }

        // QR Code & 6-Char Short Pairing Code for pairing TV / Desktop
        if (syncConfig.isConfigured && !pairingQrUri.isNullOrBlank()) {
            item(key = "sync_qr_card") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MobilePalette.Card)
                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Připojit Android TV nebo Desktop",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    KelpQrCodeCanvas(content = pairingQrUri, size = 186.dp)

                    val activeCode = syncStatus.activeShortPairCode
                    if (!activeCode.isNullOrBlank()) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("6znakový kód pro TV / PC (platí 5 min):", color = MobilePalette.TextSecondary, fontSize = 12.sp)
                            Text(
                                text = activeCode,
                                color = Color.White,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 4.sp
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        MobilePrimaryButton(
                            text = "Vygenerovat 6znakový kód",
                            icon = KelpIconType.KEY,
                            onClick = {
                                controller.syncCoordinator.generateShortPairCode { _, msg -> onStatus(msg) }
                            },
                            height = 40.dp,
                            modifier = Modifier.weight(1f)
                        )
                        MobileSecondaryButton(
                            text = "Kopírovat klíč",
                            icon = KelpIconType.COPY,
                            onClick = {
                                clipboard.setText(AnnotatedString(syncConfig.syncKeyBase64Url))
                                onStatus("256bitový synchronizační klíč zkopírován do schránky.")
                            },
                            height = 40.dp
                        )
                    }
                }
            }
        }

        // Manual code join box
        item(key = "sync_manual_join") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.05f))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Připojit pomocí kódu z jiného zařízení",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                MobileTextFieldBox(
                    value = manualPairInput,
                    onValueChange = { manualPairInput = it },
                    placeholder = "6znakový kód (např. K7M-4P9) nebo klíč…",
                    trailing = {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.White.copy(alpha = 0.12f))
                                .clickable {
                                    clipboard.getText()?.text?.trim()?.let { manualPairInput = it }
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text("Vložit", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                )
                MobileSecondaryButton(
                    text = "Spárovat pomocí kódu",
                    icon = KelpIconType.LINK,
                    onClick = {
                        controller.syncCoordinator.pairFromQrOrCode(manualPairInput) { ok, msg ->
                            onStatus(msg)
                            if (ok) manualPairInput = ""
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    height = 40.dp
                )
            }
        }

        // Paired Devices List
        if (syncPeers.isNotEmpty()) {
            item(key = "sync_peers_hdr") {
                Text(
                    text = "Spárovaná zařízení (${syncPeers.size})",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            syncPeers.forEach { peer ->
                item(key = "peer_${peer.deviceId}") {
                    val icon = when (peer.platform) {
                        SyncPlatformKind.ANDROID_TV -> KelpIconType.LIVE_TV
                        SyncPlatformKind.ANDROID_MOBILE -> KelpIconType.PHONE
                        SyncPlatformKind.DESKTOP -> KelpIconType.DESKTOP
                    }
                    val statusSub = buildList {
                        add(peer.platform.displayLabel)
                        if (peer.isOnlineOnLan && !peer.lastHost.isNullOrBlank()) {
                            add("Online v LAN (${peer.lastHost})")
                        } else {
                            add("Vzdálené / offline")
                        }
                    }.joinToString("  •  ")
                    MobileSheetActionRow(
                        title = peer.name,
                        subtitle = statusSub,
                        icon = icon,
                        onClick = { controller.syncCoordinator.syncNow() }
                    )
                }
            }
        }

        // Sync Granular Switches
        if (syncConfig.isConfigured) {
            item(key = "sync_toggles") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MobileSwitchRow(
                        title = "Lokální synchronizace v domácí Wi-Fi (LAN)",
                        subtitle = "Okamžitý přenos bez internetu + funkce „Na TV“",
                        checked = syncConfig.lanSyncEnabled,
                        onCheckedChange = { v -> controller.syncCoordinator.updateConfig { it.copy(lanSyncEnabled = v) } }
                    )
                    MobileSwitchRow(
                        title = "Vzdálená šifrovaná synchronizace (Relay)",
                        subtitle = "Synchronizace na mobilních datech a mimo domov",
                        checked = syncConfig.remoteRelayEnabled,
                        onCheckedChange = { v -> controller.syncCoordinator.updateConfig { it.copy(remoteRelayEnabled = v) } }
                    )
                    MobileSwitchRow(
                        title = "Synchronizovat doplňky a přihlašovací údaje",
                        subtitle = "Automaticky přenese nainstalované doplňky mezi zařízeními",
                        checked = syncConfig.syncAddons,
                        onCheckedChange = { v -> controller.syncCoordinator.updateConfig { it.copy(syncAddons = v) } }
                    )
                    MobileSwitchRow(
                        title = "Synchronizovat zdroje Živé TV",
                        subtitle = "Sdílí M3U, Xtream a XMLTV zdroje",
                        checked = syncConfig.syncLiveTv,
                        onCheckedChange = { v -> controller.syncCoordinator.updateConfig { it.copy(syncLiveTv = v) } }
                    )
                    MobileSwitchRow(
                        title = "Synchronizovat sdílená nastavení",
                        subtitle = "Jazyk katalogu, styl titulků, Skip Intro a Další díl",
                        checked = syncConfig.syncSettings,
                        onCheckedChange = { v -> controller.syncCoordinator.updateConfig { it.copy(syncSettings = v) } }
                    )
                }
            }

            // Advanced: device name + custom relay URL + disconnect
            item(key = "sync_advanced") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MobileSheetActionRow(
                        title = if (showAdvanced) "Skrýt pokročilé nastavení" else "Pokročilé (název zařízení, vlastní relay server)",
                        icon = KelpIconType.SLIDERS,
                        onClick = { showAdvanced = !showAdvanced }
                    )
                    if (showAdvanced) {
                        MobileTextFieldBox(
                            value = deviceNameEdit,
                            onValueChange = { deviceNameEdit = it },
                            placeholder = "Název tohoto zařízení"
                        )
                        MobileTextFieldBox(
                            value = relayUrlEdit,
                            onValueChange = { relayUrlEdit = it },
                            placeholder = SyncConfig.DEFAULT_RELAY_BASE_URL
                        )
                        MobileSecondaryButton(
                            text = "Uložit pokročilé nastavení",
                            onClick = {
                                controller.syncCoordinator.updateConfig {
                                    it.copy(
                                        deviceName = deviceNameEdit.trim().ifBlank { it.deviceName },
                                        relayBaseUrl = relayUrlEdit.trim().trimEnd('/').ifBlank { SyncConfig.DEFAULT_RELAY_BASE_URL }
                                    )
                                }
                                onStatus("Pokročilé nastavení synchronizace uloženo.")
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    MobileSecondaryButton(
                        text = "Odpojit toto zařízení od synchronizace",
                        icon = KelpIconType.TRASH,
                        onClick = {
                            controller.syncCoordinator.disconnectSync(clearKey = true)
                            onStatus("Zařízení bylo odpojeno. Lokální knihovna zůstala zachována.")
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun MobileAddonsSettingsSection(
    controller: KelpAppController,
    onStatus: (String) -> Unit
) {
    val addons by controller.addonRegistry.installedAddons.collectAsState()
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var urlInput by remember { mutableStateOf("") }
    var selectedAddon by remember { mutableStateOf<InstalledAddonEntry?>(null) }

    val activeDetail = selectedAddon?.let { sel -> addons.firstOrNull { it.manifest.id == sel.manifest.id } ?: sel }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (activeDetail == null) {
            item(key = "addon_install_box") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MobilePalette.Elevated)
                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Instalovat doplněk z URL", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    MobileTextFieldBox(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        placeholder = "https://…/manifest.json nebo stremio://…",
                        trailing = {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .clickable { clipboard.getText()?.text?.trim()?.let { urlInput = it } }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text("Vložit", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    )
                    MobilePrimaryButton(
                        text = "Nainstalovat doplněk",
                        icon = KelpIconType.PLUS,
                        onClick = {
                            val trimmed = urlInput.trim()
                            if (trimmed.isNotBlank()) {
                                scope.launch {
                                    runCatching {
                                        controller.addonRegistry.installAddonAutoDetectFromUrl(trimmed)
                                    }.onSuccess { installed ->
                                        urlInput = ""
                                        onStatus("Nainstalován doplněk „${installed.manifest.name}“.")
                                    }.onFailure { err ->
                                        onStatus("Chyba instalace: ${err.message}")
                                    }
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        height = 42.dp
                    )
                }
            }

            if (addons.isEmpty()) {
                item(key = "addon_empty") {
                    Text(
                        text = "Zatím nemáte nainstalovaný žádný doplněk.",
                        color = MobilePalette.TextSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            } else {
                addons.forEach { entry ->
                    item(key = "addon_${entry.manifest.id}") {
                        MobileSheetActionRow(
                            title = entry.manifest.name,
                            subtitle = "${entry.manifest.protocolType.name}  •  ${if (entry.enabled) "Zapnuto" else "Vypnuto"}",
                            icon = KelpIconType.EXTENSION_ADDON,
                            trailingIcon = KelpIconType.CHEVRON_RIGHT,
                            onClick = { selectedAddon = entry }
                        )
                    }
                }
            }
        } else {
            item(key = "addon_detail_back") {
                MobileSecondaryButton(
                    text = "Zpět na seznam doplňků",
                    icon = KelpIconType.ARROW_LEFT,
                    onClick = { selectedAddon = null },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item(key = "addon_detail_enable") {
                MobileSwitchRow(
                    title = activeDetail.manifest.name,
                    subtitle = activeDetail.manifest.description.ifBlank { activeDetail.manifest.endpointUrl },
                    checked = activeDetail.enabled,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            controller.addonRegistry.setAddonEnabled(activeDetail.manifest.id, enabled)
                        }
                    }
                )
            }

            if (activeDetail.manifest.authFields.isNotEmpty()) {
                item(key = "addon_auth_fields") {
                    val fieldValues = remember(activeDetail.manifest.id, activeDetail.credentials) {
                        mutableStateOf(activeDetail.credentials)
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.05f))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Přihlašovací údaje", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        activeDetail.manifest.authFields.forEach { field ->
                            val currentVal = fieldValues.value[field.key].orEmpty()
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(field.label, color = MobilePalette.TextSecondary, fontSize = 12.sp)
                                MobileTextFieldBox(
                                    value = currentVal,
                                    onValueChange = { v ->
                                        fieldValues.value = fieldValues.value + (field.key to v)
                                    },
                                    placeholder = field.label,
                                    isSecret = field.isSecret
                                )
                            }
                        }
                        MobilePrimaryButton(
                            text = "Uložit a ověřit přihlášení",
                            icon = KelpIconType.KEY,
                            onClick = {
                                scope.launch {
                                    controller.addonRegistry.saveAddonCredentials(activeDetail.manifest.id, fieldValues.value)
                                    val ok = controller.addonRegistry.authenticateAddon(activeDetail.manifest.id, fieldValues.value)
                                    onStatus(
                                        if (ok) "Přihlášení k doplňku úspěšně ověřeno."
                                        else "Ověření selhalo — zkontrolujte přihlašovací údaje."
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (activeDetail.isAuthenticated) {
                            MobileSecondaryButton(
                                text = "Odhlásit se z doplňku",
                                onClick = {
                                    scope.launch {
                                        controller.addonRegistry.logoutAddon(activeDetail.manifest.id)
                                        onStatus("Odhlášeno z doplňku „${activeDetail.manifest.name}“.")
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            item(key = "addon_uninstall") {
                MobileSecondaryButton(
                    text = "Odinstalovat doplněk",
                    icon = KelpIconType.TRASH,
                    onClick = {
                        scope.launch {
                            controller.addonRegistry.uninstallAddon(activeDetail.manifest.id)
                            onStatus("Doplněk „${activeDetail.manifest.name}“ byl odinstalován.")
                            selectedAddon = null
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun MobilePlayerSettingsSection(controller: KelpAppController) {
    val settings by controller.appSettings.collectAsState()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            MobileSwitchRow(
                title = "Automaticky na šířku při přehrávání",
                subtitle = "Při spuštění filmu nebo epizody otočí obrazovku do landscape",
                checked = settings.mobilePlayerAutoLandscape,
                onCheckedChange = { v -> controller.updateSettings { it.copy(mobilePlayerAutoLandscape = v) } }
            )
        }
        item {
            MobileSwitchRow(
                title = "Dotyková gesta v přehrávači",
                subtitle = "Tah vlevo = jas, tah vpravo = hlasitost, horizontální tah = posun, podržení = 2× rychlost",
                checked = settings.mobilePlayerGesturesEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(mobilePlayerGesturesEnabled = v) } }
            )
        }
        item {
            MobileSwitchRow(
                title = "Obraz v obraze (Picture-in-Picture)",
                subtitle = "Při odchodu z aplikace zmenší video do plovoucího okna",
                checked = settings.mobilePipEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(mobilePipEnabled = v) } }
            )
        }
        item {
            MobileSwitchRow(
                title = "Tlačítko „Přeskočit intro“ (Skip Intro)",
                subtitle = "Zobrazí rychlé přeskočení úvodní znělky a shrnutí u seriálů",
                checked = settings.skipIntroEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(skipIntroEnabled = v) } }
            )
        }
        item {
            MobileSwitchRow(
                title = "Nabídka „Další díl“ (Up Next)",
                subtitle = "Zobrazí v závěru epizody kartu pro přechod na další díl",
                checked = settings.upNextPopupEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(upNextPopupEnabled = v) } }
            )
        }
        item {
            MobileSwitchRow(
                title = "Automatické přehrání dalšího dílu",
                subtitle = "Spustí 12s odpočet a automaticky naváže dalším dílem",
                checked = settings.autoPlayNextEpisodeEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(autoPlayNextEpisodeEnabled = v) } }
            )
        }
        item {
            MobileSwitchRow(
                title = "Auto Frame Rate (AFR)",
                subtitle = "Přizpůsobí obnovovací frekvenci displeje videu (na LTPO telefonech doporučeno vypnout)",
                checked = settings.autoFrameRateEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(autoFrameRateEnabled = v) } }
            )
        }
    }
}

@Composable
private fun MobileSubtitlesSettingsSection(controller: KelpAppController) {
    val settings by controller.appSettings.collectAsState()
    val sizes = listOf(18 to "18 sp", 22 to "22 sp", 26 to "26 sp", 30 to "30 sp")
    val colors = listOf("#FFFFFF" to "Bílá", "#FACC15" to "Žlutá", "#38BDF8" to "Azurová", "#4ADE80" to "Zelená")
    val opacities = listOf(0.0f to "0 %", 0.45f to "45 %", 0.65f to "65 %", 0.90f to "90 %")
    val weights = listOf("normal" to "Normální", "bold" to "Tučné")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Live visual preview box
        item(key = "sub_preview") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MobilePalette.Surface)
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(parseHexColorSafe(settings.subtitleBgColorHex, Color.Black).copy(alpha = settings.subtitleBgOpacity))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "Ukázka zobrazení titulků v KELP",
                        color = parseHexColorSafe(settings.subtitleColorHex, Color.White),
                        fontSize = settings.subtitleFontSizeSp.coerceIn(14, 30).sp,
                        fontWeight = if (settings.subtitleFontWeight == "bold") FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Velikost písma", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    sizes.forEach { (sz, lbl) ->
                        MobilePill(
                            text = lbl,
                            selected = settings.subtitleFontSizeSp == sz,
                            onClick = { controller.updateSettings { it.copy(subtitleFontSizeSp = sz) } }
                        )
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Barva písma", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    colors.forEach { (hex, lbl) ->
                        MobilePill(
                            text = lbl,
                            selected = settings.subtitleColorHex.equals(hex, ignoreCase = true),
                            onClick = { controller.updateSettings { it.copy(subtitleColorHex = hex) } }
                        )
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Průhlednost pozadí", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    opacities.forEach { (op, lbl) ->
                        MobilePill(
                            text = lbl,
                            selected = kotlin.math.abs(settings.subtitleBgOpacity - op) < 0.05f,
                            onClick = { controller.updateSettings { it.copy(subtitleBgOpacity = op) } }
                        )
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Řez písma", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    weights.forEach { (w, lbl) ->
                        MobilePill(
                            text = lbl,
                            selected = settings.subtitleFontWeight == w,
                            onClick = { controller.updateSettings { it.copy(subtitleFontWeight = w) } }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileOfflineSettingsSection(
    controller: KelpAppController,
    onStatus: (String) -> Unit
) {
    val context = LocalContext.current
    val settings by controller.appSettings.collectAsState()
    val stats by controller.offlineStorageStats.collectAsState()

    // Android Storage Access Framework JSON Backup Export & Import
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val payload = controller.storage.exportLibraryBackupJson()
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(payload.toByteArray(Charsets.UTF_8))
                }
                onStatus("Záloha knihovny (JSON) byla úspěšně exportována.")
            }.onFailure { err ->
                onStatus("Export selhal: ${err.message}")
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                if (!raw.isNullOrBlank()) {
                    val res = controller.importLibraryBackupFromJson(raw)
                    if (res != null) {
                        onStatus("Importováno: ${res.collectionsImported} kolekcí, ${res.watchedImported} v historii.")
                    }
                }
            }.onFailure { err ->
                onStatus("Import selhal: ${err.message}")
            }
        }
    }

    val limits = listOf(0 to "Bez limitu", 10 to "10 GB", 25 to "25 GB", 50 to "50 GB")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            MobileSwitchRow(
                title = "Stahovat pouze přes Wi-Fi",
                subtitle = "Chrání mobilní data — při přechodu na 4G/5G automaticky pozastaví frontu",
                checked = settings.mobileDownloadWifiOnly,
                onCheckedChange = { v -> controller.updateSettings { it.copy(mobileDownloadWifiOnly = v) } }
            )
        }
        item {
            MobileSwitchRow(
                title = "Smazat offline kopii po zhlédnutí",
                subtitle = "Po dokončení filmu nebo epizody automaticky uvolní místo v telefonu",
                checked = settings.autoDeleteOfflineAfterWatch,
                onCheckedChange = { v -> controller.updateSettings { it.copy(autoDeleteOfflineAfterWatch = v) } }
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Limit místa pro offline data", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    limits.forEach { (gb, lbl) ->
                        MobilePill(
                            text = lbl,
                            selected = settings.offlineStorageLimitGb == gb,
                            onClick = { controller.updateSettings { it.copy(offlineStorageLimitGb = gb) } }
                        )
                    }
                }
            }
        }
        item {
            MobileSheetActionRow(
                title = "Exportovat zálohu knihovny (JSON)",
                subtitle = "Uloží kolekce a historii do vybraného souboru v telefonu",
                icon = KelpIconType.FILE_JSON,
                trailingText = "Uložit",
                onClick = { exportLauncher.launch("kelp_library_backup.json") }
            )
        }
        item {
            MobileSheetActionRow(
                title = "Importovat zálohu knihovny (JSON)",
                subtitle = "Načte zálohu JSON ze zařízení a sloučí ji do aktivního profilu",
                icon = KelpIconType.DOWNLOAD,
                trailingText = "Vybrat",
                onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
            )
        }
        item {
            MobileSheetActionRow(
                title = "Vyčistit nedokončené soubory (.part)",
                subtitle = "Obsazeno: ${formatOfflineBytes(stats.usedBytes)}  •  Volné: ${formatOfflineBytes(stats.availableBytes)}",
                icon = KelpIconType.TRASH,
                onClick = {
                    val freed = controller.offlineManager.cleanupPartialFiles()
                    onStatus("Uvolněno ${formatOfflineBytes(freed)} dočasných souborů.")
                }
            )
        }
        item {
            MobileSheetActionRow(
                title = "Smazat všechna offline data",
                subtitle = "Odstraní všech ${stats.totalCount} stažených položek z telefonu",
                icon = KelpIconType.TRASH,
                onClick = {
                    controller.offlineManager.deleteAllDownloads()
                    onStatus("Všechny offline soubory byly smazány.")
                }
            )
        }
    }
}

@Composable
private fun MobileAppSettingsSection(
    controller: KelpAppController,
    onRestartOnboarding: () -> Unit,
    onStatus: (String) -> Unit
) {
    val settings by controller.appSettings.collectAsState()
    val languages = listOf("cs-CZ" to "Čeština", "sk-SK" to "Slovenština", "en-US" to "English")
    val fontScales = listOf(85 to "85 %", 100 to "100 %", 115 to "115 %", 130 to "130 %")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Jazyk katalogu (TMDb)", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    languages.forEach { (code, lbl) ->
                        MobilePill(
                            text = lbl,
                            selected = settings.language == code,
                            onClick = {
                                controller.updateSettings { it.copy(language = code) }
                                onStatus("Jazyk katalogu přepnut na $lbl.")
                            }
                        )
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Měřítko písma", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    fontScales.forEach { (pct, lbl) ->
                        MobilePill(
                            text = lbl,
                            selected = settings.fontScalePercent == pct,
                            onClick = { controller.updateSettings { it.copy(fontScalePercent = pct) } }
                        )
                    }
                }
            }
        }
        item {
            MobileSheetActionRow(
                title = "Vymazat historii vyhledávání",
                icon = KelpIconType.TRASH,
                onClick = {
                    controller.clearSearchHistory()
                    onStatus("Historie vyhledávání byla vymazána.")
                }
            )
        }
        item {
            MobileSheetActionRow(
                title = "Vymazat historii sledování",
                icon = KelpIconType.TRASH,
                onClick = {
                    controller.clearWatchedHistory()
                    onStatus("Historie sledování v aktivním profilu byla vymazána.")
                }
            )
        }
        item {
            MobileSheetActionRow(
                title = "Spustit úvodního průvodce",
                subtitle = "Znovu otevře nastavení profilu, jazyka, zdrojů a párování",
                icon = KelpIconType.HOME,
                trailingIcon = KelpIconType.CHEVRON_RIGHT,
                onClick = onRestartOnboarding
            )
        }
    }
}

@Composable
private fun MobileSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = MobilePalette.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = Color.White,
                uncheckedThumbColor = Color(0xFF9E9E9E),
                uncheckedTrackColor = Color(0xFF262626),
                uncheckedBorderColor = Color.White.copy(alpha = 0.22f)
            )
        )
    }
}
