package page.kelp.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.DrawerValue
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.FilterChipDefaults
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.ModalNavigationDrawer
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Tab
import androidx.tv.material3.TabDefaults
import androidx.tv.material3.TabRow
import androidx.tv.material3.TabRowDefaults
import androidx.tv.material3.Text
import androidx.tv.material3.darkColorScheme
import androidx.tv.material3.rememberDrawerState
import io.ktor.client.HttpClient
import page.kelp.core.model.AppProfile
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.UpNextItem
import page.kelp.ui.KelpAsyncImage
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType

/**
 * Pure black Android TV palette following the Netflix TV reference layout.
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
enum class TvSectionTab(val label: String, val isIconOnly: Boolean = false) {
    SEARCH("Hledat", isIconOnly = true),
    HOME("Domů"),
    MOVIES("Filmy"),
    SERIES("Seriály"),
    LIVE_TV("TV"),
    LIBRARY("Knihovna"),
    SETTINGS("Nastavení")
}

/**
 * Provides the [FocusRequester] of the currently active tab in the top navigation bar,
 * so pressing D-pad Up from content rows always focuses the current tab instead of the profile icon.
 */
val LocalTvActiveTabFocusRequester = compositionLocalOf<FocusRequester?> { null }

/**
 * Provides the [FocusRequester] for the primary entry widget of the current screen content,
 * so pressing D-pad Down from ANY tab in the top navigation bar deterministically focuses the content below.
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
 * Android TV Scaffold with:
 * - Left-aligned profile avatar icon (hovering/focusing it opens the side navigation drawer
 *   with Account Switching, Settings, and About Application).
 * - Center-aligned native `androidx.tv.material3.TabRow` with Search magnifying glass,
 *   Domů, Filmy, Seriály, TV, Knihovna.
 * - Right-aligned minimal application icon (red K monogram).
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
                    // LEFT: Profile Icon (never steals initial focus; opened by pressing Left from SEARCH tab or clicking)
                    Surface(
                        onClick = { openSideMenu() },
                        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(6.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = Color.Transparent,
                            focusedContainerColor = TvPalette.PillActive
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
                                    runCatching { contentEntryFocusRequester.requestFocus() }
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
                                        text = tab.label,
                                        fontSize = 15.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }

                    // RIGHT: Only the App Icon (monogram K, matching the red N in the reference image)
                    Text(
                        text = "K",
                        color = TvPalette.Crimson,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Black,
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
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(340.dp)
                        .background(Color(0xFF0A0A0A))
                        .padding(horizontal = 24.dp, vertical = 32.dp)
                        .focusProperties {
                            canFocus = isSideMenuOpen && !showAccountManagerModal && !showAboutModal
                        },
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Active account header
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
                                text = activeProfile?.name ?: "Hlavní profil",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (activeProfile?.isKids == true) "Dětský účet" else "Aktivní účet",
                                style = MaterialTheme.typography.bodySmall,
                                color = TvPalette.TextSecondary
                            )
                        }
                    }

                    // 1. PŘEPÍNÁNÍ ÚČTU (Account Switcher)
                    Text(
                        text = "Přepnout účet",
                        style = MaterialTheme.typography.labelMedium,
                        color = TvPalette.TextMuted,
                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                    )

                    profiles.forEachIndexed { idx, profile ->
                        val isCurrent = profile.id == activeProfile?.id
                        var isItemFocused by remember { mutableStateOf(false) }

                        ListItem(
                            selected = isCurrent,
                            onClick = {
                                onSelectProfile(profile.id)
                                closeSideMenu(returnFocusToTopBar = true)
                            },
                            modifier = Modifier
                                .onFocusChanged { isItemFocused = it.isFocused }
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
                                    text = profile.name,
                                    fontWeight = if (isCurrent || isItemFocused) FontWeight.SemiBold else FontWeight.Normal
                                )
                            },
                            supportingContent = if (profile.isKids) {
                                { Text(text = "Dětský profil", fontSize = 11.sp) }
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
                            .onFocusChanged { isManageFocused = it.isFocused }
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
                            Text(text = "Spravovat účty")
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
                            .onFocusChanged { isSettingsFocused = it.isFocused }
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
                                text = "Nastavení",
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
                            .onFocusChanged { isAboutFocused = it.isFocused }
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
                                text = "O aplikaci",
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
            }
        }

        // Full-screen Android TV Account Switcher & Profile Manager Modal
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

        // Clean Android TV "O aplikaci" Modal
        if (showAboutModal) {
            TvAboutAppModal(
                activeProfileName = activeProfile?.name ?: "Hlavní profil",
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
    val rows = remember(profiles, activeProfile) {
        buildList {
            profiles.forEach { profile ->
                val isCurrent = profile.id == activeProfile?.id
                add(
                    TvAccountActionRow(
                        key = "select_${profile.id}",
                        title = profile.name,
                        subtitle = if (profile.isKids) "Dětský účet" else "Standardní účet",
                        trailing = if (isCurrent) "Aktivní" else "Přepnout",
                        isSelected = isCurrent,
                        icon = KelpIconType.USER_PROFILE,
                        onClick = { onSelectProfile(profile.id) }
                    )
                )
                if (profiles.size > 1 && !isCurrent) {
                    add(
                        TvAccountActionRow(
                            key = "delete_${profile.id}",
                            title = "Smazat účet '${profile.name}'",
                            subtitle = "Trvale odstraní tento účet a jeho historii",
                            trailing = "Smazat",
                            icon = KelpIconType.TRASH,
                            onClick = { onDeleteProfile(profile.id) }
                        )
                    )
                }
            }
            add(
                TvAccountActionRow(
                    key = "create_standard",
                    title = "Vytvořit nový účet",
                    subtitle = "Přidá samostatný profil s vlastní historií sledování",
                    trailing = "Přidat",
                    icon = KelpIconType.PLUS,
                    onClick = { onCreateProfile("Profil ${profiles.size + 1}", false) }
                )
            )
            add(
                TvAccountActionRow(
                    key = "create_kids",
                    title = "Vytvořit dětský účet",
                    subtitle = "Přidá profil určený pro dětské diváky",
                    trailing = "Přidat",
                    icon = KelpIconType.PLUS,
                    onClick = { onCreateProfile("Děti ${profiles.size + 1}", true) }
                )
            )
            add(
                TvAccountActionRow(
                    key = "close_modal",
                    title = "Zavřít správu účtů",
                    subtitle = "Návrat na předchozí obrazovku",
                    trailing = "Zpět",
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
                .padding(vertical = 36.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Správa účtů",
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
                        .onFocusChanged { isFocused = it.isFocused }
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
                .padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "O aplikaci KELP TV",
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.SemiBold
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(TvPalette.Divider)
            )

            TvAboutInfoRow(label = "Verze", value = "2.0.0 (Android TV)")
            TvAboutInfoRow(label = "Aktivní účet", value = activeProfileName)
            TvAboutInfoRow(label = "Přehrávač", value = "AndroidX Media3 ExoPlayer (SurfaceView + AFR)")
            TvAboutInfoRow(label = "Rozhraní", value = "AndroidX TV Material 3")
            TvAboutInfoRow(label = "Nainstalované doplňky", value = "$installedAddonsCount")

            Text(
                text = "KELP je neutrální přehrávač médií. Aplikace neobsahuje ani neposkytuje žádný vlastní audiovizuální obsah; veškeré zdroje si uživatel připojuje prostřednictvím externích manifestů doplňků.",
                color = TvPalette.TextMuted,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )

            ListItem(
                selected = false,
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { isCloseFocused = it.isFocused }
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
                        text = "Zavřít",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            )
        }
    }
}

/**
 * Traps D-Pad Up/Down/Left/Right navigation strictly inside a vertical list of [FocusRequester]s.
 * Pressing Up at index 0 or Down at the last index is consumed (`true`) so focus can NEVER leak
 * into background layers or disappear.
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
 * Image loader wrapper for Android TV posters and clear-art logos.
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

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvActionButton(
    text: String,
    iconType: KelpIconType? = null,
    isPrimary: Boolean = true,
    containerColor: Color = if (isPrimary) Color.White else TvPalette.PillActive,
    contentColor: Color = if (isPrimary) Color.Black else Color.White,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null
) {
    val baseModifier = if (focusRequester != null) {
        modifier.focusRequester(focusRequester)
    } else {
        modifier
    }

    Button(
        onClick = onClick,
        modifier = baseModifier,
        colors = ButtonDefaults.colors(
            containerColor = containerColor,
            contentColor = contentColor,
            focusedContainerColor = if (isPrimary) Color.White else Color(0xFF3A3A3A),
            focusedContentColor = contentColor
        )
    ) {
        if (iconType != null) {
            KelpIcon(
                icon = iconType,
                color = contentColor,
                size = 18.dp
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvSecondaryButton(
    text: String,
    iconType: KelpIconType? = null,
    isHighlighted: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier
    ) {
        if (iconType != null) {
            KelpIcon(
                icon = iconType,
                color = if (isHighlighted) TvPalette.Crimson else Color.White,
                size = 16.dp
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            fontWeight = if (isHighlighted) FontWeight.Bold else FontWeight.Medium,
            fontSize = 13.sp
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvSpecPill(
    text: String,
    color: Color = TvPalette.TextPrimary,
    bgColor: Color = TvPalette.SurfaceElevated
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bgColor)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvFilterChipWidget(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        colors = FilterChipDefaults.colors(
            containerColor = TvPalette.SurfaceCard,
            focusedContainerColor = Color.White,
            selectedContainerColor = TvPalette.PillActive,
            focusedSelectedContainerColor = Color.White,
            contentColor = TvPalette.TextSecondary,
            focusedContentColor = Color.Black,
            selectedContentColor = Color.White,
            focusedSelectedContentColor = Color.Black
        )
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

/**
 * Standard vertical poster card (`2:3`) with zero labels/text.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvPosterCard(
    item: MediaSummary,
    httpClient: HttpClient,
    onClick: () -> Unit,
    onFocused: () -> Unit = {},
    modifier: Modifier = Modifier,
    width: Dp = 148.dp,
    height: Dp = 220.dp
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = TvPalette.SurfaceCard,
            focusedContainerColor = TvPalette.SurfaceCard
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(
                border = BorderStroke(2.dp, Color.White),
                shape = RoundedCornerShape(8.dp)
            )
        ),
        modifier = modifier
            .width(width)
            .height(height)
            .onFocusChanged { state ->
                if (state.isFocused) onFocused()
            }
    ) {
        TvAsyncPoster(
            url = item.posterUrl ?: item.backdropUrl,
            contentDescription = null,
            httpClient = httpClient,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvWideContinueCard(
    item: UpNextItem,
    httpClient: HttpClient,
    onClick: () -> Unit,
    onFocused: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = TvPalette.SurfaceCard,
            focusedContainerColor = TvPalette.SurfaceCard
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(
                border = BorderStroke(2.dp, Color.White),
                shape = RoundedCornerShape(8.dp)
            )
        ),
        modifier = modifier
            .width(320.dp)
            .height(180.dp)
            .onFocusChanged { state ->
                if (state.isFocused) onFocused()
            }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            TvAsyncPoster(
                url = item.posterUrl,
                contentDescription = item.title,
                httpClient = httpClient,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomStart)
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = item.title,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
