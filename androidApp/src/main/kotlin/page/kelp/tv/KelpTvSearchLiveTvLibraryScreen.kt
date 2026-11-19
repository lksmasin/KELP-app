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

private enum class TvSearchFilter(val label: String, val mediaType: MediaType?) {
    ALL("Vše", null),
    MOVIES("Filmy", MediaType.MOVIE),
    SERIES("Seriály", MediaType.SERIES)
}

/**
 * Android TV 10-Foot Search Screen:
 * - Left column (236.dp): Compact borderless 6×6 keyboard (`a–z`, `0–9`) + Space/Backspace/Clear row
 *   + scrollable "Nedávná vyhledávání" list that never clips on 540.dp TV viewports.
 * - Right area: Underlined search query field + category filter cycle pill (`Vše / Filmy / Seriály`),
 *   calm focused-item title/metadata strip, and a 4-column true `2:3` poster grid (`aspectRatio(2f / 3f)`)
 *   with crash-proof `(type, id)` keys and strictly trapped D-pad navigation.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun TvSearchScreen(
    controller: KelpAppController
) {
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
                Triple("Mezera", 1.25f) { query += " " },
                Triple("⌫", 0.9f) { if (query.isNotEmpty()) query = query.dropLast(1) },
                Triple("Smazat", 1.1f) {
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
                            text = "Nedávná vyhledávání",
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
                                        text = "Vymazat historii",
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
                                "Hledejte filmy nebo seriály…"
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
                                text = "Hledám…",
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
                            text = "Filtr: ${activeFilter.label}",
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
                    val focusedMeta = remember(focusedItem) {
                        buildList {
                            add(if (focusedItem.type == MediaType.SERIES) "Seriál" else "Film")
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
                            "Populární tituly"
                        } else {
                            "Výsledky vyhledávání (${results.size})"
                        },
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    if (results.isNotEmpty()) {
                        Text(
                            text = "Šipkou vpravo přejdete na výsledky",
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
                            isLoading -> "Vyhledávání titulů…"
                            rawResults.isNotEmpty() -> "Žádný výsledek neodpovídá filtru (${activeFilter.label})."
                            else -> "Žádné výsledky pro dotaz „$query“."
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
                        text = if (item.type == MediaType.SERIES) "SERIÁL" else "FILM",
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

private data class TvLiveTvTextInputRequest(
    val title: String,
    val subtitle: String,
    val initialValue: String,
    val isSecret: Boolean = false,
    val onConfirm: (String) -> Unit
)

private val EPG_CLOCK_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

private fun formatEpgClock(epochSeconds: Long): String {
    if (epochSeconds <= 0L) return ""
    return runCatching {
        EPG_CLOCK_FORMATTER.format(Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()))
    }.getOrDefault("")
}

private fun formatLibraryResumeClock(seconds: Int): String {
    val total = seconds.coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) {
        "%d:%02d:%02d".format(h, m, s)
    } else {
        "%02d:%02d".format(m, s)
    }
}

/**
 * Standalone Native Android TV 10-Foot Live TV Screen (`M3U`, `Xtream Codes API`, `XMLTV EPG`).
 *
 * Built strictly with high-contrast monochrome `androidx.tv.material3` components (`Surface`, `ListItem`, `Card`)
 * without fake mockup channels or extra container boxes.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun TvLiveTvScreen(
    controller: KelpAppController
) {
    val liveTvState by controller.liveTvState.collectAsState()
    val channels = liveTvState.channels
    val sources = liveTvState.sources
    val selectedGroup = liveTvState.selectedGroup
    val epgMap = liveTvState.epgByChannel
    val isLoading = liveTvState.isLoading
    val statusMessage = liveTvState.errorMessage
    val nowSec = currentTimeMillis() / 1000L

    val fallbackTopTabRequester = remember { FocusRequester() }
    val fallbackEntryRequester = remember { FocusRequester() }
    val topBarActiveTabFocusRequester = LocalTvActiveTabFocusRequester.current ?: fallbackTopTabRequester
    val contentEntryFocusRequester = LocalTvContentEntryFocusRequester.current ?: fallbackEntryRequester

    var showSourcesManager by remember { mutableStateOf(false) }
    var activeAddMode by remember { mutableStateOf<LiveTvSourceType?>(null) }
    var pendingTextInput by remember { mutableStateOf<TvLiveTvTextInputRequest?>(null) }

    var draftName by remember { mutableStateOf("") }
    var draftUrl by remember { mutableStateOf("") }
    var draftUsername by remember { mutableStateOf("") }
    var draftPassword by remember { mutableStateOf("") }
    var draftEpgUrl by remember { mutableStateOf("") }

    fun resetDraftsForMode(mode: LiveTvSourceType?) {
        activeAddMode = mode
        when (mode) {
            LiveTvSourceType.M3U -> {
                draftName = "M3U Playlist"
                draftUrl = ""
                draftEpgUrl = ""
            }
            LiveTvSourceType.XTREAM -> {
                draftName = "Xtream TV"
                draftUrl = ""
                draftUsername = ""
                draftPassword = ""
            }
            LiveTvSourceType.EPG -> {
                draftName = "XMLTV EPG"
                draftUrl = ""
            }
            null -> {}
        }
    }

    val groups = remember(channels) {
        listOf("Všechny kanály") + channels.mapNotNull { it.group?.takeIf { g -> g.isNotBlank() } }.distinct()
    }
    val visibleChannels = remember(channels, selectedGroup) {
        if (selectedGroup == "Všechny kanály") channels
        else channels.filter { it.group == selectedGroup }
    }
    var focusedChannel by remember(visibleChannels) {
        mutableStateOf(visibleChannels.firstOrNull())
    }

    val firstChannelFocusRequester = remember { FocusRequester() }
    val playLiveButtonFocusRequester = remember { FocusRequester() }

    if (showSourcesManager) {
        BackHandler(enabled = true) {
            when {
                pendingTextInput != null -> pendingTextInput = null
                activeAddMode != null -> activeAddMode = null
                else -> showSourcesManager = false
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 48.dp, vertical = 14.dp)
        ) {
            val activeInput = pendingTextInput
            if (activeInput != null) {
                TvLiveTvOskInputPane(
                    request = activeInput,
                    onCancel = { pendingTextInput = null },
                    onSubmit = { value ->
                        pendingTextInput = null
                        activeInput.onConfirm(value)
                    }
                )
            } else if (activeAddMode != null) {
                TvLiveTvAddSourceForm(
                    mode = activeAddMode!!,
                    draftName = draftName,
                    draftUrl = draftUrl,
                    draftUsername = draftUsername,
                    draftPassword = draftPassword,
                    draftEpgUrl = draftEpgUrl,
                    onEditName = {
                        pendingTextInput = TvLiveTvTextInputRequest(
                            title = "Název zdroje",
                            subtitle = "Zadejte přehledný název zdroje Živé TV",
                            initialValue = draftName,
                            onConfirm = { draftName = it.trim() }
                        )
                    },
                    onEditUrl = {
                        val (title, subtitle) = when (activeAddMode!!) {
                            LiveTvSourceType.M3U -> "Adresa M3U / M3U8 playlistu" to "Zadejte HTTP/HTTPS odkaz na .m3u nebo .m3u8 playlist"
                            LiveTvSourceType.XTREAM -> "Adresa Xtream Codes serveru" to "Např. http://iptv.provider.cz:8080"
                            LiveTvSourceType.EPG -> "Adresa XMLTV EPG souboru" to "Zadejte HTTP/HTTPS odkaz na XMLTV průvodce (xmltv.xml)"
                        }
                        pendingTextInput = TvLiveTvTextInputRequest(
                            title = title,
                            subtitle = subtitle,
                            initialValue = draftUrl,
                            onConfirm = { draftUrl = it.trim() }
                        )
                    },
                    onEditUsername = {
                        pendingTextInput = TvLiveTvTextInputRequest(
                            title = "Xtream Codes — Uživatelské jméno",
                            subtitle = "Zadejte přihlašovací jméno k Xtream Codes účtu",
                            initialValue = draftUsername,
                            onConfirm = { draftUsername = it.trim() }
                        )
                    },
                    onEditPassword = {
                        pendingTextInput = TvLiveTvTextInputRequest(
                            title = "Xtream Codes — Heslo",
                            subtitle = "Zadejte heslo k Xtream Codes účtu",
                            initialValue = "",
                            isSecret = true,
                            onConfirm = { draftPassword = it.trim() }
                        )
                    },
                    onEditEpgUrl = {
                        pendingTextInput = TvLiveTvTextInputRequest(
                            title = "Volitelná adresa XMLTV EPG",
                            subtitle = "Pokud M3U obsahuje url-tvg nebo x-tvg-url v hlavičce, načte se EPG automaticky",
                            initialValue = draftEpgUrl,
                            onConfirm = { draftEpgUrl = it.trim() }
                        )
                    },
                    onSubmit = {
                        when (activeAddMode!!) {
                            LiveTvSourceType.M3U -> {
                                if (draftUrl.isNotBlank()) {
                                    controller.addLiveTvM3uSource(
                                        name = draftName.ifBlank { "M3U Playlist" },
                                        urlOrPath = draftUrl
                                    )
                                    if (draftEpgUrl.isNotBlank()) {
                                        controller.addLiveTvEpgSource(
                                            name = "${draftName.ifBlank { "M3U" }} EPG",
                                            epgUrl = draftEpgUrl
                                        )
                                    }
                                    activeAddMode = null
                                    showSourcesManager = false
                                }
                            }
                            LiveTvSourceType.XTREAM -> {
                                if (draftUrl.isNotBlank() && draftUsername.isNotBlank() && draftPassword.isNotBlank()) {
                                    controller.addLiveTvXtreamSource(
                                        name = draftName.ifBlank { "Xtream Codes" },
                                        serverUrl = draftUrl,
                                        username = draftUsername,
                                        password = draftPassword
                                    )
                                    activeAddMode = null
                                    showSourcesManager = false
                                }
                            }
                            LiveTvSourceType.EPG -> {
                                if (draftUrl.isNotBlank()) {
                                    controller.addLiveTvEpgSource(
                                        name = draftName.ifBlank { "XMLTV EPG" },
                                        epgUrl = draftUrl
                                    )
                                    activeAddMode = null
                                    showSourcesManager = false
                                }
                            }
                        }
                    },
                    onBack = { activeAddMode = null }
                )
            } else {
                TvLiveTvSourcesListPane(
                    controller = controller,
                    onOpenAddMode = { mode -> resetDraftsForMode(mode) },
                    onClose = { showSourcesManager = false }
                )
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 48.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Top Header Bar: Category filter pills on the left, Source management & Refresh on the right
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (channels.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(
                        items = groups,
                        key = { _, grp -> "tv_ltv_grp_$grp" }
                    ) { idx, grp ->
                        TvLiveMonochromePill(
                            label = grp,
                            selected = grp == selectedGroup,
                            onClick = { controller.selectLiveTvGroup(grp) },
                            modifier = Modifier
                                .then(
                                    if (idx == 0) Modifier.focusRequester(contentEntryFocusRequester)
                                    else Modifier
                                )
                                .focusProperties {
                                    up = topBarActiveTabFocusRequester
                                    down = firstChannelFocusRequester
                                }
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Živá TV & EPG",
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = statusMessage ?: "M3U / M3U8 playlisty • Xtream Codes API • XMLTV EPG průvodce",
                        color = Color(0xFF8E8E8E),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TvLiveMonochromePill(
                    label = if (sources.isEmpty()) "Přidat zdroj (M3U / Xtream / EPG)" else "Zdroje (${sources.size})",
                    selected = false,
                    icon = KelpIconType.SETTINGS,
                    onClick = {
                        activeAddMode = null
                        showSourcesManager = true
                    },
                    modifier = Modifier.focusProperties {
                        up = topBarActiveTabFocusRequester
                        if (channels.isNotEmpty()) {
                            down = firstChannelFocusRequester
                        }
                    }
                )

                if (sources.isNotEmpty()) {
                    TvLiveMonochromePill(
                        label = if (isLoading) "Načítání..." else "Obnovit",
                        selected = false,
                        icon = KelpIconType.REFRESH,
                        onClick = { controller.refreshAllLiveTvSources() },
                        modifier = Modifier.focusProperties {
                            up = topBarActiveTabFocusRequester
                            if (channels.isNotEmpty()) {
                                down = firstChannelFocusRequester
                            }
                        }
                    )
                }
            }
        }

        if (channels.isEmpty()) {
            // Empty state with direct monochrome buttons to configure M3U, Xtream Codes, or EPG
            val addM3uRequester = remember { FocusRequester() }
            val addXtreamRequester = remember { FocusRequester() }
            val addEpgRequester = remember { FocusRequester() }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = if (isLoading) "Načítám televizní kanály a EPG průvodce..."
                    else "Zatím nejsou přidány žádné televizní kanály",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = statusMessage
                        ?: "Připojte svůj M3U playlist nebo Xtream Codes server. EPG průvodce (XMLTV) se spáruje automaticky.",
                    color = Color(0xFF8E8E8E),
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(24.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvLiveMonochromePill(
                        label = "+ Přidat M3U playlist",
                        selected = true,
                        icon = KelpIconType.LIVE_TV,
                        onClick = {
                            resetDraftsForMode(LiveTvSourceType.M3U)
                            showSourcesManager = true
                        },
                        modifier = Modifier
                            .focusRequester(contentEntryFocusRequester)
                            .focusRequester(addM3uRequester)
                            .focusProperties {
                                up = topBarActiveTabFocusRequester
                                left = addM3uRequester
                                right = addXtreamRequester
                            }
                    )

                    TvLiveMonochromePill(
                        label = "+ Připojit Xtream Codes",
                        selected = false,
                        icon = KelpIconType.KEY,
                        onClick = {
                            resetDraftsForMode(LiveTvSourceType.XTREAM)
                            showSourcesManager = true
                        },
                        modifier = Modifier
                            .focusRequester(addXtreamRequester)
                            .focusProperties {
                                up = topBarActiveTabFocusRequester
                                left = addM3uRequester
                                right = addEpgRequester
                            }
                    )

                    TvLiveMonochromePill(
                        label = "+ Přidat EPG (XMLTV)",
                        selected = false,
                        icon = KelpIconType.TIMELINE_LIST,
                        onClick = {
                            resetDraftsForMode(LiveTvSourceType.EPG)
                            showSourcesManager = true
                        },
                        modifier = Modifier
                            .focusRequester(addEpgRequester)
                            .focusProperties {
                                up = topBarActiveTabFocusRequester
                                left = addXtreamRequester
                                right = addEpgRequester
                            }
                    )
                }
            }
        } else {
            // Main 2-column Live TV & EPG guide
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(32.dp)
            ) {
                // Left Column: Channel list
                LazyColumn(
                    modifier = Modifier
                        .width(390.dp)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    itemsIndexed(
                        items = visibleChannels,
                        key = { _, ch -> "tv_ch_${ch.id}" }
                    ) { idx, ch ->
                        var isFocused by remember { mutableStateOf(false) }
                        val isSelected = focusedChannel?.id == ch.id
                        val chEpg = remember(epgMap, ch) {
                            XmlTvParser.findProgramsForChannel(ch, epgMap)
                        }
                        val currentProg = chEpg.firstOrNull { it.isRunningAt(nowSec) }

                        ListItem(
                            selected = isSelected,
                            onClick = {
                                focusedChannel = ch
                                controller.playLiveChannel(ch)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (idx == 0) Modifier.focusRequester(firstChannelFocusRequester)
                                    else Modifier
                                )
                                .focusProperties {
                                    if (idx == 0) {
                                        up = contentEntryFocusRequester
                                    }
                                    right = playLiveButtonFocusRequester
                                }
                                .onFocusChanged { state ->
                                    isFocused = state.isFocused
                                    if (state.isFocused) {
                                        focusedChannel = ch
                                    }
                                },
                            colors = ListItemDefaults.colors(
                                containerColor = Color.Transparent,
                                focusedContainerColor = Color.White,
                                selectedContainerColor = Color(0xFF1A1A1A),
                                contentColor = Color(0xFFB8B8B8),
                                focusedContentColor = Color.Black,
                                selectedContentColor = Color.White
                            ),
                            leadingContent = {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            if (isFocused) Color(0xFFE6E6E6) else Color(0xFF1A1A1A)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = ch.name.take(3).uppercase(),
                                        color = if (isFocused) Color.Black else Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            },
                            headlineContent = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = ch.name,
                                        fontSize = 15.sp,
                                        fontWeight = if (isFocused || isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (ch.hasCatchup) {
                                        Text(
                                            text = "ARCHIV",
                                            color = if (isFocused) Color(0xFF333333) else Color(0xFF8E8E8E),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            },
                            supportingContent = {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = currentProg?.let {
                                            "${formatEpgClock(it.startEpochSeconds)}  ${it.title}"
                                        } ?: (ch.group ?: "Živé vysílání"),
                                        color = if (isFocused) Color(0xFF333333) else Color(0xFF8E8E8E),
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (currentProg != null) {
                                        val prog = currentProg.progressAt(nowSec).toFloat()
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(2.dp)
                                                .background(
                                                    if (isFocused) Color.Black.copy(alpha = 0.2f)
                                                    else Color.White.copy(alpha = 0.16f)
                                                )
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxHeight()
                                                    .fillMaxWidth(prog)
                                                    .background(if (isFocused) Color.Black else Color.White)
                                            )
                                        }
                                    }
                                }
                            }
                        )
                    }
                }

                // Right Column: Focused Channel Details & Interactive EPG Guide
                val activeCh = focusedChannel ?: visibleChannels.firstOrNull()
                if (activeCh != null) {
                    val chPrograms = remember(epgMap, activeCh, nowSec) {
                        val all = XmlTvParser.findProgramsForChannel(
                            channel = activeCh,
                            epgByChannel = epgMap
                        )
                        // Keep recent programs (for catchup/context) + current + upcoming
                        all.filter { it.stopEpochSeconds >= nowSec - 12 * 3600L }
                    }
                    val nowProg = chPrograms.firstOrNull { it.isRunningAt(nowSec) }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Metadata header
                        val metaTags = buildList {
                            add("ŽIVÉ VYSÍLÁNÍ")
                            activeCh.group?.takeIf { it.isNotBlank() }?.let { add(it) }
                            if (activeCh.hasCatchup) {
                                add("Zpětné zhlédnutí ${activeCh.catchupDays} dní")
                            }
                        }
                        Text(
                            text = metaTags.joinToString("  •  "),
                            color = Color(0xFF9E9E9E),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.6.sp
                        )

                        // Channel Title + Play Live button row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = activeCh.name,
                                color = Color.White,
                                fontSize = 32.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(16.dp))
                            TvLiveMonochromePill(
                                label = "Spustit živě",
                                selected = true,
                                icon = KelpIconType.PLAY,
                                onClick = { controller.playLiveChannel(activeCh) },
                                modifier = Modifier
                                    .focusRequester(playLiveButtonFocusRequester)
                                    .focusProperties {
                                        up = contentEntryFocusRequester
                                        left = firstChannelFocusRequester
                                    }
                            )
                        }

                        // Current program synopsis
                        if (nowProg != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Právě běží (${formatEpgClock(nowProg.startEpochSeconds)} – ${formatEpgClock(nowProg.stopEpochSeconds)}): ${nowProg.title}",
                                    color = Color.White,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!nowProg.description.isNullOrBlank()) {
                                    Text(
                                        text = nowProg.description!!,
                                        color = Color(0xFFB8B8B8),
                                        fontSize = 13.sp,
                                        lineHeight = 19.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = if (epgMap.isEmpty()) {
                                    "EPG průvodce není načten. Přidejte XMLTV zdroj nebo M3U/Xtream s EPG."
                                } else {
                                    "Pro tuto stanici nejsou v EPG průvodci momentálně uvedena data vysílání."
                                },
                                color = Color(0xFF8E8E8E),
                                fontSize = 13.sp
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(Color.White.copy(alpha = 0.12f))
                        )

                        Text(
                            text = "Programový průvodce (EPG)",
                            color = Color(0xFF9E9E9E),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )

                        if (chPrograms.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    text = "Žádné pořady v průvodci pro stanici ${activeCh.name}.",
                                    color = Color(0xFF6E6E6E),
                                    fontSize = 14.sp
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                contentPadding = PaddingValues(bottom = 24.dp)
                            ) {
                                itemsIndexed(
                                    items = chPrograms,
                                    key = { idx, prog -> "tv_epg_${activeCh.id}_${prog.startEpochSeconds}_$idx" }
                                ) { _, prog ->
                                    var isProgFocused by remember { mutableStateOf(false) }
                                    val isRunning = prog.isRunningAt(nowSec)
                                    val isPast = prog.stopEpochSeconds <= nowSec
                                    val canCatchup = isPast && activeCh.hasCatchup

                                    val badgeText = when {
                                        isRunning -> "PRÁVĚ BĚŽÍ • PŘEHRÁT"
                                        canCatchup -> "ARCHIV • PŘEHRÁT"
                                        isPast -> "UPLYNULO"
                                        else -> "NÁSLEDUJE"
                                    }

                                    ListItem(
                                        selected = isRunning,
                                        onClick = {
                                            when {
                                                isRunning -> controller.playLiveChannel(activeCh)
                                                canCatchup -> controller.playLiveChannel(activeCh, prog)
                                                else -> controller.playLiveChannel(activeCh)
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusProperties {
                                                left = firstChannelFocusRequester
                                            }
                                            .onFocusChanged { isProgFocused = it.isFocused },
                                        colors = ListItemDefaults.colors(
                                            containerColor = Color.Transparent,
                                            focusedContainerColor = Color.White,
                                            selectedContainerColor = Color(0xFF1A1A1A),
                                            contentColor = Color.White,
                                            focusedContentColor = Color.Black,
                                            selectedContentColor = Color.White
                                        ),
                                        headlineContent = {
                                            Text(
                                                text = "${formatEpgClock(prog.startEpochSeconds)} – ${formatEpgClock(prog.stopEpochSeconds)}   ${prog.title}",
                                                fontSize = 15.sp,
                                                fontWeight = if (isProgFocused || isRunning) FontWeight.SemiBold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        supportingContent = if (!prog.description.isNullOrBlank()) {
                                            {
                                                Text(
                                                    text = prog.description!!,
                                                    color = if (isProgFocused) Color(0xFF333333) else Color(0xFF8E8E8E),
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        } else null,
                                        trailingContent = {
                                            Text(
                                                text = badgeText,
                                                color = when {
                                                    isProgFocused -> Color.Black
                                                    isRunning || canCatchup -> Color.White
                                                    else -> Color(0xFF6E6E6E)
                                                },
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvLiveMonochromePill(
    label: String,
    selected: Boolean,
    icon: KelpIconType? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }

    Surface(
        onClick = onClick,
        modifier = modifier
            .height(38.dp)
            .onFocusChanged { isFocused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color(0xFF262626) else Color(0xFF141414),
            focusedContainerColor = Color.White
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(
                    width = 1.dp,
                    color = if (selected) Color.White.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.16f)
                ),
                shape = RoundedCornerShape(50)
            ),
            focusedBorder = Border(
                border = BorderStroke(2.dp, Color.White),
                shape = RoundedCornerShape(50)
            )
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (icon != null) {
                KelpIcon(
                    icon = icon,
                    color = if (isFocused) Color.Black else Color.White,
                    size = 15.dp
                )
            }
            Text(
                text = label,
                color = if (isFocused) Color.Black else Color.White,
                fontSize = 13.sp,
                fontWeight = if (isFocused || selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

/**
 * Trapped Monochrome Source Management List for M3U, Xtream Codes, and XMLTV EPG.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvLiveTvSourcesListPane(
    controller: KelpAppController,
    onOpenAddMode: (LiveTvSourceType) -> Unit,
    onClose: () -> Unit
) {
    val liveTvState by controller.liveTvState.collectAsState()
    val sources = liveTvState.sources
    val totalItemCount = 5 + sources.size
    val requesters = remember(totalItemCount) { List(totalItemCount) { FocusRequester() } }

    LaunchedEffect(totalItemCount) {
        withFrameNanos { }
        runCatching { requesters.firstOrNull()?.requestFocus() }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Správa zdrojů Živé TV (M3U • Xtream Codes • EPG)",
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = liveTvState.errorMessage
                    ?: "Aktivní kanály: ${liveTvState.channels.size} • Stanice s EPG: ${liveTvState.epgByChannel.size}",
                color = Color(0xFF8E8E8E),
                fontSize = 13.sp
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            item {
                TvLiveSourceActionRow(
                    title = "Zpět na přehled kanálů a EPG",
                    subtitle = "Návrat do televizního průvodce",
                    trailing = "Zpět",
                    icon = KelpIconType.ARROW_LEFT,
                    onClick = onClose,
                    modifier = Modifier.tvTrappedVerticalNav(0, requesters)
                )
            }
            item {
                TvLiveSourceActionRow(
                    title = "+ Přidat M3U / M3U8 playlist",
                    subtitle = "Načte kanály, skupiny, zpětné zhlédnutí (catchup) a automatické url-tvg EPG",
                    trailing = "Přidat M3U",
                    icon = KelpIconType.LIVE_TV,
                    onClick = { onOpenAddMode(LiveTvSourceType.M3U) },
                    modifier = Modifier.tvTrappedVerticalNav(1, requesters)
                )
            }
            item {
                TvLiveSourceActionRow(
                    title = "+ Připojit Xtream Codes server",
                    subtitle = "Přihlášení přes server URL, jméno a heslo (automaticky načte živé TV kategorie, streamy, archiv i XMLTV EPG)",
                    trailing = "Připojit Xtream",
                    icon = KelpIconType.KEY,
                    onClick = { onOpenAddMode(LiveTvSourceType.XTREAM) },
                    modifier = Modifier.tvTrappedVerticalNav(2, requesters)
                )
            }
            item {
                TvLiveSourceActionRow(
                    title = "+ Přidat externí XMLTV EPG průvodce",
                    subtitle = "Spáruje televizní program se stanicemi podle tvg-id nebo názvu kanálu",
                    trailing = "Přidat EPG",
                    icon = KelpIconType.TIMELINE_LIST,
                    onClick = { onOpenAddMode(LiveTvSourceType.EPG) },
                    modifier = Modifier.tvTrappedVerticalNav(3, requesters)
                )
            }
            item {
                TvLiveSourceActionRow(
                    title = "Obnovit všechny zdroje a EPG nyní",
                    subtitle = if (liveTvState.isLoading) "Probíhá stahování playlistů a EPG..." else "Znovu stáhne kanály a televizní program ze všech uložených zdrojů",
                    trailing = if (liveTvState.isLoading) "Načítání..." else "Obnovit",
                    icon = KelpIconType.REFRESH,
                    onClick = { controller.refreshAllLiveTvSources() },
                    modifier = Modifier.tvTrappedVerticalNav(4, requesters)
                )
            }

            itemsIndexed(
                items = sources,
                key = { _, src -> "tv_ltv_src_${src.id}" }
            ) { idx, src ->
                val badge = when (src.type) {
                    LiveTvSourceType.M3U -> "M3U"
                    LiveTvSourceType.XTREAM -> "XTREAM"
                    LiveTvSourceType.EPG -> "EPG"
                }
                val details = buildString {
                    append(src.url)
                    if (!src.username.isNullOrBlank()) {
                        append(" • Uživatel: ${src.username}")
                    }
                }
                TvLiveSourceActionRow(
                    title = "[$badge] ${src.name}",
                    subtitle = details,
                    trailing = "Odebrat zdroj",
                    icon = KelpIconType.TRASH,
                    onClick = { controller.removeLiveTvSource(src.id) },
                    modifier = Modifier.tvTrappedVerticalNav(5 + idx, requesters)
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvLiveTvAddSourceForm(
    mode: LiveTvSourceType,
    draftName: String,
    draftUrl: String,
    draftUsername: String,
    draftPassword: String,
    draftEpgUrl: String,
    onEditName: () -> Unit,
    onEditUrl: () -> Unit,
    onEditUsername: () -> Unit,
    onEditPassword: () -> Unit,
    onEditEpgUrl: () -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit
) {
    val itemCount = when (mode) {
        LiveTvSourceType.M3U -> 5
        LiveTvSourceType.XTREAM -> 6
        LiveTvSourceType.EPG -> 4
    }
    val requesters = remember(mode, itemCount) { List(itemCount) { FocusRequester() } }

    LaunchedEffect(mode) {
        withFrameNanos { }
        // Focus the primary URL field first so user can immediately enter the URL
        runCatching { requesters.getOrNull(2)?.requestFocus() }
    }

    val title = when (mode) {
        LiveTvSourceType.M3U -> "Přidat M3U / M3U8 playlist"
        LiveTvSourceType.XTREAM -> "Připojit Xtream Codes server"
        LiveTvSourceType.EPG -> "Přidat XMLTV EPG průvodce"
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Vyberte položku pro zadání textu a poté zvolte Uložit a načíst.",
                color = Color(0xFF8E8E8E),
                fontSize = 13.sp
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item {
                TvLiveSourceActionRow(
                    title = "Zpět na seznam zdrojů",
                    subtitle = "Zrušit přidávání zdroje",
                    trailing = "Zpět",
                    icon = KelpIconType.ARROW_LEFT,
                    onClick = onBack,
                    modifier = Modifier.tvTrappedVerticalNav(0, requesters)
                )
            }

            item {
                TvLiveSourceActionRow(
                    title = "Název zdroje",
                    subtitle = "Vlastní pojmenování v seznamu zdrojů",
                    trailing = draftName.ifBlank { "Nenastaveno" },
                    icon = KelpIconType.SLIDERS,
                    onClick = onEditName,
                    modifier = Modifier.tvTrappedVerticalNav(1, requesters)
                )
            }

            when (mode) {
                LiveTvSourceType.M3U -> {
                    item {
                        TvLiveSourceActionRow(
                            title = "Adresa M3U / M3U8 playlistu",
                            subtitle = "HTTP/HTTPS URL adresa playlistu",
                            trailing = draftUrl.ifBlank { "Zadat URL..." },
                            icon = KelpIconType.LINK,
                            onClick = onEditUrl,
                            modifier = Modifier.tvTrappedVerticalNav(2, requesters)
                        )
                    }
                    item {
                        TvLiveSourceActionRow(
                            title = "Adresa XMLTV EPG (volitelné)",
                            subtitle = "Pokud M3U obsahuje url-tvg v hlavičce, načte se EPG automaticky",
                            trailing = draftEpgUrl.ifBlank { "Automaticky z M3U" },
                            icon = KelpIconType.TIMELINE_LIST,
                            onClick = onEditEpgUrl,
                            modifier = Modifier.tvTrappedVerticalNav(3, requesters)
                        )
                    }
                    item {
                        TvLiveSourceActionRow(
                            title = "Uložit a načíst M3U playlist",
                            subtitle = if (draftUrl.isBlank()) "Nejprve zadejte URL adresu M3U playlistu" else "Stáhne kanály a EPG průvodce",
                            trailing = "Potvrdit",
                            icon = KelpIconType.CHECK,
                            onClick = onSubmit,
                            modifier = Modifier.tvTrappedVerticalNav(4, requesters)
                        )
                    }
                }

                LiveTvSourceType.XTREAM -> {
                    item {
                        TvLiveSourceActionRow(
                            title = "Adresa Xtream Codes serveru",
                            subtitle = "Např. http://server.domain.tld:8080",
                            trailing = draftUrl.ifBlank { "Zadat server URL..." },
                            icon = KelpIconType.LINK,
                            onClick = onEditUrl,
                            modifier = Modifier.tvTrappedVerticalNav(2, requesters)
                        )
                    }
                    item {
                        TvLiveSourceActionRow(
                            title = "Uživatelské jméno",
                            subtitle = "Přihlašovací jméno k Xtream účtu",
                            trailing = draftUsername.ifBlank { "Zadat jméno..." },
                            icon = KelpIconType.USER_PROFILE,
                            onClick = onEditUsername,
                            modifier = Modifier.tvTrappedVerticalNav(3, requesters)
                        )
                    }
                    item {
                        TvLiveSourceActionRow(
                            title = "Heslo",
                            subtitle = "Přihlašovací heslo k Xtream účtu",
                            trailing = if (draftPassword.isBlank()) "Zadat heslo..." else "•".repeat(draftPassword.length.coerceIn(4, 10)),
                            icon = KelpIconType.KEY,
                            onClick = onEditPassword,
                            modifier = Modifier.tvTrappedVerticalNav(4, requesters)
                        )
                    }
                    item {
                        val ready = draftUrl.isNotBlank() && draftUsername.isNotBlank() && draftPassword.isNotBlank()
                        TvLiveSourceActionRow(
                            title = "Připojit Xtream Codes server a načíst kanály + EPG",
                            subtitle = if (!ready) "Vyplňte adresu serveru, uživatelské jméno i heslo" else "Načte živé TV kategorie, streamy, archiv i XMLTV EPG",
                            trailing = "Připojit",
                            icon = KelpIconType.CHECK,
                            onClick = onSubmit,
                            modifier = Modifier.tvTrappedVerticalNav(5, requesters)
                        )
                    }
                }

                LiveTvSourceType.EPG -> {
                    item {
                        TvLiveSourceActionRow(
                            title = "Adresa XMLTV EPG souboru",
                            subtitle = "HTTP/HTTPS odkaz na XMLTV televizní program",
                            trailing = draftUrl.ifBlank { "Zadat EPG URL..." },
                            icon = KelpIconType.TIMELINE_LIST,
                            onClick = onEditUrl,
                            modifier = Modifier.tvTrappedVerticalNav(2, requesters)
                        )
                    }
                    item {
                        TvLiveSourceActionRow(
                            title = "Uložit a načíst XMLTV EPG",
                            subtitle = if (draftUrl.isBlank()) "Nejprve zadejte URL adresu XMLTV souboru" else "Spáruje pořady s kanály podle tvg-id i názvu stanice",
                            trailing = "Potvrdit",
                            icon = KelpIconType.CHECK,
                            onClick = onSubmit,
                            modifier = Modifier.tvTrappedVerticalNav(3, requesters)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvLiveSourceActionRow(
    title: String,
    subtitle: String,
    trailing: String,
    icon: KelpIconType,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }

    ListItem(
        selected = false,
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused },
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            focusedContainerColor = Color.White,
            contentColor = Color.White,
            focusedContentColor = Color.Black
        ),
        leadingContent = {
            KelpIcon(
                icon = icon,
                color = if (isFocused) Color.Black else Color(0xFF8E8E8E),
                size = 18.dp
            )
        },
        headlineContent = {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        supportingContent = {
            Text(
                text = subtitle,
                color = if (isFocused) Color(0xFF333333) else Color(0xFF8E8E8E),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingContent = {
            Text(
                text = trailing,
                color = if (isFocused) Color.Black else Color(0xFFB8B8B8),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    )
}

/**
 * Compact, trapped On-Screen Keyboard tailored for M3U, Xtream Codes, and XMLTV URLs & credentials.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvLiveTvOskInputPane(
    request: TvLiveTvTextInputRequest,
    onCancel: () -> Unit,
    onSubmit: (String) -> Unit
) {
    var textValue by remember(request) { mutableStateOf(request.initialValue) }
    var isUpperCase by remember { mutableStateOf(false) }

    val charRows = remember(isUpperCase) {
        val letters = if (isUpperCase) "ABCDEFGHIJKLMNOPQRSTUVWXYZ" else "abcdefghijklmnopqrstuvwxyz"
        listOf(
            letters.substring(0, 8).map { it.toString() },
            letters.substring(8, 16).map { it.toString() },
            letters.substring(16, 24).map { it.toString() },
            letters.substring(24, 26).map { it.toString() } + listOf("0", "1", "2", "3", "4", "5"),
            listOf("6", "7", "8", "9", ".", "/", ":", "-"),
            listOf("_", "?", "=", "&", "http://", "https://", ":8080", ".m3u8")
        )
    }

    val gridRequesters = remember { List(6) { List(8) { FocusRequester() } } }
    val actionRowRequesters = remember { List(2) { List(3) { FocusRequester() } } }

    LaunchedEffect(request) {
        withFrameNanos { }
        runCatching { gridRequesters[0][0].requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    val codePoint = event.utf16CodePoint
                    when {
                        event.key == Key.Backspace -> {
                            if (textValue.isNotEmpty()) {
                                textValue = textValue.dropLast(1)
                            }
                            true
                        }
                        codePoint in 32..126 -> {
                            textValue += codePoint.toChar()
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            },
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = request.title,
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = request.subtitle,
                color = Color(0xFF8E8E8E),
                fontSize = 12.sp
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val shownText = when {
                textValue.isEmpty() -> "Vyberte znaky níže nebo pište na klávesnici..."
                request.isSecret -> "•".repeat(textValue.length)
                else -> textValue
            }
            Text(
                text = shownText,
                color = if (textValue.isEmpty()) Color(0xFF6E6E6E) else Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White)
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            charRows.forEachIndexed { rowIndex, rowTokens ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    rowTokens.forEachIndexed { colIndex, token ->
                        var isFocused by remember { mutableStateOf(false) }
                        val isWideToken = token.length > 1

                        Surface(
                            onClick = { textValue += token },
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .focusRequester(gridRequesters[rowIndex][colIndex])
                                .onFocusChanged { isFocused = it.isFocused }
                                .onPreviewKeyEvent { event ->
                                    if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                        when (event.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                if (rowIndex > 0) {
                                                    runCatching { gridRequesters[rowIndex - 1][colIndex].requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                if (rowIndex < charRows.lastIndex) {
                                                    runCatching { gridRequesters[rowIndex + 1][colIndex].requestFocus() }
                                                } else {
                                                    val mappedCol = (colIndex * 3 / 8).coerceIn(0, 2)
                                                    runCatching { actionRowRequesters[0][mappedCol].requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                if (colIndex > 0) {
                                                    runCatching { gridRequesters[rowIndex][colIndex - 1].requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                if (colIndex < rowTokens.lastIndex) {
                                                    runCatching { gridRequesters[rowIndex][colIndex + 1].requestFocus() }
                                                }
                                                true
                                            }
                                            else -> false
                                        }
                                    } else {
                                        false
                                    }
                                },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(4.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = Color.Transparent,
                                focusedContainerColor = Color.White
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f)
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = token,
                                    color = if (isFocused) Color.Black else Color.White,
                                    fontSize = if (isWideToken) 11.sp else 15.sp,
                                    fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Medium,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        val actionRows = listOf(
            listOf(
                (if (isUpperCase) "a–z Malá" else "A–Z Velká") to { isUpperCase = !isUpperCase },
                "Mezera" to { textValue += " " },
                "⌫ Smazat znak" to { if (textValue.isNotEmpty()) textValue = textValue.dropLast(1) }
            ),
            listOf(
                "Vymazat vše" to { textValue = "" },
                "Potvrdit" to { onSubmit(textValue) },
                "Zrušit" to onCancel
            )
        )

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            actionRows.forEachIndexed { actRowIdx, rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowItems.forEachIndexed { actColIdx, (label, action) ->
                        var isFocused by remember { mutableStateOf(false) }
                        Surface(
                            onClick = action,
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .focusRequester(actionRowRequesters[actRowIdx][actColIdx])
                                .onFocusChanged { isFocused = it.isFocused }
                                .onPreviewKeyEvent { event ->
                                    if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                        when (event.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                if (actRowIdx == 0) {
                                                    val targetCol = (actColIdx * 3).coerceIn(0, 7)
                                                    runCatching { gridRequesters[charRows.lastIndex][targetCol].requestFocus() }
                                                } else {
                                                    runCatching { actionRowRequesters[actRowIdx - 1][actColIdx].requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                if (actRowIdx < actionRows.lastIndex) {
                                                    runCatching { actionRowRequesters[actRowIdx + 1][actColIdx].requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                if (actColIdx > 0) {
                                                    runCatching { actionRowRequesters[actRowIdx][actColIdx - 1].requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                if (actColIdx < rowItems.lastIndex) {
                                                    runCatching { actionRowRequesters[actRowIdx][actColIdx + 1].requestFocus() }
                                                }
                                                true
                                            }
                                            else -> false
                                        }
                                    } else {
                                        false
                                    }
                                },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = Color(0xFF1A1A1A),
                                focusedContainerColor = Color.White
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = if (isFocused) Color.Black else Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun Modifier.tvTrappedVerticalNav(
    index: Int,
    requesters: List<FocusRequester>
): Modifier = this
    .then(if (index in requesters.indices) Modifier.focusRequester(requesters[index]) else Modifier)
    .onPreviewKeyEvent { event ->
        if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
            when (event.nativeKeyEvent.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (index > 0 && index - 1 in requesters.indices) {
                        runCatching { requesters[index - 1].requestFocus() }
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (index < requesters.lastIndex && index + 1 in requesters.indices) {
                        runCatching { requesters[index + 1].requestFocus() }
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                else -> false
            }
        } else {
            false
        }
    }

