package page.kelp.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.ktor.client.HttpClient
import page.kelp.core.i18n.KelpStrings
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.UpNextItem
import page.kelp.core.model.WatchedType
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpAsyncImage
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import kotlin.math.roundToInt

private enum class MobileHomeCategoryFilter {
    ALL,
    MOVIES,
    SERIES;

    fun localizedLabel(s: KelpStrings): String = when (this) {
        ALL -> s.commonAll
        MOVIES -> s.mediaMovies
        SERIES -> s.mediaSeriesPlural
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileHomeScreen(
    controller: KelpAppController,
    layoutClass: MobileLayoutClass,
    onOpenMedia: (MediaSummary) -> Unit,
    onPlayUpNext: (UpNextItem) -> Unit
) {
    val s = LocalKelpStrings.current
    val feed by controller.discoveryFeed.collectAsState()
    val offlineDownloads by controller.offlineDownloads.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val selectedMoviesGenreId by controller.selectedMoviesGenreId.collectAsState()
    val selectedSeriesGenreId by controller.selectedSeriesGenreId.collectAsState()
    val genreFilteredMovies by controller.genreFilteredMovies.collectAsState()
    val genreFilteredSeries by controller.genreFilteredSeries.collectAsState()
    val isGenreFilterLoading by controller.isGenreFilterLoading.collectAsState()
    var filter by rememberSaveable { mutableStateOf(MobileHomeCategoryFilter.ALL) }

    val activeFilterMediaType = when (filter) {
        MobileHomeCategoryFilter.MOVIES -> MediaType.MOVIE
        MobileHomeCategoryFilter.SERIES -> MediaType.SERIES
        MobileHomeCategoryFilter.ALL -> null
    }
    val selectedGenreId = when (filter) {
        MobileHomeCategoryFilter.MOVIES -> selectedMoviesGenreId
        MobileHomeCategoryFilter.SERIES -> selectedSeriesGenreId
        MobileHomeCategoryFilter.ALL -> null
    }
    val genreOptions = remember(activeFilterMediaType, activeProfile.isKids, s) {
        if (activeFilterMediaType != null) controller.availableGenresFor(activeFilterMediaType, s) else emptyList()
    }

    val offlineKeySet = remember(offlineDownloads) {
        offlineDownloads.filter { it.isCompleted }.map { "${it.mediaType.name}_${it.tmdbId}" }.toSet()
    }
    val offlineReadySummaries = remember(offlineDownloads, activeFilterMediaType) {
        offlineDownloads
            .filter { it.isCompleted && (activeFilterMediaType == null || it.mediaType == activeFilterMediaType) }
            .distinctBy { "${it.mediaType.name}_${it.tmdbId}" }
            .map { it.toMediaSummary() }
            .take(20)
    }

    val heroList = remember(feed, filter) {
        val source = when (filter) {
            MobileHomeCategoryFilter.ALL -> feed.heroItems.ifEmpty { feed.trending }
            MobileHomeCategoryFilter.MOVIES -> feed.trendingMovies.ifEmpty { feed.popularMovies }.ifEmpty { feed.nowPlayingMovies }
            MobileHomeCategoryFilter.SERIES -> feed.trendingTv.ifEmpty { feed.popularTv }.ifEmpty { feed.onTheAirTv }
        }
        source.distinctBy { "${it.type.name}_${it.id}" }
    }
    val heroItem = heroList.firstOrNull()
    var heroClearLogoUrl by remember(heroItem?.id, heroItem?.type) {
        mutableStateOf(
            heroItem?.tmdbId?.let { controller.tmdbClient.getCachedClearLogoUrl(heroItem.type, it) }
        )
    }
    LaunchedEffect(heroItem?.id, heroItem?.type) {
        val tid = heroItem?.tmdbId ?: return@LaunchedEffect
        if (heroClearLogoUrl == null) {
            heroClearLogoUrl = runCatching {
                controller.tmdbClient.fetchClearLogoUrl(heroItem.type, tid)
            }.getOrNull()
        }
    }

    val filteredUpNext = remember(feed.upNext, filter) {
        when (filter) {
            MobileHomeCategoryFilter.ALL -> feed.upNext
            MobileHomeCategoryFilter.MOVIES -> feed.upNext.filter { it.type == WatchedType.MOVIE }
            MobileHomeCategoryFilter.SERIES -> feed.upNext.filter { it.type == WatchedType.EPISODE }
        }
    }

    val catalogRows: List<Pair<String, List<MediaSummary>>> = remember(
        feed,
        filter,
        offlineReadySummaries,
        selectedGenreId,
        genreFilteredMovies,
        genreFilteredSeries,
        s
    ) {
        buildList {
            if (selectedGenreId != null && activeFilterMediaType != null) {
                val filteredGenreItems = if (activeFilterMediaType == MediaType.MOVIE) genreFilteredMovies else genreFilteredSeries
                if (filteredGenreItems.isNotEmpty()) {
                    val gName = s.genreName(selectedGenreId).ifBlank { s.commonAll }
                    add(s.homeGenreResultsTitle(gName) to filteredGenreItems)
                }
            }
            when (filter) {
                MobileHomeCategoryFilter.ALL -> {
                    add(s.homeRowTrendingWeek to feed.trending)
                    if (offlineReadySummaries.isNotEmpty()) add(s.homeRowOfflineReady to offlineReadySummaries)
                    add(s.homeRowNowInTheaters to feed.nowPlayingMovies)
                    add(s.homeRowOnTheAirSeries to feed.onTheAirTv)
                    add(s.homeRowTodaySelection to feed.recommended)
                    add(s.homeRowPopularMovies to feed.popularMovies)
                    add(s.homeRowPopularSeries to feed.popularTv)
                    add(s.homeRowUpcomingMovies to feed.upcomingMovies)
                    add(s.homeRowTopRatedMovies to feed.topRatedMovies)
                    add(s.homeRowTopRatedSeries to feed.topRatedTv)
                    feed.genreShowcaseRows.take(3).forEach { add(it.title to it.items) }
                    feed.addonCatalogRows.forEach { add(it.title to it.items) }
                    if (feed.addonCatalogRows.isEmpty()) add(s.homeRowNewlyAdded to feed.newlyAddedFromCatalogs)
                }
                MobileHomeCategoryFilter.MOVIES -> {
                    add(s.homeRowTrendingMovies to feed.trendingMovies.ifEmpty { feed.trending.filter { it.type == MediaType.MOVIE } })
                    add(s.homeRowNowInTheaters to feed.nowPlayingMovies)
                    add(s.homeRowPopularMovies to feed.popularMovies)
                    add(s.homeRowUpcomingMovies to feed.upcomingMovies)
                    add(s.homeRowTopRatedMovies to feed.topRatedMovies)
                    if (offlineReadySummaries.isNotEmpty()) add(s.homeRowOfflineReady to offlineReadySummaries)
                    feed.genreShowcaseRows.filter { it.mediaTypeFilter == MediaType.MOVIE }.forEach { add(it.title to it.items) }
                    feed.addonCatalogRows.filter { it.mediaTypeFilter == null || it.mediaTypeFilter == MediaType.MOVIE }.forEach { add(it.title to it.items) }
                }
                MobileHomeCategoryFilter.SERIES -> {
                    add(s.homeRowTrendingSeries to feed.trendingTv.ifEmpty { feed.trending.filter { it.type == MediaType.SERIES } })
                    add(s.homeRowOnTheAirSeries to feed.onTheAirTv)
                    add(s.homeRowPopularSeries to feed.popularTv)
                    add(s.homeRowTopRatedSeries to feed.topRatedTv)
                    if (offlineReadySummaries.isNotEmpty()) add(s.homeRowOfflineReady to offlineReadySummaries)
                    feed.genreShowcaseRows.filter { it.mediaTypeFilter == MediaType.SERIES }.forEach { add(it.title to it.items) }
                    feed.addonCatalogRows.filter { it.mediaTypeFilter == null || it.mediaTypeFilter == MediaType.SERIES }.forEach { add(it.title to it.items) }
                }
            }
        }.map { (title, items) ->
            title to items.distinctBy { "${it.type.name}_${it.id}" }
        }.filter { it.second.isNotEmpty() }
    }

    val posterWidth = if (layoutClass == MobileLayoutClass.COMPACT) 118.dp else 140.dp
    val horizontalPad = if (layoutClass == MobileLayoutClass.COMPACT) 16.dp else 24.dp

    PullToRefreshBox(
        isRefreshing = feed.isLoading,
        onRefresh = {
            controller.refreshDiscoveryFeeds()
            controller.syncCoordinator.syncNow()
        },
        modifier = Modifier
            .fillMaxSize()
            .background(MobilePalette.Background)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            // Category switcher pills + Genre filter chips (Movies / Series)
            item(key = "home_filter_pills") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = horizontalPad, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MobileHomeCategoryFilter.entries.forEach { cat ->
                            MobilePill(
                                text = cat.localizedLabel(s),
                                selected = filter == cat,
                                onClick = { filter = cat }
                            )
                        }
                    }

                    if (genreOptions.isNotEmpty() && activeFilterMediaType != null) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = horizontalPad),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item(key = "genre_all") {
                                MobilePill(
                                    text = s.homeRowGenreAll,
                                    selected = selectedGenreId == null,
                                    onClick = {
                                        if (activeFilterMediaType == MediaType.MOVIE) {
                                            controller.selectMoviesGenre(null)
                                        } else {
                                            controller.selectSeriesGenre(null)
                                        }
                                    }
                                )
                            }
                            itemsIndexed(
                                items = genreOptions,
                                key = { idx, g -> "genre_${activeFilterMediaType.name}_${g.first}_$idx" }
                            ) { _, (gId, gLabel) ->
                                MobilePill(
                                    text = gLabel,
                                    selected = selectedGenreId == gId,
                                    onClick = {
                                        if (activeFilterMediaType == MediaType.MOVIE) {
                                            controller.selectMoviesGenre(gId)
                                        } else {
                                            controller.selectSeriesGenre(gId)
                                        }
                                    }
                                )
                            }
                        }
                        if (isGenreFilterLoading && selectedGenreId != null) {
                            Text(
                                text = s.homeGenreLoading,
                                color = MobilePalette.TextSecondary,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = horizontalPad)
                            )
                        }
                    }
                }
            }

            // Hero Spotlight Card
            if (heroItem != null) {
                item(key = "hero_${heroItem.type.name}_${heroItem.id}") {
                    MobileHeroSpotlightCard(
                        item = heroItem,
                        clearLogoUrl = heroClearLogoUrl,
                        httpClient = controller.httpClient,
                        isTablet = layoutClass != MobileLayoutClass.COMPACT,
                        onPlayOrOpen = { onOpenMedia(heroItem) },
                        onToggleFavorite = { controller.toggleWatchlist(heroItem) },
                        isFavorite = controller.watchlist.collectAsState().value.any { it.id == heroItem.id },
                        modifier = Modifier.padding(horizontal = horizontalPad)
                    )
                }
            }

            // Continue Watching / Up Next (Wide 16:9 cards)
            if (filteredUpNext.isNotEmpty()) {
                item(key = "row_up_next") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = s.homeRowContinueWatching,
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = horizontalPad)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = horizontalPad),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            itemsIndexed(
                                items = filteredUpNext,
                                key = { idx, up -> "upnext_${up.type.name}_${up.id}_$idx" }
                            ) { _, up ->
                                MobileUpNextCard(
                                    item = up,
                                    httpClient = controller.httpClient,
                                    onClick = { onPlayUpNext(up) },
                                    onDismiss = {
                                        controller.dismissFromContinueWatching(
                                            up.type,
                                            if (up.type == WatchedType.EPISODE) (up.showTmdbId ?: up.tmdbId) else up.tmdbId
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Standard 2:3 Poster Rows
            catalogRows.forEachIndexed { rowIdx, (rowTitle, items) ->
                item(key = "catalog_row_${filter.name}_$rowIdx") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = rowTitle,
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = horizontalPad)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = horizontalPad),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            itemsIndexed(
                                items = items,
                                key = { idx, media -> "row_${rowIdx}_${media.type.name}_${media.id}_$idx" }
                            ) { _, media ->
                                val isOffline = media.tmdbId?.let { "${media.type.name}_$it" in offlineKeySet } == true
                                val ratingBadge = if (media.voteAverage > 0.0) {
                                    "${(media.voteAverage * 10.0).roundToInt()} %"
                                } else null
                                MobilePosterCard(
                                    summary = media,
                                    httpClient = controller.httpClient,
                                    onClick = { onOpenMedia(media) },
                                    topLeftBadge = if (isOffline) s.mediaOfflineBadge else null,
                                    topRightBadge = ratingBadge,
                                    modifier = Modifier.width(posterWidth)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileHeroSpotlightCard(
    item: MediaSummary,
    clearLogoUrl: String?,
    httpClient: HttpClient,
    isTablet: Boolean,
    onPlayOrOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
    isFavorite: Boolean,
    modifier: Modifier = Modifier
) {
    val s = LocalKelpStrings.current
    val shape = RoundedCornerShape(14.dp)
    val aspect = if (isTablet) 16f / 7.5f else 4f / 4.8f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(aspect)
            .clip(shape)
            .background(MobilePalette.Surface)
            .border(1.dp, Color.White.copy(alpha = 0.14f), shape)
            .clickable(onClick = onPlayOrOpen)
    ) {
        KelpAsyncImage(
            url = if (isTablet) (item.backdropUrl ?: item.posterUrl) else (item.posterUrl ?: item.backdropUrl),
            contentDescription = item.title,
            httpClient = httpClient,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.38f to Color.Black.copy(alpha = 0.18f),
                        0.72f to Color.Black.copy(alpha = 0.78f),
                        1.0f to Color.Black.copy(alpha = 0.96f)
                    )
                )
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!clearLogoUrl.isNullOrBlank()) {
                KelpAsyncImage(
                    url = clearLogoUrl,
                    contentDescription = item.title,
                    httpClient = httpClient,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .widthIn(max = 220.dp)
                        .heightIn(max = 62.dp),
                    fallbackContent = {
                        Text(
                            text = item.title,
                            color = Color.White,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            } else {
                Text(
                    text = item.title,
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val metaParts = buildList {
                add(if (item.type == MediaType.SERIES) s.mediaSeries else s.mediaMovie)
                if (item.year.isNotBlank()) add(item.year)
                if (item.genres.isNotEmpty()) add(item.genres.take(2).joinToString(", "))
                if (item.voteAverage > 0.0) add(s.ratingPercent((item.voteAverage * 10.0).roundToInt()))
            }
            Text(
                text = metaParts.joinToString("  •  "),
                color = Color.White.copy(alpha = 0.84f),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (item.overview.isNotBlank()) {
                Text(
                    text = item.overview,
                    color = MobilePalette.TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MobilePrimaryButton(
                    text = s.homeOpenAndPlay,
                    icon = KelpIconType.PLAY,
                    onClick = onPlayOrOpen,
                    modifier = Modifier.weight(1f),
                    height = 42.dp
                )
                MobileSecondaryButton(
                    text = if (isFavorite) s.homeInFavorites else s.homeFavorites,
                    icon = if (isFavorite) KelpIconType.CHECK else KelpIconType.PLUS,
                    onClick = onToggleFavorite,
                    height = 42.dp
                )
            }
        }
    }
}

@Composable
private fun MobileUpNextCard(
    item: UpNextItem,
    httpClient: HttpClient,
    onClick: () -> Unit,
    onDismiss: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(236.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(10.dp))
                .background(MobilePalette.Surface)
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
        ) {
            val hasRealBackdrop = !item.backdropUrl.isNullOrBlank() && item.backdropUrl != item.posterUrl
            KelpAsyncImage(
                url = if (hasRealBackdrop) item.backdropUrl else item.posterUrl,
                contentDescription = item.title,
                httpClient = httpClient,
                contentScale = if (hasRealBackdrop) ContentScale.Crop else ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.15f),
                            1.0f to Color.Black.copy(alpha = 0.72f)
                        )
                    )
            )

            // Play indicator in center
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.92f)),
                contentAlignment = Alignment.Center
            ) {
                KelpIcon(icon = KelpIconType.PLAY, color = Color.Black, size = 18.dp)
            }

            // Dismiss button top-right
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.72f))
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center
            ) {
                KelpIcon(icon = KelpIconType.CLOSE, color = Color.White, size = 12.dp)
            }

            // Progress bar bottom
            if (item.progress > 0.01) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color.Black.copy(alpha = 0.65f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(item.progress.toFloat().coerceIn(0f, 1f))
                            .background(Color.White)
                    )
                }
            }
        }

        Text(
            text = item.title,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = item.subtitle,
            color = MobilePalette.TextSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
