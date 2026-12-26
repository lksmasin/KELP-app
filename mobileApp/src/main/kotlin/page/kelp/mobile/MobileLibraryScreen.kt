package page.kelp.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.KelpStrings
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.model.MediaList
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.OfflineDownloadItem
import page.kelp.core.model.OfflineDownloadStatus
import page.kelp.core.model.WatchedItem
import page.kelp.core.model.WatchedStatus
import page.kelp.core.model.WatchedType
import page.kelp.core.model.formatOfflineBytes
import page.kelp.core.storage.KelpStorageRepository
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpAsyncImage
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import kotlin.math.roundToInt

private enum class MobileLibrarySection(val icon: KelpIconType) {
    CONTINUE(KelpIconType.PLAY),
    COLLECTIONS(KelpIconType.COLLECTION),
    DOWNLOADS(KelpIconType.DOWNLOAD),
    HISTORY(KelpIconType.TIMELINE_LIST);

    fun localizedLabel(s: KelpStrings): String = when (this) {
        CONTINUE -> s.librarySectionContinue
        COLLECTIONS -> s.librarySectionCollections
        DOWNLOADS -> s.librarySectionDownloads
        HISTORY -> s.librarySectionHistory
    }
}

private enum class MobileLibraryFilter {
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

private enum class MobileLibrarySort {
    RECENT,
    AZ,
    YEAR,
    RATING;

    fun localizedLabel(s: KelpStrings): String = when (this) {
        RECENT -> s.librarySortRecent
        AZ -> s.librarySortAZ
        YEAR -> s.librarySortYear
        RATING -> s.librarySortRating
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileLibraryScreen(
    controller: KelpAppController,
    layoutClass: MobileLayoutClass,
    onOpenMedia: (MediaSummary, Int, Int) -> Unit
) {
    val s = LocalKelpStrings.current
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val upNext by controller.storage.upNextItems.collectAsState()
    val watchedItems by controller.storage.watchedItems.collectAsState()
    val mediaLists by controller.mediaLists.collectAsState()
    val itemsByList by controller.mediaListItemsByListId.collectAsState()
    val offlineDownloads by controller.offlineDownloads.collectAsState()
    val offlineLiveProgress by controller.offlineLiveProgress.collectAsState()
    val storageStats by controller.offlineStorageStats.collectAsState()
    val isOnWifi by MobileAppHolder.isOnWifi.collectAsState()
    val settings by controller.appSettings.collectAsState()

    var section by rememberSaveable { mutableStateOf(MobileLibrarySection.CONTINUE) }
    var selectedListId by rememberSaveable { mutableStateOf(KelpStorageRepository.FAVORITES_LIST_ID) }
    var filter by rememberSaveable { mutableStateOf(MobileLibraryFilter.ALL) }
    var sort by rememberSaveable { mutableStateOf(MobileLibrarySort.RECENT) }
    var searchFilter by rememberSaveable { mutableStateOf("") }

    var showFilterSortSheet by remember { mutableStateOf(false) }
    var showCreateListSheet by remember { mutableStateOf(false) }
    var renameTargetList by remember { mutableStateOf<MediaList?>(null) }
    var itemActionTarget by remember { mutableStateOf<MediaSummary?>(null) }

    val horizontalPad = if (layoutClass == MobileLayoutClass.COMPACT) 16.dp else 24.dp
    val completedOfflineIds = remember(offlineDownloads) {
        offlineDownloads.filter { it.isCompleted }.map { "${it.mediaType.name}_${it.tmdbId}" }.toSet()
    }
    val watchedMovieIds = remember(watchedItems) {
        watchedItems.filter { it.type == WatchedType.MOVIE && it.status == WatchedStatus.WATCHED }
            .map { it.tmdbId }.toSet()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MobilePalette.Background),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Profile & Offline Storage compact banner
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPad)
                .clip(RoundedCornerShape(10.dp))
                .background(MobilePalette.Elevated)
                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val profileDisplayName = if (KelpI18n.isDefaultMainProfileName(activeProfile.name)) {
                s.profileMainDefault
            } else activeProfile.name
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = s.libraryProfileTitle(profileDisplayName),
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = s.offlineMobileStats(
                        storageStats.completedCount,
                        formatOfflineBytes(storageStats.usedBytes),
                        formatOfflineBytes(storageStats.availableBytes)
                    ),
                    color = MobilePalette.TextSecondary,
                    fontSize = 11.sp
                )
            }
            if (settings.mobileDownloadWifiOnly && !isOnWifi) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.12f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(s.offlineWaitingWifi, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // 4-Section Switcher
        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPad),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(MobileLibrarySection.entries, key = { "lib_sec_${it.name}" }) { sec ->
                val countSuffix = when (sec) {
                    MobileLibrarySection.CONTINUE -> if (upNext.isNotEmpty()) " (${upNext.size})" else ""
                    MobileLibrarySection.COLLECTIONS -> " (${mediaLists.size})"
                    MobileLibrarySection.DOWNLOADS -> if (offlineDownloads.isNotEmpty()) " (${offlineDownloads.size})" else ""
                    MobileLibrarySection.HISTORY -> if (watchedItems.isNotEmpty()) " (${watchedItems.size})" else ""
                }
                MobilePill(
                    text = "${sec.localizedLabel(s)}$countSuffix",
                    selected = section == sec,
                    icon = sec.icon,
                    onClick = { section = sec }
                )
            }
        }

        // Collection sub-selector when in COLLECTIONS
        if (section == MobileLibrarySection.COLLECTIONS) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = horizontalPad),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(mediaLists, key = { "col_pill_${it.id}" }) { list ->
                    val cnt = itemsByList[list.id]?.size ?: 0
                    val listName = if (KelpI18n.isDefaultFavoritesName(list.name)) s.collectionFavorites else list.name
                    MobilePill(
                        text = "$listName ($cnt)",
                        selected = selectedListId == list.id,
                        onClick = { selectedListId = list.id }
                    )
                }
                item(key = "col_new_btn") {
                    MobilePill(
                        text = s.collectionNewShort,
                        selected = false,
                        icon = KelpIconType.PLUS,
                        onClick = { showCreateListSheet = true }
                    )
                }
                val activeList = mediaLists.firstOrNull { it.id == selectedListId }
                if (activeList != null && activeList.id != KelpStorageRepository.FAVORITES_LIST_ID) {
                    item(key = "col_rename_btn") {
                        MobilePill(
                            text = s.commonEdit,
                            selected = false,
                            icon = KelpIconType.SLIDERS,
                            onClick = { renameTargetList = activeList }
                        )
                    }
                }
            }
        }

        // Filter / Sort / Inline text filter bar (for non-download tabs)
        if (section != MobileLibrarySection.DOWNLOADS) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPad),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MobileTextFieldBox(
                    value = searchFilter,
                    onValueChange = { searchFilter = it },
                    placeholder = s.libraryFilterPlaceholder,
                    modifier = Modifier.weight(1f),
                    trailing = if (searchFilter.isNotEmpty()) {
                        {
                            KelpIcon(
                                icon = KelpIconType.CLOSE,
                                color = MobilePalette.TextSecondary,
                                size = 14.dp,
                                modifier = Modifier.clickable { searchFilter = "" }
                            )
                        }
                    } else null
                )
                MobilePill(
                    text = if (filter != MobileLibraryFilter.ALL) filter.localizedLabel(s) else sort.localizedLabel(s),
                    selected = filter != MobileLibraryFilter.ALL || sort != MobileLibrarySort.RECENT,
                    icon = KelpIconType.FILTER,
                    onClick = { showFilterSortSheet = true }
                )
            }
        }

        // Main Section Content
        when (section) {
            MobileLibrarySection.DOWNLOADS -> {
                MobileOfflineDownloadsView(
                    downloads = offlineDownloads,
                    liveProgress = offlineLiveProgress,
                    controller = controller,
                    horizontalPad = horizontalPad,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            }

            MobileLibrarySection.CONTINUE -> {
                val filteredUpNext = remember(upNext, filter, searchFilter) {
                    val q = searchFilter.trim().lowercase()
                    upNext.filter { item ->
                        val matchesQuery = q.isEmpty() || item.title.lowercase().contains(q)
                        val matchesType = when (filter) {
                            MobileLibraryFilter.MOVIES -> item.type == WatchedType.MOVIE
                            MobileLibraryFilter.SERIES -> item.type == WatchedType.EPISODE
                            MobileLibraryFilter.OFFLINE -> {
                                val mt = if (item.type == WatchedType.EPISODE) MediaType.SERIES else MediaType.MOVIE
                                "${mt.name}_${item.showTmdbId ?: item.tmdbId}" in completedOfflineIds
                            }
                            else -> true
                        }
                        matchesQuery && matchesType
                    }
                }
                if (filteredUpNext.isEmpty()) {
                    MobileLibraryEmptyState(s.libraryEmptyContinueShort)
                } else {
                    val cols = if (layoutClass == MobileLayoutClass.COMPACT) GridCells.Fixed(3) else GridCells.Adaptive(132.dp)
                    LazyVerticalGrid(
                        columns = cols,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        itemsIndexed(
                            items = filteredUpNext,
                            key = { idx, item -> "lib_up_${item.type.name}_${item.id}_$idx" }
                        ) { _, up ->
                            val mediaType = if (up.type == WatchedType.EPISODE) MediaType.SERIES else MediaType.MOVIE
                            val tid = up.showTmdbId ?: up.tmdbId
                            val summary = MediaSummary(
                                id = "tmdb:$tid",
                                tmdbId = tid,
                                title = up.title,
                                type = mediaType,
                                posterUrl = up.posterUrl,
                                backdropUrl = up.backdropUrl?.takeIf { it.isNotBlank() && it != up.posterUrl }
                            )
                            val epBadge = if (up.type == WatchedType.EPISODE && up.seasonNumber != null && up.episodeNumber != null) {
                                "S${up.seasonNumber}:E${up.episodeNumber}"
                            } else null
                            val isOff = "${mediaType.name}_$tid" in completedOfflineIds
                            MobilePosterCard(
                                summary = summary,
                                httpClient = controller.httpClient,
                                topLeftBadge = if (isOff) s.mediaOfflineBadge else null,
                                topRightBadge = epBadge,
                                progressFraction = up.progress.toFloat(),
                                onClick = { onOpenMedia(summary, up.seasonNumber ?: 1, up.episodeNumber ?: 1) }
                            )
                        }
                    }
                }
            }

            MobileLibrarySection.COLLECTIONS -> {
                val rawItems = itemsByList[selectedListId].orEmpty()
                val filtered = remember(rawItems, filter, sort, searchFilter, completedOfflineIds, watchedMovieIds) {
                    applyMediaFilterAndSort(rawItems, filter, sort, searchFilter, completedOfflineIds, watchedMovieIds)
                }
                if (filtered.isEmpty()) {
                    MobileLibraryEmptyState(s.libraryEmptyCollectionSimple)
                } else {
                    val cols = if (layoutClass == MobileLayoutClass.COMPACT) GridCells.Fixed(3) else GridCells.Adaptive(132.dp)
                    LazyVerticalGrid(
                        columns = cols,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        itemsIndexed(
                            items = filtered,
                            key = { idx, item -> "lib_col_${selectedListId}_${item.type.name}_${item.id}_$idx" }
                        ) { _, item ->
                            val isOff = item.tmdbId?.let { "${item.type.name}_$it" in completedOfflineIds } == true
                            Box {
                                MobilePosterCard(
                                    summary = item,
                                    httpClient = controller.httpClient,
                                    topLeftBadge = if (isOff) s.mediaOfflineBadge else null,
                                    onClick = { onOpenMedia(item, 1, 1) }
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.72f))
                                        .clickable { itemActionTarget = item },
                                    contentAlignment = Alignment.Center
                                ) {
                                    KelpIcon(icon = KelpIconType.MORE_VERT, color = Color.White, size = 13.dp)
                                }
                            }
                        }
                    }
                }
            }

            MobileLibrarySection.HISTORY -> {
                val historySummaries = remember(watchedItems) {
                    watchedItems
                        .sortedByDescending { it.updatedAtEpochMs }
                        .map { w ->
                            val isEp = w.type == WatchedType.EPISODE
                            val tid = if (isEp) (w.showTmdbId ?: w.tmdbId) else w.tmdbId
                            val summary = MediaSummary(
                                id = "tmdb:$tid",
                                tmdbId = tid,
                                title = if (isEp) (w.showTitle ?: w.title) else w.title,
                                type = if (isEp) MediaType.SERIES else MediaType.MOVIE,
                                posterUrl = w.posterPath,
                                backdropUrl = w.backdropPath?.takeIf { it.isNotBlank() && it != w.posterPath }
                            )
                            w to summary
                        }
                        .distinctBy { (_, s) -> "${s.type.name}_${s.id}" }
                }
                val filteredHistory = remember(historySummaries, filter, searchFilter) {
                    val q = searchFilter.trim().lowercase()
                    historySummaries.filter { (w, s) ->
                        val matchesQ = q.isEmpty() || s.title.lowercase().contains(q)
                        val matchesF = when (filter) {
                            MobileLibraryFilter.MOVIES -> s.type == MediaType.MOVIE
                            MobileLibraryFilter.SERIES -> s.type == MediaType.SERIES
                            MobileLibraryFilter.WATCHED -> w.status == WatchedStatus.WATCHED
                            MobileLibraryFilter.UNWATCHED -> w.status != WatchedStatus.WATCHED
                            else -> true
                        }
                        matchesQ && matchesF
                    }
                }

                if (filteredHistory.isEmpty()) {
                    MobileLibraryEmptyState(s.libraryEmptyHistoryShort)
                } else {
                    val cols = if (layoutClass == MobileLayoutClass.COMPACT) GridCells.Fixed(3) else GridCells.Adaptive(132.dp)
                    LazyVerticalGrid(
                        columns = cols,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        itemsIndexed(
                            items = filteredHistory,
                            key = { idx, (_, item) -> "lib_hist_${item.type.name}_${item.id}_$idx" }
                        ) { _, (w, item) ->
                            val badge = if (w.status == WatchedStatus.WATCHED) {
                                s.mediaWatchedBadge
                            } else if (w.type == WatchedType.EPISODE && w.seasonNumber != null && w.episodeNumber != null) {
                                "S${w.seasonNumber}:E${w.episodeNumber}"
                            } else s.ratingPercent((w.progress * 100.0).roundToInt())
                            MobilePosterCard(
                                summary = item,
                                httpClient = controller.httpClient,
                                topRightBadge = badge,
                                progressFraction = w.progress.toFloat(),
                                onClick = { onOpenMedia(item, w.seasonNumber ?: 1, w.episodeNumber ?: 1) }
                            )
                        }
                    }
                }
            }
        }
    }

    // Filter & Sort Bottom Sheet
    if (showFilterSortSheet) {
        ModalBottomSheet(
            onDismissRequest = { showFilterSortSheet = false },
            containerColor = MobilePalette.Sheet,
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(s.libraryFilterTitle, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(MobileLibraryFilter.entries, key = { it.name }) { f ->
                        MobilePill(text = f.localizedLabel(s), selected = filter == f, onClick = { filter = f })
                    }
                }
                Text(s.librarySortTitle, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(MobileLibrarySort.entries, key = { it.name }) { sortItem ->
                        MobilePill(text = sortItem.localizedLabel(s), selected = sort == sortItem, onClick = { sort = sortItem })
                    }
                }
                MobilePrimaryButton(
                    text = s.commonApply,
                    onClick = { showFilterSortSheet = false },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    // Create Collection Sheet
    if (showCreateListSheet) {
        var newName by remember { mutableStateOf("") }
        ModalBottomSheet(
            onDismissRequest = { showCreateListSheet = false },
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
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = s.collectionNamePlaceholder
                )
                MobilePrimaryButton(
                    text = s.commonCreate,
                    icon = KelpIconType.CHECK,
                    onClick = {
                        if (newName.isNotBlank()) {
                            val created = controller.createCollection(newName.trim())
                            selectedListId = created.id
                            showCreateListSheet = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    // Rename / Delete Collection Sheet
    renameTargetList?.let { target ->
        var editName by remember(target.id) { mutableStateOf(target.name) }
        ModalBottomSheet(
            onDismissRequest = { renameTargetList = null },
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
                Text(s.collectionEdit, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                MobileTextFieldBox(
                    value = editName,
                    onValueChange = { editName = it },
                    placeholder = s.collectionNamePlaceholder
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    MobileSecondaryButton(
                        text = s.commonDelete,
                        icon = KelpIconType.TRASH,
                        onClick = {
                            controller.deleteCollection(target.id)
                            selectedListId = KelpStorageRepository.FAVORITES_LIST_ID
                            renameTargetList = null
                        },
                        modifier = Modifier.weight(1f)
                    )
                    MobilePrimaryButton(
                        text = s.commonSave,
                        icon = KelpIconType.CHECK,
                        onClick = {
                            if (editName.isNotBlank()) {
                                controller.renameCollection(target.id, editName.trim())
                                renameTargetList = null
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    // Item quick action sheet inside collection
    itemActionTarget?.let { target ->
        ModalBottomSheet(
            onDismissRequest = { itemActionTarget = null },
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
                Text(target.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                MobileSheetActionRow(
                    title = s.commonOpenDetail,
                    icon = KelpIconType.INFO,
                    onClick = {
                        itemActionTarget = null
                        onOpenMedia(target, 1, 1)
                    }
                )
                MobileSheetActionRow(
                    title = s.collectionRemoveFromCurrent,
                    icon = KelpIconType.TRASH,
                    onClick = {
                        controller.toggleMediaInCollection(selectedListId, target)
                        itemActionTarget = null
                    }
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun MobileOfflineDownloadsView(
    downloads: List<OfflineDownloadItem>,
    liveProgress: Map<String, page.kelp.core.model.OfflineDownloadLiveProgress>,
    controller: KelpAppController,
    horizontalPad: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier
) {
    val s = LocalKelpStrings.current
    if (downloads.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 24.dp)
            ) {
                KelpIcon(icon = KelpIconType.DOWNLOAD, color = MobilePalette.TextMuted, size = 34.dp)
                Text(s.libraryEmptyDownloadsMobileTitle, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = s.libraryEmptyDownloadsMobileDesc,
                    color = MobilePalette.TextSecondary,
                    fontSize = 13.sp
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        itemsIndexed(downloads, key = { idx, item -> "off_${item.id}_$idx" }) { _, item ->
            val live = liveProgress[item.id]
            val fraction = live?.fraction ?: item.progressFraction
            val statusLabel = when (item.status) {
                OfflineDownloadStatus.COMPLETED -> s.offlineReadySize(item.sizeLabel)
                OfflineDownloadStatus.DOWNLOADING -> s.offlineDownloadingMobile(
                    (fraction * 100f).roundToInt(),
                    live?.speedLabel?.takeIf { it.isNotBlank() }
                )
                OfflineDownloadStatus.QUEUED -> s.offlineQueuedEllipsis
                OfflineDownloadStatus.RESOLVING -> s.offlineResolvingShort
                OfflineDownloadStatus.PAUSED -> s.offlinePausedPercent((fraction * 100f).roundToInt())
                OfflineDownloadStatus.FAILED -> item.errorMessage ?: s.offlineDownloadError
                OfflineDownloadStatus.NEEDS_STREAM_SELECTION -> s.offlineNeedsSourceShort
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
                    .clickable {
                        if (item.isCompleted) {
                            controller.playOfflineItemDirectly(item)
                        } else if (item.status == OfflineDownloadStatus.NEEDS_STREAM_SELECTION) {
                            controller.openStreamPickerForOfflineAssignment(item)
                        }
                    }
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    KelpAsyncImage(
                        url = item.localStillPath?.let { OfflineDownloadItem.toFileUri(it) }
                            ?: item.localBackdropPath?.let { OfflineDownloadItem.toFileUri(it) }
                            ?: item.localPosterPath?.let { OfflineDownloadItem.toFileUri(it) }
                            ?: item.remoteStillUrl
                            ?: item.remotePosterUrl,
                        contentDescription = item.displayTitle,
                        httpClient = controller.httpClient,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(92.dp)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(7.dp))
                            .background(MobilePalette.Surface)
                    )

                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = item.displayTitle,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = statusLabel,
                            color = MobilePalette.TextSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!item.isCompleted && fraction > 0f) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.16f),
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50))
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    when {
                        item.isCompleted -> {
                            MobilePrimaryButton(
                                text = s.playerPlay,
                                icon = KelpIconType.PLAY,
                                onClick = { controller.playOfflineItemDirectly(item) },
                                height = 36.dp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        item.isActive -> {
                            MobileSecondaryButton(
                                text = s.offlinePause,
                                icon = KelpIconType.PAUSE,
                                onClick = { controller.offlineManager.pauseDownload(item.id) },
                                height = 36.dp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        item.status == OfflineDownloadStatus.NEEDS_STREAM_SELECTION -> {
                            MobilePrimaryButton(
                                text = s.offlineSelectSource,
                                icon = KelpIconType.LINK,
                                onClick = { controller.openStreamPickerForOfflineAssignment(item) },
                                height = 36.dp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        else -> {
                            MobilePrimaryButton(
                                text = if (item.status == OfflineDownloadStatus.FAILED) s.commonRetry else s.commonContinue,
                                icon = KelpIconType.PLAY,
                                onClick = { controller.offlineManager.resumeDownload(item.id) },
                                height = 36.dp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    MobileSecondaryButton(
                        text = s.commonDelete,
                        icon = KelpIconType.TRASH,
                        onClick = { controller.offlineManager.cancelAndDeleteDownload(item.id) },
                        height = 36.dp
                    )
                }
            }
        }
    }
}

@Composable
private fun MobileLibraryEmptyState(message: String) {
    Box(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = message, color = MobilePalette.TextSecondary, fontSize = 14.sp)
    }
}

private fun applyMediaFilterAndSort(
    items: List<MediaSummary>,
    filter: MobileLibraryFilter,
    sort: MobileLibrarySort,
    query: String,
    offlineIds: Set<String>,
    watchedMovieIds: Set<Int>
): List<MediaSummary> {
    val q = query.trim().lowercase()
    val filtered = items.filter { item ->
        val matchesQ = q.isEmpty() || item.title.lowercase().contains(q)
        val matchesF = when (filter) {
            MobileLibraryFilter.ALL -> true
            MobileLibraryFilter.MOVIES -> item.type == MediaType.MOVIE
            MobileLibraryFilter.SERIES -> item.type == MediaType.SERIES
            MobileLibraryFilter.OFFLINE -> item.tmdbId?.let { "${item.type.name}_$it" in offlineIds } == true
            MobileLibraryFilter.WATCHED -> item.tmdbId != null && item.tmdbId in watchedMovieIds
            MobileLibraryFilter.UNWATCHED -> item.tmdbId == null || item.tmdbId !in watchedMovieIds
        }
        matchesQ && matchesF
    }.distinctBy { "${it.type.name}_${it.id}" }

    return when (sort) {
        MobileLibrarySort.RECENT -> filtered
        MobileLibrarySort.AZ -> filtered.sortedBy { it.title.lowercase() }
        MobileLibrarySort.YEAR -> filtered.sortedByDescending { it.year.toIntOrNull() ?: 0 }
        MobileLibrarySort.RATING -> filtered.sortedByDescending { it.voteAverage }
    }
}
