package page.kelp.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.kelpStrings
import page.kelp.core.onboarding.OnboardingCatalogData
import page.kelp.core.onboarding.OnboardingStep
import page.kelp.core.sync.SyncRunState
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpBrandLogo
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import page.kelp.ui.KelpQrCodeCanvas

/**
 * Desktop (Linux & Windows) first-run onboarding wizard.
 * - Pure `#000000` OLED canvas with zero spotlight dimming (`alpha = 1f`).
 * - Mouse + Keyboard ergonomics: `.tvActiveState`, `PointerIcon.Hand`, `BasicTextField` with `Ctrl+V` / Paste, `Esc` back.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun KelpDesktopOnboardingScreen(
    controller: KelpAppController,
    onFinished: () -> Unit
) {
    val s = kelpStrings()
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

    var profileName by rememberSaveable(activeProfile.id) { mutableStateOf(activeProfile.name) }
    var profileIsKids by rememberSaveable(activeProfile.id) { mutableStateOf(activeProfile.isKids) }

    var addonUrlInput by rememberSaveable { mutableStateOf("") }
    var isInstallingAddon by remember { mutableStateOf(false) }
    var m3uUrlInput by rememberSaveable { mutableStateOf("") }
    var sourceStatus by remember { mutableStateOf<String?>(null) }

    var pairCodeInput by rememberSaveable { mutableStateOf("") }
    var syncStatusMsg by remember { mutableStateOf<String?>(null) }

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
            .background(TvPalette.Background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 980.dp)
                .padding(horizontal = 48.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Top bar: logo + 4-segment progress + Skip
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                KelpBrandLogo(height = 24.dp)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.width(200.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OnboardingStep.entries.forEach { step ->
                            val active = step.stepNumber <= currentStep.stepNumber
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(if (active) Color.White else Color.White.copy(alpha = 0.16f))
                            )
                        }
                    }
                    Text(
                        text = s.onboardingStepCounter(currentStep.stepNumber, OnboardingStep.TOTAL_STEPS),
                        color = TvPalette.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    DesktopOnboardingButton(
                        text = s.commonSkip,
                        icon = null,
                        emphasized = false,
                        compact = true,
                        onClick = {
                            controller.completeOnboarding()
                            onFinished()
                        }
                    )
                }
            }

            // Main scrollable body (zero dimming)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .desktopVerticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                when (currentStep) {
                    OnboardingStep.WELCOME -> {
                        Spacer(Modifier.height(14.dp))
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            KelpBrandLogo(height = 52.dp)
                            Text(
                                text = currentStep.localizedTitle(s),
                                color = Color.White,
                                fontSize = 32.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = currentStep.localizedSubtitle(s),
                                color = TvPalette.TextSecondary,
                                fontSize = 15.sp,
                                lineHeight = 22.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.widthIn(max = 620.dp)
                            )
                        }

                        Spacer(Modifier.height(6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            DesktopOnboardingFeatureCard(
                                icon = KelpIconType.EXTENSION_ADDON,
                                title = s.onboardingFeatSourcesTitleDesktop,
                                subtitle = s.onboardingFeatSourcesDescDesktop,
                                modifier = Modifier.weight(1f)
                            )
                            DesktopOnboardingFeatureCard(
                                icon = KelpIconType.SYNC,
                                title = s.onboardingFeatSyncTitleDesktop,
                                subtitle = s.onboardingFeatSyncDescDesktop,
                                modifier = Modifier.weight(1f)
                            )
                            DesktopOnboardingFeatureCard(
                                icon = KelpIconType.PLAY,
                                title = s.onboardingFeatPlayerTitleDesktop,
                                subtitle = s.onboardingFeatPlayerDescDesktop,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    OnboardingStep.PROFILE_LANGUAGE -> {
                        DesktopOnboardingHeader(currentStep)
                        val displayProfileName = if (profileName.isBlank() || KelpI18n.isDefaultMainProfileName(profileName)) {
                            s.profileMainDefault
                        } else {
                            profileName
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(28.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            // Left: Language + Profile inputs
                            Column(
                                modifier = Modifier.weight(1.3f),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(s.onboardingLanguageHeading, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OnboardingCatalogData.languageOptions.forEach { (code, label) ->
                                            DesktopOnboardingPill(
                                                text = label,
                                                selected = settings.language == code,
                                                onClick = { controller.updateSettings { it.copy(language = code) } }
                                            )
                                        }
                                    }
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(s.onboardingProfileNameHeading, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    DesktopOnboardingTextField(
                                        value = if (KelpI18n.isDefaultMainProfileName(profileName)) displayProfileName else profileName,
                                        onValueChange = { profileName = it },
                                        placeholder = s.onboardingProfileNamePlaceholderDesktop
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OnboardingCatalogData.localizedProfileNamePresets(s).forEach { preset ->
                                            DesktopOnboardingPill(
                                                text = preset,
                                                selected = displayProfileName.equals(preset, ignoreCase = true),
                                                onClick = {
                                                    profileName = preset
                                                    if (preset == s.onboardingProfilePresetKids) profileIsKids = true
                                                }
                                            )
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.White.copy(alpha = 0.05f))
                                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
                                        .pointerHoverIcon(PointerIcon.Hand)
                                        .clickable { profileIsKids = !profileIsKids }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(s.profileKidsProfile, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            s.onboardingKidsProfileDesc,
                                            color = TvPalette.TextSecondary,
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
                                            uncheckedTrackColor = Color(0xFF262626)
                                        )
                                    )
                                }
                            }

                            // Right: Live profile preview card
                            Column(
                                modifier = Modifier
                                    .weight(0.9f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF141414))
                                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                                    .padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(s.onboardingProfilePreviewUpper, color = TvPalette.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                Box(
                                    modifier = Modifier
                                        .size(60.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (profileIsKids) TvPalette.MatchGreen else TvPalette.Crimson),
                                    contentAlignment = Alignment.Center
                                ) {
                                    KelpIcon(icon = KelpIconType.USER_PROFILE, color = Color.White, size = 36.dp)
                                }
                                Text(
                                    text = displayProfileName,
                                    color = Color.White,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = (if (profileIsKids) s.profileKidsProfile else s.profileStandardProfile) +
                                        "  •  ${OnboardingCatalogData.languageDisplayName(settings.language)}",
                                    color = TvPalette.TextSecondary,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = s.onboardingDesktopShortcutsTip,
                                    color = TvPalette.TextMuted,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp
                                )
                            }
                        }
                    }

                    OnboardingStep.SOURCES -> {
                        DesktopOnboardingHeader(currentStep)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            // Addon URL card
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF141414))
                                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    KelpIcon(icon = KelpIconType.EXTENSION_ADDON, color = Color.White, size = 16.dp)
                                    Text(s.settingsInstallAddonUrl, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                }
                                Text(
                                    s.onboardingInstallAddonDescDesktop,
                                    color = TvPalette.TextSecondary,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp
                                )
                                DesktopOnboardingTextField(
                                    value = addonUrlInput,
                                    onValueChange = { addonUrlInput = it },
                                    placeholder = "https://…/manifest.json"
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    DesktopOnboardingButton(
                                        text = s.commonPasteCtrlV,
                                        icon = KelpIconType.PASTE,
                                        emphasized = false,
                                        compact = true,
                                        onClick = {
                                            val pasted = clipboardManager.getText()?.text.orEmpty().trim()
                                            if (pasted.isNotEmpty()) addonUrlInput = pasted
                                        }
                                    )
                                    DesktopOnboardingButton(
                                        text = if (isInstallingAddon) s.commonInstalling else s.commonInstall,
                                        icon = KelpIconType.PLUS,
                                        emphasized = true,
                                        compact = true,
                                        onClick = {
                                            val url = addonUrlInput.trim()
                                            if (url.isBlank() || isInstallingAddon) return@DesktopOnboardingButton
                                            isInstallingAddon = true
                                            sourceStatus = s.settingsAddonVerifyingAndInstalling
                                            controller.scope.launch {
                                                runCatching {
                                                    controller.addonRegistry.installAddonAutoDetectFromUrl(url)
                                                }.onSuccess { entry ->
                                                    addonUrlInput = ""
                                                    sourceStatus = s.settingsAddonInstalledToast(entry.manifest.name)
                                                }.onFailure { err ->
                                                    sourceStatus = s.settingsAddonInstallError(err.message ?: "")
                                                }
                                                isInstallingAddon = false
                                            }
                                        }
                                    )
                                }
                            }

                            // M3U Live TV card
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF141414))
                                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    KelpIcon(icon = KelpIconType.LIVE_TV, color = Color.White, size = 16.dp)
                                    Text(s.onboardingAddLiveTvM3uShort, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                }
                                Text(
                                    s.onboardingAddLiveTvM3uDescDesktop,
                                    color = TvPalette.TextSecondary,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp
                                )
                                DesktopOnboardingTextField(
                                    value = m3uUrlInput,
                                    onValueChange = { m3uUrlInput = it },
                                    placeholder = "https://…/playlist.m3u8"
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    DesktopOnboardingButton(
                                        text = s.commonPaste,
                                        icon = KelpIconType.PASTE,
                                        emphasized = false,
                                        compact = true,
                                        onClick = {
                                            val pasted = clipboardManager.getText()?.text.orEmpty().trim()
                                            if (pasted.isNotEmpty()) m3uUrlInput = pasted
                                        }
                                    )
                                    DesktopOnboardingButton(
                                        text = s.liveTvAddM3uShort,
                                        icon = KelpIconType.PLUS,
                                        emphasized = true,
                                        compact = true,
                                        onClick = {
                                            val url = m3uUrlInput.trim()
                                            if (url.isNotBlank()) {
                                                controller.addLiveTvM3uSource("M3U Playlist", url)
                                                m3uUrlInput = ""
                                                sourceStatus = s.onboardingLiveTvAddedToast
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        sourceStatus?.let { msg ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                Text(msg, color = Color.White, fontSize = 13.sp)
                            }
                        }

                        if (installedAddons.isNotEmpty() || liveTvState.sources.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = s.onboardingAddedSourcesHeading(OnboardingCatalogData.formatSourcesCount(installedAddons.size, liveTvState.sources.size, s)),
                                    color = TvPalette.TextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    installedAddons.forEach { entry ->
                                        DesktopOnboardingAddedChip("${entry.manifest.name}  •  v${entry.manifest.version}")
                                    }
                                    liveTvState.sources.forEach { src ->
                                        DesktopOnboardingAddedChip("${src.name}  •  ${s.navLiveTv}")
                                    }
                                }
                            }
                        }
                    }

                    OnboardingStep.SYNC_PAIR -> {
                        DesktopOnboardingHeader(currentStep)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            // Left: Connect to existing device
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF141414))
                                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    KelpIcon(icon = KelpIconType.LINK, color = Color.White, size = 16.dp)
                                    Text(s.onboardingPairExistingTitle, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                }
                                Text(
                                    s.onboardingPairExistingDescDesktop,
                                    color = TvPalette.TextSecondary,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp
                                )
                                DesktopOnboardingTextField(
                                    value = pairCodeInput,
                                    onValueChange = { pairCodeInput = it },
                                    placeholder = s.syncPairInputPlaceholder
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    DesktopOnboardingButton(
                                        text = s.commonPasteCtrlV,
                                        icon = KelpIconType.PASTE,
                                        emphasized = false,
                                        compact = true,
                                        onClick = {
                                            val pasted = clipboardManager.getText()?.text.orEmpty().trim()
                                            if (pasted.isNotEmpty()) pairCodeInput = pasted
                                        }
                                    )
                                    DesktopOnboardingButton(
                                        text = s.syncPairActionBtn,
                                        icon = KelpIconType.CHECK,
                                        emphasized = true,
                                        compact = true,
                                        onClick = {
                                            val raw = pairCodeInput.trim()
                                            if (raw.isNotBlank()) {
                                                controller.syncCoordinator.pairFromQrOrCode(raw) { ok, msg ->
                                                    syncStatusMsg = msg
                                                    if (ok) pairCodeInput = ""
                                                }
                                            }
                                        }
                                    )
                                }
                                if (syncPeers.isNotEmpty()) {
                                    Text(
                                        text = s.syncPairedDevicesInline(syncPeers.joinToString(", ") { it.name }),
                                        color = TvPalette.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            }

                            // Right: Host / show QR code & short pair code
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF141414))
                                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                                    .padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    KelpIcon(icon = KelpIconType.QR_CODE, color = Color.White, size = 16.dp)
                                    Text(
                                        text = if (syncConfig.isConfigured) s.syncActive else s.onboardingPairFromThisPc,
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                if (!syncConfig.isConfigured) {
                                    Text(
                                        text = s.onboardingPairFromThisPcDesc,
                                        color = TvPalette.TextSecondary,
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    DesktopOnboardingButton(
                                        text = s.onboardingEnableAndShowQr,
                                        icon = KelpIconType.SYNC,
                                        emphasized = true,
                                        compact = true,
                                        onClick = {
                                            controller.syncCoordinator.enableNewSyncGroup()
                                            syncStatusMsg = s.syncStatusEnabledDesktopOnboarding
                                        }
                                    )
                                } else {
                                    val qrUri = remember(syncConfig.syncKeyBase64Url, syncStatus.lanPort, syncStatus.lanIps) {
                                        controller.syncCoordinator.buildCurrentPairingQrUri()
                                    }
                                    if (qrUri != null) {
                                        KelpQrCodeCanvas(
                                            content = qrUri,
                                            size = 152.dp,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(Color.White)
                                                .padding(8.dp)
                                        )
                                    }
                                    syncStatus.activeShortPairCode?.let { code ->
                                        androidx.compose.material3.Text(
                                            text = code,
                                            color = Color.White,
                                            fontSize = 22.sp,
                                            fontWeight = FontWeight.Black,
                                            fontFamily = FontFamily.Monospace,
                                            letterSpacing = 4.sp
                                        )
                                    }
                                    Text(
                                        text = syncStatus.statusText,
                                        color = TvPalette.TextSecondary,
                                        fontSize = 12.sp,
                                        textAlign = TextAlign.Center
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        DesktopOnboardingButton(
                                            text = s.syncGenerateCodeShort,
                                            icon = KelpIconType.KEY,
                                            emphasized = false,
                                            compact = true,
                                            onClick = {
                                                controller.syncCoordinator.generateShortPairCode { _, msg ->
                                                    syncStatusMsg = msg
                                                }
                                            }
                                        )
                                        DesktopOnboardingButton(
                                            text = s.syncCopySyncKeyBtn,
                                            icon = KelpIconType.COPY,
                                            emphasized = false,
                                            compact = true,
                                            onClick = {
                                                clipboardManager.setText(AnnotatedString(syncConfig.syncKeyBase64Url))
                                                syncStatusMsg = s.syncKeyCopiedToast
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        syncStatusMsg?.let { msg ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                Text(msg, color = Color.White, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }

            // Bottom action bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.10f))
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val syncLabel = when {
                    syncStatus.runState == SyncRunState.SYNCING -> s.syncSyncing
                    syncConfig.isConfigured -> s.syncActive
                    else -> s.syncWithoutSync
                }
                val footerProfileName = profileName.ifBlank { activeProfile.name }.let {
                    if (KelpI18n.isDefaultMainProfileName(it)) s.profileMainDefault else it
                }
                Text(
                    text = "$footerProfileName  •  ${OnboardingCatalogData.languageDisplayName(settings.language)}  •  ${OnboardingCatalogData.formatSourcesCount(installedAddons.size, liveTvState.sources.size, s)}  •  $syncLabel",
                    color = TvPalette.TextMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 16.dp)
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (currentStep) {
                        OnboardingStep.WELCOME -> {
                            DesktopOnboardingButton(
                                text = s.onboardingAlreadyHaveKelp,
                                icon = KelpIconType.SYNC,
                                emphasized = false,
                                onClick = {
                                    enteredSyncDirectly = true
                                    currentStep = OnboardingStep.SYNC_PAIR
                                }
                            )
                            DesktopOnboardingButton(
                                text = s.onboardingStartNewSetup,
                                icon = KelpIconType.ARROW_RIGHT,
                                emphasized = true,
                                onClick = {
                                    enteredSyncDirectly = false
                                    currentStep = OnboardingStep.PROFILE_LANGUAGE
                                }
                            )
                        }

                        OnboardingStep.PROFILE_LANGUAGE -> {
                            DesktopOnboardingButton(
                                text = s.commonBack,
                                icon = KelpIconType.ARROW_LEFT,
                                emphasized = false,
                                onClick = navigateBack
                            )
                            DesktopOnboardingButton(
                                text = s.commonContinue,
                                icon = KelpIconType.ARROW_RIGHT,
                                emphasized = true,
                                onClick = {
                                    val savedName = if (profileName.isBlank() || KelpI18n.isDefaultMainProfileName(profileName)) {
                                        s.profileMainDefault
                                    } else {
                                        profileName
                                    }
                                    controller.updateActiveProfile(savedName, profileIsKids)
                                    currentStep = OnboardingStep.SOURCES
                                }
                            )
                        }

                        OnboardingStep.SOURCES -> {
                            val hasAnySource = installedAddons.isNotEmpty() || liveTvState.sources.isNotEmpty()
                            DesktopOnboardingButton(
                                text = s.commonBack,
                                icon = KelpIconType.ARROW_LEFT,
                                emphasized = false,
                                onClick = navigateBack
                            )
                            DesktopOnboardingButton(
                                text = if (hasAnySource) s.commonContinue else s.onboardingContinueWithoutAddons,
                                icon = KelpIconType.ARROW_RIGHT,
                                emphasized = true,
                                onClick = { currentStep = OnboardingStep.SYNC_PAIR }
                            )
                        }

                        OnboardingStep.SYNC_PAIR -> {
                            DesktopOnboardingButton(
                                text = s.commonBack,
                                icon = KelpIconType.ARROW_LEFT,
                                emphasized = false,
                                onClick = navigateBack
                            )
                            DesktopOnboardingButton(
                                text = s.onboardingLaunchKelp,
                                icon = KelpIconType.CHECK,
                                emphasized = true,
                                onClick = {
                                    controller.completeOnboarding()
                                    onFinished()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopOnboardingHeader(step: OnboardingStep) {
    val s = kelpStrings()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = s.onboardingStepCounterUpper(step.stepNumber, OnboardingStep.TOTAL_STEPS),
            color = TvPalette.TextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp
        )
        Text(
            text = step.localizedTitle(s),
            color = Color.White,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = step.localizedSubtitle(s),
            color = TvPalette.TextSecondary,
            fontSize = 13.sp,
            lineHeight = 19.sp
        )
    }
}

@Composable
private fun DesktopOnboardingFeatureCard(
    icon: KelpIconType,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF141414))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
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
        Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = TvPalette.TextSecondary, fontSize = 12.sp, lineHeight = 18.sp)
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DesktopOnboardingButton(
    text: String,
    icon: KelpIconType?,
    emphasized: Boolean,
    onClick: () -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    var isActive by remember { mutableStateOf(false) }
    val idleContainer = if (emphasized) Color.White else Color.White.copy(alpha = 0.10f)
    val idleContent = if (emphasized) Color.Black else Color.White
    val activeContainer = if (emphasized) Color(0xFFE6E6E6) else Color.White
    val activeContent = Color.Black

    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = idleContainer,
            contentColor = idleContent,
            focusedContainerColor = activeContainer,
            focusedContentColor = activeContent
        ),
        border = ClickableSurfaceDefaults.border(
            border = if (emphasized) Border.None else Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.20f)), shape = RoundedCornerShape(8.dp)),
            focusedBorder = Border.None
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        modifier = modifier
            .height(if (compact) 36.dp else 42.dp)
            .pointerHoverIcon(PointerIcon.Hand)
            .tvActiveState { isActive = it }
    ) {
        val fg = if (isActive) activeContent else idleContent
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .align(Alignment.Center)
                .padding(horizontal = if (compact) 14.dp else 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (icon != null) {
                KelpIcon(icon = icon, color = fg, size = if (compact) 14.dp else 15.dp)
            }
            Text(
                text = text,
                color = fg,
                fontSize = if (compact) 13.sp else 14.sp,
                fontWeight = if (emphasized || isActive) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DesktopOnboardingPill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    var isActive by remember { mutableStateOf(false) }
    val bg = when {
        selected -> Color.White
        isActive -> Color.White
        else -> Color.White.copy(alpha = 0.08f)
    }
    val fg = if (selected || isActive) Color.Black else Color.White

    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = bg,
            contentColor = fg,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black
        ),
        border = ClickableSurfaceDefaults.border(
            border = if (selected) Border.None else Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)), shape = RoundedCornerShape(50)),
            focusedBorder = Border.None
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        modifier = Modifier
            .pointerHoverIcon(PointerIcon.Hand)
            .tvActiveState { isActive = it }
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 13.sp,
            fontWeight = if (selected || isActive) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun DesktopOnboardingTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF0A0A0A))
            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                color = TvPalette.TextMuted,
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
private fun DesktopOnboardingAddedChip(text: String) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        KelpIcon(icon = KelpIconType.CHECK, color = Color.White, size = 13.dp)
        Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}
