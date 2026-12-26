package page.kelp.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent as ComposeKeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import java.awt.Window
import page.kelp.core.player.LibMpvJnaBackend
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.model.MediaType
import page.kelp.core.model.PinVerifyResult
import page.kelp.core.update.AppUpdateStatus
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import page.kelp.ui.LocalUiScaleDiagnostics
import page.kelp.ui.ScreensaverEngine
import page.kelp.ui.UiScaleCalculator
import kotlin.math.roundToInt

private data class DesktopRootPinGate(
    val title: String,
    val subtitle: String,
    val verify: (String) -> PinVerifyResult,
    val onUnlocked: () -> Unit
)

/**
 * Root Composable for the Desktop TV UI (Mouse + Keyboard).
 * Opens directly into the main TV screen with `TvChromeScaffold`, wrapped in an automatic/manual
 * HiDPI `LocalDensity` provider (fixes tiny UI on 4K Linux tablets without affecting 4K video output).
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun KelpTvRootApp(
    controller: KelpAppController,
    hostWindow: Window? = null,
    isWindowMinimized: Boolean = false,
    onPreviewGlobalKeyEvent: (ComposeKeyEvent) -> Boolean = { false },
    onToggleFullscreen: () -> Unit = {},
    onExitApp: (() -> Unit)? = null
) {
    val backDispatcher = remember { DesktopBackDispatcher() }
    val detailState by controller.detailState.collectAsState()
    val activeStream by controller.activeStream.collectAsState()
    val activeLiveSession by controller.activeLiveSession.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val profiles by controller.storage.profiles.collectAsState()
    val installedAddons by controller.addonRegistry.installedAddons.collectAsState()
    val settings by controller.appSettings.collectAsState()
    val effectiveLanguage by controller.effectiveLanguage.collectAsState()
    val currentStrings = remember(effectiveLanguage) {
        KelpI18n.setLanguageCode(effectiveLanguage)
        KelpI18n.stringsFor(effectiveLanguage)
    }
    LaunchedEffect(effectiveLanguage) {
        KelpI18n.setLanguageCode(effectiveLanguage)
    }
    val incomingRemoteOpen by controller.incomingRemoteOpen.collectAsState()
    val showOnboarding by controller.showOnboarding.collectAsState()
    val showProfilePickerOnStartup by controller.showProfilePickerOnStartup.collectAsState()
    val pendingCrashReport by controller.pendingCrashReport.collectAsState()
    val updateState by controller.updateState.collectAsState()
    val updateBannerDismissed by controller.updateBannerDismissed.collectAsState()
    val libraryStatusMessage by controller.libraryStatusMessage.collectAsState()

    SuppressDesktopScreensaverWhileActive(active = pendingCrashReport != null)

    val displayProbe = remember { DesktopDisplayScale.probe() }
    var activeTvTab by remember { mutableStateOf(TvSectionTab.HOME) }
    var initialHomeFocusConsumed by rememberSaveable { mutableStateOf(false) }
    var zoomToastMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(libraryStatusMessage) {
        val msg = libraryStatusMessage ?: return@LaunchedEffect
        zoomToastMessage = msg
        delay(2600L)
        controller.clearLibraryStatusMessage()
    }
    var profileOverlayMode by remember { mutableStateOf<String?>(null) } // "picker" or "manage"
    var pendingPinGate by remember { mutableStateOf<DesktopRootPinGate?>(null) }
    var lastActivityTick by remember { mutableLongStateOf(0L) }
    var isMenuScreensaverActive by remember { mutableStateOf(false) }

    fun openParentalProtected(action: () -> Unit) {
        if (controller.requiresParentalPinForProtectedAction()) {
            pendingPinGate = DesktopRootPinGate(
                title = currentStrings.profilePinParentalTitle,
                subtitle = currentStrings.profilePinParentalSubtitle,
                verify = { pin -> controller.verifyParentalPin(pin) },
                onUnlocked = {
                    pendingPinGate = null
                    action()
                }
            )
        } else {
            action()
        }
    }

    fun selectProfileWithPinCheck(profileId: String) {
        if (controller.requiresPinToSwitchTo(profileId)) {
            val target = profiles.firstOrNull { it.id == profileId }
            val targetName = target?.name?.let {
                if (KelpI18n.isDefaultMainProfileName(it)) currentStrings.profileMainDefault else it
            } ?: currentStrings.profileTitle
            pendingPinGate = DesktopRootPinGate(
                title = currentStrings.profilePinEnterTitle(targetName),
                subtitle = currentStrings.profileProtectedByPin,
                verify = { pin -> controller.verifyProfilePin(profileId, pin) },
                onUnlocked = {
                    pendingPinGate = null
                    controller.selectProfile(profileId)
                }
            )
        } else {
            controller.selectProfile(profileId)
        }
    }

    LaunchedEffect(incomingRemoteOpen) {
        val cmd = incomingRemoteOpen ?: return@LaunchedEffect
        isMenuScreensaverActive = false
        controller.syncCoordinator.consumeIncomingRemoteOpen()
        if (activeStream != null) {
            controller.stopPlaybackAndSaveProgress()
        }
        controller.openMediaDetail(
            summary = cmd.summary,
            season = cmd.seasonNumber,
            episode = cmd.episodeNumber,
            autoOpenStreamDialog = cmd.autoOpenStreams
        )
        zoomToastMessage = currentStrings.syncRemoteOpenedToast(cmd.senderDeviceName, cmd.summary.title)
    }

    LaunchedEffect(zoomToastMessage) {
        if (zoomToastMessage != null) {
            delay(1800L)
            zoomToastMessage = null
        }
    }

    val isStreamDialogOpen = detailState?.showStreamSelectDialog == true
    val isProfileScreenVisible = showProfilePickerOnStartup || profileOverlayMode != null
    val isMainChromeActive = activeStream == null && activeLiveSession == null && detailState == null && !isProfileScreenVisible && pendingPinGate == null && !isMenuScreensaverActive

    LaunchedEffect(isWindowMinimized, activeStream != null, activeLiveSession != null) {
        if (isWindowMinimized || activeStream != null || activeLiveSession != null) {
            isMenuScreensaverActive = false
        } else {
            lastActivityTick++
        }
    }

    val canAutoStartMenuScreensaver = settings.menuScreensaverMinutes > 0 &&
        !showOnboarding &&
        !isMenuScreensaverActive &&
        !isWindowMinimized &&
        activeStream == null &&
        activeLiveSession == null &&
        !isStreamDialogOpen &&
        pendingPinGate == null &&
        DesktopScreensaverSuppressor.activeModalCount == 0

    LaunchedEffect(canAutoStartMenuScreensaver, settings.menuScreensaverMinutes, lastActivityTick) {
        if (canAutoStartMenuScreensaver) {
            delay(settings.menuScreensaverMinutes.coerceIn(1, 60) * 60_000L)
            isMenuScreensaverActive = true
        }
    }

    // Outer BoxWithConstraints measures unscaled viewport BEFORE applying LocalDensity override (zero feedback loop)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(TvPalette.Background)
    ) {
        val outerDensity = LocalDensity.current
        val scaleDiag = remember(
            maxWidth,
            maxHeight,
            outerDensity.density,
            outerDensity.fontScale,
            displayProbe.detectedLinuxHiDpiFactor,
            settings.autoUiScale,
            settings.uiScalePercent,
            settings.fontScalePercent
        ) {
            UiScaleCalculator.computeDesktopScale(
                viewportWidthDp = maxWidth.value,
                viewportHeightDp = maxHeight.value,
                systemDensity = outerDensity.density,
                systemFontScale = outerDensity.fontScale,
                detectedLinuxHiDpiFactor = displayProbe.detectedLinuxHiDpiFactor,
                autoUiScale = settings.autoUiScale,
                uiScalePercent = settings.uiScalePercent,
                fontScalePercent = settings.fontScalePercent
            )
        }

        val overriddenDensity = remember(scaleDiag.effectiveDensity, scaleDiag.effectiveFontScale) {
            Density(
                density = scaleDiag.effectiveDensity,
                fontScale = scaleDiag.effectiveFontScale
            )
        }
        val baseViewConfig = LocalViewConfiguration.current
        val desktopViewConfig = remember(baseViewConfig, overriddenDensity) {
            DesktopScaledViewConfiguration(
                delegate = baseViewConfig,
                touchSlop = computeDesktopTouchSlopPx(overriddenDensity)
            )
        }

        CompositionLocalProvider(
            LocalKelpStrings provides currentStrings,
            LocalDesktopBackDispatcher provides backDispatcher,
            LocalUiScaleDiagnostics provides scaleDiag,
            LocalDensity provides overriddenDensity,
            LocalViewConfiguration provides desktopViewConfig
        ) {
            BackHandler(
                enabled = !showOnboarding && (activeStream != null || isStreamDialogOpen || detailState != null || activeTvTab != TvSectionTab.HOME)
            ) {
                when {
                    activeStream != null -> controller.stopPlaybackAndSaveProgress()
                    isStreamDialogOpen -> controller.closeStreamSelectModal()
                    detailState != null -> controller.closeMediaDetail()
                    activeTvTab != TvSectionTab.HOME -> activeTvTab = TvSectionTab.HOME
                }
            }

            KelpTvTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(TvPalette.Background)
                        .trackDesktopInputMode()
                        .pointerInput(Unit) {
                            var lastPointerPos: Offset? = null
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val pos = event.changes.firstOrNull()?.position
                                    when (event.type) {
                                        PointerEventType.Press, PointerEventType.Scroll -> {
                                            lastActivityTick++
                                        }
                                        PointerEventType.Move -> {
                                            if (pos != null) {
                                                val prev = lastPointerPos
                                                if (prev == null) {
                                                    lastPointerPos = pos
                                                } else if (ScreensaverEngine.isPointerMovementWake(pos.x - prev.x, pos.y - prev.y)) {
                                                    lastPointerPos = pos
                                                    lastActivityTick++
                                                }
                                            }
                                        }
                                        else -> {}
                                    }
                                }
                            }
                        }
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown) {
                                lastActivityTick++
                            }
                            if (isMenuScreensaverActive) {
                                return@onPreviewKeyEvent false
                            }
                            // Instant UI zoom shortcuts: Ctrl + '+', Ctrl + '-', Ctrl + '0' (Auto)
                            if (event.type == KeyEventType.KeyDown && (event.isCtrlPressed || event.isMetaPressed)) {
                                when (event.key) {
                                    Key.Plus, Key.Equals, Key.NumPadAdd -> {
                                        val basePct = if (settings.autoUiScale) scaleDiag.effectivePercent else settings.uiScalePercent
                                        val next = (((basePct + 5) / 10) * 10 + 10).coerceIn(75, 250)
                                        controller.updateSettings { it.copy(autoUiScale = false, uiScalePercent = next) }
                                        zoomToastMessage = currentStrings.settingsUiScaleHudPercent(next)
                                        return@onPreviewKeyEvent true
                                    }
                                    Key.Minus, Key.NumPadSubtract -> {
                                        val basePct = if (settings.autoUiScale) scaleDiag.effectivePercent else settings.uiScalePercent
                                        val next = (((basePct + 5) / 10) * 10 - 10).coerceIn(75, 250)
                                        controller.updateSettings { it.copy(autoUiScale = false, uiScalePercent = next) }
                                        zoomToastMessage = currentStrings.settingsUiScaleHudPercent(next)
                                        return@onPreviewKeyEvent true
                                    }
                                    Key.Zero, Key.NumPad0 -> {
                                        controller.updateSettings { it.copy(autoUiScale = true, uiScalePercent = 100) }
                                        val autoPct = (scaleDiag.detectedOsHiDpiFactor * 100f).roundToInt()
                                        zoomToastMessage = currentStrings.settingsUiScaleHudAuto(autoPct)
                                        return@onPreviewKeyEvent true
                                    }
                                    else -> {}
                                }
                            }

                            if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                when (event.nativeKeyEvent.keyCode) {
                                    KeyEvent.KEYCODE_ESCAPE -> {
                                        if (backDispatcher.dispatchBack()) {
                                            true
                                        } else {
                                            false
                                        }
                                    }
                                    KeyEvent.KEYCODE_SEARCH -> {
                                        if (activeStream == null) {
                                            activeTvTab = TvSectionTab.SEARCH
                                            true
                                        } else {
                                            false
                                        }
                                    }
                                    KeyEvent.KEYCODE_TV, KeyEvent.KEYCODE_GUIDE -> {
                                        if (activeStream == null) {
                                            activeTvTab = TvSectionTab.LIVE_TV
                                            true
                                        } else {
                                            false
                                        }
                                    }
                                    else -> false
                                }
                            } else {
                                false
                            }
                        }
                ) {
                if (showOnboarding) {
                    KelpDesktopOnboardingScreen(
                        controller = controller,
                        onFinished = { activeTvTab = TvSectionTab.HOME }
                    )
                } else {
                // 1. Main TV Chrome & Discovery/Tabs (kept in composition so scroll & focus state are preserved)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .focusProperties {
                            canFocus = isMainChromeActive
                        }
                ) {
                    TvChromeScaffold(
                        activeTab = activeTvTab,
                        onSelectTab = { activeTvTab = it },
                        activeProfile = activeProfile,
                        profiles = profiles,
                        onSelectProfile = { profileId ->
                            selectProfileWithPinCheck(profileId)
                        },
                        onOpenProfileSwitcher = {
                            controller.refreshProfileStats()
                            profileOverlayMode = "picker"
                        },
                        onOpenProfileManager = {
                            openParentalProtected {
                                controller.refreshProfileStats()
                                profileOverlayMode = "manage"
                            }
                        },
                        onOpenSettings = {
                            openParentalProtected {
                                activeTvTab = TvSectionTab.SETTINGS
                            }
                        },
                        onExitApp = onExitApp,
                        installedAddonsCount = installedAddons.size,
                        isForegroundActive = isMainChromeActive
                    ) {
                        when (activeTvTab) {
                            TvSectionTab.HOME,
                            TvSectionTab.MOVIES,
                            TvSectionTab.SERIES -> {
                                val filterType = when (activeTvTab) {
                                    TvSectionTab.MOVIES -> MediaType.MOVIE
                                    TvSectionTab.SERIES -> MediaType.SERIES
                                    else -> null
                                }
                                TvHomeDiscoveryScreen(
                                    controller = controller,
                                    filterType = filterType,
                                    isScreenActive = isMainChromeActive,
                                    shouldRequestInitialFocus = !initialHomeFocusConsumed && activeTvTab == TvSectionTab.HOME,
                                    onInitialFocusConsumed = { initialHomeFocusConsumed = true },
                                    onOpenMedia = { controller.openMediaDetail(it) },
                                    onPlayMediaDirect = { controller.openMediaDetail(it) },
                                    onPlayUpNext = { up ->
                                        val mediaType = if (up.type == page.kelp.core.model.WatchedType.EPISODE) {
                                            MediaType.SERIES
                                        } else {
                                            MediaType.MOVIE
                                        }
                                        controller.openMediaDetail(
                                            page.kelp.core.model.MediaSummary(
                                                id = "tmdb:${up.showTmdbId ?: up.tmdbId}",
                                                tmdbId = up.showTmdbId ?: up.tmdbId,
                                                title = up.title,
                                                type = mediaType,
                                                posterUrl = up.posterUrl,
                                                backdropUrl = up.backdropUrl?.takeIf { it.isNotBlank() && it != up.posterUrl }
                                            ),
                                            season = up.seasonNumber ?: 1,
                                            episode = up.episodeNumber ?: 1
                                        )
                                    }
                                )
                            }

                            TvSectionTab.SEARCH -> TvSearchScreen(controller = controller)
                            TvSectionTab.LIVE_TV -> TvLiveTvScreen(controller = controller)
                            TvSectionTab.LIBRARY -> TvLibraryScreen(controller = controller)
                            TvSectionTab.SETTINGS -> TvSettingsScreen(
                                controller = controller,
                                onCloseSettings = { activeTvTab = TvSectionTab.HOME },
                                onOpenProfileManager = {
                                    openParentalProtected {
                                        controller.refreshProfileStats()
                                        profileOverlayMode = "manage"
                                    }
                                },
                                onPreviewScreensaver = {
                                    isMenuScreensaverActive = true
                                }
                            )
                        }
                    }
                }

                // 2. Full-screen Media Detail & Stream Picker Overlay
                if (detailState != null && activeStream == null) {
                    TvMediaDetailScreen(controller = controller)
                    if (isStreamDialogOpen) {
                        TvStreamPickerOverlay(controller = controller)
                    }
                }

                    // 3. Full-screen Video Player Overlay (Dedicated Live TV Player vs. VOD Player)
                    val mpvBackend = controller.playerBackend as? LibMpvJnaBackend
                    val wantNativeGpuHost = if (mpvBackend != null) {
                        val want by mpvBackend.wantNativeGpuHost.collectAsState()
                        want
                    } else {
                        false
                    }
                    val isPlayerActive = activeLiveSession != null || activeStream != null
                    if (isPlayerActive) {
                        val playerUiContent: @Composable () -> Unit = {
                            if (activeLiveSession != null) {
                                TvLivePlayerScreen(
                                    controller = controller,
                                    session = activeLiveSession!!,
                                    isGlobalScreensaverActive = false
                                )
                            } else if (activeStream != null) {
                                TvPlayerScreen(
                                    controller = controller,
                                    stream = activeStream!!,
                                    isGlobalScreensaverActive = false,
                                    onToggleFullscreen = onToggleFullscreen
                                )
                            }
                        }

                        if (hostWindow != null && mpvBackend != null && wantNativeGpuHost) {
                            DesktopGpuPlayerHost(
                                hostWindow = hostWindow,
                                mpvBackend = mpvBackend,
                                isWindowMinimized = isWindowMinimized,
                                onPreviewGlobalKeyEvent = onPreviewGlobalKeyEvent,
                                overlayContent = playerUiContent
                            )
                        } else {
                            playerUiContent()
                        }
                    }

                    // 4. Full-screen "Kdo se dívá?" & Profile Manager overlay
                    if (isProfileScreenVisible && activeStream == null && activeLiveSession == null) {
                        DesktopProfilePickerScreen(
                            controller = controller,
                            initialEditMode = profileOverlayMode == "manage",
                            allowDismiss = profileOverlayMode != null,
                            onDismiss = {
                                profileOverlayMode = null
                                controller.dismissProfilePickerOnStartup()
                            }
                        )
                    }

                    // 5. PIN verification gate for quick drawer switching / parental Settings protection
                    pendingPinGate?.let { gate ->
                        DesktopProfilePinOverlay(
                            title = gate.title,
                            subtitle = gate.subtitle,
                            onVerifyPin = gate.verify,
                            onSuccess = gate.onUnlocked,
                            onDismiss = { pendingPinGate = null }
                        )
                    }
                }

                    // 6. Full-screen Ambient Menu Screensaver overlay
                    AnimatedVisibility(
                        visible = isMenuScreensaverActive,
                        enter = fadeIn(animationSpec = tween(durationMillis = 450)),
                        exit = fadeOut(animationSpec = tween(durationMillis = 220)),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        DesktopMenuScreensaverOverlay(
                            controller = controller,
                            onDismiss = {
                                isMenuScreensaverActive = false
                                lastActivityTick++
                            }
                        )
                    }

                    // 7. Startup Crash Reporter Dialog (beta testing recovery)
                    pendingCrashReport?.let { crash ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.78f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                modifier = Modifier
                                    .widthIn(max = 520.dp)
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF101010))
                                    .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)), RoundedCornerShape(12.dp))
                                    .padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    KelpIcon(KelpIconType.WARNING, color = Color.White, size = 20.dp)
                                    Text(
                                        text = currentStrings.crashDialogTitle,
                                        color = Color.White,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = currentStrings.crashDialogBody(crash.exceptionType),
                                    color = Color.White.copy(alpha = 0.75f),
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
                                ) {
                                    TvMonochromeActionButton(
                                        label = currentStrings.crashDialogDismiss,
                                        icon = KelpIconType.CLOSE,
                                        onClick = { controller.dismissPendingCrashReport() }
                                    )
                                    TvMonochromeActionButton(
                                        label = currentStrings.crashDialogExport,
                                        icon = KelpIconType.FILE_JSON,
                                        onClick = { controller.exportDiagnosticsReport() }
                                    )
                                }
                            }
                        }
                    }

                    // 8. Subtle non-focusable Zoom / Status Feedback Toast & Update Available Banner
                    val availableVersion = updateState.availableRelease?.versionName.orEmpty()
                    val showUpdateBanner = zoomToastMessage == null &&
                        updateState.status == AppUpdateStatus.UPDATE_AVAILABLE &&
                        availableVersion.isNotBlank() &&
                        !updateBannerDismissed &&
                        activeStream == null &&
                        activeLiveSession == null &&
                        !showOnboarding

                    if (zoomToastMessage != null) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 20.dp, end = 28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xE6121212))
                                .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = zoomToastMessage!!,
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    } else if (showUpdateBanner) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 20.dp, end = 28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xF0141414))
                                .border(1.dp, Color.White.copy(alpha = 0.30f), RoundedCornerShape(8.dp))
                                .clickable {
                                    controller.dismissUpdateBanner()
                                    openParentalProtected {
                                        activeTvTab = TvSectionTab.SETTINGS
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            KelpIcon(KelpIconType.DOWNLOAD, color = Color.White, size = 14.dp)
                            Text(
                                text = "${currentStrings.updateAvailableBanner(availableVersion)}  •  ${currentStrings.settingsTitle}",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable { controller.dismissUpdateBanner() }
                                    .padding(4.dp)
                            ) {
                                KelpIcon(KelpIconType.CLOSE, color = Color.White.copy(alpha = 0.7f), size = 12.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}
