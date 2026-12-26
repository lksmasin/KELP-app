package page.kelp.desktop

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.ktor.client.HttpClient
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.KelpStrings
import page.kelp.core.i18n.LocalKelpStrings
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
import page.kelp.core.model.formatOfflineBytes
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

private enum class DetailViewStep {
    OVERVIEW,
    SEASONS,
    EPISODES
}

/**
 * Minimalist, high-contrast Desktop TV Media Detail Screen with full Mouse & Keyboard support.
 *
 * Interactive 3-step flow over the full-bleed backdrop image:
 * 1. [DetailViewStep.OVERVIEW]: Top-left "Zpět" button, Clear Art logo (or title), metadata tags,
 *    synopsis, and action button ("Výběr epizody" for series / "Přehrát film" for movies).
 * 2. [DetailViewStep.SEASONS]: Pressing "Výběr epizody" hides the Clear Art, tags, synopsis, and buttons,
 *    revealing a vertical list of seasons.
 * 3. [DetailViewStep.EPISODES]: Selecting a season hides the seasons list and reveals the episodes list
 *    on the left with a live episode preview (16:9 episode still image + episode synopsis) on the right
 *    that updates immediately on both keyboard focus and mouse hover.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TvMediaDetailScreen(
    controller: KelpAppController
) {
    val s = LocalKelpStrings.current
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
    var showSeasonOfflineModal by remember(summary.id) { mutableStateOf(false) }

    val backButtonFocusRequester = remember { FocusRequester() }
    val primaryActionFocusRequester = remember { FocusRequester() }

    val handleStepBack = {
        when {
            showCollectionModal -> showCollectionModal = false
            showSeasonOfflineModal -> showSeasonOfflineModal = false
            currentStep == DetailViewStep.EPISODES -> currentStep = DetailViewStep.SEASONS
            currentStep == DetailViewStep.SEASONS -> currentStep = DetailViewStep.OVERVIEW
            else -> controller.closeMediaDetail()
        }
    }

    BackHandler(
        enabled = (currentStep != DetailViewStep.OVERVIEW || showCollectionModal || showSeasonOfflineModal) &&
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
        // 1. Full-bleed Backdrop Image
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

        // 2. Foreground Content: Top "Zpět" button + Current Step Content
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 48.dp, vertical = 28.dp)
                .focusProperties {
                    canFocus = !showCollectionModal && !showSeasonOfflineModal
                }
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
                    Surface(
                        onClick = { controller.clearLibraryStatusMessage() },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = Color.White.copy(alpha = 0.16f),
                            contentColor = Color.White,
                            focusedContainerColor = Color.White,
                            focusedContentColor = Color.Black
                        ),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            KelpIcon(KelpIconType.OFFLINE_CHECK, color = LocalContentColor.current, size = 14.dp)
                            Text(
                                text = libraryToast!!,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Step Content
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
                            offlineMovieLive = offlineMovieItem?.let { offlineLiveProgress[it.id] },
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
                            onSecondaryOfflineAction = {
                                if (!isSeries) {
                                    when {
                                        offlineMovieItem == null -> controller.openDownloadPickerForCurrentDetail()
                                        offlineMovieItem.isCompleted -> controller.offlineManager.cancelAndDeleteDownload(offlineMovieItem.id)
                                        offlineMovieItem.isActive -> controller.offlineManager.pauseDownload(offlineMovieItem.id)
                                        else -> controller.offlineManager.resumeDownload(offlineMovieItem.id)
                                    }
                                }
                            },
                            onOpenStreamsOtherSources = {
                                controller.openStreamSelectModal(forceManualPicker = true)
                            },
                            onOpenCollections = {
                                showCollectionModal = true
                            },
                            onToggleWatched = {
                                controller.toggleWatchedState(summary)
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
                            }
                        )
                    }

                    DetailViewStep.EPISODES -> {
                        val seasons = remember(currentDetail.tvDetail) {
                            currentDetail.tvDetail?.seasons?.filter { it.seasonNumber > 0 } ?: emptyList()
                        }
                        TvDetailEpisodesStep(
                            seriesTitle = summary.title,
                            seasonNumber = currentDetail.selectedSeason,
                            seasons = seasons,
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
                            onSelectSeason = { seasonNum ->
                                controller.selectSeasonInDetail(seasonNum)
                            },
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
                            onOpenEpisodeSources = { ep ->
                                controller.openStreamSelectModal(
                                    season = currentDetail.selectedSeason,
                                    episode = ep.episodeNumber,
                                    forceManualPicker = true
                                )
                            },
                            onEpisodeOfflineAction = { ep ->
                                val off = offlineEpisodeMap[ep.episodeNumber]
                                when {
                                    off == null -> controller.openDownloadPickerForCurrentDetail(
                                        season = currentDetail.selectedSeason,
                                        episode = ep.episodeNumber
                                    )
                                    off.isCompleted -> controller.offlineManager.cancelAndDeleteDownload(off.id)
                                    off.isActive -> controller.offlineManager.pauseDownload(off.id)
                                    else -> controller.offlineManager.resumeDownload(off.id)
                                }
                            },
                            onToggleEpisodeWatched = { ep ->
                                controller.toggleWatchedState(
                                    summary = summary,
                                    season = currentDetail.selectedSeason,
                                    episode = ep.episodeNumber
                                )
                            },
                            onOpenSeasonOfflineModal = {
                                showSeasonOfflineModal = true
                            },
                            onToggleSeasonWatched = { allWatched ->
                                if (allWatched) {
                                    controller.markSeasonUnwatched(targetTmdbId, currentDetail.selectedSeason)
                                } else {
                                    controller.markSeasonWatched(
                                        showTmdbId = targetTmdbId,
                                        showTitle = summary.title,
                                        posterPath = summary.posterUrl,
                                        seasonNumber = currentDetail.selectedSeason,
                                        episodes = currentDetail.episodes
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }

        // Collection Picker Modal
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

        // Season Batch Offline Modal
        if (showSeasonOfflineModal) {
            val seasonEps = currentDetail.episodes
            val unwatchedEps = seasonEps.filter { ep ->
                episodeProgressMap[ep.episodeNumber]?.status != WatchedStatus.WATCHED
            }
            val next3Eps = unwatchedEps.take(3)
            val seasonOfflineCount = offlineEpisodeMap.values.count { it.isCompleted || it.isActive }
            TvSeasonBatchOfflineModal(
                seriesTitle = summary.title,
                seasonNumber = currentDetail.selectedSeason,
                allEpisodesCount = seasonEps.size,
                unwatchedCount = unwatchedEps.size,
                next3Count = next3Eps.size,
                existingOfflineCount = seasonOfflineCount,
                onDownloadAll = {
                    showSeasonOfflineModal = false
                    controller.openSeasonBatchDownloadPicker(seasonEps)
                },
                onDownloadUnwatched = {
                    showSeasonOfflineModal = false
                    controller.openSeasonBatchDownloadPicker(unwatchedEps)
                },
                onDownloadNext3 = {
                    showSeasonOfflineModal = false
                    controller.openSeasonBatchDownloadPicker(next3Eps)
                },
                onDeleteSeasonOffline = {
                    showSeasonOfflineModal = false
                    controller.offlineManager.deleteSeasonDownloads(targetTmdbId, currentDetail.selectedSeason)
                },
                onDismiss = { showSeasonOfflineModal = false }
            )
        }
    }
}

/**
 * Step 1: Overview — Clear Art logo, metadata tags, synopsis, and action buttons.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TvDetailOverviewStep(
    currentDetail: ContentDetailViewState,
    httpClient: HttpClient,
    isSeries: Boolean,
    collectionCount: Int,
    movieProgress: WatchedItem?,
    offlineMovieItem: OfflineDownloadItem?,
    offlineMovieLive: OfflineDownloadLiveProgress?,
    offlineShowCompletedCount: Int,
    primaryActionFocusRequester: FocusRequester,
    backButtonFocusRequester: FocusRequester,
    onPrimaryAction: () -> Unit,
    onSecondaryOfflineAction: () -> Unit,
    onOpenStreamsOtherSources: () -> Unit,
    onOpenCollections: () -> Unit,
    onToggleWatched: () -> Unit
) {
    val s = LocalKelpStrings.current
    val summary = currentDetail.summary

    LaunchedEffect(summary.id) {
        if (DesktopInputMode.isKeyboard) {
            delay(40)
            runCatching { primaryActionFocusRequester.requestFocus() }
        }
    }

    val movieResumeSec = if (movieProgress?.status == WatchedStatus.IN_PROGRESS) {
        movieProgress.watchedDurationSeconds ?: 0
    } else 0
    val isMovieWatched = movieProgress?.status == WatchedStatus.WATCHED
    val isMovieOfflineCompleted = offlineMovieItem?.isCompleted == true

    val tagsText = remember(currentDetail, isMovieWatched, movieResumeSec, offlineMovieItem, offlineShowCompletedCount, s) {
        val base = buildDetailMetadataTags(currentDetail, s)
        val extraTags = buildList {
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
        }
        extraTags.joinToString("  •  ")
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

    val offlineButtonLabel = when {
        offlineMovieItem == null -> s.detailPrepareOffline
        offlineMovieItem.isCompleted -> s.detailDeleteOffline
        offlineMovieItem.status == OfflineDownloadStatus.DOWNLOADING -> {
            val pct = ((offlineMovieLive?.fraction ?: offlineMovieItem.progressFraction) * 100f).roundToInt()
            s.detailDownloadingPauseLabel(pct)
        }
        offlineMovieItem.status == OfflineDownloadStatus.QUEUED ||
            offlineMovieItem.status == OfflineDownloadStatus.RESOLVING -> s.detailQueuedPauseLabel
        offlineMovieItem.status == OfflineDownloadStatus.PAUSED -> s.detailResumeDownload
        else -> s.detailRetryDownload
    }
    val offlineButtonIcon = when {
        offlineMovieItem == null -> KelpIconType.DOWNLOAD
        offlineMovieItem.isCompleted -> KelpIconType.TRASH
        offlineMovieItem.isActive -> KelpIconType.PAUSE
        else -> KelpIconType.DOWNLOAD
    }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .widthIn(max = 680.dp)
            .desktopVerticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center
    ) {
        // 1. Clear Art Logo (or bold title fallback)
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

        Spacer(modifier = Modifier.height(22.dp))

        // Action Buttons (wraps cleanly without clipping)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TvMonochromeActionButton(
                label = primaryButtonLabel,
                icon = primaryButtonIcon,
                onClick = onPrimaryAction,
                modifier = Modifier
                    .focusRequester(primaryActionFocusRequester)
                    .focusProperties { up = backButtonFocusRequester }
            )

            if (!isSeries && isMovieOfflineCompleted) {
                TvMonochromeActionButton(
                    label = s.detailOtherSources,
                    icon = KelpIconType.PLAY,
                    onClick = onOpenStreamsOtherSources,
                    modifier = Modifier.focusProperties { up = backButtonFocusRequester }
                )
            }

            if (!isSeries) {
                TvMonochromeActionButton(
                    label = offlineButtonLabel,
                    icon = offlineButtonIcon,
                    onClick = onSecondaryOfflineAction,
                    modifier = Modifier.focusProperties { up = backButtonFocusRequester }
                )
            }

            TvMonochromeActionButton(
                label = if (collectionCount > 0) s.detailInCollections(collectionCount) else s.detailSaveToCollection,
                icon = if (collectionCount > 0) KelpIconType.CHECK else KelpIconType.COLLECTION,
                onClick = onOpenCollections,
                modifier = Modifier.focusProperties { up = backButtonFocusRequester }
            )

            if (!isSeries) {
                TvMonochromeActionButton(
                    label = if (isMovieWatched) s.mediaWatched else s.detailMarkWatchedShort,
                    icon = if (isMovieWatched) KelpIconType.CHECK else KelpIconType.EYE,
                    onClick = onToggleWatched,
                    modifier = Modifier.focusProperties { up = backButtonFocusRequester }
                )
            }
        }
    }
}

/**
 * Step 2: Seasons List — Appears after pressing "Výběr epizody".
 */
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
    onSelectSeason: (TvSeason) -> Unit
) {
    val strings = LocalKelpStrings.current
    val listState = rememberLazyListState()
    val itemRequesters = remember(seasons.size) { List(seasons.size) { FocusRequester() } }

    LaunchedEffect(seasons.size) {
        if (seasons.isNotEmpty()) {
            val targetIdx = seasons.indexOfFirst { it.seasonNumber == selectedSeasonNumber }.coerceAtLeast(0)
            listState.scrollToItem(targetIdx)
            if (DesktopInputMode.isKeyboard) {
                delay(40)
                runCatching { itemRequesters[targetIdx].requestFocus() }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(460.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = strings.detailTitleSelectSeason(seriesTitle),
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
                    .padding(vertical = 32.dp)
            ) {
                Text(
                    text = strings.detailLoadingSeasons,
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 14.sp
                )
            }
        } else if (seasons.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 32.dp)
            ) {
                Text(
                    text = strings.detailNoSeasons,
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 14.sp
                )
            }
        } else {
            DesktopLazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 32.dp)
            ) {
                itemsIndexed(seasons, key = { _, seasonItem -> seasonItem.seasonNumber }) { index, season ->
                    val seasonTitle = season.name.ifBlank { strings.seasonNumberLabel(season.seasonNumber) }
                    val yearPart = season.airDate?.take(4)?.takeIf { it.isNotBlank() }
                    val seasonItems = seasonProgressMap[season.seasonNumber].orEmpty()
                    val hasInProgress = seasonItems.any {
                        it.status == WatchedStatus.IN_PROGRESS && (it.watchedDurationSeconds ?: 0) > 0
                    }
                    val watchedCount = seasonItems.count { it.status == WatchedStatus.WATCHED }
                    val allWatched = season.episodeCount > 0 && watchedCount >= season.episodeCount
                    val statusPart = when {
                        hasInProgress || (watchedCount > 0 && !allWatched) -> strings.mediaInProgress
                        allWatched -> strings.mediaWatched
                        else -> null
                    }
                    val offCount = offlineSeasonCounts[season.seasonNumber] ?: 0
                    val trailingLabel = buildString {
                        if (offCount > 0) {
                            append(strings.detailOfflineShortCount(offCount))
                        }
                        if (statusPart != null) {
                            if (isNotEmpty()) append(" • ")
                            append(statusPart)
                        }
                        if (season.episodeCount > 0) {
                            if (isNotEmpty()) append(" • ")
                            append(strings.episodesCount(season.episodeCount))
                        }
                        if (yearPart != null) {
                            if (isNotEmpty()) append(" • ")
                            append(yearPart)
                        }
                    }

                    ListItem(
                        selected = false,
                        onClick = { onSelectSeason(season) },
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
                                        if (index > 0) {
                                            runCatching { itemRequesters[index - 1].requestFocus() }
                                        } else {
                                            runCatching { backButtonFocusRequester.requestFocus() }
                                        }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                                        if (index < seasons.lastIndex) {
                                            runCatching { itemRequesters[index + 1].requestFocus() }
                                        }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_LEFT,
                                    KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                    else -> false
                                }
                            }
                    )
                }
            }
        }
    }
}

/**
 * Step 3: Episodes List + Right Episode Preview with Offline & Batch Season Download support.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TvDetailEpisodesStep(
    seriesTitle: String,
    seasonNumber: Int,
    seasons: List<TvSeason>,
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
    onSelectSeason: (Int) -> Unit,
    onSelectEpisode: (TvEpisode) -> Unit,
    onOpenEpisodeSources: (TvEpisode) -> Unit,
    onEpisodeOfflineAction: (TvEpisode) -> Unit,
    onToggleEpisodeWatched: (TvEpisode) -> Unit,
    onOpenSeasonOfflineModal: () -> Unit,
    onToggleSeasonWatched: (allCurrentlyWatched: Boolean) -> Unit
) {
    val strings = LocalKelpStrings.current
    val listState = rememberLazyListState()
    var focusedEpisodeIndex by remember(seasonNumber, episodes.size) { mutableIntStateOf(0) }
    val itemRequesters = remember(seasonNumber, episodes.size) { List(episodes.size) { FocusRequester() } }
    val allSeasonWatched = remember(episodes, episodeProgressMap) {
        episodes.isNotEmpty() && episodes.all { episodeProgressMap[it.episodeNumber]?.status == WatchedStatus.WATCHED }
    }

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
            if (DesktopInputMode.isKeyboard) {
                delay(40)
                runCatching { itemRequesters[targetIdx].requestFocus() }
            }
        }
    }

    val focusedEpisode = episodes.getOrNull(focusedEpisodeIndex) ?: episodes.firstOrNull()

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(40.dp)
    ) {
        // Left Column: Vertical List of Episodes + Season switcher & batch offline buttons
        Column(
            modifier = Modifier
                .width(450.dp)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = strings.detailTitleSeason(seriesTitle, seasonNumber),
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // Season-level actions: Batch offline preparation & mark season watched
            if (episodes.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvCompactActionChip(
                        label = strings.detailPrepareSeasonOffline,
                        icon = KelpIconType.DOWNLOAD,
                        onClick = onOpenSeasonOfflineModal
                    )
                    TvCompactActionChip(
                        label = if (allSeasonWatched) strings.detailSeasonWatched else strings.detailMarkSeason,
                        icon = if (allSeasonWatched) KelpIconType.CHECK else KelpIconType.EYE,
                        onClick = { onToggleSeasonWatched(allSeasonWatched) }
                    )
                }
            }

            if (seasons.size > 1) {
                DesktopLazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    itemsIndexed(seasons, key = { _, seasonItem -> "ep_s_pill_${seasonItem.seasonNumber}" }) { _, seasonItem ->
                        val isCurrentSeason = seasonItem.seasonNumber == seasonNumber
                        Surface(
                            onClick = {
                                if (!isCurrentSeason) {
                                    onSelectSeason(seasonItem.seasonNumber)
                                }
                            },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = if (isCurrentSeason) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.07f),
                                contentColor = Color.White,
                                focusedContainerColor = Color.White,
                                focusedContentColor = Color.Black
                            ),
                            border = ClickableSurfaceDefaults.border(
                                border = if (isCurrentSeason) {
                                    Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.55f)), RoundedCornerShape(6.dp))
                                } else {
                                    Border.None
                                }
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f)
                        ) {
                            Text(
                                text = strings.seasonNumberLabel(seasonItem.seasonNumber),
                                fontSize = 12.sp,
                                fontWeight = if (isCurrentSeason) FontWeight.Bold else FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            if (isLoading && episodes.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp)
                ) {
                    Text(
                        text = strings.detailLoadingEpisodes,
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 14.sp
                    )
                }
            } else if (episodes.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp)
                ) {
                    Text(
                        text = strings.detailNoEpisodesInSeason,
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 14.sp
                    )
                }
            } else {
                DesktopLazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 32.dp)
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
                        val epName = ep.name.ifBlank { strings.episodeNumberLabel(ep.episodeNumber) }
                        val epRuntime = ep.runtime ?: 0
                        val offlineTag = when {
                            epOffline == null -> null
                            epOffline.isCompleted -> strings.mediaOfflineBadge
                            epOffline.status == OfflineDownloadStatus.DOWNLOADING ->
                                "${((epLive?.fraction ?: epOffline.progressFraction) * 100f).roundToInt()} %"
                            epOffline.isActive -> strings.offlineQueueBadge
                            epOffline.status == OfflineDownloadStatus.PAUSED -> strings.offlinePauseBadge
                            else -> strings.offlineErrorBadge
                        }
                        val trailingInfo = buildString {
                            if (offlineTag != null) append(offlineTag)
                            when {
                                isInProgress -> {
                                    if (isNotEmpty()) append(" • ")
                                    append(strings.mediaInProgress)
                                }
                                isWatched -> {
                                    if (isNotEmpty()) append(" • ")
                                    append(strings.mediaWatched)
                                }
                            }
                            if (epRuntime > 0) {
                                if (isNotEmpty()) append(" • ")
                                append("${epRuntime}${strings.mediaMinutesShort}")
                            }
                        }

                        ListItem(
                            selected = index == focusedEpisodeIndex,
                            onClick = {
                                focusedEpisodeIndex = index
                                onSelectEpisode(ep)
                            },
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
                                        text = strings.detailResumeFrom(formatResumeClock(epResumeSec)),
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
                                .onHoverChanged { hovered ->
                                    if (hovered) {
                                        focusedEpisodeIndex = index
                                    }
                                }
                                .onFocusChanged { state ->
                                    if (state.isFocused) {
                                        focusedEpisodeIndex = index
                                    }
                                }
                                .onPreviewKeyEvent { event ->
                                    if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (event.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                            if (index > 0) {
                                                runCatching { itemRequesters[index - 1].requestFocus() }
                                            } else {
                                                runCatching { backButtonFocusRequester.requestFocus() }
                                            }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            if (index < episodes.lastIndex) {
                                                runCatching { itemRequesters[index + 1].requestFocus() }
                                            }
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

        // Right Column: Episode Preview + Offline / Play / Watched Actions
        if (focusedEpisode != null) {
            val focusedProgress = episodeProgressMap[focusedEpisode.episodeNumber]
            val focusedOffline = offlineEpisodeMap[focusedEpisode.episodeNumber]
            val focusedLive = focusedOffline?.let { offlineLiveProgress[it.id] }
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
                    .widthIn(max = 560.dp)
                    .fillMaxHeight()
                    .desktopVerticalScroll(rememberScrollState())
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val stillUrl = focusedEpisode.fullStillUrl ?: fallbackBackdropUrl
                Box(
                    modifier = Modifier
                        .width(310.dp)
                        .height(174.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF141414))
                        .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(8.dp))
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
                                text = "${strings.mediaOfflineBadge} • ${focusedOffline.sizeLabel}",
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
                    if (focusedIsOfflineReady) add(strings.detailOfflineSavedSize(focusedOffline.sizeLabel))
                    when {
                        focusedIsInProgress -> add(strings.detailInProgressFrom(formatResumeClock(focusedResumeSec)))
                        focusedIsWatched -> add(strings.mediaWatched)
                    }
                    if (focusedRuntime > 0) add(strings.durationMinutes(focusedRuntime))
                    val epYear = focusedEpisode.airDate?.take(4)?.takeIf { it.isNotBlank() }
                    if (epYear != null) add(epYear)
                    if (focusedEpisode.voteAverage > 0.0) {
                        add(strings.detailRatingLabel((focusedEpisode.voteAverage * 10).roundToInt()))
                    }
                }.joinToString("  •  ")

                Text(
                    text = "${focusedEpisode.episodeNumber}. ${focusedEpisode.name.ifBlank { strings.episodeNumberLabel(focusedEpisode.episodeNumber) }}",
                    color = Color.White,
                    fontSize = 18.sp,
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
                    text = focusedEpisode.overview.ifBlank { strings.detailNoEpisodeOverview },
                    color = Color.White.copy(alpha = 0.82f),
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 520.dp)
                )

                Spacer(modifier = Modifier.height(4.dp))

                val epOfflineBtnLabel = when {
                    focusedOffline == null -> strings.detailPrepareOffline
                    focusedOffline.isCompleted -> strings.detailDeleteOffline
                    focusedOffline.status == OfflineDownloadStatus.DOWNLOADING ->
                        strings.detailDownloadingShortProgress(((focusedLive?.fraction ?: focusedOffline.progressFraction) * 100f).roundToInt())
                    focusedOffline.isActive -> strings.detailQueuedPauseLabel
                    focusedOffline.status == OfflineDownloadStatus.PAUSED -> strings.detailResumeDownload
                    else -> strings.commonRetry
                }
                val epOfflineBtnIcon = when {
                    focusedOffline == null -> KelpIconType.DOWNLOAD
                    focusedOffline.isCompleted -> KelpIconType.TRASH
                    focusedOffline.isActive -> KelpIconType.PAUSE
                    else -> KelpIconType.DOWNLOAD
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TvMonochromeActionButton(
                        label = when {
                            focusedIsOfflineReady -> strings.detailPlayOfflineEpisode(epCode)
                            focusedIsInProgress -> strings.detailResumeFrom(formatResumeClock(focusedResumeSec))
                            else -> strings.detailPlayEpisode(epCode)
                        },
                        icon = if (focusedIsOfflineReady) KelpIconType.OFFLINE_CHECK else KelpIconType.PLAY,
                        onClick = { onSelectEpisode(focusedEpisode) }
                    )

                    if (focusedIsOfflineReady) {
                        TvMonochromeActionButton(
                            label = strings.detailOtherSources,
                            icon = KelpIconType.PLAY,
                            onClick = { onOpenEpisodeSources(focusedEpisode) }
                        )
                    }

                    TvMonochromeActionButton(
                        label = epOfflineBtnLabel,
                        icon = epOfflineBtnIcon,
                        onClick = { onEpisodeOfflineAction(focusedEpisode) }
                    )

                    TvMonochromeActionButton(
                        label = if (focusedIsWatched) strings.mediaWatched else strings.detailMarkWatchedShort,
                        icon = if (focusedIsWatched) KelpIconType.CHECK else KelpIconType.EYE,
                        onClick = { onToggleEpisodeWatched(focusedEpisode) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvCompactActionChip(
    label: String,
    icon: KelpIconType,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.12f),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)), RoundedCornerShape(6.dp)),
            focusedBorder = Border.None
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            KelpIcon(icon = icon, color = LocalContentColor.current, size = 13.dp)
            Text(text = label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvDetailCollectionPickerModal(
    mediaTitle: String,
    collections: List<MediaList>,
    selectedIds: Set<String>,
    onToggleCollection: (String) -> Unit,
    onCreateCollection: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalKelpStrings.current
    var newListName by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.68f)),
        contentAlignment = Alignment.CenterEnd
    ) {
        Column(
            modifier = Modifier
                .width(420.dp)
                .fillMaxHeight()
                .background(Color(0xFF0E0E0E))
                .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)))
                .padding(horizontal = 24.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = s.detailAddToCollection,
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = mediaTitle,
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            DesktopLazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(collections, key = { _, list -> list.id }) { _, list ->
                    val checked = list.id in selectedIds
                    val colDisplayName = if (KelpI18n.isDefaultFavoritesName(list.name)) {
                        s.collectionFavorites
                    } else {
                        list.name
                    }
                    ListItem(
                        selected = checked,
                        onClick = { onToggleCollection(list.id) },
                        leadingContent = {
                            KelpIcon(
                                icon = if (list.id == "favorites") KelpIconType.HEART else KelpIconType.COLLECTION,
                                color = LocalContentColor.current,
                                size = 16.dp
                            )
                        },
                        headlineContent = {
                            Text(
                                text = colDisplayName,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        trailingContent = {
                            Text(
                                text = if (checked) s.commonAdded else s.commonAdd,
                                fontSize = 12.sp,
                                fontWeight = if (checked) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        colors = tvMonochromeListItemColors(),
                        scale = ListItemDefaults.scale(focusedScale = 1.0f)
                    )
                }
            }

            // Quick new collection input
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF1A1A1A))
                        .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    if (newListName.isEmpty()) {
                        Text(
                            text = s.collectionNewNamePlaceholder,
                            color = Color.White.copy(alpha = 0.42f),
                            fontSize = 13.sp
                        )
                    }
                    BasicTextField(
                        value = newListName,
                        onValueChange = { newListName = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                        cursorBrush = SolidColor(Color.White),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                TvMonochromeActionButton(
                    label = s.commonCreate,
                    icon = KelpIconType.PLUS,
                    onClick = {
                        if (newListName.isNotBlank()) {
                            onCreateCollection(newListName.trim())
                            newListName = ""
                        }
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TvMonochromeActionButton(
                    label = s.commonDone,
                    icon = KelpIconType.CHECK,
                    onClick = onDismiss
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvSeasonBatchOfflineModal(
    seriesTitle: String,
    seasonNumber: Int,
    allEpisodesCount: Int,
    unwatchedCount: Int,
    next3Count: Int,
    existingOfflineCount: Int,
    onDownloadAll: () -> Unit,
    onDownloadUnwatched: () -> Unit,
    onDownloadNext3: () -> Unit,
    onDeleteSeasonOffline: () -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalKelpStrings.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.68f)),
        contentAlignment = Alignment.CenterEnd
    ) {
        Column(
            modifier = Modifier
                .width(420.dp)
                .fillMaxHeight()
                .background(Color(0xFF0E0E0E))
                .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)))
                .padding(horizontal = 24.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = s.detailPrepareSeasonOffline,
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = s.detailBatchModalSubtitle(seriesTitle, seasonNumber),
                color = Color.White.copy(alpha = 0.68f),
                fontSize = 13.sp,
                lineHeight = 18.sp
            )

            ListItem(
                selected = false,
                onClick = onDownloadAll,
                leadingContent = { KelpIcon(KelpIconType.DOWNLOAD, color = LocalContentColor.current, size = 16.dp) },
                headlineContent = { Text(s.detailWholeSeasonCount(allEpisodesCount), fontSize = 14.sp, fontWeight = FontWeight.SemiBold) },
                supportingContent = { Text(s.detailDownloadMissingSeasonDesc, fontSize = 12.sp) },
                colors = tvMonochromeListItemColors(),
                scale = ListItemDefaults.scale(focusedScale = 1.0f)
            )

            if (unwatchedCount > 0 && unwatchedCount < allEpisodesCount) {
                ListItem(
                    selected = false,
                    onClick = onDownloadUnwatched,
                    leadingContent = { KelpIcon(KelpIconType.DOWNLOAD, color = LocalContentColor.current, size = 16.dp) },
                    headlineContent = { Text(s.detailUnwatchedOnlyCount(unwatchedCount), fontSize = 14.sp, fontWeight = FontWeight.SemiBold) },
                    supportingContent = { Text(s.detailSkipWatchedEpisodesDesc, fontSize = 12.sp) },
                    colors = tvMonochromeListItemColors(),
                    scale = ListItemDefaults.scale(focusedScale = 1.0f)
                )
            }

            if (next3Count > 0) {
                ListItem(
                    selected = false,
                    onClick = onDownloadNext3,
                    leadingContent = { KelpIcon(KelpIconType.DOWNLOAD, color = LocalContentColor.current, size = 16.dp) },
                    headlineContent = { Text(s.detailNextNUnwatched(next3Count), fontSize = 14.sp, fontWeight = FontWeight.SemiBold) },
                    supportingContent = { Text(s.detailIdealForTravelDesc, fontSize = 12.sp) },
                    colors = tvMonochromeListItemColors(),
                    scale = ListItemDefaults.scale(focusedScale = 1.0f)
                )
            }

            if (existingOfflineCount > 0) {
                ListItem(
                    selected = false,
                    onClick = onDeleteSeasonOffline,
                    leadingContent = { KelpIcon(KelpIconType.TRASH, color = LocalContentColor.current, size = 16.dp) },
                    headlineContent = { Text(s.detailDeleteSeasonOfflineCopies(existingOfflineCount), fontSize = 14.sp, fontWeight = FontWeight.SemiBold) },
                    supportingContent = { Text(s.detailFreeSeasonSpaceDesc, fontSize = 12.sp) },
                    colors = tvMonochromeListItemColors(),
                    scale = ListItemDefaults.scale(focusedScale = 1.0f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TvMonochromeActionButton(
                    label = s.commonClose,
                    icon = KelpIconType.CLOSE,
                    onClick = onDismiss
                )
            }
        }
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
 * Overhauled Desktop Stream Selection Overlay:
 * - Strictly separates Play vs Offline Download modes (zero per-row Offline download buttons in Play mode).
 * - Live addon search progress bar, dynamic quick filters with counts, intelligent sort switcher,
 *   optional addon source filter when 2+ addons return streams, structured high-contrast stream cards
 *   (Resolution + CZ/SK/HDR/Codec/Audio pills + Size/Bitrate), and full-filename inspector bar on hover/focus.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvStreamPickerOverlay(
    controller: KelpAppController
) {
    val strings = LocalKelpStrings.current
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
    var activeAddonId by remember(currentDetail.summary.id, currentDetail.selectedSeason, currentDetail.selectedEpisode, pickerMode) {
        mutableStateOf<String?>(null)
    }

    val availableAddons = remember(allStreams) {
        allStreams
            .filter { it.sourceAddonId != "kelp_offline" }
            .distinctBy { it.sourceAddonId }
            .map { it.sourceAddonId to it.sourceAddonName.substringBefore(" (").ifBlank { it.sourceAddonId } }
    }
    if (activeAddonId != null && availableAddons.none { it.first == activeAddonId }) {
        activeAddonId = null
    }

    val addonFilteredStreams = remember(allStreams, activeAddonId) {
        if (activeAddonId == null) allStreams
        else allStreams.filter { it.sourceAddonId == "kelp_offline" || it.sourceAddonId == activeAddonId }
    }

    val filterCounts = remember(addonFilteredStreams) {
        StreamQuickFilter.entries.associateWith { filter ->
            if (filter == StreamQuickFilter.ALL) {
                addonFilteredStreams.size
            } else {
                addonFilteredStreams.count { s ->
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

    val displayedStreams = remember(addonFilteredStreams, activeFilter, sortMode, isDownloadMode, addonPriorityById) {
        val filtered = addonFilteredStreams.filter { s ->
            activeFilter.matches(s.resolvedTags(), isOfflineCopy = s.sourceAddonId == "kelp_offline")
        }
        StreamProcessor.sortStreams(
            streams = filtered,
            sortMode = sortMode,
            isDownloadMode = isDownloadMode,
            addonPriorityById = addonPriorityById
        )
    }

    val topRecommendedStreamId = remember(displayedStreams, sortMode) {
        if (sortMode == StreamSortMode.RECOMMENDED) {
            displayedStreams.firstOrNull {
                it.sourceAddonId != "kelp_offline" && !it.resolvedTags().isLowQualityCam
            }?.id
        } else null
    }

    var inspectedStream by remember(displayedStreams) { mutableStateOf(displayedStreams.firstOrNull()) }
    var externalPlayerTargetStream by remember(pickerMode) { mutableStateOf<ResolvedStream?>(null) }

    BackHandler(enabled = externalPlayerTargetStream != null) {
        externalPlayerTargetStream = null
    }
    SuppressDesktopScreensaverWhileActive(active = externalPlayerTargetStream != null)

    val closeButtonFocusRequester = remember { FocusRequester() }
    val filterFocusRequesters = remember(visibleFilters.size) { List(visibleFilters.size) { FocusRequester() } }
    val addonFilterFocusRequester = remember { FocusRequester() }
    val sortButtonFocusRequester = remember { FocusRequester() }
    val firstStreamFocusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()

    // Only auto-focus index 0 ONCE per filter/sort/mode change so late-arriving addons never yank keyboard focus
    var hasAutoFocusedList by remember(pickerMode, activeFilter, sortMode, activeAddonId) { mutableStateOf(false) }

    LaunchedEffect(displayedStreams.isNotEmpty(), pickerMode, activeFilter, sortMode, activeAddonId) {
        if (DesktopInputMode.isKeyboard && displayedStreams.isNotEmpty() && !hasAutoFocusedList) {
            delay(40)
            runCatching { firstStreamFocusRequester.requestFocus() }
            hasAutoFocusedList = true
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
        label = "desktopStreamSearchProgress"
    )

    val pickerSubtitle = when {
        isLoading && totalAddons > 0 ->
            strings.streamSearchedAddonsFound(completedAddons, totalAddons, allStreams.size)
        isLoading -> strings.streamSearchingAddons
        pickerMode == StreamPickerMode.PLAY ->
            if (activeFilter == StreamQuickFilter.ALL && activeAddonId == null) {
                strings.streamSelectToPlay(displayedStreams.size)
            } else {
                strings.streamShownOfTotal(displayedStreams.size, allStreams.size, null)
            }
        pickerMode == StreamPickerMode.DOWNLOAD_SINGLE ->
            strings.streamSelectToDownload(displayedStreams.size)
        pickerMode is StreamPickerMode.DOWNLOAD_SEASON_BATCH ->
            strings.streamSelectBatchPattern(pickerMode.episodesToDownload.size)
        else ->
            strings.streamSelectForOfflineStart(displayedStreams.size)
    }

    val primaryActionText = when (pickerMode) {
        StreamPickerMode.PLAY -> strings.streamActionPlay
        StreamPickerMode.DOWNLOAD_SINGLE -> strings.streamActionDownload
        is StreamPickerMode.DOWNLOAD_SEASON_BATCH -> strings.streamActionUsePattern
        is StreamPickerMode.ASSIGN_OFFLINE_ITEM -> strings.streamActionDownload
    }

    val activeFilterIdx = visibleFilters.indexOf(activeFilter).coerceAtLeast(0)
    val showAddonCycle = availableAddons.size >= 2

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.94f)),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = 920.dp)
                .fillMaxWidth()
                .padding(horizontal = 40.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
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
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                TvMonochromeActionButton(
                    label = strings.commonClose,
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
                                    true
                                }
                                else -> false
                            }
                        }
                )
            }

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

            // 2. Dynamic Filter Chips + Addon Filter (when 2+ addons) + Sort Switcher
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .desktopHorizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    visibleFilters.forEachIndexed { idx, filter ->
                        val isSelected = activeFilter == filter
                        val count = filterCounts[filter] ?: 0
                        val filterLabel = filter.localizedLabel(strings)
                        val chipLabel = if (addonFilteredStreams.isNotEmpty()) "$filterLabel ($count)" else filterLabel
                        DesktopStreamPickerPill(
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
                                            } else if (showAddonCycle) {
                                                runCatching { addonFilterFocusRequester.requestFocus() }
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

                Row(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showAddonCycle) {
                        val activeAddonLabel = availableAddons.firstOrNull { it.first == activeAddonId }?.second ?: strings.commonAll
                        DesktopStreamPickerPill(
                            label = strings.streamSourceChip(activeAddonLabel),
                            selected = activeAddonId != null,
                            icon = KelpIconType.FILTER,
                            onClick = {
                                val ids: List<String?> = listOf(null) + availableAddons.map { it.first }
                                val curIdx = ids.indexOf(activeAddonId).coerceAtLeast(0)
                                activeAddonId = ids[(curIdx + 1) % ids.size]
                            },
                            modifier = Modifier
                                .focusRequester(addonFilterFocusRequester)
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
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            runCatching { sortButtonFocusRequester.requestFocus() }
                                            true
                                        }
                                        else -> false
                                    }
                                }
                        )
                    }

                    DesktopStreamPickerPill(
                        label = strings.streamSortChip(sortMode.localizedLabel(strings)),
                        selected = sortMode != StreamSortMode.RECOMMENDED,
                        icon = KelpIconType.SORT,
                        onClick = {
                            val modes = StreamSortMode.entries
                            controller.setStreamPickerSortMode(modes[(sortMode.ordinal + 1) % modes.size])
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
                                        if (showAddonCycle) {
                                            runCatching { addonFilterFocusRequester.requestFocus() }
                                        } else {
                                            runCatching { filterFocusRequesters.last().requestFocus() }
                                        }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                    else -> false
                                }
                            }
                    )
                }
            }

            // 3. Streams List (clean full-width rows — zero per-row Offline download buttons!)
            if (isLoading && displayedStreams.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = strings.streamSearchingAvailable,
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
                            strings.streamNoStreamsFound
                        } else {
                            strings.streamNoneMatchFilter(activeFilter.localizedLabel(strings))
                        },
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                DesktopLazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    itemsIndexed(displayedStreams, key = { i, item -> "${item.sourceAddonId}_${item.id}_$i" }) { index, stream ->
                        val isOfflineCopy = stream.sourceAddonId == "kelp_offline"
                        val isTopRecommended = !isOfflineCopy && stream.id == topRecommendedStreamId
                        DesktopRichStreamCard(
                            stream = stream,
                            actionLabel = if (isOfflineCopy) strings.detailPlayOffline else primaryActionText,
                            isOfflinePinned = isOfflineCopy,
                            isTopRecommended = isTopRecommended,
                            onInspected = { inspectedStream = stream },
                            onClick = { controller.onStreamSelectedInPicker(stream) },
                            onLongClick = if (pickerMode == StreamPickerMode.PLAY) {
                                { externalPlayerTargetStream = stream }
                            } else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (index == 0) Modifier.focusRequester(firstStreamFocusRequester) else Modifier)
                                .onPreviewKeyEvent { event ->
                                    if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (event.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_MENU -> {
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
                                        else -> false
                                    }
                                }
                        )
                    }
                }

                // 4. Full Unwrapped Filename & Technical Inspector Footer (updates on hover or keyboard focus)
                inspectedStream?.let { current ->
                    val fTags = current.resolvedTags()
                    val isOff = current.sourceAddonId == "kelp_offline"
                    val techMeta = buildList {
                        if (!isOff && current.sourceAddonName.isNotBlank()) add(current.sourceAddonName)
                        if (fTags.container.isNotBlank()) add(fTags.container)
                        if (current.externalSubtitles.isNotEmpty()) {
                            add(strings.streamExtSubtitlesShort(current.externalSubtitles.size))
                        }
                        if (current.isVeryHighBitrate) add(strings.streamHighBitrateWarning)
                        if (pickerMode == StreamPickerMode.PLAY) {
                            add(strings.streamLongPressExternalHintDesktop)
                        }
                    }.joinToString("  •  ")

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF101010))
                            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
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
                        if (techMeta.isNotBlank()) {
                            Text(
                                text = techMeta,
                                color = Color.White.copy(alpha = 0.55f),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // External Player Rescue Side Sheet (right-click, long-press, or Context Menu key in PLAY mode)
        externalPlayerTargetStream?.let { targetStream ->
            val installedPlayers = remember(targetStream.id) { controller.getInstalledExternalPlayers() }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.68f)),
                contentAlignment = Alignment.CenterEnd
            ) {
                Column(
                    modifier = Modifier
                        .width(420.dp)
                        .fillMaxHeight()
                        .background(Color(0xFF0E0E0E))
                        .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)))
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = strings.externalPlayerMenuTitle,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = targetStream.title,
                        color = Color.White.copy(alpha = 0.68f),
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    ListItem(
                        selected = false,
                        onClick = {
                            externalPlayerTargetStream = null
                            controller.onStreamSelectedInPicker(targetStream)
                        },
                        leadingContent = { KelpIcon(KelpIconType.PLAY, color = LocalContentColor.current, size = 16.dp) },
                        headlineContent = { Text(strings.externalPlayerPlayInKelp, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) },
                        colors = tvMonochromeListItemColors(),
                        scale = ListItemDefaults.scale(focusedScale = 1.0f)
                    )

                    installedPlayers.forEach { app ->
                        ListItem(
                            selected = false,
                            onClick = {
                                externalPlayerTargetStream = null
                                controller.openStreamInExternalPlayer(
                                    summary = currentDetail.summary,
                                    stream = targetStream,
                                    targetAppId = app.id,
                                    season = currentDetail.selectedSeason,
                                    episode = currentDetail.selectedEpisode
                                )
                            },
                            leadingContent = { KelpIcon(KelpIconType.EXTERNAL_OPEN, color = LocalContentColor.current, size = 16.dp) },
                            headlineContent = { Text(strings.externalPlayerOpenWith(app.displayName), fontSize = 14.sp, fontWeight = FontWeight.SemiBold) },
                            colors = tvMonochromeListItemColors(),
                            scale = ListItemDefaults.scale(focusedScale = 1.0f)
                        )
                    }

                    ListItem(
                        selected = false,
                        onClick = {
                            externalPlayerTargetStream = null
                            controller.openStreamInExternalPlayer(
                                summary = currentDetail.summary,
                                stream = targetStream,
                                targetAppId = null,
                                season = currentDetail.selectedSeason,
                                episode = currentDetail.selectedEpisode
                            )
                        },
                        leadingContent = { KelpIcon(KelpIconType.EXTERNAL_OPEN, color = LocalContentColor.current, size = 16.dp) },
                        headlineContent = { Text(strings.externalPlayerOpenChooser, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) },
                        colors = tvMonochromeListItemColors(),
                        scale = ListItemDefaults.scale(focusedScale = 1.0f)
                    )

                    Spacer(modifier = Modifier.weight(1f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TvMonochromeActionButton(
                            label = strings.commonClose,
                            icon = KelpIconType.CLOSE,
                            onClick = { externalPlayerTargetStream = null }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DesktopStreamPickerPill(
    label: String,
    selected: Boolean,
    icon: KelpIconType? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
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
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                KelpIcon(icon = icon, color = LocalContentColor.current, size = 12.dp)
            }
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DesktopRichStreamCard(
    stream: ResolvedStream,
    actionLabel: String,
    isOfflinePinned: Boolean = false,
    isTopRecommended: Boolean = false,
    onInspected: () -> Unit,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val s = LocalKelpStrings.current
    val tags = remember(stream) { stream.resolvedTags() }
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
        modifier = modifier
    ) {
        val primaryFg = LocalContentColor.current
        val isHighlighted = primaryFg == Color.Black
        val secondaryFg = primaryFg.copy(alpha = 0.65f)
        val dividerColor = primaryFg.copy(alpha = 0.14f)

        LaunchedEffect(isHighlighted) {
            if (isHighlighted) onInspected()
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Left Resolution & Source Block
            Column(
                modifier = Modifier.width(72.dp),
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
                        badges.take(7).forEach { (badgeText, emphasized) ->
                            val bg = when {
                                emphasized && isHighlighted -> Color.Black
                                emphasized -> Color.White
                                isHighlighted -> Color.Black.copy(alpha = 0.10f)
                                else -> Color.White.copy(alpha = 0.12f)
                            }
                            val fg = when {
                                emphasized && isHighlighted -> Color.White
                                emphasized -> Color.Black
                                isHighlighted -> Color.Black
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
                modifier = Modifier.widthIn(min = 90.dp),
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
internal fun TvMonochromeActionButton(
    label: String,
    icon: KelpIconType,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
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
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            KelpIcon(
                icon = icon,
                color = LocalContentColor.current,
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

private fun buildDetailMetadataTags(detail: ContentDetailViewState, s: KelpStrings): String {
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
