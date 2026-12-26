package page.kelp

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import page.kelp.core.model.EpgProgram
import page.kelp.core.model.LiveChannel
import page.kelp.core.model.LiveChannelPreference
import page.kelp.core.model.M3uParser
import page.kelp.core.model.XmlTvParser
import page.kelp.core.model.XtreamCodesParser
import page.kelp.core.platform.gzipCompress
import page.kelp.core.player.PlayerState
import page.kelp.core.storage.KelpStorageRepository
import page.kelp.core.storage.createKelpSqlDriver
import page.kelp.ui.KelpAppController
import page.kelp.ui.LivePlaybackMode
import page.kelp.ui.LiveTvViewState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTvAndEpgTest {

    @Test
    fun testM3uExtendedHeadersDuplicateIdsAndMultipleEpgUrls() {
        val m3u = """
            #EXTM3U url-tvg="https://epg1.example.org/cz.xml.gz, https://epg2.example.org/sk.xml" tvg-shift="1"
            #EXTINF:-1 tvg-id="ct1.cz" tvg-name="CT 1" tvg-chno="1" tvg-logo="https://img.example.org/ct1.png" group-title="České" catchup="flussonic" catchup-days="7",ČT1 HD
            #EXTVLCOPT:http-user-agent=CustomTV/3.0
            #EXTVLCOPT:http-referrer=https://ref.example.org/
            https://live.example.org/ct1/index.m3u8
            #EXTINF:-1 tvg-id="ct1.cz" tvg-chno="2",ČT1 SD
            #EXTGRP:Záloha
            https://live.example.org/ct1sd/stream.m3u8|User-Agent=InlineAgent%201.0&Referer=https://inline.example.org
        """.trimIndent()

        val epgUrls = M3uParser.extractHeaderEpgUrls(m3u)
        assertEquals(2, epgUrls.size)
        assertEquals("https://epg1.example.org/cz.xml.gz", epgUrls[0])
        assertEquals("https://epg2.example.org/sk.xml", epgUrls[1])
        assertEquals(60, M3uParser.extractHeaderShiftMinutes(m3u))

        val channels = M3uParser.parse(m3u, sourceId = "src1")
        assertEquals(2, channels.size)
        // Duplicate tvg-id must produce unique channel IDs (prevents LazyColumn key crash)
        assertTrue(channels[0].id != channels[1].id)
        assertEquals(1, channels[0].channelNumber)
        assertEquals("CT 1", channels[0].tvgName)
        assertEquals("CustomTV/3.0", channels[0].headers["User-Agent"])
        assertEquals("https://ref.example.org/", channels[0].headers["Referer"])
        assertEquals(60, channels[0].epgShiftMinutes)

        assertEquals("Záloha", channels[1].group)
        assertEquals("https://live.example.org/ct1sd/stream.m3u8", channels[1].url)
        assertEquals("InlineAgent 1.0", channels[1].headers["User-Agent"])
        assertEquals("https://inline.example.org", channels[1].headers["Referer"])

        // Flussonic catchup URL generation
        val prog = EpgProgram("ct1.cz", "Události", null, 1_700_000_000L, 1_700_003_600L)
        val catchup = channels[0].buildCatchupUrl(prog, 1_700_010_000L)
        assertEquals("https://live.example.org/ct1/archive-1700000000-3600.m3u8", catchup)
    }

    @Test
    fun testXtreamCatchupFormatAndShortEpgBase64() {
        val ch = LiveChannel(
            id = "xtream_42",
            name = "Nova HD",
            url = "http://provider.example.org:8080/live/alice/pass/42.m3u8",
            catchupType = "xtream",
            catchupDays = 7
        )
        // 2026-05-10 18:30:00 UTC -> 1778437800
        val startEpoch = XmlTvParser.parseXmlTvTimestampToEpochSeconds("20260510183000 +0000")!!
        val prog = EpgProgram("nova", "Večerní film", null, startEpoch, startEpoch + 5400L)
        val url = ch.buildCatchupUrl(prog, startEpoch + 7200L)
        assertEquals(
            "http://provider.example.org:8080/timeshift/alice/pass/90/2026-05-10:18-30/42.m3u8",
            url
        )

        // Base64 ("Události" -> "VWTDoWxvc3Rp", "Zprávy dne" -> "WnByw6F2eSBkbmU=")
        val shortJson = """
            {
              "epg_listings": [
                {
                  "title": "VWTDoWxvc3Rp",
                  "description": "WnByw6F2eSBkbmU=",
                  "start_timestamp": 1778437800,
                  "stop_timestamp": 1778441400
                }
              ]
            }
        """.trimIndent()
        val parsed = XtreamCodesParser.parseShortEpgJson(shortJson, "nova")
        assertEquals(1, parsed.size)
        assertEquals("Události", parsed[0].title)
        assertEquals("Zprávy dne", parsed[0].description)
    }

    @Test
    fun testStreamingXmlTvGzipEntitiesTimezonesAndFuzzyMatching() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="ct1.cz">
                <display-name>ČT 1</display-name>
                <icon src="https://img.example.org/ct1_xmltv.png"/>
              </channel>
              <programme start="20261125190000 +01:00" stop="20261125200000 +01:00" channel="ct1.cz">
                <title lang="en">Evening News</title>
                <title lang="cs">Události &amp; komentáře &#x2013; speciál</title>
                <sub-title lang="cs">Hlavní vydání</sub-title>
                <desc lang="cs">Přehled dne&#39;s dění&nbsp;živě.</desc>
                <category lang="cs">Zpravodajství</category>
                <episode-num system="xmltv_ns">2.4.</episode-num>
                <rating><value>12+</value></rating>
              </programme>
              <programme start="20261125190000 Z" channel="ct1.cz">
                <title lang="cs">Navazující pořad bez stop atributu</title>
              </programme>
            </tv>
        """.trimIndent()

        // Verify GZIP compression / auto-decompression path
        val gzBytes = gzipCompress(xml.encodeToByteArray())
        assertTrue(XmlTvParser.isGzipBytes(gzBytes))
        val decodedXml = XmlTvParser.decodeXmlTvBytes(gzBytes)

        val parsed = XmlTvParser.parse(decodedXml, preferredLang = "cs")
        assertEquals("https://img.example.org/ct1_xmltv.png", parsed.channelIconsByKey["ct1.cz"])
        val progs = parsed.programsByChannelKey["ct1.cz"]
        assertNotNull(progs)
        assertEquals(2, progs.size)

        val p1 = progs[0]
        assertEquals("Události & komentáře – speciál", p1.title)
        assertEquals("Hlavní vydání", p1.subtitle)
        assertEquals("Přehled dne's dění živě.", p1.description)
        assertEquals("Zpravodajství", p1.category)
        assertEquals("S03E05", p1.episodeNum)
        assertEquals("12+", p1.rating)

        // Second program had no `stop` attribute -> inferred cleanly (+3600s)
        val p2 = progs[1]
        assertEquals(p2.startEpochSeconds + 3600L, p2.stopEpochSeconds)

        // Fuzzy channel matching across diacritics, region tags, and quality suffixes
        assertEquals("ct1", XmlTvParser.normalizeChannelKey("[CZ] ČT 1 FHD"))
        assertEquals("ct1", XmlTvParser.normalizeChannelKey("ct1.cz"))
        assertEquals("novasport1", XmlTvParser.normalizeChannelKey("CZ: Nova Sport 1 4K HEVC"))

        val fuzzyChannel = LiveChannel(
            id = "raw_ch_99",
            name = "[CZ] ČT1 FHD 50fps",
            url = "https://live.example.org/ct1.m3u8"
        )
        val matched = XmlTvParser.findProgramsForChannel(
            channel = fuzzyChannel,
            epgByChannel = parsed.programsByChannelKey,
            aliasToChannelId = parsed.aliasToChannelId + parsed.normalizedKeyToChannelId
        )
        assertEquals(2, matched.size)
        assertEquals("Události & komentáře – speciál", matched[0].title)
    }

    @Test
    fun testPlayerStateLiveVsSeekableCapabilitiesAndTechnicalSummary() {
        val nonSeekableLive = PlayerState(
            isPlaying = true,
            isLiveStream = true,
            isSeekable = false,
            durationMs = 0L,
            streamVideoWidth = 1920,
            streamVideoHeight = 1080,
            streamVideoFps = 50f,
            streamVideoCodec = "avc",
            streamAudioCodec = "eac3",
            streamAudioChannels = 6
        )
        assertFalse(nonSeekableLive.canSeek)
        assertFalse(nonSeekableLive.isBehindLiveEdge)
        assertEquals("1080p", nonSeekableLive.detectedResolutionLabel)
        assertEquals("1080p 50fps  •  H.264  •  DD+ 5.1", nonSeekableLive.technicalSummaryLine)

        val timeshiftLive = PlayerState(
            isPlaying = true,
            isLiveStream = true,
            isSeekable = true,
            liveWindowDurationMs = 900_000L,
            liveOffsetMs = 120_000L
        )
        assertTrue(timeshiftLive.canSeek)
        assertTrue(timeshiftLive.isBehindLiveEdge)
    }

    @Test
    fun testDatabaseV4LiveTvCacheAndChannelPreferencesPersistence() {
        val driver = createKelpSqlDriver(inMemory = true)
        val repo = KelpStorageRepository(driver)

        val ch = LiveChannel(
            id = "ch1",
            name = "ČT1 HD",
            url = "https://live.example.org/ct1.m3u8",
            group = "České",
            epgId = "ct1.cz",
            sourceId = "src1",
            channelNumber = 1
        )
        repo.saveLiveTvChannelsCache(listOf(ch), 1_700_000_000_000L)
        val (loadedCh, updMs) = repo.loadLiveTvChannelsCache()
        assertEquals(1, loadedCh.size)
        assertEquals("ČT1 HD", loadedCh[0].name)
        assertEquals(1_700_000_000_000L, updMs)

        val prog = EpgProgram("ct1.cz", "Večerníček", "Pohádka", 1_700_001_000L, 1_700_002_000L)
        repo.saveLiveTvEpgCache(
            epgByChannel = mapOf("ct1.cz" to listOf(prog)),
            aliases = mapOf("ct1" to "ct1.cz"),
            channelsMeta = emptyList(),
            updatedAtMs = 1_700_000_000_000L
        )
        val cachedEpg = repo.loadLiveTvEpgCache(minStopEpochSec = 1_700_000_000L)
        assertEquals(1, cachedEpg.epgByChannel["ct1.cz"]?.size)
        assertEquals("ct1.cz", cachedEpg.aliases["ct1"])

        repo.saveLiveTvChannelPreference(
            LiveChannelPreference(
                channelKey = ch.preferenceKey,
                isFavorite = true,
                favoriteOrder = 1,
                epgOverrideChannelId = "custom_ct1",
                epgShiftMinutes = -60
            )
        )
        val savedPref = repo.liveTvChannelPrefs.value[ch.preferenceKey]
        assertNotNull(savedPref)
        assertTrue(savedPref.isFavorite)
        assertEquals("custom_ct1", savedPref.epgOverrideChannelId)
        assertEquals(-60, savedPref.epgShiftMinutes)

        repo.setLiveTvGroupHidden("Adult", true)
        assertTrue("Adult" in repo.hiddenLiveTvGroups.value)
        repo.setLiveTvGroupHidden("Adult", false)
        assertFalse("Adult" in repo.hiddenLiveTvGroups.value)
    }

    @Test
    fun testLivePlaybackSessionAndZappingFlow() = runTest {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="c1" tvg-chno="1" group-title="CZ",Kanál 1
            https://live.example.org/1.m3u8
            #EXTINF:-1 tvg-id="c2" tvg-chno="2" group-title="CZ",Kanál 2
            https://live.example.org/2.m3u8
            #EXTINF:-1 tvg-id="c3" tvg-chno="3" group-title="CZ",Kanál 3
            https://live.example.org/3.m3u8
        """.trimIndent()
        val mockHttp = HttpClient(MockEngine) {
            engine {
                dispatcher = Dispatchers.Unconfined
                addHandler {
                    respond(m3u, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Text.Plain.toString()))
                }
            }
        }
        val controller = KelpAppController(httpClient = mockHttp, inMemoryDatabase = true)
        try {
            val channels = M3uParser.parse(m3u, sourceId = "test_src")
            controller.playLiveChannel(channels[0], channelPool = channels)
            assertEquals("Kanál 1", controller.activeLiveSession.value?.channel?.name)
            assertEquals(LivePlaybackMode.LIVE, controller.activeLiveSession.value?.mode)

            controller.zapLiveChannel(+1)
            assertEquals("Kanál 2", controller.activeLiveSession.value?.channel?.name)
            assertEquals("Kanál 1", controller.activeLiveSession.value?.previousChannel?.name)

            controller.zapToPreviousLiveChannel()
            assertEquals("Kanál 1", controller.activeLiveSession.value?.channel?.name)

            assertTrue(controller.zapToChannelNumber(3))
            assertEquals("Kanál 3", controller.activeLiveSession.value?.channel?.name)

            controller.stopPlaybackAndSaveProgress()
            assertNull(controller.activeLiveSession.value)
            // Live TV must never pollute VOD watched history
            assertTrue(controller.storage.watchedItems.value.isEmpty())
            assertEquals(LiveTvViewState.ALL_CHANNELS_GROUP, controller.liveTvState.value.selectedGroup)
        } finally {
            controller.dispose()
        }
    }

    @Test
    fun testXtreamShortEpgDatetimeFallbackAndExtendedNormalization() {
        assertEquals("nova", XmlTvParser.normalizeChannelKey("CZ/SK: Nova (HD) [50fps] VIP"))
        assertEquals("jojplus", XmlTvParser.normalizeChannelKey("SK - JOJ + [FHD] RAW"))

        val shortJsonWithoutUnix = """
            {
              "epg_listings": [
                {
                  "title": "VGVzdCBwcm9ncmFt",
                  "description": "UG9waXM=",
                  "start": "2026-05-01 20:00:00",
                  "end": "2026-05-01 21:30:00"
                }
              ]
            }
        """.trimIndent()
        val progs = XtreamCodesParser.parseShortEpgJson(shortJsonWithoutUnix, "nova")
        assertEquals(1, progs.size)
        assertEquals("Test program", progs.first().title)
        assertEquals("Popis", progs.first().description)
        assertEquals(5400L, progs.first().stopEpochSeconds - progs.first().startEpochSeconds)
    }
}
