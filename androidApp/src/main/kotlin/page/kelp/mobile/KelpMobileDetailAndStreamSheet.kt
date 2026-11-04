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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import page.kelp.core.model.MediaType
import page.kelp.core.model.WatchedItem
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import kotlin.math.roundToInt

private enum class MobileStreamFilter(val label: String) {
    ALL("Vše"),
    UHD_4K("4K UHD"),
    FHD_1080P("1080p"),
    CZ_SK("CZ / SK"),
    HDR("HDR / DV")
}

/**
 * Native Android Mobile/Tablet Content Detail Screen using Material 3 (`Button`, `OutlinedButton`,
 * `ScrollableTabRow`, `OutlinedCard`, `LinearProgressIndicator`).
 */
@Composable
fun MobileMediaDetailScreen(
    controller: KelpAppController
) {
    val detail by controller.detailState.collectAsState()
    val watchedItems by controller.storage.watchedItems.collectAsState()
    val currentDetail = detail ?: return
    val summary = currentDetail.summary
    val isTvShow = summary.type == MediaType.SERIES

    val watchedMap = remember(watchedItems) { watchedItems.associateBy { it.id } }
    val matchPct = ((summary.voteAverage.takeIf { it > 0.0 } ?: 8.2) * 10).roundToInt().coerceIn(60, 99)

    val castNames = remember(currentDetail.movieDetail, currentDetail.tvDetail) {
        (currentDetail.movieDetail?.cast ?: currentDetail.tvDetail?.cast ?: emptyList())
            .take(6)
            .map { it.name }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MobilePalette.Background),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        // 1. Backdrop Header with Floating Back Button
        item(key = "mob_det_backdrop") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp)
            ) {
                MobileAsyncPoster(
                    url = summary.backdropUrl ?: summary.posterUrl,
                    titleFallback = summary.title,
                    httpClient = controller.httpClient,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color(0x660B0B0E),
                                0.55f to Color(0x440B0B0E),
                                1.0f to MobilePalette.Background
                            )
                        )
                )
                FilledTonalIconButton(
                    onClick = { controller.closeMediaDetail() },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(14.dp)
                ) {
                    KelpIcon(icon = KelpIconType.ARROW_LEFT, color = Color.White, size = 18.dp)
                }
            }
        }

        // 2. Title, Metadata & Full-Width Material 3 Action Buttons
        item(key = "mob_det_meta") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = summary.title,
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Black
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "$matchPct% Shoda",
                        color = MobilePalette.MatchGreen,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    if (summary.year.isNotBlank()) {
                        Text(
                            text = summary.year,
                            color = MobilePalette.TextSecondary,
                            fontSize = 13.sp
                        )
                    }
                    Text(
                        text = "4K • HDR • 5.1",
                        color = MobilePalette.Gold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Full-width Material 3 Primary Play Button
                val firstEpNum = currentDetail.episodes.firstOrNull()?.episodeNumber ?: 1
                Button(
                    onClick = {
                        controller.openStreamSelectModal(
                            season = currentDetail.selectedSeason,
                            episode = firstEpNum
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MobilePalette.Crimson),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    KelpIcon(icon = KelpIconType.PLAY, color = Color.White, size = 18.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isTvShow) {
                            "Přehrát S${currentDetail.selectedSeason.toString().padStart(2, '0')}E${firstEpNum.toString().padStart(2, '0')}"
                        } else {
                            "Přehrát film"
                        },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Secondary Outlined Buttons Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            controller.toggleWatchedState(
                                summary = summary,
                                season = currentDetail.selectedSeason,
                                episode = firstEpNum
                            )
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        KelpIcon(icon = KelpIconType.CHECK, color = Color.White, size = 16.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (currentDetail.isWatched) "Zhlédnuto" else "Označit",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    OutlinedButton(
                        onClick = { controller.toggleWatchlist(summary) },
                        modifier = Modifier.weight(1f)
                    ) {
                        KelpIcon(
                            icon = if (currentDetail.isInWatchlist) KelpIconType.CHECK else KelpIconType.PLUS,
                            color = Color.White,
                            size = 16.dp
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (currentDetail.isInWatchlist) "Ve Watchlistu" else "Watchlist",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Text(
                    text = summary.overview.ifBlank { "Popis titulu není k dispozici." },
                    color = MobilePalette.TextSecondary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )

                if (castNames.isNotEmpty()) {
                    Text(
                        text = "Hrají: " + castNames.joinToString(", "),
                        color = MobilePalette.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }

        // 3. Seasons & Episodes for TV Shows
        if (isTvShow) {
            val seasons = currentDetail.tvDetail?.seasons?.filter { it.seasonNumber > 0 }.orEmpty()
            val selectedSeasonIdx = seasons.indexOfFirst { it.seasonNumber == currentDetail.selectedSeason }.coerceAtLeast(0)

            item(key = "mob_det_seasons") {
                Spacer(Modifier.height(14.dp))
                if (seasons.isNotEmpty()) {
                    ScrollableTabRow(
                        selectedTabIndex = selectedSeasonIdx,
                        containerColor = MobilePalette.Background,
                        contentColor = Color.White,
                        edgePadding = 16.dp
                    ) {
                        seasons.forEachIndexed { idx, season ->
                            Tab(
                                selected = idx == selectedSeasonIdx,
                                onClick = { controller.selectSeasonInDetail(season.seasonNumber) },
                                text = {
                                    Text(
                                        text = season.name.ifBlank { "Série ${season.seasonNumber}" },
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            )
                        }
                    }
                }
            }

            items(
                items = currentDetail.episodes,
                key = { "mob_ep_${currentDetail.selectedSeason}_${it.episodeNumber}" }
            ) { ep ->
                val tmdbId = summary.tmdbId ?: summary.id.hashCode()
                val epId = WatchedItem.episodeId(tmdbId, currentDetail.selectedSeason, ep.episodeNumber)
                val epWatched = watchedMap[epId]
                OutlinedCard(
                    onClick = {
                        controller.openStreamSelectModal(
                            season = currentDetail.selectedSeason,
                            episode = ep.episodeNumber
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 5.dp),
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
                            Text(
                                text = "${ep.episodeNumber}. ${ep.name}",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            KelpIcon(icon = KelpIconType.PLAY, color = MobilePalette.Crimson, size = 18.dp)
                        }
                        if (ep.overview.isNotBlank()) {
                            Text(
                                text = ep.overview,
                                color = MobilePalette.TextSecondary,
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if ((epWatched?.progress ?: 0.0) > 0.0) {
                            LinearProgressIndicator(
                                progress = { (epWatched?.progress ?: 0.0).toFloat().coerceIn(0.05f, 1f) },
                                color = MobilePalette.Crimson,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                            )
                        }
                    }
                }
            }
        }

        // 4. Recommendations Rail
        if (currentDetail.recommendations.isNotEmpty()) {
            item(key = "mob_det_recs") {
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "Podobné tituly",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(
                        items = currentDetail.recommendations,
                        key = { "mob_rec_${it.id}" }
                    ) { rec ->
                        MobilePosterCard(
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

/**
 * Native Material 3 `ModalBottomSheet` for Stream Selection on Android Mobile/Tablet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileStreamPickerBottomSheet(
    controller: KelpAppController
) {
    val detail by controller.detailState.collectAsState()
    val streamUpdate by controller.streamSearchState.collectAsState()
    val currentDetail = detail ?: return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var activeFilter by remember { mutableStateOf(MobileStreamFilter.ALL) }
    val allStreams = streamUpdate?.streams ?: emptyList()
    val isLoading = streamUpdate == null || streamUpdate?.isFinished == false

    val filtered = remember(allStreams, activeFilter) {
        when (activeFilter) {
            MobileStreamFilter.ALL -> allStreams
            MobileStreamFilter.UHD_4K -> allStreams.filter {
                val t = "${it.title} ${it.resolution} ${it.quality}"
                t.contains("4K", ignoreCase = true) || t.contains("2160", ignoreCase = true)
            }
            MobileStreamFilter.FHD_1080P -> allStreams.filter {
                val t = "${it.title} ${it.resolution} ${it.quality}"
                t.contains("1080", ignoreCase = true) || t.contains("FHD", ignoreCase = true)
            }
            MobileStreamFilter.CZ_SK -> allStreams.filter {
                val t = "${it.title} ${it.language}"
                t.contains("CZ", ignoreCase = true) || t.contains("SK", ignoreCase = true) || t.contains("CS", ignoreCase = true)
            }
            MobileStreamFilter.HDR -> allStreams.filter {
                val t = "${it.title} ${it.codecs} ${it.quality}"
                t.contains("HDR", ignoreCase = true) || t.contains("DV", ignoreCase = true)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { controller.closeStreamSelectModal() },
        sheetState = sheetState,
        containerColor = MobilePalette.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = currentDetail.summary.title,
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (currentDetail.summary.type == MediaType.SERIES) {
                Text(
                    text = "S${currentDetail.selectedSeason.toString().padStart(2, '0')}E${currentDetail.selectedEpisode.toString().padStart(2, '0')}",
                    color = MobilePalette.TextSecondary,
                    fontSize = 13.sp
                )
            }

            if (isLoading) {
                LinearProgressIndicator(
                    color = MobilePalette.Crimson,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(
                    items = MobileStreamFilter.entries,
                    key = { "mob_sf_${it.name}" }
                ) { filter ->
                    FilterChip(
                        selected = activeFilter == filter,
                        onClick = { activeFilter = filter },
                        label = { Text(filter.label) }
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(
                    items = filtered,
                    key = { "mob_str_${it.id}_${it.url}" }
                ) { stream ->
                    OutlinedCard(
                        onClick = {
                            controller.startPlayback(
                                summary = currentDetail.summary,
                                stream = stream,
                                season = currentDetail.selectedSeason,
                                episode = currentDetail.selectedEpisode
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.outlinedCardColors(containerColor = MobilePalette.SurfaceVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = stream.title,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${stream.sourceAddonName} • ${stream.resolution} • ${stream.sizeLabel}",
                                    color = MobilePalette.TextSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            KelpIcon(icon = KelpIconType.PLAY, color = MobilePalette.Crimson, size = 20.dp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
