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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
    val title: String,
    val icon: KelpIconType
) {
    ADDONS(SettingsCategory.ADDONS, "Doplňky", KelpIconType.EXTENSION_ADDON),
    SYNC(SettingsCategory.QR_SYNC, "Synchronizace", KelpIconType.SYNC),
    PLAYER(SettingsCategory.PLAYER, "Přehrávač", KelpIconType.PLAY),
    SUBTITLES(SettingsCategory.SUBTITLES, "Titulky", KelpIconType.SUBTITLES),
    OFFLINE(SettingsCategory.DATA, "Offline a záloha", KelpIconType.HARD_DRIVE),
    APP(SettingsCategory.APP, "Vzhled a aplikace", KelpIconType.SETTINGS)
}

/**
 * Pure Desktop TV Settings Screen with full Mouse & Keyboard support.
 *
 * - Contains ONLY settings that are 100% wired up and functional:
 *   1. Doplňky (instalace z URL, přihlášení/odhlášení k účtu doplňku, zapnutí/vypnutí, odinstalace, SQLite uložení)
 *   2. Přehrávač (Auto Frame Rate AFR)
 *   3. Titulky (velikost, barva, průhlednost podkladu, svislý posun, tloušťka písma v přehrávači)
 *   4. Aplikace a data (jazyk katalogu TMDb s okamžitým přenačtením, vymazání historie hledání a sledování)
 * - Supports both Keyboard (Arrow keys, Enter, Escape, physical typing, Ctrl+V paste) and Mouse (click & hover).
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun TvSettingsScreen(
    controller: KelpAppController,
    onCloseSettings: () -> Unit = {}
) {
    val settings by controller.appSettings.collectAsState()
    val addons by controller.addonRegistry.installedAddons.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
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
                    text = "Nastavení",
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
                            text = "Zpět",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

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
                            text = item.title,
                            fontSize = 15.sp,
                            fontWeight = if (isSelected || isItemFocused) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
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
                        text = activeTvCategory.title,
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
                        LazyColumn(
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
                                            text = if (syncConfig.isConfigured) "Šifrovaná synchronizace aktivní (E2EE)" else "Synchronizace vypnutá",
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
                                                text = "Párovací kód: ${syncStatus.activeShortPairCode}",
                                                color = Color.White,
                                                fontSize = 22.sp,
                                                fontWeight = FontWeight.Black
                                            )
                                        }
                                        val peersText = if (syncPeers.isEmpty()) {
                                            "Naskenujte QR kód v mobilní aplikaci KELP nebo použijte 6znakový kód pro připojení TV a telefonu."
                                        } else {
                                            "Spárovaná zařízení (${syncPeers.size}): " + syncPeers.joinToString(", ") {
                                                if (it.isOnlineOnLan) "${it.name} (LAN)" else it.name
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
                                        title = "Zapnout synchronizaci a zobrazit QR kód",
                                        subtitle = "Vygeneruje lokální 256bitový šifrovací klíč bez účtů a hesel",
                                        trailingText = "Zapnout",
                                        icon = KelpIconType.QR_CODE,
                                        onClick = {
                                            controller.syncCoordinator.enableNewSyncGroup()
                                            statusBanner = "Synchronizace zapnuta. Naskenujte QR kód v mobilní aplikaci KELP."
                                        },
                                        modifier = Modifier.tvSettingsRightItemNav(0, rightRequesters, returnToLeftColumn)
                                    )
                                }
                                item {
                                    TvMonochromeActionItem(
                                        title = "Připojit zadáním 6znakového kódu nebo klíče",
                                        subtitle = "Vložte 6znakový kód z telefonu/TV (např. K7M-4P9) nebo 256bitový klíč (Ctrl+V)",
                                        trailingText = "Zadat kód",
                                        icon = KelpIconType.KEY,
                                        onClick = {
                                            activeTextInputRequest = TvPendingTextInputRequest(
                                                title = "Párovací kód z telefonu / TV",
                                                subtitle = "Zadejte 6znakový kód (např. K7M-4P9) nebo vložte 256bitový klíč (Ctrl+V)",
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
                                        title = if (syncStatus.runState == SyncRunState.SYNCING) "Probíhá synchronizace…" else "Synchronizovat nyní",
                                        subtitle = "Okamžitá synchronizace přes domácí Wi-Fi i šifrovanou schránku",
                                        trailingText = "Spustit",
                                        icon = KelpIconType.SYNC,
                                        onClick = { controller.syncCoordinator.syncNow() },
                                        modifier = Modifier.tvSettingsRightItemNav(0, rightRequesters, returnToLeftColumn)
                                    )
                                }
                                item {
                                    TvMonochromeActionItem(
                                        title = "Vygenerovat 6znakový párovací kód",
                                        subtitle = "Krátký jednorázový kód (platí 5 min) pro rychlé připojení Android TV nebo telefonu",
                                        trailingText = syncStatus.activeShortPairCode ?: "Vytvořit",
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
                                        title = "Kopírovat 256bitový synchronizační klíč",
                                        subtitle = "Zkopíruje klíč do systémové schránky pro zálohu nebo přenos na jiný počítač",
                                        trailingText = "Kopírovat",
                                        icon = KelpIconType.COPY,
                                        onClick = {
                                            clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(syncConfig.syncKeyBase64Url))
                                            statusBanner = "256bitový synchronizační klíč zkopírován do schránky."
                                        },
                                        modifier = Modifier.tvSettingsRightItemNav(2, rightRequesters, returnToLeftColumn)
                                    )
                                }
                                item {
                                    TvMonochromeActionItem(
                                        title = "Připojit k jiné skupině zadáním kódu",
                                        subtitle = "Zadejte 6znakový kód nebo klíč z jiného zařízení (Ctrl+V)",
                                        trailingText = "Zadat kód",
                                        icon = KelpIconType.LINK,
                                        onClick = {
                                            activeTextInputRequest = TvPendingTextInputRequest(
                                                title = "Párovací kód",
                                                subtitle = "Zadejte 6znakový kód nebo 256bitový klíč",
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
                                        title = "Lokální synchronizace v domácí Wi-Fi + vzdálené otevření",
                                        subtitle = "Povolí okamžitou LAN synchronizaci a otevírání filmů z telefonu",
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
                                        title = "Vzdálená šifrovaná synchronizace (Relay)",
                                        subtitle = "Umožní synchronizaci i mimo domácí síť bez účtů a hesel",
                                        checked = syncConfig.remoteRelayEnabled,
                                        onToggle = {
                                            controller.syncCoordinator.updateConfig { it.copy(remoteRelayEnabled = !it.remoteRelayEnabled) }
                                        },
                                        modifier = Modifier.tvSettingsRightItemNav(5, rightRequesters, returnToLeftColumn)
                                    )
                                }
                                item {
                                    TvMonochromeSwitchItem(
                                        title = "Synchronizovat doplňky a Živou TV",
                                        subtitle = "Sdílí nainstalované doplňky (vč. přihlášení) a zdroje Živé TV",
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
                                        title = "Adresa sync serveru (Relay)",
                                        subtitle = syncConfig.relayBaseUrl,
                                        trailingText = "Změnit",
                                        icon = KelpIconType.SLIDERS,
                                        onClick = {
                                            activeTextInputRequest = TvPendingTextInputRequest(
                                                title = "Adresa sync relay serveru",
                                                subtitle = "Výchozí: ${SyncConfig.DEFAULT_RELAY_BASE_URL}",
                                                initialValue = syncConfig.relayBaseUrl,
                                                onConfirm = { url ->
                                                    val clean = url.trim().trimEnd('/').ifBlank { SyncConfig.DEFAULT_RELAY_BASE_URL }
                                                    controller.syncCoordinator.updateConfig { it.copy(relayBaseUrl = clean) }
                                                    statusBanner = "Adresa sync serveru uložena: $clean"
                                                }
                                            )
                                        },
                                        modifier = Modifier.tvSettingsRightItemNav(7, rightRequesters, returnToLeftColumn)
                                    )
                                }
                                item {
                                    TvMonochromeActionItem(
                                        title = "Odpojit tento počítač od synchronizace",
                                        subtitle = "Lokální knihovna a historie zůstanou zachovány",
                                        trailingText = "Odpojit",
                                        icon = KelpIconType.TRASH,
                                        onClick = {
                                            controller.syncCoordinator.disconnectSync(clearKey = true)
                                            statusBanner = "Zařízení bylo odpojeno od synchronizace."
                                        },
                                        modifier = Modifier.tvSettingsRightItemNav(8, rightRequesters, returnToLeftColumn)
                                    )
                                }
                            }
                        }
                    }

                    TvWorkingCategory.PLAYER -> {
                        LazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            item {
                                TvMonochromeSwitchItem(
                                    title = "Auto Frame Rate (AFR)",
                                    subtitle = "Automaticky přizpůsobí obnovovací frekvenci obrazovky (24p / 50Hz / 60Hz) přehrávanému videu",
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
                                    title = "Tlačítko „Přeskočit intro“ (Skip Intro)",
                                    subtitle = "Zobrazí tlačítko pro rychlé přeskočení úvodní znělky a rekapitulace u seriálů",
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
                                    title = "Nabídka „Další díl“ (Up Next)",
                                    subtitle = "Zobrazí v závěru epizody kartu pro přechod na následující díl seriálu",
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
                                    title = "Automatické přehrání dalšího dílu",
                                    subtitle = "Spustí odpočet a automaticky přepne na další díl (při vypnutí čeká karta na ruční potvrzení)",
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
                            "20" to "Menší (20 sp)",
                            "24" to "Standardní (24 sp)",
                            "30" to "Velké (30 sp)",
                            "36" to "Extra velké (36 sp)"
                        )
                        val colorOptions = listOf(
                            "#FFFFFF" to "Bílá",
                            "#FACC15" to "Žlutá",
                            "#38BDF8" to "Azurová",
                            "#4ADE80" to "Zelená"
                        )
                        val bgOptions = listOf(
                            "0.0" to "Bez podkladu (0 %)",
                            "0.45" to "Jemný (45 %)",
                            "0.65" to "Standardní (65 %)",
                            "0.9" to "Tmavý (90 %)"
                        )
                        val offsetOptions = listOf(
                            "28" to "Nízko (28 dp)",
                            "48" to "Standardní (48 dp)",
                            "72" to "Výše (72 dp)"
                        )
                        val weightOptions = listOf(
                            "normal" to "Normální",
                            "bold" to "Tučné"
                        )

                        LazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            item {
                                TvMonochromeChoiceItem(
                                    title = "Velikost písma titulků",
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
                                    title = "Barva písma titulků",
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
                                    title = "Průhlednost podkladu titulků",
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
                                    title = "Svislý posun od spodního okraje",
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
                                    title = "Řez písma titulků",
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
                            "1" to "1 souběžné stahování",
                            "2" to "2 souběžná stahování"
                        )
                        val limitOptions = listOf(
                            "0" to "Bez limitu",
                            "10" to "10 GB",
                            "25" to "25 GB",
                            "50" to "50 GB",
                            "100" to "100 GB"
                        )
                        val defaultBackupPath = "${getAppDataDirectoryPath().trimEnd('/', '\\')}/kelp_library_backup.json"

                        LazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            item {
                                TvMonochromeActionItem(
                                    title = "Složka pro offline obsah",
                                    subtitle = "${offlineStorageStats.storagePath.ifBlank { settings.offlineStorageDir.ifBlank { "Výchozí složka aplikace" } }}  •  Obsazeno: ${formatOfflineBytes(offlineStorageStats.usedBytes)} / Volné: ${formatOfflineBytes(offlineStorageStats.availableBytes)}",
                                    trailingText = "Změnit",
                                    icon = KelpIconType.FOLDER,
                                    onClick = {
                                        activeTextInputRequest = TvPendingTextInputRequest(
                                            title = "Složka pro offline soubory",
                                            subtitle = "Zadejte absolutní cestu k adresáři (ponechte prázdné pro výchozí složku aplikace)",
                                            initialValue = settings.offlineStorageDir,
                                            isSecret = false,
                                            onConfirm = { rawPath ->
                                                controller.updateSettings { it.copy(offlineStorageDir = rawPath.trim()) }
                                                statusBanner = if (rawPath.trim().isBlank()) {
                                                    "Obnovena výchozí složka pro offline obsah."
                                                } else {
                                                    "Offline složka nastavena na: ${rawPath.trim()}"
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
                                    title = "Souběžná offline stahování",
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
                                    title = "Limit místa pro offline data",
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
                                    title = "Automaticky smazat offline kopii po zhlédnutí",
                                    subtitle = "Po dokončení filmu nebo epizody automaticky uvolní zabrané místo",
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
                                    title = "Exportovat zálohu knihovny (JSON)",
                                    subtitle = "Uloží všechny kolekce a historii sledování do $defaultBackupPath",
                                    trailingText = "Exportovat",
                                    icon = KelpIconType.FILE_JSON,
                                    onClick = {
                                        val savedPath = controller.exportLibraryBackupToFile()
                                        statusBanner = if (savedPath != null) {
                                            "Záloha knihovny uložena: $savedPath"
                                        } else {
                                            "Nepodařilo se uložit zálohu knihovny."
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
                                    title = "Importovat zálohu knihovny (JSON)",
                                    subtitle = "Sloučí uloženou JSON zálohu se současným profilem (${activeProfile.name})",
                                    trailingText = "Importovat",
                                    icon = KelpIconType.DOWNLOAD,
                                    onClick = {
                                        activeTextInputRequest = TvPendingTextInputRequest(
                                            title = "Import zálohy knihovny (JSON)",
                                            subtitle = "Zadejte cestu k souboru kelp_library_backup.json",
                                            initialValue = defaultBackupPath,
                                            isSecret = false,
                                            onConfirm = { rawPath ->
                                                val res = controller.importLibraryBackupFromFile(rawPath)
                                                statusBanner = if (res != null) {
                                                    "Importováno: ${res.collectionsImported} kolekcí, ${res.watchedImported} v historii."
                                                } else {
                                                    "Import selhal – zkontrolujte cestu a obsah JSON souboru."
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
                                    title = "Vyčistit nedokončená stahování",
                                    subtitle = "Odstraní dočasné .part soubory pozastavených nebo chybných stažení",
                                    trailingText = "Vyčistit",
                                    icon = KelpIconType.REFRESH,
                                    onClick = {
                                        val freed = controller.offlineManager.cleanupPartialFiles()
                                        statusBanner = "Vyčištěno ${formatOfflineBytes(freed)} nedokončených dat."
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
                                    title = "Smazat všechna offline data",
                                    subtitle = "Odstraní všechny stažené filmy a seriály (${offlineStorageStats.completedCount} položek, ${formatOfflineBytes(offlineStorageStats.usedBytes)})",
                                    trailingText = "Smazat vše",
                                    icon = KelpIconType.TRASH,
                                    onClick = {
                                        controller.offlineManager.deleteAllDownloads()
                                        statusBanner = "Všechna offline data byla smazána."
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
                            "auto" to "Automaticky",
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
                            "100" to "100 % (Výchozí)",
                            "110" to "110 %",
                            "120" to "120 %",
                            "130" to "130 %"
                        )
                        val langOptions = listOf(
                            "cs-CZ" to "Čeština (cs-CZ)",
                            "sk-SK" to "Slovenština (sk-SK)",
                            "en-US" to "English (en-US)"
                        )

                        LazyColumn(
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            item {
                                TvMonochromeChoiceItem(
                                    title = "Měřítko rozhraní (UI)",
                                    options = uiScaleOptions,
                                    selectedValue = selectedScaleKey,
                                    displayLabelOverride = customScaleLabel,
                                    subtitleOverride = buildString {
                                        if (scaleDiag != null) {
                                            append(scaleDiag.summaryLabel)
                                            append("  •  ")
                                        }
                                        append("Zkratky: Ctrl + / - / 0")
                                    },
                                    onSelect = { raw ->
                                        if (raw == "auto") {
                                            controller.updateSettings { it.copy(autoUiScale = true, uiScalePercent = 100) }
                                            statusBanner = "Měřítko UI nastaveno na Automaticky."
                                        } else {
                                            val pct = raw.toIntOrNull()?.coerceIn(75, 250) ?: 100
                                            controller.updateSettings { it.copy(autoUiScale = false, uiScalePercent = pct) }
                                            statusBanner = "Měřítko UI nastaveno na $pct %."
                                        }
                                    },
                                    index = 0,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = "Velikost písma v aplikaci",
                                    options = fontScaleOptions,
                                    selectedValue = settings.fontScalePercent.toString(),
                                    onSelect = { raw ->
                                        val pct = raw.toIntOrNull()?.coerceIn(85, 130) ?: 100
                                        controller.updateSettings { it.copy(fontScalePercent = pct) }
                                        statusBanner = "Velikost písma nastavena na $pct %."
                                    },
                                    index = 1,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeChoiceItem(
                                    title = "Jazyk metadat a katalogu (TMDb)",
                                    options = langOptions,
                                    selectedValue = settings.language,
                                    onSelect = { lang ->
                                        controller.updateSettings { it.copy(language = lang) }
                                        statusBanner = "Jazyk katalogu změněn na $lang."
                                    },
                                    index = 2,
                                    requesters = rightRequesters,
                                    onLeft = returnToLeftColumn
                                )
                            }
                            item {
                                TvMonochromeActionItem(
                                    title = "Vymazat historii vyhledávání",
                                    subtitle = "Odstraní uložené dotazy na obrazovce vyhledávání",
                                    trailingText = "Vymazat",
                                    icon = KelpIconType.TRASH,
                                    onClick = {
                                        controller.clearSearchHistory()
                                        statusBanner = "Historie vyhledávání byla vymazána."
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
                                    title = "Vymazat historii sledování",
                                    subtitle = "Odstraní rozkoukané a zhlédnuté položky v aktivním profilu (${activeProfile.name})",
                                    trailingText = "Vymazat",
                                    icon = KelpIconType.TRASH,
                                    onClick = {
                                        controller.clearWatchedHistory()
                                        statusBanner = "Historie sledování v profilu '${activeProfile.name}' byla vymazána."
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
                                    title = "Spustit úvodního průvodce",
                                    subtitle = "Znovu otevře nastavení profilu, jazyka, zdrojů a párování zařízení",
                                    trailingText = "Spustit",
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
    LazyColumn(
        contentPadding = PaddingValues(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        item {
            TvMonochromeActionItem(
                title = "Instalovat doplněk z URL adresy",
                subtitle = "Podporuje původní KELP JSON doplňky i Stremio v3 manifest.json",
                trailingText = "Zadat URL",
                icon = KelpIconType.PLUS,
                onClick = {
                    onRequestTextInput(
                        TvPendingTextInputRequest(
                            title = "Instalovat doplněk z URL",
                            subtitle = "Zadejte HTTP/HTTPS adresu souboru addon.json nebo manifest.json",
                            initialValue = "https://",
                            isSecret = false,
                            onConfirm = { rawUrl ->
                                val targetUrl = rawUrl.trim()
                                if (targetUrl.isNotBlank() && targetUrl != "https://") {
                                    controller.scope.launch {
                                        runCatching {
                                            controller.addonRegistry.installAddonAutoDetectFromUrl(targetUrl)
                                        }.onSuccess { entry ->
                                            onStatusMessage("Doplněk '${entry.manifest.name}' byl nainstalován.")
                                        }.onFailure { err ->
                                            onStatusMessage("Chyba instalace: ${err.message}")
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
                !entry.enabled -> "Vypnuto"
                needsAuth -> "Vyžaduje přihlášení"
                else -> "Aktivní"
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

    LazyColumn(
        contentPadding = PaddingValues(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        item {
            TvMonochromeActionItem(
                title = "Zpět na seznam doplňků",
                subtitle = "${entry.manifest.name} (v${entry.manifest.version}) — ${entry.manifest.description}",
                trailingText = "Zpět",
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
                title = "Povolit tento doplněk",
                subtitle = "Používat doplněk při vyhledávání streamů a katalogů",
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
                    currentValue.isBlank() -> "Nenastaveno"
                    field.isSecret -> "•".repeat(currentValue.length.coerceIn(4, 12))
                    else -> currentValue
                }

                TvMonochromeActionItem(
                    title = field.label,
                    subtitle = if (field.isSecret) "Klikněte pro zadání hesla / tokenu" else "Klikněte pro zadání přihlašovacího údaje",
                    trailingText = displayValue,
                    icon = KelpIconType.KEY,
                    onClick = {
                        onRequestTextInput(
                            TvPendingTextInputRequest(
                                title = "${entry.manifest.name} — ${field.label}",
                                subtitle = "Zadejte hodnotu pro '${field.label}'",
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
                                                if (ok) "Údaje uloženy a přihlášení k '${entry.manifest.name}' bylo úspěšné."
                                                else "Údaje uloženy, ale ověření účtu selhalo – zkontrolujte jméno a heslo."
                                            )
                                        } else {
                                            onStatusMessage("Položka '${field.label}' byla uložena.")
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
                    title = "Přihlásit a ověřit účet doplňku",
                    subtitle = if (entry.isAuthenticated) "Stav: Účet je aktivní a ověřený" else "Stav: Nepřihlášeno",
                    trailingText = if (entry.isAuthenticated) "Přihlášeno" else "Ověřit",
                    icon = KelpIconType.CHECK,
                    onClick = {
                        controller.scope.launch {
                            val ok = controller.addonRegistry.authenticateAddon(
                                entry.manifest.id,
                                entry.credentials
                            )
                            onStatusMessage(
                                if (ok) "Přihlášení k '${entry.manifest.name}' bylo úspěšné."
                                else "Přihlášení selhalo – zkontrolujte zadané údaje."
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
                        title = "Odhlásit účet doplňku",
                        subtitle = "Odstraní uložené přihlašovací údaje pro tento doplněk",
                        trailingText = "Odhlásit",
                        icon = KelpIconType.CLOSE,
                        onClick = {
                            controller.scope.launch {
                                controller.addonRegistry.logoutAddon(entry.manifest.id)
                                onStatusMessage("Účet doplňku '${entry.manifest.name}' byl odhlášen.")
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
                title = "Odinstalovat doplněk",
                subtitle = "Trvale odebere doplněk '${entry.manifest.name}' z aplikace",
                trailingText = "Odinstalovat",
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
                        text = "Pište na klávesnici, vložte přes Ctrl+V nebo vyberte znaky níže...",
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
                (if (isUpperCase) "a–z Malá" else "A–Z Velká") to { isUpperCase = !isUpperCase },
                "Vložit (Ctrl+V)" to {
                    val pasted = clipboardManager.getText()?.text.orEmpty()
                    if (pasted.isNotEmpty()) {
                        textValue += pasted.trim()
                    }
                },
                "⌫ Smazat znak" to { if (textValue.isNotEmpty()) textValue = textValue.dropLast(1) }
            ),
            listOf(
                "Vymazat vše" to { textValue = "" },
                "Potvrdit" to { onSubmit(textValue) },
                "Zrušit" to onCancel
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
