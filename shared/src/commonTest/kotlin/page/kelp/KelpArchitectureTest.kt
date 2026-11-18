package page.kelp

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import page.kelp.core.addon.AddonProtocolType
import page.kelp.core.addon.AddonRegistryManager
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.addon.StreamResolveRequest
import page.kelp.core.addon.StremioAddonClient
import page.kelp.core.addon.WebDavMediaSourceResolver
import page.kelp.core.model.AppProfile
import page.kelp.core.model.M3uParser
import page.kelp.core.model.MediaType
import page.kelp.core.model.WatchedStatus
import page.kelp.core.model.WatchedType
import page.kelp.core.model.XmlTvParser
import page.kelp.core.model.XtreamCodesParser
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
}
