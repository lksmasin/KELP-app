package page.kelp.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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

private data class TvPinChallenge(
    val title: String,
    val subtitle: String,
    val verify: (String) -> PinVerifyResult,
    val onUnlocked: () -> Unit
)

/**
 * Full-screen 10-foot Android TV "Kdo se dívá?" & Profile Manager overlay.
 * Supports startup profile selection, instant switching with PIN verification,
 * edit mode toggle, and creating/editing/deleting profiles inside strictly trapped OS Dialogs.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvProfilePickerScreen(
    controller: KelpAppController,
    initialEditMode: Boolean = false,
    allowDismiss: Boolean = false,
    onDismiss: () -> Unit
) {
    val s = LocalKelpStrings.current
    val profiles by controller.storage.profiles.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val profileStats by controller.profileStatsById.collectAsState()
    val settings by controller.appSettings.collectAsState()

    var isEditMode by remember(initialEditMode) { mutableStateOf(initialEditMode) }
    var editingProfile by remember { mutableStateOf<AppProfile?>(null) }
    var isCreatingNew by remember { mutableStateOf(false) }
    var activePinChallenge by remember { mutableStateOf<TvPinChallenge?>(null) }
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

    val totalCards = profiles.size + 1 // profiles + "Add profile" tile
    val cardRequesters = remember(totalCards) { List(totalCards) { FocusRequester() } }
    val bottomCount = (if (isEditMode) 2 else 1) + (if (allowDismiss) 1 else 0)
    val bottomRequesters = remember(bottomCount) { List(bottomCount) { FocusRequester() } }
    var focusedCardIndex by remember { mutableIntStateOf(-1) }
    var hasBottomFocus by remember { mutableStateOf(false) }

    LaunchedEffect(profiles.size, isCreatingNew, editingProfile == null, activePinChallenge == null) {
        if (!isCreatingNew && editingProfile == null && activePinChallenge == null) {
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
            activePinChallenge = TvPinChallenge(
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
                activePinChallenge = TvPinChallenge(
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
                activePinChallenge = TvPinChallenge(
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
                .padding(horizontal = 56.dp, vertical = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar with brand logo and heading
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KelpBrandLogo(height = 24.dp)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (isEditMode) s.profileManageProfilesTitle else s.profileWhoIsWatching,
                    color = Color.White,
                    fontSize = 30.sp,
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

            // Center horizontal row of profile avatar cards + Add profile card
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.Top
            ) {
                itemsIndexed(profiles, key = { _, p -> "prof_${p.id}" }) { index, profile ->
                    val displayName = if (KelpI18n.isDefaultMainProfileName(profile.name)) s.profileMainDefault else profile.name
                    val isCurrent = profile.id == activeProfile.id
                    val isFocused = focusedCardIndex == index
                    val dimAlpha by animateFloatAsState(
                        targetValue = when {
                            isFocused -> 1.0f
                            focusedCardIndex >= 0 || hasBottomFocus -> 0.48f
                            else -> 0.90f
                        },
                        animationSpec = tween(150),
                        label = "tv_prof_card_alpha"
                    )

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .width(144.dp)
                            .alpha(dimAlpha)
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
                                    border = androidx.compose.foundation.BorderStroke(
                                        1.dp,
                                        if (isCurrent) Color.White.copy(alpha = 0.40f) else Color.White.copy(alpha = 0.14f)
                                    ),
                                    shape = RoundedCornerShape(14.dp)
                                ),
                                focusedBorder = Border(
                                    border = androidx.compose.foundation.BorderStroke(2.5.dp, Color.White),
                                    shape = RoundedCornerShape(14.dp)
                                )
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
                            modifier = Modifier
                                .size(136.dp)
                                .focusRequester(cardRequesters[index])
                                .onFocusChanged { st ->
                                    if (st.isFocused) {
                                        focusedCardIndex = index
                                        hasBottomFocus = false
                                    } else if (focusedCardIndex == index) {
                                        focusedCardIndex = -1
                                    }
                                }
                                .onPreviewKeyEvent { event ->
                                    if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (event.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            if (index > 0) runCatching { cardRequesters[index - 1].requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            if (index < totalCards - 1) runCatching { cardRequesters[index + 1].requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            runCatching { bottomRequesters.firstOrNull()?.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_UP -> true
                                        else -> false
                                    }
                                }
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                KelpProfileAvatar(
                                    profile = profile,
                                    displayName = displayName,
                                    size = 136.dp,
                                    cornerRadius = 14.dp,
                                    showLockBadge = true,
                                    showKidsBadge = true,
                                    kidsBadgeLabel = s.profileKidsBadgeUpper
                                )
                                if (isEditMode) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color.Black.copy(alpha = 0.42f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(CircleShape)
                                                .background(if (isFocused) Color.White else Color.Black.copy(alpha = 0.78f))
                                                .border(1.dp, Color.White.copy(alpha = 0.55f), CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            KelpIcon(
                                                icon = KelpIconType.EDIT,
                                                color = if (isFocused) Color.Black else Color.White,
                                                size = 20.dp
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Text(
                            text = displayName,
                            color = if (isFocused) Color.White else TvPalette.TextSecondary,
                            fontSize = 15.sp,
                            fontWeight = if (isFocused || isCurrent) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        val meta = buildList {
                            if (isCurrent) add(s.commonActive)
                            if (profile.isKids) add(s.profileKidsShort)
                            if (profile.hasPin) add("PIN")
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

                // Add profile tile
                item(key = "add_profile_tile") {
                    val addIndex = profiles.size
                    val isFocused = focusedCardIndex == addIndex
                    val dimAlpha by animateFloatAsState(
                        targetValue = when {
                            isFocused -> 1.0f
                            focusedCardIndex >= 0 || hasBottomFocus -> 0.48f
                            else -> 0.88f
                        },
                        animationSpec = tween(150),
                        label = "tv_prof_add_alpha"
                    )

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .width(144.dp)
                            .alpha(dimAlpha)
                    ) {
                        Surface(
                            onClick = {
                                requestParentalOrRun { isCreatingNew = true }
                            },
                            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(14.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = Color.White.copy(alpha = 0.08f),
                                focusedContainerColor = Color.White
                            ),
                            border = ClickableSurfaceDefaults.border(
                                border = Border(
                                    border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                                    shape = RoundedCornerShape(14.dp)
                                ),
                                focusedBorder = Border.None
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
                            modifier = Modifier
                                .size(136.dp)
                                .focusRequester(cardRequesters[addIndex])
                                .onFocusChanged { st ->
                                    if (st.isFocused) {
                                        focusedCardIndex = addIndex
                                        hasBottomFocus = false
                                    } else if (focusedCardIndex == addIndex) {
                                        focusedCardIndex = -1
                                    }
                                }
                                .onPreviewKeyEvent { event ->
                                    if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (event.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            if (addIndex > 0) runCatching { cardRequesters[addIndex - 1].requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            runCatching { bottomRequesters.firstOrNull()?.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_UP -> true
                                        else -> false
                                    }
                                }
                        ) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                KelpIcon(
                                    icon = KelpIconType.PLUS,
                                    color = if (isFocused) Color.Black else Color.White,
                                    size = 40.dp
                                )
                            }
                        }

                        Text(
                            text = s.profileAddProfile,
                            color = if (isFocused) Color.White else TvPalette.TextSecondary,
                            fontSize = 15.sp,
                            fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            // Bottom action bar: Manage / Done + Startup prompt mode (in edit mode) + Close
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                var btnSlot = 0

                val manageIdx = btnSlot++
                TvProfileActionButton(
                    text = if (isEditMode) s.profileDoneEditing else s.profileManageProfiles,
                    icon = if (isEditMode) KelpIconType.CHECK else KelpIconType.EDIT,
                    onClick = {
                        if (isEditMode) {
                            isEditMode = false
                        } else {
                            requestParentalOrRun { isEditMode = true }
                        }
                    },
                    modifier = Modifier
                        .focusRequester(bottomRequesters[manageIdx])
                        .onFocusChanged { if (it.isFocused) hasBottomFocus = true }
                        .tvProfileHorizontalNav(
                            index = manageIdx,
                            requesters = bottomRequesters,
                            upTarget = cardRequesters.firstOrNull()
                        )
                )

                if (isEditMode) {
                    val promptIdx = btnSlot++
                    val modeLabel = when (settings.profileStartupPromptMode.lowercase()) {
                        PROFILE_STARTUP_PROMPT_ALWAYS -> s.profileStartupPromptAlways
                        PROFILE_STARTUP_PROMPT_NEVER -> s.profileStartupPromptNever
                        else -> s.profileStartupPromptMulti
                    }
                    TvProfileActionButton(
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
                        },
                        modifier = Modifier
                            .focusRequester(bottomRequesters[promptIdx])
                            .onFocusChanged { if (it.isFocused) hasBottomFocus = true }
                            .tvProfileHorizontalNav(
                                index = promptIdx,
                                requesters = bottomRequesters,
                                upTarget = cardRequesters.firstOrNull()
                            )
                    )
                }

                if (allowDismiss) {
                    val closeIdx = btnSlot++
                    TvProfileActionButton(
                        text = s.commonClose,
                        icon = KelpIconType.CLOSE,
                        onClick = onDismiss,
                        modifier = Modifier
                            .focusRequester(bottomRequesters[closeIdx])
                            .onFocusChanged { if (it.isFocused) hasBottomFocus = true }
                            .tvProfileHorizontalNav(
                                index = closeIdx,
                                requesters = bottomRequesters,
                                upTarget = cardRequesters.firstOrNull()
                            )
                    )
                }
            }
        }

        // Subtle status toast
        statusToast?.let { msg ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 24.dp, end = 40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xE6121212))
                    .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(text = msg, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    // Profile Editor Dialog (Create or Edit)
    if (isCreatingNew || editingProfile != null) {
        val target = editingProfile
        TvProfileEditorDialog(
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

    // PIN Gate Dialog
    activePinChallenge?.let { challenge ->
        TvProfilePinDialog(
            title = challenge.title,
            subtitle = challenge.subtitle,
            onVerifyPin = challenge.verify,
            onSuccess = challenge.onUnlocked,
            onDismiss = { activePinChallenge = null }
        )
    }
}

/**
 * Full-featured Android TV Profile Editor inside a native OS `Dialog` (zero focus leak).
 * Left column shows live avatar preview & profile stats; right column has strictly trapped D-pad controls.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvProfileEditorDialog(
    controller: KelpAppController,
    existingProfile: AppProfile?,
    stats: ProfileStatsSummary?,
    onSaved: (String) -> Unit,
    onDeleted: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalKelpStrings.current
    val profiles by controller.storage.profiles.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val profileStats by controller.profileStatsById.collectAsState()
    val isEditing = existingProfile != null
    val isMainProfile = existingProfile?.id == KelpStorageRepository.DEFAULT_PROFILE_ID

    val initialDisplayName = existingProfile?.name?.let {
        if (KelpI18n.isDefaultMainProfileName(it)) s.profileMainDefault else it
    } ?: s.profileDefaultIndexed(profiles.size + 1)

    var name by remember(existingProfile?.id) { mutableStateOf(initialDisplayName) }
    var isKids by remember(existingProfile?.id) { mutableStateOf(existingProfile?.isKids ?: false) }
    var colorHex by remember(existingProfile?.id) {
        mutableStateOf(
            existingProfile?.effectiveAvatarColorHex ?: ProfileAvatarCatalog.DEFAULT_ADULT_COLOR_HEX
        )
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
    var selectedCopySourceIdx by remember { mutableIntStateOf(0) }

    var showNameKeyboard by remember { mutableStateOf(false) }
    var showPinSetupDialog by remember { mutableStateOf(false) }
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

    // Build dynamic list of interactive field keys so FocusRequesters always match 1:1
    val fieldKeys = buildList {
        add("name")
        add("color")
        add("icon")
        add("kids")
        if (isKids) {
            add("kids_age")
        } else {
            add("pin_set")
            if (effectiveHasPin) add("pin_remove")
        }
        add("pref_lang")
        add("pref_audio")
        add("pref_sub")
        add("pref_stream")
        if (!isEditing && activeAddonCount > 0) {
            add("copy_addons_create")
        }
        if (isEditing && otherAddonSources.isNotEmpty()) {
            add("copy_addons_existing")
        }
        if (isEditing) {
            add("clear_data")
            if (!isMainProfile && profiles.size > 1) {
                add("delete_profile")
            }
        }
    }
    val itemRequesters = remember(fieldKeys.size) { List(fieldKeys.size) { FocusRequester() } }
    val footerRequesters = remember { List(2) { FocusRequester() } }

    LaunchedEffect(showNameKeyboard, showPinSetupDialog, confirmClearData, confirmDelete) {
        if (!showNameKeyboard && !showPinSetupDialog && !confirmClearData && !confirmDelete) {
            withFrameNanos { }
            runCatching { itemRequesters.firstOrNull()?.requestFocus() }
        }
    }

    val colorIndex = ProfileAvatarCatalog.colorOptions.indexOfFirst {
        it.hex.equals(colorHex, ignoreCase = true)
    }.coerceAtLeast(0)
    val currentColorOption = ProfileAvatarCatalog.colorOptions[colorIndex]
    val iconIndex = ProfileAvatarCatalog.iconIds.indexOfFirst {
        it.equals(iconId, ignoreCase = true)
    }.coerceAtLeast(0)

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

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.96f))
                .padding(horizontal = 48.dp, vertical = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 920.dp),
                horizontalArrangement = Arrangement.spacedBy(40.dp)
            ) {
                // LEFT: Live avatar preview & profile usage stats
                Column(
                    modifier = Modifier
                        .width(270.dp)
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
                            .background(Color(0xFF101010))
                            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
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
                                .background(Color(0xFF101010))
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

                // RIGHT: Scrollable trapped editor fields + Save / Cancel footer
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        fieldKeys.forEachIndexed { idx, key ->
                            val navMod = Modifier.tvEditorVerticalNav(
                                index = idx,
                                requesters = itemRequesters,
                                downFooter = footerRequesters[0]
                            )
                            when (key) {
                                "name" -> {
                                    item(key = "hdr_id") { TvProfileSectionHeader(s.profileSectionIdentity) }
                                    item(key = key) {
                                        TvProfileEditorRow(
                                            title = s.profileNameLabel,
                                            subtitle = s.onboardingProfileCustomNameHint,
                                            trailingText = name,
                                            icon = KelpIconType.EDIT,
                                            onClick = { showNameKeyboard = true },
                                            modifier = navMod
                                        )
                                    }
                                }
                                "color" -> item(key = key) {
                                    val cycleColor: (Int) -> Unit = { delta ->
                                        val opts = ProfileAvatarCatalog.colorOptions
                                        val next = opts[(colorIndex + delta + opts.size) % opts.size]
                                        colorHex = next.hex
                                    }
                                    TvProfileEditorRow(
                                        title = s.profileAvatarColorLabel,
                                        subtitle = s.profileAvatarColorName(currentColorOption.id),
                                        icon = KelpIconType.PALETTE,
                                        onClick = { cycleColor(1) },
                                        trailingContent = { _ ->
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(18.dp)
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(parseKelpHexColor(colorHex))
                                                        .border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                                                )
                                                Text(
                                                    text = s.profileAvatarColorName(currentColorOption.id),
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            }
                                        },
                                        modifier = Modifier.tvEditorVerticalNav(
                                            index = idx,
                                            requesters = itemRequesters,
                                            downFooter = footerRequesters[0],
                                            onLeft = { cycleColor(-1) },
                                            onRight = { cycleColor(1) }
                                        )
                                    )
                                }
                                "icon" -> item(key = key) {
                                    val cycleIcon: (Int) -> Unit = { delta ->
                                        val opts = ProfileAvatarCatalog.iconIds
                                        iconId = opts[(iconIndex + delta + opts.size) % opts.size]
                                    }
                                    TvProfileEditorRow(
                                        title = s.profileAvatarStyleLabel,
                                        subtitle = s.profileAvatarIconName(iconId),
                                        trailingText = s.profileAvatarIconName(iconId),
                                        icon = KelpIconType.USER_PROFILE,
                                        onClick = { cycleIcon(1) },
                                        modifier = Modifier.tvEditorVerticalNav(
                                            index = idx,
                                            requesters = itemRequesters,
                                            downFooter = footerRequesters[0],
                                            onLeft = { cycleIcon(-1) },
                                            onRight = { cycleIcon(1) }
                                        )
                                    )
                                }
                                "kids" -> {
                                    item(key = "hdr_par") { TvProfileSectionHeader(s.profileSectionParental) }
                                    item(key = key) {
                                        TvProfileSwitchRow(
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
                                            },
                                            modifier = navMod
                                        )
                                    }
                                }
                                "kids_age" -> item(key = key) {
                                    val toggleAge = { kidsMaxAge = if (kidsMaxAge <= 7) 12 else 7 }
                                    TvProfileEditorRow(
                                        title = s.profileKidsAgeLimitTitle,
                                        subtitle = if (kidsMaxAge <= 7) s.profileKidsAge7 else s.profileKidsAge12,
                                        trailingText = if (kidsMaxAge <= 7) "7+" else "12+",
                                        icon = KelpIconType.SHIELD_LEGAL,
                                        onClick = toggleAge,
                                        modifier = Modifier.tvEditorVerticalNav(
                                            index = idx,
                                            requesters = itemRequesters,
                                            downFooter = footerRequesters[0],
                                            onLeft = toggleAge,
                                            onRight = toggleAge
                                        )
                                    )
                                }
                                "pin_set" -> item(key = key) {
                                    TvProfileEditorRow(
                                        title = s.profilePinLockTitle,
                                        subtitle = if (effectiveHasPin) s.profileProtectedByPin else s.profileNoPin,
                                        trailingText = if (effectiveHasPin) s.profilePinChangeAction else s.profilePinSetAction,
                                        icon = KelpIconType.LOCK,
                                        onClick = { showPinSetupDialog = true },
                                        modifier = navMod
                                    )
                                }
                                "pin_remove" -> item(key = key) {
                                    TvProfileEditorRow(
                                        title = s.profilePinRemoveAction,
                                        subtitle = s.profileNoPin,
                                        trailingText = s.commonDelete,
                                        icon = KelpIconType.UNLOCK,
                                        onClick = {
                                            pinChange = ProfilePinChange.Remove
                                            editorToast = s.profilePinRemovedToast
                                        },
                                        modifier = navMod
                                    )
                                }
                                "pref_lang" -> {
                                    item(key = "hdr_pref") { TvProfileSectionHeader(s.profileSectionPreferences) }
                                    item(key = key) {
                                        val curIdx = langCycle.indexOfFirst { it.first == prefLang }.coerceAtLeast(0)
                                        val cycle: (Int) -> Unit = { d ->
                                            prefLang = langCycle[(curIdx + d + langCycle.size) % langCycle.size].first
                                        }
                                        TvProfileEditorRow(
                                            title = s.profilePrefLanguageTitle,
                                            subtitle = langCycle[curIdx].second,
                                            trailingText = langCycle[curIdx].second,
                                            icon = KelpIconType.SETTINGS,
                                            onClick = { cycle(1) },
                                            modifier = Modifier.tvEditorVerticalNav(idx, itemRequesters, footerRequesters[0], { cycle(-1) }, { cycle(1) })
                                        )
                                    }
                                }
                                "pref_audio" -> item(key = key) {
                                    val curIdx = audioCycle.indexOfFirst { it.first == prefAudio }.coerceAtLeast(0)
                                    val cycle: (Int) -> Unit = { d ->
                                        prefAudio = audioCycle[(curIdx + d + audioCycle.size) % audioCycle.size].first
                                    }
                                    TvProfileEditorRow(
                                        title = s.profilePrefAudioTitle,
                                        subtitle = audioCycle[curIdx].second,
                                        trailingText = audioCycle[curIdx].second,
                                        icon = KelpIconType.AUDIO_WAVE,
                                        onClick = { cycle(1) },
                                        modifier = Modifier.tvEditorVerticalNav(idx, itemRequesters, footerRequesters[0], { cycle(-1) }, { cycle(1) })
                                    )
                                }
                                "pref_sub" -> item(key = key) {
                                    val curIdx = subCycle.indexOfFirst { it.first == prefSub }.coerceAtLeast(0)
                                    val cycle: (Int) -> Unit = { d ->
                                        prefSub = subCycle[(curIdx + d + subCycle.size) % subCycle.size].first
                                    }
                                    TvProfileEditorRow(
                                        title = s.profilePrefSubtitlesTitle,
                                        subtitle = subCycle[curIdx].second,
                                        trailingText = subCycle[curIdx].second,
                                        icon = KelpIconType.SUBTITLES,
                                        onClick = { cycle(1) },
                                        modifier = Modifier.tvEditorVerticalNav(idx, itemRequesters, footerRequesters[0], { cycle(-1) }, { cycle(1) })
                                    )
                                }
                                "pref_stream" -> item(key = key) {
                                    val curIdx = streamCycle.indexOfFirst { it.first == prefStreamLang }.coerceAtLeast(0)
                                    val cycle: (Int) -> Unit = { d ->
                                        prefStreamLang = streamCycle[(curIdx + d + streamCycle.size) % streamCycle.size].first
                                    }
                                    TvProfileEditorRow(
                                        title = s.profilePrefStreamLangTitle,
                                        subtitle = streamCycle[curIdx].second,
                                        trailingText = streamCycle[curIdx].second,
                                        icon = KelpIconType.FILTER,
                                        onClick = { cycle(1) },
                                        modifier = Modifier.tvEditorVerticalNav(idx, itemRequesters, footerRequesters[0], { cycle(-1) }, { cycle(1) })
                                    )
                                }
                                "copy_addons_create" -> {
                                    item(key = "hdr_addons_new") { TvProfileSectionHeader(s.profileSectionAddonsData) }
                                    item(key = key) {
                                        val activeName = if (KelpI18n.isDefaultMainProfileName(activeProfile.name)) {
                                            s.profileMainDefault
                                        } else activeProfile.name
                                        TvProfileSwitchRow(
                                            title = s.profileCopyAddonsOnCreateTitle,
                                            subtitle = s.profileCopyAddonsOnCreateDesc(activeAddonCount, activeName),
                                            checked = copyAddonsOnCreate,
                                            onToggle = { copyAddonsOnCreate = !copyAddonsOnCreate },
                                            modifier = navMod
                                        )
                                    }
                                }
                                "copy_addons_existing" -> {
                                    item(key = "hdr_addons_ed") { TvProfileSectionHeader(s.profileSectionAddonsData) }
                                    item(key = key) {
                                        val src = otherAddonSources[selectedCopySourceIdx.coerceIn(0, otherAddonSources.lastIndex)]
                                        val srcName = if (KelpI18n.isDefaultMainProfileName(src.name)) s.profileMainDefault else src.name
                                        val srcCount = profileStats[src.id]?.addonCount ?: 0
                                        val cycleSrc: (Int) -> Unit = { d ->
                                            selectedCopySourceIdx = (selectedCopySourceIdx + d + otherAddonSources.size) % otherAddonSources.size
                                        }
                                        TvProfileEditorRow(
                                            title = s.profileCopyAddonsFromTitle,
                                            subtitle = s.profileCopyAddonsFromDesc(srcName, srcCount),
                                            trailingText = s.profileCopyAction,
                                            icon = KelpIconType.EXTENSION_ADDON,
                                            onClick = {
                                                val copied = controller.copyAddonsToProfile(src.id, existingProfile!!.id)
                                                editorToast = if (copied > 0) {
                                                    s.profileCopyAddonsDoneToast(copied)
                                                } else {
                                                    s.profileCopyAddonsNoneToast
                                                }
                                            },
                                            modifier = Modifier.tvEditorVerticalNav(idx, itemRequesters, footerRequesters[0], { cycleSrc(-1) }, { cycleSrc(1) })
                                        )
                                    }
                                }
                                "clear_data" -> {
                                    if (otherAddonSources.isEmpty()) {
                                        item(key = "hdr_data_only") { TvProfileSectionHeader(s.profileSectionAddonsData) }
                                    }
                                    item(key = key) {
                                        TvProfileEditorRow(
                                            title = s.profileClearDataAction,
                                            subtitle = s.profileClearDataDesc,
                                            trailingText = s.commonClear,
                                            icon = KelpIconType.REFRESH,
                                            onClick = { confirmClearData = true },
                                            modifier = navMod
                                        )
                                    }
                                }
                                "delete_profile" -> item(key = key) {
                                    TvProfileEditorRow(
                                        title = s.profileDeleteAccount(name),
                                        subtitle = s.profileDeleteAccountDesc,
                                        trailingText = s.commonDelete,
                                        icon = KelpIconType.TRASH,
                                        onClick = { confirmDelete = true },
                                        modifier = navMod
                                    )
                                }
                            }
                        }
                    }

                    // Bottom Save / Cancel bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                    ) {
                        TvProfileActionButton(
                            text = s.commonSave,
                            icon = KelpIconType.CHECK,
                            emphasized = true,
                            onClick = { saveAndClose() },
                            modifier = Modifier
                                .focusRequester(footerRequesters[0])
                                .tvProfileHorizontalNav(0, footerRequesters, upTarget = itemRequesters.lastOrNull())
                        )
                        TvProfileActionButton(
                            text = s.commonCancel,
                            icon = KelpIconType.CLOSE,
                            onClick = onDismiss,
                            modifier = Modifier
                                .focusRequester(footerRequesters[1])
                                .tvProfileHorizontalNav(1, footerRequesters, upTarget = itemRequesters.lastOrNull())
                        )
                    }
                }
            }
        }

        if (showNameKeyboard) {
            TvProfileNameInputDialog(
                initialValue = name,
                onConfirm = { newVal ->
                    name = newVal
                    showNameKeyboard = false
                },
                onDismiss = { showNameKeyboard = false }
            )
        }

        if (showPinSetupDialog) {
            TvProfilePinSetupDialog(
                onPinCreated = { createdPin ->
                    pinChange = ProfilePinChange.Set(createdPin)
                    showPinSetupDialog = false
                    editorToast = s.profilePinSavedToast
                },
                onDismiss = { showPinSetupDialog = false }
            )
        }

        if (confirmClearData && existingProfile != null) {
            TvProfileConfirmDialog(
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
            TvProfileConfirmDialog(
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

/**
 * Native OS Dialog for 4-digit PIN entry with trapped 3x4 D-pad keypad and HW numeric key support.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvProfilePinDialog(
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

    TvPinKeypadDialogShell(
        title = title,
        subtitle = subtitle,
        enteredLength = entered.length,
        errorMessage = errorMsg,
        onDigit = ::appendDigit,
        onBackspace = {
            if (entered.isNotEmpty()) entered = entered.dropLast(1)
        },
        onDismiss = onDismiss
    )
}

@Composable
private fun TvProfilePinSetupDialog(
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

    TvPinKeypadDialogShell(
        title = if (firstPin == null) s.profilePinCreateTitle else s.profilePinConfirmTitle,
        subtitle = s.profilePinLockTitle,
        enteredLength = entered.length,
        errorMessage = errorMsg,
        onDigit = ::appendDigit,
        onBackspace = {
            if (entered.isNotEmpty()) entered = entered.dropLast(1)
        },
        onDismiss = onDismiss
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvPinKeypadDialogShell(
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
        listOf(
            "1", "2", "3",
            "4", "5", "6",
            "7", "8", "9",
            "DEL", "0", "CANCEL"
        )
    }
    val requesters = remember { List(keys.size) { FocusRequester() } }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { requesters[4].requestFocus() } // center '5'
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.90f))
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
                    .border(1.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(14.dp))
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                KelpIcon(icon = KelpIconType.LOCK, color = Color.White, size = 24.dp)
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = subtitle,
                    color = TvPalette.TextSecondary,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )

                // 4 PIN dots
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
                                .border(
                                    1.5.dp,
                                    if (filled) Color.White else Color.White.copy(alpha = 0.35f),
                                    CircleShape
                                )
                        )
                    }
                }

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                }

                // 3x4 keypad grid
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (row in 0 until 4) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (col in 0 until 3) {
                                val index = row * 3 + col
                                val token = keys[index]
                                var isFocused by remember { mutableStateOf(false) }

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
                                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
                                    modifier = Modifier
                                        .width(96.dp)
                                        .height(48.dp)
                                        .focusRequester(requesters[index])
                                        .onFocusChanged { isFocused = it.isFocused }
                                        .onPreviewKeyEvent { event ->
                                            if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                            when (event.nativeKeyEvent.keyCode) {
                                                KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                    if (col > 0) runCatching { requesters[index - 1].requestFocus() }
                                                    true
                                                }
                                                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                    if (col < 2) runCatching { requesters[index + 1].requestFocus() }
                                                    true
                                                }
                                                KeyEvent.KEYCODE_DPAD_UP -> {
                                                    if (row > 0) runCatching { requesters[index - 3].requestFocus() }
                                                    true
                                                }
                                                KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                    if (row < 3) runCatching { requesters[index + 3].requestFocus() }
                                                    true
                                                }
                                                else -> false
                                            }
                                        }
                                ) {
                                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = when (token) {
                                                "DEL" -> "⌫"
                                                "CANCEL" -> s.commonCancel
                                                else -> token
                                            },
                                            color = if (isFocused) Color.Black else Color.White,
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
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvProfileNameInputDialog(
    initialValue: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalKelpStrings.current
    var text by remember(initialValue) { mutableStateOf(initialValue) }
    var isUpper by remember { mutableStateOf(true) }
    val presets = remember(s) { OnboardingCatalogData.localizedProfileNamePresets(s) }
    val presetRequesters = remember(presets.size) { List(presets.size) { FocusRequester() } }
    val chars = remember {
        listOf(
            "a", "b", "c", "d", "e", "f", "g", "h", "i",
            "j", "k", "l", "m", "n", "o", "p", "q", "r",
            "s", "t", "u", "v", "w", "x", "y", "z", "0",
            "1", "2", "3", "4", "5", "6", "7", "8", "9"
        )
    }
    val keyRequesters = remember { List(chars.size) { FocusRequester() } }
    val actionRequesters = remember { List(5) { FocusRequester() } } // Shift, Space, Backspace, Save, Cancel

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { keyRequesters.first().requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.88f))
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    if (event.key == Key.Backspace) {
                        if (text.isNotEmpty()) text = text.dropLast(1)
                        return@onPreviewKeyEvent true
                    }
                    if (event.key == Key.Enter) {
                        if (text.trim().isNotEmpty()) onConfirm(text.trim())
                        return@onPreviewKeyEvent true
                    }
                    val cp = event.utf16CodePoint
                    if (cp >= 32 && cp != 127 && text.length < 28) {
                        text += cp.toChar()
                        return@onPreviewKeyEvent true
                    }
                    false
                },
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(620.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF101010))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = s.profileNameLabel,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )

                // Input preview box
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF1A1A1A))
                        .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = if (text.isEmpty()) s.profileNamePlaceholder else "$text|",
                        color = if (text.isEmpty()) TvPalette.TextMuted else Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Quick presets row
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.forEachIndexed { idx, preset ->
                        var isFocused by remember { mutableStateOf(false) }
                        Surface(
                            onClick = { text = preset },
                            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(50)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = Color.White.copy(alpha = 0.08f),
                                focusedContainerColor = Color.White,
                                contentColor = Color.White,
                                focusedContentColor = Color.Black
                            ),
                            modifier = Modifier
                                .focusRequester(presetRequesters[idx])
                                .onFocusChanged { isFocused = it.isFocused }
                                .onPreviewKeyEvent { ev ->
                                    if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            if (idx > 0) runCatching { presetRequesters[idx - 1].requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            if (idx < presets.lastIndex) runCatching { presetRequesters[idx + 1].requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            runCatching { keyRequesters.first().requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_UP -> true
                                        else -> false
                                    }
                                }
                        ) {
                            Text(
                                text = preset,
                                color = if (isFocused) Color.Black else Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                // 9x4 character grid
                val cols = 9
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (r in 0 until 4) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            for (c in 0 until cols) {
                                val index = r * cols + c
                                val ch = if (isUpper) chars[index].uppercase() else chars[index]
                                var isFocused by remember { mutableStateOf(false) }
                                Surface(
                                    onClick = {
                                        if (text.length < 28) {
                                            text += ch
                                            if (isUpper) isUpper = false
                                        }
                                    },
                                    shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(6.dp)),
                                    colors = ClickableSurfaceDefaults.colors(
                                        containerColor = Color.White.copy(alpha = 0.08f),
                                        focusedContainerColor = Color.White,
                                        contentColor = Color.White,
                                        focusedContentColor = Color.Black
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                        .focusRequester(keyRequesters[index])
                                        .onFocusChanged { isFocused = it.isFocused }
                                        .onPreviewKeyEvent { ev ->
                                            if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                            when (ev.nativeKeyEvent.keyCode) {
                                                KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                    if (c > 0) runCatching { keyRequesters[index - 1].requestFocus() }
                                                    true
                                                }
                                                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                    if (c < cols - 1) runCatching { keyRequesters[index + 1].requestFocus() }
                                                    true
                                                }
                                                KeyEvent.KEYCODE_DPAD_UP -> {
                                                    if (r > 0) {
                                                        runCatching { keyRequesters[index - cols].requestFocus() }
                                                    } else {
                                                        runCatching { presetRequesters.firstOrNull()?.requestFocus() }
                                                    }
                                                    true
                                                }
                                                KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                    if (r < 3) {
                                                        runCatching { keyRequesters[index + cols].requestFocus() }
                                                    } else {
                                                        runCatching { actionRequesters[3].requestFocus() }
                                                    }
                                                    true
                                                }
                                                else -> false
                                            }
                                        }
                                ) {
                                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = ch,
                                            color = if (isFocused) Color.Black else Color.White,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom keyboard action bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val actions = listOf(
                        Triple(if (isUpper) "abc" else "ABC", false) { isUpper = !isUpper },
                        Triple(s.keyboardSpace, false) { if (text.length < 28) text += " " },
                        Triple("⌫", false) { if (text.isNotEmpty()) text = text.dropLast(1) },
                        Triple(s.commonSave, true) { if (text.trim().isNotEmpty()) onConfirm(text.trim()) },
                        Triple(s.commonCancel, false) { onDismiss() }
                    )
                    actions.forEachIndexed { idx, (label, isPrimary, onAct) ->
                        TvProfileActionButton(
                            text = label,
                            emphasized = isPrimary,
                            onClick = onAct,
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(actionRequesters[idx])
                                .tvProfileHorizontalNav(idx, actionRequesters, upTarget = keyRequesters[27])
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvProfileConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalKelpStrings.current
    val requesters = remember { List(2) { FocusRequester() } }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { requesters[1].requestFocus() } // default focus on Cancel for safety
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.88f)),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(500.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF101010))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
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
                Text(
                    text = message,
                    color = TvPalette.TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                ) {
                    TvProfileActionButton(
                        text = confirmLabel,
                        icon = KelpIconType.TRASH,
                        onClick = onConfirm,
                        modifier = Modifier
                            .focusRequester(requesters[0])
                            .tvProfileHorizontalNav(0, requesters)
                    )
                    TvProfileActionButton(
                        text = s.commonCancel,
                        emphasized = true,
                        onClick = onDismiss,
                        modifier = Modifier
                            .focusRequester(requesters[1])
                            .tvProfileHorizontalNav(1, requesters)
                    )
                }
            }
        }
    }
}

@Composable
private fun TvProfileSectionHeader(title: String) {
    Text(
        text = title.uppercase(),
        color = TvPalette.TextMuted,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        modifier = Modifier.padding(top = 10.dp, bottom = 4.dp, start = 12.dp)
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvProfileEditorRow(
    title: String,
    subtitle: String,
    icon: KelpIconType,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingText: String? = null,
    trailingContent: (@Composable (Boolean) -> Unit)? = null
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
        scale = ListItemDefaults.scale(focusedScale = 1.0f),
        leadingContent = {
            KelpIcon(
                icon = icon,
                color = if (isFocused) Color.Black else Color(0xFF9A9A9A),
                size = 18.dp
            )
        },
        headlineContent = {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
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
            if (trailingContent != null) {
                trailingContent(isFocused)
            } else if (!trailingText.isNullOrBlank()) {
                Text(
                    text = trailingText,
                    color = if (isFocused) Color.Black else Color(0xFFD0D0D0),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvProfileSwitchRow(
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
        scale = ListItemDefaults.scale(focusedScale = 1.0f),
        headlineContent = {
            Text(text = title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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
            Switch(
                checked = checked,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = if (isFocused) Color.White else Color.Black,
                    checkedTrackColor = if (isFocused) Color.Black else Color.White,
                    uncheckedThumbColor = if (isFocused) Color.Black else Color.White,
                    uncheckedTrackColor = if (isFocused) Color.Black.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.22f)
                )
            )
        }
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvProfileActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: KelpIconType? = null,
    emphasized: Boolean = false
) {
    var isFocused by remember { mutableStateOf(false) }
    val contentColor = when {
        isFocused -> Color.Black
        emphasized -> Color.White
        else -> Color.White
    }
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
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (emphasized) Color.White.copy(alpha = 0.34f) else Color.White.copy(alpha = 0.16f)
                ),
                shape = RoundedCornerShape(8.dp)
            ),
            focusedBorder = Border.None
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        modifier = modifier.onFocusChanged { isFocused = it.isFocused }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            if (icon != null) {
                KelpIcon(icon = icon, color = contentColor, size = 15.dp)
            }
            Text(
                text = text,
                color = contentColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun Modifier.tvEditorVerticalNav(
    index: Int,
    requesters: List<FocusRequester>,
    downFooter: FocusRequester,
    onLeft: (() -> Unit)? = null,
    onRight: (() -> Unit)? = null
): Modifier = this
    .then(if (index in requesters.indices) Modifier.focusRequester(requesters[index]) else Modifier)
    .onPreviewKeyEvent { event ->
        if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
        when (event.nativeKeyEvent.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (index > 0) runCatching { requesters[index - 1].requestFocus() }
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (index < requesters.lastIndex) {
                    runCatching { requesters[index + 1].requestFocus() }
                } else {
                    runCatching { downFooter.requestFocus() }
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                onLeft?.invoke()
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                onRight?.invoke()
                true
            }
            else -> false
        }
    }

private fun Modifier.tvProfileHorizontalNav(
    index: Int,
    requesters: List<FocusRequester>,
    upTarget: FocusRequester? = null
): Modifier = this.onPreviewKeyEvent { event ->
    if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
    when (event.nativeKeyEvent.keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT -> {
            if (index > 0) runCatching { requesters[index - 1].requestFocus() }
            true
        }
        KeyEvent.KEYCODE_DPAD_RIGHT -> {
            if (index < requesters.lastIndex) runCatching { requesters[index + 1].requestFocus() }
            true
        }
        KeyEvent.KEYCODE_DPAD_UP -> {
            upTarget?.let { runCatching { it.requestFocus() } }
            true
        }
        KeyEvent.KEYCODE_DPAD_DOWN -> true
        else -> false
    }
}
