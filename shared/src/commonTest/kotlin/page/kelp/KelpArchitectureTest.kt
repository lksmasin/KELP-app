package page.kelp

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.ListSerializer
import page.kelp.core.addon.AddonProtocolType
import page.kelp.core.addon.AddonRegistryManager
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.addon.StreamResolveRequest
import page.kelp.core.addon.StremioAddonClient
import page.kelp.core.addon.WebDavMediaSourceResolver
import page.kelp.core.model.AppProfile
import page.kelp.core.model.CastMember
import page.kelp.core.model.M3uParser
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.Movie
import page.kelp.core.model.OfflineDownloadItem
import page.kelp.core.model.OfflineDownloadStatus
import page.kelp.core.model.OfflineSubtitleEntry
import page.kelp.core.model.TvEpisode
import page.kelp.core.model.TvShow
import page.kelp.core.model.WatchedStatus
import page.kelp.core.model.WatchedType
import page.kelp.core.model.XmlTvParser
import page.kelp.core.model.XtreamCodesParser
import page.kelp.core.model.formatOfflineBytes
import page.kelp.core.offline.OfflineDownloadManager
import page.kelp.core.onboarding.BlindRelayClient
import page.kelp.core.onboarding.BlindRelayCrypto
import page.kelp.core.onboarding.InMemoryBlindRelayStore
import page.kelp.core.onboarding.OnboardingSyncBundle
import page.kelp.core.onboarding.QrOnboardingSession
import page.kelp.core.player.ChapterDetector
import page.kelp.core.player.IntroSkipClient
import page.kelp.core.player.NextEpisodeStreamMatcher
import page.kelp.core.player.SubtitleFormat
import page.kelp.core.player.SubtitleParser
import page.kelp.core.player.VideoChapter
import page.kelp.core.search.MediaTagParser
import page.kelp.core.search.ParallelStreamSearchOrchestrator
import page.kelp.core.search.QueryNormalizer
import page.kelp.core.search.StreamProcessor
import page.kelp.core.search.StreamQuickFilter
import page.kelp.core.search.StreamSortMode
import page.kelp.core.search.StreamSourceTier
import page.kelp.core.storage.KelpStorageRepository
import page.kelp.core.storage.createKelpSqlDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KelpArchitectureTest {

    @Test
    fun testQueryNormalizerDiacriticsYearsAndAliases() {
        val plan = QueryNormalizer.buildMovieSearchPlan(
            title = "Duna: Část druhá",
            year = "2024",
            originalTitle = "The Dune: Part Two",
            aliases = listOf("Dune 2", "Duna 2")
        )

        // Diacritics stripped & year variants generated
        assertTrue(plan.priorityQueries.contains("Duna: Část druhá 2024"))
        assertTrue(plan.priorityQueries.contains("Duna: Cast druha 2024"))
        assertTrue(plan.priorityQueries.contains("duna cast druha 2024"))
        assertTrue(plan.priorityQueries.contains("duna.cast.druha.2024"))

        // Leading article "The" stripped
        assertTrue(plan.priorityQueries.contains("Dune: Part Two 2024"))
        // TMDb alias included
        assertTrue(plan.priorityQueries.contains("Dune 2 2024"))
        // Fallback without year
        assertTrue(plan.fallbackQueries.contains("Duna: Cast druha"))
    }

    @Test
    fun testEpisodeQueryNormalizerPatterns() {
        val plan = QueryNormalizer.buildEpisodeSearchPlan(
            showTitle = "Perníkový táta",
            seasonNumber = 1,
            episodeNumber = 5,
            originalShowTitle = "Breaking Bad",
            aliases = listOf("Breaking Bad CZ")
        )

        assertTrue(plan.priorityQueries.contains("Perníkový táta S01E05"))
        assertTrue(plan.priorityQueries.contains("Pernikovy tata S01E05"))
        assertTrue(plan.priorityQueries.contains("pernikovy.tata.S01E05"))
        assertTrue(plan.priorityQueries.contains("Breaking Bad S01E05"))
        assertTrue(plan.priorityQueries.contains("Breaking.Bad.S01E05"))
        assertTrue(plan.priorityQueries.contains("Breaking Bad 1x05"))
    }

    @Test
    fun testMediaTagParserAndStrictStreamScoring() {
        val tags = MediaTagParser.parse("Dune.2021.2160p.UHD.BluRay.Remux.HEVC.10bit.HDR10+.Atmos.CZ.EN.mkv")
        assertEquals("2160p", tags.resolution)
        assertEquals("BluRay", tags.quality)
        assertTrue(tags.codecs.contains("HEVC"))
        assertTrue(tags.codecs.contains("10bit"))
        assertTrue(tags.isHdr)
        assertEquals("CZ+EN", tags.language)

        // Sequel and wrong year must be rejected for "Dune" (2021)
        val candidates = setOf("Duna", "Dune")
        assertEquals(5, StreamProcessor.matchMovieStrict("Dune.2021.1080p.WEB-DL.x265.CZ.mkv", candidates, "2021"))
        assertEquals(5, StreamProcessor.matchMovieStrict("Duna - Dune (2021) 1080p CZ.mkv", candidates, "2021"))
        assertEquals(0, StreamProcessor.matchMovieStrict("Dune.2.2024.1080p.WEB-DL.mkv", candidates, "2021"))
        assertEquals(0, StreamProcessor.matchMovieStrict("Dune.Part.II.2021.1080p.mkv", candidates, "2021"))
        assertEquals(0, StreamProcessor.matchMovieStrict("Dune.S01E01.1080p.mkv", candidates, "2021"))

        // Bilingual movie title must be accepted while sequels/spin-offs are rejected
        val alienCandidates = setOf("Vetřelec", "Alien")
        assertEquals(5, StreamProcessor.matchMovieStrict("Vetřelec - Alien (1979) 1080p BluRay CZ.mkv", alienCandidates, "1979"))
        assertEquals(0, StreamProcessor.matchMovieStrict("Vetřelec Romulus - Alien Romulus (1979).mkv", alienCandidates, "1979"))

        // Strict episode number matching: S01E01 must NEVER match S01E10..S01E19, S01E02, 11x01, or season packs
        assertTrue(StreamProcessor.matchesEpisodeNumbers("Breaking.Bad.S01E01.1080p.mkv", 1, 1))
        assertTrue(StreamProcessor.matchesEpisodeNumbers("Breaking Bad 1x01 CZ.mkv", 1, 1))
        assertFalse(StreamProcessor.matchesEpisodeNumbers("Breaking.Bad.S01E10.1080p.mkv", 1, 1))
        assertFalse(StreamProcessor.matchesEpisodeNumbers("Breaking.Bad.S01E11.1080p.mkv", 1, 1))
        assertFalse(StreamProcessor.matchesEpisodeNumbers("Breaking.Bad.S01E02.1080p.mkv", 1, 1))
        assertFalse(StreamProcessor.matchesEpisodeNumbers("Breaking.Bad.11x01.1080p.mkv", 1, 1))
        assertFalse(StreamProcessor.matchesEpisodeNumbers("Breaking.Bad.1x10.1080p.mkv", 1, 1))
        assertFalse(StreamProcessor.matchesEpisodeNumbers("Breaking.Bad.S01E01-E10.Complete.mkv", 1, 1))

        // Strict episode show title matching: reject unrelated shows or spin-offs
        assertTrue(StreamProcessor.checkEpisodeTitleMatchesAny("Rod Draka - House of the Dragon S01E01 1080p CZ.mkv", setOf("Rod Draka", "House of the Dragon")))
        assertFalse(StreamProcessor.checkEpisodeTitleMatchesAny("South.Park.S01E01.1080p.mkv", setOf("Dark")))
        assertFalse(StreamProcessor.checkEpisodeTitleMatchesAny("From.Dusk.Till.Dawn.S01E01.1080p.mkv", setOf("From", "Cesta ven")))
        assertFalse(StreamProcessor.checkEpisodeTitleMatchesAny("Fear.the.Walking.Dead.S01E01.1080p.mkv", setOf("The Walking Dead", "Walking Dead")))
        assertFalse(StreamProcessor.checkEpisodeTitleMatchesAny("S01E01 - Pilot.mkv", setOf("Breaking Bad")))
    }

    @Test
    fun testStremioProtocolV3ManifestAndParallelSearchFlow() = runTest {
        val manifestJson = """
            {
              "id": "org.community.neutral.stremio",
              "version": "1.2.0",
              "name": "Neutral Stremio v3 Addon",
              "description": "Test Stremio v3 addon with polymorphic resources",
              "types": ["movie", "series"],
              "idPrefixes": ["tt"],
              "resources": [
                "catalog",
                {
                  "name": "stream",
                  "types": ["movie", "series"],
                  "idPrefixes": ["tt", "tmdb:"]
                }
              ],
              "catalogs": [
                {
                  "type": "movie",
                  "id": "top",
                  "name": "Top Movies",
                  "extra": [{"name": "search", "isRequired": false}]
                }
              ]
            }
        """.trimIndent()

        val streamResponseJson = """
            {
              "streams": [
                {
                  "name": "4K HDR",
                  "title": "Dune.2021.2160p.WEB-DL.HEVC.HDR.CZ.EN.mkv\n12.5 GB",
                  "url": "https://cdn.example.org/streams/dune-2021-2160p.mkv",
                  "subtitles": [
                    {"id": "sub_cs", "url": "https://cdn.example.org/subs/dune.cs.srt", "lang": "cs"}
                  ],
                  "behaviorHints": {
                    "bingeGroup": "dune-4k",
                    "videoSize": 13421772800,
                    "filename": "Dune.2021.2160p.WEB-DL.HEVC.HDR.CZ.EN.mkv"
                  }
                }
              ]
            }
        """.trimIndent()

        val propfindXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <D:multistatus xmlns:D="DAV:">
              <D:response>
                <D:href>/media/Duna.2021.1080p.BluRay.x264.CZ.mkv</D:href>
                <D:propstat>
                  <D:prop>
                    <D:displayname>Duna.2021.1080p.BluRay.x264.CZ.mkv</D:displayname>
                    <D:getcontentlength>4294967296</D:getcontentlength>
                  </D:prop>
                </D:propstat>
              </D:response>
            </D:multistatus>
        """.trimIndent()

        val mockHttp = HttpClient(MockEngine) {
            engine {
                dispatcher = Dispatchers.Unconfined
                addHandler { request ->
                    val path = request.url.encodedPath
                    when {
                        path.endsWith("/manifest.json") -> respond(
                            content = manifestJson,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                        )
                        path.contains("/stream/movie/") -> respond(
                            content = streamResponseJson,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                        )
                        request.method.value == "PROPFIND" -> respond(
                            content = propfindXml,
                            status = HttpStatusCode.MultiStatus,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Xml.toString())
                        )
                        else -> respond("", HttpStatusCode.NotFound)
                    }
                }
            }
        }

        val registry = AddonRegistryManager(httpClient = mockHttp)
        val installedStremio = registry.installStremioAddonFromUrl(
            manifestOrBaseUrl = "stremio://addon.example.org/manifest.json",
            priority = 100
        )
        assertEquals(AddonProtocolType.STREMIO_V3, installedStremio.manifest.protocolType)
        assertEquals("https://addon.example.org", installedStremio.manifest.endpointUrl)

        registry.installWebDavSource(
            id = "nas_webdav",
            name = "Home NAS WebDAV",
            baseUrl = "https://nas.example.org/media",
            priority = 90
        )

        val orchestrator = ParallelStreamSearchOrchestrator(
            addonRegistry = registry,
            aliasProvider = { _, _ -> listOf("Dune: Part One") }
        )

        val updates = orchestrator.searchStreamsFlow(
            StreamResolveRequest(
                mediaType = MediaType.MOVIE,
                title = "Duna",
                originalTitle = "Dune",
                year = "2021",
                tmdbId = 438631,
                imdbId = "tt1160419"
            )
        ).toList()

        val finalUpdate = updates.last()
        assertTrue(finalUpdate.isFinished)
        assertEquals(2, finalUpdate.completedAddons)
        assertEquals(2, finalUpdate.streams.size)

        // 2160p HDR stream should rank first ahead of 1080p stream
        val topStream = finalUpdate.streams.first()
        assertEquals("2160p", topStream.resolution)
        assertEquals(1, topStream.externalSubtitles.size)
    }

    @Test
    fun testQrBlindRelayEndToEndEncryptionAndOneTimeRead() = runTest {
        val session = QrOnboardingSession.generate("https://relay.kelp.page")
        val parsedSession = QrOnboardingSession.parseQrUri(session.qrUri)
        assertEquals(session.sessionId, parsedSession.sessionId)
        assertTrue(session.aesKey256.contentEquals(parsedSession.aesKey256))

        val originalBundle = OnboardingSyncBundle(
            profiles = listOf(
                AppProfile(
                    id = "prof_1",
                    name = "Obývák TV",
                    createdAtEpochMs = 1700000000000L,
                    traktUsername = "kelp_user"
                )
            )
        )

        val relayStore = InMemoryBlindRelayStore()
        val mockHttp = HttpClient(MockEngine) {
            engine { addHandler { respond("", HttpStatusCode.OK) } }
        }
        val client = BlindRelayClient(httpClient = mockHttp, localFallbackRelay = relayStore)

        // Push from Phone
        assertTrue(client.pushOnboardingBundle(session.qrUri, originalBundle))
        assertEquals(1, relayStore.activeSessionCount())

        // Pull from TV (decrypts locally and destroys relay copy)
        val received = client.pollAndDecryptBundle(session)
        assertNotNull(received)
        assertEquals("Obývák TV", received.profiles.first().name)
        assertEquals("kelp_user", received.profiles.first().traktUsername)

        // Second pull must return null (one-time destructive read)
        assertNull(client.pollAndDecryptBundle(session))
        assertEquals(0, relayStore.activeSessionCount())

        // Tampering with sessionId (AAD) must fail AES-GCM authentication tag verification
        val validEnvelope = BlindRelayCrypto.encryptBundle(originalBundle, session)
        val wrongSession = session.copy(sessionId = "tampered_session_id")
        assertFails {
            BlindRelayCrypto.decryptBundle(validEnvelope.copy(sessionId = "tampered_session_id"), wrongSession)
        }
    }

    @Test
    fun testSubtitlesChapterDetectionAndProfilePersistence() {
        val srt = """
            1
            00:00:10,000 --> 00:00:14,500
            <i>Vítejte na Arrakisu.</i>
        """.trimIndent()
        val srtCues = SubtitleParser.parse(srt, SubtitleFormat.SRT)
        assertEquals(1, srtCues.size)
        assertEquals("Vítejte na Arrakisu.", SubtitleParser.findActiveSubtitleText(srtCues, 12_000L))

        val ass = """
            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:01:00.00,0:01:05.50,Default,,0,0,0,,{\pos(400,570)}Český ASS titulek\Nna dvou řádcích
        """.trimIndent()
        val assCues = SubtitleParser.parse(ass, SubtitleFormat.ASS)
        assertEquals(1, assCues.size)
        assertEquals("Český ASS titulek\nna dvou řádcích", SubtitleParser.findActiveSubtitleText(assCues, 62_000L))

        val chapters = listOf(
            VideoChapter("Opening / Úvodní znělka", 0.0, 90.0),
            VideoChapter("Episode Part 1", 90.0, 1400.0),
            VideoChapter("End Credits", 1400.0, 1500.0)
        )
        val activeIntro = ChapterDetector.findActiveIntroChapter(chapters, 35.0, isTvEpisode = true)
        assertNotNull(activeIntro)
        assertEquals(90.0, activeIntro.endSeconds)
        assertNull(ChapterDetector.findActiveIntroChapter(chapters, 120.0, isTvEpisode = true))
        assertEquals(1400.0, ChapterDetector.findOutroStartSeconds(chapters, 1500.0))

        // Cold-open + unnamed 2nd MKV chapter Intro heuristic
        val coldOpenChapters = listOf(
            VideoChapter("Chapter 01", 0.0, 115.0),
            VideoChapter("Chapter 02", 115.0, 190.0),
            VideoChapter("Chapter 03", 190.0, 2600.0),
            VideoChapter("Chapter 04", 2600.0, 2700.0)
        )
        val coldOpenIntro = ChapterDetector.findActiveIntroChapter(coldOpenChapters, 130.0, isTvEpisode = true)
        assertNotNull(coldOpenIntro)
        assertEquals(190.0, coldOpenIntro.endSeconds)

        // Online IntroDB JSON segment parsing
        val sampleIntroDbJson = """
            {
              "intro": {"start_ms": 42000, "end_ms": 112000},
              "outro": {"start_ms": 2580000, "end_ms": 2700000}
            }
        """.trimIndent()
        val parsedSegments = IntroSkipClient.parseSegmentsJson(sampleIntroDbJson)
        assertEquals(2, parsedSegments.size)
        assertEquals("Intro", parsedSegments[0].title)
        assertEquals(42.0, parsedSegments[0].startSeconds)
        assertEquals(112.0, parsedSegments[0].endSeconds)
        assertEquals("Outro", parsedSegments[1].title)
        assertEquals(2580.0, parsedSegments[1].startSeconds)

        // NextEpisodeStreamMatcher: prioritizes candidate with similar file size (~1.45 GB)
        val currentEpStream = ResolvedStream(
            id = "s1",
            url = "ws://1",
            title = "Breaking.Bad.S01E01.1080p.WEB-DL.x265.CZ.mkv",
            sourceAddonId = "kelp_addon",
            sourceAddonName = "KELP",
            quality = "1080p WEB-DL x265",
            resolution = "1080p",
            codecs = "x265",
            language = "CZ",
            sizeBytes = 1_450_000_000L,
            sizeLabel = "1.35 GB",
            isMkv = true,
            score = 8000
        )
        val nextEpCandidates = listOf(
            ResolvedStream(
                id = "s2_huge",
                url = "ws://2a",
                title = "Breaking.Bad.S01E02.1080p.BluRay.Remux.x265.CZ.mkv",
                sourceAddonId = "kelp_addon",
                sourceAddonName = "KELP",
                quality = "1080p Remux x265",
                resolution = "1080p",
                codecs = "x265",
                language = "CZ",
                sizeBytes = 8_900_000_000L,
                sizeLabel = "8.29 GB",
                isMkv = true,
                score = 8500
            ),
            ResolvedStream(
                id = "s2_matching_size",
                url = "ws://2b",
                title = "Breaking.Bad.S01E02.1080p.WEB-DL.x265.CZ.mkv",
                sourceAddonId = "kelp_addon",
                sourceAddonName = "KELP",
                quality = "1080p WEB-DL x265",
                resolution = "1080p",
                codecs = "x265",
                language = "CZ",
                sizeBytes = 1_420_000_000L,
                sizeLabel = "1.32 GB",
                isMkv = true,
                score = 8000
            ),
            ResolvedStream(
                id = "s2_tiny",
                url = "ws://2c",
                title = "Breaking.Bad.S01E02.720p.WEB-DL.CZ.avi",
                sourceAddonId = "kelp_addon",
                sourceAddonName = "KELP",
                quality = "720p WEB-DL xvid",
                resolution = "720p",
                codecs = "xvid",
                language = "CZ",
                sizeBytes = 420_000_000L,
                sizeLabel = "400 MB",
                isMkv = false,
                score = 7200
            )
        )
        val bestNext = NextEpisodeStreamMatcher.selectBestNextEpisodeStream(currentEpStream, nextEpCandidates)
        assertNotNull(bestNext)
        assertEquals("s2_matching_size", bestNext.id)

        // SQLite persistence & Up Next progression
        val repo = KelpStorageRepository(driver = createKelpSqlDriver(inMemory = true))
        val savedEp = repo.updatePlaybackProgress(
            type = WatchedType.EPISODE,
            tmdbId = 1396,
            title = "Pilot",
            positionSeconds = 3500,
            durationSeconds = 3600, // 97.2% >= 95% threshold -> WATCHED
            showTmdbId = 1396,
            seasonNumber = 1,
            episodeNumber = 1,
            showTitle = "Perníkový táta"
        )
        assertNotNull(savedEp)
        assertEquals(WatchedStatus.WATCHED, savedEp.status)

        val upNext = repo.upNextItems.value
        assertEquals(1, upNext.size)
        assertTrue(upNext.first().isNextEpisode)
        assertEquals(1, upNext.first().seasonNumber)
        assertEquals(2, upNext.first().episodeNumber)
    }

    @Test
    fun testM3uParserAndCatchupUrls() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="ct1.cz" tvg-logo="https://img.example.org/ct1.png" group-title="Všeobecné" catchup="append" catchup-days="7",ČT1 HD
            https://live.example.org/ct1/index.m3u8
            #EXTINF:-1 tvg-id="ctsport.cz" group-title="Sport" catchup="shift" catchup-days="3",ČT sport HD
            https://live.example.org/ctsport/index.m3u8?token=abc
        """.trimIndent()

        val channels = M3uParser.parse(m3u)
        assertEquals(2, channels.size)
        assertEquals("ČT1 HD", channels[0].name)
        assertEquals("Všeobecné", channels[0].group)
        assertEquals(7, channels[0].catchupDays)
        assertTrue(channels[0].hasCatchup)
        assertEquals("Sport", channels[1].group)
    }

    @Test
    fun testOriginalKelpDeclarativeJsonAddonAndAutoDetectUrl() = runTest {
        val kelpAddonJson = """
            {
              "manifest": {
                "id": "org.kelp.declarative.demo",
                "name": "KELP Declarative Cloud Addon",
                "version": "2.1.0",
                "description": "Original KELP JSON declarative pipeline addon",
                "author": "KELP Community",
                "type": "api",
                "capabilities": ["search"]
              },
              "auth": {
                "type": "credentials",
                "fields": [
                  {"key": "username", "label": "Uživatelské jméno", "required": true},
                  {"key": "password", "label": "Heslo", "isSecret": true, "required": true}
                ],
                "login": [
                  {"action": "http", "method": "POST", "url": "https://api.example.org/salt", "responseType": "xml", "outputs": {"salt": "salt"}},
                  {"action": "md5crypt", "input": "{{password}}", "salt": "{{salt}}", "output": "crypt_pw"},
                  {"action": "sha1", "input": "{{crypt_pw}}", "output": "digest"},
                  {"action": "http", "method": "POST", "url": "https://api.example.org/login", "body": "user={{username}}&pass={{digest}}", "responseType": "xml", "outputs": {"status": "status", "token": "token"}},
                  {"action": "assert", "variable": "status", "equals": "OK"}
                ],
                "logout": [
                  {"action": "clear", "variables": ["token", "digest", "crypt_pw"]}
                ]
              },
              "search": {
                "steps": [
                  {
                    "action": "http",
                    "method": "POST",
                    "url": "https://api.example.org/search?q={{query|urlencode}}&wst={{token}}",
                    "responseType": "xml",
                    "listElement": "file",
                    "itemMapping": {
                      "link": "ident",
                      "title": "name",
                      "size": "size"
                    }
                  }
                ]
              },
              "streamUrl": {
                "steps": [
                  {
                    "action": "http",
                    "method": "POST",
                    "url": "https://api.example.org/file_link",
                    "body": "ident={{identifier}}&wst={{token}}",
                    "responseType": "xml",
                    "outputs": {"stream_url": "link"}
                  }
                ],
                "result": "{{stream_url}}"
              }
            }
        """.trimIndent()

        val mockHttp = HttpClient(MockEngine) {
            engine {
                dispatcher = Dispatchers.Unconfined
                addHandler { request ->
                    val path = request.url.encodedPath
                    when {
                        path.endsWith("/kelp-addon.json") -> respond(
                            content = kelpAddonJson,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                        )
                        path.endsWith("/salt") -> respond(
                            content = "<response><status>OK</status><salt>ab12cd34</salt></response>",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Xml.toString())
                        )
                        path.endsWith("/login") -> respond(
                            content = "<response><status>OK</status><token>tok_secret_999</token></response>",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Xml.toString())
                        )
                        path.endsWith("/search") -> respond(
                            content = """
                                <response>
                                  <file>
                                    <ident>id_dune_2160p</ident>
                                    <name>Duna.2021.2160p.UHD.WEB-DL.HEVC.HDR.CZ.mkv</name>
                                    <size>15032385536</size>
                                  </file>
                                </response>
                            """.trimIndent(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Xml.toString())
                        )
                        path.endsWith("/file_link") -> respond(
                            content = "<response><status>OK</status><link>https://cdn.example.org/dl/id_dune_2160p/Duna 2021.mkv</link></response>",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Xml.toString())
                        )
                        else -> respond("", HttpStatusCode.NotFound)
                    }
                }
            }
        }

        val registry = AddonRegistryManager(httpClient = mockHttp)

        // 1. Auto-detect URL import of original KELP Declarative JSON Addon
        val installed = registry.installAddonAutoDetectFromUrl("https://repo.example.org/kelp-addon.json")
        assertEquals(AddonProtocolType.DECLARATIVE_JSON, installed.manifest.protocolType)
        assertEquals("KELP Declarative Cloud Addon", installed.manifest.name)
        assertEquals(2, installed.manifest.authFields.size)
        assertFalse(installed.isAuthenticated)

        // 2. Authenticate with credentials (executes salt -> md5crypt -> sha1 -> login -> assert)
        val authed = registry.authenticateAddon(
            addonId = installed.manifest.id,
            credentials = mapOf("username" to "tester", "password" to "hunter2")
        )
        assertTrue(authed)
        assertTrue(registry.installedAddons.value.first().isAuthenticated)

        // 3. Search & resolve stream URL through DeclarativeJsonAddonResolver
        val resolver = registry.getResolverById(installed.manifest.id)
        assertNotNull(resolver)
        val candidates = resolver.searchByQuery("Duna 2021")
        assertEquals(1, candidates.size)
        assertEquals("org.kelp.declarative.demo://id_dune_2160p", candidates.first().identifierOrUrl)

        val playableUrl = resolver.resolvePlayableUrl(candidates.first().identifierOrUrl)
        assertEquals("https://cdn.example.org/dl/id_dune_2160p/Duna%202021.mkv", playableUrl)

        // 4. Logout clears token and resets auth state
        registry.logoutAddon(installed.manifest.id)
        assertFalse(registry.installedAddons.value.first().isAuthenticated)
    }

    @Test
    fun testXtreamCodesAndXmlTvEpgParsers() {
        val m3uWithHeader = """
            #EXTM3U url-tvg="https://epg.example.org/xmltv.xml"
            #EXTINF:-1 tvg-id="ct1.cz" group-title="České",ČT 1 HD
            https://live.example.org/ct1.m3u8
        """.trimIndent()

        assertEquals("https://epg.example.org/xmltv.xml", M3uParser.extractHeaderEpgUrl(m3uWithHeader))

        val categoriesJson = """
            [
              {"category_id": "10", "category_name": "Dokumentární"},
              {"category_id": "20", "category_name": "Sportovní"}
            ]
        """.trimIndent()
        val categories = XtreamCodesParser.parseCategoriesJson(categoriesJson)
        assertEquals("Dokumentární", categories["10"])
        assertEquals("Sportovní", categories["20"])

        val streamsJson = """
            [
              {
                "num": 1,
                "name": "ČT 24 HD",
                "stream_id": 501,
                "stream_icon": "https://img.example.org/ct24.png",
                "epg_channel_id": "ct24.cz",
                "category_id": "10",
                "tv_archive": 1,
                "tv_archive_duration": 7
              }
            ]
        """.trimIndent()
        val xtreamChannels = XtreamCodesParser.parseLiveStreamsJson(
            rawJson = streamsJson,
            serverBaseUrl = "http://xtream.example.org:8080/",
            username = "alice",
            password = "secret",
            categoriesById = categories
        )
        assertEquals(1, xtreamChannels.size)
        val ch = xtreamChannels.first()
        assertEquals("ČT 24 HD", ch.name)
        assertEquals("Dokumentární", ch.group)
        assertEquals("ct24.cz", ch.epgId)
        assertEquals("http://xtream.example.org:8080/live/alice/secret/501.ts", ch.url)
        assertTrue(ch.hasCatchup)
        assertEquals(7, ch.catchupDays)

        val xmlTvSample = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="ct24.cz">
                <display-name>ČT 24 HD</display-name>
              </channel>
              <programme start="20261105120000 +0000" stop="20261105130000 +0000" channel="ct24.cz">
                <title>Polední události</title>
                <desc>Přehled hlavních zpráv a živé vstupy.</desc>
              </programme>
            </tv>
        """.trimIndent()
        val parsedXmlTv = XmlTvParser.parse(xmlTvSample)
        val matchedPrograms = XmlTvParser.findProgramsForChannel(
            channel = ch,
            epgByChannel = parsedXmlTv.programsByChannelKey
        )
        assertEquals(1, matchedPrograms.size)
        assertEquals("Polední události", matchedPrograms.first().title)
        assertEquals("Přehled hlavních zpráv a živé vstupy.", matchedPrograms.first().description)
    }

    @Test
    fun testExtendedLibraryWatchlistMigrationCollectionsAndDismissUpNext() {
        val driver = createKelpSqlDriver(inMemory = true)
        val repo = KelpStorageRepository(driver)

        // 1. Default "Oblíbené" collection exists automatically and cannot be deleted
        assertTrue(repo.mediaLists.value.any { it.id == KelpStorageRepository.FAVORITES_LIST_ID && it.name == "Oblíbené" })
        repo.deleteMediaList(KelpStorageRepository.FAVORITES_LIST_ID)
        assertTrue(repo.mediaLists.value.any { it.id == KelpStorageRepository.FAVORITES_LIST_ID })

        // 2. Legacy watchlist migration from metadata_cache into SQLite watchlist_items
        val legacyMovie = MediaSummary(
            id = "tmdb:693134",
            tmdbId = 693134,
            title = "Duna: Část druhá",
            type = MediaType.MOVIE,
            year = "2024",
            voteAverage = 8.4
        )
        val newProfile = AppProfile(id = "profile_migrate", name = "Test Migrace", createdAtEpochMs = 2000L)
        repo.saveProfile(newProfile)
        repo.putCachedMetadata(
            "kelp_watchlist_${newProfile.id}",
            StremioAddonClient.DefaultStremioJson.encodeToString(
                ListSerializer(MediaSummary.serializer()),
                listOf(legacyMovie)
            ),
            ttlMillis = 60_000L
        )
        repo.selectProfile(newProfile.id)
        assertEquals(1, repo.watchlistItems.value.size)
        assertEquals("tmdb:693134", repo.watchlistItems.value.first().id)
        // Legacy watchlist is unified directly into the default "Oblíbené" collection
        assertTrue(repo.isMediaInList(KelpStorageRepository.FAVORITES_LIST_ID, legacyMovie.id))
        // Legacy key removed after one-time migration
        assertNull(repo.getCachedMetadata("kelp_watchlist_${newProfile.id}"))

        // 3. Custom Collections CRUD & membership
        val scifi = repo.createMediaList("Sci-Fi Klasika", "Nejlepší vesmírné filmy")
        assertTrue(repo.mediaLists.value.any { it.id == scifi.id && it.name == "Sci-Fi Klasika" })
        repo.renameMediaList(scifi.id, "Sci-Fi TOP")
        assertTrue(repo.mediaLists.value.any { it.id == scifi.id && it.name == "Sci-Fi TOP" })

        assertTrue(repo.toggleMediaInList(scifi.id, legacyMovie))
        assertTrue(repo.isMediaInList(scifi.id, legacyMovie.id))
        assertTrue(scifi.id in repo.getListIdsContainingMedia(legacyMovie.id))

        // 4. Fine-grained Continue Watching dismissal & season watched marking
        val eps = listOf(
            TvEpisode(episodeNumber = 1, seasonNumber = 1, name = "Pilot", runtime = 50),
            TvEpisode(episodeNumber = 2, seasonNumber = 1, name = "Ep 2", runtime = 48)
        )
        repo.markSeasonWatched(1396, "Breaking Bad", null, 1, eps)
        assertEquals(2, repo.watchedItems.value.count { it.showTmdbId == 1396 && it.status == WatchedStatus.WATCHED })
        assertTrue(repo.upNextItems.value.any { it.showTmdbId == 1396 })

        // Dismiss from Continue Watching WITHOUT erasing watched history
        repo.dismissFromUpNext(WatchedType.EPISODE, 1396)
        assertFalse(repo.upNextItems.value.any { it.showTmdbId == 1396 })
        assertEquals(2, repo.watchedItems.value.count { it.showTmdbId == 1396 })

        // Mark season unwatched removes only that season's watched items
        repo.markSeasonUnwatched(1396, 1)
        assertEquals(0, repo.watchedItems.value.count { it.showTmdbId == 1396 })

        // Delete custom collection cleans up both list and items
        repo.deleteMediaList(scifi.id)
        assertFalse(repo.mediaLists.value.any { it.id == scifi.id })
    }

    @Test
    fun testEpisodeStillAndCastProfileUrlResolution() {
        val tmdbEpisode = TvEpisode(
            episodeNumber = 1,
            seasonNumber = 1,
            name = "Pilot",
            stillPath = "/xYzStill123.jpg"
        )
        assertEquals("https://image.tmdb.org/t/p/w500/xYzStill123.jpg", tmdbEpisode.fullStillUrl)

        val offlineEpisode = TvEpisode(
            episodeNumber = 2,
            seasonNumber = 1,
            name = "Offline",
            stillPath = "file:///storage/kelp/offline/still_s1e2.jpg"
        )
        assertEquals("file:///storage/kelp/offline/still_s1e2.jpg", offlineEpisode.fullStillUrl)

        val fullHttpEpisode = TvEpisode(
            episodeNumber = 3,
            seasonNumber = 1,
            name = "Full",
            stillPath = "https://cdn.example.com/ep3.jpg"
        )
        assertEquals("https://cdn.example.com/ep3.jpg", fullHttpEpisode.fullStillUrl)

        val cast = CastMember(id = 1, name = "Actor", profilePath = "/actor1.jpg")
        assertEquals("https://image.tmdb.org/t/p/w300/actor1.jpg", cast.fullProfileUrl)
    }

    @Test
    fun testSearchMergeAllowsSameTmdbIdAcrossMovieAndSeriesAndRanksRelevance() {
        val lotrMovie = Movie(
            id = 121,
            title = "Pán prstenů: Dvě věže",
            originalTitle = "The Lord of the Rings: The Two Towers",
            posterPath = "/lotr.jpg",
            voteAverage = 8.4,
            voteCount = 21_500
        )
        val duplicateLotrMovie = lotrMovie.copy()
        val obscureShort = Movie(
            id = 999999,
            title = "Random Unrelated Clip",
            posterPath = null,
            voteAverage = 10.0,
            voteCount = 1
        )
        val doctorWhoSeries = TvShow(
            id = 121,
            name = "Pán času",
            originalName = "Doctor Who",
            posterPath = "/who.jpg",
            voteAverage = 7.9,
            voteCount = 1_200
        )

        val merged = page.kelp.ui.KelpAppController.rankAndMergeSearchResults(
            query = "Pán prstenů",
            movies = listOf(obscureShort, lotrMovie, duplicateLotrMovie),
            shows = listOf(doctorWhoSeries)
        )

        // Exact-type duplicates collapsed, but Movie tmdb:121 and Series tmdb:121 both survive
        assertEquals(3, merged.size)
        assertTrue(merged.any { it.id == "tmdb:121" && it.type == MediaType.MOVIE })
        assertTrue(merged.any { it.id == "tmdb:121" && it.type == MediaType.SERIES })
        // Relevant popular movie outranks 1-vote 10.0 stub
        assertEquals("tmdb:121", merged.first().id)
        assertEquals(MediaType.MOVIE, merged.first().type)
        // Unique composite keys (type + id) have zero collisions
        assertEquals(merged.size, merged.map { "${it.type.name}_${it.id}" }.toSet().size)
    }

    @Test
    fun testLibraryBackupExportImportRoundTrip() {
        val sourceRepo = KelpStorageRepository(createKelpSqlDriver(inMemory = true))
        val movie = MediaSummary(
            id = "tmdb:872585",
            tmdbId = 872585,
            title = "Oppenheimer",
            type = MediaType.MOVIE,
            year = "2023",
            voteAverage = 8.1
        )
        sourceRepo.addToWatchlist(movie)
        val col = sourceRepo.createMediaList("Večerní filmy")
        sourceRepo.toggleMediaInList(col.id, movie)
        sourceRepo.updatePlaybackProgress(
            type = WatchedType.MOVIE,
            tmdbId = 872585,
            title = "Oppenheimer",
            positionSeconds = 10_200,
            durationSeconds = 10_800
        )

        val backupJson = sourceRepo.exportLibraryBackupJson()
        assertTrue(backupJson.contains("Oppenheimer"))
        assertTrue(backupJson.contains("Večerní filmy"))

        // Import into a brand new clean repository
        val targetRepo = KelpStorageRepository(createKelpSqlDriver(inMemory = true))
        val summary = targetRepo.importLibraryBackupJson(backupJson)
        assertEquals(1, summary.watchlistImported)
        assertTrue(summary.collectionsImported >= 2)
        assertEquals(1, summary.watchedImported)
        assertEquals(1, targetRepo.watchlistItems.value.size)
        assertTrue(targetRepo.mediaLists.value.any { it.name == "Večerní filmy" })
        assertTrue(targetRepo.isMediaInList(col.id, movie.id))
        assertEquals(WatchedStatus.WATCHED, targetRepo.getWatchedItem("movie_872585")?.status)
    }

    @Test
    fun testOfflineDownloadPersistenceAndModelHelpers() {
        val repo = KelpStorageRepository(createKelpSqlDriver(inMemory = true))
        val offlineEp = OfflineDownloadItem(
            id = OfflineDownloadItem.itemId(MediaType.SERIES, 1396, 1, 1),
            profileId = repo.activeProfile.value.id,
            mediaType = MediaType.SERIES,
            tmdbId = 1396,
            imdbId = "tt0903747",
            title = "Breaking Bad",
            showTitle = "Breaking Bad",
            seasonNumber = 1,
            episodeNumber = 1,
            episodeTitle = "Pilot",
            status = OfflineDownloadStatus.COMPLETED,
            downloadedBytes = 1_500_000_000L,
            totalBytes = 1_500_000_000L,
            localDirPath = "/tmp/kelp_test/offline_tv_1396_s1_e1",
            localVideoPath = "/tmp/kelp_test/offline_tv_1396_s1_e1/video.mkv",
            localPosterPath = "/tmp/kelp_test/offline_tv_1396_s1_e1/poster.jpg",
            localSubtitles = listOf(
                OfflineSubtitleEntry("sub1", "cs", "srt", "/tmp/kelp_test/offline_tv_1396_s1_e1/sub_0_cs.srt")
            ),
            chapters = listOf(
                VideoChapter("Intro", 12.0, 45.0),
                VideoChapter("Outro", 3350.0, 3480.0)
            ),
            streamResolution = "1080p",
            streamLanguage = "CZ",
            updatedAtEpochMs = 5000L
        )

        repo.saveOfflineDownload(offlineEp)
        assertEquals(1, repo.offlineDownloads.value.size)
        val loaded = repo.offlineDownloads.value.first()
        assertEquals("S01E01", loaded.episodeTag)
        assertEquals("Breaking Bad • S01E01 • Pilot", loaded.displayTitle)
        assertTrue(loaded.isCompleted)
        assertEquals(2, loaded.chapters.size)

        val resolved = loaded.toResolvedOfflineStream()
        assertEquals("kelp_offline", resolved.sourceAddonId)
        assertEquals("file:///tmp/kelp_test/offline_tv_1396_s1_e1/video.mkv", resolved.url)
        assertEquals(1, resolved.externalSubtitles.size)
        assertEquals("file:///tmp/kelp_test/offline_tv_1396_s1_e1/sub_0_cs.srt", resolved.externalSubtitles.first().url)

        val summary = loaded.toMediaSummary()
        assertEquals("file:///tmp/kelp_test/offline_tv_1396_s1_e1/poster.jpg", summary.posterUrl)

        assertEquals(".mp4", OfflineDownloadManager.inferVideoExtension("Movie 1080p", "https://cdn.example/video.mp4?token=1"))
        assertEquals(".avi", OfflineDownloadManager.inferVideoExtension("Movie.CZ.avi", "https://cdn.example/download"))
        assertEquals(
            "https://cdn.example/hls/seg_01.ts",
            OfflineDownloadManager.resolveRelativeUrl("https://cdn.example/hls/master.m3u8", "seg_01.ts")
        )
        assertEquals("1.39 GB", formatOfflineBytes(1_500_000_000L))

        repo.deleteOfflineDownload(offlineEp.id)
        assertTrue(repo.offlineDownloads.value.isEmpty())
    }

    @Test
    fun testAdvancedStreamTagDetectionIntelligentScoringAndSorting() {
        // 1. False-positive regression checks: DVDRip != DV/HDR, HDRip != HDR, Skyfall != SK, Titanic != TIT, Ghosts != TS, .ts != Telesync
        val skyfall = MediaTagParser.parse("Skyfall.2012.DVDRip.XviD.mp4")
        assertFalse(skyfall.isHdr)
        assertFalse(skyfall.isDolbyVision)
        assertFalse(skyfall.hasCzOrSkAudio)
        assertFalse(skyfall.hasCzOrSkSubtitles)
        assertEquals("?", skyfall.shortResolutionLabel)
        assertEquals(StreamSourceTier.DVDRIP, skyfall.sourceTier)
        assertEquals("MP4", skyfall.container)

        val titanic = MediaTagParser.parse("Titanic.1997.HDRip.1080p.DD5.1.mkv")
        assertFalse(titanic.isHdr)
        assertFalse(titanic.hasCzOrSkAudio)
        assertFalse(titanic.hasCzOrSkSubtitles)
        assertEquals("1080p", titanic.shortResolutionLabel)
        assertEquals("DD", titanic.audioCodec)
        assertEquals("5.1", titanic.audioChannels)

        val ghosts = MediaTagParser.parse("Ghosts.S01E01.1080p.WEB-DL.mkv")
        assertFalse(ghosts.isLowQualityCam)
        assertEquals(StreamSourceTier.WEB_DL, ghosts.sourceTier)

        val tsContainer = MediaTagParser.parse("LiveCapture.1080p.ts")
        assertFalse(tsContainer.isLowQualityCam)
        assertEquals("TS", tsContainer.container)

        // 2. Underscores, MULTI+CZ preservation, DV+HDR10+, Atmos 7.1, emoji flags, and CZ dub vs CZ subtitles
        val duneUnderscore = MediaTagParser.parse("Duna_2024_2160p_DV_HDR10+_HEVC_10bit_MULTI_CZ_EN_Atmos_7.1.mkv")
        assertEquals("4K", duneUnderscore.shortResolutionLabel)
        assertTrue(duneUnderscore.isDolbyVision)
        assertEquals(listOf("DV", "HDR10+"), duneUnderscore.hdrTags)
        assertEquals("HEVC", duneUnderscore.videoCodec)
        assertEquals("10bit", duneUnderscore.bitDepth)
        assertEquals("Atmos", duneUnderscore.audioCodec)
        assertEquals("7.1", duneUnderscore.audioChannels)
        assertTrue(duneUnderscore.hasCzAudio)
        assertEquals("CZ+EN", duneUnderscore.primaryLanguageBadge)

        val emojiFlag = MediaTagParser.parse("Oppenheimer 2023 \uD83C\uDDE8\uD83C\uDDFF 1080p WEB-DL")
        assertTrue(emojiFlag.hasCzAudio)
        assertEquals("CZ DAB", emojiFlag.primaryLanguageBadge)

        val czSubsOnly = MediaTagParser.parse("Breaking.Bad.S01E01.1080p.EN.CZ.titulky.mkv")
        assertFalse(czSubsOnly.hasCzAudio)
        assertTrue(czSubsOnly.hasCzSubtitles)
        assertEquals("EN • CZ TIT", czSubsOnly.primaryLanguageBadge)
        assertFalse(StreamQuickFilter.CZ_DUB.matches(czSubsOnly))
        assertTrue(StreamQuickFilter.CZ_SK.matches(czSubsOnly))

        // 3. Bitrate calculation
        val mbps = MediaTagParser.estimateBitrateMbps(sizeBytes = 9_000_000_000L, runtimeMinutes = 120)
        assertNotNull(mbps)
        assertEquals("10.0 Mbps", MediaTagParser.formatBitrateMbps(mbps))

        // 4. Intelligent scoring & sorting: CZ DAB > EN+CZ TIT > EN > HDCAM; offline copy always pinned first
        val rawCandidates = listOf(
            page.kelp.core.addon.RawStreamCandidate(
                name = "Dune.2021.1080p.HDCAM.CZ.mkv",
                sizeBytes = 2_000_000_000L,
                identifierOrUrl = "https://cdn.example/cam.mkv",
                sourceId = "addon1",
                sourceName = "Addon 1"
            ),
            page.kelp.core.addon.RawStreamCandidate(
                name = "Dune.2021.2160p.WEB-DL.HEVC.EN.mkv",
                sizeBytes = 15_000_000_000L,
                identifierOrUrl = "https://cdn.example/4k_en.mkv",
                sourceId = "addon1",
                sourceName = "Addon 1"
            ),
            page.kelp.core.addon.RawStreamCandidate(
                name = "Dune.2021.2160p.WEB-DL.HEVC.EN.CZsub.mkv",
                sizeBytes = 14_000_000_000L,
                identifierOrUrl = "https://cdn.example/4k_czsub.mkv",
                sourceId = "addon1",
                sourceName = "Addon 1"
            ),
            page.kelp.core.addon.RawStreamCandidate(
                name = "Dune.2021.2160p.WEB-DL.DV.HEVC.CZ.EN.Atmos.mkv",
                sizeBytes = 16_000_000_000L,
                identifierOrUrl = "https://cdn.example/4k_czdab.mkv",
                sourceId = "addon1",
                sourceName = "Addon 1"
            )
        )
        val scored = StreamProcessor.filterAndScore(
            candidates = rawCandidates,
            mediaType = MediaType.MOVIE,
            candidateTitles = setOf("Dune", "Duna"),
            year = "2021",
            runtimeMinutes = 155
        )
        assertEquals(4, scored.size)
        assertTrue(scored[0].title.contains("CZ.EN"))
        assertTrue(scored[1].title.contains("CZsub"))
        assertTrue(scored[2].title.contains("HEVC.EN"))
        assertTrue(scored[3].title.contains("HDCAM"))

        // Offline stream stays pinned at index 0 even when sorting by SIZE_ASC
        val offlineCopy = ResolvedStream(
            id = "offline_dune",
            url = "file:///offline/dune.mkv",
            title = "Dune (Offline)",
            sourceAddonId = "kelp_offline",
            sourceAddonName = "Offline",
            quality = "1080p",
            resolution = "1080p",
            codecs = "HEVC",
            language = "CZ",
            sizeBytes = 50_000_000_000L,
            sizeLabel = "46.5 GB"
        )
        val sortedAsc = StreamProcessor.sortStreams(listOf(offlineCopy) + scored, StreamSortMode.SIZE_ASC)
        assertEquals("kelp_offline", sortedAsc.first().sourceAddonId)
        assertEquals(2_000_000_000L, sortedAsc[1].sizeBytes)
    }

    @Test
    fun testDesktopAndAndroidTvUiScaleCalculations() {
        // 1. Full HD Desktop monitor (1920x1080 @ 1.0x) stays 1.0x
        val fhd = page.kelp.ui.UiScaleCalculator.computeDesktopScale(
            viewportWidthDp = 1920f,
            viewportHeightDp = 1080f,
            systemDensity = 1f,
            systemFontScale = 1f,
            detectedLinuxHiDpiFactor = 1f,
            autoUiScale = true
        )
        assertEquals(100, fhd.effectivePercent)
        assertEquals(1920, fhd.logicalWidthDp)

        // 2. 4K Linux tablet where XWayland reports density=1.0 and no Xft.dpi -> auto-scales to 2.0x (1920x1080 dp)
        val linux4kTabletNoXft = page.kelp.ui.UiScaleCalculator.computeDesktopScale(
            viewportWidthDp = 3840f,
            viewportHeightDp = 2160f,
            systemDensity = 1f,
            systemFontScale = 1f,
            detectedLinuxHiDpiFactor = 1f,
            autoUiScale = true
        )
        assertEquals(200, linux4kTabletNoXft.effectivePercent)
        assertEquals(1920, linux4kTabletNoXft.logicalWidthDp)
        assertEquals(1080, linux4kTabletNoXft.logicalHeightDp)

        // 3. 4K Linux tablet with KDE/GNOME 225% Xft.dpi (216 DPI) respects 2.25x even when windowed
        val linux4kWindowed = page.kelp.ui.UiScaleCalculator.computeDesktopScale(
            viewportWidthDp = 2880f,
            viewportHeightDp = 1800f,
            systemDensity = 1f,
            systemFontScale = 1f,
            detectedLinuxHiDpiFactor = 2.25f,
            autoUiScale = true
        )
        assertEquals(225, linux4kWindowed.effectivePercent)

        // 4. 4K monitor where OS/AWT ALREADY scales 2.0x -> ZERO double-scaling!
        val alreadyScaled4k = page.kelp.ui.UiScaleCalculator.computeDesktopScale(
            viewportWidthDp = 1920f,
            viewportHeightDp = 1080f,
            systemDensity = 2f,
            systemFontScale = 1f,
            detectedLinuxHiDpiFactor = 2f,
            autoUiScale = true
        )
        assertEquals(100, alreadyScaled4k.effectivePercent)
        assertEquals(2f, alreadyScaled4k.effectiveDensity)

        // 5. Manual Desktop override (175% UI, 110% font)
        val manualDesktop = page.kelp.ui.UiScaleCalculator.computeDesktopScale(
            viewportWidthDp = 3840f,
            viewportHeightDp = 2160f,
            systemDensity = 1f,
            systemFontScale = 1f,
            autoUiScale = false,
            uiScalePercent = 175,
            fontScalePercent = 110
        )
        assertEquals(175, manualDesktop.effectivePercent)
        assertEquals(1.1f, manualDesktop.effectiveFontScale)

        // 6. Standard certified Android TV (960x540 dp at 2.0x or 4.0x) stays untouched (100%)
        val normalTv = page.kelp.ui.UiScaleCalculator.computeAndroidTvScale(
            viewportWidthDp = 960f,
            viewportHeightDp = 540f,
            systemDensity = 4f,
            systemFontScale = 1f,
            autoUiScale = true
        )
        assertEquals(100, normalTv.effectivePercent)
        assertEquals(960, normalTv.logicalWidthDp)

        // 7. Misconfigured Android TV box reporting density=1.0 on 1080p -> normalized back to 960x540 dp
        val brokenBoxTv = page.kelp.ui.UiScaleCalculator.computeAndroidTvScale(
            viewportWidthDp = 1920f,
            viewportHeightDp = 1080f,
            systemDensity = 1f,
            systemFontScale = 1f,
            autoUiScale = true
        )
        assertEquals(200, brokenBoxTv.effectivePercent)
        assertEquals(960, brokenBoxTv.logicalWidthDp)
        assertEquals(540, brokenBoxTv.logicalHeightDp)
    }

    @Test
    fun testIntroAndOutroAlignmentForPalFpsMissingRecapAndOutOfBounds() {
        // 1. Classic PAL 25 fps speedup of a 23.976 fps episode (e.g. cold open + 8s intro at 332..340s, outro 2572..2600s)
        //    In a 25 fps stream (2493.5s total), raw timestamps would show Skip Intro AFTER the intro ends
        //    and push Outro past EOF so Up Next never appears until playback completes.
        val rawNtscSegments = listOf(
            VideoChapter("Intro", 332.0, 340.0, referenceDurationSeconds = 2600.0),
            VideoChapter("Outro", 2572.0, 2600.0, referenceDurationSeconds = 2600.0)
        )
        val palAligned = ChapterDetector.resolveEffectiveChapters(
            onlineChapters = rawNtscSegments,
            containerChapters = emptyList(),
            totalDurationSeconds = 2493.5,
            videoFrameRate = 25.0f
        )
        val palIntro = ChapterDetector.findActiveIntroChapter(palAligned, 320.0, isTvEpisode = true)
        assertNotNull(palIntro, "Skip Intro must be active during the 25 fps intro (~318.4..326.1s)")
        assertTrue(palIntro.startSeconds in 317.5..319.5)
        assertTrue((palIntro.endSeconds ?: 0.0) in 325.5..326.8)
        // Must NOT trigger after the real intro ended at the unscaled 334s mark
        assertNull(ChapterDetector.findActiveIntroChapter(palAligned, 334.0, isTvEpisode = true))

        val palOutroStart = ChapterDetector.findOutroStartSeconds(palAligned, 2493.5, isTvEpisode = true)
        assertNotNull(palOutroStart)
        assertTrue(palOutroStart in 2465.5..2468.0, "Expected PAL outro ~2466.7s, got $palOutroStart")

        // 2. Same PAL 25 fps case when container did NOT report videoFrameRate (0f) — tight ratio check still catches 0.959x
        val unknownFpsPal = ChapterDetector.resolveEffectiveChapters(
            onlineChapters = rawNtscSegments,
            containerChapters = emptyList(),
            totalDurationSeconds = 2493.5,
            videoFrameRate = 0f
        )
        assertNotNull(ChapterDetector.findActiveIntroChapter(unknownFpsPal, 320.0, isTvEpisode = true))
        val unknownFpsOutro = ChapterDetector.findOutroStartSeconds(unknownFpsPal, 2493.5, isTvEpisode = true)
        assertNotNull(unknownFpsOutro)
        assertTrue(unknownFpsOutro in 2465.5..2468.0)

        // 3. Native 25 fps UK/European show matching 25 fps DB MUST NOT be scaled down!
        val native25Segments = listOf(
            VideoChapter("Intro", 124.0, 158.0, referenceDurationSeconds = 5267.0),
            VideoChapter("Outro", 5245.0, 5267.0, referenceDurationSeconds = 5267.0)
        )
        val native25Resolved = ChapterDetector.resolveEffectiveChapters(
            onlineChapters = native25Segments,
            containerChapters = emptyList(),
            totalDurationSeconds = 5268.0,
            videoFrameRate = 25.0f
        )
        val native25Intro = ChapterDetector.findActiveIntroChapter(native25Resolved, 130.0, isTvEpisode = true)
        assertNotNull(native25Intro)
        assertEquals(124.0, native25Intro.startSeconds)
        assertEquals(5245.0, ChapterDetector.findOutroStartSeconds(native25Resolved, 5268.0, isTvEpisode = true))

        // 4. Reverse case: 23.976 fps stream against a 25 fps DB entry -> scaled up by ~1.0427x
        val ntscFromPalResolved = ChapterDetector.resolveEffectiveChapters(
            onlineChapters = native25Segments,
            containerChapters = emptyList(),
            totalDurationSeconds = 5492.0,
            videoFrameRate = 23.976f
        )
        val ntscOutro = ChapterDetector.findOutroStartSeconds(ntscFromPalResolved, 5492.0, isTvEpisode = true)
        assertNotNull(ntscOutro)
        assertTrue(ntscOutro in 5467.0..5471.0, "Expected NTSC-scaled outro ~5469s, got $ntscOutro")

        // 5. Missing opening recap at same FPS (23.976 fps stream without the 50s "Previously on...")
        val recapSegments = listOf(
            VideoChapter("Recap", 0.0, 50.0, referenceDurationSeconds = 2582.0),
            VideoChapter("Intro", 296.0, 304.0, referenceDurationSeconds = 2582.0),
            VideoChapter("Outro", 2555.0, 2582.0, referenceDurationSeconds = 2582.0)
        )
        val noRecapResolved = ChapterDetector.resolveEffectiveChapters(
            onlineChapters = recapSegments,
            containerChapters = emptyList(),
            totalDurationSeconds = 2532.0,
            videoFrameRate = 23.976f
        )
        assertNull(ChapterDetector.findActiveIntroChapter(noRecapResolved, 10.0, isTvEpisode = true))
        val shiftedIntro = ChapterDetector.findActiveIntroChapter(noRecapResolved, 248.0, isTvEpisode = true)
        assertNotNull(shiftedIntro)
        assertEquals(246.0, shiftedIntro.startSeconds)
        assertEquals(2505.0, ChapterDetector.findOutroStartSeconds(noRecapResolved, 2532.0, isTvEpisode = true))

        // 6. Combined missing opening recap + PAL 25 fps speedup
        val noRecapPalResolved = ChapterDetector.resolveEffectiveChapters(
            onlineChapters = recapSegments,
            containerChapters = emptyList(),
            totalDurationSeconds = 2428.3,
            videoFrameRate = 25.0f
        )
        assertNull(ChapterDetector.findActiveIntroChapter(noRecapPalResolved, 10.0, isTvEpisode = true))
        val noRecapPalIntro = ChapterDetector.findActiveIntroChapter(noRecapPalResolved, 238.0, isTvEpisode = true)
        assertNotNull(noRecapPalIntro)
        assertTrue(noRecapPalIntro.startSeconds in 235.0..237.0)
        val noRecapPalOutro = ChapterDetector.findOutroStartSeconds(noRecapPalResolved, 2428.3, isTvEpisode = true)
        assertNotNull(noRecapPalOutro)
        assertTrue(noRecapPalOutro in 2401.0..2404.0)

        // 7. Out-of-bounds Outro on shorter same-FPS cut MUST anchor before EOF (never wait until video completes)
        val shorterCutResolved = ChapterDetector.resolveEffectiveChapters(
            onlineChapters = rawNtscSegments,
            containerChapters = emptyList(),
            totalDurationSeconds = 2550.0,
            videoFrameRate = 23.976f
        )
        val anchoredOutro = ChapterDetector.findOutroStartSeconds(shorterCutResolved, 2550.0, isTvEpisode = true)
        assertNotNull(anchoredOutro)
        assertEquals(2522.0, anchoredOutro)

        // 8. Even if raw findOutroStartSeconds is called directly with out-of-bounds outro, never return >= duration - 3s
        val directFallbackOutro = ChapterDetector.findOutroStartSeconds(
            chapters = listOf(VideoChapter("Outro", 2572.0, null)),
            totalDurationSeconds = 2493.5,
            isTvEpisode = true
        )
        assertNotNull(directFallbackOutro)
        assertTrue(directFallbackOutro < 2490.0, "Outro start must always precede EOF, got $directFallbackOutro")

        // 9. Named MKV container Intro/Outro takes precedence over drifted online segments, and unnamed cold-open
        //    Chapter 01 MUST NOT falsely trigger Skip Intro when an explicit Intro exists!
        val mkvNamedChapters = listOf(
            VideoChapter("Cold Open", 0.0, 210.0),
            VideoChapter("Intro", 210.0, 225.0),
            VideoChapter("Act 1", 225.0, 2460.0),
            VideoChapter("End Credits", 2460.0, 2493.0)
        )
        val mergedWithNamedMkv = ChapterDetector.resolveEffectiveChapters(
            onlineChapters = rawNtscSegments,
            containerChapters = mkvNamedChapters,
            totalDurationSeconds = 2493.0,
            videoFrameRate = 23.976f
        )
        assertNull(ChapterDetector.findActiveIntroChapter(mergedWithNamedMkv, 60.0, isTvEpisode = true))
        val mkvIntro = ChapterDetector.findActiveIntroChapter(mergedWithNamedMkv, 215.0, isTvEpisode = true)
        assertNotNull(mkvIntro)
        assertEquals(210.0, mkvIntro.startSeconds)
        assertEquals(2460.0, ChapterDetector.findOutroStartSeconds(mergedWithNamedMkv, 2493.0, isTvEpisode = true))

        val unnamedMkvWithOnlineIntro = ChapterDetector.resolveEffectiveChapters(
            onlineChapters = listOf(VideoChapter("Intro", 318.0, 326.0)),
            containerChapters = listOf(
                VideoChapter("Chapter 01", 0.0, 180.0),
                VideoChapter("Chapter 02", 180.0, 2500.0)
            ),
            totalDurationSeconds = 2500.0,
            videoFrameRate = 23.976f
        )
        assertNull(
            ChapterDetector.findActiveIntroChapter(unnamedMkvWithOnlineIntro, 45.0, isTvEpisode = true),
            "Unnamed Chapter 01 cold open must not trigger Skip Intro when explicit Intro exists"
        )
        assertNotNull(ChapterDetector.findActiveIntroChapter(unnamedMkvWithOnlineIntro, 320.0, isTvEpisode = true))

        // 10. TheIntroDB v4 JSON parsing (group_duration_ms, start_ms: null, end_ms: null, arrays) + deduplication
        val theIntroDbV4Json = """
            {
              "kind": "media",
              "tvdb_id": 82459,
              "type": "tv",
              "group_duration_ms": 2600000,
              "recap": [{"start_ms": null, "end_ms": 45000}],
              "intro": [{"start_ms": 332000, "end_ms": 340000}],
              "credits": [{"start_ms": 2572000, "end_ms": null}]
            }
        """.trimIndent()
        val parsedV4 = IntroSkipClient.parseSegmentsJson(theIntroDbV4Json)
        assertEquals(3, parsedV4.size)
        assertEquals(0.0, parsedV4[0].startSeconds)
        assertEquals(45.0, parsedV4[0].endSeconds)
        assertEquals(2600.0, parsedV4[0].referenceDurationSeconds)
        assertEquals(332.0, parsedV4[1].startSeconds)
        assertEquals(340.0, parsedV4[1].endSeconds)
        assertEquals(2572.0, parsedV4[2].startSeconds)
        assertNull(parsedV4[2].endSeconds)

        // Deduplicating overlapping segments from TheIntroDB v4 + IntroDB preserves single Intro/Outro and enriches endSeconds
        val introDbJson = """
            {
              "intro": {"start_sec": 333, "end_sec": 341, "start_ms": 333000, "end_ms": 341000},
              "outro": {"start_sec": 2573, "end_sec": 2600, "start_ms": 2573000, "end_ms": 2600000}
            }
        """.trimIndent()
        val deduped = IntroSkipClient.deduplicateOnlineSegments(parsedV4 + IntroSkipClient.parseSegmentsJson(introDbJson))
        assertEquals(3, deduped.size)
        val mergedOutro = deduped.first { ChapterDetector.isOutroTitle(it.title) }
        assertEquals(2572.0, mergedOutro.startSeconds)
        assertEquals(2600.0, mergedOutro.endSeconds)
    }
}
