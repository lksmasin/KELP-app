package page.kelp.core.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.sp
import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.StringArray
import com.sun.jna.ptr.PointerByReference
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import page.kelp.core.addon.ExternalSubtitleTrack

/**
 * Callback invoked by `libmpv` from its internal VO thread when a new video frame is ready to be rendered.
 */
fun interface MpvRenderUpdateCallback : Callback {
    fun invoke(callbackCtx: Pointer?)
}

/**
 * POSIX/CRT `setlocale` & `dlopen` bindings required by `libmpv`:
 * 1. `mpv_create()` refuses to initialize if `LC_NUMERIC != "C"`.
 * 2. On Linux distributions shipping a stripped `libavcodec-free` (such as Fedora without HEVC/H.264/EAC3),
 *    preloads full-codec `libavcodec` (`RTLD_NOW | RTLD_GLOBAL`) from installed system/Flatpak codec runtimes
 *    before `libmpv` is loaded so `.mkv` (HEVC 8-bit/10-bit, H.264 High, EAC3, DTS) plays natively.
 */
interface NativeLocaleLib : Library {
    fun setlocale(category: Int, locale: String): String?

    companion object {
        private const val LINUX_LC_NUMERIC = 1
        private const val BSD_WIN_LC_NUMERIC = 4

        fun ensureCNumLocale() {
            val candidates = listOf("c", "msvcrt", "ucrtbase")
            for (libName in candidates) {
                val loaded = runCatching {
                    Native.load(libName, NativeLocaleLib::class.java)
                }.getOrNull() ?: continue
                runCatching { loaded.setlocale(LINUX_LC_NUMERIC, "C") }
                runCatching { loaded.setlocale(BSD_WIN_LC_NUMERIC, "C") }
                break
            }
        }
    }
}

interface PosixDlLib : Library {
    fun dlopen(filename: String?, flags: Int): Pointer?

    companion object {
        private const val RTLD_NOW = 0x00002
        private const val RTLD_GLOBAL = 0x00100
        private const val RTLD_FLAGS = RTLD_NOW or RTLD_GLOBAL

        @Volatile
        private var preloaded = false

        fun preloadFullCodecsIfNeeded() {
            if (preloaded) return
            synchronized(this) {
                if (preloaded) return
                preloaded = true

                val osName = System.getProperty("os.name").orEmpty().lowercase()
                if (!osName.contains("linux")) return

                val dl = runCatching {
                    Native.load("dl", PosixDlLib::class.java)
                }.getOrElse {
                    runCatching { Native.load("c", PosixDlLib::class.java) }.getOrNull()
                } ?: return

                // 1. Check if RPMFusion / full ffmpeg libs exist in /usr/lib64/ffmpeg
                val rpmFusionAvCodec = File("/usr/lib64/ffmpeg/libavcodec.so.62")
                if (rpmFusionAvCodec.exists()) {
                    runCatching { dl.dlopen(rpmFusionAvCodec.absolutePath, RTLD_FLAGS) }
                    return
                }

                // 2. If the host has Fedora's stripped libavcodec-free, check installed Freedesktop codecs-extra runtimes
                val home = System.getProperty("user.home").orEmpty()
                val flatpakRoots = listOf(
                    File("/var/lib/flatpak/runtime"),
                    File(home, ".local/share/flatpak/runtime")
                )

                val extraLibDirs = mutableListOf<File>()
                val platformLibDirs = mutableListOf<File>()

                for (root in flatpakRoots) {
                    val extraBase = File(root, "org.freedesktop.Platform.codecs-extra/x86_64")
                    if (extraBase.isDirectory) {
                        extraBase.listFiles()?.sortedByDescending { it.name }?.forEach { verDir ->
                            val activeLib = File(verDir, "active/files/lib")
                            if (activeLib.isDirectory) {
                                extraLibDirs.add(activeLib)
                            } else {
                                verDir.listFiles()?.firstOrNull { it.isDirectory }?.let { commitDir ->
                                    val libDir = File(commitDir, "files/lib")
                                    if (libDir.isDirectory) extraLibDirs.add(libDir)
                                }
                            }
                        }
                    }

                    val platBase = File(root, "org.freedesktop.Platform/x86_64")
                    if (platBase.isDirectory) {
                        platBase.listFiles()?.sortedByDescending { it.name }?.forEach { verDir ->
                            val activeLib = File(verDir, "active/files/lib/x86_64-linux-gnu")
                            if (activeLib.isDirectory) {
                                platformLibDirs.add(activeLib)
                            } else {
                                verDir.listFiles()?.firstOrNull { it.isDirectory }?.let { commitDir ->
                                    val libDir = File(commitDir, "files/lib/x86_64-linux-gnu")
                                    if (libDir.isDirectory) platformLibDirs.add(libDir)
                                }
                            }
                        }
                    }
                }

                val targetExtraDir = extraLibDirs.firstOrNull { File(it, "libavcodec.so.62").exists() } ?: return
                val searchDirs = buildList {
                    add(targetExtraDir)
                    addAll(platformLibDirs)
                }

                val preloadOrder = listOf(
                    "libvpx.so.12",
                    "libjxl_cms.so.0.12",
                    "libjxl_threads.so.0.12",
                    "libjxl.so.0.12",
                    "libSvtAv1Enc.so.4",
                    "libtheoradec.so.2",
                    "libtheoraenc.so.2",
                    "libde265.so.0",
                    "libx264.so.165",
                    "libx265.so.216",
                    "libavcodec.so.62"
                )

                for (libFileName in preloadOrder) {
                    val file = searchDirs.map { File(it, libFileName) }.firstOrNull { it.exists() } ?: continue
                    runCatching { dl.dlopen(file.absolutePath, RTLD_FLAGS) }
                }
            }
        }
    }
}

/**
 * JNA FFI binding to native `libmpv` (`libmpv.so.2` / `libmpv.so` on Linux, `mpv-2.dll` / `libmpv-2.dll` on Windows).
 */
interface LibMpvNative : Library {
    fun mpv_create(): Pointer?
    fun mpv_initialize(handle: Pointer): Int
    fun mpv_command(handle: Pointer, args: StringArray): Int
    fun mpv_command_string(handle: Pointer, args: String): Int
    fun mpv_set_option_string(handle: Pointer, name: String, data: String): Int
    fun mpv_set_property_string(handle: Pointer, name: String, data: String): Int
    fun mpv_get_property_string(handle: Pointer, name: String): Pointer?
    fun mpv_wait_event(handle: Pointer, timeout: Double): Pointer?
    fun mpv_error_string(error: Int): String?
    fun mpv_free(data: Pointer?)
    fun mpv_terminate_destroy(handle: Pointer)

    // libmpv Render Context API (mpv/render.h)
    fun mpv_render_context_create(res: PointerByReference, mpv: Pointer, params: Pointer): Int
    fun mpv_render_context_set_update_callback(
        ctx: Pointer,
        callback: MpvRenderUpdateCallback?,
        callbackCtx: Pointer?
    )
    fun mpv_render_context_update(ctx: Pointer): Long
    fun mpv_render_context_render(ctx: Pointer, params: Pointer): Int
    fun mpv_render_context_free(ctx: Pointer)

    companion object {
        const val MPV_RENDER_PARAM_INVALID = 0
        const val MPV_RENDER_PARAM_API_TYPE = 1
        const val MPV_RENDER_PARAM_BLOCK_FOR_TARGET_TIME = 12
        const val MPV_RENDER_PARAM_SW_SIZE = 17
        const val MPV_RENDER_PARAM_SW_FORMAT = 18
        const val MPV_RENDER_PARAM_SW_STRIDE = 19
        const val MPV_RENDER_PARAM_SW_POINTER = 20

        const val MPV_RENDER_UPDATE_FRAME = 1L

        const val MPV_EVENT_NONE = 0
        const val MPV_EVENT_END_FILE = 7
        const val MPV_EVENT_FILE_LOADED = 8
        const val MPV_END_FILE_REASON_ERROR = 4

        fun loadOrNull(): LibMpvNative? {
            NativeLocaleLib.ensureCNumLocale()
            PosixDlLib.preloadFullCodecsIfNeeded()
            val candidates = listOf("mpv", "mpv.so.2", "mpv-2", "libmpv-2")
            for (name in candidates) {
                val loaded = runCatching {
                    Native.load(name, LibMpvNative::class.java)
                }.getOrNull()
                if (loaded != null) return loaded
            }
            return null
        }
    }
}

/**
 * Desktop media player backend powered by `libmpv` via JNA and `mpv_render_context` (`MPV_RENDER_API_TYPE_SW`),
 * rendering decoded video frames directly into a Compose Desktop [ImageBitmap] surface.
 * Falls back cleanly to an in-memory state driver when running headless or in CI without a native display.
 */
class LibMpvJnaBackend(
    private val nativeLib: LibMpvNative? = LibMpvNative.loadOrNull()
) : MediaPlayerBackend {

    override val backendName: String =
        if (nativeLib != null) "libmpv (JNA FFI)" else "libmpv (Headless State Engine)"

    private val renderLock = Any()
    private val mpvCoreLock = Any()
    private var mpvHandle: Pointer? = null
    private var renderContext: Pointer? = null
    var lastDiagnostic: String = "uninitialized"
        private set

    private val _state = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val _videoFrame = MutableStateFlow<ImageBitmap?>(null)
    val videoFrame: StateFlow<ImageBitmap?> = _videoFrame.asStateFlow()

    private val frameUpdatePending = AtomicBoolean(false)

    // Keep strong JNA reference so GC never collects the native callback
    private val renderUpdateCallback = MpvRenderUpdateCallback {
        frameUpdatePending.set(true)
    }

    // Pre-allocated native render buffers (1280x720 BGRA_8888, 64-byte aligned for SIMD swscale/zimg)
    private val renderWidth = 1280
    private val renderHeight = 720
    private val renderStrideBytes = renderWidth * 4L
    private val pixelByteArray = ByteArray(renderWidth * renderHeight * 4)
    private val skiaImageInfo = ImageInfo(
        renderWidth,
        renderHeight,
        ColorType.BGRA_8888,
        ColorAlphaType.OPAQUE
    )

    private var rawPixelMemory: Memory? = null
    private var alignedPixelPointer: Pointer? = null
    private var swSizeMemory: Memory? = null
    private var swFormatMemory: Memory? = null
    private var swStrideMemory: Memory? = null
    private var blockTargetTimeMemory: Memory? = null
    private var renderParamsMemory: Memory? = null

    // Double-buffered reusable Skia bitmaps so 60 FPS video rendering allocates 0 native/JVM bitmaps per frame
    private var skiaFrameBitmaps: Array<Bitmap>? = null
    private var composeFrameBitmaps: Array<ImageBitmap>? = null
    private var activeFrameBufferIndex: Int = 0

    private val chapterStateLock = Any()
    private var loadedCues: List<SubtitleCue> = emptyList()
    private var externalSubTracks: List<SubtitleTrackInfo> = emptyList()
    private var externalChapters: List<VideoChapter> = emptyList()
    private var containerChapters: List<VideoChapter> = emptyList()
    @Volatile
    private var detectedVideoFrameRate: Float = 0f
    @Volatile
    private var hasRealDuration: Boolean = false
    private var lastResolvedDurationSec: Double = -1.0
    private var lastResolvedFps: Float = -1f
    private var chaptersDirty: Boolean = false
    private var mpvAudioTrackIds: List<Int> = emptyList()
    private var mpvSubtitleTrackIds: List<Int> = emptyList()
    private var lastLoadedTrackCount: Int = -1
    private var lastLoadedChapterCount: Int = -1
    private var isTvEpisodeMode: Boolean = false
    var autoFrameRateEnabled: Boolean = true
    var videoResizeMode: Int = 0
        private set

    private fun writeRenderParam(mem: Memory, index: Int, type: Int, data: Pointer?) {
        val ptrSize = Native.POINTER_SIZE.toLong()
        val structStride = ptrSize * 2L
        val baseOffset = index.toLong() * structStride
        mem.setInt(baseOffset, type)
        if (ptrSize == 8L) {
            mem.setInt(baseOffset + 4L, 0)
        }
        mem.setPointer(baseOffset + ptrSize, data)
    }

    private fun readPropertyStringUnlocked(lib: LibMpvNative, handle: Pointer, name: String): String? {
        val ptr = lib.mpv_get_property_string(handle, name) ?: return null
        return try {
            ptr.getString(0L, "UTF-8")
        } finally {
            lib.mpv_free(ptr)
        }
    }

    private fun readPropertyString(handle: Pointer, name: String): String? {
        val lib = nativeLib ?: return null
        return synchronized(mpvCoreLock) {
            readPropertyStringUnlocked(lib, handle, name)
        }
    }

    private fun execMpvCommand(handle: Pointer, vararg args: String): Int {
        val lib = nativeLib ?: return -1
        return synchronized(mpvCoreLock) {
            lib.mpv_command(handle, StringArray(args))
        }
    }

    private fun initRenderBuffers() {
        val totalBytes = (renderWidth * renderHeight * 4 + 64).toLong()
        val rawMem = Memory(totalBytes)
        rawMem.clear()
        val peer = Pointer.nativeValue(rawMem)
        val alignOffset = (64L - (peer and 63L)) and 63L
        val alignedPtr = rawMem.share(alignOffset)

        val sizeMem = Memory(8L).apply {
            setInt(0L, renderWidth)
            setInt(4L, renderHeight)
        }
        val formatMem = Memory(8L).apply {
            setString(0L, "bgr0", "ASCII")
        }
        val strideMem = Memory(8L).apply {
            if (Native.SIZE_T_SIZE == 8) {
                setLong(0L, renderStrideBytes)
            } else {
                setInt(0L, renderStrideBytes.toInt())
            }
        }
        val blockMem = Memory(4L).apply {
            setInt(0L, 0)
        }

        val ptrSize = Native.POINTER_SIZE.toLong()
        val structStride = ptrSize * 2L
        val paramsMem = Memory(structStride * 6L).apply { clear() }
        writeRenderParam(paramsMem, 0, LibMpvNative.MPV_RENDER_PARAM_SW_SIZE, sizeMem)
        writeRenderParam(paramsMem, 1, LibMpvNative.MPV_RENDER_PARAM_SW_FORMAT, formatMem)
        writeRenderParam(paramsMem, 2, LibMpvNative.MPV_RENDER_PARAM_SW_STRIDE, strideMem)
        writeRenderParam(paramsMem, 3, LibMpvNative.MPV_RENDER_PARAM_SW_POINTER, alignedPtr)
        writeRenderParam(paramsMem, 4, LibMpvNative.MPV_RENDER_PARAM_BLOCK_FOR_TARGET_TIME, blockMem)
        writeRenderParam(paramsMem, 5, LibMpvNative.MPV_RENDER_PARAM_INVALID, null)

        rawPixelMemory = rawMem
        alignedPixelPointer = alignedPtr
        swSizeMemory = sizeMem
        swFormatMemory = formatMem
        swStrideMemory = strideMem
        blockTargetTimeMemory = blockMem
        renderParamsMemory = paramsMem

        runCatching {
            val bmp0 = Bitmap().apply { allocPixels(skiaImageInfo) }
            val bmp1 = Bitmap().apply { allocPixels(skiaImageInfo) }
            skiaFrameBitmaps = arrayOf(bmp0, bmp1)
            composeFrameBitmaps = arrayOf(bmp0.asComposeImageBitmap(), bmp1.asComposeImageBitmap())
        }
    }

    init {
        val lib = nativeLib
        if (lib != null) {
            runCatching {
                NativeLocaleLib.ensureCNumLocale()
                val handle = lib.mpv_create()
                if (handle != null) {
                    // Configure embedded software render context options before mpv_initialize
                    lib.mpv_set_option_string(handle, "vo", "libmpv")
                    // Use multi-threaded CPU decoding directly into system RAM for MPV_RENDER_API_TYPE_SW
                    lib.mpv_set_option_string(handle, "hwdec", "no")
                    lib.mpv_set_option_string(handle, "vd-lavc-threads", "0")
                    lib.mpv_set_option_string(handle, "vd-lavc-dr", "no")
                    lib.mpv_set_option_string(handle, "sws-fast", "yes")
                    lib.mpv_set_option_string(handle, "keep-open", "yes")
                    lib.mpv_set_option_string(handle, "osd-level", "0")
                    // Subtitles are rendered by Compose OSD via `sub-text`; disabling libass burn-in
                    // avoids stalling MPV_RENDER_API_TYPE_SW on MKV files with embedded ASS/SRT tracks.
                    lib.mpv_set_option_string(handle, "sub-visibility", "no")
                    lib.mpv_set_option_string(handle, "sub-auto", "no")
                    lib.mpv_set_option_string(handle, "cache", "yes")
                    lib.mpv_set_option_string(handle, "demuxer-max-bytes", "64MiB")
                    lib.mpv_set_option_string(handle, "demuxer-max-back-bytes", "16MiB")
                    lib.mpv_set_option_string(handle, "demuxer-seekable-cache", "yes")
                    lib.mpv_set_option_string(handle, "force-seekable", "yes")
                    lib.mpv_set_option_string(handle, "tls-verify", "no")
                    lib.mpv_set_option_string(handle, "network-timeout", "25")
                    lib.mpv_set_option_string(handle, "user-agent", "Mozilla/5.0 (X11; Linux x86_64) KelpPlayer/2.0")

                    val initRc = lib.mpv_initialize(handle)
                    if (initRc >= 0) {
                        mpvHandle = handle
                        initRenderBuffers()

                        val apiTypeMem = Memory(8L).apply {
                            setString(0L, "sw", "ASCII")
                        }
                        val ptrSize = Native.POINTER_SIZE.toLong()
                        val structStride = ptrSize * 2L
                        val createParams = Memory(structStride * 2L).apply { clear() }
                        writeRenderParam(createParams, 0, LibMpvNative.MPV_RENDER_PARAM_API_TYPE, apiTypeMem)
                        writeRenderParam(createParams, 1, LibMpvNative.MPV_RENDER_PARAM_INVALID, null)

                        val ctxRef = PointerByReference()
                        val rc = lib.mpv_render_context_create(ctxRef, handle, createParams)
                        lastDiagnostic = "initRc=$initRc, renderCtxCreateRc=$rc, ctx=${ctxRef.value != null}"
                        if (rc >= 0 && ctxRef.value != null) {
                            renderContext = ctxRef.value
                            lib.mpv_render_context_set_update_callback(
                                ctxRef.value,
                                renderUpdateCallback,
                                null
                            )
                        }
                    } else {
                        lastDiagnostic = "mpv_initialize failed: $initRc"
                        lib.mpv_terminate_destroy(handle)
                    }
                } else {
                    lastDiagnostic = "mpv_create returned null"
                }
            }.onFailure { e ->
                lastDiagnostic = "init exception: ${e::class.simpleName}: ${e.message}"
            }
        }
    }

    fun setResizeMode(mode: Int) {
        videoResizeMode = mode
        val handle = mpvHandle ?: return
        val lib = nativeLib ?: return
        synchronized(mpvCoreLock) {
            when (mode) {
                1 -> { // Zoom / Crop
                    lib.mpv_set_property_string(handle, "panscan", "1.0")
                    lib.mpv_set_property_string(handle, "keepaspect", "yes")
                }
                2 -> { // Fill / Stretch
                    lib.mpv_set_property_string(handle, "panscan", "0.0")
                    lib.mpv_set_property_string(handle, "keepaspect", "no")
                }
                else -> { // Fit
                    lib.mpv_set_property_string(handle, "panscan", "0.0")
                    lib.mpv_set_property_string(handle, "keepaspect", "yes")
                }
            }
        }
        frameUpdatePending.set(true)
    }

    /**
     * Renders the next video frame from `libmpv` into [videoFrame] if a frame update is pending.
     */
    fun renderFrameIfNeeded(): Boolean {
        val lib = nativeLib ?: return false
        val params = renderParamsMemory ?: return false
        val pixelPtr = alignedPixelPointer ?: return false

        if (!frameUpdatePending.getAndSet(false)) {
            return false
        }

        val bitmap: ImageBitmap? = synchronized(renderLock) {
            val activeCtx = renderContext ?: return false
            lib.mpv_render_context_update(activeCtx)
            val rc = lib.mpv_render_context_render(activeCtx, params)
            if (rc < 0) {
                lastDiagnostic = "mpv_render_context_render failed: $rc"
                return false
            }
            pixelPtr.read(0L, pixelByteArray, 0, pixelByteArray.size)

            runCatching {
                val skiaBuffers = skiaFrameBitmaps
                val composeBuffers = composeFrameBitmaps
                if (skiaBuffers != null && composeBuffers != null) {
                    val nextIdx = (activeFrameBufferIndex + 1) and 1
                    activeFrameBufferIndex = nextIdx
                    val targetSkia = skiaBuffers[nextIdx]
                    targetSkia.installPixels(skiaImageInfo, pixelByteArray, renderStrideBytes.toInt())
                    targetSkia.notifyPixelsChanged()
                    composeBuffers[nextIdx]
                } else {
                    val skiaBitmap = Bitmap()
                    skiaBitmap.allocPixels(skiaImageInfo)
                    skiaBitmap.installPixels(skiaImageInfo, pixelByteArray, renderStrideBytes.toInt())
                    skiaBitmap.asComposeImageBitmap()
                }
            }.onFailure { e ->
                lastDiagnostic = "skia bitmap failed: ${e::class.simpleName}: ${e.message}"
            }.getOrNull()
        }

        if (bitmap != null) {
            _videoFrame.value = bitmap
            return true
        }
        return false
    }

    private fun drainMpvEvents(handle: Pointer) {
        val lib = nativeLib ?: return
        val ptrSize = Native.POINTER_SIZE.toLong()
        val dataOffset = if (ptrSize == 8L) 16L else 12L

        for (step in 0 until 16) {
            val evPtr = synchronized(mpvCoreLock) {
                lib.mpv_wait_event(handle, 0.0)
            } ?: break
            val eventId = evPtr.getInt(0L)
            if (eventId == LibMpvNative.MPV_EVENT_NONE) break

            when (eventId) {
                LibMpvNative.MPV_EVENT_FILE_LOADED -> {
                    lastLoadedTrackCount = -1
                    lastLoadedChapterCount = -1
                    synchronized(chapterStateLock) {
                        detectedVideoFrameRate = 0f
                        chaptersDirty = true
                    }
                    frameUpdatePending.set(true)
                }
                LibMpvNative.MPV_EVENT_END_FILE -> {
                    val endFilePtr = evPtr.getPointer(dataOffset)
                    if (endFilePtr != null) {
                        val reason = endFilePtr.getInt(0L)
                        val errCode = endFilePtr.getInt(4L)
                        if (reason == LibMpvNative.MPV_END_FILE_REASON_ERROR && errCode < 0) {
                            val s = page.kelp.core.i18n.KelpI18n.current
                            val errText = lib.mpv_error_string(errCode) ?: s.playerErrCode(errCode)
                            _state.value = _state.value.copy(
                                isPlaying = false,
                                isBuffering = false,
                                errorMessage = s.playerErrPlayback(errText)
                            )
                        }
                    }
                }
            }
        }
    }

    private fun refreshMpvTracksIfNeeded(handle: Pointer) {
        if (lastLoadedTrackCount >= 0) return
        val trackCount = readPropertyString(handle, "track-list/count")?.toIntOrNull() ?: return
        if (trackCount <= 0) return
        lastLoadedTrackCount = trackCount

        val discoveredAudio = mutableListOf<AudioTrackInfo>()
        val discoveredAudioIds = mutableListOf<Int>()
        val discoveredSubs = mutableListOf<SubtitleTrackInfo>()
        val discoveredSubIds = mutableListOf<Int>()

        for (i in 0 until trackCount) {
            val type = readPropertyString(handle, "track-list/$i/type") ?: continue
            val id = readPropertyString(handle, "track-list/$i/id")?.toIntOrNull() ?: (i + 1)
            val title = readPropertyString(handle, "track-list/$i/title")
            val lang = readPropertyString(handle, "track-list/$i/lang") ?: "und"
            val codec = readPropertyString(handle, "track-list/$i/codec") ?: ""

            when (type) {
                "audio" -> {
                    val channels = readPropertyString(handle, "track-list/$i/demux-channel-count")?.toIntOrNull() ?: 2
                    val idx = discoveredAudio.size
                    val label = buildString {
                        if (!title.isNullOrBlank()) {
                            append(title)
                        } else {
                            append(page.kelp.core.i18n.KelpI18n.current.playerAudioTrackFallback(idx + 1))
                        }
                        if (lang.isNotBlank() && lang != "und") {
                            append(" (${lang.uppercase()})")
                        }
                    }
                    discoveredAudio.add(
                        AudioTrackInfo(
                            index = idx,
                            id = "aid_$id",
                            title = label,
                            language = lang,
                            codec = codec.ifBlank { "audio" },
                            channels = channels
                        )
                    )
                    discoveredAudioIds.add(id)
                }

                "sub" -> {
                    val idx = discoveredSubs.size
                    val label = buildString {
                        if (!title.isNullOrBlank()) {
                            append(title)
                        } else {
                            append(page.kelp.core.i18n.KelpI18n.current.playerSubtitleTrackFallback(idx + 1))
                        }
                        if (lang.isNotBlank() && lang != "und") {
                            append(" (${lang.uppercase()})")
                        }
                    }
                    discoveredSubs.add(
                        SubtitleTrackInfo(
                            index = idx,
                            id = "sid_$id",
                            title = label,
                            language = lang,
                            format = SubtitleFormat.fromFilenameOrFormat(codec.ifBlank { "srt" }),
                            isExternal = false
                        )
                    )
                    discoveredSubIds.add(id)
                }
            }
        }

        if (discoveredAudio.isNotEmpty()) {
            mpvAudioTrackIds = discoveredAudioIds
        }
        val combinedSubs = if (discoveredSubs.isNotEmpty()) {
            mpvSubtitleTrackIds = discoveredSubIds
            discoveredSubs
        } else {
            externalSubTracks
        }

        val current = _state.value
        val updatedAudio = if (discoveredAudio.isNotEmpty()) discoveredAudio else current.audioTracks
        val selectedSubIdx = if (combinedSubs.isNotEmpty() && current.selectedSubtitleIndex < 0) 0 else current.selectedSubtitleIndex
        if (updatedAudio != current.audioTracks || combinedSubs != current.subtitleTracks) {
            _state.value = current.copy(
                audioTracks = updatedAudio,
                subtitleTracks = combinedSubs,
                selectedSubtitleIndex = selectedSubIdx
            )
        }
    }

    private fun resolveChaptersIfNeeded(currentChapters: List<VideoChapter>, durationSec: Double): List<VideoChapter> =
        synchronized(chapterStateLock) {
            val effectiveDur = if (hasRealDuration) durationSec else 0.0
            val durChanged = effectiveDur > 0.0 && abs(effectiveDur - lastResolvedDurationSec) >= 0.5
            val fpsChanged = detectedVideoFrameRate > 0f && abs(detectedVideoFrameRate - lastResolvedFps) >= 0.05f
            if (!chaptersDirty && !durChanged && !fpsChanged) {
                return@synchronized currentChapters
            }
            chaptersDirty = false
            if (effectiveDur > 0.0) {
                lastResolvedDurationSec = effectiveDur
            }
            if (detectedVideoFrameRate > 0f) {
                lastResolvedFps = detectedVideoFrameRate
            }
            ChapterDetector.resolveEffectiveChapters(
                onlineChapters = externalChapters,
                containerChapters = containerChapters,
                totalDurationSeconds = effectiveDur,
                videoFrameRate = detectedVideoFrameRate
            )
        }

    private fun refreshMpvChaptersIfNeeded(handle: Pointer, durationSec: Double?) {
        if (lastLoadedChapterCount >= 0) return
        val chapterCount = readPropertyString(handle, "chapter-list/count")?.toIntOrNull() ?: return
        lastLoadedChapterCount = chapterCount
        if (chapterCount <= 0) return

        val rawChapters = mutableListOf<Pair<String, Double>>()
        for (i in 0 until chapterCount) {
            val timeSec = readPropertyString(handle, "chapter-list/$i/time")?.toDoubleOrNull() ?: continue
            val rawTitle = readPropertyString(handle, "chapter-list/$i/title")?.trim().orEmpty()
            val title = rawTitle.ifBlank { page.kelp.core.i18n.KelpI18n.current.playerChapterNumber(i + 1) }
            rawChapters.add(title to timeSec.coerceAtLeast(0.0))
        }
        if (rawChapters.isEmpty()) return

        val sorted = rawChapters.sortedBy { it.second }
        val built = sorted.mapIndexed { idx, (title, startSec) ->
            val nextStart = sorted.getOrNull(idx + 1)?.second ?: durationSec
            VideoChapter(
                title = title,
                startSeconds = startSec,
                endSeconds = nextStart
            )
        }
        synchronized(chapterStateLock) {
            containerChapters = built
            chaptersDirty = true
        }
        val durSec = durationSec?.takeIf { it > 0.0 } ?: (_state.value.durationMs / 1000.0)
        val resolved = resolveChaptersIfNeeded(_state.value.chapters, durSec)
        _state.value = _state.value.copy(chapters = resolved)
    }

    override fun setExternalChapters(chapters: List<VideoChapter>) {
        synchronized(chapterStateLock) {
            externalChapters = chapters
            chaptersDirty = true
        }
        val cur = _state.value
        val posSec = cur.positionMs / 1000.0
        val durSec = cur.durationMs / 1000.0
        val resolved = resolveChaptersIfNeeded(cur.chapters, durSec)
        val activeIntro = ChapterDetector.findActiveIntroChapter(resolved, posSec, isTvEpisodeMode)
        val outroStart = if (hasRealDuration) {
            ChapterDetector.findOutroStartSeconds(resolved, durSec, isTvEpisodeMode)
        } else {
            null
        }
        val showUpNext = isTvEpisodeMode && (cur.isCompleted || (outroStart != null && posSec >= outroStart))
        _state.value = cur.copy(
            chapters = resolved,
            activeIntroChapter = activeIntro,
            showUpNextPrompt = showUpNext
        )
    }

    fun pollPlaybackTick(deltaMs: Long = 250L) {
        val current = _state.value
        val handle = mpvHandle
        val lib = nativeLib
        if (handle != null && lib != null) {
            drainMpvEvents(handle)

            var timePosSec: Double? = null
            var durationSec: Double? = null
            var videoFps: Double? = null
            var pausedForCache = false
            var eofReached = false
            var subText: String? = null
            val needMpvSubText = current.selectedSubtitleIndex >= 0 && loadedCues.isEmpty()

            synchronized(mpvCoreLock) {
                timePosSec = readPropertyStringUnlocked(lib, handle, "time-pos")?.toDoubleOrNull()
                durationSec = readPropertyStringUnlocked(lib, handle, "duration")?.toDoubleOrNull()
                if (detectedVideoFrameRate <= 1f) {
                    videoFps = readPropertyStringUnlocked(lib, handle, "container-fps")?.toDoubleOrNull()
                        ?: readPropertyStringUnlocked(lib, handle, "estimated-vf-fps")?.toDoubleOrNull()
                }
                pausedForCache = readPropertyStringUnlocked(lib, handle, "paused-for-cache") == "yes"
                eofReached = readPropertyStringUnlocked(lib, handle, "eof-reached") == "yes"
                if (needMpvSubText) {
                    subText = readPropertyStringUnlocked(lib, handle, "sub-text")?.takeIf { it.isNotBlank() }
                }
            }

            val fpsFloat = videoFps?.toFloat() ?: 0f
            if (fpsFloat > 1f && abs(fpsFloat - detectedVideoFrameRate) >= 0.05f) {
                detectedVideoFrameRate = fpsFloat
            }

            if (timePosSec != null) {
                refreshMpvTracksIfNeeded(handle)
                refreshMpvChaptersIfNeeded(handle, durationSec)

                val posSecVal = timePosSec
                val durSecVal = durationSec
                val posMs = (posSecVal * 1000.0).toLong().coerceAtLeast(0L)
                val durMs = if (durSecVal != null && durSecVal > 0.0) {
                    hasRealDuration = true
                    (durSecVal * 1000.0).toLong()
                } else {
                    current.durationMs
                }
                val durSecForEval = durMs / 1000.0
                val latestChapters = resolveChaptersIfNeeded(_state.value.chapters, durSecForEval)

                val activeIntro = ChapterDetector.findActiveIntroChapter(
                    chapters = latestChapters,
                    currentPositionSeconds = posSecVal,
                    isTvEpisode = isTvEpisodeMode
                )
                val outroStart = if (hasRealDuration) {
                    ChapterDetector.findOutroStartSeconds(
                        chapters = latestChapters,
                        totalDurationSeconds = durSecForEval,
                        isTvEpisode = isTvEpisodeMode
                    )
                } else {
                    null
                }
                val showUpNext = isTvEpisodeMode && (eofReached || (outroStart != null && posSecVal >= outroStart))
                val parsedCue = if (loadedCues.isNotEmpty() && _state.value.selectedSubtitleIndex >= 0) {
                    SubtitleParser.findActiveSubtitleText(loadedCues, posMs)
                } else {
                    null
                }

                _state.value = _state.value.copy(
                    positionMs = posMs,
                    durationMs = durMs,
                    isBuffering = pausedForCache,
                    isCompleted = eofReached,
                    chapters = latestChapters,
                    activeIntroChapter = activeIntro,
                    showUpNextPrompt = showUpNext,
                    activeSubtitleText = parsedCue ?: if (_state.value.selectedSubtitleIndex >= 0) subText else null
                )
                return
            }
        }

        if (!current.isPlaying) return
        val nextPos = (current.positionMs + deltaMs).coerceAtMost(current.durationMs)
        _state.value = current.copy(positionMs = nextPos)
    }

    override suspend fun open(
        url: String,
        headers: Map<String, String>,
        startPositionMs: Long,
        externalSubtitles: List<ExternalSubtitleTrack>,
        chapters: List<VideoChapter>,
        isTvEpisode: Boolean
    ) {
        isTvEpisodeMode = isTvEpisode
        loadedCues = emptyList()
        synchronized(chapterStateLock) {
            externalChapters = chapters
            containerChapters = emptyList()
            detectedVideoFrameRate = 0f
            hasRealDuration = (mpvHandle == null || nativeLib == null)
            lastResolvedDurationSec = -1.0
            lastResolvedFps = -1f
            chaptersDirty = true
        }
        mpvAudioTrackIds = emptyList()
        mpvSubtitleTrackIds = emptyList()
        lastLoadedTrackCount = -1
        lastLoadedChapterCount = -1
        _videoFrame.value = null

        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) {
            _state.value = PlayerState(
                isPlaying = false,
                isBuffering = false,
                errorMessage = page.kelp.core.i18n.KelpI18n.current.playerErrResolveValidUrl
            )
            return
        }

        val defaultAudio = listOf(
            AudioTrackInfo(0, "aid_1", page.kelp.core.i18n.KelpI18n.current.playerOriginalAudioTrack, "cs", "eac3", 6),
            AudioTrackInfo(1, "aid_2", "English Audio Track", "en", "ac3", 6)
        )
        val mappedSubs = externalSubtitles.mapIndexed { idx, sub ->
            SubtitleTrackInfo(
                index = idx,
                id = sub.id,
                title = "${sub.language.uppercase()} (${sub.format.uppercase()})",
                language = sub.language,
                format = SubtitleFormat.fromFilenameOrFormat(sub.format),
                isExternal = true,
                externalUrl = sub.url
            )
        }
        externalSubTracks = mappedSubs

        val handle = mpvHandle
        val lib = nativeLib
        if (handle != null && lib != null) {
            synchronized(mpvCoreLock) {
                if (headers.isNotEmpty()) {
                    val joined = headers.entries.joinToString(",") { "${it.key}: ${it.value}" }
                    lib.mpv_set_property_string(handle, "http-header-fields", joined)
                } else {
                    lib.mpv_set_property_string(handle, "http-header-fields", "")
                }
                if (startPositionMs > 0L) {
                    lib.mpv_set_property_string(handle, "start", "${startPositionMs / 1000.0}")
                } else {
                    lib.mpv_set_property_string(handle, "start", "none")
                }
                lib.mpv_set_property_string(handle, "vid", "auto")
                lib.mpv_set_property_string(handle, "aid", "auto")
                lib.mpv_set_property_string(handle, "sid", "auto")
                lib.mpv_set_property_string(handle, "pause", "no")
            }

            // Use mpv_command with StringArray so URLs with query parameters (&, ?, =, spaces) never fail parsing
            execMpvCommand(handle, "loadfile", cleanUrl, "replace")

            for (sub in externalSubtitles) {
                execMpvCommand(handle, "sub-add", sub.url, "auto")
            }
            frameUpdatePending.set(true)
        }

        val initialIntro = ChapterDetector.findActiveIntroChapter(
            chapters = chapters,
            currentPositionSeconds = startPositionMs / 1000.0,
            isTvEpisode = isTvEpisode
        )

        _state.value = PlayerState(
            isPlaying = true,
            isBuffering = handle != null,
            isCompleted = false,
            positionMs = startPositionMs,
            durationMs = if (handle != null && lib != null) 0L else 3_600_000L, // Updated dynamically by libmpv time-pos/duration
            audioTracks = defaultAudio,
            subtitleTracks = mappedSubs,
            selectedAudioIndex = 0,
            selectedSubtitleIndex = if (mappedSubs.isNotEmpty()) 0 else -1,
            chapters = chapters,
            activeIntroChapter = initialIntro,
            errorMessage = null
        )
    }

    override fun play() {
        mpvHandle?.let {
            synchronized(mpvCoreLock) {
                nativeLib?.mpv_set_property_string(it, "pause", "no")
            }
        }
        _state.value = _state.value.copy(isPlaying = true)
        frameUpdatePending.set(true)
    }

    override fun pause() {
        mpvHandle?.let {
            synchronized(mpvCoreLock) {
                nativeLib?.mpv_set_property_string(it, "pause", "yes")
            }
        }
        _state.value = _state.value.copy(isPlaying = false)
        frameUpdatePending.set(true)
    }

    override fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 3.0f)
        mpvHandle?.let {
            synchronized(mpvCoreLock) {
                nativeLib?.mpv_set_property_string(it, "speed", clamped.toString())
            }
        }
        _state.value = _state.value.copy(playbackSpeed = clamped)
    }

    override fun stop() {
        frameUpdatePending.set(false)
        mpvHandle?.let { handle ->
            execMpvCommand(handle, "stop")
        }
        loadedCues = emptyList()
        externalSubTracks = emptyList()
        synchronized(chapterStateLock) {
            externalChapters = emptyList()
            containerChapters = emptyList()
            detectedVideoFrameRate = 0f
            hasRealDuration = false
            lastResolvedDurationSec = -1.0
            lastResolvedFps = -1f
            chaptersDirty = false
        }
        mpvAudioTrackIds = emptyList()
        mpvSubtitleTrackIds = emptyList()
        lastLoadedTrackCount = -1
        lastLoadedChapterCount = -1
        _videoFrame.value = null
        _state.value = PlayerState()
    }

    override fun togglePlayPause() {
        if (_state.value.isPlaying) pause() else play()
    }

    override fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(positionMs))
        val seconds = clamped / 1000.0
        mpvHandle?.let { execMpvCommand(it, "seek", seconds.toString(), "absolute") }
        frameUpdatePending.set(true)

        val durSec = _state.value.durationMs / 1000.0
        val effectiveChapters = resolveChaptersIfNeeded(_state.value.chapters, durSec)
        val activeIntro = ChapterDetector.findActiveIntroChapter(
            chapters = effectiveChapters,
            currentPositionSeconds = seconds,
            isTvEpisode = isTvEpisodeMode
        )
        val outroStart = if (hasRealDuration) {
            ChapterDetector.findOutroStartSeconds(
                chapters = effectiveChapters,
                totalDurationSeconds = durSec,
                isTvEpisode = isTvEpisodeMode
            )
        } else {
            null
        }
        val showUpNext = isTvEpisodeMode && outroStart != null && seconds >= outroStart
        val activeCue = if (loadedCues.isNotEmpty() && _state.value.selectedSubtitleIndex >= 0) {
            SubtitleParser.findActiveSubtitleText(loadedCues, clamped)
        } else {
            null
        }

        _state.value = _state.value.copy(
            positionMs = clamped,
            chapters = effectiveChapters,
            activeIntroChapter = activeIntro,
            showUpNextPrompt = showUpNext,
            activeSubtitleText = activeCue
        )
    }

    override fun skipIntro() {
        val intro = _state.value.activeIntroChapter ?: return
        val endSec = intro.endSeconds ?: return
        seekTo((endSec * 1000.0).toLong())
    }

    override fun selectAudioTrack(index: Int) {
        val mpvId = mpvAudioTrackIds.getOrNull(index) ?: (index + 1)
        mpvHandle?.let {
            synchronized(mpvCoreLock) {
                nativeLib?.mpv_set_property_string(it, "aid", mpvId.toString())
            }
        }
        _state.value = _state.value.copy(selectedAudioIndex = index)
    }

    override fun selectSubtitleTrack(index: Int) {
        mpvHandle?.let {
            val sidVal = if (index < 0) {
                "no"
            } else {
                val mpvId = mpvSubtitleTrackIds.getOrNull(index) ?: (index + 1)
                mpvId.toString()
            }
            synchronized(mpvCoreLock) {
                nativeLib?.mpv_set_property_string(it, "sid", sidVal)
            }
        }
        val activeCue = if (index >= 0 && loadedCues.isNotEmpty()) {
            SubtitleParser.findActiveSubtitleText(loadedCues, _state.value.positionMs)
        } else {
            null
        }
        _state.value = _state.value.copy(
            selectedSubtitleIndex = index,
            activeSubtitleText = activeCue
        )
    }

    override fun addExternalSubtitle(track: ExternalSubtitleTrack, rawSubtitleContent: String?) {
        val fmt = SubtitleFormat.fromFilenameOrFormat(track.format)
        if (!rawSubtitleContent.isNullOrBlank()) {
            loadedCues = SubtitleParser.parse(rawSubtitleContent, fmt)
        }
        mpvHandle?.let { execMpvCommand(it, "sub-add", track.url, "select") }
        lastLoadedTrackCount = -1

        val newIdx = _state.value.subtitleTracks.size
        val newTrack = SubtitleTrackInfo(
            index = newIdx,
            id = track.id,
            title = "${track.language.uppercase()} (${fmt.name})",
            language = track.language,
            format = fmt,
            isExternal = true,
            externalUrl = track.url
        )
        externalSubTracks = externalSubTracks + newTrack
        val activeCue = if (loadedCues.isNotEmpty()) {
            SubtitleParser.findActiveSubtitleText(loadedCues, _state.value.positionMs)
        } else {
            null
        }
        _state.value = _state.value.copy(
            subtitleTracks = _state.value.subtitleTracks + newTrack,
            selectedSubtitleIndex = newIdx,
            activeSubtitleText = activeCue
        )
    }

    override fun release() {
        val lib = nativeLib
        frameUpdatePending.set(false)
        _videoFrame.value = null
        synchronized(renderLock) {
            renderContext?.let { ctx ->
                lib?.mpv_render_context_set_update_callback(ctx, null, null)
                lib?.mpv_render_context_free(ctx)
            }
            renderContext = null
            composeFrameBitmaps = null
            skiaFrameBitmaps?.forEach { bmp ->
                runCatching { bmp.close() }
            }
            skiaFrameBitmaps = null
        }
        synchronized(mpvCoreLock) {
            mpvHandle?.let { lib?.mpv_terminate_destroy(it) }
            mpvHandle = null
        }
        _state.value = PlayerState()
    }
}

actual fun createPlatformPlayerBackend(): MediaPlayerBackend = LibMpvJnaBackend()

@Composable
actual fun PlatformVideoSurface(
    backend: MediaPlayerBackend,
    modifier: Modifier
) {
    val mpvBackend = backend as? LibMpvJnaBackend
    val videoFrame = if (mpvBackend != null) {
        val frame by mpvBackend.videoFrame.collectAsState()
        frame
    } else {
        null
    }

    // Dedicated high-priority render loop (~60 FPS) isolated from property polling
    LaunchedEffect(mpvBackend) {
        if (mpvBackend == null) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            while (isActive) {
                mpvBackend.renderFrameIfNeeded()
                delay(14L)
            }
        }
    }

    // Separate property & track polling loop (300ms)
    LaunchedEffect(mpvBackend) {
        if (mpvBackend == null) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            var lastPollMs = System.currentTimeMillis()
            while (isActive) {
                val now = System.currentTimeMillis()
                val delta = (now - lastPollMs).coerceAtLeast(1L)
                lastPollMs = now
                mpvBackend.pollPlaybackTick(delta)
                delay(300L)
            }
        }
    }

    val contentScale = when (mpvBackend?.videoResizeMode ?: 0) {
        1 -> ContentScale.Crop
        2 -> ContentScale.FillBounds
        else -> ContentScale.Fit
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        if (videoFrame != null) {
            Image(
                bitmap = videoFrame,
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            val state by backend.state.collectAsState()
            if (state.isBuffering || state.isPlaying) {
                Text(
                    text = page.kelp.core.i18n.LocalKelpStrings.current.playerLoadingVideo,
                    color = Color(0xFF6E6E6E),
                    fontSize = 14.sp
                )
            }
        }
    }
}
