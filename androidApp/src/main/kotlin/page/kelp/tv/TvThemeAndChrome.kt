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
    isMediaCenterMode: Boolean = false,
    onToggleMediaCenterMode: () -> Unit = {},
    content: @Composable () -> Unit
) {
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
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
    val profileFocusRequester = remember { FocusRequester() }
    val drawerFirstItemFocusRequester = remember { FocusRequester() }
    var isTopTabRowFocused by remember { mutableStateOf(false) }
    val activeTabFocusRequester = tabFocusRequesters.getOrNull(selectedIndex)

    fun openSideMenu() {
        isSideMenuOpen = true
        drawerState.setValue(DrawerValue.Open)
    }

    fun closeSideMenu(returnFocusToTopBar: Boolean = true) {
        isSideMenuOpen = false
        drawerState.setValue(DrawerValue.Closed)
        if (returnFocusToTopBar) {
            runCatching { activeTabFocusRequester?.requestFocus() }
        }
    }

    LaunchedEffect(isSideMenuOpen) {
        if (isSideMenuOpen) {
            withFrameNanos { }
            runCatching { drawerFirstItemFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(selectedIndex) {
        if (isTopTabRowFocused && !isSideMenuOpen && selectedIndex in tabFocusRequesters.indices) {
            runCatching { tabFocusRequesters[selectedIndex].requestFocus() }
        }
    }

    BackHandler(enabled = isSideMenuOpen || showAccountManagerModal || showAboutModal) {
        when {
            showAboutModal -> showAboutModal = false
            showAccountManagerModal -> showAccountManagerModal = false
            isSideMenuOpen -> closeSideMenu(returnFocusToTopBar = true)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            scrimBrush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Black.copy(alpha = 0.94f),
                    Color.Black.copy(alpha = 0.65f),
                    Color.Transparent
                )
            ),
            drawerContent = { drawerValue ->
                if (drawerValue == DrawerValue.Open) {
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(340.dp)
                            .background(TvPalette.BackgroundElevated)
                            .padding(horizontal = 24.dp, vertical = 32.dp)
                            .onPreviewKeyEvent { event ->
                                if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                                    event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                                ) {
                                    closeSideMenu(returnFocusToTopBar = true)
                                    true
                                } else {
                                    false
                                }
                            },
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Active account header
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.padding(bottom = 12.dp)
                        ) {
                            TvProfileAvatarSquare(
                                size = 40.dp,
                                backgroundColor = if (activeProfile?.isKids == true) TvPalette.MatchGreen else TvPalette.Crimson
                            )
                            Column {
                                Text(
                                    text = activeProfile?.name ?: "Hlavní profil",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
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
                            val itemModifier = if (idx == 0) {
                                Modifier.focusRequester(drawerFirstItemFocusRequester)
                            } else {
                                Modifier
                            }

                            ListItem(
                                selected = isCurrent,
                                onClick = {
                                    onSelectProfile(profile.id)
                                    closeSideMenu(returnFocusToTopBar = true)
                                },
                                modifier = itemModifier,
                                leadingContent = {
                                    TvProfileAvatarSquare(
                                        size = 24.dp,
                                        backgroundColor = when {
                                            profile.isKids -> TvPalette.MatchGreen
                                            isCurrent -> TvPalette.Crimson
                                            else -> Color(0xFF3A3A3A)
                                        }
                                    )
                                },
                                headlineContent = {
                                    Text(
                                        text = profile.name,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                supportingContent = if (profile.isKids) {
                                    { Text(text = "Dětský profil", fontSize = 11.sp) }
                                } else null,
                                trailingContent = {
                                    if (isCurrent) {
                                        KelpIcon(
                                            icon = KelpIconType.CHECK,
                                            color = TvPalette.Crimson,
                                            size = 16.dp
                                        )
                                    }
                                },
                                colors = ListItemDefaults.colors(
                                    containerColor = Color.Transparent,
                                    focusedContainerColor = Color.White,
                                    selectedContainerColor = TvPalette.PillActive,
                                    contentColor = Color.White,
                                    focusedContentColor = Color.Black,
                                    selectedContentColor = Color.White,
                                    focusedSelectedContentColor = Color.Black
                                )
                            )
                        }

                        // Správa účtů / Přidat účet
                        ListItem(
                            selected = false,
                            onClick = {
                                closeSideMenu(returnFocusToTopBar = false)
                                showAccountManagerModal = true
                            },
                            modifier = if (profiles.isEmpty()) {
                                Modifier.focusRequester(drawerFirstItemFocusRequester)
                            } else {
                                Modifier
                            },
                            leadingContent = {
                                KelpIcon(
                                    icon = KelpIconType.PLUS,
                                    color = TvPalette.TextSecondary,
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

                        Spacer(modifier = Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(TvPalette.Divider)
                        )
                        Spacer(modifier = Modifier.height(6.dp))

                        // 2. NASTAVENÍ
                        ListItem(
                            selected = activeTab == TvSectionTab.SETTINGS,
                            onClick = {
                                closeSideMenu(returnFocusToTopBar = false)
                                onOpenSettings()
                            },
                            leadingContent = {
                                KelpIcon(
                                    icon = KelpIconType.SETTINGS,
                                    color = TvPalette.TextSecondary,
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
                                selectedContainerColor = TvPalette.PillActive,
                                contentColor = Color.White,
                                focusedContentColor = Color.Black
                            )
                        )

                        // 3. O APLIKACI
                        ListItem(
                            selected = showAboutModal,
                            onClick = {
                                closeSideMenu(returnFocusToTopBar = false)
                                showAboutModal = true
                            },
                            leadingContent = {
                                KelpIcon(
                                    icon = KelpIconType.INFO,
                                    color = TvPalette.TextSecondary,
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
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(TvPalette.Background)
            ) {
                // Top Navigation Bar matching /home/masin/Stažené/netflix-ui-predloha.webp
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 48.dp, vertical = 22.dp)
                ) {
                    // LEFT: Profile Icon (only reachable by pressing Left from the top TabRow)
                    Surface(
                        onClick = { openSideMenu() },
                        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(6.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = Color.Transparent,
                            focusedContainerColor = TvPalette.PillActive
                        ),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .focusRequester(profileFocusRequester)
                            .focusProperties {
                                canFocus = isTopTabRowFocused && !isSideMenuOpen
                                if (activeTabFocusRequester != null) {
                                    right = activeTabFocusRequester
                                }
                            }
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused && !isSideMenuOpen) {
                                    openSideMenu()
                                }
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
                                onClick = { onSelectTab(tab) },
                                modifier = Modifier
                                    .focusRequester(tabFocusRequesters[index])
                                    .focusProperties {
                                        if (index == 0) {
                                            left = profileFocusRequester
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

                // Main Screen Content
                CompositionLocalProvider(LocalTvActiveTabFocusRequester provides activeTabFocusRequester) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        content()
                    }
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
    val firstProfileFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { firstProfileFocusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.92f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(28.dp),
            modifier = Modifier.padding(48.dp)
        ) {
            Text(
                text = "Kdo se dívá?",
                color = Color.White,
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold
            )

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                itemsIndexed(
                    items = profiles,
                    key = { _, p -> "acc_modal_${p.id}" }
                ) { idx, profile ->
                    val isCurrent = profile.id == activeProfile?.id
                    val cardModifier = if (idx == 0) {
                        Modifier.focusRequester(firstProfileFocusRequester)
                    } else {
                        Modifier
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            onClick = { onSelectProfile(profile.id) },
                            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(10.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = TvPalette.SurfaceCard,
                                focusedContainerColor = TvPalette.SurfaceFocused
                            ),
                            border = ClickableSurfaceDefaults.border(
                                border = if (isCurrent) {
                                    Border(
                                        border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.5f)),
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                } else {
                                    Border.None
                                },
                                focusedBorder = Border(
                                    border = BorderStroke(2.5.dp, Color.White),
                                    shape = RoundedCornerShape(10.dp)
                                )
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
                            modifier = cardModifier
                                .width(148.dp)
                                .height(148.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(if (profile.isKids) TvPalette.MatchGreen else TvPalette.Crimson),
                                contentAlignment = Alignment.Center
                            ) {
                                KelpIcon(
                                    icon = KelpIconType.USER_PROFILE,
                                    color = Color.White,
                                    size = 64.dp
                                )
                            }
                        }

                        Text(
                            text = profile.name,
                            color = if (isCurrent) Color.White else TvPalette.TextSecondary,
                            fontSize = 16.sp,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium
                        )

                        if (profiles.size > 1 && !isCurrent) {
                            TvSecondaryButton(
                                text = "Smazat",
                                iconType = KelpIconType.TRASH,
                                onClick = { onDeleteProfile(profile.id) }
                            )
                        }
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TvActionButton(
                    text = "Nový profil",
                    iconType = KelpIconType.PLUS,
                    isPrimary = false,
                    onClick = {
                        onCreateProfile("Profil ${profiles.size + 1}", false)
                    }
                )
                TvActionButton(
                    text = "Nový dětský profil",
                    iconType = KelpIconType.PLUS,
                    isPrimary = false,
                    onClick = {
                        onCreateProfile("Děti ${profiles.size + 1}", true)
                    }
                )
                TvActionButton(
                    text = "Zavřít",
                    isPrimary = true,
                    onClick = onDismiss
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

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { closeFocusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.88f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(540.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(TvPalette.BackgroundElevated)
                .border(1.dp, TvPalette.Divider, RoundedCornerShape(12.dp))
                .padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(TvPalette.Crimson),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "K",
                        color = Color.White,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Black
                    )
                }
                Column {
                    Text(
                        text = "KELP TV",
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Verze 2.0.0 • Android TV (Kotlin Multiplatform)",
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

            TvAboutInfoRow(label = "Aktivní účet", value = activeProfileName)
            TvAboutInfoRow(label = "Přehrávač", value = "AndroidX Media3 ExoPlayer (SurfaceView + AFR)")
            TvAboutInfoRow(label = "Uživatelské rozhraní", value = "AndroidX TV Material 3 (10-Foot Leanback)")
            TvAboutInfoRow(label = "Aktivní doplňky", value = "$installedAddonsCount nainstalovaných")
            TvAboutInfoRow(label = "Katalog a metadata", value = "TMDb API v3 + Trakt.tv Scrobbling")

            Text(
                text = "KELP je neutrální open-source přehrávač médií. Aplikace neobsahuje ani neposkytuje žádný vlastní audiovizuální obsah; veškeré zdroje si uživatel připojuje prostřednictvím externích manifestů doplňků nebo lokálního úložiště.",
                color = TvPalette.TextMuted,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.End
            ) {
                TvActionButton(
                    text = "Zavřít",
                    isPrimary = true,
                    onClick = onDismiss,
                    focusRequester = closeFocusRequester
                )
            }
        }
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
