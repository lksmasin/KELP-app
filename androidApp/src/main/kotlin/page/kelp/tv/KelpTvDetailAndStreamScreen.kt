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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.ktor.client.HttpClient
import kotlinx.coroutines.delay
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.KelpStrings
import page.kelp.core.i18n.kelpStrings
import page.kelp.core.model.MediaList
import page.kelp.core.model.MediaType
import page.kelp.core.model.OfflineDownloadItem
import page.kelp.core.model.OfflineDownloadLiveProgress
import page.kelp.core.model.OfflineDownloadStatus
import page.kelp.core.model.TvEpisode
import page.kelp.core.model.TvSeason
import page.kelp.core.model.WatchedItem
import page.kelp.core.model.WatchedStatus
import page.kelp.core.model.WatchedType
import page.kelp.core.search.MediaTagParser
import page.kelp.core.search.StreamProcessor
import page.kelp.core.search.StreamQuickFilter
import page.kelp.core.search.StreamSortMode
import page.kelp.ui.ContentDetailViewState
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpAsyncImage
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import page.kelp.ui.StreamPickerMode
import kotlin.math.roundToInt

private enum class DetailViewStep {
    OVERVIEW,
    SEASONS,
    EPISODES
}

/**
 * Minimalist, high-contrast Android TV Media Detail Screen built with `androidx.tv.material3`.
 *
 * Interactive 3-step flow over the full-bleed backdrop image:
 * 1. [DetailViewStep.OVERVIEW]: Top-left "Zpět" button, Clear Art logo (or title), metadata tags,
 *    synopsis, and action button ("Výběr epizody" for series / "Přehrát film" for movies).
 * 2. [DetailViewStep.SEASONS]: Pressing "Výběr epizody" hides the Clear Art, tags, synopsis, and buttons,
 *    revealing a vertical list of seasons.
 * 3. [DetailViewStep.EPISODES]: Selecting a season hides the seasons list and reveals the episodes list
 *    on the left with a live episode preview (16:9 episode still image + episode synopsis) on the right.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvMediaDetailScreen(
    controller: KelpAppController
) {
    val s = kelpStrings()
    val detailState by controller.detailState.collectAsState()
    val currentDetail = detailState ?: return
    val summary = currentDetail.summary
    val isSeries = summary.type == MediaType.SERIES

    val watchedItems by controller.storage.watchedItems.collectAsState()
    val mediaLists by controller.mediaLists.collectAsState()
    val mediaListItems by controller.mediaListItemsByListId.collectAsState()
    val offlineDownloads by controller.offlineDownloads.collectAsState()
    val offlineLiveProgress by controller.offlineLiveProgress.collectAsState()
    val libraryToast by controller.libraryStatusMessage.collectAsState()

    val targetTmdbId = summary.tmdbId ?: summary.id.hashCode()
    val movieProgress = watchedItems
        .filter { (it.tmdbId == targetTmdbId || it.id == "movie_$targetTmdbId") && it.type == WatchedType.MOVIE }
        .maxByOrNull { it.updatedAtEpochMs }
    val seriesWatchedItems = remember(watchedItems, targetTmdbId) {
        watchedItems.filter {
            it.type == WatchedType.EPISODE &&
                (it.showTmdbId == targetTmdbId || it.tmdbId == targetTmdbId)
        }
    }
    val seasonProgressMap = remember(seriesWatchedItems) {
        seriesWatchedItems
            .filter { it.seasonNumber != null }
            .groupBy { it.seasonNumber!! }
    }
    val episodeProgressMap = remember(seriesWatchedItems, currentDetail.selectedSeason) {
        seriesWatchedItems
            .filter { it.seasonNumber == currentDetail.selectedSeason && it.episodeNumber != null }
            .associateBy { it.episodeNumber!! }
    }

    val offlineMovieItem = remember(offlineDownloads, targetTmdbId, isSeries) {
        if (!isSeries) {
            offlineDownloads.firstOrNull {
                it.id == OfflineDownloadItem.itemId(MediaType.MOVIE, targetTmdbId)
            }
        } else null
    }
    val offlineShowItems = remember(offlineDownloads, targetTmdbId, isSeries) {
        if (isSeries) {
            offlineDownloads.filter { it.mediaType == MediaType.SERIES && it.tmdbId == targetTmdbId }
        } else emptyList()
    }
    val offlineSeasonCounts = remember(offlineShowItems) {
        offlineShowItems
            .filter { it.isCompleted && it.seasonNumber != null }
            .groupBy { it.seasonNumber!! }
            .mapValues { it.value.size }
    }
    val offlineEpisodeMap = remember(offlineShowItems, currentDetail.selectedSeason) {
        offlineShowItems
            .filter { it.seasonNumber == currentDetail.selectedSeason && it.episodeNumber != null }
            .associateBy { it.episodeNumber!! }
    }
    val itemCollectionIds = remember(mediaListItems, summary.id) {
        mediaListItems.filterValues { items -> items.any { it.id == summary.id } }.keys
    }

    var currentStep by remember(summary.id) { mutableStateOf(DetailViewStep.OVERVIEW) }
    var showCollectionModal by remember(summary.id) { mutableStateOf(false) }
    var showMoreSheet by remember(summary.id) { mutableStateOf(false) }
    var longPressedSeason by remember(summary.id) { mutableStateOf<TvSeason?>(null) }
    var longPressedEpisode by remember(summary.id) { mutableStateOf<TvEpisode?>(null) }

    val backButtonFocusRequester = remember { FocusRequester() }
    val primaryActionFocusRequester = remember { FocusRequester() }

    val handleStepBack = {
        when {
            longPressedEpisode != null -> longPressedEpisode = null
            longPressedSeason != null -> longPressedSeason = null
            showMoreSheet -> showMoreSheet = false
            showCollectionModal -> showCollectionModal = false
            currentStep == DetailViewStep.EPISODES -> currentStep = DetailViewStep.SEASONS
            currentStep == DetailViewStep.SEASONS -> currentStep = DetailViewStep.OVERVIEW
            else -> controller.closeMediaDetail()
        }
    }

    BackHandler(
        enabled = (currentStep != DetailViewStep.OVERVIEW || showCollectionModal || showMoreSheet || longPressedSeason != null || longPressedEpisode != null) &&
            !currentDetail.showStreamSelectDialog
    ) {
        handleStepBack()
    }

    val backdropAlpha = if (currentStep == DetailViewStep.OVERVIEW) 0.55f else 0.30f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusProperties {
                canFocus = !currentDetail.showStreamSelectDialog
            }
    ) {
        TvAsyncPoster(
            url = summary.backdropUrl ?: summary.posterUrl,
            httpClient = controller.httpClient,
            titleFallback = summary.title,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to Color.Black.copy(alpha = 0.94f),
                        0.50f to Color.Black.copy(alpha = 1f - backdropAlpha),
                        1.0f to Color.Black.copy(alpha = 0.55f)
                    )
                )
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.65f),
                        0.45f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.94f)
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 48.dp, vertical = 28.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TvMonochromeActionButton(
                    label = s.commonBack,
                    icon = KelpIconType.ARROW_LEFT,
                    onClick = handleStepBack,
                    modifier = Modifier
                        .focusRequester(backButtonFocusRequester)
                        .onPreviewKeyEvent { event ->
                            if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                            when (event.nativeKeyEvent.keyCode) {
                                KeyEvent.KEYCODE_DPAD_UP,
                                KeyEvent.KEYCODE_DPAD_LEFT,
                                KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                KeyEvent.KEYCODE_DPAD_DOWN -> {
                                    runCatching { primaryActionFocusRequester.requestFocus() }
                                    true
                                }
                                else -> false
                            }
                        }
                )

                if (!libraryToast.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.16f))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        KelpIcon(KelpIconType.OFFLINE_CHECK, color = Color.White, size = 14.dp)
                        Text(
                            text = libraryToast!!,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when (currentStep) {
                    DetailViewStep.OVERVIEW -> {
                        TvDetailOverviewStep(
                            currentDetail = currentDetail,
                            httpClient = controller.httpClient,
                            isSeries = isSeries,
                            collectionCount = itemCollectionIds.size,
                            movieProgress = movieProgress,
                            offlineMovieItem = offlineMovieItem,
                            offlineShowCompletedCount = offlineShowItems.count { it.isCompleted },
                            primaryActionFocusRequester = primaryActionFocusRequester,
                            backButtonFocusRequester = backButtonFocusRequester,
                            onPrimaryAction = {
                                if (isSeries) {
                                    currentStep = DetailViewStep.SEASONS
                                } else if (offlineMovieItem != null && offlineMovieItem.isCompleted) {
                                    controller.playOfflineItemDirectly(offlineMovieItem)
                                } else {
                                    controller.openStreamSelectModal()
                                }
                            },
                            onOpenCollections = {
                                showCollectionModal = true
                            },
                            onOpenMoreSheet = {
                                showMoreSheet = true
                            }
                        )
                    }

                    DetailViewStep.SEASONS -> {
                        val seasons = remember(currentDetail.tvDetail) {
                            currentDetail.tvDetail?.seasons?.filter { it.seasonNumber > 0 } ?: emptyList()
                        }
                        TvDetailSeasonsStep(
                            seriesTitle = summary.title,
                            seasons = seasons,
                            selectedSeasonNumber = currentDetail.selectedSeason,
                            seasonProgressMap = seasonProgressMap,
                            offlineSeasonCounts = offlineSeasonCounts,
                            isLoading = currentDetail.isLoading && seasons.isEmpty(),
                            firstItemFocusRequester = primaryActionFocusRequester,
                            backButtonFocusRequester = backButtonFocusRequester,
                            onSelectSeason = { season ->
                                controller.selectSeasonInDetail(season.seasonNumber)
                                currentStep = DetailViewStep.EPISODES
                            },
                            onLongClickSeason = { season ->
                                longPressedSeason = season
                            }
                        )
                    }

                    DetailViewStep.EPISODES -> {
                        TvDetailEpisodesStep(
                            seriesTitle = summary.title,
                            seasonNumber = currentDetail.selectedSeason,
                            initialEpisodeNumber = currentDetail.selectedEpisode,
                            episodes = currentDetail.episodes,
                            fallbackBackdropUrl = summary.backdropUrl ?: summary.posterUrl,
                            httpClient = controller.httpClient,
                            isLoading = currentDetail.isLoading,
                            episodeProgressMap = episodeProgressMap,
                            offlineEpisodeMap = offlineEpisodeMap,
                            offlineLiveProgress = offlineLiveProgress,
                            firstItemFocusRequester = primaryActionFocusRequester,
                            backButtonFocusRequester = backButtonFocusRequester,
                            onSelectEpisode = { ep ->
                                val off = offlineEpisodeMap[ep.episodeNumber]
                                if (off != null && off.isCompleted) {
                                    controller.playOfflineItemDirectly(off)
                                } else {
                                    controller.openStreamSelectModal(
                                        season = currentDetail.selectedSeason,
                                        episode = ep.episodeNumber
                                    )
                                }
                            },
                            onLongClickEpisode = { ep ->
                                longPressedEpisode = ep
                            }
                        )
                    }
                }
            }
        }

        // 1. "Další" Side Sheet (both Movies & Series)
        if (showMoreSheet) {
            val moreActions = buildList {
                if (!isSeries) {
                    val isMovieWatched = movieProgress?.status == WatchedStatus.WATCHED
                    val isMovieOfflineReady = offlineMovieItem?.isCompleted == true
                    val movieLive = offlineMovieItem?.let { offlineLiveProgress[it.id] }

                    when {
                        offlineMovieItem == null -> add(
                            TvSheetAction(
                                id = "prep_offline",
                                title = s.detailPrepareOffline,
                                subtitle = s.detailPrepareOfflineMovieDesc,
                                icon = KelpIconType.DOWNLOAD
                            ) {
                                showMoreSheet = false
                                controller.openDownloadPickerForCurrentDetail()
                            }
                        )
                        isMovieOfflineReady -> add(
                            TvSheetAction(
                                id = "del_offline",
                                title = s.detailDeleteOfflineCopy,
                                subtitle = offlineMovieItem.sizeLabel,
                                icon = KelpIconType.TRASH
                            ) {
                                controller.offlineManager.cancelAndDeleteDownload(offlineMovieItem.id)
                                showMoreSheet = false
                            }
                        )
                        offlineMovieItem.status == OfflineDownloadStatus.DOWNLOADING -> {
                            val pct = ((movieLive?.fraction ?: offlineMovieItem.progressFraction) * 100f).roundToInt()
                            add(
                                TvSheetAction(
                                    id = "pause_offline",
                                    title = s.detailPauseDownloadPercent(pct),
                                    icon = KelpIconType.PAUSE
                                ) {
                                    controller.offlineManager.pauseDownload(offlineMovieItem.id)
                                    showMoreSheet = false
                                }
                            )
                        }
                        offlineMovieItem.isActive -> add(
                            TvSheetAction(
                                id = "pause_queue",
                                title = s.detailPauseDownload,
                                subtitle = s.detailWaitingInQueue,
                                icon = KelpIconType.PAUSE
                            ) {
                                controller.offlineManager.pauseDownload(offlineMovieItem.id)
                                showMoreSheet = false
                            }
                        )
                        offlineMovieItem.status == OfflineDownloadStatus.PAUSED -> add(
                            TvSheetAction(
                                id = "resume_offline",
                                title = s.detailResumeDownload,
                                icon = KelpIconType.PLAY
                            ) {
                                controller.offlineManager.resumeDownload(offlineMovieItem.id)
                                showMoreSheet = false
                            }
                        )
                        else -> {
                            add(
                                TvSheetAction(
                                    id = "retry_offline",
                                    title = s.detailRetryDownload,
                                    icon = KelpIconType.REFRESH
                                ) {
                                    controller.offlineManager.retryDownload(offlineMovieItem.id)
                                    showMoreSheet = false
                                }
                            )
                            add(
                                TvSheetAction(
                                    id = "cancel_offline",
                                    title = s.detailCancelAndDeleteDownload,
                                    icon = KelpIconType.TRASH
                                ) {
                                    controller.offlineManager.cancelAndDeleteDownload(offlineMovieItem.id)
                                    showMoreSheet = false
                                }
                            )
                        }
                    }

                    if (isMovieOfflineReady) {
                        add(
                            TvSheetAction(
                                id = "other_sources",
                                title = s.detailSelectOtherOnlineSource,
                                icon = KelpIconType.PLAY
                            ) {
                                showMoreSheet = false
                                controller.openStreamSelectModal(forceManualPicker = true)
                            }
                        )
                    }

                    add(
                        TvSheetAction(
                            id = "watched",
                            title = if (isMovieWatched) s.detailResetWatchedState else s.detailMarkWatched,
                            icon = if (isMovieWatched) KelpIconType.REFRESH else KelpIconType.EYE
                        ) {
                            controller.toggleWatchedState(summary)
                            showMoreSheet = false
                        }
                    )
                } else {
                    add(
                        TvSheetAction(
                            id = "seasons",
                            title = s.detailSelectSeason,
                            subtitle = s.detailSelectSeasonDesc,
                            icon = KelpIconType.SERIES
                        ) {
                            showMoreSheet = false
                            currentStep = DetailViewStep.SEASONS
                        }
                    )
                    if (offlineShowItems.isNotEmpty()) {
                        add(
                            TvSheetAction(
                                id = "del_show_offline",
                                title = s.detailDeleteAllOfflineEpisodes(offlineShowItems.size),
                                subtitle = s.detailFreeAllSeasonsSpaceDesc,
                                icon = KelpIconType.TRASH
                            ) {
                                controller.offlineManager.deleteSeriesDownloads(targetTmdbId)
                                showMoreSheet = false
                            }
                        )
                    }
                    if (seriesWatchedItems.isNotEmpty()) {
                        add(
                            TvSheetAction(
                                id = "reset_show_history",
                                title = s.detailResetSeriesHistory,
                                subtitle = s.detailResetSeriesHistoryDesc,
                                icon = KelpIconType.REFRESH
                            ) {
                                controller.removeShowWatchedHistory(targetTmdbId)
                                showMoreSheet = false
                            }
                        )
                    }
                }
            }
            TvTrappedSideSheetDialog(
                title = summary.title,
                subtitle = s.commonMoreOptions,
                actions = moreActions,
                onDismiss = { showMoreSheet = false }
            )
        }

        // 2. Collections Picker Side Sheet
        if (showCollectionModal) {
            TvDetailCollectionPickerModal(
                mediaTitle = summary.title,
                collections = mediaLists,
                selectedIds = itemCollectionIds,
                onToggleCollection = { listId ->
                    controller.toggleMediaInCollection(listId, summary)
                },
                onCreateCollection = { newName ->
                    val created = controller.createCollection(newName)
                    controller.toggleMediaInCollection(created.id, summary)
                },
                onDismiss = { showCollectionModal = false }
            )
        }

        // 3. Long-Press Season Options Side Sheet
        longPressedSeason?.let { season ->
            val seasonTitle = season.name.ifBlank { s.seasonNumberLabel(season.seasonNumber) }
            val seasonItems = seasonProgressMap[season.seasonNumber].orEmpty()
            val watchedCount = seasonItems.count { it.status == WatchedStatus.WATCHED }
            val totalEpsHint = season.episodeCount.takeIf { it > 0 }
                ?: if (season.seasonNumber == currentDetail.selectedSeason) currentDetail.episodes.size else 0
            val allWatched = totalEpsHint > 0 && watchedCount >= totalEpsHint
            val seasonOfflineItems = offlineShowItems.filter {
                it.seasonNumber == season.seasonNumber && (it.isCompleted || it.isActive)
            }
            val seasonActions = buildList {
                if (currentStep == DetailViewStep.SEASONS) {
                    add(
                        TvSheetAction(
                            id = "open_season",
                            title = s.detailOpenSeason,
                            icon = KelpIconType.SERIES
                        ) {
                            longPressedSeason = null
                            controller.selectSeasonInDetail(season.seasonNumber)
                            currentStep = DetailViewStep.EPISODES
                        }
                    )
                }
                add(
                    TvSheetAction(
                        id = "dl_season_all",
                        title = s.detailDownloadWholeSeasonOffline,
                        subtitle = s.detailDownloadWholeSeasonDesc,
                        icon = KelpIconType.DOWNLOAD
                    ) {
                        longPressedSeason = null
                        controller.openSeasonBatchDownloadPickerForSeason(season.seasonNumber)
                    }
                )
                add(
                    TvSheetAction(
                        id = "dl_season_unwatched",
                        title = s.detailDownloadUnwatchedOnly,
                        subtitle = s.detailSkipWatchedEpisodesDesc,
                        icon = KelpIconType.DOWNLOAD
                    ) {
                        longPressedSeason = null
                        controller.openSeasonBatchDownloadPickerForSeason(
                            seasonNumber = season.seasonNumber,
                            unwatchedOnly = true
                        )
                    }
                )
                add(
                    TvSheetAction(
                        id = "dl_season_next3",
                        title = s.detailDownloadNext3Unwatched,
                        subtitle = s.detailQuickPrepSmallStorageDesc,
                        icon = KelpIconType.DOWNLOAD
                    ) {
                        longPressedSeason = null
                        controller.openSeasonBatchDownloadPickerForSeason(
                            seasonNumber = season.seasonNumber,
                            unwatchedOnly = true,
                            maxCount = 3
                        )
                    }
                )
                if (seasonOfflineItems.isNotEmpty()) {
                    add(
                        TvSheetAction(
                            id = "del_season_offline",
                            title = s.detailDeleteSeasonOfflineCopies(seasonOfflineItems.size),
                            subtitle = s.detailFreeSeasonSpaceDesc,
                            icon = KelpIconType.TRASH
                        ) {
                            controller.offlineManager.deleteSeasonDownloads(targetTmdbId, season.seasonNumber)
                            longPressedSeason = null
                        }
                    )
                }
                add(
                    TvSheetAction(
                        id = "toggle_season_watched",
                        title = if (allWatched) s.detailMarkSeasonUnwatched else s.detailMarkSeasonWatched,
                        icon = if (allWatched) KelpIconType.REFRESH else KelpIconType.EYE
                    ) {
                        controller.toggleSeasonWatchedByNumber(season.seasonNumber, markAsWatched = !allWatched)
                        longPressedSeason = null
                    }
                )
            }
            TvTrappedSideSheetDialog(
                title = seasonTitle,
                subtitle = buildString {
                    append(summary.title)
                    if (totalEpsHint > 0) append(" • ${s.episodesCount(totalEpsHint)}")
                },
                actions = seasonActions,
                onDismiss = { longPressedSeason = null }
            )
        }

        // 4. Long-Press Episode Options Side Sheet
        longPressedEpisode?.let { ep ->
            val seasonNum = currentDetail.selectedSeason
            val epCode = "S${seasonNum.toString().padStart(2, '0')}E${ep.episodeNumber.toString().padStart(2, '0')}"
            val epProgress = episodeProgressMap[ep.episodeNumber]
            val epOffline = offlineEpisodeMap[ep.episodeNumber]
            val epLive = epOffline?.let { offlineLiveProgress[it.id] }
            val isWatched = epProgress?.status == WatchedStatus.WATCHED
            val isOfflineReady = epOffline?.isCompleted == true

            val epActions = buildList {
                if (isOfflineReady) {
                    add(
                        TvSheetAction(
                            id = "play_ep_offline",
                            title = s.detailPlayOffline,
                            subtitle = epOffline.sizeLabel,
                            icon = KelpIconType.OFFLINE_CHECK
                        ) {
                            longPressedEpisode = null
                            controller.playOfflineItemDirectly(epOffline)
                        }
                    )
                    add(
                        TvSheetAction(
                            id = "play_ep_online",
                            title = s.detailSelectOtherOnlineSource,
                            icon = KelpIconType.PLAY
                        ) {
                            longPressedEpisode = null
                            controller.openStreamSelectModal(
                                season = seasonNum,
                                episode = ep.episodeNumber,
                                forceManualPicker = true
                            )
                        }
                    )
                } else {
                    add(
                        TvSheetAction(
                            id = "play_ep",
                            title = s.detailPlayEpisode(epCode),
                            subtitle = s.detailSelectStreamToPlay,
                            icon = KelpIconType.PLAY
                        ) {
                            longPressedEpisode = null
                            controller.openStreamSelectModal(season = seasonNum, episode = ep.episodeNumber)
                        }
                    )
                }

                when {
                    epOffline == null -> add(
                        TvSheetAction(
                            id = "dl_ep",
                            title = s.detailPrepareEpisodeOffline,
                            subtitle = s.detailPrepareEpisodeOfflineDesc,
                            icon = KelpIconType.DOWNLOAD
                        ) {
                            longPressedEpisode = null
                            controller.openDownloadPickerForCurrentDetail(season = seasonNum, episode = ep.episodeNumber)
                        }
                    )
                    isOfflineReady -> add(
                        TvSheetAction(
                            id = "del_ep_offline",
                            title = s.detailDeleteOfflineEpisodeCopy,
                            subtitle = epOffline.sizeLabel,
                            icon = KelpIconType.TRASH
                        ) {
                            controller.offlineManager.cancelAndDeleteDownload(epOffline.id)
                            longPressedEpisode = null
                        }
                    )
                    epOffline.status == OfflineDownloadStatus.DOWNLOADING -> {
                        val pct = ((epLive?.fraction ?: epOffline.progressFraction) * 100f).roundToInt()
                        add(
                            TvSheetAction(
                                id = "pause_ep_offline",
                                title = s.detailPauseDownloadPercent(pct),
                                icon = KelpIconType.PAUSE
                            ) {
                                controller.offlineManager.pauseDownload(epOffline.id)
                                longPressedEpisode = null
                            }
                        )
                    }
                    epOffline.isActive -> add(
                        TvSheetAction(
                            id = "pause_ep_queue",
                            title = s.detailPauseDownload,
                            subtitle = s.detailWaitingInQueue,
                            icon = KelpIconType.PAUSE
                        ) {
                            controller.offlineManager.pauseDownload(epOffline.id)
                            longPressedEpisode = null
                        }
                    )
                    epOffline.status == OfflineDownloadStatus.PAUSED -> add(
                        TvSheetAction(
                            id = "resume_ep_offline",
                            title = s.detailResumeDownload,
                            icon = KelpIconType.PLAY
                        ) {
                            controller.offlineManager.resumeDownload(epOffline.id)
                            longPressedEpisode = null
                        }
                    )
                    else -> {
                        add(
                            TvSheetAction(
                                id = "retry_ep_offline",
                                title = s.detailRetryDownload,
                                icon = KelpIconType.REFRESH
                            ) {
                                controller.offlineManager.retryDownload(epOffline.id)
                                longPressedEpisode = null
                            }
                        )
                        add(
                            TvSheetAction(
                                id = "cancel_ep_offline",
                                title = s.detailCancelAndDeleteDownload,
                                icon = KelpIconType.TRASH
                            ) {
                                controller.offlineManager.cancelAndDeleteDownload(epOffline.id)
                                longPressedEpisode = null
                            }
                        )
                    }
                }

                add(
                    TvSheetAction(
                        id = "toggle_ep_watched",
                        title = if (isWatched) s.detailMarkEpisodeUnwatched else s.detailMarkEpisodeWatched,
                        icon = if (isWatched) KelpIconType.REFRESH else KelpIconType.EYE
                    ) {
                        controller.toggleWatchedState(
                            summary = summary,
                            season = seasonNum,
                            episode = ep.episodeNumber
                        )
                        longPressedEpisode = null
                    }
                )

                add(
                    TvSheetAction(
                        id = "season_options",
                        title = s.detailSeasonOptionsTitle(seasonNum),
                        subtitle = s.detailSeasonOptionsSubtitle,
                        icon = KelpIconType.SERIES
                    ) {
                        val activeSeasonObj = currentDetail.tvDetail?.seasons?.firstOrNull { it.seasonNumber == seasonNum }
                            ?: TvSeason(
                                seasonNumber = seasonNum,
                                name = s.seasonNumberLabel(seasonNum),
                                episodeCount = currentDetail.episodes.size
                            )
                        longPressedEpisode = null
                        longPressedSeason = activeSeasonObj
                    }
                )
            }
            TvTrappedSideSheetDialog(
                title = "${ep.episodeNumber}. ${ep.name.ifBlank { s.episodeNumberLabel(ep.episodeNumber) }}",
                subtitle = "${summary.title} • $epCode",
                actions = epActions,
                onDismiss = { longPressedEpisode = null }
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvDetailOverviewStep(
    currentDetail: ContentDetailViewState,
    httpClient: HttpClient,
    isSeries: Boolean,
    collectionCount: Int,
    movieProgress: WatchedItem?,
    offlineMovieItem: OfflineDownloadItem?,
    offlineShowCompletedCount: Int,
    primaryActionFocusRequester: FocusRequester,
    backButtonFocusRequester: FocusRequester,
    onPrimaryAction: () -> Unit,
    onOpenCollections: () -> Unit,
    onOpenMoreSheet: () -> Unit
) {
    val s = kelpStrings()
    val summary = currentDetail.summary

    LaunchedEffect(summary.id) {
        delay(40)
        runCatching { primaryActionFocusRequester.requestFocus() }
    }

    val movieResumeSec = if (movieProgress?.status == WatchedStatus.IN_PROGRESS) {
        movieProgress.watchedDurationSeconds ?: 0
    } else 0
    val isMovieWatched = movieProgress?.status == WatchedStatus.WATCHED
    val isMovieOfflineCompleted = offlineMovieItem?.isCompleted == true

    val tagsText = remember(currentDetail, isMovieWatched, movieResumeSec, offlineMovieItem, offlineShowCompletedCount, s) {
        val base = buildDetailMetadataTags(currentDetail, s)
        buildList {
            if (base.isNotBlank()) add(base)
            when {
                !isSeries && movieResumeSec > 0 -> add(s.mediaInProgress)
                !isSeries && isMovieWatched -> add(s.mediaWatched)
            }
            if (!isSeries && offlineMovieItem != null && offlineMovieItem.isCompleted) {
                add(s.detailOfflineMovieMeta(offlineMovieItem.sizeLabel))
            } else if (isSeries && offlineShowCompletedCount > 0) {
                add(s.detailOfflineEpisodesMeta(offlineShowCompletedCount))
            }
        }.joinToString("  •  ")
    }

    val overviewText = remember(currentDetail, s) {
        currentDetail.movieDetail?.overview?.takeIf { it.isNotBlank() }
            ?: currentDetail.tvDetail?.overview?.takeIf { it.isNotBlank() }
            ?: summary.overview.ifBlank { s.detailNoOverview }
    }

    val primaryButtonLabel = when {
        isSeries -> s.detailSelectEpisode
        isMovieOfflineCompleted && movieResumeSec > 0 -> s.detailPlayOfflineResume(formatResumeClock(movieResumeSec))
        isMovieOfflineCompleted -> s.detailPlayOffline
        movieResumeSec > 0 -> s.detailResumeFrom(formatResumeClock(movieResumeSec))
        isMovieWatched -> s.detailPlayAgain
        else -> s.detailPlayMovie
    }
    val primaryButtonIcon = when {
        isSeries -> KelpIconType.SERIES
        isMovieOfflineCompleted -> KelpIconType.OFFLINE_CHECK
        else -> KelpIconType.PLAY
    }

    data class OverviewBtn(val label: String, val icon: KelpIconType, val onClick: () -> Unit)

    val buttons = listOf(
        OverviewBtn(primaryButtonLabel, primaryButtonIcon, onPrimaryAction),
        OverviewBtn(
            label = if (collectionCount > 0) s.detailInCollections(collectionCount) else s.detailSaveToCollection,
            icon = if (collectionCount > 0) KelpIconType.CHECK else KelpIconType.COLLECTION,
            onClick = onOpenCollections
        ),
        OverviewBtn(s.commonMore, KelpIconType.MORE_VERT, onOpenMoreSheet)
    )
    val btnRequesters = remember(buttons.size) { List(buttons.size) { FocusRequester() } }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .widthIn(max = 760.dp),
        verticalArrangement = Arrangement.Center
    ) {
        if (!currentDetail.clearLogoUrl.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .widthIn(max = 340.dp)
                    .height(92.dp),
                contentAlignment = Alignment.BottomStart
            ) {
                KelpAsyncImage(
                    url = currentDetail.clearLogoUrl,
                    contentDescription = summary.title,
                    httpClient = httpClient,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            Text(
                text = summary.title,
                color = Color.White,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (tagsText.isNotBlank()) {
            Text(
                text = tagsText,
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(12.dp))
        }

        Text(
            text = overviewText,
            color = Color.White.copy(alpha = 0.76f),
            fontSize = 14.sp,
            lineHeight = 20.sp,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 560.dp)
        )

        Spacer(modifier = Modifier.height(24.dp))

        // Clean single-row button bar with strictly deterministic D-pad navigation
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            buttons.forEachIndexed { idx, btn ->
                TvMonochromeActionButton(
                    label = btn.label,
                    icon = btn.icon,
                    onClick = btn.onClick,
                    modifier = Modifier
                        .then(if (idx == 0) Modifier.focusRequester(primaryActionFocusRequester) else Modifier)
                        .focusRequester(btnRequesters[idx])
                        .onPreviewKeyEvent { ev ->
                            if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                            when (ev.nativeKeyEvent.keyCode) {
                                KeyEvent.KEYCODE_DPAD_UP -> {
                                    runCatching { backButtonFocusRequester.requestFocus() }
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_DOWN -> true
                                KeyEvent.KEYCODE_DPAD_LEFT -> {
                                    if (idx > 0) runCatching { btnRequesters[idx - 1].requestFocus() }
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                    if (idx < buttons.lastIndex) runCatching { btnRequesters[idx + 1].requestFocus() }
                                    true
                                }
                                else -> false
                            }
                        }
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvDetailSeasonsStep(
    seriesTitle: String,
    seasons: List<TvSeason>,
    selectedSeasonNumber: Int,
    seasonProgressMap: Map<Int, List<WatchedItem>>,
    offlineSeasonCounts: Map<Int, Int>,
    isLoading: Boolean,
    firstItemFocusRequester: FocusRequester,
    backButtonFocusRequester: FocusRequester,
    onSelectSeason: (TvSeason) -> Unit,
    onLongClickSeason: (TvSeason) -> Unit
) {
    val s = kelpStrings()
    val listState = rememberLazyListState()
    val itemRequesters = remember(seasons.size) { List(seasons.size) { FocusRequester() } }

    LaunchedEffect(seasons.size) {
        if (seasons.isNotEmpty()) {
            val targetIdx = seasons.indexOfFirst { it.seasonNumber == selectedSeasonNumber }.coerceAtLeast(0)
            listState.scrollToItem(targetIdx)
            delay(40)
            runCatching { itemRequesters[targetIdx].requestFocus() }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(460.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = s.detailTitleSelectSeason(seriesTitle),
            color = Color.White.copy(alpha = 0.65f),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 32.dp)
            ) {
                Text(
                    text = s.detailLoadingSeasons,
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 14.sp
                )
            }
        } else if (seasons.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 32.dp)
            ) {
                Text(
                    text = s.detailNoSeasons,
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 14.sp
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                itemsIndexed(seasons, key = { _, season -> season.seasonNumber }) { index, season ->
                    val seasonTitle = season.name.ifBlank { s.seasonNumberLabel(season.seasonNumber) }
                    val yearPart = season.airDate?.take(4)?.takeIf { it.isNotBlank() }
                    val seasonItems = seasonProgressMap[season.seasonNumber].orEmpty()
                    val hasInProgress = seasonItems.any {
                        it.status == WatchedStatus.IN_PROGRESS && (it.watchedDurationSeconds ?: 0) > 0
                    }
                    val watchedCount = seasonItems.count { it.status == WatchedStatus.WATCHED }
                    val allWatched = season.episodeCount > 0 && watchedCount >= season.episodeCount
                    val statusPart = when {
                        hasInProgress || (watchedCount > 0 && !allWatched) -> s.mediaInProgress
                        allWatched -> s.mediaWatched
                        else -> null
                    }
                    val offCount = offlineSeasonCounts[season.seasonNumber] ?: 0
                    val trailingLabel = buildString {
                        if (offCount > 0) append(s.detailOfflineShortCount(offCount))
                        if (statusPart != null) {
                            if (isNotEmpty()) append(" • ")
                            append(statusPart)
                        }
                        if (season.episodeCount > 0) {
                            if (isNotEmpty()) append(" • ")
                            append(s.episodesCount(season.episodeCount))
                        }
                        if (yearPart != null) {
                            if (isNotEmpty()) append(" • ")
                            append(yearPart)
                        }
                    }

                    ListItem(
                        selected = false,
                        onClick = { onSelectSeason(season) },
                        onLongClick = { onLongClickSeason(season) },
                        headlineContent = {
                            Text(
                                text = seasonTitle,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        trailingContent = if (trailingLabel.isNotBlank()) {
                            {
                                Text(
                                    text = trailingLabel,
                                    fontSize = 12.sp
                                )
                            }
                        } else null,
                        colors = tvMonochromeListItemColors(),
                        scale = ListItemDefaults.scale(focusedScale = 1.0f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (index == 0) Modifier.focusRequester(firstItemFocusRequester) else Modifier
                            )
                            .focusRequester(itemRequesters[index])
                            .onPreviewKeyEvent { event ->
                                if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                when (event.nativeKeyEvent.keyCode) {
                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                        if (index == 0) {
                                            runCatching { backButtonFocusRequester.requestFocus() }
                                            true
                                        } else {
                                            false
                                        }
                                    }
                                    KeyEvent.KEYCODE_DPAD_DOWN -> index == seasons.lastIndex
                                    KeyEvent.KEYCODE_DPAD_LEFT,
                                    KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                    KeyEvent.KEYCODE_MENU,
                                    KeyEvent.KEYCODE_INFO,
                                    KeyEvent.KEYCODE_BOOKMARK -> {
                                        onLongClickSeason(season)
                                        true
                                    }
                                    else -> false
                                }
                            }
                    )
                }
            }

            Text(
                text = s.detailLongPressHint,
                color = Color.White.copy(alpha = 0.42f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Normal
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvDetailEpisodesStep(
    seriesTitle: String,
    seasonNumber: Int,
    initialEpisodeNumber: Int,
    episodes: List<TvEpisode>,
    fallbackBackdropUrl: String?,
    httpClient: HttpClient,
    isLoading: Boolean,
    episodeProgressMap: Map<Int, WatchedItem>,
    offlineEpisodeMap: Map<Int, OfflineDownloadItem>,
    offlineLiveProgress: Map<String, OfflineDownloadLiveProgress>,
    firstItemFocusRequester: FocusRequester,
    backButtonFocusRequester: FocusRequester,
    onSelectEpisode: (TvEpisode) -> Unit,
    onLongClickEpisode: (TvEpisode) -> Unit
) {
    val s = kelpStrings()
    val listState = rememberLazyListState()
    var focusedEpisodeIndex by remember(seasonNumber, episodes.size) { mutableIntStateOf(0) }
    val itemRequesters = remember(seasonNumber, episodes.size) { List(episodes.size) { FocusRequester() } }

    LaunchedEffect(seasonNumber, episodes.size) {
        if (episodes.isNotEmpty()) {
            val targetIdx = episodes
                .indexOfFirst { it.episodeNumber == initialEpisodeNumber }
                .takeIf { it >= 0 }
                ?: episodes.indexOfFirst {
                    val p = episodeProgressMap[it.episodeNumber]
                    p?.status == WatchedStatus.IN_PROGRESS && (p.watchedDurationSeconds ?: 0) > 0
                }.coerceAtLeast(0)
            focusedEpisodeIndex = targetIdx
            listState.scrollToItem(targetIdx)
            delay(40)
            runCatching { itemRequesters[targetIdx].requestFocus() }
        }
    }

    val focusedEpisode = episodes.getOrNull(focusedEpisodeIndex) ?: episodes.firstOrNull()

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(36.dp)
    ) {
        Column(
            modifier = Modifier
                .width(440.dp)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = s.detailTitleSeason(seriesTitle, seasonNumber),
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (isLoading && episodes.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(vertical = 32.dp)
                ) {
                    Text(
                        text = s.detailLoadingEpisodes,
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 14.sp
                    )
                }
            } else if (episodes.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(vertical = 32.dp)
                ) {
                    Text(
                        text = s.detailNoEpisodesInSeason,
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 14.sp
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    itemsIndexed(episodes, key = { _, ep -> ep.episodeNumber }) { index, ep ->
                        val epProgress = episodeProgressMap[ep.episodeNumber]
                        val epOffline = offlineEpisodeMap[ep.episodeNumber]
                        val epLive = epOffline?.let { offlineLiveProgress[it.id] }
                        val epResumeSec = if (epProgress?.status == WatchedStatus.IN_PROGRESS) {
                            epProgress.watchedDurationSeconds ?: 0
                        } else 0
                        val isInProgress = epResumeSec > 0
                        val isWatched = epProgress?.status == WatchedStatus.WATCHED
                        val epName = ep.name.ifBlank { s.episodeNumberLabel(ep.episodeNumber) }
                        val epRuntime = ep.runtime ?: 0
                        val offlineTag = when {
                            epOffline == null -> null
                            epOffline.isCompleted -> s.mediaOfflineBadge
                            epOffline.status == OfflineDownloadStatus.DOWNLOADING ->
                                "${((epLive?.fraction ?: epOffline.progressFraction) * 100f).roundToInt()} %"
                            epOffline.isActive -> s.offlineQueueBadge
                            epOffline.status == OfflineDownloadStatus.PAUSED -> s.offlinePauseBadge
                            else -> s.offlineErrorBadge
                        }
                        val trailingInfo = buildString {
                            if (offlineTag != null) append(offlineTag)
                            when {
                                isInProgress -> {
                                    if (isNotEmpty()) append(" • ")
                                    append(s.mediaInProgress)
                                }
                                isWatched -> {
                                    if (isNotEmpty()) append(" • ")
                                    append(s.mediaWatched)
                                }
                            }
                            if (epRuntime > 0) {
                                if (isNotEmpty()) append(" • ")
                                append("${epRuntime}${s.mediaMinutesShort}")
                            }
                        }

                        ListItem(
                            selected = index == focusedEpisodeIndex,
                            onClick = { onSelectEpisode(ep) },
                            onLongClick = { onLongClickEpisode(ep) },
                            headlineContent = {
                                Text(
                                    text = "${ep.episodeNumber}. $epName",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            supportingContent = if (isInProgress) {
                                {
                                    Text(
                                        text = s.detailResumeFrom(formatResumeClock(epResumeSec)),
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            } else null,
                            trailingContent = if (trailingInfo.isNotBlank()) {
                                {
                                    Text(
                                        text = trailingInfo,
                                        fontSize = 11.sp,
                                        fontWeight = if (isInProgress || epOffline?.isCompleted == true) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            } else null,
                            colors = tvMonochromeListItemColors(),
                            scale = ListItemDefaults.scale(focusedScale = 1.0f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (index == 0) Modifier.focusRequester(firstItemFocusRequester) else Modifier
                                )
                                .focusRequester(itemRequesters[index])
                                .onFocusChanged { state ->
                                    if (state.isFocused) {
                                        focusedEpisodeIndex = index
                                    }
                                }
                                .onPreviewKeyEvent { event ->
                                    if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (event.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                            if (index == 0) {
                                                runCatching { backButtonFocusRequester.requestFocus() }
                                                true
                                            } else {
                                                false
                                            }
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> index == episodes.lastIndex
                                        KeyEvent.KEYCODE_DPAD_LEFT,
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                        KeyEvent.KEYCODE_MENU,
                                        KeyEvent.KEYCODE_INFO,
                                        KeyEvent.KEYCODE_BOOKMARK -> {
                                            onLongClickEpisode(ep)
                                            true
                                        }
                                        else -> false
                                    }
                                }
                        )
                    }
                }

                Text(
                    text = s.detailLongPressHint,
                    color = Color.White.copy(alpha = 0.42f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Normal
                )
            }
        }

        // Right Column: Clean Focused Episode Preview ONLY (16:9 still image + title + metadata + synopsis, zero buttons)
        if (focusedEpisode != null) {
            val focusedProgress = episodeProgressMap[focusedEpisode.episodeNumber]
            val focusedOffline = offlineEpisodeMap[focusedEpisode.episodeNumber]
            val focusedResumeSec = if (focusedProgress?.status == WatchedStatus.IN_PROGRESS) {
                focusedProgress.watchedDurationSeconds ?: 0
            } else 0
            val focusedIsInProgress = focusedResumeSec > 0
            val focusedIsWatched = focusedProgress?.status == WatchedStatus.WATCHED
            val focusedProgressFraction = (focusedProgress?.progress?.toFloat() ?: 0f).coerceIn(0f, 1f)
            val focusedIsOfflineReady = focusedOffline?.isCompleted == true

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val stillUrl = focusedEpisode.fullStillUrl ?: fallbackBackdropUrl
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 420.dp)
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF141414))
                        .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                ) {
                    TvAsyncPoster(
                        url = stillUrl,
                        httpClient = httpClient,
                        titleFallback = focusedEpisode.name,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    if (focusedIsOfflineReady) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.White)
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "${s.mediaOfflineBadge} • ${focusedOffline.sizeLabel}",
                                color = Color.Black,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }
                    if (focusedIsInProgress && focusedProgressFraction > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .align(Alignment.BottomStart)
                                .background(Color.White.copy(alpha = 0.25f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(focusedProgressFraction)
                                    .background(Color.White)
                            )
                        }
                    }
                }

                val epCode = "S${seasonNumber.toString().padStart(2, '0')}E${focusedEpisode.episodeNumber.toString().padStart(2, '0')}"
                val focusedRuntime = focusedEpisode.runtime ?: 0
                val epMeta = buildList {
                    add(epCode)
                    if (focusedIsOfflineReady) add(s.detailOfflineSavedSize(focusedOffline.sizeLabel))
                    when {
                        focusedIsInProgress -> add(s.detailInProgressFrom(formatResumeClock(focusedResumeSec)))
                        focusedIsWatched -> add(s.mediaWatched)
                    }
                    if (focusedRuntime > 0) add(s.durationMinutes(focusedRuntime))
                    val epYear = focusedEpisode.airDate?.take(4)?.takeIf { it.isNotBlank() }
                    if (epYear != null) add(epYear)
                    if (focusedEpisode.voteAverage > 0.0) {
                        add(s.detailRatingLabel((focusedEpisode.voteAverage * 10).roundToInt()))
                    }
                }.joinToString("  •  ")

                Text(
                    text = "${focusedEpisode.episodeNumber}. ${focusedEpisode.name.ifBlank { s.episodeNumberLabel(focusedEpisode.episodeNumber) }}",
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = epMeta,
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )

                Text(
                    text = focusedEpisode.overview.ifBlank { s.detailNoEpisodeOverview },
                    color = Color.White.copy(alpha = 0.80f),
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun TvDetailCollectionPickerModal(
    mediaTitle: String,
    collections: List<MediaList>,
    selectedIds: Set<String>,
    onToggleCollection: (String) -> Unit,
    onCreateCollection: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val s = kelpStrings()
    var showCreate by remember { mutableStateOf(false) }
    if (!showCreate) {
        val actions = buildList {
            collections.forEach { list ->
                val checked = list.id in selectedIds
                val displayName = if (KelpI18n.isDefaultFavoritesName(list.name)) s.collectionFavorites else list.name
                add(
                    TvSheetAction(
                        id = "col_${list.id}",
                        title = displayName,
                        trailing = if (checked) s.commonAdded else s.commonAdd,
                        icon = if (list.id == "favorites") KelpIconType.HEART else KelpIconType.COLLECTION,
                        selected = checked
                    ) { onToggleCollection(list.id) }
                )
            }
            add(
                TvSheetAction(
                    id = "create_new",
                    title = s.collectionNewEllipsis,
                    subtitle = s.collectionCreateAndAdd,
                    icon = KelpIconType.PLUS
                ) { showCreate = true }
            )
        }
        TvTrappedSideSheetDialog(
            title = s.detailAddToCollection,
            subtitle = mediaTitle,
            actions = actions,
            onDismiss = onDismiss
        )
    } else {
        TvCreateCollectionDialog(
            existingNames = collections.map { it.name.lowercase() }.toSet(),
            onCreate = { newName ->
                onCreateCollection(newName)
                showCreate = false
            },
            onDismiss = { showCreate = false }
        )
    }
}

private fun formatResumeClock(totalSeconds: Int): String {
    val safeSec = totalSeconds.coerceAtLeast(0)
    val hours = safeSec / 3600
    val minutes = (safeSec % 3600) / 60
    val seconds = safeSec % 60
    return if (hours > 0) {
        "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    } else {
        "${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    }
}

/**
 * Overhauled 10-foot Android TV Stream Picker inside an isolated OS `Dialog`:
 * - Zero focus leaks to the detail screen behind; Back dismisses cleanly.
 * - Clean separation of Play vs Offline Download modes (no download toggle cluttering Play mode).
 * - Live addon search progress bar, dynamic quick filters with counts, intelligent sort switcher,
 *   structured high-contrast stream cards (Resolution block + CZ/SK/HDR/Codec/Audio pills + Size/Bitrate),
 *   and a full-filename inspector footer so nothing is ever lost to ellipsis.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvStreamPickerOverlay(
    controller: KelpAppController
) {
    val s = kelpStrings()
    val detailState by controller.detailState.collectAsState()
    val currentDetail = detailState ?: return
    val streamSearchState by controller.streamSearchState.collectAsState()
    val offlineDownloads by controller.offlineDownloads.collectAsState()
    val sortMode by controller.streamPickerSortMode.collectAsState()

    val rawOnlineStreams = streamSearchState?.streams ?: emptyList()
    val completedAddons = streamSearchState?.completedAddons ?: 0
    val totalAddons = streamSearchState?.totalAddons ?: 0
    val isLoading = streamSearchState == null || !streamSearchState!!.isFinished
    val pickerMode = currentDetail.streamPickerMode
    val isDownloadMode = pickerMode != StreamPickerMode.PLAY

    val completedOfflineItem = remember(
        offlineDownloads,
        currentDetail.summary,
        currentDetail.selectedSeason,
        currentDetail.selectedEpisode
    ) {
        val tmdbId = currentDetail.summary.tmdbId ?: currentDetail.summary.id.hashCode()
        controller.getCompletedOfflineItem(
            mediaType = currentDetail.summary.type,
            tmdbId = tmdbId,
            seasonNumber = if (currentDetail.summary.type == MediaType.SERIES) currentDetail.selectedSeason else null,
            episodeNumber = if (currentDetail.summary.type == MediaType.SERIES) currentDetail.selectedEpisode else null
        )
    }

    val allStreams = remember(rawOnlineStreams, completedOfflineItem, pickerMode) {
        if (pickerMode == StreamPickerMode.PLAY && completedOfflineItem != null) {
            listOf(completedOfflineItem.toResolvedOfflineStream()) + rawOnlineStreams
        } else {
            rawOnlineStreams
        }
    }

    var activeFilter by remember(currentDetail.summary.id, currentDetail.selectedSeason, currentDetail.selectedEpisode, pickerMode) {
        mutableStateOf(StreamQuickFilter.ALL)
    }

    val filterCounts = remember(allStreams) {
        StreamQuickFilter.entries.associateWith { filter ->
            if (filter == StreamQuickFilter.ALL) {
                allStreams.size
            } else {
                allStreams.count { s ->
                    s.sourceAddonId != "kelp_offline" && filter.matches(s.resolvedTags(), isOfflineCopy = false)
                }
            }
        }
    }

    val visibleFilters = remember(filterCounts, activeFilter) {
        StreamQuickFilter.entries.filter { filter ->
            filter == StreamQuickFilter.ALL || filter == activeFilter || (filterCounts[filter] ?: 0) > 0
        }
    }

    val installedAddons by controller.addonRegistry.installedAddons.collectAsState()
    val addonPriorityById = remember(installedAddons) {
        installedAddons.associate { it.manifest.id to it.priority }
    }

    val displayedStreams = remember(allStreams, activeFilter, sortMode, isDownloadMode, addonPriorityById) {
        val filtered = allStreams.filter { s ->
            activeFilter.matches(s.resolvedTags(), isOfflineCopy = s.sourceAddonId == "kelp_offline")
        }
        StreamProcessor.sortStreams(
            streams = filtered,
            sortMode = sortMode,
            isDownloadMode = isDownloadMode,
            addonPriorityById = addonPriorityById
        )
    }

    // Highlight the #1 intelligently recommended non-offline, non-CAM stream
    val topRecommendedStreamId = remember(displayedStreams, sortMode) {
        if (sortMode == StreamSortMode.RECOMMENDED) {
            displayedStreams.firstOrNull {
                it.sourceAddonId != "kelp_offline" && !it.resolvedTags().isLowQualityCam
            }?.id
        } else null
    }

    var focusedStream by remember(displayedStreams) { mutableStateOf(displayedStreams.firstOrNull()) }
    var externalPlayerTargetStream by remember(pickerMode) { mutableStateOf<ResolvedStream?>(null) }

    Dialog(
        onDismissRequest = { controller.closeStreamSelectModal() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        val closeButtonFocusRequester = remember { FocusRequester() }
        val filterFocusRequesters = remember(visibleFilters.size) { List(visibleFilters.size) { FocusRequester() } }
        val sortButtonFocusRequester = remember { FocusRequester() }
        val firstStreamFocusRequester = remember { FocusRequester() }
        val listState = rememberLazyListState()

        // Only auto-focus index 0 ONCE per filter/sort/mode change so late-arriving addons never yank user focus
        var hasAutoFocusedList by remember(pickerMode, activeFilter, sortMode) { mutableStateOf(false) }

        LaunchedEffect(displayedStreams.isNotEmpty(), pickerMode, activeFilter, sortMode) {
            if (displayedStreams.isNotEmpty() && !hasAutoFocusedList) {
                withFrameNanos { }
                delay(30)
                runCatching { firstStreamFocusRequester.requestFocus() }
                hasAutoFocusedList = true
            } else if (displayedStreams.isEmpty() && !hasAutoFocusedList) {
                withFrameNanos { }
                delay(30)
                runCatching { closeButtonFocusRequester.requestFocus() }
            }
        }

        val episodeSubtitle = if (currentDetail.summary.type == MediaType.SERIES) {
            val sCode = currentDetail.selectedSeason.toString().padStart(2, '0')
            val eCode = currentDetail.selectedEpisode.toString().padStart(2, '0')
            "  •  S${sCode}E${eCode}"
        } else {
            ""
        }

        val liveProgressFraction = if (isLoading && totalAddons > 0) {
            (completedAddons.toFloat() / totalAddons.toFloat()).coerceIn(0.12f, 0.96f)
        } else if (isLoading) {
            0.25f
        } else {
            1f
        }
        val animatedProgress by animateFloatAsState(
            targetValue = liveProgressFraction,
            animationSpec = tween(220),
            label = "tvStreamSearchProgress"
        )

        val pickerSubtitle = when {
            isLoading && totalAddons > 0 ->
                s.streamSearchedAddonsFound(completedAddons, totalAddons, allStreams.size)
            isLoading -> s.streamSearchingAddons
            pickerMode == StreamPickerMode.PLAY ->
                if (activeFilter == StreamQuickFilter.ALL) {
                    s.streamSelectToPlay(displayedStreams.size)
                } else {
                    s.streamShownOfTotal(displayedStreams.size, allStreams.size, activeFilter.localizedLabel(s))
                }
            pickerMode == StreamPickerMode.DOWNLOAD_SINGLE ->
                s.streamSelectToDownload(displayedStreams.size)
            pickerMode is StreamPickerMode.DOWNLOAD_SEASON_BATCH ->
                s.streamSelectBatchPattern(pickerMode.episodesToDownload.size)
            else ->
                s.streamSelectForOfflineStart(displayedStreams.size)
        }

        val primaryActionText = when (pickerMode) {
            StreamPickerMode.PLAY -> s.streamActionPlay
            StreamPickerMode.DOWNLOAD_SINGLE -> s.streamActionDownload
            is StreamPickerMode.DOWNLOAD_SEASON_BATCH -> s.streamActionUsePattern
            is StreamPickerMode.ASSIGN_OFFLINE_ITEM -> s.streamActionDownload
        }

        val activeFilterIdx = visibleFilters.indexOf(activeFilter).coerceAtLeast(0)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f)),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(max = 860.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 36.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 1. Header Row: Title + Live Addon Status + Close Button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "${currentDetail.summary.title}$episodeSubtitle",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = pickerSubtitle,
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    TvMonochromeActionButton(
                        label = s.commonClose,
                        icon = KelpIconType.CLOSE,
                        onClick = { controller.closeStreamSelectModal() },
                        modifier = Modifier
                            .focusRequester(closeButtonFocusRequester)
                            .onPreviewKeyEvent { event ->
                                if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                when (event.nativeKeyEvent.keyCode) {
                                    KeyEvent.KEYCODE_DPAD_UP,
                                    KeyEvent.KEYCODE_DPAD_LEFT,
                                    KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                                        runCatching { filterFocusRequesters[activeFilterIdx].requestFocus() }
                                            .onFailure { runCatching { sortButtonFocusRequester.requestFocus() } }
                                        true
                                    }
                                    else -> false
                                }
                            }
                    )
                }

                // Subtle live addon search progress indicator
                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(Color.White.copy(alpha = 0.12f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(animatedProgress)
                                .background(Color.White.copy(alpha = 0.85f))
                        )
                    }
                }

                // 2. Dynamic Filter Chips + Sort Switcher Row (zero download toggle clutter!)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        visibleFilters.forEachIndexed { idx, filter ->
                            val isSelected = activeFilter == filter
                            val count = filterCounts[filter] ?: 0
                            val filterLabel = filter.localizedLabel(s)
                            val chipLabel = if (allStreams.isNotEmpty()) "$filterLabel ($count)" else filterLabel
                            TvStreamPickerPill(
                                label = chipLabel,
                                selected = isSelected,
                                onClick = { activeFilter = filter },
                                modifier = Modifier
                                    .focusRequester(filterFocusRequesters[idx])
                                    .onPreviewKeyEvent { event ->
                                        if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                        when (event.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                runCatching { closeButtonFocusRequester.requestFocus() }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                if (displayedStreams.isNotEmpty()) {
                                                    runCatching { firstStreamFocusRequester.requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                if (idx > 0) runCatching { filterFocusRequesters[idx - 1].requestFocus() }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                if (idx < visibleFilters.lastIndex) {
                                                    runCatching { filterFocusRequesters[idx + 1].requestFocus() }
                                                } else {
                                                    runCatching { sortButtonFocusRequester.requestFocus() }
                                                }
                                                true
                                            }
                                            else -> false
                                        }
                                    }
                            )
                        }
                    }

                    TvStreamPickerPill(
                        label = s.streamSortChip(sortMode.localizedLabel(s)),
                        selected = sortMode != StreamSortMode.RECOMMENDED,
                        icon = KelpIconType.SORT,
                        onClick = {
                            val modes = StreamSortMode.entries
                            val next = modes[(sortMode.ordinal + 1) % modes.size]
                            controller.setStreamPickerSortMode(next)
                        },
                        modifier = Modifier
                            .focusRequester(sortButtonFocusRequester)
                            .onPreviewKeyEvent { event ->
                                if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                when (event.nativeKeyEvent.keyCode) {
                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                        runCatching { closeButtonFocusRequester.requestFocus() }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                                        if (displayedStreams.isNotEmpty()) {
                                            runCatching { firstStreamFocusRequester.requestFocus() }
                                        }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                                        runCatching { filterFocusRequesters.last().requestFocus() }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                    else -> false
                                }
                            }
                    )
                }

                // 3. Streams List
                if (isLoading && displayedStreams.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = s.streamSearchingAvailable,
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 15.sp
                        )
                    }
                } else if (displayedStreams.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (allStreams.isEmpty()) {
                                s.streamNoStreamsFound
                            } else {
                                s.streamNoneMatchFilter(activeFilter.localizedLabel(s))
                            },
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                        contentPadding = PaddingValues(vertical = 2.dp)
                    ) {
                        itemsIndexed(displayedStreams, key = { i, st -> "${st.sourceAddonId}_${st.id}_$i" }) { index, stream ->
                            val isOfflineCopy = stream.sourceAddonId == "kelp_offline"
                            val isTopRecommended = !isOfflineCopy && stream.id == topRecommendedStreamId
                            TvRichStreamCard(
                                stream = stream,
                                actionLabel = if (isOfflineCopy) s.detailPlayOffline else primaryActionText,
                                isOfflinePinned = isOfflineCopy,
                                isTopRecommended = isTopRecommended,
                                onFocused = { focusedStream = stream },
                                onClick = { controller.onStreamSelectedInPicker(stream) },
                                onLongClick = if (pickerMode == StreamPickerMode.PLAY) {
                                    { externalPlayerTargetStream = stream }
                                } else {
                                    null
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (index == 0) Modifier.focusRequester(firstStreamFocusRequester) else Modifier)
                                    .onPreviewKeyEvent { event ->
                                        if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                        when (event.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_MENU,
                                            KeyEvent.KEYCODE_INFO,
                                            KeyEvent.KEYCODE_BOOKMARK -> {
                                                if (pickerMode == StreamPickerMode.PLAY) {
                                                    externalPlayerTargetStream = stream
                                                    true
                                                } else false
                                            }
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                if (index == 0) {
                                                    runCatching { filterFocusRequesters[activeFilterIdx].requestFocus() }
                                                    true
                                                } else false
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> index == displayedStreams.lastIndex
                                            KeyEvent.KEYCODE_DPAD_LEFT,
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                            else -> false
                                        }
                                    }
                            )
                        }
                    }

                    // 4. Full Unwrapped Filename & Technical Inspector Footer
                    focusedStream?.let { current ->
                        val fTags = current.resolvedTags()
                        val isOff = current.sourceAddonId == "kelp_offline"
                        val techMeta = buildList {
                            if (!isOff && current.sourceAddonName.isNotBlank()) add(current.sourceAddonName)
                            if (fTags.container.isNotBlank()) add(fTags.container)
                            if (current.externalSubtitles.isNotEmpty()) {
                                add(s.streamExtSubtitlesShort(current.externalSubtitles.size))
                            }
                            if (current.isVeryHighBitrate) add(s.streamHighBitrateWarning)
                            add(s.streamOkActionHint(if (isOff) s.detailPlayOffline else primaryActionText))
                            if (pickerMode == StreamPickerMode.PLAY) {
                                add(s.streamLongPressExternalHintTv)
                            }
                            add(s.commonBackToClose)
                        }.joinToString("  •  ")

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF101010))
                                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = current.title,
                                color = Color.White.copy(alpha = 0.90f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = techMeta,
                                color = Color.White.copy(alpha = 0.52f),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        externalPlayerTargetStream?.let { targetStream ->
            val installedPlayers = remember(targetStream.id) { controller.getInstalledExternalPlayers() }
            val sheetActions = buildList {
                add(
                    TvSheetAction(
                        id = "play_kelp",
                        title = s.externalPlayerPlayInKelp,
                        icon = KelpIconType.PLAY
                    ) {
                        externalPlayerTargetStream = null
                        controller.onStreamSelectedInPicker(targetStream)
                    }
                )
                installedPlayers.forEach { app ->
                    add(
                        TvSheetAction(
                            id = "ext_${app.id}",
                            title = s.externalPlayerOpenWith(app.displayName),
                            icon = KelpIconType.EXTERNAL_OPEN
                        ) {
                            externalPlayerTargetStream = null
                            controller.openStreamInExternalPlayer(
                                summary = currentDetail.summary,
                                stream = targetStream,
                                targetAppId = app.id,
                                season = currentDetail.selectedSeason,
                                episode = currentDetail.selectedEpisode
                            )
                        }
                    )
                }
                add(
                    TvSheetAction(
                        id = "ext_chooser",
                        title = s.externalPlayerOpenChooser,
                        icon = KelpIconType.EXTERNAL_OPEN
                    ) {
                        externalPlayerTargetStream = null
                        controller.openStreamInExternalPlayer(
                            summary = currentDetail.summary,
                            stream = targetStream,
                            targetAppId = null,
                            season = currentDetail.selectedSeason,
                            episode = currentDetail.selectedEpisode
                        )
                    }
                )
            }
            TvTrappedSideSheetDialog(
                title = s.externalPlayerMenuTitle,
                subtitle = targetStream.title,
                actions = sheetActions,
                onDismiss = { externalPlayerTargetStream = null }
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvStreamPickerPill(
    label: String,
    selected: Boolean,
    icon: KelpIconType? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color.White.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.07f),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black
        ),
        border = ClickableSurfaceDefaults.border(
            border = if (selected) {
                Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.48f)), shape = RoundedCornerShape(6.dp))
            } else {
                Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)), shape = RoundedCornerShape(6.dp))
            },
            focusedBorder = Border.None
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        modifier = modifier.onFocusChanged { isFocused = it.isFocused }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                KelpIcon(icon = icon, color = if (isFocused) Color.Black else Color.White, size = 12.dp)
            }
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvRichStreamCard(
    stream: ResolvedStream,
    actionLabel: String = kelpStrings().streamActionPlay,
    isOfflinePinned: Boolean = false,
    isTopRecommended: Boolean = false,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val s = kelpStrings()
    val tags = remember(stream) { stream.resolvedTags() }
    var isFocused by remember { mutableStateOf(false) }

    val primaryFg = if (isFocused) Color.Black else Color.White
    val secondaryFg = if (isFocused) Color.Black.copy(alpha = 0.68f) else Color.White.copy(alpha = 0.62f)
    val dividerColor = if (isFocused) Color.Black.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.12f)

    val resolutionText = if (isOfflinePinned) s.mediaOfflineBadge else tags.shortResolutionLabel
    val sourceSubText = when {
        isOfflinePinned -> s.streamBadgeStored
        tags.sourceBadge.isNotBlank() -> tags.sourceBadge.uppercase()
        tags.container.isNotBlank() -> tags.container
        else -> ""
    }

    val badges = remember(tags, isOfflinePinned, isTopRecommended, stream.isP2pTorrent, stream.seeders, s) {
        buildList<Pair<String, Boolean>> {
            if (isOfflinePinned) {
                add(s.streamBadgeOnDevice to true)
            }
            if (stream.isP2pTorrent) {
                val p2pTag = if (stream.seeders > 0) "P2P • ${stream.seeders}" else "P2P"
                add(p2pTag to false)
            }
            val langBadge = tags.localizedLanguageBadge(s)
            if (langBadge.isNotBlank()) {
                add(langBadge to (tags.hasCzOrSkAudio || tags.hasCzOrSkSubtitles))
            }
            if (isTopRecommended) {
                add(s.streamBadgeRecommended to false)
            }
            if (tags.isLowQualityCam) {
                add(s.streamBadgeLowQuality to false)
            }
            if (tags.is3D) {
                add("3D" to false)
            }
            if (tags.hdrDisplayLabel.isNotBlank()) {
                add(tags.hdrDisplayLabel to false)
            }
            if (tags.videoCodec.isNotBlank()) {
                val codecLabel = if (tags.bitDepth == "10bit" || tags.bitDepth == "12bit") {
                    "${tags.videoCodec} ${tags.bitDepth}"
                } else {
                    tags.videoCodec
                }
                add(codecLabel to false)
            }
            if (tags.audioDisplayLabel.isNotBlank()) {
                add(tags.audioDisplayLabel to false)
            }
            tags.editions.firstOrNull()?.let { add(it.uppercase() to false) }
        }
    }

    val bitrateLabel = stream.estimatedBitrateMbps?.let { MediaTagParser.formatBitrateMbps(it) }
    val cardShape = RoundedCornerShape(9.dp)

    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(cardShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (isOfflinePinned) Color.White.copy(alpha = 0.13f) else Color.White.copy(alpha = 0.06f),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                BorderStroke(1.dp, if (isOfflinePinned) Color.White.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.10f)),
                shape = cardShape
            ),
            focusedBorder = Border.None
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        modifier = modifier.onFocusChanged { state ->
            isFocused = state.isFocused
            if (state.isFocused) onFocused()
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Left Resolution & Source Block
            Column(
                modifier = Modifier.width(68.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (isOfflinePinned) {
                    KelpIcon(KelpIconType.OFFLINE_CHECK, color = primaryFg, size = 16.dp)
                }
                Text(
                    text = resolutionText,
                    color = primaryFg,
                    fontSize = if (isOfflinePinned) 11.sp else 15.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1
                )
                if (sourceSubText.isNotBlank()) {
                    Text(
                        text = sourceSubText,
                        color = secondaryFg,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(34.dp)
                    .background(dividerColor)
            )

            // Middle: Structured Tag Badges + Clean Filename/Addon Line
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (badges.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        badges.take(6).forEach { (badgeText, emphasized) ->
                            val bg = when {
                                emphasized && isFocused -> Color.Black
                                emphasized -> Color.White
                                isFocused -> Color.Black.copy(alpha = 0.10f)
                                else -> Color.White.copy(alpha = 0.12f)
                            }
                            val fg = when {
                                emphasized && isFocused -> Color.White
                                emphasized -> Color.Black
                                isFocused -> Color.Black
                                else -> Color.White.copy(alpha = 0.90f)
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(bg)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = badgeText,
                                    color = fg,
                                    fontSize = 10.sp,
                                    fontWeight = if (emphasized) FontWeight.Black else FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                val subLine = if (!isOfflinePinned && stream.sourceAddonName.isNotBlank()) {
                    "${stream.title}  •  ${stream.sourceAddonName}"
                } else {
                    stream.title
                }
                Text(
                    text = subLine,
                    color = secondaryFg,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Right: File Size + Estimated Bitrate / Action
            Column(
                modifier = Modifier.widthIn(min = 82.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stream.sizeLabel.ifBlank { actionLabel },
                    color = primaryFg,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                val secondRight = when {
                    bitrateLabel != null -> bitrateLabel
                    stream.sizeLabel.isNotBlank() -> actionLabel
                    else -> ""
                }
                if (secondRight.isNotBlank()) {
                    Text(
                        text = secondRight,
                        color = secondaryFg,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvMonochromeActionButton(
    label: String,
    icon: KelpIconType,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }

    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.12f),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.20f))),
            focusedBorder = Border.None
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        modifier = modifier.onFocusChanged { isFocused = it.isFocused }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            KelpIcon(
                icon = icon,
                color = if (isFocused) Color.Black else Color.White,
                size = 15.dp
            )
            Text(
                text = label,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun tvMonochromeListItemColors() = ListItemDefaults.colors(
    containerColor = Color.White.copy(alpha = 0.08f),
    contentColor = Color.White,
    focusedContainerColor = Color.White,
    focusedContentColor = Color.Black,
    selectedContainerColor = Color.White.copy(alpha = 0.18f),
    selectedContentColor = Color.White
)

private fun buildDetailMetadataTags(detail: ContentDetailViewState, s: KelpStrings = KelpI18n.current): String {
    val summary = detail.summary
    val movie = detail.movieDetail
    val tv = detail.tvDetail

    val rawGenres = when {
        movie != null && movie.genres.isNotEmpty() -> movie.genres
        tv != null && tv.genres.isNotEmpty() -> tv.genres
        else -> summary.genres
    }
    val genresText = rawGenres
        .take(3)
        .filter { it.isNotBlank() }
        .joinToString(" / ")

    val yearText = summary.year.takeIf { it.isNotBlank() }
        ?: movie?.releaseDate?.take(4)
        ?: tv?.firstAirDate?.take(4)

    val durationOrSeasons = when (summary.type) {
        MediaType.SERIES -> {
            val count = tv?.seasons?.count { it.seasonNumber > 0 } ?: 0
            if (count > 0) s.seasonsCount(count) else s.mediaSeries
        }
        MediaType.MOVIE -> {
            val runtime = movie?.runtime ?: 0
            if (runtime > 0) s.durationMinutes(runtime) else s.mediaMovie
        }
    }

    val ratingPct = (summary.voteAverage * 10.0).roundToInt()
    val ratingText = if (ratingPct > 0) s.detailRatingLabel(ratingPct) else null

    return listOfNotNull(
        genresText.takeIf { it.isNotBlank() },
        yearText?.takeIf { it.isNotBlank() },
        durationOrSeasons,
        ratingText
    ).joinToString("  •  ")
}
