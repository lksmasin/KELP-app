package page.kelp.desktop

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import kotlinx.coroutines.delay
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.model.LiveTvSourceType
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.WatchedStatus
import page.kelp.core.model.WatchedType
import page.kelp.core.model.XmlTvParser
import page.kelp.core.platform.currentTimeMillis
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import page.kelp.ui.LiveTvViewState

private val TvDpadKeyboardRows = listOf(
    listOf("a", "b", "c", "d", "e", "f"),
    listOf("g", "h", "i", "j", "k", "l"),
    listOf("m", "n", "o", "p", "q", "r"),
    listOf("s", "t", "u", "v", "w", "x"),
    listOf("y", "z", "0", "1", "2", "3"),
    listOf("4", "5", "6", "7", "8", "9")
)

/**
 * Desktop Search Screen:
 * - Real editable underlined `BasicTextField` with instant physical keyboard typing, Enter-to-commit,
 *   and keyboard arrow navigation into results or top navigation bar.
 * - Scrollable left sidebar with content-type filters (`Všechny tituly`, `Filmy`, `Seriály`) with live counts,
 *   clean recent searches (`Nedávná vyhledávání`) with one-click Clear, and optional compact virtual keyboard.
 * - Responsive adaptive grid (`GridCells.Adaptive(260.dp)`) of crisp `16:9` cards with clean artwork
 *   (no duplicated title overlay) and crash-proof `(type, id)` LazyGrid keys.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun TvSearchScreen(
    controller: KelpAppController
) {
    val s = LocalKelpStrings.current
    val searchState by controller.searchState.collectAsState()
    val feed by controller.discoveryFeed.collectAsState()
    val history = searchState.history
    val isLoading = searchState.isSearching

    var localQuery by remember { mutableStateOf(searchState.query) }
    var selectedTypeFilter by remember { mutableStateOf<MediaType?>(null) }
    var showVirtualKeyboard by remember { mutableStateOf(false) }
    var isInputFocused by remember { mutableStateOf(false) }

    val topBarActiveTabFocusRequester = LocalTvActiveTabFocusRequester.current
    val contentEntryFocusRequester = LocalTvContentEntryFocusRequester.current
    val searchInputFocusRequester = remember { FocusRequester() }
    val firstResultPosterFocusRequester = remember { FocusRequester() }

    LaunchedEffect(searchState.query) {
        if (searchState.query != localQuery) {
            localQuery = searchState.query
        }
    }

    LaunchedEffect(localQuery) {
        if (localQuery == searchState.query) return@LaunchedEffect
        if (localQuery.isBlank()) {
            controller.executeSearch("")
        } else {
            delay(280L)
            controller.executeSearch(localQuery, commitHistory = false)
        }
    }

    val rawResults = remember(localQuery, searchState.mediaResults, feed) {
        val base = if (localQuery.isBlank()) {
            feed.trending + feed.popularMovies + feed.popularTv
        } else {
            searchState.mediaResults
        }
        base.distinctBy { "${it.type.name}_${it.id}" }
    }

    val moviesCount = remember(rawResults) { rawResults.count { it.type == MediaType.MOVIE } }
    val seriesCount = remember(rawResults) { rawResults.count { it.type == MediaType.SERIES } }

    val results = remember(rawResults, selectedTypeFilter) {
        if (selectedTypeFilter == null) rawResults
        else rawResults.filter { it.type == selectedTypeFilter }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(TvPalette.Background)
            .padding(start = 44.dp, end = 44.dp, top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(32.dp)
    ) {
        // LEFT COLUMN: Scrollable Sidebar (Categories + Recent Searches + Optional Virtual Keyboard)
        Column(
            modifier = Modifier
                .width(248.dp)
                .fillMaxHeight()
                .desktopVerticalScroll(rememberScrollState())
                .padding(top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Content Type Filter Section
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = s.searchCategories,
                    color = TvPalette.TextMuted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 2.dp)
                )

                val filterOptions = listOf(
                    Triple(null, s.searchAllTitles, rawResults.size),
                    Triple(MediaType.MOVIE, s.mediaMovies, moviesCount),
                    Triple(MediaType.SERIES, s.mediaSeriesPlural, seriesCount)
                )
                filterOptions.forEachIndexed { idx, (type, label, count) ->
                    val isSelected = selectedTypeFilter == type
                    Surface(
                        onClick = { selectedTypeFilter = type },
                        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(6.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = if (isSelected) Color(0xFF222222) else Color.Transparent,
                            focusedContainerColor = Color.White,
                            contentColor = if (isSelected) Color.White else TvPalette.TextSecondary,
                            focusedContentColor = Color.Black
                        ),
                        border = ClickableSurfaceDefaults.border(
                            border = if (isSelected) {
                                Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.30f)), RoundedCornerShape(6.dp))
                            } else {
                                Border.None
                            }
                        ),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (idx == 0 && contentEntryFocusRequester != null) {
                                    Modifier.focusRequester(contentEntryFocusRequester)
                                } else {
                                    Modifier
                                }
                            )
                            .focusProperties {
                                if (idx == 0 && topBarActiveTabFocusRequester != null) {
                                    up = topBarActiveTabFocusRequester
                                }
                                if (results.isNotEmpty()) {
                                    right = firstResultPosterFocusRequester
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = label,
                                fontSize = 14.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                            Text(
                                text = count.toString(),
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = androidx.compose.material3.LocalContentColor.current.copy(alpha = 0.72f)
                            )
                        }
                    }
                }
            }

            // Recent Searches ("Nedávná vyhledávání") + Clear Action
            if (history.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            KelpIcon(
                                icon = KelpIconType.SKIP_BACK,
                                color = TvPalette.TextMuted,
                                size = 14.dp
                            )
                            Text(
                                text = s.searchRecentSearches,
                                color = TvPalette.TextMuted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Surface(
                            onClick = { controller.clearSearchHistory() },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(4.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = Color.Transparent,
                                focusedContainerColor = Color.White,
                                contentColor = TvPalette.TextMuted,
                                focusedContentColor = Color.Black
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f)
                        ) {
                            Text(
                                text = s.commonClear,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }

                    history.take(6).forEach { term ->
                        Surface(
                            onClick = {
                                localQuery = term
                                controller.executeSearch(term, commitHistory = true)
                            },
                            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(6.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = Color.Transparent,
                                focusedContainerColor = Color.White,
                                contentColor = TvPalette.TextSecondary,
                                focusedContentColor = Color.Black
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusProperties {
                                    if (results.isNotEmpty()) {
                                        right = firstResultPosterFocusRequester
                                    }
                                }
                        ) {
                            Text(
                                text = term,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }

            // Optional toggle for On-Screen Keyboard (for mouse-only or HTPC users)
            Surface(
                onClick = { showVirtualKeyboard = !showVirtualKeyboard },
                shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(6.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = Color(0xFF161616),
                    focusedContainerColor = Color.White,
                    contentColor = TvPalette.TextSecondary,
                    focusedContentColor = Color.Black
                ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (showVirtualKeyboard) s.searchHideOsk else s.searchShowOsk,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }

            if (showVirtualKeyboard) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TvMinimalKeyButton(
                            label = s.keyboardSpace,
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp),
                            onClick = { localQuery += " " }
                        )
                        TvMinimalKeyButton(
                            label = "⌫",
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp),
                            onClick = {
                                if (localQuery.isNotEmpty()) {
                                    localQuery = localQuery.dropLast(1)
                                }
                            }
                        )
                    }
                    TvDpadKeyboardRows.forEach { rowKeys ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            rowKeys.forEach { keyChar ->
                                TvMinimalKeyButton(
                                    label = keyChar,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(32.dp),
                                    onClick = { localQuery += keyChar }
                                )
                            }
                        }
                    }
                }
            }
        }

        // RIGHT AREA: Editable Underlined Search Input + Adaptive 16:9 Results Grid
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            // Minimalist Underlined Editable Search Input Header
            Column(
                modifier = Modifier
                    .padding(bottom = 18.dp)
                    .fillMaxWidth()
                    .widthIn(max = 760.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    KelpIcon(
                        icon = KelpIconType.SEARCH,
                        color = if (isInputFocused || localQuery.isNotEmpty()) Color.White else TvPalette.TextMuted,
                        size = 18.dp
                    )

                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (localQuery.isEmpty()) {
                            Text(
                                text = s.searchPlaceholder,
                                color = TvPalette.TextMuted,
                                fontSize = 20.sp,
                                fontStyle = FontStyle.Italic,
                                fontWeight = FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = localQuery,
                            onValueChange = { localQuery = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = Color.White,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            cursorBrush = SolidColor(Color.White),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(searchInputFocusRequester)
                                .onFocusChanged { isInputFocused = it.isFocused }
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (ev.key) {
                                        Key.Enter, Key.NumPadEnter -> {
                                            controller.executeSearch(localQuery, commitHistory = true)
                                            true
                                        }
                                        Key.DirectionDown -> {
                                            if (results.isNotEmpty()) {
                                                runCatching { firstResultPosterFocusRequester.requestFocus() }
                                                true
                                            } else false
                                        }
                                        Key.DirectionUp -> {
                                            if (topBarActiveTabFocusRequester != null) {
                                                runCatching { topBarActiveTabFocusRequester.requestFocus() }
                                                true
                                            } else false
                                        }
                                        else -> false
                                    }
                                }
                        )
                    }

                    if (isLoading) {
                        Text(
                            text = s.searchSearching,
                            color = TvPalette.TextSecondary,
                            fontSize = 13.sp
                        )
                    }

                    if (localQuery.isNotEmpty()) {
                        Surface(
                            onClick = {
                                localQuery = ""
                                controller.executeSearch("")
                                runCatching { searchInputFocusRequester.requestFocus() }
                            },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = Color(0xFF222222),
                                contentColor = Color.White,
                                focusedContainerColor = Color.White,
                                focusedContentColor = Color.Black
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                KelpIcon(
                                    icon = KelpIconType.CLOSE,
                                    color = androidx.compose.material3.LocalContentColor.current,
                                    size = 12.dp
                                )
                                Text(
                                    text = s.commonClear,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (isInputFocused) 1.5.dp else 1.dp)
                        .background(
                            when {
                                isInputFocused -> Color.White.copy(alpha = 0.85f)
                                localQuery.isNotEmpty() -> Color.White.copy(alpha = 0.45f)
                                else -> Color(0xFF3A3A3A)
                            }
                        )
                )
            }

            LaunchedEffect(Unit) {
                withFrameNanos { }
                runCatching { searchInputFocusRequester.requestFocus() }
            }

            Text(
                text = if (localQuery.isBlank()) s.searchPopularTitles else s.searchResultsCount(results.size),
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 12.dp)
            )

            if (results.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = when {
                            isLoading -> s.searchSearchingTitles
                            rawResults.isNotEmpty() -> s.searchNoResultsInCategory
                            else -> s.searchNoResultsForQuery(localQuery)
                        },
                        color = TvPalette.TextSecondary,
                        fontSize = 16.sp
                    )
                }
            } else {
                DesktopLazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 260.dp),
                    contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 56.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    itemsIndexed(
                        items = results,
                        key = { index, item -> "tv_search_poster_${item.type.name}_${item.id}_$index" }
                    ) { index, item ->
                        val posterModifier = Modifier
                            .let { mod ->
                                if (index == 0) mod.focusRequester(firstResultPosterFocusRequester) else mod
                            }

                        TvSearchVerticalPosterCard(
                            item = item,
                            httpClient = controller.httpClient,
                            onClick = {
                                if (localQuery.isNotBlank()) {
                                    controller.recordSearchHistory(localQuery)
                                }
                                controller.openMediaDetail(item)
                            },
                            modifier = posterModifier
                        )
                    }
                }
            }
        }
    }
}

/**
 * Clean `16:9` media card for Search Results on Desktop:
 * - True `aspectRatio(16f / 9f)` artwork with subtle type & rating pills (zero duplicate title text overlay).
 * - Crisp title and metadata line displayed once directly below the card.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvSearchVerticalPosterCard(
    item: MediaSummary,
    httpClient: io.ktor.client.HttpClient,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalKelpStrings.current
    val ratingPct = if (item.voteAverage > 0.0) (item.voteAverage * 10.0).roundToInt().coerceIn(1, 99) else 0
    val subtitleLine = remember(item) {
        buildList {
            if (item.year.isNotBlank()) add(item.year)
            if (item.genres.isNotEmpty()) add(item.genres.take(2).joinToString(" / "))
        }.joinToString("  •  ")
    }
    val cardShape = RoundedCornerShape(10.dp)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Card(
            onClick = onClick,
            shape = CardDefaults.shape(shape = cardShape),
            colors = CardDefaults.colors(
                containerColor = TvPalette.SurfaceCard,
                focusedContainerColor = TvPalette.SurfaceCard
            ),
            scale = CardDefaults.scale(
                scale = 1.0f,
                focusedScale = 1.03f
            ),
            border = CardDefaults.border(
                border = Border(
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                    shape = cardShape
                ),
                focusedBorder = Border(
                    border = BorderStroke(2.dp, Color.White),
                    shape = cardShape
                )
            ),
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                TvAsyncPoster(
                    url = item.backdropUrl ?: item.posterUrl,
                    contentDescription = item.title,
                    titleFallback = item.title,
                    httpClient = httpClient,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (item.type == MediaType.SERIES) s.mediaSeriesBadge else s.mediaMovieBadge,
                        color = Color.White,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (ratingPct > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.Black.copy(alpha = 0.72f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "$ratingPct %",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier.padding(horizontal = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = item.title,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitleLine.isNotEmpty()) {
                Text(
                    text = subtitleLine,
                    color = TvPalette.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvMinimalKeyButton(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(6.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            focusedContainerColor = Color.White,
            contentColor = TvPalette.TextSecondary,
            focusedContentColor = Color.Black
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
