package page.kelp.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.model.MediaType
import page.kelp.ui.AppScreenRoute
import page.kelp.ui.KelpAppController
import page.kelp.ui.LocalUiScaleDiagnostics
import page.kelp.ui.UiScaleCalculator

/**
 * Root Composable for the Native Android TV UI.
 * Opens directly into the main TV screen with `TvChromeScaffold`:
 * - Top-left profile icon (pressing Left from Search opens the side menu with Profile Switcher, Settings, About).
 * - Centered `TabRow`: Search magnifying glass, Domů, Filmy, Seriály, TV, Knihovna.
 * - Top-right app icon.
 * - Below: expandable vertical-to-16:9 clear-art poster rows with metadata tags and synopsis.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun KelpTvRootApp(
    controller: KelpAppController
) {
    val detailState by controller.detailState.collectAsState()
    val activeStream by controller.activeStream.collectAsState()
    val activeLiveSession by controller.activeLiveSession.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val profiles by controller.storage.profiles.collectAsState()
    val installedAddons by controller.addonRegistry.installedAddons.collectAsState()
    val settings by controller.appSettings.collectAsState()
    val incomingRemoteOpen by controller.incomingRemoteOpen.collectAsState()
    val showOnboarding by controller.showOnboarding.collectAsState()
    val strings = remember(settings.language) { KelpI18n.stringsFor(settings.language) }

    LaunchedEffect(settings.language) {
        KelpI18n.setLanguageCode(settings.language)
    }

    var activeTvTab by remember { mutableStateOf(TvSectionTab.HOME) }
    var initialHomeFocusConsumed by rememberSaveable { mutableStateOf(false) }
    var remoteOpenToast by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(incomingRemoteOpen) {
        val cmd = incomingRemoteOpen ?: return@LaunchedEffect
        controller.syncCoordinator.consumeIncomingRemoteOpen()
        if (activeStream != null) {
            controller.stopPlaybackAndSaveProgress()
        }
        controller.openMediaDetail(
            summary = cmd.summary,
            season = cmd.seasonNumber,
            episode = cmd.episodeNumber,
            autoOpenStreamDialog = cmd.autoOpenStreams
        )
        remoteOpenToast = strings.syncRemoteOpenedToast(cmd.senderDeviceName, cmd.summary.title)
    }
    LaunchedEffect(remoteOpenToast) {
        if (remoteOpenToast != null) {
            delay(3_200L)
            remoteOpenToast = null
        }
    }
    val isStreamDialogOpen = detailState?.showStreamSelectDialog == true
    val isMainChromeActive = activeStream == null && detailState == null

    // Outer BoxWithConstraints measures unscaled viewport BEFORE applying LocalDensity override (zero feedback loop)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(TvPalette.Background)
    ) {
        val outerDensity = LocalDensity.current
        val scaleDiag = remember(
            maxWidth,
            maxHeight,
            outerDensity.density,
            outerDensity.fontScale,
            settings.autoUiScale,
            settings.uiScalePercent,
            settings.fontScalePercent
        ) {
            UiScaleCalculator.computeAndroidTvScale(
                viewportWidthDp = maxWidth.value,
                viewportHeightDp = maxHeight.value,
                systemDensity = outerDensity.density,
                systemFontScale = outerDensity.fontScale,
                autoUiScale = settings.autoUiScale,
                uiScalePercent = settings.uiScalePercent,
                fontScalePercent = settings.fontScalePercent
            )
        }

        val overriddenDensity = remember(scaleDiag.effectiveDensity, scaleDiag.effectiveFontScale) {
            Density(
                density = scaleDiag.effectiveDensity,
                fontScale = scaleDiag.effectiveFontScale
            )
        }

        CompositionLocalProvider(
            LocalKelpStrings provides strings,
            LocalUiScaleDiagnostics provides scaleDiag,
            LocalDensity provides overriddenDensity
        ) {
            BackHandler(
                enabled = !showOnboarding && (activeStream != null || isStreamDialogOpen || detailState != null || activeTvTab != TvSectionTab.HOME)
            ) {
                when {
                    activeStream != null -> controller.stopPlaybackAndSaveProgress()
                    isStreamDialogOpen -> controller.closeStreamSelectModal()
                    detailState != null -> controller.closeMediaDetail()
                    activeTvTab != TvSectionTab.HOME -> activeTvTab = TvSectionTab.HOME
                }
            }

            KelpTvTheme {
                if (showOnboarding) {
                    KelpTvOnboardingScreen(
                        controller = controller,
                        onFinished = { activeTvTab = TvSectionTab.HOME }
                    )
                } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(TvPalette.Background)
                .onPreviewKeyEvent { event ->
                    if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN && activeStream == null) {
                        when (event.nativeKeyEvent.keyCode) {
                            KeyEvent.KEYCODE_SEARCH -> {
                                activeTvTab = TvSectionTab.SEARCH
                                true
                            }
                            KeyEvent.KEYCODE_TV, KeyEvent.KEYCODE_GUIDE -> {
                                activeTvTab = TvSectionTab.LIVE_TV
                                true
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
                        TvSectionTab.SETTINGS -> TvSettingsScreen(controller = controller)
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

                // 3. Full-screen Video Player Overlay (Dedicated Live TV Player vs. VOD Player)
                if (activeLiveSession != null) {
                    TvLivePlayerScreen(
                        controller = controller,
                        session = activeLiveSession!!
                    )
                } else if (activeStream != null) {
                    TvPlayerScreen(
                        controller = controller,
                        stream = activeStream!!
                    )
                }

                // 4. Subtle non-focusable notification for incoming LAN "Na TV" push
                remoteOpenToast?.let { msg ->
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 24.dp, end = 36.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xE6121212))
                            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = msg,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            }
        }
        }
    }
}
