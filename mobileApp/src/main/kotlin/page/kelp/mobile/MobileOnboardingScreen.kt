package page.kelp.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.model.AppProfile
import page.kelp.core.onboarding.OnboardingCatalogData
import page.kelp.core.onboarding.OnboardingStep
import page.kelp.core.sync.SyncRunState
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpBrandLogo
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import page.kelp.ui.KelpQrCodeCanvas

/**
 * Touch-first Android Phone & Tablet onboarding wizard (`:mobileApp`).
 * Pure OLED `#000000` canvas, monochrome high-contrast inversion, adaptive width for tablets,
 * real addon/M3U setup, and built-in CameraX+ZXing QR pairing.
 */
@Composable
fun MobileOnboardingScreen(
    controller: KelpAppController,
    onOpenQrScanner: () -> Unit,
    onFinished: () -> Unit
) {
    val s = LocalKelpStrings.current
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val settings by controller.appSettings.collectAsState()
    val installedAddons by controller.addonRegistry.installedAddons.collectAsState()
    val liveTvState by controller.liveTvState.collectAsState()
    val syncConfig by controller.syncConfig.collectAsState()
    val syncStatus by controller.syncStatus.collectAsState()
    val syncPeers by controller.syncPeers.collectAsState()
    val clipboardManager = LocalClipboardManager.current

    var currentStep by rememberSaveable { mutableStateOf(OnboardingStep.WELCOME) }
    var enteredSyncDirectly by rememberSaveable { mutableStateOf(false) }

    // Step 2: Profile draft
    var profileName by rememberSaveable(activeProfile.id) { mutableStateOf(activeProfile.name) }
    var profileIsKids by rememberSaveable(activeProfile.id) { mutableStateOf(activeProfile.isKids) }

    // Step 3: Sources draft
    var addonUrlInput by rememberSaveable { mutableStateOf("") }
    var isInstallingAddon by remember { mutableStateOf(false) }
    var m3uUrlInput by rememberSaveable { mutableStateOf("") }
    var showM3uField by rememberSaveable { mutableStateOf(false) }
    var sourceStatusMessage by remember { mutableStateOf<String?>(null) }

    // Step 4: Sync draft
    var pairCodeInput by rememberSaveable { mutableStateOf("") }
    var syncFeedbackMessage by remember { mutableStateOf<String?>(null) }

    val navigateBack: () -> Unit = {
        when (currentStep) {
            OnboardingStep.WELCOME -> {}
            OnboardingStep.PROFILE_LANGUAGE -> currentStep = OnboardingStep.WELCOME
            OnboardingStep.SOURCES -> currentStep = OnboardingStep.PROFILE_LANGUAGE
            OnboardingStep.SYNC_PAIR -> {
                currentStep = if (enteredSyncDirectly) {
                    enteredSyncDirectly = false
                    OnboardingStep.WELCOME
                } else {
                    OnboardingStep.SOURCES
                }
            }
        }
    }

    BackHandler(enabled = currentStep != OnboardingStep.WELCOME) {
        navigateBack()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MobilePalette.Background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 620.dp)
        ) {
            // Top bar: brand mark, 4-segment progress bar, Skip button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (currentStep != OnboardingStep.WELCOME) {
                    KelpBrandLogo(height = 20.dp)
                } else {
                    Spacer(Modifier.width(4.dp))
                }

                // 4-segment monochrome progress bar
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OnboardingStep.entries.forEach { step ->
                        val active = step.stepNumber <= currentStep.stepNumber
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (active) Color.White else Color.White.copy(alpha = 0.16f)
                                )
                        )
                    }
                }

                Text(
                    text = s.commonSkip,
                    color = MobilePalette.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            controller.completeOnboarding()
                            onFinished()
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }

            // Scrollable step body
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                when (currentStep) {
                    OnboardingStep.WELCOME -> {
                        Spacer(Modifier.height(10.dp))
                        KelpBrandLogo(height = 46.dp)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = currentStep.localizedTitle(s),
                                color = Color.White,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = currentStep.localizedSubtitle(s),
                                color = MobilePalette.TextSecondary,
                                fontSize = 14.sp,
                                lineHeight = 20.sp
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            MobileOnboardingFeatureCard(
                                icon = KelpIconType.EXTENSION_ADDON,
                                title = s.onboardingFeatSourcesTitleMobile,
                                subtitle = s.onboardingFeatSourcesDescMobile
                            )
                            MobileOnboardingFeatureCard(
                                icon = KelpIconType.SYNC,
                                title = s.onboardingFeatSyncTitleMobile,
                                subtitle = s.onboardingFeatSyncDescMobile
                            )
                            MobileOnboardingFeatureCard(
                                icon = KelpIconType.PLAY,
                                title = s.onboardingFeatPlayerTitleMobile,
                                subtitle = s.onboardingFeatPlayerDescMobile
                            )
                        }
                    }

                    OnboardingStep.PROFILE_LANGUAGE -> {
                        MobileOnboardingStepHeader(currentStep)

                        // Language selection
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = s.onboardingLanguageHeading,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OnboardingCatalogData.languageOptions.forEach { (code, label) ->
                                    MobilePill(
                                        text = label,
                                        selected = settings.language == code,
                                        onClick = {
                                            controller.updateSettings { it.copy(language = code) }
                                        }
                                    )
                                }
                            }
                        }

                        // Profile live preview card
                        val previewName = profileName.takeIf { it.isNotBlank() }?.let {
                            if (KelpI18n.isDefaultMainProfileName(it)) s.profileMainDefault else it
                        } ?: s.profileMainDefault
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MobilePalette.Card)
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            MobileProfileAvatarSquare(
                                profile = activeProfile.copy(
                                    name = previewName,
                                    isKids = profileIsKids
                                ),
                                size = 48.dp
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = previewName,
                                    color = Color.White,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = (if (profileIsKids) s.profileKidsProfile else s.profileStandardProfile) +
                                        "  •  ${OnboardingCatalogData.languageDisplayName(settings.language)}",
                                    color = MobilePalette.TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        }

                        // Profile name input
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = s.onboardingProfileNameHeading,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            MobileOnboardingTextField(
                                value = profileName,
                                onValueChange = { profileName = it },
                                placeholder = s.onboardingProfileNamePlaceholderMobile
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OnboardingCatalogData.localizedProfileNamePresets(s).forEach { preset ->
                                    MobilePill(
                                        text = preset,
                                        selected = profileName.equals(preset, ignoreCase = true),
                                        onClick = {
                                            profileName = preset
                                            if (preset == s.onboardingProfilePresetKids) profileIsKids = true
                                        }
                                    )
                                }
                            }
                        }

                        // Kids toggle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .clickable { profileIsKids = !profileIsKids }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(s.profileKidsProfile, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    s.onboardingKidsProfileDesc,
                                    color = MobilePalette.TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                            Switch(
                                checked = profileIsKids,
                                onCheckedChange = { profileIsKids = it },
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

                    OnboardingStep.SOURCES -> {
                        MobileOnboardingStepHeader(currentStep)

                        // Addon URL block
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MobilePalette.Card)
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                KelpIcon(icon = KelpIconType.EXTENSION_ADDON, color = Color.White, size = 16.dp)
                                Text(
                                    s.settingsInstallAddonUrl,
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                s.onboardingInstallAddonDescMobile,
                                color = MobilePalette.TextSecondary,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                            MobileOnboardingTextField(
                                value = addonUrlInput,
                                onValueChange = { addonUrlInput = it },
                                placeholder = "https://…/manifest.json"
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                MobileSecondaryButton(
                                    text = s.commonPaste,
                                    icon = KelpIconType.PASTE,
                                    onClick = {
                                        val pasted = clipboardManager.getText()?.text.orEmpty().trim()
                                        if (pasted.isNotEmpty()) addonUrlInput = pasted
                                    },
                                    height = 40.dp
                                )
                                Surface(
                                    onClick = {
                                        val url = addonUrlInput.trim()
                                        if (url.isBlank() || isInstallingAddon) return@Surface
                                        isInstallingAddon = true
                                        sourceStatusMessage = s.settingsAddonVerifyingAndInstalling
                                        controller.scope.launch {
                                            runCatching {
                                                controller.addonRegistry.installAddonAutoDetectFromUrl(url)
                                            }.onSuccess { entry ->
                                                addonUrlInput = ""
                                                sourceStatusMessage = s.settingsAddonInstalledToast(entry.manifest.name)
                                            }.onFailure { err ->
                                                sourceStatusMessage = s.settingsAddonInstallError(err.message ?: s.playerErrInvalidAddress)
                                            }
                                            isInstallingAddon = false
                                        }
                                    },
                                    color = Color.White,
                                    contentColor = Color.Black,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f).height(40.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                                    ) {
                                        if (isInstallingAddon) {
                                            CircularProgressIndicator(
                                                color = Color.Black,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        } else {
                                            KelpIcon(icon = KelpIconType.PLUS, color = Color.Black, size = 15.dp)
                                        }
                                        Text(
                                            text = if (isInstallingAddon) s.commonInstalling else s.commonInstall,
                                            color = Color.Black,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }

                        // Optional M3U Live TV quick block
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.04f))
                                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showM3uField = !showM3uField },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                KelpIcon(icon = KelpIconType.LIVE_TV, color = Color.White, size = 16.dp)
                                Text(
                                    text = s.onboardingAddLiveTvM3u,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = if (showM3uField) s.commonHide else s.commonExpand,
                                    color = MobilePalette.TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                            if (showM3uField) {
                                MobileOnboardingTextField(
                                    value = m3uUrlInput,
                                    onValueChange = { m3uUrlInput = it },
                                    placeholder = "https://…/playlist.m3u8"
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    MobileSecondaryButton(
                                        text = s.commonPaste,
                                        icon = KelpIconType.PASTE,
                                        onClick = {
                                            val pasted = clipboardManager.getText()?.text.orEmpty().trim()
                                            if (pasted.isNotEmpty()) m3uUrlInput = pasted
                                        },
                                        height = 38.dp
                                    )
                                    MobilePrimaryButton(
                                        text = s.liveTvAddM3uShort,
                                        icon = KelpIconType.PLUS,
                                        onClick = {
                                            val url = m3uUrlInput.trim()
                                            if (url.isNotBlank()) {
                                                controller.addLiveTvM3uSource(name = "M3U Playlist", urlOrPath = url)
                                                m3uUrlInput = ""
                                                sourceStatusMessage = s.onboardingLiveTvAddedToast
                                            }
                                        },
                                        height = 38.dp,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        sourceStatusMessage?.let { msg ->
                            MobileOnboardingStatusBox(msg)
                        }

                        // Installed sources list
                        if (installedAddons.isNotEmpty() || liveTvState.sources.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = s.onboardingAddedSourcesHeading(
                                        OnboardingCatalogData.formatSourcesCount(installedAddons.size, liveTvState.sources.size, s)
                                    ),
                                    color = MobilePalette.TextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                installedAddons.forEach { entry ->
                                    MobileOnboardingAddedRow(
                                        title = entry.manifest.name,
                                        subtitle = s.onboardingAddonVersionSub(entry.manifest.version)
                                    )
                                }
                                liveTvState.sources.forEach { src ->
                                    MobileOnboardingAddedRow(
                                        title = src.name,
                                        subtitle = "${s.navLiveTv}  •  ${src.type.name}"
                                    )
                                }
                            }
                        }
                    }

                    OnboardingStep.SYNC_PAIR -> {
                        MobileOnboardingStepHeader(currentStep)

                        // Primary phone superpower: CameraX + ZXing QR scanner
                        MobilePrimaryButton(
                            text = s.syncScanQrFromTvPc,
                            icon = KelpIconType.QR_SCAN,
                            onClick = onOpenQrScanner,
                            height = 48.dp,
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Manual 6-char code or URI pairing
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MobilePalette.Card)
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                s.onboardingEnterCodeOrLinkMobile,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            MobileOnboardingTextField(
                                value = pairCodeInput,
                                onValueChange = { pairCodeInput = it },
                                placeholder = s.syncPairInputPlaceholder
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                MobileSecondaryButton(
                                    text = s.commonPaste,
                                    icon = KelpIconType.PASTE,
                                    onClick = {
                                        val pasted = clipboardManager.getText()?.text.orEmpty().trim()
                                        if (pasted.isNotEmpty()) pairCodeInput = pasted
                                    },
                                    height = 40.dp
                                )
                                MobileSecondaryButton(
                                    text = s.syncPairActionBtn,
                                    icon = KelpIconType.LINK,
                                    onClick = {
                                        val input = pairCodeInput.trim()
                                        if (input.isNotBlank()) {
                                            controller.syncCoordinator.pairFromQrOrCode(input) { ok, msg ->
                                                syncFeedbackMessage = msg
                                                if (ok) pairCodeInput = ""
                                            }
                                        }
                                    },
                                    height = 40.dp,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        // Or start a new E2EE group & show QR for TV/PC
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.04f))
                                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                KelpIcon(icon = KelpIconType.QR_CODE, color = Color.White, size = 16.dp)
                                Text(
                                    text = if (syncConfig.isConfigured) s.syncActiveBanner else s.onboardingCreateNewSyncGroup,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = syncStatus.statusText,
                                color = MobilePalette.TextSecondary,
                                fontSize = 12.sp
                            )

                            if (!syncConfig.isConfigured) {
                                MobileSecondaryButton(
                                    text = s.onboardingEnableShowQrMobile,
                                    icon = KelpIconType.SYNC,
                                    onClick = {
                                        controller.syncCoordinator.enableNewSyncGroup()
                                        syncFeedbackMessage = s.syncStatusEnabledMobileOnboarding
                                    },
                                    height = 40.dp,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                val qrUri = remember(syncConfig.syncKeyBase64Url, syncStatus.lanPort, syncStatus.lanIps) {
                                    controller.syncCoordinator.buildCurrentPairingQrUri()
                                }
                                if (qrUri != null) {
                                    Box(
                                        modifier = Modifier.fillMaxWidth(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        KelpQrCodeCanvas(
                                            content = qrUri,
                                            size = 164.dp,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Color.White)
                                                .padding(8.dp)
                                        )
                                    }
                                }
                                syncStatus.activeShortPairCode?.let { code ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color.White.copy(alpha = 0.10f))
                                            .padding(vertical = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = code,
                                            color = Color.White,
                                            fontSize = 24.sp,
                                            fontWeight = FontWeight.Black,
                                            fontFamily = FontFamily.Monospace,
                                            letterSpacing = 4.sp
                                        )
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    MobileSecondaryButton(
                                        text = s.syncGenerateCodeShort,
                                        icon = KelpIconType.KEY,
                                        onClick = {
                                            controller.syncCoordinator.generateShortPairCode { _, msg ->
                                                syncFeedbackMessage = msg
                                            }
                                        },
                                        height = 38.dp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    MobileSecondaryButton(
                                        text = s.syncNowShort,
                                        icon = KelpIconType.REFRESH,
                                        onClick = { controller.syncCoordinator.syncNow() },
                                        height = 38.dp
                                    )
                                }
                                if (syncPeers.isNotEmpty()) {
                                    Text(
                                        text = s.syncPairedDevicesInline(syncPeers.joinToString(", ") { it.name }),
                                        color = MobilePalette.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }

                        syncFeedbackMessage?.let { msg ->
                            MobileOnboardingStatusBox(msg)
                        }

                        // Compact setup summary
                        val syncBadge = when {
                            syncStatus.runState == SyncRunState.SYNCING -> s.syncSyncing
                            syncConfig.isConfigured -> s.syncActive
                            else -> s.syncWithoutSync
                        }
                        val summaryProfileName = if (KelpI18n.isDefaultMainProfileName(activeProfile.name)) {
                            s.profileMainDefault
                        } else activeProfile.name
                        Text(
                            text = "$summaryProfileName  •  ${OnboardingCatalogData.languageDisplayName(settings.language)}  •  ${OnboardingCatalogData.formatSourcesCount(installedAddons.size, liveTvState.sources.size, s)}  •  $syncBadge",
                            color = MobilePalette.TextMuted,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            // Sticky monochrome bottom navigation bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MobilePalette.Chrome)
                    .border(1.dp, Color.White.copy(alpha = 0.08f))
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (currentStep) {
                    OnboardingStep.WELCOME -> {
                        MobilePrimaryButton(
                            text = s.onboardingStartNewSetup,
                            icon = KelpIconType.ARROW_RIGHT,
                            onClick = {
                                enteredSyncDirectly = false
                                currentStep = OnboardingStep.PROFILE_LANGUAGE
                            },
                            height = 48.dp,
                            modifier = Modifier.fillMaxWidth()
                        )
                        MobileSecondaryButton(
                            text = s.onboardingAlreadyHaveKelp,
                            icon = KelpIconType.QR_SCAN,
                            onClick = {
                                enteredSyncDirectly = true
                                currentStep = OnboardingStep.SYNC_PAIR
                            },
                            height = 46.dp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    OnboardingStep.PROFILE_LANGUAGE -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            MobileSecondaryButton(
                                text = s.commonBack,
                                icon = KelpIconType.ARROW_LEFT,
                                onClick = navigateBack,
                                height = 46.dp
                            )
                            MobilePrimaryButton(
                                text = s.commonContinue,
                                icon = KelpIconType.ARROW_RIGHT,
                                onClick = {
                                    controller.updateActiveProfile(profileName, profileIsKids)
                                    currentStep = OnboardingStep.SOURCES
                                },
                                height = 46.dp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    OnboardingStep.SOURCES -> {
                        val hasAnySource = installedAddons.isNotEmpty() || liveTvState.sources.isNotEmpty()
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            MobileSecondaryButton(
                                text = s.commonBack,
                                icon = KelpIconType.ARROW_LEFT,
                                onClick = navigateBack,
                                height = 46.dp
                            )
                            MobilePrimaryButton(
                                text = if (hasAnySource) s.commonContinue else s.onboardingContinueWithoutAddons,
                                icon = KelpIconType.ARROW_RIGHT,
                                onClick = { currentStep = OnboardingStep.SYNC_PAIR },
                                height = 46.dp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    OnboardingStep.SYNC_PAIR -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            MobileSecondaryButton(
                                text = s.commonBack,
                                icon = KelpIconType.ARROW_LEFT,
                                onClick = navigateBack,
                                height = 46.dp
                            )
                            MobilePrimaryButton(
                                text = s.onboardingLaunchKelp,
                                icon = KelpIconType.CHECK,
                                onClick = {
                                    controller.completeOnboarding()
                                    onFinished()
                                },
                                height = 46.dp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileOnboardingStepHeader(step: OnboardingStep) {
    val s = LocalKelpStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = s.onboardingStepCounterUpper(step.stepNumber, OnboardingStep.TOTAL_STEPS),
            color = MobilePalette.TextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp
        )
        Text(
            text = step.localizedTitle(s),
            color = Color.White,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = step.localizedSubtitle(s),
            color = MobilePalette.TextSecondary,
            fontSize = 13.sp,
            lineHeight = 19.sp
        )
    }
}

@Composable
private fun MobileOnboardingFeatureCard(
    icon: KelpIconType,
    title: String,
    subtitle: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MobilePalette.Card)
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            KelpIcon(icon = icon, color = Color.White, size = 18.dp)
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = MobilePalette.TextSecondary, fontSize = 12.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
private fun MobileOnboardingTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF101010))
            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 12.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                color = MobilePalette.TextMuted,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            ),
            cursorBrush = SolidColor(Color.White),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun MobileOnboardingAddedRow(
    title: String,
    subtitle: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        KelpIcon(icon = KelpIconType.CHECK, color = Color.White, size = 15.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = MobilePalette.TextSecondary, fontSize = 11.sp)
        }
    }
}

@Composable
private fun MobileOnboardingStatusBox(message: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(
            text = message,
            color = Color.White,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
