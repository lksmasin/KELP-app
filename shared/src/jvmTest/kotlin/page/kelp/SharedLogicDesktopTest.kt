package page.kelp

import androidx.compose.ui.graphics.vector.PathParser
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import page.kelp.core.player.LibMpvJnaBackend
import page.kelp.ui.KelpBrandPaths
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SharedLogicDesktopTest {

    @Test
    fun testKelpBrandVectorPathsParseWithExpectedBounds() {
        val playBounds = PathParser().parsePathString(KelpBrandPaths.PLAY_MARK_PATH).toPath().getBounds()
        val wordmarkBounds = PathParser().parsePathString(KelpBrandPaths.WORDMARK_PATH).toPath().getBounds()

        assertTrue(playBounds.width > 60f && playBounds.height > 70f, "Unexpected play mark bounds: $playBounds")
        assertTrue(wordmarkBounds.width > 120f && wordmarkBounds.height > 30f, "Unexpected wordmark bounds: $wordmarkBounds")
        assertTrue(playBounds.right < wordmarkBounds.left, "Play mark should sit to the left of KELP wordmark")
    }

    @Test
    fun testLibMpvJnaRenderContextProducesVideoFramesAndPlaysMkv() = runBlocking {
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
                assertEquals(1280, renderedFrame.width)
                assertEquals(720, renderedFrame.height)
            } else {
                assertTrue(backend.state.value.isPlaying)
            }
        } finally {
            backend.release()
            tempDir.deleteRecursively()
        }
    }
}
