package page.kelp.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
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

private enum class StreamFilterMode(val label: String) {
    ALL("Vše"),
    UHD_4K("4K UHD"),
    FHD_1080P("1080p"),
    CZ_SK("CZ / SK"),
    HDR("HDR")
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
                    label = "Zpět",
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
                                title = "Připravit offline",
                                subtitle = "Uloží film pro přehrávání bez internetu",
                                icon = KelpIconType.DOWNLOAD
                            ) {
                                showMoreSheet = false
                                controller.openDownloadPickerForCurrentDetail()
                            }
                        )
                        isMovieOfflineReady -> add(
                            TvSheetAction(
                                id = "del_offline",
                                title = "Smazat offline kopii",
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
                                    title = "Pozastavit stahování ($pct %)",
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
                                title = "Pozastavit stahování",
                                subtitle = "Čeká ve frontě",
                                icon = KelpIconType.PAUSE
                            ) {
                                controller.offlineManager.pauseDownload(offlineMovieItem.id)
                                showMoreSheet = false
                            }
                        )
                        offlineMovieItem.status == OfflineDownloadStatus.PAUSED -> add(
                            TvSheetAction(
                                id = "resume_offline",
                                title = "Pokračovat ve stahování",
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
                                    title = "Zkusit stáhnout znovu",
                                    icon = KelpIconType.REFRESH
                                ) {
                                    controller.offlineManager.retryDownload(offlineMovieItem.id)
                                    showMoreSheet = false
                                }
                            )
                            add(
                                TvSheetAction(
                                    id = "cancel_offline",
                                    title = "Zrušit a smazat stahování",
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
                                title = "Vybrat jiný online zdroj",
                                icon = KelpIconType.PLAY
                            ) {
                                showMoreSheet = false
                                controller.openStreamSelectModal()
                            }
                        )
                    }

                    add(
                        TvSheetAction(
                            id = "watched",
                            title = if (isMovieWatched) "Resetovat stav zhlédnutí" else "Označit jako zhlédnuto",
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
                            title = "Výběr série",
                            subtitle = "Přejít na seznam sérií a epizod",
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
                                title = "Smazat všechny offline díly (${offlineShowItems.size})",
                                subtitle = "Uvolní místo ze všech sérií",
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
                                title = "Resetovat historii seriálu",
                                subtitle = "Označí všechny díly jako nezhlédnuté",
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
                subtitle = "Další možnosti",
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
            val seasonTitle = season.name.ifBlank { "Série ${season.seasonNumber}" }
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
                            title = "Otevřít sérii",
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
                        title = "Stáhnout celou sérii offline",
                        subtitle = "Vybere vzorový stream a stáhne chybějící díly",
                        icon = KelpIconType.DOWNLOAD
                    ) {
                        longPressedSeason = null
                        controller.openSeasonBatchDownloadPickerForSeason(season.seasonNumber)
                    }
                )
                add(
                    TvSheetAction(
                        id = "dl_season_unwatched",
                        title = "Stáhnout jen nezhlédnuté díly",
                        subtitle = "Přeskočí již zhlédnuté epizody",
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
                        title = "Stáhnout dalších 3 nezhlédnuté díly",
                        subtitle = "Rychlá příprava při menším úložišti",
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
                            title = "Smazat offline kopie série (${seasonOfflineItems.size})",
                            subtitle = "Uvolní místo z této série",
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
                        title = if (allWatched) "Označit sérii jako nezhlédnutou" else "Označit sérii jako zhlédnutou",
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
                    if (totalEpsHint > 0) append(" • $totalEpsHint dílů")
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
                            title = "Přehrát offline",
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
                            title = "Vybrat jiný online zdroj",
                            icon = KelpIconType.PLAY
                        ) {
                            longPressedEpisode = null
                            controller.openStreamSelectModal(season = seasonNum, episode = ep.episodeNumber)
                        }
                    )
                } else {
                    add(
                        TvSheetAction(
                            id = "play_ep",
                            title = "Přehrát $epCode",
                            subtitle = "Vybrat stream k přehrání",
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
                            title = "Připravit díl offline",
                            subtitle = "Uloží tento díl do zařízení",
                            icon = KelpIconType.DOWNLOAD
                        ) {
                            longPressedEpisode = null
                            controller.openDownloadPickerForCurrentDetail(season = seasonNum, episode = ep.episodeNumber)
                        }
                    )
                    isOfflineReady -> add(
                        TvSheetAction(
                            id = "del_ep_offline",
                            title = "Smazat offline kopii dílu",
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
                                title = "Pozastavit stahování ($pct %)",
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
                            title = "Pozastavit stahování",
                            subtitle = "Čeká ve frontě",
                            icon = KelpIconType.PAUSE
                        ) {
                            controller.offlineManager.pauseDownload(epOffline.id)
                            longPressedEpisode = null
                        }
                    )
                    epOffline.status == OfflineDownloadStatus.PAUSED -> add(
                        TvSheetAction(
                            id = "resume_ep_offline",
                            title = "Pokračovat ve stahování",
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
                                title = "Zkusit stáhnout znovu",
                                icon = KelpIconType.REFRESH
                            ) {
                                controller.offlineManager.retryDownload(epOffline.id)
                                longPressedEpisode = null
                            }
                        )
                        add(
                            TvSheetAction(
                                id = "cancel_ep_offline",
                                title = "Zrušit a smazat stahování",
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
                        title = if (isWatched) "Označit díl jako nezhlédnutý" else "Označit díl jako zhlédnutý",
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
                        title = "Možnosti celé série $seasonNum…",
                        subtitle = "Stažení nebo označení celé série",
                        icon = KelpIconType.SERIES
                    ) {
                        val activeSeasonObj = currentDetail.tvDetail?.seasons?.firstOrNull { it.seasonNumber == seasonNum }
                            ?: TvSeason(
                                seasonNumber = seasonNum,
                                name = "Série $seasonNum",
                                episodeCount = currentDetail.episodes.size
                            )
                        longPressedEpisode = null
                        longPressedSeason = activeSeasonObj
                    }
                )
            }
            TvTrappedSideSheetDialog(
                title = "${ep.episodeNumber}. ${ep.name.ifBlank { "Epizoda ${ep.episodeNumber}" }}",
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

    val tagsText = remember(currentDetail, isMovieWatched, movieResumeSec, offlineMovieItem, offlineShowCompletedCount) {
        val base = buildDetailMetadataTags(currentDetail)
        buildList {
            if (base.isNotBlank()) add(base)
            when {
                !isSeries && movieResumeSec > 0 -> add("Rozkoukáno")
                !isSeries && isMovieWatched -> add("Zhlédnuto")
            }
            if (!isSeries && offlineMovieItem != null && offlineMovieItem.isCompleted) {
                add("Offline (${offlineMovieItem.sizeLabel})")
            } else if (isSeries && offlineShowCompletedCount > 0) {
                add("Offline ($offlineShowCompletedCount dílů)")
            }
        }.joinToString("  •  ")
    }

    val overviewText = remember(currentDetail) {
        currentDetail.movieDetail?.overview?.takeIf { it.isNotBlank() }
            ?: currentDetail.tvDetail?.overview?.takeIf { it.isNotBlank() }
            ?: summary.overview.ifBlank { "Popis není k dispozici." }
    }

    val primaryButtonLabel = when {
        isSeries -> "Výběr epizody"
        isMovieOfflineCompleted && movieResumeSec > 0 -> "Přehrát offline (${formatResumeClock(movieResumeSec)})"
        isMovieOfflineCompleted -> "Přehrát offline"
        movieResumeSec > 0 -> "Pokračovat od ${formatResumeClock(movieResumeSec)}"
        isMovieWatched -> "Přehrát znovu"
        else -> "Přehrát film"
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
            label = if (collectionCount > 0) "V kolekci ($collectionCount)" else "Uložit do kolekce",
            icon = if (collectionCount > 0) KelpIconType.CHECK else KelpIconType.COLLECTION,
            onClick = onOpenCollections
        ),
        OverviewBtn("Další", KelpIconType.MORE_VERT, onOpenMoreSheet)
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
            text = "$seriesTitle  •  Výběr série",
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
                    text = "Načítám série...",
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
                    text = "Žádné série nejsou k dispozici.",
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
                itemsIndexed(seasons, key = { _, s -> s.seasonNumber }) { index, season ->
                    val seasonTitle = season.name.ifBlank { "Série ${season.seasonNumber}" }
                    val yearPart = season.airDate?.take(4)?.takeIf { it.isNotBlank() }
                    val seasonItems = seasonProgressMap[season.seasonNumber].orEmpty()
                    val hasInProgress = seasonItems.any {
                        it.status == WatchedStatus.IN_PROGRESS && (it.watchedDurationSeconds ?: 0) > 0
                    }
                    val watchedCount = seasonItems.count { it.status == WatchedStatus.WATCHED }
                    val allWatched = season.episodeCount > 0 && watchedCount >= season.episodeCount
                    val statusPart = when {
                        hasInProgress || (watchedCount > 0 && !allWatched) -> "Rozkoukáno"
                        allWatched -> "Zhlédnuto"
                        else -> null
                    }
                    val offCount = offlineSeasonCounts[season.seasonNumber] ?: 0
                    val trailingLabel = buildString {
                        if (offCount > 0) append("Offline $offCount")
                        if (statusPart != null) {
                            if (isNotEmpty()) append(" • ")
                            append(statusPart)
                        }
                        if (season.episodeCount > 0) {
                            if (isNotEmpty()) append(" • ")
                            append("${season.episodeCount} dílů")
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
                text = "Pro více možností podržte tlačítko OK",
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
                text = "$seriesTitle  •  Série $seasonNumber",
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
                        text = "Načítám díly...",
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
                        text = "Pro tuto sérii nebyly nalezeny žádné díly.",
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
                        val epName = ep.name.ifBlank { "Epizoda ${ep.episodeNumber}" }
                        val epRuntime = ep.runtime ?: 0
                        val offlineTag = when {
                            epOffline == null -> null
                            epOffline.isCompleted -> "OFFLINE"
                            epOffline.status == OfflineDownloadStatus.DOWNLOADING ->
                                "${((epLive?.fraction ?: epOffline.progressFraction) * 100f).roundToInt()} %"
                            epOffline.isActive -> "FRONTA"
                            epOffline.status == OfflineDownloadStatus.PAUSED -> "PAUZA"
                            else -> "CHYBA"
                        }
                        val trailingInfo = buildString {
                            if (offlineTag != null) append(offlineTag)
                            when {
                                isInProgress -> {
                                    if (isNotEmpty()) append(" • ")
                                    append("Rozkoukáno")
                                }
                                isWatched -> {
                                    if (isNotEmpty()) append(" • ")
                                    append("Zhlédnuto")
                                }
                            }
                            if (epRuntime > 0) {
                                if (isNotEmpty()) append(" • ")
                                append("${epRuntime}m")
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
                                        text = "Pokračovat od ${formatResumeClock(epResumeSec)}",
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
                    text = "Pro více možností podržte tlačítko OK",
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
                                text = "OFFLINE • ${focusedOffline.sizeLabel}",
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
                    if (focusedIsOfflineReady) add("Uloženo offline (${focusedOffline.sizeLabel})")
                    when {
                        focusedIsInProgress -> add("Rozkoukáno (od ${formatResumeClock(focusedResumeSec)})")
                        focusedIsWatched -> add("Zhlédnuto")
                    }
                    if (focusedRuntime > 0) add("$focusedRuntime min")
                    val epYear = focusedEpisode.airDate?.take(4)?.takeIf { it.isNotBlank() }
                    if (epYear != null) add(epYear)
                    if (focusedEpisode.voteAverage > 0.0) {
                        add("Hodnocení ${(focusedEpisode.voteAverage * 10).roundToInt()} %")
                    }
                }.joinToString("  •  ")

                Text(
                    text = "${focusedEpisode.episodeNumber}. ${focusedEpisode.name.ifBlank { "Epizoda ${focusedEpisode.episodeNumber}" }}",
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
                    text = focusedEpisode.overview.ifBlank { "Popis tohoto dílu není k dispozici." },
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

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvCompactActionChip(
    label: String,
    icon: KelpIconType,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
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
            border = Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)), shape = RoundedCornerShape(6.dp)),
            focusedBorder = Border.None
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        modifier = modifier.onFocusChanged { isFocused = it.isFocused }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            KelpIcon(icon = icon, color = if (isFocused) Color.Black else Color.White, size = 13.dp)
            Text(text = label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
    var showCreate by remember { mutableStateOf(false) }
    if (!showCreate) {
        val actions = buildList {
            collections.forEach { list ->
                val checked = list.id in selectedIds
                add(
                    TvSheetAction(
                        id = "col_${list.id}",
                        title = list.name,
                        trailing = if (checked) "Přidáno" else "Přidat",
                        icon = if (list.id == "favorites") KelpIconType.HEART else KelpIconType.COLLECTION,
                        selected = checked
                    ) { onToggleCollection(list.id) }
                )
            }
            add(
                TvSheetAction(
                    id = "create_new",
                    title = "Nová kolekce…",
                    subtitle = "Vytvořit a ihned přidat tento titul",
                    icon = KelpIconType.PLUS
                ) { showCreate = true }
            )
        }
        TvTrappedSideSheetDialog(
            title = "Přidat do kolekce",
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
 * High-contrast monochrome Stream Selection Dialog (`androidx.tv.material3`).
 * No red borders or decorative boxes — clean white focus on dark background with trapped D-pad navigation.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvStreamPickerOverlay(
    controller: KelpAppController
) {
    val detailState by controller.detailState.collectAsState()
    val currentDetail = detailState ?: return
    val streamSearchState by controller.streamSearchState.collectAsState()
    val offlineDownloads by controller.offlineDownloads.collectAsState()
    val rawOnlineStreams = streamSearchState?.streams ?: emptyList()
    val isLoading = streamSearchState == null || !streamSearchState!!.isFinished
    val pickerMode = currentDetail.streamPickerMode
    var saveOfflineToggle by remember(pickerMode) { mutableStateOf(false) }
    val effectiveDownloadOnClick = pickerMode == StreamPickerMode.PLAY && saveOfflineToggle

    val completedOfflineItem = remember(offlineDownloads, currentDetail.summary, currentDetail.selectedSeason, currentDetail.selectedEpisode) {
        val tmdbId = currentDetail.summary.tmdbId ?: currentDetail.summary.id.hashCode()
        controller.getCompletedOfflineItem(
            mediaType = currentDetail.summary.type,
            tmdbId = tmdbId,
            seasonNumber = if (currentDetail.summary.type == MediaType.SERIES) currentDetail.selectedSeason else null,
            episodeNumber = if (currentDetail.summary.type == MediaType.SERIES) currentDetail.selectedEpisode else null
        )
    }

    val streams = remember(rawOnlineStreams, completedOfflineItem, pickerMode, effectiveDownloadOnClick) {
        if (pickerMode == StreamPickerMode.PLAY && !effectiveDownloadOnClick && completedOfflineItem != null) {
            listOf(completedOfflineItem.toResolvedOfflineStream()) + rawOnlineStreams
        } else {
            rawOnlineStreams
        }
    }

    var activeFilter by remember { mutableStateOf(StreamFilterMode.ALL) }
    val filteredStreams = remember(streams, activeFilter) {
        streams.filter { s ->
            if (s.sourceAddonId == "kelp_offline") return@filter true
            val combined = "${s.title} ${s.quality} ${s.resolution} ${s.codecs} ${s.language}".lowercase()
            when (activeFilter) {
                StreamFilterMode.ALL -> true
                StreamFilterMode.UHD_4K -> combined.contains("2160") || combined.contains("4k") || combined.contains("uhd")
                StreamFilterMode.FHD_1080P -> combined.contains("1080") || combined.contains("fhd")
                StreamFilterMode.CZ_SK -> combined.contains("cz") || combined.contains("sk") || combined.contains("dab") || combined.contains("tit")
                StreamFilterMode.HDR -> combined.contains("hdr") || combined.contains("dv") || combined.contains("dolby")
            }
        }
    }

    val closeButtonFocusRequester = remember { FocusRequester() }
    val filterFocusRequesters = remember { List(StreamFilterMode.entries.size) { FocusRequester() } }
    val modeToggleFocusRequester = remember { FocusRequester() }
    val streamItemRequesters = remember(filteredStreams.size) { List(filteredStreams.size) { FocusRequester() } }

    LaunchedEffect(filteredStreams.size, isLoading) {
        delay(50)
        if (filteredStreams.isNotEmpty()) {
            runCatching { streamItemRequesters[0].requestFocus() }
        } else {
            runCatching { filterFocusRequesters[0].requestFocus() }
        }
    }

    val episodeSubtitle = if (currentDetail.summary.type == MediaType.SERIES) {
        val sCode = currentDetail.selectedSeason.toString().padStart(2, '0')
        val eCode = currentDetail.selectedEpisode.toString().padStart(2, '0')
        "  •  S${sCode}E${eCode}"
    } else {
        ""
    }

    val pickerSubtitle = when {
        effectiveDownloadOnClick -> "Režim stahování: kliknutím na stream jej uložíte offline (${filteredStreams.size} zdrojů)"
        pickerMode == StreamPickerMode.PLAY -> if (isLoading) {
            "Prohledávám aktivní doplňky..."
        } else {
            "Vyberte stream k přehrání (${filteredStreams.size} zdrojů)"
        }
        pickerMode == StreamPickerMode.DOWNLOAD_SINGLE -> if (isLoading) {
            "Hledám streamy k uložení pro offline přehrávání..."
        } else {
            "Vyberte stream pro stažení offline (${filteredStreams.size} zdrojů)"
        }
        pickerMode is StreamPickerMode.DOWNLOAD_SEASON_BATCH -> if (isLoading) {
            "Hledám vzorový stream pro dávkové stažení (${pickerMode.episodesToDownload.size} dílů)..."
        } else {
            "Vyberte vzorový stream pro ${pickerMode.episodesToDownload.size} dílů — ostatní se spárují automaticky"
        }
        else -> "Vyberte náhradní zdroj pro spuštění offline stahování (${filteredStreams.size} zdrojů)"
    }

    val primaryActionText = when {
        effectiveDownloadOnClick -> "Stáhnout"
        pickerMode == StreamPickerMode.PLAY -> "Přehrát"
        pickerMode == StreamPickerMode.DOWNLOAD_SINGLE -> "Stáhnout"
        pickerMode is StreamPickerMode.DOWNLOAD_SEASON_BATCH -> "Použít vzor"
        else -> "Stáhnout"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.94f)),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = 800.dp)
                .fillMaxWidth()
                .padding(horizontal = 40.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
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
                        fontSize = 13.sp
                    )
                }

                TvMonochromeActionButton(
                    label = "Zavřít",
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
                                    runCatching { filterFocusRequesters[activeFilter.ordinal].requestFocus() }
                                    true
                                }
                                else -> false
                            }
                        }
                )
            }

            // 2. Filter Chips + Offline Mode Switch Pill (for easy D-pad access)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StreamFilterMode.entries.forEachIndexed { idx, mode ->
                    val isSelected = activeFilter == mode
                    Surface(
                        onClick = { activeFilter = mode },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = if (isSelected) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.06f),
                            contentColor = Color.White,
                            focusedContainerColor = Color.White,
                            focusedContentColor = Color.Black
                        ),
                        border = ClickableSurfaceDefaults.border(
                            border = if (isSelected) {
                                Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)))
                            } else {
                                Border.None
                            }
                        ),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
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
                                        if (filteredStreams.isNotEmpty()) {
                                            runCatching { streamItemRequesters[0].requestFocus() }
                                        }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                                        if (idx > 0) {
                                            runCatching { filterFocusRequesters[idx - 1].requestFocus() }
                                        }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                        if (idx < StreamFilterMode.entries.lastIndex) {
                                            runCatching { filterFocusRequesters[idx + 1].requestFocus() }
                                        } else if (pickerMode == StreamPickerMode.PLAY) {
                                            runCatching { modeToggleFocusRequester.requestFocus() }
                                        }
                                        true
                                    }
                                    else -> false
                                }
                            }
                    ) {
                        Text(
                            text = mode.label,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                if (pickerMode == StreamPickerMode.PLAY) {
                    Spacer(modifier = Modifier.weight(1f))
                    TvCompactActionChip(
                        label = if (saveOfflineToggle) "Režim: Stáhnout offline" else "Uložit offline",
                        icon = KelpIconType.DOWNLOAD,
                        onClick = { saveOfflineToggle = !saveOfflineToggle },
                        modifier = Modifier
                            .focusRequester(modeToggleFocusRequester)
                            .onPreviewKeyEvent { event ->
                                if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                when (event.nativeKeyEvent.keyCode) {
                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                        runCatching { closeButtonFocusRequester.requestFocus() }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                                        if (filteredStreams.isNotEmpty()) {
                                            runCatching { streamItemRequesters[0].requestFocus() }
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
            }

            if (isLoading && filteredStreams.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Hledám dostupné streamy...",
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 15.sp
                    )
                }
            } else if (filteredStreams.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (streams.isEmpty()) {
                            "Žádné streamy nebyly nalezeny. Zkontrolujte nainstalované doplňky v Nastavení."
                        } else {
                            "Žádný stream neodpovídá zvolenému filtru (${activeFilter.label})."
                        },
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    itemsIndexed(filteredStreams, key = { i, s -> "${s.id}_$i" }) { index, stream ->
                        val isOfflineCopy = stream.sourceAddonId == "kelp_offline"
                        TvMonochromeStreamListItem(
                            stream = stream,
                            actionLabel = if (isOfflineCopy) "Přehrát offline" else primaryActionText,
                            isOfflinePinned = isOfflineCopy,
                            onClick = {
                                if (effectiveDownloadOnClick && !isOfflineCopy) {
                                    controller.enqueueDownloadFromDetail(
                                        stream = stream,
                                        season = currentDetail.selectedSeason,
                                        episode = currentDetail.selectedEpisode
                                    )
                                    controller.closeStreamSelectModal()
                                } else {
                                    controller.onStreamSelectedInPicker(stream)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(streamItemRequesters[index])
                                .onPreviewKeyEvent { event ->
                                    if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (event.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                            if (index == 0) {
                                                runCatching { filterFocusRequesters[activeFilter.ordinal].requestFocus() }
                                                true
                                            } else {
                                                false
                                            }
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> index == filteredStreams.lastIndex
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
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvMonochromeStreamListItem(
    stream: ResolvedStream,
    actionLabel: String = "Přehrát",
    isOfflinePinned: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val combined = "${stream.title} ${stream.quality} ${stream.resolution} ${stream.codecs} ${stream.language}".lowercase()
    val is4K = combined.contains("2160") || combined.contains("4k") || combined.contains("uhd")
    val is1080p = combined.contains("1080") || combined.contains("fhd")
    val isHdr = combined.contains("hdr") || combined.contains("dv") || combined.contains("dolby")
    val isHevc = combined.contains("hevc") || combined.contains("x265") || combined.contains("h265")
    val isCz = combined.contains("cz") || combined.contains("sk") || combined.contains("dab")

    val resolutionTag = when {
        isOfflinePinned -> "OFFLINE • ULOŽENO V APLIKACI"
        is4K -> "4K UHD"
        is1080p -> "1080p"
        stream.resolution.isNotBlank() -> stream.resolution
        else -> "AUTO"
    }

    val detailsLine = buildList {
        add(resolutionTag)
        if (isCz) add("CZ / SK")
        if (isHdr) add("HDR")
        if (isHevc) add("HEVC")
        if (stream.sizeLabel.isNotBlank()) add(stream.sizeLabel)
        if (!isOfflinePinned && stream.sourceAddonName.isNotBlank()) add(stream.sourceAddonName)
    }.joinToString("  •  ")

    ListItem(
        selected = isOfflinePinned,
        onClick = onClick,
        headlineContent = {
            Text(
                text = stream.title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        supportingContent = {
            Text(
                text = detailsLine,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingContent = {
            Text(
                text = actionLabel,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        },
        colors = tvMonochromeListItemColors(),
        scale = ListItemDefaults.scale(focusedScale = 1.0f),
        modifier = modifier
    )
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

private fun buildDetailMetadataTags(detail: ContentDetailViewState): String {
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
            when {
                count == 1 -> "1 řada"
                count in 2..4 -> "$count řady"
                count >= 5 -> "$count řad"
                else -> "Seriál"
            }
        }
        MediaType.MOVIE -> {
            val runtime = movie?.runtime ?: 0
            if (runtime > 0) "$runtime min" else "Film"
        }
    }

    val ratingPct = (summary.voteAverage * 10.0).roundToInt()
    val ratingText = if (ratingPct > 0) "Hodnocení $ratingPct %" else null

    return listOfNotNull(
        genresText.takeIf { it.isNotBlank() },
        yearText?.takeIf { it.isNotBlank() },
        durationOrSeasons,
        ratingText
    ).joinToString("  •  ")
}
