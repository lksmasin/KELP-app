package page.kelp.ui

import kotlin.math.roundToInt
import kotlin.random.Random
import page.kelp.core.i18n.KelpStrings
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.OfflineDownloadItem
import page.kelp.core.network.TmdbApiClient
import page.kelp.core.platform.formatEpochClockHm

/**
 * Immutable slide model for the full-screen ambient menu screensaver (Android TV & Desktop).
 */
data class ScreensaverSlide(
    val compositeKey: String,
    val id: String,
    val tmdbId: Int?,
    val mediaType: MediaType,
    val title: String,
    val year: String,
    val genres: List<String>,
    val voteAverage: Double,
    val backdropUrl: String,
    val localClearLogoUrl: String? = null
)

/**
 * Deterministic dp offset used for OLED burn-in protection (gentle pixel shift).
 */
data class PixelShiftOffset(
    val dxDp: Int,
    val dyDp: Int
)

/**
 * Pure, deterministic shared logic for KELP's ambient menu screensaver and player pause showcase.
 * Strictly platform-neutral so both Android TV (`:androidApp`) and Desktop (`:desktopApp`) behave
 * identically while staying 100% unit-testable in `:shared:jvmTest`.
 */
object ScreensaverEngine {
    const val DEFAULT_MENU_IDLE_MINUTES: Int = 3
    const val DEFAULT_SLIDE_INTERVAL_SECONDS: Int = 8
    const val DEFAULT_PLAYER_PAUSE_SECONDS: Int = 15
    const val MOUSE_WAKE_THRESHOLD_PX: Float = 8f
    const val LONG_PAUSE_ESCALATION_FLOOR_SECONDS: Int = 300

    private val PIXEL_SHIFT_PATTERN: List<Pair<Float, Float>> = listOf(
        0.0f to 0.0f,
        0.7f to -0.5f,
        1.0f to 0.4f,
        0.4f to 1.0f,
        -0.5f to 0.8f,
        -1.0f to 0.1f,
        -0.7f to -0.7f,
        0.1f to -1.0f
    )

    /**
     * Builds a deduplicated, kids-safe list of full-screen 16:9 backdrop slides from the active
     * [DiscoveryFeedState], falling back to locally downloaded offline titles when offline.
     */
    fun buildSlides(
        feed: DiscoveryFeedState,
        offlineDownloads: List<OfflineDownloadItem> = emptyList(),
        isKidsProfile: Boolean = false,
        kidsMaxAgeRating: Int = 12,
        shuffle: Boolean = true,
        random: Random = Random.Default
    ): List<ScreensaverSlide> {
        val localLogoByKey = LinkedHashMap<String, String>()
        val completedOffline = offlineDownloads.filter { it.isCompleted }
        for (item in completedOffline) {
            val logoPath = item.localClearLogoPath?.takeIf { it.isNotBlank() } ?: continue
            val key = "${item.mediaType.name}_tmdb:${item.tmdbId}"
            localLogoByKey.putIfAbsent(key, OfflineDownloadItem.toFileUri(logoPath))
        }

        val seenKeys = LinkedHashSet<String>()
        val feedPool: List<MediaSummary> = buildList {
            addAll(feed.trending)
            addAll(feed.heroItems)
            addAll(feed.popularMovies)
            addAll(feed.popularTv)
            addAll(feed.topRatedMovies)
            addAll(feed.topRatedTv)
            addAll(feed.nowPlayingMovies)
            addAll(feed.onTheAirTv)
            addAll(feed.recommended)
            addAll(feed.newlyAddedFromCatalogs)
        }

        val slides = mutableListOf<ScreensaverSlide>()
        for (summary in feedPool) {
            val backdrop = summary.backdropUrl?.trim().takeIf { !it.isNullOrBlank() } ?: continue
            if (isKidsProfile && !TmdbApiClient.isKidsAppropriate(summary, kidsMaxAgeRating)) {
                continue
            }
            val compositeKey = "${summary.type.name}_${summary.id}"
            if (!seenKeys.add(compositeKey)) continue
            val localLogo = summary.tmdbId?.let { localLogoByKey["${summary.type.name}_tmdb:$it"] }
            slides.add(
                ScreensaverSlide(
                    compositeKey = compositeKey,
                    id = summary.id,
                    tmdbId = summary.tmdbId,
                    mediaType = summary.type,
                    title = summary.title,
                    year = summary.year,
                    genres = summary.genres,
                    voteAverage = summary.voteAverage,
                    backdropUrl = backdrop,
                    localClearLogoUrl = localLogo
                )
            )
        }

        // Offline fallback when discovery catalog is empty (e.g. cold offline startup)
        if (slides.isEmpty()) {
            for (item in completedOffline) {
                val localBackdrop = item.localBackdropPath?.trim().takeIf { !it.isNullOrBlank() }
                    ?: item.remoteBackdropUrl?.trim().takeIf { !it.isNullOrBlank() }
                    ?: continue
                val summary = item.toMediaSummary()
                if (isKidsProfile && !TmdbApiClient.isKidsAppropriate(summary, kidsMaxAgeRating)) {
                    continue
                }
                val compositeKey = "${item.mediaType.name}_tmdb:${item.tmdbId}"
                if (!seenKeys.add(compositeKey)) continue
                val backdropUri = if (localBackdrop.startsWith("http", ignoreCase = true) ||
                    localBackdrop.startsWith("file://", ignoreCase = true)
                ) {
                    localBackdrop
                } else {
                    OfflineDownloadItem.toFileUri(localBackdrop)
                }
                val logoUri = item.localClearLogoPath?.trim()?.takeIf { it.isNotBlank() }
                    ?.let { OfflineDownloadItem.toFileUri(it) }
                slides.add(
                    ScreensaverSlide(
                        compositeKey = compositeKey,
                        id = summary.id,
                        tmdbId = item.tmdbId,
                        mediaType = item.mediaType,
                        title = item.title,
                        year = item.year,
                        genres = item.genres,
                        voteAverage = item.voteAverage,
                        backdropUrl = backdropUri,
                        localClearLogoUrl = logoUri
                    )
                )
            }
        }

        return if (shuffle && slides.size > 1) slides.shuffled(random) else slides
    }

    /**
     * Gentle cyclic OLED pixel-shift offset within `[-maxOffsetDp, +maxOffsetDp]`.
     */
    fun computePixelShift(stepIndex: Int, maxOffsetDp: Int = 10): PixelShiftOffset {
        val clampedMax = maxOffsetDp.coerceAtLeast(0)
        if (clampedMax == 0) return PixelShiftOffset(0, 0)
        val idx = ((stepIndex % PIXEL_SHIFT_PATTERN.size) + PIXEL_SHIFT_PATTERN.size) % PIXEL_SHIFT_PATTERN.size
        val (nx, ny) = PIXEL_SHIFT_PATTERN[idx]
        return PixelShiftOffset(
            dxDp = (nx * clampedMax).roundToInt(),
            dyDp = (ny * clampedMax).roundToInt()
        )
    }

    /**
     * Delay (in seconds from the moment the Pause Showcase opens) before a long-paused player
     * escalates to the full-screen ambient menu slideshow for OLED burn-in protection.
     * Returns `null` when the menu screensaver is disabled.
     */
    fun computeLongPauseEscalationSeconds(
        menuScreensaverMinutes: Int,
        pauseShowcaseSeconds: Int
    ): Int? {
        if (menuScreensaverMinutes <= 0) return null
        val menuSeconds = menuScreensaverMinutes * 60
        val safePauseDelay = pauseShowcaseSeconds.coerceAtLeast(0)
        return maxOf(menuSeconds, maxOf(LONG_PAUSE_ESCALATION_FLOOR_SECONDS, safePauseDelay + 60))
    }

    /**
     * Returns `true` when pointer delta exceeds the micro-jitter threshold so optical mouse
     * vibrations do not accidentally wake the screensaver on Desktop.
     */
    fun isPointerMovementWake(
        dxPx: Float,
        dyPx: Float,
        thresholdPx: Float = MOUSE_WAKE_THRESHOLD_PX
    ): Boolean {
        val minDist = thresholdPx.coerceAtLeast(1f)
        return (dxPx * dxPx + dyPx * dyPx) >= (minDist * minDist)
    }

    /**
     * Formats playback timestamps as `H:MM:SS` or `MM:SS`.
     */
    fun formatPlayerClockMs(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        val minPadded = minutes.toString().padStart(2, '0')
        val secPadded = seconds.toString().padStart(2, '0')
        return if (hours > 0L) "$hours:$minPadded:$secPadded" else "$minPadded:$secPadded"
    }

    /**
     * Formats remaining duration cleanly using localized strings (e.g. `1 h 15 min`, `42 min`, `< 1 min`).
     */
    fun formatRemainingDuration(remainingMs: Long, s: KelpStrings): String {
        val totalMinutes = (remainingMs / 60_000L).toInt()
        if (totalMinutes <= 0) return s.screensaverUnderMinute
        val hours = totalMinutes / 60
        val mins = totalMinutes % 60
        return if (hours > 0) {
            if (mins > 0) s.durationHoursMinutes(hours, mins) else "${hours} ${s.mediaHoursShort}"
        } else {
            s.durationMinutes(mins)
        }
    }

    /**
     * Estimates local wall-clock end time (`HH:mm`) for paused playback, or `null` when remaining
     * time is negligible.
     */
    fun computeEstimatedEndClock(
        nowEpochSeconds: Long,
        remainingMs: Long,
        playbackSpeed: Float = 1.0f
    ): String? {
        if (remainingMs < 30_000L || nowEpochSeconds <= 0L) return null
        val speed = playbackSpeed.coerceIn(0.25f, 4.0f)
        val adjustedRemainingSec = ((remainingMs / 1000.0) / speed.toDouble()).toLong()
        return formatEpochClockHm(nowEpochSeconds + adjustedRemainingSec)
    }

    /**
     * Builds the compact monochrome metadata line shown on menu screensaver slides:
     * `Film  •  2024  •  Sci-Fi, Drama  •  84 %`
     */
    fun buildSlideMetadataLine(slide: ScreensaverSlide, s: KelpStrings): String {
        val parts = mutableListOf<String>()
        parts.add(if (slide.mediaType == MediaType.SERIES) s.mediaSeries else s.mediaMovie)
        if (slide.year.isNotBlank()) parts.add(slide.year)
        val genresText = slide.genres.filter { it.isNotBlank() }.take(2).joinToString(", ")
        if (genresText.isNotBlank()) parts.add(genresText)
        if (slide.voteAverage > 0.0) {
            parts.add("${(slide.voteAverage * 10.0).roundToInt().coerceIn(1, 100)} %")
        }
        return parts.joinToString("  •  ")
    }

    /**
     * Builds the monochrome metadata & technical details line shown in the VOD Player Pause Showcase.
     * Never exposes `"?"` or `"Auto"` placeholders.
     */
    fun buildVodPauseMetadataLine(
        year: String?,
        genres: List<String>,
        voteAverage: Double,
        technicalSummaryLine: String?,
        streamResolution: String?,
        streamCodecs: String?,
        s: KelpStrings
    ): String {
        val parts = mutableListOf<String>()
        val cleanYear = year?.trim().orEmpty()
        if (cleanYear.isNotBlank()) parts.add(cleanYear)
        val genresText = genres.filter { it.isNotBlank() }.take(3).joinToString(", ")
        if (genresText.isNotBlank()) parts.add(genresText)
        if (voteAverage > 0.0) {
            parts.add("${(voteAverage * 10.0).roundToInt().coerceIn(1, 100)} %")
        }
        val cleanTech = technicalSummaryLine?.trim().orEmpty()
        if (cleanTech.isNotBlank()) {
            parts.add(cleanTech)
        } else {
            val cleanRes = streamResolution?.trim().orEmpty()
            if (cleanRes.isNotBlank() && cleanRes != "?") {
                parts.add(cleanRes)
            }
            val cleanCodecs = streamCodecs?.trim().orEmpty()
            if (cleanCodecs.isNotBlank() && cleanCodecs != "?") {
                parts.add(cleanCodecs)
            }
        }
        return parts.joinToString("  •  ")
    }
}
