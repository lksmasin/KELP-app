package page.kelp.mobile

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import kotlin.math.roundToInt

private enum class MobileSearchFilter {
    ALL,
    MOVIES,
    SERIES
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MobileSearchScreen(
    controller: KelpAppController,
    layoutClass: MobileLayoutClass,
    onOpenMedia: (MediaSummary) -> Unit
) {
    val s = LocalKelpStrings.current
    val searchState by controller.searchState.collectAsState()
    var query by rememberSaveable { mutableStateOf(searchState.query) }
    var filter by rememberSaveable { mutableStateOf(MobileSearchFilter.ALL) }

    LaunchedEffect(query) {
        if (query != searchState.query) {
            delay(280L)
            controller.executeSearch(query = query, isFileMode = false, commitHistory = false)
        }
    }

    val filteredResults = remember(searchState.mediaResults, filter) {
        val base = when (filter) {
            MobileSearchFilter.ALL -> searchState.mediaResults
            MobileSearchFilter.MOVIES -> searchState.mediaResults.filter { it.type == MediaType.MOVIE }
            MobileSearchFilter.SERIES -> searchState.mediaResults.filter { it.type == MediaType.SERIES }
        }
        base.distinctBy { "${it.type.name}_${it.id}" }
    }

    val horizontalPad = if (layoutClass == MobileLayoutClass.COMPACT) 16.dp else 24.dp

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MobilePalette.Background)
            .padding(horizontal = horizontalPad),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Native IME Search Input
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White.copy(alpha = 0.08f))
                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            KelpIcon(icon = KelpIconType.SEARCH, color = MobilePalette.TextSecondary, size = 18.dp)
            Box(modifier = Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(
                        text = s.searchPlaceholder,
                        color = MobilePalette.TextMuted,
                        fontSize = 15.sp
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    cursorBrush = SolidColor(Color.White),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            controller.executeSearch(query, isFileMode = false, commitHistory = true)
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (searchState.isSearching) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp)
                )
            } else if (query.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.12f))
                        .clickable {
                            query = ""
                            controller.executeSearch("", isFileMode = false, commitHistory = false)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    KelpIcon(icon = KelpIconType.CLOSE, color = Color.White, size = 13.dp)
                }
            }
        }

        // Category Filter Pills
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val movieCount = searchState.mediaResults.count { it.type == MediaType.MOVIE }
            val seriesCount = searchState.mediaResults.count { it.type == MediaType.SERIES }
            MobilePill(
                text = if (query.isNotBlank()) s.searchAllCount(searchState.mediaResults.size) else s.commonAll,
                selected = filter == MobileSearchFilter.ALL,
                onClick = { filter = MobileSearchFilter.ALL }
            )
            MobilePill(
                text = if (query.isNotBlank()) s.searchMoviesCount(movieCount) else s.mediaMovies,
                selected = filter == MobileSearchFilter.MOVIES,
                onClick = { filter = MobileSearchFilter.MOVIES }
            )
            MobilePill(
                text = if (query.isNotBlank()) s.searchSeriesCount(seriesCount) else s.mediaSeriesPlural,
                selected = filter == MobileSearchFilter.SERIES,
                onClick = { filter = MobileSearchFilter.SERIES }
            )
        }

        if (query.isBlank()) {
            // Recent Search History
            if (searchState.history.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s.searchRecentSearches,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = s.commonClear,
                        color = MobilePalette.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { controller.clearSearchHistory() }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    searchState.history.forEach { term ->
                        MobilePill(
                            text = term,
                            selected = false,
                            onClick = {
                                query = term
                                controller.executeSearch(term, isFileMode = false, commitHistory = true)
                            }
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        KelpIcon(icon = KelpIconType.SEARCH, color = MobilePalette.TextMuted, size = 32.dp)
                        Text(
                            text = s.searchEnterTitlePrompt,
                            color = MobilePalette.TextSecondary,
                            fontSize = 14.sp
                        )
                    }
                }
            }
        } else if (!searchState.isSearching && filteredResults.isEmpty()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = s.searchNoResultsForQuery(query),
                    color = MobilePalette.TextSecondary,
                    fontSize = 14.sp
                )
            }
        } else {
            val gridCells = if (layoutClass == MobileLayoutClass.COMPACT) {
                GridCells.Fixed(3)
            } else {
                GridCells.Adaptive(minSize = 132.dp)
            }
            LazyVerticalGrid(
                columns = gridCells,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                itemsIndexed(
                    items = filteredResults,
                    key = { idx, item -> "msearch_${item.type.name}_${item.id}_$idx" }
                ) { _, item ->
                    val badge = if (item.voteAverage > 0.0) {
                        s.ratingPercent((item.voteAverage * 10.0).roundToInt())
                    } else if (item.type == MediaType.SERIES) s.mediaSeriesBadge else s.mediaMovieBadge
                    MobilePosterCard(
                        summary = item,
                        httpClient = controller.httpClient,
                        topRightBadge = badge,
                        onClick = {
                            controller.recordSearchHistory(query)
                            onOpenMedia(item)
                        }
                    )
                }
            }
        }
    }
}
