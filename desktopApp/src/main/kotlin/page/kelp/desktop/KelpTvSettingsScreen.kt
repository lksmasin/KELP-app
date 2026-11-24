package page.kelp.desktop

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import kotlinx.coroutines.launch
import page.kelp.core.addon.InstalledAddonEntry
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.KelpLanguage
import page.kelp.core.i18n.KelpStrings
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.model.formatOfflineBytes
import page.kelp.core.platform.getAppDataDirectoryPath
import page.kelp.core.sync.SyncConfig
import page.kelp.core.sync.SyncRunState
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import page.kelp.ui.KelpQrCodeCanvas
import page.kelp.ui.LocalUiScaleDiagnostics
import page.kelp.ui.SettingsCategory

private data class TvPendingTextInputRequest(
    val title: String,
    val subtitle: String,
    val initialValue: String = "",
    val isSecret: Boolean = false,
    val onConfirm: (String) -> Unit
)

private enum class TvWorkingCategory(
    val category: SettingsCategory,
    val icon: KelpIconType
) {
    ADDONS(SettingsCategory.ADDONS, KelpIconType.EXTENSION_ADDON),
    SYNC(SettingsCategory.QR_SYNC, KelpIconType.SYNC),
    PLAYER(SettingsCategory.PLAYER, KelpIconType.PLAY),
    SUBTITLES(SettingsCategory.SUBTITLES, KelpIconType.SUBTITLES),
    OFFLINE(SettingsCategory.DATA, KelpIconType.HARD_DRIVE),
    APP(SettingsCategory.APP, KelpIconType.SETTINGS);

    fun localizedTitle(s: KelpStrings): String = when (this) {
        ADDONS -> s.settingsCatAddons
        SYNC -> s.settingsCatSync
        PLAYER -> s.settingsCatPlayer
        SUBTITLES -> s.settingsCatSubtitles
        OFFLINE -> s.settingsCatOfflineBackup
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
    onCloseSettings: () -> Unit = {}
) {
    val s = LocalKelpStrings.current
    val settings by controller.appSettings.collectAsState()
    val addons by controller.addonRegistry.installedAddons.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val activeProfileDisplayName = if (KelpI18n.isDefaultMainProfileName(activeProfile.name)) {
        s.profileMainDefault
    } else {
        activeProfile.name
    }
    val offlineStorageStats by controller.offlineStorageStats.collectAsState()
    val syncConfig by controller.syncConfig.collectAsState()
    val syncStatus by controller.syncStatus.collectAsState()
    val syncPeers by controller.syncPeers.collectAsState()
    val clipboardManager = LocalClipboardManager.current

    var activeTvCategory by remember { mutableStateOf(TvWorkingCategory.ADDONS) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var selectedAddonForDetail by remember { mutableStateOf<InstalledAddonEntry?>(null) }
    var activeTextInputRequest by remember { mutableStateOf<TvPendingTextInputRequest?>(null) }

    val categories = TvWorkingCategory.entries
    val leftRequesters = remember { List(categories.size) { FocusRequester() } }
    val activeCategoryIndex = categories.indexOf(activeTvCategory).coerceAtLeast(0)

    BackHandler(enabled = activeTextInputRequest != null || selectedAddonForDetail != null) {
        when {
            activeTextInputRequest != null -> activeTextInputRequest = null
            selectedAddonForDetail != null -> selectedAddonForDetail = null
        }
    }

    // Right column item count depends on active view so every item gets an explicit FocusRequester
    val activeAddonDetail = selectedAddonForDetail?.let { sel ->
        addons.firstOrNull { it.manifest.id == sel.manifest.id } ?: sel
    }
    val rightItemCount = when (activeTvCategory) {
        TvWorkingCategory.ADDONS -> {
            if (activeAddonDetail != null) {
                val authCount = activeAddonDetail.manifest.authFields.size
                val verifyCount = if (authCount > 0) 1 else 0
                val logoutCount = if (authCount > 0 && activeAddonDetail.isAuthenticated) 1 else 0
                // Back + Enable Switch + authFields + Verify + Logout? + Uninstall
                2 + authCount + verifyCount + logoutCount + 1
            } else {
                // Install from URL + installed addons
                1 + addons.size
            }
        }
        TvWorkingCategory.SYNC -> if (syncConfig.isConfigured) 9 else 2
        TvWorkingCategory.PLAYER -> 4
        TvWorkingCategory.SUBTITLES -> 5
        TvWorkingCategory.OFFLINE -> 8
        TvWorkingCategory.APP -> 6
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
                                addons = addons,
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
                        DesktopLazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Color(0xFF101010), RoundedCornerShape(10.dp))
                                        .padding(16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (!qrUri.isNullOrBlank()) {
                                        KelpQrCodeCanvas(content = qrUri, size = 156.dp, quietZonePadding = 10.dp)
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
                                            fontSize = 13.sp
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
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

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
                                            controller.syncCoordinator.disconnectSync(clearKey = true)
                                            statusBanner = s.syncDisconnectedToast
                                        },
                                        modifier = Modifier.tvSettingsRightItemNav(8, rightRequesters, returnToLeftColumn)
                                    )
                                }
                            }
                        }
                    }

                    TvWorkingCategory.PLAYER -> {
                        DesktopLazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            item {
                                TvMonochromeSwitchItem(
                                    title = s.settingsAfrTitle,
                                    subtitle = s.settingsAfrDesktopDesc,
                                    checked = settings.autoFrameRateEnabled,
                                    onToggle = {
                                        controller.updateSettings { it.copy(autoFrameRateEnabled = !it.autoFrameRateEnabled) }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(
                                        index = 0,
                                        requesters = rightRequesters,
                                        onLeft = returnToLeftColumn
                                    )
                                )
                            }
                            item {
                                TvMonochromeSwitchItem(
                                    title = s.settingsSkipIntroTitle,
                                    subtitle = s.settingsSkipIntroDesc,
                                    checked = settings.skipIntroEnabled,
                                    onToggle = {
                                        controller.updateSettings { it.copy(skipIntroEnabled = !it.skipIntroEnabled) }
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(
                                        index = 1,
                                        requesters = rightRequesters,
                                        onLeft = returnToLeftColumn
                                    )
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
                                    modifier = Modifier.tvSettingsRightItemNav(
                                        index = 2,
                                        requesters = rightRequesters,
                                        onLeft = returnToLeftColumn
                                    )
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
                                    modifier = Modifier.tvSettingsRightItemNav(
                                        index = 3,
                                        requesters = rightRequesters,
                                        onLeft = returnToLeftColumn
                                    )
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

                        DesktopLazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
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
                                    title = s.settingsSubBgOpacity,
                                    options = bgOptions,
                                    selectedValue = settings.subtitleBgOpacity.toString(),
                                    onSelect = { op ->
                                        controller.updateSettings { it.copy(subtitleBgOpacity = op.toFloatOrNull() ?: 0.65f) }
                                    },
                                    index = 2,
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
                                    index = 3,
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
                                    index = 4,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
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
                        val defaultBackupPath = "${getAppDataDirectoryPath().trimEnd('/', '\\')}/kelp_library_backup.json"

                        DesktopLazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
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
                                                statusBanner = if (rawPath.trim().isBlank()) {
                                                    s.settingsOfflineFolderDefaultRestored
                                                } else {
                                                    s.settingsOfflineFolderSetToast(rawPath.trim())
                                                }
                                            }
                                        )
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(
                                        index = 0,
                                        requesters = rightRequesters,
                                        onLeft = returnToLeftColumn
                                    )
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
                                    modifier = Modifier.tvSettingsRightItemNav(
                                        index = 3,
                                        requesters = rightRequesters,
                                        onLeft = returnToLeftColumn
                                    )
                                )
                            }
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
                                    modifier = Modifier.tvSettingsRightItemNav(
                                        index = 4,
                                        requesters = rightRequesters,
                                        onLeft = returnToLeftColumn
                                    )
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
                                                statusBanner = if (res != null) {
                                                    s.settingsImportSuccessToast(res.collectionsImported, res.watchedImported)
                                                } else {
                                                    s.settingsImportFailedDesktopToast
                                                }
                                            }
                                        )
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(
                                        index = 5,
                                        requesters = rightRequesters,
                                        onLeft = returnToLeftColumn
                                    )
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
                                        statusBanner = s.settingsCleanupFreedToast(formatOfflineBytes(freed))
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(
                                        index = 6,
                                        requesters = rightRequesters,
                                        onLeft = returnToLeftColumn
                                    )
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsDeleteAllOfflineTitle,
                                    subtitle = s.settingsDeleteAllOfflineDesc(offlineStorageStats.completedCount, formatOfflineBytes(offlineStorageStats.usedBytes)),
                                    trailingText = s.commonDeleteAll,
                                    icon = KelpIconType.TRASH,
                                    onClick = {
                                        controller.offlineManager.deleteAllDownloads()
                                        statusBanner = s.settingsDeleteAllOfflineDoneToast
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(
                                        index = 7,
                                        requesters = rightRequesters,
                                        onLeft = returnToLeftColumn
                                    )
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

                        DesktopLazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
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
                                    index = 0,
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
                                    index = 1,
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
                                    index = 2,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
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
                                    modifier = Modifier.tvSettingsRightItemNav(
                                        index = 3,
                                        requesters = rightRequesters,
                                        onLeft = returnToLeftColumn
                                    )
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsClearWatchHistory,
                                    subtitle = s.settingsClearWatchHistoryDesc(activeProfileDisplayName),
                                    trailingText = s.commonClear,
                                    icon = KelpIconType.TRASH,
                                    onClick = {
                                        controller.clearWatchedHistory()
                                        statusBanner = s.settingsClearWatchHistoryToast(activeProfileDisplayName)
                                    },
                                    modifier = Modifier.tvSettingsRightItemNav(
                                        index = 4,
                                        requesters = rightRequesters,
                                        onLeft = returnToLeftColumn
                                    )
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = s.settingsRunOnboarding,
                                    subtitle = s.settingsRunOnboardingDesc,
                                    trailingText = s.commonStart,
                                    icon = KelpIconType.HOME,
                                    onClick = { controller.restartOnboarding() },
                                    modifier = Modifier.tvSettingsRightItemNav(
                                        index = 5,
                                        requesters = rightRequesters,
                                        onLeft = returnToLeftColumn
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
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
    onSelectAddon: (InstalledAddonEntry) -> Unit
) {
    val s = LocalKelpStrings.current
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
    modifier: Modifier = Modifier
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
                .fillMaxSize()
                .padding(horizontal = 8.dp),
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
