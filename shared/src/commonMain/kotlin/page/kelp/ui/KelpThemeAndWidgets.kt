package page.kelp.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.UpNextItem
import page.kelp.core.platform.decodeImageBitmapOrNull

// Original KELP "Cinema Dark" Color Palette (from puvodni/lib/main.dart)
val CinemaBlack = Color(0xFF0D0D0F)
val CinemaSurface = Color(0xFF1A1A1C)
val CinemaSettingsPane = Color(0xFF151619)
val CinemaCard = Color(0xFF1A1A1C)
val CinemaPrimaryWhite = Color(0xFFE5E5E5)
val CinemaRed = Color(0xFFE50914) // Tertiary accent (progress bars, intro glow, LIVE indicator)
val CinemaTextPrimary = Color(0xFFFFFFFF)
val CinemaTextSecondary = Color(0xFFAAAAAA)
val CinemaBorderSubtle = Color(0x1FFFFFFF)

val KelpCinemaColorScheme = darkColorScheme(
    primary = CinemaPrimaryWhite,
    onPrimary = CinemaBlack,
    secondary = CinemaTextSecondary,
    onSecondary = CinemaBlack,
    tertiary = CinemaRed,
    background = CinemaBlack,
    surface = CinemaSurface,
    surfaceContainer = CinemaSurface,
    onBackground = CinemaTextPrimary,
    onSurface = CinemaTextPrimary
)

object KelpImageMemoryCache {
    private val cache = object : LinkedHashMap<String, ImageBitmap>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean {
            return size > 180
        }
    }

    @Synchronized
    fun get(url: String): ImageBitmap? = cache[url]

    @Synchronized
    fun put(url: String, bitmap: ImageBitmap) {
        cache[url] = bitmap
    }

    @Synchronized
    fun clear() {
        cache.clear()
    }
}

@Composable
fun KelpAsyncImage(
    url: String?,
    contentDescription: String?,
    httpClient: HttpClient,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    fallbackContent: @Composable () -> Unit = {}
) {
    var bitmap by remember(url) {
        mutableStateOf(url?.let { KelpImageMemoryCache.get(it) })
    }

    LaunchedEffect(url) {
        if (!url.isNullOrBlank() && bitmap == null) {
            val loaded = withContext(Dispatchers.Default) {
                runCatching {
                    val response = httpClient.get(url)
                    if (response.status.isSuccess()) {
                        val bytes = response.readRawBytes()
                        decodeImageBitmapOrNull(bytes)
                    } else null
                }.getOrNull()
            }
            if (loaded != null) {
                KelpImageMemoryCache.put(url, loaded)
                bitmap = loaded
            }
        }
    }

    val currentBitmap = bitmap
    if (currentBitmap != null) {
        Image(
            bitmap = currentBitmap,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier
        )
    } else {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            fallbackContent()
        }
    }
}

/**
 * Primary KELP White Pill Button (white fill `#FFFFFF`, dark text `#0D0D0F`, scale on focus)
 */
@Composable
fun KelpWhitePillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingSymbol: String? = null
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.05f else 1.0f,
        animationSpec = tween(durationMillis = 150)
    )

    Row(
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(30.dp))
            .background(if (isFocused) Color.White else CinemaPrimaryWhite)
            .border(
                width = if (isFocused) 2.dp else 0.dp,
                color = if (isFocused) Color.White else Color.Transparent,
                shape = RoundedCornerShape(30.dp)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable { onClick() }
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (leadingSymbol != null) {
            Text(
                text = leadingSymbol,
                color = CinemaBlack,
                fontSize = 15.sp,
                fontWeight = FontWeight.Black
            )
        }
        Text(
            text = text,
            color = CinemaBlack,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/**
 * Secondary KELP Surface/Ghost Button with white focus border (`Colors.white.withOpacity(0.92)`)
 */
@Composable
fun KelpSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    isDestructive: Boolean = false
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.04f else 1.0f,
        animationSpec = tween(durationMillis = 150)
    )
    val bgColor = when {
        isFocused && isDestructive -> CinemaRed.copy(alpha = 0.28f)
        isFocused -> Color.White.copy(alpha = 0.18f)
        selected -> Color.White.copy(alpha = 0.14f)
        else -> CinemaSurface
    }
    val borderColor = when {
        isFocused && isDestructive -> CinemaRed
        isFocused -> Color.White.copy(alpha = 0.92f)
        selected -> Color.White.copy(alpha = 0.55f)
        else -> Color.White.copy(alpha = 0.12f)
    }

    Box(
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(24.dp))
            .background(bgColor)
            .border(width = if (isFocused) 1.6.dp else 1.dp, color = borderColor, shape = RoundedCornerShape(24.dp))
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (isDestructive && isFocused) Color(0xFFFF8A80) else CinemaTextPrimary,
            fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Medium,
            fontSize = 14.sp
        )
    }
}

/**
 * HeroHeader ported from `puvodni/lib/widgets/hero_header.dart`
 */
@Composable
fun KelpHeroHeader(
    items: List<MediaSummary>,
    httpClient: HttpClient,
    onPlayNow: (MediaSummary) -> Unit,
    onOpenDetail: (MediaSummary) -> Unit
) {
    if (items.isEmpty()) return
    var currentIndex by remember { mutableStateOf(0) }
    val safeIndex = currentIndex.coerceIn(0, items.lastIndex)
    val current = items[safeIndex]

    LaunchedEffect(items.size) {
        while (items.size > 1) {
            delay(9000L)
            currentIndex = (currentIndex + 1) % items.size
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp)
            .height(390.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(CinemaSurface)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(22.dp))
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    when (event.key) {
                        Key.DirectionLeft -> {
                            currentIndex = if (safeIndex - 1 < 0) items.lastIndex else safeIndex - 1
                            true
                        }
                        Key.DirectionRight -> {
                            currentIndex = (safeIndex + 1) % items.size
                            true
                        }
                        else -> false
                    }
                } else false
            }
    ) {
        // Backdrop image
        KelpAsyncImage(
            url = current.backdropUrl ?: current.posterUrl,
            contentDescription = current.title,
            httpClient = httpClient,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            fallbackContent = {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(Color(0xFF1F2229), Color(0xFF121318), CinemaBlack)
                            )
                        )
                )
            }
        )

        // Left-to-right dark gradient (matching hero_header.dart)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to CinemaBlack.copy(alpha = 0.94f),
                        0.55f to CinemaBlack.copy(alpha = 0.68f),
                        1.0f to Color.Transparent
                    )
                )
        )

        // Bottom-to-top dark gradient
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.6f to CinemaBlack.copy(alpha = 0.35f),
                        1.0f to CinemaBlack.copy(alpha = 0.92f)
                    )
                )
        )

        // Left content block
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.65f)
                .padding(start = 36.dp, bottom = 34.dp, end = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Metadata line: genres • year • ★ rating
            val metaParts = buildList {
                if (current.genres.isNotEmpty()) add(current.genres.take(3).joinToString(" / "))
                if (current.year.isNotBlank()) add(current.year)
                if (current.voteAverage > 0.0) add("★ ${(current.voteAverage * 10).toInt() / 10.0}")
            }
            Text(
                text = metaParts.joinToString("  •  "),
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp
            )

            Text(
                text = current.title,
                color = Color.White,
                fontSize = 36.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (current.overview.isNotBlank()) {
                Text(
                    text = current.overview,
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                KelpWhitePillButton(
                    text = "Přehrát nyní",
                    leadingSymbol = "▶",
                    onClick = { onPlayNow(current) }
                )
                KelpSecondaryButton(
                    text = "ⓘ Více informací",
                    onClick = { onOpenDetail(current) }
                )
            }
        }

        // Carousel indicator dots & arrows at bottom-right
        if (items.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 28.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.indices.forEach { idx ->
                    val active = idx == safeIndex
                    Box(
                        modifier = Modifier
                            .width(if (active) 22.dp else 8.dp)
                            .height(8.dp)
                            .clip(CircleShape)
                            .background(if (active) Color.White else Color.White.copy(alpha = 0.3f))
                            .clickable { currentIndex = idx }
                    )
                }
            }
        }
    }
}

/**
 * PosterCard ported from `puvodni/lib/widgets/poster_card.dart`
 * Poster image on top + title and year/rating below the card, white focus ring & scale.
 */
@Composable
fun KelpPosterCard(
    media: MediaSummary,
    httpClient: HttpClient,
    onClick: () -> Unit,
    progress: Float? = null,
    badgeText: String? = null,
    cardWidth: Dp = 148.dp,
    cardHeight: Dp = 222.dp
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.05f else 1.0f,
        animationSpec = tween(durationMillis = 150)
    )

    Column(
        modifier = Modifier
            .width(cardWidth)
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable { onClick() },
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .width(cardWidth)
                .height(cardHeight)
                .clip(RoundedCornerShape(14.dp))
                .background(CinemaSurface)
                .border(
                    width = if (isFocused) 2.dp else 1.dp,
                    color = if (isFocused) Color.White.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(14.dp)
                )
        ) {
            KelpAsyncImage(
                url = media.posterUrl,
                contentDescription = media.title,
                httpClient = httpClient,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                fallbackContent = {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xFF23252E), Color(0xFF15161B))
                                )
                            )
                            .padding(12.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (media.type == MediaType.SERIES) "TV" else "FILM",
                            color = Color.White.copy(alpha = 0.45f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = media.title,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            )

            if (!badgeText.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badgeText,
                        color = CinemaBlack,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            if (progress != null && progress > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color.White.copy(alpha = 0.24f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.coerceIn(0.05f, 1f))
                            .height(4.dp)
                            .background(CinemaRed)
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = media.title,
                color = if (isFocused) Color.White else Color.White.copy(alpha = 0.9f),
                fontWeight = if (isFocused) FontWeight.Bold else FontWeight.SemiBold,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val sub = buildString {
                if (media.year.isNotBlank()) append(media.year)
                if (media.voteAverage > 0.0) {
                    if (isNotEmpty()) append(" • ")
                    append("★ ${(media.voteAverage * 10).toInt() / 10.0}")
                }
            }
            if (sub.isNotBlank()) {
                Text(
                    text = sub,
                    color = CinemaTextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * WideCard ported from `puvodni/lib/widgets/wide_card.dart`
 * 16:9 landscape card (280x158) used for "Pokračovat ve sledování" (Up Next), History, and Recommendations.
 */
@Composable
fun KelpWideCard(
    title: String,
    subtitle: String,
    imageUrl: String?,
    httpClient: HttpClient,
    onClick: () -> Unit,
    progress: Float? = null,
    isNextEpisode: Boolean = false,
    cardWidth: Dp = 280.dp,
    cardHeight: Dp = 158.dp
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.04f else 1.0f,
        animationSpec = tween(durationMillis = 150)
    )

    Column(
        modifier = Modifier
            .width(cardWidth)
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable { onClick() },
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .width(cardWidth)
                .height(cardHeight)
                .clip(RoundedCornerShape(14.dp))
                .background(CinemaSurface)
                .border(
                    width = if (isFocused) 2.dp else 1.dp,
                    color = if (isFocused) Color.White.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(14.dp)
                )
        ) {
            KelpAsyncImage(
                url = imageUrl,
                contentDescription = title,
                httpClient = httpClient,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                fallbackContent = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF22242C), Color(0xFF14151A))
                                )
                            )
                            .padding(16.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = title,
                            color = Color.White.copy(alpha = 0.85f),
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            )

            // Bottom gradient overlay
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.55f to Color.Transparent,
                            1.0f to CinemaBlack.copy(alpha = 0.78f)
                        )
                    )
            )

            // Play icon indicator in center on focus
            if (isFocused) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.92f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("▶", color = CinemaBlack, fontSize = 16.sp, fontWeight = FontWeight.Black)
                }
            }

            if (isNextEpisode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "Další epizoda",
                        color = CinemaBlack,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (progress != null && progress > 0f && !isNextEpisode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color.White.copy(alpha = 0.24f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.coerceIn(0.05f, 1f))
                            .height(4.dp)
                            .background(CinemaRed)
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = if (isFocused) Color.White else Color.White.copy(alpha = 0.92f),
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = CinemaTextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun KelpPosterSectionRow(
    title: String,
    items: List<MediaSummary>,
    httpClient: HttpClient,
    onSelectMedia: (MediaSummary) -> Unit
) {
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 32.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(items, key = { it.id }) { media ->
                KelpPosterCard(
                    media = media,
                    httpClient = httpClient,
                    onClick = { onSelectMedia(media) }
                )
            }
        }
    }
}

@Composable
fun KelpWideSectionRow(
    title: String,
    items: List<MediaSummary>,
    httpClient: HttpClient,
    onSelectMedia: (MediaSummary) -> Unit
) {
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 32.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(items, key = { it.id }) { media ->
                KelpWideCard(
                    title = media.title,
                    subtitle = listOfNotNull(
                        media.year.takeIf { it.isNotBlank() },
                        media.genres.firstOrNull()
                    ).joinToString(" • "),
                    imageUrl = media.backdropUrl ?: media.posterUrl,
                    httpClient = httpClient,
                    onClick = { onSelectMedia(media) }
                )
            }
        }
    }
}

@Composable
fun KelpUpNextSectionRow(
    title: String,
    items: List<UpNextItem>,
    httpClient: HttpClient,
    onSelectUpNext: (UpNextItem) -> Unit
) {
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 32.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(items, key = { it.id }) { item ->
                KelpWideCard(
                    title = item.title,
                    subtitle = item.subtitle,
                    imageUrl = item.backdropUrl ?: item.posterUrl,
                    httpClient = httpClient,
                    progress = item.progress.toFloat(),
                    isNextEpisode = item.isNextEpisode,
                    onClick = { onSelectUpNext(item) }
                )
            }
        }
    }
}

/**
 * Bottom Desktop/TV Guide Bar ported from `_DesktopGuideBar` in `puvodni/lib/screens/home_screen.dart`
 */
@Composable
fun KelpBottomGuideBar(
    extraHint: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF111215))
            .border(width = 0.5.dp, color = Color.White.copy(alpha = 0.07f))
            .padding(horizontal = 32.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GuideKeyBadge(keyLabel = "↑↓←→", actionLabel = "Navigace")
            GuideKeyBadge(keyLabel = "Enter / OK", actionLabel = "Potvrdit")
            GuideKeyBadge(keyLabel = "Back / Esc", actionLabel = "Zpět")
        }
        if (!extraHint.isNullOrBlank()) {
            Text(
                text = extraHint,
                color = Color.White.copy(alpha = 0.45f),
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun GuideKeyBadge(keyLabel: String, actionLabel: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(Color.White.copy(alpha = 0.1f))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(
                text = keyLabel,
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Text(
            text = actionLabel,
            color = Color.White.copy(alpha = 0.5f),
            fontSize = 11.sp
        )
    }
}
