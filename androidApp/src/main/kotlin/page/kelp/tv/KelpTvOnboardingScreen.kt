package page.kelp.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Switch
import androidx.tv.material3.SwitchDefaults
import androidx.tv.material3.Text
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

private data class TvOnboardingInputPrompt(
    val title: String,
    val subtitle: String,
    val initialValue: String = "",
    val onConfirm: (String) -> Unit
)

/**
 * Dedicated 10-foot Android TV first-run onboarding wizard (`androidx.tv.material3`).
 * - Pure `#000000` OLED canvas, crisp monochrome focus inversion (`#FFFFFF` / `#000000`).
 * - Strictly trapped deterministic D-pad navigation on every step + OS `Dialog` 6x8 keyboard.
 * - Emphasizes effortless QR / 6-char pairing from the mobile app so users don't have to type URLs on TV.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun KelpTvOnboardingScreen(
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

    var currentStep by rememberSaveable { mutableStateOf(OnboardingStep.WELCOME) }
    var enteredSyncDirectly by rememberSaveable { mutableStateOf(false) }

    var profileName by rememberSaveable(activeProfile.id) { mutableStateOf(activeProfile.name) }
    var profileIsKids by rememberSaveable(activeProfile.id) { mutableStateOf(activeProfile.isKids) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var activeInputPrompt by remember { mutableStateOf<TvOnboardingInputPrompt?>(null) }

    val navigateBack: () -> Unit = {
        statusBanner = null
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

    BackHandler(enabled = activeInputPrompt != null || currentStep != OnboardingStep.WELCOME) {
        if (activeInputPrompt != null) {
            activeInputPrompt = null
        } else {
            navigateBack()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvPalette.Background)
            .padding(horizontal = 56.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Top header bar: brand + 4-segment progress bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            KelpBrandLogo(height = 24.dp)

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.width(180.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OnboardingStep.entries.forEach { step ->
                        val active = step.stepNumber <= currentStep.stepNumber
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (active) Color.White else Color.White.copy(alpha = 0.18f))
                        )
                    }
                }
                Text(
                    text = s.onboardingStepCounter(currentStep.stepNumber, OnboardingStep.TOTAL_STEPS),
                    color = TvPalette.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Main step body
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when (currentStep) {
                OnboardingStep.WELCOME -> {
                    val btnRequesters = remember { List(3) { FocusRequester() } }
                    LaunchedEffect(currentStep) {
                        withFrameNanos { }
                        runCatching { btnRequesters[0].requestFocus() }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.widthIn(max = 680.dp)
                        ) {
                            Spacer(Modifier.height(4.dp))
                            KelpBrandLogo(height = 50.dp)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = currentStep.localizedTitle(s),
                                color = Color.White,
                                fontSize = 30.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = currentStep.localizedSubtitle(s),
                                color = TvPalette.TextSecondary,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                textAlign = TextAlign.Center
                            )
                        }

                        // 3 monochrome capability cards
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            TvOnboardingFeatureCard(
                                icon = KelpIconType.EXTENSION_ADDON,
                                title = s.onboardingFeatSourcesTitle,
                                subtitle = s.onboardingFeatSourcesDescTv,
                                modifier = Modifier.weight(1f)
                            )
                            TvOnboardingFeatureCard(
                                icon = KelpIconType.SYNC,
                                title = s.onboardingFeatSyncTitle,
                                subtitle = s.onboardingFeatSyncDescTv,
                                modifier = Modifier.weight(1f)
                            )
                            TvOnboardingFeatureCard(
                                icon = KelpIconType.PLAY,
                                title = s.onboardingFeatPlayerTitleTv,
                                subtitle = s.onboardingFeatPlayerDescTv,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Trapped horizontal action row
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TvOnboardingButton(
                                text = s.onboardingStartNewSetup,
                                icon = KelpIconType.ARROW_RIGHT,
                                emphasized = true,
                                onClick = {
                                    enteredSyncDirectly = false
                                    currentStep = OnboardingStep.PROFILE_LANGUAGE
                                },
                                modifier = Modifier
                                    .focusRequester(btnRequesters[0])
                                    .tvOnboardingHorizontalNav(0, btnRequesters)
                            )
                            TvOnboardingButton(
                                text = s.onboardingAlreadyHaveKelpTv,
                                icon = KelpIconType.SYNC,
                                emphasized = false,
                                onClick = {
                                    enteredSyncDirectly = true
                                    currentStep = OnboardingStep.SYNC_PAIR
                                },
                                modifier = Modifier
                                    .focusRequester(btnRequesters[1])
                                    .tvOnboardingHorizontalNav(1, btnRequesters)
                            )
                            TvOnboardingButton(
                                text = s.commonSkip,
                                icon = null,
                                emphasized = false,
                                onClick = {
                                    controller.completeOnboarding()
                                    onFinished()
                                },
                                modifier = Modifier
                                    .focusRequester(btnRequesters[2])
                                    .tvOnboardingHorizontalNav(2, btnRequesters)
                            )
                        }
                    }
                }

                OnboardingStep.PROFILE_LANGUAGE -> {
                    val itemRequesters = remember { List(4) { FocusRequester() } }
                    val navRequesters = remember { List(2) { FocusRequester() } }
                    LaunchedEffect(currentStep) {
                        withFrameNanos { }
                        runCatching { itemRequesters[0].requestFocus() }
                    }

                    val langOptions = OnboardingCatalogData.languageOptions
                    val presets = OnboardingCatalogData.localizedProfileNamePresets(s)
                    val displayProfileName = if (profileName.isBlank() || KelpI18n.isDefaultMainProfileName(profileName)) {
                        s.profileMainDefault
                    } else {
                        profileName
                    }
                    val cycleLanguage = {
                        val idx = langOptions.indexOfFirst { it.first == settings.language }.coerceAtLeast(0)
                        val next = langOptions[(idx + 1) % langOptions.size]
                        controller.updateSettings { it.copy(language = next.first) }
                    }
                    val cyclePreset = {
                        val idx = presets.indexOfFirst { it.equals(displayProfileName, ignoreCase = true) }
                        val nextName = presets[(idx + 1) % presets.size]
                        profileName = nextName
                        if (nextName == s.onboardingProfilePresetKids) profileIsKids = true
                    }

                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(48.dp)
                    ) {
                        // Left preview column
                        Column(
                            modifier = Modifier.width(300.dp).fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(currentStep.localizedTitle(s), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                            Text(currentStep.localizedSubtitle(s), color = TvPalette.TextSecondary, fontSize = 13.sp, lineHeight = 19.sp)

                            Spacer(Modifier.height(8.dp))

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF141414))
                                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (profileIsKids) TvPalette.MatchGreen else TvPalette.Crimson),
                                    contentAlignment = Alignment.Center
                                ) {
                                    KelpIcon(icon = KelpIconType.USER_PROFILE, color = Color.White, size = 34.dp)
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
                            }
                        }

                        // Right interactive D-pad column
                        Column(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                TvOnboardingListItem(
                                    title = s.onboardingLanguageHeading,
                                    subtitle = s.onboardingLanguageTvHint,
                                    trailingText = OnboardingCatalogData.languageDisplayName(settings.language),
                                    icon = KelpIconType.PALETTE,
                                    onClick = cycleLanguage,
                                    modifier = Modifier
                                        .focusRequester(itemRequesters[0])
                                        .tvOnboardingListNav(0, itemRequesters, navRequesters[1], onRight = cycleLanguage)
                                )
                                TvOnboardingListItem(
                                    title = s.onboardingProfileQuickPick,
                                    subtitle = presets.joinToString("  •  "),
                                    trailingText = displayProfileName,
                                    icon = KelpIconType.USER_PROFILE,
                                    onClick = cyclePreset,
                                    modifier = Modifier
                                        .focusRequester(itemRequesters[1])
                                        .tvOnboardingListNav(1, itemRequesters, navRequesters[1], onRight = cyclePreset)
                                )
                                TvOnboardingListItem(
                                    title = s.onboardingProfileCustomName,
                                    subtitle = s.onboardingProfileCustomNameHint,
                                    trailingText = s.commonEdit,
                                    icon = KelpIconType.SLIDERS,
                                    onClick = {
                                        activeInputPrompt = TvOnboardingInputPrompt(
                                            title = s.onboardingProfileNameHeading,
                                            subtitle = s.onboardingProfileNamePrompt,
                                            initialValue = displayProfileName,
                                            onConfirm = { v ->
                                                val trimmed = v.trim()
                                                if (trimmed.isNotEmpty()) profileName = trimmed
                                            }
                                        )
                                    },
                                    modifier = Modifier
                                        .focusRequester(itemRequesters[2])
                                        .tvOnboardingListNav(2, itemRequesters, navRequesters[1])
                                )
                                TvOnboardingSwitchItem(
                                    title = s.profileKidsProfile,
                                    subtitle = s.onboardingKidsProfileDescTv,
                                    checked = profileIsKids,
                                    onToggle = { profileIsKids = !profileIsKids },
                                    modifier = Modifier
                                        .focusRequester(itemRequesters[3])
                                        .tvOnboardingListNav(3, itemRequesters, navRequesters[1])
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                            ) {
                                TvOnboardingButton(
                                    text = s.commonBack,
                                    icon = KelpIconType.ARROW_LEFT,
                                    emphasized = false,
                                    onClick = navigateBack,
                                    modifier = Modifier
                                        .focusRequester(navRequesters[0])
                                        .tvOnboardingBottomNav(0, navRequesters, upTarget = itemRequesters.last())
                                )
                                TvOnboardingButton(
                                    text = s.commonContinue,
                                    icon = KelpIconType.ARROW_RIGHT,
                                    emphasized = true,
                                    onClick = {
                                        controller.updateActiveProfile(displayProfileName, profileIsKids)
                                        currentStep = OnboardingStep.SOURCES
                                    },
                                    modifier = Modifier
                                        .focusRequester(navRequesters[1])
                                        .tvOnboardingBottomNav(1, navRequesters, upTarget = itemRequesters.last())
                                )
                            }
                        }
                    }
                }

                OnboardingStep.SOURCES -> {
                    val itemRequesters = remember { List(2) { FocusRequester() } }
                    val navRequesters = remember { List(2) { FocusRequester() } }
                    LaunchedEffect(currentStep) {
                        withFrameNanos { }
                        runCatching { navRequesters[1].requestFocus() }
                    }

                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(48.dp)
                    ) {
                        // Left summary & TV tip
                        Column(
                            modifier = Modifier.width(320.dp).fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(currentStep.localizedTitle(s), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                            Text(currentStep.localizedSubtitle(s), color = TvPalette.TextSecondary, fontSize = 13.sp, lineHeight = 19.sp)

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF141414))
                                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                                    .padding(14.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        KelpIcon(icon = KelpIconType.PHONE, color = Color.White, size = 15.dp)
                                        Text(
                                            s.onboardingTvTipTitle,
                                            color = Color.White,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        s.onboardingTvTipBody,
                                        color = TvPalette.TextSecondary,
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp
                                    )
                                }
                            }

                            if (installedAddons.isNotEmpty() || liveTvState.sources.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = s.onboardingAddedSourcesTv(OnboardingCatalogData.formatSourcesCount(installedAddons.size, liveTvState.sources.size, s)),
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    installedAddons.take(4).forEach { entry ->
                                        Text(
                                            text = "• ${entry.manifest.name} (v${entry.manifest.version})",
                                            color = TvPalette.TextSecondary,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    liveTvState.sources.take(2).forEach { src ->
                                        Text(
                                            text = "• ${src.name} (${s.navLiveTv})",
                                            color = TvPalette.TextSecondary,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        // Right D-pad actions
                        Column(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                TvOnboardingListItem(
                                    title = s.settingsInstallAddonUrlLong,
                                    subtitle = s.onboardingInstallAddonDescTv,
                                    trailingText = s.settingsEnterUrlShort,
                                    icon = KelpIconType.PLUS,
                                    onClick = {
                                        activeInputPrompt = TvOnboardingInputPrompt(
                                            title = s.settingsInstallAddonUrl,
                                            subtitle = s.onboardingInstallAddonPromptTv,
                                            initialValue = "https://",
                                            onConfirm = { raw ->
                                                val targetUrl = raw.trim()
                                                if (targetUrl.isNotBlank() && targetUrl != "https://") {
                                                    statusBanner = s.commonInstalling
                                                    controller.scope.launch {
                                                        runCatching {
                                                            controller.addonRegistry.installAddonAutoDetectFromUrl(targetUrl)
                                                        }.onSuccess { entry ->
                                                            statusBanner = s.settingsAddonInstalledToast(entry.manifest.name)
                                                        }.onFailure { err ->
                                                            statusBanner = s.settingsAddonInstallError(err.message ?: "")
                                                        }
                                                    }
                                                }
                                            }
                                        )
                                    },
                                    modifier = Modifier
                                        .focusRequester(itemRequesters[0])
                                        .tvOnboardingListNav(0, itemRequesters, navRequesters[1])
                                )

                                TvOnboardingListItem(
                                    title = s.onboardingAddLiveTvM3u,
                                    subtitle = s.onboardingAddLiveTvM3uDescTv,
                                    trailingText = s.settingsEnterUrlShort,
                                    icon = KelpIconType.LIVE_TV,
                                    onClick = {
                                        activeInputPrompt = TvOnboardingInputPrompt(
                                            title = s.liveTvAddM3uBtn,
                                            subtitle = s.onboardingAddLiveTvM3uPrompt,
                                            initialValue = "https://",
                                            onConfirm = { raw ->
                                                val url = raw.trim()
                                                if (url.isNotBlank() && url != "https://") {
                                                    controller.addLiveTvM3uSource("M3U Playlist", url)
                                                    statusBanner = s.onboardingLiveTvAddedToast
                                                }
                                            }
                                        )
                                    },
                                    modifier = Modifier
                                        .focusRequester(itemRequesters[1])
                                        .tvOnboardingListNav(1, itemRequesters, navRequesters[1])
                                )

                                statusBanner?.let { msg ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 8.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color.White.copy(alpha = 0.08f))
                                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                                            .padding(horizontal = 14.dp, vertical = 10.dp)
                                    ) {
                                        Text(msg, color = Color.White, fontSize = 13.sp)
                                    }
                                }
                            }

                            val hasAnySource = installedAddons.isNotEmpty() || liveTvState.sources.isNotEmpty()
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                            ) {
                                TvOnboardingButton(
                                    text = s.commonBack,
                                    icon = KelpIconType.ARROW_LEFT,
                                    emphasized = false,
                                    onClick = navigateBack,
                                    modifier = Modifier
                                        .focusRequester(navRequesters[0])
                                        .tvOnboardingBottomNav(0, navRequesters, upTarget = itemRequesters.last())
                                )
                                TvOnboardingButton(
                                    text = if (hasAnySource) s.commonContinue else s.onboardingContinueWithoutAddons,
                                    icon = KelpIconType.ARROW_RIGHT,
                                    emphasized = true,
                                    onClick = {
                                        statusBanner = null
                                        currentStep = OnboardingStep.SYNC_PAIR
                                    },
                                    modifier = Modifier
                                        .focusRequester(navRequesters[1])
                                        .tvOnboardingBottomNav(1, navRequesters, upTarget = itemRequesters.last())
                                )
                            }
                        }
                    }
                }

                OnboardingStep.SYNC_PAIR -> {
                    val itemRequesters = remember { List(3) { FocusRequester() } }
                    val navRequesters = remember { List(2) { FocusRequester() } }
                    LaunchedEffect(currentStep) {
                        withFrameNanos { }
                        runCatching { itemRequesters[0].requestFocus() }
                    }

                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(48.dp)
                    ) {
                        // Left visual QR / status card
                        Column(
                            modifier = Modifier.width(310.dp).fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(currentStep.localizedTitle(s), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)

                            val qrUri = remember(syncConfig.syncKeyBase64Url, syncStatus.lanPort, syncStatus.lanIps) {
                                if (syncConfig.isConfigured) controller.syncCoordinator.buildCurrentPairingQrUri() else null
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF141414))
                                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                                    .padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (qrUri != null) {
                                    KelpQrCodeCanvas(
                                        content = qrUri,
                                        size = 156.dp,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color.White)
                                            .padding(8.dp)
                                    )
                                    syncStatus.activeShortPairCode?.let { code ->
                                        Text(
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
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                } else {
                                    KelpIcon(icon = KelpIconType.QR_CODE, color = Color.White, size = 38.dp)
                                    Text(
                                        text = s.onboardingInstantPairingTvTitle,
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = s.onboardingInstantPairingTvBody,
                                        color = TvPalette.TextSecondary,
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }

                            val syncLabel = when {
                                syncStatus.runState == SyncRunState.SYNCING -> s.syncSyncing
                                syncConfig.isConfigured -> s.syncActivePeersBadge(syncPeers.size)
                                else -> s.commonOff
                            }
                            val activeDisplayName = if (KelpI18n.isDefaultMainProfileName(activeProfile.name)) {
                                s.profileMainDefault
                            } else {
                                activeProfile.name
                            }
                            Text(
                                text = "$activeDisplayName  •  ${OnboardingCatalogData.formatSourcesCount(installedAddons.size, liveTvState.sources.size, s)}  •  ${s.settingsCatSync}: $syncLabel",
                                color = TvPalette.TextMuted,
                                fontSize = 11.sp,
                                maxLines = 2
                            )
                        }

                        // Right D-pad actions
                        Column(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                TvOnboardingListItem(
                                    title = if (syncConfig.isConfigured) s.syncNow else s.onboardingEnableAndShowQrTv,
                                    subtitle = if (syncConfig.isConfigured) {
                                        s.onboardingSyncNowDesc
                                    } else {
                                        s.onboardingEnableAndShowQrTvDesc
                                    },
                                    trailingText = if (syncConfig.isConfigured) s.commonStart else s.onboardingShowQrBtn,
                                    icon = if (syncConfig.isConfigured) KelpIconType.REFRESH else KelpIconType.QR_CODE,
                                    onClick = {
                                        if (syncConfig.isConfigured) {
                                            controller.syncCoordinator.syncNow()
                                            statusBanner = s.syncStarting
                                        } else {
                                            controller.syncCoordinator.enableNewSyncGroup()
                                            statusBanner = s.syncStatusQrReady
                                        }
                                    },
                                    modifier = Modifier
                                        .focusRequester(itemRequesters[0])
                                        .tvOnboardingListNav(0, itemRequesters, navRequesters[1])
                                )

                                TvOnboardingListItem(
                                    title = s.onboardingEnterCodeTvTitle,
                                    subtitle = s.onboardingEnterCodeTvDesc,
                                    trailingText = s.syncPairByCodeBtn,
                                    icon = KelpIconType.KEY,
                                    onClick = {
                                        activeInputPrompt = TvOnboardingInputPrompt(
                                            title = s.syncPairTitleFromPhonePc,
                                            subtitle = s.onboardingEnterCodeTvPrompt,
                                            initialValue = "",
                                            onConfirm = { raw ->
                                                val code = raw.trim()
                                                if (code.isNotBlank()) {
                                                    statusBanner = s.syncVerifyingCode
                                                    controller.syncCoordinator.pairFromQrOrCode(code) { _, msg ->
                                                        statusBanner = msg
                                                    }
                                                }
                                            }
                                        )
                                    },
                                    modifier = Modifier
                                        .focusRequester(itemRequesters[1])
                                        .tvOnboardingListNav(1, itemRequesters, navRequesters[1])
                                )

                                TvOnboardingListItem(
                                    title = s.onboardingGenerateCodeTvTitle,
                                    subtitle = s.syncCodeValid5MinHint,
                                    trailingText = syncStatus.activeShortPairCode ?: s.syncGenerateAction,
                                    icon = KelpIconType.SYNC,
                                    onClick = {
                                        statusBanner = s.syncGeneratingCode
                                        controller.syncCoordinator.generateShortPairCode { _, msg ->
                                            statusBanner = msg
                                        }
                                    },
                                    modifier = Modifier
                                        .focusRequester(itemRequesters[2])
                                        .tvOnboardingListNav(2, itemRequesters, navRequesters[1])
                                )

                                statusBanner?.let { msg ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 6.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color.White.copy(alpha = 0.08f))
                                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                                            .padding(horizontal = 14.dp, vertical = 10.dp)
                                    ) {
                                        Text(msg, color = Color.White, fontSize = 13.sp)
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                            ) {
                                TvOnboardingButton(
                                    text = s.commonBack,
                                    icon = KelpIconType.ARROW_LEFT,
                                    emphasized = false,
                                    onClick = navigateBack,
                                    modifier = Modifier
                                        .focusRequester(navRequesters[0])
                                        .tvOnboardingBottomNav(0, navRequesters, upTarget = itemRequesters.last())
                                )
                                TvOnboardingButton(
                                    text = s.onboardingLaunchKelp,
                                    icon = KelpIconType.CHECK,
                                    emphasized = true,
                                    onClick = {
                                        controller.completeOnboarding()
                                        onFinished()
                                    },
                                    modifier = Modifier
                                        .focusRequester(navRequesters[1])
                                        .tvOnboardingBottomNav(1, navRequesters, upTarget = itemRequesters.last())
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Isolated OS Dialog 6x8 D-pad keyboard so focus can NEVER leak
    activeInputPrompt?.let { prompt ->
        TvOnboardingKeyboardDialog(
            prompt = prompt,
            onDismiss = { activeInputPrompt = null },
            onConfirm = { text ->
                activeInputPrompt = null
                prompt.onConfirm(text)
            }
        )
    }
}

@Composable
private fun TvOnboardingFeatureCard(
    icon: KelpIconType,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF121212))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            KelpIcon(icon = icon, color = Color.White, size = 18.dp)
        }
        Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = TvPalette.TextSecondary, fontSize = 12.sp, lineHeight = 17.sp)
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvOnboardingButton(
    text: String,
    icon: KelpIconType?,
    emphasized: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val idleBg = if (emphasized) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.08f)
    val idleBorder = if (emphasized) Color.White.copy(alpha = 0.36f) else Color.White.copy(alpha = 0.16f)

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
            border = Border(androidx.compose.foundation.BorderStroke(1.dp, idleBorder), shape = RoundedCornerShape(8.dp)),
            focusedBorder = Border.None
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        modifier = modifier
            .height(42.dp)
            .onFocusChanged { isFocused = it.isFocused }
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .align(Alignment.Center)
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (icon != null) {
                KelpIcon(
                    icon = icon,
                    color = if (isFocused) Color.Black else Color.White,
                    size = 15.dp
                )
            }
            Text(
                text = text,
                color = if (isFocused) Color.Black else Color.White,
                fontSize = 14.sp,
                fontWeight = if (isFocused || emphasized) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvOnboardingListItem(
    title: String,
    subtitle: String,
    trailingText: String,
    icon: KelpIconType,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    ListItem(
        selected = false,
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused },
        colors = ListItemDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.05f),
            focusedContainerColor = Color.White,
            contentColor = Color.White,
            focusedContentColor = Color.Black
        ),
        leadingContent = {
            KelpIcon(
                icon = icon,
                color = if (isFocused) Color.Black else Color(0xFFB3B3B3),
                size = 18.dp
            )
        },
        headlineContent = {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = if (isFocused) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        supportingContent = {
            Text(
                text = subtitle,
                color = if (isFocused) Color(0xFF333333) else Color(0xFF8E8E8E),
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingContent = {
            Text(
                text = trailingText,
                color = if (isFocused) Color.Black else Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvOnboardingSwitchItem(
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
            .onFocusChanged { isFocused = it.isFocused },
        colors = ListItemDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.05f),
            focusedContainerColor = Color.White,
            contentColor = Color.White,
            focusedContentColor = Color.Black
        ),
        headlineContent = {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = if (isFocused) FontWeight.Bold else FontWeight.SemiBold
            )
        },
        supportingContent = {
            Text(
                text = subtitle,
                color = if (isFocused) Color(0xFF333333) else Color(0xFF8E8E8E),
                fontSize = 12.sp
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

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvOnboardingKeyboardDialog(
    prompt: TvOnboardingInputPrompt,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val s = kelpStrings()
    var textValue by remember(prompt) { mutableStateOf(prompt.initialValue) }
    var isUpperCase by remember { mutableStateOf(false) }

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

    val gridRequesters = remember { List(6) { List(8) { FocusRequester() } } }
    val actionRequesters = remember { List(2) { List(3) { FocusRequester() } } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LaunchedEffect(prompt) {
            withFrameNanos { }
            runCatching { gridRequesters[0][0].requestFocus() }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.88f))
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown) {
                        val cp = event.utf16CodePoint
                        when {
                            event.key == Key.Backspace -> {
                                if (textValue.isNotEmpty()) textValue = textValue.dropLast(1)
                                true
                            }
                            cp in 32..126 -> {
                                textValue += cp.toChar()
                                true
                            }
                            else -> false
                        }
                    } else {
                        false
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth(0.86f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF101010))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(prompt.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(prompt.subtitle, color = Color(0xFF8E8E8E), fontSize = 12.sp)
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = textValue.ifEmpty { s.keyboardHintTv },
                        color = if (textValue.isEmpty()) Color(0xFF6E6E6E) else Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White))
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    charRows.forEachIndexed { rIdx, rowTokens ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            rowTokens.forEachIndexed { cIdx, token ->
                                var focused by remember { mutableStateOf(false) }
                                Surface(
                                    onClick = { textValue += token },
                                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
                                    colors = ClickableSurfaceDefaults.colors(
                                        containerColor = Color.White.copy(alpha = 0.06f),
                                        focusedContainerColor = Color.White
                                    ),
                                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(34.dp)
                                        .focusRequester(gridRequesters[rIdx][cIdx])
                                        .onFocusChanged { focused = it.isFocused }
                                        .onPreviewKeyEvent { ev ->
                                            if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                                when (ev.nativeKeyEvent.keyCode) {
                                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                                        if (rIdx > 0) runCatching { gridRequesters[rIdx - 1][cIdx].requestFocus() }
                                                        true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                        if (rIdx < charRows.lastIndex) {
                                                            runCatching { gridRequesters[rIdx + 1][cIdx].requestFocus() }
                                                        } else {
                                                            runCatching { actionRequesters[0][(cIdx * 3 / 8).coerceIn(0, 2)].requestFocus() }
                                                        }
                                                        true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                        if (cIdx > 0) runCatching { gridRequesters[rIdx][cIdx - 1].requestFocus() }
                                                        true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                        if (cIdx < rowTokens.lastIndex) runCatching { gridRequesters[rIdx][cIdx + 1].requestFocus() }
                                                        true
                                                    }
                                                    else -> false
                                                }
                                            } else false
                                        }
                                ) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = token,
                                            color = if (focused) Color.Black else Color.White,
                                            fontSize = if (token.length > 1) 11.sp else 14.sp,
                                            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                val actionRows = listOf(
                    listOf(
                        (if (isUpperCase) s.keyboardLowercase else s.keyboardUppercase) to { isUpperCase = !isUpperCase },
                        s.keyboardSpace to { textValue += " " },
                        s.keyboardDeleteChar to { if (textValue.isNotEmpty()) textValue = textValue.dropLast(1) }
                    ),
                    listOf(
                        s.commonClearAll to { textValue = "" },
                        s.commonConfirm to { onConfirm(textValue) },
                        s.commonCancel to onDismiss
                    )
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    actionRows.forEachIndexed { arIdx, items ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items.forEachIndexed { acIdx, (lbl, act) ->
                                var focused by remember { mutableStateOf(false) }
                                Surface(
                                    onClick = act,
                                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
                                    colors = ClickableSurfaceDefaults.colors(
                                        containerColor = Color(0xFF1F1F1F),
                                        focusedContainerColor = Color.White
                                    ),
                                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(36.dp)
                                        .focusRequester(actionRequesters[arIdx][acIdx])
                                        .onFocusChanged { focused = it.isFocused }
                                        .onPreviewKeyEvent { ev ->
                                            if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                                when (ev.nativeKeyEvent.keyCode) {
                                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                                        if (arIdx == 0) {
                                                            runCatching { gridRequesters[charRows.lastIndex][(acIdx * 3).coerceIn(0, 7)].requestFocus() }
                                                        } else {
                                                            runCatching { actionRequesters[arIdx - 1][acIdx].requestFocus() }
                                                        }
                                                        true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                        if (arIdx < actionRows.lastIndex) {
                                                            runCatching { actionRequesters[arIdx + 1][acIdx].requestFocus() }
                                                        }
                                                        true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                        if (acIdx > 0) runCatching { actionRequesters[arIdx][acIdx - 1].requestFocus() }
                                                        true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                        if (acIdx < items.lastIndex) runCatching { actionRequesters[arIdx][acIdx + 1].requestFocus() }
                                                        true
                                                    }
                                                    else -> false
                                                }
                                            } else false
                                        }
                                ) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = lbl,
                                            color = if (focused) Color.Black else Color.White,
                                            fontSize = 13.sp,
                                            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun Modifier.tvOnboardingHorizontalNav(
    index: Int,
    requesters: List<FocusRequester>
): Modifier = this.onPreviewKeyEvent { ev ->
    if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
        when (ev.nativeKeyEvent.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (index > 0) runCatching { requesters[index - 1].requestFocus() }
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (index < requesters.lastIndex) runCatching { requesters[index + 1].requestFocus() }
                true
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> true
            else -> false
        }
    } else false
}

private fun Modifier.tvOnboardingListNav(
    index: Int,
    requesters: List<FocusRequester>,
    downExitTarget: FocusRequester,
    onRight: (() -> Unit)? = null
): Modifier = this.onPreviewKeyEvent { ev ->
    if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
        when (ev.nativeKeyEvent.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (index > 0) runCatching { requesters[index - 1].requestFocus() }
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (index < requesters.lastIndex) {
                    runCatching { requesters[index + 1].requestFocus() }
                } else {
                    runCatching { downExitTarget.requestFocus() }
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> true
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                onRight?.invoke()
                true
            }
            else -> false
        }
    } else false
}

private fun Modifier.tvOnboardingBottomNav(
    index: Int,
    requesters: List<FocusRequester>,
    upTarget: FocusRequester
): Modifier = this.onPreviewKeyEvent { ev ->
    if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
        when (ev.nativeKeyEvent.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                runCatching { upTarget.requestFocus() }
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> true
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (index > 0) runCatching { requesters[index - 1].requestFocus() }
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (index < requesters.lastIndex) runCatching { requesters[index + 1].requestFocus() }
                true
            }
            else -> false
        }
    } else false
}
