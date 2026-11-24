package page.kelp.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.ktor.client.HttpClient
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.KelpStrings
import page.kelp.core.i18n.kelpStrings
import page.kelp.core.model.AppProfile
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.UpNextItem
import page.kelp.ui.KelpAppIcon
import page.kelp.ui.KelpAsyncImage
import page.kelp.ui.KelpBrandLogo
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType

/**
 * Pure black TV palette following the Netflix TV reference layout.
 */
object TvPalette {
    val Background = Color(0xFF000000)
    val BackgroundElevated = Color(0xFF121212)
    val Surface = Color(0xFF181818)
    val SurfaceCard = Color(0xFF181818)
    val SurfaceElevated = Color(0xFF202020)
    val SurfaceFocused = Color(0xFF242424)
    val Crimson = Color(0xFFE50914)
    val CrimsonBright = Color(0xFFFF1F2D)
    val CrimsonGlow = Color(0x44E50914)
    val MatchGreen = Color(0xFF46D369)
    val Gold = Color(0xFFF5C518)
    val Gold4K = Color(0xFFF5C518)
    val CyanHdr = Color(0xFF00E5FF)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFB3B3B3)
    val TextMuted = Color(0xFF757575)
    val Divider = Color(0xFF282828)
    val CardBorder = Color(0xFF282828)
    val BorderFocused = Color(0xFFE50914)
    val BadgeBg = Color(0xFF282828)
    val PillActive = Color(0xFF282828)
    val Scrim = Color(0xCC000000)
}

/**
 * Top navigation tabs matching the user's specification:
 * Centered: Search icon (Lupa), Domů, Filmy, Seriály, TV, Knihovna.
 */
enum class TvSectionTab(val isIconOnly: Boolean = false) {
    SEARCH(isIconOnly = true),
    HOME,
    MOVIES,
    SERIES,
    LIVE_TV,
    LIBRARY,
    SETTINGS;

    fun localizedLabel(s: KelpStrings = KelpI18n.current): String = when (this) {
        SEARCH -> s.navSearch
        HOME -> s.navHome
        MOVIES -> s.navMovies
        SERIES -> s.navSeries
        LIVE_TV -> s.navLiveTv
        LIBRARY -> s.navLibrary
        SETTINGS -> s.settingsTitle
    }

    val label: String
        get() = localizedLabel()
}

/**
 * Provides the [FocusRequester] of the currently active tab in the top navigation bar,
 * so pressing Up from content rows always focuses the current tab instead of the profile icon.
 */
val LocalTvActiveTabFocusRequester = compositionLocalOf<FocusRequester?> { null }

/**
 * Provides the [FocusRequester] for the primary entry widget of the current screen content,
 * so pressing Down from ANY tab in the top navigation bar deterministically focuses the content below.
 */
val LocalTvContentEntryFocusRequester = compositionLocalOf<FocusRequester?> { null }

/**
 * Indicates whether the top navigation [TabRow] currently holds focus.
 */
val LocalTvIsTopBarFocused = compositionLocalOf { false }

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun KelpTvTheme(content: @Composable () -> Unit) {
    val scheme = remember {
        darkColorScheme(
            primary = TvPalette.Crimson,
            onPrimary = Color.White,
            primaryContainer = TvPalette.PillActive,
            onPrimaryContainer = Color.White,
            secondary = Color.White,
            onSecondary = Color.Black,
            background = TvPalette.Background,
            onBackground = TvPalette.TextPrimary,
            surface = TvPalette.SurfaceCard,
            onSurface = TvPalette.TextPrimary,
            surfaceVariant = TvPalette.PillActive,
            onSurfaceVariant = TvPalette.TextSecondary
        )
    }

    MaterialTheme(
        colorScheme = scheme,
        content = content
    )
}

/**
 * Desktop TV Scaffold with full Mouse + Keyboard support:
 * - Left-aligned profile avatar icon (clicking it with mouse or pressing Left from SEARCH tab opens the side navigation drawer
 *   with Account Switching, Settings, and About Application).
 * - Center-aligned `TabRow` with Search magnifying glass, Domů, Filmy, Seriály, TV, Knihovna.
 * - Right-aligned official KELP brand logo (`KelpBrandLogo`).
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun TvChromeScaffold(
    activeTab: TvSectionTab,
    onSelectTab: (TvSectionTab) -> Unit,
    activeProfile: AppProfile?,
    profiles: List<AppProfile> = emptyList(),
    onSelectProfile: (String) -> Unit = {},
    onCreateProfile: (name: String, isKids: Boolean) -> Unit = { _, _ -> },
    onDeleteProfile: (String) -> Unit = {},
    onOpenProfiles: () -> Unit = {},
    onOpenSettings: () -> Unit = { onSelectTab(TvSectionTab.SETTINGS) },
    installedAddonsCount: Int = 0,
    isForegroundActive: Boolean = true,
    isMediaCenterMode: Boolean = false,
    onToggleMediaCenterMode: () -> Unit = {},
    content: @Composable () -> Unit
) {
    val s = kelpStrings()
    var isSideMenuOpen by remember { mutableStateOf(false) }
    var showAccountManagerModal by remember { mutableStateOf(false) }
    var showAboutModal by remember { mutableStateOf(false) }

    val visibleTabs = remember {
        listOf(
            TvSectionTab.SEARCH,
            TvSectionTab.HOME,
            TvSectionTab.MOVIES,
            TvSectionTab.SERIES,
            TvSectionTab.LIVE_TV,
            TvSectionTab.LIBRARY
        )
    }
    val selectedIndex = visibleTabs.indexOf(activeTab).coerceAtLeast(0)
    val tabFocusRequesters = remember { List(visibleTabs.size) { FocusRequester() } }
    val contentEntryFocusRequester = remember { FocusRequester() }
    val drawerItemCount = profiles.size + 3
    val drawerItemRequesters = remember(drawerItemCount) { List(drawerItemCount) { FocusRequester() } }
    var isTopTabRowFocused by remember { mutableStateOf(false) }
    var doesChromeHaveFocus by remember { mutableStateOf(false) }
    val activeTabFocusRequester = tabFocusRequesters.getOrNull(selectedIndex)
    val isAnyOverlayOpen = isSideMenuOpen || showAccountManagerModal || showAboutModal
    var wasOverlayOpen by remember { mutableStateOf(false) }

    fun restoreMainFocus() {
        val focusedContent = runCatching {
            contentEntryFocusRequester.requestFocus()
            true
        }.getOrDefault(false)
        if (!focusedContent) {
            runCatching { activeTabFocusRequester?.requestFocus() }
        }
    }

    fun openSideMenu() {
        isSideMenuOpen = true
    }

    fun closeSideMenu(returnFocusToTopBar: Boolean = true) {
        isSideMenuOpen = false
        if (returnFocusToTopBar) {
            restoreMainFocus()
        }
    }

    LaunchedEffect(isSideMenuOpen, drawerItemRequesters) {
        if (isSideMenuOpen) {
            withFrameNanos { }
            runCatching { drawerItemRequesters.firstOrNull()?.requestFocus() }
        }
    }

    LaunchedEffect(isAnyOverlayOpen) {
        if (isAnyOverlayOpen) {
            wasOverlayOpen = true
        } else if (wasOverlayOpen) {
            wasOverlayOpen = false
            withFrameNanos { }
            restoreMainFocus()
        }
    }

    LaunchedEffect(isForegroundActive, activeTab) {
        if (isForegroundActive && !isAnyOverlayOpen) {
            for (attempt in 0 until 5) {
                withFrameNanos { }
                if (!doesChromeHaveFocus) {
                    restoreMainFocus()
                } else {
                    break
                }
            }
        }
    }

    LaunchedEffect(selectedIndex) {
        if (isTopTabRowFocused && !isAnyOverlayOpen && selectedIndex in tabFocusRequesters.indices) {
            runCatching { tabFocusRequesters[selectedIndex].requestFocus() }
        }
    }

    BackHandler(enabled = isAnyOverlayOpen) {
        when {
            showAboutModal -> showAboutModal = false
            showAccountManagerModal -> showAccountManagerModal = false
            isSideMenuOpen -> closeSideMenu(returnFocusToTopBar = true)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(TvPalette.Background)
                .onFocusChanged { state ->
                    doesChromeHaveFocus = state.hasFocus
                }
                .onPreviewKeyEvent { event ->
                    if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN && isForegroundActive && !isAnyOverlayOpen && !doesChromeHaveFocus) {
                        when (event.nativeKeyEvent.keyCode) {
                            KeyEvent.KEYCODE_DPAD_UP,
                            KeyEvent.KEYCODE_DPAD_DOWN,
                            KeyEvent.KEYCODE_DPAD_LEFT,
                            KeyEvent.KEYCODE_DPAD_RIGHT,
                            KeyEvent.KEYCODE_DPAD_CENTER,
                            KeyEvent.KEYCODE_ENTER -> {
                                restoreMainFocus()
                                true
                            }
                            else -> false
                        }
                    } else {
                        false
                    }
                }
                .focusProperties {
                    canFocus = isForegroundActive && !isAnyOverlayOpen
                }
        ) {
            // Top Navigation Bar (hidden on dedicated Settings screen so Up in Settings never switches tabs)
            if (activeTab != TvSectionTab.SETTINGS) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 48.dp, vertical = 22.dp)
                ) {
                    // LEFT: Profile Icon (never steals initial keyboard focus; opened by pressing Left from SEARCH tab or clicking with Mouse)
                    Surface(
                        onClick = { openSideMenu() },
                        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(6.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = Color.Transparent,
                            focusedContainerColor = TvPalette.PillActive,
                            focusedContentColor = Color.White
                        ),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .focusProperties {
                                canFocus = false
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TvProfileAvatarSquare(
                                size = 28.dp,
                                backgroundColor = if (activeProfile?.isKids == true) TvPalette.MatchGreen else TvPalette.Crimson
                            )
                            Text(
                                text = "▾",
                                color = TvPalette.TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }

                    // CENTER: Search icon (lupa), Domů, Filmy, Seriály, TV, Knihovna
                    TabRow(
                        selectedTabIndex = selectedIndex,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .onFocusChanged { state ->
                                isTopTabRowFocused = state.hasFocus
                            },
                        indicator = { tabPositions, doesTabRowHaveFocus ->
                            if (selectedIndex in tabPositions.indices) {
                                TabRowDefaults.PillIndicator(
                                    currentTabPosition = tabPositions[selectedIndex],
                                    doesTabRowHaveFocus = doesTabRowHaveFocus,
                                    activeColor = TvPalette.PillActive,
                                    inactiveColor = TvPalette.PillActive
                                )
                            }
                        }
                    ) {
                        visibleTabs.forEachIndexed { index, tab ->
                            val isSelected = index == selectedIndex
                            Tab(
                                selected = isSelected,
                                onFocus = {
                                    if (activeTab != tab) {
                                        onSelectTab(tab)
                                    }
                                },
                                onClick = {
                                    onSelectTab(tab)
                                    if (DesktopInputMode.isKeyboard) {
                                        runCatching { contentEntryFocusRequester.requestFocus() }
                                    }
                                },
                                modifier = Modifier
                                    .focusRequester(tabFocusRequesters[index])
                                    .focusProperties {
                                        canFocus = (isTopTabRowFocused || isSelected) && !isAnyOverlayOpen
                                        down = contentEntryFocusRequester
                                    }
                                    .onPreviewKeyEvent { event ->
                                        if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                            when (event.nativeKeyEvent.keyCode) {
                                                KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                    runCatching { contentEntryFocusRequester.requestFocus() }
                                                    true
                                                }
                                                KeyEvent.KEYCODE_DPAD_UP -> {
                                                    true
                                                }
                                                KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                    if (index == 0) {
                                                        openSideMenu()
                                                    } else {
                                                        runCatching { tabFocusRequesters[index - 1].requestFocus() }
                                                    }
                                                    true
                                                }
                                                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                    if (index < visibleTabs.lastIndex) {
                                                        runCatching { tabFocusRequesters[index + 1].requestFocus() }
                                                    }
                                                    true
                                                }
                                                else -> false
                                            }
                                        } else {
                                            false
                                        }
                                    },
                                colors = TabDefaults.pillIndicatorTabColors(
                                    contentColor = TvPalette.TextSecondary,
                                    selectedContentColor = Color.White,
                                    focusedContentColor = Color.White,
                                    focusedSelectedContentColor = Color.White
                                )
                            ) {
                                if (tab.isIconOnly) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        KelpIcon(
                                            icon = KelpIconType.SEARCH,
                                            color = if (isSelected) Color.White else TvPalette.TextPrimary,
                                            size = 18.dp
                                        )
                                    }
                                } else {
                                    Text(
                                        text = tab.localizedLabel(s),
                                        fontSize = 15.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }

                    // RIGHT: Official KELP Brand Logo
                    KelpBrandLogo(
                        height = 26.dp,
                        modifier = Modifier.align(Alignment.CenterEnd)
                    )
                }
            }

            // Main Screen Content
            CompositionLocalProvider(
                LocalTvActiveTabFocusRequester provides if (activeTab == TvSectionTab.SETTINGS) null else activeTabFocusRequester,
                LocalTvContentEntryFocusRequester provides contentEntryFocusRequester,
                LocalTvIsTopBarFocused provides isTopTabRowFocused
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    content()
                }
            }
        }

        // Side Navigation Menu Overlay (only mounted when explicitly opened)
        if (isSideMenuOpen) {
            val manageIdx = profiles.size
            val settingsIdx = profiles.size + 1
            val aboutIdx = profiles.size + 2
            val scrimInteraction = remember { MutableInteractionSource() }
            val drawerInteraction = remember { MutableInteractionSource() }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.94f),
                                Color.Black.copy(alpha = 0.65f),
                                Color.Transparent
                            )
                        )
                    )
                    .clickable(
                        interactionSource = scrimInteraction,
                        indication = null,
                        onClick = { closeSideMenu(returnFocusToTopBar = true) }
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(340.dp)
                        .background(Color(0xFF0A0A0A))
                        .clickable(
                            interactionSource = drawerInteraction,
                            indication = null,
                            onClick = { /* consume clicks inside drawer */ }
                        )
                        .padding(horizontal = 24.dp, vertical = 32.dp)
                        .focusProperties {
                            canFocus = isSideMenuOpen && !showAccountManagerModal && !showAboutModal
                        },
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Active account header
                    val activeProfileDisplayName = activeProfile?.name?.let {
                        if (KelpI18n.isDefaultMainProfileName(it)) s.profileMainDefault else it
                    } ?: s.profileMainDefault
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.padding(bottom = 12.dp)
                    ) {
                        TvProfileAvatarSquare(
                            size = 36.dp,
                            backgroundColor = Color(0xFF282828)
                        )
                        Column {
                            Text(
                                text = activeProfileDisplayName,
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (activeProfile?.isKids == true) s.profileKidsAccount else s.profileActiveAccount,
                                style = MaterialTheme.typography.bodySmall,
                                color = TvPalette.TextSecondary
                            )
                        }
                    }

                    // Scrollable middle navigation items (keeps footer pinned on compact/scaled tablet screens)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .desktopVerticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                    // 1. PŘEPÍNÁNÍ ÚČTU (Account Switcher)
                    Text(
                        text = s.profileSwitchAccount,
                        style = MaterialTheme.typography.labelMedium,
                        color = TvPalette.TextMuted,
                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                    )

                    profiles.forEachIndexed { idx, profile ->
                        val isCurrent = profile.id == activeProfile?.id
                        var isItemFocused by remember { mutableStateOf(false) }
                        val displayName = if (KelpI18n.isDefaultMainProfileName(profile.name)) s.profileMainDefault else profile.name

                        ListItem(
                            selected = isCurrent,
                            onClick = {
                                onSelectProfile(profile.id)
                                closeSideMenu(returnFocusToTopBar = true)
                            },
                            modifier = Modifier
                                .tvActiveState { isItemFocused = it }
                                .tvTrappedVerticalNavigation(
                                    index = idx,
                                    requesters = drawerItemRequesters,
                                    onRight = { closeSideMenu(returnFocusToTopBar = true) }
                                ),
                            leadingContent = {
                                KelpIcon(
                                    icon = KelpIconType.USER_PROFILE,
                                    color = if (isItemFocused) Color.Black else if (isCurrent) Color.White else TvPalette.TextSecondary,
                                    size = 18.dp
                                )
                            },
                            headlineContent = {
                                Text(
                                    text = displayName,
                                    fontWeight = if (isCurrent || isItemFocused) FontWeight.SemiBold else FontWeight.Normal
                                )
                            },
                            supportingContent = if (profile.isKids) {
                                { Text(text = s.profileKidsProfile, fontSize = 11.sp) }
                            } else null,
                            trailingContent = {
                                if (isCurrent) {
                                    KelpIcon(
                                        icon = KelpIconType.CHECK,
                                        color = if (isItemFocused) Color.Black else Color.White,
                                        size = 16.dp
                                    )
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
                            )
                        )
                    }

                    // Správa účtů / Přidat účet
                    var isManageFocused by remember { mutableStateOf(false) }
                    ListItem(
                        selected = false,
                        onClick = {
                            closeSideMenu(returnFocusToTopBar = false)
                            showAccountManagerModal = true
                        },
                        modifier = Modifier
                            .tvActiveState { isManageFocused = it }
                            .tvTrappedVerticalNavigation(
                                index = manageIdx,
                                requesters = drawerItemRequesters,
                                onRight = { closeSideMenu(returnFocusToTopBar = true) }
                            ),
                        leadingContent = {
                            KelpIcon(
                                icon = KelpIconType.PLUS,
                                color = if (isManageFocused) Color.Black else TvPalette.TextSecondary,
                                size = 18.dp
                            )
                        },
                        headlineContent = {
                            Text(text = s.profileManageAccounts)
                        },
                        colors = ListItemDefaults.colors(
                            containerColor = Color.Transparent,
                            focusedContainerColor = Color.White,
                            contentColor = TvPalette.TextSecondary,
                            focusedContentColor = Color.Black
                        )
                    )

                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(TvPalette.Divider)
                    )
                    Spacer(modifier = Modifier.height(4.dp))

                    // 2. NASTAVENÍ
                    var isSettingsFocused by remember { mutableStateOf(false) }
                    ListItem(
                        selected = activeTab == TvSectionTab.SETTINGS,
                        onClick = {
                            closeSideMenu(returnFocusToTopBar = false)
                            onOpenSettings()
                        },
                        modifier = Modifier
                            .tvActiveState { isSettingsFocused = it }
                            .tvTrappedVerticalNavigation(
                                index = settingsIdx,
                                requesters = drawerItemRequesters,
                                onRight = { closeSideMenu(returnFocusToTopBar = true) }
                            ),
                        leadingContent = {
                            KelpIcon(
                                icon = KelpIconType.SETTINGS,
                                color = if (isSettingsFocused) Color.Black else TvPalette.TextSecondary,
                                size = 20.dp
                            )
                        },
                        headlineContent = {
                            Text(
                                text = s.settingsTitle,
                                fontWeight = FontWeight.Medium
                            )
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
                        )
                    )

                    // 3. O APLIKACI
                    var isAboutFocused by remember { mutableStateOf(false) }
                    ListItem(
                        selected = showAboutModal,
                        onClick = {
                            closeSideMenu(returnFocusToTopBar = false)
                            showAboutModal = true
                        },
                        modifier = Modifier
                            .tvActiveState { isAboutFocused = it }
                            .tvTrappedVerticalNavigation(
                                index = aboutIdx,
                                requesters = drawerItemRequesters,
                                onRight = { closeSideMenu(returnFocusToTopBar = true) }
                            ),
                        leadingContent = {
                            KelpIcon(
                                icon = KelpIconType.INFO,
                                color = if (isAboutFocused) Color.Black else TvPalette.TextSecondary,
                                size = 20.dp
                            )
                        },
                        headlineContent = {
                            Text(
                                text = s.aboutTitle,
                                fontWeight = FontWeight.Medium
                            )
                        },
                        colors = ListItemDefaults.colors(
                            containerColor = Color.Transparent,
                            focusedContainerColor = Color.White,
                            contentColor = Color.White,
                            focusedContentColor = Color.Black
                        )
                    )
                    }

                    // Subtle non-focusable brand footer at the bottom of the drawer
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp, start = 4.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        KelpBrandLogo(
                            height = 18.dp,
                            alpha = 0.85f
                        )
                        Text(
                            text = "v2.0.0",
                            color = TvPalette.TextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        // Full-screen Account Switcher & Profile Manager Modal
        if (showAccountManagerModal) {
            TvAccountManagerModal(
                profiles = profiles,
                activeProfile = activeProfile,
                onSelectProfile = { profileId ->
                    onSelectProfile(profileId)
                    showAccountManagerModal = false
                    runCatching { activeTabFocusRequester?.requestFocus() }
                },
                onCreateProfile = { name, isKids ->
                    onCreateProfile(name, isKids)
                },
                onDeleteProfile = { profileId ->
                    onDeleteProfile(profileId)
                },
                onDismiss = {
                    showAccountManagerModal = false
                    runCatching { activeTabFocusRequester?.requestFocus() }
                }
            )
        }

        // Clean "O aplikaci" Modal
        if (showAboutModal) {
            val activeName = activeProfile?.name?.let {
                if (KelpI18n.isDefaultMainProfileName(it)) s.profileMainDefault else it
            } ?: s.profileMainDefault
            TvAboutAppModal(
                activeProfileName = activeName,
                installedAddonsCount = installedAddonsCount,
                onDismiss = {
                    showAboutModal = false
                    runCatching { activeTabFocusRequester?.requestFocus() }
                }
            )
        }
    }
}

private data class TvAccountActionRow(
    val key: String,
    val title: String,
    val subtitle: String,
    val trailing: String,
    val isSelected: Boolean = false,
    val icon: KelpIconType,
    val onClick: () -> Unit
)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvAccountManagerModal(
    profiles: List<AppProfile>,
    activeProfile: AppProfile?,
    onSelectProfile: (String) -> Unit,
    onCreateProfile: (name: String, isKids: Boolean) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val s = kelpStrings()
    val rows = remember(profiles, activeProfile, s) {
        buildList {
            profiles.forEach { profile ->
                val isCurrent = profile.id == activeProfile?.id
                val profileName = if (KelpI18n.isDefaultMainProfileName(profile.name)) s.profileMainDefault else profile.name
                add(
                    TvAccountActionRow(
                        key = "select_${profile.id}",
                        title = profileName,
                        subtitle = if (profile.isKids) s.profileKidsAccount else s.profileStandardAccount,
                        trailing = if (isCurrent) s.commonActive else s.profileSwitchBtn,
                        isSelected = isCurrent,
                        icon = KelpIconType.USER_PROFILE,
                        onClick = { onSelectProfile(profile.id) }
                    )
                )
                if (profiles.size > 1 && !isCurrent) {
                    add(
                        TvAccountActionRow(
                            key = "delete_${profile.id}",
                            title = s.profileDeleteAccount(profileName),
                            subtitle = s.profileDeleteAccountDesc,
                            trailing = s.commonDelete,
                            icon = KelpIconType.TRASH,
                            onClick = { onDeleteProfile(profile.id) }
                        )
                    )
                }
            }
            add(
                TvAccountActionRow(
                    key = "create_standard",
                    title = s.profileCreateNewAccount,
                    subtitle = s.profileCreateNewAccountDesc,
                    trailing = s.commonAdd,
                    icon = KelpIconType.PLUS,
                    onClick = { onCreateProfile(s.profileDefaultIndexed(profiles.size + 1), false) }
                )
            )
            add(
                TvAccountActionRow(
                    key = "create_kids",
                    title = s.profileCreateKidsAccount,
                    subtitle = s.profileCreateKidsAccountDesc,
                    trailing = s.commonAdd,
                    icon = KelpIconType.PLUS,
                    onClick = { onCreateProfile(s.profileKidsIndexed(profiles.size + 1), true) }
                )
            )
            add(
                TvAccountActionRow(
                    key = "close_modal",
                    title = s.profileCloseManageAccounts,
                    subtitle = s.commonReturnPrevious,
                    trailing = s.commonBack,
                    icon = KelpIconType.CLOSE,
                    onClick = onDismiss
                )
            )
        }
    }

    val requesters = remember(rows.size) { List(rows.size) { FocusRequester() } }

    LaunchedEffect(rows.size) {
        withFrameNanos { }
        runCatching { requesters.firstOrNull()?.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.96f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(560.dp)
                .desktopVerticalScroll(rememberScrollState())
                .padding(vertical = 36.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = s.profileManageAccountsTitle,
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 8.dp)
            )

            rows.forEachIndexed { idx, row ->
                var isFocused by remember { mutableStateOf(false) }

                ListItem(
                    selected = row.isSelected,
                    onClick = row.onClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvActiveState { isFocused = it }
                        .tvTrappedVerticalNavigation(
                            index = idx,
                            requesters = requesters
                        ),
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
                            icon = row.icon,
                            color = if (isFocused) Color.Black else Color(0xFF8E8E8E),
                            size = 18.dp
                        )
                    },
                    headlineContent = {
                        Text(
                            text = row.title,
                            fontSize = 15.sp,
                            fontWeight = if (isFocused || row.isSelected) FontWeight.SemiBold else FontWeight.Medium
                        )
                    },
                    supportingContent = {
                        Text(
                            text = row.subtitle,
                            color = if (isFocused) Color(0xFF333333) else Color(0xFF8E8E8E),
                            fontSize = 12.sp
                        )
                    },
                    trailingContent = {
                        Text(
                            text = row.trailing,
                            color = if (isFocused) Color.Black else Color(0xFFB8B8B8),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvAboutAppModal(
    activeProfileName: String,
    installedAddonsCount: Int,
    onDismiss: () -> Unit
) {
    val s = kelpStrings()
    val closeFocusRequester = remember { FocusRequester() }
    val singleRequesterList = remember { listOf(closeFocusRequester) }
    var isCloseFocused by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { closeFocusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.96f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(560.dp)
                .desktopVerticalScroll(rememberScrollState())
                .padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                KelpAppIcon(
                    size = 56.dp,
                    cornerRadius = 14.dp
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "KELP",
                        color = Color.White,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Black
                    )
                    Text(
                        text = s.brandTagline,
                        color = TvPalette.TextSecondary,
                        fontSize = 13.sp
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(TvPalette.Divider)
            )

            TvAboutInfoRow(label = s.aboutVersionLabel, value = "2.0.0 (Desktop)")
            TvAboutInfoRow(label = s.profileActiveAccount, value = activeProfileName)
            TvAboutInfoRow(label = s.aboutPlayerLabel, value = "libmpv (JNA FFI) / Compose Desktop")
            TvAboutInfoRow(label = s.aboutUiLabel, value = s.aboutDesktopUiValue)
            TvAboutInfoRow(label = s.aboutInstalledAddonsLabel, value = "$installedAddonsCount")

            Text(
                text = s.aboutNeutralDisclaimer,
                color = TvPalette.TextMuted,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )

            ListItem(
                selected = false,
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .tvActiveState { isCloseFocused = it }
                    .tvTrappedVerticalNavigation(
                        index = 0,
                        requesters = singleRequesterList
                    ),
                colors = ListItemDefaults.colors(
                    containerColor = Color(0xFF1A1A1A),
                    focusedContainerColor = Color.White,
                    contentColor = Color.White,
                    focusedContentColor = Color.Black
                ),
                leadingContent = {
                    KelpIcon(
                        icon = KelpIconType.CLOSE,
                        color = if (isCloseFocused) Color.Black else Color.White,
                        size = 18.dp
                    )
                },
                headlineContent = {
                    Text(
                        text = s.commonClose,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            )
        }
    }
}

/**
 * Traps Up/Down/Left/Right navigation strictly inside a vertical list of [FocusRequester]s.
 */
private fun Modifier.tvTrappedVerticalNavigation(
    index: Int,
    requesters: List<FocusRequester>,
    onLeft: (() -> Unit)? = null,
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
                    onLeft?.invoke()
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

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvAboutInfoRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = TvPalette.TextSecondary,
            fontSize = 14.sp
        )
        Text(
            text = value,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun TvProfileAvatarSquare(
    size: Dp = 28.dp,
    backgroundColor: Color = TvPalette.Crimson
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(4.dp))
            .background(backgroundColor),
        contentAlignment = Alignment.Center
    ) {
        KelpIcon(
            icon = KelpIconType.USER_PROFILE,
            color = Color.White,
            size = size * 0.65f
        )
    }
}

/**
 * Image loader wrapper for posters and clear-art logos.
 */
@Composable
fun TvAsyncPoster(
    url: String?,
    httpClient: HttpClient,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    titleFallback: String = "",
    contentScale: ContentScale = ContentScale.Crop
) {
    val fallbackText = titleFallback.ifBlank { contentDescription.orEmpty() }
    KelpAsyncImage(
        url = url,
        contentDescription = contentDescription,
        httpClient = httpClient,
        modifier = modifier,
        contentScale = contentScale,
        fallbackContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(TvPalette.SurfaceCard),
                contentAlignment = Alignment.Center
            ) {
                if (fallbackText.isNotBlank()) {
                    Text(
                        text = fallbackText,
                        color = TvPalette.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
    )
}
