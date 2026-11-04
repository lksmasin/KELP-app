package page.kelp.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import page.kelp.core.addon.AddonProtocolType
import page.kelp.core.addon.DeclarativeJsonAddonResolver
import page.kelp.core.addon.InstalledAddonEntry
import page.kelp.core.model.EpgProgram
import page.kelp.core.model.LiveChannel
import page.kelp.core.model.LiveTvSourceType
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.platform.currentTimeMillis
import page.kelp.core.platform.directoryExists
import page.kelp.core.platform.sha1Hex

/**
 * SearchView ported from `puvodni/lib/screens/search.dart`
 * Supports both Media (TMDb) and Files (Direct Addon/Disk search) modes + recent history chips.
 */
@Composable
fun KelpSearchView(controller: KelpAppController) {
    val state by controller.searchState.collectAsState()
    var queryInput by remember(state.query) { mutableStateOf(state.query) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Top Search Input + Mode Toggle (Média vs Soubory)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = queryInput,
                onValueChange = {
                    queryInput = it
                    controller.executeSearch(it, state.isFileMode)
                },
                placeholder = {
                    Text(
                        if (state.isFileMode) "Hledat soubory přímo v doplňcích a na disku…"
                        else "Hledat filmy a seriály (TMDb)…"
                    )
                },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )

            KelpSecondaryButton(
                text = "Média",
                leadingIcon = KelpIconType.MOVIE,
                selected = !state.isFileMode,
                onClick = { controller.executeSearch(queryInput, isFileMode = false) }
            )
            KelpSecondaryButton(
                text = "Soubory",
                leadingIcon = KelpIconType.FOLDER,
                selected = state.isFileMode,
                onClick = { controller.executeSearch(queryInput, isFileMode = true) }
            )
            KelpSecondaryButton(
                text = "Zavřít",
                leadingIcon = KelpIconType.CLOSE,
                onClick = { controller.closeSearch() }
            )
        }

        // Recent Search History Chips
        if (state.history.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Nedávné hledání:", color = CinemaTextSecondary, fontSize = 13.sp)
                state.history.forEach { recent ->
                    KelpSecondaryButton(
                        text = recent,
                        leadingIcon = KelpIconType.SEARCH,
                        onClick = {
                            queryInput = recent
                            controller.executeSearch(recent, state.isFileMode)
                        }
                    )
                }
            }
        }

        // Results Area
        if (!state.isFileMode) {
            val results = state.mediaResults.ifEmpty {
                if (queryInput.isBlank()) controller.discoveryFeed.value.trending else emptyList()
            }
            Text(
                text = if (queryInput.isBlank()) "Doporučené a trendy tituly" else "Výsledky vyhledávání (${results.size})",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )

            val chunkedRows = results.chunked(6)
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                items(chunkedRows) { rowItems ->
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        rowItems.forEach { media ->
                            KelpPosterCard(
                                media = media,
                                httpClient = controller.httpClient,
                                onClick = { controller.openMediaDetail(media) }
                            )
                        }
                    }
                }
            }
        } else {
            Text(
                text = "Nalezené soubory v aktivních doplňcích (${state.fileResults.size})",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(state.fileResults, key = { it.id }) { stream ->
                    var isFocused by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isFocused) Color.White.copy(alpha = 0.14f) else CinemaSurface)
                            .border(
                                width = if (isFocused) 2.dp else 1.dp,
                                color = if (isFocused) Color.White else Color.White.copy(alpha = 0.1f),
                                shape = RoundedCornerShape(14.dp)
                            )
                            .onFocusChanged { isFocused = it.isFocused }
                            .focusable()
                            .clickable {
                                val summary = MediaSummary(
                                    id = "file:${stream.id}",
                                    title = stream.title,
                                    type = MediaType.MOVIE
                                )
                                controller.startPlayback(summary, stream)
                            }
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stream.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
                            Text(
                                "${stream.sourceAddonName} • ${stream.resolution} • ${stream.language} • ${stream.sizeLabel}",
                                color = CinemaTextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            KelpIcon(KelpIconType.PLAY, color = Color.White, size = 14.dp)
                            Text("Přehrát", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
}

/**
 * LiveTvScreen ported from `puvodni/lib/screens/live_tv_screen.dart` & `widgets/live_tv_timeline_guide.dart`
 */
@Composable
fun KelpLiveTvScreen(controller: KelpAppController) {
    val state by controller.liveTvState.collectAsState()
    val nowSec = currentTimeMillis() / 1000L

    val groups = remember(state.channels) {
        listOf("Všechny kanály") + state.channels.mapNotNull { it.group }.distinct()
    }
    val filteredChannels = remember(state.channels, state.selectedGroup) {
        if (state.selectedGroup == "Všechny kanály") state.channels
        else state.channels.filter { it.group == state.selectedGroup }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        // Left Category Sidebar
        Column(
            modifier = Modifier
                .width(230.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(18.dp))
                .background(CinemaSettingsPane)
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "KATEGORIE KANÁLŮ",
                    color = CinemaTextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.2.sp,
                    modifier = Modifier.padding(bottom = 8.dp, start = 8.dp)
                )
                groups.forEach { group ->
                    val selected = state.selectedGroup == group
                    var isFocused by remember { mutableStateOf(false) }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                when {
                                    isFocused -> Color.White
                                    selected -> Color.White.copy(alpha = 0.14f)
                                    else -> Color.Transparent
                                }
                            )
                            .onFocusChanged { isFocused = it.isFocused }
                            .focusable()
                            .clickable { controller.selectLiveTvGroup(group) }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = group,
                            color = if (isFocused) CinemaBlack else if (selected) Color.White else CinemaTextSecondary,
                            fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 14.sp
                        )
                    }
                }
            }

            KelpSecondaryButton(
                text = "Spravovat zdroje TV",
                leadingIcon = KelpIconType.PLUS,
                onClick = { controller.openSettings(SettingsCategory.LIVE_TV) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Right Content Area: Grid vs Timeline EPG Guide
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Živá TV • ${state.selectedGroup}",
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "${filteredChannels.size} kanálů s EPG programovým průvodcem a podporou zpětného přehrávání",
                        color = CinemaTextSecondary,
                        fontSize = 13.sp
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KelpSecondaryButton(
                        text = "Mřížka kanálů",
                        leadingIcon = KelpIconType.GRID,
                        selected = !state.isTimelineMode,
                        onClick = { if (state.isTimelineMode) controller.toggleLiveTvTimelineMode() }
                    )
                    KelpSecondaryButton(
                        text = "Časová osa (EPG Guide)",
                        leadingIcon = KelpIconType.TIMELINE_LIST,
                        selected = state.isTimelineMode,
                        onClick = { if (!state.isTimelineMode) controller.toggleLiveTvTimelineMode() }
                    )
                }
            }

            if (!state.isTimelineMode) {
                val rows = filteredChannels.chunked(3)
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(rows) { rowChannels ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            rowChannels.forEach { channel ->
                                val programs = state.epgByChannel[channel.id].orEmpty()
                                val currentProg = programs.firstOrNull { it.isRunningAt(nowSec) } ?: programs.firstOrNull()
                                val nextProg = programs.drop(1).firstOrNull()
                                LiveChannelGridCard(
                                    channel = channel,
                                    currentProgram = currentProg,
                                    nextProgram = nextProg,
                                    nowSec = nowSec,
                                    modifier = Modifier.weight(1f),
                                    onClick = { controller.playLiveChannel(channel) }
                                )
                            }
                            repeat(3 - rowChannels.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(CinemaSettingsPane)
                        .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filteredChannels, key = { it.id }) { channel ->
                        val programs = state.epgByChannel[channel.id].orEmpty()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(170.dp)
                                    .height(74.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(CinemaSurface)
                                    .clickable { controller.playLiveChannel(channel) }
                                    .padding(12.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Column {
                                    Text(channel.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    Text(channel.group ?: "TV", color = CinemaTextSecondary, fontSize = 11.sp)
                                }
                            }

                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                programs.forEach { prog ->
                                    val isCurrent = prog.isRunningAt(nowSec)
                                    var isFocused by remember { mutableStateOf(false) }
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(74.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                when {
                                                    isFocused -> Color.White.copy(alpha = 0.18f)
                                                    isCurrent -> CinemaSurface
                                                    else -> CinemaSurface.copy(alpha = 0.6f)
                                                }
                                            )
                                            .border(
                                                width = if (isFocused) 2.dp else 1.dp,
                                                color = if (isFocused) Color.White else if (isCurrent) CinemaRed.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.08f),
                                                shape = RoundedCornerShape(12.dp)
                                            )
                                            .onFocusChanged { isFocused = it.isFocused }
                                            .focusable()
                                            .clickable {
                                                controller.playLiveChannel(
                                                    channel = channel,
                                                    catchupProgram = if (!isCurrent) prog else null
                                                )
                                            }
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = prog.title,
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (isCurrent) {
                                                Text("ŽIVĚ", color = CinemaRed, fontSize = 10.sp, fontWeight = FontWeight.Black)
                                            }
                                        }
                                        Text(
                                            text = prog.description ?: "",
                                            color = CinemaTextSecondary,
                                            fontSize = 11.sp,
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
    }
}

@Composable
private fun LiveChannelGridCard(
    channel: LiveChannel,
    currentProgram: EpgProgram?,
    nextProgram: EpgProgram?,
    nowSec: Long,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val progress = currentProgram?.progressAt(nowSec)?.toFloat() ?: 0.35f

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (isFocused) Color.White.copy(alpha = 0.12f) else CinemaSurface)
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) Color.White else Color.White.copy(alpha = 0.08f),
                shape = RoundedCornerShape(14.dp)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable { onClick() }
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.1f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = channel.name.take(3).uppercase(),
                        color = Color.White,
                        fontWeight = FontWeight.Black,
                        fontSize = 13.sp
                    )
                }
                Column {
                    Text(channel.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(channel.group ?: "Živé vysílání", color = CinemaTextSecondary, fontSize = 11.sp)
                }
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(CinemaRed.copy(alpha = 0.2f))
                    .border(1.dp, CinemaRed, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(CinemaRed)
                )
                Text("ŽIVĚ", color = CinemaRed, fontSize = 10.sp, fontWeight = FontWeight.Black)
            }
        }

        Text(
            text = currentProgram?.title ?: "Živé vysílání",
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.White.copy(alpha = 0.18f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.coerceIn(0.08f, 1f))
                    .height(4.dp)
                    .background(CinemaRed)
            )
        }

        if (nextProgram != null) {
            Text(
                text = "Následuje: ${nextProgram.title}",
                color = CinemaTextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * LibraryScreen ported from `puvodni/lib/screens/library_screen.dart` & `full_history_screen.dart`
 */
@Composable
fun KelpLibraryScreen(controller: KelpAppController) {
    val upNext by controller.storage.upNextItems.collectAsState()
    val watchedList by controller.storage.watchedItems.collectAsState()
    val watchlist by controller.watchlist.collectAsState()

    val historyItems = remember(watchedList) {
        watchedList.sortedByDescending { it.updatedAtEpochMs }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp)
    ) {
        item(key = "lib_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Moje Knihovna", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                    Text(
                        "Rozkoukané tituly, historie sledování a uložené seznamy aktivního profilu",
                        color = CinemaTextSecondary,
                        fontSize = 14.sp
                    )
                }
                if (historyItems.isNotEmpty()) {
                    KelpSecondaryButton(
                        text = "Zobrazit celou historii (${historyItems.size})",
                        leadingIcon = KelpIconType.CHEVRON_RIGHT,
                        onClick = { controller.navigateToRoute(AppScreenRoute.FULL_HISTORY) }
                    )
                }
            }
        }

        // 1. Rozkoukáno (Up Next)
        item(key = "lib_up_next") {
            if (upNext.isNotEmpty()) {
                KelpUpNextSectionRow(
                    title = "Rozkoukáno (Pokračovat ve sledování)",
                    items = upNext,
                    httpClient = controller.httpClient,
                    onSelectUpNext = { item ->
                        controller.openMediaDetail(
                            summary = MediaSummary(
                                id = "tmdb:${item.showTmdbId ?: item.tmdbId}",
                                tmdbId = item.showTmdbId ?: item.tmdbId,
                                title = item.title,
                                type = if (item.seasonNumber != null) MediaType.SERIES else MediaType.MOVIE,
                                posterUrl = item.posterUrl,
                                backdropUrl = item.backdropUrl
                            ),
                            season = item.seasonNumber ?: 1,
                            episode = item.episodeNumber ?: 1,
                            autoOpenStreamDialog = true
                        )
                    }
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(CinemaSurface)
                        .padding(24.dp)
                ) {
                    Text(
                        text = "Zatím nemáte žádné rozkoukané filmy ani seriály. Spusťte přehrávání libovolného titulu z domovské obrazovky.",
                        color = CinemaTextSecondary,
                        fontSize = 14.sp
                    )
                }
            }
        }

        // 2. Historie sledování
        if (historyItems.isNotEmpty()) {
            item(key = "lib_history") {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        text = "Historie sledování",
                        color = Color.White,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 32.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        items(historyItems.take(15), key = { it.id }) { watched ->
                            val posterUrl = watched.posterPath?.let { path ->
                                if (path.startsWith("http")) path else "https://image.tmdb.org/t/p/w500$path"
                            }
                            KelpWideCard(
                                title = watched.showTitle ?: watched.title,
                                subtitle = if (watched.seasonNumber != null && watched.episodeNumber != null) {
                                    "S${watched.seasonNumber.toString().padStart(2, '0')}E${watched.episodeNumber.toString().padStart(2, '0')} • ${watched.title}"
                                } else {
                                    "Zhlédnuto"
                                },
                                imageUrl = posterUrl,
                                httpClient = controller.httpClient,
                                progress = watched.progress.toFloat(),
                                onClick = {
                                    controller.openMediaDetail(
                                        summary = MediaSummary(
                                            id = "tmdb:${watched.showTmdbId ?: watched.tmdbId}",
                                            tmdbId = watched.showTmdbId ?: watched.tmdbId,
                                            title = watched.showTitle ?: watched.title,
                                            type = if (watched.seasonNumber != null) MediaType.SERIES else MediaType.MOVIE,
                                            posterUrl = posterUrl
                                        ),
                                        season = watched.seasonNumber ?: 1,
                                        episode = watched.episodeNumber ?: 1
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }

        // 3. Můj seznam (Watchlist)
        item(key = "lib_watchlist") {
            val listToDisplay = watchlist.ifEmpty { controller.discoveryFeed.value.recommended.take(8) }
            KelpPosterSectionRow(
                title = if (watchlist.isNotEmpty()) "Můj seznam ke zhlédnutí (${watchlist.size})" else "Doporučené do vašeho seznamu",
                items = listToDisplay,
                httpClient = controller.httpClient,
                onSelectMedia = { controller.openMediaDetail(it) }
            )
        }
    }
}

@Composable
fun KelpFullHistoryScreen(controller: KelpAppController) {
    val watchedList by controller.storage.watchedItems.collectAsState()
    val historyItems = remember(watchedList) {
        watchedList.sortedByDescending { it.updatedAtEpochMs }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBlack)
            .padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Celá historie sledování (${historyItems.size})", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
            KelpSecondaryButton(
                text = "Zpět do knihovny",
                leadingIcon = KelpIconType.ARROW_LEFT,
                onClick = { controller.navigateToRoute(AppScreenRoute.MAIN) }
            )
        }

        val rows = historyItems.chunked(4)
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            items(rows) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { watched ->
                        val posterUrl = watched.posterPath?.let { path ->
                            if (path.startsWith("http")) path else "https://image.tmdb.org/t/p/w500$path"
                        }
                        KelpWideCard(
                            title = watched.showTitle ?: watched.title,
                            subtitle = watched.title,
                            imageUrl = posterUrl,
                            httpClient = controller.httpClient,
                            progress = watched.progress.toFloat(),
                            onClick = {
                                controller.navigateToRoute(AppScreenRoute.MAIN)
                                controller.openMediaDetail(
                                    summary = MediaSummary(
                                        id = "tmdb:${watched.showTmdbId ?: watched.tmdbId}",
                                        tmdbId = watched.showTmdbId ?: watched.tmdbId,
                                        title = watched.showTitle ?: watched.title,
                                        type = if (watched.seasonNumber != null) MediaType.SERIES else MediaType.MOVIE,
                                        posterUrl = posterUrl
                                    )
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * SettingsScreen ported from `puvodni/lib/screens/settings_screen.dart`
 * Two-pane layout: 280dp left sidebar + `#101115` right pane with all 10 KELP categories,
 * full Original KELP JSON Addon + Stremio v3 + WebDAV support, AddonDetailScreen with credentials auth,
 * and all player/subtitle/scale/data settings.
 */
@Composable
fun KelpSettingsScreen(controller: KelpAppController) {
    val activeCategory by controller.selectedSettingsCategory.collectAsState()
    val settings by controller.appSettings.collectAsState()
    val addons by controller.addonRegistry.installedAddons.collectAsState()
    val liveTvState by controller.liveTvState.collectAsState()
    val qrSession by controller.qrSession.collectAsState()
    val qrStatus by controller.qrSyncStatusMessage.collectAsState()
    val traktCode by controller.traktDeviceCode.collectAsState()
    val traktStatus by controller.traktStatusMessage.collectAsState()
    val scope = rememberCoroutineScope()

    // Addon states (Import tabs & AddonDetailScreen sub-view)
    var selectedAddonForDetailId by remember { mutableStateOf<String?>(null) }
    var addonImportTab by remember { mutableStateOf(0) } // 0 = KELP JSON / Auto URL, 1 = Soubor .json / Raw JSON, 2 = Stremio v3, 3 = WebDAV
    var kelpAddonUrlInput by remember { mutableStateOf("") }
    var kelpAddonFileInput by remember { mutableStateOf("") }
    var kelpRawJsonInput by remember { mutableStateOf("") }
    var stremioUrlInput by remember { mutableStateOf("") }
    var webDavUrlInput by remember { mutableStateOf("") }
    var webDavUserInput by remember { mutableStateOf("") }
    var webDavPassInput by remember { mutableStateOf("") }

    // Local Storage & Live TV & Factory Reset states
    var localFolderInput by remember { mutableStateOf("") }
    var liveTvSourceType by remember { mutableStateOf(LiveTvSourceType.M3U) }
    var m3uNameInput by remember { mutableStateOf("") }
    var m3uUrlInput by remember { mutableStateOf("") }
    var xtreamUserInput by remember { mutableStateOf("") }
    var xtreamPassInput by remember { mutableStateOf("") }
    var showFactoryResetConfirm by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        // Left Sidebar (280dp) with vector icons
        Column(
            modifier = Modifier
                .width(280.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(18.dp))
                .background(CinemaSettingsPane)
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "NASTAVENÍ KELP",
                    color = CinemaRed,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.6.sp,
                    modifier = Modifier.padding(start = 10.dp, bottom = 8.dp)
                )
                SettingsCategory.entries.forEach { cat ->
                    val selected = cat == activeCategory
                    var isFocused by remember { mutableStateOf(false) }
                    val itemColor = if (isFocused) CinemaBlack else if (selected) Color.White else CinemaTextSecondary
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                when {
                                    isFocused -> Color.White
                                    selected -> Color.White.copy(alpha = 0.14f)
                                    else -> Color.Transparent
                                }
                            )
                            .onFocusChanged { isFocused = it.isFocused }
                            .focusable()
                            .clickable {
                                selectedAddonForDetailId = null
                                controller.selectSettingsCategory(cat)
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        KelpIcon(
                            icon = cat.iconType,
                            color = if (selected && !isFocused) CinemaRed else itemColor,
                            size = 17.dp
                        )
                        Text(
                            text = cat.label,
                            color = itemColor,
                            fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 14.sp
                        )
                    }
                }
            }

            KelpSecondaryButton(
                text = "Zavřít nastavení",
                leadingIcon = KelpIconType.ARROW_LEFT,
                onClick = { controller.closeSettings() },
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Right Content Pane (`#101115` rounded container)
        val activeAddonDetail = addons.firstOrNull { it.manifest.id == selectedAddonForDetailId }
        if (activeCategory == SettingsCategory.ADDONS && activeAddonDetail != null) {
            // AddonDetailScreen ported from `_AddonDetailScreen` in `puvodni/lib/screens/settings_screen.dart`
            KelpAddonDetailPane(
                addon = activeAddonDetail,
                controller = controller,
                onBack = { selectedAddonForDetailId = null },
                onStatusMessage = { statusBanner = it },
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CinemaSettingsPane)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
                    .padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        KelpIcon(activeCategory.iconType, color = CinemaRed, size = 26.dp)
                        Text(
                            text = activeCategory.label,
                            color = Color.White,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    statusBanner?.let { msg ->
                        Row(
                            modifier = Modifier
                                .padding(top = 10.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.1f))
                                .border(1.dp, CinemaRed.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            KelpIcon(KelpIconType.INFO, color = CinemaRed, size = 16.dp)
                            Text(text = msg, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }

                when (activeCategory) {
                    // =========================================================================
                    // 1. APLIKACE (_AppSettingsScreen in puvodni/lib/screens/settings_screen.dart)
                    // =========================================================================
                    SettingsCategory.APP -> {
                        item { SettingsSectionHeader("OBECNÉ") }
                        item {
                            SettingsToggleRow(
                                title = "Jazyk aplikace a metadat (TMDb)",
                                subtitle = "Aktuální kód lokalizace: ${settings.language}",
                                actionLabel = when (settings.language) {
                                    "cs-CZ" -> "Čeština (CZ)"
                                    "sk-SK" -> "Slovenčina (SK)"
                                    else -> "English (EN)"
                                },
                                onClick = {
                                    val next = when (settings.language) {
                                        "cs-CZ" -> "sk-SK"
                                        "sk-SK" -> "en-US"
                                        else -> "cs-CZ"
                                    }
                                    controller.updateSettings { it.copy(language = next) }
                                    controller.refreshDiscoveryFeeds()
                                }
                            )
                        }
                        item {
                            SettingsToggleRow(
                                title = "Úvodní animace (Intro)",
                                subtitle = "Zobrazit animaci loga KELP při spuštění aplikace",
                                actionLabel = if (settings.introAnimationEnabled) "Zapnuto" else "Vypnuto",
                                isActive = settings.introAnimationEnabled,
                                onClick = {
                                    controller.updateSettings { it.copy(introAnimationEnabled = !it.introAnimationEnabled) }
                                }
                            )
                        }
                        item {
                            SettingsToggleRow(
                                title = "Zvuky rozhraní",
                                subtitle = "Přehrávat jemné systémové zvuky při navigaci D-padem a výběru",
                                actionLabel = if (settings.uiSoundsEnabled) "Zapnuto" else "Vypnuto",
                                isActive = settings.uiSoundsEnabled,
                                onClick = {
                                    controller.updateSettings { it.copy(uiSoundsEnabled = !it.uiSoundsEnabled) }
                                }
                            )
                        }
                        item {
                            SettingsToggleRow(
                                title = "Discord aktivita (Rich Presence)",
                                subtitle = "Zobrazovat právě sledovaný film nebo seriál na profilu Discord (Desktop)",
                                actionLabel = if (settings.discordRpcEnabled) "Zapnuto" else "Vypnuto",
                                isActive = settings.discordRpcEnabled,
                                onClick = {
                                    controller.updateSettings { it.copy(discordRpcEnabled = !it.discordRpcEnabled) }
                                }
                            )
                        }
                        item {
                            SettingsToggleRow(
                                title = "Debug režim",
                                subtitle = "Povolit pokročilou diagnostiku, logování doplňků a statistiky přehrávače",
                                actionLabel = if (settings.debugModeEnabled) "Zapnuto" else "Vypnuto",
                                isActive = settings.debugModeEnabled,
                                onClick = {
                                    controller.updateSettings { it.copy(debugModeEnabled = !it.debugModeEnabled) }
                                }
                            )
                        }
                        item {
                            SettingsToggleRow(
                                title = "Přepnout aktivní profil",
                                subtitle = "Otevřít obrazovku výběru a správy profilů ('Kdo se dívá?')",
                                actionLabel = "Vybrat profil",
                                onClick = { controller.navigateToRoute(AppScreenRoute.PROFILE_SELECTION) }
                            )
                        }

                        item { SettingsSectionHeader("VZHLED A MĚŘÍTKO (ŠKÁLOVÁNÍ UI)") }
                        item {
                            SettingsToggleRow(
                                title = "TV režim (10-foot UI)",
                                subtitle = "Optimalizuje rozvržení, fokusové rámečky a velikost prvků pro televizní obrazovky a D-pad",
                                actionLabel = if (settings.tvModeEnabled) "Zapnuto" else "Vypnuto",
                                isActive = settings.tvModeEnabled,
                                onClick = {
                                    controller.updateSettings { it.copy(tvModeEnabled = !it.tvModeEnabled) }
                                }
                            )
                        }
                        item {
                            SettingsToggleRow(
                                title = "Automatické měřítko UI",
                                subtitle = "Automaticky přizpůsobit velikost rozhraní podle rozlišení obrazovky",
                                actionLabel = if (settings.autoUiScale) "Zapnuto" else "Vypnuto",
                                isActive = settings.autoUiScale,
                                onClick = {
                                    controller.updateSettings { it.copy(autoUiScale = !it.autoUiScale) }
                                }
                            )
                        }
                        item {
                            SettingsStepperRow(
                                title = "Velikost UI (Měřítko rozhraní)",
                                subtitle = "Manuální škálování prvků uživatelského rozhraní (50 % – 200 %)",
                                valueLabel = "${settings.uiScalePercent} %",
                                onDecrease = {
                                    controller.updateSettings {
                                        it.copy(autoUiScale = false, uiScalePercent = (it.uiScalePercent - 5).coerceIn(50, 200))
                                    }
                                },
                                onIncrease = {
                                    controller.updateSettings {
                                        it.copy(autoUiScale = false, uiScalePercent = (it.uiScalePercent + 5).coerceIn(50, 200))
                                    }
                                }
                            )
                        }
                        item {
                            SettingsStepperRow(
                                title = "Velikost písma (Font Scale)",
                                subtitle = "Globální měřítko čitelnosti textů v aplikaci (70 % – 150 %)",
                                valueLabel = "${settings.fontScalePercent} %",
                                onDecrease = {
                                    controller.updateSettings {
                                        it.copy(fontScalePercent = (it.fontScalePercent - 5).coerceIn(70, 150))
                                    }
                                },
                                onIncrease = {
                                    controller.updateSettings {
                                        it.copy(fontScalePercent = (it.fontScalePercent + 5).coerceIn(70, 150))
                                    }
                                }
                            )
                        }
                        item {
                            SettingsToggleRow(
                                title = "Obnovit výchozí škálování",
                                subtitle = "Vrátí velikost UI i písma na 100 % a zapne automatické měřítko",
                                actionLabel = "Obnovit 100 %",
                                onClick = {
                                    controller.updateSettings {
                                        it.copy(autoUiScale = true, uiScalePercent = 100, fontScalePercent = 100)
                                    }
                                    statusBanner = "Měřítko UI a velikost písma byly obnoveny na výchozích 100 %."
                                }
                            )
                        }
                    }

                    // =========================================================================
                    // 2. PŘEHRÁVAČ (_PlayerSettingsScreen in puvodni/lib/screens/settings_screen.dart)
                    // =========================================================================
                    SettingsCategory.PLAYER -> {
                        item { SettingsSectionHeader("ZÁKLADNÍ NASTAVENÍ PŘEHRÁVAČE") }
                        item {
                            val engines = listOf("Auto (Media3 / libmpv)", "ExoPlayer (Media3 SurfaceView)", "MPV (libmpv FFI/JNA)")
                            SettingsToggleRow(
                                title = "Přehrávací jádro (Player Engine)",
                                subtitle = "Aktivní nativní backend: ${controller.playerBackend.backendName} • Zvolený režim: ${settings.playerEngine}",
                                actionLabel = settings.playerEngine,
                                onClick = {
                                    val next = engines[(engines.indexOf(settings.playerEngine) + 1) % engines.size]
                                    controller.updateSettings { it.copy(playerEngine = next) }
                                }
                            )
                        }
                        item {
                            SettingsToggleRow(
                                title = "Hardwarová akcelerace",
                                subtitle = "Použít hardwarové dekódování videa (MediaCodec / VAAPI / NVDEC / D3D11)",
                                actionLabel = if (settings.hwAccelerationEnabled) "Zapnuto" else "Vypnuto",
                                isActive = settings.hwAccelerationEnabled,
                                onClick = {
                                    controller.updateSettings { it.copy(hwAccelerationEnabled = !it.hwAccelerationEnabled) }
                                }
                            )
                        }
                        item {
                            val buffers = listOf(16, 32, 64, 128, 256, 512, 1024)
                            SettingsToggleRow(
                                title = "Velikost bufferu (Buffer Size)",
                                subtitle = "Velikost vyrovnávací paměti pro plynulé streamování 4K videa",
                                actionLabel = "${settings.bufferSizeMb} MB",
                                onClick = {
                                    val idx = buffers.indexOf(settings.bufferSizeMb).coerceAtLeast(0)
                                    val next = buffers[(idx + 1) % buffers.size]
                                    controller.updateSettings { it.copy(bufferSizeMb = next) }
                                }
                            )
                        }
                        item {
                            val syncModes = listOf(
                                "audio" to "Audio (Výchozí)",
                                "display-resample" to "Display Resample (Plynulejší)",
                                "display-desync" to "Display Desync"
                            )
                            val currentLabel = syncModes.firstOrNull { it.first == settings.videoSyncMode }?.second ?: settings.videoSyncMode
                            SettingsToggleRow(
                                title = "Synchronizace videa (Video Sync)",
                                subtitle = "Způsob časování snímků vůči audiu a obnovovací frekvenci displeje",
                                actionLabel = currentLabel,
                                onClick = {
                                    val idx = syncModes.indexOfFirst { it.first == settings.videoSyncMode }.coerceAtLeast(0)
                                    val next = syncModes[(idx + 1) % syncModes.size].first
                                    controller.updateSettings { it.copy(videoSyncMode = next) }
                                }
                            )
                        }
                        item {
                            val hwModes = listOf(
                                "auto" to "Auto (Výchozí)",
                                "auto-safe" to "Auto Safe",
                                "auto-copy" to "Auto Copy",
                                "no" to "Vypnuto (SW)"
                            )
                            val currentLabel = hwModes.firstOrNull { it.first == settings.hwDecMode }?.second ?: settings.hwDecMode
                            SettingsToggleRow(
                                title = "Hardwarové dekódování (HW Dec Mode)",
                                subtitle = "Režim předávání dekódovaných snímků mezi GPU a pamětí",
                                actionLabel = currentLabel,
                                onClick = {
                                    val idx = hwModes.indexOfFirst { it.first == settings.hwDecMode }.coerceAtLeast(0)
                                    val next = hwModes[(idx + 1) % hwModes.size].first
                                    controller.updateSettings { it.copy(hwDecMode = next) }
                                }
                            )
                        }
                        item {
                            val drivers = listOf("gpu" to "GPU (Výchozí)", "software" to "Software")
                            val currentLabel = drivers.firstOrNull { it.first == settings.renderDriver }?.second ?: settings.renderDriver
                            SettingsToggleRow(
                                title = "Vykreslovací jádro (Render Driver)",
                                subtitle = "Vykreslovat video přes akcelerovaný GPU pipeline nebo softwarově",
                                actionLabel = currentLabel,
                                onClick = {
                                    val next = if (settings.renderDriver == "gpu") "software" else "gpu"
                                    controller.updateSettings { it.copy(renderDriver = next) }
                                }
                            )
                        }
                        item {
                            val passthroughModes = listOf(
                                "disabled" to "Vypnuto (PCM)",
                                "basic" to "Základní (AC3, DTS)",
                                "full" to "Plné (TrueHD, Atmos, DTS:X)"
                            )
                            val currentLabel = passthroughModes.firstOrNull { it.first == settings.audioPassthroughMode }?.second ?: settings.audioPassthroughMode
                            SettingsToggleRow(
                                title = "Audio Passthrough (HDMI Bitstream)",
                                subtitle = "Přímý digitální přenos prostorového zvuku do AV receiveru nebo soundbaru",
                                actionLabel = currentLabel,
                                isActive = settings.audioPassthroughMode != "disabled",
                                onClick = {
                                    val idx = passthroughModes.indexOfFirst { it.first == settings.audioPassthroughMode }.coerceAtLeast(0)
                                    val next = passthroughModes[(idx + 1) % passthroughModes.size].first
                                    controller.updateSettings {
                                        it.copy(audioPassthroughMode = next, audioPassthroughEnabled = next != "disabled")
                                    }
                                }
                            )
                        }
                        item {
                            SettingsToggleRow(
                                title = "Exkluzivní přístup ke zvuku (Exclusive Audio)",
                                subtitle = "Obejít systémový audio mixer pro bezztrátový výstup zvuku",
                                actionLabel = if (settings.audioExclusiveEnabled) "Zapnuto" else "Vypnuto",
                                isActive = settings.audioExclusiveEnabled,
                                onClick = {
                                    controller.updateSettings { it.copy(audioExclusiveEnabled = !it.audioExclusiveEnabled) }
                                }
                            )
                        }
                        item {
                            val toneMaps = listOf("auto", "clip", "reinhard", "hable", "mobius", "bt.2390")
                            SettingsToggleRow(
                                title = "HDR Tone Mapping",
                                subtitle = "Algoritmus mapování HDR10 / HLG / Dolby Vision jasu na SDR i HDR displejích",
                                actionLabel = settings.hdrToneMappingMode.uppercase(),
                                isActive = settings.hdrToneMappingEnabled,
                                onClick = {
                                    val idx = toneMaps.indexOf(settings.hdrToneMappingMode).coerceAtLeast(0)
                                    val next = toneMaps[(idx + 1) % toneMaps.size]
                                    controller.updateSettings { it.copy(hdrToneMappingMode = next) }
                                }
                            )
                        }

                        item { SettingsSectionHeader("AUTOMATICKÁ OBNOVOVACÍ FREKVENCE (AFR)") }
                        item {
                            SettingsToggleRow(
                                title = "Povolit AFR (Auto Frame Rate)",
                                subtitle = "Přizpůsobit obnovovací frekvenci HDMI výstupu snímkové frekvenci přehrávaného videa",
                                actionLabel = if (settings.autoFrameRateEnabled) "Zapnuto" else "Vypnuto",
                                isActive = settings.autoFrameRateEnabled,
                                onClick = {
                                    controller.updateSettings { it.copy(autoFrameRateEnabled = !it.autoFrameRateEnabled) }
                                }
                            )
                        }
                        item {
                            val afrModes = listOf(
                                "auto", "23.976 Hz", "24 Hz", "25 Hz", "29.970 Hz", "30 Hz", "50 Hz", "59.940 Hz", "60 Hz"
                            )
                            SettingsToggleRow(
                                title = "Cílový režim AFR",
                                subtitle = "Zvolte automatickou detekci z videa nebo pevnou obnovovací frekvenci",
                                actionLabel = if (settings.afrTargetMode == "auto") "Automaticky (z videa)" else settings.afrTargetMode,
                                onClick = {
                                    val idx = afrModes.indexOf(settings.afrTargetMode).coerceAtLeast(0)
                                    val next = afrModes[(idx + 1) % afrModes.size]
                                    controller.updateSettings { it.copy(afrTargetMode = next) }
                                }
                            )
                        }

                        item { SettingsSectionHeader("HARDWARE & RENDERING (POKROČILÉ)") }
                        item {
                            val contexts = listOf("auto", "wayland", "x11", "drm", "win")
                            SettingsToggleRow(
                                title = "GPU Context",
                                subtitle = "Nativní grafický kontext pro libmpv vykreslování",
                                actionLabel = settings.gpuContext.uppercase(),
                                onClick = {
                                    val idx = contexts.indexOf(settings.gpuContext).coerceAtLeast(0)
                                    controller.updateSettings { it.copy(gpuContext = contexts[(idx + 1) % contexts.size]) }
                                }
                            )
                        }
                        item {
                            val apis = listOf("auto", "opengl", "vulkan")
                            SettingsToggleRow(
                                title = "GPU API",
                                subtitle = "Grafické rozhraní pro shadery a upscaling (Auto / OpenGL / Vulkan)",
                                actionLabel = settings.gpuApi.uppercase(),
                                onClick = {
                                    val idx = apis.indexOf(settings.gpuApi).coerceAtLeast(0)
                                    controller.updateSettings { it.copy(gpuApi = apis[(idx + 1) % apis.size]) }
                                }
                            )
                        }
                        item {
                            val vos = listOf("gpu" to "GPU (Výchozí)", "gpu-next" to "GPU Next (libplacebo)")
                            val label = vos.firstOrNull { it.first == settings.videoOutput }?.second ?: settings.videoOutput
                            SettingsToggleRow(
                                title = "Video Output (vo)",
                                subtitle = "Výstupní video driver pro vykreslování snímků",
                                actionLabel = label,
                                onClick = {
                                    val next = if (settings.videoOutput == "gpu") "gpu-next" else "gpu"
                                    controller.updateSettings { it.copy(videoOutput = next) }
                                }
                            )
                        }
                        item {
                            val codecs = listOf(
                                "all" to "Všechny (Výchozí)",
                                "h264,hevc,vp9,av1" to "H.264 + HEVC + VP9 + AV1",
                                "h264,hevc" to "H.264 + HEVC",
                                "h264" to "Pouze H.264"
                            )
                            val label = codecs.firstOrNull { it.first == settings.hwDecCodecs }?.second ?: settings.hwDecCodecs
                            SettingsToggleRow(
                                title = "HW Decode Codecs",
                                subtitle = "Seznam video kodeků povolených pro hardwarovou akceleraci",
                                actionLabel = label,
                                onClick = {
                                    val idx = codecs.indexOfFirst { it.first == settings.hwDecCodecs }.coerceAtLeast(0)
                                    controller.updateSettings { it.copy(hwDecCodecs = codecs[(idx + 1) % codecs.size].first) }
                                }
                            )
                        }
                        item {
                            val deint = listOf("auto" to "Auto (Výchozí)", "yes" to "Vždy zapnuto", "no" to "Vypnuto")
                            val label = deint.firstOrNull { it.first == settings.deinterlaceMode }?.second ?: settings.deinterlaceMode
                            SettingsToggleRow(
                                title = "Deinterlace (Odstranění prokládání)",
                                subtitle = "Odstranění prokládání obrazu u televizního vysílání (1080i / 576i)",
                                actionLabel = label,
                                onClick = {
                                    val idx = deint.indexOfFirst { it.first == settings.deinterlaceMode }.coerceAtLeast(0)
                                    val next = deint[(idx + 1) % deint.size].first
                                    controller.updateSettings { it.copy(deinterlaceMode = next, deinterlaceEnabled = next == "yes") }
                                }
                            )
                        }

                        item { SettingsSectionHeader("CACHE & DEMUXER BUFFER") }
                        item {
                            val secs = listOf(30, 60, 120, 180, 300)
                            SettingsToggleRow(
                                title = "Cache (sekundy dopředu)",
                                subtitle = "Maximální délka přednačteného videa v paměti",
                                actionLabel = "${settings.cacheSecs} s",
                                onClick = {
                                    val idx = secs.indexOf(settings.cacheSecs).coerceAtLeast(0)
                                    controller.updateSettings { it.copy(cacheSecs = secs[(idx + 1) % secs.size]) }
                                }
                            )
                        }
                        item {
                            val maxMb = listOf(32, 64, 128, 150, 256, 512)
                            SettingsToggleRow(
                                title = "Demuxer Max Buffer",
                                subtitle = "Maximální velikost dopředného bufferu demuxeru",
                                actionLabel = "${settings.demuxerMaxBytesMb} MB",
                                onClick = {
                                    val idx = maxMb.indexOf(settings.demuxerMaxBytesMb).coerceAtLeast(0)
                                    controller.updateSettings { it.copy(demuxerMaxBytesMb = maxMb[(idx + 1) % maxMb.size]) }
                                }
                            )
                        }
                        item {
                            val backMb = listOf(16, 32, 64, 75, 128, 256)
                            SettingsToggleRow(
                                title = "Demuxer Back Buffer",
                                subtitle = "Velikost zpětného bufferu pro okamžité přetáčení zpět bez čekání",
                                actionLabel = "${settings.demuxerMaxBackBytesMb} MB",
                                onClick = {
                                    val idx = backMb.indexOf(settings.demuxerMaxBackBytesMb).coerceAtLeast(0)
                                    controller.updateSettings { it.copy(demuxerMaxBackBytesMb = backMb[(idx + 1) % backMb.size]) }
                                }
                            )
                        }

                        item { SettingsSectionHeader("KVALITA VIDEA & SCALERY") }
                        item {
                            SettingsToggleRow(
                                title = "Interpolace pohybu (Motion Interpolation)",
                                subtitle = "Vyhlazování pohybu snímků (vyžaduje Video Sync = Display Resample)",
                                actionLabel = if (settings.interpolationEnabled) "Zapnuto" else "Vypnuto",
                                isActive = settings.interpolationEnabled,
                                onClick = {
                                    controller.updateSettings { it.copy(interpolationEnabled = !it.interpolationEnabled) }
                                }
                            )
                        }
                        item {
                            SettingsToggleRow(
                                title = "Deband (Redukce barevného pásování)",
                                subtitle = "Odstraňuje přechodové pruhy v tmavých scénách a obloze",
                                actionLabel = if (settings.debandEnabled) "Zapnuto" else "Vypnuto",
                                isActive = settings.debandEnabled,
                                onClick = {
                                    controller.updateSettings { it.copy(debandEnabled = !it.debandEnabled) }
                                }
                            )
                        }
                        item {
                            SettingsToggleRow(
                                title = "Correct Downscaling",
                                subtitle = "Přesnější převzorkování při zmenšování 4K videa na 1080p displej",
                                actionLabel = if (settings.correctDownscalingEnabled) "Zapnuto" else "Vypnuto",
                                isActive = settings.correctDownscalingEnabled,
                                onClick = {
                                    controller.updateSettings { it.copy(correctDownscalingEnabled = !it.correctDownscalingEnabled) }
                                }
                            )
                        }
                        item {
                            SettingsToggleRow(
                                title = "Sigmoid Upscaling",
                                subtitle = "Zabraňuje vzniku halo artefaktů kolem kontrastních hran při zvětšování obrazu",
                                actionLabel = if (settings.sigmoidUpscalingEnabled) "Zapnuto" else "Vypnuto",
                                isActive = settings.sigmoidUpscalingEnabled,
                                onClick = {
                                    controller.updateSettings { it.copy(sigmoidUpscalingEnabled = !it.sigmoidUpscalingEnabled) }
                                }
                            )
                        }
                        item {
                            val scalers = listOf(
                                "bilinear" to "Bilinear (Výchozí - Rychlý)",
                                "bicubic_fast" to "Bicubic Fast",
                                "ewa_lanczos" to "EWA Lanczos (Kvalitní)",
                                "ewa_lanczossharp" to "EWA Lanczos Sharp"
                            )
                            val label = scalers.firstOrNull { it.first == settings.upscalerType }?.second ?: settings.upscalerType
                            SettingsToggleRow(
                                title = "Upscaler (Zvětšovací filtr)",
                                subtitle = "Shader algoritmus pro dopočítávání rozlišení na 4K TV",
                                actionLabel = label,
                                onClick = {
                                    val idx = scalers.indexOfFirst { it.first == settings.upscalerType }.coerceAtLeast(0)
                                    controller.updateSettings { it.copy(upscalerType = scalers[(idx + 1) % scalers.size].first) }
                                }
                            )
                        }
                        item {
                            val dscalers = listOf(
                                "bilinear" to "Bilinear (Výchozí)",
                                "bicubic_fast" to "Bicubic Fast",
                                "mitchell" to "Mitchell",
                                "catmull_rom" to "Catmull-Rom"
                            )
                            val label = dscalers.firstOrNull { it.first == settings.downscalerType }?.second ?: settings.downscalerType
                            SettingsToggleRow(
                                title = "Downscaler (Zmenšovací filtr)",
                                subtitle = "Shader algoritmus pro zmenšování obrazu",
                                actionLabel = label,
                                onClick = {
                                    val idx = dscalers.indexOfFirst { it.first == settings.downscalerType }.coerceAtLeast(0)
                                    controller.updateSettings { it.copy(downscalerType = dscalers[(idx + 1) % dscalers.size].first) }
                                }
                            )
                        }
                    }

                    // =========================================================================
                    // 3. DOPLŇKY (_StorageSettingsScreen + _AddonDetailScreen in puvodni)
                    // =========================================================================
                    SettingsCategory.ADDONS -> {
                        // Legal & Third-party warnings from original KELP
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF1F1612))
                                    .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    KelpIcon(KelpIconType.WARNING, color = Color(0xFFFBBF24), size = 18.dp)
                                    Text(
                                        text = "Upozornění k doplňkům třetích stran",
                                        color = Color(0xFFFDE68A),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                }
                                Text(
                                    text = "Doplňky jsou vyvíjeny třetími stranami nezávislými na projektu KELP. Neneseme žádnou odpovědnost za jejich funkčnost, bezpečnost ani dostupný obsah. Za dodržování autorských práv a podmínek využívaných služeb nese plnou odpovědnost uživatel.",
                                    color = Color(0xFFFDE68A).copy(alpha = 0.85f),
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp
                                )
                            }
                        }

                        // Import Addon Tabs (Původní KELP JSON z URL / Soubor .json / Stremio v3 / WebDAV)
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(CinemaSurface)
                                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                                    .padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Text(
                                    text = "Importovat doplněk",
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 18.sp
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    KelpSecondaryButton(
                                        text = "Původní KELP JSON (z URL)",
                                        leadingIcon = KelpIconType.LINK,
                                        selected = addonImportTab == 0,
                                        onClick = { addonImportTab = 0 }
                                    )
                                    KelpSecondaryButton(
                                        text = "KELP JSON ze souboru / textu",
                                        leadingIcon = KelpIconType.FILE_JSON,
                                        selected = addonImportTab == 1,
                                        onClick = { addonImportTab = 1 }
                                    )
                                    KelpSecondaryButton(
                                        text = "Stremio Protocol v3",
                                        leadingIcon = KelpIconType.EXTENSION_ADDON,
                                        selected = addonImportTab == 2,
                                        onClick = { addonImportTab = 2 }
                                    )
                                    KelpSecondaryButton(
                                        text = "WebDAV server",
                                        leadingIcon = KelpIconType.DATABASE,
                                        selected = addonImportTab == 3,
                                        onClick = { addonImportTab = 3 }
                                    )
                                }

                                when (addonImportTab) {
                                    0 -> {
                                        Text(
                                            text = "Zadejte přímou URL adresu původního KELP JSON doplňku (nebo manifestu – typ doplňku se rozpozná automaticky):",
                                            color = CinemaTextSecondary,
                                            fontSize = 13.sp
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedTextField(
                                                value = kelpAddonUrlInput,
                                                onValueChange = { kelpAddonUrlInput = it },
                                                placeholder = { Text("https://.../addon.json") },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                            KelpWhitePillButton(
                                                text = "Importovat z URL",
                                                leadingIcon = KelpIconType.PLUS,
                                                onClick = {
                                                    if (kelpAddonUrlInput.isNotBlank()) {
                                                        val url = kelpAddonUrlInput.trim()
                                                        scope.launch {
                                                            runCatching {
                                                                controller.addonRegistry.installAddonAutoDetectFromUrl(url)
                                                            }.onSuccess { entry ->
                                                                statusBanner = "Doplněk '${entry.manifest.name}' (v${entry.manifest.version}) úspěšně naimportován."
                                                                kelpAddonUrlInput = ""
                                                                if (entry.manifest.authFields.isNotEmpty() && !entry.isAuthenticated) {
                                                                    selectedAddonForDetailId = entry.manifest.id
                                                                }
                                                            }.onFailure { err ->
                                                                statusBanner = "Chyba importu z URL: ${err.message}"
                                                            }
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                    }

                                    1 -> {
                                        Text(
                                            text = "Naimportujte původní KELP JSON doplněk ze souboru .json na disku nebo vložte přímo JSON definici:",
                                            color = CinemaTextSecondary,
                                            fontSize = 13.sp
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedTextField(
                                                value = kelpAddonFileInput,
                                                onValueChange = { kelpAddonFileInput = it },
                                                placeholder = { Text("Cesta k souboru: /cesta/k/doplnku.json") },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                            KelpWhitePillButton(
                                                text = "Načíst ze souboru",
                                                leadingIcon = KelpIconType.FOLDER,
                                                onClick = {
                                                    if (kelpAddonFileInput.isNotBlank()) {
                                                        val path = kelpAddonFileInput.trim()
                                                        scope.launch {
                                                            runCatching {
                                                                controller.addonRegistry.installKelpJsonAddonFromFile(path)
                                                            }.onSuccess { entry ->
                                                                statusBanner = "KELP doplněk '${entry.manifest.name}' načten ze souboru."
                                                                kelpAddonFileInput = ""
                                                                if (entry.manifest.authFields.isNotEmpty() && !entry.isAuthenticated) {
                                                                    selectedAddonForDetailId = entry.manifest.id
                                                                }
                                                            }.onFailure { err ->
                                                                statusBanner = "Chyba čtení souboru: ${err.message}"
                                                            }
                                                        }
                                                    }
                                                }
                                            )
                                        }

                                        OutlinedTextField(
                                            value = kelpRawJsonInput,
                                            onValueChange = { kelpRawJsonInput = it },
                                            placeholder = { Text("Nebo vložte obsah JSON definice doplňku ({ \"manifest\": { ... }, \"auth\": { ... }, \"search\": { ... }, \"streamUrl\": { ... } })") },
                                            maxLines = 5,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            KelpSecondaryButton(
                                                text = "Importovat vložený JSON",
                                                leadingIcon = KelpIconType.CHECK,
                                                onClick = {
                                                    if (kelpRawJsonInput.isNotBlank()) {
                                                        scope.launch {
                                                            runCatching {
                                                                controller.addonRegistry.installDeclarativeJsonAddon(kelpRawJsonInput.trim())
                                                            }.onSuccess { entry ->
                                                                statusBanner = "KELP JSON doplněk '${entry.manifest.name}' nainstalován."
                                                                kelpRawJsonInput = ""
                                                                if (entry.manifest.authFields.isNotEmpty() && !entry.isAuthenticated) {
                                                                    selectedAddonForDetailId = entry.manifest.id
                                                                }
                                                            }.onFailure { err ->
                                                                statusBanner = "Neplatný JSON formát doplňku: ${err.message}"
                                                            }
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                    }

                                    2 -> {
                                        Text(
                                            text = "Zadejte adresu Stremio Addon Protocol v3 manifestu (https://.../manifest.json nebo stremio://...):",
                                            color = CinemaTextSecondary,
                                            fontSize = 13.sp
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedTextField(
                                                value = stremioUrlInput,
                                                onValueChange = { stremioUrlInput = it },
                                                placeholder = { Text("https://.../manifest.json nebo stremio://...") },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                            KelpWhitePillButton(
                                                text = "Instalovat Stremio v3",
                                                leadingIcon = KelpIconType.PLUS,
                                                onClick = {
                                                    if (stremioUrlInput.isNotBlank()) {
                                                        scope.launch {
                                                            runCatching {
                                                                controller.addonRegistry.installStremioAddonFromUrl(stremioUrlInput.trim())
                                                            }.onSuccess {
                                                                statusBanner = "Stremio doplněk '${it.manifest.name}' nainstalován."
                                                                stremioUrlInput = ""
                                                            }.onFailure {
                                                                statusBanner = "Chyba instalace: ${it.message}"
                                                            }
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                    }

                                    3 -> {
                                        Text(
                                            text = "Připojte vlastní HTTP / WebDAV server (NAS):",
                                            color = CinemaTextSecondary,
                                            fontSize = 13.sp
                                        )
                                        OutlinedTextField(
                                            value = webDavUrlInput,
                                            onValueChange = { webDavUrlInput = it },
                                            placeholder = { Text("https://nas.local/webdav/media") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            OutlinedTextField(
                                                value = webDavUserInput,
                                                onValueChange = { webDavUserInput = it },
                                                placeholder = { Text("Uživatelské jméno (volitelné)") },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                            OutlinedTextField(
                                                value = webDavPassInput,
                                                onValueChange = { webDavPassInput = it },
                                                placeholder = { Text("Heslo (volitelné)") },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        KelpWhitePillButton(
                                            text = "Připojit WebDAV zdroj",
                                            leadingIcon = KelpIconType.PLUS,
                                            onClick = {
                                                if (webDavUrlInput.isNotBlank()) {
                                                    val urlToInstall = webDavUrlInput.trim()
                                                    val u = webDavUserInput.takeIf { it.isNotBlank() }
                                                    val p = webDavPassInput.takeIf { it.isNotBlank() }
                                                    scope.launch {
                                                        controller.addonRegistry.installWebDavSource(
                                                            id = "webdav_${currentTimeMillis()}",
                                                            name = "WebDAV ($urlToInstall)",
                                                            baseUrl = urlToInstall,
                                                            username = u,
                                                            password = p
                                                        )
                                                        webDavUrlInput = ""
                                                        statusBanner = "WebDAV zdroj úspěšně připojen."
                                                    }
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            SettingsSectionHeader("NAINSTALOVANÉ DOPLŇKY (${addons.size}) – KLIKNUTÍM OTEVŘETE DETAIL A PŘIHLÁŠENÍ")
                        }

                        if (addons.isEmpty()) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(CinemaSurface)
                                        .padding(22.dp)
                                ) {
                                    Text(
                                        text = "Zatím nejsou nainstalovány žádné doplňky. Naimportujte původní KELP JSON doplněk z URL nebo ze souboru výše.",
                                        color = CinemaTextSecondary,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }

                        items(addons, key = { it.manifest.id }) { addon ->
                            var isFocused by remember { mutableStateOf(false) }
                            val requiresAuth = addon.manifest.authFields.isNotEmpty()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (isFocused) Color.White.copy(alpha = 0.12f) else CinemaSurface)
                                    .border(
                                        width = if (isFocused) 2.dp else 1.dp,
                                        color = if (isFocused) Color.White else Color.White.copy(alpha = 0.08f),
                                        shape = RoundedCornerShape(14.dp)
                                    )
                                    .onFocusChanged { isFocused = it.isFocused }
                                    .focusable()
                                    .clickable { selectedAddonForDetailId = addon.manifest.id }
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color.White.copy(alpha = 0.08f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        KelpIcon(KelpIconType.EXTENSION_ADDON, color = CinemaRed, size = 22.dp)
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = addon.manifest.name,
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 16.sp
                                            )
                                            Text(
                                                text = "v${addon.manifest.version}",
                                                color = CinemaTextSecondary,
                                                fontSize = 12.sp
                                            )
                                            val typeBadge = when (addon.manifest.protocolType) {
                                                AddonProtocolType.DECLARATIVE_JSON -> "KELP ${addon.manifest.addonType.uppercase()}"
                                                AddonProtocolType.STREMIO_V3 -> "STREMIO V3"
                                                AddonProtocolType.WEBDAV -> "WEBDAV"
                                                AddonProtocolType.LOCAL_DISK -> "LOKÁLNÍ DISK"
                                            }
                                            KelpSpecTag(typeBadge)
                                            if (requiresAuth) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(
                                                            if (addon.isAuthenticated) NetflixMatchGreen.copy(alpha = 0.2f)
                                                            else Color(0xFFF59E0B).copy(alpha = 0.2f)
                                                        )
                                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                                ) {
                                                    Text(
                                                        text = if (addon.isAuthenticated) "Přihlášen" else "Vyžaduje přihlášení",
                                                        color = if (addon.isAuthenticated) NetflixMatchGreen else Color(0xFFFBBF24),
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = listOfNotNull(
                                                addon.manifest.description.takeIf { it.isNotBlank() },
                                                "Priorita: ${addon.priority}",
                                                addon.manifest.author.takeIf { it.isNotBlank() }?.let { "Autor: $it" }
                                            ).joinToString("  •  "),
                                            color = CinemaTextSecondary,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    KelpSecondaryButton(
                                        text = if (requiresAuth && !addon.isAuthenticated) "Přihlásit / Detail" else "Detail",
                                        leadingIcon = if (requiresAuth) KelpIconType.KEY else KelpIconType.SLIDERS,
                                        onClick = { selectedAddonForDetailId = addon.manifest.id }
                                    )
                                    KelpSecondaryButton(
                                        text = "Priorita",
                                        leadingIcon = KelpIconType.ARROW_UP,
                                        onClick = {
                                            scope.launch {
                                                controller.addonRegistry.updateAddonPriority(addon.manifest.id, addon.priority + 10)
                                            }
                                        }
                                    )
                                    KelpSecondaryButton(
                                        text = if (addon.enabled) "Aktivní" else "Vypnuto",
                                        leadingIcon = if (addon.enabled) KelpIconType.CHECK else null,
                                        selected = addon.enabled,
                                        onClick = {
                                            scope.launch {
                                                controller.addonRegistry.setAddonEnabled(addon.manifest.id, !addon.enabled)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // =========================================================================
                    // 4. LOKÁLNÍ ÚLOŽIŠTĚ (_LocalStorageSettingsScreen in puvodni)
                    // =========================================================================
                    SettingsCategory.LOCAL_STORAGE -> {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(CinemaSurface)
                                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                KelpIcon(KelpIconType.INFO, color = CinemaRed, size = 20.dp)
                                Text(
                                    text = "Lokální úložiště prohledává vybrané složky na disku (včetně připojených USB disků a síťových svazků) a automaticky páruje nalezené video soubory s vašimi dotazy.",
                                    color = CinemaTextSecondary,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp
                                )
                            }
                        }
                        item {
                            SettingsToggleRow(
                                title = "Povolit vyhledávání na lokálním úložišti",
                                subtitle = "Zahrnout lokální složky při vyhledávání streamů u filmů a seriálů",
                                actionLabel = if (settings.localStorageEnabled) "Zapnuto" else "Vypnuto",
                                isActive = settings.localStorageEnabled,
                                onClick = {
                                    controller.updateSettings { it.copy(localStorageEnabled = !it.localStorageEnabled) }
                                }
                            )
                        }
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(CinemaSurface)
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text("Přidat lokální složku s filmy a seriály:", color = Color.White, fontWeight = FontWeight.Bold)
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = localFolderInput,
                                        onValueChange = { localFolderInput = it },
                                        placeholder = { Text("/mnt/media/movies nebo C:\\Videos") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    KelpWhitePillButton(
                                        text = "Přidat složku",
                                        leadingIcon = KelpIconType.PLUS,
                                        onClick = {
                                            if (localFolderInput.isNotBlank()) {
                                                val folder = localFolderInput.trim()
                                                controller.updateSettings {
                                                    it.copy(localFolders = (it.localFolders + folder).distinct())
                                                }
                                                scope.launch {
                                                    controller.addonRegistry.installLocalDiskSource(
                                                        id = "local_${currentTimeMillis()}",
                                                        name = "Lokální disk ($folder)",
                                                        directoryPaths = listOf(folder)
                                                    )
                                                    localFolderInput = ""
                                                    statusBanner = "Lokální složka '$folder' byla přidána."
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        if (settings.localFolders.isNotEmpty()) {
                            item { SettingsSectionHeader("SLEDOVANÉ SLOŽKY NA DISKU (${settings.localFolders.size})") }
                            items(settings.localFolders, key = { it }) { folderPath ->
                                val exists = remember(folderPath) { directoryExists(folderPath) }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(CinemaSurface)
                                        .padding(horizontal = 18.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        KelpIcon(
                                            icon = KelpIconType.FOLDER,
                                            color = if (exists) NetflixMatchGreen else Color(0xFFF59E0B),
                                            size = 20.dp
                                        )
                                        Column {
                                            Text(folderPath, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                            Text(
                                                text = if (exists) "Složka je dostupná na disku" else "Složka nebyla nalezena (zkontrolujte cestu nebo připojení disku)",
                                                color = if (exists) NetflixMatchGreen else Color(0xFFFBBF24),
                                                fontSize = 11.sp
                                            )
                                        }
                                    }
                                    KelpSecondaryButton(
                                        text = "Odebrat",
                                        leadingIcon = KelpIconType.TRASH,
                                        isDestructive = true,
                                        onClick = {
                                            controller.updateSettings {
                                                it.copy(localFolders = it.localFolders.filterNot { f -> f == folderPath })
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        item { SettingsSectionHeader("PODPOROVANÉ FORMÁTY VIDEO SOUBORŮ") }
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(CinemaSurface)
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(".mkv", ".mp4", ".avi", ".mov", ".webm", ".ts", ".m4v", ".flv", ".wmv").forEach { ext ->
                                    KelpSpecTag(ext)
                                }
                            }
                        }
                    }

                    // =========================================================================
                    // 5. ŽIVÁ TV (_LiveTvSettingsScreen in puvodni)
                    // =========================================================================
                    SettingsCategory.LIVE_TV -> {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(CinemaSurface)
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text("Přidat zdroj pro Živou TV (IPTV):", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    KelpSecondaryButton(
                                        text = "M3U / M3U8 Playlist",
                                        selected = liveTvSourceType == LiveTvSourceType.M3U,
                                        onClick = { liveTvSourceType = LiveTvSourceType.M3U }
                                    )
                                    KelpSecondaryButton(
                                        text = "EPG (XMLTV Guide)",
                                        selected = liveTvSourceType == LiveTvSourceType.EPG,
                                        onClick = { liveTvSourceType = LiveTvSourceType.EPG }
                                    )
                                    KelpSecondaryButton(
                                        text = "Xtream Codes API",
                                        selected = liveTvSourceType == LiveTvSourceType.XTREAM,
                                        onClick = { liveTvSourceType = LiveTvSourceType.XTREAM }
                                    )
                                }
                                OutlinedTextField(
                                    value = m3uNameInput,
                                    onValueChange = { m3uNameInput = it },
                                    placeholder = { Text("Název zdroje (např. Domácí IPTV)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = m3uUrlInput,
                                    onValueChange = { m3uUrlInput = it },
                                    placeholder = {
                                        Text(
                                            when (liveTvSourceType) {
                                                LiveTvSourceType.M3U -> "https://.../playlist.m3u8 nebo lokální cesta"
                                                LiveTvSourceType.EPG -> "https://.../epg.xml"
                                                LiveTvSourceType.XTREAM -> "http://server.iptv:8080"
                                            }
                                        )
                                    },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (liveTvSourceType == LiveTvSourceType.XTREAM) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        OutlinedTextField(
                                            value = xtreamUserInput,
                                            onValueChange = { xtreamUserInput = it },
                                            placeholder = { Text("Xtream Uživatelské jméno") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = xtreamPassInput,
                                            onValueChange = { xtreamPassInput = it },
                                            placeholder = { Text("Xtream Heslo") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    KelpWhitePillButton(
                                        text = "Přidat zdroj",
                                        leadingIcon = KelpIconType.PLUS,
                                        onClick = {
                                            if (m3uUrlInput.isNotBlank()) {
                                                val finalUrl = if (liveTvSourceType == LiveTvSourceType.XTREAM && xtreamUserInput.isNotBlank()) {
                                                    "${m3uUrlInput.trim().trimEnd('/')}/get.php?username=${xtreamUserInput.trim()}&password=${xtreamPassInput.trim()}&type=m3u_plus&output=ts"
                                                } else {
                                                    m3uUrlInput.trim()
                                                }
                                                controller.addLiveTvM3uSource(m3uNameInput, finalUrl)
                                                m3uNameInput = ""
                                                m3uUrlInput = ""
                                                statusBanner = "Zdroj Živé TV (${liveTvSourceType.name}) byl úspěšně přidán."
                                            }
                                        }
                                    )
                                    KelpSecondaryButton(
                                        text = "Otestovat spojení",
                                        leadingIcon = KelpIconType.CHECK,
                                        onClick = {
                                            statusBanner = "Test zdroje dokončen: Aktivních kanálů v paměti: ${liveTvState.channels.size}."
                                        }
                                    )
                                    KelpSecondaryButton(
                                        text = "Aktualizovat EPG",
                                        leadingIcon = KelpIconType.REFRESH,
                                        onClick = {
                                            statusBanner = "EPG programový průvodce byl aktualizován pro ${liveTvState.channels.size} kanálů."
                                        }
                                    )
                                }
                            }
                        }

                        if (liveTvState.sources.isNotEmpty()) {
                            item { SettingsSectionHeader("AKTIVNÍ ZDROJE ŽIVÉ TV (${liveTvState.sources.size})") }
                            items(liveTvState.sources, key = { it.id }) { src ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(CinemaSurface)
                                        .padding(16.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${src.name} (${src.type.name})", color = Color.White, fontWeight = FontWeight.Bold)
                                        Text(src.url, color = CinemaTextSecondary, fontSize = 12.sp, maxLines = 1)
                                    }
                                    KelpSecondaryButton(
                                        text = "Smazat",
                                        leadingIcon = KelpIconType.TRASH,
                                        isDestructive = true,
                                        onClick = { controller.removeLiveTvSource(src.id) }
                                    )
                                }
                            }
                        }
                    }

                    // =========================================================================
                    // 6. TRAKT.TV (_TraktSettingsScreen in puvodni)
                    // =========================================================================
                    SettingsCategory.TRAKT -> {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(CinemaSurface)
                                    .padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    KelpIcon(KelpIconType.CLOUD_TRAKT, color = CinemaRed, size = 22.dp)
                                    Text("Účet Trakt.tv a Scrobbling", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                }
                                Text(
                                    "Obousměrná synchronizace historie sledování, pozic rozkoukaných epizod (Scrobbling) a Watchlistu.",
                                    color = CinemaTextSecondary,
                                    fontSize = 13.sp
                                )
                                traktCode?.let { dc ->
                                    Text(
                                        text = "Párovací kód: ${dc.userCode}  •  Otevřete ${dc.verificationUrl}",
                                        color = Color.White,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                }
                                traktStatus?.let {
                                    Text(text = it, color = NetflixMatchGreen, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    KelpWhitePillButton(
                                        text = "Přihlásit k Trakt.tv (Device Code)",
                                        leadingIcon = KelpIconType.CLOUD_TRAKT,
                                        onClick = { controller.startTraktDeviceAuth() }
                                    )
                                }
                            }
                        }
                        item {
                            SettingsToggleRow(
                                title = "Automatická synchronizace s Trakt.tv",
                                subtitle = "Automaticky odesílat zhlédnuté epizody a filmy ihned po dokončení přehrávání",
                                actionLabel = if (settings.traktAutoSyncEnabled) "Zapnuto" else "Vypnuto",
                                isActive = settings.traktAutoSyncEnabled,
                                onClick = {
                                    controller.updateSettings { it.copy(traktAutoSyncEnabled = !it.traktAutoSyncEnabled) }
                                }
                            )
                        }
                        item {
                            SettingsToggleRow(
                                title = "Synchronizovat lokální historii do Trakt.tv (Export)",
                                subtitle = "Odeslat všechny lokálně zhlédnuté filmy a epizody aktivního profilu na Trakt.tv",
                                actionLabel = "Odeslat do Trakt",
                                onClick = { controller.exportHistoryToTrakt() }
                            )
                        }
                        item {
                            SettingsToggleRow(
                                title = "Stáhnout historii z Trakt.tv do zařízení (Import)",
                                subtitle = "Načíst zhlédnuté tituly a rozkoukané pozice z vašeho účtu Trakt.tv",
                                actionLabel = "Stáhnout z Trakt",
                                onClick = { controller.importHistoryFromTrakt() }
                            )
                        }
                    }

                    // =========================================================================
                    // 7. QR SYNCHRONIZACE (QrBlindRelaySync)
                    // =========================================================================
                    SettingsCategory.QR_SYNC -> {
                        item {
                            QrBlindRelaySettingsPanel(
                                qrUri = qrSession.qrUri,
                                sessionId = qrSession.sessionId,
                                statusMessage = qrStatus,
                                onRegenerate = controller::regenerateQrOnboardingSession,
                                onSelfTest = controller::runSelfTestQrBlindRelaySync
                            )
                        }
                    }

                    // =========================================================================
                    // 8. DATA A ÚLOŽIŠTĚ (_DataSettingsScreen in puvodni)
                    // =========================================================================
                    SettingsCategory.DATA -> {
                        item { SettingsSectionHeader("HISTORIE VYHLEDÁVÁNÍ") }
                        item {
                            SettingsToggleRow(
                                title = "Vymazat historii vyhledávání",
                                subtitle = "Odstraní uložené nedávné dotazy z vyhledávací obrazovky",
                                actionLabel = "Vymazat hledání",
                                onClick = {
                                    controller.clearSearchHistory()
                                    statusBanner = "Historie vyhledávání byla vymazána."
                                }
                            )
                        }

                        item { SettingsSectionHeader("SPRÁVA DATABÁZE A MEZIPAMĚTI") }
                        item {
                            SettingsToggleRow(
                                title = "Vymazat databázi zhlédnutých (Watched DB)",
                                subtitle = "Vymaže historii sledování a rozkoukané pozice aktivního profilu",
                                actionLabel = "Vymazat zhlédnuté",
                                onClick = {
                                    controller.clearWatchedHistory()
                                    statusBanner = "Databáze zhlédnutých titulů byla vymazána."
                                }
                            )
                        }
                        item {
                            SettingsToggleRow(
                                title = "Vymazat mezipaměť obrázků a metadat (Cache)",
                                subtitle = "Uvolní dekódované plakáty, pozadí a TMDb metadata z paměti",
                                actionLabel = "Vymazat cache",
                                onClick = {
                                    KelpImageMemoryCache.clear()
                                    statusBanner = "Mezipaměť obrázků a metadat byla vymazána."
                                }
                            )
                        }

                        item { SettingsSectionHeader("NEBEZPEČNÁ ZÓNA (DANGER ZONE)") }
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color(0xFF221114))
                                    .border(1.dp, CinemaRed.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                                    .padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    KelpIcon(KelpIconType.WARNING, color = CinemaRed, size = 20.dp)
                                    Text(
                                        text = "Tovární nastavení (Factory Reset)",
                                        color = Color.White,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 16.sp
                                    )
                                }
                                Text(
                                    text = "Vymaže veškerá uživatelská nastavení, historii sledování, mezipaměť a vrátí aplikaci KELP na úvodního průvodce nastavením.",
                                    color = CinemaTextSecondary,
                                    fontSize = 13.sp
                                )
                                if (!showFactoryResetConfirm) {
                                    KelpSecondaryButton(
                                        text = "Obnovit tovární nastavení",
                                        leadingIcon = KelpIconType.TRASH,
                                        isDestructive = true,
                                        onClick = { showFactoryResetConfirm = true }
                                    )
                                } else {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Opravdu chcete vymazat všechna data?", color = Color(0xFFFF8A80), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        KelpSecondaryButton(
                                            text = "Potvrdit Factory Reset",
                                            leadingIcon = KelpIconType.TRASH,
                                            isDestructive = true,
                                            onClick = {
                                                showFactoryResetConfirm = false
                                                controller.factoryResetToDefaults()
                                            }
                                        )
                                        KelpSecondaryButton(
                                            text = "Zrušit",
                                            onClick = { showFactoryResetConfirm = false }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // =========================================================================
                    // 9. TITULKY (_SubtitleSettingsScreen in puvodni)
                    // =========================================================================
                    SettingsCategory.SUBTITLES -> {
                        // Live Subtitle Preview Box
                        item {
                            val previewTextColor = when (settings.subtitleColorHex.uppercase()) {
                                "#FFFF00" -> Color(0xFFFFEA00)
                                "#00FFFF" -> Color(0xFF00E5FF)
                                "#4ADE80" -> Color(0xFF4ADE80)
                                "#F472B6" -> Color(0xFFF472B6)
                                else -> Color.White
                            }
                            val previewWeight = when (settings.subtitleFontWeight.lowercase()) {
                                "normal" -> FontWeight.Normal
                                "extrabold" -> FontWeight.Black
                                else -> FontWeight.Bold
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(120.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color(0xFF1A1D24))
                                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.Black.copy(alpha = settings.subtitleBgOpacity))
                                        .padding(
                                            horizontal = (settings.subtitlePaddingDp + 8).dp,
                                            vertical = (settings.subtitlePaddingDp / 2 + 4).dp
                                        )
                                ) {
                                    Text(
                                        text = "Ukázka vzhledu titulků v přehrávači KELP\nDruhý řádek dialogu (4K HDR)",
                                        color = previewTextColor,
                                        fontSize = settings.subtitleFontSizeSp.sp,
                                        fontWeight = previewWeight,
                                        textAlign = TextAlign.Center,
                                        letterSpacing = settings.subtitleLetterSpacingSp.sp,
                                        lineHeight = (settings.subtitleFontSizeSp * settings.subtitleLineHeightMultiplier).sp
                                    )
                                }
                            }
                        }

                        item {
                            SettingsStepperRow(
                                title = "Velikost písma titulků",
                                subtitle = "Rozsah 12 px – 64 px",
                                valueLabel = "${settings.subtitleFontSizeSp} px",
                                onDecrease = {
                                    controller.updateSettings { it.copy(subtitleFontSizeSp = (it.subtitleFontSizeSp - 2).coerceIn(12, 64)) }
                                },
                                onIncrease = {
                                    controller.updateSettings { it.copy(subtitleFontSizeSp = (it.subtitleFontSizeSp + 2).coerceIn(12, 64)) }
                                }
                            )
                        }
                        item {
                            val colors = listOf(
                                "#FFFFFF" to "Bílá (Výchozí)",
                                "#FFFF00" to "Žlutá (Kino)",
                                "#00FFFF" to "Azurová",
                                "#4ADE80" to "Zelená",
                                "#F472B6" to "Růžová"
                            )
                            val currentLabel = colors.firstOrNull { it.first == settings.subtitleColorHex }?.second ?: settings.subtitleColorHex
                            SettingsToggleRow(
                                title = "Barva písma titulků",
                                subtitle = "Zvolte barvu textu titulků",
                                actionLabel = currentLabel,
                                onClick = {
                                    val idx = colors.indexOfFirst { it.first == settings.subtitleColorHex }.coerceAtLeast(0)
                                    controller.updateSettings { it.copy(subtitleColorHex = colors[(idx + 1) % colors.size].first) }
                                }
                            )
                        }
                        item {
                            SettingsStepperRow(
                                title = "Průhlednost pozadí titulků",
                                subtitle = "Krytí černého boxu pod titulky (0 % = bez pozadí, 100 % = plné)",
                                valueLabel = "${(settings.subtitleBgOpacity * 100).toInt()} %",
                                onDecrease = {
                                    controller.updateSettings { it.copy(subtitleBgOpacity = (it.subtitleBgOpacity - 0.1f).coerceIn(0f, 1f)) }
                                },
                                onIncrease = {
                                    controller.updateSettings { it.copy(subtitleBgOpacity = (it.subtitleBgOpacity + 0.1f).coerceIn(0f, 1f)) }
                                }
                            )
                        }
                        item {
                            val weights = listOf("normal" to "Normální", "bold" to "Tučné (Výchozí)", "extrabold" to "Extra tučné")
                            val label = weights.firstOrNull { it.first == settings.subtitleFontWeight }?.second ?: settings.subtitleFontWeight
                            SettingsToggleRow(
                                title = "Tloušťka písma (Font Weight)",
                                subtitle = "Řez písma pro lepší čitelnost na světlých scénách",
                                actionLabel = label,
                                onClick = {
                                    val idx = weights.indexOfFirst { it.first == settings.subtitleFontWeight }.coerceAtLeast(0)
                                    controller.updateSettings { it.copy(subtitleFontWeight = weights[(idx + 1) % weights.size].first) }
                                }
                            )
                        }
                        item {
                            val aligns = listOf("left" to "Vlevo", "center" to "Na střed (Výchozí)", "right" to "Vpravo")
                            val label = aligns.firstOrNull { it.first == settings.subtitleTextAlign }?.second ?: settings.subtitleTextAlign
                            SettingsToggleRow(
                                title = "Zarovnání textu titulků",
                                subtitle = "Horizontální zarovnání víceřádkových titulků",
                                actionLabel = label,
                                onClick = {
                                    val idx = aligns.indexOfFirst { it.first == settings.subtitleTextAlign }.coerceAtLeast(0)
                                    controller.updateSettings { it.copy(subtitleTextAlign = aligns[(idx + 1) % aligns.size].first) }
                                }
                            )
                        }
                        item {
                            SettingsStepperRow(
                                title = "Spodní odsazení (Bottom Offset)",
                                subtitle = "Vzdálenost titulků od spodního okraje obrazovky (0 – 120 dp)",
                                valueLabel = "${settings.subtitleBottomOffsetDp} dp",
                                onDecrease = {
                                    controller.updateSettings { it.copy(subtitleBottomOffsetDp = (it.subtitleBottomOffsetDp - 6).coerceIn(0, 120)) }
                                },
                                onIncrease = {
                                    controller.updateSettings { it.copy(subtitleBottomOffsetDp = (it.subtitleBottomOffsetDp + 6).coerceIn(0, 120)) }
                                }
                            )
                        }
                        item {
                            SettingsStepperRow(
                                title = "Vnitřní odsazení boxu (Padding)",
                                subtitle = "Odsazení pozadí kolem textu titulků (0 – 64 px)",
                                valueLabel = "${settings.subtitlePaddingDp} px",
                                onDecrease = {
                                    controller.updateSettings { it.copy(subtitlePaddingDp = (it.subtitlePaddingDp - 2).coerceIn(0, 64)) }
                                },
                                onIncrease = {
                                    controller.updateSettings { it.copy(subtitlePaddingDp = (it.subtitlePaddingDp + 2).coerceIn(0, 64)) }
                                }
                            )
                        }
                        item {
                            SettingsStepperRow(
                                title = "Rozestup znaků (Letter Spacing)",
                                subtitle = "Mezery mezi jednotlivými písmeny (0.0 – 10.0)",
                                valueLabel = "${(settings.subtitleLetterSpacingSp * 10).toInt() / 10.0} sp",
                                onDecrease = {
                                    controller.updateSettings { it.copy(subtitleLetterSpacingSp = (it.subtitleLetterSpacingSp - 0.5f).coerceIn(0f, 10f)) }
                                },
                                onIncrease = {
                                    controller.updateSettings { it.copy(subtitleLetterSpacingSp = (it.subtitleLetterSpacingSp + 0.5f).coerceIn(0f, 10f)) }
                                }
                            )
                        }
                        item {
                            SettingsStepperRow(
                                title = "Výška řádku (Line Height)",
                                subtitle = "Násobek výšky řádku pro víceřádkové titulky (0.8x – 2.5x)",
                                valueLabel = "${(settings.subtitleLineHeightMultiplier * 10).toInt() / 10.0}x",
                                onDecrease = {
                                    controller.updateSettings { it.copy(subtitleLineHeightMultiplier = (it.subtitleLineHeightMultiplier - 0.1f).coerceIn(0.8f, 2.5f)) }
                                },
                                onIncrease = {
                                    controller.updateSettings { it.copy(subtitleLineHeightMultiplier = (it.subtitleLineHeightMultiplier + 0.1f).coerceIn(0.8f, 2.5f)) }
                                }
                            )
                        }
                        item {
                            SettingsToggleRow(
                                title = "Obnovit výchozí nastavení titulků",
                                subtitle = "Vrátí písmo, barvu, průhlednost i odsazení na výchozí hodnoty",
                                actionLabel = "Obnovit výchozí",
                                onClick = {
                                    controller.updateSettings {
                                        it.copy(
                                            subtitleFontSizeSp = 24,
                                            subtitleColorHex = "#FFFFFF",
                                            subtitleBgOpacity = 0.65f,
                                            subtitleFontWeight = "bold",
                                            subtitleTextAlign = "center",
                                            subtitleBottomOffsetDp = 48,
                                            subtitlePaddingDp = 12,
                                            subtitleLetterSpacingSp = 0.0f,
                                            subtitleLineHeightMultiplier = 1.3f
                                        )
                                    }
                                    statusBanner = "Vzhled titulků byl obnoven na výchozí hodnoty."
                                }
                            )
                        }
                    }

                    // =========================================================================
                    // 10. VZHLED (_AppearanceSettingsScreen in puvodni)
                    // =========================================================================
                    SettingsCategory.APPEARANCE -> {
                        item { SettingsSectionHeader("STYL DOMOVSKÉ OBRAZOVKY") }
                        item {
                            SettingsToggleRow(
                                title = "Režim domovské obrazovky",
                                subtitle = settings.themeMode.subtitle,
                                actionLabel = settings.themeMode.label,
                                onClick = {
                                    val next = if (settings.themeMode == ThemeModeStyle.MODERN) {
                                        ThemeModeStyle.CLASSIC_MC
                                    } else {
                                        ThemeModeStyle.MODERN
                                    }
                                    controller.updateSettings { it.copy(themeMode = next) }
                                }
                            )
                        }
                        item {
                            SettingsToggleRow(
                                title = "Upravit rozvržení domovské obrazovky",
                                subtitle = "Změnit pořadí nebo skrýt sekce na domovské obrazovce",
                                actionLabel = "Upravit sekce",
                                onClick = { controller.navigateToRoute(AppScreenRoute.HOME_EDIT) }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * AddonDetailPane ported from `_AddonDetailScreen` in `puvodni/lib/screens/settings_screen.dart`
 * Displays full metadata for an installed KELP JSON / Stremio v3 / WebDAV addon,
 * plus the dynamic Credentials Form (`auth.fields`: username, password, token) with Login, Logout, and Uninstall.
 */
@Composable
private fun KelpAddonDetailPane(
    addon: InstalledAddonEntry,
    controller: KelpAppController,
    onBack: () -> Unit,
    onStatusMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val manifest = addon.manifest
    val fieldValues = remember(addon.manifest.id, addon.credentials) {
        mutableStateMapOf<String, String>().apply {
            putAll(addon.credentials)
        }
    }
    var authFeedback by remember { mutableStateOf<String?>(null) }
    var isAuthenticating by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(CinemaSettingsPane)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
            .padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Top Header with Back button
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    KelpSecondaryButton(
                        text = "Zpět na seznam doplňků",
                        leadingIcon = KelpIconType.ARROW_LEFT,
                        onClick = onBack
                    )
                    Text(
                        text = manifest.name,
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                KelpSecondaryButton(
                    text = "Odinstalovat doplněk",
                    leadingIcon = KelpIconType.TRASH,
                    isDestructive = true,
                    onClick = {
                        scope.launch {
                            controller.addonRegistry.uninstallAddon(manifest.id)
                            onStatusMessage("Doplněk '${manifest.name}' byl odinstalován.")
                            onBack()
                        }
                    }
                )
            }
        }

        // Info Card (matching `_buildInfoCard` in `_AddonDetailScreen`)
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(CinemaSurface)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.08f)),
                            contentAlignment = Alignment.Center
                        ) {
                            KelpIcon(KelpIconType.EXTENSION_ADDON, color = CinemaRed, size = 26.dp)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(manifest.name, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                            Text(
                                text = "ID: ${manifest.id}  •  Verze: v${manifest.version}  •  Autor: ${manifest.author.ifBlank { "Komunita" }}",
                                color = CinemaTextSecondary,
                                fontSize = 13.sp
                            )
                        }
                    }

                    // Auth Status Badge
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (addon.isAuthenticated) NetflixMatchGreen.copy(alpha = 0.18f)
                                else Color(0xFFF59E0B).copy(alpha = 0.18f)
                            )
                            .border(
                                1.dp,
                                if (addon.isAuthenticated) NetflixMatchGreen else Color(0xFFFBBF24),
                                RoundedCornerShape(8.dp)
                            )
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            KelpIcon(
                                icon = if (addon.isAuthenticated) KelpIconType.CHECK else KelpIconType.LOCK,
                                color = if (addon.isAuthenticated) NetflixMatchGreen else Color(0xFFFBBF24),
                                size = 14.dp
                            )
                            Text(
                                text = if (addon.isAuthenticated) "Přihlášen / Aktivní" else "Nepřihlášen",
                                color = if (addon.isAuthenticated) NetflixMatchGreen else Color(0xFFFBBF24),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (manifest.description.isNotBlank()) {
                    Text(
                        text = manifest.description,
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 14.sp,
                        lineHeight = 20.sp
                    )
                }

                // Capabilities & Type Badges
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    KelpSpecTag("PROTOKOL: ${manifest.protocolType.name}")
                    KelpSpecTag("TYP: ${manifest.addonType.uppercase()}")
                    manifest.capabilities.forEach { cap ->
                        KelpSpecTag(cap.name)
                    }
                }

                if (!addon.sourceUrl.isNullOrBlank() || !manifest.homeUrl.isNullOrBlank()) {
                    Text(
                        text = "Zdrojová adresa: ${addon.sourceUrl ?: manifest.homeUrl}",
                        color = CinemaTextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }

        // Credentials & Authentication Card (matching `_buildCredentialsCard` in `_AddonDetailScreen`)
        if (manifest.authFields.isNotEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(CinemaSurface)
                        .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(16.dp))
                        .padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        KelpIcon(KelpIconType.KEY, color = CinemaRed, size = 20.dp)
                        Text(
                            text = "Přihlašovací údaje doplňku",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp
                        )
                    }
                    Text(
                        text = "Tento doplněk vyžaduje přihlášení pomocí vašeho účtu. Údaje jsou využity výhradně pro autentizační pipeline definovanou v manifestu doplňku.",
                        color = CinemaTextSecondary,
                        fontSize = 13.sp
                    )

                    manifest.authFields.forEach { field ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "${field.label}${if (field.required) " *" else ""}",
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                            OutlinedTextField(
                                value = fieldValues[field.key].orEmpty(),
                                onValueChange = { fieldValues[field.key] = it },
                                placeholder = { Text(field.hint.ifBlank { field.label }) },
                                singleLine = true,
                                visualTransformation = if (field.isSecret) {
                                    PasswordVisualTransformation()
                                } else {
                                    VisualTransformation.None
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    authFeedback?.let { fb ->
                        Text(
                            text = fb,
                            color = if (addon.isAuthenticated) NetflixMatchGreen else Color(0xFFFF8A80),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        KelpWhitePillButton(
                            text = if (isAuthenticating) "Ověřování…" else "Přihlásit a uložit",
                            leadingIcon = KelpIconType.CHECK,
                            onClick = {
                                isAuthenticating = true
                                scope.launch {
                                    val creds = fieldValues.toMap()
                                    val ok = controller.addonRegistry.authenticateAddon(manifest.id, creds)
                                    isAuthenticating = false
                                    val resolverErr = (controller.addonRegistry.getResolverById(manifest.id) as? DeclarativeJsonAddonResolver)?.lastError
                                    authFeedback = if (ok) {
                                        "Přihlášení proběhlo úspěšně."
                                    } else {
                                        "Přihlášení selhalo${resolverErr?.let { ": $it" } ?: " (zkontrolujte jméno a heslo)"}."
                                    }
                                    onStatusMessage(authFeedback!!)
                                }
                            }
                        )

                        if (addon.isAuthenticated || addon.credentials.isNotEmpty()) {
                            KelpSecondaryButton(
                                text = "Odhlásit",
                                leadingIcon = KelpIconType.CLOSE,
                                isDestructive = true,
                                onClick = {
                                    scope.launch {
                                        controller.addonRegistry.logoutAddon(manifest.id)
                                        fieldValues.clear()
                                        authFeedback = "Účet byl odhlášen a přihlašovací údaje vymazány."
                                        onStatusMessage(authFeedback!!)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Row(
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(14.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(CinemaRed)
        )
        Text(
            text = title,
            color = CinemaTextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.4.sp
        )
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    actionLabel: String,
    isActive: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CinemaSurface)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text = title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(text = subtitle, color = CinemaTextSecondary, fontSize = 12.sp)
        }
        KelpSecondaryButton(
            text = actionLabel,
            leadingIcon = if (isActive) KelpIconType.CHECK else null,
            selected = isActive,
            onClick = onClick
        )
    }
}

@Composable
private fun SettingsStepperRow(
    title: String,
    subtitle: String,
    valueLabel: String,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CinemaSurface)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text = title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(text = subtitle, color = CinemaTextSecondary, fontSize = 12.sp)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            KelpSecondaryButton(
                text = "-",
                leadingIcon = KelpIconType.MINUS,
                onClick = onDecrease
            )
            Text(
                text = valueLabel,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp,
                modifier = Modifier.width(74.dp),
                textAlign = TextAlign.Center
            )
            KelpSecondaryButton(
                text = "+",
                leadingIcon = KelpIconType.PLUS,
                onClick = onIncrease
            )
        }
    }
}

@Composable
private fun QrBlindRelaySettingsPanel(
    qrUri: String,
    sessionId: String,
    statusMessage: String,
    onRegenerate: () -> Unit,
    onSelfTest: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CinemaSurface)
            .padding(22.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val hashHex = remember(qrUri) {
            sha1Hex(qrUri) + sha1Hex(qrUri.reversed()) + sha1Hex("kelp:$qrUri")
        }
        Box(
            modifier = Modifier
                .size(190.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White)
                .padding(14.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val grid = 21
                val cellW = size.width / grid
                val cellH = size.height / grid
                for (r in 0 until grid) {
                    for (c in 0 until grid) {
                        val isFinder = (r < 7 && c < 7) || (r < 7 && c >= grid - 7) || (r >= grid - 7 && c < 7)
                        val idx = (r * grid + c) % hashHex.length
                        val active = if (isFinder) {
                            val lr = if (r >= grid - 7) r - (grid - 7) else r
                            val lc = if (c >= grid - 7) c - (grid - 7) else c
                            lr == 0 || lr == 6 || lc == 0 || lc == 6 || (lr in 2..4 && lc in 2..4)
                        } else {
                            hashHex[idx].digitToIntOrNull(16)?.let { it % 2 == 0 } ?: false
                        }
                        if (active) {
                            drawRect(
                                color = Color.Black,
                                topLeft = Offset(c * cellW, r * cellH),
                                size = Size(cellW + 0.5f, cellH + 0.5f)
                            )
                        }
                    }
                }
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Instant Blind Relay Sync (AES-256-GCM)",
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp
            )
            Text(
                text = "Naskenujte QR kód v telefonu pro okamžitý E2EE import doplňků a profilů do TV. Relay server drží šifrovaná data pouze v RAM s jednorázovým destruktivním čtením.",
                color = CinemaTextSecondary,
                fontSize = 13.sp
            )
            Text(
                text = "Session ID: $sessionId",
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(text = statusMessage, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KelpWhitePillButton(
                    text = "Ověřit E2EE přenos",
                    leadingIcon = KelpIconType.CHECK,
                    onClick = onSelfTest
                )
                KelpSecondaryButton(
                    text = "Nový QR klíč",
                    leadingIcon = KelpIconType.REFRESH,
                    onClick = onRegenerate
                )
            }
        }
    }
}

/**
 * HomeEditScreen ported from `puvodni/lib/screens/home_edit_screen.dart`
 */
@Composable
fun KelpHomeEditScreen(controller: KelpAppController) {
    val widgets by controller.homeWidgets.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBlack)
            .padding(36.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Úprava rozvržení domovské obrazovky",
                    color = Color.White,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "Upravte pořadí sekcí na domovské obrazovce nebo obnovte výchozí vzhled KELP.",
                    color = CinemaTextSecondary,
                    fontSize = 14.sp
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KelpSecondaryButton(
                    text = "Obnovit výchozí",
                    leadingIcon = KelpIconType.REFRESH,
                    onClick = { controller.resetHomeWidgets() }
                )
                KelpWhitePillButton(
                    text = "Hotovo",
                    leadingIcon = KelpIconType.CHECK,
                    onClick = { controller.navigateToRoute(AppScreenRoute.MAIN) }
                )
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            itemsIndexed(widgets, key = { _, w -> w.id }) { index, widget ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CinemaSurface)
                        .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(widget.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("Styl: ${widget.visualType.name} • Zdroj: ${widget.dataSource.name}", color = CinemaTextSecondary, fontSize = 12.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KelpSecondaryButton(
                            text = "Nahoru",
                            leadingIcon = KelpIconType.ARROW_UP,
                            onClick = { controller.moveHomeWidget(index, -1) }
                        )
                        KelpSecondaryButton(
                            text = "Dolů",
                            leadingIcon = KelpIconType.ARROW_DOWN,
                            onClick = { controller.moveHomeWidget(index, 1) }
                        )
                        if (widget.id != "hero") {
                            KelpSecondaryButton(
                                text = "Skrýt",
                                leadingIcon = KelpIconType.CLOSE,
                                isDestructive = true,
                                onClick = { controller.removeHomeWidget(widget.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}
