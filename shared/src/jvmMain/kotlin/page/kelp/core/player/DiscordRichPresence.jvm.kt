package page.kelp.core.player

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.io.RandomAccessFile
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SocketChannel
import java.util.UUID

/**
 * Native Desktop Discord Rich Presence IPC client (Linux Unix domain socket & Windows Named Pipe).
 */
class DesktopDiscordRichPresenceService(
    private val appId: String
) : DiscordRichPresenceService {

    override val isSupported: Boolean = true

    @Volatile
    var lastSentActivity: DiscordActivityPayload? = null
        private set

    override fun updateActivity(activity: DiscordActivityPayload) {
        lastSentActivity = activity
        val payloadJson = buildSetActivityFrameJson(activity)
        runCatching { sendIpcPayload(payloadJson) }
    }

    override fun clearActivity() {
        lastSentActivity = null
    }

    internal fun buildSetActivityFrameJson(activity: DiscordActivityPayload): String =
        buildJsonObject {
            put("cmd", "SET_ACTIVITY")
            put("nonce", UUID.randomUUID().toString())
            putJsonObject("args") {
                put("pid", ProcessHandle.current().pid())
                putJsonObject("activity") {
                    put("details", activity.details)
                    put("state", activity.state)
                    activity.startEpochSeconds?.let { startSec ->
                        putJsonObject("timestamps") {
                            put("start", startSec)
                        }
                    }
                    putJsonObject("assets") {
                        put("large_image", activity.posterUrl ?: "kelp_logo")
                        put("large_text", "KELP Media Center")
                        put("small_image", if (activity.isPlaying) "play_icon" else "pause_icon")
                        val s = page.kelp.core.i18n.KelpI18n.current
                        put("small_text", if (activity.isPlaying) s.discordPlaying else s.discordPaused)
                    }
                }
            }
        }.toString()

    private fun sendIpcPayload(activityFrameJson: String) {
        val osName = System.getProperty("os.name").orEmpty().lowercase()
        val handshakeJson = """{"v":1,"client_id":"$appId"}"""

        if (osName.contains("win")) {
            for (i in 0..3) {
                val pipePath = """\\?\pipe\discord-ipc-$i"""
                val pipeFile = File(pipePath)
                if (pipeFile.exists()) {
                    RandomAccessFile(pipeFile, "rw").use { raf ->
                        raf.write(encodeDiscordIpcFrame(0, handshakeJson))
                        raf.write(encodeDiscordIpcFrame(1, activityFrameJson))
                    }
                    return
                }
            }
        } else {
            val runtimeDirs = listOfNotNull(
                System.getenv("XDG_RUNTIME_DIR"),
                System.getenv("TMPDIR"),
                "/tmp"
            )
            for (dir in runtimeDirs) {
                for (i in 0..3) {
                    val sockFile = File(dir, "discord-ipc-$i")
                    if (sockFile.exists()) {
                        SocketChannel.open(StandardProtocolFamily.UNIX).use { channel ->
                            channel.connect(UnixDomainSocketAddress.of(sockFile.toPath()))
                            channel.write(ByteBuffer.wrap(encodeDiscordIpcFrame(0, handshakeJson)))
                            channel.write(ByteBuffer.wrap(encodeDiscordIpcFrame(1, activityFrameJson)))
                        }
                        return
                    }
                }
            }
        }
    }

    companion object {
        internal fun encodeDiscordIpcFrame(opcode: Int, jsonPayload: String): ByteArray {
            val payloadBytes = jsonPayload.toByteArray(Charsets.UTF_8)
            val buffer = ByteBuffer.allocate(8 + payloadBytes.size).order(ByteOrder.LITTLE_ENDIAN)
            buffer.putInt(opcode)
            buffer.putInt(payloadBytes.size)
            buffer.put(payloadBytes)
            return buffer.array()
        }
    }
}

actual fun createDiscordRichPresenceService(appId: String): DiscordRichPresenceService =
    DesktopDiscordRichPresenceService(appId)
