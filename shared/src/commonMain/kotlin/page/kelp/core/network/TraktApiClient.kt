package page.kelp.core.network

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import page.kelp.core.addon.StremioAddonClient
import page.kelp.core.model.CompletionThresholds
import page.kelp.core.model.WatchedItem
import page.kelp.core.model.WatchedType

@Serializable
data class TraktDeviceCodeResponse(
    @SerialName("device_code")
    val deviceCode: String,
    @SerialName("user_code")
    val userCode: String,
    @SerialName("verification_url")
    val verificationUrl: String,
    @SerialName("expires_in")
    val expiresIn: Int = 600,
    val interval: Int = 5
)

@Serializable
data class TraktTokenResponse(
    @SerialName("access_token")
    val accessToken: String,
    @SerialName("refresh_token")
    val refreshToken: String,
    @SerialName("expires_in")
    val expiresIn: Long = 7776000
)

@Serializable
enum class ScrobbleAction {
    START,
    PAUSE,
    STOP
}

/**
 * Trakt.tv API v2 client supporting OAuth2 Device Code Flow, Scrobbling, Watchlist, and History Sync.
 */
class TraktApiClient(
    private val httpClient: HttpClient,
    private val clientId: String = DEFAULT_CLIENT_ID,
    private val clientSecret: String = DEFAULT_CLIENT_SECRET,
    private val json: Json = StremioAddonClient.DefaultStremioJson
) {
    var accessToken: String? = null
    var refreshToken: String? = null

    suspend fun startDeviceCodeFlow(): TraktDeviceCodeResponse? = runCatching {
        val response = httpClient.post("$BASE_URL/oauth/device/code") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("client_id", clientId) }.toString())
        }
        if (!response.status.isSuccess()) return null
        json.decodeFromString<TraktDeviceCodeResponse>(response.bodyAsText())
    }.getOrNull()

    suspend fun pollDeviceToken(deviceCode: String): TraktTokenResponse? = runCatching {
        val response = httpClient.post("$BASE_URL/oauth/device/token") {
            contentType(ContentType.Application.Json)
            setBody(
                buildJsonObject {
                    put("code", deviceCode)
                    put("client_id", clientId)
                    put("client_secret", clientSecret)
                }.toString()
            )
        }
        if (!response.status.isSuccess()) return null
        val tokens = json.decodeFromString<TraktTokenResponse>(response.bodyAsText())
        accessToken = tokens.accessToken
        refreshToken = tokens.refreshToken
        tokens
    }.getOrNull()

    suspend fun scrobble(
        action: ScrobbleAction,
        type: WatchedType,
        tmdbId: Int,
        progressZeroToOne: Double,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null
    ): Boolean {
        val token = accessToken ?: return false
        val rawPercent = (progressZeroToOne * 100.0)
        // Cap stop scrobble at 95% if already marked watched via sync queue to avoid double-watch entries
        val clampedPercent = if (
            action == ScrobbleAction.STOP &&
            CompletionThresholds.isCompleted(type, progressZeroToOne)
        ) {
            95.0
        } else {
            rawPercent.coerceIn(1.0, 100.0)
        }

        val endpoint = when (action) {
            ScrobbleAction.START -> "$BASE_URL/scrobble/start"
            ScrobbleAction.PAUSE -> "$BASE_URL/scrobble/pause"
            ScrobbleAction.STOP -> "$BASE_URL/scrobble/stop"
        }

        val payload = buildJsonObject {
            put("progress", clampedPercent)
            put("app_version", "kelp-2.0")
            if (type == WatchedType.MOVIE) {
                putJsonObject("movie") {
                    putJsonObject("ids") { put("tmdb", tmdbId) }
                }
            } else {
                putJsonObject("show") {
                    putJsonObject("ids") { put("tmdb", tmdbId) }
                }
                putJsonObject("episode") {
                    put("season", seasonNumber ?: 1)
                    put("number", episodeNumber ?: 1)
                }
            }
        }

        return runCatching {
            val response = httpClient.post(endpoint) {
                traktHeaders(token)
                setBody(payload.toString())
            }
            response.status.isSuccess()
        }.getOrDefault(false)
    }

    /**
     * Exports local watched items to Trakt `/sync/history`.
     * Note: Fixes the legacy bug where `movies` was wrapped twice in `{"movies": {"movies": [...]}}`.
     */
    suspend fun exportWatchedHistory(items: List<WatchedItem>): Boolean {
        val token = accessToken ?: return false
        if (items.isEmpty()) return true

        val movies = items.filter { it.type == WatchedType.MOVIE }
        val episodes = items.filter { it.type == WatchedType.EPISODE }

        val body = buildJsonObject {
            if (movies.isNotEmpty()) {
                put(
                    "movies",
                    buildJsonArray {
                        movies.forEach { m ->
                            add(
                                buildJsonObject {
                                    putJsonObject("ids") { put("tmdb", m.tmdbId) }
                                }
                            )
                        }
                    }
                )
            }
            if (episodes.isNotEmpty()) {
                put(
                    "episodes",
                    buildJsonArray {
                        episodes.forEach { ep ->
                            add(
                                buildJsonObject {
                                    putJsonObject("ids") { put("tmdb", ep.tmdbId) }
                                }
                            )
                        }
                    }
                )
            }
        }

        return runCatching {
            val response = httpClient.post("$BASE_URL/sync/history") {
                traktHeaders(token)
                setBody(body.toString())
            }
            response.status.isSuccess()
        }.getOrDefault(false)
    }

    private fun io.ktor.client.request.HttpRequestBuilder.traktHeaders(token: String) {
        contentType(ContentType.Application.Json)
        header("trakt-api-version", "2")
        header("trakt-api-key", clientId)
        header(HttpHeaders.Authorization, "Bearer $token")
    }

    companion object {
        const val BASE_URL = "https://api.trakt.tv"
        const val DEFAULT_CLIENT_ID =
            "56ff1087e92704b9e2d9d03aa52b04eb6c29dd524fefa46b4e6fed147a6ffbbc"
        const val DEFAULT_CLIENT_SECRET =
            "ed3ce0de37e731e09ed8475a26c8358880b271940ea0109db6eddcff5d445930"
    }
}
