package page.kelp.core.sync

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import page.kelp.core.addon.StremioAddonClient
import page.kelp.core.storage.AndroidSqlDriverContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private class JvmSocketLanSyncTransport(
    private val json: Json = StremioAddonClient.DefaultStremioJson
) : LanSyncTransport {

    override fun startServer(
        preferredPort: Int,
        beaconProvider: () -> LanBeaconPacket?,
        onExchangeRequest: suspend (EncryptedSyncEnvelope) -> EncryptedSyncEnvelope?,
        onRemoteOpenRequest: suspend (EncryptedRemoteOpenEnvelope) -> Boolean,
        onPeerDiscovered: (LanBeaconPacket, String) -> Unit
    ): LanSyncServerHandle? {
        val serverSocket = runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(preferredPort))
            }
        }.getOrElse {
            runCatching {
                ServerSocket(0).apply { reuseAddress = true }
            }.getOrNull()
        } ?: return null

        val running = AtomicBoolean(true)
        val executor = Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "kelp-lan-sync").apply { isDaemon = true }
        }
        val boundPort = serverSocket.localPort

        // 1. HTTP/1.1 accept loop
        executor.execute {
            while (running.get() && !serverSocket.isClosed) {
                val client = runCatching { serverSocket.accept() }.getOrNull() ?: continue
                executor.execute {
                    handleHttpClient(
                        socket = client,
                        beaconProvider = beaconProvider,
                        onExchangeRequest = onExchangeRequest,
                        onRemoteOpenRequest = onRemoteOpenRequest
                    )
                }
            }
        }

        // 2. Acquire Android Wi-Fi MulticastLock so the Wi-Fi chip does not drop UDP discovery packets
        val multicastLock = runCatching {
            val wm = AndroidSqlDriverContext.appContext
                ?.applicationContext
                ?.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            wm?.createMulticastLock("kelp-lan-sync")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        // 2b. UDP Multicast / Broadcast discovery listener
        val multicastSocket = runCatching {
            MulticastSocket(LanSyncTransport.DEFAULT_LAN_BEACON_PORT).apply {
                reuseAddress = true
                soTimeout = 2000
                runCatching {
                    @Suppress("DEPRECATION")
                    joinGroup(InetAddress.getByName(LanSyncTransport.DEFAULT_MULTICAST_GROUP))
                }
            }
        }.getOrNull()

        if (multicastSocket != null) {
            executor.execute {
                val buf = ByteArray(2048)
                while (running.get() && !multicastSocket.isClosed) {
                    val packet = DatagramPacket(buf, buf.size)
                    val received = runCatching {
                        multicastSocket.receive(packet)
                        true
                    }.getOrDefault(false)
                    if (!received || packet.length <= 0) continue
                    val raw = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val beacon = runCatching {
                        json.decodeFromString(LanBeaconPacket.serializer(), raw)
                    }.getOrNull() ?: continue
                    val localBeacon = beaconProvider()
                    if (localBeacon != null && beacon.deviceId == localBeacon.deviceId) continue
                    val senderIp = packet.address?.hostAddress?.takeIf { it.isNotBlank() } ?: continue
                    if (beacon.port in 1..65535) {
                        onPeerDiscovered(beacon, senderIp)
                    }
                }
            }
        }

        // 3. Periodic UDP beacon announcer (every 8 seconds)
        executor.execute {
            val sendSocket = runCatching {
                DatagramSocket().apply { broadcast = true }
            }.getOrNull()
            try {
                while (running.get()) {
                    val beacon = beaconProvider()?.copy(port = boundPort)
                    if (beacon != null && sendSocket != null) {
                        val payload = json.encodeToString(LanBeaconPacket.serializer(), beacon)
                            .toByteArray(Charsets.UTF_8)
                        runCatching {
                            val groupAddr = InetAddress.getByName(LanSyncTransport.DEFAULT_MULTICAST_GROUP)
                            sendSocket.send(
                                DatagramPacket(payload, payload.size, groupAddr, LanSyncTransport.DEFAULT_LAN_BEACON_PORT)
                            )
                        }
                        runCatching {
                            val bcastAddr = InetAddress.getByName("255.255.255.255")
                            sendSocket.send(
                                DatagramPacket(payload, payload.size, bcastAddr, LanSyncTransport.DEFAULT_LAN_BEACON_PORT)
                            )
                        }
                    }
                    try {
                        Thread.sleep(8_000L)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            } finally {
                runCatching { sendSocket?.close() }
            }
        }

        return object : LanSyncServerHandle {
            override val boundPort: Int = boundPort
            override fun stop() {
                if (running.compareAndSet(true, false)) {
                    runCatching { serverSocket.close() }
                    runCatching { multicastSocket?.close() }
                    runCatching { if (multicastLock?.isHeld == true) multicastLock.release() }
                    runCatching { executor.shutdownNow() }
                }
            }
        }
    }

    private fun handleHttpClient(
        socket: Socket,
        beaconProvider: () -> LanBeaconPacket?,
        onExchangeRequest: suspend (EncryptedSyncEnvelope) -> EncryptedSyncEnvelope?,
        onRemoteOpenRequest: suspend (EncryptedRemoteOpenEnvelope) -> Boolean
    ) {
        socket.use { s ->
            runCatching {
                s.soTimeout = 10_000
                val input = BufferedInputStream(s.getInputStream())
                val requestLine = readAsciiLine(input) ?: return
                val parts = requestLine.split(' ')
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val path = parts[1].substringBefore('?')

                var contentLength = 0
                while (true) {
                    val headerLine = readAsciiLine(input) ?: break
                    if (headerLine.isEmpty()) break
                    val colon = headerLine.indexOf(':')
                    if (colon > 0) {
                        val name = headerLine.substring(0, colon).trim()
                        val value = headerLine.substring(colon + 1).trim()
                        if (name.equals("Content-Length", ignoreCase = true)) {
                            contentLength = value.toIntOrNull()?.coerceIn(0, MAX_BODY_BYTES) ?: 0
                        }
                    }
                }

                val bodyBytes = if (contentLength > 0) readExactBytes(input, contentLength) else ByteArray(0)
                val bodyText = bodyBytes.toString(Charsets.UTF_8)

                when {
                    method == "GET" && path == "/kelp-sync/v1/ping" -> {
                        val beacon = beaconProvider()
                        if (beacon != null) {
                            writeHttpResponse(
                                s,
                                200,
                                "OK",
                                json.encodeToString(LanBeaconPacket.serializer(), beacon)
                            )
                        } else {
                            writeHttpResponse(s, 503, "Service Unavailable", """{"error":"sync_disabled"}""")
                        }
                    }

                    method == "POST" && path == "/kelp-sync/v1/exchange" -> {
                        val incoming = runCatching {
                            json.decodeFromString(EncryptedSyncEnvelope.serializer(), bodyText)
                        }.getOrNull()
                        if (incoming == null) {
                            writeHttpResponse(s, 400, "Bad Request", """{"error":"invalid_envelope"}""")
                            return
                        }
                        val reply = runBlocking { onExchangeRequest(incoming) }
                        if (reply != null) {
                            writeHttpResponse(
                                s,
                                200,
                                "OK",
                                json.encodeToString(EncryptedSyncEnvelope.serializer(), reply)
                            )
                        } else {
                            writeHttpResponse(s, 403, "Forbidden", """{"error":"rejected"}""")
                        }
                    }

                    method == "POST" && path == "/kelp-sync/v1/remote-open" -> {
                        val incoming = runCatching {
                            json.decodeFromString(EncryptedRemoteOpenEnvelope.serializer(), bodyText)
                        }.getOrNull()
                        if (incoming == null) {
                            writeHttpResponse(s, 400, "Bad Request", """{"error":"invalid_remote_open"}""")
                            return
                        }
                        val accepted = runBlocking { onRemoteOpenRequest(incoming) }
                        if (accepted) {
                            writeHttpResponse(s, 200, "OK", """{"ok":true}""")
                        } else {
                            writeHttpResponse(s, 403, "Forbidden", """{"ok":false}""")
                        }
                    }

                    else -> writeHttpResponse(s, 404, "Not Found", """{"error":"not_found"}""")
                }
            }
        }
    }

    override suspend fun exchangeWithPeer(
        host: String,
        port: Int,
        localEnvelope: EncryptedSyncEnvelope
    ): EncryptedSyncEnvelope? = withContext(Dispatchers.IO) {
        runCatching {
            val url = URI("http://$host:$port/kelp-sync/v1/exchange").toURL()
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 3_500
                readTimeout = 8_000
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            try {
                val payload = json.encodeToString(EncryptedSyncEnvelope.serializer(), localEnvelope)
                    .toByteArray(Charsets.UTF_8)
                conn.setFixedLengthStreamingMode(payload.size)
                conn.outputStream.use { it.write(payload) }
                if (conn.responseCode !in 200..299) return@runCatching null
                val respText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                json.decodeFromString(EncryptedSyncEnvelope.serializer(), respText)
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    override suspend fun sendRemoteOpen(
        host: String,
        port: Int,
        envelope: EncryptedRemoteOpenEnvelope
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val url = URI("http://$host:$port/kelp-sync/v1/remote-open").toURL()
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 3_000
                readTimeout = 5_000
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            try {
                val payload = json.encodeToString(EncryptedRemoteOpenEnvelope.serializer(), envelope)
                    .toByteArray(Charsets.UTF_8)
                conn.setFixedLengthStreamingMode(payload.size)
                conn.outputStream.use { it.write(payload) }
                conn.responseCode in 200..299
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)
    }

    private fun readAsciiLine(input: BufferedInputStream): String? {
        val out = ByteArrayOutputStream()
        var sawAny = false
        while (true) {
            val b = input.read()
            if (b < 0) return if (sawAny) out.toString(Charsets.UTF_8.name()) else null
            sawAny = true
            if (b == '\n'.code) break
            if (b != '\r'.code) out.write(b)
            if (out.size() > 8192) break
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun readExactBytes(input: BufferedInputStream, length: Int): ByteArray {
        val out = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val r = input.read(out, offset, length - offset)
            if (r < 0) break
            offset += r
        }
        return if (offset == length) out else out.copyOf(offset)
    }

    private fun writeHttpResponse(socket: Socket, code: Int, reason: String, bodyJson: String) {
        val bodyBytes = bodyJson.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ").append(bodyBytes.size).append("\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(Charsets.UTF_8)
        socket.getOutputStream().apply {
            write(headers)
            write(bodyBytes)
            flush()
        }
    }

    companion object {
        private const val MAX_BODY_BYTES = 2 * 1024 * 1024
    }
}

actual fun createPlatformLanSyncTransport(): LanSyncTransport = JvmSocketLanSyncTransport()
