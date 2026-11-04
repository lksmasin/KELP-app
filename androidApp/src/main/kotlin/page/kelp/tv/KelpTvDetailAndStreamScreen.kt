package page.kelp.tv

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Glow
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.ktor.client.HttpClient
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.model.MediaType
import page.kelp.core.model.TvEpisode
import page.kelp.core.model.WatchedItem
import page.kelp.core.model.WatchedStatus
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import kotlin.math.roundToInt

enum class TvStreamFilter(val label: String) {
    ALL("Vše"),
    UHD_4K("4K UHD"),
    FHD_1080P("1080p"),
    CZ_SK("CZ / SK"),
    HDR("HDR / DV")
}

/**
 * Standalone Native Android TV 10-Foot Content Detail Screen.
 * Uses `androidx.tv.material3` widgets for D-pad focus navigation across action buttons,
 * season chips, episode cards, and recommendation rails.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvMediaDetailScreen(
    controller: KelpAppController
) {
    val detail by controller.detailState.collectAsState()
    val watchedItems by controller.storage.watchedItems.collectAsState()
    val currentDetail = detail ?: return
    val summary = currentDetail.summary
    val isTvShow = summary.type == MediaType.SERIES

    val watchedMap = remember(watchedItems) { watchedItems.associateBy { it.id } }
    val movieWatchedItem = summary.tmdbId?.let { watchedMap[WatchedItem.movieId(it)] }
    val matchPct = ((summary.voteAverage.takeIf { it > 0.0 } ?: 8.2) * 10).roundToInt().coerceIn(60, 99)

    val castNames = remember(currentDetail.movieDetail, currentDetail.tvDetail) {
        (currentDetail.movieDetail?.cast ?: currentDetail.tvDetail?.cast ?: emptyList())
            .take(5)
            .map { it.name }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(TvPalette.Background),
        contentPadding = PaddingValues(horizontal = 40.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        // 1. Hero Detail Header with Poster + Backdrop + Action Buttons
        item(key = "tv_detail_header") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(TvPalette.Surface)
                    .border(1.dp, TvPalette.CardBorder, RoundedCornerShape(20.dp))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.65f)
                        .height(340.dp)
                        .align(Alignment.TopEnd)
                ) {
                    TvAsyncPoster(
                        url = summary.backdropUrl ?: summary.posterUrl,
                        titleFallback = summary.title,
                        httpClient = controller.httpClient,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                        .background(
                            Brush.horizontalGradient(
                                0.0f to Color(0xFF0B0B12),
                                0.48f to Color(0xF50B0B12),
                                0.78f to Color(0xAA0B0B12),
                                1.0f to Color(0x330B0B12)
                            )
                        )
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(28.dp),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(184.dp)
                            .height(276.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.5.dp, TvPalette.CardBorder, RoundedCornerShape(14.dp))
                    ) {
                        TvAsyncPoster(
                            url = summary.posterUrl,
                            titleFallback = summary.title,
                            httpClient = controller.httpClient,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TvSecondaryButton(
                                text = "Zpět",
                                iconType = KelpIconType.ARROW_LEFT,
                                onClick = { controller.closeMediaDetail() }
                            )
                            Text(
                                text = "$matchPct% Shoda",
                                color = TvPalette.MatchGreen,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            if (summary.year.isNotBlank()) {
                                Text(
                                    text = summary.year,
                                    color = TvPalette.TextSecondary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            TvSpecPill("4K UHD", TvPalette.Gold4K)
                            TvSpecPill("HDR", TvPalette.CyanHdr)
                            TvSpecPill("5.1 / Atmos", TvPalette.TextSecondary)
                        }

                        Text(
                            text = summary.title,
                            color = Color.White,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        if (summary.genres.isNotEmpty()) {
                            Text(
                                text = summary.genres.joinToString(" • "),
                                color = TvPalette.CrimsonBright,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Text(
                            text = summary.overview.ifBlank { "Popis titulu není k dispozici." },
                            color = TvPalette.TextSecondary,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )

                        if (castNames.isNotEmpty()) {
                            Text(
                                text = "Hrají: " + castNames.joinToString(", "),
                                color = TvPalette.TextMuted,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(Modifier.height(4.dp))

                        // Native Android TV Action Bar
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (isTvShow) {
                                val firstEpNum = currentDetail.episodes.firstOrNull()?.episodeNumber ?: 1
                                TvActionButton(
                                    text = "Přehrát S${currentDetail.selectedSeason.toString().padStart(2, '0')}E${firstEpNum.toString().padStart(2, '0')}",
                                    iconType = KelpIconType.PLAY,
                                    onClick = {
                                        controller.openStreamSelectModal(
                                            season = currentDetail.selectedSeason,
                                            episode = firstEpNum
                                        )
                                    }
                                )
                                TvSecondaryButton(
                                    text = "Označit epizodu jako zhlédnutou",
                                    iconType = KelpIconType.CHECK,
                                    isHighlighted = currentDetail.isWatched,
                                    onClick = {
                                        controller.toggleWatchedState(
                                            summary = summary,
                                            season = currentDetail.selectedSeason,
                                            episode = firstEpNum
                                        )
                                    }
                                )
                            } else {
                                val resumeSec = movieWatchedItem?.watchedDurationSeconds ?: 0
                                val isResumable = movieWatchedItem?.status == WatchedStatus.IN_PROGRESS && resumeSec > 60
                                TvActionButton(
                                    text = if (isResumable) "Pokračovat (${resumeSec / 60} min)" else "Přehrát film",
                                    iconType = KelpIconType.PLAY,
                                    onClick = { controller.openStreamSelectModal() }
                                )
                                TvSecondaryButton(
                                    text = if (currentDetail.isWatched) "Zhlédnuto" else "Označit jako zhlédnuté",
                                    iconType = KelpIconType.CHECK,
                                    isHighlighted = currentDetail.isWatched,
                                    onClick = { controller.toggleWatchedState(summary) }
                                )
                            }

                            TvSecondaryButton(
                                text = if (currentDetail.isInWatchlist) "Ve Watchlistu" else "Do Watchlistu",
                                iconType = if (currentDetail.isInWatchlist) KelpIconType.CHECK else KelpIconType.PLUS,
                                isHighlighted = currentDetail.isInWatchlist,
                                onClick = { controller.toggleWatchlist(summary) }
                            )
                        }
                    }
                }
            }
        }

        // 2. TV Show Seasons & Episodes (10-Foot D-Pad List)
        if (isTvShow) {
            val seasons = currentDetail.tvDetail?.seasons?.filter { it.seasonNumber > 0 }
                .orEmpty()

            if (seasons.isNotEmpty()) {
                item(key = "tv_season_selector") {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(
                            text = "Série a epizody",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(
                                items = seasons,
                                key = { "tv_season_chip_${it.seasonNumber}" }
                            ) { season ->
                                TvFilterChipWidget(
                                    label = season.name.ifBlank { "Série ${season.seasonNumber}" },
                                    selected = season.seasonNumber == currentDetail.selectedSeason,
                                    onClick = { controller.selectSeasonInDetail(season.seasonNumber) }
                                )
                            }
                        }
                    }
                }
            }

            items(
                items = currentDetail.episodes,
                key = { "tv_ep_${currentDetail.selectedSeason}_${it.episodeNumber}" }
            ) { ep ->
                val tmdbId = summary.tmdbId ?: summary.id.hashCode()
                val epId = WatchedItem.episodeId(tmdbId, currentDetail.selectedSeason, ep.episodeNumber)
                val epWatched = watchedMap[epId]
                TvEpisodeRowCard(
                    seasonNumber = currentDetail.selectedSeason,
                    episode = ep,
                    watchedItem = epWatched,
                    httpClient = controller.httpClient,
                    onClick = {
                        controller.openStreamSelectModal(
                            season = currentDetail.selectedSeason,
                            episode = ep.episodeNumber
                        )
                    }
                )
            }
        }

        // 3. Similar & Recommended Titles
        if (currentDetail.recommendations.isNotEmpty()) {
            item(key = "tv_recommendations_rail") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Podobné a doporučené tituly",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        items(
                            items = currentDetail.recommendations,
                            key = { "tv_rec_${it.id}" }
                        ) { rec ->
                            TvPosterCard(
                                item = rec,
                                httpClient = controller.httpClient,
                                onClick = { controller.openMediaDetail(rec) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvEpisodeRowCard(
    seasonNumber: Int,
    episode: TvEpisode,
    watchedItem: WatchedItem?,
    httpClient: HttpClient,
    onClick: () -> Unit
) {
    val sCode = "S${seasonNumber.toString().padStart(2, '0')}E${episode.episodeNumber.toString().padStart(2, '0')}"
    val isWatched = watchedItem?.status == WatchedStatus.WATCHED
    val progress = watchedItem?.progress ?: 0.0

    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = TvPalette.Surface,
            focusedContainerColor = TvPalette.SurfaceFocused
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, TvPalette.CardBorder), shape = RoundedCornerShape(14.dp)),
            focusedBorder = Border(BorderStroke(2.5.dp, TvPalette.Crimson), shape = RoundedCornerShape(14.dp))
        ),
        glow = ClickableSurfaceDefaults.glow(
            focusedGlow = Glow(
                elevationColor = TvPalette.Crimson.copy(alpha = 0.4f),
                elevation = 14.dp
            )
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(148.dp)
                    .height(84.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(TvPalette.SurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                TvAsyncPoster(
                    url = episode.fullStillUrl,
                    titleFallback = sCode,
                    httpClient = httpClient,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xD908080C))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = sCode,
                        color = TvPalette.CrimsonBright,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black
                    )
                }
                if (progress > 0.0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(4.dp)
                            .background(Color.White.copy(alpha = 0.25f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(progress.toFloat().coerceIn(0.05f, 1f))
                                .background(TvPalette.Crimson)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "${episode.episodeNumber}. ${episode.name}",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isWatched) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(TvPalette.MatchGreen.copy(alpha = 0.2f))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "ZHLÉDNUTO",
                                color = TvPalette.MatchGreen,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                Text(
                    text = episode.overview.ifBlank { "Epizoda seriálu připravená k vyhledání streamů." },
                    color = TvPalette.TextSecondary,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                episode.runtime?.let { mins ->
                    Text(
                        text = "$mins min",
                        color = TvPalette.TextMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(TvPalette.Crimson),
                    contentAlignment = Alignment.Center
                ) {
                    KelpIcon(icon = KelpIconType.PLAY, color = Color.White, size = 16.dp)
                }
            }
        }
    }
}

/**
 * Standalone Native Android TV 10-Foot Stream Selection Overlay.
 * Displays real-time stream results from KELP Declarative JSON Addons, Stremio v3 Addons,
 * WebDAV, and Local folders with D-pad filter chips and technical badges.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvStreamPickerOverlay(
    controller: KelpAppController
) {
    val detail by controller.detailState.collectAsState()
    val streamUpdate by controller.streamSearchState.collectAsState()
    val currentDetail = detail ?: return
    if (!currentDetail.showStreamSelectDialog) return

    var activeFilter by remember { mutableStateOf(TvStreamFilter.ALL) }
    val allStreams = streamUpdate?.streams ?: emptyList()
    val isLoading = streamUpdate == null || streamUpdate?.isFinished == false

    val filteredStreams = remember(allStreams, activeFilter) {
        when (activeFilter) {
            TvStreamFilter.ALL -> allStreams
            TvStreamFilter.UHD_4K -> allStreams.filter {
                val t = "${it.title} ${it.resolution} ${it.quality}"
                t.contains("4K", ignoreCase = true) || t.contains("2160", ignoreCase = true)
            }
            TvStreamFilter.FHD_1080P -> allStreams.filter {
                val t = "${it.title} ${it.resolution} ${it.quality}"
                t.contains("1080", ignoreCase = true) || t.contains("FHD", ignoreCase = true)
            }
            TvStreamFilter.CZ_SK -> allStreams.filter {
                val t = "${it.title} ${it.language}"
                t.contains("CZ", ignoreCase = true) || t.contains("SK", ignoreCase = true) || t.contains("CS", ignoreCase = true)
            }
            TvStreamFilter.HDR -> allStreams.filter {
                val t = "${it.title} ${it.codecs} ${it.quality}"
                t.contains("HDR", ignoreCase = true) || t.contains("DV", ignoreCase = true) || t.contains("Dolby Vision", ignoreCase = true)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xEB050508))
            .padding(horizontal = 64.dp, vertical = 36.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(22.dp))
                .background(TvPalette.Surface)
                .border(1.5.dp, TvPalette.Crimson.copy(alpha = 0.55f), RoundedCornerShape(22.dp))
                .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(TvPalette.Crimson)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "VÝBĚR STREAMU",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                        Text(
                            text = if (isLoading) "Prohledávám aktivní doplňky..." else "Nalezeno ${filteredStreams.size} zdrojů",
                            color = TvPalette.MatchGreen,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = currentDetail.summary.title,
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (currentDetail.summary.type == MediaType.SERIES) {
                        Text(
                            text = "S${currentDetail.selectedSeason.toString().padStart(2, '0')}E${currentDetail.selectedEpisode.toString().padStart(2, '0')}",
                            color = TvPalette.TextSecondary,
                            fontSize = 13.sp
                        )
                    }
                }

                TvSecondaryButton(
                    text = "Zavřít (ZPĚT)",
                    iconType = KelpIconType.CLOSE,
                    onClick = { controller.closeStreamSelectModal() }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvStreamFilter.entries.forEach { filter ->
                        TvFilterChipWidget(
                            label = filter.label,
                            selected = activeFilter == filter,
                            onClick = { activeFilter = filter }
                        )
                    }
                }

                val variants = streamUpdate?.searchPlan?.allQueries ?: emptyList()
                if (variants.isNotEmpty()) {
                    Text(
                        text = "Dotazy: ${variants.take(3).joinToString(" | ")}",
                        color = TvPalette.TextMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (filteredStreams.isEmpty() && !isLoading) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        KelpIcon(icon = KelpIconType.EXTENSION_ADDON, color = TvPalette.TextMuted, size = 36.dp)
                        Text(
                            text = "Žádné streamy neodpovídají zvolenému filtru nebo nejsou nakonfigurovány doplňky.",
                            color = TvPalette.TextSecondary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Přejděte do Nastavení -> Doplňky a přidejte nebo přihlaste svůj KELP JSON či Stremio doplněk.",
                            color = TvPalette.TextMuted,
                            fontSize = 13.sp
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(
                        items = filteredStreams,
                        key = { "tv_stream_${it.id}_${it.url}" }
                    ) { stream ->
                        TvStreamCandidateRow(
                            stream = stream,
                            onSelect = {
                                controller.startPlayback(
                                    summary = currentDetail.summary,
                                    stream = stream,
                                    season = currentDetail.selectedSeason,
                                    episode = currentDetail.selectedEpisode
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvStreamCandidateRow(
    stream: ResolvedStream,
    onSelect: () -> Unit
) {
    val combined = "${stream.title} ${stream.resolution} ${stream.quality} ${stream.codecs} ${stream.language}"
    val is4K = combined.contains("4K", ignoreCase = true) || combined.contains("2160", ignoreCase = true)
    val is1080p = !is4K && (combined.contains("1080", ignoreCase = true) || combined.contains("FHD", ignoreCase = true))
    val isHdr = combined.contains("HDR", ignoreCase = true) || combined.contains("DV", ignoreCase = true)
    val isHevc = combined.contains("HEVC", ignoreCase = true) || combined.contains("x265", ignoreCase = true) || combined.contains("H.265", ignoreCase = true)
    val isCz = combined.contains("CZ", ignoreCase = true) || combined.contains("SK", ignoreCase = true) || combined.contains("CS", ignoreCase = true)

    Surface(
        onClick = onSelect,
        modifier = Modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = TvPalette.SurfaceElevated,
            focusedContainerColor = TvPalette.SurfaceFocused
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, TvPalette.CardBorder), shape = RoundedCornerShape(14.dp)),
            focusedBorder = Border(BorderStroke(2.5.dp, TvPalette.Crimson), shape = RoundedCornerShape(14.dp))
        ),
        glow = ClickableSurfaceDefaults.glow(
            focusedGlow = Glow(
                elevationColor = TvPalette.Crimson.copy(alpha = 0.45f),
                elevation = 16.dp
            )
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(72.dp)
                    .height(46.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        when {
                            is4K -> TvPalette.Gold4K.copy(alpha = 0.2f)
                            is1080p -> TvPalette.CyanHdr.copy(alpha = 0.2f)
                            else -> TvPalette.Surface
                        }
                    )
                    .border(
                        1.5.dp,
                        when {
                            is4K -> TvPalette.Gold4K
                            is1080p -> TvPalette.CyanHdr
                            else -> TvPalette.CardBorder
                        },
                        RoundedCornerShape(10.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = when {
                        is4K -> "4K UHD"
                        is1080p -> "1080p"
                        else -> stream.resolution.ifBlank { "720p+" }
                    },
                    color = when {
                        is4K -> TvPalette.Gold4K
                        is1080p -> TvPalette.CyanHdr
                        else -> Color.White
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Black
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = stream.title,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(TvPalette.Crimson.copy(alpha = 0.22f))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = stream.sourceAddonName,
                            color = TvPalette.CrimsonBright,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (isCz) {
                        TvSpecPill("CZ / SK", TvPalette.MatchGreen)
                    }
                    if (isHdr) {
                        TvSpecPill("HDR / DV", TvPalette.CyanHdr)
                    }
                    if (isHevc) {
                        TvSpecPill("HEVC", TvPalette.Gold4K)
                    }
                    if (stream.sizeLabel.isNotBlank()) {
                        Text(
                            text = stream.sizeLabel,
                            color = TvPalette.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "OK Přehrát",
                    color = TvPalette.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(TvPalette.Crimson),
                    contentAlignment = Alignment.Center
                ) {
                    KelpIcon(icon = KelpIconType.PLAY, color = Color.White, size = 16.dp)
                }
            }
        }
    }
}
