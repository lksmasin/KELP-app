package page.kelp.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class WatchedType {
    @SerialName("movie")
    MOVIE,

    @SerialName("episode")
    EPISODE
}

@Serializable
enum class WatchedStatus {
    @SerialName("in_progress")
    IN_PROGRESS,

    @SerialName("watched")
    WATCHED
}

object CompletionThresholds {
    const val MOVIE_THRESHOLD: Double = 0.92
    const val EPISODE_THRESHOLD: Double = 0.95
    const val MIN_PROGRESS_THRESHOLD: Double = 0.001

    fun isCompleted(type: WatchedType, progress: Double): Boolean = when (type) {
        WatchedType.MOVIE -> progress >= MOVIE_THRESHOLD
        WatchedType.EPISODE -> progress >= EPISODE_THRESHOLD
    }
}

@Serializable
data class WatchedItem(
    val id: String,
    val type: WatchedType,
    val tmdbId: Int,
    val title: String,
    val posterPath: String? = null,
    val backdropPath: String? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val status: WatchedStatus,
    val progress: Double,
    val durationSeconds: Int? = null,
    val watchedDurationSeconds: Int? = null,
    val syncedToTrakt: Boolean = false,
    val traktIdsJson: String? = null,
    val showTmdbId: Int? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val showTitle: String? = null
) {
    val isResumable: Boolean
        get() = status == WatchedStatus.IN_PROGRESS &&
            (watchedDurationSeconds ?: 0) >= 5

    companion object {
        fun movieId(tmdbId: Int): String = "movie_$tmdbId"

        fun episodeId(showTmdbId: Int, season: Int, episode: Int): String =
            "episode_${showTmdbId}_${season}_$episode"
    }
}

@Serializable
enum class SyncOperation {
    @SerialName("progress")
    PROGRESS,

    @SerialName("watched")
    WATCHED,

    @SerialName("remove")
    REMOVE
}

@Serializable
data class SyncQueueItem(
    val id: String,
    val watchedItemId: String,
    val operation: SyncOperation,
    val payloadJson: String,
    val createdAtEpochMs: Long,
    val retryCount: Int = 0
)

@Serializable
data class UpNextItem(
    val id: String,
    val type: WatchedType,
    val tmdbId: Int,
    val showTmdbId: Int? = null,
    val title: String,
    val subtitle: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val resumePositionSeconds: Int = 0,
    val progress: Double = 0.0,
    val isNextEpisode: Boolean = false,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null
)

@Serializable
enum class MediaListType {
    @SerialName("local")
    LOCAL,

    @SerialName("trakt")
    TRAKT
}

@Serializable
data class MediaList(
    val id: String,
    val name: String,
    val description: String? = null,
    val type: MediaListType = MediaListType.LOCAL,
    val isPublic: Boolean = false,
    val updatedAtEpochMs: Long,
    val traktSlug: String? = null
)

@Serializable
data class MediaListItem(
    val id: String,
    val listId: String,
    val tmdbId: Int,
    val type: MediaType,
    val addedAtEpochMs: Long,
    val title: String? = null,
    val posterPath: String? = null,
    val traktIdsJson: String? = null
)

@Serializable
data class TvEpisodeAirSummary(
    @SerialName("season_number")
    val seasonNumber: Int = 0,
    @SerialName("episode_number")
    val episodeNumber: Int = 0,
    val name: String = "",
    @SerialName("air_date")
    val airDate: String? = null
)

@Serializable
data class SeriesProgressInfo(
    val tmdbId: Int,
    val status: String = "",
    val seasons: List<TvSeason> = emptyList(),
    val lastEpisodeToAir: TvEpisodeAirSummary? = null,
    val nextEpisodeToAir: TvEpisodeAirSummary? = null,
    val backdropUrl: String? = null,
    val posterUrl: String? = null,
    val fetchedAtEpochMs: Long = 0L
)

/**
 * Pure multiplatform UTC `YYYY-MM-DD` formatter from Unix epoch milliseconds
 * using Howard Hinnant's civil-from-days algorithm.
 */
fun epochMsToUtcIsoDate(epochMs: Long): String {
    val daysSinceEpoch = if (epochMs >= 0L) {
        epochMs / 86_400_000L
    } else {
        (epochMs - 86_399_999L) / 86_400_000L
    }
    val z = daysSinceEpoch + 719468L
    val era = (if (z >= 0) z else z - 146096L) / 146097L
    val doe = (z - era * 146097L)
    val yoe = (doe - doe / 1460L + doe / 36524L - doe / 146096L) / 365L
    val y = yoe + era * 400L
    val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
    val mp = (5L * doy + 2L) / 153L
    val d = doy - (153L * mp + 2L) / 5L + 1L
    val m = mp + (if (mp < 10L) 3L else -9L)
    val year = y + (if (m <= 2L) 1L else 0L)
    return "${year.toString().padStart(4, '0')}-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
}
