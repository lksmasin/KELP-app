package page.kelp.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier

/**
 * Root KELP Application Composable ported from `puvodni/lib/main.dart` & `puvodni/lib/screens/home_screen.dart`.
 */
@Composable
fun KelpRootScreen(
    controller: KelpAppController = remember { KelpAppController() }
) {
    MaterialTheme(colorScheme = KelpCinemaColorScheme) {
        val route by controller.screenRoute.collectAsState()
        val activeStream by controller.activeStream.collectAsState()
        val selectedMedia by controller.selectedMedia.collectAsState()
        val currentTab by controller.currentTab.collectAsState()
        val isSettingsOpen by controller.isSettingsOpen.collectAsState()
        val searchState by controller.searchState.collectAsState()
        val appSettings by controller.appSettings.collectAsState()
        val activeProfile by controller.storage.activeProfile.collectAsState()

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = CinemaBlack
        ) {
            when {
                activeStream != null && selectedMedia != null -> {
                    KelpPlayerScreen(
                        controller = controller,
                        media = selectedMedia!!,
                        stream = activeStream!!
                    )
                }

                selectedMedia != null -> {
                    KelpContentDetailScreen(
                        controller = controller,
                        media = selectedMedia!!
                    )
                }

                route == AppScreenRoute.INTRO -> {
                    KelpIntroScreen(
                        onFinished = { controller.navigateToRoute(AppScreenRoute.MAIN) }
                    )
                }

                route == AppScreenRoute.WELCOME -> {
                    KelpWelcomeScreen(
                        controller = controller,
                        onFinishWelcome = { controller.navigateToRoute(AppScreenRoute.MAIN) }
                    )
                }

                route == AppScreenRoute.PROFILE_SELECTION -> {
                    KelpProfileSelectionScreen(
                        controller = controller,
                        onProfileSelected = { controller.navigateToRoute(AppScreenRoute.MAIN) }
                    )
                }

                route == AppScreenRoute.FULL_HISTORY -> {
                    KelpFullHistoryScreen(controller = controller)
                }

                route == AppScreenRoute.HOME_EDIT -> {
                    KelpHomeEditScreen(controller = controller)
                }

                else -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        KelpTopNavBar(
                            activeProfile = activeProfile,
                            currentTab = currentTab,
                            isSearchOpen = searchState.isOpen,
                            isSettingsOpen = isSettingsOpen,
                            onProfileClick = { controller.navigateToRoute(AppScreenRoute.PROFILE_SELECTION) },
                            onSearchClick = {
                                if (searchState.isOpen) controller.closeSearch() else controller.openSearch()
                            },
                            onSelectTab = controller::selectTab,
                            onOpenSettings = {
                                if (isSettingsOpen) controller.closeSettings() else controller.openSettings()
                            }
                        )

                        Box(modifier = Modifier.weight(1f)) {
                            when {
                                isSettingsOpen -> KelpSettingsScreen(controller = controller)
                                searchState.isOpen -> KelpSearchView(controller = controller)
                                currentTab == MainNavTab.LIVE_TV -> KelpLiveTvScreen(controller = controller)
                                currentTab == MainNavTab.LIBRARY -> KelpLibraryScreen(controller = controller)
                                else -> {
                                    if (appSettings.themeMode == ThemeModeStyle.CLASSIC_MC) {
                                        KelpClassicMcHomeScreen(controller = controller)
                                    } else {
                                        KelpModernHomeDashboard(controller = controller)
                                    }
                                }
                            }
                        }

                        KelpBottomGuideBar(
                            extraHint = "KELP • Režim: ${appSettings.themeMode.label}"
                        )
                    }
                }
            }
        }
    }
}
