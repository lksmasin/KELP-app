package page.kelp.desktop

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SocketChannel
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import page.kelp.core.diagnostics.KelpLogger

data class DesktopMediaKeyActions(
    val onPlayPause: () -> Unit,
    val onPlay: () -> Unit,
    val onPause: () -> Unit,
    val onStop: () -> Unit,
    val onNext: () -> Unit,
    val onPrevious: () -> Unit
)

data class DesktopMediaPlaybackMeta(
    val hasMedia: Boolean = false,
    val isPlaying: Boolean = false,
    val title: String = "",
    val subtitle: String = ""
)

/**
 * Cross-platform native OS Media Keys integration for Desktop:
 * - **Linux:** Pure-Kotlin MPRIS2 D-Bus server (`org.mpris.MediaPlayer2.kelp`) over Unix domain socket
 *   so hardware media keys, GNOME/KDE panels, Bluetooth headsets, and `playerctl` control KELP natively.
 * - **Windows:** Global Win32 `RegisterHotKey` listener for `VK_MEDIA_PLAY_PAUSE`, `VK_MEDIA_STOP`,
 *   `VK_MEDIA_NEXT_TRACK`, and `VK_MEDIA_PREV_TRACK` via JNA.
 */
class DesktopMediaKeysBridge(
    private val actions: DesktopMediaKeyActions
) {
    private val isLinux = System.getProperty("os.name").orEmpty().lowercase().contains("linux")
    private val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")

    private var linuxMpris: LinuxMpris2Server? = null
    private var windowsHotkeys: WindowsMediaHotkeysServer? = null

    fun start() {
        when {
            isLinux -> {
                linuxMpris = LinuxMpris2Server(actions).also { it.start() }
            }
            isWindows -> {
                windowsHotkeys = WindowsMediaHotkeysServer(actions).also { it.start() }
            }
        }
    }

    fun updateState(meta: DesktopMediaPlaybackMeta) {
        linuxMpris?.updateState(meta)
    }

    fun stop() {
        linuxMpris?.stop()
        linuxMpris = null
        windowsHotkeys?.stop()
        windowsHotkeys = null
    }
}

// =============================================================================
// Windows Global Media Keys via Win32 RegisterHotKey
// =============================================================================

@Structure.FieldOrder("x", "y")
internal open class WinPoint : Structure() {
    @JvmField var x: Int = 0
    @JvmField var y: Int = 0
}

@Structure.FieldOrder("hwnd", "message", "wParam", "lParam", "time", "pt")
internal open class WinMsg : Structure() {
    @JvmField var hwnd: Pointer? = null
    @JvmField var message: Int = 0
    @JvmField var wParam: Pointer? = null
    @JvmField var lParam: Pointer? = null
    @JvmField var time: Int = 0
    @JvmField var pt: WinPoint = WinPoint()
}

private interface User32MediaKeysLib : Library {
    fun RegisterHotKey(hWnd: Pointer?, id: Int, fsModifiers: Int, vk: Int): Boolean
    fun UnregisterHotKey(hWnd: Pointer?, id: Int): Boolean
    fun GetMessageW(lpMsg: WinMsg, hWnd: Pointer?, wMsgFilterMin: Int, wMsgFilterMax: Int): Int
    fun PostThreadMessageW(idThread: Int, msg: Int, wParam: Pointer?, lParam: Pointer?): Boolean

    companion object {
        const val WM_HOTKEY = 0x0312
        const val WM_QUIT = 0x0012
        const val MOD_NOREPEAT = 0x4000
        const val VK_MEDIA_NEXT_TRACK = 0xB0
        const val VK_MEDIA_PREV_TRACK = 0xB1
        const val VK_MEDIA_STOP = 0xB2
        const val VK_MEDIA_PLAY_PAUSE = 0xB3

        val INSTANCE: User32MediaKeysLib? by lazy {
            runCatching { Native.load("user32", User32MediaKeysLib::class.java) }.getOrNull()
        }
    }
}

private interface Kernel32ThreadLib : Library {
    fun GetCurrentThreadId(): Int

    companion object {
        val INSTANCE: Kernel32ThreadLib? by lazy {
            runCatching { Native.load("kernel32", Kernel32ThreadLib::class.java) }.getOrNull()
        }
    }
}

private class WindowsMediaHotkeysServer(
    private val actions: DesktopMediaKeyActions
) {
    private val running = AtomicBoolean(false)
    @Volatile private var winThreadId: Int = 0
    @Volatile private var worker: Thread? = null

    fun start() {
        val user32 = User32MediaKeysLib.INSTANCE ?: return
        val kernel32 = Kernel32ThreadLib.INSTANCE ?: return
        if (!running.compareAndSet(false, true)) return

        worker = Thread({
            winThreadId = runCatching { kernel32.GetCurrentThreadId() }.getOrDefault(0)
            val registered = mutableListOf<Int>()
            val bindings = listOf(
                1 to User32MediaKeysLib.VK_MEDIA_PLAY_PAUSE,
                2 to User32MediaKeysLib.VK_MEDIA_STOP,
                3 to User32MediaKeysLib.VK_MEDIA_NEXT_TRACK,
                4 to User32MediaKeysLib.VK_MEDIA_PREV_TRACK
            )
            for ((id, vk) in bindings) {
                if (runCatching { user32.RegisterHotKey(null, id, User32MediaKeysLib.MOD_NOREPEAT, vk) }.getOrDefault(false)) {
                    registered += id
                }
            }
            if (registered.isNotEmpty()) {
                KelpLogger.info("MEDIA_KEYS", "Registered ${registered.size} Windows media hotkeys")
                val msg = WinMsg()
                while (running.get()) {
                    val res = runCatching { user32.GetMessageW(msg, null, 0, 0) }.getOrDefault(0)
                    if (res <= 0) break
                    if (msg.message == User32MediaKeysLib.WM_HOTKEY) {
                        val id = Pointer.nativeValue(msg.wParam).toInt()
                        when (id) {
                            1 -> actions.onPlayPause()
                            2 -> actions.onStop()
                            3 -> actions.onNext()
                            4 -> actions.onPrevious()
                        }
                    }
                }
            }
            for (id in registered) {
                runCatching { user32.UnregisterHotKey(null, id) }
            }
        }, "kelp-win-media-keys").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        val tid = winThreadId
        if (tid != 0) {
            runCatching {
                User32MediaKeysLib.INSTANCE?.PostThreadMessageW(tid, User32MediaKeysLib.WM_QUIT, null, null)
            }
        }
        worker?.interrupt()
        worker = null
    }
}

// =============================================================================
// Linux MPRIS2 D-Bus Server over Unix Domain Socket (Pure Kotlin, Zero Native Deps)
// =============================================================================

internal data class DbusMessage(
    val type: Byte,
    val flags: Byte = 0,
    val serial: Int = 0,
    val path: String? = null,
    val iface: String? = null,
    val member: String? = null,
    val errorName: String? = null,
    val replySerial: Int? = null,
    val destination: String? = null,
    val sender: String? = null,
    val signature: String = "",
    val body: ByteArray = ByteArray(0)
)

internal object DbusWireCodec {
    const val TYPE_METHOD_CALL: Byte = 1
    const val TYPE_METHOD_RETURN: Byte = 2
    const val TYPE_ERROR: Byte = 3
    const val TYPE_SIGNAL: Byte = 4

    const val FIELD_PATH: Byte = 1
    const val FIELD_INTERFACE: Byte = 2
    const val FIELD_MEMBER: Byte = 3
    const val FIELD_ERROR_NAME: Byte = 4
    const val FIELD_REPLY_SERIAL: Byte = 5
    const val FIELD_DESTINATION: Byte = 6
    const val FIELD_SENDER: Byte = 7
    const val FIELD_SIGNATURE: Byte = 8

    class Writer {
        private val out = ByteArrayOutputStream()

        val size: Int get() = out.size()

        fun align(boundary: Int) {
            val rem = out.size() % boundary
            if (rem != 0) {
                repeat(boundary - rem) { out.write(0) }
            }
        }

        fun writeByte(v: Byte) {
            out.write(v.toInt() and 0xFF)
        }

        fun writeBoolean(v: Boolean) {
            writeUInt32(if (v) 1 else 0)
        }

        fun writeUInt32(v: Int) {
            align(4)
            out.write(v and 0xFF)
            out.write((v ushr 8) and 0xFF)
            out.write((v ushr 16) and 0xFF)
            out.write((v ushr 24) and 0xFF)
        }

        fun writeInt64(v: Long) {
            align(8)
            for (shift in 0..56 step 8) {
                out.write(((v ushr shift) and 0xFFL).toInt())
            }
        }

        fun writeDouble(v: Double) = writeInt64(v.toBits())

        fun writeString(s: String) {
            val bytes = s.toByteArray(StandardCharsets.UTF_8)
            writeUInt32(bytes.size)
            out.write(bytes)
            out.write(0)
        }

        fun writeObjectPath(p: String) = writeString(p)

        fun writeSignature(sig: String) {
            val bytes = sig.toByteArray(StandardCharsets.UTF_8)
            writeByte(bytes.size.toByte())
            out.write(bytes)
            out.write(0)
        }

        fun writeVariantString(value: String) {
            writeSignature("s")
            writeString(value)
        }

        fun writeVariantObjectPath(value: String) {
            writeSignature("o")
            writeObjectPath(value)
        }

        fun writeVariantBoolean(value: Boolean) {
            writeSignature("b")
            writeBoolean(value)
        }

        fun writeVariantDouble(value: Double) {
            writeSignature("d")
            writeDouble(value)
        }

        fun writeVariantStringArray(values: List<String>) {
            writeSignature("as")
            writeArray(4) {
                values.forEach { writeString(it) }
            }
        }

        fun writeArray(elementAlignment: Int, block: Writer.() -> Unit) {
            align(4)
            val tmp = Writer()
            tmp.block()
            val elemBytes = tmp.toByteArray()
            writeUInt32(elemBytes.size)
            align(elementAlignment)
            out.write(elemBytes)
        }

        fun writeDictEntry(key: String, writeValue: Writer.() -> Unit) {
            align(8)
            writeString(key)
            writeValue()
        }

        fun writeRawBytes(bytes: ByteArray) {
            out.write(bytes)
        }

        fun toByteArray(): ByteArray = out.toByteArray()
    }

    class Reader(private val data: ByteArray, private val littleEndian: Boolean = true) {
        var pos: Int = 0
            private set

        fun align(boundary: Int) {
            val rem = pos % boundary
            if (rem != 0) pos += (boundary - rem)
        }

        fun readByte(): Byte = data[pos++]

        fun readUInt32(): Int {
            align(4)
            val b0 = data[pos++].toInt() and 0xFF
            val b1 = data[pos++].toInt() and 0xFF
            val b2 = data[pos++].toInt() and 0xFF
            val b3 = data[pos++].toInt() and 0xFF
            return if (littleEndian) {
                b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
            } else {
                (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
            }
        }

        fun readString(): String {
            val len = readUInt32()
            val str = String(data, pos, len, StandardCharsets.UTF_8)
            pos += len + 1 // skip NUL terminator
            return str
        }

        fun readSignature(): String {
            val len = readByte().toInt() and 0xFF
            val str = String(data, pos, len, StandardCharsets.UTF_8)
            pos += len + 1
            return str
        }

        fun hasRemaining(): Boolean = pos < data.size
    }

    fun encodeMessage(msg: DbusMessage): ByteArray {
        val fieldsWriter = Writer()
        fun addStringField(code: Byte, sig: String, value: String?) {
            if (value == null) return
            fieldsWriter.align(8)
            fieldsWriter.writeByte(code)
            fieldsWriter.writeSignature(sig)
            if (sig == "g") fieldsWriter.writeSignature(value) else fieldsWriter.writeString(value)
        }
        addStringField(FIELD_PATH, "o", msg.path)
        addStringField(FIELD_INTERFACE, "s", msg.iface)
        addStringField(FIELD_MEMBER, "s", msg.member)
        addStringField(FIELD_ERROR_NAME, "s", msg.errorName)
        if (msg.replySerial != null) {
            fieldsWriter.align(8)
            fieldsWriter.writeByte(FIELD_REPLY_SERIAL)
            fieldsWriter.writeSignature("u")
            fieldsWriter.writeUInt32(msg.replySerial)
        }
        addStringField(FIELD_DESTINATION, "s", msg.destination)
        if (msg.signature.isNotEmpty()) {
            addStringField(FIELD_SIGNATURE, "g", msg.signature)
        }
        val fieldsBytes = fieldsWriter.toByteArray()

        val header = Writer()
        header.writeByte('l'.code.toByte()) // little-endian
        header.writeByte(msg.type)
        header.writeByte(msg.flags)
        header.writeByte(1) // protocol version 1
        header.writeUInt32(msg.body.size)
        header.writeUInt32(msg.serial)
        header.writeUInt32(fieldsBytes.size)
        header.writeRawBytes(fieldsBytes)
        header.align(8)
        header.writeRawBytes(msg.body)
        return header.toByteArray()
    }

    fun decodeHeaderAndReadBody(readExact: (Int) -> ByteArray?): DbusMessage? {
        val fixed = readExact(16) ?: return null
        val littleEndian = fixed[0] == 'l'.code.toByte()
        val type = fixed[1]
        val flags = fixed[2]
        val hdrReader = Reader(fixed, littleEndian)
        hdrReader.readByte(); hdrReader.readByte(); hdrReader.readByte(); hdrReader.readByte()
        val bodyLen = hdrReader.readUInt32()
        val serial = hdrReader.readUInt32()
        val fieldsLen = hdrReader.readUInt32()
        if (bodyLen < 0 || bodyLen > 4 * 1024 * 1024 || fieldsLen < 0 || fieldsLen > 1024 * 1024) return null

        val pad = (8 - ((16 + fieldsLen) % 8)) % 8
        val fieldsAndPad = readExact(fieldsLen + pad) ?: return null
        val body = if (bodyLen > 0) readExact(bodyLen) ?: return null else ByteArray(0)

        val fr = Reader(fieldsAndPad.copyOf(fieldsLen), littleEndian)
        var path: String? = null
        var iface: String? = null
        var member: String? = null
        var errorName: String? = null
        var replySerial: Int? = null
        var destination: String? = null
        var sender: String? = null
        var signature = ""

        while (fr.hasRemaining()) {
            fr.align(8)
            if (!fr.hasRemaining()) break
            val fieldCode = fr.readByte()
            val sig = fr.readSignature()
            when (fieldCode) {
                FIELD_PATH -> path = fr.readString()
                FIELD_INTERFACE -> iface = fr.readString()
                FIELD_MEMBER -> member = fr.readString()
                FIELD_ERROR_NAME -> errorName = fr.readString()
                FIELD_REPLY_SERIAL -> replySerial = fr.readUInt32()
                FIELD_DESTINATION -> destination = fr.readString()
                FIELD_SENDER -> sender = fr.readString()
                FIELD_SIGNATURE -> signature = fr.readSignature()
                else -> {
                    when (sig) {
                        "s", "o" -> fr.readString()
                        "g" -> fr.readSignature()
                        "u", "i", "h" -> fr.readUInt32()
                        "y" -> fr.readByte()
                        else -> break
                    }
                }
            }
        }

        return DbusMessage(
            type = type,
            flags = flags,
            serial = serial,
            path = path,
            iface = iface,
            member = member,
            errorName = errorName,
            replySerial = replySerial,
            destination = destination,
            sender = sender,
            signature = signature,
            body = body
        )
    }

    fun parseUnixSocketPath(busAddress: String?): String? {
        if (!busAddress.isNullOrBlank()) {
            for (part in busAddress.split(';')) {
                val trimmed = part.trim()
                if (trimmed.startsWith("unix:")) {
                    for (kv in trimmed.removePrefix("unix:").split(',')) {
                        if (kv.startsWith("path=")) {
                            val raw = kv.removePrefix("path=")
                            return percentDecode(raw)
                        }
                    }
                }
            }
        }
        val runtimeDir = System.getenv("XDG_RUNTIME_DIR")?.takeIf { it.isNotBlank() } ?: return null
        val fallback = "$runtimeDir/bus"
        return fallback.takeIf { File(it).exists() }
    }

    private fun percentDecode(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            if (raw[i] == '%' && i + 2 < raw.length) {
                val hex = raw.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex != null) {
                    sb.append(hex.toChar())
                    i += 3
                    continue
                }
            }
            sb.append(raw[i])
            i++
        }
        return sb.toString()
    }
}

private class LinuxMpris2Server(
    private val actions: DesktopMediaKeyActions
) {
    private val running = AtomicBoolean(false)
    private val serialCounter = AtomicInteger(1)
    private val writeLock = Any()
    @Volatile private var channel: SocketChannel? = null
    @Volatile private var worker: Thread? = null
    @Volatile private var currentMeta = DesktopMediaPlaybackMeta()

    fun start() {
        val socketPath = DbusWireCodec.parseUnixSocketPath(System.getenv("DBUS_SESSION_BUS_ADDRESS")) ?: return
        if (!running.compareAndSet(false, true)) return

        worker = Thread({
            runCatching {
                val ch = SocketChannel.open(StandardProtocolFamily.UNIX)
                ch.connect(UnixDomainSocketAddress.of(socketPath))
                channel = ch
                if (!authenticateExternal(ch)) {
                    ch.close()
                    return@runCatching
                }
                sendHelloAndRequestMprisName(ch)
                KelpLogger.info("MEDIA_KEYS", "MPRIS2 D-Bus service registered as $MPRIS_BUS_NAME")
                readLoop(ch)
            }.onFailure { err ->
                if (running.get()) {
                    KelpLogger.warn("MEDIA_KEYS", "MPRIS2 D-Bus stopped: ${err.message}")
                }
            }
            runCatching { channel?.close() }
            channel = null
        }, "kelp-linux-mpris2").apply {
            isDaemon = true
            start()
        }
    }

    fun updateState(meta: DesktopMediaPlaybackMeta) {
        val prev = currentMeta
        currentMeta = meta
        val ch = channel ?: return
        if (!running.get() || prev == meta) return
        runCatching {
            val body = DbusWireCodec.Writer().apply {
                writeString(IFACE_PLAYER)
                writeArray(8) {
                    writeDictEntry("PlaybackStatus") { writeVariantString(playbackStatusString(meta)) }
                    writeDictEntry("Metadata") { writeMetadataVariant(meta) }
                }
                writeArray(4) {} // invalidated_properties
            }.toByteArray()
            sendMessage(
                ch,
                DbusMessage(
                    type = DbusWireCodec.TYPE_SIGNAL,
                    serial = serialCounter.getAndIncrement(),
                    path = MPRIS_OBJECT_PATH,
                    iface = IFACE_PROPERTIES,
                    member = "PropertiesChanged",
                    signature = "sa{sv}as",
                    body = body
                )
            )
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        runCatching { channel?.close() }
        channel = null
        worker?.interrupt()
        worker = null
    }

    private fun authenticateExternal(ch: SocketChannel): Boolean {
        val uidHex = resolveUnixUid().toByteArray(StandardCharsets.US_ASCII)
            .joinToString("") { "%02x".format(it) }
        val authCmd = "\u0000AUTH EXTERNAL $uidHex\r\n".toByteArray(StandardCharsets.US_ASCII)
        writeFully(ch, authCmd)
        val okLine = readAsciiLine(ch) ?: return false
        if (!okLine.startsWith("OK ")) return false
        writeFully(ch, "BEGIN\r\n".toByteArray(StandardCharsets.US_ASCII))
        return true
    }

    private fun resolveUnixUid(): String {
        runCatching {
            val status = File("/proc/self/status").readText()
            val uidLine = status.lines().firstOrNull { it.startsWith("Uid:") }
            val uid = uidLine?.substringAfter("Uid:")?.trim()?.split(Regex("\\s+"))?.firstOrNull()
            if (!uid.isNullOrBlank()) return uid
        }
        return "1000"
    }

    private fun sendHelloAndRequestMprisName(ch: SocketChannel) {
        sendMessage(
            ch,
            DbusMessage(
                type = DbusWireCodec.TYPE_METHOD_CALL,
                serial = serialCounter.getAndIncrement(),
                path = "/org/freedesktop/DBus",
                iface = "org.freedesktop.DBus",
                member = "Hello",
                destination = "org.freedesktop.DBus"
            )
        )
        val reqBody = DbusWireCodec.Writer().apply {
            writeString(MPRIS_BUS_NAME)
            writeUInt32(0x4) // DBUS_NAME_FLAG_DO_NOT_QUEUE
        }.toByteArray()
        sendMessage(
            ch,
            DbusMessage(
                type = DbusWireCodec.TYPE_METHOD_CALL,
                serial = serialCounter.getAndIncrement(),
                path = "/org/freedesktop/DBus",
                iface = "org.freedesktop.DBus",
                member = "RequestName",
                destination = "org.freedesktop.DBus",
                signature = "su",
                body = reqBody
            )
        )
    }

    private fun readLoop(ch: SocketChannel) {
        while (running.get() && ch.isOpen) {
            val msg = DbusWireCodec.decodeHeaderAndReadBody { n -> readExact(ch, n) } ?: break
            if (msg.type == DbusWireCodec.TYPE_METHOD_CALL) {
                handleMethodCall(ch, msg)
            }
        }
    }

    private fun handleMethodCall(ch: SocketChannel, msg: DbusMessage) {
        when (msg.iface) {
            IFACE_PLAYER -> {
                when (msg.member) {
                    "PlayPause" -> actions.onPlayPause()
                    "Play" -> actions.onPlay()
                    "Pause" -> actions.onPause()
                    "Stop" -> actions.onStop()
                    "Next" -> actions.onNext()
                    "Previous" -> actions.onPrevious()
                }
                sendEmptyReply(ch, msg)
            }

            IFACE_ROOT -> {
                sendEmptyReply(ch, msg)
            }

            IFACE_PROPERTIES -> {
                val reader = DbusWireCodec.Reader(msg.body)
                when (msg.member) {
                    "Get" -> {
                        val reqIface = reader.readString()
                        val propName = reader.readString()
                        val body = DbusWireCodec.Writer()
                        val known = writeSingleProperty(body, reqIface, propName, currentMeta)
                        if (known) {
                            sendReply(ch, msg, "v", body.toByteArray())
                        } else {
                            sendError(ch, msg, "org.freedesktop.DBus.Error.UnknownProperty", "Unknown property $propName")
                        }
                    }
                    "GetAll" -> {
                        val reqIface = reader.readString()
                        val body = DbusWireCodec.Writer()
                        writeAllProperties(body, reqIface, currentMeta)
                        sendReply(ch, msg, "a{sv}", body.toByteArray())
                    }
                    else -> sendEmptyReply(ch, msg)
                }
            }

            IFACE_INTROSPECTABLE -> {
                val body = DbusWireCodec.Writer().apply { writeString(INTROSPECTION_XML) }.toByteArray()
                sendReply(ch, msg, "s", body)
            }

            else -> sendEmptyReply(ch, msg)
        }
    }

    private fun writeSingleProperty(
        w: DbusWireCodec.Writer,
        iface: String,
        prop: String,
        meta: DesktopMediaPlaybackMeta
    ): Boolean {
        return when (iface) {
            IFACE_ROOT -> when (prop) {
                "CanQuit" -> { w.writeVariantBoolean(false); true }
                "CanRaise" -> { w.writeVariantBoolean(false); true }
                "HasTrackList" -> { w.writeVariantBoolean(false); true }
                "Identity" -> { w.writeVariantString("KELP"); true }
                "DesktopEntry" -> { w.writeVariantString("kelp"); true }
                "SupportedUriSchemes" -> { w.writeVariantStringArray(listOf("http", "https", "file")); true }
                "SupportedMimeTypes" -> { w.writeVariantStringArray(listOf("video/mp4", "video/x-matroska", "video/webm")); true }
                else -> false
            }
            IFACE_PLAYER -> when (prop) {
                "PlaybackStatus" -> { w.writeVariantString(playbackStatusString(meta)); true }
                "Rate" -> { w.writeVariantDouble(1.0); true }
                "MinimumRate" -> { w.writeVariantDouble(0.5); true }
                "MaximumRate" -> { w.writeVariantDouble(2.0); true }
                "Volume" -> { w.writeVariantDouble(1.0); true }
                "Position" -> { w.writeSignature("x"); w.writeInt64(0L); true }
                "CanGoNext" -> { w.writeVariantBoolean(true); true }
                "CanGoPrevious" -> { w.writeVariantBoolean(true); true }
                "CanPlay" -> { w.writeVariantBoolean(true); true }
                "CanPause" -> { w.writeVariantBoolean(true); true }
                "CanSeek" -> { w.writeVariantBoolean(false); true }
                "CanControl" -> { w.writeVariantBoolean(true); true }
                "Metadata" -> { w.writeMetadataVariant(meta); true }
                else -> false
            }
            else -> false
        }
    }

    private fun writeAllProperties(w: DbusWireCodec.Writer, iface: String, meta: DesktopMediaPlaybackMeta) {
        w.writeArray(8) {
            when (iface) {
                IFACE_ROOT -> {
                    writeDictEntry("CanQuit") { writeVariantBoolean(false) }
                    writeDictEntry("CanRaise") { writeVariantBoolean(false) }
                    writeDictEntry("HasTrackList") { writeVariantBoolean(false) }
                    writeDictEntry("Identity") { writeVariantString("KELP") }
                    writeDictEntry("DesktopEntry") { writeVariantString("kelp") }
                    writeDictEntry("SupportedUriSchemes") { writeVariantStringArray(listOf("http", "https", "file")) }
                    writeDictEntry("SupportedMimeTypes") { writeVariantStringArray(listOf("video/mp4", "video/x-matroska", "video/webm")) }
                }
                IFACE_PLAYER -> {
                    writeDictEntry("PlaybackStatus") { writeVariantString(playbackStatusString(meta)) }
                    writeDictEntry("Rate") { writeVariantDouble(1.0) }
                    writeDictEntry("MinimumRate") { writeVariantDouble(0.5) }
                    writeDictEntry("MaximumRate") { writeVariantDouble(2.0) }
                    writeDictEntry("Volume") { writeVariantDouble(1.0) }
                    writeDictEntry("CanGoNext") { writeVariantBoolean(true) }
                    writeDictEntry("CanGoPrevious") { writeVariantBoolean(true) }
                    writeDictEntry("CanPlay") { writeVariantBoolean(true) }
                    writeDictEntry("CanPause") { writeVariantBoolean(true) }
                    writeDictEntry("CanSeek") { writeVariantBoolean(false) }
                    writeDictEntry("CanControl") { writeVariantBoolean(true) }
                    writeDictEntry("Metadata") { writeMetadataVariant(meta) }
                }
            }
        }
    }

    private fun DbusWireCodec.Writer.writeMetadataVariant(meta: DesktopMediaPlaybackMeta) {
        writeSignature("a{sv}")
        writeArray(8) {
            writeDictEntry("mpris:trackid") { writeVariantObjectPath("/page/kelp/track/current") }
            if (meta.title.isNotBlank()) {
                writeDictEntry("xesam:title") { writeVariantString(meta.title) }
            }
            if (meta.subtitle.isNotBlank()) {
                writeDictEntry("xesam:album") { writeVariantString(meta.subtitle) }
            }
        }
    }

    private fun playbackStatusString(meta: DesktopMediaPlaybackMeta): String = when {
        !meta.hasMedia -> "Stopped"
        meta.isPlaying -> "Playing"
        else -> "Paused"
    }

    private fun sendEmptyReply(ch: SocketChannel, call: DbusMessage) {
        if ((call.flags.toInt() and 0x1) != 0) return // NO_REPLY_EXPECTED
        sendReply(ch, call, "", ByteArray(0))
    }

    private fun sendReply(ch: SocketChannel, call: DbusMessage, sig: String, body: ByteArray) {
        if ((call.flags.toInt() and 0x1) != 0) return
        sendMessage(
            ch,
            DbusMessage(
                type = DbusWireCodec.TYPE_METHOD_RETURN,
                serial = serialCounter.getAndIncrement(),
                replySerial = call.serial,
                destination = call.sender,
                signature = sig,
                body = body
            )
        )
    }

    private fun sendError(ch: SocketChannel, call: DbusMessage, errorName: String, message: String) {
        if ((call.flags.toInt() and 0x1) != 0) return
        val body = DbusWireCodec.Writer().apply { writeString(message) }.toByteArray()
        sendMessage(
            ch,
            DbusMessage(
                type = DbusWireCodec.TYPE_ERROR,
                serial = serialCounter.getAndIncrement(),
                errorName = errorName,
                replySerial = call.serial,
                destination = call.sender,
                signature = "s",
                body = body
            )
        )
    }

    private fun sendMessage(ch: SocketChannel, msg: DbusMessage) {
        val bytes = DbusWireCodec.encodeMessage(msg)
        synchronized(writeLock) {
            writeFully(ch, bytes)
        }
    }

    private fun writeFully(ch: SocketChannel, bytes: ByteArray) {
        val buf = ByteBuffer.wrap(bytes)
        while (buf.hasRemaining()) {
            ch.write(buf)
        }
    }

    private fun readExact(ch: SocketChannel, count: Int): ByteArray? {
        val out = ByteArray(count)
        val buf = ByteBuffer.wrap(out)
        while (buf.hasRemaining()) {
            val read = ch.read(buf)
            if (read < 0) return null
        }
        return out
    }

    private fun readAsciiLine(ch: SocketChannel): String? {
        val sb = StringBuilder()
        val one = ByteBuffer.allocate(1)
        while (sb.length < 512) {
            one.clear()
            val n = ch.read(one)
            if (n < 0) return null
            if (n == 0) continue
            val c = one.get(0).toInt().toChar()
            if (c == '\n') break
            if (c != '\r') sb.append(c)
        }
        return sb.toString()
    }

    companion object {
        private const val MPRIS_BUS_NAME = "org.mpris.MediaPlayer2.kelp"
        private const val MPRIS_OBJECT_PATH = "/org/mpris/MediaPlayer2"
        private const val IFACE_ROOT = "org.mpris.MediaPlayer2"
        private const val IFACE_PLAYER = "org.mpris.MediaPlayer2.Player"
        private const val IFACE_PROPERTIES = "org.freedesktop.DBus.Properties"
        private const val IFACE_INTROSPECTABLE = "org.freedesktop.DBus.Introspectable"

        private val INTROSPECTION_XML = """
            <!DOCTYPE node PUBLIC "-//freedesktop//DTD D-BUS Object Introspection 1.0//EN"
             "http://www.freedesktop.org/standards/dbus/1.0/introspect.dtd">
            <node>
              <interface name="org.mpris.MediaPlayer2">
                <property name="CanQuit" type="b" access="read"/>
                <property name="CanRaise" type="b" access="read"/>
                <property name="HasTrackList" type="b" access="read"/>
                <property name="Identity" type="s" access="read"/>
                <property name="DesktopEntry" type="s" access="read"/>
              </interface>
              <interface name="org.mpris.MediaPlayer2.Player">
                <method name="Play"/>
                <method name="Pause"/>
                <method name="PlayPause"/>
                <method name="Stop"/>
                <method name="Next"/>
                <method name="Previous"/>
                <property name="PlaybackStatus" type="s" access="read"/>
                <property name="Metadata" type="a{sv}" access="read"/>
                <property name="CanGoNext" type="b" access="read"/>
                <property name="CanGoPrevious" type="b" access="read"/>
                <property name="CanPlay" type="b" access="read"/>
                <property name="CanPause" type="b" access="read"/>
                <property name="CanSeek" type="b" access="read"/>
                <property name="CanControl" type="b" access="read"/>
              </interface>
            </node>
        """.trimIndent()
    }
}
