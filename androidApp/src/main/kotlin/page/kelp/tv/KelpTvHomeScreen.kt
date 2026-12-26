package page.kelp.tv

import android.view.KeyEvent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.ktor.client.HttpClient
import kotlin.math.roundToInt
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.UpNextItem
import page.kelp.core.model.WatchedType
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpAsyncImage

internal data class TvCatalogSection(
    val id: String,
    val title: String,
    val items: List<MediaSummary>
)

private const val DIMMED_WIDGET_ALPHA = 0.38f
private const val DIMMED_TEXT_ALPHA = 0.42f

/**
 * Android TV Main Discovery Screen with left-pinned 16:9 spotlight expansion.
 *
 * Key behavior:
 * 1. The focused item in a row stays at a fixed left position (`x = 56.dp`) as a `16:9`
 *    card (`398.dp × 224.dp`) with Clear Art on the bottom-left and metadata + synopsis below it.
 * 2. When `selectedIndex > 0` (the user has scrolled right past 1+ items), the previous item
 *    (`items[selectedIndex - 1]`) peeks in on the left behind the focused card (`0.dp..42.dp`)
 *    so the user clearly sees they are not at the start of the row.
 * 3. Visual spotlight: only the actively focused `16:9` card and its metadata/description text
 *    below it shine at `100%` brightness (`alpha = 1f`). All other widgets in the current row,
 *    all widgets in other rows, and the preview card + text when focus is in the top navigation bar
 *    are dimmed (`alpha = 0.38f..0.42f`).
 * 4. Pressing D-pad Up from the first row focuses the genre chip bar (on Movies/Series) or the
 *    currently active tab in the top bar (on Home).
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvHomeDiscoveryScreen(
    controller: KelpAppController,
    filterType: MediaType? = null,
    isScreenActive: Boolean = true,
    shouldRequestInitialFocus: Boolean = false,
    onInitialFocusConsumed: () -> Unit = {},
    onOpenMedia: (MediaSummary) -> Unit,
    onPlayMediaDirect: (MediaSummary) -> Unit,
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

    val selectedGenreId = when (filterType) {
        MediaType.MOVIE -> selectedMoviesGenreId
        MediaType.SERIES -> selectedSeriesGenreId
        null -> null
    }
    val genreOptions = remember(filterType, activeProfile.isKids, s) {
        if (filterType != null) controller.availableGenresFor(filterType, s) else emptyList()
    }
    val hasGenreBar = filterType != null && genreOptions.isNotEmpty()
    val genreChipEntries = remember(genreOptions, s) {
        if (genreOptions.isEmpty()) emptyList()
        else listOf(null to s.homeRowGenreAll) + genreOptions.map { (id, label) -> id as Int? to label }
    }
    val genreChipRequesters = remember(genreChipEntries.size) {
        List(genreChipEntries.size) { FocusRequester() }
    }
    val activeGenreChipIndex = genreChipEntries.indexOfFirst { it.first == selectedGenreId }.coerceAtLeast(0)

    val topBarActiveTabFocusRequester = LocalTvActiveTabFocusRequester.current
    val contentEntryFocusRequester = LocalTvContentEntryFocusRequester.current
    val isTopBarFocused = LocalTvIsTopBarFocused.current
    val fallbackFirstWidgetFocusRequester = remember { FocusRequester() }
    val firstWidgetFocusRequester = contentEntryFocusRequester ?: fallbackFirstWidgetFocusRequester
    val columnListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val sections = remember(
        feed,
        offlineDownloads,
        filterType,
        selectedGenreId,
        genreFilteredMovies,
        genreFilteredSeries,
        s
    ) {
        buildList {
            val upNextSummaries = feed.upNext.map { up ->
                val resolvedType = if (up.type == WatchedType.EPISODE) MediaType.SERIES else MediaType.MOVIE
                MediaSummary(
                    id = "tmdb:${up.showTmdbId ?: up.tmdbId}",
                    tmdbId = up.showTmdbId ?: up.tmdbId,
                    title = up.title,
                    type = resolvedType,
                    posterUrl = up.posterUrl,
                    backdropUrl = up.backdropUrl?.takeIf { it.isNotBlank() && it != up.posterUrl },
                    overview = up.subtitle
                )
            }.filter { filterType == null || it.type == filterType }

            val offlineReadySummaries = offlineDownloads
                .filter { it.isCompleted && (filterType == null || it.mediaType == filterType) }
                .distinctBy { "${it.mediaType.name}_${it.tmdbId}" }
                .map { it.toMediaSummary() }
                .take(20)

            val trendingFiltered = feed.trending.filter { filterType == null || it.type == filterType }
            val newlyAddedFiltered = feed.newlyAddedFromCatalogs.filter { filterType == null || it.type == filterType }
            val recommendedFiltered = feed.recommended.filter { filterType == null || it.type == filterType }

            // Active TMDb genre filter results pinned at the very top when selected on Movies/Series
            if (selectedGenreId != null && filterType != null) {
                val filteredGenreItems = if (filterType == MediaType.MOVIE) genreFilteredMovies else genreFilteredSeries
                if (filteredGenreItems.isNotEmpty()) {
                    val gName = s.genreName(selectedGenreId).ifBlank { s.commonAll }
                    add(TvCatalogSection("genre_active_${filterType.name}_$selectedGenreId", s.homeGenreResultsTitle(gName), filteredGenreItems))
                }
            }

            when (filterType) {
                MediaType.MOVIE -> {
                    if (upNextSummaries.isNotEmpty()) {
                        add(TvCatalogSection("movies_continue", s.homeRowContinueWatching, upNextSummaries))
                    }
                    val trendingMovies = feed.trendingMovies.ifEmpty { trendingFiltered }
                    if (trendingMovies.isNotEmpty()) {
                        add(TvCatalogSection("movies_trending", s.homeRowTrendingMovies, trendingMovies))
                    }
                    if (feed.nowPlayingMovies.isNotEmpty()) {
                        add(TvCatalogSection("movies_now_playing", s.homeRowNowInTheaters, feed.nowPlayingMovies))
                    }
                    if (feed.popularMovies.isNotEmpty()) {
                        add(TvCatalogSection("movies_popular", s.homeRowPopularMovies, feed.popularMovies))
                    }
                    if (feed.upcomingMovies.isNotEmpty()) {
                        add(TvCatalogSection("movies_upcoming", s.homeRowUpcomingMovies, feed.upcomingMovies))
                    }
                    if (feed.topRatedMovies.isNotEmpty()) {
                        add(TvCatalogSection("movies_top", s.homeRowTopRatedMovies, feed.topRatedMovies))
                    }
                    if (offlineReadySummaries.isNotEmpty()) {
                        add(TvCatalogSection("movies_offline", s.homeRowOfflineReady, offlineReadySummaries))
                    }
                    feed.genreShowcaseRows.filter { it.mediaTypeFilter == MediaType.MOVIE }.forEach { row ->
                        add(TvCatalogSection(row.id, row.title, row.items))
                    }
                    feed.addonCatalogRows.filter { it.mediaTypeFilter == null || it.mediaTypeFilter == MediaType.MOVIE }.forEach { row ->
                        add(TvCatalogSection(row.id, row.title, row.items))
                    }
                    if (feed.addonCatalogRows.none { it.mediaTypeFilter == MediaType.MOVIE } && newlyAddedFiltered.isNotEmpty()) {
                        add(TvCatalogSection("movies_new", s.homeRowNewlyAddedMovies, newlyAddedFiltered))
                    }
                }

                MediaType.SERIES -> {
                    if (upNextSummaries.isNotEmpty()) {
                        add(TvCatalogSection("series_continue", s.homeRowContinueWatching, upNextSummaries))
                    }
                    val trendingSeries = feed.trendingTv.ifEmpty { trendingFiltered }
                    if (trendingSeries.isNotEmpty()) {
                        add(TvCatalogSection("series_trending", s.homeRowTrendingSeries, trendingSeries))
                    }
                    if (feed.onTheAirTv.isNotEmpty()) {
                        add(TvCatalogSection("series_on_air", s.homeRowOnTheAirSeries, feed.onTheAirTv))
                    }
                    if (feed.popularTv.isNotEmpty()) {
                        add(TvCatalogSection("series_popular", s.homeRowPopularSeries, feed.popularTv))
                    }
                    if (feed.topRatedTv.isNotEmpty()) {
                        add(TvCatalogSection("series_top", s.homeRowTopRatedSeries, feed.topRatedTv))
                    }
                    if (offlineReadySummaries.isNotEmpty()) {
                        add(TvCatalogSection("series_offline", s.homeRowOfflineReady, offlineReadySummaries))
                    }
                    feed.genreShowcaseRows.filter { it.mediaTypeFilter == MediaType.SERIES }.forEach { row ->
                        add(TvCatalogSection(row.id, row.title, row.items))
                    }
                    feed.addonCatalogRows.filter { it.mediaTypeFilter == null || it.mediaTypeFilter == MediaType.SERIES }.forEach { row ->
                        add(TvCatalogSection(row.id, row.title, row.items))
                    }
                    if (feed.addonCatalogRows.none { it.mediaTypeFilter == MediaType.SERIES } && newlyAddedFiltered.isNotEmpty()) {
                        add(TvCatalogSection("series_new", s.homeRowNewlyAddedSeries, newlyAddedFiltered))
                    }
                }

                null -> {
                    val yourNextWatch = (upNextSummaries + trendingFiltered).distinctBy { "${it.type.name}_${it.id}" }
                    if (yourNextWatch.isNotEmpty()) {
                        add(TvCatalogSection("home_next_watch", s.homeRowRecommendedToWatch, yourNextWatch))
                    }
                    if (offlineReadySummaries.isNotEmpty()) {
                        add(TvCatalogSection("home_offline", s.homeRowOfflineReady, offlineReadySummaries))
                    }
                    if (feed.nowPlayingMovies.isNotEmpty()) {
                        add(TvCatalogSection("home_now_playing", s.homeRowNowInTheaters, feed.nowPlayingMovies))
                    }
                    if (feed.onTheAirTv.isNotEmpty()) {
                        add(TvCatalogSection("home_on_air", s.homeRowOnTheAirSeries, feed.onTheAirTv))
                    }
                    val topPicks = (recommendedFiltered + feed.popularTv + feed.popularMovies)
                        .distinctBy { "${it.type.name}_${it.id}" }
                    if (topPicks.isNotEmpty()) {
                        add(TvCatalogSection("home_top_picks", s.homeRowTopPickToday, topPicks))
                    }
                    if (feed.popularMovies.isNotEmpty()) {
                        add(TvCatalogSection("home_movies", s.homeRowPopularMovies, feed.popularMovies))
                    }
                    if (feed.popularTv.isNotEmpty()) {
                        add(TvCatalogSection("home_series", s.homeRowPopularSeries, feed.popularTv))
                    }
                    if (feed.upcomingMovies.isNotEmpty()) {
                        add(TvCatalogSection("home_upcoming", s.homeRowUpcomingMovies, feed.upcomingMovies))
                    }
                    feed.genreShowcaseRows.take(3).forEach { row ->
                        add(TvCatalogSection("home_${row.id}", row.title, row.items))
                    }
                    feed.addonCatalogRows.forEach { row ->
                        add(TvCatalogSection("home_${row.id}", row.title, row.items))
                    }
                    if (feed.addonCatalogRows.isEmpty() && newlyAddedFiltered.isNotEmpty()) {
                        add(TvCatalogSection("home_new", s.homeRowNewlyAdded, newlyAddedFiltered))
                    }
                }
            }
        }
    }

    var focusedSectionIndex by remember { mutableIntStateOf(-1) }
    var lastRememberedSectionIndex by remember { mutableIntStateOf(0) }
    val activeEntryRowIndex = lastRememberedSectionIndex.coerceIn(0, (sections.size - 1).coerceAtLeast(0))
    val rowFocusRequesters = remember(sections.size, firstWidgetFocusRequester, activeEntryRowIndex) {
        List(sections.size) { idx ->
            if (idx == activeEntryRowIndex) firstWidgetFocusRequester else FocusRequester()
        }
    }

    LaunchedEffect(filterType) {
        focusedSectionIndex = -1
        lastRememberedSectionIndex = 0
        runCatching { columnListState.scrollToItem(0) }
    }

    if (sections.isEmpty()) {
        LaunchedEffect(shouldRequestInitialFocus, isScreenActive) {
            if (isScreenActive && shouldRequestInitialFocus) {
                withFrameNanos { }
                runCatching { firstWidgetFocusRequester.requestFocus() }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(TvPalette.Background)
                .focusRequester(firstWidgetFocusRequester)
                .focusable(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (feed.isLoading) s.homeLoadingFeed else s.homeEmptyTitles,
                color = TvPalette.TextSecondary,
                fontSize = 16.sp
            )
        }
        return
    }

    val listIndexOffset = if (hasGenreBar) 1 else 0

    // Automatically focus the active row on initial launch AND whenever returning to this screen
    // from Detail, Player, Settings, or another tab (whenever top bar does not hold focus).
    LaunchedEffect(isScreenActive, shouldRequestInitialFocus, sections.isNotEmpty()) {
        if (isScreenActive && !isTopBarFocused && sections.isNotEmpty() && sections.first().items.isNotEmpty()) {
            val targetRow = lastRememberedSectionIndex.coerceIn(0, sections.lastIndex)
            val lazyTarget = targetRow + listIndexOffset
            focusedSectionIndex = targetRow
            if (columnListState.layoutInfo.visibleItemsInfo.none { it.index == lazyTarget }) {
                runCatching { columnListState.scrollToItem(lazyTarget) }
            }
            for (attempt in 0 until 6) {
                withFrameNanos { }
                val focused = runCatching {
                    rowFocusRequesters.getOrNull(targetRow)?.requestFocus()
                    true
                }.getOrDefault(false)
                if (focused) {
                    if (shouldRequestInitialFocus) {
                        onInitialFocusConsumed()
                    }
                    break
                }
            }
        }
    }

    fun moveFocusToRowImmediate(targetIdx: Int) {
        focusedSectionIndex = targetIdx
        lastRememberedSectionIndex = targetIdx
        val lazyIdx = targetIdx + listIndexOffset
        val isTargetComposed = columnListState.layoutInfo.visibleItemsInfo.any { it.index == lazyIdx }
        if (isTargetComposed) {
            runCatching { rowFocusRequesters.getOrNull(targetIdx)?.requestFocus() }
            coroutineScope.launch {
                runCatching { columnListState.animateScrollToItem(lazyIdx) }
            }
        } else {
            coroutineScope.launch {
                runCatching { columnListState.scrollToItem(lazyIdx) }
                withFrameNanos { }
                runCatching { rowFocusRequesters.getOrNull(targetIdx)?.requestFocus() }
            }
        }
    }

    LazyColumn(
        state = columnListState,
        modifier = Modifier
            .fillMaxSize()
            .background(TvPalette.Background),
        contentPadding = PaddingValues(top = 8.dp, bottom = 72.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp)
    ) {
        if (hasGenreBar) {
            item(key = "tv_genre_bar_${filterType?.name}") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 56.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(
                            items = genreChipEntries,
                            key = { idx, entry -> "genre_${filterType?.name}_${entry.first ?: "all"}_$idx" }
                        ) { idx, (gId, label) ->
                            val isSelected = selectedGenreId == gId
                            var isFocused by remember { mutableStateOf(false) }
                            Surface(
                                onClick = {
                                    if (filterType == MediaType.MOVIE) {
                                        controller.selectMoviesGenre(gId)
                                    } else {
                                        controller.selectSeriesGenre(gId)
                                    }
                                    lastRememberedSectionIndex = 0
                                },
                                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = if (isSelected) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f),
                                    contentColor = Color.White,
                                    focusedContainerColor = Color.White,
                                    focusedContentColor = Color.Black
                                ),
                                border = ClickableSurfaceDefaults.border(
                                    border = if (isSelected) {
                                        Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.55f)), shape = RoundedCornerShape(6.dp))
                                    } else {
                                        Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)), shape = RoundedCornerShape(6.dp))
                                    },
                                    focusedBorder = Border.None
                                ),
                                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                                modifier = Modifier
                                    .focusRequester(genreChipRequesters[idx])
                                    .onFocusChanged { st ->
                                        isFocused = st.isFocused
                                        if (st.isFocused) focusedSectionIndex = -1
                                    }
                                    .onPreviewKeyEvent { event ->
                                        if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                        when (event.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                runCatching { topBarActiveTabFocusRequester?.requestFocus() }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                if (sections.isNotEmpty()) {
                                                    moveFocusToRowImmediate(0)
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                if (idx > 0) runCatching { genreChipRequesters[idx - 1].requestFocus() }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                if (idx < genreChipRequesters.lastIndex) {
                                                    runCatching { genreChipRequesters[idx + 1].requestFocus() }
                                                }
                                                true
                                            }
                                            else -> false
                                        }
                                    }
                            ) {
                                Text(
                                    text = label,
                                    color = if (isFocused) Color.Black else Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = if (isSelected || isFocused) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                    if (isGenreFilterLoading && selectedGenreId != null) {
                        Text(
                            text = s.homeGenreLoading,
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(start = 56.dp)
                        )
                    }
                }
            }
        }

        itemsIndexed(
            items = sections,
            key = { sectionIndex, section -> "tv_row_${filterType?.name ?: "ALL"}_${section.id}_$sectionIndex" }
        ) { sectionIndex, section ->
            val isRowFocused = sectionIndex == focusedSectionIndex

            TvLeftPinnedPosterRow(
                title = section.title,
                items = section.items,
                isFirstRow = sectionIndex == 0,
                isRowFocused = isRowFocused,
                isTopRowWhenNoneFocused = focusedSectionIndex == -1 && sectionIndex == lastRememberedSectionIndex.coerceIn(0, sections.lastIndex),
                topBarActiveTabFocusRequester = if (hasGenreBar) genreChipRequesters.getOrNull(activeGenreChipIndex) else topBarActiveTabFocusRequester,
                controller = controller,
                onRowFocusChanged = { hasFocus ->
                    if (hasFocus) {
                        focusedSectionIndex = sectionIndex
                        lastRememberedSectionIndex = sectionIndex
                    } else if (focusedSectionIndex == sectionIndex) {
                        focusedSectionIndex = -1
                    }
                },
                onItemClick = onOpenMedia,
                rowFocusRequester = rowFocusRequesters.getOrNull(sectionIndex),
                onMoveRowUp = {
                    if (sectionIndex == 0) {
                        focusedSectionIndex = -1
                        if (hasGenreBar) {
                            coroutineScope.launch {
                                runCatching { columnListState.animateScrollToItem(0) }
                                withFrameNanos { }
                                runCatching { genreChipRequesters.getOrNull(activeGenreChipIndex)?.requestFocus() }
                            }
                        } else {
                            runCatching { topBarActiveTabFocusRequester?.requestFocus() }
                        }
                    } else {
                        moveFocusToRowImmediate(sectionIndex - 1)
                    }
                },
                onMoveRowDown = {
                    if (sectionIndex < sections.lastIndex) {
                        moveFocusToRowImmediate(sectionIndex + 1)
                    }
                }
            )
        }
    }
}

/**
 * Reusable Android TV row component used on both the Main Discovery screen and the Search screen:
 * - The active card sits at a fixed left offset (`leftAnchorMargin = 56.dp`).
 * - When `selectedIndex > 0`, the previous item (`items[selectedIndex - 1]`) peeks in on the left
 *   behind the focused card (`42.dp` wide + `14.dp` spacing = `56.dp`) so the user sees they have
 *   already scrolled past items without shifting the focused card's position.
 * - Only when `isRowFocused == true` do the focused `16:9` card and its metadata/description text
 *   below it light up to `alpha = 1.0f`; all other posters in the current row and other rows
 *   (plus the preview card and text when focus is in the top bar or search keyboard) are dimmed.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun TvLeftPinnedPosterRow(
    title: String,
    items: List<MediaSummary>,
    isFirstRow: Boolean,
    isRowFocused: Boolean,
    isTopRowWhenNoneFocused: Boolean,
    topBarActiveTabFocusRequester: FocusRequester?,
    controller: KelpAppController,
    onRowFocusChanged: (Boolean) -> Unit,
    onItemClick: (MediaSummary) -> Unit,
    leftAnchorMargin: Dp = 56.dp,
    leftExitFocusRequester: FocusRequester? = null,
    rowFocusRequester: FocusRequester? = null,
    onMoveRowUp: (() -> Unit)? = null,
    onMoveRowDown: (() -> Unit)? = null
) {
    if (items.isEmpty()) return

    val httpClient = controller.httpClient
    val tmdbClient = controller.tmdbClient
    var selectedIndex by remember(items) { mutableIntStateOf(0) }
    val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)
    val activeItem = items[safeIndex]
    val previousItem = if (safeIndex > 0) items[safeIndex - 1] else null

    val rightRailListState = rememberLazyListState(
        initialFirstVisibleItemIndex = 1.coerceAtMost(items.lastIndex)
    )

    val isExpandedPreview = isRowFocused || isTopRowWhenNoneFocused

    var clearLogoUrl by remember(activeItem.id) {
        mutableStateOf(activeItem.tmdbId?.let { tmdbClient.getCachedClearLogoUrl(activeItem.type, it) })
    }
    var seasonCount by remember(activeItem.id) {
        mutableStateOf(activeItem.tmdbId?.let { tmdbClient.getCachedSeasonCount(it) })
    }

    LaunchedEffect(activeItem.id, isExpandedPreview) {
        val tmdbId = activeItem.tmdbId ?: return@LaunchedEffect
        if (isExpandedPreview) {
            if (!tmdbClient.hasCachedClearLogo(activeItem.type, tmdbId)) {
                launch {
                    val fetched = tmdbClient.fetchClearLogoUrl(activeItem.type, tmdbId)
                    if (fetched != null) {
                        clearLogoUrl = fetched
                    }
                }
            }
            if (activeItem.type == MediaType.SERIES && !tmdbClient.hasCachedSeasonCount(tmdbId)) {
                launch {
                    val fetched = tmdbClient.fetchSeasonCount(tmdbId)
                    if (fetched != null) {
                        seasonCount = fetched
                    }
                }
            }
        }
    }

    LaunchedEffect(safeIndex) {
        val targetRightIndex = (safeIndex + 1).coerceAtMost(items.lastIndex)
        rightRailListState.animateScrollToItem(index = targetRightIndex, scrollOffset = 0)
    }

    val leftCardWidth by animateDpAsState(
        targetValue = if (isExpandedPreview) 398.dp else 150.dp,
        animationSpec = tween(durationMillis = 180),
        label = "leftCardWidth"
    )

    // Spotlight brightness: 1.0f ONLY when this row actually has D-pad focus; dimmed otherwise
    val focusedCardAlphaState = animateFloatAsState(
        targetValue = if (isRowFocused) 1f else DIMMED_WIDGET_ALPHA,
        animationSpec = tween(durationMillis = 160),
        label = "focusedCardAlpha"
    )
    val metadataTextAlphaState = animateFloatAsState(
        targetValue = if (isRowFocused) 1f else DIMMED_TEXT_ALPHA,
        animationSpec = tween(durationMillis = 160),
        label = "metadataTextAlpha"
    )

    val gapDp = 14.dp
    val peekWidthDp = (leftAnchorMargin - gapDp).coerceAtLeast(0.dp)

    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        // Row header (bright white only when this row is actively focused)
        Text(
            text = title,
            color = Color.White,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .padding(start = leftAnchorMargin, end = 48.dp, bottom = 12.dp)
                .alpha(if (isRowFocused) 1f else DIMMED_TEXT_ALPHA)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // LEFT PEEK AREA (occupies exact `leftAnchorMargin` so the focused card never shifts X position)
            if (previousItem != null && peekWidthDp > 0.dp) {
                Box(
                    modifier = Modifier
                        .width(peekWidthDp)
                        .height(224.dp)
                        .clip(RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp))
                        .alpha(DIMMED_WIDGET_ALPHA)
                        .background(TvPalette.SurfaceCard)
                ) {
                    TvAsyncPoster(
                        url = previousItem.posterUrl ?: previousItem.backdropUrl,
                        contentDescription = null,
                        httpClient = httpClient,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Spacer(modifier = Modifier.width(gapDp))
            } else {
                Spacer(modifier = Modifier.width(leftAnchorMargin))
            }

            // LEFT-PINNED ACTIVE CARD (Always at `x = leftAnchorMargin`, 100% brightness when focused)
            val baseCardModifier = if (rowFocusRequester != null) {
                Modifier.focusRequester(rowFocusRequester)
            } else {
                Modifier
            }

            Card(
                onClick = { onItemClick(activeItem) },
                shape = CardDefaults.shape(shape = RoundedCornerShape(8.dp)),
                colors = CardDefaults.colors(
                    containerColor = TvPalette.SurfaceCard,
                    focusedContainerColor = TvPalette.SurfaceCard
                ),
                scale = CardDefaults.scale(
                    scale = 1.0f,
                    focusedScale = 1.0f
                ),
                border = CardDefaults.border(
                    border = Border.None,
                    focusedBorder = Border(
                        border = BorderStroke(2.dp, Color.White),
                        shape = RoundedCornerShape(8.dp)
                    )
                ),
                modifier = baseCardModifier
                    .width(leftCardWidth)
                    .height(224.dp)
                    .graphicsLayer { alpha = focusedCardAlphaState.value }
                    .focusProperties {
                        if (isFirstRow && topBarActiveTabFocusRequester != null) {
                            up = topBarActiveTabFocusRequester
                        }
                    }
                    .onFocusChanged { state ->
                        onRowFocusChanged(state.isFocused)
                    }
                    .onPreviewKeyEvent { event ->
                        if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                            when (event.nativeKeyEvent.keyCode) {
                                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                    if (selectedIndex < items.lastIndex) {
                                        selectedIndex += 1
                                    }
                                    true
                                }

                                KeyEvent.KEYCODE_DPAD_LEFT -> {
                                    if (selectedIndex > 0) {
                                        selectedIndex -= 1
                                        true
                                    } else if (leftExitFocusRequester != null) {
                                        runCatching { leftExitFocusRequester.requestFocus() }
                                        true
                                    } else {
                                        true
                                    }
                                }

                                KeyEvent.KEYCODE_DPAD_UP -> {
                                    if (onMoveRowUp != null) {
                                        onMoveRowUp()
                                        true
                                    } else if (isFirstRow && topBarActiveTabFocusRequester != null) {
                                        runCatching { topBarActiveTabFocusRequester.requestFocus() }
                                        true
                                    } else {
                                        false
                                    }
                                }

                                KeyEvent.KEYCODE_DPAD_DOWN -> {
                                    if (onMoveRowDown != null) {
                                        onMoveRowDown()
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
                if (isExpandedPreview) {
                    Crossfade(
                        targetState = activeItem,
                        animationSpec = tween(durationMillis = 160),
                        label = "focusedBackdropCrossfade"
                    ) { currentItem ->
                        val itemLogoUrl = currentItem.tmdbId?.let {
                            tmdbClient.getCachedClearLogoUrl(currentItem.type, it)
                        } ?: clearLogoUrl

                        Box(modifier = Modifier.fillMaxSize()) {
                            val hasRealBackdrop = !currentItem.backdropUrl.isNullOrBlank() &&
                                currentItem.backdropUrl != currentItem.posterUrl
                            TvAsyncPoster(
                                url = if (hasRealBackdrop) currentItem.backdropUrl else currentItem.posterUrl,
                                contentDescription = currentItem.title,
                                httpClient = httpClient,
                                contentScale = if (hasRealBackdrop) ContentScale.Crop else ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )

                            // Bottom gradient for Clear Art legibility
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                Color.Black.copy(alpha = 0.20f),
                                                Color.Black.copy(alpha = 0.78f)
                                            )
                                        )
                                    )
                            )

                            // Clear Art ONLY (no "K FILM" / "K SERIÁL" labels)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(start = 16.dp, bottom = 14.dp, end = 16.dp)
                                    .widthIn(max = 220.dp)
                            ) {
                                if (!itemLogoUrl.isNullOrBlank()) {
                                    KelpAsyncImage(
                                        url = itemLogoUrl,
                                        contentDescription = currentItem.title,
                                        httpClient = httpClient,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .widthIn(max = 200.dp)
                                            .heightIn(max = 70.dp),
                                        fallbackContent = {
                                            Text(
                                                text = currentItem.title,
                                                color = Color.White,
                                                fontSize = 22.sp,
                                                fontWeight = FontWeight.Black,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    )
                                } else {
                                    Text(
                                        text = currentItem.title,
                                        color = Color.White,
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.Black,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // Unfocused row: clean vertical 2:3 poster with zero text
                    TvAsyncPoster(
                        url = activeItem.posterUrl ?: activeItem.backdropUrl,
                        contentDescription = null,
                        httpClient = httpClient,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Spacer(modifier = Modifier.width(gapDp))

            // RIGHT-HAND UPCOMING VERTICAL POSTERS (2:3, always dimmed at DIMMED_WIDGET_ALPHA)
            LazyRow(
                state = rightRailListState,
                userScrollEnabled = false,
                contentPadding = PaddingValues(end = 1200.dp),
                horizontalArrangement = Arrangement.spacedBy(gapDp),
                modifier = Modifier
                    .weight(1f)
                    .height(224.dp)
                    .clipToBounds()
                    .alpha(if (safeIndex < items.lastIndex) DIMMED_WIDGET_ALPHA else 0f)
                    .focusable(false)
            ) {
                itemsIndexed(
                    items = items,
                    key = { idx, item -> "${title}_right_${item.type.name}_${item.id}_$idx" }
                ) { _, posterItem ->
                    Box(
                        modifier = Modifier
                            .width(150.dp)
                            .height(224.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(TvPalette.SurfaceCard)
                    ) {
                        TvAsyncPoster(
                            url = posterItem.posterUrl ?: posterItem.backdropUrl,
                            contentDescription = null,
                            httpClient = httpClient,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }

        // Metadata Tags + Short Synopsis directly under the left-pinned expanded card
        // Dimmed when focus is in the top bar / keyboard, lights up to 1.0f when this row is focused
        if (isExpandedPreview) {
            TvFocusedMediaMetadataBlock(
                item = activeItem,
                seasonCount = seasonCount,
                modifier = Modifier
                    .padding(start = leftAnchorMargin, end = 48.dp, top = 14.dp)
                    .graphicsLayer { alpha = metadataTextAlphaState.value }
            )
        }
    }
}

/**
 * Metadata tags row (`Drama • 2024 • 2 řady • 84 %`) + 2–3 line synopsis
 * displayed directly underneath the left-pinned focused card.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun TvFocusedMediaMetadataBlock(
    item: MediaSummary,
    seasonCount: Int?,
    modifier: Modifier = Modifier
) {
    val s = LocalKelpStrings.current
    val tags = remember(item, seasonCount, s) {
        buildList {
            val primaryGenres = item.genres.take(2)
            if (primaryGenres.isNotEmpty()) {
                add(primaryGenres.joinToString(" / "))
            } else {
                add(if (item.type == MediaType.SERIES) s.mediaSeries else s.mediaMovie)
            }

            if (item.year.isNotBlank()) {
                add(item.year)
            }

            if (item.type == MediaType.SERIES) {
                if (seasonCount != null && seasonCount > 0) {
                    add(s.seasonsCount(seasonCount))
                } else {
                    add(s.mediaSeries)
                }
            }

            if (item.voteAverage > 0.0) {
                val pct = (item.voteAverage * 10.0).roundToInt().coerceIn(10, 99)
                add(s.ratingPercent(pct))
            }
        }
    }

    Column(
        modifier = modifier.widthIn(max = 460.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            tags.forEachIndexed { index, tag ->
                if (index > 0) {
                    Text(
                        text = "•",
                        color = TvPalette.TextMuted,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = tag,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (item.overview.isNotBlank()) {
            Text(
                text = item.overview,
                color = TvPalette.TextSecondary,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
