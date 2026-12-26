package page.kelp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import page.kelp.core.model.SeriesProgressInfo
import page.kelp.core.model.TvEpisodeAirSummary
import page.kelp.core.model.TvSeason
import page.kelp.core.model.WatchedItem
import page.kelp.core.model.WatchedStatus
import page.kelp.core.model.WatchedType
import page.kelp.core.model.epochMsToUtcIsoDate
import page.kelp.core.storage.KelpStorageRepository
import page.kelp.core.storage.UpNextCalculator
import page.kelp.core.storage.createKelpSqlDriver

class SeriesCompletionAndBackdropTest {

    @Test
    fun `persists distinct backdropPath in watched_items and populates UpNextItem backdropUrl`() {
        val repo = KelpStorageRepository(createKelpSqlDriver(inMemory = true))
        val poster = "https://image.tmdb.org/t/p/w500/poster123.jpg"
        val backdrop = "https://image.tmdb.org/t/p/w1280/backdrop123.jpg"

        val saved = repo.updatePlaybackProgress(
            type = WatchedType.MOVIE,
            tmdbId = 550,
            title = "Fight Club",
            positionSeconds = 1200,
            durationSeconds = 7200,
            posterPath = poster,
            backdropPath = backdrop
        )
        assertNotNull(saved)
        assertEquals(poster, saved.posterPath)
        assertEquals(backdrop, saved.backdropPath)

        val upNext = repo.upNextItems.value.firstOrNull { it.tmdbId == 550 }
        assertNotNull(upNext)
        assertEquals(poster, upNext.posterUrl)
        assertEquals(backdrop, upNext.backdropUrl)
    }

    @Test
    fun `never copies vertical posterPath into backdropUrl`() {
        val repo = KelpStorageRepository(createKelpSqlDriver(inMemory = true))
        val poster = "https://image.tmdb.org/t/p/w500/vertical.jpg"

        repo.updatePlaybackProgress(
            type = WatchedType.MOVIE,
            tmdbId = 999,
            title = "Poster Only",
            positionSeconds = 600,
            durationSeconds = 5400,
            posterPath = poster,
            backdropPath = poster
        )

        val upNext = repo.upNextItems.value.firstOrNull { it.tmdbId == 999 }
        assertNotNull(upNext)
        assertEquals(poster, upNext.posterUrl)
        assertNull(upNext.backdropUrl)
    }

    @Test
    fun `omits completed ended series from Up Next instead of offering nonexistent episode`() {
        val showInfo = SeriesProgressInfo(
            tmdbId = 1396,
            status = "Ended",
            seasons = listOf(
                TvSeason(seasonNumber = 1, episodeCount = 7, airDate = "2008-01-20"),
                TvSeason(seasonNumber = 2, episodeCount = 13, airDate = "2009-03-08")
            ),
            lastEpisodeToAir = TvEpisodeAirSummary(seasonNumber = 2, episodeNumber = 13, airDate = "2009-05-31"),
            backdropUrl = "https://image.tmdb.org/t/p/w1280/bb_bg.jpg"
        )
        val watched = listOf(
            WatchedItem(
                id = WatchedItem.episodeId(1396, 2, 13),
                type = WatchedType.EPISODE,
                tmdbId = 1396,
                title = "ABQ",
                posterPath = "https://image.tmdb.org/t/p/w500/bb_poster.jpg",
                createdAtEpochMs = 1_000L,
                updatedAtEpochMs = 2_000L,
                status = WatchedStatus.WATCHED,
                progress = 1.0,
                durationSeconds = 2800,
                watchedDurationSeconds = 2800,
                showTmdbId = 1396,
                seasonNumber = 2,
                episodeNumber = 13,
                showTitle = "Breaking Bad"
            )
        )

        val upNext = UpNextCalculator.computeUpNext(
            watchedItems = watched,
            seriesCatalogByShowId = mapOf(1396 to showInfo),
            todayIsoDate = "2026-05-01"
        )
        assertTrue(upNext.isEmpty(), "Finished series must not appear in Continue Watching")
    }

    @Test
    fun `advances from season finale to next season episode 1 when aired`() {
        val showInfo = SeriesProgressInfo(
            tmdbId = 2001,
            status = "Returning Series",
            seasons = listOf(
                TvSeason(seasonNumber = 1, episodeCount = 9, airDate = "2022-11-13"),
                TvSeason(seasonNumber = 2, episodeCount = 10, airDate = "2024-09-15")
            ),
            lastEpisodeToAir = TvEpisodeAirSummary(seasonNumber = 2, episodeNumber = 10, airDate = "2024-11-17"),
            backdropUrl = "https://image.tmdb.org/t/p/w1280/tk_bg.jpg"
        )
        val watched = listOf(
            WatchedItem(
                id = WatchedItem.episodeId(2001, 1, 9),
                type = WatchedType.EPISODE,
                tmdbId = 2001,
                title = "Happy Trails",
                posterPath = "https://image.tmdb.org/t/p/w500/tk_poster.jpg",
                createdAtEpochMs = 1_000L,
                updatedAtEpochMs = 2_000L,
                status = WatchedStatus.WATCHED,
                progress = 1.0,
                durationSeconds = 2400,
                watchedDurationSeconds = 2400,
                showTmdbId = 2001,
                seasonNumber = 1,
                episodeNumber = 9,
                showTitle = "Tulsa King"
            )
        )

        val upNext = UpNextCalculator.computeUpNext(
            watchedItems = watched,
            seriesCatalogByShowId = mapOf(2001 to showInfo),
            todayIsoDate = "2026-05-01"
        )
        assertEquals(1, upNext.size)
        assertEquals(2, upNext.first().seasonNumber)
        assertEquals(1, upNext.first().episodeNumber)
        assertEquals("https://image.tmdb.org/t/p/w1280/tk_bg.jpg", upNext.first().backdropUrl)
    }

    @Test
    fun `does not offer unaired next episode for ongoing series`() {
        val showInfo = SeriesProgressInfo(
            tmdbId = 2002,
            status = "Returning Series",
            seasons = listOf(
                TvSeason(seasonNumber = 1, episodeCount = 10, airDate = "2026-03-01")
            ),
            lastEpisodeToAir = TvEpisodeAirSummary(seasonNumber = 1, episodeNumber = 4, airDate = "2026-04-20"),
            nextEpisodeToAir = TvEpisodeAirSummary(seasonNumber = 1, episodeNumber = 5, airDate = "2026-05-10")
        )
        val watched = listOf(
            WatchedItem(
                id = WatchedItem.episodeId(2002, 1, 4),
                type = WatchedType.EPISODE,
                tmdbId = 2002,
                title = "Ep 4",
                createdAtEpochMs = 1_000L,
                updatedAtEpochMs = 2_000L,
                status = WatchedStatus.WATCHED,
                progress = 1.0,
                durationSeconds = 2400,
                watchedDurationSeconds = 2400,
                showTmdbId = 2002,
                seasonNumber = 1,
                episodeNumber = 4,
                showTitle = "Ongoing Show"
            )
        )

        val beforeAir = UpNextCalculator.computeUpNext(
            watchedItems = watched,
            seriesCatalogByShowId = mapOf(2002 to showInfo),
            todayIsoDate = "2026-05-01"
        )
        assertTrue(beforeAir.isEmpty(), "Unaired S01E05 must not be shown before 2026-05-10")

        val onAirDate = UpNextCalculator.computeUpNext(
            watchedItems = watched,
            seriesCatalogByShowId = mapOf(2002 to showInfo),
            todayIsoDate = "2026-05-10"
        )
        assertEquals(1, onAirDate.size)
        assertEquals(5, onAirDate.first().episodeNumber)
    }

    @Test
    fun `epochMsToUtcIsoDate formats standard calendar dates accurately`() {
        assertEquals("1970-01-01", epochMsToUtcIsoDate(0L))
        assertEquals("2024-02-29", epochMsToUtcIsoDate(1709164800_000L))
        assertEquals("2026-05-01", epochMsToUtcIsoDate(1777593600_000L))
    }
}
