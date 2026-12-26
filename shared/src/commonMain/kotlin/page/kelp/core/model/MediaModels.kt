package page.kelp.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class MediaType {
    @SerialName("movie")
    MOVIE,

    @SerialName("series")
    SERIES
}

@Serializable
data class MediaSummary(
    val id: String,
    val tmdbId: Int? = null,
    val imdbId: String? = null,
    val title: String,
    val originalTitle: String = title,
    val type: MediaType,
    val year: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val overview: String = "",
    val voteAverage: Double = 0.0,
    val genres: List<String> = emptyList(),
    val genreIds: List<Int> = emptyList(),
    val isAdult: Boolean = false,
    val catalogSourceId: String = "tmdb"
)

@Serializable
data class Movie(
    val id: Int,
    val title: String,
    val originalTitle: String = "",
    val posterPath: String? = null,
    val backdropPath: String? = null,
    val logoPath: String? = null,
    val overview: String = "",
    val releaseDate: String? = null,
    val imdbId: String? = null,
    val voteAverage: Double = 0.0,
    val voteCount: Int = 0,
    val genres: List<String> = emptyList(),
    val genreIds: List<Int> = emptyList(),
    val isAdult: Boolean = false,
    val videos: List<VideoClip> = emptyList(),
    val runtime: Int? = null,
    val cast: List<CastMember> = emptyList()
) {
    val releaseYear: String
        get() = releaseDate?.takeIf { it.length >= 4 }?.substring(0, 4).orEmpty()

    fun toSummary(imageBaseUrl: String = "https://image.tmdb.org/t/p/w500"): MediaSummary =
        MediaSummary(
            id = "tmdb:$id",
            tmdbId = id,
            imdbId = imdbId,
            title = title,
            originalTitle = originalTitle.ifBlank { title },
            type = MediaType.MOVIE,
            year = releaseYear,
            posterUrl = posterPath?.let { path ->
                if (path.startsWith("http") || path.startsWith("file://")) path else "$imageBaseUrl$path"
            },
            backdropUrl = backdropPath?.let { path ->
                if (path.startsWith("http") || path.startsWith("file://")) path else "https://image.tmdb.org/t/p/w1280$path"
            },
            overview = overview,
            voteAverage = voteAverage,
            genres = genres,
            genreIds = genreIds,
            isAdult = isAdult
        )
}

@Serializable
data class TvShow(
    val id: Int,
    val name: String,
    val originalName: String = "",
    val posterPath: String? = null,
    val backdropPath: String? = null,
    val logoPath: String? = null,
    val overview: String = "",
    val firstAirDate: String? = null,
    val voteAverage: Double = 0.0,
    val voteCount: Int = 0,
    val genres: List<String> = emptyList(),
    val genreIds: List<Int> = emptyList(),
    val isAdult: Boolean = false,
    val videos: List<VideoClip> = emptyList(),
    val seasons: List<TvSeason> = emptyList(),
    val externalIds: MediaExternalIds? = null,
    val cast: List<CastMember> = emptyList(),
    val status: String = "",
    val lastEpisodeToAir: TvEpisodeAirSummary? = null,
    val nextEpisodeToAir: TvEpisodeAirSummary? = null
) {
    val firstAirYear: String
        get() = firstAirDate?.takeIf { it.length >= 4 }?.substring(0, 4).orEmpty()

    fun toSeriesProgressInfo(fetchedAtEpochMs: Long = 0L): SeriesProgressInfo {
        val summary = toSummary()
        return SeriesProgressInfo(
            tmdbId = id,
            status = status,
            seasons = seasons.filter { it.seasonNumber > 0 },
            lastEpisodeToAir = lastEpisodeToAir,
            nextEpisodeToAir = nextEpisodeToAir,
            backdropUrl = summary.backdropUrl,
            posterUrl = summary.posterUrl,
            fetchedAtEpochMs = fetchedAtEpochMs
        )
    }

    fun toSummary(imageBaseUrl: String = "https://image.tmdb.org/t/p/w500"): MediaSummary =
        MediaSummary(
            id = "tmdb:$id",
            tmdbId = id,
            imdbId = externalIds?.imdbId,
            title = name,
            originalTitle = originalName.ifBlank { name },
            type = MediaType.SERIES,
            year = firstAirYear,
            posterUrl = posterPath?.let { path ->
                if (path.startsWith("http") || path.startsWith("file://")) path else "$imageBaseUrl$path"
            },
            backdropUrl = backdropPath?.let { path ->
                if (path.startsWith("http") || path.startsWith("file://")) path else "https://image.tmdb.org/t/p/w1280$path"
            },
            overview = overview,
            voteAverage = voteAverage,
            genres = genres,
            genreIds = genreIds,
            isAdult = isAdult
        )
}

@Serializable
data class TvSeason(
    val id: Int = 0,
    @SerialName("season_number")
    val seasonNumber: Int,
    val name: String = "",
    val overview: String = "",
    @SerialName("poster_path")
    val posterPath: String? = null,
    @SerialName("air_date")
    val airDate: String? = null,
    @SerialName("episode_count")
    val episodeCount: Int = 0
)

@Serializable
data class TvEpisode(
    val id: Int = 0,
    @SerialName("episode_number")
    val episodeNumber: Int,
    @SerialName("season_number")
    val seasonNumber: Int,
    val name: String = "",
    val overview: String = "",
    @SerialName("still_path")
    val stillPath: String? = null,
    @SerialName("air_date")
    val airDate: String? = null,
    @SerialName("vote_average")
    val voteAverage: Double = 0.0,
    val runtime: Int? = null,
    val imdbId: String? = null
) {
    val fullStillUrl: String?
        get() = stillPath?.let {
            if (it.startsWith("http") || it.startsWith("file://")) it else "https://image.tmdb.org/t/p/w500$it"
        }
}

@Serializable
data class VideoClip(
    val id: String = "",
    val key: String = "",
    val name: String = "",
    val site: String = "YouTube",
    val type: String = "Trailer"
)

@Serializable
data class CastMember(
    val id: Int = 0,
    val name: String = "",
    val character: String = "",
    @SerialName("profile_path")
    val profilePath: String? = null
) {
    val fullProfileUrl: String?
        get() = profilePath?.let {
            if (it.startsWith("http") || it.startsWith("file://")) it else "https://image.tmdb.org/t/p/w300$it"
        }
}

@Serializable
data class MediaExternalIds(
    @SerialName("imdb_id")
    val imdbId: String? = null,
    @SerialName("tvdb_id")
    val tvdbId: Int? = null
)

@Serializable
data class TmdbAlternativeTitle(
    @SerialName("iso_3166_1")
    val countryCode: String,
    val title: String,
    val type: String = ""
)

@Serializable
data class TmdbTranslationAlias(
    @SerialName("iso_639_1")
    val languageCode: String,
    @SerialName("iso_3166_1")
    val countryCode: String,
    val title: String
)
