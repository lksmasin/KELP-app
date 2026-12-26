package page.kelp.core.player

import java.awt.GraphicsDevice
import java.awt.GraphicsEnvironment
import java.io.File

enum class DesktopOsKind {
    LINUX,
    WINDOWS,
    MACOS,
    OTHER
}

enum class DesktopGpuVendor {
    INTEL,
    AMD,
    NVIDIA,
    UNKNOWN
}

data class DesktopHardwareProfile(
    val osKind: DesktopOsKind,
    val primaryGpuVendor: DesktopGpuVendor,
    val detectedVendors: Set<DesktopGpuVendor>,
    val gpuSummary: String,
    val hasDrmRenderNode: Boolean,
    val hasVaapiLib: Boolean,
    val hasVulkanLib: Boolean,
    val hasEglLib: Boolean,
    val isHeadless: Boolean,
    val supportsWindowTranslucency: Boolean
) {
    /**
     * Native GPU `wid` embedding with a transparent Compose OSD overlay requires a non-headless
     * Linux/Windows desktop with per-pixel window translucency support.
     */
    val supportsNativeGpuWindow: Boolean
        get() = !isHeadless &&
            supportsWindowTranslucency &&
            (osKind == DesktopOsKind.LINUX || osKind == DesktopOsKind.WINDOWS)
}

data class DesktopMpvResolvedPlan(
    val useNativeGpuWindow: Boolean,
    val vo: String,
    val gpuApi: String,
    val gpuContext: String,
    val hwdec: String,
    val profile: String,
    val toneMapping: String,
    val hdrComputePeak: Boolean,
    val hrSeek: String,
    val audioNormalizeDownmix: Boolean,
    val demuxerMaxBytes: String,
    val demuxerMaxBackBytes: String,
    val cacheSecs: String
) {
    fun compactSummary(): String {
        val voLabel = when {
            !useNativeGpuWindow -> "SW (libmpv)"
            vo.startsWith("gpu-next") -> "GPU Next ($gpuApi${if (gpuContext != "auto") "/$gpuContext" else ""})"
            else -> "GPU ($gpuApi${if (gpuContext != "auto") "/$gpuContext" else ""})"
        }
        val hwLabel = if (hwdec == "no") "CPU" else hwdec.substringBefore(',')
        return "$voLabel  •  HW: $hwLabel  •  $profile  •  HDR: $toneMapping"
    }
}

object DesktopHardwareProbe {

    @Volatile
    private var cachedProfile: DesktopHardwareProfile? = null

    fun probe(): DesktopHardwareProfile {
        cachedProfile?.let { return it }
        return synchronized(this) {
            cachedProfile?.let { return@synchronized it }
            val detected = detectInternal()
            cachedProfile = detected
            detected
        }
    }

    private fun detectInternal(): DesktopHardwareProfile {
        val osRaw = System.getProperty("os.name").orEmpty().lowercase()
        val osKind = when {
            osRaw.contains("win") -> DesktopOsKind.WINDOWS
            osRaw.contains("mac") || osRaw.contains("darwin") -> DesktopOsKind.MACOS
            osRaw.contains("linux") -> DesktopOsKind.LINUX
            else -> DesktopOsKind.OTHER
        }

        val isHeadless = runCatching { GraphicsEnvironment.isHeadless() }.getOrDefault(true)
        val supportsTranslucency = if (isHeadless) {
            false
        } else {
            runCatching {
                GraphicsEnvironment.getLocalGraphicsEnvironment()
                    .defaultScreenDevice
                    .isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT)
            }.getOrDefault(false)
        }

        return when (osKind) {
            DesktopOsKind.LINUX -> detectLinux(isHeadless, supportsTranslucency)
            DesktopOsKind.WINDOWS -> detectWindows(isHeadless, supportsTranslucency)
            DesktopOsKind.MACOS -> DesktopHardwareProfile(
                osKind = DesktopOsKind.MACOS,
                primaryGpuVendor = DesktopGpuVendor.UNKNOWN,
                detectedVendors = emptySet(),
                gpuSummary = "macOS GPU",
                hasDrmRenderNode = false,
                hasVaapiLib = false,
                hasVulkanLib = false,
                hasEglLib = false,
                isHeadless = isHeadless,
                supportsWindowTranslucency = supportsTranslucency
            )
            DesktopOsKind.OTHER -> DesktopHardwareProfile(
                osKind = DesktopOsKind.OTHER,
                primaryGpuVendor = DesktopGpuVendor.UNKNOWN,
                detectedVendors = emptySet(),
                gpuSummary = "Desktop",
                hasDrmRenderNode = false,
                hasVaapiLib = false,
                hasVulkanLib = false,
                hasEglLib = false,
                isHeadless = isHeadless,
                supportsWindowTranslucency = supportsTranslucency
            )
        }
    }

    private fun detectLinux(isHeadless: Boolean, supportsTranslucency: Boolean): DesktopHardwareProfile {
        val drmDir = File("/sys/class/drm")
        val orderedVendors = linkedSetOf<DesktopGpuVendor>()
        if (drmDir.isDirectory) {
            drmDir.listFiles()
                ?.filter { it.name.matches(Regex("card\\d+")) }
                ?.sortedBy { it.name.removePrefix("card").toIntOrNull() ?: 99 }
                ?.forEach { cardDir ->
                    val vendorText = runCatching {
                        File(cardDir, "device/vendor").takeIf { it.isFile }?.readText()?.trim()?.lowercase()
                    }.getOrNull()
                    when (vendorText) {
                        "0x8086" -> orderedVendors.add(DesktopGpuVendor.INTEL)
                        "0x1002" -> orderedVendors.add(DesktopGpuVendor.AMD)
                        "0x10de" -> orderedVendors.add(DesktopGpuVendor.NVIDIA)
                    }
                }
        }

        val primeNvidia = System.getenv("__NV_PRIME_RENDER_OFFLOAD") == "1"
        val primeAmd = System.getenv("DRI_PRIME") == "1"
        val primary = when {
            primeNvidia && DesktopGpuVendor.NVIDIA in orderedVendors -> DesktopGpuVendor.NVIDIA
            primeAmd && DesktopGpuVendor.AMD in orderedVendors -> DesktopGpuVendor.AMD
            DesktopGpuVendor.INTEL in orderedVendors -> DesktopGpuVendor.INTEL
            DesktopGpuVendor.AMD in orderedVendors -> DesktopGpuVendor.AMD
            DesktopGpuVendor.NVIDIA in orderedVendors -> DesktopGpuVendor.NVIDIA
            else -> DesktopGpuVendor.UNKNOWN
        }

        val devDri = File("/dev/dri")
        val hasRenderNode = devDri.isDirectory &&
            (devDri.listFiles()?.any { it.name.startsWith("renderD") } == true)

        val libSearchDirs = listOf(
            File("/lib64"),
            File("/usr/lib64"),
            File("/usr/lib/x86_64-linux-gnu"),
            File("/usr/lib/aarch64-linux-gnu"),
            File("/usr/lib")
        )
        fun hasLinuxLib(names: List<String>): Boolean =
            libSearchDirs.any { dir -> names.any { File(dir, it).exists() } }

        val hasVaapi = hasLinuxLib(listOf("libva.so.2", "libva.so"))
        val hasVulkan = hasLinuxLib(listOf("libvulkan.so.1", "libvulkan.so"))
        val hasEgl = hasLinuxLib(listOf("libEGL.so.1", "libEGL.so"))

        val vendorNames = orderedVendors.map { vendorDisplayName(it) }
        val caps = buildList {
            if (hasVaapi) add("VA-API")
            if (hasVulkan) add("Vulkan")
            if (hasEgl) add("EGL")
        }
        val gpuSummary = buildString {
            append(if (vendorNames.isNotEmpty()) vendorNames.joinToString(" + ") else "Linux GPU")
            if (caps.isNotEmpty()) {
                append(" (")
                append(caps.joinToString(" • "))
                append(")")
            }
        }

        return DesktopHardwareProfile(
            osKind = DesktopOsKind.LINUX,
            primaryGpuVendor = primary,
            detectedVendors = orderedVendors,
            gpuSummary = gpuSummary,
            hasDrmRenderNode = hasRenderNode,
            hasVaapiLib = hasVaapi,
            hasVulkanLib = hasVulkan,
            hasEglLib = hasEgl,
            isHeadless = isHeadless,
            supportsWindowTranslucency = supportsTranslucency
        )
    }

    private fun detectWindows(isHeadless: Boolean, supportsTranslucency: Boolean): DesktopHardwareProfile {
        val sysRoot = System.getenv("SystemRoot")?.takeIf { it.isNotBlank() } ?: """C:\Windows"""
        val sys32 = File(sysRoot, "System32")
        val hasD3d11 = File(sys32, "d3d11.dll").exists()
        val hasVulkan = File(sys32, "vulkan-1.dll").exists()
        val caps = buildList {
            if (hasD3d11) add("D3D11")
            if (hasVulkan) add("Vulkan")
            add("OpenGL")
        }
        return DesktopHardwareProfile(
            osKind = DesktopOsKind.WINDOWS,
            primaryGpuVendor = DesktopGpuVendor.UNKNOWN,
            detectedVendors = emptySet(),
            gpuSummary = "Windows GPU (${caps.joinToString(" • ")})",
            hasDrmRenderNode = hasD3d11,
            hasVaapiLib = false,
            hasVulkanLib = hasVulkan,
            hasEglLib = false,
            isHeadless = isHeadless,
            supportsWindowTranslucency = supportsTranslucency
        )
    }

    private fun vendorDisplayName(vendor: DesktopGpuVendor): String = when (vendor) {
        DesktopGpuVendor.INTEL -> "Intel GPU"
        DesktopGpuVendor.AMD -> "AMD Radeon"
        DesktopGpuVendor.NVIDIA -> "NVIDIA GPU"
        DesktopGpuVendor.UNKNOWN -> "GPU"
    }

    /**
     * Resolves concrete `libmpv` options from user preferences + detected hardware.
     * Pure and deterministic so it can be unit-tested across simulated Intel/AMD/NVIDIA/Windows profiles.
     */
    fun resolvePlan(
        config: PlayerEngineConfig,
        hw: DesktopHardwareProfile,
        nativeHostEnabled: Boolean
    ): DesktopMpvResolvedPlan {
        val (maxBytes, maxBackBytes, cacheSecs) = when (config.bufferProfile.lowercase()) {
            "low" -> Triple("64MiB", "16MiB", "20")
            "high" -> Triple("256MiB", "80MiB", "120")
            "max" -> Triple("512MiB", "128MiB", "180")
            else -> Triple("150MiB", "50MiB", "60")
        }

        val reqVo = config.desktopVideoOutput.trim().lowercase()
        val canUseNative = nativeHostEnabled && hw.supportsNativeGpuWindow && reqVo != "sw"

        val resolvedVo = when {
            !canUseNative -> "libmpv"
            reqVo == "gpu-next" -> "gpu-next,gpu"
            else -> "gpu"
        }

        // GPU API + windowing context tailored for embedded native wid
        val reqApi = config.desktopGpuApi.trim().lowercase()
        val (resolvedApi, resolvedContext) = if (!canUseNative) {
            "auto" to "auto"
        } else {
            when (hw.osKind) {
                DesktopOsKind.LINUX -> when (reqApi) {
                    "vulkan" -> if (hw.hasVulkanLib) "vulkan" to "x11vk" else "opengl" to (if (hw.hasEglLib) "x11egl" else "x11")
                    "opengl" -> "opengl" to (if (hw.hasEglLib) "x11egl" else "x11")
                    else -> { // "auto"
                        when (hw.primaryGpuVendor) {
                            // On Intel iGPU (HD 620 / UHD / Iris), x11egl + vaapi is the gold-standard zero-copy path
                            DesktopGpuVendor.INTEL -> if (hw.hasEglLib) "opengl" to "x11egl" else "auto" to "auto"
                            // On AMD / NVIDIA discrete GPUs, prefer Vulkan if available, else OpenGL EGL
                            DesktopGpuVendor.AMD, DesktopGpuVendor.NVIDIA -> when {
                                hw.hasVulkanLib -> "vulkan" to "x11vk"
                                hw.hasEglLib -> "opengl" to "x11egl"
                                else -> "auto" to "auto"
                            }
                            DesktopGpuVendor.UNKNOWN -> when {
                                hw.hasEglLib -> "opengl" to "x11egl"
                                hw.hasVulkanLib -> "vulkan" to "x11vk"
                                else -> "auto" to "auto"
                            }
                        }
                    }
                }
                DesktopOsKind.WINDOWS -> when (reqApi) {
                    "vulkan" -> if (hw.hasVulkanLib) "vulkan" to "winvk" else "d3d11" to "d3d11"
                    "opengl" -> "opengl" to "win"
                    "d3d11" -> "d3d11" to "d3d11"
                    else -> "d3d11" to "d3d11"
                }
                else -> "auto" to "auto"
            }
        }

        // Hardware decoding mode
        val reqDec = config.decoderMode.trim().lowercase()
        val resolvedHwdec = if (!canUseNative) {
            // Embedded software render context can only use copyback or CPU decode
            when (reqDec) {
                "sw", "no" -> "no"
                "vaapi" -> "vaapi-copy"
                "nvdec" -> "nvdec-copy"
                "d3d11va" -> "d3d11va-copy"
                "vulkan" -> "vulkan-copy"
                else -> "auto-copy"
            }
        } else {
            when (reqDec) {
                "sw", "no" -> "no"
                "hw", "auto-copy" -> "auto-copy"
                "vaapi" -> "vaapi,vaapi-copy,auto-safe"
                "nvdec" -> "nvdec,nvdec-copy,auto-safe"
                "d3d11va" -> "d3d11va,d3d11va-copy,auto-safe"
                "vulkan" -> "vulkan,vulkan-copy,auto-safe"
                else -> { // "auto"
                    when (hw.osKind) {
                        DesktopOsKind.LINUX -> when (hw.primaryGpuVendor) {
                            DesktopGpuVendor.INTEL, DesktopGpuVendor.AMD ->
                                if (hw.hasVaapiLib && hw.hasDrmRenderNode) "vaapi,auto-safe" else "auto-safe"
                            DesktopGpuVendor.NVIDIA -> "nvdec,auto-safe"
                            DesktopGpuVendor.UNKNOWN ->
                                if (hw.hasVaapiLib && hw.hasDrmRenderNode) "auto-safe" else "auto-copy"
                        }
                        DesktopOsKind.WINDOWS -> "d3d11va,auto-safe"
                        else -> "auto-safe"
                    }
                }
            }
        }

        // GPU quality profile
        val reqProfile = config.desktopGpuProfile.trim().lowercase()
        val resolvedProfile = when (reqProfile) {
            "fast", "default", "high-quality" -> reqProfile
            else -> when {
                hw.osKind == DesktopOsKind.LINUX && hw.primaryGpuVendor == DesktopGpuVendor.NVIDIA -> "default"
                else -> "fast"
            }
        }

        // HDR -> SDR tone mapping (default lightweight hable without heavy per-frame compute-peak)
        val reqTone = config.desktopHdrToneMapping.trim().lowercase()
        val resolvedTone = when (reqTone) {
            "hable", "bt.2390", "spline", "reinhard", "clip" -> reqTone
            else -> "hable"
        }
        val computePeak = resolvedProfile == "high-quality" && resolvedTone == "spline"

        return DesktopMpvResolvedPlan(
            useNativeGpuWindow = canUseNative,
            vo = resolvedVo,
            gpuApi = resolvedApi,
            gpuContext = resolvedContext,
            hwdec = resolvedHwdec,
            profile = resolvedProfile,
            toneMapping = resolvedTone,
            hdrComputePeak = computePeak,
            hrSeek = if (config.desktopFastSeek) "no" else "yes",
            audioNormalizeDownmix = true,
            demuxerMaxBytes = maxBytes,
            demuxerMaxBackBytes = maxBackBytes,
            cacheSecs = cacheSecs
        )
    }
}
