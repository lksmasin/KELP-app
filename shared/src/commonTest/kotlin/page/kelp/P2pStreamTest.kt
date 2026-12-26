package page.kelp

import page.kelp.core.addon.StremioStream
import page.kelp.core.addon.StremioStreamBehaviorHints
import page.kelp.core.model.MediaType
import page.kelp.core.p2p.P2pMagnetHelper
import page.kelp.core.p2p.P2pStreamRequest
import page.kelp.core.search.StreamProcessor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class P2pStreamTest {

    @Test
    fun stremioInfoHashStreamExtractsTrackersFileIdxAndSeeders() {
        val stream = StremioStream(
            infoHash = "0123456789abcdef0123456789abcdef01234567",
            fileIdx = 2,
            sources = listOf(
                "tracker:udp://tracker.opentrackr.org:1337/announce",
                "tracker:https://tracker.example.org/announce",
                "dht:0123456789abcdef0123456789abcdef01234567"
            ),
            name = "P2P Addon\n1080p",
            title = "Example.Movie.2024.1080p.WEB-DL.CZ.mkv\nSeeders: 48 • 4.2 GB",
            behaviorHints = StremioStreamBehaviorHints(
                filename = "Example.Movie.2024.1080p.WEB-DL.CZ.mkv",
                videoSize = 4_500_000_000L
            )
        )

        val raw = stream.toRawCandidate("org.example.p2p", "P2P Addon")
        assertNotNull(raw)
        assertTrue(raw.isP2pTorrent)
        assertEquals("0123456789abcdef0123456789abcdef01234567", raw.infoHash)
        assertEquals(2, raw.fileIdx)
        assertEquals(48, raw.seeders)
        assertEquals(2, raw.trackers.size)
        assertTrue(raw.identifierOrUrl.startsWith("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"))
        assertTrue(raw.identifierOrUrl.contains("&so=2"))
        assertTrue(raw.identifierOrUrl.contains("&tr="))
    }

    @Test
    fun streamProcessorPreservesP2pFieldsAndAcceptsTrustedMagnet() {
        val raw = StremioStream(
            infoHash = "abcdef0123456789abcdef0123456789abcdef01",
            fileIdx = 0,
            sources = listOf("tracker:udp://tracker.opentrackr.org:1337/announce"),
            title = "Dune.2021.2160p.WEB-DL.HDR.CZ.mkv • S: 120 • 14.5 GB"
        ).toRawCandidate("p2p.addon", "P2P")!!

        val resolved = StreamProcessor.filterAndScore(
            candidates = listOf(raw),
            mediaType = MediaType.MOVIE,
            candidateTitles = setOf("Dune", "Duna"),
            year = "2021",
            trustedIdResolvedSources = setOf("p2p.addon")
        )

        assertEquals(1, resolved.size)
        val first = resolved.first()
        assertTrue(first.isP2pTorrent)
        assertEquals("abcdef0123456789abcdef0123456789abcdef01", first.infoHash)
        assertEquals(0, first.fileIdx)
        assertEquals(120, first.seeders)
        assertTrue(first.url.startsWith("magnet:?xt=urn:btih:"))
    }

    @Test
    fun torrServerUrlBuilderEncodesMagnetAndOneBasedIndex() {
        val req = P2pStreamRequest(
            magnetUri = "",
            infoHash = "0123456789abcdef0123456789abcdef01234567",
            fileIdx = 3,
            trackers = listOf("udp://tracker.opentrackr.org:1337/announce"),
            displayName = "Test Movie"
        )
        val url = P2pMagnetHelper.buildTorrServerStreamUrl("http://192.168.1.20:8090/", req)
        assertNotNull(url)
        assertTrue(url.startsWith("http://192.168.1.20:8090/stream?link=magnet%3A"))
        assertTrue(url.endsWith("&index=4&play"))

        assertNull(P2pMagnetHelper.buildTorrServerStreamUrl("not-a-url", req))
    }
}
