package page.kelp.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import page.kelp.core.model.AppProfile
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.platform.currentClockHmString

/**
 * Top Navigation Bar ported from `_TopNavBar` in `puvodni/lib/screens/home_screen.dart`
 * with Netflix-inspired translucent dark header, red KELP brand badge, and crisp vector icons.
 */
@Composable
fun KelpTopNavBar(
    activeProfile: AppProfile,
    currentTab: MainNavTab,
    isSearchOpen: Boolean,
    isSettingsOpen: Boolean,
    onProfileClick: () -> Unit,
    onSearchClick: () -> Unit,
    onSelectTab: (MainNavTab) -> Unit,
    onOpenSettings: () -> Unit
) {
    var clockText by remember { mutableStateOf(currentClockHmString()) }
    LaunchedEffect(Unit) {
        while (true) {
            clockText = currentClockHmString()
            delay(15_000L)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(CinemaBlack, CinemaBlack.copy(alpha = 0.88f))
                )
            )
            .padding(horizontal = 32.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left: KELP Brand Mark, Profile chip, Search button, Domů / TV / Knihovna tabs
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // KELP Crimson Brand Mark
            Text(
                text = "KELP",
                color = CinemaRed,
                fontSize = 24.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.5.sp,
                modifier = Modifier.padding(end = 6.dp)
            )

            // Active Profile Switcher Chip
            var profileFocused by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (profileFocused) Color.White.copy(alpha = 0.16f) else CinemaSurface)
                    .border(
                        width = if (profileFocused) 1.5.dp else 1.dp,
                        color = if (profileFocused) Color.White else Color.White.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(8.dp)
                    )
                    .onFocusChanged { profileFocused = it.isFocused }
                    .focusable()
                    .clickable { onProfileClick() }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(CinemaRed),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = activeProfile.name.take(1).uppercase(),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black
                    )
                }
                Text(
                    text = activeProfile.name,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            // Search Button ("Hledat") with vector icon
            TopNavTabPill(
                label = "Hledat",
                icon = KelpIconType.SEARCH,
                isActive = isSearchOpen,
                onClick = onSearchClick
            )

            // Main Tabs: Domů, TV, Knihovna
            MainNavTab.entries.forEach { tab ->
                val tabIcon = when (tab) {
                    MainNavTab.HOME -> KelpIconType.HOME
                    MainNavTab.LIVE_TV -> KelpIconType.LIVE_TV
                    MainNavTab.LIBRARY -> KelpIconType.LIBRARY
                }
                TopNavTabPill(
                    label = tab.label,
                    icon = tabIcon,
                    isActive = !isSearchOpen && !isSettingsOpen && currentTab == tab,
                    onClick = { onSelectTab(tab) }
                )
            }
        }

        // Right: Live Clock (HH:mm), Možnosti (Settings) with vector gear icon
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = clockText,
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )

            TopNavTabPill(
                label = "Možnosti",
                icon = KelpIconType.SETTINGS,
                isActive = isSettingsOpen,
                onClick = onOpenSettings
            )
        }
    }
}

@Composable
private fun TopNavTabPill(
    label: String,
    icon: KelpIconType? = null,
    isActive: Boolean,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.05f else 1.0f,
        animationSpec = tween(durationMillis = 140)
    )
    val bgColor = when {
        isFocused -> Color.White
        isActive -> Color.White.copy(alpha = 0.14f)
        else -> Color.Transparent
    }
    val textColor = when {
        isFocused -> CinemaBlack
        isActive -> Color.White
        else -> CinemaTextSecondary
    }

    Row(
        modifier = Modifier
            .scale(scale)
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .border(
                width = if (isActive && !isFocused) 1.5.dp else 0.dp,
                color = if (isActive && !isFocused) CinemaRed else Color.Transparent,
                shape = RoundedCornerShape(8.dp)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (icon != null) {
            KelpIcon(
                icon = icon,
                color = if (isActive && !isFocused) CinemaRed else textColor,
                size = 16.dp
            )
        }
        Text(
            text = label,
            color = textColor,
            fontSize = 14.sp,
            fontWeight = if (isActive || isFocused) FontWeight.Bold else FontWeight.Medium
        )
    }
}

/**
 * Modern Home Dashboard ported from `_HomeDashboard` + `DynamicHomeWidget` in `puvodni/lib/screens/home_screen.dart`
 */
@Composable
fun KelpModernHomeDashboard(controller: KelpAppController) {
    val feed by controller.discoveryFeed.collectAsState()
    val widgets by controller.homeWidgets.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp)
    ) {
        items(widgets, key = { it.id }) { widget ->
            when (widget.id) {
                "hero" -> {
                    KelpHeroHeader(
                        items = feed.heroItems.ifEmpty { feed.trending.take(5) },
                        httpClient = controller.httpClient,
                        onPlayNow = { media ->
                            controller.openMediaDetail(media, autoOpenStreamDialog = true)
                        },
                        onOpenDetail = { media ->
                            controller.openMediaDetail(media)
                        }
                    )
                }

                "up_next" -> {
                    if (feed.upNext.isNotEmpty()) {
                        KelpUpNextSectionRow(
                            title = widget.title,
                            items = feed.upNext,
                            httpClient = controller.httpClient,
                            onSelectUpNext = { upNext ->
                                controller.openMediaDetail(
                                    summary = MediaSummary(
                                        id = "tmdb:${upNext.showTmdbId ?: upNext.tmdbId}",
                                        tmdbId = upNext.showTmdbId ?: upNext.tmdbId,
                                        title = upNext.title,
                                        type = if (upNext.seasonNumber != null) MediaType.SERIES else MediaType.MOVIE,
                                        posterUrl = upNext.posterUrl,
                                        backdropUrl = upNext.backdropUrl
                                    ),
                                    season = upNext.seasonNumber ?: 1,
                                    episode = upNext.episodeNumber ?: 1,
                                    autoOpenStreamDialog = true
                                )
                            }
                        )
                    }
                }

                "trending" -> {
                    KelpPosterSectionRow(
                        title = widget.title,
                        items = feed.trending,
                        httpClient = controller.httpClient,
                        showRankBadges = true,
                        onSelectMedia = { controller.openMediaDetail(it) }
                    )
                }

                "catalog_new" -> {
                    KelpPosterSectionRow(
                        title = widget.title,
                        items = feed.newlyAddedFromCatalogs,
                        httpClient = controller.httpClient,
                        onSelectMedia = { controller.openMediaDetail(it) }
                    )
                }

                "popular_movies" -> {
                    KelpPosterSectionRow(
                        title = widget.title,
                        items = feed.popularMovies,
                        httpClient = controller.httpClient,
                        onSelectMedia = { controller.openMediaDetail(it) }
                    )
                }

                "popular_tv" -> {
                    KelpPosterSectionRow(
                        title = widget.title,
                        items = feed.popularTv,
                        httpClient = controller.httpClient,
                        onSelectMedia = { controller.openMediaDetail(it) }
                    )
                }

                "recommended" -> {
                    if (widget.visualType == page.kelp.core.model.WidgetVisualType.LANDSCAPE_LIST) {
                        KelpWideSectionRow(
                            title = widget.title,
                            items = feed.recommended,
                            httpClient = controller.httpClient,
                            onSelectMedia = { controller.openMediaDetail(it) }
                        )
                    } else {
                        KelpPosterSectionRow(
                            title = widget.title,
                            items = feed.recommended,
                            httpClient = controller.httpClient,
                            onSelectMedia = { controller.openMediaDetail(it) }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Classic / Media Center Home Screen ported from `puvodni/lib/screens/mc/mc_home_screen.dart`
 * XMB / Windows Media Center vertical categories + horizontal sub-items and dynamic backdrop.
 */
@Composable
fun KelpClassicMcHomeScreen(controller: KelpAppController) {
    val feed by controller.discoveryFeed.collectAsState()
    var selectedCategoryIndex by remember { mutableStateOf(1) } // Default: Filmy
    var selectedSubTabIndex by remember { mutableStateOf(0) }
    var focusedMedia by remember { mutableStateOf<MediaSummary?>(feed.trending.firstOrNull()) }

    val categories = listOf(
         KelpIconType.SEARCH to "Hledat",
        KelpIconType.MOVIE to "Filmy",
        KelpIconType.SERIES to "Seriály",
        KelpIconType.LIVE_TV to "Živá TV",
        KelpIconType.LIBRARY to "Knihovna",
        KelpIconType.SETTINGS to "Nastavení"
    )

    val subTabsForCategory = when (selectedCategoryIndex) {
        1 -> listOf("Právě v kinech / Nové", "Populární filmy", "Nejlépe hodnocené", "Doporučené")
        2 -> listOf("Populární seriály", "Nejlépe hodnocené", "Právě vysílané")
        else -> emptyList()
    }

    val currentItems: List<MediaSummary> = when (selectedCategoryIndex) {
        1 -> when (selectedSubTabIndex) {
            0 -> feed.nowPlayingMovies
            1 -> feed.popularMovies
            2 -> feed.topRatedMovies
            else -> feed.recommended
        }
        2 -> when (selectedSubTabIndex) {
            0 -> feed.popularTv
            1 -> feed.topRatedTv
            else -> feed.onTheAirTv
        }
        else -> feed.trending
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBlack)
    ) {
        // Dynamic Backdrop crossfade
        val backdropUrl = focusedMedia?.backdropUrl ?: focusedMedia?.posterUrl ?: feed.heroItems.firstOrNull()?.backdropUrl
        KelpAsyncImage(
            url = backdropUrl,
            contentDescription = null,
            httpClient = controller.httpClient,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        // Heavy Media Center dark gradient overlay
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to CinemaBlack.copy(alpha = 0.96f),
                        0.45f to CinemaBlack.copy(alpha = 0.85f),
                        1.0f to CinemaBlack.copy(alpha = 0.65f)
                    )
                )
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 40.dp, vertical = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(36.dp)
        ) {
            // Left XMB/WMC Vertical Category Column
            Column(
                modifier = Modifier
                    .width(260.dp)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "KELP MEDIA CENTER",
                    color = CinemaRed,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.sp,
                    modifier = Modifier.padding(bottom = 16.dp, start = 12.dp)
                )

                categories.forEachIndexed { idx, (iconType, label) ->
                    val active = idx == selectedCategoryIndex
                    var isFocused by remember { mutableStateOf(false) }
                    val itemColor = if (isFocused) CinemaBlack else if (active) Color.White else CinemaTextSecondary
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                when {
                                    isFocused -> Color.White
                                    active -> Color.White.copy(alpha = 0.14f)
                                    else -> Color.Transparent
                                }
                            )
                            .onFocusChanged { isFocused = it.isFocused }
                            .focusable()
                            .clickable {
                                selectedCategoryIndex = idx
                                selectedSubTabIndex = 0
                                when (idx) {
                                    0 -> controller.openSearch()
                                    3 -> controller.selectTab(MainNavTab.LIVE_TV)
                                    4 -> controller.selectTab(MainNavTab.LIBRARY)
                                    5 -> controller.openSettings()
                                }
                            }
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        KelpIcon(
                            icon = iconType,
                            color = if (active && !isFocused) CinemaRed else itemColor,
                            size = 20.dp
                        )
                        Text(
                            text = label,
                            color = itemColor,
                            fontSize = if (active || isFocused) 20.sp else 17.sp,
                            fontWeight = if (active || isFocused) FontWeight.ExtraBold else FontWeight.Medium
                        )
                    }
                }
            }

            // Right Content Area for active category
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Sub-tabs row
                if (subTabsForCategory.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        subTabsForCategory.forEachIndexed { sIdx, sLabel ->
                            KelpSecondaryButton(
                                text = sLabel,
                                selected = selectedSubTabIndex == sIdx,
                                onClick = { selectedSubTabIndex = sIdx }
                            )
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // Focused Media Preview Info
                val preview = focusedMedia ?: currentItems.firstOrNull()
                if (preview != null) {
                    Column(
                        modifier = Modifier.fillMaxWidth(0.85f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = preview.title,
                            color = Color.White,
                            fontSize = 34.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val matchPercent = if (preview.voteAverage > 0.0) {
                                (preview.voteAverage * 10).toInt().coerceIn(75, 99)
                            } else 92
                            Text(
                                text = "$matchPercent% Shoda",
                                color = NetflixMatchGreen,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            if (preview.year.isNotBlank()) {
                                Text(
                                    text = preview.year,
                                    color = Color.White.copy(alpha = 0.8f),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            if (preview.genres.isNotEmpty()) {
                                Text(
                                    text = preview.genres.joinToString(" • "),
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 14.sp
                                )
                            }
                        }
                        if (preview.overview.isNotBlank()) {
                            Text(
                                text = preview.overview,
                                color = CinemaTextSecondary,
                                fontSize = 14.sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Horizontal Poster Strip
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    items(currentItems, key = { it.id }) { media ->
                        Box(
                            modifier = Modifier.onFocusChanged {
                                if (it.isFocused) focusedMedia = media
                            }
                        ) {
                            KelpPosterCard(
                                media = media,
                                httpClient = controller.httpClient,
                                onClick = { controller.openMediaDetail(media) }
                            )
                        }
                    }
                }
            }
        }
    }
}
