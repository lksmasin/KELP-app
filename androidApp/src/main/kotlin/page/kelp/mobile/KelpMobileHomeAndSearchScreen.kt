package page.kelp.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.ktor.client.HttpClient
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.WatchedItem
import page.kelp.core.model.WatchedType
import page.kelp.core.platform.currentTimeMillis
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import kotlin.math.roundToInt

enum class MobileLibrarySection(val label: String) {
    CONTINUE_WATCHING("Rozkoukané"),
    HISTORY("Historie"),
    WATCHLIST("Watchlist")
}

/**
 * Native Android Mobile/Tablet Home Screen built with Material 3 (`ElevatedCard`, `Card`, `Button`, `LinearProgressIndicator`).
 */
@Composable
fun MobileHomeScreen(
    controller: KelpAppController
) {
    val feed by controller.discoveryFeed.collectAsState()
    val upNextItems by controller.storage.upNextItems.collectAsState()
    val watchedItems by controller.storage.watchedItems.collectAsState()

    val watchedMap = remember(watchedItems) { watchedItems.associateBy { it.id } }
    val hero = feed.heroItems.firstOrNull() ?: feed.trending.firstOrNull()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        // 1. Mobile Hero ElevatedCard
        if (hero != null) {
            item(key = "mob_hero") {
                val matchPct = ((hero.voteAverage.takeIf { it > 0.0 } ?: 8.4) * 10).roundToInt().coerceIn(65, 99)
                ElevatedCard(
                    onClick = { controller.openMediaDetail(hero) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(380.dp)
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.elevatedCardColors(containerColor = MobilePalette.Surface)
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        MobileAsyncPoster(
                            url = hero.posterUrl ?: hero.backdropUrl,
                            titleFallback = hero.title,
                            httpClient = controller.httpClient,
                            modifier = Modifier.fillMaxSize()
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        0.0f to Color.Transparent,
                                        0.45f to Color(0x880B0B0E),
                                        1.0f to Color(0xF50B0B0E)
                                    )
                                )
                        )

                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "$matchPct% Shoda",
                                    color = MobilePalette.MatchGreen,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                if (hero.year.isNotBlank()) {
                                    Text(
                                        text = hero.year,
                                        color = MobilePalette.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                                Text(
                                    text = "4K • HDR",
                                    color = MobilePalette.Gold,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Text(
                                text = hero.title,
                                color = Color.White,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = {
                                        controller.openMediaDetail(
                                            summary = hero,
                                            autoOpenStreamDialog = true
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = MobilePalette.Crimson)
                                ) {
                                    KelpIcon(icon = KelpIconType.PLAY, color = Color.White, size = 16.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Přehrát", fontWeight = FontWeight.Bold)
                                }

                                FilledTonalButton(
                                    onClick = { controller.openMediaDetail(hero) },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MobilePalette.SurfaceVariant,
                                        contentColor = Color.White
                                    )
                                ) {
                                    KelpIcon(icon = KelpIconType.INFO, color = Color.White, size = 16.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Detail", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Continue Watching (Up Next) Rail with Native Material 3 LinearProgressIndicator
        if (upNextItems.isNotEmpty()) {
            item(key = "mob_up_next") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Pokračovat ve sledování",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(
                            items = upNextItems,
                            key = { "mob_up_${it.id}" }
                        ) { upNext ->
                            ElevatedCard(
                                onClick = {
                                    val tmdbId = upNext.showTmdbId ?: upNext.tmdbId
                                    val card = MediaSummary(
                                        id = "tmdb:$tmdbId",
                                        tmdbId = tmdbId,
                                        title = upNext.title,
                                        posterUrl = upNext.posterUrl,
                                        type = if (upNext.type == WatchedType.EPISODE) MediaType.SERIES else MediaType.MOVIE
                                    )
                                    controller.openMediaDetail(
                                        summary = card,
                                        season = upNext.seasonNumber ?: 1,
                                        episode = upNext.episodeNumber ?: 1
                                    )
                                },
                                modifier = Modifier
                                    .width(230.dp)
                                    .height(132.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.elevatedCardColors(containerColor = MobilePalette.Surface)
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    MobileAsyncPoster(
                                        url = upNext.posterUrl?.let {
                                            if (it.startsWith("http")) it else "https://image.tmdb.org/t/p/w500$it"
                                        },
                                        titleFallback = upNext.title,
                                        httpClient = controller.httpClient,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color(0xAA0B0B0E))
                                    )
                                    Column(
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = upNext.title,
                                            color = Color.White,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = upNext.subtitle,
                                            color = MobilePalette.TextSecondary,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        LinearProgressIndicator(
                                            progress = { upNext.progress.toFloat().coerceIn(0.05f, 1f) },
                                            color = MobilePalette.Crimson,
                                            trackColor = Color.White.copy(alpha = 0.2f),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Top 10 Today Rail
        if (feed.trending.isNotEmpty()) {
            item(key = "mob_top10") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Top 10 dnes v ČR a SK",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(
                            items = feed.trending.take(10),
                            key = { _, m -> "mob_t10_${m.id}" }
                        ) { index, media ->
                            val wItem = media.tmdbId?.let { watchedMap[WatchedItem.movieId(it)] }
                            MobilePosterCard(
                                item = media,
                                httpClient = controller.httpClient,
                                rankBadge = index + 1,
                                progress = wItem?.progress,
                                onClick = { controller.openMediaDetail(media) }
                            )
                        }
                    }
                }
            }
        }

        // 4. Newly Added From Catalogs
        if (feed.newlyAddedFromCatalogs.isNotEmpty()) {
            item(key = "mob_catalog_new") {
                MobilePosterRail(
                    title = "Právě přidané novinky z katalogů",
                    items = feed.newlyAddedFromCatalogs,
                    httpClient = controller.httpClient,
                    onSelect = { controller.openMediaDetail(it) }
                )
            }
        }

        // 5. Popular Movies Rail
        if (feed.popularMovies.isNotEmpty()) {
            item(key = "mob_movies") {
                MobilePosterRail(
                    title = "Populární filmy",
                    items = feed.popularMovies,
                    httpClient = controller.httpClient,
                    onSelect = { controller.openMediaDetail(it) }
                )
            }
        }

        // 6. Popular TV Shows Rail
        if (feed.popularTv.isNotEmpty()) {
            item(key = "mob_shows") {
                MobilePosterRail(
                    title = "Populární seriály",
                    items = feed.popularTv,
                    httpClient = controller.httpClient,
                    onSelect = { controller.openMediaDetail(it) }
                )
            }
        }
    }
}

@Composable
private fun MobilePosterRail(
    title: String,
    items: List<MediaSummary>,
    httpClient: HttpClient,
    onSelect: (MediaSummary) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(
                items = items,
                key = { "mob_rail_${title}_${it.id}" }
            ) { item ->
                MobilePosterCard(
                    item = item,
                    httpClient = httpClient,
                    onClick = { onSelect(item) }
                )
            }
        }
    }
}

/**
 * Native Android Material 3 `Card` Poster Widget for Mobile/Tablet.
 */
@Composable
fun MobilePosterCard(
    item: MediaSummary,
    httpClient: HttpClient,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rankBadge: Int? = null,
    progress: Double? = null
) {
    Card(
        onClick = onClick,
        modifier = modifier
            .width(126.dp)
            .height(190.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MobilePalette.Surface)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            MobileAsyncPoster(
                url = item.posterUrl,
                titleFallback = item.title,
                httpClient = httpClient,
                modifier = Modifier.fillMaxSize()
            )

            if (rankBadge != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .clip(RoundedCornerShape(bottomEnd = 10.dp))
                        .background(MobilePalette.Crimson)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "#$rankBadge",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color(0xE60B0B0E))
                        )
                    )
            )

            Text(
                text = item.title,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            )

            if (progress != null && progress > 0.0) {
                LinearProgressIndicator(
                    progress = { progress.toFloat().coerceIn(0.05f, 1f) },
                    color = MobilePalette.Crimson,
                    trackColor = Color.White.copy(alpha = 0.2f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp)
                )
            }
        }
    }
}

/**
 * Native Android Mobile Search Screen using `OutlinedTextField`, `FilterChip`, and `LazyVerticalGrid`.
 */
@Composable
fun MobileSearchScreen(
    controller: KelpAppController
) {
    val searchState by controller.searchState.collectAsState()
    val feed by controller.discoveryFeed.collectAsState()
    val query = searchState.query
    val results = if (query.isBlank()) feed.trending else searchState.mediaResults
    val history = searchState.history
    val isSearching = searchState.isSearching

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { controller.executeSearch(it) },
            placeholder = { Text("Hledat filmy, seriály, herce...") },
            singleLine = true,
            leadingIcon = {
                KelpIcon(icon = KelpIconType.SEARCH, color = MobilePalette.Crimson, size = 18.dp)
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { controller.executeSearch("") }) {
                        KelpIcon(icon = KelpIconType.CLOSE, color = MobilePalette.TextSecondary, size = 16.dp)
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)
        )

        if (isSearching) {
            LinearProgressIndicator(
                color = MobilePalette.Crimson,
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (history.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(
                    items = history,
                    key = { "mob_hist_$it" }
                ) { term ->
                    FilterChip(
                        selected = query.equals(term, ignoreCase = true),
                        onClick = { controller.executeSearch(term) },
                        label = { Text(term) }
                    )
                }
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 114.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(
                items = results,
                key = { "mob_search_${it.id}" }
            ) { item ->
                MobilePosterCard(
                    item = item,
                    httpClient = controller.httpClient,
                    onClick = { controller.openMediaDetail(item) }
                )
            }
        }
    }
}

/**
 * Native Android Mobile Live TV & EPG Screen using `ScrollableTabRow` and `OutlinedCard`.
 */
@Composable
fun MobileLiveTvScreen(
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
    val selectedGroupIdx = groups.indexOf(selectedGroup).coerceAtLeast(0)
    val visibleChannels = remember(channels, selectedGroup) {
        if (selectedGroup == "Všechny kanály") channels else channels.filter { it.group == selectedGroup }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (groups.isNotEmpty()) {
            ScrollableTabRow(
                selectedTabIndex = selectedGroupIdx,
                containerColor = MobilePalette.Background,
                contentColor = Color.White,
                edgePadding = 16.dp
            ) {
                groups.forEachIndexed { idx, grp ->
                    Tab(
                        selected = idx == selectedGroupIdx,
                        onClick = { controller.selectLiveTvGroup(grp) },
                        text = { Text(grp, fontWeight = FontWeight.Bold) }
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(
                items = visibleChannels,
                key = { "mob_ltv_${it.id}" }
            ) { ch ->
                val chPrograms = epgMap[ch.epgId ?: ch.id] ?: emptyList()
                val currentProg = chPrograms.firstOrNull { it.isRunningAt(nowSec) }

                OutlinedCard(
                    onClick = { controller.playLiveChannel(ch) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.outlinedCardColors(containerColor = MobilePalette.Surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MobilePalette.SurfaceVariant),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = ch.name.take(3).uppercase(),
                                        color = MobilePalette.Crimson,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 12.sp
                                    )
                                }
                                Column {
                                    Text(ch.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    Text(
                                        text = currentProg?.title ?: (ch.group ?: "TV Kanál"),
                                        color = MobilePalette.TextSecondary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            KelpIcon(icon = KelpIconType.PLAY, color = MobilePalette.Crimson, size = 18.dp)
                        }
                        if (currentProg != null) {
                            LinearProgressIndicator(
                                progress = { currentProg.progressAt(nowSec).toFloat() },
                                color = MobilePalette.Crimson,
                                trackColor = Color.White.copy(alpha = 0.15f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Native Android Mobile Library Screen using Material 3 `ScrollableTabRow` and `LazyVerticalGrid`.
 */
@Composable
fun MobileLibraryScreen(
    controller: KelpAppController
) {
    var activeTab by remember { mutableStateOf(MobileLibrarySection.CONTINUE_WATCHING) }
    val upNextItems by controller.storage.upNextItems.collectAsState()
    val watchedItems by controller.storage.watchedItems.collectAsState()
    val watchlist by controller.watchlist.collectAsState()

    val tabs = remember { MobileLibrarySection.entries }
    val selectedIdx = tabs.indexOf(activeTab).coerceAtLeast(0)

    val cards = remember(activeTab, upNextItems, watchedItems, watchlist) {
        when (activeTab) {
            MobileLibrarySection.CONTINUE_WATCHING -> upNextItems.map {
                val tmdbId = it.showTmdbId ?: it.tmdbId
                MediaSummary(
                    id = "tmdb:$tmdbId",
                    tmdbId = tmdbId,
                    title = it.title,
                    posterUrl = it.posterUrl,
                    type = if (it.type == WatchedType.EPISODE) MediaType.SERIES else MediaType.MOVIE
                )
            }
            MobileLibrarySection.HISTORY -> watchedItems.map {
                val tmdbId = it.showTmdbId ?: it.tmdbId
                MediaSummary(
                    id = "tmdb:$tmdbId",
                    tmdbId = tmdbId,
                    title = it.showTitle ?: it.title,
                    posterUrl = it.posterPath,
                    type = if (it.type == WatchedType.EPISODE) MediaType.SERIES else MediaType.MOVIE
                )
            }
            MobileLibrarySection.WATCHLIST -> watchlist
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScrollableTabRow(
            selectedTabIndex = selectedIdx,
            containerColor = MobilePalette.Background,
            contentColor = Color.White,
            edgePadding = 16.dp
        ) {
            tabs.forEachIndexed { idx, tab ->
                Tab(
                    selected = idx == selectedIdx,
                    onClick = { activeTab = tab },
                    text = { Text(tab.label, fontWeight = FontWeight.Bold) }
                )
            }
        }

        if (cards.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text("Žádné položky v této sekci knihovny.", color = MobilePalette.TextSecondary)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 114.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(
                    items = cards,
                    key = { "mob_lib_${activeTab.name}_${it.id}" }
                ) { card ->
                    MobilePosterCard(
                        item = card,
                        httpClient = controller.httpClient,
                        onClick = { controller.openMediaDetail(card) }
                    )
                }
            }
        }
    }
}
