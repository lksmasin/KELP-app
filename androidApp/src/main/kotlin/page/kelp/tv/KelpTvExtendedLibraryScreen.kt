package page.kelp.tv

import android.view.KeyEvent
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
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
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Glow
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import page.kelp.core.model.MediaList
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.OfflineDownloadItem
import page.kelp.core.model.OfflineDownloadLiveProgress
import page.kelp.core.model.OfflineDownloadStatus
import page.kelp.core.model.OfflineStorageStats
import page.kelp.core.model.WatchedStatus
import page.kelp.core.model.WatchedType
import page.kelp.core.model.formatOfflineBytes
import page.kelp.core.storage.KelpStorageRepository
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType

enum class TvLibrarySection(val label: String, val icon: KelpIconType) {
    CONTINUE_WATCHING("Rozkoukané", KelpIconType.PLAY),
    COLLECTIONS("Kolekce", KelpIconType.COLLECTION),
    OFFLINE("Stažené", KelpIconType.DOWNLOAD),
    HISTORY("Historie", KelpIconType.TIMELINE_LIST)
}

private enum class TvLibraryQuickFilter(val label: String) {
    ALL("Vše"),
    MOVIES("Filmy"),
    SERIES("Seriály"),
    OFFLINE("Offline"),
    UNWATCHED("Nezhlédnuté"),
    WATCHED("Zhlédnuto")
}

private enum class TvLibrarySortMode(val label: String) {
    RECENT("Nedávné"),
    TITLE_ASC("A–Z"),
    YEAR_DESC("Rok"),
    RATING_DESC("Hodnocení")
}

private data class TvLibraryEntry(
    val key: String,
    val media: MediaSummary,
    val typeLabel: String,
    val statusBadge: String,
    val pillBadge: String?,
    val progressFraction: Float?,
    val isWatched: Boolean,
    val hasOfflineCopy: Boolean,
    val offlineItem: OfflineDownloadItem?,
    val watchedRecordId: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val sortTimestamp: Long = 0L
)

private sealed class TvOfflineRow {
    data class QueueItem(val item: OfflineDownloadItem) : TvOfflineRow()
    data class CompletedMovie(val item: OfflineDownloadItem) : TvOfflineRow()
    data class CompletedSeries(val showTmdbId: Int, val episodes: List<OfflineDownloadItem>) : TvOfflineRow()
}

internal data class TvSheetAction(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val trailing: String? = null,
    val icon: KelpIconType? = null,
    val selected: Boolean = false,
    val onClick: () -> Unit
)

private const val TV_LIBRARY_GRID_COLUMNS = 4
private const val TV_LIBRARY_DIMMED_ALPHA = 0.48f

/**
 * 10-Foot Android TV Library Screen with calm two-pane navigation:
 * - Left Rail (224dp): 5 library sections + compact profile/storage stats.
 *   Focus on a section immediately previews its content on the right; DPAD_RIGHT enters content.
 * - Right Pane: single compact header (focused title + 2 clean cycle pills for Filter & Sort)
 *   above a clean 4-column poster grid or single-column Offline list.
 * - Long-press OK or MENU/INFO on any poster opens a focus-trapped OS Dialog Side Sheet
 *   (`TvTrappedSideSheetDialog`) so focus can NEVER leak to the background or top TabRow.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun TvLibraryScreen(
    controller: KelpAppController
) {
    var activeTab by remember { mutableStateOf(TvLibrarySection.CONTINUE_WATCHING) }
    var activeFilter by remember { mutableStateOf(TvLibraryQuickFilter.ALL) }
    var sortMode by remember { mutableStateOf(TvLibrarySortMode.RECENT) }

    val activeProfile by controller.storage.activeProfile.collectAsState()
    val upNextItems by controller.storage.upNextItems.collectAsState()
    val watchedItems by controller.storage.watchedItems.collectAsState()
    val mediaLists by controller.mediaLists.collectAsState()
    val mediaListItems by controller.mediaListItemsByListId.collectAsState()
    val offlineDownloads by controller.offlineDownloads.collectAsState()
    val offlineLiveProgress by controller.offlineLiveProgress.collectAsState()
    val storageStats by controller.offlineStorageStats.collectAsState()
    val settings by controller.appSettings.collectAsState()
    val statusMessage by controller.libraryStatusMessage.collectAsState()

    var selectedCollectionId by remember(mediaLists) {
        mutableStateOf(mediaLists.firstOrNull()?.id ?: KelpStorageRepository.FAVORITES_LIST_ID)
    }
    if (mediaLists.isNotEmpty() && mediaLists.none { it.id == selectedCollectionId }) {
        selectedCollectionId = mediaLists.first().id
    }

    // Active Dialog Side Sheets (isolated OS focus scopes -> zero focus leaks!)
    var managedEntry by remember { mutableStateOf<TvLibraryEntry?>(null) }
    var showCreateCollectionSheet by remember { mutableStateOf(false) }
    var selectedOfflineRowForSheet by remember { mutableStateOf<TvOfflineRow?>(null) }

    var isLeftRailFocused by remember { mutableStateOf(false) }
    var isRightPaneFocused by remember { mutableStateOf(false) }

    LaunchedEffect(activeTab) {
        if (activeTab == TvLibrarySection.OFFLINE) {
            controller.offlineManager.refreshStorageStats()
        }
    }

    val fallbackTopTabRequester = remember { FocusRequester() }
    val fallbackEntryRequester = remember { FocusRequester() }
    val topBarActiveTabFocusRequester = LocalTvActiveTabFocusRequester.current ?: fallbackTopTabRequester
    val contentEntryFocusRequester = LocalTvContentEntryFocusRequester.current ?: fallbackEntryRequester

    val sections = TvLibrarySection.entries
    val leftRailRequesters = remember { List(sections.size) { FocusRequester() } }
    val activeTabIndex = sections.indexOf(activeTab).coerceAtLeast(0)

    val filterBtnRequester = remember { FocusRequester() }
    val sortBtnRequester = remember { FocusRequester() }
    val clearHistoryBtnRequester = remember { FocusRequester() }
    val firstPosterFocusRequester = remember { FocusRequester() }
    val firstCollectionPillRequester = remember { FocusRequester() }
    val firstOfflineControlRequester = remember { FocusRequester() }
    val firstOfflineRowRequester = remember { FocusRequester() }

    val completedOfflineMovieByTmdb = remember(offlineDownloads) {
        offlineDownloads
            .filter { it.mediaType == MediaType.MOVIE && it.isCompleted }
            .associateBy { it.tmdbId }
    }
    val completedOfflineShowCounts = remember(offlineDownloads) {
        offlineDownloads
            .filter { it.mediaType == MediaType.SERIES && it.isCompleted }
            .groupBy { it.tmdbId }
            .mapValues { it.value.size }
    }
    val watchedMovieIds = remember(watchedItems) {
        watchedItems
            .filter { it.type == WatchedType.MOVIE && it.status == WatchedStatus.WATCHED }
            .map { it.tmdbId }
            .toSet()
    }
    val watchedShowIds = remember(watchedItems) {
        watchedItems
            .filter { it.type == WatchedType.EPISODE && it.status == WatchedStatus.WATCHED }
            .map { it.showTmdbId ?: it.tmdbId }
            .toSet()
    }

    val watchedMoviesCount = remember(watchedItems) {
        watchedItems.count { it.type == WatchedType.MOVIE && it.status == WatchedStatus.WATCHED }
    }
    val watchedEpisodesCount = remember(watchedItems) {
        watchedItems.count { it.type == WatchedType.EPISODE && it.status == WatchedStatus.WATCHED }
    }
    val totalWatchHours = remember(watchedItems) {
        val totalSec = watchedItems.sumOf { (it.watchedDurationSeconds ?: 0).toLong() }
        ((totalSec / 3600.0) * 10.0).roundToInt() / 10.0
    }

    val continueEntries = remember(upNextItems, completedOfflineMovieByTmdb, completedOfflineShowCounts) {
        upNextItems.mapIndexed { idx, item ->
            val tmdbId = item.showTmdbId ?: item.tmdbId
            val isSeries = item.type == WatchedType.EPISODE
            val isResume = !item.isNextEpisode && item.resumePositionSeconds > 0
            val fraction = if (isResume && item.progress > 0.0) {
                item.progress.toFloat().coerceIn(0.04f, 0.96f)
            } else null

            val statusText = when {
                isResume && isSeries -> "S${item.seasonNumber ?: 1}, E${item.episodeNumber ?: 1} • Pokračovat od ${formatLibraryResumeClockExt(item.resumePositionSeconds)}"
                isResume -> "Pokračovat od ${formatLibraryResumeClockExt(item.resumePositionSeconds)}"
                isSeries -> "Další díl: S${item.seasonNumber ?: 1}, E${item.episodeNumber ?: 1}"
                else -> "Rozkoukáno"
            }
            val pillText = when {
                isSeries && item.seasonNumber != null && item.episodeNumber != null ->
                    "S${item.seasonNumber}:E${item.episodeNumber}"
                isResume -> "ROZKOUKÁNO"
                else -> null
            }
            val offMovie = if (!isSeries) completedOfflineMovieByTmdb[tmdbId] else null
            val hasOff = if (isSeries) (completedOfflineShowCounts[tmdbId] ?: 0) > 0 else offMovie != null

            TvLibraryEntry(
                key = "cont_${item.type.name}_${tmdbId}_${item.seasonNumber ?: 0}_${item.episodeNumber ?: 0}",
                media = MediaSummary(
                    id = "tmdb:$tmdbId",
                    tmdbId = tmdbId,
                    title = item.title,
                    type = if (isSeries) MediaType.SERIES else MediaType.MOVIE,
                    posterUrl = item.posterUrl
                ),
                typeLabel = if (isSeries) "Seriál" else "Film",
                statusBadge = statusText,
                pillBadge = pillText,
                progressFraction = fraction,
                isWatched = false,
                hasOfflineCopy = hasOff,
                offlineItem = offMovie,
                seasonNumber = item.seasonNumber,
                episodeNumber = item.episodeNumber,
                sortTimestamp = (upNextItems.size - idx).toLong()
            )
        }
    }

    val totalCollectionItemsCount = remember(mediaListItems) {
        mediaListItems.values.asSequence().flatten().map { it.id }.distinct().count()
    }

    val collectionEntries = remember(
        selectedCollectionId,
        mediaListItems,
        watchedMovieIds,
        watchedShowIds,
        completedOfflineMovieByTmdb,
        completedOfflineShowCounts
    ) {
        val rawItems = mediaListItems[selectedCollectionId].orEmpty()
        rawItems.mapIndexed { idx, media ->
            val tmdbId = media.tmdbId ?: media.id.hashCode()
            val isSeries = media.type == MediaType.SERIES
            val isW = if (isSeries) tmdbId in watchedShowIds else tmdbId in watchedMovieIds
            val offMovie = if (!isSeries) completedOfflineMovieByTmdb[tmdbId] else null
            val offShowCount = if (isSeries) (completedOfflineShowCounts[tmdbId] ?: 0) else 0
            val hasOff = if (isSeries) offShowCount > 0 else offMovie != null
            TvLibraryEntry(
                key = "col_${selectedCollectionId}_${media.type.name}_${media.id}_$idx",
                media = media,
                typeLabel = if (isSeries) "Seriál" else "Film",
                statusBadge = listOfNotNull(
                    media.year.takeIf { it.isNotBlank() },
                    if (hasOff) (if (isSeries) "Offline ($offShowCount)" else "Offline") else null
                ).joinToString(" • ").ifBlank { "V kolekci" },
                pillBadge = if (isW) "ZHLÉDNUTO" else null,
                progressFraction = null,
                isWatched = isW,
                hasOfflineCopy = hasOff,
                offlineItem = offMovie,
                sortTimestamp = (rawItems.size - idx).toLong()
            )
        }
    }

    val historyEntries = remember(watchedItems, completedOfflineMovieByTmdb, completedOfflineShowCounts) {
        val seenIds = mutableSetOf<String>()
        buildList {
            for (item in watchedItems) {
                val tmdbId = item.showTmdbId ?: item.tmdbId
                val isSeries = item.type == WatchedType.EPISODE
                val uniqueKey = "${if (isSeries) "tv" else "movie"}_$tmdbId"
                if (!seenIds.add(uniqueKey)) continue

                val isCompleted = item.status == WatchedStatus.WATCHED
                val resumeSec = item.watchedDurationSeconds ?: 0
                val statusText = when {
                    isCompleted && isSeries -> "Zhlédnuto • S${item.seasonNumber ?: 1}, E${item.episodeNumber ?: 1}"
                    !isCompleted && isSeries -> "Rozkoukáno • S${item.seasonNumber ?: 1}, E${item.episodeNumber ?: 1} (${formatLibraryResumeClockExt(resumeSec)})"
                    isCompleted -> "Zhlédnuto"
                    else -> "Rozkoukáno (${formatLibraryResumeClockExt(resumeSec)})"
                }
                val pillText = if (isSeries && item.seasonNumber != null && item.episodeNumber != null) {
                    "S${item.seasonNumber}:E${item.episodeNumber}"
                } else if (isCompleted) {
                    "ZHLÉDNUTO"
                } else null
                val fraction = if (!isCompleted && item.progress > 0.0) {
                    item.progress.toFloat().coerceIn(0.04f, 0.96f)
                } else null
                val offMovie = if (!isSeries) completedOfflineMovieByTmdb[tmdbId] else null
                val hasOff = if (isSeries) (completedOfflineShowCounts[tmdbId] ?: 0) > 0 else offMovie != null

                add(
                    TvLibraryEntry(
                        key = "hist_$uniqueKey",
                        media = MediaSummary(
                            id = "tmdb:$tmdbId",
                            tmdbId = tmdbId,
                            title = item.showTitle?.takeIf { it.isNotBlank() } ?: item.title,
                            type = if (isSeries) MediaType.SERIES else MediaType.MOVIE,
                            posterUrl = item.posterPath
                        ),
                        typeLabel = if (isSeries) "Seriál" else "Film",
                        statusBadge = statusText,
                        pillBadge = pillText,
                        progressFraction = fraction,
                        isWatched = isCompleted,
                        hasOfflineCopy = hasOff,
                        offlineItem = offMovie,
                        watchedRecordId = item.id,
                        seasonNumber = item.seasonNumber,
                        episodeNumber = item.episodeNumber,
                        sortTimestamp = item.updatedAtEpochMs
                    )
                )
            }
        }
    }

    val rawGridEntries = when (activeTab) {
        TvLibrarySection.CONTINUE_WATCHING -> continueEntries
        TvLibrarySection.COLLECTIONS -> collectionEntries
        TvLibrarySection.HISTORY -> historyEntries
        TvLibrarySection.OFFLINE -> emptyList()
    }

    val displayEntries = remember(rawGridEntries, activeFilter, sortMode) {
        val filtered = rawGridEntries.filter { entry ->
            when (activeFilter) {
                TvLibraryQuickFilter.ALL -> true
                TvLibraryQuickFilter.MOVIES -> entry.media.type == MediaType.MOVIE
                TvLibraryQuickFilter.SERIES -> entry.media.type == MediaType.SERIES
                TvLibraryQuickFilter.OFFLINE -> entry.hasOfflineCopy
                TvLibraryQuickFilter.UNWATCHED -> !entry.isWatched
                TvLibraryQuickFilter.WATCHED -> entry.isWatched
            }
        }
        when (sortMode) {
            TvLibrarySortMode.RECENT -> filtered.sortedByDescending { it.sortTimestamp }
            TvLibrarySortMode.TITLE_ASC -> filtered.sortedBy { it.media.title.lowercase() }
            TvLibrarySortMode.YEAR_DESC -> filtered.sortedByDescending { it.media.year.toIntOrNull() ?: 0 }
            TvLibrarySortMode.RATING_DESC -> filtered.sortedByDescending { it.media.voteAverage }
        }
    }

    // Flatten offline rows into a single clean vertical list for effortless D-pad navigation
    val offlineRows = remember(offlineDownloads) {
        val queue = offlineDownloads.filter { !it.isCompleted }.sortedBy { it.createdAtEpochMs }
        val movies = offlineDownloads.filter { it.isCompleted && it.mediaType == MediaType.MOVIE }
        val series = offlineDownloads
            .filter { it.isCompleted && it.mediaType == MediaType.SERIES }
            .groupBy { it.tmdbId }
            .map { (tid, eps) ->
                TvOfflineRow.CompletedSeries(
                    showTmdbId = tid,
                    episodes = eps.sortedWith(compareBy({ it.seasonNumber ?: 0 }, { it.episodeNumber ?: 0 }))
                )
            }
        buildList {
            queue.forEach { add(TvOfflineRow.QueueItem(it)) }
            movies.forEach { add(TvOfflineRow.CompletedMovie(it)) }
            series.forEach { add(it) }
        }
    }

    var focusedEntry by remember(activeTab, selectedCollectionId, displayEntries) {
        mutableStateOf(displayEntries.firstOrNull())
    }
    val activeCollection = mediaLists.firstOrNull { it.id == selectedCollectionId }
    val showClearHistoryButton = activeTab == TvLibrarySection.HISTORY && historyEntries.isNotEmpty()

    val leftRailAlpha by animateFloatAsState(
        targetValue = if (isRightPaneFocused && !isLeftRailFocused) 0.55f else 1.0f,
        animationSpec = tween(160),
        label = "tv_lib_rail_alpha"
    )

    val focusRightPaneEntry = {
        when (activeTab) {
            TvLibrarySection.OFFLINE -> {
                if (offlineRows.isNotEmpty()) {
                    runCatching { firstOfflineRowRequester.requestFocus() }
                        .onFailure { runCatching { firstOfflineControlRequester.requestFocus() } }
                } else {
                    runCatching { firstOfflineControlRequester.requestFocus() }
                }
            }
            TvLibrarySection.COLLECTIONS -> {
                if (displayEntries.isNotEmpty()) {
                    runCatching { firstPosterFocusRequester.requestFocus() }
                        .onFailure { runCatching { firstCollectionPillRequester.requestFocus() } }
                } else {
                    runCatching { firstCollectionPillRequester.requestFocus() }
                }
            }
            else -> {
                if (displayEntries.isNotEmpty()) {
                    runCatching { firstPosterFocusRequester.requestFocus() }
                        .onFailure { runCatching { filterBtnRequester.requestFocus() } }
                } else {
                    runCatching { filterBtnRequester.requestFocus() }
                }
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 40.dp, end = 40.dp, top = 10.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(28.dp)
    ) {
        // ==================== LEFT NAVIGATION RAIL ====================
        Column(
            modifier = Modifier
                .width(226.dp)
                .fillMaxHeight()
                .alpha(leftRailAlpha)
                .onFocusChanged { isLeftRailFocused = it.hasFocus },
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                sections.forEachIndexed { index, tab ->
                    val isSelected = tab == activeTab
                    val count = when (tab) {
                        TvLibrarySection.CONTINUE_WATCHING -> continueEntries.size
                        TvLibrarySection.COLLECTIONS -> totalCollectionItemsCount
                        TvLibrarySection.OFFLINE -> offlineDownloads.size
                        TvLibrarySection.HISTORY -> historyEntries.size
                    }
                    var isItemFocused by remember { mutableStateOf(false) }

                    ListItem(
                        selected = isSelected,
                        onClick = {
                            activeTab = tab
                            focusRightPaneEntry()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (index == activeTabIndex) Modifier.focusRequester(contentEntryFocusRequester)
                                else Modifier
                            )
                            .focusRequester(leftRailRequesters[index])
                            .onFocusChanged { state ->
                                isItemFocused = state.isFocused
                                if (state.isFocused && activeTab != tab) {
                                    activeTab = tab
                                }
                            }
                            .onPreviewKeyEvent { event ->
                                if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                when (event.nativeKeyEvent.keyCode) {
                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                        if (index > 0) {
                                            runCatching { leftRailRequesters[index - 1].requestFocus() }
                                        } else {
                                            runCatching { topBarActiveTabFocusRequester.requestFocus() }
                                        }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                                        if (index < sections.lastIndex) {
                                            runCatching { leftRailRequesters[index + 1].requestFocus() }
                                        }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_LEFT -> true
                                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                        focusRightPaneEntry()
                                        true
                                    }
                                    else -> false
                                }
                            },
                        colors = ListItemDefaults.colors(
                            containerColor = Color.Transparent,
                            focusedContainerColor = Color.White,
                            selectedContainerColor = Color(0xFF1C1C1C),
                            focusedSelectedContainerColor = Color.White,
                            contentColor = Color.White,
                            focusedContentColor = Color.Black,
                            selectedContentColor = Color.White,
                            focusedSelectedContentColor = Color.Black
                        ),
                        scale = ListItemDefaults.scale(focusedScale = 1.0f),
                        leadingContent = {
                            KelpIcon(
                                icon = tab.icon,
                                color = if (isItemFocused) Color.Black else if (isSelected) Color.White else Color(0xFF8A8A8A),
                                size = 16.dp
                            )
                        },
                        headlineContent = {
                            Text(
                                text = tab.label,
                                fontSize = 14.sp,
                                fontWeight = if (isSelected || isItemFocused) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        trailingContent = {
                            Text(
                                text = count.toString(),
                                fontSize = 12.sp,
                                fontWeight = if (isSelected || isItemFocused) FontWeight.Bold else FontWeight.Normal,
                                color = if (isItemFocused) Color.Black.copy(alpha = 0.72f) else Color(0xFF8A8A8A)
                            )
                        }
                    )
                }
            }

            // Calm, non-focusable profile & storage footer
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF101010))
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = activeProfile.name,
                    color = Color.White.copy(alpha = 0.88f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$watchedMoviesCount filmů • $watchedEpisodesCount dílů • $totalWatchHours h",
                    color = Color(0xFF8E8E8E),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Offline: ${storageStats.completedCount} (${formatOfflineBytes(storageStats.usedBytes)})",
                    color = Color(0xFF8E8E8E),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // ==================== RIGHT CONTENT AREA ====================
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .onFocusChanged { isRightPaneFocused = it.hasFocus },
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (activeTab == TvLibrarySection.OFFLINE) {
                TvOfflinePane(
                    downloads = offlineDownloads,
                    offlineRows = offlineRows,
                    liveProgress = offlineLiveProgress,
                    stats = storageStats,
                    storageLimitGb = settings.offlineStorageLimitGb,
                    topBarRequester = topBarActiveTabFocusRequester,
                    leftRailRequester = leftRailRequesters[activeTabIndex],
                    firstControlRequester = firstOfflineControlRequester,
                    firstRowRequester = firstOfflineRowRequester,
                    onPauseAll = { controller.offlineManager.pauseAll() },
                    onResumeAll = { controller.offlineManager.resumeAll() },
                    onDeleteAll = { controller.offlineManager.deleteAllDownloads() },
                    onOpenRowSheet = { row -> selectedOfflineRowForSheet = row }
                )
            } else {
                // Single Clean Header Bar: Active Focused Item Info + 2 Cycle Controls
                val currentFocus = focusedEntry ?: displayEntries.firstOrNull()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = currentFocus?.media?.title
                                ?: if (activeTab == TvLibrarySection.COLLECTIONS) {
                                    activeCollection?.name ?: activeTab.label
                                } else {
                                    activeTab.label
                                },
                            color = Color.White,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                !statusMessage.isNullOrBlank() -> statusMessage!!
                                currentFocus != null ->
                                    "${currentFocus.typeLabel}  •  ${currentFocus.statusBadge}"
                                else -> "Žádné tituly"
                            },
                            color = Color(0xFF9E9E9E),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TvLibCyclePill(
                            label = "Filtr: ${activeFilter.label}",
                            active = activeFilter != TvLibraryQuickFilter.ALL,
                            icon = KelpIconType.FILTER,
                            onClick = {
                                val all = TvLibraryQuickFilter.entries
                                activeFilter = all[(activeFilter.ordinal + 1) % all.size]
                            },
                            modifier = Modifier
                                .focusRequester(filterBtnRequester)
                                .onPreviewKeyEvent { ev ->
                                    if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                            runCatching { topBarActiveTabFocusRequester.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            runCatching { leftRailRequesters[activeTabIndex].requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            runCatching { sortBtnRequester.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            if (activeTab == TvLibrarySection.COLLECTIONS) {
                                                runCatching { firstCollectionPillRequester.requestFocus() }
                                            } else if (displayEntries.isNotEmpty()) {
                                                runCatching { firstPosterFocusRequester.requestFocus() }
                                            }
                                            true
                                        }
                                        else -> false
                                    }
                                }
                        )

                        TvLibCyclePill(
                            label = "Řadit: ${sortMode.label}",
                            active = sortMode != TvLibrarySortMode.RECENT,
                            icon = KelpIconType.SORT,
                            onClick = {
                                val all = TvLibrarySortMode.entries
                                sortMode = all[(sortMode.ordinal + 1) % all.size]
                            },
                            modifier = Modifier
                                .focusRequester(sortBtnRequester)
                                .onPreviewKeyEvent { ev ->
                                    if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                            runCatching { topBarActiveTabFocusRequester.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            runCatching { filterBtnRequester.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            if (showClearHistoryButton) {
                                                runCatching { clearHistoryBtnRequester.requestFocus() }
                                            }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            if (activeTab == TvLibrarySection.COLLECTIONS) {
                                                runCatching { firstCollectionPillRequester.requestFocus() }
                                            } else if (displayEntries.isNotEmpty()) {
                                                runCatching { firstPosterFocusRequester.requestFocus() }
                                            }
                                            true
                                        }
                                        else -> false
                                    }
                                }
                        )

                        if (showClearHistoryButton) {
                            TvLibCyclePill(
                                label = "Vymazat",
                                active = false,
                                icon = KelpIconType.TRASH,
                                onClick = { controller.clearWatchHistory() },
                                modifier = Modifier
                                    .focusRequester(clearHistoryBtnRequester)
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                        when (ev.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                runCatching { topBarActiveTabFocusRequester.requestFocus() }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                runCatching { sortBtnRequester.requestFocus() }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                if (displayEntries.isNotEmpty()) {
                                                    runCatching { firstPosterFocusRequester.requestFocus() }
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

                // Single Clean Collections Row (only on Kolekce tab)
                if (activeTab == TvLibrarySection.COLLECTIONS) {
                    val deletableCollection = activeCollection?.takeIf {
                        it.id != KelpStorageRepository.FAVORITES_LIST_ID
                    }
                    val totalPills = mediaLists.size + 1 + (if (deletableCollection != null) 1 else 0)
                    val pillRequesters = remember(totalPills) { List(totalPills) { FocusRequester() } }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        itemsIndexed(mediaLists, key = { _, col -> col.id }) { idx, col ->
                            val itemCount = mediaListItems[col.id]?.size ?: 0
                            TvLibCyclePill(
                                label = "${col.name} ($itemCount)",
                                active = col.id == selectedCollectionId,
                                icon = if (col.id == KelpStorageRepository.FAVORITES_LIST_ID) KelpIconType.HEART else KelpIconType.COLLECTION,
                                onClick = { selectedCollectionId = col.id },
                                modifier = Modifier
                                    .then(if (idx == 0) Modifier.focusRequester(firstCollectionPillRequester) else Modifier)
                                    .focusRequester(pillRequesters[idx])
                                    .onFocusChanged { if (it.isFocused) selectedCollectionId = col.id }
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                        when (ev.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                runCatching { filterBtnRequester.requestFocus() }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                if (idx == 0) {
                                                    runCatching { leftRailRequesters[activeTabIndex].requestFocus() }
                                                } else {
                                                    runCatching { pillRequesters[idx - 1].requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                if (idx < totalPills - 1) {
                                                    runCatching { pillRequesters[idx + 1].requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                if (displayEntries.isNotEmpty()) {
                                                    runCatching { firstPosterFocusRequester.requestFocus() }
                                                }
                                                true
                                            }
                                            else -> false
                                        }
                                    }
                            )
                        }

                        val newIdx = mediaLists.size
                        item(key = "col_new_btn") {
                            TvLibCyclePill(
                                label = "Nová",
                                active = false,
                                icon = KelpIconType.PLUS,
                                onClick = { showCreateCollectionSheet = true },
                                modifier = Modifier
                                    .then(if (newIdx == 0) Modifier.focusRequester(firstCollectionPillRequester) else Modifier)
                                    .focusRequester(pillRequesters[newIdx])
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                        when (ev.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                runCatching { filterBtnRequester.requestFocus() }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                if (newIdx == 0) {
                                                    runCatching { leftRailRequesters[activeTabIndex].requestFocus() }
                                                } else {
                                                    runCatching { pillRequesters[newIdx - 1].requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                if (deletableCollection != null && newIdx + 1 < totalPills) {
                                                    runCatching { pillRequesters[newIdx + 1].requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                if (displayEntries.isNotEmpty()) {
                                                    runCatching { firstPosterFocusRequester.requestFocus() }
                                                }
                                                true
                                            }
                                            else -> false
                                        }
                                    }
                            )
                        }

                        if (deletableCollection != null) {
                            val delIdx = mediaLists.size + 1
                            item(key = "col_del_btn") {
                                TvLibCyclePill(
                                    label = "Smazat",
                                    active = false,
                                    icon = KelpIconType.TRASH,
                                    onClick = { controller.deleteCollection(deletableCollection.id) },
                                    modifier = Modifier
                                        .focusRequester(pillRequesters[delIdx])
                                        .onPreviewKeyEvent { ev ->
                                            if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                            when (ev.nativeKeyEvent.keyCode) {
                                                KeyEvent.KEYCODE_DPAD_UP -> {
                                                    runCatching { filterBtnRequester.requestFocus() }
                                                    true
                                                }
                                                KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                    runCatching { pillRequesters[delIdx - 1].requestFocus() }
                                                    true
                                                }
                                                KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                                KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                    if (displayEntries.isNotEmpty()) {
                                                        runCatching { firstPosterFocusRequester.requestFocus() }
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

                // Poster Grid or Clean Empty State
                if (displayEntries.isEmpty()) {
                    val emptyMessage = when {
                        rawGridEntries.isNotEmpty() ->
                            "Žádný titul neodpovídá zvolenému filtru (${activeFilter.label})."
                        activeTab == TvLibrarySection.CONTINUE_WATCHING ->
                            "Zatím nemáte žádné rozkoukané filmy ani seriály."
                        activeTab == TvLibrarySection.COLLECTIONS ->
                            "Kolekce „${activeCollection?.name ?: "Oblíbené"}“ je prázdná.\nPřidejte si tituly z detailu filmu nebo seriálu."
                        else ->
                            "Historie sledování v tomto profilu je zatím prázdná."
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(bottom = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = emptyMessage,
                            color = Color(0xFF8A8A8A),
                            fontSize = 15.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    val upTargetForTopRow = if (activeTab == TvLibrarySection.COLLECTIONS) {
                        firstCollectionPillRequester
                    } else {
                        filterBtnRequester
                    }

                    LazyVerticalGrid(
                        columns = GridCells.Fixed(TV_LIBRARY_GRID_COLUMNS),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        itemsIndexed(
                            items = displayEntries,
                            key = { _, entry -> entry.key }
                        ) { index, entry ->
                            val isTopRow = index < TV_LIBRARY_GRID_COLUMNS
                            val isLeftEdge = index % TV_LIBRARY_GRID_COLUMNS == 0
                            val isRightEdge = (index + 1) % TV_LIBRARY_GRID_COLUMNS == 0 || index == displayEntries.lastIndex

                            TvExtendedVerticalPosterCard(
                                entry = entry,
                                httpClient = controller.httpClient,
                                onFocused = { focusedEntry = entry },
                                onClick = {
                                    controller.openMediaDetail(
                                        summary = entry.media,
                                        season = entry.seasonNumber ?: 1,
                                        episode = entry.episodeNumber ?: 1
                                    )
                                },
                                onLongClickOrMenu = { managedEntry = entry },
                                modifier = Modifier
                                    .then(if (index == 0) Modifier.focusRequester(firstPosterFocusRequester) else Modifier)
                                    .focusProperties {
                                        if (isTopRow) up = upTargetForTopRow
                                    }
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                        when (ev.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                if (isLeftEdge) {
                                                    runCatching { leftRailRequesters[activeTabIndex].requestFocus() }
                                                    true
                                                } else false
                                            }
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> isRightEdge
                                            KeyEvent.KEYCODE_MENU,
                                            KeyEvent.KEYCODE_INFO,
                                            KeyEvent.KEYCODE_BOOKMARK -> {
                                                managedEntry = entry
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
                        color = Color.White.copy(alpha = 0.40f),
                        fontSize = 11.sp
                    )
                }
            }
        }
    }

    // ==================== ISOLATED OS DIALOG SIDE SHEETS ====================

    // 1. Per-Item Management Side Sheet (with clean Collections sub-step — zero FlowRow!)
    managedEntry?.let { entry ->
        TvLibraryManageItemDialog(
            entry = entry,
            activeCollection = if (activeTab == TvLibrarySection.COLLECTIONS) activeCollection else null,
            collections = mediaLists,
            collectionIdsContaining = mediaListItems.filterValues { list -> list.any { it.id == entry.media.id } }.keys,
            onOpenDetail = {
                managedEntry = null
                controller.openMediaDetail(
                    summary = entry.media,
                    season = entry.seasonNumber ?: 1,
                    episode = entry.episodeNumber ?: 1
                )
            },
            onPlayOffline = entry.offlineItem?.takeIf { it.isCompleted }?.let { off ->
                {
                    managedEntry = null
                    controller.playOfflineItemDirectly(off)
                }
            },
            onPrepareOffline = if (!entry.hasOfflineCopy && entry.media.type == MediaType.MOVIE) {
                {
                    managedEntry = null
                    controller.openMediaDetail(entry.media)
                    controller.openDownloadPickerForCurrentDetail()
                }
            } else null,
            onDeleteOffline = if (entry.hasOfflineCopy) {
                {
                    val tmdbId = entry.media.tmdbId ?: entry.media.id.hashCode()
                    if (entry.media.type == MediaType.SERIES) {
                        controller.offlineManager.deleteSeriesDownloads(tmdbId)
                    } else if (entry.offlineItem != null) {
                        controller.offlineManager.cancelAndDeleteDownload(entry.offlineItem.id)
                    }
                    managedEntry = null
                }
            } else null,
            onRemoveFromActiveCollection = if (activeTab == TvLibrarySection.COLLECTIONS && activeCollection != null) {
                {
                    controller.toggleMediaInCollection(activeCollection.id, entry.media)
                    managedEntry = null
                }
            } else null,
            onToggleCollection = { listId -> controller.toggleMediaInCollection(listId, entry.media) },
            onCreateCollectionAndAssign = { newName ->
                val created = controller.createCollection(newName)
                controller.toggleMediaInCollection(created.id, entry.media)
            },
            onToggleWatched = {
                controller.toggleWatchedState(
                    summary = entry.media,
                    season = entry.seasonNumber ?: 1,
                    episode = entry.episodeNumber ?: 1
                )
                managedEntry = null
            },
            onRemoveFromContinueWatching = if (activeTab == TvLibrarySection.CONTINUE_WATCHING) {
                {
                    val tmdbId = entry.media.tmdbId ?: entry.media.id.hashCode()
                    controller.dismissFromContinueWatching(
                        type = if (entry.media.type == MediaType.SERIES) WatchedType.EPISODE else WatchedType.MOVIE,
                        tmdbId = tmdbId
                    )
                    managedEntry = null
                }
            } else null,
            onRemoveFromHistory = if (activeTab == TvLibrarySection.HISTORY) {
                {
                    val tmdbId = entry.media.tmdbId ?: entry.media.id.hashCode()
                    if (entry.media.type == MediaType.SERIES) {
                        controller.removeShowWatchedHistory(tmdbId)
                    } else if (entry.watchedRecordId != null) {
                        controller.removeWatchedItem(entry.watchedRecordId)
                    }
                    managedEntry = null
                }
            } else null,
            onDismiss = { managedEntry = null }
        )
    }

    // 2. Create New Collection Side Sheet (Presets + Custom On-Screen Keyboard!)
    if (showCreateCollectionSheet) {
        TvCreateCollectionDialog(
            existingNames = mediaLists.map { it.name.lowercase() }.toSet(),
            onCreate = { name ->
                val created = controller.createCollection(name)
                selectedCollectionId = created.id
                showCreateCollectionSheet = false
            },
            onDismiss = { showCreateCollectionSheet = false }
        )
    }

    // 3. Offline Item Action Sheet (single-tap clean vertical actions!)
    selectedOfflineRowForSheet?.let { row ->
        when (row) {
            is TvOfflineRow.QueueItem -> {
                val latest = offlineDownloads.firstOrNull { it.id == row.item.id }
                if (latest == null) {
                    selectedOfflineRowForSheet = null
                } else {
                    val actions = buildList {
                        when (latest.status) {
                            OfflineDownloadStatus.DOWNLOADING,
                            OfflineDownloadStatus.QUEUED,
                            OfflineDownloadStatus.RESOLVING -> add(
                                TvSheetAction("pause", "Pozastavit stahování", icon = KelpIconType.PAUSE) {
                                    controller.offlineManager.pauseDownload(latest.id)
                                    selectedOfflineRowForSheet = null
                                }
                            )
                            OfflineDownloadStatus.PAUSED -> add(
                                TvSheetAction("resume", "Pokračovat ve stahování", icon = KelpIconType.PLAY) {
                                    controller.offlineManager.resumeDownload(latest.id)
                                    selectedOfflineRowForSheet = null
                                }
                            )
                            OfflineDownloadStatus.FAILED -> {
                                add(
                                    TvSheetAction("retry", "Zkusit stáhnout znovu", icon = KelpIconType.REFRESH) {
                                        controller.offlineManager.retryDownload(latest.id)
                                        selectedOfflineRowForSheet = null
                                    }
                                )
                                add(
                                    TvSheetAction("assign", "Vybrat jiný zdroj", icon = KelpIconType.PLAY) {
                                        selectedOfflineRowForSheet = null
                                        controller.openStreamPickerForOfflineAssignment(latest)
                                    }
                                )
                            }
                            OfflineDownloadStatus.NEEDS_STREAM_SELECTION -> add(
                                TvSheetAction("assign", "Vybrat zdroj ručně", icon = KelpIconType.PLAY) {
                                    selectedOfflineRowForSheet = null
                                    controller.openStreamPickerForOfflineAssignment(latest)
                                }
                            )
                            OfflineDownloadStatus.COMPLETED -> {}
                        }
                        add(
                            TvSheetAction("delete", "Zrušit a smazat", icon = KelpIconType.TRASH) {
                                controller.offlineManager.cancelAndDeleteDownload(latest.id)
                                selectedOfflineRowForSheet = null
                            }
                        )
                    }
                    TvTrappedSideSheetDialog(
                        title = latest.displayTitle,
                        subtitle = latest.errorMessage ?: "Správa stahování",
                        actions = actions,
                        onDismiss = { selectedOfflineRowForSheet = null }
                    )
                }
            }

            is TvOfflineRow.CompletedMovie -> {
                val movie = row.item
                TvTrappedSideSheetDialog(
                    title = movie.title,
                    subtitle = listOfNotNull(
                        movie.year.takeIf { it.isNotBlank() },
                        movie.streamResolution.takeIf { it.isNotBlank() },
                        movie.sizeLabel
                    ).joinToString(" • "),
                    actions = listOf(
                        TvSheetAction("play", "Přehrát offline", icon = KelpIconType.PLAY) {
                            selectedOfflineRowForSheet = null
                            controller.playOfflineItemDirectly(movie)
                        },
                        TvSheetAction("detail", "Otevřít detail filmu", icon = KelpIconType.INFO) {
                            selectedOfflineRowForSheet = null
                            controller.openMediaDetail(movie.toMediaSummary())
                        },
                        TvSheetAction("delete", "Smazat offline kopii", icon = KelpIconType.TRASH) {
                            controller.offlineManager.cancelAndDeleteDownload(movie.id)
                            selectedOfflineRowForSheet = null
                        }
                    ),
                    onDismiss = { selectedOfflineRowForSheet = null }
                )
            }

            is TvOfflineRow.CompletedSeries -> {
                val liveEps = offlineDownloads
                    .filter { it.mediaType == MediaType.SERIES && it.tmdbId == row.showTmdbId && it.isCompleted }
                    .sortedWith(compareBy({ it.seasonNumber ?: 0 }, { it.episodeNumber ?: 0 }))
                if (liveEps.isEmpty()) {
                    selectedOfflineRowForSheet = null
                } else {
                    val first = liveEps.first()
                    val actions = buildList {
                        liveEps.forEach { ep ->
                            add(
                                TvSheetAction(
                                    id = "ep_${ep.id}",
                                    title = "${ep.episodeTag ?: ""} ${ep.episodeTitle ?: "Epizoda ${ep.episodeNumber ?: 1}"}".trim(),
                                    subtitle = listOfNotNull(
                                        ep.streamResolution.takeIf { it.isNotBlank() },
                                        ep.sizeLabel
                                    ).joinToString(" • "),
                                    trailing = "Přehrát",
                                    icon = KelpIconType.PLAY
                                ) {
                                    selectedOfflineRowForSheet = null
                                    controller.playOfflineItemDirectly(ep)
                                }
                            )
                        }
                        add(
                            TvSheetAction("detail", "Otevřít detail seriálu", icon = KelpIconType.INFO) {
                                selectedOfflineRowForSheet = null
                                controller.openMediaDetail(first.toMediaSummary())
                            }
                        )
                        add(
                            TvSheetAction(
                                id = "del_all",
                                title = "Smazat všechny offline díly (${liveEps.size})",
                                icon = KelpIconType.TRASH
                            ) {
                                controller.offlineManager.deleteSeriesDownloads(row.showTmdbId)
                                selectedOfflineRowForSheet = null
                            }
                        )
                    }
                    TvTrappedSideSheetDialog(
                        title = first.showTitle ?: first.title,
                        subtitle = "${liveEps.size} stažených epizod • ${formatOfflineBytes(liveEps.sumOf { it.effectiveSizeBytes })}",
                        actions = actions,
                        onDismiss = { selectedOfflineRowForSheet = null }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvOfflinePane(
    downloads: List<OfflineDownloadItem>,
    offlineRows: List<TvOfflineRow>,
    liveProgress: Map<String, OfflineDownloadLiveProgress>,
    stats: OfflineStorageStats,
    storageLimitGb: Int,
    topBarRequester: FocusRequester,
    leftRailRequester: FocusRequester,
    firstControlRequester: FocusRequester,
    firstRowRequester: FocusRequester,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onDeleteAll: () -> Unit,
    onOpenRowSheet: (TvOfflineRow) -> Unit
) {
    val hasActive = downloads.any { it.isActive }
    val hasPausedOrFailed = downloads.any {
        it.status == OfflineDownloadStatus.PAUSED || it.status == OfflineDownloadStatus.FAILED
    }

    val controlItems = buildList<Triple<String, KelpIconType, () -> Unit>> {
        if (hasActive) add(Triple("Pozastavit vše", KelpIconType.PAUSE, onPauseAll))
        if (hasPausedOrFailed) add(Triple("Pokračovat vše", KelpIconType.PLAY, onResumeAll))
        if (downloads.isNotEmpty()) add(Triple("Smazat vše", KelpIconType.TRASH, onDeleteAll))
    }
    val controlRequesters = remember(controlItems.size) { List(controlItems.size) { FocusRequester() } }
    val rowRequesters = remember(offlineRows.size) { List(offlineRows.size) { FocusRequester() } }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Storage header + clean action pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF121212))
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "Offline úložiště: ${formatOfflineBytes(stats.usedBytes)} obsazeno  •  ${formatOfflineBytes(stats.availableBytes)} volné",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Staženo: ${stats.completedCount}  •  Ve frontě: ${downloads.count { !it.isCompleted }}  •  Limit: ${if (storageLimitGb > 0) "$storageLimitGb GB" else "Bez limitu"}",
                    color = Color(0xFF969696),
                    fontSize = 12.sp
                )
            }

            if (controlItems.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    controlItems.forEachIndexed { idx, (label, icon, action) ->
                        TvLibCyclePill(
                            label = label,
                            active = false,
                            icon = icon,
                            onClick = action,
                            modifier = Modifier
                                .then(if (idx == 0) Modifier.focusRequester(firstControlRequester) else Modifier)
                                .focusRequester(controlRequesters[idx])
                                .onPreviewKeyEvent { ev ->
                                    if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                            runCatching { topBarRequester.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            if (idx == 0) {
                                                runCatching { leftRailRequester.requestFocus() }
                                            } else {
                                                runCatching { controlRequesters[idx - 1].requestFocus() }
                                            }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            if (idx < controlItems.lastIndex) {
                                                runCatching { controlRequesters[idx + 1].requestFocus() }
                                            }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            if (offlineRows.isNotEmpty()) {
                                                runCatching { firstRowRequester.requestFocus() }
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

        if (offlineRows.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Zatím nemáte žádné offline tituly.\nU filmu zvolte „Další → Připravit offline“, u seriálu podržte tlačítko OK na sérii nebo epizodě.",
                    color = Color(0xFF8A8A8A),
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 28.dp)
            ) {
                itemsIndexed(
                    items = offlineRows,
                    key = { _, row ->
                        when (row) {
                            is TvOfflineRow.QueueItem -> "q_${row.item.id}"
                            is TvOfflineRow.CompletedMovie -> "m_${row.item.id}"
                            is TvOfflineRow.CompletedSeries -> "s_${row.showTmdbId}"
                        }
                    }
                ) { idx, row ->
                    var isRowFocused by remember { mutableStateOf(false) }

                    val (headline, supporting, trailing, icon) = when (row) {
                        is TvOfflineRow.QueueItem -> {
                            val item = row.item
                            val live = liveProgress[item.id]
                            val dl = live?.downloadedBytes ?: item.downloadedBytes
                            val pct = ((live?.fraction ?: item.progressFraction) * 100f).roundToInt()
                            val sub = when (item.status) {
                                OfflineDownloadStatus.QUEUED -> "Čeká ve frontě…"
                                OfflineDownloadStatus.RESOLVING -> "Vyhledávám odpovídající stream…"
                                OfflineDownloadStatus.DOWNLOADING ->
                                    "Stahování $pct % • ${formatOfflineBytes(dl)}${if (live?.speedLabel?.isNotBlank() == true) " • ${live.speedLabel}" else ""}"
                                OfflineDownloadStatus.PAUSED -> "Pozastaveno ($pct %)"
                                OfflineDownloadStatus.NEEDS_STREAM_SELECTION -> "Vyžaduje ruční výběr zdroje"
                                OfflineDownloadStatus.FAILED -> "Chyba: ${item.errorMessage ?: "Selhalo"}"
                                OfflineDownloadStatus.COMPLETED -> "Hotovo"
                            }
                            val tr = when (item.status) {
                                OfflineDownloadStatus.DOWNLOADING -> "$pct %"
                                OfflineDownloadStatus.PAUSED -> "Pozastaveno"
                                OfflineDownloadStatus.FAILED -> "Chyba"
                                OfflineDownloadStatus.NEEDS_STREAM_SELECTION -> "Vybrat zdroj"
                                else -> "Fronta"
                            }
                            Quadruple(item.displayTitle, sub, tr, KelpIconType.DOWNLOAD)
                        }
                        is TvOfflineRow.CompletedMovie -> {
                            val m = row.item
                            Quadruple(
                                m.title,
                                listOfNotNull("Film", m.year.takeIf { it.isNotBlank() }, m.streamResolution.takeIf { it.isNotBlank() }, m.sizeLabel).joinToString(" • "),
                                "Offline",
                                KelpIconType.OFFLINE_CHECK
                            )
                        }
                        is TvOfflineRow.CompletedSeries -> {
                            val first = row.episodes.first()
                            val total = row.episodes.sumOf { it.effectiveSizeBytes }
                            Quadruple(
                                first.showTitle ?: first.title,
                                "Seriál • ${row.episodes.size} stažených epizod • ${formatOfflineBytes(total)}",
                                "${row.episodes.size} dílů",
                                KelpIconType.SERIES
                            )
                        }
                    }

                    ListItem(
                        selected = false,
                        onClick = { onOpenRowSheet(row) },
                        leadingContent = {
                            KelpIcon(
                                icon = icon,
                                color = if (isRowFocused) Color.Black else Color.White,
                                size = 18.dp
                            )
                        },
                        headlineContent = {
                            Text(
                                text = headline,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        supportingContent = {
                            Text(
                                text = supporting,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        trailingContent = {
                            Text(
                                text = trailing,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        colors = ListItemDefaults.colors(
                            containerColor = Color.White.copy(alpha = 0.07f),
                            contentColor = Color.White,
                            focusedContainerColor = Color.White,
                            focusedContentColor = Color.Black
                        ),
                        scale = ListItemDefaults.scale(focusedScale = 1.0f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (idx == 0) Modifier.focusRequester(firstRowRequester) else Modifier)
                            .focusRequester(rowRequesters[idx])
                            .onFocusChanged { isRowFocused = it.isFocused }
                            .onPreviewKeyEvent { ev ->
                                if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                when (ev.nativeKeyEvent.keyCode) {
                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                        if (idx == 0) {
                                            if (controlItems.isNotEmpty()) {
                                                runCatching { firstControlRequester.requestFocus() }
                                            } else {
                                                runCatching { topBarRequester.requestFocus() }
                                            }
                                            true
                                        } else false
                                    }
                                    KeyEvent.KEYCODE_DPAD_DOWN -> idx == offlineRows.lastIndex
                                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                                        runCatching { leftRailRequester.requestFocus() }
                                        true
                                    }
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

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvExtendedVerticalPosterCard(
    entry: TvLibraryEntry,
    httpClient: io.ktor.client.HttpClient,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongClickOrMenu: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val posterAlpha by animateFloatAsState(
        targetValue = if (isFocused) 1.0f else TV_LIBRARY_DIMMED_ALPHA,
        animationSpec = tween(durationMillis = 150),
        label = "tvLibraryPosterAlpha"
    )
    val cardShape = RoundedCornerShape(10.dp)

    Card(
        onClick = onClick,
        onLongClick = onLongClickOrMenu,
        modifier = modifier
            .size(width = 148.dp, height = 216.dp)
            .onFocusChanged { state ->
                isFocused = state.isFocused
                if (state.isFocused) onFocused()
            },
        shape = CardDefaults.shape(shape = cardShape),
        colors = CardDefaults.colors(
            containerColor = Color(0xFF141414),
            focusedContainerColor = Color(0xFF1E1E1E)
        ),
        scale = CardDefaults.scale(scale = 1.0f, focusedScale = 1.04f),
        border = CardDefaults.border(
            border = Border.None,
            focusedBorder = Border(
                border = BorderStroke(2.dp, Color.White),
                shape = cardShape
            )
        ),
        glow = CardDefaults.glow(glow = Glow.None, focusedGlow = Glow.None)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .alpha(posterAlpha)
        ) {
            TvAsyncPoster(
                url = entry.media.posterUrl ?: entry.media.backdropUrl,
                contentDescription = entry.media.title,
                httpClient = httpClient,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )

            if (entry.hasOfflineCopy) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.White)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "OFFLINE",
                        color = Color.Black,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Black
                    )
                }
            }

            if (!entry.pillBadge.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.80f))
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = entry.pillBadge,
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (entry.progressFraction != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color.Black.copy(alpha = 0.65f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(entry.progressFraction)
                            .background(Color.White)
                    )
                }
            }
        }
    }
}

@Composable
private fun TvLibraryManageItemDialog(
    entry: TvLibraryEntry,
    activeCollection: MediaList?,
    collections: List<MediaList>,
    collectionIdsContaining: Set<String>,
    onOpenDetail: () -> Unit,
    onPlayOffline: (() -> Unit)?,
    onPrepareOffline: (() -> Unit)?,
    onDeleteOffline: (() -> Unit)?,
    onRemoveFromActiveCollection: (() -> Unit)?,
    onToggleCollection: (String) -> Unit,
    onCreateCollectionAndAssign: (String) -> Unit,
    onToggleWatched: () -> Unit,
    onRemoveFromContinueWatching: (() -> Unit)?,
    onRemoveFromHistory: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    var step by remember { mutableStateOf(0) } // 0 = Main actions, 1 = Collections checklist, 2 = Quick new collection

    when (step) {
        0 -> {
            val actions = buildList {
                if (onPlayOffline != null) {
                    add(TvSheetAction("play_off", "Přehrát offline", icon = KelpIconType.OFFLINE_CHECK, onClick = onPlayOffline))
                }
                add(TvSheetAction("detail", "Otevřít detail", icon = KelpIconType.INFO, onClick = onOpenDetail))
                if (onPrepareOffline != null) {
                    add(TvSheetAction("prep_off", "Připravit offline", icon = KelpIconType.DOWNLOAD, onClick = onPrepareOffline))
                }
                if (onDeleteOffline != null) {
                    add(TvSheetAction("del_off", "Smazat offline kopii", icon = KelpIconType.TRASH, onClick = onDeleteOffline))
                }
                add(
                    TvSheetAction(
                        id = "collections",
                        title = "Uložit do kolekce",
                        trailing = if (collectionIdsContaining.isNotEmpty()) "${collectionIdsContaining.size} vybráno" else "Přidat",
                        icon = KelpIconType.COLLECTION,
                        onClick = { step = 1 }
                    )
                )
                if (onRemoveFromActiveCollection != null && activeCollection != null) {
                    add(
                        TvSheetAction(
                            id = "rm_col",
                            title = "Odebrat z kolekce „${activeCollection.name}“",
                            icon = KelpIconType.CLOSE,
                            onClick = onRemoveFromActiveCollection
                        )
                    )
                }
                add(
                    TvSheetAction(
                        id = "watched",
                        title = if (entry.isWatched) "Resetovat stav zhlédnutí" else "Označit jako zhlédnuto",
                        icon = if (entry.isWatched) KelpIconType.REFRESH else KelpIconType.EYE,
                        onClick = onToggleWatched
                    )
                )
                if (onRemoveFromContinueWatching != null) {
                    add(
                        TvSheetAction(
                            id = "rm_cont",
                            title = "Odebrat z rozkoukaných",
                            subtitle = "Ponechá historii zhlédnutí",
                            icon = KelpIconType.CLOSE,
                            onClick = onRemoveFromContinueWatching
                        )
                    )
                }
                if (onRemoveFromHistory != null) {
                    add(TvSheetAction("rm_hist", "Odebrat z historie", icon = KelpIconType.TRASH, onClick = onRemoveFromHistory))
                }
            }
            TvTrappedSideSheetDialog(
                title = entry.media.title,
                subtitle = "${entry.typeLabel}  •  ${entry.statusBadge}",
                actions = actions,
                onDismiss = onDismiss
            )
        }

        1 -> {
            val colActions = buildList {
                add(
                    TvSheetAction("back", "Zpět na možnosti", icon = KelpIconType.ARROW_LEFT) {
                        step = 0
                    }
                )
                collections.forEach { col ->
                    val checked = col.id in collectionIdsContaining
                    add(
                        TvSheetAction(
                            id = "col_${col.id}",
                            title = col.name,
                            trailing = if (checked) "Přidáno" else "Přidat",
                            icon = if (col.id == KelpStorageRepository.FAVORITES_LIST_ID) KelpIconType.HEART else KelpIconType.COLLECTION,
                            selected = checked,
                            onClick = { onToggleCollection(col.id) }
                        )
                    )
                }
                add(
                    TvSheetAction("new_col", "Nová kolekce…", icon = KelpIconType.PLUS) {
                        step = 2
                    }
                )
            }
            TvTrappedSideSheetDialog(
                title = "Kolekce",
                subtitle = entry.media.title,
                actions = colActions,
                onDismiss = { step = 0 }
            )
        }

        else -> {
            TvCreateCollectionDialog(
                existingNames = collections.map { it.name.lowercase() }.toSet(),
                onCreate = { name ->
                    onCreateCollectionAndAssign(name)
                    step = 1
                },
                onDismiss = { step = 1 }
            )
        }
    }
}

@Composable
internal fun TvCreateCollectionDialog(
    existingNames: Set<String>,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var useCustomKeyboard by remember { mutableStateOf(false) }

    if (!useCustomKeyboard) {
        val presets = listOf("Koukám brzy", "Sci-Fi & Akce", "Rodinné", "Na cesty", "Klasika", "Komedie", "Horor")
            .filter { it.lowercase() !in existingNames }
        val actions = buildList {
            add(
                TvSheetAction(
                    id = "custom_kb",
                    title = "Vlastní název…",
                    subtitle = "Zadat libovolný název na klávesnici",
                    icon = KelpIconType.PLUS
                ) { useCustomKeyboard = true }
            )
            presets.forEach { preset ->
                add(
                    TvSheetAction(
                        id = "preset_$preset",
                        title = preset,
                        trailing = "Vytvořit",
                        icon = KelpIconType.COLLECTION
                    ) { onCreate(preset) }
                )
            }
        }
        TvTrappedSideSheetDialog(
            title = "Nová kolekce",
            subtitle = "Vyberte návrh nebo zadejte vlastní název",
            actions = actions,
            onDismiss = onDismiss
        )
    } else {
        TvCustomTextInputDialog(
            title = "Název nové kolekce",
            subtitle = "Zadejte název a potvrďte tlačítkem Vytvořit",
            confirmLabel = "Vytvořit",
            onConfirm = { raw ->
                val clean = raw.trim()
                if (clean.isNotBlank()) onCreate(clean)
            },
            onDismiss = { useCustomKeyboard = false }
        )
    }
}

/**
 * Reusable 10-foot Android TV Side Sheet inside an isolated OS `Dialog`.
 * Focus is 100% trapped inside the vertical `LazyColumn` (UP/DOWN clamped, LEFT/RIGHT consumed, BACK dismisses).
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun TvTrappedSideSheetDialog(
    title: String,
    subtitle: String? = null,
    actions: List<TvSheetAction>,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        val listState = rememberLazyListState()
        val itemRequesters = remember(actions.size) { List(actions.size.coerceAtLeast(1)) { FocusRequester() } }

        LaunchedEffect(actions.size) {
            if (actions.isNotEmpty()) {
                withFrameNanos { }
                delay(30)
                runCatching { itemRequesters[0].requestFocus() }
            }
        }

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
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            color = Color(0xFF9A9A9A),
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    itemsIndexed(actions, key = { _, a -> a.id }) { idx, action ->
                        var isFocused by remember { mutableStateOf(false) }

                        ListItem(
                            selected = action.selected,
                            onClick = action.onClick,
                            leadingContent = action.icon?.let { ic ->
                                {
                                    KelpIcon(
                                        icon = ic,
                                        color = if (isFocused) Color.Black else Color.White,
                                        size = 16.dp
                                    )
                                }
                            },
                            headlineContent = {
                                Text(
                                    text = action.title,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            supportingContent = action.subtitle?.let { sub ->
                                {
                                    Text(
                                        text = sub,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            trailingContent = action.trailing?.let { tr ->
                                {
                                    Text(
                                        text = tr,
                                        fontSize = 12.sp,
                                        fontWeight = if (action.selected || isFocused) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            },
                            colors = ListItemDefaults.colors(
                                containerColor = Color.White.copy(alpha = 0.07f),
                                contentColor = Color.White,
                                focusedContainerColor = Color.White,
                                focusedContentColor = Color.Black,
                                selectedContainerColor = Color.White.copy(alpha = 0.16f),
                                selectedContentColor = Color.White,
                                focusedSelectedContainerColor = Color.White,
                                focusedSelectedContentColor = Color.Black
                            ),
                            scale = ListItemDefaults.scale(focusedScale = 1.0f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(itemRequesters[idx])
                                .onFocusChanged { isFocused = it.isFocused }
                                .onPreviewKeyEvent { ev ->
                                    if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP -> idx == 0
                                        KeyEvent.KEYCODE_DPAD_DOWN -> idx == actions.lastIndex
                                        KeyEvent.KEYCODE_DPAD_LEFT,
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                        else -> false
                                    }
                                }
                        )
                    }
                }

                Text(
                    text = "Zpět: Zavřít",
                    color = Color(0xFF707070),
                    fontSize = 11.sp
                )
            }
        }
    }
}

/**
 * Clean, strictly focus-trapped D-pad virtual keyboard Dialog for naming custom collections on Android TV.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvCustomTextInputDialog(
    title: String,
    subtitle: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val rows = remember {
        listOf(
            listOf("A", "B", "C", "D", "E", "F", "G", "H", "I"),
            listOf("J", "K", "L", "M", "N", "O", "P", "Q", "R"),
            listOf("S", "T", "U", "V", "W", "X", "Y", "Z", " "),
            listOf("0", "1", "2", "3", "4", "5", "6", "7", "8")
        )
    }
    var value by remember { mutableStateOf("") }
    val keyRequesters = remember { List(rows.size) { r -> List(rows[r].size) { FocusRequester() } } }
    val actionRequesters = remember { List(3) { FocusRequester() } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        LaunchedEffect(Unit) {
            withFrameNanos { }
            delay(30)
            runCatching { keyRequesters[0][0].requestFocus() }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.78f)),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(540.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF101010))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(subtitle, color = Color(0xFF9A9A9A), fontSize = 12.sp)

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF1A1A1A))
                        .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = if (value.isEmpty()) "Zadejte název…" else "$value|",
                        color = if (value.isEmpty()) Color(0xFF666666) else Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    rows.forEachIndexed { rIdx, rowKeys ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowKeys.forEachIndexed { cIdx, ch ->
                                var focused by remember { mutableStateOf(false) }
                                Surface(
                                    onClick = { value += if (value.isEmpty() || value.endsWith(" ")) ch else ch.lowercase() },
                                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
                                    colors = ClickableSurfaceDefaults.colors(
                                        containerColor = Color(0xFF1C1C1C),
                                        focusedContainerColor = Color.White,
                                        contentColor = Color.White,
                                        focusedContentColor = Color.Black
                                    ),
                                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                        .focusRequester(keyRequesters[rIdx][cIdx])
                                        .onFocusChanged { focused = it.isFocused }
                                        .onPreviewKeyEvent { ev ->
                                            if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                            when (ev.nativeKeyEvent.keyCode) {
                                                KeyEvent.KEYCODE_DPAD_UP -> {
                                                    if (rIdx > 0) runCatching { keyRequesters[rIdx - 1][cIdx].requestFocus() }
                                                    true
                                                }
                                                KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                    if (rIdx < rows.lastIndex) {
                                                        runCatching { keyRequesters[rIdx + 1][cIdx].requestFocus() }
                                                    } else {
                                                        val targetAct = (cIdx / 3).coerceIn(0, 2)
                                                        runCatching { actionRequesters[targetAct].requestFocus() }
                                                    }
                                                    true
                                                }
                                                KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                    if (cIdx > 0) runCatching { keyRequesters[rIdx][cIdx - 1].requestFocus() }
                                                    true
                                                }
                                                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                    if (cIdx < rowKeys.lastIndex) runCatching { keyRequesters[rIdx][cIdx + 1].requestFocus() }
                                                    true
                                                }
                                                else -> false
                                            }
                                        }
                                ) {
                                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = if (ch == " ") "␣" else ch,
                                            color = if (focused) Color.Black else Color.White,
                                            fontSize = 14.sp,
                                            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                val bottomActions = listOf(
                    Triple("Smazat znak", false) { if (value.isNotEmpty()) value = value.dropLast(1) },
                    Triple("Zrušit", false) { onDismiss() },
                    Triple(confirmLabel, true) { if (value.isNotBlank()) onConfirm(value) }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    bottomActions.forEachIndexed { idx, (label, primary, onClick) ->
                        var focused by remember { mutableStateOf(false) }
                        Surface(
                            onClick = onClick,
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = if (primary) Color.White.copy(alpha = 0.22f) else Color(0xFF1C1C1C),
                                focusedContainerColor = Color.White,
                                contentColor = Color.White,
                                focusedContentColor = Color.Black
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .focusRequester(actionRequesters[idx])
                                .onFocusChanged { focused = it.isFocused }
                                .onPreviewKeyEvent { ev ->
                                    if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                            val col = (idx * 3 + 1).coerceIn(0, rows.last().lastIndex)
                                            runCatching { keyRequesters.last()[col].requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> true
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            if (idx > 0) runCatching { actionRequesters[idx - 1].requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            if (idx < 2) runCatching { actionRequesters[idx + 1].requestFocus() }
                                            true
                                        }
                                        else -> false
                                    }
                                }
                        ) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    color = if (focused) Color.Black else Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = if (focused || primary) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvLibCyclePill(
    label: String,
    active: Boolean,
    icon: KelpIconType? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (active) Color.White.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.08f),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black
        ),
        border = ClickableSurfaceDefaults.border(
            border = if (active) {
                Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)), shape = RoundedCornerShape(8.dp))
            } else {
                Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)), shape = RoundedCornerShape(8.dp))
            },
            focusedBorder = Border.None
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        modifier = modifier.onFocusChanged { isFocused = it.isFocused }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                KelpIcon(icon = icon, color = if (isFocused) Color.Black else Color.White, size = 13.dp)
            }
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (active || isFocused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatLibraryResumeClockExt(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    val h = safe / 3600
    val m = (safe % 3600) / 60
    val s = safe % 60
    return if (h > 0) {
        "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    } else {
        "${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    }
}
