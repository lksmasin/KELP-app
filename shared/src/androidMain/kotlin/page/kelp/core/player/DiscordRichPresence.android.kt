package page.kelp.core.player

class NoOpAndroidDiscordRpc : DiscordRichPresenceService {
    override val isSupported: Boolean = false
    override fun updateActivity(activity: DiscordActivityPayload) {}
    override fun clearActivity() {}
}

actual fun createDiscordRichPresenceService(appId: String): DiscordRichPresenceService =
    NoOpAndroidDiscordRpc()
