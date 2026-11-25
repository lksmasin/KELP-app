package page.kelp.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Glow
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import page.kelp.core.i18n.KelpStrings
import page.kelp.core.i18n.kelpStrings
import page.kelp.core.model.EpgProgram
import page.kelp.core.model.LiveChannel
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

private const val SEARCH_GRID_COLUMNS = 4
private const val SEARCH_DIMMED_POSTER_ALPHA = 0.50f
private const val SEARCH_IDLE_POSTER_ALPHA = 0.80f

private enum class TvSearchFilter(val mediaType: MediaType?) {
    ALL(null),
    MOVIES(MediaType.MOVIE),
    SERIES(MediaType.SERIES);

    fun localizedLabel(s: KelpStrings): String = when (this) {
        ALL -> s.commonAll
        MOVIES -> s.mediaMovies
        SERIES -> s.mediaSeriesPlural
    }
}

/**
 * Android TV 10-Foot Search Screen:
 * - Left column (236.dp): Compact borderless 6×6 keyboard (`a–z`, `0–9`) + Space/Backspace/Clear row
 *   + scrollable recent searches list that never clips on 540.dp TV viewports.
 * - Right area: Underlined search query field + category filter cycle pill,
 *   calm focused-item title/metadata strip, and a 4-column true `2:3` poster grid (`aspectRatio(2f / 3f)`)
 *   with crash-proof `(type, id)` keys and strictly trapped D-pad navigation.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun TvSearchScreen(
    controller: KelpAppController
) {
    val s = kelpStrings()
    val searchState by controller.searchState.collectAsState()
    val feed by controller.discoveryFeed.collectAsState()
    var query by remember { mutableStateOf(searchState.query) }
    var activeFilter by remember { mutableStateOf(TvSearchFilter.ALL) }
    val history = searchState.history
    val isLoading = searchState.isSearching

    LaunchedEffect(searchState.query) {
        if (searchState.query != query) {
            query = searchState.query
        }
    }

    LaunchedEffect(query) {
        if (query == searchState.query) return@LaunchedEffect
        if (query.isBlank()) {
            controller.executeSearch("")
        } else {
            delay(280L)
            controller.executeSearch(query, commitHistory = false)
        }
    }

    val topBarActiveTabFocusRequester = LocalTvActiveTabFocusRequester.current
    val contentEntryFocusRequester = LocalTvContentEntryFocusRequester.current

    val topActionRequesters = remember { List(3) { FocusRequester() } }
    val keyRequesters = remember { List(TvDpadKeyboardRows.size) { r -> List(TvDpadKeyboardRows[r].size) { FocusRequester() } } }
    val firstHistoryItemRequester = remember { FocusRequester() }
    val filterPillFocusRequester = remember { FocusRequester() }
    val firstResultPosterFocusRequester = remember { FocusRequester() }

    var lastKeyboardFocusRequester by remember { mutableStateOf(keyRequesters[0][5]) }

    val rawResults = remember(query, searchState.mediaResults, feed) {
        val base = if (query.isBlank()) {
            feed.trending + feed.popularMovies + feed.popularTv
        } else {
            searchState.mediaResults
        }
        base.distinctBy { "${it.type.name}_${it.id}" }
    }

    val results = remember(rawResults, activeFilter) {
        val targetType = activeFilter.mediaType
        if (targetType == null) rawResults else rawResults.filter { it.type == targetType }
    }

    var focusedResultIndex by remember(results) { mutableIntStateOf(-1) }
    val isResultsGridFocused = focusedResultIndex in results.indices
    val focusedItem = if (isResultsGridFocused) results[focusedResultIndex] else null

    val focusRightFromKeyboard = {
        if (results.isNotEmpty()) {
            runCatching { firstResultPosterFocusRequester.requestFocus() }
                .onFailure { runCatching { filterPillFocusRequester.requestFocus() } }
        } else {
            runCatching { filterPillFocusRequester.requestFocus() }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(TvPalette.Background)
            .padding(start = 40.dp, end = 40.dp, top = 8.dp, bottom = 12.dp)
            .onPreviewKeyEvent { event ->
                // Allow physical / Bluetooth keyboard typing on TV without hijacking D-pad/Enter/Back
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.Backspace -> {
                        if (query.isNotEmpty()) {
                            query = query.dropLast(1)
                            true
                        } else false
                    }
                    else -> {
                        val cp = event.utf16CodePoint
                        val isPrintable = cp >= 32 && !Character.isISOControl(cp) &&
                            event.key != Key.DirectionUp &&
                            event.key != Key.DirectionDown &&
                            event.key != Key.DirectionLeft &&
                            event.key != Key.DirectionRight &&
                            event.key != Key.DirectionCenter &&
                            event.key != Key.Enter &&
                            event.key != Key.NumPadEnter &&
                            event.key != Key.Escape &&
                            event.key != Key.Back &&
                            event.key != Key.Tab
                        if (isPrintable && cp != ' '.code) {
                            query += cp.toChar()
                            true
                        } else false
                    }
                }
            },
        horizontalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        // ==================== LEFT COLUMN: COMPACT D-PAD KEYBOARD + SCROLLABLE RECENT SEARCHES ====================
        Column(
            modifier = Modifier
                .width(236.dp)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top Action Row: Space, Backspace, Clear
            val topActions = listOf(
                Triple(s.keyboardSpace, 1.25f) { query += " " },
                Triple("⌫", 0.9f) { if (query.isNotEmpty()) query = query.dropLast(1) },
                Triple(s.commonDelete, 1.1f) {
                    query = ""
                    controller.executeSearch("")
                }
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                topActions.forEachIndexed { idx, (label, weight, onClick) ->
                    TvMinimalKeyButton(
                        label = label,
                        fontSizeSp = if (label.length > 1) 12 else 16,
                        modifier = Modifier
                            .weight(weight)
                            .height(34.dp)
                            .then(
                                if (idx == 0 && contentEntryFocusRequester != null) {
                                    Modifier.focusRequester(contentEntryFocusRequester)
                                } else Modifier
                            )
                            .focusRequester(topActionRequesters[idx])
                            .onFocusChanged { if (it.isFocused) lastKeyboardFocusRequester = topActionRequesters[idx] }
                            .onPreviewKeyEvent { ev ->
                                if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                when (ev.nativeKeyEvent.keyCode) {
                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                        topBarActiveTabFocusRequester?.let { runCatching { it.requestFocus() } }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                                        val targetCol = when (idx) {
                                            0 -> 0
                                            1 -> 2
                                            else -> 4
                                        }
                                        runCatching { keyRequesters[0][targetCol].requestFocus() }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                                        if (idx > 0) runCatching { topActionRequesters[idx - 1].requestFocus() }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                        if (idx < topActions.lastIndex) {
                                            runCatching { topActionRequesters[idx + 1].requestFocus() }
                                        } else {
                                            focusRightFromKeyboard()
                                        }
                                        true
                                    }
                                    else -> false
                                }
                            },
                        onClick = onClick
                    )
                }
            }

            // 6x6 Compact Character Grid (a-z, 0-9)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TvDpadKeyboardRows.forEachIndexed { rowIdx, rowKeys ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        rowKeys.forEachIndexed { colIdx, keyChar ->
                            TvMinimalKeyButton(
                                label = keyChar,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .focusRequester(keyRequesters[rowIdx][colIdx])
                                    .onFocusChanged { if (it.isFocused) lastKeyboardFocusRequester = keyRequesters[rowIdx][colIdx] }
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                        when (ev.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                if (rowIdx > 0) {
                                                    runCatching { keyRequesters[rowIdx - 1][colIdx].requestFocus() }
                                                } else {
                                                    val topIdx = (colIdx / 2).coerceIn(0, 2)
                                                    runCatching { topActionRequesters[topIdx].requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                if (rowIdx < TvDpadKeyboardRows.lastIndex) {
                                                    runCatching { keyRequesters[rowIdx + 1][colIdx].requestFocus() }
                                                } else if (history.isNotEmpty()) {
                                                    runCatching { firstHistoryItemRequester.requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                if (colIdx > 0) runCatching { keyRequesters[rowIdx][colIdx - 1].requestFocus() }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                if (colIdx < rowKeys.lastIndex) {
                                                    runCatching { keyRequesters[rowIdx][colIdx + 1].requestFocus() }
                                                } else {
                                                    focusRightFromKeyboard()
                                                }
                                                true
                                            }
                                            else -> false
                                        }
                                    },
                                onClick = { query += keyChar }
                            )
                        }
                    }
                }
            }

            // Scrollable Recent Searches ("Nedávná vyhledávání") — fits cleanly in remaining height without clipping
            if (history.isNotEmpty()) {
                val visibleHistory = remember(history) { history.take(6) }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        KelpIcon(
                            icon = KelpIconType.SKIP_BACK,
                            color = TvPalette.TextMuted,
                            size = 13.dp
                        )
                        Text(
                            text = s.searchRecentSearches,
                            color = TvPalette.TextMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        contentPadding = PaddingValues(bottom = 8.dp)
                    ) {
                        itemsIndexed(visibleHistory, key = { idx, term -> "hist_${idx}_$term" }) { idx, term ->
                            Surface(
                                onClick = {
                                    query = term
                                    controller.executeSearch(term, commitHistory = true)
                                },
                                shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(6.dp)),
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = Color.White.copy(alpha = 0.05f),
                                    focusedContainerColor = Color.White,
                                    contentColor = TvPalette.TextSecondary,
                                    focusedContentColor = Color.Black
                                ),
                                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (idx == 0) Modifier.focusRequester(firstHistoryItemRequester) else Modifier)
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                        when (ev.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                if (idx == 0) {
                                                    runCatching { keyRequesters.last()[0].requestFocus() }
                                                    true
                                                } else false
                                            }
                                            KeyEvent.KEYCODE_DPAD_LEFT -> true
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                focusRightFromKeyboard()
                                                true
                                            }
                                            else -> false
                                        }
                                    }
                            ) {
                                Text(
                                    text = term,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }

                        item(key = "hist_clear_all") {
                            var isClearFocused by remember { mutableStateOf(false) }
                            Surface(
                                onClick = {
                                    controller.clearSearchHistory()
                                    runCatching { keyRequesters.last()[0].requestFocus() }
                                },
                                shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(6.dp)),
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = Color.Transparent,
                                    focusedContainerColor = Color.White,
                                    contentColor = TvPalette.TextMuted,
                                    focusedContentColor = Color.Black
                                ),
                                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { isClearFocused = it.isFocused }
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                        when (ev.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_DOWN -> true
                                            KeyEvent.KEYCODE_DPAD_LEFT -> true
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                focusRightFromKeyboard()
                                                true
                                            }
                                            else -> false
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    KelpIcon(
                                        icon = KelpIconType.TRASH,
                                        color = if (isClearFocused) Color.Black else TvPalette.TextMuted,
                                        size = 12.dp
                                    )
                                    Text(
                                        text = s.searchClearHistory,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // ==================== RIGHT AREA: QUERY HEADER + FILTER + TRUE 2:3 POSTER GRID ====================
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top Row: Underlined Search Query Field + Single Monochrome Category Filter Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        KelpIcon(
                            icon = KelpIconType.SEARCH,
                            color = if (query.isEmpty()) TvPalette.TextMuted else Color.White,
                            size = 16.dp
                        )
                        Text(
                            text = if (query.isEmpty()) {
                                s.searchPlaceholder
                            } else {
                                query
                            },
                            color = if (query.isEmpty()) TvPalette.TextMuted else Color.White,
                            fontSize = 18.sp,
                            fontStyle = if (query.isEmpty()) FontStyle.Italic else FontStyle.Normal,
                            fontWeight = if (query.isEmpty()) FontWeight.Normal else FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (isLoading) {
                            Text(
                                text = s.searchSearching,
                                color = TvPalette.TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(if (query.isNotEmpty()) Color.White.copy(alpha = 0.45f) else Color(0xFF333333))
                    )
                }

                var isFilterFocused by remember { mutableStateOf(false) }
                Surface(
                    onClick = {
                        val all = TvSearchFilter.entries
                        activeFilter = all[(activeFilter.ordinal + 1) % all.size]
                    },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (activeFilter != TvSearchFilter.ALL) Color.White.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.08f),
                        contentColor = Color.White,
                        focusedContainerColor = Color.White,
                        focusedContentColor = Color.Black
                    ),
                    border = ClickableSurfaceDefaults.border(
                        border = Border(
                            BorderStroke(1.dp, if (activeFilter != TvSearchFilter.ALL) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.14f)),
                            shape = RoundedCornerShape(8.dp)
                        ),
                        focusedBorder = Border.None
                    ),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                    modifier = Modifier
                        .focusRequester(filterPillFocusRequester)
                        .onFocusChanged { isFilterFocused = it.isFocused }
                        .onPreviewKeyEvent { ev ->
                            if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                            when (ev.nativeKeyEvent.keyCode) {
                                KeyEvent.KEYCODE_DPAD_UP -> {
                                    topBarActiveTabFocusRequester?.let { runCatching { it.requestFocus() } }
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_LEFT -> {
                                    runCatching { lastKeyboardFocusRequester.requestFocus() }
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                KeyEvent.KEYCODE_DPAD_DOWN -> {
                                    if (results.isNotEmpty()) {
                                        runCatching { firstResultPosterFocusRequester.requestFocus() }
                                    }
                                    true
                                }
                                else -> false
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        KelpIcon(
                            icon = KelpIconType.FILTER,
                            color = if (isFilterFocused) Color.Black else Color.White,
                            size = 13.dp
                        )
                        Text(
                            text = s.searchFilterChip(activeFilter.localizedLabel(s)),
                            fontSize = 12.sp,
                            fontWeight = if (activeFilter != TvSearchFilter.ALL || isFilterFocused) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }

            // Calm Single-Row Focused Item Preview / Section Header (zero layout jump)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (focusedItem != null) {
                    val focusedMeta = remember(focusedItem, s) {
                        buildList {
                            add(if (focusedItem.type == MediaType.SERIES) s.mediaSeries else s.mediaMovie)
                            if (focusedItem.year.isNotBlank()) add(focusedItem.year)
                            if (focusedItem.voteAverage > 0.0) {
                                add("${(focusedItem.voteAverage * 10.0).roundToInt()} %")
                            }
                        }.joinToString("  •  ")
                    }
                    Text(
                        text = focusedItem.title,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp)
                    )
                    Text(
                        text = focusedMeta,
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                } else {
                    Text(
                        text = if (query.isBlank()) {
                            s.searchPopularTitles
                        } else {
                            s.searchResultsCount(results.size)
                        },
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    if (results.isNotEmpty()) {
                        Text(
                            text = s.searchRightArrowHint,
                            color = Color.White.copy(alpha = 0.38f),
                            fontSize = 11.sp,
                            maxLines = 1
                        )
                    }
                }
            }

            if (results.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = when {
                            isLoading -> s.searchSearchingTitles
                            rawResults.isNotEmpty() -> s.searchNoneMatchFilter(activeFilter.localizedLabel(s))
                            else -> s.searchNoResultsForQuery(query)
                        },
                        color = TvPalette.TextSecondary,
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(SEARCH_GRID_COLUMNS),
                    contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 36.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    itemsIndexed(
                        items = results,
                        key = { index, item -> "tv_search_poster_${item.type.name}_${item.id}_$index" }
                    ) { index, item ->
                        val isFocused = index == focusedResultIndex
                        val isLeftmostCol = index % SEARCH_GRID_COLUMNS == 0
                        val isRightmostCol = (index + 1) % SEARCH_GRID_COLUMNS == 0 || index == results.lastIndex
                        val isTopRow = index < SEARCH_GRID_COLUMNS

                        val posterModifier = Modifier
                            .let { mod ->
                                if (index == 0) mod.focusRequester(firstResultPosterFocusRequester) else mod
                            }
                            .focusProperties {
                                if (isTopRow) {
                                    up = filterPillFocusRequester
                                }
                            }
                            .onPreviewKeyEvent { ev ->
                                if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                when (ev.nativeKeyEvent.keyCode) {
                                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                                        if (isLeftmostCol) {
                                            runCatching { lastKeyboardFocusRequester.requestFocus() }
                                            true
                                        } else false
                                    }
                                    KeyEvent.KEYCODE_DPAD_RIGHT -> isRightmostCol
                                    else -> false
                                }
                            }

                        TvSearchVerticalPosterCard(
                            item = item,
                            isFocused = isFocused,
                            isGridActive = isResultsGridFocused,
                            httpClient = controller.httpClient,
                            onFocusChanged = { hasFocus ->
                                if (hasFocus) {
                                    focusedResultIndex = index
                                } else if (focusedResultIndex == index) {
                                    focusedResultIndex = -1
                                }
                            },
                            onClick = {
                                if (query.isNotBlank()) {
                                    controller.recordSearchHistory(query)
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
 * True `2:3` vertical poster card for Android TV Search Results (`androidx.tv.material3.Card`):
 * - Uses `fillMaxWidth().aspectRatio(2f / 3f)` so posters ALWAYS keep proper 2:3 movie poster proportions
 *   across all TV screen densities without stretching or becoming narrow vertical strips.
 * - `100%` brightness + crisp `2.dp` white border when focused; clean subtle dim when unfocused.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvSearchVerticalPosterCard(
    item: MediaSummary,
    isFocused: Boolean,
    isGridActive: Boolean,
    httpClient: io.ktor.client.HttpClient,
    onFocusChanged: (Boolean) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = kelpStrings()
    val targetAlpha = when {
        isFocused -> 1f
        isGridActive -> SEARCH_DIMMED_POSTER_ALPHA
        else -> SEARCH_IDLE_POSTER_ALPHA
    }
    val cardAlphaState = animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = tween(durationMillis = 140),
        label = "searchPosterAlpha"
    )
    val cardShape = RoundedCornerShape(8.dp)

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
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                shape = cardShape
            ),
            focusedBorder = Border(
                border = BorderStroke(2.dp, Color.White),
                shape = cardShape
            )
        ),
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(2f / 3f)
            .graphicsLayer { alpha = cardAlphaState.value }
            .onFocusChanged { state ->
                onFocusChanged(state.isFocused)
            }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            TvAsyncPoster(
                url = item.posterUrl ?: item.backdropUrl,
                contentDescription = item.title,
                titleFallback = item.title,
                httpClient = httpClient,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (isFocused) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.80f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (item.type == MediaType.SERIES) s.mediaSeriesBadge else s.mediaMovieBadge,
                        color = Color.White,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvMinimalKeyButton(
    label: String,
    fontSizeSp: Int = 15,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(6.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.05f),
            focusedContainerColor = Color.White,
            contentColor = TvPalette.TextSecondary,
            focusedContentColor = Color.Black
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontSize = fontSizeSp.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}
