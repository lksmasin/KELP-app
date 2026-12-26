package page.kelp.mobile

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.WatchedType
import page.kelp.core.update.AppUpdateStatus
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType

@Composable
fun KelpMobileRootApp(
    controller: KelpAppController,
    onRequestEnterPip: () -> Unit,
    onToggleOrientation: () -> Unit,
    onSetWindowBrightness: (Float) -> Unit
) {
    val detailState by controller.detailState.collectAsState()
    val activeStream by controller.activeStream.collectAsState()
    val activeLiveSession by controller.activeLiveSession.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val profiles by controller.storage.profiles.collectAsState()
    val installedAddons by controller.addonRegistry.installedAddons.collectAsState()
    val settings by controller.appSettings.collectAsState()
    val effectiveLanguage by controller.effectiveLanguage.collectAsState()
    val syncStatus by controller.syncStatus.collectAsState()
    val incomingRemoteOpen by controller.incomingRemoteOpen.collectAsState()
    val downloads by controller.offlineDownloads.collectAsState()
    val showOnboarding by controller.showOnboarding.collectAsState()
    val showProfilePickerOnStartup by controller.showProfilePickerOnStartup.collectAsState()
    val pendingCrashReport by controller.pendingCrashReport.collectAsState()
    val updateState by controller.updateState.collectAsState()
    val updateBannerDismissed by controller.updateBannerDismissed.collectAsState()
    val libraryStatusMessage by controller.libraryStatusMessage.collectAsState()

    val context = LocalContext.current
    var activeTab by rememberSaveable { mutableStateOf(MobileNavTab.HOME) }
    var settingsPage by rememberSaveable { mutableStateOf<MobileSettingsPage?>(null) }
    var profileOverlayMode by rememberSaveable { mutableStateOf<String?>(null) } // "picker" or "manage"
    var pendingPinChallenge by remember { mutableStateOf<MobilePinChallenge?>(null) }
    var showQrScanner by remember { mutableStateOf(false) }
    var globalToast by remember { mutableStateOf<String?>(null) }
    var notificationPermRequested by rememberSaveable { mutableStateOf(false) }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* User choice respected; Foreground service still works with or without posted notification */ }

    val hasActiveDownloads = downloads.any { it.isActive }
    LaunchedEffect(hasActiveDownloads) {
        if (hasActiveDownloads &&
            !notificationPermRequested &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermRequested = true
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val strings = remember(effectiveLanguage) { KelpI18n.stringsFor(effectiveLanguage) }
    LaunchedEffect(effectiveLanguage) {
        KelpI18n.setLanguageCode(effectiveLanguage)
    }

    fun openParentalProtected(action: () -> Unit) {
        if (controller.requiresParentalPinForProtectedAction()) {
            pendingPinChallenge = MobilePinChallenge(
                title = strings.profilePinParentalTitle,
                subtitle = strings.profilePinParentalSubtitle,
                verify = { pin -> controller.verifyParentalPin(pin) },
                onUnlocked = {
                    pendingPinChallenge = null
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
                if (KelpI18n.isDefaultMainProfileName(it)) strings.profileMainDefault else it
            } ?: strings.profileTitle
            pendingPinChallenge = MobilePinChallenge(
                title = strings.profilePinEnterTitle(targetName),
                subtitle = strings.profileProtectedByPin,
                verify = { pin -> controller.verifyProfilePin(profileId, pin) },
                onUnlocked = {
                    pendingPinChallenge = null
                    controller.selectProfile(profileId)
                }
            )
        } else {
            controller.selectProfile(profileId)
        }
    }

    val isStreamPickerOpen = detailState?.showStreamSelectDialog == true

    // Handle incoming "Remote Open" pushed from another paired KELP device
    LaunchedEffect(incomingRemoteOpen) {
        val cmd = incomingRemoteOpen ?: return@LaunchedEffect
        controller.syncCoordinator.consumeIncomingRemoteOpen()
        settingsPage = null
        showQrScanner = false
        controller.openMediaDetail(
            summary = cmd.summary,
            season = cmd.seasonNumber,
            episode = cmd.episodeNumber,
            autoOpenStreamDialog = cmd.autoOpenStreams
        )
        globalToast = strings.syncRemoteOpenedMobileToast(cmd.senderDeviceName, cmd.summary.title)
    }

    LaunchedEffect(globalToast) {
        if (globalToast != null) {
            delay(3_000L)
            globalToast = null
        }
    }
    LaunchedEffect(libraryStatusMessage) {
        val msg = libraryStatusMessage ?: return@LaunchedEffect
        globalToast = msg
        controller.clearLibraryStatusMessage()
    }

    // Measure unscaled viewport in outer BoxWithConstraints BEFORE applying optional font scale override
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MobilePalette.Background)
    ) {
        val outerDensity = LocalDensity.current
        val fontMul = (settings.fontScalePercent / 100f).coerceIn(0.80f, 1.40f)
        val effectiveDensity = remember(outerDensity.density, outerDensity.fontScale, fontMul) {
            Density(
                density = outerDensity.density,
                fontScale = (outerDensity.fontScale * fontMul).coerceIn(0.75f, 2.0f)
            )
        }

        CompositionLocalProvider(
            LocalDensity provides effectiveDensity,
            LocalKelpStrings provides strings
        ) {
            BackHandler(
                enabled = showQrScanner ||
                    (!showOnboarding && (
                        activeStream != null ||
                            isStreamPickerOpen ||
                            detailState != null ||
                            settingsPage != null ||
                            activeTab != MobileNavTab.HOME
                        ))
            ) {
                when {
                    showQrScanner -> showQrScanner = false
                    activeStream != null -> controller.stopPlaybackAndSaveProgress()
                    isStreamPickerOpen -> controller.closeStreamSelectModal()
                    detailState != null -> controller.closeMediaDetail()
                    settingsPage != null -> settingsPage = null
                    activeTab != MobileNavTab.HOME -> activeTab = MobileNavTab.HOME
                }
            }

            KelpMobileTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MobilePalette.Background)
                ) {
                    if (showOnboarding) {
                        MobileOnboardingScreen(
                            controller = controller,
                            onOpenQrScanner = { showQrScanner = true },
                            onFinished = {
                                settingsPage = null
                                activeTab = MobileNavTab.HOME
                            }
                        )
                    } else {
                    // 1. Main Mobile Chrome + Tabs (kept composed to preserve scroll state)
                    MobileChromeScaffold(
                        activeTab = activeTab,
                        onSelectTab = { activeTab = it },
                        activeProfile = activeProfile,
                        profiles = profiles,
                        syncStatus = syncStatus,
                        installedAddonsCount = installedAddons.size,
                        onSelectProfile = { selectProfileWithPinCheck(it) },
                        onOpenProfileSwitcher = {
                            controller.refreshProfileStats()
                            profileOverlayMode = "picker"
                        },
                        onOpenManageProfiles = {
                            openParentalProtected {
                                controller.refreshProfileStats()
                                profileOverlayMode = "manage"
                            }
                        },
                        onOpenSettings = {
                            openParentalProtected {
                                settingsPage = MobileSettingsPage.ROOT
                            }
                        },
                        onOpenSyncSettings = {
                            openParentalProtected {
                                settingsPage = MobileSettingsPage.SYNC
                            }
                        },
                        onTriggerQuickSync = {
                            controller.syncCoordinator.syncNow()
                            globalToast = strings.syncSyncingLibraryBanner
                        }
                    ) { layoutClass, _ ->
                        when (activeTab) {
                            MobileNavTab.HOME -> MobileHomeScreen(
                                controller = controller,
                                layoutClass = layoutClass,
                                onOpenMedia = { controller.openMediaDetail(it) },
                                onPlayUpNext = { up ->
                                    val mt = if (up.type == WatchedType.EPISODE) MediaType.SERIES else MediaType.MOVIE
                                    val tid = up.showTmdbId ?: up.tmdbId
                                    controller.openMediaDetail(
                                        MediaSummary(
                                            id = "tmdb:$tid",
                                            tmdbId = tid,
                                            title = up.title,
                                            type = mt,
                                            posterUrl = up.posterUrl,
                                            backdropUrl = up.backdropUrl ?: up.posterUrl
                                        ),
                                        season = up.seasonNumber ?: 1,
                                        episode = up.episodeNumber ?: 1
                                    )
                                }
                            )

                            MobileNavTab.SEARCH -> MobileSearchScreen(
                                controller = controller,
                                layoutClass = layoutClass,
                                onOpenMedia = { controller.openMediaDetail(it) }
                            )

                            MobileNavTab.LIVE_TV -> MobileLiveTvScreen(
                                controller = controller,
                                layoutClass = layoutClass
                            )

                            MobileNavTab.LIBRARY -> MobileLibraryScreen(
                                controller = controller,
                                layoutClass = layoutClass,
                                onOpenMedia = { summary, season, episode ->
                                    controller.openMediaDetail(summary, season = season, episode = episode)
                                }
                            )
                        }
                    }

                    // 2. Settings Fullscreen Layer
                    settingsPage?.let { page ->
                        MobileSettingsScreen(
                            controller = controller,
                            initialPage = page,
                            onOpenQrScanner = { showQrScanner = true },
                            onOpenProfileManager = {
                                openParentalProtected {
                                    controller.refreshProfileStats()
                                    profileOverlayMode = "manage"
                                }
                            },
                            onClose = { settingsPage = null }
                        )
                    }

                    // 3. Media Detail & Stream Picker Sheet
                    if (detailState != null && activeStream == null) {
                        MobileMediaDetailScreen(controller = controller)
                        if (isStreamPickerOpen) {
                            MobileStreamPickerSheet(controller = controller)
                        }
                    }

                    // 4. Fullscreen Touch Gesture Video Player (Dedicated Live TV Player vs. VOD Player)
                    if (activeLiveSession != null) {
                        MobileLivePlayerScreen(
                            controller = controller,
                            session = activeLiveSession!!,
                            onRequestEnterPip = onRequestEnterPip,
                            onToggleOrientation = onToggleOrientation,
                            onSetWindowBrightness = onSetWindowBrightness
                        )
                    } else activeStream?.let { stream ->
                        MobilePlayerScreen(
                            controller = controller,
                            stream = stream,
                            onRequestEnterPip = onRequestEnterPip,
                            onToggleOrientation = onToggleOrientation,
                            onSetWindowBrightness = onSetWindowBrightness
                        )
                    }

                    // 4b. Fullscreen "Kdo se dívá?" / Profile Management Screens
                    if (activeStream == null && activeLiveSession == null) {
                        when {
                            profileOverlayMode == "manage" -> {
                                MobileManageProfilesScreen(
                                    controller = controller,
                                    onClose = { profileOverlayMode = null }
                                )
                            }
                            showProfilePickerOnStartup || profileOverlayMode == "picker" -> {
                                MobileProfilePickerScreen(
                                    controller = controller,
                                    allowDismiss = profileOverlayMode == "picker",
                                    onOpenManageProfiles = {
                                        controller.dismissProfilePickerOnStartup()
                                        profileOverlayMode = "manage"
                                    },
                                    onDismiss = {
                                        profileOverlayMode = null
                                        controller.dismissProfilePickerOnStartup()
                                    }
                                )
                            }
                        }
                    }
                    }

                    // 5. PIN verification sheet for quick profile switching / parental lock
                    pendingPinChallenge?.let { challenge ->
                        MobilePinBottomSheet(
                            title = challenge.title,
                            subtitle = challenge.subtitle,
                            onVerifyPin = challenge.verify,
                            onSuccess = challenge.onUnlocked,
                            onDismiss = { pendingPinChallenge = null }
                        )
                    }

                    // 5. Open-source CameraX + ZXing QR Scanner Overlay
                    if (showQrScanner) {
                        MobileQrScannerScreen(
                            onQrDecoded = { raw ->
                                showQrScanner = false
                                controller.syncCoordinator.pairFromQrOrCode(raw) { _, msg ->
                                    globalToast = msg
                                }
                            },
                            onClose = { showQrScanner = false }
                        )
                    }

                    // 5b. Startup Crash Report recovery dialog (Beta testing)
                    pendingCrashReport?.let { crash ->
                        AlertDialog(
                            onDismissRequest = { controller.dismissPendingCrashReport() },
                            containerColor = Color(0xFF141414),
                            titleContentColor = Color.White,
                            textContentColor = Color.White.copy(alpha = 0.82f),
                            title = {
                                Text(
                                    text = strings.crashDialogTitle,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 17.sp
                                )
                            },
                            text = {
                                Text(
                                    text = strings.crashDialogBody(crash.exceptionType),
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp
                                )
                            },
                            confirmButton = {
                                TextButton(onClick = { controller.exportDiagnosticsReport() }) {
                                    Text(strings.crashDialogExport, color = Color.White, fontWeight = FontWeight.Bold)
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { controller.dismissPendingCrashReport() }) {
                                    Text(strings.crashDialogDismiss, color = Color.White.copy(alpha = 0.70f))
                                }
                            }
                        )
                    }

                    // 5c. Subtle Update Available banner (tapping opens Settings -> App)
                    if (controller.isInAppUpdaterSupported &&
                        updateState.status == AppUpdateStatus.UPDATE_AVAILABLE &&
                        !updateBannerDismissed &&
                        !showOnboarding &&
                        activeStream == null &&
                        activeLiveSession == null &&
                        settingsPage == null
                    ) {
                        val ver = updateState.availableRelease?.versionName.orEmpty()
                        if (ver.isNotBlank()) {
                            Row(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .statusBarsPadding()
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xF0141414))
                                    .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
                                    .clickable {
                                        controller.dismissUpdateBanner()
                                        openParentalProtected { settingsPage = MobileSettingsPage.SYSTEM }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                KelpIcon(KelpIconType.DOWNLOAD, color = Color.White, size = 16.dp)
                                Text(
                                    text = strings.updateAvailableBanner(ver),
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { controller.dismissUpdateBanner() }
                                        .padding(4.dp)
                                ) {
                                    KelpIcon(KelpIconType.CLOSE, color = Color.White.copy(alpha = 0.7f), size = 14.dp)
                                }
                            }
                        }
                    }

                    // 6. Global Monochrome Toast
                    globalToast?.let { msg ->
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(horizontal = 20.dp, vertical = 76.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xEE141414))
                                .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = msg,
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}
