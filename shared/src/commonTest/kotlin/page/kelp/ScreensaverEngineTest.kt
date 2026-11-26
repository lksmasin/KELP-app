package page.kelp

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import page.kelp.core.i18n.CzechStrings
import page.kelp.core.i18n.EnglishStrings
import page.kelp.core.i18n.SlovakStrings
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.OfflineDownloadItem
import page.kelp.core.model.OfflineDownloadStatus
import page.kelp.ui.DiscoveryFeedState
import page.kelp.ui.KelpAppSettings
import page.kelp.ui.ScreensaverEngine
import page.kelp.ui.ScreensaverSlide

class ScreensaverEngineTest {

    @Test
    fun defaultSettingsUse8SecondSlideIntervalAndSaneDefaults() {
        val defaults = KelpAppSettings()
        assertEquals(3, defaults.menuScreensaverMinutes)
        assertEquals(8, defaults.screensaverSlideIntervalSeconds)
        assertEquals(15, defaults.playerPauseScreensaverSeconds)
        assertTrue(defaults.screensaverShowClock)
        assertTrue(defaults.screensaverShowMediaInfo)
    }

    @Test
    fun buildSlidesDeduplicatesByCompositeTypeAndIdAndRequiresBackdrop() {
        val movie121 = MediaSummary(
            id = "tmdb:121",
            tmdbId = 121,
            title = "Film 121",
            type = MediaType.MOVIE,
            year = "2024",
            backdropUrl = "https://image.tmdb.org/t/p/w1280/movie121.jpg",
            genres = listOf("Sci-Fi", "Drama"),
            voteAverage = 8.4
        )
        val series121 = MediaSummary(
            id = "tmdb:121",
            tmdbId = 121,
            title = "Seriál 121",
            type = MediaType.SERIES,
            year = "2023",
            backdropUrl = "https://image.tmdb.org/t/p/w1280/series121.jpg",
            genres = listOf("Krimi"),
            voteAverage = 7.9
        )
        val noBackdrop = MediaSummary(
            id = "tmdb:999",
            tmdbId = 999,
            title = "Bez pozadí",
            type = MediaType.MOVIE,
            backdropUrl = null
        )

        val feed = DiscoveryFeedState(
            trending = listOf(movie121, series121, noBackdrop),
            popularMovies = listOf(movie121) // duplicate movie must be removed
        )

        val slides = ScreensaverEngine.buildSlides(feed = feed, shuffle = false)
        assertEquals(2, slides.size)
        assertEquals("MOVIE_tmdb:121", slides[0].compositeKey)
        assertEquals("SERIES_tmdb:121", slides[1].compositeKey)
    }

    @Test
    fun buildSlidesRespectsKidsProfileFiltering() {
        val familyMovie = MediaSummary(
            id = "tmdb:10",
            tmdbId = 10,
            title = "Animovaný film",
            type = MediaType.MOVIE,
            backdropUrl = "https://image.tmdb.org/t/p/w1280/family.jpg",
            genreIds = listOf(16, 10751), // Animation, Family
            isAdult = false
        )
        val horrorMovie = MediaSummary(
            id = "tmdb:20",
            tmdbId = 20,
            title = "Horor",
            type = MediaType.MOVIE,
            backdropUrl = "https://image.tmdb.org/t/p/w1280/horror.jpg",
            genreIds = listOf(27, 53), // Horror, Thriller
            isAdult = false
        )

        val feed = DiscoveryFeedState(trending = listOf(familyMovie, horrorMovie))
        val kidsSlides = ScreensaverEngine.buildSlides(
            feed = feed,
            isKidsProfile = true,
            kidsMaxAgeRating = 12,
            shuffle = false
        )
        assertEquals(1, kidsSlides.size)
        assertEquals("tmdb:10", kidsSlides.first().id)
    }

    @Test
    fun buildSlidesFallsBackToCompletedOfflineDownloadsWhenFeedEmpty() {
        val completedOffline = OfflineDownloadItem(
            id = "offline_movie_55",
            profileId = "default",
            mediaType = MediaType.MOVIE,
            tmdbId = 55,
            title = "Offline Film",
            year = "2022",
            genres = listOf("Dobrodružný"),
            voteAverage = 8.1,
            sourceAddonId = "addon",
            sourceAddonName = "Addon",
            streamTitle = "Offline.Film.1080p.mkv",
            localVideoPath = "/data/kelp/offline/55/video.mkv",
            localBackdropPath = "/data/kelp/offline/55/backdrop.jpg",
            localClearLogoPath = "/data/kelp/offline/55/clearlogo.png",
            status = OfflineDownloadStatus.COMPLETED
        )
        val incompleteOffline = completedOffline.copy(
            id = "offline_movie_56",
            tmdbId = 56,
            status = OfflineDownloadStatus.DOWNLOADING
        )

        val slides = ScreensaverEngine.buildSlides(
            feed = DiscoveryFeedState(),
            offlineDownloads = listOf(completedOffline, incompleteOffline),
            shuffle = false
        )
        assertEquals(1, slides.size)
        assertEquals("file:///data/kelp/offline/55/backdrop.jpg", slides.first().backdropUrl)
        assertEquals("file:///data/kelp/offline/55/clearlogo.png", slides.first().localClearLogoUrl)
    }

    @Test
    fun pixelShiftAndEscalationAndPointerThresholdWorkDeterministically() {
        val shifts = (0 until 8).map { ScreensaverEngine.computePixelShift(it, maxOffsetDp = 10) }
        assertTrue(shifts.all { it.dxDp in -10..10 && it.dyDp in -10..10 })
        assertEquals(shifts[0], ScreensaverEngine.computePixelShift(8, maxOffsetDp = 10))

        // Escalation disabled when menu screensaver is off
        assertNull(ScreensaverEngine.computeLongPauseEscalationSeconds(menuScreensaverMinutes = 0, pauseShowcaseSeconds = 15))
        // Escalation respects 5-minute floor for short menu timeouts and scales for longer ones
        assertEquals(300, ScreensaverEngine.computeLongPauseEscalationSeconds(menuScreensaverMinutes = 1, pauseShowcaseSeconds = 15))
        assertEquals(300, ScreensaverEngine.computeLongPauseEscalationSeconds(menuScreensaverMinutes = 3, pauseShowcaseSeconds = 15))
        assertEquals(600, ScreensaverEngine.computeLongPauseEscalationSeconds(menuScreensaverMinutes = 10, pauseShowcaseSeconds = 15))

        // Pointer movement jitter guard
        assertFalse(ScreensaverEngine.isPointerMovementWake(2f, 3f))
        assertFalse(ScreensaverEngine.isPointerMovementWake(5f, 5f)) // ~7.07px < 8px
        assertTrue(ScreensaverEngine.isPointerMovementWake(8f, 0f))
        assertTrue(ScreensaverEngine.isPointerMovementWake(6f, 6f)) // ~8.49px >= 8px
    }

    @Test
    fun formattingHelpersAndLocalizedScreensaverStringsWorkCorrectly() {
        assertEquals("04:05", ScreensaverEngine.formatPlayerClockMs(245_000L))
        assertEquals("1:05:09", ScreensaverEngine.formatPlayerClockMs(3_909_000L))

        assertEquals("< 1 min", ScreensaverEngine.formatRemainingDuration(25_000L, CzechStrings))
        assertEquals("42 min", ScreensaverEngine.formatRemainingDuration(42 * 60_000L, CzechStrings))
        assertEquals("1 h 15 min", ScreensaverEngine.formatRemainingDuration(75 * 60_000L, CzechStrings))
        assertEquals("1h 15m", ScreensaverEngine.formatRemainingDuration(75 * 60_000L, EnglishStrings))

        assertEquals("Konec ve 22:15", CzechStrings.screensaverEndsAt("22:15"))
        assertEquals("Konec v 18:30", CzechStrings.screensaverEndsAt("18:30"))
        assertEquals("Koniec o 22:15", SlovakStrings.screensaverEndsAt("22:15"))
        assertEquals("Ends at 22:15", EnglishStrings.screensaverEndsAt("22:15"))

        val slide = ScreensaverSlide(
            compositeKey = "MOVIE_tmdb:1",
            id = "tmdb:1",
            tmdbId = 1,
            mediaType = MediaType.MOVIE,
            title = "Duna",
            year = "2024",
            genres = listOf("Sci-Fi", "Dobrodružný", "Drama"),
            voteAverage = 8.4,
            backdropUrl = "https://image.tmdb.org/t/p/w1280/dune.jpg"
        )
        assertEquals("Film  •  2024  •  Sci-Fi, Dobrodružný  •  84 %", ScreensaverEngine.buildSlideMetadataLine(slide, CzechStrings))

        // Unknown "?" resolution must never appear in VOD pause showcase metadata
        val vodMeta = ScreensaverEngine.buildVodPauseMetadataLine(
            year = "2024",
            genres = listOf("Sci-Fi", "Drama"),
            voteAverage = 8.4,
            technicalSummaryLine = null,
            streamResolution = "?",
            streamCodecs = "HEVC",
            s = CzechStrings
        )
        assertEquals("2024  •  Sci-Fi, Drama  •  84 %  •  HEVC", vodMeta)

        // Shuffle preserves all elements deterministically with a seeded RNG
        val multiFeed = DiscoveryFeedState(
            trending = (1..5).map { idx ->
                MediaSummary(
                    id = "tmdb:$idx",
                    tmdbId = idx,
                    title = "Title $idx",
                    type = MediaType.MOVIE,
                    backdropUrl = "https://image.tmdb.org/t/p/w1280/$idx.jpg"
                )
            }
        )
        val shuffled = ScreensaverEngine.buildSlides(multiFeed, shuffle = true, random = Random(42))
        assertEquals(5, shuffled.size)
        assertNotNull(ScreensaverEngine.computeEstimatedEndClock(1_700_000_000L, 1_800_000L))
        assertNull(ScreensaverEngine.computeEstimatedEndClock(1_700_000_000L, 10_000L))
    }
}
