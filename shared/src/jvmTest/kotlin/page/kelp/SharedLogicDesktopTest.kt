package page.kelp

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import page.kelp.core.player.LibMpvJnaBackend
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SharedLogicDesktopTest {

    @Test
    fun testLibMpvJnaRenderContextProducesVideoFrames() = runBlocking {
        val backend = LibMpvJnaBackend()
        try {
            backend.open(
                url = "av://lavfi:testsrc=duration=2:size=640x360:rate=25",
                headers = emptyMap(),
                startPositionMs = 0L,
                externalSubtitles = emptyList(),
                chapters = emptyList(),
                isTvEpisode = false
            )

            var renderedFrame = backend.videoFrame.value
            val deadline = System.currentTimeMillis() + 4000L
            while (renderedFrame == null && System.currentTimeMillis() < deadline) {
                backend.renderFrameIfNeeded()
                backend.pollPlaybackTick(50L)
                renderedFrame = backend.videoFrame.value
                if (renderedFrame == null) {
                    delay(25L)
                }
            }

            if (backend.backendName.contains("JNA FFI")) {
                assertNotNull(renderedFrame, "Expected non-null frame, diagnostic=${backend.lastDiagnostic}")
                assertEquals(1280, renderedFrame.width)
                assertEquals(720, renderedFrame.height)
            } else {
                assertTrue(backend.state.value.isPlaying)
            }
        } finally {
            backend.release()
        }
    }
}
