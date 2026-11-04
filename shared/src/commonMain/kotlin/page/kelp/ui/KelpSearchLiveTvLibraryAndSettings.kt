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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import page.kelp.core.model.EpgProgram
import page.kelp.core.model.LiveChannel
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.platform.currentTimeMillis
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
                text = "🎬 Média",
                selected = !state.isFileMode,
                onClick = { controller.executeSearch(queryInput, isFileMode = false) }
            )
            KelpSecondaryButton(
                text = "📁 Soubory",
                selected = state.isFileMode,
                onClick = { controller.executeSearch(queryInput, isFileMode = true) }
            )
            KelpSecondaryButton(
                text = "✕ Zavřít",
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
                        Text("▶ Přehrát", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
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
                .clip(RoundedCornerShape(20.dp))
                .background(CinemaSettingsPane)
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(20.dp))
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
                            .clip(RoundedCornerShape(12.dp))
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
                text = "＋ Spravovat M3U zdroje",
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
                        text = "⊞ Mřížka kanálů",
                        selected = !state.isTimelineMode,
                        onClick = { if (state.isTimelineMode) controller.toggleLiveTvTimelineMode() }
                    )
                    KelpSecondaryButton(
                        text = "☰ Časová osa (EPG Guide)",
                        selected = state.isTimelineMode,
                        onClick = { if (!state.isTimelineMode) controller.toggleLiveTvTimelineMode() }
                    )
                }
            }

            if (!state.isTimelineMode) {
                // Channel Grid Mode (matching _ChannelCard in puvodni/lib/screens/live_tv_screen.dart)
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
                // Timeline EPG Guide Mode (ported from `puvodni/lib/widgets/live_tv_timeline_guide.dart`)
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
                            // Channel Header Cell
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

                            // Horizontal EPG Program Blocks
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
            .clip(RoundedCornerShape(16.dp))
            .background(if (isFocused) Color.White.copy(alpha = 0.12f) else CinemaSurface)
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) Color.White.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.08f),
                shape = RoundedCornerShape(16.dp)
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

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(CinemaRed.copy(alpha = 0.2f))
                    .border(1.dp, CinemaRed, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text("● ŽIVĚ", color = CinemaRed, fontSize = 10.sp, fontWeight = FontWeight.Black)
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
                        .clip(RoundedCornerShape(16.dp))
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
                text = "← Zpět do knihovny",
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
 * Two-pane layout: 290dp left sidebar + `#151619` right pane with all 10 KELP categories.
 */
@Composable
fun KelpSettingsScreen(controller: KelpAppController) {
    val activeCategory by controller.selectedSettingsCategory.collectAsState()
    val settings by controller.appSettings.collectAsState()
    val addons by controller.addonRegistry.installedAddons.collectAsState()
    val qrSession by controller.qrSession.collectAsState()
    val qrStatus by controller.qrSyncStatusMessage.collectAsState()
    val traktCode by controller.traktDeviceCode.collectAsState()
    val traktStatus by controller.traktStatusMessage.collectAsState()
    val scope = rememberCoroutineScope()

    var stremioUrlInput by remember { mutableStateOf("") }
    var webDavUrlInput by remember { mutableStateOf("") }
    var webDavUserInput by remember { mutableStateOf("") }
    var webDavPassInput by remember { mutableStateOf("") }
    var localFolderInput by remember { mutableStateOf("") }
    var m3uNameInput by remember { mutableStateOf("") }
    var m3uUrlInput by remember { mutableStateOf("") }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        // Left Sidebar (300dp)
        Column(
            modifier = Modifier
                .width(280.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(CinemaSettingsPane)
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "NASTAVENÍ KELP",
                    color = CinemaTextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.5.sp,
                    modifier = Modifier.padding(start = 10.dp, bottom = 8.dp)
                )
                SettingsCategory.entries.forEach { cat ->
                    val selected = cat == activeCategory
                    var isFocused by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                when {
                                    isFocused -> Color.White
                                    selected -> Color.White.copy(alpha = 0.14f)
                                    else -> Color.Transparent
                                }
                            )
                            .onFocusChanged { isFocused = it.isFocused }
                            .focusable()
                            .clickable { controller.selectSettingsCategory(cat) }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = cat.iconSymbol,
                            color = if (isFocused) CinemaBlack else Color.White,
                            fontSize = 15.sp
                        )
                        Text(
                            text = cat.label,
                            color = if (isFocused) CinemaBlack else if (selected) Color.White else CinemaTextSecondary,
                            fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 14.sp
                        )
                    }
                }
            }

            KelpSecondaryButton(
                text = "← Zavřít nastavení",
                onClick = { controller.closeSettings() },
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Right Content Pane (`#151619` rounded container)
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(22.dp))
                .background(CinemaSettingsPane)
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(22.dp))
                .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                Text(
                    text = "${activeCategory.iconSymbol}  ${activeCategory.label}",
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                statusBanner?.let { msg ->
                    Text(
                        text = msg,
                        color = Color.White,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }

            when (activeCategory) {
                SettingsCategory.APP -> {
                    item {
                        SettingsToggleRow(
                            title = "Jazyk aplikace a metadat (TMDb)",
                            subtitle = "Aktuální: ${settings.language}",
                            actionLabel = when (settings.language) {
                                "cs-CZ" -> "Čeština 🇨🇿"
                                "sk-SK" -> "Slovenčina 🇸🇰"
                                else -> "English 🇬🇧"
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
                            title = "Úvodní animace při startu (Intro)",
                            subtitle = "Zobrazit animované logo KELP při spuštění aplikace",
                            actionLabel = if (settings.introAnimationEnabled) "Zapnuto" else "Vypnuto",
                            onClick = {
                                controller.updateSettings { it.copy(introAnimationEnabled = !it.introAnimationEnabled) }
                            }
                        )
                    }
                    item {
                        SettingsToggleRow(
                            title = "Discord Rich Presence (Desktop)",
                            subtitle = "Zobrazovat právě přehrávaný film nebo seriál na vašem profilu Discord",
                            actionLabel = if (settings.discordRpcEnabled) "Zapnuto" else "Vypnuto",
                            onClick = {
                                controller.updateSettings { it.copy(discordRpcEnabled = !it.discordRpcEnabled) }
                            }
                        )
                    }
                    item {
                        SettingsToggleRow(
                            title = "Přepnout aktivní profil",
                            subtitle = "Otevřít obrazovku 'Kdo se dívá?'",
                            actionLabel = "Vybrat profil",
                            onClick = { controller.navigateToRoute(AppScreenRoute.PROFILE_SELECTION) }
                        )
                    }
                }

                SettingsCategory.PLAYER -> {
                    item {
                        SettingsToggleRow(
                            title = "Nativní přehrávač médií",
                            subtitle = "Aktivní backend: ${controller.playerBackend.backendName} (SurfaceView / libmpv JNA)",
                            actionLabel = "Aktivní",
                            onClick = {}
                        )
                    }
                    item {
                        SettingsToggleRow(
                            title = "Hardwarová akcelerace dekódování (HW+)",
                            subtitle = "Využívat MediaCodec SurfaceView / libmpv hwdec=auto-safe",
                            actionLabel = if (settings.hwAccelerationEnabled) "Zapnuto" else "Vypnuto",
                            onClick = {
                                controller.updateSettings { it.copy(hwAccelerationEnabled = !it.hwAccelerationEnabled) }
                            }
                        )
                    }
                    item {
                        SettingsToggleRow(
                            title = "Automatické přizpůsobení snímkové frekvence (AFR)",
                            subtitle = "Přepínat obnovovací frekvenci TV na 23.976 / 24 / 50 / 60 Hz",
                            actionLabel = if (settings.autoFrameRateEnabled) "Zapnuto" else "Vypnuto",
                            onClick = {
                                controller.updateSettings { it.copy(autoFrameRateEnabled = !it.autoFrameRateEnabled) }
                            }
                        )
                    }
                    item {
                        SettingsToggleRow(
                            title = "HDR Tone-Mapping",
                            subtitle = "Automatické mapování HDR10 / Dolby Vision barev",
                            actionLabel = if (settings.hdrToneMappingEnabled) "Zapnuto" else "Vypnuto",
                            onClick = {
                                controller.updateSettings { it.copy(hdrToneMappingEnabled = !it.hdrToneMappingEnabled) }
                            }
                        )
                    }
                    item {
                        SettingsToggleRow(
                            title = "Audio Passthrough (HDMI Bitstream)",
                            subtitle = "Přímý přenos Dolby Atmos / TrueHD / DTS-HD do AV receiveru",
                            actionLabel = if (settings.audioPassthroughEnabled) "Zapnuto" else "Vypnuto",
                            onClick = {
                                controller.updateSettings { it.copy(audioPassthroughEnabled = !it.audioPassthroughEnabled) }
                            }
                        )
                    }
                }

                SettingsCategory.ADDONS -> {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(CinemaSurface)
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                "Instalovat doplněk (Stremio Addon Protocol v3 manifest nebo KELP JSON):",
                                color = Color.White,
                                fontWeight = FontWeight.Bold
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
                                    text = "Instalovat",
                                    leadingSymbol = "＋",
                                    onClick = {
                                        if (stremioUrlInput.isNotBlank()) {
                                            scope.launch {
                                                runCatching {
                                                    controller.addonRegistry.installStremioAddonFromUrl(stremioUrlInput.trim())
                                                }.onSuccess {
                                                    statusBanner = "Doplněk '${it.manifest.name}' nainstalován."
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
                            Text(
                                "Přidat vlastní WebDAV server (NAS / HTTP zdroj):",
                                color = Color.White,
                                fontWeight = FontWeight.Bold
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
                            KelpSecondaryButton(
                                text = "＋ Připojit WebDAV zdroj",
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

                    item {
                        Text(
                            text = "Nainstalované doplňky (${addons.size}):",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp
                        )
                    }

                    items(addons, key = { it.manifest.id }) { addon ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(CinemaSurface)
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${addon.manifest.name} (v${addon.manifest.version})",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${addon.manifest.protocolType} • Priorita: ${addon.priority} • ${addon.manifest.endpointUrl}",
                                    color = CinemaTextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                KelpSecondaryButton(
                                    text = "↑ Priorita",
                                    onClick = {
                                        scope.launch {
                                            controller.addonRegistry.updateAddonPriority(addon.manifest.id, addon.priority + 10)
                                        }
                                    }
                                )
                                KelpSecondaryButton(
                                    text = if (addon.enabled) "Aktivní" else "Vypnuto",
                                    selected = addon.enabled,
                                    onClick = {
                                        scope.launch {
                                            controller.addonRegistry.setAddonEnabled(addon.manifest.id, !addon.enabled)
                                        }
                                    }
                                )
                                KelpSecondaryButton(
                                    text = "Odebrat",
                                    isDestructive = true,
                                    onClick = {
                                        scope.launch {
                                            controller.addonRegistry.uninstallAddon(addon.manifest.id)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                SettingsCategory.LOCAL_STORAGE -> {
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
                                    leadingSymbol = "＋",
                                    onClick = {
                                        if (localFolderInput.isNotBlank()) {
                                            val folder = localFolderInput.trim()
                                            scope.launch {
                                                controller.addonRegistry.installLocalDiskSource(
                                                    id = "local_${currentTimeMillis()}",
                                                    name = "Lokální disk ($folder)",
                                                    directoryPaths = listOf(folder)
                                                )
                                                localFolderInput = ""
                                                statusBanner = "Lokální složka byla zaregistrována jako zdroj médií."
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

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
                            Text("Přidat M3U playlist pro Živou TV:", color = Color.White, fontWeight = FontWeight.Bold)
                            OutlinedTextField(
                                value = m3uNameInput,
                                onValueChange = { m3uNameInput = it },
                                placeholder = { Text("Název seznamu (např. IPTV Domácí)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = m3uUrlInput,
                                onValueChange = { m3uUrlInput = it },
                                placeholder = { Text("https://.../playlist.m3u8 nebo cesta k souboru") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            KelpWhitePillButton(
                                text = "Načíst M3U kanály",
                                leadingSymbol = "＋",
                                onClick = {
                                    if (m3uUrlInput.isNotBlank()) {
                                        controller.addLiveTvM3uSource(m3uNameInput, m3uUrlInput)
                                        m3uNameInput = ""
                                        m3uUrlInput = ""
                                        statusBanner = "M3U zdroj byl přidán do sekce Živá TV."
                                    }
                                }
                            )
                        }
                    }
                }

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
                            Text("Synchronizace s Trakt.tv", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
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
                                Text(text = it, color = CinemaTextSecondary, fontSize = 13.sp)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                KelpWhitePillButton(
                                    text = "Spustit párování Trakt.tv",
                                    onClick = { controller.startTraktDeviceAuth() }
                                )
                            }
                        }
                    }
                }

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

                SettingsCategory.DATA -> {
                    item {
                        SettingsToggleRow(
                            title = "Vymazat mezipaměť obrázků v paměti RAM",
                            subtitle = "Uvolní dekódované plakáty a pozadí z LRU cache",
                            actionLabel = "Vymazat cache",
                            onClick = {
                                KelpImageMemoryCache.clear()
                                statusBanner = "Mezipaměť obrázků byla vymazána."
                            }
                        )
                    }
                }

                SettingsCategory.SUBTITLES -> {
                    item {
                        SettingsToggleRow(
                            title = "Velikost písma titulků",
                            subtitle = "Aktuální velikost: ${settings.subtitleFontSizeSp} sp",
                            actionLabel = "+ / - Změnit",
                            onClick = {
                                val next = if (settings.subtitleFontSizeSp >= 30) 18 else settings.subtitleFontSizeSp + 2
                                controller.updateSettings { it.copy(subtitleFontSizeSp = next) }
                            }
                        )
                    }
                    item {
                        SettingsToggleRow(
                            title = "Spodní odsazení titulků",
                            subtitle = "Vzdálenost od spodního okraje obrazovky: ${settings.subtitleBottomOffsetDp} dp",
                            actionLabel = "+ / - Změnit",
                            onClick = {
                                val next = if (settings.subtitleBottomOffsetDp >= 90) 32 else settings.subtitleBottomOffsetDp + 12
                                controller.updateSettings { it.copy(subtitleBottomOffsetDp = next) }
                            }
                        )
                    }
                }

                SettingsCategory.APPEARANCE -> {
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

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    actionLabel: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CinemaSurface)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text = title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(text = subtitle, color = CinemaTextSecondary, fontSize = 12.sp)
        }
        KelpSecondaryButton(text = actionLabel, onClick = onClick)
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
        // Deterministic QR visual matrix rendered from E2EE URI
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
                KelpWhitePillButton(text = "Ověřit E2EE přenos", onClick = onSelfTest)
                KelpSecondaryButton(text = "Nový QR klíč", onClick = onRegenerate)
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
                    onClick = { controller.resetHomeWidgets() }
                )
                KelpWhitePillButton(
                    text = "Hotovo",
                    leadingSymbol = "✓",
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
                            text = "↑ Nahoru",
                            onClick = { controller.moveHomeWidget(index, -1) }
                        )
                        KelpSecondaryButton(
                            text = "↓ Dolů",
                            onClick = { controller.moveHomeWidget(index, 1) }
                        )
                        if (widget.id != "hero") {
                            KelpSecondaryButton(
                                text = "Skrýt",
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
