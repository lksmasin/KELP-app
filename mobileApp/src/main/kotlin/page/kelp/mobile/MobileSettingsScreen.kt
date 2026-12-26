package page.kelp.mobile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import page.kelp.core.model.PROFILE_STARTUP_PROMPT_ALWAYS
import page.kelp.core.model.PROFILE_STARTUP_PROMPT_MULTI
import page.kelp.core.model.PROFILE_STARTUP_PROMPT_NEVER
import page.kelp.core.model.formatOfflineBytes
import page.kelp.core.platform.currentDistributionChannel
import page.kelp.core.platform.currentPlatformKind
import page.kelp.core.platform.getAppDataDirectoryPath
import page.kelp.core.sync.SyncConfig
import page.kelp.core.sync.SyncPlatformKind
import page.kelp.core.sync.SyncRunState
import page.kelp.core.update.AppUpdateStatus
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import page.kelp.ui.KelpQrCodeCanvas
import page.kelp.ui.StorageAndMemoryDiagnostics
import page.kelp.ui.parseKelpHexColor

private data class MobilePendingConfirm(
    val title: String,
    val message: String,
    val confirmLabel: String,
    val onConfirm: () -> Unit
)

enum class MobileSettingsPage(val icon: KelpIconType) {
    ROOT(KelpIconType.SETTINGS),
    // Content & Sources
    ADDONS(KelpIconType.EXTENSION_ADDON),
    LOCAL_FOLDERS(KelpIconType.FOLDER),
    STREAMS(KelpIconType.FILTER),
    // Playback
    PLAYER(KelpIconType.PLAY),
    AUDIO(KelpIconType.AUDIO_WAVE),
    SUBTITLES(KelpIconType.SUBTITLES),
    DECODER(KelpIconType.SLIDERS),
    // Devices & Data
    SYNC(KelpIconType.SYNC),
    OFFLINE(KelpIconType.DOWNLOAD),
    STORAGE_BACKUP(KelpIconType.DATABASE),
    // App & System
    APPEARANCE(KelpIconType.PALETTE),
    SYSTEM(KelpIconType.SETTINGS);

    fun localizedTitle(s: KelpStrings): String = when (this) {
        ROOT -> s.settingsTitle
        ADDONS -> s.settingsCatAddons
        LOCAL_FOLDERS -> s.settingsCatLocalFolders
        STREAMS -> s.settingsCatStreamsP2p
        PLAYER -> s.settingsCatPlayback
        AUDIO -> s.settingsCatAudioLang
        SUBTITLES -> s.settingsCatSubtitles
        DECODER -> s.settingsCatDecoderNet
        SYNC -> s.settingsCatSyncAndDevices
        OFFLINE -> s.settingsCatOffline
        STORAGE_BACKUP -> s.settingsCatBackupsStorage
        APPEARANCE -> s.settingsCatProfilesAppearance
        SYSTEM -> s.settingsCatSystemMaintenance
    }

    fun localizedSubtitle(s: KelpStrings): String = when (this) {
        ROOT -> ""
        ADDONS -> s.settingsDescAddons
        LOCAL_FOLDERS -> s.settingsDescLocalFolders
        STREAMS -> s.settingsDescStreamsP2p
        PLAYER -> s.settingsDescPlayback
        AUDIO -> s.settingsDescAudioLang
        SUBTITLES -> s.settingsDescSubtitles
        DECODER -> s.settingsDescDecoderNet
        SYNC -> s.settingsDescSync
        OFFLINE -> s.settingsDescOffline
        STORAGE_BACKUP -> s.settingsDescBackupsStorage
        APPEARANCE -> s.settingsDescProfilesAppearance
        SYSTEM -> s.settingsDescSystemMaintenance
    }
}

private data class MobileSettingsHubEntry(
    val page: MobileSettingsPage,
    val liveSummary: String
)

@Composable
fun MobileSettingsScreen(
    controller: KelpAppController,
    initialPage: MobileSettingsPage = MobileSettingsPage.ROOT,
    onOpenQrScanner: () -> Unit,
    onOpenProfileManager: () -> Unit = {},
    onClose: () -> Unit
) {
    val s = LocalKelpStrings.current
    var currentPage by rememberSaveable(initialPage) { mutableStateOf(initialPage) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var pendingConfirm by remember { mutableStateOf<MobilePendingConfirm?>(null) }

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
                        if (currentPage == MobileSettingsPage.ROOT || (currentPage == initialPage && initialPage != MobileSettingsPage.ROOT)) {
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
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = currentPage.localizedTitle(s),
                    color = Color.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold
                )
                val headerSub = when {
                    !statusBanner.isNullOrBlank() -> statusBanner!!
                    currentPage != MobileSettingsPage.ROOT -> currentPage.localizedSubtitle(s)
                    else -> null
                }
                if (!headerSub.isNullOrBlank()) {
                    Text(
                        text = headerSub,
                        color = if (!statusBanner.isNullOrBlank()) Color.White.copy(alpha = 0.88f) else MobilePalette.TextSecondary,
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
                val settings by controller.appSettings.collectAsState()
                val syncConfig by controller.syncConfig.collectAsState()
                val syncPeers by controller.syncPeers.collectAsState()
                val addons by controller.addonRegistry.installedAddons.collectAsState()
                val storageStats by controller.offlineStorageStats.collectAsState()
                val activeProfile by controller.storage.activeProfile.collectAsState()
                val updateState by controller.updateState.collectAsState()
                val remoteAddonsCount = remember(addons) { addons.count { it.manifest.id != "local_disk" } }
                val profileName = if (KelpI18n.isDefaultMainProfileName(activeProfile.name)) {
                    s.profileMainDefault
                } else {
                    activeProfile.name
                }

                val groups = listOf(
                    s.settingsGroupContent to listOf(
                        MobileSettingsHubEntry(
                            page = MobileSettingsPage.ADDONS,
                            liveSummary = s.settingsSummaryAddons(remoteAddonsCount)
                        ),
                        MobileSettingsHubEntry(
                            page = MobileSettingsPage.LOCAL_FOLDERS,
                            liveSummary = if (settings.localStorageEnabled) {
                                s.settingsSummaryLocalFolders(settings.localFolders.size)
                            } else {
                                s.commonOff
                            }
                        ),
                        MobileSettingsHubEntry(
                            page = MobileSettingsPage.STREAMS,
                            liveSummary = when (settings.streamDefaultSortMode.lowercase()) {
                                "addon_order" -> s.streamSortAddonOrder
                                "resolution" -> s.streamSortResolution
                                "language" -> s.streamSortLanguage
                                else -> s.streamSortRecommended
                            }
                        )
                    ),
                    s.settingsGroupPlayback to listOf(
                        MobileSettingsHubEntry(
                            page = MobileSettingsPage.PLAYER,
                            liveSummary = "${s.settingsSeekStepOption(settings.seekStepSeconds)}  •  ${
                                if (settings.mobilePlayerGesturesEnabled) s.commonOn else s.commonOff
                            }"
                        ),
                        MobileSettingsHubEntry(
                            page = MobileSettingsPage.AUDIO,
                            liveSummary = when (settings.preferredAudioLanguage.lowercase()) {
                                "cs" -> s.settingsLangCzech
                                "sk" -> s.settingsLangSlovak
                                "en" -> s.settingsLangEnglish
                                "original" -> s.settingsLangOriginal
                                else -> s.settingsLangFollowApp
                            }
                        ),
                        MobileSettingsHubEntry(
                            page = MobileSettingsPage.SUBTITLES,
                            liveSummary = when (settings.subtitleEncoding.lowercase()) {
                                "utf-8" -> s.settingsSubEncodingUtf8
                                "windows-1250" -> s.settingsSubEncodingCp1250
                                "iso-8859-2" -> s.settingsSubEncodingIso2
                                else -> s.settingsSubEncodingAuto
                            }
                        ),
                        MobileSettingsHubEntry(
                            page = MobileSettingsPage.DECODER,
                            liveSummary = when (settings.playerDecoderMode.lowercase()) {
                                "hw" -> s.settingsDecoderHw
                                "sw" -> s.settingsDecoderSw
                                else -> s.settingsDecoderAuto
                            }
                        )
                    ),
                    s.settingsGroupData to listOf(
                        MobileSettingsHubEntry(
                            page = MobileSettingsPage.SYNC,
                            liveSummary = if (syncConfig.isConfigured) {
                                s.syncPairedDevicesTitle(syncPeers.size)
                            } else {
                                s.syncDisabled
                            }
                        ),
                        MobileSettingsHubEntry(
                            page = MobileSettingsPage.OFFLINE,
                            liveSummary = s.offlineCompactStats(
                                storageStats.completedCount,
                                formatOfflineBytes(storageStats.usedBytes)
                            )
                        ),
                        MobileSettingsHubEntry(
                            page = MobileSettingsPage.STORAGE_BACKUP,
                            liveSummary = s.settingsDescBackupsStorage
                        )
                    ),
                    s.settingsGroupSystem to listOf(
                        MobileSettingsHubEntry(
                            page = MobileSettingsPage.APPEARANCE,
                            liveSummary = "$profileName  •  ${KelpLanguage.fromCode(settings.language).nativeName}"
                        ),
                        MobileSettingsHubEntry(
                            page = MobileSettingsPage.SYSTEM,
                            liveSummary = if (updateState.status == AppUpdateStatus.UPDATE_AVAILABLE) {
                                s.updateAvailableTitle(updateState.availableRelease?.versionName.orEmpty())
                            } else {
                                "${s.aboutVersionLabel}: ${updateState.currentVersion}"
                            }
                        )
                    )
                )

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    groups.forEach { (groupTitle, entries) ->
                        item(key = "grp_$groupTitle") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                MobileSettingsGroupHeader(groupTitle)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color(0xFF0E0E0E))
                                        .border(1.dp, Color.White.copy(alpha = 0.11f), RoundedCornerShape(14.dp))
                                ) {
                                    entries.forEachIndexed { idx, entry ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    statusBanner = null
                                                    currentPage = entry.page
                                                }
                                                .padding(horizontal = 14.dp, vertical = 13.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(RoundedCornerShape(9.dp))
                                                    .background(Color.White.copy(alpha = 0.08f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                KelpIcon(icon = entry.page.icon, color = Color.White, size = 18.dp)
                                            }
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Text(
                                                    text = entry.page.localizedTitle(s),
                                                    color = Color.White,
                                                    fontSize = 15.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = entry.liveSummary,
                                                    color = MobilePalette.TextSecondary,
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            KelpIcon(
                                                icon = KelpIconType.CHEVRON_RIGHT,
                                                color = MobilePalette.TextMuted,
                                                size = 16.dp
                                            )
                                        }
                                        if (idx < entries.lastIndex) {
                                            HorizontalDivider(
                                                color = Color.White.copy(alpha = 0.07f),
                                                modifier = Modifier.padding(start = 60.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            MobileSettingsPage.ADDONS -> MobileAddonsSettingsSection(
                controller = controller,
                onStatus = { statusBanner = it },
                onRequestConfirm = { pendingConfirm = it }
            )

            MobileSettingsPage.LOCAL_FOLDERS -> MobileLocalFoldersSettingsSection(
                controller = controller,
                onStatus = { statusBanner = it }
            )

            MobileSettingsPage.STREAMS -> MobileStreamsSettingsSection(
                controller = controller
            )

            MobileSettingsPage.PLAYER -> MobilePlayerSettingsSection(
                controller = controller
            )

            MobileSettingsPage.AUDIO -> MobileAudioSettingsSection(
                controller = controller
            )

            MobileSettingsPage.SUBTITLES -> MobileSubtitlesSettingsSection(
                controller = controller
            )

            MobileSettingsPage.DECODER -> MobileDecoderSettingsSection(
                controller = controller,
                onStatus = { statusBanner = it }
            )

            MobileSettingsPage.SYNC -> MobileSyncSettingsSection(
                controller = controller,
                onOpenQrScanner = onOpenQrScanner,
                onStatus = { statusBanner = it },
                onRequestConfirm = { pendingConfirm = it }
            )

            MobileSettingsPage.OFFLINE -> MobileOfflineSettingsSection(
                controller = controller,
                onStatus = { statusBanner = it },
                onRequestConfirm = { pendingConfirm = it }
            )

            MobileSettingsPage.STORAGE_BACKUP -> MobileBackupsAndStorageSection(
                controller = controller,
                onStatus = { statusBanner = it }
            )

            MobileSettingsPage.APPEARANCE -> MobileAppearanceSettingsSection(
                controller = controller,
                onOpenProfileManager = onOpenProfileManager,
                onRestartOnboarding = {
                    onClose()
                    controller.restartOnboarding()
                },
                onStatus = { statusBanner = it }
            )

            MobileSettingsPage.SYSTEM -> MobileSystemSettingsSection(
                controller = controller,
                onFactoryResetComplete = onClose,
                onStatus = { statusBanner = it },
                onRequestConfirm = { pendingConfirm = it }
            )
        }
    }

    pendingConfirm?.let { req ->
        MobileConfirmBottomSheet(
            request = req,
            onDismiss = { pendingConfirm = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileConfirmBottomSheet(
    request: MobilePendingConfirm,
    onDismiss: () -> Unit
) {
    val s = LocalKelpStrings.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MobilePalette.Sheet,
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KelpIcon(icon = KelpIconType.WARNING, color = Color.White, size = 22.dp)
                Text(
                    text = request.title,
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = request.message,
                color = MobilePalette.TextSecondary,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MobileSecondaryButton(
                    text = s.commonCancel,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
                MobilePrimaryButton(
                    text = request.confirmLabel,
                    onClick = {
                        onDismiss()
                        request.onConfirm()
                    },
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileSyncSettingsSection(
    controller: KelpAppController,
    onOpenQrScanner: () -> Unit,
    onStatus: (String) -> Unit,
    onRequestConfirm: (MobilePendingConfirm) -> Unit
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
    var showAddDeviceSheet by remember { mutableStateOf(false) }
    var showManualJoinInUnconfigured by remember { mutableStateOf(false) }

    val pairingQrUri = remember(syncConfig.syncKeyBase64Url, syncConfig.relayBaseUrl, syncStatus.lanPort, syncStatus.lanIps) {
        controller.syncCoordinator.buildCurrentPairingQrUri()
    }

    if (showAddDeviceSheet && syncConfig.isConfigured) {
        ModalBottomSheet(
            onDismissRequest = { showAddDeviceSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MobilePalette.Elevated,
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = s.syncAddDeviceModalTitle,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = s.syncAddDeviceModalHint,
                    color = MobilePalette.TextSecondary,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
                if (!pairingQrUri.isNullOrBlank()) {
                    KelpQrCodeCanvas(content = pairingQrUri, size = 204.dp)
                }
                val activeCode = syncStatus.activeShortPairCode
                if (!activeCode.isNullOrBlank()) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(s.syncPairCodeLabel, color = MobilePalette.TextSecondary, fontSize = 12.sp)
                        Text(
                            text = activeCode,
                            color = Color.White,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 5.sp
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
                        height = 42.dp,
                        modifier = Modifier.weight(1f)
                    )
                    MobileSecondaryButton(
                        text = s.syncCopyKeyShort,
                        icon = KelpIconType.COPY,
                        onClick = {
                            clipboard.setText(AnnotatedString(syncConfig.syncKeyBase64Url))
                            onStatus(s.syncKeyCopiedToast)
                        },
                        height = 42.dp
                    )
                }
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!syncConfig.isConfigured) {
            // Unconfigured: Clear 2-path onboarding choice
            item(key = "sync_join_card") {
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
                        KelpIcon(icon = KelpIconType.QR_SCAN, color = Color.White, size = 22.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(s.syncOnboardJoinTitle, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Text(s.syncOnboardJoinDesc, color = MobilePalette.TextSecondary, fontSize = 12.sp)
                        }
                    }
                    MobilePrimaryButton(
                        text = s.syncScanQrFromTvPc,
                        icon = KelpIconType.QR_SCAN,
                        onClick = onOpenQrScanner,
                        modifier = Modifier.fillMaxWidth()
                    )
                    MobileSecondaryButton(
                        text = s.syncPairByCodeBtn,
                        icon = KelpIconType.LINK,
                        onClick = { showManualJoinInUnconfigured = !showManualJoinInUnconfigured },
                        modifier = Modifier.fillMaxWidth(),
                        height = 40.dp
                    )
                    if (showManualJoinInUnconfigured) {
                        MobileTextFieldBox(
                            value = manualPairInput,
                            onValueChange = { manualPairInput = it },
                            placeholder = s.syncPairInputPlaceholder,
                            trailing = {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.White.copy(alpha = 0.12f))
                                        .clickable { clipboard.getText()?.text?.trim()?.let { manualPairInput = it } }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(s.commonPaste, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        )
                        MobilePrimaryButton(
                            text = s.commonConfirm,
                            icon = KelpIconType.CHECK,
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
            }

            item(key = "sync_start_card") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.05f))
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        KelpIcon(icon = KelpIconType.SYNC, color = Color.White, size = 22.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(s.syncOnboardStartTitle, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Text(s.syncOnboardStartDesc, color = MobilePalette.TextSecondary, fontSize = 12.sp)
                        }
                    }
                    MobileSecondaryButton(
                        text = s.syncEnableMobilePhone,
                        icon = KelpIconType.PLUS,
                        onClick = {
                            controller.syncCoordinator.enableNewSyncGroup()
                            onStatus(s.syncStatusEnabledMobileToast)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        } else {
            // Active Sync: 1. Status & Quick Actions Card
            item(key = "sync_status_card") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MobilePalette.Elevated)
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        KelpIcon(icon = KelpIconType.SYNC, color = Color.White, size = 22.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(s.syncActiveE2ee, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Text(syncStatus.statusText, color = MobilePalette.TextSecondary, fontSize = 12.sp)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        MobilePrimaryButton(
                            text = if (syncStatus.runState == SyncRunState.SYNCING) s.syncSyncing else s.syncNowShort,
                            icon = KelpIconType.SYNC,
                            onClick = { controller.syncCoordinator.syncNow() },
                            height = 42.dp,
                            modifier = Modifier.weight(1f)
                        )
                        MobileSecondaryButton(
                            text = s.syncAddDeviceBtn,
                            icon = KelpIconType.PLUS,
                            onClick = {
                                showAddDeviceSheet = true
                                if (syncStatus.activeShortPairCode.isNullOrBlank()) {
                                    controller.syncCoordinator.generateShortPairCode { _, _ -> }
                                }
                            },
                            height = 42.dp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    MobileSecondaryButton(
                        text = s.syncScanQrBtn,
                        icon = KelpIconType.QR_SCAN,
                        onClick = onOpenQrScanner,
                        height = 40.dp,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // 2. Synced Devices List (real devices only, with Remove action)
            item(key = "sync_peers_hdr") {
                MobileSettingsGroupHeader(s.syncPairedDevicesTitle(syncPeers.size))
            }
            if (syncPeers.isEmpty()) {
                item(key = "sync_peers_empty") {
                    Text(
                        text = s.syncNoOtherDevicesHint,
                        color = MobilePalette.TextSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.04f))
                            .padding(14.dp)
                    )
                }
            } else {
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
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            KelpIcon(icon = icon, color = Color.White, size = 20.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(peer.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(statusSub, color = MobilePalette.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.10f))
                                    .clickable {
                                        onRequestConfirm(
                                            MobilePendingConfirm(
                                                title = s.syncRemoveDeviceConfirmTitle,
                                                message = s.syncRemoveDeviceConfirmBody(peer.name),
                                                confirmLabel = s.syncRemoveDeviceAction,
                                                onConfirm = {
                                                    controller.syncCoordinator.removeSyncedDevice(peer.deviceId) { ok ->
                                                        if (ok) onStatus("${peer.name}: ${s.syncRemoveDeviceAction}")
                                                    }
                                                }
                                            )
                                        )
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(s.syncRemoveDeviceAction, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // 3. What to Sync
            item(key = "sync_what_hdr") {
                MobileSettingsGroupHeader(s.syncAddonsTitleMobile.substringBefore(" "))
            }
            item(key = "sync_toggles") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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

            // 4. Collapsible Advanced Sync Settings
            item(key = "sync_advanced") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MobileSheetActionRow(
                        title = if (showAdvanced) s.settingsAdvancedToggleHide else s.settingsAdvancedToggleShow,
                        icon = KelpIconType.SLIDERS,
                        onClick = { showAdvanced = !showAdvanced }
                    )
                    if (showAdvanced) {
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
                        MobileTextFieldBox(
                            value = manualPairInput,
                            onValueChange = { manualPairInput = it },
                            placeholder = s.syncPairInputPlaceholder,
                            trailing = {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.White.copy(alpha = 0.12f))
                                        .clickable { clipboard.getText()?.text?.trim()?.let { manualPairInput = it } }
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
                        MobileSecondaryButton(
                            text = s.syncDisconnectMobileTitle,
                            icon = KelpIconType.TRASH,
                            onClick = {
                                onRequestConfirm(
                                    MobilePendingConfirm(
                                        title = s.syncDisconnectMobileTitle,
                                        message = s.settingsDisconnectSyncConfirmBody,
                                        confirmLabel = s.syncDisconnectBtn,
                                        onConfirm = {
                                            controller.syncCoordinator.disconnectSync(clearKey = true)
                                            onStatus(s.syncDisconnectedMobileToast)
                                        }
                                    )
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileAddonsSettingsSection(
    controller: KelpAppController,
    onStatus: (String) -> Unit,
    onRequestConfirm: (MobilePendingConfirm) -> Unit
) {
    val s = LocalKelpStrings.current
    val addons by controller.addonRegistry.installedAddons.collectAsState()
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var urlInput by remember { mutableStateOf("") }
    var selectedAddon by remember { mutableStateOf<InstalledAddonEntry?>(null) }

    val openAddonFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    controller.addonRegistry.installAddonAutoDetectFromUrl(uri.toString())
                }.onSuccess { installed ->
                    onStatus(s.settingsAddonInstalledToast(installed.manifest.name))
                }.onFailure { err ->
                    onStatus(s.settingsAddonInstallError(err.message ?: s.playerErrInvalidAddress))
                }
            }
        }
    }

    val remoteAddons = remember(addons) { addons.filterNot { it.manifest.id == "local_disk" } }
    val activeDetail = selectedAddon?.let { sel -> remoteAddons.firstOrNull { it.manifest.id == sel.manifest.id } ?: sel }
    val activeDetailIndex = activeDetail?.let { d -> remoteAddons.indexOfFirst { it.manifest.id == d.manifest.id } } ?: -1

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
                    Text(s.addonInstallFromUrlDesc, color = MobilePalette.TextSecondary, fontSize = 12.sp)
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
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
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
                            modifier = Modifier.weight(1f),
                            height = 42.dp
                        )
                        MobileSecondaryButton(
                            text = s.addonInstallFromFileTitle,
                            icon = KelpIconType.FOLDER,
                            onClick = {
                                openAddonFileLauncher.launch(
                                    arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")
                                )
                            },
                            modifier = Modifier.weight(1f),
                            height = 42.dp
                        )
                    }
                }
            }

            if (remoteAddons.isEmpty()) {
                item(key = "addon_empty") {
                    Text(
                        text = s.settingsNoAddonsInstalled,
                        color = MobilePalette.TextSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            } else {
                remoteAddons.forEachIndexed { idx, entry ->
                    item(key = "addon_${entry.manifest.id}") {
                        val protocolBadge = when (entry.manifest.protocolType) {
                            page.kelp.core.addon.AddonProtocolType.STREMIO_V3 -> "STREMIO"
                            page.kelp.core.addon.AddonProtocolType.DECLARATIVE_JSON -> "KELP JSON"
                            page.kelp.core.addon.AddonProtocolType.WEBDAV -> "WEBDAV"
                            page.kelp.core.addon.AddonProtocolType.LOCAL_DISK -> "LOCAL"
                        }
                        val statusBadge = when {
                            !entry.enabled -> s.commonOff
                            entry.manifest.authFields.isNotEmpty() && !entry.isAuthenticated -> s.settingsAddonCredentials
                            else -> s.commonOn
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = if (entry.enabled) 0.06f else 0.03f))
                                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
                                .clickable { selectedAddon = entry }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(Color.White.copy(alpha = 0.10f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("#${idx + 1}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black)
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = entry.manifest.name,
                                    color = if (entry.enabled) Color.White else MobilePalette.TextSecondary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "$protocolBadge  •  $statusBadge  •  v${entry.manifest.version}",
                                    color = MobilePalette.TextSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (remoteAddons.size > 1) {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(Color.White.copy(alpha = if (idx > 0) 0.12f else 0.04f))
                                            .clickable(enabled = idx > 0) {
                                                controller.moveAddonUp(entry.manifest.id)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("↑", color = Color.White.copy(alpha = if (idx > 0) 1f else 0.3f), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(Color.White.copy(alpha = if (idx < remoteAddons.lastIndex) 0.12f else 0.04f))
                                            .clickable(enabled = idx < remoteAddons.lastIndex) {
                                                controller.moveAddonDown(entry.manifest.id)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("↓", color = Color.White.copy(alpha = if (idx < remoteAddons.lastIndex) 1f else 0.3f), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                            KelpIcon(icon = KelpIconType.CHEVRON_RIGHT, color = MobilePalette.TextSecondary, size = 16.dp)
                        }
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
            // Dedicated Header Card
            item(key = "addon_detail_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MobilePalette.Elevated)
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        KelpIcon(icon = KelpIconType.EXTENSION_ADDON, color = Color.White, size = 20.dp)
                        Text(activeDetail.manifest.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(
                            text = "v${activeDetail.manifest.version}",
                            color = MobilePalette.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (activeDetail.manifest.description.isNotBlank()) {
                        Text(activeDetail.manifest.description, color = MobilePalette.TextSecondary, fontSize = 12.sp)
                    }
                    val sourceLabel = activeDetail.sourceUrl?.takeIf { it.isNotBlank() } ?: activeDetail.manifest.endpointUrl
                    if (sourceLabel.isNotBlank()) {
                        Text(sourceLabel, color = MobilePalette.TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            // Section 1: Status & Order
            item(key = "addon_sec_status") {
                MobileSettingsGroupHeader(s.addonSectionStatusOrder)
            }
            item(key = "addon_detail_enable") {
                MobileSwitchRow(
                    title = if (activeDetail.enabled) s.commonOn else s.commonOff,
                    subtitle = if (activeDetailIndex >= 0) s.addonOrderRank(activeDetailIndex + 1, remoteAddons.size) else s.settingsEnableAddonDesc,
                    checked = activeDetail.enabled,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            controller.addonRegistry.setAddonEnabled(activeDetail.manifest.id, enabled)
                        }
                    }
                )
            }
            if (remoteAddons.size > 1 && activeDetailIndex >= 0) {
                item(key = "addon_detail_order") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        MobileSecondaryButton(
                            text = s.addonMoveUp,
                            onClick = {
                                if (activeDetailIndex > 0) controller.moveAddonUp(activeDetail.manifest.id)
                            },
                            modifier = Modifier.weight(1f),
                            height = 40.dp
                        )
                        MobileSecondaryButton(
                            text = s.addonMoveDown,
                            onClick = {
                                if (activeDetailIndex < remoteAddons.lastIndex) controller.moveAddonDown(activeDetail.manifest.id)
                            },
                            modifier = Modifier.weight(1f),
                            height = 40.dp
                        )
                    }
                }
            }

            // Section 2: Credentials
            if (activeDetail.manifest.authFields.isNotEmpty()) {
                item(key = "addon_sec_creds") {
                    MobileSettingsGroupHeader(s.addonSectionCredentials)
                }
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
                        activeDetail.manifest.authFields.forEach { field ->
                            val currentVal = fieldValues.value[field.key].orEmpty()
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(field.label, color = MobilePalette.TextSecondary, fontSize = 12.sp)
                                MobileTextFieldBox(
                                    value = currentVal,
                                    onValueChange = { v ->
                                        fieldValues.value = fieldValues.value + (field.key to v)
                                    },
                                    placeholder = field.hint.ifBlank { field.label },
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

            // Section 3: Management with confirmation dialog
            item(key = "addon_sec_manage") {
                MobileSettingsGroupHeader(s.addonSectionManage)
            }
            item(key = "addon_uninstall") {
                MobileSecondaryButton(
                    text = s.settingsAddonUninstall,
                    icon = KelpIconType.TRASH,
                    onClick = {
                        onRequestConfirm(
                            MobilePendingConfirm(
                                title = s.addonUninstallConfirmTitle,
                                message = s.addonUninstallConfirmBody(activeDetail.manifest.name),
                                confirmLabel = s.settingsAddonUninstall,
                                onConfirm = {
                                    scope.launch {
                                        controller.addonRegistry.uninstallAddon(activeDetail.manifest.id)
                                        onStatus(s.settingsAddonUninstalledToast(activeDetail.manifest.name))
                                        selectedAddon = null
                                    }
                                }
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun MobileLocalFoldersSettingsSection(
    controller: KelpAppController,
    onStatus: (String) -> Unit
) {
    val s = LocalKelpStrings.current
    val settings by controller.appSettings.collectAsState()
    val clipboard = LocalClipboardManager.current
    var folderInput by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "local_folders_toggle") {
            MobileSwitchRow(
                title = s.settingsLocalFoldersToggleTitle,
                subtitle = s.settingsLocalFoldersToggleDesc,
                checked = settings.localStorageEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(localStorageEnabled = v) } }
            )
        }
        item(key = "local_folders_add") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.05f))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(s.settingsLocalFolderAddTitle, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(s.settingsLocalFolderAddDesc, color = MobilePalette.TextSecondary, fontSize = 12.sp)
                MobileTextFieldBox(
                    value = folderInput,
                    onValueChange = { folderInput = it },
                    placeholder = "/storage/emulated/0/Movies",
                    trailing = {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.White.copy(alpha = 0.12f))
                                .clickable { clipboard.getText()?.text?.trim()?.let { folderInput = it } }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(s.commonPaste, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                )
                MobilePrimaryButton(
                    text = s.commonAdd,
                    icon = KelpIconType.FOLDER,
                    onClick = {
                        val trimmed = folderInput.trim()
                        if (trimmed.isNotBlank() && controller.addLocalMediaFolder(trimmed)) {
                            onStatus(s.settingsLocalFolderAddedToast(trimmed))
                            folderInput = ""
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    height = 42.dp
                )
            }
        }
        if (settings.localFolders.isNotEmpty()) {
            item(key = "local_folders_list_hdr") {
                MobileSettingsGroupHeader(s.settingsSectionLocalFolders)
            }
            settings.localFolders.forEachIndexed { idx, folder ->
                item(key = "local_folder_${idx}_$folder") {
                    MobileSheetActionRow(
                        title = folder.substringAfterLast('/').ifBlank { folder },
                        subtitle = folder,
                        icon = KelpIconType.FOLDER,
                        trailingIcon = KelpIconType.TRASH,
                        onClick = {
                            controller.removeLocalMediaFolder(folder)
                            onStatus(s.settingsLocalFolderRemovedToast(folder))
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MobilePlayerSettingsSection(
    controller: KelpAppController
) {
    val s = LocalKelpStrings.current
    val settings by controller.appSettings.collectAsState()

    val seekSteps = listOf(5, 10, 15, 30)
    val resizeOptions = listOf(
        "fit" to s.playerResizeFit,
        "zoom" to s.playerResizeFillCrop,
        "fill" to s.playerResizeStretch
    )
    val skipIntroModes = listOf(
        "off" to s.settingsSkipIntroModeOff,
        "button" to s.settingsSkipIntroModeButton,
        "auto" to s.settingsSkipIntroModeAuto
    )
    val countdownOptions = listOf(5 to "5 s", 10 to "10 s", 12 to "12 s", 15 to "15 s", 20 to "20 s")
    val speeds = listOf(0.75f to "0.75×", 1.0f to "1.0×", 1.25f to "1.25×", 1.5f to "1.5×", 2.0f to "2.0×")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "p_landscape") {
            MobileSwitchRow(
                title = s.settingsMobileAutoLandscapeTitle,
                subtitle = s.settingsMobileAutoLandscapeDesc,
                checked = settings.mobilePlayerAutoLandscape,
                onCheckedChange = { v -> controller.updateSettings { it.copy(mobilePlayerAutoLandscape = v) } }
            )
        }
        item(key = "p_gestures") {
            MobileSwitchRow(
                title = s.settingsMobileGesturesTitle,
                subtitle = s.settingsMobileGesturesDesc,
                checked = settings.mobilePlayerGesturesEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(mobilePlayerGesturesEnabled = v) } }
            )
        }
        item(key = "p_pip") {
            MobileSwitchRow(
                title = s.settingsMobilePipTitle,
                subtitle = s.settingsMobilePipDesc,
                checked = settings.mobilePipEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(mobilePipEnabled = v) } }
            )
        }
        item(key = "p_afr") {
            MobileSwitchRow(
                title = s.settingsAfrTitle,
                subtitle = s.settingsAfrMobileDesc,
                checked = settings.autoFrameRateEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(autoFrameRateEnabled = v) } }
            )
        }
        item(key = "p_seek") {
            MobilePillGroupCard(
                title = s.settingsSeekStepTitle,
                options = seekSteps.map { it to s.settingsSeekStepOption(it) },
                selectedValue = settings.seekStepSeconds,
                onSelect = { v -> controller.updateSettings { it.copy(seekStepSeconds = v) } }
            )
        }
        item(key = "p_resize") {
            MobilePillGroupCard(
                title = s.settingsDefaultResizeTitle,
                options = resizeOptions,
                selectedValue = settings.defaultResizeMode,
                onSelect = { v -> controller.updateSettings { it.copy(defaultResizeMode = v) } }
            )
        }
        item(key = "p_skip_intro") {
            MobilePillGroupCard(
                title = s.settingsSkipIntroModeTitle,
                options = skipIntroModes,
                selectedValue = settings.effectiveSkipIntroMode,
                onSelect = { v -> controller.updateSettings { it.copy(skipIntroMode = v, skipIntroEnabled = v != "off") } }
            )
        }
        item(key = "p_upnext") {
            MobileSwitchRow(
                title = s.settingsUpNextTitle,
                subtitle = s.settingsUpNextMobileDesc,
                checked = settings.upNextPopupEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(upNextPopupEnabled = v) } }
            )
        }
        item(key = "p_autoplay") {
            MobileSwitchRow(
                title = s.settingsAutoPlayNextTitle,
                subtitle = s.settingsAutoPlayNextMobileDesc,
                checked = settings.autoPlayNextEpisodeEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(autoPlayNextEpisodeEnabled = v) } }
            )
        }
        item(key = "p_countdown") {
            MobilePillGroupCard(
                title = s.settingsUpNextCountdownTitle,
                options = countdownOptions,
                selectedValue = settings.upNextCountdownSeconds,
                onSelect = { v -> controller.updateSettings { it.copy(upNextCountdownSeconds = v) } }
            )
        }
        item(key = "p_resume") {
            MobileSwitchRow(
                title = s.settingsResumePlaybackTitle,
                subtitle = s.settingsResumePlaybackDesc,
                checked = settings.resumePlaybackEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(resumePlaybackEnabled = v) } }
            )
        }
        item(key = "p_speed") {
            MobilePillGroupCard(
                title = s.settingsDefaultSpeedTitle,
                options = speeds,
                selectedValue = speeds.minByOrNull { kotlin.math.abs(it.first - settings.defaultPlaybackSpeed) }?.first ?: 1.0f,
                onSelect = { v -> controller.updateSettings { it.copy(defaultPlaybackSpeed = v) } }
            )
        }
    }
}

@Composable
private fun MobileAudioSettingsSection(controller: KelpAppController) {
    val s = LocalKelpStrings.current
    val settings by controller.appSettings.collectAsState()
    val audioLangs = listOf(
        "app" to s.settingsLangFollowApp,
        "original" to s.settingsLangOriginal,
        "cs" to s.settingsLangCzech,
        "sk" to s.settingsLangSlovak,
        "en" to s.settingsLangEnglish
    )
    val subLangs = listOf(
        "off" to s.commonOff,
        "app" to s.settingsLangFollowApp,
        "cs" to s.settingsLangCzech,
        "sk" to s.settingsLangSlovak,
        "en" to s.settingsLangEnglish
    )
    val audioChannels = listOf(
        "auto" to s.settingsAudioChannelsAuto,
        "stereo" to s.settingsAudioChannelsStereo
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "p_alang") {
            MobilePillGroupCard(
                title = s.settingsPreferredAudioLangTitle,
                options = audioLangs,
                selectedValue = settings.preferredAudioLanguage,
                onSelect = { v -> controller.updateSettings { it.copy(preferredAudioLanguage = v) } }
            )
        }
        item(key = "p_slang") {
            MobilePillGroupCard(
                title = s.settingsPreferredSubLangTitle,
                options = subLangs,
                selectedValue = settings.preferredSubtitleLanguage,
                onSelect = { v -> controller.updateSettings { it.copy(preferredSubtitleLanguage = v) } }
            )
        }
        item(key = "p_channels") {
            MobilePillGroupCard(
                title = s.settingsAudioChannelsTitle,
                options = audioChannels,
                selectedValue = settings.audioChannelMode,
                onSelect = { v -> controller.updateSettings { it.copy(audioChannelMode = v) } }
            )
        }
        item(key = "p_loudness") {
            MobileSwitchRow(
                title = s.settingsLoudnessNormTitle,
                subtitle = s.settingsLoudnessNormDesc,
                checked = settings.audioLoudnessNormEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(audioLoudnessNormEnabled = v) } }
            )
        }
    }
}

@Composable
private fun MobileDecoderSettingsSection(
    controller: KelpAppController,
    onStatus: (String) -> Unit
) {
    val s = LocalKelpStrings.current
    val settings by controller.appSettings.collectAsState()
    val decoderModes = listOf(
        "auto" to s.settingsDecoderAuto,
        "hw" to s.settingsDecoderHw,
        "sw" to s.settingsDecoderSw
    )
    val bufferProfiles = listOf(
        "low" to s.settingsBufferLow,
        "balanced" to s.settingsBufferBalanced,
        "high" to s.settingsBufferHigh,
        "max" to s.settingsBufferMax
    )
    val timeouts = listOf(15 to "15 s", 25 to "25 s", 45 to "45 s")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "p_decoder") {
            MobilePillGroupCard(
                title = s.settingsDecoderModeTitle,
                options = decoderModes,
                selectedValue = settings.playerDecoderMode,
                onSelect = { v -> controller.updateSettings { it.copy(playerDecoderMode = v) } }
            )
        }
        item(key = "p_buffer") {
            MobilePillGroupCard(
                title = s.settingsBufferProfileTitle,
                options = bufferProfiles,
                selectedValue = settings.playerBufferProfile,
                onSelect = { v -> controller.updateSettings { it.copy(playerBufferProfile = v) } }
            )
        }
        item(key = "p_timeout") {
            MobilePillGroupCard(
                title = s.settingsNetworkTimeoutTitle,
                options = timeouts,
                selectedValue = settings.playerNetworkTimeoutSec,
                onSelect = { v -> controller.updateSettings { it.copy(playerNetworkTimeoutSec = v) } }
            )
        }
        item(key = "p_reset_codecs") {
            MobileSheetActionRow(
                title = s.settingsResetCodecsTitle,
                subtitle = s.settingsResetCodecsDesc,
                icon = KelpIconType.REFRESH,
                trailingText = s.settingsResetAction,
                onClick = {
                    val count = controller.clearBlacklistedPlayerDecoders()
                    onStatus(s.settingsResetCodecsDone(count))
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MobileSubtitlesSettingsSection(controller: KelpAppController) {
    val s = LocalKelpStrings.current
    val settings by controller.appSettings.collectAsState()
    val sizes = listOf(18 to "18 sp", 22 to "22 sp", 26 to "26 sp", 30 to "30 sp")
    val colors = listOf(
        "#FFFFFF" to s.settingsSubColorWhite,
        "#FACC15" to s.settingsSubColorYellow,
        "#38BDF8" to s.settingsSubColorCyan,
        "#4ADE80" to s.settingsSubColorGreen
    )
    val bgColors = listOf(
        "#000000" to s.settingsSubBgBlack,
        "#18181B" to s.settingsSubBgDarkGray,
        "#0F172A" to s.settingsSubBgNavy
    )
    val opacities = listOf(
        0.0f to "0 %",
        0.45f to "45 %",
        0.65f to "65 %",
        0.90f to "90 %"
    )
    val offsets = listOf(
        28 to s.settingsSubOffsetLow,
        48 to s.settingsSubOffsetStandard,
        72 to s.settingsSubOffsetHigh
    )
    val weights = listOf(
        "normal" to s.settingsSubWeightNormal,
        "bold" to s.settingsSubWeightBold
    )
    val paddings = listOf(
        Triple(8, 1.15f, s.settingsSubPaddingCompact),
        Triple(14, 1.25f, s.settingsSubPaddingStandard),
        Triple(20, 1.40f, s.settingsSubPaddingSpacious)
    )
    val delays = listOf(-1000, -500, -250, 0, 250, 500, 1000)
    val encodings = listOf(
        "auto" to s.settingsSubEncodingAuto,
        "utf-8" to s.settingsSubEncodingUtf8,
        "windows-1250" to s.settingsSubEncodingCp1250,
        "iso-8859-2" to s.settingsSubEncodingIso2
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Live visual preview box reflecting size, color, bg color, opacity, weight, padding, line height
        item(key = "sub_preview") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(124.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MobilePalette.Surface)
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            parseKelpHexColor(settings.subtitleBgColorHex, Color.Black)
                                .copy(alpha = settings.subtitleBgOpacity.coerceIn(0f, 1f))
                        )
                        .padding(
                            horizontal = settings.subtitlePaddingDp.coerceIn(4, 28).dp,
                            vertical = (settings.subtitlePaddingDp / 2).coerceIn(3, 14).dp
                        )
                ) {
                    val previewFontSp = settings.subtitleFontSizeSp.coerceIn(14, 30)
                    Text(
                        text = s.settingsSubPreviewSample,
                        color = parseKelpHexColor(settings.subtitleColorHex, Color.White),
                        fontSize = previewFontSp.sp,
                        lineHeight = (previewFontSp * settings.subtitleLineHeightMultiplier.coerceIn(1.0f, 1.6f)).sp,
                        fontWeight = if (settings.subtitleFontWeight == "bold") FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        item(key = "sub_size") {
            MobilePillGroupCard(
                title = s.settingsSubFontSizeShort,
                options = sizes,
                selectedValue = settings.subtitleFontSizeSp,
                onSelect = { sz -> controller.updateSettings { it.copy(subtitleFontSizeSp = sz) } }
            )
        }
        item(key = "sub_color") {
            MobilePillGroupCard(
                title = s.settingsSubFontColorShort,
                options = colors,
                selectedValue = colors.firstOrNull { it.first.equals(settings.subtitleColorHex, ignoreCase = true) }?.first ?: "#FFFFFF",
                onSelect = { hex -> controller.updateSettings { it.copy(subtitleColorHex = hex) } }
            )
        }
        item(key = "sub_bg_color") {
            MobilePillGroupCard(
                title = s.settingsSubBgColorTitle,
                options = bgColors,
                selectedValue = bgColors.firstOrNull { it.first.equals(settings.subtitleBgColorHex, ignoreCase = true) }?.first ?: "#000000",
                onSelect = { hex -> controller.updateSettings { it.copy(subtitleBgColorHex = hex) } }
            )
        }
        item(key = "sub_bg_opacity") {
            MobilePillGroupCard(
                title = s.settingsSubBgOpacityShort,
                options = opacities,
                selectedValue = opacities.minByOrNull { kotlin.math.abs(it.first - settings.subtitleBgOpacity) }?.first ?: 0.65f,
                onSelect = { op -> controller.updateSettings { it.copy(subtitleBgOpacity = op) } }
            )
        }
        item(key = "sub_offset") {
            MobilePillGroupCard(
                title = s.settingsSubBottomOffset,
                options = offsets,
                selectedValue = offsets.minByOrNull { kotlin.math.abs(it.first - settings.subtitleBottomOffsetDp) }?.first ?: 48,
                onSelect = { off -> controller.updateSettings { it.copy(subtitleBottomOffsetDp = off) } }
            )
        }
        item(key = "sub_weight") {
            MobilePillGroupCard(
                title = s.settingsSubFontWeightShort,
                options = weights,
                selectedValue = settings.subtitleFontWeight,
                onSelect = { w -> controller.updateSettings { it.copy(subtitleFontWeight = w) } }
            )
        }
        item(key = "sub_padding") {
            MobilePillGroupCard(
                title = s.settingsSubPaddingTitle,
                options = paddings.map { it.first to it.third },
                selectedValue = paddings.minByOrNull { kotlin.math.abs(it.first - settings.subtitlePaddingDp) }?.first ?: 14,
                onSelect = { pad ->
                    val match = paddings.firstOrNull { it.first == pad } ?: paddings[1]
                    controller.updateSettings {
                        it.copy(
                            subtitlePaddingDp = match.first,
                            subtitleLineHeightMultiplier = match.second
                        )
                    }
                }
            )
        }
        item(key = "sub_delay") {
            MobilePillGroupCard(
                title = s.settingsSubDelayTitle,
                options = delays.map { it to s.settingsSubDelayValue(it) },
                selectedValue = delays.minByOrNull { kotlin.math.abs(it - settings.subtitleDelayMs) } ?: 0,
                onSelect = { delayMs -> controller.updateSettings { it.copy(subtitleDelayMs = delayMs) } }
            )
        }
        item(key = "sub_encoding") {
            MobilePillGroupCard(
                title = s.settingsSubEncodingTitle,
                options = encodings,
                selectedValue = settings.subtitleEncoding.lowercase(),
                onSelect = { enc -> controller.updateSettings { it.copy(subtitleEncoding = enc) } }
            )
        }
    }
}

@Composable
private fun MobileStreamsSettingsSection(controller: KelpAppController) {
    val s = LocalKelpStrings.current
    val settings by controller.appSettings.collectAsState()

    val langProfiles = listOf(
        "app" to s.settingsLangFollowApp,
        "cz_sk_en" to s.settingsStreamLangCzSkEn,
        "sk_cz_en" to s.settingsStreamLangSkCzEn,
        "en_cz_sk" to s.settingsStreamLangEnCzSk
    )
    val sortModes = listOf(
        "recommended" to s.streamSortRecommended,
        "addon_order" to s.streamSortAddonOrder,
        "resolution" to s.streamSortResolution,
        "language" to s.streamSortLanguage,
        "size_desc" to s.streamSortSizeDesc,
        "size_asc" to s.streamSortSizeAsc
    )
    val p2pModes = buildList {
        if (controller.isEmbeddedP2pSupported) {
            add("embedded" to s.settingsP2pModeEmbedded)
        }
        add("torrserver" to s.settingsP2pModeTorrServer)
        add("external" to s.settingsP2pModeExternal)
        add("off" to s.settingsP2pModeOff)
    }
    var torrServerEdit by remember(settings.torrServerUrl) { mutableStateOf(settings.torrServerUrl) }
    val hdrModes = listOf(
        "all" to s.settingsStreamHdrAll,
        "sdr_only" to s.settingsStreamHdrSdrOnly,
        "hdr_only" to s.settingsStreamHdrOnly
    )
    val minResolutions = listOf(
        "any" to s.settingsStreamMinResAny,
        "720p" to "720p",
        "1080p" to "1080p",
        "2160p" to "2160p (4K)"
    )
    val maxSizes = listOf(
        0 to s.settingsOfflineNoLimit,
        5 to "5 GB",
        15 to "15 GB",
        30 to "30 GB",
        60 to "60 GB"
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "st_auto") {
            MobileSwitchRow(
                title = s.settingsStreamAutoSelectTitle,
                subtitle = s.settingsStreamAutoSelectDesc,
                checked = settings.autoSelectBestStreamEnabled,
                onCheckedChange = { v -> controller.updateSettings { it.copy(autoSelectBestStreamEnabled = v) } }
            )
        }
        item(key = "st_lang") {
            MobilePillGroupCard(
                title = s.settingsStreamLangProfileTitle,
                options = langProfiles,
                selectedValue = settings.streamPreferredLanguageProfile,
                onSelect = { v -> controller.updateSettings { it.copy(streamPreferredLanguageProfile = v) } }
            )
        }
        item(key = "st_sort") {
            MobilePillGroupCard(
                title = s.settingsStreamDefaultSortTitle,
                options = sortModes,
                selectedValue = settings.streamDefaultSortMode,
                onSelect = { v -> controller.updateSettings { it.copy(streamDefaultSortMode = v) } }
            )
        }
        item(key = "st_cam") {
            MobileSwitchRow(
                title = s.settingsStreamExcludeCamTitle,
                subtitle = s.settingsStreamExcludeCamDesc,
                checked = settings.streamExcludeCam,
                onCheckedChange = { v -> controller.updateSettings { it.copy(streamExcludeCam = v) } }
            )
        }
        item(key = "st_3d") {
            MobileSwitchRow(
                title = s.settingsStreamExclude3dTitle,
                subtitle = s.settingsStreamExclude3dDesc,
                checked = settings.streamExclude3D,
                onCheckedChange = { v -> controller.updateSettings { it.copy(streamExclude3D = v) } }
            )
        }
        item(key = "st_hdr") {
            MobilePillGroupCard(
                title = s.settingsStreamHdrModeTitle,
                options = hdrModes,
                selectedValue = settings.streamHdrMode,
                onSelect = { v -> controller.updateSettings { it.copy(streamHdrMode = v) } }
            )
        }
        item(key = "st_min_res") {
            MobilePillGroupCard(
                title = s.settingsStreamMinResTitle,
                options = minResolutions,
                selectedValue = settings.streamMinResolution,
                onSelect = { v -> controller.updateSettings { it.copy(streamMinResolution = v) } }
            )
        }
        item(key = "st_max_size") {
            MobilePillGroupCard(
                title = s.settingsStreamMaxSizeTitle,
                options = maxSizes,
                selectedValue = settings.streamMaxSizeGb,
                onSelect = { v -> controller.updateSettings { it.copy(streamMaxSizeGb = v) } }
            )
        }
        item(key = "st_p2p_hdr") {
            Spacer(Modifier.height(4.dp))
            MobileSettingsGroupHeader(s.settingsSectionP2p)
        }
        item(key = "st_p2p_mode") {
            val effectiveP2pMode = if (!controller.isEmbeddedP2pSupported && settings.p2pMode == "embedded") {
                "torrserver"
            } else {
                settings.p2pMode.lowercase()
            }
            MobilePillGroupCard(
                title = s.settingsP2pModeTitle,
                options = p2pModes,
                selectedValue = effectiveP2pMode,
                onSelect = { v -> controller.updateSettings { it.copy(p2pMode = v) } }
            )
        }
        item(key = "st_torrserver") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.05f))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(s.settingsTorrServerUrlTitle, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(s.settingsTorrServerUrlDesc, color = MobilePalette.TextSecondary, fontSize = 12.sp)
                MobileTextFieldBox(
                    value = torrServerEdit,
                    onValueChange = { torrServerEdit = it },
                    placeholder = "http://192.168.1.20:8090"
                )
                MobileSecondaryButton(
                    text = s.commonSave,
                    icon = KelpIconType.CHECK,
                    onClick = {
                        controller.updateSettings { it.copy(torrServerUrl = torrServerEdit.trim().trimEnd('/')) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    height = 40.dp
                )
            }
        }
    }
}

@Composable
private fun MobileOfflineSettingsSection(
    controller: KelpAppController,
    onStatus: (String) -> Unit,
    onRequestConfirm: (MobilePendingConfirm) -> Unit
) {
    val s = LocalKelpStrings.current
    val settings by controller.appSettings.collectAsState()
    val stats by controller.offlineStorageStats.collectAsState()
    val limits = listOf(0 to s.settingsOfflineNoLimit, 10 to "10 GB", 25 to "25 GB", 50 to "50 GB")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "off_summary_card") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MobilePalette.Elevated)
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                KelpIcon(icon = KelpIconType.DOWNLOAD, color = Color.White, size = 22.dp)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = s.offlineCompactStats(stats.completedCount, formatOfflineBytes(stats.usedBytes)),
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = s.settingsOfflineStorageUsage(
                            formatOfflineBytes(stats.usedBytes),
                            formatOfflineBytes(stats.availableBytes)
                        ),
                        color = MobilePalette.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }
        item(key = "off_wifi") {
            MobileSwitchRow(
                title = s.settingsOfflineWifiOnly,
                subtitle = s.settingsOfflineWifiOnlyDesc,
                checked = settings.mobileDownloadWifiOnly,
                onCheckedChange = { v -> controller.updateSettings { it.copy(mobileDownloadWifiOnly = v) } }
            )
        }
        item(key = "off_autodel") {
            MobileSwitchRow(
                title = s.settingsOfflineAutoDelete,
                subtitle = s.settingsOfflineAutoDeleteMobileDesc,
                checked = settings.autoDeleteOfflineAfterWatch,
                onCheckedChange = { v -> controller.updateSettings { it.copy(autoDeleteOfflineAfterWatch = v) } }
            )
        }
        item(key = "off_limit") {
            MobilePillGroupCard(
                title = s.settingsOfflineLimit,
                options = limits,
                selectedValue = settings.offlineStorageLimitGb,
                onSelect = { gb -> controller.updateSettings { it.copy(offlineStorageLimitGb = gb) } }
            )
        }
        item(key = "off_part") {
            MobileSheetActionRow(
                title = s.settingsCleanupPartTitle,
                subtitle = s.settingsCleanupPartDesc,
                icon = KelpIconType.REFRESH,
                trailingText = s.settingsCleanupAction,
                onClick = {
                    val freed = controller.offlineManager.cleanupPartialFiles()
                    onStatus(s.settingsCleanupFreedToast(formatOfflineBytes(freed)))
                }
            )
        }
        item(key = "off_del_all") {
            MobileSheetActionRow(
                title = s.settingsDeleteAllOfflineTitle,
                subtitle = s.settingsDeleteAllOfflineDesc(stats.totalCount, formatOfflineBytes(stats.usedBytes)),
                icon = KelpIconType.TRASH,
                onClick = {
                    onRequestConfirm(
                        MobilePendingConfirm(
                            title = s.settingsDeleteAllOfflineTitle,
                            message = s.settingsClearAllOfflineConfirmBody(
                                stats.totalCount,
                                formatOfflineBytes(stats.usedBytes)
                            ),
                            confirmLabel = s.settingsConfirmProceed,
                            onConfirm = {
                                controller.offlineManager.deleteAllDownloads()
                                onStatus(s.settingsDeleteAllOfflineDoneToast)
                            }
                        )
                    )
                }
            )
        }
    }
}

@Composable
private fun MobileBackupsAndStorageSection(
    controller: KelpAppController,
    onStatus: (String) -> Unit
) {
    val s = LocalKelpStrings.current
    val context = LocalContext.current
    val settings by controller.appSettings.collectAsState()
    val stats by controller.offlineStorageStats.collectAsState()
    var refreshTick by remember { mutableIntStateOf(0) }

    val diagnostics = remember(refreshTick, stats, settings.imageMemoryCacheProfile) {
        controller.getStorageAndMemoryDiagnostics()
    }

    val exportLibraryLauncher = rememberLauncherForActivityResult(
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

    val importLibraryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                if (!raw.isNullOrBlank()) {
                    val res = controller.importLibraryBackupFromJson(raw)
                    if (res != null) {
                        refreshTick++
                        onStatus(s.settingsImportSuccessToast(res.collectionsImported, res.watchedImported))
                    } else {
                        onStatus(s.settingsImportFailedDesktopToast)
                    }
                }
            }.onFailure { err ->
                onStatus(s.settingsImportErrorToast(err.message ?: s.commonError))
            }
        }
    }

    val exportFullLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val payload = controller.exportFullConfigBackupJson()
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(payload.toByteArray(Charsets.UTF_8))
                }
                onStatus(s.settingsExportSuccessToast)
            }.onFailure { err ->
                onStatus(s.settingsExportErrorToast(err.message ?: s.commonError))
            }
        }
    }

    val importFullLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                if (!raw.isNullOrBlank()) {
                    val res = controller.importFullConfigBackupJson(raw)
                    if (res != null) {
                        refreshTick++
                        onStatus(s.settingsFullBackupImportSuccess(res.profilesImported, res.addonsImported, res.liveTvSourcesImported))
                    } else {
                        onStatus(s.settingsImportFailedDesktopToast)
                    }
                }
            }.onFailure { err ->
                onStatus(s.settingsImportErrorToast(err.message ?: s.commonError))
            }
        }
    }

    val cacheProfiles = listOf(
        "low" to s.settingsImageCacheLow,
        "standard" to s.settingsImageCacheStandard,
        "high" to s.settingsImageCacheHigh
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "diag_card") {
            MobileStorageDiagnosticsCard(diagnostics = diagnostics)
        }

        // Backups first (most commonly used)
        item(key = "hdr_backups") { MobileSettingsGroupHeader(s.settingsSectionBackups) }
        item(key = "bk_lib_export") {
            MobileSheetActionRow(
                title = s.settingsExportBackup,
                subtitle = s.settingsExportBackupMobileDesc,
                icon = KelpIconType.FILE_JSON,
                trailingText = s.commonSave,
                onClick = { exportLibraryLauncher.launch("kelp_library_backup.json") }
            )
        }
        item(key = "bk_lib_import") {
            MobileSheetActionRow(
                title = s.settingsImportBackup,
                subtitle = s.settingsImportBackupMobileDesc,
                icon = KelpIconType.DOWNLOAD,
                trailingText = s.commonSelect,
                onClick = { importLibraryLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
            )
        }
        item(key = "bk_full_export") {
            MobileSheetActionRow(
                title = s.settingsFullBackupExportTitle,
                subtitle = s.settingsFullBackupExportDesc,
                icon = KelpIconType.FILE_JSON,
                trailingText = s.commonSave,
                onClick = { exportFullLauncher.launch("kelp_full_backup.json") }
            )
        }
        item(key = "bk_full_import") {
            MobileSheetActionRow(
                title = s.settingsFullBackupImportTitle,
                subtitle = s.settingsFullBackupExportDesc,
                icon = KelpIconType.DOWNLOAD,
                trailingText = s.commonSelect,
                onClick = { importFullLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
            )
        }

        // Memory & Cache
        item(key = "hdr_mem") {
            Spacer(Modifier.height(4.dp))
            MobileSettingsGroupHeader(s.settingsSectionMemoryCache)
        }
        item(key = "mem_limit") {
            MobilePillGroupCard(
                title = s.settingsImageCacheLimitTitle,
                options = cacheProfiles,
                selectedValue = settings.imageMemoryCacheProfile,
                onSelect = { profile ->
                    controller.updateSettings { it.copy(imageMemoryCacheProfile = profile) }
                    refreshTick++
                }
            )
        }
        item(key = "mem_clear_ram") {
            MobileSheetActionRow(
                title = s.settingsClearMemoryCacheTitle,
                subtitle = s.settingsClearMemoryCacheDesc,
                icon = KelpIconType.REFRESH,
                trailingText = s.settingsCleanupAction,
                onClick = {
                    val freed = controller.clearMemoryCaches()
                    refreshTick++
                    onStatus(s.settingsClearMemoryCacheToast(formatOfflineBytes(freed)))
                }
            )
        }
        item(key = "mem_clear_meta") {
            MobileSheetActionRow(
                title = s.settingsClearMetadataCacheTitle,
                subtitle = s.settingsClearMetadataCacheDesc(diagnostics.database.transientCacheCount),
                icon = KelpIconType.TRASH,
                trailingText = s.settingsCleanupAction,
                onClick = {
                    val deleted = controller.clearMetadataAndSegmentsCache()
                    refreshTick++
                    onStatus(s.settingsClearMetadataCacheToast(deleted))
                }
            )
        }

        // SQLite Database Maintenance
        item(key = "hdr_db") {
            Spacer(Modifier.height(4.dp))
            MobileSettingsGroupHeader(s.settingsSectionDatabase)
        }
        item(key = "db_vacuum") {
            MobileSheetActionRow(
                title = s.settingsVacuumDbTitle,
                subtitle = s.settingsVacuumDbDesc(formatOfflineBytes(diagnostics.database.databaseSizeBytes)),
                icon = KelpIconType.DATABASE,
                trailingText = s.settingsOptimizeAction,
                onClick = {
                    val res = controller.optimizeDatabase()
                    refreshTick++
                    onStatus(
                        s.settingsVacuumDbToast(
                            formatOfflineBytes(res.sizeBeforeBytes),
                            formatOfflineBytes(res.sizeAfterBytes)
                        )
                    )
                }
            )
        }
        item(key = "db_integrity") {
            MobileSheetActionRow(
                title = s.settingsIntegrityDbTitle,
                subtitle = s.settingsIntegrityDbDesc,
                icon = KelpIconType.CHECK,
                trailingText = s.settingsVerifyAction,
                onClick = {
                    val res = controller.verifyDatabaseIntegrity()
                    onStatus(if (res.ok) s.settingsIntegrityDbOkToast else s.settingsIntegrityDbFailToast(res.details))
                }
            )
        }
        item(key = "db_prune_sync") {
            MobileSheetActionRow(
                title = s.settingsPruneSyncDbTitle,
                subtitle = s.settingsPruneSyncDbDesc(
                    diagnostics.database.syncTombstoneCount,
                    diagnostics.database.syncQueueCount
                ),
                icon = KelpIconType.SYNC,
                trailingText = s.settingsCleanupAction,
                onClick = {
                    val count = controller.pruneSyncDatabase()
                    refreshTick++
                    onStatus(s.settingsPruneSyncDbToast(count))
                }
            )
        }
        item(key = "db_refresh") {
            MobileSheetActionRow(
                title = s.settingsRefreshDiagnostics,
                icon = KelpIconType.REFRESH,
                onClick = { refreshTick++ }
            )
        }
    }
}

@Composable
private fun MobileAppearanceSettingsSection(
    controller: KelpAppController,
    onOpenProfileManager: () -> Unit,
    onRestartOnboarding: () -> Unit,
    onStatus: (String) -> Unit
) {
    val s = LocalKelpStrings.current
    val settings by controller.appSettings.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val profiles by controller.storage.profiles.collectAsState()
    val profileName = if (KelpI18n.isDefaultMainProfileName(activeProfile.name)) s.profileMainDefault else activeProfile.name
    val fontScales = listOf(85 to "85 %", 100 to "100 %", 115 to "115 %", 130 to "130 %")
    val startupPromptOptions = listOf(
        PROFILE_STARTUP_PROMPT_MULTI to s.profileStartupPromptMulti,
        PROFILE_STARTUP_PROMPT_ALWAYS to s.profileStartupPromptAlways,
        PROFILE_STARTUP_PROMPT_NEVER to s.profileStartupPromptNever
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "app_profiles") {
            MobileSheetActionRow(
                title = s.profileSettingsEntryTitle,
                subtitle = s.profileSettingsEntryDesc(profiles.size, profileName),
                icon = KelpIconType.USER_PROFILE,
                trailingIcon = KelpIconType.CHEVRON_RIGHT,
                onClick = onOpenProfileManager
            )
        }
        item(key = "app_startup_profile_prompt") {
            MobilePillGroupCard(
                title = s.profileStartupPromptTitle,
                options = startupPromptOptions,
                selectedValue = settings.profileStartupPromptMode,
                onSelect = { mode -> controller.updateSettings { it.copy(profileStartupPromptMode = mode) } }
            )
        }
        item(key = "app_lang") {
            MobilePillGroupCard(
                title = s.settingsLanguageTitle,
                options = KelpLanguage.entries.map { it to it.nativeName },
                selectedValue = KelpLanguage.fromCode(settings.language),
                onSelect = { lang ->
                    controller.updateSettings { it.copy(language = lang.code) }
                    onStatus(KelpI18n.stringsFor(lang).settingsLanguageChangedToast(lang.nativeName))
                }
            )
        }
        item(key = "app_font") {
            MobilePillGroupCard(
                title = s.settingsFontScaleTitle,
                options = fontScales,
                selectedValue = settings.fontScalePercent,
                onSelect = { pct -> controller.updateSettings { it.copy(fontScalePercent = pct) } }
            )
        }
        item(key = "app_onboarding") {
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
private fun MobileSystemSettingsSection(
    controller: KelpAppController,
    onFactoryResetComplete: () -> Unit,
    onStatus: (String) -> Unit,
    onRequestConfirm: (MobilePendingConfirm) -> Unit
) {
    val s = LocalKelpStrings.current
    val settings by controller.appSettings.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val updateState by controller.updateState.collectAsState()
    val profileName = if (KelpI18n.isDefaultMainProfileName(activeProfile.name)) s.profileMainDefault else activeProfile.name
    val diagnostics = remember(settings.playerDecoderMode, settings.playerBufferProfile) {
        controller.getStorageAndMemoryDiagnostics()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (controller.isInAppUpdaterSupported) {
            item(key = "hdr_updates") { MobileSettingsGroupHeader(s.settingsSectionUpdates) }
            item(key = "upd_channel") {
                MobilePillGroupCard(
                    title = s.settingsUpdateChannelTitle,
                    options = listOf(
                        "beta" to s.settingsUpdateChannelBeta,
                        "stable" to s.settingsUpdateChannelStable
                    ),
                    selectedValue = settings.updateChannel,
                    onSelect = { ch -> controller.updateSettings { it.copy(updateChannel = ch) } }
                )
            }
            item(key = "upd_auto") {
                MobileSwitchRow(
                    title = s.settingsAutoCheckUpdatesTitle,
                    subtitle = s.settingsAutoCheckUpdatesDesc,
                    checked = settings.autoCheckUpdatesEnabled,
                    onCheckedChange = { v -> controller.updateSettings { it.copy(autoCheckUpdatesEnabled = v) } }
                )
            }
            item(key = "upd_action") {
                val updTitle = when (updateState.status) {
                    AppUpdateStatus.UPDATE_AVAILABLE ->
                        s.updateAvailableTitle(updateState.availableRelease?.versionName.orEmpty())
                    AppUpdateStatus.DOWNLOADING ->
                        s.updateDownloadingProgress((updateState.downloadProgress * 100f).toInt())
                    AppUpdateStatus.READY_TO_INSTALL -> s.updateInstallNow
                    else -> s.settingsCheckUpdatesNow
                }
                val updSubtitle = when (updateState.status) {
                    AppUpdateStatus.CHECKING -> s.updateChecking
                    AppUpdateStatus.UP_TO_DATE -> "${s.updateUpToDate} (${updateState.currentVersion})"
                    AppUpdateStatus.UPDATE_AVAILABLE ->
                        updateState.availableRelease?.releaseNotes?.lines()?.firstOrNull { it.isNotBlank() }
                            ?: s.updateDownloadAndInstall
                    AppUpdateStatus.DOWNLOADING ->
                        "${formatOfflineBytes(updateState.downloadedBytes)} / ${formatOfflineBytes(updateState.totalBytes)}"
                    AppUpdateStatus.READY_TO_INSTALL ->
                        updateState.downloadedFilePath ?: s.updateInstallNow
                    AppUpdateStatus.ERROR ->
                        s.updateErrorMessage(updateState.errorMessage.orEmpty())
                    AppUpdateStatus.IDLE ->
                        "${s.aboutVersionLabel}: ${updateState.currentVersion}"
                }
                val updTrailing = when (updateState.status) {
                    AppUpdateStatus.CHECKING -> s.commonLoadingEllipsis
                    AppUpdateStatus.UPDATE_AVAILABLE -> s.updateDownloadAndInstall
                    AppUpdateStatus.DOWNLOADING -> "${(updateState.downloadProgress * 100f).toInt()} %"
                    AppUpdateStatus.READY_TO_INSTALL -> s.commonInstall
                    else -> s.commonRefresh
                }
                MobileSheetActionRow(
                    title = updTitle,
                    subtitle = updSubtitle,
                    icon = KelpIconType.DOWNLOAD,
                    trailingText = updTrailing,
                    onClick = {
                        when (updateState.status) {
                            AppUpdateStatus.UPDATE_AVAILABLE -> controller.downloadAndInstallUpdate()
                            AppUpdateStatus.READY_TO_INSTALL -> controller.installDownloadedOrOpenReleasePage()
                            AppUpdateStatus.CHECKING, AppUpdateStatus.DOWNLOADING -> Unit
                            else -> controller.checkForUpdates(manual = true)
                        }
                    }
                )
            }
        }

        item(key = "hdr_diag") {
            if (controller.isInAppUpdaterSupported) Spacer(Modifier.height(4.dp))
            MobileSettingsGroupHeader(s.settingsSectionDiagnostics)
        }
        item(key = "app_runtime_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MobilePalette.Card)
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = s.settingsDiagRuntimeTitle,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${s.aboutMobileVersionLine}  •  ${currentPlatformKind()} (${currentDistributionChannel()})",
                    color = MobilePalette.TextSecondary,
                    fontSize = 12.sp
                )
                Text(
                    text = diagnostics.playerDiagnostic,
                    color = MobilePalette.TextSecondary,
                    fontSize = 12.sp
                )
                Text(
                    text = getAppDataDirectoryPath(),
                    color = MobilePalette.TextMuted,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        item(key = "app_export_diagnostics") {
            MobileSheetActionRow(
                title = s.settingsExportDiagnosticsTitle,
                subtitle = s.settingsExportDiagnosticsDesc,
                icon = KelpIconType.FILE_JSON,
                trailingText = s.settingsExportDiagnosticsAction,
                onClick = {
                    val path = controller.exportDiagnosticsReport()
                    if (path != null) {
                        onStatus(s.diagnosticsExportedToast(path))
                    } else {
                        onStatus(s.diagnosticsExportFailedToast)
                    }
                }
            )
        }

        item(key = "hdr_reset") {
            Spacer(Modifier.height(4.dp))
            MobileSettingsGroupHeader(s.settingsSectionResetZone)
        }
        item(key = "reset_search") {
            MobileSheetActionRow(
                title = s.settingsClearSearchHistory,
                subtitle = s.settingsClearSearchHistoryDesc,
                icon = KelpIconType.TRASH,
                onClick = {
                    controller.clearSearchHistory()
                    onStatus(s.settingsClearSearchHistoryToast)
                }
            )
        }
        item(key = "reset_watched") {
            MobileSheetActionRow(
                title = s.settingsClearWatchHistory,
                subtitle = s.settingsClearWatchHistoryDesc(profileName),
                icon = KelpIconType.TRASH,
                onClick = {
                    onRequestConfirm(
                        MobilePendingConfirm(
                            title = s.settingsClearWatchHistory,
                            message = s.settingsClearWatchHistoryConfirmBody(profileName),
                            confirmLabel = s.settingsConfirmProceed,
                            onConfirm = {
                                controller.clearWatchedHistory()
                                onStatus(s.settingsClearWatchHistoryToast(profileName))
                            }
                        )
                    )
                }
            )
        }
        item(key = "reset_defaults") {
            MobileSheetActionRow(
                title = s.settingsResetDefaultsTitle,
                subtitle = s.settingsResetDefaultsDesc,
                icon = KelpIconType.REFRESH,
                trailingText = s.settingsResetAction,
                onClick = {
                    onRequestConfirm(
                        MobilePendingConfirm(
                            title = s.settingsResetDefaultsTitle,
                            message = s.settingsResetDefaultsConfirmBody,
                            confirmLabel = s.settingsResetAction,
                            onConfirm = {
                                controller.resetSettingsToDefaults()
                                onStatus(s.settingsResetDefaultsDoneToast)
                            }
                        )
                    )
                }
            )
        }
        item(key = "reset_profile") {
            MobileSheetActionRow(
                title = s.settingsClearProfileDataTitle,
                subtitle = s.settingsClearProfileDataDesc(profileName),
                icon = KelpIconType.TRASH,
                onClick = {
                    onRequestConfirm(
                        MobilePendingConfirm(
                            title = s.settingsClearProfileDataTitle,
                            message = s.settingsClearProfileDataConfirmBody(profileName),
                            confirmLabel = s.settingsConfirmProceed,
                            onConfirm = {
                                controller.clearActiveProfileData()
                                onStatus(s.settingsClearProfileDataDoneToast(profileName))
                            }
                        )
                    )
                }
            )
        }
        item(key = "reset_factory") {
            MobileSheetActionRow(
                title = s.settingsFactoryResetTitle,
                subtitle = s.settingsFactoryResetDesc,
                icon = KelpIconType.WARNING,
                trailingText = s.settingsFactoryResetAction,
                onClick = {
                    onRequestConfirm(
                        MobilePendingConfirm(
                            title = s.settingsFactoryResetConfirmTitle,
                            message = s.settingsFactoryResetConfirmBody,
                            confirmLabel = s.settingsFactoryResetAction,
                            onConfirm = {
                                controller.factoryResetToDefaults()
                                onFactoryResetComplete()
                            }
                        )
                    )
                }
            )
        }
    }
}

@Composable
private fun MobileStorageDiagnosticsCard(diagnostics: StorageAndMemoryDiagnostics) {
    val s = LocalKelpStrings.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MobilePalette.Elevated)
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = s.settingsDiagMemoryTitle,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = s.settingsDiagMemorySummary(
                imgUsed = formatOfflineBytes(diagnostics.imageCache.usedBytes),
                imgMax = formatOfflineBytes(diagnostics.imageCache.maxBytes),
                imgCount = diagnostics.imageCache.entryCount,
                tmdbEntries = diagnostics.tmdbCache.totalEntries
            ),
            color = MobilePalette.TextSecondary,
            fontSize = 12.sp,
            lineHeight = 17.sp
        )
        HorizontalDivider(color = MobilePalette.Divider)
        Text(
            text = s.settingsDiagDbTitle,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = s.settingsDiagDbSummary(
                dbSize = formatOfflineBytes(diagnostics.database.databaseSizeBytes),
                profiles = diagnostics.database.profileCount,
                watched = diagnostics.database.watchedCount,
                collections = diagnostics.database.collectionCount,
                addons = diagnostics.database.addonCount,
                cacheRows = diagnostics.database.metadataCacheCount
            ),
            color = MobilePalette.TextSecondary,
            fontSize = 12.sp,
            lineHeight = 17.sp
        )
    }
}

@Composable
private fun MobileSettingsGroupHeader(title: String) {
    Text(
        text = title.uppercase(),
        color = MobilePalette.TextMuted,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.1.sp,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> MobilePillGroupCard(
    title: String,
    options: List<Pair<T, String>>,
    selectedValue: T,
    onSelect: (T) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { (value, label) ->
                MobilePill(
                    text = label,
                    selected = value == selectedValue,
                    onClick = { onSelect(value) }
                )
            }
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
