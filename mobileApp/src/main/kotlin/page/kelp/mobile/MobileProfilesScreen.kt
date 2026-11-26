package page.kelp.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.KelpLanguage
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.model.AppProfile
import page.kelp.core.model.PROFILE_ICON_MONOGRAM
import page.kelp.core.model.PROFILE_STARTUP_PROMPT_ALWAYS
import page.kelp.core.model.PROFILE_STARTUP_PROMPT_MULTI
import page.kelp.core.model.PROFILE_STARTUP_PROMPT_NEVER
import page.kelp.core.model.PinVerifyResult
import page.kelp.core.model.ProfileAvatarCatalog
import page.kelp.core.model.ProfilePinChange
import page.kelp.core.model.ProfilePinSecurity
import page.kelp.core.model.ProfileStatsSummary
import page.kelp.core.model.formatOfflineBytes
import page.kelp.core.onboarding.OnboardingCatalogData
import page.kelp.core.storage.KelpStorageRepository
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpBrandLogo
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import page.kelp.ui.KelpProfileAvatar
import page.kelp.ui.parseKelpHexColor
import page.kelp.ui.resolveProfileAvatarIcon

data class MobilePinChallenge(
    val title: String,
    val subtitle: String,
    val verify: (String) -> PinVerifyResult,
    val onUnlocked: () -> Unit
)

/**
 * Full-screen touch-first "Kdo se dívá?" profile picker for Android phones and tablets.
 */
@Composable
fun MobileProfilePickerScreen(
    controller: KelpAppController,
    allowDismiss: Boolean = false,
    onOpenManageProfiles: () -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalKelpStrings.current
    val profiles by controller.storage.profiles.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    var activePinChallenge by remember { mutableStateOf<MobilePinChallenge?>(null) }
    var isCreatingNew by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        controller.refreshProfileStats()
    }

    BackHandler(enabled = true) {
        when {
            activePinChallenge != null -> activePinChallenge = null
            isCreatingNew -> isCreatingNew = false
            allowDismiss -> onDismiss()
            else -> {
                controller.dismissProfilePickerOnStartup()
                onDismiss()
            }
        }
    }

    if (isCreatingNew) {
        MobileProfileEditorScreen(
            controller = controller,
            existingProfile = null,
            stats = null,
            onDone = {
                isCreatingNew = false
            },
            onCancel = { isCreatingNew = false }
        )
        return
    }

    fun requestParentalOrRun(action: () -> Unit) {
        if (controller.requiresParentalPinForProtectedAction()) {
            activePinChallenge = MobilePinChallenge(
                title = s.profilePinParentalTitle,
                subtitle = s.profilePinParentalSubtitle,
                verify = { pin -> controller.verifyParentalPin(pin) },
                onUnlocked = {
                    activePinChallenge = null
                    action()
                }
            )
        } else {
            action()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MobilePalette.Background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            KelpBrandLogo(height = 22.dp)
            if (allowDismiss) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    KelpIcon(icon = KelpIconType.CLOSE, color = Color.White, size = 16.dp)
                }
            }
        }

        Spacer(Modifier.height(24.dp))

        Text(
            text = s.profileWhoIsWatching,
            color = Color.White,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(22.dp))

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 128.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            items(profiles, key = { "mpick_${it.id}" }) { profile ->
                val displayName = if (KelpI18n.isDefaultMainProfileName(profile.name)) s.profileMainDefault else profile.name
                val isCurrent = profile.id == activeProfile.id

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            if (controller.requiresPinToSwitchTo(profile.id)) {
                                activePinChallenge = MobilePinChallenge(
                                    title = s.profilePinEnterTitle(displayName),
                                    subtitle = s.profileProtectedByPin,
                                    verify = { pin -> controller.verifyProfilePin(profile.id, pin) },
                                    onUnlocked = {
                                        activePinChallenge = null
                                        controller.selectProfile(profile.id)
                                        onDismiss()
                                    }
                                )
                            } else {
                                controller.selectProfile(profile.id)
                                onDismiss()
                            }
                        }
                        .padding(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .border(
                                width = if (isCurrent) 2.dp else 1.dp,
                                color = if (isCurrent) Color.White else Color.White.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(14.dp)
                            )
                    ) {
                        KelpProfileAvatar(
                            profile = profile,
                            displayName = displayName,
                            size = 108.dp,
                            cornerRadius = 14.dp,
                            showLockBadge = true,
                            showKidsBadge = true,
                            kidsBadgeLabel = s.profileKidsBadgeUpper
                        )
                    }
                    Text(
                        text = displayName,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isCurrent || profile.isKids) {
                        Text(
                            text = buildList {
                                if (isCurrent) add(s.commonActive)
                                if (profile.isKids) add(s.profileKidsShort)
                            }.joinToString("  •  "),
                            color = MobilePalette.TextMuted,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            item(key = "mpick_add") {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            requestParentalOrRun { isCreatingNew = true }
                        }
                        .padding(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(108.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        KelpIcon(icon = KelpIconType.PLUS, color = Color.White, size = 34.dp)
                    }
                    Text(
                        text = s.profileAddProfile,
                        color = MobilePalette.TextSecondary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        MobileSecondaryButton(
            text = s.profileManageProfiles,
            icon = KelpIconType.EDIT,
            onClick = { requestParentalOrRun(onOpenManageProfiles) },
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
        )
    }

    activePinChallenge?.let { challenge ->
        MobilePinBottomSheet(
            title = challenge.title,
            subtitle = challenge.subtitle,
            onVerifyPin = challenge.verify,
            onSuccess = challenge.onUnlocked,
            onDismiss = { activePinChallenge = null }
        )
    }
}

/**
 * Full-screen dedicated Profile Manager for Android Mobile & Tablet:
 * startup picker preference, profile list with usage stats, switch/edit, and full editor sub-screen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MobileManageProfilesScreen(
    controller: KelpAppController,
    onClose: () -> Unit
) {
    val s = LocalKelpStrings.current
    val profiles by controller.storage.profiles.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val profileStats by controller.profileStatsById.collectAsState()
    val settings by controller.appSettings.collectAsState()

    var editingProfile by remember { mutableStateOf<AppProfile?>(null) }
    var isCreatingNew by remember { mutableStateOf(false) }
    var activePinChallenge by remember { mutableStateOf<MobilePinChallenge?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        controller.refreshProfileStats()
    }
    LaunchedEffect(statusBanner) {
        if (statusBanner != null) {
            delay(2_800L)
            statusBanner = null
        }
    }

    BackHandler(enabled = true) {
        when {
            activePinChallenge != null -> activePinChallenge = null
            isCreatingNew || editingProfile != null -> {
                isCreatingNew = false
                editingProfile = null
            }
            else -> onClose()
        }
    }

    if (isCreatingNew || editingProfile != null) {
        val target = editingProfile
        MobileProfileEditorScreen(
            controller = controller,
            existingProfile = target,
            stats = target?.let { profileStats[it.id] },
            onDone = { msg ->
                isCreatingNew = false
                editingProfile = null
                statusBanner = msg
            },
            onCancel = {
                isCreatingNew = false
                editingProfile = null
            }
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MobilePalette.Background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header bar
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
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                KelpIcon(icon = KelpIconType.ARROW_LEFT, color = Color.White, size = 18.dp)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = s.profileManageProfilesTitle,
                    color = Color.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = statusBanner ?: s.profileCountLabel(profiles.size),
                    color = MobilePalette.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            MobilePrimaryButton(
                text = s.commonAdd,
                icon = KelpIconType.PLUS,
                onClick = { isCreatingNew = true },
                height = 38.dp
            )
        }

        HorizontalDivider(color = MobilePalette.Divider)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Startup picker preference card
            item(key = "startup_prompt_card") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MobilePalette.Card)
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = s.profileStartupPromptTitle,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val opts = listOf(
                            PROFILE_STARTUP_PROMPT_MULTI to s.profileStartupPromptMulti,
                            PROFILE_STARTUP_PROMPT_ALWAYS to s.profileStartupPromptAlways,
                            PROFILE_STARTUP_PROMPT_NEVER to s.profileStartupPromptNever
                        )
                        opts.forEach { (key, label) ->
                            MobilePill(
                                text = label,
                                selected = settings.profileStartupPromptMode.equals(key, ignoreCase = true),
                                onClick = {
                                    controller.updateSettings { it.copy(profileStartupPromptMode = key) }
                                }
                            )
                        }
                    }
                }
            }

            // Profile cards
            profiles.forEach { profile ->
                item(key = "mprof_card_${profile.id}") {
                    val displayName = if (KelpI18n.isDefaultMainProfileName(profile.name)) s.profileMainDefault else profile.name
                    val isCurrent = profile.id == activeProfile.id
                    val isMain = profile.id == KelpStorageRepository.DEFAULT_PROFILE_ID
                    val st = profileStats[profile.id]

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MobilePalette.Card)
                            .border(
                                width = 1.dp,
                                color = if (isCurrent) Color.White.copy(alpha = 0.36f) else Color.White.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable {
                                if (profile.hasPin && !isCurrent) {
                                    activePinChallenge = MobilePinChallenge(
                                        title = s.profilePinEnterTitle(displayName),
                                        subtitle = s.profileProtectedByPin,
                                        verify = { pin -> controller.verifyProfilePin(profile.id, pin) },
                                        onUnlocked = {
                                            activePinChallenge = null
                                            editingProfile = profile
                                        }
                                    )
                                } else {
                                    editingProfile = profile
                                }
                            }
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            KelpProfileAvatar(
                                profile = profile,
                                displayName = displayName,
                                size = 52.dp,
                                cornerRadius = 10.dp,
                                showLockBadge = true
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = displayName,
                                        color = Color.White,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (isCurrent) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color.White)
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = s.commonActive.uppercase(),
                                                color = Color.Black,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Black
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = buildList {
                                        add(if (profile.isKids) s.profileKidsProfile else s.profileStandardProfile)
                                        if (isMain) add(s.profileDefaultMainBadge)
                                        if (profile.hasPin) add(s.profileProtectedByPin)
                                    }.joinToString("  •  "),
                                    color = MobilePalette.TextSecondary,
                                    fontSize = 12.sp
                                )
                                if (st != null) {
                                    Text(
                                        text = s.profileStatsCompact(st.inProgressCount, st.watchedCount, st.addonCount),
                                        color = MobilePalette.TextMuted,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!isCurrent) {
                                MobileSecondaryButton(
                                    text = s.profileSwitchBtn,
                                    icon = if (profile.hasPin) KelpIconType.LOCK else KelpIconType.CHECK,
                                    height = 38.dp,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        if (controller.requiresPinToSwitchTo(profile.id)) {
                                            activePinChallenge = MobilePinChallenge(
                                                title = s.profilePinEnterTitle(displayName),
                                                subtitle = s.profileProtectedByPin,
                                                verify = { pin -> controller.verifyProfilePin(profile.id, pin) },
                                                onUnlocked = {
                                                    activePinChallenge = null
                                                    controller.selectProfile(profile.id)
                                                    onClose()
                                                }
                                            )
                                        } else {
                                            controller.selectProfile(profile.id)
                                            onClose()
                                        }
                                    }
                                )
                            }
                            MobileSecondaryButton(
                                text = s.commonEdit,
                                icon = KelpIconType.EDIT,
                                height = 38.dp,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    if (profile.hasPin && !isCurrent) {
                                        activePinChallenge = MobilePinChallenge(
                                            title = s.profilePinEnterTitle(displayName),
                                            subtitle = s.profileProtectedByPin,
                                            verify = { pin -> controller.verifyProfilePin(profile.id, pin) },
                                            onUnlocked = {
                                                activePinChallenge = null
                                                editingProfile = profile
                                            }
                                        )
                                    } else {
                                        editingProfile = profile
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    activePinChallenge?.let { challenge ->
        MobilePinBottomSheet(
            title = challenge.title,
            subtitle = challenge.subtitle,
            onVerifyPin = challenge.verify,
            onSuccess = challenge.onUnlocked,
            onDismiss = { activePinChallenge = null }
        )
    }
}

/**
 * Full-screen Mobile & Tablet Profile Editor (Create or Edit).
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun MobileProfileEditorScreen(
    controller: KelpAppController,
    existingProfile: AppProfile?,
    stats: ProfileStatsSummary?,
    onDone: (String) -> Unit,
    onCancel: () -> Unit
) {
    val s = LocalKelpStrings.current
    val profiles by controller.storage.profiles.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val profileStats by controller.profileStatsById.collectAsState()
    val isEditing = existingProfile != null
    val isMainProfile = existingProfile?.id == KelpStorageRepository.DEFAULT_PROFILE_ID

    val initialName = existingProfile?.name?.let {
        if (KelpI18n.isDefaultMainProfileName(it)) s.profileMainDefault else it
    } ?: ""

    var name by remember(existingProfile?.id) { mutableStateOf(initialName) }
    var isKids by remember(existingProfile?.id) { mutableStateOf(existingProfile?.isKids ?: false) }
    var colorHex by remember(existingProfile?.id) {
        mutableStateOf(existingProfile?.effectiveAvatarColorHex ?: ProfileAvatarCatalog.DEFAULT_ADULT_COLOR_HEX)
    }
    var iconId by remember(existingProfile?.id) {
        mutableStateOf(existingProfile?.avatarIcon ?: PROFILE_ICON_MONOGRAM)
    }
    var kidsMaxAge by remember(existingProfile?.id) {
        mutableIntStateOf(existingProfile?.effectiveKidsMaxAgeRating ?: 12)
    }
    var prefLang by remember(existingProfile?.id) { mutableStateOf(existingProfile?.preferredLanguage) }
    var prefAudio by remember(existingProfile?.id) { mutableStateOf(existingProfile?.preferredAudioLanguage) }
    var prefSub by remember(existingProfile?.id) { mutableStateOf(existingProfile?.preferredSubtitleLanguage) }
    var prefStreamLang by remember(existingProfile?.id) {
        mutableStateOf(existingProfile?.streamPreferredLanguageProfile)
    }
    var pinChange by remember(existingProfile?.id) { mutableStateOf<ProfilePinChange>(ProfilePinChange.Keep) }
    val activeAddonCount = profileStats[activeProfile.id]?.addonCount ?: 0
    var copyAddonsOnCreate by remember(existingProfile?.id) { mutableStateOf(activeAddonCount > 0) }
    val otherAddonSources = remember(profiles, profileStats, existingProfile?.id) {
        profiles.filter { it.id != existingProfile?.id && (profileStats[it.id]?.addonCount ?: 0) > 0 }
    }

    var showPinSetup by remember { mutableStateOf(false) }
    var confirmClearData by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var inlineMsg by remember { mutableStateOf<String?>(null) }

    val effectiveHasPin = when {
        isKids -> false
        pinChange is ProfilePinChange.Set -> true
        pinChange is ProfilePinChange.Remove -> false
        else -> existingProfile?.hasPin == true
    }

    LaunchedEffect(inlineMsg) {
        if (inlineMsg != null) {
            delay(2_600L)
            inlineMsg = null
        }
    }

    BackHandler(enabled = true) {
        when {
            confirmDelete -> confirmDelete = false
            confirmClearData -> confirmClearData = false
            showPinSetup -> showPinSetup = false
            else -> onCancel()
        }
    }

    val presets = remember(s) { OnboardingCatalogData.localizedProfileNamePresets(s) }

    fun saveAndFinish() {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            inlineMsg = s.profileNameRequiredError
            return
        }
        if (existingProfile == null) {
            val newPin = (pinChange as? ProfilePinChange.Set)?.pin
            controller.createProfile(
                name = cleanName,
                isKids = isKids,
                avatarColorHex = colorHex,
                avatarIcon = iconId,
                pin = newPin,
                kidsMaxAgeRating = kidsMaxAge,
                preferredLanguage = prefLang,
                preferredAudioLanguage = prefAudio,
                preferredSubtitleLanguage = prefSub,
                streamPreferredLanguageProfile = prefStreamLang,
                copyAddonsFromProfileId = if (copyAddonsOnCreate) activeProfile.id else null,
                switchToNewProfile = false
            )
            onDone(s.profileCreatedToast(cleanName))
        } else {
            controller.updateProfile(
                profileId = existingProfile.id,
                name = cleanName,
                isKids = isKids,
                avatarColorHex = colorHex,
                avatarIcon = iconId,
                kidsMaxAgeRating = kidsMaxAge,
                preferredLanguage = prefLang,
                preferredAudioLanguage = prefAudio,
                preferredSubtitleLanguage = prefSub,
                streamPreferredLanguageProfile = prefStreamLang,
                pinChange = pinChange
            )
            onDone(s.profileUpdatedToast(cleanName))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MobilePalette.Background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header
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
                    .clickable(onClick = onCancel),
                contentAlignment = Alignment.Center
            ) {
                KelpIcon(icon = KelpIconType.ARROW_LEFT, color = Color.White, size = 18.dp)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isEditing) s.profileEditProfile else s.profileCreateProfileTitle,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                inlineMsg?.let { msg ->
                    Text(text = msg, color = MobilePalette.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            MobilePrimaryButton(
                text = s.commonSave,
                icon = KelpIconType.CHECK,
                onClick = { saveAndFinish() },
                height = 38.dp
            )
        }

        HorizontalDivider(color = MobilePalette.Divider)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Live avatar preview card
            item(key = "ed_preview") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MobilePalette.Card)
                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(14.dp))
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    KelpProfileAvatar(
                        name = name.ifBlank { s.profileTitle },
                        isKids = isKids,
                        avatarColorHex = colorHex,
                        avatarIcon = iconId,
                        hasPin = effectiveHasPin,
                        size = 72.dp,
                        cornerRadius = 12.dp,
                        showLockBadge = true,
                        showKidsBadge = true,
                        kidsBadgeLabel = s.profileKidsBadgeUpper
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = name.ifBlank { s.profileTitle },
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildList {
                                add(if (isKids) s.profileKidsProfile else s.profileStandardProfile)
                                if (isMainProfile) add(s.profileDefaultMainBadge)
                                if (effectiveHasPin) add(s.profileProtectedByPin)
                            }.joinToString("  •  "),
                            color = MobilePalette.TextSecondary,
                            fontSize = 12.sp
                        )
                        if (stats != null) {
                            Text(
                                text = s.profileStatsCompact(stats.inProgressCount, stats.watchedCount, stats.addonCount),
                                color = MobilePalette.TextMuted,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }

            // 1. Identity & Appearance
            item(key = "ed_hdr_id") { MobileProfileSectionLabel(s.profileSectionIdentity) }
            item(key = "ed_name") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MobileTextFieldBox(
                        value = name,
                        onValueChange = { if (it.length <= 28) name = it },
                        placeholder = s.profileNamePlaceholder
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        presets.forEach { preset ->
                            MobilePill(
                                text = preset,
                                selected = name.equals(preset, ignoreCase = true),
                                onClick = { name = preset }
                            )
                        }
                    }
                }
            }

            // Color swatches
            item(key = "ed_color") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MobilePalette.Card)
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(text = s.profileAvatarColorLabel, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ProfileAvatarCatalog.colorOptions.forEach { opt ->
                            val selected = colorHex.equals(opt.hex, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(parseKelpHexColor(opt.hex))
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) Color.White else Color.White.copy(alpha = 0.22f),
                                        shape = RoundedCornerShape(9.dp)
                                    )
                                    .clickable { colorHex = opt.hex },
                                contentAlignment = Alignment.Center
                            ) {
                                if (selected) {
                                    KelpIcon(icon = KelpIconType.CHECK, color = Color.White, size = 18.dp)
                                }
                            }
                        }
                    }
                }
            }

            // Icon styles
            item(key = "ed_icon") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MobilePalette.Card)
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(text = s.profileAvatarStyleLabel, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ProfileAvatarCatalog.iconIds.forEach { id ->
                            MobilePill(
                                text = s.profileAvatarIconName(id),
                                icon = resolveProfileAvatarIcon(id),
                                selected = iconId.equals(id, ignoreCase = true),
                                onClick = { iconId = id }
                            )
                        }
                    }
                }
            }

            // 2. Kids Mode & PIN
            item(key = "ed_hdr_sec") { MobileProfileSectionLabel(s.profileSectionParental) }
            item(key = "ed_kids") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MobilePalette.Card)
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                        .clickable {
                            val nextKids = !isKids
                            isKids = nextKids
                            if (nextKids && colorHex.equals(ProfileAvatarCatalog.DEFAULT_ADULT_COLOR_HEX, ignoreCase = true)) {
                                colorHex = ProfileAvatarCatalog.DEFAULT_KIDS_COLOR_HEX
                            } else if (!nextKids && colorHex.equals(ProfileAvatarCatalog.DEFAULT_KIDS_COLOR_HEX, ignoreCase = true)) {
                                colorHex = ProfileAvatarCatalog.DEFAULT_ADULT_COLOR_HEX
                            }
                        }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(text = s.profileKidsProfile, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(text = s.profileKidsToggleDesc, color = MobilePalette.TextSecondary, fontSize = 12.sp)
                    }
                    Switch(
                        checked = isKids,
                        onCheckedChange = { nextKids ->
                            isKids = nextKids
                            if (nextKids && colorHex.equals(ProfileAvatarCatalog.DEFAULT_ADULT_COLOR_HEX, ignoreCase = true)) {
                                colorHex = ProfileAvatarCatalog.DEFAULT_KIDS_COLOR_HEX
                            } else if (!nextKids && colorHex.equals(ProfileAvatarCatalog.DEFAULT_KIDS_COLOR_HEX, ignoreCase = true)) {
                                colorHex = ProfileAvatarCatalog.DEFAULT_ADULT_COLOR_HEX
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.Black,
                            checkedTrackColor = Color.White,
                            uncheckedThumbColor = Color.White,
                            uncheckedTrackColor = Color.White.copy(alpha = 0.22f)
                        )
                    )
                }
            }

            if (isKids) {
                item(key = "ed_kids_age") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MobilePalette.Card)
                            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(text = s.profileKidsAgeLimitTitle, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MobilePill(text = s.profileKidsAge7, selected = kidsMaxAge <= 7, onClick = { kidsMaxAge = 7 })
                            MobilePill(text = s.profileKidsAge12, selected = kidsMaxAge > 7, onClick = { kidsMaxAge = 12 })
                        }
                    }
                }
            } else {
                item(key = "ed_pin") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MobilePalette.Card)
                            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            KelpIcon(icon = KelpIconType.LOCK, color = Color.White, size = 18.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = s.profilePinLockTitle, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = if (effectiveHasPin) s.profileProtectedByPin else s.profileNoPin,
                                    color = MobilePalette.TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MobileSecondaryButton(
                                text = if (effectiveHasPin) s.profilePinChangeAction else s.profilePinSetAction,
                                icon = KelpIconType.KEY,
                                height = 38.dp,
                                onClick = { showPinSetup = true }
                            )
                            if (effectiveHasPin) {
                                MobileSecondaryButton(
                                    text = s.profilePinRemoveAction,
                                    icon = KelpIconType.UNLOCK,
                                    height = 38.dp,
                                    onClick = {
                                        pinChange = ProfilePinChange.Remove
                                        inlineMsg = s.profilePinRemovedToast
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // 3. Profile Preferences
            item(key = "ed_hdr_pref") { MobileProfileSectionLabel(s.profileSectionPreferences) }
            item(key = "ed_pref_lang") {
                MobileProfilePillGroupCard(
                    title = s.profilePrefLanguageTitle,
                    options = listOf(null to s.profileInheritAppDefault) + KelpLanguage.entries.map { it.code to it.nativeName },
                    selectedValue = prefLang,
                    onSelect = { prefLang = it }
                )
            }
            item(key = "ed_pref_audio") {
                MobileProfilePillGroupCard(
                    title = s.profilePrefAudioTitle,
                    options = listOf(
                        null to s.profileInheritAppDefault,
                        "cs" to s.settingsLangCzech,
                        "sk" to s.settingsLangSlovak,
                        "en" to s.settingsLangEnglish,
                        "original" to s.settingsLangOriginal
                    ),
                    selectedValue = prefAudio,
                    onSelect = { prefAudio = it }
                )
            }
            item(key = "ed_pref_sub") {
                MobileProfilePillGroupCard(
                    title = s.profilePrefSubtitlesTitle,
                    options = listOf(
                        null to s.profileInheritAppDefault,
                        "off" to s.commonOff,
                        "cs" to s.settingsLangCzech,
                        "sk" to s.settingsLangSlovak,
                        "en" to s.settingsLangEnglish
                    ),
                    selectedValue = prefSub,
                    onSelect = { prefSub = it }
                )
            }
            item(key = "ed_pref_stream") {
                MobileProfilePillGroupCard(
                    title = s.profilePrefStreamLangTitle,
                    options = listOf(
                        null to s.profileInheritAppDefault,
                        "cz_sk_en" to s.settingsStreamLangCzSkEn,
                        "sk_cz_en" to s.settingsStreamLangSkCzEn,
                        "en_cz_sk" to s.settingsStreamLangEnCzSk
                    ),
                    selectedValue = prefStreamLang,
                    onSelect = { prefStreamLang = it }
                )
            }

            // 4. Add-ons & Data
            if ((!isEditing && activeAddonCount > 0) || isEditing) {
                item(key = "ed_hdr_data") { MobileProfileSectionLabel(s.profileSectionAddonsData) }
            }

            if (!isEditing && activeAddonCount > 0) {
                item(key = "ed_copy_create") {
                    val activeName = if (KelpI18n.isDefaultMainProfileName(activeProfile.name)) s.profileMainDefault else activeProfile.name
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MobilePalette.Card)
                            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                            .clickable { copyAddonsOnCreate = !copyAddonsOnCreate }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = s.profileCopyAddonsOnCreateTitle, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(text = s.profileCopyAddonsOnCreateDesc(activeAddonCount, activeName), color = MobilePalette.TextSecondary, fontSize = 12.sp)
                        }
                        Switch(
                            checked = copyAddonsOnCreate,
                            onCheckedChange = { copyAddonsOnCreate = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.Black,
                                checkedTrackColor = Color.White,
                                uncheckedThumbColor = Color.White,
                                uncheckedTrackColor = Color.White.copy(alpha = 0.22f)
                            )
                        )
                    }
                }
            }

            if (isEditing && otherAddonSources.isNotEmpty()) {
                item(key = "ed_copy_existing") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MobilePalette.Card)
                            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(text = s.profileCopyAddonsFromTitle, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            otherAddonSources.forEach { src ->
                                val srcName = if (KelpI18n.isDefaultMainProfileName(src.name)) s.profileMainDefault else src.name
                                val cnt = profileStats[src.id]?.addonCount ?: 0
                                MobilePill(
                                    text = "$srcName ($cnt)",
                                    icon = KelpIconType.EXTENSION_ADDON,
                                    selected = false,
                                    onClick = {
                                        val copied = controller.copyAddonsToProfile(src.id, existingProfile.id)
                                        inlineMsg = if (copied > 0) s.profileCopyAddonsDoneToast(copied) else s.profileCopyAddonsNoneToast
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (isEditing) {
                item(key = "ed_clear_data") {
                    MobileSheetActionRow(
                        title = s.profileClearDataAction,
                        subtitle = s.profileClearDataDesc,
                        icon = KelpIconType.REFRESH,
                        onClick = { confirmClearData = true }
                    )
                }
                if (!isMainProfile && profiles.size > 1) {
                    item(key = "ed_delete") {
                        MobileSheetActionRow(
                            title = s.profileDeleteAccount(name),
                            subtitle = s.profileDeleteAccountDesc,
                            icon = KelpIconType.TRASH,
                            onClick = { confirmDelete = true }
                        )
                    }
                } else if (isMainProfile) {
                    item(key = "ed_main_hint") {
                        Text(
                            text = s.profileMainCannotDeleteHint,
                            color = MobilePalette.TextMuted,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                }
            }

            item(key = "ed_bottom_space") { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (showPinSetup) {
        MobilePinSetupBottomSheet(
            onPinCreated = { created ->
                pinChange = ProfilePinChange.Set(created)
                showPinSetup = false
                inlineMsg = s.profilePinSavedToast
            },
            onDismiss = { showPinSetup = false }
        )
    }

    if (confirmClearData && existingProfile != null) {
        MobileProfileConfirmBottomSheet(
            title = s.profileClearDataAction,
            message = s.settingsClearProfileDataConfirmBody(name),
            confirmLabel = s.commonClear,
            onConfirm = {
                controller.clearProfileData(existingProfile.id)
                confirmClearData = false
                inlineMsg = s.settingsClearProfileDataDoneToast(name)
            },
            onDismiss = { confirmClearData = false }
        )
    }

    if (confirmDelete && existingProfile != null) {
        val st = stats ?: ProfileStatsSummary(existingProfile.id)
        MobileProfileConfirmBottomSheet(
            title = s.profileDeleteConfirmTitle(name),
            message = s.profileDeleteConfirmBody(
                name = name,
                watched = st.watchedCount + st.inProgressCount,
                collections = st.collectionCount,
                offlineCount = st.offlineCount,
                offlineSize = formatOfflineBytes(st.offlineBytes)
            ),
            confirmLabel = s.commonDelete,
            onConfirm = {
                confirmDelete = false
                if (controller.deleteProfile(existingProfile.id)) {
                    onDone(s.profileDeletedToast(name))
                }
            },
            onDismiss = { confirmDelete = false }
        )
    }
}

@Composable
fun MobilePinBottomSheet(
    title: String,
    subtitle: String,
    onVerifyPin: (String) -> PinVerifyResult,
    onSuccess: () -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalKelpStrings.current
    var entered by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun appendDigit(d: Char) {
        if (entered.length >= ProfilePinSecurity.PIN_LENGTH) return
        val next = entered + d
        entered = next
        errorMsg = null
        if (next.length == ProfilePinSecurity.PIN_LENGTH) {
            when (val res = onVerifyPin(next)) {
                is PinVerifyResult.Success -> onSuccess()
                is PinVerifyResult.WrongPin -> {
                    entered = ""
                    errorMsg = s.profilePinWrongAttempts(res.attemptsRemaining)
                }
                is PinVerifyResult.LockedOut -> {
                    entered = ""
                    errorMsg = s.profilePinLockedOut(res.remainingSeconds)
                }
            }
        }
    }

    MobilePinKeypadSheetShell(
        title = title,
        subtitle = subtitle,
        enteredLength = entered.length,
        errorMessage = errorMsg,
        onDigit = ::appendDigit,
        onBackspace = { if (entered.isNotEmpty()) entered = entered.dropLast(1) },
        onDismiss = onDismiss
    )
}

@Composable
private fun MobilePinSetupBottomSheet(
    onPinCreated: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalKelpStrings.current
    var firstPin by remember { mutableStateOf<String?>(null) }
    var entered by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun appendDigit(d: Char) {
        if (entered.length >= ProfilePinSecurity.PIN_LENGTH) return
        val next = entered + d
        entered = next
        errorMsg = null
        if (next.length == ProfilePinSecurity.PIN_LENGTH) {
            if (firstPin == null) {
                firstPin = next
                entered = ""
            } else if (firstPin == next) {
                onPinCreated(next)
            } else {
                firstPin = null
                entered = ""
                errorMsg = s.profilePinMismatchError
            }
        }
    }

    MobilePinKeypadSheetShell(
        title = if (firstPin == null) s.profilePinCreateTitle else s.profilePinConfirmTitle,
        subtitle = s.profilePinLockTitle,
        enteredLength = entered.length,
        errorMessage = errorMsg,
        onDigit = ::appendDigit,
        onBackspace = { if (entered.isNotEmpty()) entered = entered.dropLast(1) },
        onDismiss = onDismiss
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobilePinKeypadSheetShell(
    title: String,
    subtitle: String,
    enteredLength: Int,
    errorMessage: String?,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalKelpStrings.current
    val keys = remember {
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "DEL", "0", "CANCEL")
    }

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
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            KelpIcon(icon = KelpIconType.LOCK, color = Color.White, size = 24.dp)
            Text(text = title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(text = subtitle, color = MobilePalette.TextSecondary, fontSize = 12.sp, textAlign = TextAlign.Center)

            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                repeat(ProfilePinSecurity.PIN_LENGTH) { idx ->
                    val filled = idx < enteredLength
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(if (filled) Color.White else Color.Transparent)
                            .border(1.5.dp, if (filled) Color.White else Color.White.copy(alpha = 0.36f), CircleShape)
                    )
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Text(text = errorMessage, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (row in 0 until 4) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        for (col in 0 until 3) {
                            val token = keys[row * 3 + col]
                            Surface(
                                onClick = {
                                    when (token) {
                                        "DEL" -> onBackspace()
                                        "CANCEL" -> onDismiss()
                                        else -> onDigit(token[0])
                                    }
                                },
                                color = Color.White.copy(alpha = 0.08f),
                                contentColor = Color.White,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                                modifier = Modifier
                                    .width(86.dp)
                                    .height(54.dp)
                            ) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = when (token) {
                                            "DEL" -> "⌫"
                                            "CANCEL" -> s.commonCancel
                                            else -> token
                                        },
                                        color = Color.White,
                                        fontSize = if (token == "CANCEL") 12.sp else 20.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileProfileConfirmBottomSheet(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KelpIcon(icon = KelpIconType.WARNING, color = Color.White, size = 20.dp)
                Text(text = title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Text(text = message, color = MobilePalette.TextSecondary, fontSize = 13.sp, lineHeight = 19.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                MobileSecondaryButton(
                    text = s.commonCancel,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
                MobilePrimaryButton(
                    text = confirmLabel,
                    icon = KelpIconType.TRASH,
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun MobileProfileSectionLabel(title: String) {
    Text(
        text = title.uppercase(),
        color = MobilePalette.TextMuted,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        modifier = Modifier.padding(top = 4.dp, start = 4.dp)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> MobileProfilePillGroupCard(
    title: String,
    options: List<Pair<T, String>>,
    selectedValue: T,
    onSelect: (T) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MobilePalette.Card)
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(text = title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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
