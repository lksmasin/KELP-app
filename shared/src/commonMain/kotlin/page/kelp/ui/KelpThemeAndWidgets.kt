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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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

// KELP "Cinema Dark" + Netflix-Inspired Color Palette
val CinemaBlack = Color(0xFF0A0A0D)
val CinemaSurface = Color(0xFF141418)
val CinemaSettingsPane = Color(0xFF101115)
val CinemaCard = Color(0xFF18181E)
val CinemaPrimaryWhite = Color(0xFFF5F5F7)
val CinemaRed = Color(0xFFE50914) // Netflix Crimson accent
val NetflixMatchGreen = Color(0xFF46D369) // Netflix % Match indicator
val CinemaTextPrimary = Color(0xFFFFFFFF)
val CinemaTextSecondary = Color(0xFFA3A3AD)
val CinemaBorderSubtle = Color(0x1FFFFFFF)

val KelpCinemaColorScheme = darkColorScheme(
    primary = CinemaPrimaryWhite,
    onPrimary = CinemaBlack,
    secondary = CinemaTextSecondary,
    onSecondary = CinemaBlack,
    tertiary = CinemaRed,
    background = CinemaBlack,
    surface = CinemaSurface,
    surfaceContainer = CinemaCard,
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
 * Outlined hardware/codec specification tag (Netflix TV style: `4K Ultra HD`, `HDR`, `Dolby Atmos`)
 */
@Composable
fun KelpSpecTag(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.36f), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            color = Color.White.copy(alpha = 0.88f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.4.sp
        )
    }
}

/**
 * Primary KELP/Netflix White Action Button (crisp vector icon + bold dark label, smooth D-pad focus scale)
 */
@Composable
fun KelpWhitePillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: KelpIconType? = null
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.05f else 1.0f,
        animationSpec = tween(durationMillis = 150)
    )

    Row(
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isFocused) Color.White else CinemaPrimaryWhite)
            .border(
                width = if (isFocused) 2.dp else 0.dp,
                color = if (isFocused) CinemaRed else Color.Transparent,
                shape = RoundedCornerShape(8.dp)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable { onClick() }
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (leadingIcon != null) {
            KelpIcon(
                icon = leadingIcon,
                color = CinemaBlack,
                size = 18.dp
            )
        }
        Text(
            text = text,
            color = CinemaBlack,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

/**
 * Secondary KELP/Netflix Translucent Surface Button with vector icon support and crisp focus ring
 */
@Composable
fun KelpSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: KelpIconType? = null,
    selected: Boolean = false,
    isDestructive: Boolean = false
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.04f else 1.0f,
        animationSpec = tween(durationMillis = 150)
    )
    val bgColor = when {
        isFocused && isDestructive -> CinemaRed.copy(alpha = 0.30f)
        isFocused -> Color.White.copy(alpha = 0.24f)
        selected -> Color.White.copy(alpha = 0.18f)
        else -> Color(0xFF26262E).copy(alpha = 0.78f)
    }
    val borderColor = when {
        isFocused && isDestructive -> CinemaRed
        isFocused -> Color.White.copy(alpha = 0.95f)
        selected -> Color.White.copy(alpha = 0.65f)
        else -> Color.White.copy(alpha = 0.14f)
    }
    val contentColor = if (isDestructive && isFocused) Color(0xFFFF8A80) else CinemaTextPrimary

    Row(
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .border(width = if (isFocused) 1.8.dp else 1.dp, color = borderColor, shape = RoundedCornerShape(8.dp))
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (leadingIcon != null) {
            KelpIcon(
                icon = leadingIcon,
                color = contentColor,
                size = 16.dp
            )
        }
        Text(
            text = text,
            color = contentColor,
            fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.SemiBold,
            fontSize = 14.sp
        )
    }
}

/**
 * Netflix-inspired Hero Billboard ported from `puvodni/lib/widgets/hero_header.dart`
 * Includes KELP series/film badge, Top 10 rank indicator, green `% Shoda` score, `4K Ultra HD` / `HDR` tags,
 * and vector icon action buttons.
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
            .height(420.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(CinemaSurface)
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(20.dp))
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
                                colors = listOf(Color(0xFF24171D), Color(0xFF12131A), CinemaBlack)
                            )
                        )
                )
            }
        )

        // Cinematic Netflix vignette gradients (Left-to-Right + Bottom-to-Top)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to CinemaBlack.copy(alpha = 0.96f),
                        0.50f to CinemaBlack.copy(alpha = 0.76f),
                        0.82f to CinemaBlack.copy(alpha = 0.22f),
                        1.0f to Color.Transparent
                    )
                )
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to CinemaBlack.copy(alpha = 0.25f),
                        0.55f to Color.Transparent,
                        1.0f to CinemaBlack.copy(alpha = 0.96f)
                    )
                )
        )

        // Left billboard content block
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.65f)
                .padding(start = 38.dp, bottom = 34.dp, end = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Netflix-style "K SERIÁL" / "K FILM" + Top 10 badge row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(CinemaRed)
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "TOP 10",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.6.sp
                    )
                }
                Text(
                    text = "#${safeIndex + 1} v žebříčku trendy dnes",
                    color = Color.White.copy(alpha = 0.90f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            // Title
            Text(
                text = current.title,
                color = Color.White,
                fontSize = 38.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = (-0.5).sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            // Netflix metadata row: Green % Match + Year + Specs (4K Ultra HD, HDR, Spatial Audio) + Genres
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val matchPercent = if (current.voteAverage > 0.0) {
                    (current.voteAverage * 10).toInt().coerceIn(75, 99)
                } else {
                    94
                }
                Text(
                    text = "$matchPercent% Shoda",
                    color = NetflixMatchGreen,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                if (current.year.isNotBlank()) {
                    Text(
                        text = current.year,
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                KelpSpecTag("4K Ultra HD")
                KelpSpecTag("HDR")
                if (current.genres.isNotEmpty()) {
                    Text(
                        text = current.genres.take(3).joinToString(" • "),
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            if (current.overview.isNotBlank()) {
                Text(
                    text = current.overview,
                    color = Color.White.copy(alpha = 0.82f),
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                KelpWhitePillButton(
                    text = "Přehrát",
                    leadingIcon = KelpIconType.PLAY,
                    onClick = { onPlayNow(current) }
                )
                KelpSecondaryButton(
                    text = "Více informací",
                    leadingIcon = KelpIconType.INFO,
                    onClick = { onOpenDetail(current) }
                )
            }
        }

        // Netflix-style horizontal bar indicators at bottom-right
        if (items.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 30.dp, bottom = 30.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.indices.forEach { idx ->
                    val active = idx == safeIndex
                    Box(
                        modifier = Modifier
                            .width(if (active) 24.dp else 10.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (active) CinemaRed else Color.White.copy(alpha = 0.32f))
                            .clickable { currentIndex = idx }
                    )
                }
            }
        }
    }
}

/**
 * PosterCard ported from `puvodni/lib/widgets/poster_card.dart` with Netflix-inspired polish:
 * Optional Top 10 rank badge, rating star vector icon, red progress bar, and crisp focus glow.
 */
@Composable
fun KelpPosterCard(
    media: MediaSummary,
    httpClient: HttpClient,
    onClick: () -> Unit,
    progress: Float? = null,
    badgeText: String? = null,
    rankNumber: Int? = null,
    cardWidth: Dp = 152.dp,
    cardHeight: Dp = 228.dp
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.06f else 1.0f,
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
                .clip(RoundedCornerShape(10.dp))
                .background(CinemaCard)
                .border(
                    width = if (isFocused) 2.5.dp else 1.dp,
                    color = if (isFocused) Color.White else Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(10.dp)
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
                                    listOf(Color(0xFF252630), Color(0xFF13141A))
                                )
                            )
                            .padding(14.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        KelpIcon(
                            icon = if (media.type == MediaType.SERIES) KelpIconType.SERIES else KelpIconType.MOVIE,
                            color = Color.White.copy(alpha = 0.45f),
                            size = 28.dp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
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

            // Optional Top 10 ribbon in top-left corner (Netflix style)
            if (rankNumber != null && rankNumber in 1..10) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .clip(RoundedCornerShape(bottomEnd = 8.dp))
                        .background(CinemaRed)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "#$rankNumber",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black
                    )
                }
            }

            if (!badgeText.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(CinemaBlack.copy(alpha = 0.85f))
                        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badgeText,
                        color = Color.White,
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
                color = if (isFocused) Color.White else Color.White.copy(alpha = 0.92f),
                fontWeight = if (isFocused) FontWeight.Bold else FontWeight.SemiBold,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (media.year.isNotBlank()) {
                    Text(
                        text = media.year,
                        color = CinemaTextSecondary,
                        fontSize = 11.sp
                    )
                }
                if (media.voteAverage > 0.0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        KelpIcon(
                            icon = KelpIconType.STAR,
                            color = Color(0xFFFFC107),
                            size = 11.dp
                        )
                        Text(
                            text = "${(media.voteAverage * 10).toInt() / 10.0}",
                            color = CinemaTextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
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
                .clip(RoundedCornerShape(10.dp))
                .background(CinemaCard)
                .border(
                    width = if (isFocused) 2.5.dp else 1.dp,
                    color = if (isFocused) Color.White else Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(10.dp)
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
                                    listOf(Color(0xFF232530), Color(0xFF14151C))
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
                            0.50f to Color.Transparent,
                            1.0f to CinemaBlack.copy(alpha = 0.85f)
                        )
                    )
            )

            // Play vector icon indicator in center on focus
            if (isFocused) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.94f))
                        .border(2.dp, CinemaRed, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    KelpIcon(
                        icon = KelpIconType.PLAY,
                        color = CinemaBlack,
                        size = 20.dp
                    )
                }
            }

            if (isNextEpisode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(CinemaRed)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "DALŠÍ EPIZODA",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.4.sp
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
    onSelectMedia: (MediaSummary) -> Unit,
    showRankBadges: Boolean = false
) {
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            modifier = Modifier.padding(horizontal = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(CinemaRed)
            )
            Text(
                text = title,
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            itemsIndexed(items, key = { _, item -> item.id }) { idx, media ->
                KelpPosterCard(
                    media = media,
                    httpClient = httpClient,
                    rankNumber = if (showRankBadges && idx < 10) idx + 1 else null,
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
        Row(
            modifier = Modifier.padding(horizontal = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(CinemaRed)
            )
            Text(
                text = title,
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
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
        Row(
            modifier = Modifier.padding(horizontal = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(CinemaRed)
            )
            Text(
                text = title,
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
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
            .background(Color(0xFF0E0E12))
            .border(width = 0.5.dp, color = Color.White.copy(alpha = 0.08f))
            .padding(horizontal = 32.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GuideKeyBadge(keyLabel = "D-PAD", actionLabel = "Navigace")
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
