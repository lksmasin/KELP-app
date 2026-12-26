package page.kelp.desktop

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import page.kelp.core.addon.AddonProtocolType
import page.kelp.core.addon.InstalledAddonEntry
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.KelpLanguage
import page.kelp.core.i18n.KelpStrings
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.model.PROFILE_STARTUP_PROMPT_ALWAYS
import page.kelp.core.model.PROFILE_STARTUP_PROMPT_MULTI
import page.kelp.core.model.PROFILE_STARTUP_PROMPT_NEVER
import page.kelp.core.model.formatOfflineBytes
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
import page.kelp.ui.LocalUiScaleDiagnostics
import page.kelp.ui.SettingsCategory
import page.kelp.ui.parseKelpHexColor

private data class TvPendingTextInputRequest(
    val title: String,
    val subtitle: String,
    val initialValue: String = "",
    val isSecret: Boolean = false,
    val onConfirm: (String) -> Unit
)

private data class TvPendingConfirmRequest(
    val title: String,
    val message: String,
    val confirmLabel: String,
    val onConfirm: () -> Unit
)

private enum class TvSettingsGroup {
    CONTENT,
    PLAYBACK,
    DATA,
    SYSTEM;

    fun localizedTitle(s: KelpStrings): String = when (this) {
        CONTENT -> s.settingsGroupContent
        PLAYBACK -> s.settingsGroupPlayback
        DATA -> s.settingsGroupData
        SYSTEM -> s.settingsGroupSystem
    }
}

private enum class TvWorkingCategory(
    val group: TvSettingsGroup,
    val category: SettingsCategory,
    val icon: KelpIconType
) {
    // Content & Sources
    ADDONS(TvSettingsGroup.CONTENT, SettingsCategory.ADDONS, KelpIconType.EXTENSION_ADDON),
    LOCAL_FOLDERS(TvSettingsGroup.CONTENT, SettingsCategory.LOCAL_STORAGE, KelpIconType.FOLDER),
    STREAMS(TvSettingsGroup.CONTENT, SettingsCategory.STREAMS, KelpIconType.FILTER),
    // Playback
    PLAYER(TvSettingsGroup.PLAYBACK, SettingsCategory.PLAYER, KelpIconType.PLAY),
    AUDIO(TvSettingsGroup.PLAYBACK, SettingsCategory.AUDIO, KelpIconType.AUDIO_WAVE),
    SUBTITLES(TvSettingsGroup.PLAYBACK, SettingsCategory.SUBTITLES, KelpIconType.SUBTITLES),
    DECODER(TvSettingsGroup.PLAYBACK, SettingsCategory.DECODER, KelpIconType.SLIDERS),
    // Devices & Data
    SYNC(TvSettingsGroup.DATA, SettingsCategory.QR_SYNC, KelpIconType.SYNC),
    OFFLINE(TvSettingsGroup.DATA, SettingsCategory.OFFLINE, KelpIconType.DOWNLOAD),
    STORAGE_BACKUP(TvSettingsGroup.DATA, SettingsCategory.DATA, KelpIconType.DATABASE),
    // App & System
    APPEARANCE(TvSettingsGroup.SYSTEM, SettingsCategory.APPEARANCE, KelpIconType.PALETTE),
    SCREENSAVER(TvSettingsGroup.SYSTEM, SettingsCategory.SCREENSAVER, KelpIconType.CLOCK),
    SYSTEM(TvSettingsGroup.SYSTEM, SettingsCategory.APP, KelpIconType.SETTINGS);

    fun localizedTitle(s: KelpStrings): String = when (this) {
        ADDONS -> s.settingsCatAddons
        LOCAL_FOLDERS -> s.settingsCatLocalFolders
        STREAMS -> s.settingsCatStreamsP2p
        PLAYER -> s.settingsCatPlayback
        AUDIO -> s.settingsCatAudioLang
        SUBTITLES -> s.settingsCatSubtitles
        DECODER -> s.settingsCatDecoderNet
        SYNC -> s.settingsCatSync
        OFFLINE -> s.settingsCatOffline
        STORAGE_BACKUP -> s.settingsCatBackupsStorage
        APPEARANCE -> s.settingsCatProfilesAppearance
        SCREENSAVER -> s.settingsCatScreensaver
        SYSTEM -> s.settingsCatSystemMaintenance
    }

    fun localizedDescription(s: KelpStrings): String = when (this) {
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
        SCREENSAVER -> s.settingsDescScreensaver
        SYSTEM -> s.settingsDescSystemMaintenance
    }
}

/**
 * Pure Desktop TV Settings Screen with full Mouse & Keyboard support.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun TvSettingsScreen(
    controller: KelpAppController,
    onCloseSettings: () -> Unit = {},
    onOpenProfileManager: () -> Unit = {},
    onPreviewScreensaver: () -> Unit = {}
) {
    val s = LocalKelpStrings.current
    val settings by controller.appSettings.collectAsState()
    val addons by controller.addonRegistry.installedAddons.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val profiles by controller.storage.profiles.collectAsState()
    val activeProfileDisplayName = if (KelpI18n.isDefaultMainProfileName(activeProfile.name)) {
        s.profileMainDefault
    } else {
        activeProfile.name
    }
    val offlineStorageStats by controller.offlineStorageStats.collectAsState()
    val syncConfig by controller.syncConfig.collectAsState()
    val syncStatus by controller.syncStatus.collectAsState()
    val syncPeers by controller.syncPeers.collectAsState()
    val updateState by controller.updateState.collectAsState()
    val clipboardManager = LocalClipboardManager.current

    var activeTvCategory by remember { mutableStateOf(TvWorkingCategory.ADDONS) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var selectedAddonForDetail by remember { mutableStateOf<InstalledAddonEntry?>(null) }
    var activeTextInputRequest by remember { mutableStateOf<TvPendingTextInputRequest?>(null) }
    var activeConfirmRequest by remember { mutableStateOf<TvPendingConfirmRequest?>(null) }
    var showAddSyncDeviceDialog by remember { mutableStateOf(false) }
    var showAdvancedSync by remember { mutableStateOf(false) }
    var showAdvancedGpuSettings by remember { mutableStateOf(false) }
    var diagnosticsRefreshTick by remember { mutableIntStateOf(0) }
    val desktopHwProfile = remember { page.kelp.core.player.DesktopHardwareProbe.probe() }
    val mpvBackendRef = controller.playerBackend as? page.kelp.core.player.LibMpvJnaBackend

    val launchDesktopAddonFilePicker: () -> Unit = {
        controller.scope.launch {
            val pickedPath = withContext(Dispatchers.IO) {
                runCatching {
                    val dialog = java.awt.FileDialog(null as java.awt.Frame?, s.addonFilePickerTitle, java.awt.FileDialog.LOAD)
                    dialog.filenameFilter = java.io.FilenameFilter { _, name ->
                        name.endsWith(".json", ignoreCase = true)
                    }
                    dialog.isVisible = true
                    val dir = dialog.directory
                    val file = dialog.file
                    dialog.dispose()
                    if (!dir.isNullOrBlank() && !file.isNullOrBlank()) java.io.File(dir, file).absolutePath else null
                }.getOrNull()
            }
            if (!pickedPath.isNullOrBlank()) {
                runCatching {
                    controller.addonRegistry.installAddonAutoDetectFromUrl(pickedPath)
                }.onSuccess { installed ->
                    statusBanner = s.settingsAddonInstalledToast(installed.manifest.name)
                }.onFailure { err ->
                    statusBanner = s.settingsAddonInstallError(err.message ?: "")
                }
            }
        }
    }

    val diagnostics = remember(
        activeTvCategory,
        diagnosticsRefreshTick,
        offlineStorageStats,
        addons.size,
        settings.imageMemoryCacheProfile,
        settings.playerDecoderMode,
        settings.playerBufferProfile,
        settings.desktopRenderResolution,
        settings.desktopVideoOutput,
        settings.desktopGpuApi,
        settings.desktopGpuProfile,
        settings.desktopHdrToneMapping,
        settings.desktopFastSeek
    ) {
        controller.getStorageAndMemoryDiagnostics()
    }

    val remoteAddons = remember(addons) { addons.filterNot { it.manifest.id == "local_disk" } }

    val categories = TvWorkingCategory.entries
    val leftRequesters = remember { List(categories.size) { FocusRequester() } }
    val activeCategoryIndex = categories.indexOf(activeTvCategory).coerceAtLeast(0)

    BackHandler(enabled = activeConfirmRequest != null || activeTextInputRequest != null || selectedAddonForDetail != null) {
        when {
            activeConfirmRequest != null -> activeConfirmRequest = null
            activeTextInputRequest != null -> activeTextInputRequest = null
            selectedAddonForDetail != null -> selectedAddonForDetail = null
        }
    }

    SuppressDesktopScreensaverWhileActive(active = activeConfirmRequest != null || activeTextInputRequest != null || showAddSyncDeviceDialog)

    // Right column item count depends on active view so every item gets an explicit FocusRequester
    val activeAddonDetail = selectedAddonForDetail?.let { sel ->
        remoteAddons.firstOrNull { it.manifest.id == sel.manifest.id } ?: sel
    }
    val rightItemCount = when (activeTvCategory) {
        TvWorkingCategory.ADDONS -> {
            if (activeAddonDetail != null) {
                val orderCount = if (remoteAddons.size > 1) 2 else 0
                val hasAuth = activeAddonDetail.manifest.authFields.isNotEmpty()
                val verifyCount = if (hasAuth) 1 else 0
                val logoutCount = if (hasAuth && activeAddonDetail.isAuthenticated) 1 else 0
                2 + orderCount + verifyCount + logoutCount + 1
            } else {
                2 + remoteAddons.size
            }
        }
        TvWorkingCategory.LOCAL_FOLDERS -> 2 + settings.localFolders.size
        TvWorkingCategory.STREAMS -> 10
        TvWorkingCategory.PLAYER -> 9
        TvWorkingCategory.AUDIO -> 6
        TvWorkingCategory.SUBTITLES -> 9
        TvWorkingCategory.DECODER -> 5 + (if (showAdvancedGpuSettings) 7 else 0)
        TvWorkingCategory.SYNC -> if (syncConfig.isConfigured) {
            2 + syncPeers.size + 3 + (if (showAdvancedSync) 6 else 0)
        } else {
            2
        }
        TvWorkingCategory.OFFLINE -> 6
        TvWorkingCategory.STORAGE_BACKUP -> 11
        TvWorkingCategory.APPEARANCE -> 6
        TvWorkingCategory.SCREENSAVER -> 6
        TvWorkingCategory.SYSTEM -> 9
    }

    val rightRequesters = remember(
        activeTvCategory,
        activeAddonDetail?.manifest?.id,
        rightItemCount,
        showAdvancedSync,
        showAdvancedGpuSettings
    ) {
        List(rightItemCount.coerceAtLeast(1)) { FocusRequester() }
    }

    var isLeftColumnFocused by remember { mutableStateOf(false) }
    var isRightColumnFocused by remember { mutableStateOf(false) }

    // Desktop: no dimming of the inactive column (only the text-input mode fades the category list).
    val leftColumnAlpha by animateFloatAsState(
        targetValue = if (activeTextInputRequest != null) 0.35f else 1.0f,
        animationSpec = tween(180),
        label = "tv_settings_left_alpha"
    )

    val rightColumnAlpha = 1.0f

    LaunchedEffect(Unit) {
        if (DesktopInputMode.isKeyboard) {
            withFrameNanos { }
            runCatching { leftRequesters[activeCategoryIndex].requestFocus() }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(horizontal = 56.dp, vertical = 36.dp),
        horizontalArrangement = Arrangement.spacedBy(56.dp)
    ) {
        // Left Column: Grouped Category Rail (disabled when text input keyboard is open)
        Column(
            modifier = Modifier
                .width(296.dp)
                .fillMaxHeight()
                .alpha(leftColumnAlpha)
                .focusProperties {
                    canFocus = activeTextInputRequest == null
                }
                .onFocusChanged { isLeftColumnFocused = it.hasFocus },
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = s.settingsTitle,
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Surface(
                    onClick = onCloseSettings,
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = Color(0xFF1F1F1F),
                        contentColor = Color.White,
                        focusedContainerColor = Color.White,
                        focusedContentColor = Color.Black
                    ),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                    modifier = Modifier.focusProperties { canFocus = false }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        KelpIcon(
                            icon = KelpIconType.ARROW_LEFT,
                            color = androidx.compose.material3.LocalContentColor.current,
                            size = 13.dp
                        )
                        Text(
                            text = s.commonBack,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .desktopVerticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
            categories.forEachIndexed { index, item ->
                if (index == 0 || categories[index - 1].group != item.group) {
                    Text(
                        text = item.group.localizedTitle(s).uppercase(),
                        color = Color(0xFF6E6E6E),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.1.sp,
                        modifier = Modifier.padding(
                            start = 14.dp,
                            top = if (index == 0) 2.dp else 12.dp,
                            bottom = 2.dp
                        )
                    )
                }
                val isSelected = item == activeTvCategory
                var isItemFocused by remember { mutableStateOf(false) }

                ListItem(
                    selected = isSelected,
                    onClick = {
                        selectedAddonForDetail = null
                        activeTextInputRequest = null
                        activeTvCategory = item
                        controller.selectSettingsCategory(item.category)
                        runCatching { rightRequesters.firstOrNull()?.requestFocus() }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(leftRequesters[index])
                        .tvActiveState { isItemFocused = it }
                        .onFocusChanged { state ->
                            if (state.isFocused && DesktopInputMode.isKeyboard &&
                                activeTvCategory != item && activeTextInputRequest == null
                            ) {
                                selectedAddonForDetail = null
                                activeTvCategory = item
                                controller.selectSettingsCategory(item.category)
                            }
                        }
                        .onPreviewKeyEvent { event ->
                            if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                when (event.nativeKeyEvent.keyCode) {
                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                        if (index > 0) {
                                            runCatching { leftRequesters[index - 1].requestFocus() }
                                        }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                                        if (index < categories.lastIndex) {
                                            runCatching { leftRequesters[index + 1].requestFocus() }
                                        }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_LEFT -> true
                                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                        runCatching { rightRequesters.firstOrNull()?.requestFocus() }
                                        true
                                    }
                                    else -> false
                                }
                            } else {
                                false
                            }
                        },
                    colors = ListItemDefaults.colors(
                        containerColor = Color.Transparent,
                        focusedContainerColor = Color.White,
                        selectedContainerColor = Color(0xFF1A1A1A),
                        focusedSelectedContainerColor = Color.White,
                        contentColor = Color.White,
                        focusedContentColor = Color.Black,
                        selectedContentColor = Color.White,
                        focusedSelectedContentColor = Color.Black
                    ),
                    leadingContent = {
                        KelpIcon(
                            icon = item.icon,
                            color = if (isItemFocused) Color.Black else if (isSelected) Color.White else Color(0xFF8E8E8E),
                            size = 18.dp
                        )
                    },
                    headlineContent = {
                        Text(
                            text = item.localizedTitle(s),
                            fontSize = 14.sp,
                            fontWeight = if (isSelected || isItemFocused) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    supportingContent = {
                        val liveSub = when (item) {
                            TvWorkingCategory.ADDONS -> s.settingsSummaryAddons(remoteAddons.size)
                            TvWorkingCategory.LOCAL_FOLDERS -> if (settings.localStorageEnabled) {
                                s.settingsSummaryLocalFolders(settings.localFolders.size)
                            } else {
                                s.commonOff
                            }
                            TvWorkingCategory.STREAMS -> when (settings.streamDefaultSortMode.lowercase()) {
                                "addon_order" -> s.streamSortAddonOrder
                                "resolution" -> s.streamSortResolution
                                "language" -> s.streamSortLanguage
                                else -> s.streamSortRecommended
                            }
                            TvWorkingCategory.PLAYER -> "${s.settingsSeekStepOption(settings.seekStepSeconds)}  •  ${if (settings.autoFrameRateEnabled) "AFR" else s.playerResizeFit}"
                            TvWorkingCategory.AUDIO -> when (settings.preferredAudioLanguage.lowercase()) {
                                "cs" -> s.settingsLangCzech
                                "sk" -> s.settingsLangSlovak
                                "en" -> s.settingsLangEnglish
                                "original" -> s.settingsLangOriginal
                                else -> s.settingsLangFollowApp
                            }
                            TvWorkingCategory.SUBTITLES -> when (settings.subtitleEncoding.lowercase()) {
                                "utf-8" -> s.settingsSubEncodingUtf8
                                "windows-1250" -> s.settingsSubEncodingCp1250
                                "iso-8859-2" -> s.settingsSubEncodingIso2
                                else -> s.settingsSubEncodingAuto
                            }
                            TvWorkingCategory.DECODER -> {
                                val plan = page.kelp.core.player.DesktopHardwareProbe.resolvePlan(
                                    settings.toPlayerEngineConfig(),
                                    desktopHwProfile,
                                    nativeHostEnabled = desktopHwProfile.supportsNativeGpuWindow
                                )
                                if (plan.useNativeGpuWindow) {
                                    "GPU • ${plan.gpuApi} • ${plan.hwdec.substringBefore(',')}"
                                } else {
                                    "SW • ${settings.desktopRenderResolution}"
                                }
                            }
                            TvWorkingCategory.SYNC -> if (syncConfig.isConfigured) {
                                s.syncPairedDevicesTitle(syncPeers.size)
                            } else {
                                s.syncDisabled
                            }
                            TvWorkingCategory.OFFLINE -> formatOfflineBytes(offlineStorageStats.usedBytes)
                            TvWorkingCategory.STORAGE_BACKUP -> formatOfflineBytes(diagnostics.database.databaseSizeBytes)
                            TvWorkingCategory.APPEARANCE -> "$activeProfileDisplayName  •  ${KelpLanguage.fromCode(settings.language).nativeName}"
                            TvWorkingCategory.SCREENSAVER -> if (settings.menuScreensaverMinutes > 0) {
                                s.screensaverMinutesOption(settings.menuScreensaverMinutes)
                            } else {
                                s.commonOff
                            }
                            TvWorkingCategory.SYSTEM -> updateState.currentVersion
                        }
                        Text(
                            text = liveSub,
                            color = if (isItemFocused) Color.Black.copy(alpha = 0.72f) else Color(0xFF7D7D7D),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
            }
        }

        // Right Column: Active Category Options or Trapped Text Input Keyboard
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .alpha(rightColumnAlpha)
                .onFocusChanged { isRightColumnFocused = it.hasFocus }
                .onPreviewKeyEvent { event ->
                    if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                        (event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BACK ||
                            event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_ESCAPE)
                    ) {
                        when {
                            activeTextInputRequest != null -> {
                                activeTextInputRequest = null
                                true
                            }
                            selectedAddonForDetail != null -> {
                                selectedAddonForDetail = null
                                true
                            }
                            isRightColumnFocused -> {
                                runCatching { leftRequesters[activeCategoryIndex].requestFocus() }
                                true
                            }
                            else -> false
                        }
                    } else {
                        false
                    }
                },
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val pendingInput = activeTextInputRequest
            if (pendingInput != null) {
                TvMinimalDpadTextInputPane(
                    request = pendingInput,
                    onCancel = {
                        activeTextInputRequest = null
                    },
                    onSubmit = { value ->
                        val callback = pendingInput.onConfirm
                        activeTextInputRequest = null
                        callback(value)
                    }
                )
            } else {
                // Header
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = activeTvCategory.localizedTitle(s),
                        color = Color.White,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (activeTvCategory == TvWorkingCategory.DECODER) {
                            s.settingsDescDecoderNetDesktop
                        } else {
                            activeTvCategory.localizedDescription(s)
                        },
                        color = Color(0xFF8E8E8E),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!statusBanner.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF161616))
                                .border(1.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = statusBanner!!,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                val returnToLeftColumn = {
                    runCatching { leftRequesters[activeCategoryIndex].requestFocus() }
                    Unit
                }

                when (activeTvCategory) {
                    TvWorkingCategory.ADDONS -> {
                        if (activeAddonDetail != null) {
                            val addonIndex = remoteAddons.indexOfFirst { it.manifest.id == activeAddonDetail.manifest.id }
                            TvAddonDetailList(
                                entry = activeAddonDetail,
                                addonIndex = addonIndex,
                                totalAddons = remoteAddons.size,
                                controller = controller,
                                requesters = rightRequesters,
                                onReturnLeft = returnToLeftColumn,
                                onStatusMessage = { statusBanner = it },
                                onRequestConfirm = { activeConfirmRequest = it },
                                onBack = { selectedAddonForDetail = null }
                            )
                        } else {
                            TvAddonsList(
                                addons = remoteAddons,
                                controller = controller,
                                requesters = rightRequesters,
                                onReturnLeft = returnToLeftColumn,
                                onStatusMessage = { statusBanner = it },
                                onRequestTextInput = { activeTextInputRequest = it },
                                onInstallFromFile = launchDesktopAddonFilePicker,
                                onSelectAddon = { selectedAddonForDetail = it }
                            )
                        }
                    }

                    TvWorkingCategory.LOCAL_FOLDERS -> {
                        DesktopLazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                TvMonochromeSwitchItem(
                                    title = s.settingsLocalFoldersToggleTitle,
                                    subtitle = s.settingsLocalFoldersToggleDesc,
                                    checked = settings.localStorageEnabled,
                                    onToggle = {
                                        controller.updateSettings { it.copy(localStorageEnabled = !it.localStorageEnabled) }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(0, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsLocalFolderAddTitle,
                                    subtitle = s.settingsLocalFolderAddDesc,
                                    trailingText = s.commonAdd,
                                    icon = KelpIconType.FOLDER,
                                    onClick = {
                                        activeTextInputRequest = TvPendingTextInputRequest(
                                            title = s.settingsLocalFolderAddTitle,
                                            subtitle = s.settingsLocalFolderAddPrompt,
                                            initialValue = "",
                                            isSecret = false,
                                            onConfirm = { rawPath ->
                                                val clean = rawPath.trim()
                                                if (controller.addLocalMediaFolder(clean)) {
                                                    statusBanner = s.settingsLocalFolderAddedToast(clean)
                                                }
                                            }
                                        )
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(1, rightRequesters, returnToLeftColumn)
                                )
                            }
                            if (settings.localFolders.isNotEmpty()) {
                                item { TvMonochromeSectionHeader(s.settingsSectionLocalFolders) }
                                itemsIndexed(
                                    items = settings.localFolders,
                                    key = { idx, path -> "desktop_local_folder_${idx}_$path" }
                                ) { folderIdx, path ->
                                    TvMonochromeActionItem(
                                        title = path.substringAfterLast('/').substringAfterLast('\\').ifBlank { path },
                                        subtitle = path,
                                        trailingText = s.settingsLocalFolderRemoveAction,
                                        icon = KelpIconType.TRASH,
                                        onClick = {
                                            controller.removeLocalMediaFolder(path)
                                            statusBanner = s.settingsLocalFolderRemovedToast(path)
                                        },
                                        modifier = Modifier.tvSettingsRightItemNav(2 + folderIdx, rightRequesters, returnToLeftColumn)
                                    )
                                }
                            }
                        }
                    }

                    TvWorkingCategory.SYNC -> {
                        val afterPeers = 2 + syncPeers.size
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Compact Sync status card (QR & 6-char code open in dedicated modal)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF101010), RoundedCornerShape(10.dp))
                                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                KelpIcon(icon = KelpIconType.SYNC, color = Color.White, size = 24.dp)
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = if (syncConfig.isConfigured) s.syncActiveE2ee else s.syncDisabled,
                                        color = Color.White,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = syncStatus.statusText,
                                        color = Color(0xFFB3B3B3),
                                        fontSize = 12.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (syncConfig.isConfigured) {
                                    Text(
                                        text = s.syncPairedDevicesTitle(syncPeers.size),
                                        color = Color(0xFFD0D0D0),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            DesktopLazyColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentPadding = PaddingValues(vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (!syncConfig.isConfigured) {
                                    item {
                                        TvMonochromeActionItem(
                                            title = s.syncOnboardStartTitle,
                                            subtitle = s.syncOnboardStartDesc,
                                            trailingText = s.syncEnableBtn,
                                            icon = KelpIconType.QR_CODE,
                                            onClick = {
                                                controller.syncCoordinator.enableNewSyncGroup()
                                                statusBanner = s.syncStatusEnabledToast
                                                showAddSyncDeviceDialog = true
                                                controller.syncCoordinator.generateShortPairCode { _, _ -> }
                                            },
                                            modifier = Modifier.tvSettingsRightItemNav(0, rightRequesters, returnToLeftColumn)
                                        )
                                    }
                                    item {
                                        TvMonochromeActionItem(
                                            title = s.syncOnboardJoinTitle,
                                            subtitle = s.syncOnboardJoinDesc,
                                            trailingText = s.syncPairByCodeBtn,
                                            icon = KelpIconType.KEY,
                                            onClick = {
                                                activeTextInputRequest = TvPendingTextInputRequest(
                                                    title = s.syncPairTitleFromPhoneTv,
                                                    subtitle = s.syncPairPromptDesktopShort,
                                                    onConfirm = { raw ->
                                                        controller.syncCoordinator.pairFromQrOrCode(raw) { _, msg ->
                                                            statusBanner = msg
                                                        }
                                                    }
                                                )
                                            },
                                            modifier = Modifier.tvSettingsRightItemNav(1, rightRequesters, returnToLeftColumn)
                                        )
                                    }
                                } else {
                                    item {
                                        TvMonochromeActionItem(
                                            title = if (syncStatus.runState == SyncRunState.SYNCING) s.syncSyncing else s.syncNow,
                                            subtitle = s.syncNowDesc,
                                            trailingText = s.commonStart,
                                            icon = KelpIconType.SYNC,
                                            onClick = { controller.syncCoordinator.syncNow() },
                                            modifier = Modifier.tvSettingsRightItemNav(0, rightRequesters, returnToLeftColumn)
                                        )
                                    }
                                    item {
                                        TvMonochromeActionItem(
                                            title = s.syncAddDeviceBtn,
                                            subtitle = s.syncAddDeviceModalHint,
                                            trailingText = syncStatus.activeShortPairCode ?: s.onboardingShowQrBtn,
                                            icon = KelpIconType.QR_CODE,
                                            onClick = {
                                                showAddSyncDeviceDialog = true
                                                if (syncStatus.activeShortPairCode.isNullOrBlank()) {
                                                    controller.syncCoordinator.generateShortPairCode { _, _ -> }
                                                }
                                            },
                                            modifier = Modifier.tvSettingsRightItemNav(1, rightRequesters, returnToLeftColumn)
                                        )
                                    }

                                    item { TvMonochromeSectionHeader(s.syncPairedDevicesTitle(syncPeers.size)) }
                                    if (syncPeers.isEmpty()) {
                                        item {
                                            Text(
                                                text = s.syncNoOtherDevicesHint,
                                                color = Color(0xFF8A8A8A),
                                                fontSize = 12.sp,
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                                            )
                                        }
                                    } else {
                                        itemsIndexed(
                                            items = syncPeers,
                                            key = { _, peer -> "desktop_sync_peer_${peer.deviceId}" }
                                        ) { peerIdx, peer ->
                                            val peerIcon = when (peer.platform) {
                                                SyncPlatformKind.ANDROID_TV -> KelpIconType.LIVE_TV
                                                SyncPlatformKind.ANDROID_MOBILE -> KelpIconType.PHONE
                                                SyncPlatformKind.DESKTOP -> KelpIconType.DESKTOP
                                            }
                                            val peerSub = buildList {
                                                add(peer.platform.localizedLabel(s))
                                                if (peer.isOnlineOnLan && !peer.lastHost.isNullOrBlank()) {
                                                    add(s.syncPeerLanOnline(peer.lastHost!!))
                                                } else {
                                                    add(s.syncPeerRemoteOffline)
                                                }
                                            }.joinToString("  •  ")
                                            TvMonochromeActionItem(
                                                title = peer.name,
                                                subtitle = peerSub,
                                                trailingText = s.syncRemoveDeviceAction,
                                                icon = peerIcon,
                                                onClick = {
                                                    activeConfirmRequest = TvPendingConfirmRequest(
                                                        title = s.syncRemoveDeviceConfirmTitle,
                                                        message = s.syncRemoveDeviceConfirmBody(peer.name),
                                                        confirmLabel = s.syncRemoveDeviceAction,
                                                        onConfirm = {
                                                            controller.syncCoordinator.removeSyncedDevice(peer.deviceId) { ok ->
                                                                if (ok) statusBanner = "${peer.name}: ${s.syncRemoveDeviceAction}"
                                                            }
                                                        }
                                                    )
                                                },
                                                modifier = Modifier.tvSettingsRightItemNav(2 + peerIdx, rightRequesters, returnToLeftColumn)
                                            )
                                        }
                                    }

                                    item {
                                        TvMonochromeSwitchItem(
                                            title = s.syncAddonsLiveTvTitle,
                                            subtitle = s.syncAddonsLiveTvDesc,
                                            checked = syncConfig.syncAddons && syncConfig.syncLiveTv,
                                            onToggle = {
                                                val next = !(syncConfig.syncAddons && syncConfig.syncLiveTv)
                                                controller.syncCoordinator.updateConfig {
                                                    it.copy(syncAddons = next, syncLiveTv = next)
                                                }
                                            },
                                            modifier = Modifier.tvSettingsRightItemNav(afterPeers, rightRequesters, returnToLeftColumn)
                                        )
                                    }
                                    item {
                                        TvMonochromeSwitchItem(
                                            title = s.syncSharedSettingsTitleMobile,
                                            subtitle = s.syncSharedSettingsDescMobile,
                                            checked = syncConfig.syncSettings,
                                            onToggle = {
                                                controller.syncCoordinator.updateConfig {
                                                    it.copy(syncSettings = !it.syncSettings)
                                                }
                                            },
                                            modifier = Modifier.tvSettingsRightItemNav(afterPeers + 1, rightRequesters, returnToLeftColumn)
                                        )
                                    }
                                    item {
                                        TvMonochromeActionItem(
                                            title = if (showAdvancedSync) s.settingsAdvancedToggleHide else s.settingsAdvancedToggleShow,
                                            subtitle = s.syncAdvancedTitle,
                                            trailingText = if (showAdvancedSync) "▲" else "▼",
                                            icon = KelpIconType.SLIDERS,
                                            onClick = { showAdvancedSync = !showAdvancedSync },
                                            modifier = Modifier.tvSettingsRightItemNav(afterPeers + 2, rightRequesters, returnToLeftColumn)
                                        )
                                    }
                                    if (showAdvancedSync) {
                                        item {
                                            TvMonochromeSwitchItem(
                                                title = s.syncLanTitleDesktop,
                                                subtitle = s.syncLanDescDesktop,
                                                checked = syncConfig.lanSyncEnabled && syncConfig.allowRemoteOpen,
                                                onToggle = {
                                                    val next = !(syncConfig.lanSyncEnabled && syncConfig.allowRemoteOpen)
                                                    controller.syncCoordinator.updateConfig {
                                                        it.copy(lanSyncEnabled = next, allowRemoteOpen = next)
                                                    }
                                                },
                                                modifier = Modifier.tvSettingsRightItemNav(afterPeers + 3, rightRequesters, returnToLeftColumn)
                                            )
                                        }
                                        item {
                                            TvMonochromeSwitchItem(
                                                title = s.syncRelayTitle,
                                                subtitle = s.syncRelayDesc,
                                                checked = syncConfig.remoteRelayEnabled,
                                                onToggle = {
                                                    controller.syncCoordinator.updateConfig { it.copy(remoteRelayEnabled = !it.remoteRelayEnabled) }
                                                },
                                                modifier = Modifier.tvSettingsRightItemNav(afterPeers + 4, rightRequesters, returnToLeftColumn)
                                            )
                                        }
                                        item {
                                            TvMonochromeActionItem(
                                                title = s.syncRelayServerTitle,
                                                subtitle = syncConfig.relayBaseUrl,
                                                trailingText = s.commonChange,
                                                icon = KelpIconType.SLIDERS,
                                                onClick = {
                                                    activeTextInputRequest = TvPendingTextInputRequest(
                                                        title = s.syncRelayServerModalTitle,
                                                        subtitle = s.syncRelayServerDefaultHint(SyncConfig.DEFAULT_RELAY_BASE_URL),
                                                        initialValue = syncConfig.relayBaseUrl,
                                                        onConfirm = { url ->
                                                            val clean = url.trim().trimEnd('/').ifBlank { SyncConfig.DEFAULT_RELAY_BASE_URL }
                                                            controller.syncCoordinator.updateConfig { it.copy(relayBaseUrl = clean) }
                                                            statusBanner = s.syncRelayServerSavedToast(clean)
                                                        }
                                                    )
                                                },
                                                modifier = Modifier.tvSettingsRightItemNav(afterPeers + 5, rightRequesters, returnToLeftColumn)
                                            )
                                        }
                                        item {
                                            TvMonochromeActionItem(
                                                title = s.syncCopyKey256,
                                                subtitle = s.syncCopyKeyDesc,
                                                trailingText = s.commonCopy,
                                                icon = KelpIconType.COPY,
                                                onClick = {
                                                    clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(syncConfig.syncKeyBase64Url))
                                                    statusBanner = s.syncKeyCopiedToast
                                                },
                                                modifier = Modifier.tvSettingsRightItemNav(afterPeers + 6, rightRequesters, returnToLeftColumn)
                                            )
                                        }
                                        item {
                                            TvMonochromeActionItem(
                                                title = s.syncPairOtherGroup,
                                                subtitle = s.syncPairOtherGroupDesktopDesc,
                                                trailingText = s.syncPairByCodeBtn,
                                                icon = KelpIconType.LINK,
                                                onClick = {
                                                    activeTextInputRequest = TvPendingTextInputRequest(
                                                        title = s.syncPairCodeLabel,
                                                        subtitle = s.syncPairPromptShort,
                                                        onConfirm = { raw ->
                                                            controller.syncCoordinator.pairFromQrOrCode(raw) { _, msg ->
                                                                statusBanner = msg
                                                            }
                                                        }
                                                    )
                                                },
                                                modifier = Modifier.tvSettingsRightItemNav(afterPeers + 7, rightRequesters, returnToLeftColumn)
                                            )
                                        }
                                        item {
                                            TvMonochromeActionItem(
                                                title = s.syncDisconnectDesktopTitle,
                                                subtitle = s.syncDisconnectDesktopDesc,
                                                trailingText = s.syncDisconnectBtn,
                                                icon = KelpIconType.TRASH,
                                                onClick = {
                                                    activeConfirmRequest = TvPendingConfirmRequest(
                                                        title = s.syncDisconnectDesktopTitle,
                                                        message = s.settingsDisconnectSyncConfirmBody,
                                                        confirmLabel = s.syncDisconnectBtn,
                                                        onConfirm = {
                                                            controller.syncCoordinator.disconnectSync(clearKey = true)
                                                            statusBanner = s.syncDisconnectedToast
                                                        }
                                                    )
                                                },
                                                modifier = Modifier.tvSettingsRightItemNav(afterPeers + 8, rightRequesters, returnToLeftColumn)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    TvWorkingCategory.PLAYER -> {
                        val seekOptions = listOf(
                            "5" to s.settingsSeekStepOption(5),
                            "10" to s.settingsSeekStepOption(10),
                            "15" to s.settingsSeekStepOption(15),
                            "30" to s.settingsSeekStepOption(30)
                        )
                        val resizeOptions = listOf(
                            "fit" to s.playerResizeFit,
                            "zoom" to s.playerResizeFillCrop,
                            "fill" to s.playerResizeStretch
                        )
                        val skipIntroOptions = listOf(
                            "off" to s.settingsSkipIntroModeOff,
                            "button" to s.settingsSkipIntroModeButton,
                            "auto" to s.settingsSkipIntroModeAuto
                        )
                        val countdownOptions = listOf(
                            "5" to s.settingsSeekStepOption(5),
                            "10" to s.settingsSeekStepOption(10),
                            "12" to s.settingsSeekStepOption(12),
                            "15" to s.settingsSeekStepOption(15),
                            "20" to s.settingsSeekStepOption(20)
                        )
                        val speedOptions = listOf(
                            "0.75" to "0.75×",
                            "1.0" to s.playerSpeedNormal,
                            "1.25" to "1.25×",
                            "1.5" to "1.5×",
                            "1.75" to "1.75×",
                            "2.0" to "2.0×"
                        )
                        val selectedSpeedStr = when {
                            kotlin.math.abs(settings.defaultPlaybackSpeed - 0.75f) < 0.05f -> "0.75"
                            kotlin.math.abs(settings.defaultPlaybackSpeed - 1.25f) < 0.05f -> "1.25"
                            kotlin.math.abs(settings.defaultPlaybackSpeed - 1.5f) < 0.05f -> "1.5"
                            kotlin.math.abs(settings.defaultPlaybackSpeed - 1.75f) < 0.05f -> "1.75"
                            kotlin.math.abs(settings.defaultPlaybackSpeed - 2.0f) < 0.05f -> "2.0"
                            else -> "1.0"
                        }

                        DesktopLazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                TvMonochromeSwitchItem(
                                    title = s.settingsAfrTitle,
                                    subtitle = s.settingsAfrDesktopDesc,
                                    checked = settings.autoFrameRateEnabled,
                                    onToggle = {
                                        controller.updateSettings { it.copy(autoFrameRateEnabled = !it.autoFrameRateEnabled) }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(0, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsSeekStepTitle,
                                    options = seekOptions,
                                    selectedValue = settings.seekStepSeconds.toString(),
                                    onSelect = { v -> controller.updateSettings { it.copy(seekStepSeconds = v.toIntOrNull() ?: 10) } },
                                    index = 1,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsDefaultResizeTitle,
                                    options = resizeOptions,
                                    selectedValue = settings.defaultResizeMode,
                                    onSelect = { v -> controller.updateSettings { it.copy(defaultResizeMode = v) } },
                                    index = 2,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsSkipIntroModeTitle,
                                    options = skipIntroOptions,
                                    selectedValue = settings.effectiveSkipIntroMode,
                                    onSelect = { v -> controller.updateSettings { it.copy(skipIntroMode = v) } },
                                    index = 3,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeSwitchItem(
                                    title = s.settingsUpNextTitle,
                                    subtitle = s.settingsUpNextDesc,
                                    checked = settings.upNextPopupEnabled,
                                    onToggle = {
                                        controller.updateSettings { it.copy(upNextPopupEnabled = !it.upNextPopupEnabled) }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(4, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeSwitchItem(
                                    title = s.settingsAutoPlayNextTitle,
                                    subtitle = s.settingsAutoPlayNextDesc,
                                    checked = settings.autoPlayNextEpisodeEnabled,
                                    onToggle = {
                                        controller.updateSettings { it.copy(autoPlayNextEpisodeEnabled = !it.autoPlayNextEpisodeEnabled) }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(5, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsUpNextCountdownTitle,
                                    options = countdownOptions,
                                    selectedValue = settings.upNextCountdownSeconds.toString(),
                                    onSelect = { v -> controller.updateSettings { it.copy(upNextCountdownSeconds = v.toIntOrNull() ?: 12) } },
                                    index = 6,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeSwitchItem(
                                    title = s.settingsResumePlaybackTitle,
                                    subtitle = s.settingsResumePlaybackDesc,
                                    checked = settings.resumePlaybackEnabled,
                                    onToggle = {
                                        controller.updateSettings { it.copy(resumePlaybackEnabled = !it.resumePlaybackEnabled) }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(7, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsDefaultSpeedTitle,
                                    options = speedOptions,
                                    selectedValue = selectedSpeedStr,
                                    onSelect = { v -> controller.updateSettings { it.copy(defaultPlaybackSpeed = v.toFloatOrNull() ?: 1.0f) } },
                                    index = 8,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                        }
                    }

                    TvWorkingCategory.AUDIO -> {
                        val audioLangOptions = listOf(
                            "app" to s.settingsLangFollowApp,
                            "cs" to s.settingsLangCzech,
                            "sk" to s.settingsLangSlovak,
                            "en" to s.settingsLangEnglish,
                            "original" to s.settingsLangOriginal
                        )
                        val subLangOptions = listOf(
                            "off" to s.commonOff,
                            "app" to s.settingsLangFollowApp,
                            "cs" to s.settingsLangCzech,
                            "sk" to s.settingsLangSlovak,
                            "en" to s.settingsLangEnglish
                        )
                        val channelOptions = listOf(
                            "auto" to s.settingsAudioChannelsAuto,
                            "stereo" to s.settingsAudioChannelsStereo
                        )
                        DesktopLazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsPreferredAudioLangTitle,
                                    options = audioLangOptions,
                                    selectedValue = settings.preferredAudioLanguage,
                                    onSelect = { v -> controller.updateSettings { it.copy(preferredAudioLanguage = v) } },
                                    index = 0,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsPreferredSubLangTitle,
                                    options = subLangOptions,
                                    selectedValue = settings.preferredSubtitleLanguage,
                                    onSelect = { v -> controller.updateSettings { it.copy(preferredSubtitleLanguage = v) } },
                                    index = 1,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsAudioChannelsTitle,
                                    options = channelOptions,
                                    selectedValue = settings.audioChannelMode,
                                    onSelect = { v -> controller.updateSettings { it.copy(audioChannelMode = v) } },
                                    index = 2,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeSwitchItem(
                                    title = s.settingsLoudnessNormTitle,
                                    subtitle = s.settingsLoudnessNormDesc,
                                    checked = settings.audioLoudnessNormEnabled,
                                    onToggle = {
                                        controller.updateSettings { it.copy(audioLoudnessNormEnabled = !it.audioLoudnessNormEnabled) }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(3, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeSwitchItem(
                                    title = s.settingsAudioPassthroughTitle,
                                    subtitle = s.settingsAudioPassthroughDesc,
                                    checked = settings.audioPassthroughEnabled,
                                    onToggle = {
                                        controller.updateSettings { it.copy(audioPassthroughEnabled = !it.audioPassthroughEnabled) }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(4, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeSwitchItem(
                                    title = s.settingsAudioExclusiveTitle,
                                    subtitle = s.settingsAudioExclusiveDesc,
                                    checked = settings.audioExclusiveEnabled,
                                    onToggle = {
                                        controller.updateSettings { it.copy(audioExclusiveEnabled = !it.audioExclusiveEnabled) }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(5, rightRequesters, returnToLeftColumn)
                                )
                            }
                        }
                    }

                    TvWorkingCategory.DECODER -> {
                        val resolvedPlan = remember(
                            settings.playerDecoderMode,
                            settings.playerBufferProfile,
                            settings.desktopVideoOutput,
                            settings.desktopGpuApi,
                            settings.desktopGpuProfile,
                            settings.desktopHdrToneMapping,
                            settings.desktopFastSeek,
                            desktopHwProfile
                        ) {
                            mpvBackendRef?.resolveCurrentPlan()
                                ?: page.kelp.core.player.DesktopHardwareProbe.resolvePlan(
                                    settings.toPlayerEngineConfig(),
                                    desktopHwProfile,
                                    nativeHostEnabled = desktopHwProfile.supportsNativeGpuWindow
                                )
                        }
                        val isWindows = desktopHwProfile.osKind == page.kelp.core.player.DesktopOsKind.WINDOWS
                        val desktopDecoderOptions = buildList {
                            add("auto" to s.settingsDesktopHwdecAuto)
                            if (isWindows) {
                                add("d3d11va" to s.settingsDesktopHwdecD3d11va)
                            } else {
                                add("vaapi" to s.settingsDesktopHwdecVaapi)
                                add("nvdec" to s.settingsDesktopHwdecNvdec)
                            }
                            add("vulkan" to s.settingsDesktopHwdecVulkan)
                            add("hw" to s.settingsDesktopHwdecCopyback)
                            add("sw" to s.settingsDesktopHwdecCpuOnly)
                        }
                        val validDecoderValues = desktopDecoderOptions.map { it.first }.toSet()
                        val selectedDecoder = settings.playerDecoderMode.lowercase().takeIf { it in validDecoderValues } ?: "auto"

                        val voOptions = listOf(
                            "auto" to s.settingsDesktopVoAuto,
                            "gpu" to s.settingsDesktopVoGpu,
                            "gpu-next" to s.settingsDesktopVoGpuNext,
                            "sw" to s.settingsDesktopVoSw
                        )
                        val gpuApiOptions = buildList {
                            add("auto" to s.settingsDesktopGpuApiAuto)
                            add("vulkan" to s.settingsDesktopGpuApiVulkan)
                            add("opengl" to s.settingsDesktopGpuApiOpenGl)
                            if (isWindows) {
                                add("d3d11" to s.settingsDesktopGpuApiD3d11)
                            }
                        }
                        val validGpuApiValues = gpuApiOptions.map { it.first }.toSet()
                        val selectedGpuApi = settings.desktopGpuApi.lowercase().takeIf { it in validGpuApiValues } ?: "auto"

                        val gpuProfileOptions = listOf(
                            "auto" to s.settingsDesktopGpuProfileAuto,
                            "fast" to s.settingsDesktopGpuProfileFast,
                            "default" to s.settingsDesktopGpuProfileDefault,
                            "high-quality" to s.settingsDesktopGpuProfileHq
                        )
                        val hdrToneOptions = listOf(
                            "auto" to s.settingsDesktopHdrToneAuto,
                            "hable" to s.settingsDesktopHdrToneHable,
                            "bt.2390" to s.settingsDesktopHdrToneBt2390,
                            "spline" to s.settingsDesktopHdrToneSpline,
                            "reinhard" to s.settingsDesktopHdrToneReinhard,
                            "clip" to s.settingsDesktopHdrToneClip
                        )
                        val renderResOptions = listOf(
                            "720p" to s.settingsDesktopRenderRes720,
                            "1080p" to s.settingsDesktopRenderRes1080,
                            "1440p" to s.settingsDesktopRenderRes1440,
                            "2160p" to s.settingsDesktopRenderRes2160
                        )
                        val deinterlaceOptions = listOf(
                            "auto" to s.commonAuto,
                            "yes" to s.commonOn,
                            "no" to s.commonOff
                        )
                        val bufferOptions = listOf(
                            "low" to s.settingsBufferLow,
                            "balanced" to s.settingsBufferBalanced,
                            "high" to s.settingsBufferHigh,
                            "max" to s.settingsBufferMax
                        )
                        val timeoutOptions = listOf(
                            "15" to s.settingsSeekStepOption(15),
                            "25" to s.settingsSeekStepOption(25),
                            "45" to s.settingsSeekStepOption(45)
                        )
                        DesktopLazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFF101010))
                                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "${s.settingsDesktopHwDetectedLabel}: ${desktopHwProfile.gpuSummary}",
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${s.settingsDesktopActiveConfigLabel}: ${resolvedPlan.compactSummary()}",
                                        color = Color(0xFFB3B3B3),
                                        fontSize = 12.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsDecoderModeTitle,
                                    options = desktopDecoderOptions,
                                    selectedValue = selectedDecoder,
                                    onSelect = { v ->
                                        controller.updateSettings { it.copy(playerDecoderMode = v) }
                                        diagnosticsRefreshTick++
                                    },
                                    index = 0,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsBufferProfileTitle,
                                    options = bufferOptions,
                                    selectedValue = settings.playerBufferProfile,
                                    onSelect = { v ->
                                        controller.updateSettings { it.copy(playerBufferProfile = v) }
                                        diagnosticsRefreshTick++
                                    },
                                    index = 1,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsNetworkTimeoutTitle,
                                    options = timeoutOptions,
                                    selectedValue = settings.playerNetworkTimeoutSec.toString(),
                                    onSelect = { v -> controller.updateSettings { it.copy(playerNetworkTimeoutSec = v.toIntOrNull() ?: 25) } },
                                    index = 2,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeSwitchItem(
                                    title = s.settingsDesktopFastSeekTitle,
                                    subtitle = s.settingsDesktopFastSeekDesc,
                                    checked = settings.desktopFastSeek,
                                    onToggle = {
                                        controller.updateSettings { it.copy(desktopFastSeek = !it.desktopFastSeek) }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(3, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = if (showAdvancedGpuSettings) s.settingsDesktopAdvancedGpuHide else s.settingsDesktopAdvancedGpuShow,
                                    subtitle = s.settingsDesktopAdvancedGpuDesc,
                                    trailingText = if (showAdvancedGpuSettings) "▲" else "▼",
                                    icon = KelpIconType.SLIDERS,
                                    onClick = { showAdvancedGpuSettings = !showAdvancedGpuSettings },
                                    modifier = Modifier.tvSettingsRightItemNav(4, rightRequesters, returnToLeftColumn)
                                )
                            }
                            if (showAdvancedGpuSettings) {
                                item {
                                    TvMonochromeChoiceItem(
                                        title = s.settingsDesktopVideoOutputTitle,
                                        options = voOptions,
                                        selectedValue = settings.desktopVideoOutput.lowercase(),
                                        onSelect = { v ->
                                            controller.updateSettings { it.copy(desktopVideoOutput = v) }
                                            diagnosticsRefreshTick++
                                        },
                                        index = 5,
                                        requesters = rightRequesters,
                                        onLeft = returnToLeftColumn
                                    )
                                }
                                item {
                                    TvMonochromeChoiceItem(
                                        title = s.settingsDesktopGpuApiTitle,
                                        options = gpuApiOptions,
                                        selectedValue = selectedGpuApi,
                                        onSelect = { v ->
                                            controller.updateSettings { it.copy(desktopGpuApi = v) }
                                            diagnosticsRefreshTick++
                                        },
                                        index = 6,
                                        requesters = rightRequesters,
                                        onLeft = returnToLeftColumn
                                    )
                                }
                                item {
                                    TvMonochromeChoiceItem(
                                        title = s.settingsDesktopGpuProfileTitle,
                                        options = gpuProfileOptions,
                                        selectedValue = settings.desktopGpuProfile.lowercase(),
                                        onSelect = { v ->
                                            controller.updateSettings { it.copy(desktopGpuProfile = v) }
                                            diagnosticsRefreshTick++
                                        },
                                        index = 7,
                                        requesters = rightRequesters,
                                        onLeft = returnToLeftColumn
                                    )
                                }
                                item {
                                    TvMonochromeChoiceItem(
                                        title = s.settingsDesktopHdrToneTitle,
                                        options = hdrToneOptions,
                                        selectedValue = settings.desktopHdrToneMapping.lowercase(),
                                        onSelect = { v ->
                                            controller.updateSettings { it.copy(desktopHdrToneMapping = v) }
                                            diagnosticsRefreshTick++
                                        },
                                        index = 8,
                                        requesters = rightRequesters,
                                        onLeft = returnToLeftColumn
                                    )
                                }
                                item {
                                    TvMonochromeChoiceItem(
                                        title = s.settingsDesktopSwRenderResTitle,
                                        options = renderResOptions,
                                        selectedValue = settings.desktopRenderResolution,
                                        onSelect = { v ->
                                            controller.updateSettings { it.copy(desktopRenderResolution = v) }
                                            diagnosticsRefreshTick++
                                        },
                                        index = 9,
                                        requesters = rightRequesters,
                                        onLeft = returnToLeftColumn
                                    )
                                }
                                item {
                                    TvMonochromeChoiceItem(
                                        title = s.settingsDeinterlaceTitle,
                                        options = deinterlaceOptions,
                                        selectedValue = settings.deinterlaceMode,
                                        onSelect = { v -> controller.updateSettings { it.copy(deinterlaceMode = v) } },
                                        index = 10,
                                        requesters = rightRequesters,
                                        onLeft = returnToLeftColumn
                                    )
                                }
                                item {
                                    TvMonochromeSwitchItem(
                                        title = s.settingsAllowInsecureTlsTitle,
                                        subtitle = s.settingsAllowInsecureTlsDesc,
                                        checked = settings.allowInsecureTls,
                                        onToggle = {
                                            controller.updateSettings { it.copy(allowInsecureTls = !it.allowInsecureTls) }
                                        },
                                        modifier = Modifier.tvSettingsRightItemNav(11, rightRequesters, returnToLeftColumn)
                                    )
                                }
                            }
                        }
                    }

                    TvWorkingCategory.SUBTITLES -> {
                        val sizeOptions = listOf(
                            "20" to s.settingsSubSizeSmall,
                            "24" to s.settingsSubSizeStandard,
                            "30" to s.settingsSubSizeLarge,
                            "36" to s.settingsSubSizeExtraLarge
                        )
                        val colorOptions = listOf(
                            "#FFFFFF" to s.settingsSubColorWhite,
                            "#FACC15" to s.settingsSubColorYellow,
                            "#38BDF8" to s.settingsSubColorCyan,
                            "#4ADE80" to s.settingsSubColorGreen
                        )
                        val bgColorOptions = listOf(
                            "#000000" to s.settingsSubBgBlack,
                            "#1F2937" to s.settingsSubBgDarkGray,
                            "#0F172A" to s.settingsSubBgNavy
                        )
                        val bgOptions = listOf(
                            "0.0" to s.settingsSubBgNone,
                            "0.45" to s.settingsSubBgSoft,
                            "0.65" to s.settingsSubBgStandard,
                            "0.9" to s.settingsSubBgDark
                        )
                        val offsetOptions = listOf(
                            "28" to s.settingsSubOffsetLow,
                            "48" to s.settingsSubOffsetStandard,
                            "72" to s.settingsSubOffsetHigh
                        )
                        val weightOptions = listOf(
                            "normal" to s.settingsSubWeightNormal,
                            "bold" to s.settingsSubWeightBold
                        )
                        val paddingOptions = listOf(
                            "compact" to s.settingsSubPaddingCompact,
                            "standard" to s.settingsSubPaddingStandard,
                            "spacious" to s.settingsSubPaddingSpacious
                        )
                        val selectedPaddingKey = when {
                            settings.subtitlePaddingDp <= 9 -> "compact"
                            settings.subtitlePaddingDp >= 16 -> "spacious"
                            else -> "standard"
                        }
                        val delayOptions = listOf(-1000, -500, -250, 0, 250, 500, 1000).map { ms ->
                            ms.toString() to s.settingsSubDelayValue(ms)
                        }

                        DesktopLazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                TvSubtitleLivePreviewCard(
                                    sampleText = s.settingsSubPreviewSample,
                                    fontSizeSp = settings.subtitleFontSizeSp,
                                    textColorHex = settings.subtitleColorHex,
                                    bgColorHex = settings.subtitleBgColorHex,
                                    bgOpacity = settings.subtitleBgOpacity,
                                    fontWeight = settings.subtitleFontWeight,
                                    paddingDp = settings.subtitlePaddingDp,
                                    lineHeightMul = settings.subtitleLineHeightMultiplier
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsSubFontSize,
                                    options = sizeOptions,
                                    selectedValue = settings.subtitleFontSizeSp.toString(),
                                    onSelect = { sz ->
                                        controller.updateSettings { it.copy(subtitleFontSizeSp = sz.toIntOrNull() ?: 24) }
                                    },
                                    index = 0,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsSubFontColor,
                                    options = colorOptions,
                                    selectedValue = settings.subtitleColorHex,
                                    onSelect = { col ->
                                        controller.updateSettings { it.copy(subtitleColorHex = col) }
                                    },
                                    index = 1,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsSubBgColorTitle,
                                    options = bgColorOptions,
                                    selectedValue = settings.subtitleBgColorHex,
                                    onSelect = { col ->
                                        controller.updateSettings { it.copy(subtitleBgColorHex = col) }
                                    },
                                    index = 2,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsSubBgOpacity,
                                    options = bgOptions,
                                    selectedValue = settings.subtitleBgOpacity.toString(),
                                    onSelect = { op ->
                                        controller.updateSettings { it.copy(subtitleBgOpacity = op.toFloatOrNull() ?: 0.65f) }
                                    },
                                    index = 3,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsSubBottomOffset,
                                    options = offsetOptions,
                                    selectedValue = settings.subtitleBottomOffsetDp.toString(),
                                    onSelect = { off ->
                                        controller.updateSettings { it.copy(subtitleBottomOffsetDp = off.toIntOrNull() ?: 48) }
                                    },
                                    index = 4,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsSubFontWeight,
                                    options = weightOptions,
                                    selectedValue = settings.subtitleFontWeight,
                                    onSelect = { w ->
                                        controller.updateSettings { it.copy(subtitleFontWeight = w) }
                                    },
                                    index = 5,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsSubPaddingTitle,
                                    options = paddingOptions,
                                    selectedValue = selectedPaddingKey,
                                    onSelect = { mode ->
                                        val (pad, lh) = when (mode) {
                                            "compact" -> 8 to 1.15f
                                            "spacious" -> 18 to 1.5f
                                            else -> 12 to 1.3f
                                        }
                                        controller.updateSettings {
                                            it.copy(subtitlePaddingDp = pad, subtitleLineHeightMultiplier = lh)
                                        }
                                    },
                                    index = 6,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsSubDelayTitle,
                                    options = delayOptions,
                                    selectedValue = settings.subtitleDelayMs.toString(),
                                    onSelect = { raw ->
                                        val ms = raw.toIntOrNull() ?: 0
                                        controller.updateSettings { it.copy(subtitleDelayMs = ms) }
                                    },
                                    index = 7,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                val encodingOptions = listOf(
                                    "auto" to s.settingsSubEncodingAuto,
                                    "utf-8" to s.settingsSubEncodingUtf8,
                                    "windows-1250" to s.settingsSubEncodingCp1250,
                                    "iso-8859-2" to s.settingsSubEncodingIso2
                                )
                                TvMonochromeChoiceItem(
                                    title = s.settingsSubEncodingTitle,
                                    options = encodingOptions,
                                    selectedValue = settings.subtitleEncoding.lowercase(),
                                    onSelect = { enc ->
                                        controller.updateSettings { it.copy(subtitleEncoding = enc) }
                                    },
                                    index = 8,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                        }
                    }

                    TvWorkingCategory.STREAMS -> {
                        val langProfOptions = listOf(
                            "app" to s.settingsLangFollowApp,
                            "cz_sk_en" to s.settingsStreamLangCzSkEn,
                            "sk_cz_en" to s.settingsStreamLangSkCzEn,
                            "en_cz_sk" to s.settingsStreamLangEnCzSk
                        )
                        val sortOptions = listOf(
                            "recommended" to s.streamSortRecommended,
                            "addon_order" to s.streamSortAddonOrder,
                            "resolution" to s.streamSortResolution,
                            "language" to s.streamSortLanguage,
                            "size_desc" to s.streamSortSizeDesc,
                            "size_asc" to s.streamSortSizeAsc
                        )
                        val p2pOptions = buildList {
                            if (controller.isEmbeddedP2pSupported) {
                                add("embedded" to s.settingsP2pModeEmbedded)
                            }
                            add("torrserver" to s.settingsP2pModeTorrServer)
                            add("external" to s.settingsP2pModeExternal)
                            add("off" to s.settingsP2pModeOff)
                        }
                        val effectiveP2pMode = if (!controller.isEmbeddedP2pSupported && settings.p2pMode == "embedded") {
                            "torrserver"
                        } else {
                            settings.p2pMode.lowercase()
                        }
                        val hdrOptions = listOf(
                            "all" to s.settingsStreamHdrAll,
                            "sdr_only" to s.settingsStreamHdrSdrOnly,
                            "hdr_only" to s.settingsStreamHdrOnly
                        )
                        val minResOptions = listOf(
                            "any" to s.settingsStreamMinResAny,
                            "720p" to "720p+",
                            "1080p" to "1080p+",
                            "2160p" to "4K (2160p)"
                        )
                        val maxSizeOptions = listOf(
                            "0" to s.settingsOfflineNoLimit,
                            "5" to "5 GB",
                            "15" to "15 GB",
                            "30" to "30 GB",
                            "60" to "60 GB"
                        )

                        DesktopLazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                TvMonochromeSwitchItem(
                                    title = s.settingsStreamAutoSelectTitle,
                                    subtitle = s.settingsStreamAutoSelectDesc,
                                    checked = settings.autoSelectBestStreamEnabled,
                                    onToggle = {
                                        controller.updateSettings { it.copy(autoSelectBestStreamEnabled = !it.autoSelectBestStreamEnabled) }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(0, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsStreamLangProfileTitle,
                                    options = langProfOptions,
                                    selectedValue = settings.streamPreferredLanguageProfile,
                                    onSelect = { v -> controller.updateSettings { it.copy(streamPreferredLanguageProfile = v) } },
                                    index = 1,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsStreamDefaultSortTitle,
                                    options = sortOptions,
                                    selectedValue = settings.streamDefaultSortMode,
                                    onSelect = { v -> controller.updateSettings { it.copy(streamDefaultSortMode = v) } },
                                    index = 2,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeSwitchItem(
                                    title = s.settingsStreamExcludeCamTitle,
                                    subtitle = s.settingsStreamExcludeCamDesc,
                                    checked = settings.streamExcludeCam,
                                    onToggle = {
                                        controller.updateSettings { it.copy(streamExcludeCam = !it.streamExcludeCam) }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(3, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeSwitchItem(
                                    title = s.settingsStreamExclude3dTitle,
                                    subtitle = s.settingsStreamExclude3dDesc,
                                    checked = settings.streamExclude3D,
                                    onToggle = {
                                        controller.updateSettings { it.copy(streamExclude3D = !it.streamExclude3D) }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(4, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsStreamHdrModeTitle,
                                    options = hdrOptions,
                                    selectedValue = settings.streamHdrMode,
                                    onSelect = { v -> controller.updateSettings { it.copy(streamHdrMode = v) } },
                                    index = 5,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsStreamMinResTitle,
                                    options = minResOptions,
                                    selectedValue = settings.streamMinResolution,
                                    onSelect = { v -> controller.updateSettings { it.copy(streamMinResolution = v) } },
                                    index = 6,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsStreamMaxSizeTitle,
                                    options = maxSizeOptions,
                                    selectedValue = settings.streamMaxSizeGb.toString(),
                                    onSelect = { v -> controller.updateSettings { it.copy(streamMaxSizeGb = v.toIntOrNull() ?: 0) } },
                                    index = 7,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item { TvMonochromeSectionHeader(s.settingsSectionP2p) }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsP2pModeTitle,
                                    options = p2pOptions,
                                    selectedValue = effectiveP2pMode,
                                    onSelect = { v -> controller.updateSettings { it.copy(p2pMode = v) } },
                                    index = 8,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsTorrServerUrlTitle,
                                    subtitle = settings.torrServerUrl.ifBlank { s.settingsTorrServerUrlEmpty },
                                    trailingText = s.commonChange,
                                    icon = KelpIconType.SLIDERS,
                                    onClick = {
                                        activeTextInputRequest = TvPendingTextInputRequest(
                                            title = s.settingsTorrServerUrlTitle,
                                            subtitle = s.settingsTorrServerUrlDesc,
                                            initialValue = settings.torrServerUrl.ifBlank { "http://" },
                                            onConfirm = { rawUrl ->
                                                val clean = rawUrl.trim().trimEnd('/')
                                                val finalVal = if (clean == "http://" || clean == "https://") "" else clean
                                                controller.updateSettings { it.copy(torrServerUrl = finalVal) }
                                            }
                                        )
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(9, rightRequesters, returnToLeftColumn)
                                )
                            }
                        }
                    }

                    TvWorkingCategory.OFFLINE -> {
                        val concurrentOptions = listOf(
                            "1" to s.settingsConcurrentDownloadsOption(1),
                            "2" to s.settingsConcurrentDownloadsOption(2)
                        )
                        val limitOptions = listOf(
                            "0" to s.settingsOfflineNoLimit,
                            "10" to "10 GB",
                            "25" to "25 GB",
                            "50" to "50 GB",
                            "100" to "100 GB"
                        )
                        DesktopLazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Color(0xFF101010), RoundedCornerShape(10.dp))
                                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    KelpIcon(icon = KelpIconType.DOWNLOAD, color = Color.White, size = 22.dp)
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = s.offlineCompactStats(
                                                offlineStorageStats.completedCount,
                                                formatOfflineBytes(offlineStorageStats.usedBytes)
                                            ),
                                            color = Color.White,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = s.settingsOfflineStorageUsage(
                                                formatOfflineBytes(offlineStorageStats.usedBytes),
                                                formatOfflineBytes(offlineStorageStats.availableBytes)
                                            ),
                                            color = Color(0xFFA0A0A0),
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsOfflineFolderTitle,
                                    subtitle = offlineStorageStats.storagePath.ifBlank { settings.offlineStorageDir.ifBlank { s.settingsOfflineDefaultFolder } },
                                    trailingText = s.commonChange,
                                    icon = KelpIconType.FOLDER,
                                    onClick = {
                                        activeTextInputRequest = TvPendingTextInputRequest(
                                            title = s.settingsOfflineFolderModalTitle,
                                            subtitle = s.settingsOfflineFolderPrompt,
                                            initialValue = settings.offlineStorageDir,
                                            isSecret = false,
                                            onConfirm = { rawPath ->
                                                controller.updateSettings { it.copy(offlineStorageDir = rawPath.trim()) }
                                                diagnosticsRefreshTick++
                                                statusBanner = if (rawPath.trim().isBlank()) {
                                                    s.settingsOfflineFolderDefaultRestored
                                                } else {
                                                    s.settingsOfflineFolderSetToast(rawPath.trim())
                                                }
                                            }
                                        )
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(0, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsOfflineConcurrent,
                                    options = concurrentOptions,
                                    selectedValue = settings.offlineMaxConcurrentDownloads.coerceIn(1, 2).toString(),
                                    onSelect = { value ->
                                        controller.updateSettings { it.copy(offlineMaxConcurrentDownloads = value.toIntOrNull()?.coerceIn(1, 2) ?: 1) }
                                    },
                                    index = 1,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsOfflineLimit,
                                    options = limitOptions,
                                    selectedValue = settings.offlineStorageLimitGb.toString(),
                                    onSelect = { value ->
                                        controller.updateSettings { it.copy(offlineStorageLimitGb = value.toIntOrNull() ?: 0) }
                                    },
                                    index = 2,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeSwitchItem(
                                    title = s.settingsOfflineAutoDelete,
                                    subtitle = s.settingsOfflineAutoDeleteDesc,
                                    checked = settings.autoDeleteOfflineAfterWatch,
                                    onToggle = {
                                        controller.updateSettings { it.copy(autoDeleteOfflineAfterWatch = !it.autoDeleteOfflineAfterWatch) }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(3, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsCleanupPartTitle,
                                    subtitle = s.settingsCleanupPartDesc,
                                    trailingText = s.settingsCleanupAction,
                                    icon = KelpIconType.REFRESH,
                                    onClick = {
                                        val freed = controller.offlineManager.cleanupPartialFiles()
                                        diagnosticsRefreshTick++
                                        statusBanner = s.settingsCleanupFreedToast(formatOfflineBytes(freed))
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(4, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsDeleteAllOfflineTitle,
                                    subtitle = s.settingsDeleteAllOfflineDesc(offlineStorageStats.completedCount, formatOfflineBytes(offlineStorageStats.usedBytes)),
                                    trailingText = s.commonDeleteAll,
                                    icon = KelpIconType.TRASH,
                                    onClick = {
                                        activeConfirmRequest = TvPendingConfirmRequest(
                                            title = s.settingsDeleteAllOfflineTitle,
                                            message = s.settingsClearAllOfflineConfirmBody(
                                                offlineStorageStats.totalCount,
                                                formatOfflineBytes(offlineStorageStats.usedBytes)
                                            ),
                                            confirmLabel = s.commonDeleteAll,
                                            onConfirm = {
                                                controller.offlineManager.deleteAllDownloads()
                                                diagnosticsRefreshTick++
                                                statusBanner = s.settingsDeleteAllOfflineDoneToast
                                            }
                                        )
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(5, rightRequesters, returnToLeftColumn)
                                )
                            }
                        }
                    }

                    TvWorkingCategory.STORAGE_BACKUP -> {
                        val cacheLimitOptions = listOf(
                            "low" to s.settingsImageCacheLow,
                            "standard" to s.settingsImageCacheStandard,
                            "high" to s.settingsImageCacheHigh
                        )
                        val defaultBackupPath = "${getAppDataDirectoryPath().trimEnd('/', '\\')}/kelp_library_backup.json"
                        val defaultFullBackupPath = "${getAppDataDirectoryPath().trimEnd('/', '\\')}/kelp_full_backup.json"

                        DesktopLazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                TvStorageDiagnosticsCard(
                                    s = s,
                                    diagnostics = diagnostics
                                )
                            }
                            item { TvMonochromeSectionHeader(s.settingsSectionBackups) }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsExportBackup,
                                    subtitle = s.settingsExportBackupDesktopDesc(defaultBackupPath),
                                    trailingText = s.settingsExportAction,
                                    icon = KelpIconType.FILE_JSON,
                                    onClick = {
                                        val savedPath = controller.exportLibraryBackupToFile()
                                        statusBanner = if (savedPath != null) {
                                            s.settingsExportSavedToast(savedPath)
                                        } else {
                                            s.settingsExportFailedToast
                                        }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(0, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsImportBackup,
                                    subtitle = s.settingsImportBackupDesktopDesc(activeProfileDisplayName),
                                    trailingText = s.settingsImportAction,
                                    icon = KelpIconType.DOWNLOAD,
                                    onClick = {
                                        activeTextInputRequest = TvPendingTextInputRequest(
                                            title = s.settingsImportBackupModalTitle,
                                            subtitle = s.settingsImportBackupPrompt,
                                            initialValue = defaultBackupPath,
                                            isSecret = false,
                                            onConfirm = { rawPath ->
                                                val res = controller.importLibraryBackupFromFile(rawPath)
                                                diagnosticsRefreshTick++
                                                statusBanner = if (res != null) {
                                                    s.settingsImportSuccessToast(res.collectionsImported, res.watchedImported)
                                                } else {
                                                    s.settingsImportFailedDesktopToast
                                                }
                                            }
                                        )
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(1, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsFullBackupExportTitle,
                                    subtitle = s.settingsFullBackupExportDesc,
                                    trailingText = s.settingsExportAction,
                                    icon = KelpIconType.FILE_JSON,
                                    onClick = {
                                        val savedPath = controller.exportFullConfigBackupToFile()
                                        statusBanner = if (savedPath != null) {
                                            s.settingsExportSavedToast(savedPath)
                                        } else {
                                            s.settingsExportFailedToast
                                        }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(2, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsFullBackupImportTitle,
                                    subtitle = s.settingsFullBackupImportDesc(defaultFullBackupPath),
                                    trailingText = s.settingsImportAction,
                                    icon = KelpIconType.DOWNLOAD,
                                    onClick = {
                                        activeTextInputRequest = TvPendingTextInputRequest(
                                            title = s.settingsFullBackupImportTitle,
                                            subtitle = s.settingsImportBackupPrompt,
                                            initialValue = defaultFullBackupPath,
                                            isSecret = false,
                                            onConfirm = { rawPath ->
                                                val res = controller.importFullConfigBackupFromFile(rawPath)
                                                diagnosticsRefreshTick++
                                                statusBanner = if (res != null) {
                                                    s.settingsFullBackupImportSuccess(
                                                        res.profilesImported,
                                                        res.addonsImported,
                                                        res.liveTvSourcesImported
                                                    )
                                                } else {
                                                    s.settingsImportFailedDesktopToast
                                                }
                                            }
                                        )
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(3, rightRequesters, returnToLeftColumn)
                                )
                            }

                            item { TvMonochromeSectionHeader(s.settingsSectionMemoryCache) }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsImageCacheLimitTitle,
                                    options = cacheLimitOptions,
                                    selectedValue = settings.imageMemoryCacheProfile,
                                    onSelect = { v ->
                                        controller.updateSettings { it.copy(imageMemoryCacheProfile = v) }
                                        diagnosticsRefreshTick++
                                    },
                                    index = 4,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsClearMemoryCacheTitle,
                                    subtitle = s.settingsClearMemoryCacheDesc,
                                    trailingText = s.commonClear,
                                    icon = KelpIconType.REFRESH,
                                    onClick = {
                                        val freed = controller.clearMemoryCaches()
                                        diagnosticsRefreshTick++
                                        statusBanner = s.settingsClearMemoryCacheToast(formatOfflineBytes(freed))
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(5, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsClearMetadataCacheTitle,
                                    subtitle = s.settingsClearMetadataCacheDesc(diagnostics.database.transientCacheCount),
                                    trailingText = s.commonClear,
                                    icon = KelpIconType.TRASH,
                                    onClick = {
                                        val removed = controller.clearMetadataAndSegmentsCache()
                                        diagnosticsRefreshTick++
                                        statusBanner = s.settingsClearMetadataCacheToast(removed)
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(6, rightRequesters, returnToLeftColumn)
                                )
                            }

                            item { TvMonochromeSectionHeader(s.settingsSectionDatabase) }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsVacuumDbTitle,
                                    subtitle = s.settingsVacuumDbDesc(formatOfflineBytes(diagnostics.database.databaseSizeBytes)),
                                    trailingText = s.settingsOptimizeAction,
                                    icon = KelpIconType.DATABASE,
                                    onClick = {
                                        val res = controller.optimizeDatabase()
                                        diagnosticsRefreshTick++
                                        statusBanner = s.settingsVacuumDbToast(
                                            formatOfflineBytes(res.sizeBeforeBytes),
                                            formatOfflineBytes(res.sizeAfterBytes)
                                        )
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(7, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsIntegrityDbTitle,
                                    subtitle = s.settingsIntegrityDbDesc,
                                    trailingText = s.settingsVerifyAction,
                                    icon = KelpIconType.CHECK,
                                    onClick = {
                                        val res = controller.verifyDatabaseIntegrity()
                                        statusBanner = if (res.ok) {
                                            s.settingsIntegrityDbOkToast
                                        } else {
                                            s.settingsIntegrityDbFailToast(res.details)
                                        }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(8, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsPruneSyncDbTitle,
                                    subtitle = s.settingsPruneSyncDbDesc(
                                        diagnostics.database.syncTombstoneCount,
                                        diagnostics.database.syncQueueCount
                                    ),
                                    trailingText = s.settingsCleanupAction,
                                    icon = KelpIconType.SYNC,
                                    onClick = {
                                        val removed = controller.pruneSyncDatabase()
                                        diagnosticsRefreshTick++
                                        statusBanner = s.settingsPruneSyncDbToast(removed)
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(9, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsRefreshDiagnostics,
                                    subtitle = diagnostics.database.databasePath.ifBlank { diagnostics.appDataDirectory },
                                    trailingText = s.commonRefresh,
                                    icon = KelpIconType.REFRESH,
                                    onClick = { diagnosticsRefreshTick++ },
                                    modifier = Modifier.tvSettingsRightItemNav(10, rightRequesters, returnToLeftColumn)
                                )
                            }
                        }
                    }

                    TvWorkingCategory.APPEARANCE -> {
                        val scaleDiag = LocalUiScaleDiagnostics.current
                        val uiScaleOptions = listOf(
                            "auto" to s.commonAuto,
                            "85" to "85 %",
                            "100" to "100 %",
                            "115" to "115 %",
                            "125" to "125 %",
                            "150" to "150 %",
                            "175" to "175 %",
                            "200" to "200 %",
                            "225" to "225 %",
                            "250" to "250 %"
                        )
                        val selectedScaleKey = if (settings.autoUiScale) "auto" else settings.uiScalePercent.toString()
                        val customScaleLabel = if (!settings.autoUiScale && uiScaleOptions.none { it.first == selectedScaleKey }) {
                            "${settings.uiScalePercent} %"
                        } else null

                        val fontScaleOptions = listOf(
                            "85" to "85 %",
                            "95" to "95 %",
                            "100" to s.settingsFontScaleDefault,
                            "110" to "110 %",
                            "120" to "120 %",
                            "130" to "130 %"
                        )
                        val langOptions = KelpLanguage.entries.map {
                            it.code to "${it.nativeName} (${it.code})"
                        }
                        val startupPromptOptions = listOf(
                            PROFILE_STARTUP_PROMPT_MULTI to s.profileStartupPromptMulti,
                            PROFILE_STARTUP_PROMPT_ALWAYS to s.profileStartupPromptAlways,
                            PROFILE_STARTUP_PROMPT_NEVER to s.profileStartupPromptNever
                        )

                        DesktopLazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                TvMonochromeActionItem(
                                    title = s.profileSettingsEntryTitle,
                                    subtitle = s.profileSettingsEntryDesc(profiles.size, activeProfileDisplayName),
                                    trailingText = s.commonEdit,
                                    icon = KelpIconType.USER_PROFILE,
                                    onClick = onOpenProfileManager,
                                    modifier = Modifier.tvSettingsRightItemNav(0, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.profileStartupPromptTitle,
                                    options = startupPromptOptions,
                                    selectedValue = settings.profileStartupPromptMode,
                                    onSelect = { mode ->
                                        controller.updateSettings { it.copy(profileStartupPromptMode = mode) }
                                    },
                                    index = 1,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsUiScaleTitle,
                                    options = uiScaleOptions,
                                    selectedValue = selectedScaleKey,
                                    displayLabelOverride = customScaleLabel,
                                    subtitleOverride = buildString {
                                        if (scaleDiag != null) {
                                            append(scaleDiag.summaryLabel(s))
                                            append("  •  ")
                                        }
                                        append(s.settingsUiScaleDesktopShortcuts)
                                    },
                                    onSelect = { raw ->
                                        if (raw == "auto") {
                                            controller.updateSettings { it.copy(autoUiScale = true, uiScalePercent = 100) }
                                            statusBanner = s.settingsUiScaleAutoToast
                                        } else {
                                            val pct = raw.toIntOrNull()?.coerceIn(75, 250) ?: 100
                                            controller.updateSettings { it.copy(autoUiScale = false, uiScalePercent = pct) }
                                            statusBanner = s.settingsUiScalePercentToast(pct)
                                        }
                                    },
                                    index = 2,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsFontScaleTitle,
                                    options = fontScaleOptions,
                                    selectedValue = settings.fontScalePercent.toString(),
                                    onSelect = { raw ->
                                        val pct = raw.toIntOrNull()?.coerceIn(85, 130) ?: 100
                                        controller.updateSettings { it.copy(fontScalePercent = pct) }
                                        statusBanner = s.settingsFontScaleSetToast(pct)
                                    },
                                    index = 3,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsLanguageTitle,
                                    options = langOptions,
                                    selectedValue = settings.language,
                                    onSelect = { lang ->
                                        val nextLang = KelpLanguage.fromCode(lang)
                                        KelpI18n.setLanguage(nextLang)
                                        controller.updateSettings { it.copy(language = lang) }
                                        statusBanner = KelpI18n.stringsFor(nextLang)
                                            .settingsLanguageChangedToast("${nextLang.nativeName} (${nextLang.code})")
                                    },
                                    index = 4,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsRunOnboarding,
                                    subtitle = s.settingsRunOnboardingDesc,
                                    trailingText = s.commonStart,
                                    icon = KelpIconType.HOME,
                                    onClick = { controller.restartOnboarding() },
                                    modifier = Modifier.tvSettingsRightItemNav(5, rightRequesters, returnToLeftColumn)
                                )
                            }
                        }
                    }

                    TvWorkingCategory.SCREENSAVER -> {
                        val menuScreensaverOptions = listOf(
                            "0" to s.commonOff,
                            "1" to s.screensaverMinutesOption(1),
                            "3" to s.screensaverMinutesOption(3),
                            "5" to s.screensaverMinutesOption(5),
                            "10" to s.screensaverMinutesOption(10),
                            "15" to s.screensaverMinutesOption(15)
                        )
                        val slideIntervalOptions = listOf(
                            "5" to s.screensaverSecondsOption(5),
                            "8" to s.screensaverSecondsOption(8),
                            "12" to s.screensaverSecondsOption(12),
                            "15" to s.screensaverSecondsOption(15),
                            "20" to s.screensaverSecondsOption(20)
                        )
                        val playerPauseScreensaverOptions = listOf(
                            "0" to s.commonOff,
                            "10" to s.screensaverSecondsOption(10),
                            "15" to s.screensaverSecondsOption(15),
                            "30" to s.screensaverSecondsOption(30),
                            "60" to s.screensaverSecondsOption(60)
                        )
                        DesktopLazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsScreensaverMenuDelayTitle,
                                    options = menuScreensaverOptions,
                                    selectedValue = settings.menuScreensaverMinutes.toString(),
                                    subtitleOverride = s.settingsScreensaverMenuDelayDesc,
                                    onSelect = { raw ->
                                        val mins = raw.toIntOrNull()?.coerceIn(0, 60) ?: 3
                                        controller.updateSettings { it.copy(menuScreensaverMinutes = mins) }
                                    },
                                    index = 0,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsScreensaverSlideIntervalTitle,
                                    options = slideIntervalOptions,
                                    selectedValue = settings.screensaverSlideIntervalSeconds.toString(),
                                    subtitleOverride = s.settingsScreensaverSlideIntervalDesc,
                                    onSelect = { raw ->
                                        val sec = raw.toIntOrNull()?.coerceIn(5, 30) ?: 8
                                        controller.updateSettings { it.copy(screensaverSlideIntervalSeconds = sec) }
                                    },
                                    index = 1,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsScreensaverPlayerPauseTitle,
                                    options = playerPauseScreensaverOptions,
                                    selectedValue = settings.playerPauseScreensaverSeconds.toString(),
                                    subtitleOverride = s.settingsScreensaverPlayerPauseDesc,
                                    onSelect = { raw ->
                                        val sec = raw.toIntOrNull()?.coerceIn(0, 300) ?: 15
                                        controller.updateSettings { it.copy(playerPauseScreensaverSeconds = sec) }
                                    },
                                    index = 2,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeSwitchItem(
                                    title = s.settingsScreensaverShowClockTitle,
                                    subtitle = s.settingsScreensaverShowClockDesc,
                                    checked = settings.screensaverShowClock,
                                    onToggle = {
                                        controller.updateSettings { it.copy(screensaverShowClock = !it.screensaverShowClock) }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(3, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeSwitchItem(
                                    title = s.settingsScreensaverShowInfoTitle,
                                    subtitle = s.settingsScreensaverShowInfoDesc,
                                    checked = settings.screensaverShowMediaInfo,
                                    onToggle = {
                                        controller.updateSettings { it.copy(screensaverShowMediaInfo = !it.screensaverShowMediaInfo) }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(4, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsScreensaverPreviewTitle,
                                    subtitle = s.settingsScreensaverPreviewDesc,
                                    trailingText = s.settingsScreensaverPreviewAction,
                                    icon = KelpIconType.CLOCK,
                                    onClick = onPreviewScreensaver,
                                    modifier = Modifier.tvSettingsRightItemNav(5, rightRequesters, returnToLeftColumn)
                                )
                            }
                        }
                    }

                    TvWorkingCategory.SYSTEM -> {
                        DesktopLazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item { TvMonochromeSectionHeader(s.settingsSectionUpdates) }
                            item {
                                val channelOptions = listOf(
                                    "beta" to s.settingsUpdateChannelBeta,
                                    "stable" to s.settingsUpdateChannelStable
                                )
                                TvMonochromeChoiceItem(
                                    title = s.settingsUpdateChannelTitle,
                                    options = channelOptions,
                                    selectedValue = settings.updateChannel,
                                    onSelect = { ch ->
                                        controller.updateSettings { it.copy(updateChannel = ch) }
                                    },
                                    index = 0,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeSwitchItem(
                                    title = s.settingsAutoCheckUpdatesTitle,
                                    subtitle = s.settingsAutoCheckUpdatesDesc,
                                    checked = settings.autoCheckUpdatesEnabled,
                                    onToggle = {
                                        controller.updateSettings {
                                            it.copy(autoCheckUpdatesEnabled = !it.autoCheckUpdatesEnabled)
                                        }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(1, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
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
                                TvMonochromeActionItem(
                                    title = updTitle,
                                    subtitle = updSubtitle,
                                    trailingText = updTrailing,
                                    icon = KelpIconType.DOWNLOAD,
                                    onClick = {
                                        when (updateState.status) {
                                            AppUpdateStatus.UPDATE_AVAILABLE -> controller.downloadAndInstallUpdate()
                                            AppUpdateStatus.READY_TO_INSTALL -> controller.installDownloadedOrOpenReleasePage()
                                            AppUpdateStatus.CHECKING, AppUpdateStatus.DOWNLOADING -> Unit
                                            else -> controller.checkForUpdates(manual = true)
                                        }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(2, rightRequesters, returnToLeftColumn)
                                )
                            }

                            item { TvMonochromeSectionHeader(s.settingsSectionDiagnostics) }
                            item {
                                TvRuntimeAboutDiagnosticsCard(
                                    s = s,
                                    playerDiagnostic = diagnostics.playerDiagnostic,
                                    dataDir = diagnostics.appDataDirectory
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsExportDiagnosticsTitle,
                                    subtitle = s.settingsExportDiagnosticsDesc,
                                    trailingText = s.settingsExportDiagnosticsAction,
                                    icon = KelpIconType.FILE_JSON,
                                    onClick = {
                                        val exported = controller.exportDiagnosticsReport()
                                        statusBanner = if (exported != null) {
                                            s.diagnosticsExportedToast(exported)
                                        } else {
                                            s.diagnosticsExportFailedToast
                                        }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(3, rightRequesters, returnToLeftColumn)
                                )
                            }

                            item { TvMonochromeSectionHeader(s.settingsSectionResetZone) }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsClearSearchHistory,
                                    subtitle = s.settingsClearSearchHistoryDesc,
                                    trailingText = s.commonClear,
                                    icon = KelpIconType.TRASH,
                                    onClick = {
                                        controller.clearSearchHistory()
                                        statusBanner = s.settingsClearSearchHistoryToast
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(4, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsClearWatchHistory,
                                    subtitle = s.settingsClearWatchHistoryDesc(activeProfileDisplayName),
                                    trailingText = s.commonClear,
                                    icon = KelpIconType.TRASH,
                                    onClick = {
                                        activeConfirmRequest = TvPendingConfirmRequest(
                                            title = s.settingsClearWatchHistory,
                                            message = s.settingsClearWatchHistoryConfirmBody(activeProfileDisplayName),
                                            confirmLabel = s.commonClear,
                                            onConfirm = {
                                                controller.clearWatchedHistory()
                                                diagnosticsRefreshTick++
                                                statusBanner = s.settingsClearWatchHistoryToast(activeProfileDisplayName)
                                            }
                                        )
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(5, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsResetDefaultsTitle,
                                    subtitle = s.settingsResetDefaultsDesc,
                                    trailingText = s.settingsResetAction,
                                    icon = KelpIconType.REFRESH,
                                    onClick = {
                                        activeConfirmRequest = TvPendingConfirmRequest(
                                            title = s.settingsResetDefaultsTitle,
                                            message = s.settingsResetDefaultsConfirmBody,
                                            confirmLabel = s.settingsResetAction,
                                            onConfirm = {
                                                controller.resetSettingsToDefaults()
                                                diagnosticsRefreshTick++
                                                statusBanner = s.settingsResetDefaultsDoneToast
                                            }
                                        )
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(6, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsClearProfileDataTitle,
                                    subtitle = s.settingsClearProfileDataDesc(activeProfileDisplayName),
                                    trailingText = s.commonClear,
                                    icon = KelpIconType.TRASH,
                                    onClick = {
                                        activeConfirmRequest = TvPendingConfirmRequest(
                                            title = s.settingsClearProfileDataTitle,
                                            message = s.settingsClearProfileDataConfirmBody(activeProfileDisplayName),
                                            confirmLabel = s.commonClear,
                                            onConfirm = {
                                                controller.clearActiveProfileData()
                                                diagnosticsRefreshTick++
                                                statusBanner = s.settingsClearProfileDataDoneToast(activeProfileDisplayName)
                                            }
                                        )
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(7, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsFactoryResetTitle,
                                    subtitle = s.settingsFactoryResetDesc,
                                    trailingText = s.settingsFactoryResetAction,
                                    icon = KelpIconType.WARNING,
                                    onClick = {
                                        activeConfirmRequest = TvPendingConfirmRequest(
                                            title = s.settingsFactoryResetConfirmTitle,
                                            message = s.settingsFactoryResetConfirmBody,
                                            confirmLabel = s.settingsFactoryResetAction,
                                            onConfirm = {
                                                controller.factoryResetToDefaults()
                                            }
                                        )
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(8, rightRequesters, returnToLeftColumn)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    activeConfirmRequest?.let { req ->
        TvMonochromeConfirmDialog(
            title = req.title,
            message = req.message,
            confirmLabel = req.confirmLabel,
            cancelLabel = s.commonCancel,
            onConfirm = {
                activeConfirmRequest = null
                req.onConfirm()
            },
            onDismiss = {
                activeConfirmRequest = null
            }
        )
    }
    if (showAddSyncDeviceDialog && syncConfig.isConfigured) {
        val qrUri = remember(
            syncConfig.syncKeyBase64Url,
            syncConfig.relayBaseUrl,
            syncStatus.lanPort,
            syncStatus.lanIps
        ) {
            controller.syncCoordinator.buildCurrentPairingQrUri()
        }
        DesktopAddSyncDeviceDialog(
            qrUri = qrUri,
            shortCode = syncStatus.activeShortPairCode,
            onRegenerateCode = {
                controller.syncCoordinator.generateShortPairCode { _, msg -> statusBanner = msg }
            },
            onCopyKey = {
                clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(syncConfig.syncKeyBase64Url))
                statusBanner = s.syncKeyCopiedToast
            },
            onDismiss = { showAddSyncDeviceDialog = false }
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvAddonsList(
    addons: List<InstalledAddonEntry>,
    controller: KelpAppController,
    requesters: List<FocusRequester>,
    onReturnLeft: () -> Unit,
    onStatusMessage: (String) -> Unit,
    onRequestTextInput: (TvPendingTextInputRequest) -> Unit,
    onInstallFromFile: () -> Unit,
    onSelectAddon: (InstalledAddonEntry) -> Unit
) {
    val s = LocalKelpStrings.current
    DesktopLazyColumn(
        contentPadding = PaddingValues(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            TvMonochromeActionItem(
                title = s.settingsInstallAddonUrlLong,
                subtitle = s.addonInstallFromUrlDesc,
                trailingText = s.settingsEnterUrlShort,
                icon = KelpIconType.PLUS,
                onClick = {
                    onRequestTextInput(
                        TvPendingTextInputRequest(
                            title = s.settingsInstallAddonUrl,
                            subtitle = s.settingsInstallAddonPrompt,
                            initialValue = "",
                            isSecret = false,
                            onConfirm = { rawUrl ->
                                val targetUrl = rawUrl.trim()
                                if (targetUrl.isNotBlank()) {
                                    controller.scope.launch {
                                        runCatching {
                                            controller.addonRegistry.installAddonAutoDetectFromUrl(targetUrl)
                                        }.onSuccess { entry ->
                                            onStatusMessage(s.settingsAddonInstalledToast(entry.manifest.name))
                                        }.onFailure { err ->
                                            onStatusMessage(s.settingsAddonInstallError(err.message ?: ""))
                                        }
                                    }
                                }
                            }
                        )
                    )
                },
                modifier = Modifier.tvSettingsRightItemNav(
                    index = 0,
                    requesters = requesters,
                    onLeft = onReturnLeft
                )
            )
        }

        item {
            TvMonochromeActionItem(
                title = s.addonInstallFromFileTitle,
                subtitle = s.addonInstallFromFileDesc,
                trailingText = s.commonAdd,
                icon = KelpIconType.FOLDER,
                onClick = onInstallFromFile,
                modifier = Modifier.tvSettingsRightItemNav(
                    index = 1,
                    requesters = requesters,
                    onLeft = onReturnLeft
                )
            )
        }

        if (addons.isNotEmpty()) {
            item { TvMonochromeSectionHeader(s.settingsCatAddons) }
        }

        itemsIndexed(
            items = addons,
            key = { _, entry -> "tv_addon_entry_${entry.manifest.id}" }
        ) { idx, entry ->
            val needsAuth = entry.manifest.authFields.isNotEmpty() && !entry.isAuthenticated
            val protocolTag = when (entry.manifest.protocolType) {
                AddonProtocolType.STREMIO_V3 -> "STREMIO"
                AddonProtocolType.DECLARATIVE_JSON -> "KELP JSON"
                AddonProtocolType.WEBDAV -> "WEBDAV"
                AddonProtocolType.LOCAL_DISK -> "LOCAL"
            }
            val statusLabel = when {
                !entry.enabled -> s.commonOff
                needsAuth -> s.settingsAddonRequiresLogin
                else -> s.commonActive
            }
            val subText = listOfNotNull(
                protocolTag,
                "v${entry.manifest.version}",
                entry.manifest.description.takeIf { it.isNotBlank() }
            ).joinToString("  •  ")

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TvMonochromeActionItem(
                    title = "#${idx + 1}  ${entry.manifest.name}",
                    subtitle = subText,
                    trailingText = statusLabel,
                    icon = KelpIconType.EXTENSION_ADDON,
                    onClick = { onSelectAddon(entry) },
                    modifier = Modifier
                        .weight(1f)
                        .tvSettingsRightItemNav(
                            index = idx + 2,
                            requesters = requesters,
                            onLeft = onReturnLeft
                        )
                )
                if (addons.size > 1) {
                    Surface(
                        onClick = { if (idx > 0) controller.moveAddonUp(entry.manifest.id) },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = Color.White.copy(alpha = if (idx > 0) 0.10f else 0.03f),
                            contentColor = Color.White.copy(alpha = if (idx > 0) 1f else 0.3f),
                            focusedContainerColor = Color.White,
                            focusedContentColor = Color.Black
                        ),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                        modifier = Modifier
                            .width(34.dp)
                            .height(34.dp)
                            .focusProperties { canFocus = false }
                    ) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("↑", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Surface(
                        onClick = { if (idx < addons.lastIndex) controller.moveAddonDown(entry.manifest.id) },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = Color.White.copy(alpha = if (idx < addons.lastIndex) 0.10f else 0.03f),
                            contentColor = Color.White.copy(alpha = if (idx < addons.lastIndex) 1f else 0.3f),
                            focusedContainerColor = Color.White,
                            focusedContentColor = Color.Black
                        ),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                        modifier = Modifier
                            .width(34.dp)
                            .height(34.dp)
                            .focusProperties { canFocus = false }
                    ) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("↓", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvAddonDetailList(
    entry: InstalledAddonEntry,
    addonIndex: Int,
    totalAddons: Int,
    controller: KelpAppController,
    requesters: List<FocusRequester>,
    onReturnLeft: () -> Unit,
    onStatusMessage: (String) -> Unit,
    onRequestConfirm: (TvPendingConfirmRequest) -> Unit,
    onBack: () -> Unit
) {
    val s = LocalKelpStrings.current
    val clipboard = LocalClipboardManager.current
    val authFields = entry.manifest.authFields
    val hasOrderControls = totalAddons > 1
    val orderCount = if (hasOrderControls) 2 else 0

    var draftCredentials by remember(entry.manifest.id, entry.credentials) {
        mutableStateOf(entry.credentials)
    }

    LaunchedEffect(entry.manifest.id) {
        if (DesktopInputMode.isKeyboard) {
            withFrameNanos { }
            runCatching { requesters.firstOrNull()?.requestFocus() }
        }
    }

    val verifyIndex = 2 + orderCount
    val logoutIndex = if (authFields.isNotEmpty() && entry.isAuthenticated) verifyIndex + 1 else -1
    val uninstallIndex = when {
        authFields.isEmpty() -> 2 + orderCount
        entry.isAuthenticated -> verifyIndex + 2
        else -> verifyIndex + 1
    }

    val protocolTag = when (entry.manifest.protocolType) {
        AddonProtocolType.STREMIO_V3 -> "STREMIO"
        AddonProtocolType.DECLARATIVE_JSON -> "KELP JSON"
        AddonProtocolType.WEBDAV -> "WEBDAV"
        AddonProtocolType.LOCAL_DISK -> "LOCAL"
    }

    DesktopLazyColumn(
        contentPadding = PaddingValues(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Dedicated Header Card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF101010), RoundedCornerShape(10.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    KelpIcon(icon = KelpIconType.EXTENSION_ADDON, color = Color.White, size = 20.dp)
                    Text(
                        text = entry.manifest.name,
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$protocolTag  •  v${entry.manifest.version}",
                        color = Color(0xFFB3B3B3),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (entry.manifest.description.isNotBlank()) {
                    Text(
                        text = entry.manifest.description,
                        color = Color(0xFFB3B3B3),
                        fontSize = 12.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val sourceHint = entry.sourceUrl?.takeIf { it.isNotBlank() } ?: entry.manifest.endpointUrl
                if (sourceHint.isNotBlank()) {
                    Text(
                        text = sourceHint,
                        color = Color(0xFF7A7A7A),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        item {
            TvMonochromeActionItem(
                title = s.settingsBackToAddons,
                subtitle = "",
                trailingText = s.commonBack,
                icon = KelpIconType.ARROW_LEFT,
                onClick = onBack,
                modifier = Modifier.tvSettingsRightItemNav(
                    index = 0,
                    requesters = requesters,
                    onLeft = onReturnLeft
                )
            )
        }

        item { TvMonochromeSectionHeader(s.addonSectionStatusOrder) }
        item {
            TvMonochromeSwitchItem(
                title = s.settingsEnableAddon,
                subtitle = if (addonIndex >= 0 && totalAddons > 1) {
                    "${s.addonOrderRank(addonIndex + 1, totalAddons)}  •  ${s.settingsEnableAddonDesc}"
                } else {
                    s.settingsEnableAddonDesc
                },
                checked = entry.enabled,
                onToggle = {
                    controller.scope.launch {
                        controller.addonRegistry.setAddonEnabled(entry.manifest.id, !entry.enabled)
                    }
                },
                modifier = Modifier.tvSettingsRightItemNav(
                    index = 1,
                    requesters = requesters,
                    onLeft = onReturnLeft
                )
            )
        }

        if (hasOrderControls) {
            item {
                TvMonochromeActionItem(
                    title = s.addonMoveUp,
                    subtitle = if (addonIndex >= 0) s.addonOrderRank(addonIndex + 1, totalAddons) else "",
                    trailingText = "↑",
                    icon = KelpIconType.SLIDERS,
                    onClick = { if (addonIndex > 0) controller.moveAddonUp(entry.manifest.id) },
                    modifier = Modifier.tvSettingsRightItemNav(
                        index = 2,
                        requesters = requesters,
                        onLeft = onReturnLeft
                    )
                )
            }
            item {
                TvMonochromeActionItem(
                    title = s.addonMoveDown,
                    subtitle = if (addonIndex >= 0) s.addonOrderRank(addonIndex + 1, totalAddons) else "",
                    trailingText = "↓",
                    icon = KelpIconType.SLIDERS,
                    onClick = { if (addonIndex in 0 until totalAddons - 1) controller.moveAddonDown(entry.manifest.id) },
                    modifier = Modifier.tvSettingsRightItemNav(
                        index = 3,
                        requesters = requesters,
                        onLeft = onReturnLeft
                    )
                )
            }
        }

        if (authFields.isNotEmpty()) {
            item { TvMonochromeSectionHeader(s.addonSectionCredentials) }
            // Native inline BasicTextField credentials panel (direct keyboard typing & Ctrl+V, no TV grid keyboard!)
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF101010), RoundedCornerShape(10.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    authFields.forEach { field ->
                        val valText = draftCredentials[field.key].orEmpty()
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = field.label,
                                color = Color(0xFFD0D0D0),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF191919))
                                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(modifier = Modifier.weight(1f)) {
                                    if (valText.isEmpty()) {
                                        Text(
                                            text = field.hint.ifBlank { field.label },
                                            color = Color(0xFF6B6B6B),
                                            fontSize = 14.sp
                                        )
                                    }
                                    BasicTextField(
                                        value = valText,
                                        onValueChange = { updated ->
                                            draftCredentials = draftCredentials + (field.key to updated)
                                        },
                                        singleLine = true,
                                        textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                        cursorBrush = SolidColor(Color.White),
                                        visualTransformation = if (field.isSecret) PasswordVisualTransformation() else VisualTransformation.None,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                Surface(
                                    onClick = {
                                        val clip = clipboard.getText()?.text?.trim()
                                        if (!clip.isNullOrEmpty()) {
                                            draftCredentials = draftCredentials + (field.key to clip)
                                        }
                                    },
                                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
                                    colors = ClickableSurfaceDefaults.colors(
                                        containerColor = Color.White.copy(alpha = 0.10f),
                                        contentColor = Color.White,
                                        focusedContainerColor = Color.White,
                                        focusedContentColor = Color.Black
                                    ),
                                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                                    modifier = Modifier.focusProperties { canFocus = false }
                                ) {
                                    Text(
                                        text = s.commonPaste,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                TvMonochromeActionItem(
                    title = s.settingsAddonSaveVerify,
                    subtitle = if (entry.isAuthenticated) s.settingsAddonStatusActive else s.settingsAddonStatusLoggedOut,
                    trailingText = if (entry.isAuthenticated) s.settingsAddonLoggedIn else s.commonVerify,
                    icon = KelpIconType.CHECK,
                    onClick = {
                        val cleaned = draftCredentials.mapValues { it.value.trim() }
                        controller.scope.launch {
                            controller.addonRegistry.saveAddonCredentials(entry.manifest.id, cleaned)
                            val ok = controller.addonRegistry.authenticateAddon(entry.manifest.id, cleaned)
                            onStatusMessage(
                                if (ok) s.settingsAddonSavedAndLoggedIn(entry.manifest.name)
                                else s.settingsAddonSavedLoginFailed
                            )
                        }
                    },
                    modifier = Modifier.tvSettingsRightItemNav(
                        index = verifyIndex,
                        requesters = requesters,
                        onLeft = onReturnLeft
                    )
                )
            }

            if (entry.isAuthenticated && logoutIndex >= 0) {
                item {
                    TvMonochromeActionItem(
                        title = s.settingsAddonLogout,
                        subtitle = s.settingsAddonLogoutDesc,
                        trailingText = s.settingsAddonLogoutShort,
                        icon = KelpIconType.CLOSE,
                        onClick = {
                            controller.scope.launch {
                                controller.addonRegistry.logoutAddon(entry.manifest.id)
                                onStatusMessage(s.settingsAddonLoggedOutToast(entry.manifest.name))
                            }
                        },
                        modifier = Modifier.tvSettingsRightItemNav(
                            index = logoutIndex,
                            requesters = requesters,
                            onLeft = onReturnLeft
                        )
                    )
                }
            }
        }

        item { TvMonochromeSectionHeader(s.addonSectionManage) }
        item {
            TvMonochromeActionItem(
                title = s.settingsAddonUninstall,
                subtitle = s.settingsAddonUninstallDesc(entry.manifest.name),
                trailingText = s.settingsAddonUninstallBtn,
                icon = KelpIconType.TRASH,
                onClick = {
                    onRequestConfirm(
                        TvPendingConfirmRequest(
                            title = s.addonUninstallConfirmTitle,
                            message = s.addonUninstallConfirmBody(entry.manifest.name),
                            confirmLabel = s.settingsAddonUninstallBtn,
                            onConfirm = {
                                controller.scope.launch {
                                    controller.addonRegistry.uninstallAddon(entry.manifest.id)
                                }
                                onStatusMessage(s.settingsAddonUninstalledToast(entry.manifest.name))
                                onBack()
                            }
                        )
                    )
                },
                modifier = Modifier.tvSettingsRightItemNav(
                    index = uninstallIndex,
                    requesters = requesters,
                    onLeft = onReturnLeft
                )
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DesktopAddSyncDeviceDialog(
    qrUri: String?,
    shortCode: String?,
    onRegenerateCode: () -> Unit,
    onCopyKey: () -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalKelpStrings.current
    val closeReq = remember { FocusRequester() }
    val regenReq = remember { FocusRequester() }
    val copyReq = remember { FocusRequester() }
    val scrollState = rememberScrollState()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LaunchedEffect(Unit) {
            if (DesktopInputMode.isKeyboard) {
                withFrameNanos { }
                runCatching { closeReq.requestFocus() }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.84f))
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(min = 540.dp, max = 690.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF101010))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
                    .desktopVerticalScroll(scrollState)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    KelpIcon(icon = KelpIconType.QR_CODE, color = Color.White, size = 22.dp)
                    Text(
                        text = s.syncAddDeviceModalTitle,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!qrUri.isNullOrBlank()) {
                        KelpQrCodeCanvas(content = qrUri, size = 188.dp, quietZonePadding = 12.dp)
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = s.syncAddDeviceModalHint,
                            color = Color(0xFFB8B8B8),
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                        if (!shortCode.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF1A1A1A))
                                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = s.syncPairCodeBadge(shortCode),
                                    color = Color.White,
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvConfirmDialogActionButton(
                        label = s.syncRegenerateCodeShort,
                        emphasized = false,
                        onClick = onRegenerateCode,
                        modifier = Modifier
                            .focusRequester(regenReq)
                            .onPreviewKeyEvent { event ->
                                if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    when (event.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            runCatching { copyReq.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> true
                                        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> { onDismiss(); true }
                                        else -> false
                                    }
                                } else false
                            }
                    )
                    TvConfirmDialogActionButton(
                        label = s.syncCopyKeyShort,
                        emphasized = false,
                        onClick = onCopyKey,
                        modifier = Modifier
                            .focusRequester(copyReq)
                            .onPreviewKeyEvent { event ->
                                if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    when (event.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            runCatching { regenReq.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            runCatching { closeReq.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> true
                                        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> { onDismiss(); true }
                                        else -> false
                                    }
                                } else false
                            }
                    )
                    TvConfirmDialogActionButton(
                        label = s.commonClose,
                        emphasized = true,
                        onClick = onDismiss,
                        modifier = Modifier
                            .widthIn(min = 120.dp)
                            .focusRequester(closeReq)
                            .onPreviewKeyEvent { event ->
                                if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    when (event.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            runCatching { copyReq.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> true
                                        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> { onDismiss(); true }
                                        else -> false
                                    }
                                } else false
                            }
                    )
                }
            }
        }
    }
}

/**
 * Minimalist borderless D-Pad, mouse & keyboard input pane for Settings (URLs, credentials)
 * with physical keyboard typing & Ctrl+V clipboard paste support.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvMinimalDpadTextInputPane(
    request: TvPendingTextInputRequest,
    onCancel: () -> Unit,
    onSubmit: (String) -> Unit
) {
    val s = LocalKelpStrings.current
    var textValue by remember(request) { mutableStateOf(request.initialValue) }
    var isUpperCase by remember { mutableStateOf(false) }
    val clipboardManager = LocalClipboardManager.current

    val charRows = remember(isUpperCase) {
        val letters = if (isUpperCase) "ABCDEFGHIJKLMNOPQRSTUVWXYZ" else "abcdefghijklmnopqrstuvwxyz"
        listOf(
            letters.substring(0, 8).map { it.toString() },
            letters.substring(8, 16).map { it.toString() },
            letters.substring(16, 24).map { it.toString() },
            letters.substring(24, 26).map { it.toString() } + listOf("0", "1", "2", "3", "4", "5"),
            listOf("6", "7", "8", "9", ".", "/", ":", "-"),
            listOf("_", "@", "?", "=", "&", "+", "https://", ".json")
        )
    }

    val textFieldFocusRequester = remember { FocusRequester() }
    val gridRequesters = remember {
        List(6) { List(8) { FocusRequester() } }
    }
    val actionRowRequesters = remember {
        List(2) { List(3) { FocusRequester() } }
    }

    LaunchedEffect(request) {
        withFrameNanos { }
        runCatching { textFieldFocusRequester.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown &&
                    (event.key == Key.Enter || event.key == Key.NumPadEnter) &&
                    !DesktopInputMode.isKeyboard
                ) {
                    onSubmit(textValue)
                    true
                } else {
                    false
                }
            },
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = request.title,
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = request.subtitle,
                color = Color(0xFF8E8E8E),
                fontSize = 12.sp
            )
        }

        // Editable Underlined Input Display
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.CenterStart
            ) {
                if (textValue.isEmpty()) {
                    Text(
                        text = s.keyboardHintDesktop,
                        color = Color(0xFF6E6E6E),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = textValue,
                    onValueChange = { textValue = it },
                    singleLine = true,
                    visualTransformation = if (request.isSecret) PasswordVisualTransformation() else VisualTransformation.None,
                    textStyle = TextStyle(
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    cursorBrush = SolidColor(Color.White),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(textFieldFocusRequester)
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White)
            )
        }

        // Minimalist borderless character grid (6 rows x 8 cols, weight(1f) so it never overflows)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            charRows.forEachIndexed { rowIndex, rowTokens ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    rowTokens.forEachIndexed { colIndex, token ->
                        var isFocused by remember { mutableStateOf(false) }
                        val isWideToken = token.length > 1

                        Surface(
                            onClick = { textValue += token },
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .focusRequester(gridRequesters[rowIndex][colIndex])
                                .tvActiveState { isFocused = it }
                                .onPreviewKeyEvent { event ->
                                    if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                        when (event.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                if (rowIndex > 0) {
                                                    runCatching { gridRequesters[rowIndex - 1][colIndex].requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                if (rowIndex < charRows.lastIndex) {
                                                    runCatching { gridRequesters[rowIndex + 1][colIndex].requestFocus() }
                                                } else {
                                                    val mappedCol = (colIndex * 3 / 8).coerceIn(0, 2)
                                                    runCatching { actionRowRequesters[0][mappedCol].requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                if (colIndex > 0) {
                                                    runCatching { gridRequesters[rowIndex][colIndex - 1].requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                if (colIndex < rowTokens.lastIndex) {
                                                    runCatching { gridRequesters[rowIndex][colIndex + 1].requestFocus() }
                                                }
                                                true
                                            }
                                            else -> false
                                        }
                                    } else {
                                        false
                                    }
                                },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(4.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = Color.Transparent,
                                focusedContainerColor = Color.White
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f)
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = token,
                                    color = if (isFocused) Color.Black else Color.White,
                                    fontSize = if (isWideToken) 11.sp else 15.sp,
                                    fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Medium,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom Action Rows: 2 rows x 3 buttons
        val actionRows = listOf(
            listOf(
                (if (isUpperCase) s.keyboardLowercase else s.keyboardUppercase) to { isUpperCase = !isUpperCase },
                s.commonPasteCtrlV to {
                    val pasted = clipboardManager.getText()?.text.orEmpty()
                    if (pasted.isNotEmpty()) {
                        textValue += pasted.trim()
                    }
                },
                s.keyboardDeleteCharWithGlyph to { if (textValue.isNotEmpty()) textValue = textValue.dropLast(1) }
            ),
            listOf(
                s.commonClearAll to { textValue = "" },
                s.commonConfirm to { onSubmit(textValue) },
                s.commonCancel to onCancel
            )
        )

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            actionRows.forEachIndexed { actRowIdx, rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowItems.forEachIndexed { actColIdx, (label, action) ->
                        TvInlineKeyActionChip(
                            label = label,
                            onClick = action,
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(actionRowRequesters[actRowIdx][actColIdx])
                                .onPreviewKeyEvent { event ->
                                    if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                        when (event.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                if (actRowIdx == 0) {
                                                    val targetCol = (actColIdx * 3).coerceIn(0, 7)
                                                    runCatching { gridRequesters[charRows.lastIndex][targetCol].requestFocus() }
                                                } else {
                                                    runCatching { actionRowRequesters[actRowIdx - 1][actColIdx].requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                if (actRowIdx < actionRows.lastIndex) {
                                                    runCatching { actionRowRequesters[actRowIdx + 1][actColIdx].requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                if (actColIdx > 0) {
                                                    runCatching { actionRowRequesters[actRowIdx][actColIdx - 1].requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                if (actColIdx < rowItems.lastIndex) {
                                                    runCatching { actionRowRequesters[actRowIdx][actColIdx + 1].requestFocus() }
                                                }
                                                true
                                            }
                                            else -> false
                                        }
                                    } else {
                                        false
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
private fun TvInlineKeyActionChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fillWidth: Boolean = true
) {
    var isFocused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        modifier = modifier
            .height(36.dp)
            .tvActiveState { isFocused = it },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0xFF1A1A1A),
            focusedContainerColor = Color.White
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f)
    ) {
        Box(
            modifier = Modifier
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .fillMaxHeight()
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = if (isFocused) Color.Black else Color.White,
                fontSize = 13.sp,
                fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * High-contrast monochrome `ListItem` card with a `Switch`.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvMonochromeSwitchItem(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val cardShape = RoundedCornerShape(10.dp)

    ListItem(
        selected = false,
        onClick = onToggle,
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .border(1.dp, if (isFocused) Color.Transparent else Color.White.copy(alpha = 0.09f), cardShape)
            .tvActiveState { isFocused = it },
        colors = ListItemDefaults.colors(
            containerColor = Color(0xFF0E0E0E),
            focusedContainerColor = Color.White,
            contentColor = Color.White,
            focusedContentColor = Color.Black
        ),
        headlineContent = {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium
            )
        },
        supportingContent = if (subtitle.isNotBlank()) {
            {
                Text(
                    text = subtitle,
                    color = if (isFocused) Color(0xFF333333) else Color(0xFF8E8E8E),
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else null,
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = if (isFocused) Color.White else Color.Black,
                    checkedTrackColor = if (isFocused) Color.Black else Color.White,
                    uncheckedThumbColor = if (isFocused) Color.Black else Color(0xFF8E8E8E),
                    uncheckedTrackColor = if (isFocused) Color(0xFFD8D8D8) else Color(0xFF262626)
                )
            )
        }
    )
}

/**
 * High-contrast monochrome `ListItem` card for multi-choice settings.
 * Displays a crisp value pill (`‹ Value ›`) without cluttering the subtitle with every option.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvMonochromeChoiceItem(
    title: String,
    options: List<Pair<String, String>>,
    selectedValue: String,
    onSelect: (String) -> Unit,
    index: Int,
    requesters: List<FocusRequester>,
    onLeft: () -> Unit,
    subtitleOverride: String? = null,
    displayLabelOverride: String? = null
) {
    var isFocused by remember { mutableStateOf(false) }
    val currentIndex = options.indexOfFirst { it.first == selectedValue }.coerceAtLeast(0)
    val currentLabel = displayLabelOverride ?: options.getOrNull(currentIndex)?.second ?: selectedValue
    val cardShape = RoundedCornerShape(10.dp)

    val cycleNext = {
        if (options.isNotEmpty()) {
            val nextIndex = (currentIndex + 1) % options.size
            onSelect(options[nextIndex].first)
        }
    }

    ListItem(
        selected = false,
        onClick = cycleNext,
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .border(1.dp, if (isFocused) Color.Transparent else Color.White.copy(alpha = 0.09f), cardShape)
            .tvActiveState { isFocused = it }
            .tvSettingsRightItemNav(
                index = index,
                requesters = requesters,
                onLeft = onLeft,
                onRight = cycleNext
            ),
        colors = ListItemDefaults.colors(
            containerColor = Color(0xFF0E0E0E),
            focusedContainerColor = Color.White,
            contentColor = Color.White,
            focusedContentColor = Color.Black
        ),
        headlineContent = {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium
            )
        },
        supportingContent = if (!subtitleOverride.isNullOrBlank()) {
            {
                Text(
                    text = subtitleOverride,
                    color = if (isFocused) Color(0xFF333333) else Color(0xFF8E8E8E),
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else null,
        trailingContent = {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (isFocused) Color.Black.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.10f))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = if (options.size > 1) "‹  $currentLabel  ›" else currentLabel,
                    color = if (isFocused) Color.Black else Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    )
}

/**
 * High-contrast monochrome `ListItem` card for actions and navigation rows.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvMonochromeActionItem(
    title: String,
    subtitle: String,
    trailingText: String? = null,
    icon: KelpIconType? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val cardShape = RoundedCornerShape(10.dp)

    ListItem(
        selected = false,
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .border(1.dp, if (isFocused) Color.Transparent else Color.White.copy(alpha = 0.09f), cardShape)
            .tvActiveState { isFocused = it },
        colors = ListItemDefaults.colors(
            containerColor = Color(0xFF0E0E0E),
            focusedContainerColor = Color.White,
            contentColor = Color.White,
            focusedContentColor = Color.Black
        ),
        leadingContent = if (icon != null) {
            {
                KelpIcon(
                    icon = icon,
                    color = if (isFocused) Color.Black else Color(0xFF9A9A9A),
                    size = 18.dp
                )
            }
        } else null,
        headlineContent = {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        supportingContent = if (subtitle.isNotBlank()) {
            {
                Text(
                    text = subtitle,
                    color = if (isFocused) Color(0xFF333333) else Color(0xFF8E8E8E),
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else null,
        trailingContent = if (!trailingText.isNullOrBlank()) {
            {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isFocused) Color.Black.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.08f))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = trailingText,
                        color = if (isFocused) Color.Black else Color(0xFFD0D0D0),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        } else null
    )
}

/**
 * Traps Up/Down/Left/Right navigation strictly inside the Right Column's [FocusRequester] list.
 */
private fun Modifier.tvSettingsRightItemNav(
    index: Int,
    requesters: List<FocusRequester>,
    onLeft: () -> Unit,
    onRight: (() -> Unit)? = null
): Modifier = this
    .then(if (index in requesters.indices) Modifier.focusRequester(requesters[index]) else Modifier)
    .onPreviewKeyEvent { event ->
        if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
            when (event.nativeKeyEvent.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (index > 0 && index - 1 in requesters.indices) {
                        runCatching { requesters[index - 1].requestFocus() }
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (index < requesters.lastIndex && index + 1 in requesters.indices) {
                        runCatching { requesters[index + 1].requestFocus() }
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    onLeft()
                    true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    onRight?.invoke()
                    true
                }
                else -> false
            }
        } else {
            false
        }
    }

@Composable
private fun TvMonochromeSectionHeader(title: String) {
    Text(
        text = title.uppercase(),
        color = Color(0xFF7A7A7A),
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)
    )
}

@Composable
private fun TvSubtitleLivePreviewCard(
    sampleText: String,
    fontSizeSp: Int,
    textColorHex: String,
    bgColorHex: String,
    bgOpacity: Float,
    fontWeight: String,
    paddingDp: Int,
    lineHeightMul: Float
) {
    val clampedFont = fontSizeSp.coerceIn(16, 36)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(104.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF101010))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(parseKelpHexColor(bgColorHex, Color.Black).copy(alpha = bgOpacity.coerceIn(0f, 1f)))
                .padding(horizontal = paddingDp.coerceIn(6, 24).dp, vertical = (paddingDp / 2).coerceIn(4, 14).dp)
        ) {
            Text(
                text = sampleText,
                color = parseKelpHexColor(textColorHex, Color.White),
                fontSize = clampedFont.sp,
                lineHeight = (clampedFont * lineHeightMul.coerceIn(1.05f, 1.8f)).sp,
                fontWeight = if (fontWeight.equals("bold", ignoreCase = true)) FontWeight.Bold else FontWeight.Normal,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun TvStorageDiagnosticsCard(
    s: KelpStrings,
    diagnostics: page.kelp.ui.StorageAndMemoryDiagnostics
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF101010))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = s.settingsDiagMemoryTitle,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = s.settingsDiagMemorySummary(
                imgUsed = formatOfflineBytes(diagnostics.imageCache.usedBytes),
                imgMax = formatOfflineBytes(diagnostics.imageCache.maxBytes),
                imgCount = diagnostics.imageCache.entryCount,
                tmdbEntries = diagnostics.tmdbCache.totalEntries
            ),
            color = Color(0xFFB3B3B3),
            fontSize = 12.sp
        )
        Text(
            text = s.settingsDiagDbTitle,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 2.dp)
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
            color = Color(0xFFB3B3B3),
            fontSize = 12.sp
        )
        Text(
            text = s.settingsOfflineStorageUsage(
                formatOfflineBytes(diagnostics.offlineStorage.usedBytes),
                formatOfflineBytes(diagnostics.offlineStorage.availableBytes)
            ),
            color = Color(0xFF8E8E8E),
            fontSize = 12.sp
        )
    }
}

@Composable
private fun TvRuntimeAboutDiagnosticsCard(
    s: KelpStrings,
    playerDiagnostic: String,
    dataDir: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF101010))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "KELP ${page.kelp.KelpVersion.DISPLAY}  •  ${currentPlatformKind()}",
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "${s.settingsDiagRuntimeTitle}: $playerDiagnostic",
            color = Color(0xFFB3B3B3),
            fontSize = 12.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = dataDir,
            color = Color(0xFF7A7A7A),
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvMonochromeConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    cancelLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val cancelRequester = remember { FocusRequester() }
    val confirmRequester = remember { FocusRequester() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LaunchedEffect(Unit) {
            if (DesktopInputMode.isKeyboard) {
                withFrameNanos { }
                runCatching { cancelRequester.requestFocus() }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.80f))
                .padding(48.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(min = 420.dp, max = 560.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF121212))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(12.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    KelpIcon(icon = KelpIconType.WARNING, color = Color.White, size = 22.dp)
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = message,
                    color = Color(0xFFB8B8B8),
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvConfirmDialogActionButton(
                        label = cancelLabel,
                        emphasized = false,
                        onClick = onDismiss,
                        modifier = Modifier
                            .widthIn(min = 124.dp)
                            .focusRequester(cancelRequester)
                            .onPreviewKeyEvent { event ->
                                if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    when (event.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            runCatching { confirmRequester.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_LEFT,
                                        KeyEvent.KEYCODE_DPAD_UP,
                                        KeyEvent.KEYCODE_DPAD_DOWN -> true
                                        KeyEvent.KEYCODE_BACK,
                                        KeyEvent.KEYCODE_ESCAPE -> {
                                            onDismiss()
                                            true
                                        }
                                        else -> false
                                    }
                                } else false
                            }
                    )
                    TvConfirmDialogActionButton(
                        label = confirmLabel,
                        emphasized = true,
                        onClick = onConfirm,
                        modifier = Modifier
                            .widthIn(min = 140.dp)
                            .focusRequester(confirmRequester)
                            .onPreviewKeyEvent { event ->
                                if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    when (event.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            runCatching { cancelRequester.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT,
                                        KeyEvent.KEYCODE_DPAD_UP,
                                        KeyEvent.KEYCODE_DPAD_DOWN -> true
                                        KeyEvent.KEYCODE_BACK,
                                        KeyEvent.KEYCODE_ESCAPE -> {
                                            onDismiss()
                                            true
                                        }
                                        else -> false
                                    }
                                } else false
                            }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvConfirmDialogActionButton(
    label: String,
    emphasized: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val idleBg = if (emphasized) Color.White.copy(alpha = 0.16f) else Color(0xFF1A1A1A)
    val idleBorder = if (emphasized) Color.White.copy(alpha = 0.40f) else Color.White.copy(alpha = 0.16f)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = idleBg,
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, idleBorder), shape = RoundedCornerShape(8.dp)),
            focusedBorder = Border.None
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        modifier = modifier
            .height(40.dp)
            .tvActiveState { isFocused = it }
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .align(Alignment.Center)
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = if (isFocused) Color.Black else Color.White,
                fontSize = 14.sp,
                fontWeight = if (isFocused || emphasized) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
