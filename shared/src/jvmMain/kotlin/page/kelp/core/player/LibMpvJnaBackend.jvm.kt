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

                // 1. Check if RPMFusion / full ffmpeg libs exist on the host (multi-SONAME & multi-arch)
                val arch = System.getProperty("os.arch").orEmpty().lowercase()
                val flatpakArch = if (arch.contains("aarch64") || arch.contains("arm64")) "aarch64" else "x86_64"
                val gnuLibSubdir = if (flatpakArch == "aarch64") "aarch64-linux-gnu" else "x86_64-linux-gnu"
                val avCodecNames = listOf("libavcodec.so.63", "libavcodec.so.62", "libavcodec.so.61", "libavcodec.so.60")

                val hostFfmpegDirs = listOf(
                    File("/usr/lib64/ffmpeg"),
                    File("/usr/lib/$gnuLibSubdir/ffmpeg"),
                    File("/usr/local/lib")
                )
                for (dir in hostFfmpegDirs) {
                    val found = avCodecNames.map { File(dir, it) }.firstOrNull { it.exists() }
                    if (found != null) {
                        runCatching { dl.dlopen(found.absolutePath, RTLD_FLAGS) }
                        return
                    }
                }

                // 2. If the host has stripped libavcodec-free, check installed Freedesktop codecs-extra runtimes
                val home = System.getProperty("user.home").orEmpty()
                val flatpakRoots = listOf(
                    File("/var/lib/flatpak/runtime"),
                    File(home, ".local/share/flatpak/runtime")
                )

                val extraLibDirs = mutableListOf<File>()
                val platformLibDirs = mutableListOf<File>()

                for (root in flatpakRoots) {
                    val extraBase = File(root, "org.freedesktop.Platform.codecs-extra/$flatpakArch")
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

                    val platBase = File(root, "org.freedesktop.Platform/$flatpakArch")
                    if (platBase.isDirectory) {
                        platBase.listFiles()?.sortedByDescending { it.name }?.forEach { verDir ->
                            val activeLib = File(verDir, "active/files/lib/$gnuLibSubdir")
                            if (activeLib.isDirectory) {
                                platformLibDirs.add(activeLib)
                            } else {
                                verDir.listFiles()?.firstOrNull { it.isDirectory }?.let { commitDir ->
                                    val libDir = File(commitDir, "files/lib/$gnuLibSubdir")
                                    if (libDir.isDirectory) platformLibDirs.add(libDir)
                                }
                            }
                        }
                    }
                }

                val targetExtraDir = extraLibDirs.firstOrNull { dir ->
                    avCodecNames.any { File(dir, it).exists() }
                } ?: return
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
                    "libx265.so.216"
                ) + avCodecNames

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

            // 1. Check bundled runtime directories first (Compose Desktop appResourcesRootDir / executable dir)
            val bundledDirs = buildList {
                System.getProperty("compose.application.resources.dir")
                    ?.takeIf { it.isNotBlank() }
                    ?.let { add(File(it)) }
                runCatching {
                    val codeLoc = LibMpvNative::class.java.protectionDomain?.codeSource?.location?.toURI()
                    if (codeLoc != null) {
                        val jarDir = File(codeLoc).parentFile
                        if (jarDir != null) {
                            add(jarDir)
                            add(File(jarDir, "resources"))
                            jarDir.parentFile?.let { parent ->
                                add(parent)
                                add(File(parent, "resources"))
                            }
                        }
                    }
                }
                System.getProperty("user.dir")
                    ?.takeIf { it.isNotBlank() }
                    ?.let { add(File(it)) }
            }.distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }

            val osName = System.getProperty("os.name").orEmpty().lowercase()
            val bundledFilenames = when {
                osName.contains("win") -> listOf("libmpv-2.dll", "mpv-2.dll", "mpv-1.dll")
                osName.contains("mac") -> listOf("libmpv.2.dylib", "libmpv.dylib")
                else -> listOf("libmpv.so.2", "libmpv.so")
            }

            for (dir in bundledDirs) {
                for (fileName in bundledFilenames) {
                    val candidateFile = File(dir, fileName)
                    if (candidateFile.isFile) {
                        val loaded = runCatching {
                            Native.load(candidateFile.absolutePath, LibMpvNative::class.java)
                        }.getOrNull()
                        if (loaded != null) return loaded
                    }
                }
            }

            // 2. Fall back to system library search paths (LD_LIBRARY_PATH / /usr/lib64 / Windows PATH)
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
    private val nativeLib: LibMpvNative? = LibMpvNative.loadOrNull(),
    private val allowHeadlessFallback: Boolean = false
) : MediaPlayerBackend {

    override val backendName: String =
        if (nativeLib != null) "libmpv (JNA FFI)" else "libmpv (unavailable)"

    private val renderLock = Any()
    private val mpvCoreLock = Any()
    @Volatile
    private var mpvHandle: Pointer? = null
    @Volatile
    private var renderContext: Pointer? = null
    var lastDiagnostic: String = "uninitialized"
        private set

    val hardwareProfile: DesktopHardwareProfile = DesktopHardwareProbe.probe()

    @Volatile
    private var nativeHostSupported: Boolean = false
    @Volatile
    private var nativeGpuFailedRuntime: Boolean = false
    @Volatile
    private var attachedWindowId: Long = 0L
    @Volatile
    private var activeVoRuntime: String = ""
    @Volatile
    private var activeHwdecRuntime: String = ""

    private data class PendingMpvOpen(
        val cleanUrl: String,
        val headers: Map<String, String>,
        val startPositionMs: Long,
        val externalSubtitles: List<ExternalSubtitleTrack>,
        val isLiveStream: Boolean,
        val targetSpeed: Float,
        val subsOffByDefault: Boolean
    )

    @Volatile
    private var pendingNativeOpen: PendingMpvOpen? = null

    private val _state = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val _videoFrame = MutableStateFlow<ImageBitmap?>(null)
    val videoFrame: StateFlow<ImageBitmap?> = _videoFrame.asStateFlow()

    private val _nativeGpuWindowActive = MutableStateFlow(false)
    val nativeGpuWindowActive: StateFlow<Boolean> = _nativeGpuWindowActive.asStateFlow()

    private val _wantNativeGpuHost = MutableStateFlow(false)
    val wantNativeGpuHost: StateFlow<Boolean> = _wantNativeGpuHost.asStateFlow()

    private val frameUpdatePending = AtomicBoolean(false)

    // Keep strong JNA reference so GC never collects the native callback
    private val renderUpdateCallback = MpvRenderUpdateCallback {
        frameUpdatePending.set(true)
    }

    // Pre-allocated native render buffers (SW fallback only; native GPU renders directly at monitor resolution)
    private var renderWidth = 1920
    private var renderHeight = 1080
    private var currentVolumePercent: Int = 100
    private var currentMuted: Boolean = false
    private var renderStrideBytes = renderWidth * 4L
    private var pixelByteArray = ByteArray(renderWidth * renderHeight * 4)
    private var skiaImageInfo = ImageInfo(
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

    // Double-buffered reusable Skia bitmaps so SW fallback 60 FPS video rendering allocates 0 bitmaps per frame
    private var skiaFrameBitmaps: Array<Bitmap>? = null
    private var composeFrameBitmaps: Array<ImageBitmap>? = null
    private var activeFrameBufferIndex: Int = 0

    private var engineConfig: PlayerEngineConfig = PlayerEngineConfig()
    private var activeResolvedPlan: DesktopMpvResolvedPlan =
        DesktopHardwareProbe.resolvePlan(engineConfig, hardwareProfile, nativeHostEnabled = false)
    private var subtitleDelayMs: Int = 0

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
    @Volatile
    private var isLiveStreamMode: Boolean = false
    @Volatile
    private var lastOpenUrl: String = ""
    private var lastOpenHeaders: Map<String, String> = emptyMap()
    private var liveReconnectAttempts: Int = 0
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

    private fun readPropertyString(name: String): String? {
        val lib = nativeLib ?: return null
        return synchronized(mpvCoreLock) {
            val handle = mpvHandle ?: return null
            readPropertyStringUnlocked(lib, handle, name)
        }
    }

    private fun execMpvCommand(vararg args: String): Int {
        val lib = nativeLib ?: return -1
        return synchronized(mpvCoreLock) {
            val handle = mpvHandle ?: return -1
            lib.mpv_command(handle, StringArray(args))
        }
    }

    private fun initRenderBuffers(width: Int = renderWidth, height: Int = renderHeight) {
        synchronized(renderLock) {
            skiaFrameBitmaps?.forEach { bmp -> runCatching { bmp.close() } }
            skiaFrameBitmaps = null
            composeFrameBitmaps = null

            renderWidth = width
            renderHeight = height
            renderStrideBytes = width * 4L
            pixelByteArray = ByteArray(width * height * 4)
            skiaImageInfo = ImageInfo(
                width,
                height,
                ColorType.BGRA_8888,
                ColorAlphaType.OPAQUE
            )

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
            activeFrameBufferIndex = 0

            runCatching {
                val bmp0 = Bitmap().apply { allocPixels(skiaImageInfo) }
                val bmp1 = Bitmap().apply { allocPixels(skiaImageInfo) }
                skiaFrameBitmaps = arrayOf(bmp0, bmp1)
                composeFrameBitmaps = arrayOf(bmp0.asComposeImageBitmap(), bmp1.asComposeImageBitmap())
            }
        }
    }

    private fun resolveUserAgent(): String {
        val osToken = System.getProperty("os.name").orEmpty().lowercase().let {
            when {
                it.contains("win") -> "Windows NT 10.0; Win64; x64"
                it.contains("mac") -> "Macintosh; Intel Mac OS X 14_0"
                else -> "X11; Linux x86_64"
            }
        }
        return "Mozilla/5.0 ($osToken) ${page.kelp.KelpVersion.USER_AGENT_PRODUCT}"
    }

    private fun configureMpvOptionsBeforeInitUnlocked(
        lib: LibMpvNative,
        handle: Pointer,
        plan: DesktopMpvResolvedPlan,
        wid: Long
    ) {
        val forNativeWindow = plan.useNativeGpuWindow && wid > 0L
        if (forNativeWindow) {
            lib.mpv_set_option_string(handle, "wid", wid.toString())
            lib.mpv_set_option_string(handle, "vo", plan.vo)
            if (plan.gpuApi != "auto") {
                lib.mpv_set_option_string(handle, "gpu-api", plan.gpuApi)
            }
            if (plan.gpuContext != "auto") {
                lib.mpv_set_option_string(handle, "gpu-context", plan.gpuContext)
            }
            when (plan.profile) {
                "fast" -> {
                    lib.mpv_set_option_string(handle, "profile", "fast")
                    lib.mpv_set_option_string(handle, "scale", "bilinear")
                    lib.mpv_set_option_string(handle, "dscale", "bilinear")
                    lib.mpv_set_option_string(handle, "dither", "no")
                }
                "high-quality" -> {
                    lib.mpv_set_option_string(handle, "profile", "high-quality")
                }
            }
            lib.mpv_set_option_string(handle, "hdr-compute-peak", if (plan.hdrComputePeak) "yes" else "no")
            lib.mpv_set_option_string(handle, "tone-mapping", plan.toneMapping)
        } else {
            lib.mpv_set_option_string(handle, "vo", "libmpv")
            lib.mpv_set_option_string(handle, "vd-lavc-dr", "no")
            lib.mpv_set_option_string(handle, "sws-fast", "yes")
            lib.mpv_set_option_string(handle, "hdr-compute-peak", "no")
            lib.mpv_set_option_string(handle, "tone-mapping", plan.toneMapping)
        }

        lib.mpv_set_option_string(handle, "hwdec", plan.hwdec)
        lib.mpv_set_option_string(handle, "vd-lavc-threads", "0")
        lib.mpv_set_option_string(handle, "terminal", "no")
        lib.mpv_set_option_string(handle, "keep-open", "yes")
        lib.mpv_set_option_string(handle, "osd-level", "0")
        lib.mpv_set_option_string(handle, "input-default-bindings", "no")
        lib.mpv_set_option_string(handle, "input-vo-keyboard", "no")
        lib.mpv_set_option_string(handle, "cursor-autohide", "no")
        // Subtitles are rendered by Compose OSD via `sub-text`.
        lib.mpv_set_option_string(handle, "sub-visibility", "no")
        lib.mpv_set_option_string(handle, "sub-auto", "no")
        lib.mpv_set_option_string(
            handle,
            "sub-codepage",
            SubtitleCharsetDecoder.mpvSubCodepageOption(engineConfig.subtitleEncoding)
        )
        lib.mpv_set_option_string(handle, "sub-delay", "${subtitleDelayMs / 1000.0}")
        lib.mpv_set_option_string(handle, "cache", "yes")
        lib.mpv_set_option_string(handle, "demuxer-max-bytes", plan.demuxerMaxBytes)
        lib.mpv_set_option_string(handle, "demuxer-max-back-bytes", plan.demuxerMaxBackBytes)
        lib.mpv_set_option_string(handle, "cache-secs", plan.cacheSecs)
        lib.mpv_set_option_string(handle, "demuxer-seekable-cache", "yes")
        lib.mpv_set_option_string(handle, "hr-seek", plan.hrSeek)
        lib.mpv_set_option_string(handle, "audio-normalize-downmix", if (plan.audioNormalizeDownmix) "yes" else "no")
        lib.mpv_set_option_string(handle, "tls-verify", if (engineConfig.allowInsecureTls) "no" else "yes")
        lib.mpv_set_option_string(handle, "network-timeout", engineConfig.networkTimeoutSec.coerceIn(10, 120).toString())
        lib.mpv_set_option_string(handle, "user-agent", resolveUserAgent())
        lib.mpv_set_option_string(handle, "volume", currentVolumePercent.toString())
        lib.mpv_set_option_string(handle, "mute", if (currentMuted) "yes" else "no")

        val deinterlaceVal = when (engineConfig.deinterlaceMode.lowercase()) {
            "yes", "on" -> "yes"
            "no", "off" -> "no"
            else -> "auto"
        }
        val audioChannelsVal = if (engineConfig.audioChannelMode.equals("stereo", ignoreCase = true)) "stereo" else "auto-safe"
        val spdifVal = if (engineConfig.audioPassthroughEnabled) "ac3,eac3,dts,dts-hd,truehd" else ""
        val exclusiveVal = if (engineConfig.audioExclusiveEnabled) "yes" else "no"
        val afVal = if (engineConfig.audioLoudnessNormEnabled) "lavfi=[dynaudnorm=f=150:g=15]" else ""
        val alangVal = engineConfig.resolvedAudioLanguageCodes().joinToString(",")
        val slangVal = engineConfig.resolvedSubtitleLanguageCodes().joinToString(",")

        lib.mpv_set_option_string(handle, "deinterlace", deinterlaceVal)
        lib.mpv_set_option_string(handle, "audio-channels", audioChannelsVal)
        lib.mpv_set_option_string(handle, "audio-spdif", spdifVal)
        lib.mpv_set_option_string(handle, "audio-exclusive", exclusiveVal)
        lib.mpv_set_option_string(handle, "af", afVal)
        lib.mpv_set_option_string(handle, "alang", alangVal)
        lib.mpv_set_option_string(handle, "slang", slangVal)
    }

    private fun destroyCurrentMpvHandleUnlocked(lib: LibMpvNative?) {
        frameUpdatePending.set(false)
        synchronized(renderLock) {
            renderContext?.let { ctx ->
                lib?.mpv_render_context_set_update_callback(ctx, null, null)
                lib?.mpv_render_context_free(ctx)
            }
            renderContext = null
        }
        mpvHandle?.let { handle ->
            lib?.mpv_terminate_destroy(handle)
        }
        mpvHandle = null
        activeVoRuntime = ""
        activeHwdecRuntime = ""
        _nativeGpuWindowActive.value = false
    }

    private fun ensureSwHandleInitializedUnlocked(lib: LibMpvNative): Boolean {
        if (mpvHandle != null && renderContext != null && !_nativeGpuWindowActive.value) {
            return true
        }
        destroyCurrentMpvHandleUnlocked(lib)
        val swPlan = DesktopHardwareProbe.resolvePlan(engineConfig, hardwareProfile, nativeHostEnabled = false)
        activeResolvedPlan = swPlan
        return runCatching {
            NativeLocaleLib.ensureCNumLocale()
            val handle = lib.mpv_create() ?: run {
                lastDiagnostic = "mpv_create returned null"
                return@runCatching false
            }
            configureMpvOptionsBeforeInitUnlocked(lib, handle, swPlan, wid = 0L)
            val initRc = lib.mpv_initialize(handle)
            if (initRc < 0) {
                lastDiagnostic = "mpv_initialize (SW) failed: $initRc"
                lib.mpv_terminate_destroy(handle)
                return@runCatching false
            }
            mpvHandle = handle
            initRenderBuffers()

            val apiTypeMem = Memory(8L).apply { setString(0L, "sw", "ASCII") }
            val ptrSize = Native.POINTER_SIZE.toLong()
            val structStride = ptrSize * 2L
            val createParams = Memory(structStride * 2L).apply { clear() }
            writeRenderParam(createParams, 0, LibMpvNative.MPV_RENDER_PARAM_API_TYPE, apiTypeMem)
            writeRenderParam(createParams, 1, LibMpvNative.MPV_RENDER_PARAM_INVALID, null)

            val ctxRef = PointerByReference()
            val rc = lib.mpv_render_context_create(ctxRef, handle, createParams)
            lastDiagnostic = "SW initRc=$initRc, renderCtxCreateRc=$rc, ctx=${ctxRef.value != null}, hwdec=${swPlan.hwdec}"
            if (rc >= 0 && ctxRef.value != null) {
                renderContext = ctxRef.value
                lib.mpv_render_context_set_update_callback(ctxRef.value, renderUpdateCallback, null)
                true
            } else {
                destroyCurrentMpvHandleUnlocked(lib)
                false
            }
        }.onFailure { e ->
            lastDiagnostic = "init exception: ${e::class.simpleName}: ${e.message}"
        }.getOrDefault(false)
    }

    /**
     * Enables native GPU (`vo=gpu` / `vo=gpu-next` + `wid`) surface support when running inside
     * the Desktop UI with a translucent Compose OSD overlay host.
     */
    fun enableNativeWindowSupport(enabled: Boolean) {
        val effective = enabled && hardwareProfile.supportsNativeGpuWindow
        synchronized(mpvCoreLock) {
            nativeHostSupported = effective
            activeResolvedPlan = DesktopHardwareProbe.resolvePlan(
                engineConfig,
                hardwareProfile,
                nativeHostEnabled = nativeHostSupported && !nativeGpuFailedRuntime
            )
            _wantNativeGpuHost.value = activeResolvedPlan.useNativeGpuWindow
            // Free idle SW context when native GPU window mode is active so menus use zero video RAM.
            if (activeResolvedPlan.useNativeGpuWindow && attachedWindowId == 0L && lastOpenUrl.isBlank()) {
                destroyCurrentMpvHandleUnlocked(nativeLib)
                lastDiagnostic = "nativeGPU ready (${activeResolvedPlan.compactSummary()})"
            }
        }
    }

    fun resolveCurrentPlan(): DesktopMpvResolvedPlan =
        DesktopHardwareProbe.resolvePlan(
            engineConfig,
            hardwareProfile,
            nativeHostEnabled = nativeHostSupported && !nativeGpuFailedRuntime
        )

    /**
     * Attaches a displayable heavyweight AWT Canvas native handle (X11 Window ID on Linux, HWND on Windows)
     * and initializes `libmpv` with true GPU zero-copy rendering (`vo=gpu` / `vo=gpu-next`).
     * Automatically falls back to embedded SW mode if native GPU initialization fails.
     */
    fun attachNativeWindow(wid: Long): Boolean {
        val lib = nativeLib ?: return false
        if (wid <= 0L) return false
        return synchronized(mpvCoreLock) {
            if (attachedWindowId == wid && mpvHandle != null && _nativeGpuWindowActive.value) {
                pendingNativeOpen?.let { pending ->
                    pendingNativeOpen = null
                    executeMpvOpenUnlocked(lib, mpvHandle!!, pending)
                }
                return@synchronized true
            }
            destroyCurrentMpvHandleUnlocked(lib)
            val plan = DesktopHardwareProbe.resolvePlan(
                engineConfig,
                hardwareProfile,
                nativeHostEnabled = nativeHostSupported && !nativeGpuFailedRuntime
            )
            activeResolvedPlan = plan
            if (!plan.useNativeGpuWindow) {
                val okSw = ensureSwHandleInitializedUnlocked(lib)
                if (okSw) {
                    pendingNativeOpen?.let { pending ->
                        pendingNativeOpen = null
                        executeMpvOpenUnlocked(lib, mpvHandle!!, pending)
                    }
                }
                return@synchronized false
            }

            val okNative = runCatching {
                NativeLocaleLib.ensureCNumLocale()
                val handle = lib.mpv_create() ?: return@runCatching false
                configureMpvOptionsBeforeInitUnlocked(lib, handle, plan, wid = wid)
                val initRc = lib.mpv_initialize(handle)
                if (initRc >= 0) {
                    mpvHandle = handle
                    attachedWindowId = wid
                    _nativeGpuWindowActive.value = true
                    lastDiagnostic = "nativeGPU initRc=$initRc wid=$wid (${plan.compactSummary()})"
                    applyResizeModeUnlocked(lib, handle, videoResizeMode)
                    true
                } else {
                    lastDiagnostic = "nativeGPU init failed (rc=$initRc), falling back to SW"
                    lib.mpv_terminate_destroy(handle)
                    false
                }
            }.onFailure { e ->
                lastDiagnostic = "nativeGPU exception: ${e::class.simpleName}: ${e.message}"
            }.getOrDefault(false)

            if (okNative) {
                pendingNativeOpen?.let { pending ->
                    pendingNativeOpen = null
                    executeMpvOpenUnlocked(lib, mpvHandle!!, pending)
                }
                true
            } else {
                attachedWindowId = 0L
                nativeGpuFailedRuntime = true
                _nativeGpuWindowActive.value = false
                _wantNativeGpuHost.value = false
                if (ensureSwHandleInitializedUnlocked(lib)) {
                    pendingNativeOpen?.let { pending ->
                        pendingNativeOpen = null
                        executeMpvOpenUnlocked(lib, mpvHandle!!, pending)
                    }
                }
                false
            }
        }
    }

    /**
     * Synchronously destroys the native GPU `libmpv` instance BEFORE the AWT Canvas is removed from the hierarchy,
     * preventing X11 `BadWindow` or Vulkan/D3D11 swapchain teardown errors.
     */
    fun detachNativeWindow(wid: Long = 0L) {
        synchronized(mpvCoreLock) {
            if (wid != 0L && attachedWindowId != 0L && attachedWindowId != wid) {
                return
            }
            pendingNativeOpen = null
            if (_nativeGpuWindowActive.value || attachedWindowId != 0L) {
                destroyCurrentMpvHandleUnlocked(nativeLib)
                attachedWindowId = 0L
                lastDiagnostic = "nativeGPU detached"
            }
        }
    }

    init {
        val lib = nativeLib
        if (lib != null) {
            synchronized(mpvCoreLock) {
                ensureSwHandleInitializedUnlocked(lib)
            }
        }
    }

    private fun mapResizeModeSetting(mode: String): Int = when (mode.lowercase()) {
        "zoom", "crop" -> 1
        "fill", "stretch" -> 2
        else -> 0
    }

    override fun applyEngineConfig(config: PlayerEngineConfig) {
        val prevEncoding = engineConfig.subtitleEncoding
        val prevVo = engineConfig.desktopVideoOutput
        val prevApi = engineConfig.desktopGpuApi
        engineConfig = config
        autoFrameRateEnabled = config.autoFrameRateEnabled
        subtitleDelayMs = config.subtitleDelayMs.coerceIn(-5_000, 5_000)

        if (prevVo != config.desktopVideoOutput || prevApi != config.desktopGpuApi) {
            nativeGpuFailedRuntime = false
        }

        val (targetW, targetH) = when (config.desktopRenderResolution.lowercase()) {
            "720p" -> 1280 to 720
            "1440p", "2k" -> 2560 to 1440
            "2160p", "4k" -> 3840 to 2160
            else -> 1920 to 1080
        }
        if (renderContext != null && (targetW != renderWidth || targetH != renderHeight)) {
            initRenderBuffers(targetW, targetH)
        } else if (renderContext == null) {
            renderWidth = targetW
            renderHeight = targetH
        }

        val plan = DesktopHardwareProbe.resolvePlan(
            config,
            hardwareProfile,
            nativeHostEnabled = nativeHostSupported && !nativeGpuFailedRuntime
        )
        activeResolvedPlan = plan
        _wantNativeGpuHost.value = plan.useNativeGpuWindow

        val lib = nativeLib
        if (lib != null) {
            val deinterlaceVal = when (config.deinterlaceMode.lowercase()) {
                "yes", "on" -> "yes"
                "no", "off" -> "no"
                else -> "auto"
            }
            val audioChannelsVal = if (config.audioChannelMode.equals("stereo", ignoreCase = true)) "stereo" else "auto-safe"
            val spdifVal = if (config.audioPassthroughEnabled) "ac3,eac3,dts,dts-hd,truehd" else ""
            val exclusiveVal = if (config.audioExclusiveEnabled) "yes" else "no"
            val afVal = if (config.audioLoudnessNormEnabled) "lavfi=[dynaudnorm=f=150:g=15]" else ""
            val alangVal = config.resolvedAudioLanguageCodes().joinToString(",")
            val slangVal = config.resolvedSubtitleLanguageCodes().joinToString(",")
            val subCodepageVal = SubtitleCharsetDecoder.mpvSubCodepageOption(config.subtitleEncoding)

            synchronized(mpvCoreLock) {
                val handle = mpvHandle
                if (handle != null) {
                    lib.mpv_set_property_string(handle, "hwdec", plan.hwdec)
                    lib.mpv_set_property_string(handle, "demuxer-max-bytes", plan.demuxerMaxBytes)
                    lib.mpv_set_property_string(handle, "demuxer-max-back-bytes", plan.demuxerMaxBackBytes)
                    lib.mpv_set_property_string(handle, "cache-secs", plan.cacheSecs)
                    lib.mpv_set_property_string(handle, "hr-seek", plan.hrSeek)
                    lib.mpv_set_property_string(handle, "hdr-compute-peak", if (plan.hdrComputePeak) "yes" else "no")
                    lib.mpv_set_property_string(handle, "tone-mapping", plan.toneMapping)
                    lib.mpv_set_property_string(handle, "audio-normalize-downmix", if (plan.audioNormalizeDownmix) "yes" else "no")
                    lib.mpv_set_property_string(handle, "network-timeout", config.networkTimeoutSec.coerceIn(10, 120).toString())
                    lib.mpv_set_property_string(handle, "deinterlace", deinterlaceVal)
                    lib.mpv_set_property_string(handle, "audio-channels", audioChannelsVal)
                    lib.mpv_set_property_string(handle, "audio-spdif", spdifVal)
                    lib.mpv_set_property_string(handle, "audio-exclusive", exclusiveVal)
                    lib.mpv_set_property_string(handle, "af", afVal)
                    lib.mpv_set_property_string(handle, "alang", alangVal)
                    lib.mpv_set_property_string(handle, "slang", slangVal)
                    lib.mpv_set_property_string(handle, "sub-delay", "${subtitleDelayMs / 1000.0}")
                    lib.mpv_set_property_string(handle, "sub-codepage", subCodepageVal)
                    lib.mpv_set_property_string(handle, "tls-verify", if (config.allowInsecureTls) "no" else "yes")
                }
            }
            if (prevEncoding != config.subtitleEncoding && lastOpenUrl.isNotBlank()) {
                execMpvCommand("sub-reload")
            }
        }
        _state.value = _state.value.copy(subtitleDelayMs = subtitleDelayMs)
    }

    override fun setSubtitleDelayMs(delayMs: Int) {
        val clamped = delayMs.coerceIn(-5_000, 5_000)
        subtitleDelayMs = clamped
        synchronized(mpvCoreLock) {
            val handle = mpvHandle
            if (handle != null) {
                nativeLib?.mpv_set_property_string(handle, "sub-delay", "${clamped / 1000.0}")
            }
        }
        val cur = _state.value
        val activeCue = if (loadedCues.isNotEmpty() && cur.selectedSubtitleIndex >= 0) {
            SubtitleParser.findActiveSubtitleText(loadedCues, (cur.positionMs - clamped).coerceAtLeast(0L))
        } else {
            cur.activeSubtitleText
        }
        _state.value = cur.copy(subtitleDelayMs = clamped, activeSubtitleText = activeCue)
    }

    override fun getDiagnosticSummary(): String {
        val plan = resolveCurrentPlan()
        val liveVo = activeVoRuntime.takeIf { it.isNotBlank() }?.let { "vo=$it" }
        val liveHw = activeHwdecRuntime.takeIf { it.isNotBlank() }?.let { "hwdec=$it" }
        val livePart = listOfNotNull(liveVo, liveHw).joinToString(" • ").ifBlank { plan.compactSummary() }
        return "$backendName  •  $livePart  •  ${hardwareProfile.gpuSummary}  •  buffer=${engineConfig.bufferProfile}"
    }

    private fun applyResizeModeUnlocked(lib: LibMpvNative, handle: Pointer, mode: Int) {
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

    fun setResizeMode(mode: Int) {
        videoResizeMode = mode
        val lib = nativeLib ?: return
        synchronized(mpvCoreLock) {
            val handle = mpvHandle ?: return
            applyResizeModeUnlocked(lib, handle, mode)
        }
        frameUpdatePending.set(true)
    }

    /**
     * Renders the next video frame from `libmpv` into [videoFrame] if a frame update is pending.
     */
    fun renderFrameIfNeeded(): Boolean {
        val lib = nativeLib ?: return false

        if (!frameUpdatePending.getAndSet(false)) {
            return false
        }

        val bitmap: ImageBitmap? = synchronized(renderLock) {
            val activeCtx = renderContext ?: return false
            val params = renderParamsMemory ?: return false
            val pixelPtr = alignedPixelPointer ?: return false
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

    private fun drainMpvEvents() {
        val lib = nativeLib ?: return
        val ptrSize = Native.POINTER_SIZE.toLong()
        val dataOffset = if (ptrSize == 8L) 16L else 12L

        for (step in 0 until 16) {
            val evPtr = synchronized(mpvCoreLock) {
                val handle = mpvHandle ?: return
                lib.mpv_wait_event(handle, 0.0)
            } ?: break
            val eventId = evPtr.getInt(0L)
            if (eventId == LibMpvNative.MPV_EVENT_NONE) break

            when (eventId) {
                LibMpvNative.MPV_EVENT_FILE_LOADED -> {
                    lastLoadedTrackCount = -1
                    lastLoadedChapterCount = -1
                    liveReconnectAttempts = 0
                    activeVoRuntime = ""
                    activeHwdecRuntime = ""
                    synchronized(chapterStateLock) {
                        detectedVideoFrameRate = 0f
                        chaptersDirty = true
                    }
                    _state.value = _state.value.copy(isReconnecting = false)
                    frameUpdatePending.set(true)
                }
                LibMpvNative.MPV_EVENT_END_FILE -> {
                    val endFilePtr = evPtr.getPointer(dataOffset)
                    if (endFilePtr != null) {
                        val reason = endFilePtr.getInt(0L)
                        val errCode = endFilePtr.getInt(4L)
                        if (reason == LibMpvNative.MPV_END_FILE_REASON_ERROR && errCode < 0) {
                            if (isLiveStreamMode && liveReconnectAttempts < 2 && lastOpenUrl.isNotBlank()) {
                                liveReconnectAttempts++
                                _state.value = _state.value.copy(
                                    isPlaying = false,
                                    isBuffering = true,
                                    isReconnecting = true,
                                    errorMessage = null
                                )
                                execMpvCommand("loadfile", lastOpenUrl, "replace")
                            } else {
                                val s = page.kelp.core.i18n.KelpI18n.current
                                val errText = lib.mpv_error_string(errCode) ?: s.playerErrCode(errCode)
                                _state.value = _state.value.copy(
                                    isPlaying = false,
                                    isBuffering = false,
                                    isReconnecting = false,
                                    errorMessage = s.playerErrPlayback(errText)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun refreshMpvTracksIfNeeded() {
        if (lastLoadedTrackCount >= 0) return
        val trackCount = readPropertyString("track-list/count")?.toIntOrNull() ?: return
        if (trackCount <= 0) return
        lastLoadedTrackCount = trackCount

        val discoveredAudio = mutableListOf<AudioTrackInfo>()
        val discoveredAudioIds = mutableListOf<Int>()
        val discoveredSubs = mutableListOf<SubtitleTrackInfo>()
        val discoveredSubIds = mutableListOf<Int>()

        for (i in 0 until trackCount) {
            val type = readPropertyString("track-list/$i/type") ?: continue
            val id = readPropertyString("track-list/$i/id")?.toIntOrNull() ?: (i + 1)
            val title = readPropertyString("track-list/$i/title")
            val lang = readPropertyString("track-list/$i/lang") ?: "und"
            val codec = readPropertyString("track-list/$i/codec") ?: ""

            when (type) {
                "audio" -> {
                    val channels = readPropertyString("track-list/$i/demux-channel-count")?.toIntOrNull() ?: 2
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
        val subsOffByDefault = engineConfig.preferredSubtitleLanguage.equals("off", ignoreCase = true)
        val selectedSubIdx = if (combinedSubs.isNotEmpty() && current.selectedSubtitleIndex < 0 && !subsOffByDefault) {
            0
        } else {
            current.selectedSubtitleIndex
        }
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

    private fun refreshMpvChaptersIfNeeded(durationSec: Double?) {
        if (lastLoadedChapterCount >= 0) return
        val chapterCount = readPropertyString("chapter-list/count")?.toIntOrNull() ?: return
        lastLoadedChapterCount = chapterCount
        if (chapterCount <= 0) return

        val rawChapters = mutableListOf<Pair<String, Double>>()
        for (i in 0 until chapterCount) {
            val timeSec = readPropertyString("chapter-list/$i/time")?.toDoubleOrNull() ?: continue
            val rawTitle = readPropertyString("chapter-list/$i/title")?.trim().orEmpty()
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
        val lib = nativeLib
        if (lib != null && mpvHandle != null) {
            drainMpvEvents()

            var timePosSec: Double? = null
            var durationSec: Double? = null
            var cacheDurSec: Double? = null
            var mpvSeekable: Boolean? = null
            var videoFps: Double? = null
            var videoW: Int? = null
            var videoH: Int? = null
            var vCodec: String? = null
            var aCodec: String? = null
            var aChannels: Int? = null
            var pausedForCache = false
            var eofReached = false
            var subText: String? = null
            val needMpvSubText = current.selectedSubtitleIndex >= 0 && loadedCues.isEmpty()

            synchronized(mpvCoreLock) {
                val handle = mpvHandle ?: return
                timePosSec = readPropertyStringUnlocked(lib, handle, "time-pos")?.toDoubleOrNull()
                durationSec = readPropertyStringUnlocked(lib, handle, "duration")?.toDoubleOrNull()
                if (isLiveStreamMode) {
                    cacheDurSec = readPropertyStringUnlocked(lib, handle, "demuxer-cache-duration")?.toDoubleOrNull()
                }
                mpvSeekable = readPropertyStringUnlocked(lib, handle, "seekable")?.let { it == "yes" }
                if (detectedVideoFrameRate <= 1f) {
                    videoFps = readPropertyStringUnlocked(lib, handle, "container-fps")?.toDoubleOrNull()
                        ?: readPropertyStringUnlocked(lib, handle, "estimated-vf-fps")?.toDoubleOrNull()
                }
                if (current.streamVideoWidth <= 0 || current.streamVideoCodec.isBlank()) {
                    videoW = readPropertyStringUnlocked(lib, handle, "video-params/w")?.toIntOrNull()
                    videoH = readPropertyStringUnlocked(lib, handle, "video-params/h")?.toIntOrNull()
                    vCodec = readPropertyStringUnlocked(lib, handle, "video-codec")?.takeIf { it.isNotBlank() }
                }
                if (current.streamAudioCodec.isBlank() || current.streamAudioChannels <= 0) {
                    aCodec = readPropertyStringUnlocked(lib, handle, "audio-codec-name")?.takeIf { it.isNotBlank() }
                    aChannels = readPropertyStringUnlocked(lib, handle, "audio-params/channel-count")?.toIntOrNull()
                }
                if (activeVoRuntime.isBlank()) {
                    readPropertyStringUnlocked(lib, handle, "current-vo")
                        ?.takeIf { it.isNotBlank() }
                        ?.let { activeVoRuntime = it }
                }
                if (activeHwdecRuntime.isBlank() && timePosSec != null) {
                    readPropertyStringUnlocked(lib, handle, "hwdec-current")
                        ?.takeIf { it.isNotBlank() }
                        ?.let { activeHwdecRuntime = it }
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
                refreshMpvTracksIfNeeded()
                if (!isLiveStreamMode) {
                    refreshMpvChaptersIfNeeded(durationSec)
                }

                val posSecVal = timePosSec
                val durSecVal = durationSec
                val posMs = (posSecVal * 1000.0).toLong().coerceAtLeast(0L)
                val rawDurMs = if (durSecVal != null && durSecVal > 0.0) {
                    (durSecVal * 1000.0).toLong()
                } else {
                    0L
                }
                val cacheMs = ((cacheDurSec ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L)

                val effectiveSeekable: Boolean
                val durMs: Long
                val liveWinMs: Long
                val liveOffMs: Long

                if (isLiveStreamMode) {
                    // For Live TV in libmpv: only treat as seekable if the demuxer actually exposes a real DVR/timeshift window (>15s).
                    val dvrWindow = if (rawDurMs > 15_000L && rawDurMs < 24L * 3600_000L) rawDurMs else 0L
                    effectiveSeekable = (mpvSeekable == true) && dvrWindow > 15_000L
                    liveWinMs = if (effectiveSeekable) dvrWindow else 0L
                    durMs = liveWinMs
                    liveOffMs = if (effectiveSeekable) (dvrWindow - posMs).coerceAtLeast(0L) else 0L
                } else {
                    if (rawDurMs > 0L) hasRealDuration = true
                    durMs = if (rawDurMs > 0L) rawDurMs else current.durationMs
                    effectiveSeekable = (mpvSeekable != false) && durMs > 0L
                    liveWinMs = 0L
                    liveOffMs = 0L
                }

                val durSecForEval = durMs / 1000.0
                val latestChapters = if (isLiveStreamMode) emptyList() else resolveChaptersIfNeeded(_state.value.chapters, durSecForEval)

                val activeIntro = if (isLiveStreamMode) null else ChapterDetector.findActiveIntroChapter(
                    chapters = latestChapters,
                    currentPositionSeconds = posSecVal,
                    isTvEpisode = isTvEpisodeMode
                )
                val outroStart = if (!isLiveStreamMode && hasRealDuration) {
                    ChapterDetector.findOutroStartSeconds(
                        chapters = latestChapters,
                        totalDurationSeconds = durSecForEval,
                        isTvEpisode = isTvEpisodeMode
                    )
                } else {
                    null
                }
                val showUpNext = !isLiveStreamMode && isTvEpisodeMode && (eofReached || (outroStart != null && posSecVal >= outroStart))
                val parsedCue = if (loadedCues.isNotEmpty() && _state.value.selectedSubtitleIndex >= 0) {
                    SubtitleParser.findActiveSubtitleText(loadedCues, (posMs - subtitleDelayMs).coerceAtLeast(0L))
                } else {
                    null
                }

                val latestState = _state.value
                _state.value = latestState.copy(
                    positionMs = posMs,
                    durationMs = durMs,
                    isBuffering = pausedForCache,
                    isCompleted = !isLiveStreamMode && eofReached,
                    chapters = latestChapters,
                    activeIntroChapter = activeIntro,
                    showUpNextPrompt = showUpNext,
                    activeSubtitleText = parsedCue ?: if (latestState.selectedSubtitleIndex >= 0) subText else null,
                    isLiveStream = isLiveStreamMode,
                    isSeekable = effectiveSeekable,
                    isDynamicLiveWindow = isLiveStreamMode && cacheMs > 0L,
                    liveWindowDurationMs = liveWinMs,
                    liveOffsetMs = liveOffMs,
                    streamVideoWidth = videoW?.takeIf { it > 0 } ?: latestState.streamVideoWidth,
                    streamVideoHeight = videoH?.takeIf { it > 0 } ?: latestState.streamVideoHeight,
                    streamVideoFps = detectedVideoFrameRate.takeIf { it > 1f } ?: latestState.streamVideoFps,
                    streamVideoCodec = vCodec ?: latestState.streamVideoCodec,
                    streamAudioCodec = aCodec ?: latestState.streamAudioCodec,
                    streamAudioChannels = aChannels?.takeIf { it > 0 } ?: latestState.streamAudioChannels,
                    isReconnecting = if (!pausedForCache) false else latestState.isReconnecting
                )
                return
            }
        }

        if (!current.isPlaying) return
        val nextPos = (current.positionMs + deltaMs).coerceAtMost(current.durationMs)
        _state.value = current.copy(positionMs = nextPos)
    }

    private fun executeMpvOpenUnlocked(
        lib: LibMpvNative,
        handle: Pointer,
        req: PendingMpvOpen
    ) {
        val plan = activeResolvedPlan
        if (req.headers.isNotEmpty()) {
            val userAgent = req.headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
            if (!userAgent.isNullOrBlank()) {
                lib.mpv_set_property_string(handle, "user-agent", userAgent)
            }
            val otherHeaders = req.headers.entries.filterNot { it.key.equals("User-Agent", ignoreCase = true) }
            if (otherHeaders.isNotEmpty()) {
                val joined = otherHeaders.joinToString(",") { "${it.key}: ${it.value}" }
                lib.mpv_set_property_string(handle, "http-header-fields", joined)
            } else {
                lib.mpv_set_property_string(handle, "http-header-fields", "")
            }
        } else {
            lib.mpv_set_property_string(handle, "http-header-fields", "")
        }

        val isHttpUrl = req.cleanUrl.startsWith("http://", ignoreCase = true) ||
            req.cleanUrl.startsWith("https://", ignoreCase = true)

        if (req.isLiveStream) {
            lib.mpv_set_property_string(handle, "force-seekable", "no")
            lib.mpv_set_property_string(handle, "stream-lavf-o", "reconnect=1,reconnect_streamed=1,reconnect_at_eof=1,reconnect_delay_max=4")
            lib.mpv_set_property_string(handle, "demuxer-max-bytes", "24MiB")
            lib.mpv_set_property_string(handle, "demuxer-max-back-bytes", "8MiB")
            lib.mpv_set_property_string(handle, "cache-secs", "10")
            val liveDeinterlace = if (engineConfig.deinterlaceMode.equals("no", ignoreCase = true)) "no" else "auto"
            lib.mpv_set_property_string(handle, "deinterlace", liveDeinterlace)
            lib.mpv_set_property_string(handle, "start", "none")
        } else {
            lib.mpv_set_property_string(handle, "force-seekable", "yes")
            lib.mpv_set_property_string(
                handle,
                "stream-lavf-o",
                if (isHttpUrl) "reconnect=1,reconnect_streamed=1,reconnect_on_network_error=1,reconnect_delay_max=5" else ""
            )
            lib.mpv_set_property_string(handle, "demuxer-max-bytes", plan.demuxerMaxBytes)
            lib.mpv_set_property_string(handle, "demuxer-max-back-bytes", plan.demuxerMaxBackBytes)
            lib.mpv_set_property_string(handle, "cache-secs", plan.cacheSecs)
            lib.mpv_set_property_string(handle, "hr-seek", plan.hrSeek)
            if (req.startPositionMs > 0L) {
                lib.mpv_set_property_string(handle, "start", "${req.startPositionMs / 1000.0}")
            } else {
                lib.mpv_set_property_string(handle, "start", "none")
            }
        }
        lib.mpv_set_property_string(handle, "speed", req.targetSpeed.toString())
        lib.mpv_set_property_string(handle, "sub-delay", "${subtitleDelayMs / 1000.0}")
        lib.mpv_set_property_string(
            handle,
            "sub-codepage",
            SubtitleCharsetDecoder.mpvSubCodepageOption(engineConfig.subtitleEncoding)
        )
        lib.mpv_set_property_string(handle, "vid", "auto")
        lib.mpv_set_property_string(handle, "aid", "auto")
        lib.mpv_set_property_string(handle, "sid", if (req.subsOffByDefault) "no" else "auto")
        lib.mpv_set_property_string(handle, "pause", "no")
        lib.mpv_command(handle, StringArray(arrayOf("loadfile", req.cleanUrl, "replace")))
        for (sub in req.externalSubtitles) {
            lib.mpv_command(handle, StringArray(arrayOf("sub-add", sub.url, if (req.subsOffByDefault) "cached" else "auto")))
        }
        frameUpdatePending.set(true)
    }

    override suspend fun open(
        url: String,
        headers: Map<String, String>,
        startPositionMs: Long,
        externalSubtitles: List<ExternalSubtitleTrack>,
        chapters: List<VideoChapter>,
        isTvEpisode: Boolean,
        isLiveStream: Boolean
    ) {
        isTvEpisodeMode = isTvEpisode
        isLiveStreamMode = isLiveStream
        liveReconnectAttempts = 0
        activeVoRuntime = ""
        activeHwdecRuntime = ""
        loadedCues = emptyList()
        synchronized(chapterStateLock) {
            externalChapters = if (isLiveStream) emptyList() else chapters
            containerChapters = emptyList()
            detectedVideoFrameRate = 0f
            hasRealDuration = (!isLiveStream && nativeLib == null)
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
        lastOpenUrl = cleanUrl
        lastOpenHeaders = headers
        if (cleanUrl.isBlank()) {
            _state.value = PlayerState(
                isPlaying = false,
                isBuffering = false,
                isLiveStream = isLiveStream,
                isSeekable = !isLiveStream,
                errorMessage = page.kelp.core.i18n.KelpI18n.current.playerErrResolveValidUrl
            )
            return
        }

        if (nativeLib == null && !allowHeadlessFallback) {
            val osName = System.getProperty("os.name").orEmpty().lowercase()
            val installHint = if (osName.contains("win")) {
                page.kelp.core.i18n.KelpI18n.current.playerErrMissingLibmpvWindows
            } else {
                page.kelp.core.i18n.KelpI18n.current.playerErrMissingLibmpvLinux
            }
            page.kelp.core.diagnostics.KelpLogger.error("PLAYER", "libmpv unavailable ($lastDiagnostic)")
            _state.value = PlayerState(
                isPlaying = false,
                isBuffering = false,
                isLiveStream = isLiveStream,
                isSeekable = !isLiveStream,
                errorMessage = installHint
            )
            return
        }

        val headlessFallbackAudio = if (nativeLib == null) {
            listOf(
                AudioTrackInfo(0, "aid_1", page.kelp.core.i18n.KelpI18n.current.playerOriginalAudioTrack, "cs", "eac3", 6),
                AudioTrackInfo(1, "aid_2", "English Audio Track", "en", "ac3", 6)
            )
        } else {
            emptyList()
        }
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

        val targetSpeed = if (isLiveStream) 1.0f else engineConfig.defaultPlaybackSpeed.coerceIn(0.25f, 3.0f)
        val subsOffByDefault = engineConfig.preferredSubtitleLanguage.equals("off", ignoreCase = true)
        setResizeMode(mapResizeModeSetting(engineConfig.defaultResizeMode))

        val initialIntro = if (isLiveStream) null else ChapterDetector.findActiveIntroChapter(
            chapters = chapters,
            currentPositionSeconds = startPositionMs / 1000.0,
            isTvEpisode = isTvEpisode
        )
        val lib = nativeLib

        _state.value = PlayerState(
            isPlaying = true,
            isBuffering = lib != null,
            isCompleted = false,
            positionMs = if (isLiveStream) 0L else startPositionMs,
            durationMs = if (isLiveStream) 0L else if (lib != null) 0L else 3_600_000L,
            audioTracks = headlessFallbackAudio,
            subtitleTracks = mappedSubs,
            selectedAudioIndex = 0,
            selectedSubtitleIndex = if (!subsOffByDefault && mappedSubs.isNotEmpty()) 0 else -1,
            chapters = if (isLiveStream) emptyList() else chapters,
            activeIntroChapter = initialIntro,
            playbackSpeed = targetSpeed,
            subtitleDelayMs = subtitleDelayMs,
            errorMessage = null,
            isLiveStream = isLiveStream,
            isSeekable = !isLiveStream,
            isReconnecting = false,
            volumePercent = currentVolumePercent,
            isMuted = currentMuted
        )

        if (lib != null) {
            val req = PendingMpvOpen(
                cleanUrl = cleanUrl,
                headers = headers,
                startPositionMs = startPositionMs,
                externalSubtitles = externalSubtitles,
                isLiveStream = isLiveStream,
                targetSpeed = targetSpeed,
                subsOffByDefault = subsOffByDefault
            )
            var queuedForNativeWindow = false
            synchronized(mpvCoreLock) {
                val plan = resolveCurrentPlan()
                activeResolvedPlan = plan
                _wantNativeGpuHost.value = plan.useNativeGpuWindow
                if (plan.useNativeGpuWindow) {
                    val activeHandle = mpvHandle
                    if (attachedWindowId > 0L && activeHandle != null && _nativeGpuWindowActive.value) {
                        pendingNativeOpen = null
                        executeMpvOpenUnlocked(lib, activeHandle, req)
                    } else {
                        pendingNativeOpen = req
                        queuedForNativeWindow = true
                    }
                } else {
                    pendingNativeOpen = null
                    if (ensureSwHandleInitializedUnlocked(lib)) {
                        mpvHandle?.let { executeMpvOpenUnlocked(lib, it, req) }
                    }
                }
            }

            if (queuedForNativeWindow) {
                // Wait briefly for DesktopGpuPlayerHost's SwingPanel Canvas to become displayable and attach its wid.
                val deadline = System.currentTimeMillis() + 2000L
                while (System.currentTimeMillis() < deadline && pendingNativeOpen === req && lastOpenUrl == cleanUrl) {
                    delay(20L)
                }
                if (pendingNativeOpen === req && lastOpenUrl == cleanUrl) {
                    synchronized(mpvCoreLock) {
                        if (pendingNativeOpen === req && lastOpenUrl == cleanUrl) {
                            pendingNativeOpen = null
                            nativeGpuFailedRuntime = true
                            _wantNativeGpuHost.value = false
                            lastDiagnostic = "nativeGPU wid attach timed out, falling back to SW"
                            if (ensureSwHandleInitializedUnlocked(lib)) {
                                mpvHandle?.let { executeMpvOpenUnlocked(lib, it, req) }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun setVolume(percent: Int) {
        val clamped = percent.coerceIn(0, 150)
        currentVolumePercent = clamped
        if (clamped > 0 && currentMuted) {
            currentMuted = false
            synchronized(mpvCoreLock) {
                mpvHandle?.let { nativeLib?.mpv_set_property_string(it, "mute", "no") }
            }
        }
        synchronized(mpvCoreLock) {
            mpvHandle?.let { nativeLib?.mpv_set_property_string(it, "volume", clamped.toString()) }
        }
        _state.value = _state.value.copy(volumePercent = clamped, isMuted = currentMuted)
    }

    override fun toggleMute() {
        currentMuted = !currentMuted
        synchronized(mpvCoreLock) {
            mpvHandle?.let { nativeLib?.mpv_set_property_string(it, "mute", if (currentMuted) "yes" else "no") }
        }
        _state.value = _state.value.copy(isMuted = currentMuted)
    }

    override fun play() {
        synchronized(mpvCoreLock) {
            mpvHandle?.let { nativeLib?.mpv_set_property_string(it, "pause", "no") }
        }
        _state.value = _state.value.copy(isPlaying = true)
        frameUpdatePending.set(true)
    }

    override fun pause() {
        synchronized(mpvCoreLock) {
            mpvHandle?.let { nativeLib?.mpv_set_property_string(it, "pause", "yes") }
        }
        _state.value = _state.value.copy(isPlaying = false)
        frameUpdatePending.set(true)
    }

    override fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 3.0f)
        synchronized(mpvCoreLock) {
            mpvHandle?.let { nativeLib?.mpv_set_property_string(it, "speed", clamped.toString()) }
        }
        _state.value = _state.value.copy(playbackSpeed = clamped)
    }

    override fun stop() {
        pendingNativeOpen = null
        frameUpdatePending.set(false)
        execMpvCommand("stop")
        isLiveStreamMode = false
        lastOpenUrl = ""
        lastOpenHeaders = emptyMap()
        liveReconnectAttempts = 0
        activeVoRuntime = ""
        activeHwdecRuntime = ""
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
        if (isLiveStreamMode && !_state.value.canSeek) {
            return
        }
        val clamped = positionMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(positionMs))
        val seconds = clamped / 1000.0
        execMpvCommand("seek", seconds.toString(), "absolute")
        frameUpdatePending.set(true)

        val durSec = _state.value.durationMs / 1000.0
        val effectiveChapters = if (isLiveStreamMode) emptyList() else resolveChaptersIfNeeded(_state.value.chapters, durSec)
        val activeIntro = if (isLiveStreamMode) null else ChapterDetector.findActiveIntroChapter(
            chapters = effectiveChapters,
            currentPositionSeconds = seconds,
            isTvEpisode = isTvEpisodeMode
        )
        val outroStart = if (!isLiveStreamMode && hasRealDuration) {
            ChapterDetector.findOutroStartSeconds(
                chapters = effectiveChapters,
                totalDurationSeconds = durSec,
                isTvEpisode = isTvEpisodeMode
            )
        } else {
            null
        }
        val showUpNext = !isLiveStreamMode && isTvEpisodeMode && outroStart != null && seconds >= outroStart
        val activeCue = if (loadedCues.isNotEmpty() && _state.value.selectedSubtitleIndex >= 0) {
            SubtitleParser.findActiveSubtitleText(loadedCues, (clamped - subtitleDelayMs).coerceAtLeast(0L))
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

    override fun seekToLiveEdge() {
        if (_state.value.canSeek) {
            execMpvCommand("seek", "100", "absolute-percent")
            play()
        } else if (lastOpenUrl.isNotBlank()) {
            liveReconnectAttempts = 0
            synchronized(mpvCoreLock) {
                val handle = mpvHandle ?: return
                nativeLib?.mpv_set_property_string(handle, "pause", "no")
                nativeLib?.mpv_command(handle, StringArray(arrayOf("loadfile", lastOpenUrl, "replace")))
            }
            _state.value = _state.value.copy(isPlaying = true, isBuffering = true, isReconnecting = false, errorMessage = null)
            frameUpdatePending.set(true)
        }
    }

    override fun skipIntro() {
        val intro = _state.value.activeIntroChapter ?: return
        val endSec = intro.endSeconds ?: return
        seekTo((endSec * 1000.0).toLong())
    }

    override fun selectAudioTrack(index: Int) {
        val mpvId = mpvAudioTrackIds.getOrNull(index) ?: (index + 1)
        synchronized(mpvCoreLock) {
            mpvHandle?.let { nativeLib?.mpv_set_property_string(it, "aid", mpvId.toString()) }
        }
        _state.value = _state.value.copy(selectedAudioIndex = index)
    }

    override fun selectSubtitleTrack(index: Int) {
        val sidVal = if (index < 0) {
            "no"
        } else {
            val mpvId = mpvSubtitleTrackIds.getOrNull(index) ?: (index + 1)
            mpvId.toString()
        }
        synchronized(mpvCoreLock) {
            mpvHandle?.let { nativeLib?.mpv_set_property_string(it, "sid", sidVal) }
        }
        val activeCue = if (index >= 0 && loadedCues.isNotEmpty()) {
            SubtitleParser.findActiveSubtitleText(loadedCues, (_state.value.positionMs - subtitleDelayMs).coerceAtLeast(0L))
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
        execMpvCommand("sub-add", track.url, "select")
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
        pendingNativeOpen = null
        frameUpdatePending.set(false)
        _videoFrame.value = null
        synchronized(mpvCoreLock) {
            destroyCurrentMpvHandleUnlocked(lib)
            attachedWindowId = 0L
        }
        synchronized(renderLock) {
            composeFrameBitmaps = null
            skiaFrameBitmaps?.forEach { bmp ->
                runCatching { bmp.close() }
            }
            skiaFrameBitmaps = null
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
    val isNativeGpuActive = if (mpvBackend != null) {
        val active by mpvBackend.nativeGpuWindowActive.collectAsState()
        active
    } else {
        false
    }
    val wantNativeGpu = if (mpvBackend != null) {
        val want by mpvBackend.wantNativeGpuHost.collectAsState()
        want
    } else {
        false
    }
    val useTransparentSurface = isNativeGpuActive || wantNativeGpu
    val videoFrame = if (mpvBackend != null && !useTransparentSurface) {
        val frame by mpvBackend.videoFrame.collectAsState()
        frame
    } else {
        null
    }

    // Dedicated SW render loop (~60 FPS) ONLY when running in embedded SW fallback mode
    LaunchedEffect(mpvBackend, useTransparentSurface) {
        if (mpvBackend == null || useTransparentSurface) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            while (isActive) {
                mpvBackend.renderFrameIfNeeded()
                delay(14L)
            }
        }
    }

    // Property, subtitle, chapter & live-diagnostic polling loop (300ms) for both Native GPU and SW modes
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
            .background(if (useTransparentSurface) Color.Transparent else Color.Black),
        contentAlignment = Alignment.Center
    ) {
        if (!useTransparentSurface && videoFrame != null) {
            Image(
                bitmap = videoFrame,
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            val state by backend.state.collectAsState()
            val showLoading = if (useTransparentSurface) {
                state.isBuffering && state.positionMs == 0L && state.streamVideoWidth == 0
            } else {
                state.isBuffering || state.isPlaying
            }
            if (showLoading) {
                Text(
                    text = page.kelp.core.i18n.LocalKelpStrings.current.playerLoadingVideo,
                    color = Color(0xFF6E6E6E),
                    fontSize = 14.sp
                )
            }
        }
    }
}
