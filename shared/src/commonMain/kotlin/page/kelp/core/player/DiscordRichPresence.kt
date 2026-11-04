package page.kelp.core.player

import kotlinx.serialization.Serializable

@Serializable
data class DiscordActivityPayload(
    val details: String,
    val state: String,
    val posterUrl: String? = null,
    val isPlaying: Boolean = true,
    val startEpochSeconds: Long? = null
)

interface DiscordRichPresenceService {
    val isSupported: Boolean
    fun updateActivity(activity: DiscordActivityPayload)
    fun clearActivity()
}

expect fun createDiscordRichPresenceService(
    appId: String = "1483183759812464843"
): DiscordRichPresenceService
