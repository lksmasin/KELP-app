package page.kelp

import androidx.compose.ui.graphics.vector.PathParser
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import page.kelp.core.player.DesktopGpuVendor
import page.kelp.core.player.DesktopHardwareProbe
import page.kelp.core.player.DesktopHardwareProfile
import page.kelp.core.player.DesktopOsKind
import page.kelp.core.player.ExternalPlayerApp
import page.kelp.core.player.ExternalPlayerRequest
import page.kelp.core.player.LibMpvJnaBackend
import page.kelp.core.player.PlayerEngineConfig
import page.kelp.core.player.buildDesktopExternalPlayerCommand
import page.kelp.ui.KelpBrandPaths
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SharedLogicDesktopTest {

    @Test
    fun testVersionMetadataMatchesGradlePropertiesAndReleaseConstraints() {
        val propsFile = listOf(File("../gradle.properties"), File("gradle.properties"))
            .firstOrNull { it.isFile }
        assertNotNull(propsFile, "gradle.properties must exist at repository root")
        val props = java.util.Properties().apply {
            propsFile.inputStream().use { load(it) }
        }

        assertEquals(props.getProperty("kelpVersionName"), KelpVersion.NAME)
        assertEquals(props.getProperty("kelpDesktopPackageVersion"), KelpVersion.DESKTOP_PACKAGE_VERSION)
        assertEquals(props.getProperty("kelpVersionCode")?.toIntOrNull(), KelpVersion.BASE_VERSION_CODE)

        // Ensure Android in-place update safety (>= 10, strictly above legacy Flutter v6 versionCode=9)
        assertTrue(KelpVersion.BASE_VERSION_CODE >= 1000, "Base versionCode must be >= 1000 for 7.x series")
        assertTrue(KelpVersion.NAME.startsWith("7."), "Version name must be 7.x beta, got ${KelpVersion.NAME}")
        // jpackage requires strict numeric MAJOR.MINOR.PATCH
        assertTrue(
            Regex("""^\d+\.\d+\.\d+$""").matches(KelpVersion.DESKTOP_PACKAGE_VERSION),
            "jpackage packageVersion must be numeric X.Y.Z, got ${KelpVersion.DESKTOP_PACKAGE_VERSION}"
        )
    }

    @Test
    fun testKelpBrandVectorPathsParseWithExpectedBounds() {
        val playBounds = PathParser().parsePathString(KelpBrandPaths.PLAY_MARK_PATH).toPath().getBounds()
        val wordmarkBounds = PathParser().parsePathString(KelpBrandPaths.WORDMARK_PATH).toPath().getBounds()

        assertTrue(playBounds.width > 60f && playBounds.height > 70f, "Unexpected play mark bounds: $playBounds")
        assertTrue(wordmarkBounds.width > 120f && wordmarkBounds.height > 30f, "Unexpected wordmark bounds: $wordmarkBounds")
        assertTrue(playBounds.right < wordmarkBounds.left, "Play mark should sit to the left of KELP wordmark")
    }

    @Test
    fun testLibMpvJnaRenderContextProducesVideoFramesAndPlaysMkv(): Unit = runBlocking {
        val backend = LibMpvJnaBackend()
        val tempDir = Files.createTempDirectory("kelp_mpv_test").toFile()
        try {
            val mkvFile = File(tempDir, "test_hevc_10bit.mkv")
            val preloadDirs = listOf(
                "/var/lib/flatpak/runtime/org.freedesktop.Platform/x86_64/26.08/active/files/lib/x86_64-linux-gnu",
                "/var/lib/flatpak/runtime/org.freedesktop.Platform.codecs-extra/x86_64/26.08-extra/active/files/lib"
            )
            val preloadLibs = listOf(
                "libvpx.so.12",
                "libjxl_cms.so.0.12",
                "libjxl_threads.so.0.12",
                "libjxl.so.0.12",
                "libSvtAv1Enc.so.4",
                "libtheoradec.so.2",
                "libtheoraenc.so.2",
                "libx264.so.165",
                "libx265.so.216",
                "libavcodec.so.62"
            ).mapNotNull { name ->
                preloadDirs.map { File(it, name) }.firstOrNull { it.exists() }?.absolutePath
            }

            val pb = ProcessBuilder(
                "ffmpeg", "-y",
                "-f", "lavfi", "-i", "testsrc=duration=2:size=1280x720:rate=24",
                "-f", "lavfi", "-i", "sine=frequency=440:duration=2",
                "-c:v", if (preloadLibs.isNotEmpty()) "libx265" else "mpeg4",
                "-pix_fmt", if (preloadLibs.isNotEmpty()) "yuv420p10le" else "yuv420p",
                "-c:a", if (preloadLibs.isNotEmpty()) "eac3" else "ac3",
                mkvFile.absolutePath
            )
            if (preloadLibs.isNotEmpty()) {
                pb.environment()["LD_PRELOAD"] = preloadLibs.joinToString(":")
            }
            val ffmpegRc = runCatching { pb.start().waitFor() }.getOrDefault(-1)

            val playTarget = if (ffmpegRc == 0 && mkvFile.exists() && mkvFile.length() > 0L) {
                mkvFile.absolutePath
            } else {
                "av://lavfi:testsrc=duration=2:size=640x360:rate=25"
            }

            backend.open(
                url = playTarget,
                headers = emptyMap(),
                startPositionMs = 0L,
                externalSubtitles = emptyList(),
                chapters = emptyList(),
                isTvEpisode = false
            )

            var renderedFrame = backend.videoFrame.value
            val deadline = System.currentTimeMillis() + 5000L
            while (renderedFrame == null && System.currentTimeMillis() < deadline) {
                backend.renderFrameIfNeeded()
                backend.pollPlaybackTick(50L)
                renderedFrame = backend.videoFrame.value
                if (renderedFrame == null) {
                    delay(25L)
                }
            }

            if (backend.backendName.contains("JNA FFI")) {
                assertNotNull(renderedFrame, "Expected non-null frame from $playTarget, diagnostic=${backend.lastDiagnostic}, err=${backend.state.value.errorMessage}")
                assertEquals(1920, renderedFrame.width)
                assertEquals(1080, renderedFrame.height)
            } else {
                // Without native libmpv, backend now reports a clear localized error rather than faking playback
                assertTrue(!backend.state.value.isPlaying)
                assertNotNull(backend.state.value.errorMessage)
            }
        } finally {
            backend.release()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testLibMpvMissingNativeLibraryShowsClearErrorInsteadOfFakePlayback(): Unit = runBlocking {
        val backend = LibMpvJnaBackend(nativeLib = null, allowHeadlessFallback = false)
        try {
            backend.open(
                url = "https://example.invalid/video.mkv",
                headers = emptyMap(),
                startPositionMs = 0L,
                externalSubtitles = emptyList(),
                chapters = emptyList(),
                isTvEpisode = false
            )
            assertTrue(!backend.state.value.isPlaying, "Must not pretend to play when libmpv is unavailable")
            val err = backend.state.value.errorMessage
            assertNotNull(err, "Expected clear localized error message when libmpv is missing")
            assertTrue(err.contains("mpv", ignoreCase = true), "Error should mention libmpv/mpv-2.dll: $err")
        } finally {
            backend.release()
        }
    }

    @Test
    fun testDesktopExternalPlayerCommandBuilderMpvAndVlc() {
        val req = ExternalPlayerRequest(
            url = "https://cdn.example.invalid/movie.mkv",
            title = "Dune: Part Two",
            headers = mapOf(
                "User-Agent" to "KELP/7.0",
                "Referer" to "https://origin.example.invalid/"
            ),
            startPositionMs = 125_000L
        )

        val mpvCmd = buildDesktopExternalPlayerCommand(
            ExternalPlayerApp("mpv", "mpv", "/usr/bin/mpv"),
            req
        )
        assertEquals("/usr/bin/mpv", mpvCmd.first())
        assertTrue(mpvCmd.contains("--terminal=no"), "mpv command must disable terminal output to prevent pipe freeze: $mpvCmd")
        assertTrue(mpvCmd.contains("--force-media-title=Dune: Part Two"))
        assertTrue(mpvCmd.contains("--start=125"))
        assertTrue(mpvCmd.contains("--user-agent=KELP/7.0"))
        assertTrue(mpvCmd.any { it.startsWith("--http-header-fields=") && it.contains("Referer:") })
        assertEquals(req.url, mpvCmd.last())

        val vlcCmd = buildDesktopExternalPlayerCommand(
            ExternalPlayerApp("vlc", "VLC", "/usr/bin/vlc"),
            req
        )
        assertEquals("/usr/bin/vlc", vlcCmd.first())
        assertTrue(vlcCmd.contains("--meta-title=Dune: Part Two"))
        assertTrue(vlcCmd.contains("--start-time=125"))
        assertTrue(vlcCmd.contains("--http-user-agent=KELP/7.0"))
        assertTrue(vlcCmd.contains("--http-referrer=https://origin.example.invalid/"))
        assertEquals(req.url, vlcCmd.last())
    }

    @Test
    fun testAndroidPlayAndSideloadManifestUpdaterIsolation() {
        val repoRoot = listOf(File(".."), File("."))
            .firstOrNull { File(it, "settings.gradle.kts").isFile }
        assertNotNull(repoRoot, "Repository root must be locatable from test working dir")

        val tvMainManifest = File(repoRoot, "androidApp/src/main/AndroidManifest.xml").readText()
        val mobileMainManifest = File(repoRoot, "mobileApp/src/main/AndroidManifest.xml").readText()
        val tvPlayManifest = File(repoRoot, "androidApp/src/play/AndroidManifest.xml").readText()
        val mobilePlayManifest = File(repoRoot, "mobileApp/src/play/AndroidManifest.xml").readText()
        val updaterManifest = File(repoRoot, "androidUpdater/src/main/AndroidManifest.xml").readText()
        val sharedAndroidUpdater = File(
            repoRoot,
            "shared/src/androidMain/kotlin/page/kelp/core/update/AppUpdateChecker.android.kt"
        ).readText()

        assertTrue(!tvMainManifest.contains("REQUEST_INSTALL_PACKAGES"), "androidApp main manifest must not request REQUEST_INSTALL_PACKAGES")
        assertTrue(!mobileMainManifest.contains("REQUEST_INSTALL_PACKAGES"), "mobileApp main manifest must not request REQUEST_INSTALL_PACKAGES")
        assertTrue(
            tvPlayManifest.contains("REQUEST_INSTALL_PACKAGES") && tvPlayManifest.contains("tools:node=\"remove\""),
            "androidApp play manifest must explicitly strip REQUEST_INSTALL_PACKAGES"
        )
        assertTrue(
            mobilePlayManifest.contains("REQUEST_INSTALL_PACKAGES") && mobilePlayManifest.contains("tools:node=\"remove\""),
            "mobileApp play manifest must explicitly strip REQUEST_INSTALL_PACKAGES"
        )
        assertTrue(
            updaterManifest.contains("android.permission.REQUEST_INSTALL_PACKAGES"),
            "androidUpdater manifest must declare REQUEST_INSTALL_PACKAGES for sideload APKs"
        )
        assertTrue(!sharedAndroidUpdater.contains("ACTION_MANAGE_UNKNOWN_APP_SOURCES"))
        assertTrue(!sharedAndroidUpdater.contains("canRequestPackageInstalls"))
        assertTrue(!sharedAndroidUpdater.contains("application/vnd.android.package-archive"))
    }

    @Test
    fun testDesktopHardwareProbeAutoAndManualMpvGpuPlans() {
        val intelLinuxHw = DesktopHardwareProfile(
            osKind = DesktopOsKind.LINUX,
            primaryGpuVendor = DesktopGpuVendor.INTEL,
            detectedVendors = setOf(DesktopGpuVendor.INTEL),
            gpuSummary = "Intel GPU (VA-API • Vulkan • EGL)",
            hasDrmRenderNode = true,
            hasVaapiLib = true,
            hasVulkanLib = true,
            hasEglLib = true,
            isHeadless = false,
            supportsWindowTranslucency = true
        )
        val intelAuto = DesktopHardwareProbe.resolvePlan(PlayerEngineConfig(), intelLinuxHw, nativeHostEnabled = true)
        assertTrue(intelAuto.useNativeGpuWindow)
        assertEquals("gpu", intelAuto.vo)
        assertEquals("opengl", intelAuto.gpuApi)
        assertEquals("x11egl", intelAuto.gpuContext)
        assertEquals("vaapi,auto-safe", intelAuto.hwdec)
        assertEquals("fast", intelAuto.profile)
        assertEquals("hable", intelAuto.toneMapping)
        assertEquals(false, intelAuto.hdrComputePeak)
        assertEquals("no", intelAuto.hrSeek)
        assertEquals("150MiB", intelAuto.demuxerMaxBytes)
        assertEquals("50MiB", intelAuto.demuxerMaxBackBytes)
        assertTrue(intelAuto.audioNormalizeDownmix)

        val vulkanOverride = DesktopHardwareProbe.resolvePlan(
            PlayerEngineConfig(
                desktopVideoOutput = "gpu-next",
                desktopGpuApi = "vulkan",
                desktopGpuProfile = "high-quality",
                desktopHdrToneMapping = "spline",
                desktopFastSeek = false,
                decoderMode = "vulkan",
                bufferProfile = "high"
            ),
            intelLinuxHw,
            nativeHostEnabled = true
        )
        assertTrue(vulkanOverride.useNativeGpuWindow)
        assertEquals("gpu-next,gpu", vulkanOverride.vo)
        assertEquals("vulkan", vulkanOverride.gpuApi)
        assertEquals("x11vk", vulkanOverride.gpuContext)
        assertEquals("vulkan,vulkan-copy,auto-safe", vulkanOverride.hwdec)
        assertEquals("high-quality", vulkanOverride.profile)
        assertEquals("spline", vulkanOverride.toneMapping)
        assertEquals(true, vulkanOverride.hdrComputePeak)
        assertEquals("yes", vulkanOverride.hrSeek)
        assertEquals("256MiB", vulkanOverride.demuxerMaxBytes)

        val nvidiaLinuxHw = intelLinuxHw.copy(
            primaryGpuVendor = DesktopGpuVendor.NVIDIA,
            detectedVendors = setOf(DesktopGpuVendor.NVIDIA)
        )
        val nvidiaAuto = DesktopHardwareProbe.resolvePlan(PlayerEngineConfig(), nvidiaLinuxHw, nativeHostEnabled = true)
        assertEquals("vulkan", nvidiaAuto.gpuApi)
        assertEquals("x11vk", nvidiaAuto.gpuContext)
        assertEquals("nvdec,auto-safe", nvidiaAuto.hwdec)
        assertEquals("default", nvidiaAuto.profile)

        val windowsHw = DesktopHardwareProfile(
            osKind = DesktopOsKind.WINDOWS,
            primaryGpuVendor = DesktopGpuVendor.UNKNOWN,
            detectedVendors = emptySet(),
            gpuSummary = "Windows GPU (D3D11 • Vulkan • OpenGL)",
            hasDrmRenderNode = true,
            hasVaapiLib = false,
            hasVulkanLib = true,
            hasEglLib = false,
            isHeadless = false,
            supportsWindowTranslucency = true
        )
        val winAuto = DesktopHardwareProbe.resolvePlan(PlayerEngineConfig(), windowsHw, nativeHostEnabled = true)
        assertTrue(winAuto.useNativeGpuWindow)
        assertEquals("d3d11", winAuto.gpuApi)
        assertEquals("d3d11", winAuto.gpuContext)
        assertEquals("d3d11va,auto-safe", winAuto.hwdec)

        val swFallback = DesktopHardwareProbe.resolvePlan(
            PlayerEngineConfig(desktopVideoOutput = "sw"),
            intelLinuxHw,
            nativeHostEnabled = true
        )
        assertEquals(false, swFallback.useNativeGpuWindow)
        assertEquals("libmpv", swFallback.vo)
        assertEquals("auto-copy", swFallback.hwdec)
    }
}
