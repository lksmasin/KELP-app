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
import page.kelp.core.platform.currentPlatformKind
import page.kelp.core.platform.getAppDataDirectoryPath
import page.kelp.core.sync.SyncConfig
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

private enum class TvWorkingCategory(
    val category: SettingsCategory,
    val icon: KelpIconType
) {
    ADDONS(SettingsCategory.ADDONS, KelpIconType.EXTENSION_ADDON),
    SYNC(SettingsCategory.QR_SYNC, KelpIconType.SYNC),
    PLAYER(SettingsCategory.PLAYER, KelpIconType.PLAY),
    SUBTITLES(SettingsCategory.SUBTITLES, KelpIconType.SUBTITLES),
    STREAMS(SettingsCategory.STREAMS, KelpIconType.FILTER),
    OFFLINE(SettingsCategory.DATA, KelpIconType.DATABASE),
    APP(SettingsCategory.APP, KelpIconType.SETTINGS);

    fun localizedTitle(s: KelpStrings): String = when (this) {
        ADDONS -> s.settingsCatAddons
        SYNC -> s.settingsCatSync
        PLAYER -> s.settingsCatPlayer
        SUBTITLES -> s.settingsCatSubtitles
        STREAMS -> s.settingsCatStreams
        OFFLINE -> s.settingsCatStorageDb
        APP -> s.settingsCatAppearanceApp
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
    var diagnosticsRefreshTick by remember { mutableIntStateOf(0) }

    val diagnostics = remember(
        activeTvCategory,
        diagnosticsRefreshTick,
        offlineStorageStats,
        addons.size,
        settings.imageMemoryCacheProfile,
        settings.playerDecoderMode,
        settings.playerBufferProfile,
        settings.desktopRenderResolution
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

    SuppressDesktopScreensaverWhileActive(active = activeConfirmRequest != null || activeTextInputRequest != null)

    // Right column item count depends on active view so every item gets an explicit FocusRequester
    val activeAddonDetail = selectedAddonForDetail?.let { sel ->
        remoteAddons.firstOrNull { it.manifest.id == sel.manifest.id } ?: sel
    }
    val rightItemCount = when (activeTvCategory) {
        TvWorkingCategory.ADDONS -> {
            if (activeAddonDetail != null) {
                val authCount = activeAddonDetail.manifest.authFields.size
                val verifyCount = if (authCount > 0) 1 else 0
                val logoutCount = if (authCount > 0 && activeAddonDetail.isAuthenticated) 1 else 0
                2 + authCount + verifyCount + logoutCount + 1
            } else {
                1 + remoteAddons.size + 2 + settings.localFolders.size
            }
        }
        TvWorkingCategory.SYNC -> if (syncConfig.isConfigured) 9 else 2
        TvWorkingCategory.PLAYER -> 21
        TvWorkingCategory.SUBTITLES -> 8
        TvWorkingCategory.STREAMS -> 8
        TvWorkingCategory.OFFLINE -> 17
        TvWorkingCategory.APP -> 21
    }

    val rightRequesters = remember(activeTvCategory, activeAddonDetail?.manifest?.id, rightItemCount) {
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
        // Left Column: Category List (disabled when text input keyboard is open so focus cannot leak left)
        Column(
            modifier = Modifier
                .width(280.dp)
                .fillMaxHeight()
                .alpha(leftColumnAlpha)
                .focusProperties {
                    canFocus = activeTextInputRequest == null
                }
                .onFocusChanged { isLeftColumnFocused = it.hasFocus },
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, bottom = 14.dp),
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
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
            categories.forEachIndexed { index, item ->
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
                            // Keyboard navigation previews categories on focus; mouse switches on click.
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
                                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                                        true
                                    }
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
                        selectedContainerColor = Color(0xFF1F1F1F),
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
                            fontSize = 15.sp,
                            fontWeight = if (isSelected || isItemFocused) FontWeight.SemiBold else FontWeight.Normal,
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
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = activeTvCategory.localizedTitle(s),
                        color = Color.White,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (!statusBanner.isNullOrBlank()) {
                        Text(
                            text = statusBanner!!,
                            color = Color(0xFFB8B8B8),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                val returnToLeftColumn = {
                    runCatching { leftRequesters[activeCategoryIndex].requestFocus() }
                    Unit
                }

                when (activeTvCategory) {
                    TvWorkingCategory.ADDONS -> {
                        if (activeAddonDetail != null) {
                            TvAddonDetailList(
                                entry = activeAddonDetail,
                                controller = controller,
                                requesters = rightRequesters,
                                onReturnLeft = returnToLeftColumn,
                                onStatusMessage = { statusBanner = it },
                                onRequestTextInput = { activeTextInputRequest = it },
                                onBack = { selectedAddonForDetail = null }
                            )
                        } else {
                            TvAddonsList(
                                addons = remoteAddons,
                                localStorageEnabled = settings.localStorageEnabled,
                                localFolders = settings.localFolders,
                                controller = controller,
                                requesters = rightRequesters,
                                onReturnLeft = returnToLeftColumn,
                                onStatusMessage = { statusBanner = it },
                                onRequestTextInput = { activeTextInputRequest = it },
                                onSelectAddon = { selectedAddonForDetail = it }
                            )
                        }
                    }

                    TvWorkingCategory.SYNC -> {
                        val qrUri = remember(
                            syncConfig.syncKeyBase64Url,
                            syncConfig.relayBaseUrl,
                            syncStatus.lanPort,
                            syncStatus.lanIps
                        ) {
                            controller.syncCoordinator.buildCurrentPairingQrUri()
                        }
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Pinned QR code & sync status card above the scrollable list
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF101010), RoundedCornerShape(10.dp))
                                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (!qrUri.isNullOrBlank()) {
                                    KelpQrCodeCanvas(content = qrUri, size = 136.dp, quietZonePadding = 8.dp)
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = if (syncConfig.isConfigured) s.syncActiveE2ee else s.syncDisabled,
                                        color = Color.White,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = syncStatus.statusText,
                                        color = Color(0xFFB3B3B3),
                                        fontSize = 13.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (!syncStatus.activeShortPairCode.isNullOrBlank()) {
                                        Text(
                                            text = s.syncPairCodeBadge(syncStatus.activeShortPairCode!!),
                                            color = Color.White,
                                            fontSize = 22.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                    }
                                    val peersText = if (syncPeers.isEmpty()) {
                                        s.syncScanQrHintDesktop
                                    } else {
                                        s.syncPairedDevicesPrefix(syncPeers.size) + syncPeers.joinToString(", ") {
                                            if (it.isOnlineOnLan) s.syncPeerLanTag(it.name) else it.name
                                        }
                                    }
                                    Text(
                                        text = peersText,
                                        color = Color(0xFF8E8E8E),
                                        fontSize = 12.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            DesktopLazyColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentPadding = PaddingValues(vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (!syncConfig.isConfigured) {
                                item {
                                    TvMonochromeActionItem(
                                        title = s.syncEnableAndShowQr,
                                        subtitle = s.syncEnableDesc,
                                        trailingText = s.syncEnableBtn,
                                        icon = KelpIconType.QR_CODE,
                                        onClick = {
                                            controller.syncCoordinator.enableNewSyncGroup()
                                            statusBanner = s.syncStatusEnabledToast
                                        },
                                        modifier = Modifier.tvSettingsRightItemNav(0, rightRequesters, returnToLeftColumn)
                                    )
                                }
                                item {
                                    TvMonochromeActionItem(
                                        title = s.syncPairByCode6OrKey,
                                        subtitle = s.syncPairPromptDesktop,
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
                                        title = s.syncGenerateCode6,
                                        subtitle = s.syncGenerateCodeDesktopDesc,
                                        trailingText = syncStatus.activeShortPairCode ?: s.syncGenerateAction,
                                        icon = KelpIconType.KEY,
                                        onClick = {
                                            controller.syncCoordinator.generateShortPairCode { _, msg ->
                                                statusBanner = msg
                                            }
                                        },
                                        modifier = Modifier.tvSettingsRightItemNav(1, rightRequesters, returnToLeftColumn)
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
                                        modifier = Modifier.tvSettingsRightItemNav(2, rightRequesters, returnToLeftColumn)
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
                                        modifier = Modifier.tvSettingsRightItemNav(3, rightRequesters, returnToLeftColumn)
                                    )
                                }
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
                                        modifier = Modifier.tvSettingsRightItemNav(4, rightRequesters, returnToLeftColumn)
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
                                        modifier = Modifier.tvSettingsRightItemNav(5, rightRequesters, returnToLeftColumn)
                                    )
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
                                        modifier = Modifier.tvSettingsRightItemNav(6, rightRequesters, returnToLeftColumn)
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
                                        modifier = Modifier.tvSettingsRightItemNav(7, rightRequesters, returnToLeftColumn)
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
                                        modifier = Modifier.tvSettingsRightItemNav(8, rightRequesters, returnToLeftColumn)
                                    )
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
                        val desktopDecoderOptions = listOf(
                            "auto" to s.settingsDecoderDesktopCpu,
                            "hw" to s.settingsDecoderDesktopHwCopy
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
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            item { TvMonochromeSectionHeader(s.settingsSectionPlayback) }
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

                            item { TvMonochromeSectionHeader(s.settingsSectionAudioLang) }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsPreferredAudioLangTitle,
                                    options = audioLangOptions,
                                    selectedValue = settings.preferredAudioLanguage,
                                    onSelect = { v -> controller.updateSettings { it.copy(preferredAudioLanguage = v) } },
                                    index = 9,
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
                                    index = 10,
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
                                    index = 11,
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
                                    modifier = Modifier.tvSettingsRightItemNav(12, rightRequesters, returnToLeftColumn)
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
                                    modifier = Modifier.tvSettingsRightItemNav(13, rightRequesters, returnToLeftColumn)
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
                                    modifier = Modifier.tvSettingsRightItemNav(14, rightRequesters, returnToLeftColumn)
                                )
                            }

                            item { TvMonochromeSectionHeader(s.settingsSectionDecodingBuffer) }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsDecoderModeTitle,
                                    options = desktopDecoderOptions,
                                    selectedValue = if (settings.playerDecoderMode.equals("hw", ignoreCase = true)) "hw" else "auto",
                                    onSelect = { v -> controller.updateSettings { it.copy(playerDecoderMode = v) } },
                                    index = 15,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsDesktopRenderResTitle,
                                    options = renderResOptions,
                                    selectedValue = settings.desktopRenderResolution,
                                    onSelect = { v ->
                                        controller.updateSettings { it.copy(desktopRenderResolution = v) }
                                        diagnosticsRefreshTick++
                                    },
                                    index = 16,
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
                                    index = 17,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = s.settingsBufferProfileTitle,
                                    options = bufferOptions,
                                    selectedValue = settings.playerBufferProfile,
                                    onSelect = { v -> controller.updateSettings { it.copy(playerBufferProfile = v) } },
                                    index = 18,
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
                                    index = 19,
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
                                    modifier = Modifier.tvSettingsRightItemNav(20, rightRequesters, returnToLeftColumn)
                                )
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
                            verticalArrangement = Arrangement.spacedBy(4.dp)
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
                            "resolution" to s.streamSortResolution,
                            "language" to s.streamSortLanguage,
                            "size_desc" to s.streamSortSizeDesc,
                            "size_asc" to s.streamSortSizeAsc
                        )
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
                            verticalArrangement = Arrangement.spacedBy(4.dp)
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
                        }
                    }

                    TvWorkingCategory.OFFLINE -> {
                        val cacheLimitOptions = listOf(
                            "low" to s.settingsImageCacheLow,
                            "standard" to s.settingsImageCacheStandard,
                            "high" to s.settingsImageCacheHigh
                        )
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
                        val defaultBackupPath = "${getAppDataDirectoryPath().trimEnd('/', '\\')}/kelp_library_backup.json"
                        val defaultFullBackupPath = "${getAppDataDirectoryPath().trimEnd('/', '\\')}/kelp_full_backup.json"

                        DesktopLazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            item {
                                TvStorageDiagnosticsCard(
                                    s = s,
                                    diagnostics = diagnostics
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
                                    index = 0,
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
                                    modifier = Modifier.tvSettingsRightItemNav(1, rightRequesters, returnToLeftColumn)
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
                                    modifier = Modifier.tvSettingsRightItemNav(2, rightRequesters, returnToLeftColumn)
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
                                    modifier = Modifier.tvSettingsRightItemNav(3, rightRequesters, returnToLeftColumn)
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
                                    modifier = Modifier.tvSettingsRightItemNav(4, rightRequesters, returnToLeftColumn)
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
                                    modifier = Modifier.tvSettingsRightItemNav(5, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsRefreshDiagnostics,
                                    subtitle = diagnostics.database.databasePath.ifBlank { diagnostics.appDataDirectory },
                                    trailingText = s.commonRefresh,
                                    icon = KelpIconType.REFRESH,
                                    onClick = { diagnosticsRefreshTick++ },
                                    modifier = Modifier.tvSettingsRightItemNav(6, rightRequesters, returnToLeftColumn)
                                )
                            }

                            item { TvMonochromeSectionHeader(s.settingsSectionOffline) }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsOfflineFolderTitle,
                                    subtitle = "${offlineStorageStats.storagePath.ifBlank { settings.offlineStorageDir.ifBlank { s.settingsOfflineDefaultFolder } }}  •  ${s.settingsOfflineStorageUsage(formatOfflineBytes(offlineStorageStats.usedBytes), formatOfflineBytes(offlineStorageStats.availableBytes))}",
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
                                    modifier = Modifier.tvSettingsRightItemNav(7, rightRequesters, returnToLeftColumn)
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
                                    index = 8,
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
                                    index = 9,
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
                                    modifier = Modifier.tvSettingsRightItemNav(10, rightRequesters, returnToLeftColumn)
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
                                    modifier = Modifier.tvSettingsRightItemNav(11, rightRequesters, returnToLeftColumn)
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
                                    modifier = Modifier.tvSettingsRightItemNav(12, rightRequesters, returnToLeftColumn)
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
                                    modifier = Modifier.tvSettingsRightItemNav(13, rightRequesters, returnToLeftColumn)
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
                                    modifier = Modifier.tvSettingsRightItemNav(14, rightRequesters, returnToLeftColumn)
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
                                    modifier = Modifier.tvSettingsRightItemNav(15, rightRequesters, returnToLeftColumn)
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
                                    modifier = Modifier.tvSettingsRightItemNav(16, rightRequesters, returnToLeftColumn)
                                )
                            }
                        }
                    }

                    TvWorkingCategory.APP -> {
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
                            verticalArrangement = Arrangement.spacedBy(4.dp)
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

                            item { TvMonochromeSectionHeader(s.settingsSectionScreensaver) }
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
                                    index = 6,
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
                                    index = 7,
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
                                    index = 8,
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
                                    modifier = Modifier.tvSettingsRightItemNav(9, rightRequesters, returnToLeftColumn)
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
                                    modifier = Modifier.tvSettingsRightItemNav(10, rightRequesters, returnToLeftColumn)
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsScreensaverPreviewTitle,
                                    subtitle = s.settingsScreensaverPreviewDesc,
                                    trailingText = s.settingsScreensaverPreviewAction,
                                    icon = KelpIconType.CLOCK,
                                    onClick = onPreviewScreensaver,
                                    modifier = Modifier.tvSettingsRightItemNav(11, rightRequesters, returnToLeftColumn)
                                )
                            }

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
                                    index = 12,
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
                                    modifier = Modifier.tvSettingsRightItemNav(13, rightRequesters, returnToLeftColumn)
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
                                    modifier = Modifier.tvSettingsRightItemNav(14, rightRequesters, returnToLeftColumn)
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
                                    modifier = Modifier.tvSettingsRightItemNav(15, rightRequesters, returnToLeftColumn)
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
                                    modifier = Modifier.tvSettingsRightItemNav(16, rightRequesters, returnToLeftColumn)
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
                                    modifier = Modifier.tvSettingsRightItemNav(17, rightRequesters, returnToLeftColumn)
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
                                    modifier = Modifier.tvSettingsRightItemNav(18, rightRequesters, returnToLeftColumn)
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
                                    modifier = Modifier.tvSettingsRightItemNav(19, rightRequesters, returnToLeftColumn)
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
                                    modifier = Modifier.tvSettingsRightItemNav(20, rightRequesters, returnToLeftColumn)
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
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvAddonsList(
    addons: List<InstalledAddonEntry>,
    localStorageEnabled: Boolean,
    localFolders: List<String>,
    controller: KelpAppController,
    requesters: List<FocusRequester>,
    onReturnLeft: () -> Unit,
    onStatusMessage: (String) -> Unit,
    onRequestTextInput: (TvPendingTextInputRequest) -> Unit,
    onSelectAddon: (InstalledAddonEntry) -> Unit
) {
    val s = LocalKelpStrings.current
    val localBaseIndex = 1 + addons.size
    DesktopLazyColumn(
        contentPadding = PaddingValues(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        item {
            TvMonochromeActionItem(
                title = s.settingsInstallAddonUrlLong,
                subtitle = s.settingsInstallAddonSupportDesc,
                trailingText = s.settingsEnterUrlShort,
                icon = KelpIconType.PLUS,
                onClick = {
                    onRequestTextInput(
                        TvPendingTextInputRequest(
                            title = s.settingsInstallAddonUrl,
                            subtitle = s.settingsInstallAddonPrompt,
                            initialValue = "https://",
                            isSecret = false,
                            onConfirm = { rawUrl ->
                                val targetUrl = rawUrl.trim()
                                if (targetUrl.isNotBlank() && targetUrl != "https://") {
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

        itemsIndexed(
            items = addons,
            key = { _, entry -> "tv_addon_entry_${entry.manifest.id}" }
        ) { idx, entry ->
            val needsAuth = entry.manifest.authFields.isNotEmpty() && !entry.isAuthenticated
            val statusLabel = when {
                !entry.enabled -> s.commonOff
                needsAuth -> s.settingsAddonRequiresLogin
                else -> s.commonActive
            }

            TvMonochromeActionItem(
                title = "${entry.manifest.name}  •  v${entry.manifest.version}",
                subtitle = entry.manifest.description,
                trailingText = statusLabel,
                icon = KelpIconType.EXTENSION_ADDON,
                onClick = { onSelectAddon(entry) },
                modifier = Modifier.tvSettingsRightItemNav(
                    index = idx + 1,
                    requesters = requesters,
                    onLeft = onReturnLeft
                )
            )
        }

        item { TvMonochromeSectionHeader(s.settingsSectionLocalFolders) }
        item {
            TvMonochromeSwitchItem(
                title = s.settingsLocalFoldersToggleTitle,
                subtitle = s.settingsLocalFoldersToggleDesc,
                checked = localStorageEnabled,
                onToggle = {
                    controller.updateSettings { it.copy(localStorageEnabled = !it.localStorageEnabled) }
                },
                modifier = Modifier.tvSettingsRightItemNav(
                    index = localBaseIndex,
                    requesters = requesters,
                    onLeft = onReturnLeft
                )
            )
        }
        item {
            TvMonochromeActionItem(
                title = s.settingsLocalFolderAddTitle,
                subtitle = s.settingsLocalFolderAddDesc,
                trailingText = s.commonAdd,
                icon = KelpIconType.FOLDER,
                onClick = {
                    onRequestTextInput(
                        TvPendingTextInputRequest(
                            title = s.settingsLocalFolderAddTitle,
                            subtitle = s.settingsLocalFolderAddPrompt,
                            initialValue = "",
                            isSecret = false,
                            onConfirm = { rawPath ->
                                val clean = rawPath.trim()
                                if (controller.addLocalMediaFolder(clean)) {
                                    onStatusMessage(s.settingsLocalFolderAddedToast(clean))
                                }
                            }
                        )
                    )
                },
                modifier = Modifier.tvSettingsRightItemNav(
                    index = localBaseIndex + 1,
                    requesters = requesters,
                    onLeft = onReturnLeft
                )
            )
        }
        itemsIndexed(
            items = localFolders,
            key = { idx, path -> "desktop_local_folder_${idx}_$path" }
        ) { folderIdx, path ->
            TvMonochromeActionItem(
                title = path.substringAfterLast('/').substringAfterLast('\\').ifBlank { path },
                subtitle = path,
                trailingText = s.settingsLocalFolderRemoveAction,
                icon = KelpIconType.TRASH,
                onClick = {
                    controller.removeLocalMediaFolder(path)
                    onStatusMessage(s.settingsLocalFolderRemovedToast(path))
                },
                modifier = Modifier.tvSettingsRightItemNav(
                    index = localBaseIndex + 2 + folderIdx,
                    requesters = requesters,
                    onLeft = onReturnLeft
                )
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvAddonDetailList(
    entry: InstalledAddonEntry,
    controller: KelpAppController,
    requesters: List<FocusRequester>,
    onReturnLeft: () -> Unit,
    onStatusMessage: (String) -> Unit,
    onRequestTextInput: (TvPendingTextInputRequest) -> Unit,
    onBack: () -> Unit
) {
    val s = LocalKelpStrings.current
    val authFields = entry.manifest.authFields

    LaunchedEffect(entry.manifest.id) {
        withFrameNanos { }
        runCatching { requesters.firstOrNull()?.requestFocus() }
    }

    val verifyIndex = 2 + authFields.size
    val logoutIndex = if (authFields.isNotEmpty() && entry.isAuthenticated) verifyIndex + 1 else -1
    val uninstallIndex = when {
        authFields.isEmpty() -> 2
        entry.isAuthenticated -> verifyIndex + 2
        else -> verifyIndex + 1
    }

    DesktopLazyColumn(
        contentPadding = PaddingValues(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        item {
            TvMonochromeActionItem(
                title = s.settingsBackToAddons,
                subtitle = "${entry.manifest.name} (v${entry.manifest.version}) — ${entry.manifest.description}",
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

        item {
            TvMonochromeSwitchItem(
                title = s.settingsEnableAddon,
                subtitle = s.settingsEnableAddonDesc,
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

        if (authFields.isNotEmpty()) {
            itemsIndexed(
                items = authFields,
                key = { _, field -> "tv_addon_auth_${field.key}" }
            ) { fieldIdx, field ->
                val currentValue = entry.credentials[field.key].orEmpty()
                val displayValue = when {
                    currentValue.isBlank() -> s.commonNotSet
                    field.isSecret -> "•".repeat(currentValue.length.coerceIn(4, 12))
                    else -> currentValue
                }

                TvMonochromeActionItem(
                    title = field.label,
                    subtitle = if (field.isSecret) s.settingsAddonEnterSecret else s.settingsAddonEnterCredential,
                    trailingText = displayValue,
                    icon = KelpIconType.KEY,
                    onClick = {
                        onRequestTextInput(
                            TvPendingTextInputRequest(
                                title = "${entry.manifest.name} — ${field.label}",
                                subtitle = s.settingsAddonEnterFieldPrompt(field.label),
                                initialValue = if (field.isSecret) "" else currentValue,
                                isSecret = field.isSecret,
                                onConfirm = { newValue ->
                                    val trimmed = newValue.trim()
                                    val updatedCreds = entry.credentials.toMutableMap().apply {
                                        put(field.key, trimmed)
                                    }.toMap()
                                    controller.scope.launch {
                                        controller.addonRegistry.saveAddonCredentials(entry.manifest.id, updatedCreds)
                                        val allFieldsFilled = authFields.all { f ->
                                            !updatedCreds[f.key].isNullOrBlank()
                                        }
                                        if (allFieldsFilled) {
                                            val ok = controller.addonRegistry.authenticateAddon(
                                                entry.manifest.id,
                                                updatedCreds
                                            )
                                            onStatusMessage(
                                                if (ok) s.settingsAddonSavedAndLoggedIn(entry.manifest.name)
                                                else s.settingsAddonSavedLoginFailed
                                            )
                                        } else {
                                            onStatusMessage(s.settingsAddonFieldSaved(field.label))
                                        }
                                    }
                                }
                            )
                        )
                    },
                    modifier = Modifier.tvSettingsRightItemNav(
                        index = 2 + fieldIdx,
                        requesters = requesters,
                        onLeft = onReturnLeft
                    )
                )
            }

            item {
                TvMonochromeActionItem(
                    title = s.settingsAddonLoginVerify,
                    subtitle = if (entry.isAuthenticated) s.settingsAddonStatusActive else s.settingsAddonStatusLoggedOut,
                    trailingText = if (entry.isAuthenticated) s.settingsAddonLoggedIn else s.commonVerify,
                    icon = KelpIconType.CHECK,
                    onClick = {
                        controller.scope.launch {
                            val ok = controller.addonRegistry.authenticateAddon(
                                entry.manifest.id,
                                entry.credentials
                            )
                            onStatusMessage(
                                if (ok) s.settingsAddonLoginSuccess(entry.manifest.name)
                                else s.settingsAddonLoginFailed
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

        item {
            TvMonochromeActionItem(
                title = s.settingsAddonUninstall,
                subtitle = s.settingsAddonUninstallDesc(entry.manifest.name),
                trailingText = s.settingsAddonUninstallBtn,
                icon = KelpIconType.TRASH,
                onClick = {
                    controller.scope.launch {
                        controller.addonRegistry.uninstallAddon(entry.manifest.id)
                    }
                    onBack()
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
 * High-contrast monochrome `ListItem` with a `Switch`.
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

    ListItem(
        selected = false,
        onClick = onToggle,
        modifier = modifier
            .fillMaxWidth()
            .tvActiveState { isFocused = it },
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            focusedContainerColor = Color.White,
            contentColor = Color.White,
            focusedContentColor = Color.Black
        ),
        headlineContent = {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium
            )
        },
        supportingContent = {
            Text(
                text = subtitle,
                color = if (isFocused) Color(0xFF333333) else Color(0xFF8E8E8E),
                fontSize = 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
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
 * High-contrast monochrome `ListItem` for multi-choice settings.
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
    val allLabelsSummary = remember(options, subtitleOverride) {
        subtitleOverride ?: options.joinToString("  •  ") { it.second }
    }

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
            .tvActiveState { isFocused = it }
            .tvSettingsRightItemNav(
                index = index,
                requesters = requesters,
                onLeft = onLeft,
                onRight = cycleNext
            ),
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            focusedContainerColor = Color.White,
            contentColor = Color.White,
            focusedContentColor = Color.Black
        ),
        headlineContent = {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium
            )
        },
        supportingContent = {
            Text(
                text = allLabelsSummary,
                color = if (isFocused) Color(0xFF333333) else Color(0xFF8E8E8E),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingContent = {
            Text(
                text = currentLabel,
                color = if (isFocused) Color.Black else Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    )
}

/**
 * High-contrast monochrome `ListItem` for actions and navigation rows.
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

    ListItem(
        selected = false,
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .tvActiveState { isFocused = it },
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            focusedContainerColor = Color.White,
            contentColor = Color.White,
            focusedContentColor = Color.Black
        ),
        leadingContent = if (icon != null) {
            {
                KelpIcon(
                    icon = icon,
                    color = if (isFocused) Color.Black else Color(0xFF8E8E8E),
                    size = 18.dp
                )
            }
        } else null,
        headlineContent = {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        supportingContent = {
            Text(
                text = subtitle,
                color = if (isFocused) Color(0xFF333333) else Color(0xFF8E8E8E),
                fontSize = 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingContent = if (!trailingText.isNullOrBlank()) {
            {
                Text(
                    text = trailingText,
                    color = if (isFocused) Color.Black else Color(0xFFB8B8B8),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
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
