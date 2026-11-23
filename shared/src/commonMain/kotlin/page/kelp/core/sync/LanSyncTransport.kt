package page.kelp.core.sync

import kotlinx.serialization.Serializable

@Serializable
data class LanBeaconPacket(
    val v: Int = 1,
    val gidHash: String,
    val deviceId: String,
    val name: String,
    val platform: SyncPlatformKind,
    val port: Int
)

/**
 * Platform LAN P2P transport (lightweight embedded HTTP/1.1 ServerSocket + UDP LAN discovery).
 * Runs natively on Android TV, Android Mobile, and Linux/Windows Desktop with zero server dependencies.
 */
interface LanSyncServerHandle {
    val boundPort: Int
    fun stop()
}

interface LanSyncTransport {
    fun startServer(
        preferredPort: Int = DEFAULT_LAN_HTTP_PORT,
        beaconProvider: () -> LanBeaconPacket?,
        onExchangeRequest: suspend (EncryptedSyncEnvelope) -> EncryptedSyncEnvelope?,
        onRemoteOpenRequest: suspend (EncryptedRemoteOpenEnvelope) -> Boolean,
        onPeerDiscovered: (LanBeaconPacket, String) -> Unit
    ): LanSyncServerHandle?

    suspend fun exchangeWithPeer(
        host: String,
        port: Int,
        localEnvelope: EncryptedSyncEnvelope
    ): EncryptedSyncEnvelope?

    suspend fun sendRemoteOpen(
        host: String,
        port: Int,
        envelope: EncryptedRemoteOpenEnvelope
    ): Boolean

    companion object {
        const val DEFAULT_LAN_HTTP_PORT = 48155
        const val DEFAULT_LAN_BEACON_PORT = 48156
        const val DEFAULT_MULTICAST_GROUP = "239.255.77.77"
    }
}

expect fun createPlatformLanSyncTransport(): LanSyncTransport
