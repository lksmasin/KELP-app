package page.kelp.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.onPreviewKeyEvent
import page.kelp.core.model.MediaType
import page.kelp.ui.AppScreenRoute
import page.kelp.ui.KelpAppController

/**
 * Root Composable for the Desktop TV UI (Mouse + Keyboard).
 * Opens directly into the main TV screen with `TvChromeScaffold`:
 * - Top-left profile icon (clicking with mouse or pressing Left from Search opens the side menu with Profile Switcher, Settings, About).
 * - Centered `TabRow`: Search magnifying glass, Domů, Filmy, Seriály, TV, Knihovna.
 * - Top-right app icon.
 * - Below: expandable vertical-to-16:9 clear-art poster rows with metadata tags and synopsis.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun KelpTvRootApp(
    controller: KelpAppController
) {
    val backDispatcher = remember { DesktopBackDispatcher() }
    val detailState by controller.detailState.collectAsState()
    val activeStream by controller.activeStream.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val profiles by controller.storage.profiles.collectAsState()
    val installedAddons by controller.addonRegistry.installedAddons.collectAsState()

    var activeTvTab by remember { mutableStateOf(TvSectionTab.HOME) }
    var initialHomeFocusConsumed by rememberSaveable { mutableStateOf(false) }
    val isStreamDialogOpen = detailState?.showStreamSelectDialog == true
    val isMainChromeActive = activeStream == null && detailState == null

    CompositionLocalProvider(LocalDesktopBackDispatcher provides backDispatcher) {
        BackHandler(
            enabled = activeStream != null || isStreamDialogOpen || detailState != null || activeTvTab != TvSectionTab.HOME
        ) {
            when {
                activeStream != null -> controller.stopPlaybackAndSaveProgress()
                isStreamDialogOpen -> controller.closeStreamSelectModal()
                detailState != null -> controller.closeMediaDetail()
                activeTvTab != TvSectionTab.HOME -> activeTvTab = TvSectionTab.HOME
            }
        }

        KelpTvTheme {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(TvPalette.Background)
                    .trackDesktopInputMode()
                    .onPreviewKeyEvent { event ->
                        if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                            when (event.nativeKeyEvent.keyCode) {
                                KeyEvent.KEYCODE_ESCAPE -> {
                                    if (backDispatcher.dispatchBack()) {
                                        true
                                    } else {
                                        false
                                    }
                                }
                                KeyEvent.KEYCODE_SEARCH -> {
                                    if (activeStream == null) {
                                        activeTvTab = TvSectionTab.SEARCH
                                        true
                                    } else {
                                        false
                                    }
                                }
                                KeyEvent.KEYCODE_TV, KeyEvent.KEYCODE_GUIDE -> {
                                    if (activeStream == null) {
                                        activeTvTab = TvSectionTab.LIVE_TV
                                        true
                                    } else {
                                        false
                                    }
                                }
                                else -> false
                            }
                        } else {
                            false
                        }
                    }
            ) {
                // 1. Main TV Chrome & Discovery/Tabs (kept in composition so scroll & focus state are preserved)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .focusProperties {
                            canFocus = isMainChromeActive
                        }
                ) {
                    TvChromeScaffold(
                        activeTab = activeTvTab,
                        onSelectTab = { activeTvTab = it },
                        activeProfile = activeProfile,
                        profiles = profiles,
                        onSelectProfile = { profileId ->
                            controller.storage.selectProfile(profileId)
                        },
                        onCreateProfile = { name, isKids ->
                            val now = page.kelp.core.platform.currentTimeMillis()
                            controller.storage.saveProfile(
                                page.kelp.core.model.AppProfile(
                                    id = "profile_$now",
                                    name = name,
                                    isKids = isKids,
                                    createdAtEpochMs = now
                                )
                            )
                        },
                        onDeleteProfile = { profileId ->
                            controller.storage.deleteProfile(profileId)
                        },
                        onOpenProfiles = {
                            controller.navigateToRoute(AppScreenRoute.PROFILE_SELECTION)
                        },
                        onOpenSettings = {
                            activeTvTab = TvSectionTab.SETTINGS
                        },
                        installedAddonsCount = installedAddons.size,
                        isForegroundActive = isMainChromeActive
                    ) {
                        when (activeTvTab) {
                            TvSectionTab.HOME,
                            TvSectionTab.MOVIES,
                            TvSectionTab.SERIES -> {
                                val filterType = when (activeTvTab) {
                                    TvSectionTab.MOVIES -> MediaType.MOVIE
                                    TvSectionTab.SERIES -> MediaType.SERIES
                                    else -> null
                                }
                                TvHomeDiscoveryScreen(
                                    controller = controller,
                                    filterType = filterType,
                                    isScreenActive = isMainChromeActive,
                                    shouldRequestInitialFocus = !initialHomeFocusConsumed && activeTvTab == TvSectionTab.HOME,
                                    onInitialFocusConsumed = { initialHomeFocusConsumed = true },
                                    onOpenMedia = { controller.openMediaDetail(it) },
                                    onPlayMediaDirect = { controller.openMediaDetail(it) },
                                    onPlayUpNext = { up ->
                                        val mediaType = if (up.type == page.kelp.core.model.WatchedType.EPISODE) {
                                            MediaType.SERIES
                                        } else {
                                            MediaType.MOVIE
                                        }
                                        controller.openMediaDetail(
                                            page.kelp.core.model.MediaSummary(
                                                id = "tmdb:${up.showTmdbId ?: up.tmdbId}",
                                                tmdbId = up.showTmdbId ?: up.tmdbId,
                                                title = up.title,
                                                type = mediaType,
                                                posterUrl = up.posterUrl,
                                                backdropUrl = up.posterUrl
                                            ),
                                            season = up.seasonNumber ?: 1,
                                            episode = up.episodeNumber ?: 1
                                        )
                                    }
                                )
                            }

                            TvSectionTab.SEARCH -> TvSearchScreen(controller = controller)
                            TvSectionTab.LIVE_TV -> TvLiveTvScreen(controller = controller)
                            TvSectionTab.LIBRARY -> TvLibraryScreen(controller = controller)
                            TvSectionTab.SETTINGS -> TvSettingsScreen(
                                controller = controller,
                                onCloseSettings = { activeTvTab = TvSectionTab.HOME }
                            )
                        }
                    }
                }

                // 2. Full-screen Media Detail & Stream Picker Overlay
                if (detailState != null && activeStream == null) {
                    TvMediaDetailScreen(controller = controller)
                    if (isStreamDialogOpen) {
                        TvStreamPickerOverlay(controller = controller)
                    }
                }

                // 3. Full-screen Video Player Overlay
                if (activeStream != null) {
                    TvPlayerScreen(
                        controller = controller,
                        stream = activeStream!!
                    )
                }
            }
        }
    }
}
