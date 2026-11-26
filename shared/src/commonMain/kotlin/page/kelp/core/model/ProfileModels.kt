package page.kelp.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import page.kelp.core.platform.generateSecureRandomBytes
import page.kelp.core.platform.sha256Hex

const val PROFILE_ICON_MONOGRAM = "MONOGRAM"
const val PROFILE_STARTUP_PROMPT_MULTI = "multi_only"
const val PROFILE_STARTUP_PROMPT_ALWAYS = "always"
const val PROFILE_STARTUP_PROMPT_NEVER = "never"

@Serializable
data class AppProfile(
    val id: String,
    val name: String,
    val avatarUrl: String? = null,
    val isKids: Boolean = false,
    val createdAtEpochMs: Long,
    val traktAccessToken: String? = null,
    val traktRefreshToken: String? = null,
    val traktUsername: String? = null,
    val avatarColorHex: String? = null,
    val avatarIcon: String = PROFILE_ICON_MONOGRAM,
    val pinHash: String? = null,
    val pinSalt: String? = null,
    val kidsMaxAgeRating: Int = 12,
    val preferredLanguage: String? = null,
    val preferredAudioLanguage: String? = null,
    val preferredSubtitleLanguage: String? = null,
    val streamPreferredLanguageProfile: String? = null,
    val sortOrder: Int = 0,
    val updatedAtEpochMs: Long = createdAtEpochMs,
    val lastUsedAtEpochMs: Long = 0L
) {
    val hasPin: Boolean
        get() = !pinHash.isNullOrBlank() && !pinSalt.isNullOrBlank()

    val effectiveAvatarColorHex: String
        get() = avatarColorHex?.takeIf { it.isNotBlank() }
            ?: if (isKids) ProfileAvatarCatalog.DEFAULT_KIDS_COLOR_HEX else ProfileAvatarCatalog.DEFAULT_ADULT_COLOR_HEX

    val effectiveKidsMaxAgeRating: Int
        get() = if (kidsMaxAgeRating <= 7) 7 else 12

    fun monogram(displayName: String = name): String {
        val parts = displayName
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        return when {
            parts.isEmpty() -> "K"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> "${parts[0].first().uppercaseChar()}${parts[1].first().uppercaseChar()}"
        }
    }
}

data class ProfileAvatarColorOption(
    val id: String,
    val hex: String
)

object ProfileAvatarCatalog {
    const val DEFAULT_ADULT_COLOR_HEX = "#E50914"
    const val DEFAULT_KIDS_COLOR_HEX = "#46D369"

    val colorOptions: List<ProfileAvatarColorOption> = listOf(
        ProfileAvatarColorOption("crimson", "#E50914"),
        ProfileAvatarColorOption("green", "#46D369"),
        ProfileAvatarColorOption("cobalt", "#2563EB"),
        ProfileAvatarColorOption("violet", "#7C3AED"),
        ProfileAvatarColorOption("amber", "#D97706"),
        ProfileAvatarColorOption("teal", "#0D9488"),
        ProfileAvatarColorOption("berry", "#DB2777"),
        ProfileAvatarColorOption("graphite", "#4B5563")
    )

    val iconIds: List<String> = listOf(
        PROFILE_ICON_MONOGRAM,
        "USER_PROFILE",
        "STAR",
        "MOVIE",
        "SERIES",
        "HEART",
        "PLAY",
        "LIVE_TV",
        "COLLECTION"
    )

    fun normalizeColorHex(raw: String?, isKids: Boolean): String {
        val cleaned = raw?.trim()?.uppercase()?.takeIf { it.matches(Regex("^#[0-9A-F]{6}$")) }
        return cleaned ?: if (isKids) DEFAULT_KIDS_COLOR_HEX else DEFAULT_ADULT_COLOR_HEX
    }

    fun normalizeIconId(raw: String?): String {
        val upper = raw?.trim()?.uppercase().orEmpty()
        return if (upper in iconIds) upper else PROFILE_ICON_MONOGRAM
    }
}

object ProfilePinSecurity {
    const val PIN_LENGTH = 4
    const val MAX_FAILED_ATTEMPTS = 5
    const val LOCKOUT_DURATION_MS = 30_000L

    fun isValidPin(pin: String): Boolean =
        pin.length == PIN_LENGTH && pin.all { it in '0'..'9' }

    fun createPinHashAndSalt(pin: String): Pair<String, String> {
        require(isValidPin(pin)) { "PIN must be exactly $PIN_LENGTH digits" }
        val saltBytes = generateSecureRandomBytes(16)
        val salt = saltBytes.joinToString("") { b ->
            val v = b.toInt() and 0xFF
            v.toString(16).padStart(2, '0')
        }
        val hash = computeHash(pin, salt)
        return hash to salt
    }

    fun verifyPin(pin: String, expectedHash: String?, salt: String?): Boolean {
        if (!isValidPin(pin) || expectedHash.isNullOrBlank() || salt.isNullOrBlank()) return false
        val actual = computeHash(pin, salt)
        if (actual.length != expectedHash.length) return false
        var diff = 0
        for (i in actual.indices) {
            diff = diff or (actual[i].code xor expectedHash[i].code)
        }
        return diff == 0
    }

    private fun computeHash(pin: String, salt: String): String =
        sha256Hex("kelp_profile_pin_v1:$salt:$pin")
}

sealed interface PinVerifyResult {
    data object Success : PinVerifyResult
    data class WrongPin(val attemptsRemaining: Int) : PinVerifyResult
    data class LockedOut(val remainingSeconds: Int) : PinVerifyResult
}

sealed interface ProfilePinChange {
    data object Keep : ProfilePinChange
    data class Set(val pin: String) : ProfilePinChange
    data object Remove : ProfilePinChange
}

data class ProfileStatsSummary(
    val profileId: String,
    val inProgressCount: Int = 0,
    val watchedCount: Int = 0,
    val collectionCount: Int = 0,
    val savedItemsCount: Int = 0,
    val addonCount: Int = 0,
    val offlineCount: Int = 0,
    val offlineBytes: Long = 0L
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
