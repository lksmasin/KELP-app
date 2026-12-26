package page.kelp.updater

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.libtorrent4j.AnnounceEntry
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import page.kelp.core.diagnostics.KelpLogger
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.p2p.EmbeddedP2pEngine
import page.kelp.core.p2p.P2pEngineRegistry
import page.kelp.core.p2p.P2pMagnetHelper
import page.kelp.core.p2p.P2pSessionState
import page.kelp.core.p2p.P2pStreamRequest
import page.kelp.core.p2p.P2pStreamSession
import page.kelp.core.storage.AndroidSqlDriverContext
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Embedded libtorrent4j sequential streaming engine linked EXCLUSIVELY into the Android
 * `sideload` flavor (never included in Google Play `play` AAB builds).
 */
internal object AndroidSideloadP2pRegistrar {
    private val registered = AtomicBoolean(false)

    fun register() {
        if (registered.compareAndSet(false, true)) {
            P2pEngineRegistry.embeddedEngineFactory = { AndroidSideloadP2pEngine() }
        }
    }
}

private class AndroidSideloadP2pEngine : EmbeddedP2pEngine {
    private val sessionLock = Any()
    private var sessionManager: SessionManager? = null
    private val activeSessions = CopyOnWriteArrayList<AndroidLibtorrentStreamingSession>()

    private fun ensureSession(): SessionManager {
        synchronized(sessionLock) {
            val existing = sessionManager
            if (existing != null && existing.isRunning) return existing
            val mgr = SessionManager(false)
            mgr.start()
            sessionManager = mgr
            cleanupStaleCacheDirs()
            return mgr
        }
    }

    private fun cacheRootDir(): File {
        val ctx = AndroidSqlDriverContext.appContext
        val baseParent = ctx?.cacheDir ?: File(System.getProperty("java.io.tmpdir") ?: "/data/local/tmp")
        val base = File(baseParent, "kelp_p2p_stream_cache")
        if (!base.exists()) base.mkdirs()
        return base
    }

    private fun cleanupStaleCacheDirs() {
        runCatching {
            val root = cacheRootDir()
            val cutoff = System.currentTimeMillis() - 3L * 3600L * 1000L
            root.listFiles()?.forEach { dir ->
                if (dir.isDirectory && dir.lastModified() < cutoff) {
                    dir.deleteRecursively()
                }
            }
        }
    }

    override suspend fun openStream(
        request: P2pStreamRequest,
        onProgress: (P2pSessionState) -> Unit
    ): P2pStreamSession = withContext(Dispatchers.IO) {
        val mgr = ensureSession()
        val magnetUri = P2pMagnetHelper.buildCanonicalMagnetUri(request)
        val strings = KelpI18n.current

        onProgress(
            P2pSessionState(
                isActive = true,
                isConnecting = true,
                statusMessage = strings.p2pFetchingMetadataStatus
            )
        )

        val workId = "${request.infoHash?.take(12) ?: "p2p"}_${System.currentTimeMillis()}"
        val sessionDir = File(cacheRootDir(), workId).apply { mkdirs() }
        val metaTmpDir = File(sessionDir, "_meta").apply { mkdirs() }

        val metadataBytes = try {
            mgr.fetchMagnet(magnetUri, 35, metaTmpDir)
        } catch (t: Throwable) {
            sessionDir.deleteRecursively()
            throw t
        }
        metaTmpDir.deleteRecursively()

        if (metadataBytes == null || metadataBytes.isEmpty()) {
            sessionDir.deleteRecursively()
            throw IllegalStateException("P2P metadata timeout — no peers responded for torrent.")
        }

        val torrentInfo = TorrentInfo.bdecode(metadataBytes)
        val files = torrentInfo.files()
        val targetFileIdx = selectVideoFileIndex(torrentInfo, request.fileIdx)
        val fileSize = files.fileSize(targetFileIdx)
        val fileOffset = files.fileOffset(targetFileIdx)
        val fileRelPath = files.filePath(targetFileIdx)
        val pieceLength = torrentInfo.pieceLength().coerceAtLeast(16 * 1024)
        val firstPiece = files.pieceIndexAtFile(targetFileIdx).coerceIn(0, (torrentInfo.numPieces() - 1).coerceAtLeast(0))
        val lastPiece = files.lastPieceIndexAtFile(targetFileIdx).coerceIn(firstPiece, (torrentInfo.numPieces() - 1).coerceAtLeast(firstPiece))

        val priorities = Array(torrentInfo.numFiles()) { idx ->
            if (idx == targetFileIdx) Priority.DEFAULT else Priority.IGNORE
        }
        mgr.download(torrentInfo, sessionDir, null, priorities, null, TorrentFlags.SEQUENTIAL_DOWNLOAD)

        var handle: TorrentHandle? = null
        repeat(20) {
            handle = mgr.find(torrentInfo.infoHash())
            if (handle?.isValid == true) return@repeat
            delay(100L)
        }
        val activeHandle = handle?.takeIf { it.isValid }
            ?: run {
                sessionDir.deleteRecursively()
                throw IllegalStateException("Failed to initialize torrent handle.")
            }

        request.trackers.ifEmpty { P2pMagnetHelper.DEFAULT_PUBLIC_TRACKERS }.forEach { tr ->
            runCatching { activeHandle.addTracker(AnnounceEntry(tr)) }
        }
        activeHandle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
        activeHandle.resume()

        val headerPiecesEnd = (firstPiece + 5).coerceAtMost(lastPiece)
        for (p in firstPiece..headerPiecesEnd) {
            runCatching {
                activeHandle.piecePriority(p, Priority.TOP_PRIORITY)
                activeHandle.setPieceDeadline(p, (p - firstPiece) * 250)
            }
        }
        for (p in (lastPiece - 1).coerceAtLeast(firstPiece)..lastPiece) {
            runCatching {
                activeHandle.piecePriority(p, Priority.TOP_PRIORITY)
                activeHandle.setPieceDeadline(p, 400)
            }
        }

        val targetFile = File(sessionDir, fileRelPath)
        val session = AndroidLibtorrentStreamingSession(
            sessionManager = mgr,
            handle = activeHandle,
            saveDir = sessionDir,
            targetFile = targetFile,
            fileOffset = fileOffset,
            fileSize = fileSize,
            pieceLength = pieceLength,
            firstPiece = firstPiece,
            lastPiece = lastPiece,
            onStopped = { s -> activeSessions.remove(s) }
        )
        activeSessions.add(session)

        val warmupPieces = (firstPiece..(firstPiece + 1).coerceAtMost(lastPiece)).toList()
        val deadlineMs = System.currentTimeMillis() + 25_000L
        while (currentCoroutineContext().isActive && !session.isClosed()) {
            val status = runCatching { activeHandle.status() }.getOrNull()
            val readyCount = warmupPieces.count { p -> runCatching { activeHandle.havePiece(p) }.getOrDefault(false) }
            val progress = (readyCount.toFloat() / warmupPieces.size.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
            val snapshot = P2pSessionState(
                isActive = true,
                isConnecting = readyCount < warmupPieces.size,
                peers = status?.numPeers() ?: 0,
                seeders = status?.numSeeds() ?: 0,
                downloadSpeedBytesPerSec = (status?.downloadPayloadRate() ?: status?.downloadRate() ?: 0).toLong().coerceAtLeast(0L),
                bufferProgress = progress,
                statusMessage = strings.p2pConnectingStatus
            )
            session.publishState(snapshot)
            onProgress(snapshot)
            if (readyCount >= warmupPieces.size && targetFile.exists()) {
                break
            }
            if (System.currentTimeMillis() >= deadlineMs) {
                break
            }
            delay(400L)
        }

        if (!currentCoroutineContext().isActive) {
            session.stop()
            throw CancellationException("P2P startup cancelled")
        }

        session.startTelemetryLoop(onProgress)
        KelpLogger.info("P2P", "Android sideload streaming session ready on ${session.playableHttpUrl}")
        session
    }

    override fun shutdown() {
        val snapshot = activeSessions.toList()
        activeSessions.clear()
        snapshot.forEach { runCatching { it.stop() } }
        synchronized(sessionLock) {
            runCatching { sessionManager?.stop() }
            sessionManager = null
        }
    }

    private fun selectVideoFileIndex(ti: TorrentInfo, requestedIdx: Int?): Int {
        val count = ti.numFiles()
        if (count <= 0) return 0
        if (requestedIdx != null && requestedIdx in 0 until count) {
            return requestedIdx
        }
        val files = ti.files()
        var bestVideoIdx = -1
        var bestVideoSize = -1L
        var largestIdx = 0
        var largestSize = -1L
        for (i in 0 until count) {
            val size = files.fileSize(i)
            val name = files.fileName(i).lowercase()
            if (size > largestSize) {
                largestSize = size
                largestIdx = i
            }
            val isVideo = VIDEO_EXTENSIONS.any { name.endsWith(it) } && !name.contains("sample")
            if (isVideo && size > bestVideoSize) {
                bestVideoSize = size
                bestVideoIdx = i
            }
        }
        return if (bestVideoIdx >= 0) bestVideoIdx else largestIdx
    }

    companion object {
        private val VIDEO_EXTENSIONS = setOf(
            ".mkv", ".mp4", ".avi", ".m4v", ".mov", ".webm", ".ts", ".m2ts", ".mpg", ".mpeg", ".wmv"
        )
    }
}

private class AndroidLibtorrentStreamingSession(
    private val sessionManager: SessionManager,
    private val handle: TorrentHandle,
    private val saveDir: File,
    private val targetFile: File,
    private val fileOffset: Long,
    private val fileSize: Long,
    private val pieceLength: Int,
    private val firstPiece: Int,
    private val lastPiece: Int,
    private val onStopped: (AndroidLibtorrentStreamingSession) -> Unit
) : P2pStreamSession {

    private val closed = AtomicBoolean(false)
    private val _state = MutableStateFlow(P2pSessionState(isActive = true, isConnecting = true))
    override val state: StateFlow<P2pSessionState> = _state.asStateFlow()

    private val serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private val executor = Executors.newCachedThreadPool { r ->
        Thread(r, "kelp-p2p-http").apply { isDaemon = true }
    }
    private val telemetryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lastCursorPiece = AtomicLong(firstPiece.toLong())

    override val playableHttpUrl: String =
        "http://127.0.0.1:${serverSocket.localPort}/stream.${targetFile.extension.ifBlank { "mkv" }}"

    init {
        executor.execute { acceptLoop() }
    }

    fun isClosed(): Boolean = closed.get()

    fun publishState(snapshot: P2pSessionState) {
        if (!closed.get()) {
            _state.value = snapshot
        }
    }

    fun startTelemetryLoop(onProgress: (P2pSessionState) -> Unit) {
        telemetryScope.launch {
            while (isActive && !closed.get()) {
                val status = runCatching { handle.status() }.getOrNull()
                val cursor = lastCursorPiece.get().toInt().coerceIn(firstPiece, lastPiece)
                val windowEnd = (cursor + 5).coerceAtMost(lastPiece)
                var readyInWindow = 0
                val totalWindow = (windowEnd - cursor + 1).coerceAtLeast(1)
                for (p in cursor..windowEnd) {
                    if (runCatching { handle.havePiece(p) }.getOrDefault(false)) {
                        readyInWindow++
                    }
                }
                val bufProgress = (readyInWindow.toFloat() / totalWindow.toFloat()).coerceIn(0f, 1f)
                val snapshot = P2pSessionState(
                    isActive = true,
                    isConnecting = false,
                    peers = status?.numPeers() ?: 0,
                    seeders = status?.numSeeds() ?: 0,
                    downloadSpeedBytesPerSec = (status?.downloadPayloadRate() ?: status?.downloadRate() ?: 0).toLong().coerceAtLeast(0L),
                    bufferProgress = bufProgress,
                    statusMessage = null
                )
                _state.value = snapshot
                onProgress(snapshot)
                delay(1000L)
            }
        }
    }

    private fun acceptLoop() {
        while (!closed.get()) {
            val client = try {
                serverSocket.accept()
            } catch (_: SocketException) {
                break
            } catch (_: Throwable) {
                break
            }
            executor.execute { handleClient(client) }
        }
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            runCatching {
                s.soTimeout = 30_000
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.ISO_8859_1))
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(' ')
                val method = parts.getOrNull(0)?.uppercase() ?: "GET"

                var rangeHeader: String? = null
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Range:", ignoreCase = true)) {
                        rangeHeader = line.substringAfter(':').trim()
                    }
                }

                var rangeStart = 0L
                var rangeEnd = (fileSize - 1L).coerceAtLeast(0L)
                var isPartial = false

                if (!rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=", ignoreCase = true)) {
                    val spec = rangeHeader.substringAfter('=').substringBefore(',').trim()
                    val dashIdx = spec.indexOf('-')
                    if (dashIdx >= 0) {
                        val startStr = spec.substring(0, dashIdx).trim()
                        val endStr = spec.substring(dashIdx + 1).trim()
                        if (startStr.isEmpty() && endStr.isNotEmpty()) {
                            val suffix = endStr.toLongOrNull() ?: 0L
                            rangeStart = (fileSize - suffix).coerceAtLeast(0L)
                            rangeEnd = (fileSize - 1L).coerceAtLeast(0L)
                            isPartial = true
                        } else {
                            val parsedStart = startStr.toLongOrNull()
                            if (parsedStart != null) {
                                rangeStart = parsedStart.coerceIn(0L, (fileSize - 1L).coerceAtLeast(0L))
                                val parsedEnd = endStr.toLongOrNull()
                                rangeEnd = if (parsedEnd != null) {
                                    parsedEnd.coerceIn(rangeStart, (fileSize - 1L).coerceAtLeast(rangeStart))
                                } else {
                                    (fileSize - 1L).coerceAtLeast(rangeStart)
                                }
                                isPartial = true
                            }
                        }
                    }
                }

                val contentLength = if (fileSize > 0L) (rangeEnd - rangeStart + 1L).coerceAtLeast(0L) else 0L
                val mimeType = when (targetFile.extension.lowercase()) {
                    "mp4", "m4v" -> "video/mp4"
                    "mkv" -> "video/x-matroska"
                    "webm" -> "video/webm"
                    "avi" -> "video/x-msvideo"
                    "ts", "m2ts" -> "video/mp2t"
                    else -> "application/octet-stream"
                }

                val out = BufferedOutputStream(s.getOutputStream(), 64 * 1024)
                val statusLine = if (isPartial) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
                val headerText = buildString {
                    append(statusLine).append("\r\n")
                    append("Content-Type: ").append(mimeType).append("\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    append("Content-Length: ").append(contentLength).append("\r\n")
                    if (isPartial) {
                        append("Content-Range: bytes ").append(rangeStart).append('-').append(rangeEnd)
                            .append('/').append(fileSize).append("\r\n")
                    }
                    append("Connection: close\r\n\r\n")
                }
                out.write(headerText.toByteArray(Charsets.ISO_8859_1))
                out.flush()
                if (method == "HEAD" || contentLength <= 0L) return

                val buffer = ByteArray(64 * 1024)
                var currentPos = rangeStart
                var remaining = contentLength
                var raf: RandomAccessFile? = null
                try {
                    while (remaining > 0L && !closed.get()) {
                        val pieceIdx = pieceIndexForFilePos(currentPos)
                        lastCursorPiece.set(pieceIdx.toLong())
                        prioritizeWindow(pieceIdx)

                        if (!waitForPiece(pieceIdx)) return
                        if (raf == null) {
                            while (!targetFile.exists() && !closed.get()) {
                                Thread.sleep(80L)
                            }
                            if (closed.get() || !targetFile.exists()) return
                            raf = RandomAccessFile(targetFile, "r")
                        }

                        val pieceGlobalEnd = (pieceIdx.toLong() + 1L) * pieceLength.toLong()
                        val bytesAvailableInPiece = (pieceGlobalEnd - (fileOffset + currentPos))
                            .coerceAtLeast(1L)
                            .coerceAtMost(remaining)
                            .coerceAtMost(buffer.size.toLong())
                            .toInt()

                        raf.seek(currentPos)
                        val read = raf.read(buffer, 0, bytesAvailableInPiece)
                        if (read <= 0) {
                            Thread.sleep(50L)
                            continue
                        }
                        out.write(buffer, 0, read)
                        out.flush()
                        currentPos += read.toLong()
                        remaining -= read.toLong()
                    }
                } finally {
                    runCatching { raf?.close() }
                }
            }
        }
    }

    private fun pieceIndexForFilePos(posInFile: Long): Int {
        val globalByte = fileOffset + posInFile.coerceAtLeast(0L)
        return (globalByte / pieceLength.toLong()).toInt().coerceIn(firstPiece, lastPiece)
    }

    private fun prioritizeWindow(startPiece: Int) {
        val endPiece = (startPiece + 10).coerceAtMost(lastPiece)
        for (p in startPiece..endPiece) {
            runCatching {
                if (!handle.havePiece(p)) {
                    val prio = if (p <= startPiece + 3) Priority.TOP_PRIORITY else Priority.SIX
                    handle.piecePriority(p, prio)
                    handle.setPieceDeadline(p, (p - startPiece) * 200)
                }
            }
        }
    }

    private fun waitForPiece(pieceIdx: Int): Boolean {
        val startMs = System.currentTimeMillis()
        while (!closed.get()) {
            if (runCatching { handle.havePiece(pieceIdx) }.getOrDefault(false)) {
                return true
            }
            if (System.currentTimeMillis() - startMs > 45_000L) {
                return false
            }
            try {
                Thread.sleep(100L)
            } catch (_: InterruptedException) {
                return false
            }
        }
        return false
    }

    override fun stop() {
        if (!closed.compareAndSet(false, true)) return
        _state.value = P2pSessionState(isActive = false)
        runCatching { telemetryScope.cancel() }
        runCatching { serverSocket.close() }
        runCatching { executor.shutdownNow() }
        runCatching {
            if (handle.isValid) {
                sessionManager.remove(handle)
            }
        }
        runCatching { saveDir.deleteRecursively() }
        onStopped(this)
    }
}
