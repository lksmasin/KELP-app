package page.kelp.desktop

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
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
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.KelpStrings
import page.kelp.core.i18n.LocalKelpStrings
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

enum class TvLibrarySection(val icon: KelpIconType) {
    CONTINUE_WATCHING(KelpIconType.PLAY),
    COLLECTIONS(KelpIconType.COLLECTION),
    OFFLINE(KelpIconType.DOWNLOAD),
    HISTORY(KelpIconType.TIMELINE_LIST);

    fun localizedLabel(s: KelpStrings = KelpI18n.current): String = when (this) {
        CONTINUE_WATCHING -> s.librarySectionContinue
        COLLECTIONS -> s.librarySectionCollections
        OFFLINE -> s.librarySectionDownloads
        HISTORY -> s.librarySectionHistory
    }

    val label: String get() = localizedLabel()
}

private enum class DesktopLibraryQuickFilter {
    ALL,
    MOVIES,
    SERIES,
    OFFLINE,
    UNWATCHED,
    WATCHED;

    fun localizedLabel(s: KelpStrings): String = when (this) {
        ALL -> s.commonAll
        MOVIES -> s.mediaMovies
        SERIES -> s.mediaSeriesPlural
        OFFLINE -> s.mediaOffline
        UNWATCHED -> s.mediaUnwatched
        WATCHED -> s.mediaWatched
    }
}

private enum class DesktopLibrarySortMode {
    RECENT,
    TITLE_ASC,
    YEAR_DESC,
    RATING_DESC;

    fun localizedLabel(s: KelpStrings): String = when (this) {
        RECENT -> s.librarySortRecent
        TITLE_ASC -> s.librarySortNameAZ
        YEAR_DESC -> s.librarySortYear
        RATING_DESC -> s.librarySortRating
    }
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

private const val LIBRARY_GRID_COLUMNS = 3

/**
 * Clean Two-Pane Desktop Library Screen matching the high-contrast monochrome TV architecture:
 * - Left Rail (232dp): 5 library sections + compact profile & offline storage summary.
 * - Right Pane: single streamlined header with filter/sort cycle pills + quick text filter,
 *   above a generous card grid (or unified Offline Manager) and a clean Right-Side Drawer for managing items.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun TvLibraryScreen(
    controller: KelpAppController
) {
    val s = LocalKelpStrings.current
    var activeTab by remember { mutableStateOf(TvLibrarySection.CONTINUE_WATCHING) }
    var activeFilter by remember { mutableStateOf(DesktopLibraryQuickFilter.ALL) }
    var sortMode by remember { mutableStateOf(DesktopLibrarySortMode.RECENT) }
    var quickQuery by remember { mutableStateOf("") }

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

    var managedEntry by remember { mutableStateOf<TvLibraryEntry?>(null) }
    var showCreateCollectionDialog by remember { mutableStateOf(false) }
    var renameCollectionTarget by remember { mutableStateOf<MediaList?>(null) }
    var expandedOfflineShowId by remember { mutableStateOf<Int?>(null) }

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
    val firstPosterFocusRequester = remember { FocusRequester() }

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

    val continueEntries = remember(upNextItems, completedOfflineMovieByTmdb, completedOfflineShowCounts, s) {
        upNextItems.mapIndexed { idx, item ->
            val tmdbId = item.showTmdbId ?: item.tmdbId
            val isSeries = item.type == WatchedType.EPISODE
            val isResume = !item.isNextEpisode && item.resumePositionSeconds > 0
            val fraction = if (isResume && item.progress > 0.0) {
                item.progress.toFloat().coerceIn(0.04f, 0.96f)
            } else null

            val statusText = when {
                isResume && isSeries -> s.libraryEpisodeResumeLine(
                    item.seasonNumber ?: 1,
                    item.episodeNumber ?: 1,
                    formatLibraryResumeClockExt(item.resumePositionSeconds)
                )
                isResume -> s.detailResumeFrom(formatLibraryResumeClockExt(item.resumePositionSeconds))
                isSeries -> s.libraryNextEpisodeShort(item.seasonNumber ?: 1, item.episodeNumber ?: 1)
                else -> s.mediaInProgress
            }
            val pillText = when {
                isSeries && item.seasonNumber != null && item.episodeNumber != null ->
                    "S${item.seasonNumber}:E${item.episodeNumber}"
                isResume -> s.mediaInProgressBadge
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
                    posterUrl = item.posterUrl,
                    backdropUrl = item.backdropUrl?.takeIf { it.isNotBlank() && it != item.posterUrl }
                ),
                typeLabel = if (isSeries) s.mediaSeries else s.mediaMovie,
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
        completedOfflineShowCounts,
        s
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
                typeLabel = if (isSeries) s.mediaSeries else s.mediaMovie,
                statusBadge = listOfNotNull(
                    media.year.takeIf { it.isNotBlank() },
                    if (media.voteAverage > 0.0) s.ratingPercent((media.voteAverage * 10).roundToInt()) else null,
                    if (hasOff) (if (isSeries) "${s.mediaOffline} ($offShowCount)" else s.mediaOffline) else null
                ).joinToString(" • ").ifBlank { s.collectionInCollection },
                pillBadge = if (isW) s.mediaWatchedBadge else null,
                progressFraction = null,
                isWatched = isW,
                hasOfflineCopy = hasOff,
                offlineItem = offMovie,
                sortTimestamp = (rawItems.size - idx).toLong()
            )
        }
    }

    val historyEntries = remember(watchedItems, completedOfflineMovieByTmdb, completedOfflineShowCounts, s) {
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
                    isCompleted && isSeries -> s.libraryWatchedLastEpisodeLine(item.seasonNumber ?: 1, item.episodeNumber ?: 1)
                    !isCompleted && isSeries -> s.libraryInProgressEpisodeLine(
                        item.seasonNumber ?: 1,
                        item.episodeNumber ?: 1,
                        formatLibraryResumeClockExt(resumeSec)
                    )
                    isCompleted -> s.mediaWatched
                    else -> s.libraryInProgressClock(formatLibraryResumeClockExt(resumeSec))
                }
                val pillText = if (isSeries && item.seasonNumber != null && item.episodeNumber != null) {
                    "S${item.seasonNumber}:E${item.episodeNumber}"
                } else if (isCompleted) {
                    s.mediaWatchedBadge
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
                            posterUrl = item.posterPath,
                            backdropUrl = item.backdropPath?.takeIf { it.isNotBlank() && it != item.posterPath }
                        ),
                        typeLabel = if (isSeries) s.mediaSeries else s.mediaMovie,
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

    val displayEntries = remember(rawGridEntries, activeFilter, sortMode, quickQuery) {
        val q = quickQuery.trim().lowercase()
        val filtered = rawGridEntries.filter { entry ->
            val filterOk = when (activeFilter) {
                DesktopLibraryQuickFilter.ALL -> true
                DesktopLibraryQuickFilter.MOVIES -> entry.media.type == MediaType.MOVIE
                DesktopLibraryQuickFilter.SERIES -> entry.media.type == MediaType.SERIES
                DesktopLibraryQuickFilter.OFFLINE -> entry.hasOfflineCopy
                DesktopLibraryQuickFilter.UNWATCHED -> !entry.isWatched
                DesktopLibraryQuickFilter.WATCHED -> entry.isWatched
            }
            val queryOk = q.isEmpty() || entry.media.title.lowercase().contains(q)
            filterOk && queryOk
        }
        when (sortMode) {
            DesktopLibrarySortMode.RECENT -> filtered.sortedByDescending { it.sortTimestamp }
            DesktopLibrarySortMode.TITLE_ASC -> filtered.sortedBy { it.media.title.lowercase() }
            DesktopLibrarySortMode.YEAR_DESC -> filtered.sortedByDescending { it.media.year.toIntOrNull() ?: 0 }
            DesktopLibrarySortMode.RATING_DESC -> filtered.sortedByDescending { it.media.voteAverage }
        }
    }

    var focusedEntry by remember(activeTab, selectedCollectionId, displayEntries) {
        mutableStateOf(displayEntries.firstOrNull())
    }
    val activeCollection = mediaLists.firstOrNull { it.id == selectedCollectionId }
    val hasOverlayOpen = managedEntry != null || showCreateCollectionDialog || renameCollectionTarget != null

    BackHandler(enabled = hasOverlayOpen) {
        managedEntry = null
        showCreateCollectionDialog = false
        renameCollectionTarget = null
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 44.dp, vertical = 14.dp)
                .focusProperties { canFocus = !hasOverlayOpen },
            horizontalArrangement = Arrangement.spacedBy(28.dp)
        ) {
            // ==================== LEFT NAVIGATION RAIL ====================
            Column(
                modifier = Modifier
                    .width(234.dp)
                    .fillMaxHeight()
                    .desktopVerticalScroll(rememberScrollState()),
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

                        ListItem(
                            selected = isSelected,
                            onClick = { activeTab = tab },
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (index == activeTabIndex) Modifier.focusRequester(contentEntryFocusRequester) else Modifier)
                                .focusRequester(leftRailRequesters[index])
                                .onPreviewKeyEvent { ev ->
                                    if (ev.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (ev.nativeKeyEvent.keyCode) {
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
                                            if (displayEntries.isNotEmpty()) {
                                                runCatching { firstPosterFocusRequester.requestFocus() }
                                            }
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
                                    color = LocalContentColor.current,
                                    size = 16.dp
                                )
                            },
                            headlineContent = {
                                Text(
                                    text = tab.localizedLabel(s),
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            trailingContent = {
                                Text(
                                    text = count.toString(),
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        )
                    }
                }

                // Compact Profile & Storage Summary Card
                val activeProfileDisplayName = if (KelpI18n.isDefaultMainProfileName(activeProfile.name)) {
                    s.profileMainDefault
                } else {
                    activeProfile.name
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF101010))
                        .border(1.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = activeProfileDisplayName,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = s.watchedMoviesEpisodesHours(watchedMoviesCount, watchedEpisodesCount, totalWatchHours.roundToInt()),
                        color = Color(0xFF8E8E8E),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = s.offlineCompactStats(storageStats.completedCount, formatOfflineBytes(storageStats.usedBytes)),
                        color = Color(0xFF8E8E8E),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // ==================== RIGHT CONTENT PANE ====================
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (activeTab == TvLibrarySection.OFFLINE) {
                    DesktopOfflineManagerView(
                        controller = controller,
                        downloads = offlineDownloads,
                        liveProgress = offlineLiveProgress,
                        stats = storageStats,
                        storageLimitGb = settings.offlineStorageLimitGb,
                        expandedShowId = expandedOfflineShowId,
                        onToggleExpandShow = { id ->
                            expandedOfflineShowId = if (expandedOfflineShowId == id) null else id
                        }
                    )
                } else {
                    // Single Clean Header: Focused Item Info + Streamlined Filter/Sort + Quick Search
                    val currentFocus = focusedEntry ?: displayEntries.firstOrNull()
                    val activeCollectionDisplayName = activeCollection?.let { col ->
                        if (KelpI18n.isDefaultFavoritesName(col.name)) s.collectionFavorites else col.name
                    }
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
                                        activeCollectionDisplayName ?: activeTab.localizedLabel(s)
                                    } else {
                                        activeTab.localizedLabel(s)
                                    },
                                color = Color.White,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    !statusMessage.isNullOrBlank() -> statusMessage!!
                                    currentFocus != null -> "${currentFocus.typeLabel}  •  ${currentFocus.statusBadge}"
                                    else -> s.libraryNoItems
                                },
                                color = Color(0xFFA0A0A0),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Compact search box
                            Row(
                                modifier = Modifier
                                    .width(190.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF141414))
                                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                KelpIcon(KelpIconType.SEARCH, color = Color(0xFF888888), size = 13.dp)
                                Box(modifier = Modifier.weight(1f)) {
                                    if (quickQuery.isEmpty()) {
                                        Text(s.libraryFilterPlaceholderShort, color = Color(0xFF666666), fontSize = 12.sp)
                                    }
                                    BasicTextField(
                                        value = quickQuery,
                                        onValueChange = { quickQuery = it },
                                        singleLine = true,
                                        textStyle = TextStyle(color = Color.White, fontSize = 12.sp),
                                        cursorBrush = SolidColor(Color.White),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                if (quickQuery.isNotEmpty()) {
                                    Surface(
                                        onClick = { quickQuery = "" },
                                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(4.dp)),
                                        colors = ClickableSurfaceDefaults.colors(
                                            containerColor = Color.Transparent,
                                            contentColor = Color(0xFFAAAAAA),
                                            focusedContainerColor = Color.White,
                                            focusedContentColor = Color.Black
                                        ),
                                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f)
                                    ) {
                                        Box(modifier = Modifier.padding(2.dp)) {
                                            KelpIcon(KelpIconType.CLOSE, color = LocalContentColor.current, size = 11.dp)
                                        }
                                    }
                                }
                            }

                            TvLibCompactChip(
                                label = s.searchFilterChip(activeFilter.localizedLabel(s)),
                                selected = activeFilter != DesktopLibraryQuickFilter.ALL,
                                icon = KelpIconType.FILTER,
                                onClick = {
                                    val all = DesktopLibraryQuickFilter.entries
                                    activeFilter = all[(activeFilter.ordinal + 1) % all.size]
                                }
                            )

                            TvLibCompactChip(
                                label = s.streamSortChip(sortMode.localizedLabel(s)),
                                selected = sortMode != DesktopLibrarySortMode.RECENT,
                                icon = KelpIconType.SORT,
                                onClick = {
                                    val all = DesktopLibrarySortMode.entries
                                    sortMode = all[(sortMode.ordinal + 1) % all.size]
                                }
                            )

                            if (activeTab == TvLibrarySection.HISTORY && historyEntries.isNotEmpty()) {
                                TvLibCompactChip(
                                    label = s.commonClearAll,
                                    selected = false,
                                    icon = KelpIconType.TRASH,
                                    onClick = { controller.clearWatchHistory() }
                                )
                            }
                        }
                    }

                    // Collections Selector Row (only on COLLECTIONS tab)
                    if (activeTab == TvLibrarySection.COLLECTIONS) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DesktopLazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                items(mediaLists, key = { it.id }) { col ->
                                    val itemCount = mediaListItems[col.id]?.size ?: 0
                                    val colDisplayName = if (KelpI18n.isDefaultFavoritesName(col.name)) {
                                        s.collectionFavorites
                                    } else {
                                        col.name
                                    }
                                    TvLibCompactChip(
                                        label = "$colDisplayName ($itemCount)",
                                        selected = col.id == selectedCollectionId,
                                        icon = if (col.id == KelpStorageRepository.FAVORITES_LIST_ID) KelpIconType.HEART else KelpIconType.COLLECTION,
                                        onClick = { selectedCollectionId = col.id }
                                    )
                                }
                                item {
                                    TvLibCompactChip(
                                        label = s.collectionNew,
                                        selected = false,
                                        icon = KelpIconType.PLUS,
                                        onClick = { showCreateCollectionDialog = true }
                                    )
                                }
                            }

                            if (activeCollection != null && activeCollection.id != KelpStorageRepository.FAVORITES_LIST_ID) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(start = 10.dp)
                                ) {
                                    TvLibCompactChip(
                                        label = s.commonRename,
                                        selected = false,
                                        onClick = { renameCollectionTarget = activeCollection }
                                    )
                                    TvLibCompactChip(
                                        label = s.commonDelete,
                                        selected = false,
                                        icon = KelpIconType.TRASH,
                                        onClick = { controller.deleteCollection(activeCollection.id) }
                                    )
                                }
                            }
                        }
                    }

                    if (displayEntries.isEmpty()) {
                        val emptyMessage = when {
                            rawGridEntries.isNotEmpty() ->
                                s.libraryNoneMatchFilterGeneric
                            activeTab == TvLibrarySection.CONTINUE_WATCHING ->
                                s.libraryEmptyContinue
                            activeTab == TvLibrarySection.COLLECTIONS ->
                                s.libraryEmptyCollection(activeCollectionDisplayName ?: s.collectionFavorites)
                            else ->
                                s.libraryEmptyHistory
                        }
                        Box(
                            modifier = Modifier.fillMaxSize(),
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
                        DesktopLazyVerticalGrid(
                            columns = GridCells.Fixed(LIBRARY_GRID_COLUMNS),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 36.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            itemsIndexed(
                                items = displayEntries,
                                key = { _, entry -> entry.key }
                            ) { index, entry ->
                                val isLeftEdge = index % LIBRARY_GRID_COLUMNS == 0
                                TvExtendedLibraryCard(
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
                                    onManageClick = { managedEntry = entry },
                                    modifier = Modifier
                                        .then(if (index == 0) Modifier.focusRequester(firstPosterFocusRequester) else Modifier)
                                        .onPreviewKeyEvent { ev ->
                                            if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                                                ev.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_LEFT &&
                                                isLeftEdge
                                            ) {
                                                runCatching { leftRailRequesters[activeTabIndex].requestFocus() }
                                                true
                                            } else false
                                        }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Right-Side Management Drawer (matches Android TV calm side sheet!)
        managedEntry?.let { entry ->
            DesktopLibrarySideDrawer(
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

        if (showCreateCollectionDialog || renameCollectionTarget != null) {
            val target = renameCollectionTarget
            TvCollectionNameModal(
                title = if (target != null) s.collectionRenameTitle else s.collectionNew,
                initialName = target?.name.orEmpty(),
                confirmLabel = if (target != null) s.commonSave else s.commonCreate,
                onConfirm = { name ->
                    if (target != null) {
                        controller.renameCollection(target.id, name)
                    } else {
                        val created = controller.createCollection(name)
                        selectedCollectionId = created.id
                    }
                    showCreateCollectionDialog = false
                    renameCollectionTarget = null
                },
                onDismiss = {
                    showCreateCollectionDialog = false
                    renameCollectionTarget = null
                }
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DesktopOfflineManagerView(
    controller: KelpAppController,
    downloads: List<OfflineDownloadItem>,
    liveProgress: Map<String, OfflineDownloadLiveProgress>,
    stats: OfflineStorageStats,
    storageLimitGb: Int,
    expandedShowId: Int?,
    onToggleExpandShow: (Int) -> Unit
) {
    val s = LocalKelpStrings.current
    val activeQueue = remember(downloads) {
        downloads.filter { !it.isCompleted }.sortedBy { it.createdAtEpochMs }
    }
    val completedMovies = remember(downloads) {
        downloads.filter { it.isCompleted && it.mediaType == MediaType.MOVIE }
    }
    val completedSeriesGrouped = remember(downloads) {
        downloads
            .filter { it.isCompleted && it.mediaType == MediaType.SERIES }
            .groupBy { it.tmdbId }
            .values
            .map { eps -> eps.sortedWith(compareBy({ it.seasonNumber ?: 0 }, { it.episodeNumber ?: 0 })) }
    }

    val hasActive = activeQueue.any { it.isActive }
    val hasPausedOrFailed = activeQueue.any {
        it.status == OfflineDownloadStatus.PAUSED || it.status == OfflineDownloadStatus.FAILED
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF121212))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                .padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    KelpIcon(KelpIconType.HARD_DRIVE, color = Color.White, size = 16.dp)
                    Text(
                        text = s.offlineStorageHeader(formatOfflineBytes(stats.usedBytes), formatOfflineBytes(stats.availableBytes)),
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = s.offlineStorageStatsLine(
                        completed = stats.completedCount,
                        queued = activeQueue.size,
                        limitLabel = if (storageLimitGb > 0) "$storageLimitGb GB" else s.settingsOfflineNoLimit
                    ),
                    color = Color(0xFF9A9A9A),
                    fontSize = 12.sp
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasActive) {
                    TvLibCompactChip(s.offlinePauseAll, false, KelpIconType.PAUSE, { controller.offlineManager.pauseAll() })
                }
                if (hasPausedOrFailed) {
                    TvLibCompactChip(s.offlineResumeAll, false, KelpIconType.PLAY, { controller.offlineManager.resumeAll() })
                }
                if (downloads.isNotEmpty()) {
                    TvLibCompactChip(s.commonDeleteAll, false, KelpIconType.TRASH, { controller.offlineManager.deleteAllDownloads() })
                }
            }
        }

        if (downloads.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = s.libraryEmptyDownloadsDesktop,
                    color = Color(0xFF8E8E8E),
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            DesktopLazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 36.dp)
            ) {
                if (activeQueue.isNotEmpty()) {
                    item {
                        Text(s.offlineQueueTitle(activeQueue.size), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                    items(activeQueue, key = { "q_${it.id}" }) { item ->
                        val live = liveProgress[item.id]
                        val dlBytes = live?.downloadedBytes ?: item.downloadedBytes
                        val totalBytes = (live?.totalBytes ?: item.totalBytes).coerceAtLeast(dlBytes)
                        val fraction = live?.fraction ?: item.progressFraction
                        val pct = (fraction * 100f).roundToInt()
                        val statusLine = when (item.status) {
                            OfflineDownloadStatus.QUEUED -> s.offlineQueuedEllipsis
                            OfflineDownloadStatus.RESOLVING -> s.offlineResolving
                            OfflineDownloadStatus.DOWNLOADING ->
                                s.offlineDownloadingPercentBytes(
                                    percent = pct,
                                    downloadedLabel = formatOfflineBytes(dlBytes),
                                    totalLabel = if (totalBytes > 0L) formatOfflineBytes(totalBytes) else null,
                                    speedLabel = live?.speedLabel?.takeIf { it.isNotBlank() }
                                )
                            OfflineDownloadStatus.PAUSED -> s.offlinePausedPercentBytes(pct, formatOfflineBytes(dlBytes))
                            OfflineDownloadStatus.NEEDS_STREAM_SELECTION -> item.errorMessage ?: s.offlineSelectSourceManual
                            OfflineDownloadStatus.FAILED -> s.offlineErrorPrefix(item.errorMessage ?: s.offlineStatusFailedShort)
                            OfflineDownloadStatus.COMPLETED -> s.commonDone
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF151515))
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(item.displayTitle, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(statusLine, color = Color(0xFFB8B8B8), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    when (item.status) {
                                        OfflineDownloadStatus.DOWNLOADING,
                                        OfflineDownloadStatus.QUEUED,
                                        OfflineDownloadStatus.RESOLVING -> TvLibCompactChip(s.offlinePause, false, KelpIconType.PAUSE, { controller.offlineManager.pauseDownload(item.id) })
                                        OfflineDownloadStatus.PAUSED -> TvLibCompactChip(s.commonContinue, false, KelpIconType.PLAY, { controller.offlineManager.resumeDownload(item.id) })
                                        OfflineDownloadStatus.FAILED -> {
                                            TvLibCompactChip(s.commonRetry, false, KelpIconType.REFRESH, { controller.offlineManager.retryDownload(item.id) })
                                            TvLibCompactChip(s.offlineOtherSource, false, null, { controller.openStreamPickerForOfflineAssignment(item) })
                                        }
                                        OfflineDownloadStatus.NEEDS_STREAM_SELECTION -> TvLibCompactChip(s.offlineSelectSource, true, KelpIconType.PLAY, { controller.openStreamPickerForOfflineAssignment(item) })
                                        OfflineDownloadStatus.COMPLETED -> {}
                                    }
                                    TvLibCompactChip(s.commonCancel, false, KelpIconType.TRASH, { controller.offlineManager.cancelAndDeleteDownload(item.id) })
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(Color.White.copy(alpha = 0.14f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(fraction.coerceIn(0f, 1f))
                                        .background(Color.White)
                                )
                            }
                        }
                    }
                }

                if (completedMovies.isNotEmpty()) {
                    item {
                        Text(s.offlineDownloadedMovies(completedMovies.size), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                    }
                    items(completedMovies, key = { "off_m_${it.id}" }) { movie ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF141414))
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 92.dp, height = 54.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFF202020))
                            ) {
                                TvAsyncPoster(
                                    url = movie.localBackdropPath?.let { OfflineDownloadItem.toFileUri(it) }
                                        ?: movie.localPosterPath?.let { OfflineDownloadItem.toFileUri(it) }
                                        ?: movie.remoteBackdropUrl
                                        ?: movie.remotePosterUrl,
                                    contentDescription = movie.title,
                                    titleFallback = movie.title,
                                    httpClient = controller.httpClient,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(movie.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOfNotNull(movie.year.takeIf { it.isNotBlank() }, movie.streamResolution.takeIf { it.isNotBlank() }, movie.sizeLabel).joinToString(" • "),
                                    color = Color(0xFFB0B0B0),
                                    fontSize = 12.sp
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TvLibCompactChip(s.detailPlayOffline, true, KelpIconType.PLAY, { controller.playOfflineItemDirectly(movie) })
                                TvLibCompactChip(s.commonDetail, false, null, { controller.openMediaDetail(movie.toMediaSummary()) })
                                TvLibCompactChip(s.commonDelete, false, KelpIconType.TRASH, { controller.offlineManager.cancelAndDeleteDownload(movie.id) })
                            }
                        }
                    }
                }

                if (completedSeriesGrouped.isNotEmpty()) {
                    item {
                        Text(s.offlineDownloadedSeries(completedSeriesGrouped.size), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                    }
                    items(completedSeriesGrouped, key = { "off_tv_${it.first().tmdbId}" }) { episodes ->
                        val first = episodes.first()
                        val showTotalBytes = episodes.sumOf { it.effectiveSizeBytes }
                        val isExpanded = expandedShowId == first.tmdbId
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF141414))
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 92.dp, height = 54.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0xFF202020))
                                ) {
                                    TvAsyncPoster(
                                        url = first.localBackdropPath?.let { OfflineDownloadItem.toFileUri(it) }
                                            ?: first.localPosterPath?.let { OfflineDownloadItem.toFileUri(it) }
                                            ?: first.remoteBackdropUrl
                                            ?: first.remotePosterUrl,
                                        contentDescription = first.showTitle ?: first.title,
                                        titleFallback = first.showTitle ?: first.title,
                                        httpClient = controller.httpClient,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(first.showTitle ?: first.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                    Text(s.offlineSeriesDownloadedSummary(episodes.size, formatOfflineBytes(showTotalBytes)), color = Color(0xFFB0B0B0), fontSize = 12.sp)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TvLibCompactChip(
                                        label = if (isExpanded) s.offlineHideEpisodes else s.offlineShowEpisodes(episodes.size),
                                        selected = isExpanded,
                                        icon = KelpIconType.SERIES,
                                        onClick = { onToggleExpandShow(first.tmdbId) }
                                    )
                                    TvLibCompactChip(s.commonDetail, false, null, { controller.openMediaDetail(first.toMediaSummary()) })
                                    TvLibCompactChip(s.commonDeleteAll, false, KelpIconType.TRASH, { controller.offlineManager.deleteSeriesDownloads(first.tmdbId) })
                                }
                            }
                            if (isExpanded) {
                                episodes.forEach { ep ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color.White.copy(alpha = 0.05f))
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                "${ep.episodeTag ?: ""} ${ep.episodeTitle ?: s.episodeNumberLabel(ep.episodeNumber ?: 1)}".trim(),
                                                color = Color.White,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                listOfNotNull(ep.streamResolution.takeIf { it.isNotBlank() }, ep.sizeLabel).joinToString(" • "),
                                                color = Color(0xFFA0A0A0),
                                                fontSize = 11.sp
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            TvLibCompactChip(s.playerPlay, true, KelpIconType.PLAY, { controller.playOfflineItemDirectly(ep) })
                                            TvLibCompactChip(s.commonDelete, false, KelpIconType.TRASH, { controller.offlineManager.cancelAndDeleteDownload(ep.id) })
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
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvExtendedLibraryCard(
    entry: TvLibraryEntry,
    httpClient: io.ktor.client.HttpClient,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onManageClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalKelpStrings.current
    val cardShape = RoundedCornerShape(10.dp)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Card(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(168.dp)
                .onHoverChanged { hovered -> if (hovered) onFocused() }
                .onFocusChanged { state -> if (state.isFocused) onFocused() },
            shape = CardDefaults.shape(shape = cardShape),
            colors = CardDefaults.colors(
                containerColor = Color(0xFF141414),
                focusedContainerColor = Color(0xFF1E1E1E)
            ),
            scale = CardDefaults.scale(scale = 1.0f, focusedScale = 1.03f),
            border = CardDefaults.border(
                border = Border(
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                    shape = cardShape
                ),
                focusedBorder = Border(
                    border = BorderStroke(2.dp, Color.White),
                    shape = cardShape
                )
            ),
            glow = CardDefaults.glow(glow = Glow.None, focusedGlow = Glow.None)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                val hasRealBackdrop = !entry.media.backdropUrl.isNullOrBlank() &&
                    entry.media.backdropUrl != entry.media.posterUrl
                TvAsyncPoster(
                    url = if (hasRealBackdrop) entry.media.backdropUrl else entry.media.posterUrl,
                    contentDescription = entry.media.title,
                    titleFallback = entry.media.title,
                    httpClient = httpClient,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = if (hasRealBackdrop) ContentScale.Crop else ContentScale.Fit
                )

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.15f),
                                    Color.Black.copy(alpha = 0.82f)
                                )
                            )
                        )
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
                            text = s.mediaOfflineBadge,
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

                Text(
                    text = entry.media.title,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                )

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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = entry.media.title,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${entry.typeLabel}  •  ${entry.statusBadge}",
                    color = Color(0xFFB8B8B8),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Surface(
                onClick = onManageClick,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = Color.White.copy(alpha = 0.08f),
                    contentColor = Color(0xFFCCCCCC),
                    focusedContainerColor = Color.White,
                    focusedContentColor = Color.Black
                ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f)
            ) {
                Box(modifier = Modifier.padding(6.dp)) {
                    KelpIcon(KelpIconType.MORE_VERT, color = LocalContentColor.current, size = 14.dp)
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DesktopLibrarySideDrawer(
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
    val s = LocalKelpStrings.current
    var showCollectionsStep by remember { mutableStateOf(false) }
    var newColName by remember { mutableStateOf("") }
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(showCollectionsStep) {
        if (DesktopInputMode.isKeyboard) {
            delay(30)
            runCatching { firstFocus.requestFocus() }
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (showCollectionsStep) s.librarySectionCollections else entry.media.title,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (showCollectionsStep) entry.media.title else "${entry.typeLabel}  •  ${entry.statusBadge}",
                        color = Color(0xFF9A9A9A),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TvLibCompactChip(s.commonClose, false, KelpIconType.CLOSE, onDismiss)
            }

            if (!showCollectionsStep) {
                DesktopLazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    var assignedFirst = false
                    fun firstMod(): Modifier = if (!assignedFirst) {
                        assignedFirst = true
                        Modifier.focusRequester(firstFocus)
                    } else Modifier

                    if (onPlayOffline != null) {
                        item { TvDrawerActionRow(s.detailPlayOffline, KelpIconType.OFFLINE_CHECK, onPlayOffline, modifier = firstMod()) }
                    }
                    item { TvDrawerActionRow(s.commonOpenDetail, KelpIconType.INFO, onOpenDetail, modifier = firstMod()) }
                    if (onPrepareOffline != null) {
                        item { TvDrawerActionRow(s.detailPrepareOffline, KelpIconType.DOWNLOAD, onPrepareOffline, modifier = firstMod()) }
                    }
                    if (onDeleteOffline != null) {
                        item { TvDrawerActionRow(s.detailDeleteOfflineCopy, KelpIconType.TRASH, onDeleteOffline, modifier = firstMod()) }
                    }
                    item {
                        TvDrawerActionRow(
                            label = s.detailSaveToCollection,
                            icon = KelpIconType.COLLECTION,
                            trailing = if (collectionIdsContaining.isNotEmpty()) s.collectionSelectedCount(collectionIdsContaining.size) else s.commonAdd,
                            onClick = { showCollectionsStep = true },
                            modifier = firstMod()
                        )
                    }
                    if (onRemoveFromActiveCollection != null && activeCollection != null) {
                        val activeColName = if (KelpI18n.isDefaultFavoritesName(activeCollection.name)) {
                            s.collectionFavorites
                        } else {
                            activeCollection.name
                        }
                        item {
                            TvDrawerActionRow(
                                label = s.collectionRemoveFrom(activeColName),
                                icon = KelpIconType.CLOSE,
                                onClick = onRemoveFromActiveCollection,
                                modifier = firstMod()
                            )
                        }
                    }
                    item {
                        TvDrawerActionRow(
                            label = if (entry.isWatched) s.detailResetWatchedState else s.detailMarkWatched,
                            icon = if (entry.isWatched) KelpIconType.REFRESH else KelpIconType.EYE,
                            onClick = onToggleWatched,
                            modifier = firstMod()
                        )
                    }
                    if (onRemoveFromContinueWatching != null) {
                        item { TvDrawerActionRow(s.libraryRemoveFromContinue, KelpIconType.CLOSE, onRemoveFromContinueWatching, modifier = firstMod()) }
                    }
                    if (onRemoveFromHistory != null) {
                        item { TvDrawerActionRow(s.libraryRemoveFromHistory, KelpIconType.TRASH, onRemoveFromHistory, modifier = firstMod()) }
                    }
                }
            } else {
                DesktopLazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item {
                        TvDrawerActionRow(
                            label = s.libraryBackToOptions,
                            icon = KelpIconType.ARROW_LEFT,
                            onClick = { showCollectionsStep = false },
                            modifier = Modifier.focusRequester(firstFocus)
                        )
                    }
                    items(collections, key = { it.id }) { col ->
                        val checked = col.id in collectionIdsContaining
                        val colDisplayName = if (KelpI18n.isDefaultFavoritesName(col.name)) {
                            s.collectionFavorites
                        } else {
                            col.name
                        }
                        TvDrawerActionRow(
                            label = colDisplayName,
                            icon = if (col.id == KelpStorageRepository.FAVORITES_LIST_ID) KelpIconType.HEART else KelpIconType.COLLECTION,
                            trailing = if (checked) s.commonAdded else s.commonAdd,
                            selected = checked,
                            onClick = { onToggleCollection(col.id) }
                        )
                    }
                }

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
                        if (newColName.isEmpty()) {
                            Text(s.collectionNewEllipsis, color = Color(0xFF666666), fontSize = 13.sp)
                        }
                        BasicTextField(
                            value = newColName,
                            onValueChange = { newColName = it },
                            singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                            cursorBrush = SolidColor(Color.White),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    TvLibCompactChip(
                        label = s.commonAdd,
                        selected = true,
                        icon = KelpIconType.PLUS,
                        onClick = {
                            if (newColName.isNotBlank()) {
                                onCreateCollectionAndAssign(newColName.trim())
                                newColName = ""
                            }
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvDrawerActionRow(
    label: String,
    icon: KelpIconType,
    onClick: () -> Unit,
    trailing: String? = null,
    selected: Boolean = false,
    modifier: Modifier = Modifier
) {
    ListItem(
        selected = selected,
        onClick = onClick,
        leadingContent = {
            KelpIcon(icon = icon, color = LocalContentColor.current, size = 15.dp)
        },
        headlineContent = {
            Text(text = label, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        },
        trailingContent = trailing?.let { tr ->
            {
                Text(
                    text = tr,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                )
            }
        },
        colors = ListItemDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.07f),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
            selectedContainerColor = Color.White.copy(alpha = 0.16f),
            selectedContentColor = Color.White
        ),
        scale = ListItemDefaults.scale(focusedScale = 1.0f),
        modifier = modifier.fillMaxWidth()
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvCollectionNameModal(
    title: String,
    initialName: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalKelpStrings.current
    var name by remember(initialName) { mutableStateOf(initialName) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.80f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(420.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF101010))
                .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(12.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF1A1A1A))
                    .border(1.dp, Color.White.copy(alpha = 0.26f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                if (name.isEmpty()) {
                    Text(s.collectionNameExamples, color = Color(0xFF707070), fontSize = 14.sp)
                }
                BasicTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                    cursorBrush = SolidColor(Color.White),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
            ) {
                TvLibCompactChip(s.commonCancel, false, null, onDismiss)
                TvLibCompactChip(
                    label = confirmLabel,
                    selected = true,
                    icon = KelpIconType.CHECK,
                    onClick = { if (name.isNotBlank()) onConfirm(name.trim()) }
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvLibCompactChip(
    label: String,
    selected: Boolean,
    icon: KelpIconType? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(7.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black
        ),
        border = ClickableSurfaceDefaults.border(
            border = if (selected) {
                Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)), RoundedCornerShape(7.dp))
            } else Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)), RoundedCornerShape(7.dp)),
            focusedBorder = Border.None
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                KelpIcon(icon = icon, color = LocalContentColor.current, size = 13.dp)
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
