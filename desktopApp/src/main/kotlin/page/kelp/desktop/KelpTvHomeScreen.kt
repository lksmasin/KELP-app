package page.kelp.desktop

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.ktor.client.HttpClient
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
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
 * Desktop TV Main Discovery Screen modeled on the TV UI layout with full Mouse & Keyboard support.
 *
 * Key behavior:
 * 1. The focused item in a row stays at a fixed left position (`x = 56.dp`) as a `16:9`
 *    card (`398.dp × 224.dp`) with Clear Art on the bottom-left and metadata + synopsis below it.
 * 2. When `selectedIndex > 0` (the user has scrolled right past 1+ items), the previous item
 *    (`items[selectedIndex - 1]`) peeks in on the left behind the focused card (`0.dp..42.dp`)
 *    and can also be clicked with the mouse to step back.
 * 3. Clicking any upcoming vertical poster in the right-hand row with the mouse selects it into
 *    the `16:9` spotlight card and focuses the row; clicking the `16:9` card opens the media detail.
 * 4. Visual spotlight: only the actively focused `16:9` card and its metadata/description text
 *    below it shine at `100%` brightness (`alpha = 1f`).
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
    val feed by controller.discoveryFeed.collectAsState()
    val clearLogoMap = remember { mutableStateMapOf<String, String?>() }
    val seasonCountMap = remember { mutableStateMapOf<Int, Int?>() }
    val topBarActiveTabFocusRequester = LocalTvActiveTabFocusRequester.current
    val contentEntryFocusRequester = LocalTvContentEntryFocusRequester.current
    val isTopBarFocused = LocalTvIsTopBarFocused.current
    val fallbackFirstWidgetFocusRequester = remember { FocusRequester() }
    val firstWidgetFocusRequester = contentEntryFocusRequester ?: fallbackFirstWidgetFocusRequester
    val columnListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val sections = remember(feed, filterType) {
        buildList {
            val upNextSummaries = feed.upNext.map { up ->
                val resolvedType = if (up.type == WatchedType.EPISODE) MediaType.SERIES else MediaType.MOVIE
                MediaSummary(
                    id = "tmdb:${up.showTmdbId ?: up.tmdbId}",
                    tmdbId = up.showTmdbId ?: up.tmdbId,
                    title = up.title,
                    type = resolvedType,
                    posterUrl = up.posterUrl,
                    backdropUrl = up.posterUrl,
                    overview = up.subtitle
                )
            }.filter { filterType == null || it.type == filterType }

            val trendingFiltered = feed.trending.filter { filterType == null || it.type == filterType }
            val newlyAddedFiltered = feed.newlyAddedFromCatalogs.filter { filterType == null || it.type == filterType }
            val recommendedFiltered = feed.recommended.filter { filterType == null || it.type == filterType }

            when (filterType) {
                MediaType.MOVIE -> {
                    val primaryMovies = (trendingFiltered + feed.popularMovies).distinctBy { it.id }
                    if (primaryMovies.isNotEmpty()) {
                        add(TvCatalogSection("movies_next", "Doporučené filmy k přehrání", primaryMovies))
                    }
                    if (feed.popularMovies.isNotEmpty()) {
                        add(TvCatalogSection("movies_popular", "Dnešní hlavní výběr filmů", feed.popularMovies))
                    }
                    if (feed.topRatedMovies.isNotEmpty()) {
                        add(TvCatalogSection("movies_top", "Nejlépe hodnocené filmy", feed.topRatedMovies))
                    }
                    if (newlyAddedFiltered.isNotEmpty()) {
                        add(TvCatalogSection("movies_new", "Právě přidané filmy", newlyAddedFiltered))
                    }
                }

                MediaType.SERIES -> {
                    val primarySeries = (trendingFiltered + feed.popularTv).distinctBy { it.id }
                    if (primarySeries.isNotEmpty()) {
                        add(TvCatalogSection("series_next", "Doporučené seriály k přehrání", primarySeries))
                    }
                    if (feed.popularTv.isNotEmpty()) {
                        add(TvCatalogSection("series_popular", "Dnešní hlavní výběr seriálů", feed.popularTv))
                    }
                    if (feed.topRatedTv.isNotEmpty()) {
                        add(TvCatalogSection("series_top", "Nejlépe hodnocené seriály", feed.topRatedTv))
                    }
                    if (newlyAddedFiltered.isNotEmpty()) {
                        add(TvCatalogSection("series_new", "Právě přidané seriály", newlyAddedFiltered))
                    }
                }

                null -> {
                    val yourNextWatch = (upNextSummaries + trendingFiltered).distinctBy { it.id }
                    if (yourNextWatch.isNotEmpty()) {
                        add(TvCatalogSection("home_next_watch", "Doporučujeme k přehrání", yourNextWatch))
                    }
                    val topPicks = (recommendedFiltered + feed.popularTv + feed.popularMovies)
                        .distinctBy { it.id }
                    if (topPicks.isNotEmpty()) {
                        add(TvCatalogSection("home_top_picks", "Dnešní hlavní výběr pro vás", topPicks))
                    }
                    if (feed.popularMovies.isNotEmpty()) {
                        add(TvCatalogSection("home_movies", "Populární filmy", feed.popularMovies))
                    }
                    if (feed.popularTv.isNotEmpty()) {
                        add(TvCatalogSection("home_series", "Populární seriály", feed.popularTv))
                    }
                    if (newlyAddedFiltered.isNotEmpty()) {
                        add(TvCatalogSection("home_new", "Právě přidané novinky", newlyAddedFiltered))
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
                text = if (feed.isLoading) "Načítání nabídky…" else "Žádné tituly k zobrazení",
                color = TvPalette.TextSecondary,
                fontSize = 16.sp
            )
        }
        return
    }

    // Automatically focus the active row on initial launch AND whenever returning to this screen
    // from Detail, Player, Settings, or another tab (whenever top bar does not hold focus).
    LaunchedEffect(isScreenActive, shouldRequestInitialFocus, sections.isNotEmpty()) {
        if (isScreenActive && !isTopBarFocused && sections.isNotEmpty() && sections.first().items.isNotEmpty()) {
            val targetRow = lastRememberedSectionIndex.coerceIn(0, sections.lastIndex)
            focusedSectionIndex = targetRow
            if (columnListState.layoutInfo.visibleItemsInfo.none { it.index == targetRow }) {
                runCatching { columnListState.scrollToItem(targetRow) }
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
        val isTargetComposed = columnListState.layoutInfo.visibleItemsInfo.any { it.index == targetIdx }
        if (isTargetComposed) {
            runCatching { rowFocusRequesters.getOrNull(targetIdx)?.requestFocus() }
            coroutineScope.launch {
                runCatching { columnListState.animateScrollToItem(targetIdx) }
            }
        } else {
            coroutineScope.launch {
                runCatching { columnListState.scrollToItem(targetIdx) }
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
                topBarActiveTabFocusRequester = topBarActiveTabFocusRequester,
                httpClient = controller.httpClient,
                clearLogoMap = clearLogoMap,
                seasonCountMap = seasonCountMap,
                onRequestClearLogo = { item ->
                    val tmdbId = item.tmdbId ?: return@TvLeftPinnedPosterRow
                    val key = "${item.type.name}:$tmdbId"
                    if (!clearLogoMap.containsKey(key)) {
                        clearLogoMap[key] = controller.tmdbClient.fetchClearLogoUrl(item.type, tmdbId)
                    }
                },
                onRequestSeasonCount = { item ->
                    val tmdbId = item.tmdbId ?: return@TvLeftPinnedPosterRow
                    if (item.type == MediaType.SERIES && !seasonCountMap.containsKey(tmdbId)) {
                        seasonCountMap[tmdbId] = controller.tmdbClient.fetchSeasonCount(tmdbId)
                    }
                },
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
                        runCatching { topBarActiveTabFocusRequester?.requestFocus() }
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
 * Reusable TV row component used on both the Main Discovery screen and the Search screen,
 * enhanced with Desktop mouse click support on the left peek poster and right-hand upcoming posters.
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
    httpClient: HttpClient,
    clearLogoMap: Map<String, String?>,
    seasonCountMap: Map<Int, Int?>,
    onRequestClearLogo: suspend (MediaSummary) -> Unit,
    onRequestSeasonCount: suspend (MediaSummary) -> Unit,
    onRowFocusChanged: (Boolean) -> Unit,
    onItemClick: (MediaSummary) -> Unit,
    leftAnchorMargin: Dp = 56.dp,
    leftExitFocusRequester: FocusRequester? = null,
    rowFocusRequester: FocusRequester? = null,
    onMoveRowUp: (() -> Unit)? = null,
    onMoveRowDown: (() -> Unit)? = null
) {
    if (items.isEmpty()) return

    var selectedIndex by remember(items) { mutableIntStateOf(0) }
    val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)
    val activeItem = items[safeIndex]
    val previousItem = if (safeIndex > 0) items[safeIndex - 1] else null

    val rightRailListState = rememberLazyListState(
        initialFirstVisibleItemIndex = 1.coerceAtMost(items.lastIndex)
    )

    val isExpandedPreview = isRowFocused || isTopRowWhenNoneFocused

    LaunchedEffect(activeItem.id, isExpandedPreview) {
        if (isExpandedPreview) {
            onRequestClearLogo(activeItem)
            onRequestSeasonCount(activeItem)
        }
    }

    LaunchedEffect(safeIndex) {
        val targetRightIndex = (safeIndex + 1).coerceAtMost(items.lastIndex)
        rightRailListState.animateScrollToItem(index = targetRightIndex, scrollOffset = 0)
    }

    val clearLogoKey = activeItem.tmdbId?.let { "${activeItem.type.name}:$it" }
    val clearLogoUrl = clearLogoKey?.let { clearLogoMap[it] }

    val leftCardWidth by animateDpAsState(
        targetValue = if (isExpandedPreview) 398.dp else 150.dp,
        animationSpec = tween(durationMillis = 180),
        label = "leftCardWidth"
    )

    // Spotlight brightness: 1.0f ONLY when this row actually has focus; dimmed otherwise
    val focusedCardAlpha by animateFloatAsState(
        targetValue = if (isRowFocused) 1f else DIMMED_WIDGET_ALPHA,
        animationSpec = tween(durationMillis = 160),
        label = "focusedCardAlpha"
    )
    val metadataTextAlpha by animateFloatAsState(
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
            // LEFT PEEK AREA (occupies exact `leftAnchorMargin` so the focused card never shifts X position;
            // clickable with mouse on Desktop to step back to the previous item)
            if (previousItem != null && peekWidthDp > 0.dp) {
                Box(
                    modifier = Modifier
                        .width(peekWidthDp)
                        .height(224.dp)
                        .clip(RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp))
                        .alpha(DIMMED_WIDGET_ALPHA)
                        .background(TvPalette.SurfaceCard)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable {
                            if (selectedIndex > 0) {
                                selectedIndex -= 1
                            }
                            runCatching { rowFocusRequester?.requestFocus() }
                        }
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
                    .alpha(focusedCardAlpha)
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
                        val itemLogoKey = currentItem.tmdbId?.let { "${currentItem.type.name}:$it" }
                        val itemLogoUrl = itemLogoKey?.let { clearLogoMap[it] } ?: clearLogoUrl

                        Box(modifier = Modifier.fillMaxSize()) {
                            TvAsyncPoster(
                                url = currentItem.backdropUrl ?: currentItem.posterUrl,
                                contentDescription = currentItem.title,
                                httpClient = httpClient,
                                contentScale = ContentScale.Crop,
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

            // RIGHT-HAND UPCOMING VERTICAL POSTERS (2:3, always dimmed at DIMMED_WIDGET_ALPHA;
            // clickable with mouse on Desktop to select that poster into the 16:9 spotlight card)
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
                    key = { _, item -> "${title}_right_${item.id}" }
                ) { posterIndex, posterItem ->
                    Box(
                        modifier = Modifier
                            .width(150.dp)
                            .height(224.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(TvPalette.SurfaceCard)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable {
                                selectedIndex = posterIndex
                                runCatching { rowFocusRequester?.requestFocus() }
                            }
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
            val seasonCount = activeItem.tmdbId?.let { seasonCountMap[it] }
            TvFocusedMediaMetadataBlock(
                item = activeItem,
                seasonCount = seasonCount,
                modifier = Modifier
                    .padding(start = leftAnchorMargin, end = 48.dp, top = 14.dp)
                    .alpha(metadataTextAlpha)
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
    val tags = remember(item, seasonCount) {
        buildList {
            val primaryGenres = item.genres.take(2)
            if (primaryGenres.isNotEmpty()) {
                add(primaryGenres.joinToString(" / "))
            } else {
                add(if (item.type == MediaType.SERIES) "Seriál" else "Film")
            }

            if (item.year.isNotBlank()) {
                add(item.year)
            }

            if (item.type == MediaType.SERIES) {
                if (seasonCount != null && seasonCount > 0) {
                    val label = when {
                        seasonCount == 1 -> "1 řada"
                        seasonCount in 2..4 -> "$seasonCount řady"
                        else -> "$seasonCount řad"
                    }
                    add(label)
                } else {
                    add("Seriál")
                }
            }

            if (item.voteAverage > 0.0) {
                val pct = (item.voteAverage * 10.0).roundToInt().coerceIn(10, 99)
                add("$pct %")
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

@Composable
fun TvMediaCenterScreen(
    controller: KelpAppController,
    onOpenMedia: (MediaSummary) -> Unit,
    onNavigateTab: (TvSectionTab) -> Unit,
    onOpenProfiles: () -> Unit
) {
    TvHomeDiscoveryScreen(
        controller = controller,
        filterType = null,
        onOpenMedia = onOpenMedia,
        onPlayMediaDirect = onOpenMedia,
        onPlayUpNext = {}
    )
}
