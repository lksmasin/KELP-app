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
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.KelpLanguage
import page.kelp.core.i18n.KelpStrings
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.model.formatOfflineBytes
import page.kelp.core.sync.SyncConfig
import page.kelp.core.sync.SyncPlatformKind
import page.kelp.core.sync.SyncRunState
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import page.kelp.ui.KelpQrCodeCanvas

enum class MobileSettingsPage(val icon: KelpIconType) {
    ROOT(KelpIconType.SETTINGS),
    SYNC(KelpIconType.SYNC),
    ADDONS(KelpIconType.EXTENSION_ADDON),
    PLAYER(KelpIconType.PLAY),
    SUBTITLES(KelpIconType.SUBTITLES),
    OFFLINE(KelpIconType.HARD_DRIVE),
    APP(KelpIconType.SETTINGS);

    fun localizedTitle(s: KelpStrings): String = when (this) {
        ROOT -> s.settingsTitle
        SYNC -> s.settingsCatSyncAndDevices
        ADDONS -> s.settingsCatAddons
        PLAYER -> s.settingsCatPlayer
        SUBTITLES -> s.settingsCatSubtitles
        OFFLINE -> s.settingsCatOfflineBackup
        APP -> s.settingsCatAppearanceApp
    }

    fun localizedSubtitle(s: KelpStrings): String = when (this) {
        ROOT -> ""
        SYNC -> s.settingsHubSyncDesc
        ADDONS -> s.settingsHubAddonsDesc
        PLAYER -> s.settingsHubPlayerDesc
        SUBTITLES -> s.settingsHubSubtitlesDesc
        OFFLINE -> s.settingsHubOfflineDesc
        APP -> s.settingsHubAppDesc
    }
}

@Composable
fun MobileSettingsScreen(
    controller: KelpAppController,
    initialPage: MobileSettingsPage = MobileSettingsPage.ROOT,
    onOpenQrScanner: () -> Unit,
    onClose: () -> Unit
) {
    val s = LocalKelpStrings.current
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
                    text = currentPage.localizedTitle(s),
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
                        MobileSettingsPage.ADDONS to s.settingsSummaryAddons(addons.size),
                        MobileSettingsPage.PLAYER to MobileSettingsPage.PLAYER.localizedSubtitle(s),
                        MobileSettingsPage.SUBTITLES to MobileSettingsPage.SUBTITLES.localizedSubtitle(s),
                        MobileSettingsPage.OFFLINE to s.offlineCompactStats(storageStats.completedCount, formatOfflineBytes(storageStats.usedBytes)),
                        MobileSettingsPage.APP to MobileSettingsPage.APP.localizedSubtitle(s)
                    )
                    pages.forEach { (page, sub) ->
                        item(key = "set_${page.name}") {
                            MobileSheetActionRow(
                                title = page.localizedTitle(s),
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
    val s = LocalKelpStrings.current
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
                            text = if (syncConfig.isConfigured) s.syncActiveE2ee else s.syncDisabled,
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
                        text = s.syncMobileIntroDesc,
                        color = MobilePalette.TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                    MobilePrimaryButton(
                        text = s.syncScanQrFromTvPc,
                        icon = KelpIconType.QR_SCAN,
                        onClick = onOpenQrScanner,
                        modifier = Modifier.fillMaxWidth()
                    )
                    MobileSecondaryButton(
                        text = s.syncEnableMobilePhone,
                        icon = KelpIconType.SYNC,
                        onClick = {
                            controller.syncCoordinator.enableNewSyncGroup()
                            onStatus(s.syncStatusEnabledMobileToast)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        MobilePrimaryButton(
                            text = if (syncStatus.runState == SyncRunState.SYNCING) s.syncSyncing else s.syncNowShort,
                            icon = KelpIconType.SYNC,
                            onClick = { controller.syncCoordinator.syncNow() },
                            height = 42.dp,
                            modifier = Modifier.weight(1f)
                        )
                        MobileSecondaryButton(
                            text = s.syncScanQrBtn,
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
                        text = s.syncConnectTvOrDesktop,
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
                            Text(s.syncPairCodeLabel, color = MobilePalette.TextSecondary, fontSize = 12.sp)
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
                            text = s.syncGenerateCode6,
                            icon = KelpIconType.KEY,
                            onClick = {
                                controller.syncCoordinator.generateShortPairCode { _, msg -> onStatus(msg) }
                            },
                            height = 40.dp,
                            modifier = Modifier.weight(1f)
                        )
                        MobileSecondaryButton(
                            text = s.syncCopyKeyShort,
                            icon = KelpIconType.COPY,
                            onClick = {
                                clipboard.setText(AnnotatedString(syncConfig.syncKeyBase64Url))
                                onStatus(s.syncKeyCopiedToast)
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
                    text = s.syncPairPromptMobile,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                MobileTextFieldBox(
                    value = manualPairInput,
                    onValueChange = { manualPairInput = it },
                    placeholder = s.syncPairInputPlaceholder,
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
                            Text(s.commonPaste, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                )
                MobileSecondaryButton(
                    text = s.syncPairByCodeBtn,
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
                    text = s.syncPairedDevicesTitle(syncPeers.size),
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
                        add(peer.platform.localizedLabel(s))
                        if (peer.isOnlineOnLan && !peer.lastHost.isNullOrBlank()) {
                            add(s.syncPeerLanOnline(peer.lastHost!!))
                        } else {
                            add(s.syncPeerRemoteOffline)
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
                        title = s.syncLanTitleMobile,
                        subtitle = s.syncLanDescMobile,
                        checked = syncConfig.lanSyncEnabled,
                        onCheckedChange = { v -> controller.syncCoordinator.updateConfig { it.copy(lanSyncEnabled = v) } }
                    )
                    MobileSwitchRow(
                        title = s.syncRelayTitle,
                        subtitle = s.syncRelayMobileDesc,
                        checked = syncConfig.remoteRelayEnabled,
                        onCheckedChange = { v -> controller.syncCoordinator.updateConfig { it.copy(remoteRelayEnabled = v) } }
                    )
                    MobileSwitchRow(
                        title = s.syncAddonsTitleMobile,
                        subtitle = s.syncAddonsDescMobile,
                        checked = syncConfig.syncAddons,
                        onCheckedChange = { v -> controller.syncCoordinator.updateConfig { it.copy(syncAddons = v) } }
                    )
                    MobileSwitchRow(
                        title = s.syncLiveTvTitleMobile,
                        subtitle = s.syncLiveTvDescMobile,
                        checked = syncConfig.syncLiveTv,
                        onCheckedChange = { v -> controller.syncCoordinator.updateConfig { it.copy(syncLiveTv = v) } }
                    )
                    MobileSwitchRow(
                        title = s.syncSharedSettingsTitleMobile,
                        subtitle = s.syncSharedSettingsDescMobile,
                        checked = syncConfig.syncSettings,
                        onCheckedChange = { v -> controller.syncCoordinator.updateConfig { it.copy(syncSettings = v) } }
                    )
                }
            }

            // Advanced: device name + custom relay URL + disconnect
            item(key = "sync_advanced") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MobileSheetActionRow(
                        title = if (showAdvanced) s.syncAdvancedHide else s.syncAdvancedTitle,
                        icon = KelpIconType.SLIDERS,
                        onClick = { showAdvanced = !showAdvanced }
                    )
                    if (showAdvanced) {
                        MobileTextFieldBox(
                            value = deviceNameEdit,
                            onValueChange = { deviceNameEdit = it },
                            placeholder = s.syncDeviceNameLabel
                        )
                        MobileTextFieldBox(
                            value = relayUrlEdit,
                            onValueChange = { relayUrlEdit = it },
                            placeholder = SyncConfig.DEFAULT_RELAY_BASE_URL
                        )
                        MobileSecondaryButton(
                            text = s.syncSaveAdvanced,
                            onClick = {
                                controller.syncCoordinator.updateConfig {
                                    it.copy(
                                        deviceName = deviceNameEdit.trim().ifBlank { it.deviceName },
                                        relayBaseUrl = relayUrlEdit.trim().trimEnd('/').ifBlank { SyncConfig.DEFAULT_RELAY_BASE_URL }
                                    )
                                }
                                onStatus(s.syncSaveAdvancedToast)
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    MobileSecondaryButton(
                        text = s.syncDisconnectMobileTitle,
                        icon = KelpIconType.TRASH,
                        onClick = {
                            controller.syncCoordinator.disconnectSync(clearKey = true)
                            onStatus(s.syncDisconnectedMobileToast)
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
    val s = LocalKelpStrings.current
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
                    Text(s.settingsInstallAddonUrl, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    MobileTextFieldBox(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        placeholder = s.settingsInstallAddonUrlPlaceholder,
                        trailing = {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .clickable { clipboard.getText()?.text?.trim()?.let { urlInput = it } }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(s.commonPaste, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    )
                    MobilePrimaryButton(
                        text = s.settingsInstallAddonBtn,
                        icon = KelpIconType.PLUS,
                        onClick = {
                            val trimmed = urlInput.trim()
                            if (trimmed.isNotBlank()) {
                                scope.launch {
                                    runCatching {
                                        controller.addonRegistry.installAddonAutoDetectFromUrl(trimmed)
                                    }.onSuccess { installed ->
                                        urlInput = ""
                                        onStatus(s.settingsAddonInstalledToast(installed.manifest.name))
                                    }.onFailure { err ->
                                        onStatus(s.settingsAddonInstallError(err.message ?: s.playerErrInvalidAddress))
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
                        text = s.settingsNoAddonsInstalled,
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
                            subtitle = "${entry.manifest.protocolType.name}  •  ${if (entry.enabled) s.commonOn else s.commonOff}",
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
                    text = s.settingsBackToAddons,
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
                        Text(s.settingsAddonCredentials, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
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
                            text = s.settingsAddonSaveVerify,
                            icon = KelpIconType.KEY,
                            onClick = {
                                scope.launch {
                                    controller.addonRegistry.saveAddonCredentials(activeDetail.manifest.id, fieldValues.value)
                                    val ok = controller.addonRegistry.authenticateAddon(activeDetail.manifest.id, fieldValues.value)
                                    onStatus(
                                        if (ok) s.settingsAddonLoginSuccessShort
                                        else s.settingsAddonLoginFailedVerify
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (activeDetail.isAuthenticated) {
                            MobileSecondaryButton(
                                text = s.settingsAddonLogoutShort,
                                onClick = {
                                    scope.launch {
                                        controller.addonRegistry.logoutAddon(activeDetail.manifest.id)
                                        onStatus(s.settingsAddonLoggedOutToast(activeDetail.manifest.name))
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
                    text = s.settingsAddonUninstall,
                    icon = KelpIconType.TRASH,
                    onClick = {
                        scope.launch {
                            controller.addonRegistry.uninstallAddon(activeDetail.manifest.id)
                            onStatus(s.settingsAddonUninstalledToast(activeDetail.manifest.name))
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
    val s = LocalKelpStrings.current
    val settings by controller.appSettings.collectAsState()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            MobileSwitchRow(
                title = s.settingsMobileAutoLandscapeTitle,
                subtitle = s.settingsMobileAutoLandscapeDesc,
                checked = settings.mobilePlayerAutoLandscape,
                onCheckedChange = { v -> controller.updateSettings { it.copy(mobilePlayerAutoLandscape = v) } }
            )
        }
        item {
            MobileSwitchRow(
                title = s.settingsMobileGesturesTitle,
                subtitle = s.settingsMobileGesturesDesc,
                checked = settings.mobilePlayerGesturesEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(mobilePlayerGesturesEnabled = v) } }
            )
        }
        item {
            MobileSwitchRow(
                title = s.settingsMobilePipTitle,
                subtitle = s.settingsMobilePipDesc,
                checked = settings.mobilePipEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(mobilePipEnabled = v) } }
            )
        }
        item {
            MobileSwitchRow(
                title = s.settingsSkipIntroTitle,
                subtitle = s.settingsSkipIntroMobileDesc,
                checked = settings.skipIntroEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(skipIntroEnabled = v) } }
            )
        }
        item {
            MobileSwitchRow(
                title = s.settingsUpNextTitle,
                subtitle = s.settingsUpNextMobileDesc,
                checked = settings.upNextPopupEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(upNextPopupEnabled = v) } }
            )
        }
        item {
            MobileSwitchRow(
                title = s.settingsAutoPlayNextTitle,
                subtitle = s.settingsAutoPlayNextMobileDesc,
                checked = settings.autoPlayNextEpisodeEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(autoPlayNextEpisodeEnabled = v) } }
            )
        }
        item {
            MobileSwitchRow(
                title = s.settingsAfrTitle,
                subtitle = s.settingsAfrMobileDesc,
                checked = settings.autoFrameRateEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(autoFrameRateEnabled = v) } }
            )
        }
    }
}

@Composable
private fun MobileSubtitlesSettingsSection(controller: KelpAppController) {
    val s = LocalKelpStrings.current
    val settings by controller.appSettings.collectAsState()
    val sizes = listOf(18 to "18 sp", 22 to "22 sp", 26 to "26 sp", 30 to "30 sp")
    val colors = listOf("#FFFFFF" to s.settingsSubColorWhite, "#FACC15" to s.settingsSubColorYellow, "#38BDF8" to s.settingsSubColorCyan, "#4ADE80" to s.settingsSubColorGreen)
    val opacities = listOf(0.0f to "0 %", 0.45f to "45 %", 0.65f to "65 %", 0.90f to "90 %")
    val weights = listOf("normal" to s.settingsSubWeightNormal, "bold" to s.settingsSubWeightBold)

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
                        text = s.settingsSubPreviewSample,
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
                Text(s.settingsSubFontSizeShort, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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
                Text(s.settingsSubFontColorShort, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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
                Text(s.settingsSubBgOpacityShort, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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
                Text(s.settingsSubFontWeightShort, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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
    val s = LocalKelpStrings.current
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
                onStatus(s.settingsExportSuccessToast)
            }.onFailure { err ->
                onStatus(s.settingsExportErrorToast(err.message ?: s.commonError))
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
                        onStatus(s.settingsImportSuccessToast(res.collectionsImported, res.watchedImported))
                    }
                }
            }.onFailure { err ->
                onStatus(s.settingsImportErrorToast(err.message ?: s.commonError))
            }
        }
    }

    val limits = listOf(0 to s.settingsOfflineNoLimit, 10 to "10 GB", 25 to "25 GB", 50 to "50 GB")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            MobileSwitchRow(
                title = s.settingsOfflineWifiOnly,
                subtitle = s.settingsOfflineWifiOnlyDesc,
                checked = settings.mobileDownloadWifiOnly,
                onCheckedChange = { v -> controller.updateSettings { it.copy(mobileDownloadWifiOnly = v) } }
            )
        }
        item {
            MobileSwitchRow(
                title = s.settingsOfflineAutoDelete,
                subtitle = s.settingsOfflineAutoDeleteMobileDesc,
                checked = settings.autoDeleteOfflineAfterWatch,
                onCheckedChange = { v -> controller.updateSettings { it.copy(autoDeleteOfflineAfterWatch = v) } }
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.settingsOfflineLimit, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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
                title = s.settingsExportBackup,
                subtitle = s.settingsExportBackupMobileDesc,
                icon = KelpIconType.FILE_JSON,
                trailingText = s.commonSave,
                onClick = { exportLauncher.launch("kelp_library_backup.json") }
            )
        }
        item {
            MobileSheetActionRow(
                title = s.settingsImportBackup,
                subtitle = s.settingsImportBackupMobileDesc,
                icon = KelpIconType.DOWNLOAD,
                trailingText = s.commonSelect,
                onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
            )
        }
        item {
            MobileSheetActionRow(
                title = s.settingsCleanupPartTitle,
                subtitle = s.settingsOfflineStorageUsage(formatOfflineBytes(stats.usedBytes), formatOfflineBytes(stats.availableBytes)),
                icon = KelpIconType.TRASH,
                onClick = {
                    val freed = controller.offlineManager.cleanupPartialFiles()
                    onStatus(s.settingsCleanupFreedToast(formatOfflineBytes(freed)))
                }
            )
        }
        item {
            MobileSheetActionRow(
                title = s.settingsDeleteAllOfflineTitle,
                subtitle = s.settingsDeleteAllOfflineDesc(stats.totalCount, formatOfflineBytes(stats.usedBytes)),
                icon = KelpIconType.TRASH,
                onClick = {
                    controller.offlineManager.deleteAllDownloads()
                    onStatus(s.settingsDeleteAllOfflineDoneToast)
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
    val s = LocalKelpStrings.current
    val settings by controller.appSettings.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val profileName = if (KelpI18n.isDefaultMainProfileName(activeProfile.name)) s.profileMainDefault else activeProfile.name
    val fontScales = listOf(85 to "85 %", 100 to "100 %", 115 to "115 %", 130 to "130 %")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.settingsLanguageTitle, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KelpLanguage.entries.forEach { lang ->
                        MobilePill(
                            text = lang.nativeName,
                            selected = KelpLanguage.fromCode(settings.language) == lang,
                            onClick = {
                                controller.updateSettings { it.copy(language = lang.code) }
                                onStatus(KelpI18n.stringsFor(lang).settingsLanguageChangedToast(lang.nativeName))
                            }
                        )
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.settingsFontScaleTitle, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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
                title = s.settingsClearSearchHistory,
                icon = KelpIconType.TRASH,
                onClick = {
                    controller.clearSearchHistory()
                    onStatus(s.settingsClearSearchHistoryToast)
                }
            )
        }
        item {
            MobileSheetActionRow(
                title = s.settingsClearWatchHistory,
                icon = KelpIconType.TRASH,
                onClick = {
                    controller.clearWatchedHistory()
                    onStatus(s.settingsClearWatchHistoryToast(profileName))
                }
            )
        }
        item {
            MobileSheetActionRow(
                title = s.settingsRunOnboarding,
                subtitle = s.settingsRunOnboardingDesc,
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
