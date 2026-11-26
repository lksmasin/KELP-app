package page.kelp.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.KelpLanguage
import page.kelp.core.i18n.kelpStrings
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

private data class DesktopPinChallenge(
    val title: String,
    val subtitle: String,
    val verify: (String) -> PinVerifyResult,
    val onUnlocked: () -> Unit
)

/**
 * Full-screen Desktop (Mouse + Keyboard + Touch tablet) "Kdo se dívá?" & Profile Manager.
 * Zero spotlight dimming (`alpha = 1.0f`), instant `.tvActiveState` hover/focus inversion,
 * native `BasicTextField` editing, direct color/icon swatch selection, and physical keyboard PIN input.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun DesktopProfilePickerScreen(
    controller: KelpAppController,
    initialEditMode: Boolean = false,
    allowDismiss: Boolean = false,
    onDismiss: () -> Unit
) {
    val s = kelpStrings()
    val profiles by controller.storage.profiles.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val profileStats by controller.profileStatsById.collectAsState()
    val settings by controller.appSettings.collectAsState()

    var isEditMode by remember(initialEditMode) { mutableStateOf(initialEditMode) }
    var editingProfile by remember { mutableStateOf<AppProfile?>(null) }
    var isCreatingNew by remember { mutableStateOf(false) }
    var activePinChallenge by remember { mutableStateOf<DesktopPinChallenge?>(null) }
    var statusToast by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        controller.refreshProfileStats()
    }
    LaunchedEffect(statusToast) {
        if (statusToast != null) {
            delay(2_800L)
            statusToast = null
        }
    }

    val totalCards = profiles.size + 1
    val cardRequesters = remember(totalCards) { List(totalCards) { FocusRequester() } }

    LaunchedEffect(profiles.size, isCreatingNew, editingProfile == null, activePinChallenge == null) {
        if (DesktopInputMode.isKeyboard && !isCreatingNew && editingProfile == null && activePinChallenge == null) {
            withFrameNanos { }
            val activeIdx = profiles.indexOfFirst { it.id == activeProfile.id }.coerceAtLeast(0)
            runCatching { cardRequesters.getOrNull(activeIdx)?.requestFocus() }
        }
    }

    BackHandler(enabled = true) {
        when {
            activePinChallenge != null -> activePinChallenge = null
            editingProfile != null || isCreatingNew -> {
                editingProfile = null
                isCreatingNew = false
            }
            isEditMode && !initialEditMode -> isEditMode = false
            allowDismiss -> onDismiss()
            else -> {
                controller.dismissProfilePickerOnStartup()
                onDismiss()
            }
        }
    }

    fun requestParentalOrRun(action: () -> Unit) {
        if (controller.requiresParentalPinForProtectedAction()) {
            activePinChallenge = DesktopPinChallenge(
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

    fun handleCardClick(profile: AppProfile) {
        val displayName = if (KelpI18n.isDefaultMainProfileName(profile.name)) s.profileMainDefault else profile.name
        if (isEditMode) {
            if (profile.hasPin && profile.id != activeProfile.id) {
                activePinChallenge = DesktopPinChallenge(
                    title = s.profilePinEnterTitle(displayName),
                    subtitle = s.profileProtectedByPin,
                    verify = { pin -> controller.verifyProfilePin(profile.id, pin) },
                    onUnlocked = {
                        activePinChallenge = null
                        editingProfile = profile
                    }
                )
            } else {
                requestParentalOrRun { editingProfile = profile }
            }
        } else {
            if (controller.requiresPinToSwitchTo(profile.id)) {
                activePinChallenge = DesktopPinChallenge(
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
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TvPalette.Background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 56.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KelpBrandLogo(height = 26.dp)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (isEditMode) s.profileManageProfilesTitle else s.profileWhoIsWatching,
                    color = Color.White,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold
                )
                if (isEditMode) {
                    Text(
                        text = s.profileEditModeHint,
                        color = TvPalette.TextSecondary,
                        fontSize = 14.sp
                    )
                }
            }

            DesktopLazyRow(
                horizontalArrangement = Arrangement.spacedBy(26.dp, Alignment.CenterHorizontally),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
                verticalAlignment = Alignment.Top
            ) {
                itemsIndexed(profiles, key = { _, p -> "dprof_${p.id}" }) { index, profile ->
                    val displayName = if (KelpI18n.isDefaultMainProfileName(profile.name)) s.profileMainDefault else profile.name
                    val isCurrent = profile.id == activeProfile.id
                    val stats = profileStats[profile.id]
                    var isActive by remember { mutableStateOf(false) }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.width(156.dp)
                    ) {
                        Surface(
                            onClick = { handleCardClick(profile) },
                            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(14.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = Color.Transparent,
                                focusedContainerColor = Color.Transparent
                            ),
                            border = ClickableSurfaceDefaults.border(
                                border = Border(
                                    border = BorderStroke(
                                        1.dp,
                                        if (isCurrent) Color.White.copy(alpha = 0.36f) else Color.White.copy(alpha = 0.14f)
                                    ),
                                    shape = RoundedCornerShape(14.dp)
                                ),
                                focusedBorder = Border(
                                    border = BorderStroke(2.5.dp, Color.White),
                                    shape = RoundedCornerShape(14.dp)
                                )
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
                            modifier = Modifier
                                .size(144.dp)
                                .focusRequester(cardRequesters[index])
                                .tvActiveState { isActive = it }
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                KelpProfileAvatar(
                                    profile = profile,
                                    displayName = displayName,
                                    size = 144.dp,
                                    cornerRadius = 14.dp,
                                    showLockBadge = true,
                                    showKidsBadge = true,
                                    kidsBadgeLabel = s.profileKidsBadgeUpper
                                )
                                if (isEditMode) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color.Black.copy(alpha = 0.44f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(46.dp)
                                                .clip(CircleShape)
                                                .background(if (isActive) Color.White else Color.Black.copy(alpha = 0.80f))
                                                .border(1.dp, Color.White.copy(alpha = 0.55f), CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            KelpIcon(
                                                icon = KelpIconType.EDIT,
                                                color = if (isActive) Color.Black else Color.White,
                                                size = 20.dp
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Text(
                            text = displayName,
                            color = if (isActive || isCurrent) Color.White else TvPalette.TextSecondary,
                            fontSize = 15.sp,
                            fontWeight = if (isActive || isCurrent) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )

                        val meta = buildList {
                            if (isCurrent) add(s.commonActive)
                            if (profile.isKids) add(s.profileKidsShort)
                            if (profile.hasPin) add("PIN")
                            if (stats != null && stats.addonCount > 0 && isEditMode) add("${stats.addonCount} dopl.")
                        }.joinToString("  •  ")
                        if (meta.isNotBlank()) {
                            Text(
                                text = meta,
                                color = TvPalette.TextMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                item(key = "desktop_add_profile") {
                    var isActive by remember { mutableStateOf(false) }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.width(156.dp)
                    ) {
                        Surface(
                            onClick = { requestParentalOrRun { isCreatingNew = true } },
                            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(14.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = Color.White.copy(alpha = 0.07f),
                                focusedContainerColor = Color.White
                            ),
                            border = ClickableSurfaceDefaults.border(
                                border = Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)), RoundedCornerShape(14.dp)),
                                focusedBorder = Border.None
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
                            modifier = Modifier
                                .size(144.dp)
                                .focusRequester(cardRequesters[profiles.size])
                                .tvActiveState { isActive = it }
                        ) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                KelpIcon(
                                    icon = KelpIconType.PLUS,
                                    color = if (isActive) Color.Black else Color.White,
                                    size = 42.dp
                                )
                            }
                        }
                        Text(
                            text = s.profileAddProfile,
                            color = if (isActive) Color.White else TvPalette.TextSecondary,
                            fontSize = 15.sp,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Bottom action row
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DesktopProfileActionButton(
                    text = if (isEditMode) s.profileDoneEditing else s.profileManageProfiles,
                    icon = if (isEditMode) KelpIconType.CHECK else KelpIconType.EDIT,
                    emphasized = isEditMode,
                    onClick = {
                        if (isEditMode) {
                            isEditMode = false
                        } else {
                            requestParentalOrRun { isEditMode = true }
                        }
                    }
                )

                if (isEditMode) {
                    val modeLabel = when (settings.profileStartupPromptMode.lowercase()) {
                        PROFILE_STARTUP_PROMPT_ALWAYS -> s.profileStartupPromptAlways
                        PROFILE_STARTUP_PROMPT_NEVER -> s.profileStartupPromptNever
                        else -> s.profileStartupPromptMulti
                    }
                    DesktopProfileActionButton(
                        text = "${s.profileStartupPromptTitle}: $modeLabel",
                        icon = KelpIconType.SLIDERS,
                        onClick = {
                            val order = listOf(
                                PROFILE_STARTUP_PROMPT_MULTI,
                                PROFILE_STARTUP_PROMPT_ALWAYS,
                                PROFILE_STARTUP_PROMPT_NEVER
                            )
                            val curIdx = order.indexOf(settings.profileStartupPromptMode.lowercase()).coerceAtLeast(0)
                            val next = order[(curIdx + 1) % order.size]
                            controller.updateSettings { it.copy(profileStartupPromptMode = next) }
                        }
                    )
                }

                if (allowDismiss) {
                    DesktopProfileActionButton(
                        text = s.commonClose,
                        icon = KelpIconType.CLOSE,
                        onClick = onDismiss
                    )
                }
            }
        }

        statusToast?.let { msg ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 24.dp, end = 36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xE6121212))
                    .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(text = msg, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Editor modal overlay
        if (isCreatingNew || editingProfile != null) {
            val target = editingProfile
            DesktopProfileEditorOverlay(
                controller = controller,
                existingProfile = target,
                stats = target?.let { profileStats[it.id] },
                onSaved = { msg ->
                    editingProfile = null
                    isCreatingNew = false
                    statusToast = msg
                },
                onDeleted = { msg ->
                    editingProfile = null
                    isCreatingNew = false
                    statusToast = msg
                },
                onDismiss = {
                    editingProfile = null
                    isCreatingNew = false
                }
            )
        }

        // PIN verification overlay
        activePinChallenge?.let { challenge ->
            DesktopProfilePinOverlay(
                title = challenge.title,
                subtitle = challenge.subtitle,
                onVerifyPin = challenge.verify,
                onSuccess = challenge.onUnlocked,
                onDismiss = { activePinChallenge = null }
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DesktopProfileEditorOverlay(
    controller: KelpAppController,
    existingProfile: AppProfile?,
    stats: ProfileStatsSummary?,
    onSaved: (String) -> Unit,
    onDeleted: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val s = kelpStrings()
    val profiles by controller.storage.profiles.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val profileStats by controller.profileStatsById.collectAsState()
    val isEditing = existingProfile != null
    val isMainProfile = existingProfile?.id == KelpStorageRepository.DEFAULT_PROFILE_ID

    val initialName = existingProfile?.name?.let {
        if (KelpI18n.isDefaultMainProfileName(it)) s.profileMainDefault else it
    } ?: s.profileDefaultIndexed(profiles.size + 1)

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
    var editorToast by remember { mutableStateOf<String?>(null) }

    val effectiveHasPin = when {
        isKids -> false
        pinChange is ProfilePinChange.Set -> true
        pinChange is ProfilePinChange.Remove -> false
        else -> existingProfile?.hasPin == true
    }

    LaunchedEffect(editorToast) {
        if (editorToast != null) {
            delay(2_600L)
            editorToast = null
        }
    }

    BackHandler(enabled = true) {
        when {
            confirmDelete -> confirmDelete = false
            confirmClearData -> confirmClearData = false
            showPinSetup -> showPinSetup = false
            else -> onDismiss()
        }
    }

    val presets = remember(s) { OnboardingCatalogData.localizedProfileNamePresets(s) }
    val langCycle: List<Pair<String?, String>> = listOf(null to s.profileInheritAppDefault) +
        KelpLanguage.entries.map { it.code to it.nativeName }
    val audioCycle: List<Pair<String?, String>> = listOf(
        null to s.profileInheritAppDefault,
        "cs" to s.settingsLangCzech,
        "sk" to s.settingsLangSlovak,
        "en" to s.settingsLangEnglish,
        "original" to s.settingsLangOriginal
    )
    val subCycle: List<Pair<String?, String>> = listOf(
        null to s.profileInheritAppDefault,
        "off" to s.commonOff,
        "cs" to s.settingsLangCzech,
        "sk" to s.settingsLangSlovak,
        "en" to s.settingsLangEnglish
    )
    val streamCycle: List<Pair<String?, String>> = listOf(
        null to s.profileInheritAppDefault,
        "cz_sk_en" to s.settingsStreamLangCzSkEn,
        "sk_cz_en" to s.settingsStreamLangSkCzEn,
        "en_cz_sk" to s.settingsStreamLangEnCzSk
    )

    fun saveAndClose() {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            editorToast = s.profileNameRequiredError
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
            onSaved(s.profileCreatedToast(cleanName))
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
            onSaved(s.profileUpdatedToast(cleanName))
        }
    }

    val scrimInteraction = remember { MutableInteractionSource() }
    val cardInteraction = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.94f))
            .clickable(interactionSource = scrimInteraction, indication = null, onClick = onDismiss)
            .padding(horizontal = 48.dp, vertical = 28.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 980.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF0A0A0A))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                .clickable(interactionSource = cardInteraction, indication = null, onClick = {})
                .padding(28.dp),
            horizontalArrangement = Arrangement.spacedBy(36.dp)
        ) {
            // LEFT: Preview & Stats
            Column(
                modifier = Modifier
                    .width(268.dp)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = if (isEditing) s.profileEditProfile else s.profileCreateProfileTitle,
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF121212))
                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    KelpProfileAvatar(
                        name = name.ifBlank { s.profileTitle },
                        isKids = isKids,
                        avatarColorHex = colorHex,
                        avatarIcon = iconId,
                        hasPin = effectiveHasPin,
                        size = 96.dp,
                        cornerRadius = 12.dp,
                        showLockBadge = true,
                        showKidsBadge = true,
                        kidsBadgeLabel = s.profileKidsBadgeUpper
                    )
                    Text(
                        text = name.ifBlank { s.profileTitle },
                        color = Color.White,
                        fontSize = 19.sp,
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
                        color = TvPalette.TextSecondary,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                }

                if (stats != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF121212))
                            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = s.profileStatsCompact(stats.inProgressCount, stats.watchedCount, stats.addonCount),
                            color = TvPalette.TextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                        Text(
                            text = s.profileStatsOfflineLine(stats.offlineCount, formatOfflineBytes(stats.offlineBytes)),
                            color = TvPalette.TextMuted,
                            fontSize = 11.sp
                        )
                    }
                }

                if (isMainProfile) {
                    Text(
                        text = s.profileMainCannotDeleteHint,
                        color = TvPalette.TextMuted,
                        fontSize = 11.sp,
                        lineHeight = 16.sp
                    )
                }

                editorToast?.let { toast ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF1A1A1A))
                            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                            .padding(10.dp)
                    ) {
                        Text(text = toast, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // RIGHT: Scrollable direct controls
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .desktopVerticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. Identity & Appearance
                    DesktopProfileSectionHeader(s.profileSectionIdentity)

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(text = s.profileNameLabel, color = TvPalette.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(1.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 14.dp, vertical = 11.dp)
                        ) {
                            if (name.isEmpty()) {
                                Text(text = s.profileNamePlaceholder, color = TvPalette.TextMuted, fontSize = 14.sp)
                            }
                            BasicTextField(
                                value = name,
                                onValueChange = { if (it.length <= 28) name = it },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                cursorBrush = SolidColor(Color.White),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            presets.forEach { preset ->
                                DesktopProfileCompactPill(
                                    text = preset,
                                    selected = name.equals(preset, ignoreCase = true),
                                    onClick = { name = preset }
                                )
                            }
                        }
                    }

                    // Direct color swatch picker
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(text = s.profileAvatarColorLabel, color = TvPalette.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ProfileAvatarCatalog.colorOptions.forEach { opt ->
                                val selected = colorHex.equals(opt.hex, ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(parseKelpHexColor(opt.hex))
                                        .border(
                                            width = if (selected) 2.5.dp else 1.dp,
                                            color = if (selected) Color.White else Color.White.copy(alpha = 0.22f),
                                            shape = RoundedCornerShape(8.dp)
                                        )
                                        .pointerHoverIcon(PointerIcon.Hand)
                                        .clickable { colorHex = opt.hex },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (selected) {
                                        KelpIcon(icon = KelpIconType.CHECK, color = Color.White, size = 16.dp)
                                    }
                                }
                            }
                        }
                    }

                    // Direct icon style picker
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(text = s.profileAvatarStyleLabel, color = TvPalette.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ProfileAvatarCatalog.iconIds.forEach { id ->
                                val selected = iconId.equals(id, ignoreCase = true)
                                DesktopProfileCompactPill(
                                    text = s.profileAvatarIconName(id),
                                    icon = resolveProfileAvatarIcon(id),
                                    selected = selected,
                                    onClick = { iconId = id }
                                )
                            }
                        }
                    }

                    // 2. Kids & Security
                    DesktopProfileSectionHeader(s.profileSectionParental)

                    DesktopProfileSwitchRow(
                        title = s.profileKidsProfile,
                        subtitle = s.profileKidsToggleDesc,
                        checked = isKids,
                        onToggle = {
                            val nextKids = !isKids
                            isKids = nextKids
                            if (nextKids && colorHex.equals(ProfileAvatarCatalog.DEFAULT_ADULT_COLOR_HEX, ignoreCase = true)) {
                                colorHex = ProfileAvatarCatalog.DEFAULT_KIDS_COLOR_HEX
                            } else if (!nextKids && colorHex.equals(ProfileAvatarCatalog.DEFAULT_KIDS_COLOR_HEX, ignoreCase = true)) {
                                colorHex = ProfileAvatarCatalog.DEFAULT_ADULT_COLOR_HEX
                            }
                        }
                    )

                    if (isKids) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = s.profileKidsAgeLimitTitle, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                DesktopProfileCompactPill(text = s.profileKidsAge7, selected = kidsMaxAge <= 7, onClick = { kidsMaxAge = 7 })
                                DesktopProfileCompactPill(text = s.profileKidsAge12, selected = kidsMaxAge > 7, onClick = { kidsMaxAge = 12 })
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                KelpIcon(icon = KelpIconType.LOCK, color = Color(0xFF9A9A9A), size = 18.dp)
                                Column {
                                    Text(text = s.profilePinLockTitle, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = if (effectiveHasPin) s.profileProtectedByPin else s.profileNoPin,
                                        color = TvPalette.TextMuted,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                DesktopProfileCompactPill(
                                    text = if (effectiveHasPin) s.profilePinChangeAction else s.profilePinSetAction,
                                    selected = false,
                                    onClick = { showPinSetup = true }
                                )
                                if (effectiveHasPin) {
                                    DesktopProfileCompactPill(
                                        text = s.profilePinRemoveAction,
                                        selected = false,
                                        onClick = {
                                            pinChange = ProfilePinChange.Remove
                                            editorToast = s.profilePinRemovedToast
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // 3. Profile Preferences
                    DesktopProfileSectionHeader(s.profileSectionPreferences)

                    DesktopProfilePillChoiceBlock(
                        title = s.profilePrefLanguageTitle,
                        options = langCycle,
                        selectedValue = prefLang,
                        onSelect = { prefLang = it }
                    )
                    DesktopProfilePillChoiceBlock(
                        title = s.profilePrefAudioTitle,
                        options = audioCycle,
                        selectedValue = prefAudio,
                        onSelect = { prefAudio = it }
                    )
                    DesktopProfilePillChoiceBlock(
                        title = s.profilePrefSubtitlesTitle,
                        options = subCycle,
                        selectedValue = prefSub,
                        onSelect = { prefSub = it }
                    )
                    DesktopProfilePillChoiceBlock(
                        title = s.profilePrefStreamLangTitle,
                        options = streamCycle,
                        selectedValue = prefStreamLang,
                        onSelect = { prefStreamLang = it }
                    )

                    // 4. Add-ons & Data
                    if ((!isEditing && activeAddonCount > 0) || isEditing) {
                        DesktopProfileSectionHeader(s.profileSectionAddonsData)
                    }

                    if (!isEditing && activeAddonCount > 0) {
                        val activeName = if (KelpI18n.isDefaultMainProfileName(activeProfile.name)) {
                            s.profileMainDefault
                        } else activeProfile.name
                        DesktopProfileSwitchRow(
                            title = s.profileCopyAddonsOnCreateTitle,
                            subtitle = s.profileCopyAddonsOnCreateDesc(activeAddonCount, activeName),
                            checked = copyAddonsOnCreate,
                            onToggle = { copyAddonsOnCreate = !copyAddonsOnCreate }
                        )
                    }

                    if (isEditing && otherAddonSources.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(text = s.profileCopyAddonsFromTitle, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                otherAddonSources.forEach { src ->
                                    val srcName = if (KelpI18n.isDefaultMainProfileName(src.name)) s.profileMainDefault else src.name
                                    val cnt = profileStats[src.id]?.addonCount ?: 0
                                    DesktopProfileCompactPill(
                                        text = "$srcName ($cnt)",
                                        icon = KelpIconType.EXTENSION_ADDON,
                                        selected = false,
                                        onClick = {
                                            val copied = controller.copyAddonsToProfile(src.id, existingProfile.id)
                                            editorToast = if (copied > 0) s.profileCopyAddonsDoneToast(copied) else s.profileCopyAddonsNoneToast
                                        }
                                    )
                                }
                            }
                        }
                    }

                    if (isEditing) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            DesktopProfileActionButton(
                                text = s.profileClearDataAction,
                                icon = KelpIconType.REFRESH,
                                onClick = { confirmClearData = true }
                            )
                            if (!isMainProfile && profiles.size > 1) {
                                DesktopProfileActionButton(
                                    text = s.profileDeleteAccount(name),
                                    icon = KelpIconType.TRASH,
                                    onClick = { confirmDelete = true }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }

                // Bottom Save / Cancel bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                ) {
                    DesktopProfileActionButton(
                        text = s.commonCancel,
                        icon = KelpIconType.CLOSE,
                        onClick = onDismiss
                    )
                    DesktopProfileActionButton(
                        text = s.commonSave,
                        icon = KelpIconType.CHECK,
                        emphasized = true,
                        onClick = { saveAndClose() }
                    )
                }
            }
        }

        if (showPinSetup) {
            DesktopProfilePinSetupOverlay(
                onPinCreated = { created ->
                    pinChange = ProfilePinChange.Set(created)
                    showPinSetup = false
                    editorToast = s.profilePinSavedToast
                },
                onDismiss = { showPinSetup = false }
            )
        }

        if (confirmClearData && existingProfile != null) {
            DesktopProfileConfirmOverlay(
                title = s.profileClearDataAction,
                message = s.settingsClearProfileDataConfirmBody(name),
                confirmLabel = s.commonClear,
                onConfirm = {
                    controller.clearProfileData(existingProfile.id)
                    confirmClearData = false
                    editorToast = s.settingsClearProfileDataDoneToast(name)
                },
                onDismiss = { confirmClearData = false }
            )
        }

        if (confirmDelete && existingProfile != null) {
            val st = stats ?: ProfileStatsSummary(existingProfile.id)
            DesktopProfileConfirmOverlay(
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
                        onDeleted(s.profileDeletedToast(name))
                    }
                },
                onDismiss = { confirmDelete = false }
            )
        }
    }
}

@Composable
fun DesktopProfilePinOverlay(
    title: String,
    subtitle: String,
    onVerifyPin: (String) -> PinVerifyResult,
    onSuccess: () -> Unit,
    onDismiss: () -> Unit
) {
    val s = kelpStrings()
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

    DesktopPinKeypadShell(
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
private fun DesktopProfilePinSetupOverlay(
    onPinCreated: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val s = kelpStrings()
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

    DesktopPinKeypadShell(
        title = if (firstPin == null) s.profilePinCreateTitle else s.profilePinConfirmTitle,
        subtitle = s.profilePinLockTitle,
        enteredLength = entered.length,
        errorMessage = errorMsg,
        onDigit = ::appendDigit,
        onBackspace = { if (entered.isNotEmpty()) entered = entered.dropLast(1) },
        onDismiss = onDismiss
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DesktopPinKeypadShell(
    title: String,
    subtitle: String,
    enteredLength: Int,
    errorMessage: String?,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onDismiss: () -> Unit
) {
    val s = kelpStrings()
    val keys = remember {
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "DEL", "0", "CANCEL")
    }
    val boxRequester = remember { FocusRequester() }
    val scrimInteraction = remember { MutableInteractionSource() }
    val cardInteraction = remember { MutableInteractionSource() }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { boxRequester.requestFocus() }
    }

    BackHandler(enabled = true) { onDismiss() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.88f))
            .clickable(interactionSource = scrimInteraction, indication = null, onClick = onDismiss)
            .focusRequester(boxRequester)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val cp = event.utf16CodePoint
                if (cp in '0'.code..'9'.code) {
                    onDigit(cp.toChar())
                    return@onPreviewKeyEvent true
                }
                if (event.key == Key.Backspace) {
                    onBackspace()
                    return@onPreviewKeyEvent true
                }
                false
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(380.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF101010))
                .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
                .clickable(interactionSource = cardInteraction, indication = null, onClick = {})
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            KelpIcon(icon = KelpIconType.LOCK, color = Color.White, size = 24.dp)
            Text(text = title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(text = subtitle, color = TvPalette.TextSecondary, fontSize = 12.sp, textAlign = TextAlign.Center)

            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(vertical = 4.dp)
            ) {
                repeat(ProfilePinSecurity.PIN_LENGTH) { idx ->
                    val filled = idx < enteredLength
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(if (filled) Color.White else Color.Transparent)
                            .border(1.5.dp, if (filled) Color.White else Color.White.copy(alpha = 0.35f), CircleShape)
                    )
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Text(text = errorMessage, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (row in 0 until 4) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (col in 0 until 3) {
                            val token = keys[row * 3 + col]
                            var isActive by remember { mutableStateOf(false) }
                            Surface(
                                onClick = {
                                    when (token) {
                                        "DEL" -> onBackspace()
                                        "CANCEL" -> onDismiss()
                                        else -> onDigit(token[0])
                                    }
                                },
                                shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(8.dp)),
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = Color.White.copy(alpha = 0.08f),
                                    focusedContainerColor = Color.White,
                                    contentColor = Color.White,
                                    focusedContentColor = Color.Black
                                ),
                                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
                                modifier = Modifier
                                    .width(96.dp)
                                    .height(48.dp)
                                    .tvActiveState { isActive = it }
                            ) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = when (token) {
                                            "DEL" -> "⌫"
                                            "CANCEL" -> s.commonCancel
                                            else -> token
                                        },
                                        color = if (isActive) Color.Black else Color.White,
                                        fontSize = if (token == "CANCEL") 12.sp else 18.sp,
                                        fontWeight = FontWeight.Bold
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

@Composable
private fun DesktopProfileConfirmOverlay(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val s = kelpStrings()
    val scrimInteraction = remember { MutableInteractionSource() }
    val cardInteraction = remember { MutableInteractionSource() }

    BackHandler(enabled = true) { onDismiss() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.86f))
            .clickable(interactionSource = scrimInteraction, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(500.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF101010))
                .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
                .clickable(interactionSource = cardInteraction, indication = null, onClick = {})
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KelpIcon(icon = KelpIconType.WARNING, color = Color.White, size = 20.dp)
                Text(text = title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            }
            Text(text = message, color = TvPalette.TextSecondary, fontSize = 13.sp, lineHeight = 19.sp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
            ) {
                DesktopProfileActionButton(text = s.commonCancel, onClick = onDismiss)
                DesktopProfileActionButton(text = confirmLabel, icon = KelpIconType.TRASH, emphasized = true, onClick = onConfirm)
            }
        }
    }
}

@Composable
private fun DesktopProfileSectionHeader(title: String) {
    Text(
        text = title.uppercase(),
        color = TvPalette.TextMuted,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        modifier = Modifier.padding(top = 6.dp)
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DesktopProfileSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: () -> Unit
) {
    var isActive by remember { mutableStateOf(false) }
    ListItem(
        selected = false,
        onClick = onToggle,
        modifier = Modifier
            .fillMaxWidth()
            .tvActiveState { isActive = it },
        colors = ListItemDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.05f),
            focusedContainerColor = Color.White,
            contentColor = Color.White,
            focusedContentColor = Color.Black
        ),
        headlineContent = {
            Text(text = title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        },
        supportingContent = {
            Text(
                text = subtitle,
                color = if (isActive) Color(0xFF333333) else Color(0xFF8E8E8E),
                fontSize = 12.sp
            )
        },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = if (isActive) Color.White else Color.Black,
                    checkedTrackColor = if (isActive) Color.Black else Color.White,
                    uncheckedThumbColor = if (isActive) Color.Black else Color.White,
                    uncheckedTrackColor = if (isActive) Color.Black.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.22f)
                )
            )
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> DesktopProfilePillChoiceBlock(
    title: String,
    options: List<Pair<T, String>>,
    selectedValue: T,
    onSelect: (T) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text = title, color = TvPalette.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { (value, label) ->
                DesktopProfileCompactPill(
                    text = label,
                    selected = value == selectedValue,
                    onClick = { onSelect(value) }
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DesktopProfileCompactPill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    icon: KelpIconType? = null
) {
    var isActive by remember { mutableStateOf(false) }
    val inverted = selected || isActive
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(50)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color.White else Color.White.copy(alpha = 0.08f),
            focusedContainerColor = Color.White,
            contentColor = if (selected) Color.Black else Color.White,
            focusedContentColor = Color.Black
        ),
        border = ClickableSurfaceDefaults.border(
            border = if (selected) Border.None else Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)), RoundedCornerShape(50)),
            focusedBorder = Border.None
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        modifier = Modifier.tvActiveState { isActive = it }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (icon != null) {
                KelpIcon(icon = icon, color = if (inverted) Color.Black else Color.White, size = 13.dp)
            }
            Text(
                text = text,
                color = if (inverted) Color.Black else Color.White,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DesktopProfileActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: KelpIconType? = null,
    emphasized: Boolean = false
) {
    var isActive by remember { mutableStateOf(false) }
    val fg = if (isActive) Color.Black else Color.White
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (emphasized) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.08f),
            focusedContainerColor = Color.White,
            contentColor = Color.White,
            focusedContentColor = Color.Black
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                BorderStroke(1.dp, if (emphasized) Color.White.copy(alpha = 0.34f) else Color.White.copy(alpha = 0.16f)),
                RoundedCornerShape(8.dp)
            ),
            focusedBorder = Border.None
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        modifier = modifier.tvActiveState { isActive = it }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (icon != null) {
                KelpIcon(icon = icon, color = fg, size = 15.dp)
            }
            Text(
                text = text,
                color = fg,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}
