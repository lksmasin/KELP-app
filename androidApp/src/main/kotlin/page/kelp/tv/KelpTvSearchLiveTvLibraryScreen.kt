package page.kelp.tv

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Glow
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.WatchedType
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

enum class TvLibrarySection(val label: String) {
    CONTINUE_WATCHING("Rozkoukané"),
    HISTORY("Historie sledování"),
    WATCHLIST("Můj Watchlist")
}

private const val SEARCH_GRID_COLUMNS = 5
private const val SEARCH_DIMMED_POSTER_ALPHA = 0.38f

/**
 * Android TV 10-Foot Search Screen inspired by `/home/masin/Stažené/vyhledavani-ui-predloha.png`.
 *
 * - Left column: Minimalist borderless 6×6 keyboard (`a–z`, `0–9`), Space/Backspace row, and
 *   vertical "Nedávná vyhledávání" list.
 * - Right area: Underlined search query field at the top, followed by a multi-column grid of
 *   pure vertical `2:3` poster cards (`TvSearchVerticalPosterCard`) that DO NOT expand horizontally
 *   and have zero text/labels. Unfocused posters are dimmed (`0.38f`) while the focused poster
 *   lights up to `100%` brightness with a crisp white `2.dp` border.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun TvSearchScreen(
    controller: KelpAppController
) {
    val searchState by controller.searchState.collectAsState()
    val feed by controller.discoveryFeed.collectAsState()
    val query = searchState.query
    val history = searchState.history
    val isLoading = searchState.isSearching

    val topBarActiveTabFocusRequester = LocalTvActiveTabFocusRequester.current
    val contentEntryFocusRequester = LocalTvContentEntryFocusRequester.current
    val keyboardEntryFocusRequester = remember { FocusRequester() }
    val firstResultPosterFocusRequester = remember { FocusRequester() }

    val results = remember(query, searchState.mediaResults, feed) {
        if (query.isBlank()) {
            (feed.trending + feed.popularMovies + feed.popularTv).distinctBy { it.id }
        } else {
            searchState.mediaResults
        }
    }

    var focusedResultIndex by remember(results) { mutableIntStateOf(-1) }
    val isResultsGridFocused = focusedResultIndex >= 0

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(TvPalette.Background)
            .padding(start = 48.dp, top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(28.dp)
    ) {
        // LEFT COLUMN: Minimalist Borderless D-Pad Keyboard + Recent Searches
        Column(
            modifier = Modifier
                .width(248.dp)
                .fillMaxHeight()
                .padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Spacebar & Backspace minimal row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TvMinimalKeyButton(
                    label = "␣",
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .then(
                            if (contentEntryFocusRequester != null) {
                                Modifier.focusRequester(contentEntryFocusRequester)
                            } else {
                                Modifier
                            }
                        )
                        .focusProperties {
                            if (topBarActiveTabFocusRequester != null) {
                                up = topBarActiveTabFocusRequester
                            }
                        },
                    onClick = { controller.executeSearch("$query ") }
                )
                TvMinimalKeyButton(
                    label = "⌫",
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .focusProperties {
                            if (topBarActiveTabFocusRequester != null) {
                                up = topBarActiveTabFocusRequester
                            }
                            if (results.isNotEmpty()) {
                                right = firstResultPosterFocusRequester
                            }
                        },
                    onClick = {
                        if (query.isNotEmpty()) {
                            controller.executeSearch(query.dropLast(1))
                        }
                    }
                )
            }

            // 6x6 Minimal Character Grid (a-z, 0-9)
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TvDpadKeyboardRows.forEachIndexed { rowIdx, rowKeys ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        rowKeys.forEachIndexed { colIdx, keyChar ->
                            val isRightmostKey = colIdx == rowKeys.lastIndex
                            val keyModifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .let { mod ->
                                    if (rowIdx == 0 && colIdx == rowKeys.lastIndex) {
                                        mod.focusRequester(keyboardEntryFocusRequester)
                                    } else {
                                        mod
                                    }
                                }
                                .focusProperties {
                                    if (isRightmostKey && results.isNotEmpty()) {
                                        right = firstResultPosterFocusRequester
                                    }
                                }

                            TvMinimalKeyButton(
                                label = keyChar,
                                modifier = keyModifier,
                                onClick = { controller.executeSearch(query + keyChar) }
                            )
                        }
                    }
                }
            }

            // Recent Searches ("Nedávná vyhledávání")
            if (history.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(bottom = 4.dp)
                    ) {
                        KelpIcon(
                            icon = KelpIconType.SKIP_BACK,
                            color = TvPalette.TextMuted,
                            size = 16.dp
                        )
                        Text(
                            text = "Nedávná vyhledávání",
                            color = TvPalette.TextMuted,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    history.take(5).forEach { term ->
                        Surface(
                            onClick = { controller.executeSearch(term) },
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
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }

        // RIGHT AREA: Underlined Search Query Field + Pure Vertical 2:3 Poster Grid (no horizontal expansion, no labels)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = 20.dp, end = 48.dp)
        ) {
            // Minimalist Underlined Search Input Header
            Column(
                modifier = Modifier
                    .padding(bottom = 22.dp)
                    .width(540.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (query.isEmpty()) {
                            "Hledejte filmy, seriály nebo herce…"
                        } else {
                            query
                        },
                        color = if (query.isEmpty()) TvPalette.TextMuted else Color.White,
                        fontSize = 20.sp,
                        fontStyle = if (query.isEmpty()) FontStyle.Italic else FontStyle.Normal,
                        fontWeight = if (query.isEmpty()) FontWeight.Normal else FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (isLoading) {
                        Text(
                            text = "Hledám…",
                            color = TvPalette.TextSecondary,
                            fontSize = 13.sp
                        )
                    }
                }

                // Thin 1.dp underline matching /home/masin/Stažené/vyhledavani-ui-predloha.png
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Color(0xFF3A3A3A))
                )
            }

            Text(
                text = if (query.isBlank()) "Populární vyhledávání" else "Výsledky vyhledávání",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .padding(bottom = 14.dp)
                    .alpha(if (isResultsGridFocused) 1f else 0.42f)
            )

            if (results.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = if (isLoading) {
                            "Vyhledávání titulů…"
                        } else {
                            "Žádné výsledky pro dotaz „$query“"
                        },
                        color = TvPalette.TextSecondary,
                        fontSize = 16.sp
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(SEARCH_GRID_COLUMNS),
                    contentPadding = PaddingValues(bottom = 72.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(
                        items = results,
                        key = { _, item -> "tv_search_poster_${item.id}" }
                    ) { index, item ->
                        val isFocused = index == focusedResultIndex
                        val isLeftmostCol = index % SEARCH_GRID_COLUMNS == 0
                        val isTopRow = index < SEARCH_GRID_COLUMNS

                        val posterModifier = Modifier
                            .let { mod ->
                                if (index == 0) mod.focusRequester(firstResultPosterFocusRequester) else mod
                            }
                            .focusProperties {
                                if (isLeftmostCol) {
                                    left = keyboardEntryFocusRequester
                                }
                                if (isTopRow && topBarActiveTabFocusRequester != null) {
                                    up = topBarActiveTabFocusRequester
                                }
                            }

                        TvSearchVerticalPosterCard(
                            item = item,
                            isFocused = isFocused,
                            httpClient = controller.httpClient,
                            onFocusChanged = { hasFocus ->
                                if (hasFocus) {
                                    focusedResultIndex = index
                                } else if (focusedResultIndex == index) {
                                    focusedResultIndex = -1
                                }
                            },
                            onClick = { controller.openMediaDetail(item) },
                            modifier = posterModifier
                        )
                    }
                }
            }
        }
    }
}

/**
 * Pure vertical `2:3` poster card for Search Results (`androidx.tv.material3.Card`):
 * - Never expands horizontally.
 * - Zero labels, zero text overlays.
 * - Dimmed (`0.38f`) when unfocused; `100%` brightness (`1.0f`) + crisp `2.dp` white border when focused.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvSearchVerticalPosterCard(
    item: MediaSummary,
    isFocused: Boolean,
    httpClient: io.ktor.client.HttpClient,
    onFocusChanged: (Boolean) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardAlpha by animateFloatAsState(
        targetValue = if (isFocused) 1f else SEARCH_DIMMED_POSTER_ALPHA,
        animationSpec = tween(durationMillis = 150),
        label = "searchPosterAlpha"
    )

    Card(
        onClick = onClick,
        shape = CardDefaults.shape(shape = RoundedCornerShape(8.dp)),
        colors = CardDefaults.colors(
            containerColor = TvPalette.SurfaceCard,
            focusedContainerColor = TvPalette.SurfaceCard
        ),
        scale = CardDefaults.scale(
            scale = 1.0f,
            focusedScale = 1.04f
        ),
        border = CardDefaults.border(
            border = Border.None,
            focusedBorder = Border(
                border = BorderStroke(2.dp, Color.White),
                shape = RoundedCornerShape(8.dp)
            )
        ),
        modifier = modifier
            .width(148.dp)
            .height(220.dp)
            .alpha(cardAlpha)
            .onFocusChanged { state ->
                onFocusChanged(state.isFocused)
            }
    ) {
        TvAsyncPoster(
            url = item.posterUrl ?: item.backdropUrl,
            contentDescription = null,
            httpClient = httpClient,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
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

/**
 * Standalone Native Android TV 10-Foot Live TV & XMLTV EPG Guide Screen.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvLiveTvScreen(
    controller: KelpAppController
) {
    val liveTvState by controller.liveTvState.collectAsState()
    val channels = liveTvState.channels
    val selectedGroup = liveTvState.selectedGroup
    val epgMap = liveTvState.epgByChannel
    val nowSec = remember { currentTimeMillis() / 1000L }

    val groups = remember(channels) {
        listOf("Všechny kanály") + channels.mapNotNull { it.group }.distinct()
    }
    val visibleChannels = remember(channels, selectedGroup) {
        if (selectedGroup == "Všechny kanály") channels
        else channels.filter { it.group == selectedGroup }
    }
    var selectedChannel by remember(visibleChannels) { mutableStateOf(visibleChannels.firstOrNull()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 40.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(
                items = groups,
                key = { "tv_ltv_grp_$it" }
            ) { grp ->
                TvFilterChipWidget(
                    label = grp,
                    selected = grp == selectedGroup,
                    onClick = { controller.selectLiveTvGroup(grp) }
                )
            }
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            LazyColumn(
                modifier = Modifier
                    .width(420.dp)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(
                    items = visibleChannels,
                    key = { "tv_ch_${it.id}" }
                ) { ch ->
                    val isSelected = selectedChannel?.id == ch.id
                    val chEpg = epgMap[ch.epgId ?: ch.id] ?: emptyList()
                    val currentProg = chEpg.firstOrNull { it.isRunningAt(nowSec) }

                    Surface(
                        onClick = {
                            selectedChannel = ch
                            controller.playLiveChannel(ch)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = if (isSelected) TvPalette.Crimson.copy(alpha = 0.24f) else TvPalette.Surface,
                            focusedContainerColor = TvPalette.SurfaceFocused
                        ),
                        border = ClickableSurfaceDefaults.border(
                            border = Border(
                                BorderStroke(1.dp, if (isSelected) TvPalette.Crimson else TvPalette.CardBorder),
                                shape = RoundedCornerShape(14.dp)
                            ),
                            focusedBorder = Border(BorderStroke(2.5.dp, TvPalette.Crimson), shape = RoundedCornerShape(14.dp))
                        ),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
                        glow = ClickableSurfaceDefaults.glow(
                            focusedGlow = Glow(TvPalette.Crimson.copy(alpha = 0.4f), 14.dp)
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(TvPalette.SurfaceElevated),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = ch.name.take(3).uppercase(),
                                    color = TvPalette.CrimsonBright,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = ch.name,
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = currentProg?.title ?: (ch.group ?: "TV Kanál"),
                                    color = TvPalette.TextSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (currentProg != null) {
                                    val prog = currentProg.progressAt(nowSec).toFloat()
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(3.dp)
                                            .background(Color.White.copy(alpha = 0.2f))
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxHeight()
                                                .fillMaxWidth(prog)
                                                .background(TvPalette.Crimson)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val activeCh = selectedChannel ?: visibleChannels.firstOrNull()
            if (activeCh != null) {
                val chPrograms = epgMap[activeCh.epgId ?: activeCh.id] ?: emptyList()
                val nowProg = chPrograms.firstOrNull { it.isRunningAt(nowSec) }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(20.dp))
                        .background(TvPalette.Surface)
                        .border(1.dp, TvPalette.CardBorder, RoundedCornerShape(20.dp))
                        .padding(28.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(TvPalette.Crimson)
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "ŽIVÉ VYSÍLÁNÍ",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                            Text(
                                text = activeCh.group ?: "Televize",
                                color = TvPalette.TextSecondary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Text(
                            text = activeCh.name,
                            color = Color.White,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Black
                        )

                        if (nowProg != null) {
                            Text(
                                text = "Právě běží: ${nowProg.title}",
                                color = TvPalette.MatchGreen,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            if (!nowProg.description.isNullOrBlank()) {
                                Text(
                                    text = nowProg.description!!,
                                    color = TvPalette.TextSecondary,
                                    fontSize = 14.sp,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Programový průvodce (EPG)",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )

                        chPrograms.take(4).forEach { prog ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(TvPalette.SurfaceElevated)
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = prog.title,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (prog.isRunningAt(nowSec)) "PRÁVĚ BĚŽÍ" else "NÁSLEDUJE",
                                    color = if (prog.isRunningAt(nowSec)) TvPalette.MatchGreen else TvPalette.TextMuted,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    TvActionButton(
                        text = "Spustit živé vysílání (${activeCh.name})",
                        iconType = KelpIconType.PLAY,
                        onClick = { controller.playLiveChannel(activeCh) }
                    )
                }
            }
        }
    }
}

/**
 * Standalone Native Android TV 10-Foot Library Screen (Rozkoukané, Historie, Watchlist).
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvLibraryScreen(
    controller: KelpAppController
) {
    var activeTab by remember { mutableStateOf(TvLibrarySection.CONTINUE_WATCHING) }
    val upNextItems by controller.storage.upNextItems.collectAsState()
    val watchedItems by controller.storage.watchedItems.collectAsState()
    val watchlist by controller.watchlist.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 40.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvLibrarySection.entries.forEach { tab ->
                    TvFilterChipWidget(
                        label = tab.label,
                        selected = tab == activeTab,
                        onClick = { activeTab = tab }
                    )
                }
            }
            Text(
                text = "${watchedItems.size} záznamů v profilu",
                color = TvPalette.TextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        val displayCards: List<MediaSummary> = remember(activeTab, upNextItems, watchedItems, watchlist) {
            when (activeTab) {
                TvLibrarySection.CONTINUE_WATCHING -> upNextItems.map {
                    val tmdbId = it.showTmdbId ?: it.tmdbId
                    MediaSummary(
                        id = "tmdb:$tmdbId",
                        tmdbId = tmdbId,
                        title = it.title,
                        type = if (it.type == WatchedType.EPISODE) MediaType.SERIES else MediaType.MOVIE,
                        posterUrl = it.posterUrl
                    )
                }
                TvLibrarySection.HISTORY -> watchedItems.map {
                    val tmdbId = it.showTmdbId ?: it.tmdbId
                    MediaSummary(
                        id = "tmdb:$tmdbId",
                        tmdbId = tmdbId,
                        title = it.showTitle ?: it.title,
                        type = if (it.type == WatchedType.EPISODE) MediaType.SERIES else MediaType.MOVIE,
                        posterUrl = it.posterPath
                    )
                }
                TvLibrarySection.WATCHLIST -> watchlist
            }
        }

        if (displayCards.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "V této sekci knihovny zatím nejsou žádné položky.",
                    color = TvPalette.TextSecondary,
                    fontSize = 16.sp
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 168.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(
                    items = displayCards,
                    key = { "tv_lib_${activeTab.name}_${it.id}" }
                ) { card ->
                    TvPosterCard(
                        item = card,
                        httpClient = controller.httpClient,
                        onClick = { controller.openMediaDetail(card) }
                    )
                }
            }
        }
    }
}
