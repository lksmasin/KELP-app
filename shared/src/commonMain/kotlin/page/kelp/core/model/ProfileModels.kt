package page.kelp.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class AppProfile(
    val id: String,
    val name: String,
    val avatarUrl: String? = null,
    val isKids: Boolean = false,
    val createdAtEpochMs: Long,
    val traktAccessToken: String? = null,
    val traktRefreshToken: String? = null,
    val traktUsername: String? = null
)

@Serializable
enum class WidgetVisualType {
    @SerialName("hero")
    HERO,

    @SerialName("posterList")
    POSTER_LIST,

    @SerialName("landscapeList")
    LANDSCAPE_LIST
}

@Serializable
enum class DataSourceType(val requiresTrakt: Boolean = false) {
    @SerialName("tmdbTrending")
    TMDB_TRENDING(false),

    @SerialName("tmdbPopularMovies")
    TMDB_POPULAR_MOVIES(false),

    @SerialName("tmdbPopularShows")
    TMDB_POPULAR_SHOWS(false),

    @SerialName("catalogNewlyAdded")
    CATALOG_NEWLY_ADDED(false),

    @SerialName("upNext")
    UP_NEXT(false),

    @SerialName("historyLocal")
    HISTORY_LOCAL(false),

    @SerialName("traktRecommendationsMovies")
    TRAKT_RECOMMENDATIONS_MOVIES(true),

    @SerialName("traktRecommendationsShows")
    TRAKT_RECOMMENDATIONS_SHOWS(true),

    @SerialName("traktWatchlistMovies")
    TRAKT_WATCHLIST_MOVIES(true),

    @SerialName("traktWatchlistShows")
    TRAKT_WATCHLIST_SHOWS(true)
}

@Serializable
data class HomeWidgetConfig(
    val id: String,
    val visualType: WidgetVisualType,
    val dataSource: DataSourceType,
    val title: String,
    val customId: String? = null
)

@Serializable
enum class HdrFilterMode {
    ALL,
    HDR_ONLY,
    SDR_ONLY
}

@Serializable
data class StreamFilterPreferences(
    val minSizeMb: Int? = null,
    val maxSizeMb: Int? = null,
    val minResolution: String? = null,
    val preferredAudioLanguages: List<String> = listOf("CZ", "SK", "EN"),
    val hdrMode: HdrFilterMode = HdrFilterMode.ALL,
    val excludeCam: Boolean = false,
    val exclude3D: Boolean = false,
    val requiredLanguages: Set<String> = emptySet()
)

@Serializable
data class AppSettings(
    val language: String = "cs-CZ",
    val subtitleFontSizeSp: Float = 22f,
    val subtitleColorArgb: Long = 0xFFFFFFFF,
    val subtitleBgColorArgb: Long = 0xAA000000,
    val subtitlePaddingDp: Float = 24f,
    val hardwareAcceleration: Boolean = true,
    val bufferSizeMb: Int = 32,
    val hwDecMode: String = "auto",
    val audioPassthrough: String = "disabled",
    val hdrToneMapping: String = "auto",
    val afrEnabled: Boolean = false,
    val deinterlace: String = "auto",
    val discordRpcEnabled: Boolean = true,
    val traktSyncEnabled: Boolean = false,
    val tvModeEnabled: Boolean = true,
    val autoPlayNextEpisode: Boolean = true,
    val skipIntroAutoPrompt: Boolean = true,
    val streamFilters: StreamFilterPreferences = StreamFilterPreferences()
)
