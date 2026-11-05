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
import androidx.compose.ui.graphics.Color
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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

enum class TvLibrarySection(val label: String) {
    CONTINUE_WATCHING("Rozkoukané"),
    WATCHLIST("Uložené v knihovně"),
    HISTORY("Historie sledování")
}

private const val SEARCH_GRID_COLUMNS = 5
private const val SEARCH_DIMMED_POSTER_ALPHA = 0.38f

/**
 * Desktop TV Search Screen inspired by `/home/masin/Stažené/vyhledavani-ui-predloha.png`
 * with full Mouse, D-pad, AND physical Keyboard typing + Ctrl+V paste support.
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
    val clipboardManager = LocalClipboardManager.current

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
            .padding(start = 48.dp, top = 8.dp)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    if ((event.isCtrlPressed || event.isMetaPressed) && event.key == Key.V) {
                        val pasted = clipboardManager.getText()?.text.orEmpty()
                        if (pasted.isNotEmpty()) {
                            controller.executeSearch(query + pasted)
                        }
                        return@onPreviewKeyEvent true
                    }
                    if (event.key == Key.Backspace) {
                        if (query.isNotEmpty()) {
                            controller.executeSearch(query.dropLast(1))
                        }
                        return@onPreviewKeyEvent true
                    }
                    val codePoint = event.utf16CodePoint
                    // Allow direct physical keyboard typing when not pressing Space/Enter to activate a focused button
                    if (codePoint >= 32 &&
                        event.key != Key.Enter &&
                        event.key != Key.NumPadEnter &&
                        event.key != Key.Spacebar &&
                        !event.isCtrlPressed &&
                        !event.isMetaPressed
                    ) {
                        controller.executeSearch(query + codePoint.toChar())
                        return@onPreviewKeyEvent true
                    }
                }
                false
            },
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
 * Pure vertical `2:3` poster card for Search Results:
 * - Never expands horizontally.
 * - Zero labels, zero text overlays.
 * - Dimmed (`0.38f`) when unfocused; `100%` brightness (`1.0f`) + crisp `2.dp` white border when focused or hovered.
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

private data class TvLiveTvTextInputRequest(
    val title: String,
    val subtitle: String,
    val initialValue: String,
    val isSecret: Boolean = false,
    val onConfirm: (String) -> Unit
)

private fun formatEpgClock(epochSeconds: Long): String {
    if (epochSeconds <= 0L) return ""
    return runCatching {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(epochSeconds * 1000L))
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
 * Standalone Desktop TV Live TV Screen (`M3U`, `Xtream Codes API`, `XMLTV EPG`) with Mouse & Keyboard support.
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
 * Compact, trapped On-Screen Keyboard tailored for M3U, Xtream Codes, and XMLTV URLs & credentials,
 * enhanced with physical keyboard typing & Ctrl+V clipboard paste on Desktop.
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
    val clipboardManager = LocalClipboardManager.current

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
                    if ((event.isCtrlPressed || event.isMetaPressed) && event.key == Key.V) {
                        val pasted = clipboardManager.getText()?.text.orEmpty()
                        if (pasted.isNotEmpty()) {
                            textValue += pasted.trim()
                        }
                        return@onPreviewKeyEvent true
                    }
                    val codePoint = event.utf16CodePoint
                    when {
                        event.key == Key.Backspace -> {
                            if (textValue.isNotEmpty()) {
                                textValue = textValue.dropLast(1)
                            }
                            true
                        }
                        codePoint in 32..126 &&
                            event.key != Key.Enter &&
                            event.key != Key.NumPadEnter &&
                            event.key != Key.Spacebar -> {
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
                textValue.isEmpty() -> "Vyberte znaky níže, pište na klávesnici nebo vložte přes Ctrl+V..."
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
                "Vložit (Ctrl+V)" to {
                    val pasted = clipboardManager.getText()?.text.orEmpty()
                    if (pasted.isNotEmpty()) {
                        textValue += pasted.trim()
                    }
                },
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

private data class TvLibraryEntry(
    val key: String,
    val media: MediaSummary,
    val typeLabel: String,
    val statusBadge: String,
    val pillBadge: String?,
    val progressFraction: Float?
)

private const val LIBRARY_GRID_COLUMNS = 6

/**
 * Standalone Desktop TV Library Screen (`Rozkoukané`, `Uložené v knihovně`, `Historie sledování`).
 *
 * Designed in pure high-contrast monochrome with vertical `2:3` poster cards,
 * progress bars for in-progress titles, and a live focused/hovered item header.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun TvLibraryScreen(
    controller: KelpAppController
) {
    var activeTab by remember { mutableStateOf(TvLibrarySection.CONTINUE_WATCHING) }
    val upNextItems by controller.storage.upNextItems.collectAsState()
    val watchedItems by controller.storage.watchedItems.collectAsState()
    val watchlist by controller.watchlist.collectAsState()

    val fallbackTopTabRequester = remember { FocusRequester() }
    val fallbackEntryRequester = remember { FocusRequester() }
    val topBarActiveTabFocusRequester = LocalTvActiveTabFocusRequester.current ?: fallbackTopTabRequester
    val contentEntryFocusRequester = LocalTvContentEntryFocusRequester.current ?: fallbackEntryRequester
    val firstPosterFocusRequester = remember { FocusRequester() }

    val sectionRequesters = remember {
        TvLibrarySection.entries.associateWith { FocusRequester() }
    }

    val continueEntries = remember(upNextItems) {
        upNextItems.map { item ->
            val tmdbId = item.showTmdbId ?: item.tmdbId
            val isSeries = item.type == WatchedType.EPISODE
            val isResume = !item.isNextEpisode && item.resumePositionSeconds > 0
            val fraction = if (isResume && item.progress > 0.0) {
                item.progress.toFloat().coerceIn(0.04f, 0.96f)
            } else null

            val statusText = when {
                isResume && isSeries -> {
                    val epTag = "S${item.seasonNumber ?: 1}, E${item.episodeNumber ?: 1}"
                    "$epTag • Pokračovat od ${formatLibraryResumeClock(item.resumePositionSeconds)}"
                }
                isResume -> {
                    "Pokračovat od ${formatLibraryResumeClock(item.resumePositionSeconds)}"
                }
                isSeries -> {
                    val epTag = "S${item.seasonNumber ?: 1}, E${item.episodeNumber ?: 1}"
                    "Další díl: $epTag"
                }
                else -> "Rozkoukáno"
            }

            val pillText = when {
                isSeries && item.seasonNumber != null && item.episodeNumber != null ->
                    "S${item.seasonNumber}:E${item.episodeNumber}"
                isResume -> "ROZKOUKÁNO"
                else -> null
            }

            TvLibraryEntry(
                key = "cont_${item.type.name}_${tmdbId}_${item.seasonNumber ?: 0}_${item.episodeNumber ?: 0}",
                media = MediaSummary(
                    id = "tmdb:$tmdbId",
                    tmdbId = tmdbId,
                    title = item.title,
                    type = if (isSeries) MediaType.SERIES else MediaType.MOVIE,
                    posterUrl = item.posterUrl
                ),
                typeLabel = if (isSeries) "Seriál" else "Film",
                statusBadge = statusText,
                pillBadge = pillText,
                progressFraction = fraction
            )
        }
    }

    val watchlistEntries = remember(watchlist) {
        watchlist.map { media ->
            TvLibraryEntry(
                key = "wl_${media.id}",
                media = media,
                typeLabel = if (media.type == MediaType.SERIES) "Seriál" else "Film",
                statusBadge = "Uloženo v knihovně",
                pillBadge = null,
                progressFraction = null
            )
        }
    }

    val historyEntries = remember(watchedItems) {
        val seenIds = mutableSetOf<String>()
        buildList {
            for (item in watchedItems) {
                val tmdbId = item.showTmdbId ?: item.tmdbId
                val isSeries = item.type == WatchedType.EPISODE
                val uniqueKey = "${if (isSeries) "tv" else "movie"}_$tmdbId"
                if (!seenIds.add(uniqueKey)) continue

                val isCompleted = item.status == WatchedStatus.WATCHED
                val resumeSec = item.watchedDurationSeconds ?: 0

                val statusText = when {
                    isCompleted && isSeries -> "Zhlédnuto • Poslední díl S${item.seasonNumber ?: 1}, E${item.episodeNumber ?: 1}"
                    !isCompleted && isSeries -> "Rozkoukáno • S${item.seasonNumber ?: 1}, E${item.episodeNumber ?: 1} (${formatLibraryResumeClock(resumeSec)})"
                    isCompleted -> "Zhlédnuto"
                    else -> "Rozkoukáno (${formatLibraryResumeClock(resumeSec)})"
                }

                val pillText = if (isSeries && item.seasonNumber != null && item.episodeNumber != null) {
                    "S${item.seasonNumber}:E${item.episodeNumber}"
                } else null

                val fraction = if (!isCompleted && item.progress > 0.0) {
                    item.progress.toFloat().coerceIn(0.04f, 0.96f)
                } else null

                add(
                    TvLibraryEntry(
                        key = "hist_$uniqueKey",
                        media = MediaSummary(
                            id = "tmdb:$tmdbId",
                            tmdbId = tmdbId,
                            title = item.showTitle?.takeIf { it.isNotBlank() } ?: item.title,
                            type = if (isSeries) MediaType.SERIES else MediaType.MOVIE,
                            posterUrl = item.posterPath
                        ),
                        typeLabel = if (isSeries) "Seriál" else "Film",
                        statusBadge = statusText,
                        pillBadge = pillText,
                        progressFraction = fraction
                    )
                )
            }
        }
    }

    val displayEntries = when (activeTab) {
        TvLibrarySection.CONTINUE_WATCHING -> continueEntries
        TvLibrarySection.WATCHLIST -> watchlistEntries
        TvLibrarySection.HISTORY -> historyEntries
    }

    var focusedEntry by remember(activeTab, displayEntries) {
        mutableStateOf(displayEntries.firstOrNull())
    }

    val activeSectionRequester = sectionRequesters[activeTab] ?: contentEntryFocusRequester

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 48.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Top Section Filter Row + Contextual Action Button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvLibrarySection.entries.forEachIndexed { idx, tab ->
                    val count = when (tab) {
                        TvLibrarySection.CONTINUE_WATCHING -> continueEntries.size
                        TvLibrarySection.WATCHLIST -> watchlistEntries.size
                        TvLibrarySection.HISTORY -> historyEntries.size
                    }
                    val req = sectionRequesters.getValue(tab)
                    TvLiveMonochromePill(
                        label = "${tab.label} ($count)",
                        selected = tab == activeTab,
                        onClick = { activeTab = tab },
                        modifier = Modifier
                            .then(
                                if (idx == 0) Modifier.focusRequester(contentEntryFocusRequester)
                                else Modifier
                            )
                            .focusRequester(req)
                            .focusProperties {
                                up = topBarActiveTabFocusRequester
                                if (displayEntries.isNotEmpty()) {
                                    down = firstPosterFocusRequester
                                }
                            }
                    )
                }
            }

            if (activeTab == TvLibrarySection.HISTORY && historyEntries.isNotEmpty()) {
                TvLiveMonochromePill(
                    label = "Vymazat historii",
                    selected = false,
                    icon = KelpIconType.TRASH,
                    onClick = { controller.clearWatchHistory() },
                    modifier = Modifier.focusProperties {
                        up = topBarActiveTabFocusRequester
                        down = firstPosterFocusRequester
                    }
                )
            } else if (activeTab == TvLibrarySection.WATCHLIST && focusedEntry != null) {
                TvLiveMonochromePill(
                    label = "Odebrat z knihovny",
                    selected = false,
                    icon = KelpIconType.TRASH,
                    onClick = { focusedEntry?.media?.let { controller.toggleWatchlist(it) } },
                    modifier = Modifier.focusProperties {
                        up = topBarActiveTabFocusRequester
                        if (displayEntries.isNotEmpty()) {
                            down = firstPosterFocusRequester
                        }
                    }
                )
            }
        }

        if (displayEntries.isEmpty()) {
            val emptyMessage = when (activeTab) {
                TvLibrarySection.CONTINUE_WATCHING ->
                    "Zatím nemáte žádné rozkoukané filmy ani seriály."
                TvLibrarySection.WATCHLIST ->
                    "Vaše knihovna je prázdná. Přidejte si filmy nebo seriály tlačítkem '+ Knihovna' v detailu titulu."
                TvLibrarySection.HISTORY ->
                    "Historie sledování v tomto profilu je zatím prázdná."
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 40.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = emptyMessage,
                    color = Color(0xFF8E8E8E),
                    fontSize = 16.sp,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            // Live Focused Item Status Header
            val currentFocus = focusedEntry ?: displayEntries.first()
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = currentFocus.media.title,
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${currentFocus.typeLabel}  •  ${currentFocus.statusBadge}",
                    color = Color(0xFFB8B8B8),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // 6-column vertical 2:3 Poster Grid
            LazyVerticalGrid(
                columns = GridCells.Fixed(LIBRARY_GRID_COLUMNS),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 36.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(
                    items = displayEntries,
                    key = { _, entry -> entry.key }
                ) { index, entry ->
                    val isTopRow = index < LIBRARY_GRID_COLUMNS
                    val isFirstItem = index == 0

                    TvLibraryVerticalPosterCard(
                        entry = entry,
                        httpClient = controller.httpClient,
                        onFocused = { focusedEntry = entry },
                        onClick = { controller.openMediaDetail(entry.media) },
                        modifier = Modifier
                            .then(
                                if (isFirstItem) Modifier.focusRequester(firstPosterFocusRequester)
                                else Modifier
                            )
                            .focusProperties {
                                if (isTopRow) {
                                    up = activeSectionRequester
                                }
                            }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvLibraryVerticalPosterCard(
    entry: TvLibraryEntry,
    httpClient: io.ktor.client.HttpClient,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val posterAlpha by animateFloatAsState(
        targetValue = if (isFocused) 1.0f else SEARCH_DIMMED_POSTER_ALPHA,
        animationSpec = tween(durationMillis = 150),
        label = "tvLibraryPosterAlpha"
    )
    val cardShape = RoundedCornerShape(10.dp)

    Card(
        onClick = onClick,
        modifier = modifier
            .size(width = 148.dp, height = 220.dp)
            .onFocusChanged { state ->
                isFocused = state.isFocused
                if (state.isFocused) {
                    onFocused()
                }
            },
        shape = CardDefaults.shape(shape = cardShape),
        colors = CardDefaults.colors(
            containerColor = Color(0xFF141414),
            focusedContainerColor = Color(0xFF1E1E1E)
        ),
        scale = CardDefaults.scale(
            scale = 1.0f,
            focusedScale = 1.05f
        ),
        border = CardDefaults.border(
            border = Border.None,
            focusedBorder = Border(
                border = BorderStroke(2.dp, Color.White),
                shape = cardShape
            )
        ),
        glow = CardDefaults.glow(
            glow = Glow.None,
            focusedGlow = Glow.None
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .alpha(posterAlpha)
        ) {
            TvAsyncPoster(
                url = entry.media.posterUrl ?: entry.media.backdropUrl,
                contentDescription = entry.media.title,
                httpClient = httpClient,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )

            if (!entry.pillBadge.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = entry.pillBadge,
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (entry.progressFraction != null) {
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
                            .fillMaxWidth(entry.progressFraction)
                            .background(Color.White)
                    )
                }
            }
        }
    }
}
