package page.kelp.mobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.OfflineDownloadItem
import page.kelp.core.model.OfflineDownloadStatus
import page.kelp.core.model.TvEpisode
import page.kelp.core.model.WatchedItem
import page.kelp.core.model.WatchedStatus
import page.kelp.core.model.WatchedType
import page.kelp.core.search.MediaTagParser
import page.kelp.core.search.StreamProcessor
import page.kelp.core.search.StreamQuickFilter
import page.kelp.core.search.StreamSortMode
import page.kelp.core.sync.SyncPeerInfo
import page.kelp.core.sync.SyncPlatformKind
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpAsyncImage
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import page.kelp.ui.StreamPickerMode
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MobileMediaDetailScreen(
    controller: KelpAppController
) {
    val s = LocalKelpStrings.current
    val detailState by controller.detailState.collectAsState()
    val watchedItems by controller.storage.watchedItems.collectAsState()
    val mediaLists by controller.mediaLists.collectAsState()
    val offlineDownloads by controller.offlineDownloads.collectAsState()
    val offlineLiveProgress by controller.offlineLiveProgress.collectAsState()
    val syncPeers by controller.syncPeers.collectAsState()
    val libraryToast by controller.libraryStatusMessage.collectAsState()

    val detail = detailState ?: return
    val summary = detail.summary
    val tmdbId = summary.tmdbId ?: summary.id.hashCode()

    var synopsisExpanded by remember(summary.id) { mutableStateOf(false) }
    var showCollectionSheet by remember { mutableStateOf(false) }
    var showNewCollectionSheet by remember { mutableStateOf(false) }
    var showBatchSeasonSheet by remember { mutableStateOf(false) }
    var showCastToTvSheet by remember { mutableStateOf(false) }
    var activeEpisodeActionSheet by remember { mutableStateOf<TvEpisode?>(null) }
    var localToast by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(libraryToast) {
        if (libraryToast != null) {
            localToast = libraryToast
            delay(2800L)
            controller.clearLibraryStatusMessage()
        }
    }
    LaunchedEffect(localToast) {
        if (localToast != null) {
            delay(2800L)
            localToast = null
        }
    }

    val onlineLanPeers = remember(syncPeers) {
        syncPeers.filter { !it.lastHost.isNullOrBlank() && it.lastPort > 0 && it.platform != SyncPlatformKind.ANDROID_MOBILE }
    }

    val movieOfflineItem = remember(offlineDownloads, summary.id) {
        if (summary.type == MediaType.MOVIE) {
            offlineDownloads.firstOrNull { it.mediaType == MediaType.MOVIE && it.tmdbId == tmdbId }
        } else null
    }
    val movieWatched = remember(watchedItems, tmdbId, summary.type) {
        if (summary.type == MediaType.MOVIE) {
            watchedItems.firstOrNull { it.id == WatchedItem.movieId(tmdbId) }
        } else null
    }

    val primaryCtaLabel = remember(summary, movieOfflineItem, movieWatched, detail.selectedSeason, detail.selectedEpisode, s) {
        if (summary.type == MediaType.MOVIE) {
            when {
                movieOfflineItem?.isCompleted == true -> s.detailPlayOffline
                movieWatched?.isResumable == true -> s.detailResumeFrom(formatPlayerTime(movieWatched.watchedDurationSeconds ?: 0))
                movieWatched?.status == WatchedStatus.WATCHED -> s.detailPlayAgain
                else -> s.detailPlayMovie
            }
        } else {
            val tag = "S${detail.selectedSeason.toString().padStart(2, '0')}E${detail.selectedEpisode.toString().padStart(2, '0')}"
            s.detailPlayEpisode(tag)
        }
    }

    val validSeasons = remember(detail.tvDetail) {
        detail.tvDetail?.seasons?.filter { it.seasonNumber > 0 }.orEmpty()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MobilePalette.Background)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 40.dp)
        ) {
            // 1. Top Backdrop Header with Back button and Clear Art
            item(key = "detail_hero_${summary.id}") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 10.5f)
                        .background(MobilePalette.Surface)
                ) {
                    KelpAsyncImage(
                        url = summary.backdropUrl ?: summary.posterUrl,
                        contentDescription = summary.title,
                        httpClient = controller.httpClient,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0.0f to Color.Black.copy(alpha = 0.58f),
                                    0.35f to Color.Transparent,
                                    0.75f to Color.Black.copy(alpha = 0.78f),
                                    1.0f to Color.Black
                                )
                            )
                    )

                    // Top floating back button
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.65f))
                                .border(1.dp, Color.White.copy(alpha = 0.20f), CircleShape)
                                .clickable { controller.closeMediaDetail() },
                            contentAlignment = Alignment.Center
                        ) {
                            KelpIcon(icon = KelpIconType.ARROW_LEFT, color = Color.White, size = 18.dp)
                        }

                        if (onlineLanPeers.isNotEmpty()) {
                            Surface(
                                onClick = { showCastToTvSheet = true },
                                color = Color.Black.copy(alpha = 0.65f),
                                contentColor = Color.White,
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    KelpIcon(icon = KelpIconType.CAST, color = Color.White, size = 15.dp)
                                    Text(s.detailSendToTv, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }

                    // Bottom Clear Art or Title
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        if (!detail.clearLogoUrl.isNullOrBlank()) {
                            KelpAsyncImage(
                                url = detail.clearLogoUrl,
                                contentDescription = summary.title,
                                httpClient = controller.httpClient,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .widthIn(max = 260.dp)
                                    .heightIn(max = 72.dp),
                                fallbackContent = {
                                    Text(
                                        text = summary.title,
                                        color = Color.White,
                                        fontSize = 26.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        } else {
                            Text(
                                text = summary.title,
                                color = Color.White,
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // 2. Metadata, Primary CTA, Action Row & Synopsis
            item(key = "detail_meta_and_actions") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val metaLine = buildList {
                        if (summary.genres.isNotEmpty()) add(summary.genres.take(2).joinToString(", "))
                        if (summary.year.isNotBlank()) add(summary.year)
                        if (summary.type == MediaType.MOVIE) {
                            formatDurationMinutesCz(detail.movieDetail?.runtime, s)?.let { add(it) }
                        } else if (validSeasons.isNotEmpty()) {
                            add(formatSeasonsCz(validSeasons.size, s))
                        }
                        if (summary.voteAverage > 0.0) add(s.ratingPercent((summary.voteAverage * 10.0).roundToInt()))
                        if (movieOfflineItem?.isCompleted == true) add("${s.mediaOffline} • ${movieOfflineItem.sizeLabel}")
                    }.joinToString("  •  ")

                    if (metaLine.isNotBlank()) {
                        Text(
                            text = metaLine,
                            color = MobilePalette.TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    // Primary full-width CTA button
                    MobilePrimaryButton(
                        text = primaryCtaLabel,
                        icon = KelpIconType.PLAY,
                        onClick = {
                            if (summary.type == MediaType.MOVIE) {
                                controller.playOfflineOrOpenPicker(summary)
                            } else {
                                controller.playOfflineOrOpenPicker(summary, detail.selectedSeason, detail.selectedEpisode)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Compact horizontal action icons row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val inCount = detail.inCollectionIds.size
                        MobileDetailCompactAction(
                            icon = if (inCount > 0) KelpIconType.CHECK else KelpIconType.COLLECTION,
                            label = if (inCount > 0) s.detailInCollections(inCount) else s.librarySectionCollections,
                            onClick = { showCollectionSheet = true },
                            modifier = Modifier.weight(1f)
                        )

                        if (summary.type == MediaType.MOVIE) {
                            val offlineLabel = when {
                                movieOfflineItem?.isCompleted == true -> s.detailDeleteOffline
                                movieOfflineItem?.isActive == true -> s.offlinePause
                                movieOfflineItem?.status == OfflineDownloadStatus.PAUSED -> s.commonContinue
                                else -> s.mediaOffline
                            }
                            MobileDetailCompactAction(
                                icon = if (movieOfflineItem?.isCompleted == true) KelpIconType.OFFLINE_CHECK else KelpIconType.DOWNLOAD,
                                label = offlineLabel,
                                onClick = {
                                    when {
                                        movieOfflineItem?.isCompleted == true -> {
                                            controller.offlineManager.cancelAndDeleteDownload(movieOfflineItem.id)
                                            localToast = s.detailOfflineCopyDeletedToast
                                        }
                                        movieOfflineItem?.isActive == true -> {
                                            controller.offlineManager.pauseDownload(movieOfflineItem.id)
                                        }
                                        movieOfflineItem?.status == OfflineDownloadStatus.PAUSED -> {
                                            controller.offlineManager.resumeDownload(movieOfflineItem.id)
                                        }
                                        else -> {
                                            controller.openDownloadPickerForCurrentDetail()
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )

                            MobileDetailCompactAction(
                                icon = KelpIconType.EYE,
                                label = if (detail.isWatched) s.mediaWatched else s.detailMarkWatchedShort,
                                onClick = { controller.toggleWatchedState(summary) },
                                modifier = Modifier.weight(1f)
                            )

                            if (movieOfflineItem?.isCompleted == true) {
                                MobileDetailCompactAction(
                                    icon = KelpIconType.LINK,
                                    label = s.detailOtherSources,
                                    onClick = {
                                        controller.openStreamSelectModal(
                                            mode = StreamPickerMode.PLAY,
                                            forceManualPicker = true
                                        )
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        } else {
                            MobileDetailCompactAction(
                                icon = KelpIconType.DOWNLOAD,
                                label = s.detailDownloadSeasonShort,
                                onClick = { showBatchSeasonSheet = true },
                                modifier = Modifier.weight(1f)
                            )
                            MobileDetailCompactAction(
                                icon = KelpIconType.EYE,
                                label = s.detailMarkSeason,
                                onClick = {
                                    controller.toggleSeasonWatchedByNumber(detail.selectedSeason, markAsWatched = true)
                                    localToast = s.detailSeasonMarkedWatchedToast(detail.selectedSeason)
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Active movie download progress bar if downloading
                    if (movieOfflineItem != null && movieOfflineItem.isActive) {
                        val live = offlineLiveProgress[movieOfflineItem.id]
                        val frac = live?.fraction ?: movieOfflineItem.progressFraction
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MobilePalette.Card)
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = s.detailDownloadingOfflineProgress((frac * 100f).roundToInt()),
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = live?.speedLabel.orEmpty(),
                                    color = MobilePalette.TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                            LinearProgressIndicator(
                                progress = { frac },
                                color = Color.White,
                                trackColor = Color.White.copy(alpha = 0.16f),
                                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50))
                            )
                        }
                    }

                    // Expandable synopsis
                    val overview = detail.movieDetail?.overview?.takeIf { it.isNotBlank() }
                        ?: detail.tvDetail?.overview?.takeIf { it.isNotBlank() }
                        ?: summary.overview
                    if (overview.isNotBlank()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { synopsisExpanded = !synopsisExpanded },
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = overview,
                                color = Color.White.copy(alpha = 0.80f),
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                maxLines = if (synopsisExpanded) 20 else 3,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (synopsisExpanded) s.commonHide else s.detailShowFullOverview,
                                color = MobilePalette.TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // 3. Series Seasons & Episodes (inline, zero extra step needed on mobile!)
            if (summary.type == MediaType.SERIES) {
                item(key = "detail_season_selector") {
                    Column(
                        modifier = Modifier.padding(top = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = s.detailEpisodes,
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                            if (detail.isLoading) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        if (validSeasons.isNotEmpty()) {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(validSeasons, key = { "season_${it.seasonNumber}" }) { season ->
                                    MobilePill(
                                        text = s.seasonNumberLabel(season.seasonNumber),
                                        selected = detail.selectedSeason == season.seasonNumber,
                                        onClick = { controller.selectSeasonInDetail(season.seasonNumber) }
                                    )
                                }
                            }
                        }
                    }
                }

                itemsIndexed(
                    items = detail.episodes,
                    key = { idx, ep -> "ep_${detail.selectedSeason}_${ep.episodeNumber}_$idx" }
                ) { _, ep ->
                    val epWatched = watchedItems.firstOrNull {
                        it.id == WatchedItem.episodeId(tmdbId, detail.selectedSeason, ep.episodeNumber)
                    }
                    val epOffline = offlineDownloads.firstOrNull {
                        it.mediaType == MediaType.SERIES &&
                            it.tmdbId == tmdbId &&
                            it.seasonNumber == detail.selectedSeason &&
                            it.episodeNumber == ep.episodeNumber
                    }
                    val epLive = epOffline?.let { offlineLiveProgress[it.id] }
                    MobileEpisodeRow(
                        episode = ep,
                        watchedItem = epWatched,
                        offlineItem = epOffline,
                        liveFraction = epLive?.fraction,
                        httpClient = controller.httpClient,
                        onPlay = {
                            controller.playOfflineOrOpenPicker(summary, detail.selectedSeason, ep.episodeNumber)
                        },
                        onMoreActions = { activeEpisodeActionSheet = ep }
                    )
                }
            }

            // 4. Recommendations Row
            if (detail.recommendations.isNotEmpty()) {
                item(key = "detail_recommendations") {
                    Column(
                        modifier = Modifier.padding(top = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = s.detailSimilarTitles,
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            itemsIndexed(
                                items = detail.recommendations.distinctBy { "${it.type.name}_${it.id}" },
                                key = { idx, rec -> "rec_${rec.type.name}_${rec.id}_$idx" }
                            ) { _, rec ->
                                MobilePosterCard(
                                    summary = rec,
                                    httpClient = controller.httpClient,
                                    onClick = { controller.openMediaDetail(rec) },
                                    modifier = Modifier.width(114.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Subtle monochrome feedback toast
        localToast?.let { msg ->
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(16.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xEE141414))
                    .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(text = msg, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Collections Bottom Sheet
        if (showCollectionSheet) {
            ModalBottomSheet(
                onDismissRequest = { showCollectionSheet = false },
                containerColor = MobilePalette.Sheet,
                contentColor = Color.White
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = s.detailSaveToCollection,
                        color = Color.White,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )
                    mediaLists.forEach { list ->
                        val contains = list.id in detail.inCollectionIds
                        val isDefFav = KelpI18n.isDefaultFavoritesName(list.name)
                        val displayName = if (isDefFav) s.collectionFavorites else list.name
                        val displayDesc = if (isDefFav) s.collectionFavoritesDesc else list.description
                        MobileSheetActionRow(
                            title = displayName,
                            subtitle = displayDesc,
                            icon = KelpIconType.COLLECTION,
                            trailingIcon = if (contains) KelpIconType.CHECK else KelpIconType.PLUS,
                            onClick = {
                                val added = controller.toggleMediaInCollection(list.id, summary)
                                localToast = if (added) s.collectionAddedToast(displayName) else s.collectionRemovedToast(displayName)
                            }
                        )
                    }
                    MobileSecondaryButton(
                        text = s.collectionCreateNew,
                        icon = KelpIconType.PLUS,
                        onClick = {
                            showCollectionSheet = false
                            showNewCollectionSheet = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        if (showNewCollectionSheet) {
            var newColName by remember { mutableStateOf("") }
            ModalBottomSheet(
                onDismissRequest = { showNewCollectionSheet = false },
                containerColor = MobilePalette.Sheet,
                contentColor = Color.White
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(s.collectionNew, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    MobileTextFieldBox(
                        value = newColName,
                        onValueChange = { newColName = it },
                        placeholder = s.collectionNameExamplesMobile
                    )
                    MobilePrimaryButton(
                        text = s.collectionCreateAndSave,
                        icon = KelpIconType.CHECK,
                        onClick = {
                            if (newColName.isNotBlank()) {
                                val created = controller.createCollection(newColName.trim())
                                controller.toggleMediaInCollection(created.id, summary)
                                localToast = s.collectionCreatedToast(created.name)
                                showNewCollectionSheet = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        // Batch Season Offline Sheet
        if (showBatchSeasonSheet) {
            ModalBottomSheet(
                onDismissRequest = { showBatchSeasonSheet = false },
                containerColor = MobilePalette.Sheet,
                contentColor = Color.White
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = s.detailPrepareSeasonOfflineTitle(detail.selectedSeason),
                        color = Color.White,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )
                    MobileSheetActionRow(
                        title = s.detailWholeSeasonCount(detail.episodes.size),
                        subtitle = s.detailDownloadWholeSeasonDesc,
                        icon = KelpIconType.DOWNLOAD,
                        onClick = {
                            showBatchSeasonSheet = false
                            controller.openSeasonBatchDownloadPickerForSeason(detail.selectedSeason, unwatchedOnly = false)
                        }
                    )
                    MobileSheetActionRow(
                        title = s.detailDownloadUnwatchedOnly,
                        subtitle = s.detailSkipWatchedEpisodesDesc,
                        icon = KelpIconType.DOWNLOAD,
                        onClick = {
                            showBatchSeasonSheet = false
                            controller.openSeasonBatchDownloadPickerForSeason(detail.selectedSeason, unwatchedOnly = true)
                        }
                    )
                    MobileSheetActionRow(
                        title = s.detailDownloadNext3Unwatched,
                        subtitle = s.detailIdealForTravelDesc,
                        icon = KelpIconType.DOWNLOAD,
                        onClick = {
                            showBatchSeasonSheet = false
                            controller.openSeasonBatchDownloadPickerForSeason(detail.selectedSeason, unwatchedOnly = true, maxCount = 3)
                        }
                    )
                    MobileSheetActionRow(
                        title = s.detailMarkSeasonUnwatched,
                        icon = KelpIconType.EYE,
                        onClick = {
                            showBatchSeasonSheet = false
                            controller.toggleSeasonWatchedByNumber(detail.selectedSeason, markAsWatched = false)
                            localToast = s.detailSeasonWatchedClearedToast(detail.selectedSeason)
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        // Episode Action Sheet
        activeEpisodeActionSheet?.let { ep ->
            val epOffline = offlineDownloads.firstOrNull {
                it.mediaType == MediaType.SERIES &&
                    it.tmdbId == tmdbId &&
                    it.seasonNumber == detail.selectedSeason &&
                    it.episodeNumber == ep.episodeNumber
            }
            val epTag = "S${detail.selectedSeason.toString().padStart(2, '0')}E${ep.episodeNumber.toString().padStart(2, '0')}"
            ModalBottomSheet(
                onDismissRequest = { activeEpisodeActionSheet = null },
                containerColor = MobilePalette.Sheet,
                contentColor = Color.White
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "$epTag  •  ${ep.name}",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    MobileSheetActionRow(
                        title = s.detailSelectOnlineStream,
                        icon = KelpIconType.PLAY,
                        onClick = {
                            activeEpisodeActionSheet = null
                            controller.openStreamSelectModal(
                                season = detail.selectedSeason,
                                episode = ep.episodeNumber,
                                mode = StreamPickerMode.PLAY,
                                forceManualPicker = true
                            )
                        }
                    )
                    when {
                        epOffline?.isCompleted == true -> {
                            MobileSheetActionRow(
                                title = s.detailDeleteOfflineCopySize(epOffline.sizeLabel),
                                icon = KelpIconType.TRASH,
                                onClick = {
                                    controller.offlineManager.cancelAndDeleteDownload(epOffline.id)
                                    localToast = s.detailOfflineEpisodeDeletedToast(epTag)
                                    activeEpisodeActionSheet = null
                                }
                            )
                        }
                        epOffline?.isActive == true -> {
                            MobileSheetActionRow(
                                title = s.detailPauseDownload,
                                icon = KelpIconType.PAUSE,
                                onClick = {
                                    controller.offlineManager.pauseDownload(epOffline.id)
                                    activeEpisodeActionSheet = null
                                }
                            )
                        }
                        else -> {
                            MobileSheetActionRow(
                                title = s.detailPrepareOffline,
                                subtitle = s.detailDownloadEpisodeToPhone,
                                icon = KelpIconType.DOWNLOAD,
                                onClick = {
                                    activeEpisodeActionSheet = null
                                    controller.openDownloadPickerForCurrentDetail(detail.selectedSeason, ep.episodeNumber)
                                }
                            )
                        }
                    }
                    MobileSheetActionRow(
                        title = s.detailToggleWatchedState,
                        icon = KelpIconType.EYE,
                        onClick = {
                            controller.toggleWatchedState(summary, detail.selectedSeason, ep.episodeNumber)
                            activeEpisodeActionSheet = null
                        }
                    )
                    if (onlineLanPeers.isNotEmpty()) {
                        MobileSheetActionRow(
                            title = s.detailSendEpisodeToTv,
                            icon = KelpIconType.CAST,
                            onClick = {
                                val target = onlineLanPeers.first()
                                controller.syncCoordinator.sendRemoteOpenToPeer(
                                    peer = target,
                                    summary = summary,
                                    season = detail.selectedSeason,
                                    episode = ep.episodeNumber,
                                    autoOpenStreams = true
                                ) { _, msg -> localToast = msg }
                                activeEpisodeActionSheet = null
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        // Send to TV / Desktop LAN Peer Sheet
        if (showCastToTvSheet) {
            ModalBottomSheet(
                onDismissRequest = { showCastToTvSheet = false },
                containerColor = MobilePalette.Sheet,
                contentColor = Color.White
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = s.detailOpenOnAnotherDevice,
                        color = Color.White,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = s.detailOpenOnAnotherDeviceDesc(summary.title),
                        color = MobilePalette.TextSecondary,
                        fontSize = 13.sp
                    )
                    onlineLanPeers.forEach { peer ->
                        MobileSheetActionRow(
                            title = peer.name,
                            subtitle = "${peer.platform.localizedLabel(s)}  •  ${peer.lastHost}",
                            icon = if (peer.platform == SyncPlatformKind.ANDROID_TV) KelpIconType.LIVE_TV else KelpIconType.DESKTOP,
                            trailingText = s.commonSend,
                            onClick = {
                                showCastToTvSheet = false
                                controller.syncCoordinator.sendRemoteOpenToPeer(
                                    peer = peer,
                                    summary = summary,
                                    season = detail.selectedSeason,
                                    episode = detail.selectedEpisode,
                                    autoOpenStreams = summary.type == MediaType.MOVIE
                                ) { _, msg -> localToast = msg }
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun MobileDetailCompactAction(
    icon: KelpIconType,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        KelpIcon(icon = icon, color = Color.White, size = 18.dp)
        Text(
            text = label,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MobileEpisodeRow(
    episode: TvEpisode,
    watchedItem: WatchedItem?,
    offlineItem: OfflineDownloadItem?,
    liveFraction: Float?,
    httpClient: io.ktor.client.HttpClient,
    onPlay: () -> Unit,
    onMoreActions: () -> Unit
) {
    val s = LocalKelpStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        // 16:9 Still thumbnail
        Box(
            modifier = Modifier
                .width(128.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(MobilePalette.Surface)
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
        ) {
            KelpAsyncImage(
                url = episode.fullStillUrl,
                contentDescription = episode.name,
                httpClient = httpClient,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (offlineItem?.isCompleted == true) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.White)
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                ) {
                    Text(s.mediaOfflineBadge, color = Color.Black, fontSize = 8.sp, fontWeight = FontWeight.Black)
                }
            }
            val barProgress = when {
                offlineItem?.isActive == true -> liveFraction ?: offlineItem.progressFraction
                watchedItem?.status == WatchedStatus.WATCHED -> 1f
                watchedItem != null && watchedItem.progress > 0.01 -> watchedItem.progress.toFloat()
                else -> 0f
            }
            if (barProgress > 0.01f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.Black.copy(alpha = 0.7f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(barProgress.coerceIn(0f, 1f))
                            .background(Color.White)
                    )
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "${episode.episodeNumber}. ${episode.name}",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onMoreActions),
                    contentAlignment = Alignment.Center
                ) {
                    KelpIcon(icon = KelpIconType.MORE_VERT, color = MobilePalette.TextSecondary, size = 16.dp)
                }
            }

            val metaParts = buildList {
                episode.runtime?.takeIf { it > 0 }?.let { add(s.durationMinutes(it)) }
                when {
                    offlineItem?.isCompleted == true -> add(offlineItem.sizeLabel)
                    offlineItem?.isActive == true -> add(s.detailDownloadingShortProgress(((liveFraction ?: offlineItem.progressFraction) * 100f).roundToInt()))
                    watchedItem?.status == WatchedStatus.WATCHED -> add(s.mediaWatched)
                    watchedItem?.isResumable == true -> add(s.ratingPercent((watchedItem.progress * 100.0).roundToInt()))
                }
            }
            if (metaParts.isNotEmpty()) {
                Text(
                    text = metaParts.joinToString("  •  "),
                    color = MobilePalette.TextSecondary,
                    fontSize = 11.sp
                )
            }
            if (episode.overview.isNotBlank()) {
                Text(
                    text = episode.overview,
                    color = MobilePalette.TextMuted,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Touch-first Stream Picker Sheet (`ModalBottomSheet`).
 * Strictly enforces separation of `StreamPickerMode.PLAY` vs `DOWNLOAD_*`:
 * in `PLAY` mode there is NEVER a download switch or per-row download button.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MobileStreamPickerSheet(
    controller: KelpAppController
) {
    val s = LocalKelpStrings.current
    val detailState by controller.detailState.collectAsState()
    val searchUpdate by controller.streamSearchState.collectAsState()
    val sortMode by controller.streamPickerSortMode.collectAsState()
    val detail = detailState ?: return

    var activeFilter by remember(detail.streamPickerMode) { mutableStateOf(StreamQuickFilter.ALL) }
    var activeAddonFilter by remember(detail.streamPickerMode) { mutableStateOf<String?>(null) }
    var expandedStreamId by remember { mutableStateOf<String?>(null) }

    val tmdbId = detail.summary.tmdbId ?: detail.summary.id.hashCode()
    val offlineCopy = remember(detail.summary.id, detail.selectedSeason, detail.selectedEpisode, detail.streamPickerMode) {
        if (detail.streamPickerMode == StreamPickerMode.PLAY) {
            controller.getCompletedOfflineItem(
                mediaType = detail.summary.type,
                tmdbId = tmdbId,
                seasonNumber = if (detail.summary.type == MediaType.SERIES) detail.selectedSeason else null,
                episodeNumber = if (detail.summary.type == MediaType.SERIES) detail.selectedEpisode else null
            )
        } else null
    }

    val rawStreams = remember(searchUpdate?.streams, offlineCopy) {
        val base = searchUpdate?.streams.orEmpty()
        if (offlineCopy != null) listOf(offlineCopy.toResolvedOfflineStream()) + base else base
    }

    val addonNames = remember(rawStreams) {
        rawStreams
            .filter { it.sourceAddonId != "kelp_offline" }
            .map { it.sourceAddonName }
            .filter { it.isNotBlank() }
            .distinct()
    }

    val installedAddons by controller.addonRegistry.installedAddons.collectAsState()
    val addonPriorityById = remember(installedAddons) {
        installedAddons.associate { it.manifest.id to it.priority }
    }

    val filteredSorted = remember(rawStreams, activeFilter, activeAddonFilter, sortMode, addonPriorityById) {
        val byAddon = if (activeAddonFilter != null) {
            rawStreams.filter { it.sourceAddonId == "kelp_offline" || it.sourceAddonName == activeAddonFilter }
        } else rawStreams
        val byQuick = byAddon.filter { stream ->
            val tags = stream.parsedTags ?: MediaTagParser.parse(stream.title)
            activeFilter.matches(tags, isOfflineCopy = stream.sourceAddonId == "kelp_offline")
        }
        StreamProcessor.sortStreams(byQuick, sortMode, addonPriorityById = addonPriorityById)
    }

    val headerSubtitle = when (val mode = detail.streamPickerMode) {
        StreamPickerMode.PLAY -> {
            val searched = searchUpdate?.completedAddons ?: 0
            val total = searchUpdate?.totalAddons ?: 0
            if (searchUpdate?.isFinished == false) {
                s.streamSearchingProgress(searched, total, rawStreams.size)
            } else {
                s.streamAvailableSourcesCount(rawStreams.size)
            }
        }
        StreamPickerMode.DOWNLOAD_SINGLE -> s.streamSelectToDownloadShort
        is StreamPickerMode.DOWNLOAD_SEASON_BATCH -> s.streamSelectBatchPatternShort(mode.episodesToDownload.size)
        is StreamPickerMode.ASSIGN_OFFLINE_ITEM -> s.streamSelectReplacementSource
    }

    ModalBottomSheet(
        onDismissRequest = { controller.closeStreamSelectModal() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MobilePalette.Sheet,
        contentColor = Color.White,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.25f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val titleSuffix = if (detail.summary.type == MediaType.SERIES) {
                        "  •  S${detail.selectedSeason.toString().padStart(2, '0')}E${detail.selectedEpisode.toString().padStart(2, '0')}"
                    } else ""
                    Text(
                        text = "${detail.summary.title}$titleSuffix",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = headerSubtitle,
                        color = MobilePalette.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable { controller.closeStreamSelectModal() },
                    contentAlignment = Alignment.Center
                ) {
                    KelpIcon(icon = KelpIconType.CLOSE, color = Color.White, size = 16.dp)
                }
            }

            // Live search progress bar
            if (searchUpdate == null || searchUpdate?.isFinished == false) {
                LinearProgressIndicator(
                    color = Color.White,
                    trackColor = Color.White.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth().height(2.dp).clip(RoundedCornerShape(50))
                )
            }

            // Quick filters + Sort + Addon filter
            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                val filterCounts = StreamQuickFilter.entries.map { f ->
                    val count = rawStreams.count { s ->
                        val t = s.parsedTags ?: MediaTagParser.parse(s.title)
                        f.matches(t, isOfflineCopy = s.sourceAddonId == "kelp_offline")
                    }
                    f to count
                }.filter { (f, c) -> f == StreamQuickFilter.ALL || c > 0 }

                items(filterCounts, key = { "qf_${it.first.name}" }) { (filterItem, count) ->
                    MobilePill(
                        text = "${filterItem.localizedLabel(s)} ($count)",
                        selected = activeFilter == filterItem,
                        onClick = { activeFilter = filterItem }
                    )
                }

                item(key = "sort_pill") {
                    MobilePill(
                        text = s.streamSortChip(sortMode.localizedLabel(s)),
                        selected = false,
                        icon = KelpIconType.SORT,
                        onClick = {
                            val modes = StreamSortMode.entries
                            val next = modes[(modes.indexOf(sortMode) + 1) % modes.size]
                            controller.setStreamPickerSortMode(next)
                        }
                    )
                }

                if (addonNames.size >= 2) {
                    item(key = "addon_pill") {
                        MobilePill(
                            text = s.streamSourceChip(activeAddonFilter ?: s.commonAll),
                            selected = activeAddonFilter != null,
                            icon = KelpIconType.EXTENSION_ADDON,
                            onClick = {
                                val next = when (activeAddonFilter) {
                                    null -> addonNames.first()
                                    else -> {
                                        val idx = addonNames.indexOf(activeAddonFilter)
                                        if (idx >= 0 && idx + 1 < addonNames.size) addonNames[idx + 1] else null
                                    }
                                }
                                activeAddonFilter = next
                            }
                        )
                    }
                }
            }

            // Stream list
            if (filteredSorted.isEmpty()) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (searchUpdate?.isFinished == true) {
                            s.streamNoneMatchFilterGeneric
                        } else {
                            s.streamSearchingInstalledAddons
                        },
                        color = MobilePalette.TextSecondary,
                        fontSize = 14.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    itemsIndexed(
                        items = filteredSorted,
                        key = { idx, stream -> "stream_${stream.sourceAddonId}_${stream.id}_$idx" }
                    ) { idx, stream ->
                        MobileStreamCard(
                            stream = stream,
                            isRecommendedTop = idx == 0 && stream.sourceAddonId != "kelp_offline" && sortMode == StreamSortMode.RECOMMENDED,
                            isExpanded = expandedStreamId == stream.id,
                            actionHint = when (detail.streamPickerMode) {
                                StreamPickerMode.PLAY -> s.streamActionPlay
                                StreamPickerMode.DOWNLOAD_SINGLE -> s.streamActionDownload
                                is StreamPickerMode.DOWNLOAD_SEASON_BATCH -> s.streamActionUsePattern
                                is StreamPickerMode.ASSIGN_OFFLINE_ITEM -> s.streamActionAssign
                            },
                            onClick = { controller.onStreamSelectedInPicker(stream) },
                            onToggleExpand = {
                                expandedStreamId = if (expandedStreamId == stream.id) null else stream.id
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MobileStreamCard(
    stream: ResolvedStream,
    isRecommendedTop: Boolean,
    isExpanded: Boolean,
    actionHint: String,
    onClick: () -> Unit,
    onToggleExpand: () -> Unit
) {
    val s = LocalKelpStrings.current
    val isOffline = stream.sourceAddonId == "kelp_offline"
    val tags = remember(stream) { stream.parsedTags ?: MediaTagParser.parse(stream.title) }
    val resLabel = if (isOffline) s.mediaOfflineBadge else tags.shortResolutionLabel
    val tierLabel = if (isOffline) s.streamBadgeStored else tags.sourceBadge

    val badges: List<Pair<String, Boolean>> = remember(stream, tags, isRecommendedTop, isOffline, s) {
        buildList {
            if (isOffline) add(s.streamBadgeOnDevice to true)
            if (stream.isP2pTorrent) {
                val p2pTag = if (stream.seeders > 0) "P2P • ${stream.seeders}" else "P2P"
                add(p2pTag to false)
            }
            val langBadge = tags.localizedLanguageBadge(s)
            if (langBadge.isNotBlank()) {
                val em = tags.hasCzOrSkAudio || tags.hasCzOrSkSubtitles
                add(langBadge to em)
            }
            if (isRecommendedTop && !tags.isLowQualityCam) add(s.streamBadgeRecommended to false)
            if (tags.isLowQualityCam) add(s.streamBadgeLowQuality to false)
            if (tags.isHdr) add(tags.hdrDisplayLabel.ifBlank { "HDR" } to false)
            val codecLabel = listOf(tags.videoCodec, tags.bitDepth).filter { it.isNotBlank() }.joinToString(" ")
            if (codecLabel.isNotBlank()) add(codecLabel to false)
            if (tags.audioDisplayLabel.isNotBlank()) add(tags.audioDisplayLabel to false)
            if (tags.editions.isNotEmpty()) add(tags.editions.first() to false)
        }.take(6)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Left resolution & tier column
            Column(
                modifier = Modifier.width(62.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = resLabel,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1
                )
                if (tierLabel.isNotBlank()) {
                    Text(
                        text = tierLabel,
                        color = MobilePalette.TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(34.dp)
                    .background(Color.White.copy(alpha = 0.14f))
            )

            // Middle badges + filename
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (badges.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        badges.forEach { (label, emphasized) ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (emphasized) Color.White else Color.White.copy(alpha = 0.12f))
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = label,
                                    color = if (emphasized) Color.Black else Color.White.copy(alpha = 0.90f),
                                    fontSize = 9.sp,
                                    fontWeight = if (emphasized) FontWeight.Black else FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
                Text(
                    text = "${stream.title}  •  ${stream.sourceAddonName}",
                    color = MobilePalette.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = if (isExpanded) 5 else 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Right size + bitrate / expand info
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stream.sizeLabel.ifBlank { actionHint },
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                val subRight = stream.estimatedBitrateMbps?.takeIf { it > 0.0 }?.let {
                    "${((it * 10.0).roundToInt() / 10.0)} Mbps"
                } ?: actionHint
                Text(
                    text = subRight,
                    color = MobilePalette.TextMuted,
                    fontSize = 10.sp,
                    maxLines = 1
                )
            }

            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onToggleExpand),
                contentAlignment = Alignment.Center
            ) {
                KelpIcon(icon = KelpIconType.INFO, color = MobilePalette.TextMuted, size = 14.dp)
            }
        }

        if (isExpanded) {
            HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
            val details = buildList {
                add(s.streamSourceInspector(stream.sourceAddonName))
                if (tags.container.isNotBlank()) add(s.streamContainerInspector(tags.container))
                if (stream.externalSubtitles.isNotEmpty()) add(s.streamExtSubtitlesInspector(stream.externalSubtitles.size))
            }.joinToString("  •  ")
            Text(
                text = details,
                color = MobilePalette.TextMuted,
                fontSize = 11.sp
            )
        }
    }
}
