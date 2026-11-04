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
    const val MIN_PROGRESS_THRESHOLD: Double = 0.05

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
            progress >= CompletionThresholds.MIN_PROGRESS_THRESHOLD &&
            (watchedDurationSeconds ?: 0) > 0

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
