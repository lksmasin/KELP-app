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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.ktor.client.HttpClient
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.model.MediaType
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
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvMediaDetailScreen(
    controller: KelpAppController
) {
    val detailState by controller.detailState.collectAsState()
    val currentDetail = detailState ?: return
    val summary = currentDetail.summary
    val isSeries = summary.type == MediaType.SERIES

    val watchlist by controller.watchlist.collectAsState()
    val watchedItems by controller.storage.watchedItems.collectAsState()

    val isInWatchlist = currentDetail.isInWatchlist || watchlist.any { it.id == summary.id }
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

    var currentStep by remember(summary.id) { mutableStateOf(DetailViewStep.OVERVIEW) }
    val backButtonFocusRequester = remember { FocusRequester() }
    val primaryActionFocusRequester = remember { FocusRequester() }

    val handleStepBack = {
        when (currentStep) {
            DetailViewStep.EPISODES -> currentStep = DetailViewStep.SEASONS
            DetailViewStep.SEASONS -> currentStep = DetailViewStep.OVERVIEW
            DetailViewStep.OVERVIEW -> controller.closeMediaDetail()
        }
    }

    // Intercept Back/Escape key when inside SEASONS or EPISODES so it steps back instead of closing the screen
    BackHandler(
        enabled = currentStep != DetailViewStep.OVERVIEW && !currentDetail.showStreamSelectDialog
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

        // Smooth dark gradients so text and controls remain crisp without container boxes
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
        ) {
            // Top-left Back Button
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
                            isInWatchlist = isInWatchlist,
                            movieProgress = movieProgress,
                            primaryActionFocusRequester = primaryActionFocusRequester,
                            backButtonFocusRequester = backButtonFocusRequester,
                            onPrimaryAction = {
                                if (isSeries) {
                                    currentStep = DetailViewStep.SEASONS
                                } else {
                                    controller.openStreamSelectModal()
                                }
                            },
                            onToggleWatchlist = {
                                controller.toggleWatchlist(summary)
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
                            firstItemFocusRequester = primaryActionFocusRequester,
                            backButtonFocusRequester = backButtonFocusRequester,
                            onSelectSeason = { seasonNum ->
                                controller.selectSeasonInDetail(seasonNum)
                            },
                            onSelectEpisode = { ep ->
                                controller.openStreamSelectModal(
                                    season = currentDetail.selectedSeason,
                                    episode = ep.episodeNumber
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Step 1: Overview — Clear Art logo, metadata tags, synopsis, and action buttons.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvDetailOverviewStep(
    currentDetail: ContentDetailViewState,
    httpClient: HttpClient,
    isSeries: Boolean,
    isInWatchlist: Boolean,
    movieProgress: WatchedItem?,
    primaryActionFocusRequester: FocusRequester,
    backButtonFocusRequester: FocusRequester,
    onPrimaryAction: () -> Unit,
    onToggleWatchlist: () -> Unit
) {
    val summary = currentDetail.summary
    val secondaryActionFocusRequester = remember { FocusRequester() }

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

    val tagsText = remember(currentDetail, isMovieWatched, movieResumeSec) {
        val base = buildDetailMetadataTags(currentDetail)
        val statusTag = when {
            !isSeries && movieResumeSec > 0 -> "Rozkoukáno"
            !isSeries && isMovieWatched -> "Zhlédnuto"
            else -> null
        }
        if (statusTag != null && base.isNotBlank()) {
            "$base  •  $statusTag"
        } else {
            statusTag ?: base
        }
    }

    val overviewText = remember(currentDetail) {
        currentDetail.movieDetail?.overview?.takeIf { it.isNotBlank() }
            ?: currentDetail.tvDetail?.overview?.takeIf { it.isNotBlank() }
            ?: summary.overview.ifBlank { "Popis není k dispozici." }
    }

    val primaryButtonLabel = when {
        isSeries -> "Výběr epizody"
        movieResumeSec > 0 -> "Pokračovat od ${formatResumeClock(movieResumeSec)}"
        isMovieWatched -> "Přehrát znovu"
        else -> "Přehrát film"
    }

    val primaryButtonIcon = if (isSeries) KelpIconType.SERIES else KelpIconType.PLAY

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .widthIn(max = 540.dp),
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

        // 2. Metadata Tags below Clear Art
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

        // 3. Synopsis / Popisek below tags
        Text(
            text = overviewText,
            color = Color.White.copy(alpha = 0.76f),
            fontSize = 14.sp,
            lineHeight = 20.sp,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(24.dp))

        // 4. Action Buttons below synopsis
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TvMonochromeActionButton(
                label = primaryButtonLabel,
                icon = primaryButtonIcon,
                onClick = onPrimaryAction,
                modifier = Modifier
                    .focusRequester(primaryActionFocusRequester)
                    .onPreviewKeyEvent { event ->
                        if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                        when (event.nativeKeyEvent.keyCode) {
                            KeyEvent.KEYCODE_DPAD_UP -> {
                                runCatching { backButtonFocusRequester.requestFocus() }
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_DOWN,
                            KeyEvent.KEYCODE_DPAD_LEFT -> true
                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                runCatching { secondaryActionFocusRequester.requestFocus() }
                                true
                            }
                            else -> false
                        }
                    }
            )

            TvMonochromeActionButton(
                label = if (isInWatchlist) "V knihovně" else "Uložit do knihovny",
                icon = if (isInWatchlist) KelpIconType.CHECK else KelpIconType.PLUS,
                onClick = onToggleWatchlist,
                modifier = Modifier
                    .focusRequester(secondaryActionFocusRequester)
                    .onPreviewKeyEvent { event ->
                        if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                        when (event.nativeKeyEvent.keyCode) {
                            KeyEvent.KEYCODE_DPAD_UP -> {
                                runCatching { backButtonFocusRequester.requestFocus() }
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                runCatching { primaryActionFocusRequester.requestFocus() }
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_DOWN,
                            KeyEvent.KEYCODE_DPAD_RIGHT -> true
                            else -> false
                        }
                    }
            )
        }
    }
}

/**
 * Step 2: Seasons List — Appears after pressing "Výběr epizody".
 * Clear Art, tags, and synopsis are hidden; displays a vertical list of seasons.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvDetailSeasonsStep(
    seriesTitle: String,
    seasons: List<TvSeason>,
    selectedSeasonNumber: Int,
    seasonProgressMap: Map<Int, List<WatchedItem>>,
    isLoading: Boolean,
    firstItemFocusRequester: FocusRequester,
    backButtonFocusRequester: FocusRequester,
    onSelectSeason: (TvSeason) -> Unit
) {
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
            .width(420.dp),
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
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 32.dp)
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
                    val trailingLabel = buildString {
                        if (statusPart != null) {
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
 * Step 3: Episodes List + Right Episode Preview.
 * Left column shows episodes of the selected season; right column displays the hovered/selected episode's
 * compact 16:9 still image (`310.dp × 174.dp`), metadata tags, synopsis, and play button underneath.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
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
    firstItemFocusRequester: FocusRequester,
    backButtonFocusRequester: FocusRequester,
    onSelectSeason: (Int) -> Unit,
    onSelectEpisode: (TvEpisode) -> Unit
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
        // Left Column: Vertical List of Episodes (+ quick season switcher pills for mouse users)
        Column(
            modifier = Modifier
                .width(430.dp)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "$seriesTitle  •  Série $seasonNumber",
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (seasons.size > 1) {
                androidx.compose.foundation.lazy.LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    itemsIndexed(seasons, key = { _, s -> "ep_s_pill_${s.seasonNumber}" }) { _, s ->
                        val isCurrentSeason = s.seasonNumber == seasonNumber
                        Surface(
                            onClick = {
                                if (!isCurrentSeason) {
                                    onSelectSeason(s.seasonNumber)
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
                                text = "Série ${s.seasonNumber}",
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
                        text = "Načítám díly...",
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
                        text = "Pro tuto sérii nebyly nalezeny žádné díly.",
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 14.sp
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 32.dp)
                ) {
                    itemsIndexed(episodes, key = { _, ep -> ep.episodeNumber }) { index, ep ->
                        val epProgress = episodeProgressMap[ep.episodeNumber]
                        val epResumeSec = if (epProgress?.status == WatchedStatus.IN_PROGRESS) {
                            epProgress.watchedDurationSeconds ?: 0
                        } else 0
                        val isInProgress = epResumeSec > 0
                        val isWatched = epProgress?.status == WatchedStatus.WATCHED
                        val epName = ep.name.ifBlank { "Epizoda ${ep.episodeNumber}" }
                        val epRuntime = ep.runtime ?: 0
                        val trailingInfo = buildString {
                            when {
                                isInProgress -> append("Rozkoukáno")
                                isWatched -> append("Zhlédnuto")
                            }
                            if (epRuntime > 0) {
                                if (isNotEmpty()) append(" • ")
                                append("${epRuntime}m")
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
                                        fontWeight = if (isInProgress) FontWeight.Bold else FontWeight.Normal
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

        // Right Column: Compact Episode Preview (310x174 16:9 Still Image + Metadata + Synopsis + Play Button)
        if (focusedEpisode != null) {
            val focusedProgress = episodeProgressMap[focusedEpisode.episodeNumber]
            val focusedResumeSec = if (focusedProgress?.status == WatchedStatus.IN_PROGRESS) {
                focusedProgress.watchedDurationSeconds ?: 0
            } else 0
            val focusedIsInProgress = focusedResumeSec > 0
            val focusedIsWatched = focusedProgress?.status == WatchedStatus.WATCHED
            val focusedProgressFraction = (focusedProgress?.progress?.toFloat() ?: 0f).coerceIn(0f, 1f)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 520.dp)
                    .fillMaxHeight()
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Compact Episode Still Image (310.dp × 174.dp, 16:9) + Progress bar if rozkoukáno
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

                // 2. Episode Metadata Tags
                val epCode = "S${seasonNumber.toString().padStart(2, '0')}E${focusedEpisode.episodeNumber.toString().padStart(2, '0')}"
                val focusedRuntime = focusedEpisode.runtime ?: 0
                val epMeta = buildList {
                    add(epCode)
                    when {
                        focusedIsInProgress -> add("Rozkoukáno (od ${formatResumeClock(focusedResumeSec)})")
                        focusedIsWatched -> add("Zhlédnuto")
                    }
                    if (focusedRuntime > 0) {
                        add("$focusedRuntime min")
                    }
                    val epYear = focusedEpisode.airDate?.take(4)?.takeIf { it.isNotBlank() }
                    if (epYear != null) {
                        add(epYear)
                    }
                    if (focusedEpisode.voteAverage > 0.0) {
                        add("Hodnocení ${(focusedEpisode.voteAverage * 10).roundToInt()} %")
                    }
                }.joinToString("  •  ")

                Text(
                    text = "${focusedEpisode.episodeNumber}. ${focusedEpisode.name.ifBlank { "Epizoda ${focusedEpisode.episodeNumber}" }}",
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

                // 3. Episode Synopsis / Popisek underneath
                Text(
                    text = focusedEpisode.overview.ifBlank { "Popis tohoto dílu není k dispozici." },
                    color = Color.White.copy(alpha = 0.82f),
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 500.dp)
                )

                Spacer(modifier = Modifier.height(4.dp))

                // 4. Direct Play Episode button for mouse convenience
                TvMonochromeActionButton(
                    label = if (focusedIsInProgress) {
                        "Pokračovat od ${formatResumeClock(focusedResumeSec)}"
                    } else {
                        "Přehrát díl $epCode"
                    },
                    icon = KelpIconType.PLAY,
                    onClick = { onSelectEpisode(focusedEpisode) }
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
 * High-contrast monochrome Stream Selection Dialog.
 * Clean white focus on dark background with both Mouse click/hover and Keyboard navigation.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvStreamPickerOverlay(
    controller: KelpAppController
) {
    val detailState by controller.detailState.collectAsState()
    val currentDetail = detailState ?: return
    val streamSearchState by controller.streamSearchState.collectAsState()
    val streams = streamSearchState?.streams ?: emptyList()
    val isLoading = streamSearchState == null || !streamSearchState!!.isFinished

    var activeFilter by remember { mutableStateOf(StreamFilterMode.ALL) }
    val filteredStreams = remember(streams, activeFilter) {
        streams.filter { s ->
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
    val streamItemRequesters = remember(filteredStreams.size) { List(filteredStreams.size) { FocusRequester() } }

    LaunchedEffect(filteredStreams.size, isLoading) {
        if (DesktopInputMode.isKeyboard) {
            delay(50)
            if (filteredStreams.isNotEmpty()) {
                runCatching { streamItemRequesters[0].requestFocus() }
            } else {
                runCatching { filterFocusRequesters[0].requestFocus() }
            }
        }
    }

    val episodeSubtitle = if (currentDetail.summary.type == MediaType.SERIES) {
        val sCode = currentDetail.selectedSeason.toString().padStart(2, '0')
        val eCode = currentDetail.selectedEpisode.toString().padStart(2, '0')
        "  •  S${sCode}E${eCode}"
    } else {
        ""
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
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .padding(horizontal = 40.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Header Row: Title + Status + Close Button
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
                        text = if (isLoading) {
                            "Prohledávám aktivní doplňky..."
                        } else {
                            "Vyberte stream k přehrání (${filteredStreams.size} zdrojů)"
                        },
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

            // 2. Filter Chips Row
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
            }

            // 3. Streams List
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
                        TvMonochromeStreamListItem(
                            stream = stream,
                            onClick = {
                                controller.startPlayback(
                                    summary = currentDetail.summary,
                                    stream = stream,
                                    season = currentDetail.selectedSeason,
                                    episode = currentDetail.selectedEpisode
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(streamItemRequesters[index])
                                .onPreviewKeyEvent { event ->
                                    if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (event.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                            if (index > 0) {
                                                runCatching { streamItemRequesters[index - 1].requestFocus() }
                                            } else {
                                                runCatching { filterFocusRequesters[activeFilter.ordinal].requestFocus() }
                                            }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            if (index < filteredStreams.lastIndex) {
                                                runCatching { streamItemRequesters[index + 1].requestFocus() }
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
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvMonochromeStreamListItem(
    stream: ResolvedStream,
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
        if (stream.sourceAddonName.isNotBlank()) add(stream.sourceAddonName)
    }.joinToString("  •  ")

    ListItem(
        selected = false,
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
                text = "Přehrát",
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
