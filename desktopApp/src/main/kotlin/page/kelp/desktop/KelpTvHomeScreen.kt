package page.kelp.desktop

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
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
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType

internal data class TvCatalogSection(
    val id: String,
    val title: String,
    val items: List<MediaSummary>
)

/**
 * Desktop Main Discovery Screen (Domů / Filmy / Seriály).
 *
 * Uses uniform horizontal `16:9` media cards across all rows:
 * - Zero dimming of unfocused rows or cards (`alpha = 1f` everywhere).
 * - Every movie and series widget is a horizontal `16:9` card (`320.dp × 180.dp`) with backdrop artwork,
 *   dark bottom gradient, Clear Art logo (or bold title fallback), rating pill, and crisp metadata + short synopsis underneath.
 * - Each row header includes `‹` / `›` scroll buttons alongside native mouse wheel/trackpad scrolling and keyboard navigation.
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
    val fallbackFirstWidgetFocusRequester = remember { FocusRequester() }
    val firstWidgetFocusRequester = contentEntryFocusRequester ?: fallbackFirstWidgetFocusRequester
    val columnListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val backdropLookup = remember(feed) {
        buildMap<String, String> {
            val allKnown = feed.trending + feed.popularMovies + feed.popularTv +
                feed.topRatedMovies + feed.topRatedTv + feed.recommended + feed.newlyAddedFromCatalogs
            for (item in allKnown) {
                val bd = item.backdropUrl ?: item.posterUrl
                if (!bd.isNullOrBlank()) {
                    put(item.id, bd)
                    item.tmdbId?.let { put("tmdb:$it", bd) }
                }
            }
        }
    }

    val sections = remember(feed, filterType, backdropLookup) {
        buildList {
            val upNextSummaries = feed.upNext.map { up ->
                val resolvedType = if (up.type == WatchedType.EPISODE) MediaType.SERIES else MediaType.MOVIE
                val tmdbKey = "tmdb:${up.showTmdbId ?: up.tmdbId}"
                val resolvedBackdrop = backdropLookup[tmdbKey] ?: up.posterUrl
                MediaSummary(
                    id = tmdbKey,
                    tmdbId = up.showTmdbId ?: up.tmdbId,
                    title = up.title,
                    type = resolvedType,
                    posterUrl = up.posterUrl,
                    backdropUrl = resolvedBackdrop,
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

    LaunchedEffect(shouldRequestInitialFocus) {
        if (shouldRequestInitialFocus) {
            onInitialFocusConsumed()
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
                isTopRowWhenNoneFocused = sectionIndex == 0,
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
 * Desktop All-Horizontal (`16:9`) Media Row:
 * - Every movie and series widget in the row is a horizontal `16:9` card (`320.dp × 180.dp`).
 * - Displays `16:9` backdrop image (`backdropUrl ?: posterUrl`), bottom dark gradient, Clear Art logo
 *   (or bold title fallback), rating badge, and crisp metadata + short synopsis below each card.
 * - Includes `‹` / `›` header buttons for smooth mouse scrolling alongside native trackpad/wheel scrolling.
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
    leftAnchorMargin: Dp = 48.dp,
    leftExitFocusRequester: FocusRequester? = null,
    rowFocusRequester: FocusRequester? = null,
    onMoveRowUp: (() -> Unit)? = null,
    onMoveRowDown: (() -> Unit)? = null
) {
    if (items.isEmpty()) return

    val rowListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val itemFocusRequesters = remember(items.size, rowFocusRequester) {
        List(items.size) { idx ->
            if (idx == 0 && rowFocusRequester != null) rowFocusRequester else FocusRequester()
        }
    }

    val canScrollLeft by remember {
        derivedStateOf {
            rowListState.firstVisibleItemIndex > 0 || rowListState.firstVisibleItemScrollOffset > 0
        }
    }
    val canScrollRight by remember(items.size) {
        derivedStateOf {
            val layoutInfo = rowListState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible < items.lastIndex
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        // Row Header + Horizontal Scroll Buttons
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = leftAnchorMargin, end = 48.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )

            if (items.size > 3) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DesktopRowScrollButton(
                        icon = KelpIconType.ARROW_LEFT,
                        enabled = canScrollLeft,
                        onClick = {
                            coroutineScope.launch {
                                val target = (rowListState.firstVisibleItemIndex - 3).coerceAtLeast(0)
                                rowListState.animateScrollToItem(target)
                            }
                        }
                    )
                    DesktopRowScrollButton(
                        icon = KelpIconType.ARROW_RIGHT,
                        enabled = canScrollRight,
                        onClick = {
                            coroutineScope.launch {
                                val target = (rowListState.firstVisibleItemIndex + 3).coerceAtMost(items.lastIndex)
                                rowListState.animateScrollToItem(target)
                            }
                        }
                    )
                }
            }
        }

        // Uniform Horizontal 16:9 Media Cards Row
        LazyRow(
            state = rowListState,
            userScrollEnabled = true,
            contentPadding = PaddingValues(start = leftAnchorMargin, end = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            itemsIndexed(
                items = items,
                key = { _, item -> "${title}_horiz_${item.id}" }
            ) { itemIndex, item ->
                val clearLogoKey = item.tmdbId?.let { "${item.type.name}:$it" }
                val clearLogoUrl = clearLogoKey?.let { clearLogoMap[it] }
                val seasonCount = item.tmdbId?.let { seasonCountMap[it] }

                LaunchedEffect(item.id) {
                    onRequestClearLogo(item)
                    if (item.type == MediaType.SERIES) {
                        onRequestSeasonCount(item)
                    }
                }

                DesktopHorizontalMediaCard(
                    item = item,
                    clearLogoUrl = clearLogoUrl,
                    seasonCount = seasonCount,
                    httpClient = httpClient,
                    focusRequester = itemFocusRequesters.getOrNull(itemIndex),
                    onFocusChanged = { focused ->
                        onRowFocusChanged(focused)
                    },
                    onKeyLeft = {
                        if (itemIndex > 0) {
                            val prevIdx = itemIndex - 1
                            coroutineScope.launch {
                                rowListState.animateScrollToItem((prevIdx - 1).coerceAtLeast(0))
                            }
                            runCatching { itemFocusRequesters.getOrNull(prevIdx)?.requestFocus() }
                            true
                        } else if (leftExitFocusRequester != null) {
                            runCatching { leftExitFocusRequester.requestFocus() }
                            true
                        } else {
                            true
                        }
                    },
                    onKeyRight = {
                        if (itemIndex < items.lastIndex) {
                            val nextIdx = itemIndex + 1
                            coroutineScope.launch {
                                rowListState.animateScrollToItem((nextIdx - 1).coerceAtLeast(0))
                            }
                            runCatching { itemFocusRequesters.getOrNull(nextIdx)?.requestFocus() }
                            true
                        } else {
                            true
                        }
                    },
                    onKeyUp = {
                        if (onMoveRowUp != null) {
                            onMoveRowUp()
                            true
                        } else if (isFirstRow && topBarActiveTabFocusRequester != null) {
                            runCatching { topBarActiveTabFocusRequester.requestFocus() }
                            true
                        } else {
                            false
                        }
                    },
                    onKeyDown = {
                        if (onMoveRowDown != null) {
                            onMoveRowDown()
                            true
                        } else {
                            false
                        }
                    },
                    onClick = { onItemClick(item) }
                )
            }
        }
    }
}

/**
 * Desktop Horizontal (`16:9`) Media Widget (`320.dp` wide):
 * - Top `320.dp × 180.dp` (`16:9`) backdrop thumbnail with smooth dark bottom gradient,
 *   Clear Art logo (or bold title fallback), and rating/type badge.
 * - Bottom metadata block with crisp title, tags (`Žánr • Rok • Řady • Hodnocení %`), and 2-line overview.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DesktopHorizontalMediaCard(
    item: MediaSummary,
    clearLogoUrl: String?,
    seasonCount: Int?,
    httpClient: HttpClient,
    focusRequester: FocusRequester? = null,
    onFocusChanged: (Boolean) -> Unit = {},
    onKeyLeft: () -> Boolean = { false },
    onKeyRight: () -> Boolean = { false },
    onKeyUp: () -> Boolean = { false },
    onKeyDown: () -> Boolean = { false },
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    var isFocused by remember { mutableStateOf(false) }
    val isActive = isHovered || (DesktopInputMode.isKeyboard && isFocused)

    val scale by animateFloatAsState(
        targetValue = if (isActive) 1.03f else 1.0f,
        animationSpec = tween(durationMillis = 140),
        label = "desktopHorizontalCardScale"
    )

    val cardShape = RoundedCornerShape(10.dp)
    val borderStroke = if (isActive) {
        BorderStroke(2.dp, Color.White)
    } else {
        BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
    }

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

            if (item.type == MediaType.SERIES && seasonCount != null && seasonCount > 0) {
                val label = when {
                    seasonCount == 1 -> "1 řada"
                    seasonCount in 2..4 -> "$seasonCount řady"
                    else -> "$seasonCount řad"
                }
                add(label)
            }

            if (item.voteAverage > 0.0) {
                val pct = (item.voteAverage * 10.0).roundToInt().coerceIn(10, 99)
                add("$pct %")
            }
        }
    }

    Column(
        modifier = Modifier
            .width(320.dp)
            .padding(vertical = 4.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { state ->
                isFocused = state.isFocused
                onFocusChanged(state.isFocused)
            }
            .onPreviewKeyEvent { event ->
                if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                    when (event.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> onKeyLeft()
                        KeyEvent.KEYCODE_DPAD_RIGHT -> onKeyRight()
                        KeyEvent.KEYCODE_DPAD_UP -> onKeyUp()
                        KeyEvent.KEYCODE_DPAD_DOWN -> onKeyDown()
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            onClick()
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
            .hoverable(interactionSource)
            .focusable(interactionSource = interactionSource)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 16:9 Horizontal Artwork Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .scale(scale)
                .clip(cardShape)
                .background(TvPalette.SurfaceCard, cardShape)
                .border(borderStroke, cardShape)
        ) {
            TvAsyncPoster(
                url = item.backdropUrl ?: item.posterUrl,
                contentDescription = item.title,
                titleFallback = item.title,
                httpClient = httpClient,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            // Bottom dark gradient for Clear Art / Title legibility
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.18f),
                                Color.Black.copy(alpha = 0.84f)
                            )
                        )
                    )
            )

            // Top-right media type / rating badge
            val badgeText = remember(item) {
                if (item.voteAverage > 0.0) {
                    "${(item.voteAverage * 10.0).roundToInt().coerceIn(10, 99)} %"
                } else {
                    if (item.type == MediaType.SERIES) "SERIÁL" else "FILM"
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(
                    text = badgeText,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            // Bottom-left Clear Art logo (or bold title fallback)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 14.dp, bottom = 12.dp, end = 14.dp)
                    .widthIn(max = 220.dp)
            ) {
                if (!clearLogoUrl.isNullOrBlank()) {
                    KelpAsyncImage(
                        url = clearLogoUrl,
                        contentDescription = item.title,
                        httpClient = httpClient,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .widthIn(max = 185.dp)
                            .heightIn(max = 56.dp),
                        fallbackContent = {
                            Text(
                                text = item.title,
                                color = Color.White,
                                fontSize = 17.sp,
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
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Metadata block directly under the 16:9 card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = item.title,
                color = if (isActive) Color.White else Color.White.copy(alpha = 0.92f),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (tags.isNotEmpty()) {
                Text(
                    text = tags.joinToString("  •  "),
                    color = TvPalette.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (item.overview.isNotBlank()) {
                Text(
                    text = item.overview,
                    color = TvPalette.TextMuted,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DesktopRowScrollButton(
    icon: KelpIconType,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()

    val bgColor = when {
        !enabled -> Color(0xFF141414).copy(alpha = 0.45f)
        isHovered -> Color.White
        else -> Color(0xFF1F1F1F)
    }
    val iconColor = when {
        !enabled -> Color.White.copy(alpha = 0.25f)
        isHovered -> Color.Black
        else -> Color.White
    }

    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(bgColor, CircleShape)
            .border(
                width = 1.dp,
                color = if (enabled) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.06f),
                shape = CircleShape
            )
            .then(
                if (enabled) {
                    Modifier
                        .hoverable(interactionSource)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = onClick
                        )
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        KelpIcon(
            icon = icon,
            color = iconColor,
            size = 13.dp
        )
    }
}

/**
 * Metadata tags row (`Drama • 2024 • 2 řady • 84 %`) + 2–3 line synopsis.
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
        modifier = modifier.widthIn(max = 520.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = item.title,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "•",
                color = TvPalette.TextMuted,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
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
                    color = Color.White.copy(alpha = 0.90f),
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
