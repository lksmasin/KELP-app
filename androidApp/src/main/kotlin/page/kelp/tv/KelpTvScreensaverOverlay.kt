package page.kelp.tv

import android.view.KeyEvent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.model.EpgProgram
import page.kelp.core.model.LiveChannel
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.OfflineDownloadItem
import page.kelp.core.model.TvEpisode
import page.kelp.core.platform.formatEpochClockHm
import page.kelp.core.player.PlayerState
import page.kelp.ui.ContentDetailViewState
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpAsyncImage
import page.kelp.ui.KelpBrandLogo
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import page.kelp.ui.KelpImageMemoryCache
import page.kelp.ui.ScreensaverEngine
import page.kelp.ui.ScreensaverSlide
import kotlin.math.roundToInt

/**
 * Activity-wide user-interaction and window-focus tracker for the Android TV menu screensaver.
 * Ensures that OS dialogs (keyboards, PIN gates, side sheets) automatically pause the menu timer
 * and reset it cleanly upon dismissal, and backgrounding the activity dismisses active screensavers.
 */
object TvScreensaverActivityTracker {
    private val _lastInteractionTick = MutableStateFlow(0L)
    val lastInteractionTick: StateFlow<Long> = _lastInteractionTick.asStateFlow()

    private val _hasActivityWindowFocus = MutableStateFlow(true)
    val hasActivityWindowFocus: StateFlow<Boolean> = _hasActivityWindowFocus.asStateFlow()

    private val _isActivityResumed = MutableStateFlow(true)
    val isActivityResumed: StateFlow<Boolean> = _isActivityResumed.asStateFlow()

    fun notifyInteraction() {
        _lastInteractionTick.value = _lastInteractionTick.value + 1L
    }

    fun onWindowFocusChanged(hasFocus: Boolean) {
        _hasActivityWindowFocus.value = hasFocus
        if (hasFocus) {
            notifyInteraction()
        }
    }

    fun onActivityResumed(resumed: Boolean) {
        _isActivityResumed.value = resumed
        if (resumed) {
            notifyInteraction()
        }
    }
}

/**
 * Full-screen Android TV Ambient Menu Screensaver running inside an isolated native OS `Dialog`
 * so D-pad focus never leaks to underlying menus and the first wake keypress is safely consumed.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvMenuScreensaverDialog(
    controller: KelpAppController,
    onDismiss: () -> Unit
) {
    val s = LocalKelpStrings.current
    val discoveryFeed by controller.discoveryFeed.collectAsState()
    val offlineDownloads by controller.offlineDownloads.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val settings by controller.appSettings.collectAsState()
    val nowEpochSeconds by controller.nowEpochSeconds.collectAsState()

    val slideIntervalMs = settings.screensaverSlideIntervalSeconds.coerceIn(5, 30) * 1_000L
    val showClock = settings.screensaverShowClock
    val showMediaInfo = settings.screensaverShowMediaInfo

    val slides = remember(
        discoveryFeed,
        offlineDownloads.size,
        activeProfile.id,
        activeProfile.isKids,
        activeProfile.kidsMaxAgeRating
    ) {
        ScreensaverEngine.buildSlides(
            feed = discoveryFeed,
            offlineDownloads = offlineDownloads,
            isKidsProfile = activeProfile.isKids,
            kidsMaxAgeRating = activeProfile.effectiveKidsMaxAgeRating,
            shuffle = true
        )
    }

    var currentIndex by remember(slides) { mutableIntStateOf(0) }
    var oledShiftStep by remember { mutableIntStateOf(0) }
    val clearLogosByKey = remember { mutableStateMapOf<String, String?>() }
    val openedAtMs = remember { System.currentTimeMillis() }
    val focusRequester = remember { FocusRequester() }

    fun dismissIfGraceElapsed() {
        if (System.currentTimeMillis() - openedAtMs >= 400L) {
            onDismiss()
        }
    }

    // Rotate slides every `slideIntervalMs` (default 8 seconds) and gently shift OLED corner overlays
    LaunchedEffect(slides, slideIntervalMs) {
        while (true) {
            delay(slideIntervalMs)
            oledShiftStep++
            if (slides.size > 1) {
                currentIndex = (currentIndex + 1) % slides.size
            }
        }
    }

    // Resolve Clear Art for current slide and pre-fetch next slide's backdrop + Clear Art for silky transitions
    LaunchedEffect(slides, currentIndex, showMediaInfo) {
        if (slides.isEmpty()) return@LaunchedEffect
        val current = slides[currentIndex % slides.size]
        suspend fun ensureSlideLogo(slide: ScreensaverSlide) {
            if (!showMediaInfo) return
            if (clearLogosByKey.containsKey(slide.compositeKey)) return
            val slideTmdbId = slide.tmdbId
            val existing = slide.localClearLogoUrl
                ?: slideTmdbId?.let { controller.tmdbClient.getCachedClearLogoUrl(slide.mediaType, it) }
            if (existing != null) {
                clearLogosByKey[slide.compositeKey] = existing
                KelpImageMemoryCache.getOrFetch(existing, controller.httpClient)
            } else if (slideTmdbId != null) {
                val fetched = runCatching {
                    controller.tmdbClient.fetchClearLogoUrl(slide.mediaType, slideTmdbId)
                }.getOrNull()
                clearLogosByKey[slide.compositeKey] = fetched
                if (fetched != null) {
                    KelpImageMemoryCache.getOrFetch(fetched, controller.httpClient)
                }
            } else {
                clearLogosByKey[slide.compositeKey] = null
            }
        }

        launch { ensureSlideLogo(current) }
        if (slides.size > 1) {
            val next = slides[(currentIndex + 1) % slides.size]
            launch {
                KelpImageMemoryCache.getOrFetch(next.backdropUrl, controller.httpClient)
                ensureSlideLogo(next)
            }
        }
    }

    val density = LocalDensity.current
    val shiftDp = ScreensaverEngine.computePixelShift(oledShiftStep, maxOffsetDp = if (slides.isEmpty()) 28 else 10)
    val animatedShiftPx by animateIntOffsetAsState(
        targetValue = with(density) {
            IntOffset(shiftDp.dxDp.dp.roundToPx(), shiftDp.dyDp.dp.roundToPx())
        },
        animationSpec = tween(durationMillis = 900),
        label = "tv_screensaver_pixel_shift"
    )

    Dialog(
        onDismissRequest = { dismissIfGraceElapsed() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            decorFitsSystemWindows = false
        )
    ) {
        LaunchedEffect(Unit) {
            delay(40L)
            runCatching { focusRequester.requestFocus() }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .focusRequester(focusRequester)
                .focusable()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { dismissIfGraceElapsed() }
                )
                .onPreviewKeyEvent { ev ->
                    if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                        dismissIfGraceElapsed()
                    }
                    // Consume both DOWN and UP so waking never triggers an accidental click underneath
                    true
                }
        ) {
            if (slides.isNotEmpty()) {
                val activeSlide = slides[currentIndex % slides.size]

                Crossfade(
                    targetState = activeSlide,
                    animationSpec = tween(durationMillis = 1000),
                    label = "tv_screensaver_backdrop_crossfade",
                    modifier = Modifier.fillMaxSize()
                ) { slide ->
                    val kenBurnsScale = remember(slide.compositeKey) { Animatable(1.0f) }
                    LaunchedEffect(slide.compositeKey, slideIntervalMs) {
                        kenBurnsScale.snapTo(1.0f)
                        kenBurnsScale.animateTo(
                            targetValue = 1.06f,
                            animationSpec = tween(
                                durationMillis = (slideIntervalMs + 1200L).toInt(),
                                easing = LinearEasing
                            )
                        )
                    }
                    KelpAsyncImage(
                        url = slide.backdropUrl,
                        contentDescription = slide.title,
                        httpClient = controller.httpClient,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = kenBurnsScale.value
                                scaleY = kenBurnsScale.value
                            }
                    )
                }

                // Cinematic OLED readability scrims (preserve crisp center image)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Black.copy(alpha = 0.50f),
                                0.24f to Color.Transparent,
                                0.56f to Color.Transparent,
                                0.80f to Color.Black.copy(alpha = 0.58f),
                                1.0f to Color.Black.copy(alpha = 0.90f)
                            )
                        )
                )
                if (showMediaInfo) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    0.0f to Color.Black.copy(alpha = 0.42f),
                                    0.48f to Color.Transparent,
                                    1.0f to Color.Transparent
                                )
                            )
                    )
                }

                // Top-right: Official KELP Brand Logo + optional monochrome wall clock
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset { animatedShiftPx }
                        .padding(top = 36.dp, end = 48.dp),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    KelpBrandLogo(
                        height = 30.dp,
                        alpha = 0.94f
                    )
                    if (showClock) {
                        Text(
                            text = formatEpochClockHm(nowEpochSeconds),
                            color = Color.White.copy(alpha = 0.88f),
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Light,
                            letterSpacing = 1.sp
                        )
                    }
                }

                // Bottom-left: Clear Art / title & single-line metadata (optional via Settings)
                if (showMediaInfo) {
                    Crossfade(
                        targetState = activeSlide,
                        animationSpec = tween(durationMillis = 750),
                        label = "tv_screensaver_info_crossfade",
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .offset { animatedShiftPx }
                            .padding(start = 52.dp, bottom = 44.dp, end = 52.dp)
                            .widthIn(max = 540.dp)
                    ) { slide ->
                        val clearLogo = clearLogosByKey[slide.compositeKey] ?: slide.localClearLogoUrl
                        val metaLine = remember(slide.compositeKey, s) {
                            ScreensaverEngine.buildSlideMetadataLine(slide, s)
                        }
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (!clearLogo.isNullOrBlank()) {
                                Box(
                                    modifier = Modifier
                                        .widthIn(max = 320.dp)
                                        .heightIn(max = 84.dp),
                                    contentAlignment = Alignment.BottomStart
                                ) {
                                    KelpAsyncImage(
                                        url = clearLogo,
                                        contentDescription = slide.title,
                                        httpClient = controller.httpClient,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize(),
                                        fallbackContent = {
                                            Text(
                                                text = slide.title,
                                                color = Color.White,
                                                fontSize = 32.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    )
                                }
                            } else {
                                Text(
                                    text = slide.title,
                                    color = Color.White,
                                    fontSize = 32.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (metaLine.isNotBlank()) {
                                Text(
                                    text = metaLine,
                                    color = Color.White.copy(alpha = 0.78f),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            } else {
                // Pure OLED fallback when completely offline with zero downloaded backdrops
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset { animatedShiftPx },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    KelpBrandLogo(
                        height = 42.dp,
                        alpha = 0.90f
                    )
                    if (showClock) {
                        Text(
                            text = formatEpochClockHm(nowEpochSeconds),
                            color = Color.White.copy(alpha = 0.80f),
                            fontSize = 44.sp,
                            fontWeight = FontWeight.Light,
                            letterSpacing = 2.sp
                        )
                    }
                }
            }
        }
    }
}

/**
 * Cinematic Android TV Pause Showcase shown when VOD playback stays paused and inactive:
 * hides the bottom OSD and displays the movie/series Clear Art, episode info, metadata, synopsis,
 * and subtle playback progress over a dimmed paused frame.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvVodPauseShowcaseOverlay(
    controller: KelpAppController,
    stream: ResolvedStream,
    playerState: PlayerState,
    selectedMedia: MediaSummary?,
    detail: ContentDetailViewState?,
    currentSeason: Int,
    currentEpisode: Int,
    currentEpisodeObj: TvEpisode?,
    showClock: Boolean,
    modifier: Modifier = Modifier
) {
    val s = LocalKelpStrings.current
    val nowEpochSeconds by controller.nowEpochSeconds.collectAsState()
    val isTvEpisode = selectedMedia?.type == MediaType.SERIES
    val mainTitle = selectedMedia?.title?.takeIf { it.isNotBlank() } ?: stream.title

    val matchingDetail = detail?.takeIf {
        selectedMedia == null || it.summary.id == selectedMedia.id
    }
    val offlineItem = remember(selectedMedia?.tmdbId, selectedMedia?.type, currentSeason, currentEpisode) {
        val tmdbId = selectedMedia?.tmdbId ?: return@remember null
        controller.getCompletedOfflineItem(
            mediaType = selectedMedia.type,
            tmdbId = tmdbId,
            seasonNumber = if (isTvEpisode) currentSeason else null,
            episodeNumber = if (isTvEpisode) currentEpisode else null
        )
    }

    var resolvedClearLogo by remember(selectedMedia?.id, matchingDetail?.clearLogoUrl, offlineItem?.localClearLogoPath) {
        val initial = matchingDetail?.clearLogoUrl?.takeIf { it.isNotBlank() }
            ?: offlineItem?.localClearLogoPath?.takeIf { it.isNotBlank() }?.let { OfflineDownloadItem.toFileUri(it) }
            ?: selectedMedia?.tmdbId?.let { controller.tmdbClient.getCachedClearLogoUrl(selectedMedia.type, it) }
        mutableStateOf(initial)
    }
    LaunchedEffect(selectedMedia?.id, selectedMedia?.tmdbId, resolvedClearLogo) {
        val media = selectedMedia
        val tmdbId = media?.tmdbId
        if (resolvedClearLogo == null && media != null && tmdbId != null) {
            val fetched = runCatching {
                controller.tmdbClient.fetchClearLogoUrl(media.type, tmdbId)
            }.getOrNull()
            if (!fetched.isNullOrBlank()) {
                resolvedClearLogo = fetched
            }
        }
    }

    var oledShiftStep by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            oledShiftStep++
        }
    }
    val density = LocalDensity.current
    val shiftDp = ScreensaverEngine.computePixelShift(oledShiftStep, maxOffsetDp = 8)
    val animatedShiftPx by animateIntOffsetAsState(
        targetValue = with(density) { IntOffset(shiftDp.dxDp.dp.roundToPx(), shiftDp.dyDp.dp.roundToPx()) },
        animationSpec = tween(durationMillis = 900),
        label = "tv_pause_pixel_shift"
    )

    val episodeSubtitle = remember(isTvEpisode, currentSeason, currentEpisode, currentEpisodeObj) {
        if (!isTvEpisode) null else {
            val epName = currentEpisodeObj?.name?.takeIf { it.isNotBlank() }
            if (epName != null) "S$currentSeason, E$currentEpisode  •  $epName" else "S$currentSeason, E$currentEpisode"
        }
    }
    val yearText = matchingDetail?.movieDetail?.releaseYear?.takeIf { it.isNotBlank() }
        ?: matchingDetail?.tvDetail?.firstAirYear?.takeIf { it.isNotBlank() }
        ?: selectedMedia?.year?.takeIf { it.isNotBlank() }
        ?: offlineItem?.year?.takeIf { it.isNotBlank() }
    val genresList = matchingDetail?.movieDetail?.genres?.takeIf { it.isNotEmpty() }
        ?: matchingDetail?.tvDetail?.genres?.takeIf { it.isNotEmpty() }
        ?: selectedMedia?.genres?.takeIf { it.isNotEmpty() }
        ?: offlineItem?.genres.orEmpty()
    val voteAverage = matchingDetail?.movieDetail?.voteAverage?.takeIf { it > 0.0 }
        ?: matchingDetail?.tvDetail?.voteAverage?.takeIf { it > 0.0 }
        ?: selectedMedia?.voteAverage?.takeIf { it > 0.0 }
        ?: offlineItem?.voteAverage
        ?: 0.0

    val metadataLine = remember(
        yearText,
        genresList,
        voteAverage,
        playerState.technicalSummaryLine,
        stream.resolution,
        stream.codecs,
        s
    ) {
        ScreensaverEngine.buildVodPauseMetadataLine(
            year = yearText,
            genres = genresList,
            voteAverage = voteAverage,
            technicalSummaryLine = playerState.technicalSummaryLine,
            streamResolution = stream.resolution,
            streamCodecs = stream.codecs,
            s = s
        )
    }

    val synopsis = remember(isTvEpisode, currentEpisodeObj, matchingDetail, selectedMedia, offlineItem) {
        if (isTvEpisode) {
            currentEpisodeObj?.overview?.trim()?.takeIf { it.isNotBlank() }
                ?: matchingDetail?.tvDetail?.overview?.trim()?.takeIf { it.isNotBlank() }
                ?: selectedMedia.overview.trim().takeIf { it.isNotBlank() }
                ?: offlineItem?.overview?.trim().orEmpty()
        } else {
            matchingDetail?.movieDetail?.overview?.trim()?.takeIf { it.isNotBlank() }
                ?: selectedMedia?.overview?.trim()?.takeIf { it.isNotBlank() }
                ?: offlineItem?.overview?.trim().orEmpty()
        }
    }

    val durationMs = playerState.durationMs.coerceAtLeast(0L)
    val positionMs = playerState.positionMs.coerceIn(0L, durationMs.coerceAtLeast(1L))
    val remainingMs = (durationMs - positionMs).coerceAtLeast(0L)
    val progressFraction = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val endClock = remember(nowEpochSeconds, remainingMs, playerState.playbackSpeed) {
        ScreensaverEngine.computeEstimatedEndClock(nowEpochSeconds, remainingMs, playerState.playbackSpeed)
    }
    val timingLine = remember(positionMs, durationMs, remainingMs, endClock, s) {
        buildList {
            if (durationMs > 0L) {
                add("${ScreensaverEngine.formatPlayerClockMs(positionMs)} / ${ScreensaverEngine.formatPlayerClockMs(durationMs)}")
                add(s.screensaverRemainingTime(ScreensaverEngine.formatRemainingDuration(remainingMs, s)))
                if (endClock != null) {
                    add(s.screensaverEndsAt(endClock))
                }
            }
        }.joinToString("  •  ")
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Dual cinematic scrim over the paused frame (matches Detail screen visual language)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to Color.Black.copy(alpha = 0.92f),
                        0.52f to Color.Black.copy(alpha = 0.72f),
                        1.0f to Color.Black.copy(alpha = 0.36f)
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.52f),
                        0.40f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.88f)
                    )
                )
        )

        // Top-right: subtle KELP branding + wall clock
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset { animatedShiftPx }
                .padding(top = 34.dp, end = 52.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            KelpBrandLogo(
                height = 22.dp,
                alpha = 0.78f
            )
            if (showClock) {
                Text(
                    text = formatEpochClockHm(nowEpochSeconds),
                    color = Color.White.copy(alpha = 0.80f),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = 0.8.sp
                )
            }
        }

        // Left-aligned cinematic details block
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset { animatedShiftPx }
                .padding(horizontal = 56.dp, vertical = 44.dp)
                .widthIn(max = 620.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                KelpIcon(
                    icon = KelpIconType.PAUSE,
                    color = Color.White.copy(alpha = 0.68f),
                    size = 12.dp
                )
                Text(
                    text = s.screensaverPausedBadge,
                    color = Color.White.copy(alpha = 0.68f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.6.sp
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (!resolvedClearLogo.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .widthIn(max = 360.dp)
                        .heightIn(max = 104.dp),
                    contentAlignment = Alignment.BottomStart
                ) {
                    KelpAsyncImage(
                        url = resolvedClearLogo,
                        contentDescription = mainTitle,
                        httpClient = controller.httpClient,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                        fallbackContent = {
                            Text(
                                text = mainTitle,
                                color = Color.White,
                                fontSize = 36.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            } else {
                Text(
                    text = mainTitle,
                    color = Color.White,
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!episodeSubtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = episodeSubtitle,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (metadataLine.isNotBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = metadataLine,
                    color = Color.White.copy(alpha = 0.84f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (synopsis.isNotBlank()) {
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = synopsis,
                    color = Color.White.copy(alpha = 0.76f),
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 560.dp)
                )
            }

            if (durationMs > 0L) {
                Spacer(modifier = Modifier.height(24.dp))
                Box(
                    modifier = Modifier
                        .widthIn(max = 460.dp)
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.20f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progressFraction)
                            .background(Color.White)
                    )
                }
                if (timingLine.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = timingLine,
                        color = Color.White.copy(alpha = 0.70f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Minimalist Android TV Pause Showcase for Live TV DVR / Timeshift / Archive playback.
 * Displays channel branding, paused/archive status, current EPG program details, synopsis, and next up.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvLivePauseShowcaseOverlay(
    controller: KelpAppController,
    channel: LiveChannel,
    isCatchup: Boolean,
    canSeek: Boolean,
    currentProgram: EpgProgram?,
    nextProgram: EpgProgram?,
    playerState: PlayerState,
    showClock: Boolean,
    modifier: Modifier = Modifier
) {
    val s = LocalKelpStrings.current
    val nowEpochSeconds by controller.nowEpochSeconds.collectAsState()

    var oledShiftStep by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            oledShiftStep++
        }
    }
    val density = LocalDensity.current
    val shiftDp = ScreensaverEngine.computePixelShift(oledShiftStep, maxOffsetDp = 8)
    val animatedShiftPx by animateIntOffsetAsState(
        targetValue = with(density) { IntOffset(shiftDp.dxDp.dp.roundToPx(), shiftDp.dyDp.dp.roundToPx()) },
        animationSpec = tween(durationMillis = 900),
        label = "tv_live_pause_pixel_shift"
    )

    val eyebrowText = remember(isCatchup, channel.channelNumber, s) {
        buildList {
            add(s.screensaverPausedBadge)
            if (isCatchup) add(s.liveTvArchiveBadge)
            val chNum = channel.channelNumber
            if (chNum != null && chNum > 0) add("#$chNum")
        }.joinToString("  •  ")
    }

    val programTimeRange = remember(currentProgram) {
        currentProgram?.let {
            "${formatEpochClockHm(it.startEpochSeconds)} – ${formatEpochClockHm(it.stopEpochSeconds)}"
        }.orEmpty()
    }

    val progressFraction = remember(canSeek, playerState.positionMs, playerState.durationMs, currentProgram, nowEpochSeconds) {
        if (canSeek && playerState.durationMs > 0L) {
            (playerState.positionMs.toFloat() / playerState.durationMs.toFloat()).coerceIn(0f, 1f)
        } else if (currentProgram != null) {
            val total = (currentProgram.stopEpochSeconds - currentProgram.startEpochSeconds).coerceAtLeast(1L)
            ((nowEpochSeconds - currentProgram.startEpochSeconds).toFloat() / total.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to Color.Black.copy(alpha = 0.92f),
                        0.52f to Color.Black.copy(alpha = 0.72f),
                        1.0f to Color.Black.copy(alpha = 0.36f)
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.52f),
                        0.40f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.88f)
                    )
                )
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset { animatedShiftPx }
                .padding(top = 34.dp, end = 52.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            KelpBrandLogo(
                height = 22.dp,
                alpha = 0.78f
            )
            if (showClock) {
                Text(
                    text = formatEpochClockHm(nowEpochSeconds),
                    color = Color.White.copy(alpha = 0.80f),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = 0.8.sp
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset { animatedShiftPx }
                .padding(horizontal = 56.dp, vertical = 44.dp)
                .widthIn(max = 620.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                KelpIcon(
                    icon = KelpIconType.PAUSE,
                    color = Color.White.copy(alpha = 0.68f),
                    size = 12.dp
                )
                Text(
                    text = eyebrowText,
                    color = Color.White.copy(alpha = 0.68f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.5.sp
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF161616))
                        .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (!channel.logo.isNullOrBlank()) {
                        KelpAsyncImage(
                            url = channel.logo,
                            contentDescription = channel.name,
                            httpClient = controller.httpClient,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(7.dp),
                            fallbackContent = {
                                Text(
                                    text = channel.name.take(3).uppercase(),
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        )
                    } else {
                        Text(
                            text = channel.name.take(3).uppercase(),
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = channel.name,
                        color = Color.White,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (playerState.technicalSummaryLine.isNotBlank()) {
                        Text(
                            text = playerState.technicalSummaryLine,
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (currentProgram != null) {
                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = currentProgram.title,
                    color = Color.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (programTimeRange.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = programTimeRange,
                        color = Color.White.copy(alpha = 0.80f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                val progDesc = currentProgram.description?.trim().orEmpty()
                if (progDesc.isNotBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = progDesc,
                        color = Color.White.copy(alpha = 0.76f),
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 560.dp)
                    )
                }
            }

            if (progressFraction > 0f) {
                Spacer(modifier = Modifier.height(20.dp))
                Box(
                    modifier = Modifier
                        .widthIn(max = 460.dp)
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.20f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progressFraction)
                            .background(Color.White)
                    )
                }
            }

            if (nextProgram != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = s.liveTvNextUpLine(formatEpochClockHm(nextProgram.startEpochSeconds), nextProgram.title),
                    color = Color.White.copy(alpha = 0.68f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
