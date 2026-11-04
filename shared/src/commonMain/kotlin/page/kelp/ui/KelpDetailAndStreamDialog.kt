package page.kelp.ui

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.ktor.client.HttpClient
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.model.CastMember
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.TvEpisode

private enum class DetailBottomTab(val label: String) {
    EPISODES("Epizody"),
    CAST("Obsazení"),
    SIMILAR("Podobné tituly")
}

/**
 * ContentDetailScreen ported from `puvodni/lib/screens/content_detail_screen.dart`
 * with Netflix-inspired detail header (% Match, 4K Ultra HD / HDR / Spatial Audio tags) and vector icons.
 */
@Composable
fun KelpContentDetailScreen(
    controller: KelpAppController,
    media: MediaSummary
) {
    val detailState by controller.detailState.collectAsState()
    val state = detailState ?: ContentDetailViewState(summary = media)
    val summary = state.summary

    var activeBottomTab by remember(summary.id, summary.type) {
        mutableStateOf(if (summary.type == MediaType.SERIES) DetailBottomTab.EPISODES else DetailBottomTab.CAST)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBlack)
    ) {
        // Full-bleed Backdrop image
        KelpAsyncImage(
            url = summary.backdropUrl ?: summary.posterUrl,
            contentDescription = summary.title,
            httpClient = controller.httpClient,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(540.dp)
        )

        // Left-to-right dark gradient
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to CinemaBlack.copy(alpha = 0.96f),
                        0.55f to CinemaBlack.copy(alpha = 0.80f),
                        1.0f to CinemaBlack.copy(alpha = 0.45f)
                    )
                )
        )

        // Top-to-bottom dark gradient
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to CinemaBlack.copy(alpha = 0.45f),
                        0.45f to CinemaBlack.copy(alpha = 0.78f),
                        0.75f to CinemaBlack,
                        1.0f to CinemaBlack
                    )
                )
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 44.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            // Top bar with Back button
            item(key = "detail_top_bar") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    KelpSecondaryButton(
                        text = "Zpět",
                        leadingIcon = KelpIconType.ARROW_LEFT,
                        onClick = { controller.closeMediaDetail() }
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(CinemaRed)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text("K", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black)
                        }
                        Text(
                            text = if (summary.type == MediaType.SERIES) "SERIÁL" else "FILM",
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 2.sp
                        )
                    }
                }
            }

            // Hero Info Section (ClearLogo or Title, Metadata chips, Overview, Action buttons)
            item(key = "detail_hero_info") {
                Column(
                    modifier = Modifier.fillMaxWidth(0.74f),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (!state.clearLogoUrl.isNullOrBlank()) {
                        KelpAsyncImage(
                            url = state.clearLogoUrl,
                            contentDescription = summary.title,
                            httpClient = controller.httpClient,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .height(84.dp)
                                .width(320.dp),
                            fallbackContent = {
                                Text(
                                    text = summary.title,
                                    color = Color.White,
                                    fontSize = 40.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                        )
                    } else {
                        Text(
                            text = summary.title,
                            color = Color.White,
                            fontSize = 42.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = (-0.5).sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (summary.originalTitle.isNotBlank() && !summary.originalTitle.equals(summary.title, ignoreCase = true)) {
                        Text(
                            text = summary.originalTitle,
                            color = Color.White.copy(alpha = 0.55f),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    // Netflix-style Metadata badges row (% Match, Year, Runtime/Seasons, 4K Ultra HD, HDR, Rating, Genres)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val matchPercent = if (summary.voteAverage > 0.0) {
                            (summary.voteAverage * 10).toInt().coerceIn(75, 99)
                        } else 94
                        Text(
                            text = "$matchPercent% Shoda",
                            color = NetflixMatchGreen,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        if (summary.year.isNotBlank()) {
                            DetailMetaChip(text = summary.year)
                        }
                        state.movieDetail?.runtime?.takeIf { it > 0 }?.let { mins ->
                            DetailMetaChip(text = "${mins} min")
                        }
                        state.tvDetail?.seasons?.count { it.seasonNumber > 0 }?.takeIf { it > 0 }?.let { sCount ->
                            DetailMetaChip(text = "$sCount sérií")
                        }
                        KelpSpecTag("4K Ultra HD")
                        KelpSpecTag("HDR")
                        KelpSpecTag("Dolby Atmos")
                        if (summary.voteAverage > 0.0) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.1f))
                                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                KelpIcon(KelpIconType.STAR, color = Color(0xFFFFC107), size = 12.dp)
                                Text(
                                    text = "${(summary.voteAverage * 10).toInt() / 10.0}",
                                    color = Color(0xFFFFC107),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        summary.genres.take(3).forEach { genre ->
                            DetailMetaChip(text = genre)
                        }
                    }

                    if (summary.overview.isNotBlank()) {
                        Text(
                            text = summary.overview,
                            color = Color.White.copy(alpha = 0.84f),
                            fontSize = 15.sp,
                            lineHeight = 22.sp,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    // Action Buttons Row (White Play button + Secondary action pills with vector icons)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val playLabel = if (summary.type == MediaType.SERIES) {
                            "Přehrát S${state.selectedSeason.toString().padStart(2, '0')}E${state.selectedEpisode.toString().padStart(2, '0')}"
                        } else {
                            "Přehrát"
                        }
                        KelpWhitePillButton(
                            text = playLabel,
                            leadingIcon = KelpIconType.PLAY,
                            onClick = {
                                controller.openStreamSelectModal(
                                    season = state.selectedSeason,
                                    episode = state.selectedEpisode
                                )
                            }
                        )

                        KelpSecondaryButton(
                            text = if (state.isInWatchlist) "V mém seznamu" else "Do seznamu",
                            leadingIcon = if (state.isInWatchlist) KelpIconType.CHECK else KelpIconType.PLUS,
                            selected = state.isInWatchlist,
                            onClick = { controller.toggleWatchlist(summary) }
                        )

                        KelpSecondaryButton(
                            text = if (state.isWatched) "Zhlédnuto" else "Označit jako zhlédnuté",
                            leadingIcon = if (state.isWatched) KelpIconType.CHECK else KelpIconType.EYE,
                            selected = state.isWatched,
                            onClick = {
                                controller.toggleWatchedState(
                                    summary = summary,
                                    season = state.selectedSeason,
                                    episode = state.selectedEpisode
                                )
                            }
                        )
                    }
                }
            }

            // Bottom Tabs Selector (Epizody / Obsazení / Podobné)
            item(key = "detail_bottom_tabs") {
                val availableTabs = if (summary.type == MediaType.SERIES) {
                    listOf(DetailBottomTab.EPISODES, DetailBottomTab.CAST, DetailBottomTab.SIMILAR)
                } else {
                    listOf(DetailBottomTab.CAST, DetailBottomTab.SIMILAR)
                }

                Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        availableTabs.forEach { tab ->
                            KelpSecondaryButton(
                                text = tab.label,
                                selected = activeBottomTab == tab,
                                onClick = { activeBottomTab = tab }
                            )
                        }
                    }

                    when (activeBottomTab) {
                        DetailBottomTab.EPISODES -> {
                            SeriesEpisodesSection(
                                state = state,
                                httpClient = controller.httpClient,
                                onSelectSeason = { controller.selectSeasonInDetail(it) },
                                onSelectEpisode = { epNum ->
                                    controller.openStreamSelectModal(
                                        season = state.selectedSeason,
                                        episode = epNum
                                    )
                                }
                            )
                        }

                        DetailBottomTab.CAST -> {
                            val castList = state.movieDetail?.cast ?: state.tvDetail?.cast ?: emptyList()
                            CastMembersSection(
                                cast = castList,
                                httpClient = controller.httpClient
                            )
                        }

                        DetailBottomTab.SIMILAR -> {
                            val recs = state.recommendations
                            if (recs.isEmpty()) {
                                Text(
                                    text = "Žádné podobné tituly nebyly nalezeny.",
                                    color = CinemaTextSecondary,
                                    fontSize = 14.sp
                                )
                            } else {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    contentPadding = PaddingValues(vertical = 8.dp)
                                ) {
                                    items(recs, key = { it.id }) { item ->
                                        KelpPosterCard(
                                            media = item,
                                            httpClient = controller.httpClient,
                                            onClick = { controller.openMediaDetail(item) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Modal StreamSelectDialog Overlay (ported from `puvodni/lib/widgets/stream_select_dialog.dart`)
        if (state.showStreamSelectDialog) {
            KelpStreamSelectDialog(
                controller = controller,
                media = summary,
                season = state.selectedSeason,
                episode = state.selectedEpisode,
                onDismiss = { controller.closeStreamSelectModal() }
            )
        }
    }
}

@Composable
private fun DetailMetaChip(
    text: String,
    highlightColor: Color = Color.White.copy(alpha = 0.88f)
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color.White.copy(alpha = 0.1f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            color = highlightColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun SeriesEpisodesSection(
    state: ContentDetailViewState,
    httpClient: HttpClient,
    onSelectSeason: (Int) -> Unit,
    onSelectEpisode: (Int) -> Unit
) {
    val seasons = state.tvDetail?.seasons?.filter { it.seasonNumber > 0 }.orEmpty()

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Season Selector Chips
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (seasons.isNotEmpty()) {
                seasons.forEach { season ->
                    KelpSecondaryButton(
                        text = season.name.ifBlank { "Série ${season.seasonNumber}" },
                        selected = state.selectedSeason == season.seasonNumber,
                        onClick = { onSelectSeason(season.seasonNumber) }
                    )
                }
            } else {
                (1..3).forEach { sNum ->
                    KelpSecondaryButton(
                        text = "Série $sNum",
                        selected = state.selectedSeason == sNum,
                        onClick = { onSelectSeason(sNum) }
                    )
                }
            }
        }

        // Episodes List / Horizontal Row
        val episodes = state.episodes.ifEmpty {
            (1..6).map { epNum ->
                TvEpisode(
                    id = epNum,
                    episodeNumber = epNum,
                    seasonNumber = state.selectedSeason,
                    name = "Epizoda $epNum",
                    overview = "Vyberte epizodu pro vyhledání dostupných streamů ve všech aktivních doplňcích.",
                    runtime = 48
                )
            }
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(vertical = 4.dp)
        ) {
            items(episodes, key = { "${it.seasonNumber}_${it.episodeNumber}" }) { ep ->
                EpisodeCardItem(
                    episode = ep,
                    httpClient = httpClient,
                    onClick = { onSelectEpisode(ep.episodeNumber) }
                )
            }
        }
    }
}

@Composable
private fun EpisodeCardItem(
    episode: TvEpisode,
    httpClient: HttpClient,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .width(290.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(CinemaCard)
            .border(
                width = if (isFocused) 2.5.dp else 1.dp,
                color = if (isFocused) Color.White else Color.White.copy(alpha = 0.1f),
                shape = RoundedCornerShape(12.dp)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable { onClick() },
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(152.dp)
                .background(Color(0xFF22242C))
        ) {
            KelpAsyncImage(
                url = episode.fullStillUrl,
                contentDescription = episode.name,
                httpClient = httpClient,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                fallbackContent = {
                    Text(
                        text = "S${episode.seasonNumber.toString().padStart(2, '0')}E${episode.episodeNumber.toString().padStart(2, '0')}",
                        color = Color.White.copy(alpha = 0.45f),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black
                    )
                }
            )
            if (isFocused) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.92f))
                        .border(2.dp, CinemaRed, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    KelpIcon(KelpIconType.PLAY, color = CinemaBlack, size = 18.dp)
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(CinemaBlack.copy(alpha = 0.85f))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "E${episode.episodeNumber.toString().padStart(2, '0')}",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            episode.runtime?.takeIf { it > 0 }?.let { mins ->
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(CinemaBlack.copy(alpha = 0.85f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "${mins} min",
                        color = CinemaTextSecondary,
                        fontSize = 11.sp
                    )
                }
            }
        }

        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = episode.name.ifBlank { "Epizoda ${episode.episodeNumber}" },
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (episode.overview.isNotBlank()) {
                Text(
                    text = episode.overview,
                    color = CinemaTextSecondary,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun CastMembersSection(
    cast: List<CastMember>,
    httpClient: HttpClient
) {
    if (cast.isEmpty()) {
        Text(
            text = "Informace o obsazení nejsou pro tento titul k dispozici.",
            color = CinemaTextSecondary,
            fontSize = 14.sp
        )
        return
    }
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(vertical = 6.dp)
    ) {
        items(cast, key = { "${it.id}_${it.name}" }) { member ->
            Column(
                modifier = Modifier
                    .width(130.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(CinemaCard)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                    .padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(84.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF252830)),
                    contentAlignment = Alignment.Center
                ) {
                    KelpAsyncImage(
                        url = member.fullProfileUrl,
                        contentDescription = member.name,
                        httpClient = httpClient,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        fallbackContent = {
                            Text(
                                text = member.name.take(1).uppercase(),
                                color = Color.White,
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    )
                }
                Text(
                    text = member.name,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = member.character,
                    color = CinemaTextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * StreamSelectDialog ported from `puvodni/lib/widgets/stream_select_dialog.dart`
 * Colored badges: Resolution (Purple), Language (Blue), Quality (Orange), Codecs (Amber), MKV (Pink), Size (Green).
 */
@Composable
fun KelpStreamSelectDialog(
    controller: KelpAppController,
    media: MediaSummary,
    season: Int,
    episode: Int,
    onDismiss: () -> Unit
) {
    val searchUpdate by controller.streamSearchState.collectAsState()
    var filterMode by remember { mutableStateOf("ALL") }

    val demoStream = remember(media.id, season, episode) {
        ResolvedStream(
            id = "demo_stream_${media.id}",
            url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
            title = "${media.originalTitle.ifBlank { media.title }.replace(' ', '.')}.${media.year.ifBlank { "2024" }}.2160p.WEB-DL.HEVC.10bit.HDR.Atmos.CZ.EN.mkv",
            sourceAddonId = "demo",
            sourceAddonName = "Testovací Open-Source Stream",
            quality = "WEB-DL",
            resolution = "2160p",
            codecs = "HEVC 10bit HDR Atmos",
            language = "CZ+EN",
            sizeBytes = 4_500_000_000L,
            sizeLabel = "4.19 GB",
            isMkv = true,
            score = 8850
        )
    }

    val rawStreams = searchUpdate?.streams?.takeIf { it.isNotEmpty() } ?: listOf(demoStream)
    val filteredStreams = remember(rawStreams, filterMode) {
        rawStreams.filter { s ->
            when (filterMode) {
                "4K" -> s.resolution.contains("2160") || s.resolution.contains("4K", ignoreCase = true)
                "1080P" -> s.resolution.contains("1080")
                "CZ" -> s.language.contains("CZ", ignoreCase = true) || s.language.contains("SK", ignoreCase = true)
                "HDR" -> s.codecs.contains("HDR", ignoreCase = true) || s.quality.contains("HDR", ignoreCase = true)
                else -> true
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.84f))
            .clickable { onDismiss() },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(880.dp)
                .fillMaxHeight(0.84f)
                .clip(RoundedCornerShape(20.dp))
                .background(CinemaSettingsPane)
                .border(1.5.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(20.dp))
                .clickable(enabled = false) {}
                .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val headerTitle = if (media.type == MediaType.SERIES) {
                        "${media.title} • S${season.toString().padStart(2, '0')}E${episode.toString().padStart(2, '0')}"
                    } else {
                        "${media.title} (${media.year})"
                    }
                    Text(
                        text = "Výběr streamu: $headerTitle",
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    searchUpdate?.let { upd ->
                        Text(
                            text = "Query Normalizer (${upd.searchPlan.allQueries.size} variant dotazů) • " +
                                "Doplňky: ${upd.completedAddons}/${upd.totalAddons} • " +
                                "Nalezeno: ${upd.streams.size} streamů",
                            color = CinemaTextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
                KelpSecondaryButton(
                    text = "Zavřít",
                    leadingIcon = KelpIconType.CLOSE,
                    onClick = onDismiss
                )
            }

            // Filter Bar (Vše / 4K / 1080p / CZ+SK / HDR)
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Filtr:", color = CinemaTextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                listOf(
                    "ALL" to "Vše (${rawStreams.size})",
                    "4K" to "4K / 2160p",
                    "1080P" to "1080p",
                    "CZ" to "CZ / SK dabing a titulky",
                    "HDR" to "HDR / Dolby Vision"
                ).forEach { (key, label) ->
                    KelpSecondaryButton(
                        text = label,
                        selected = filterMode == key,
                        onClick = { filterMode = key }
                    )
                }
            }

            // Stream List with Colored Badges
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(filteredStreams, key = { it.id }) { stream ->
                    KelpStreamSelectRow(
                        stream = stream,
                        onSelect = {
                            controller.startPlayback(
                                summary = media,
                                stream = stream,
                                season = season,
                                episode = episode
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun KelpStreamSelectRow(
    stream: ResolvedStream,
    onSelect: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    Column(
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
            .clickable { onSelect() }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Top Row: Colored Badges + Play indicator with vector icon
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (stream.resolution.isNotBlank()) {
                    ColoredStreamBadge(
                        text = stream.resolution.uppercase(),
                        bgColor = Color(0xFF9C27B0).copy(alpha = 0.25f),
                        borderColor = Color(0xFFBA68C8),
                        textColor = Color(0xFFE1BEE7)
                    )
                }
                if (stream.language.isNotBlank()) {
                    ColoredStreamBadge(
                        text = stream.language.uppercase(),
                        bgColor = Color(0xFF2196F3).copy(alpha = 0.25f),
                        borderColor = Color(0xFF64B5F6),
                        textColor = Color(0xFFBBDEFB)
                    )
                }
                if (stream.quality.isNotBlank()) {
                    ColoredStreamBadge(
                        text = stream.quality,
                        bgColor = Color(0xFFFF9800).copy(alpha = 0.22f),
                        borderColor = Color(0xFFFFB74D),
                        textColor = Color(0xFFFFE0B2)
                    )
                }
                if (stream.codecs.isNotBlank()) {
                    ColoredStreamBadge(
                        text = stream.codecs,
                        bgColor = Color(0xFFFFB300).copy(alpha = 0.20f),
                        borderColor = Color(0xFFFFD54F),
                        textColor = Color(0xFFFFECB3)
                    )
                }
                if (stream.isMkv) {
                    ColoredStreamBadge(
                        text = "MKV",
                        bgColor = Color(0xFFE91E63).copy(alpha = 0.22f),
                        borderColor = Color(0xFFF06292),
                        textColor = Color(0xFFF8BBD0)
                    )
                }
                if (stream.sizeLabel.isNotBlank()) {
                    ColoredStreamBadge(
                        text = stream.sizeLabel,
                        bgColor = Color(0xFF4CAF50).copy(alpha = 0.22f),
                        borderColor = Color(0xFF81C784),
                        textColor = Color(0xFFC8E6C9)
                    )
                }
                ColoredStreamBadge(
                    text = stream.sourceAddonName,
                    bgColor = Color.White.copy(alpha = 0.1f),
                    borderColor = Color.White.copy(alpha = 0.25f),
                    textColor = Color.White.copy(alpha = 0.9f)
                )
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isFocused) Color.White else Color.White.copy(alpha = 0.12f))
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                KelpIcon(
                    icon = KelpIconType.PLAY,
                    color = if (isFocused) CinemaBlack else Color.White,
                    size = 13.dp
                )
                Text(
                    text = "Přehrát",
                    color = if (isFocused) CinemaBlack else Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Bottom Row: Full Filename
        Text(
            text = stream.title.replace('\n', ' '),
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ColoredStreamBadge(
    text: String,
    bgColor: Color,
    borderColor: Color,
    textColor: Color
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .border(1.dp, borderColor.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
