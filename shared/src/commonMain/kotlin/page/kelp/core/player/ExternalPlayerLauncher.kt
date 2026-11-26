package page.kelp.core.player

data class ExternalPlayerApp(
    val id: String,
    val displayName: String,
    val packageOrCommand: String
)

data class ExternalPlayerRequest(
    val url: String,
    val title: String,
    val headers: Map<String, String> = emptyMap(),
    val startPositionMs: Long = 0L,
    val targetAppId: String? = null
)

data class ExternalPlayerResult(
    val launched: Boolean,
    val playerName: String? = null,
    val errorMessage: String? = null
)

expect fun detectInstalledExternalPlayers(): List<ExternalPlayerApp>
expect fun launchExternalPlayer(request: ExternalPlayerRequest): ExternalPlayerResult
