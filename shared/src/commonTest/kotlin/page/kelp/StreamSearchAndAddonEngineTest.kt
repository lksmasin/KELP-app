package page.kelp

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import page.kelp.core.addon.AddonManifest
import page.kelp.core.addon.AddonProtocolType
import page.kelp.core.addon.AddonRegistryManager
import page.kelp.core.addon.DeclarativeAddonDefinition
import page.kelp.core.addon.DeclarativeJsonAddonResolver
import page.kelp.core.addon.InstalledAddonEntry
import page.kelp.core.addon.RawStreamCandidate
import page.kelp.core.addon.StreamResolveRequest
import page.kelp.core.addon.StremioAddonClient
import page.kelp.core.model.HdrFilterMode
import page.kelp.core.model.MediaType
import page.kelp.core.model.StreamFilterPreferences
import page.kelp.core.network.TmdbApiClient
import page.kelp.core.search.MediaTagParser
import page.kelp.core.search.ParallelStreamSearchOrchestrator
import page.kelp.core.search.QueryNormalizer
import page.kelp.core.search.StreamProcessor
import page.kelp.core.search.StreamQuickFilter
import page.kelp.core.search.StreamSourceTier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreamSearchAndAddonEngineTest {

    @Test
    fun testInterleavedQueryNormalizerAndTextQuerySelection() {
        val moviePlan = QueryNormalizer.buildMovieSearchPlan(
            title = "Duna: Část druhá",
            year = "2024",
            originalTitle = "Dune: Part Two",
            aliases = listOf("Duna 2"),
            includeLanguageHints = listOf("CZ")
        )

        // Sequel equivalences automatically discovered without user needing manual aliases
        assertTrue(moviePlan.candidateTitles.any { it.equals("Dune 2", ignoreCase = true) })
        assertTrue(moviePlan.candidateTitles.any { it.equals("Duna 2", ignoreCase = true) })

        // Selected queries for a text-search addon with budget=6 must cover BOTH original & localized
        // clean queries without wasting slots on compressed colon-noise strings
        val selected = QueryNormalizer.selectTextSearchQueries(
            rawQueries = moviePlan.priorityQueries,
            fallbackTitle = "Duna: Část druhá",
            maxQueries = 6
        )
        assertTrue(selected.size <= 6)
        assertTrue(selected.none { it.contains(':') || it.contains('.') })
        assertTrue(selected.any { it.equals("Dune Part Two 2024", ignoreCase = true) })
        assertTrue(selected.any { it.equals("Duna Část druhá 2024", ignoreCase = true) || it.equals("Duna Cast druha 2024", ignoreCase = true) })

        // preferAscii collapses diacritic variants cleanly
        val asciiSelected = QueryNormalizer.selectTextSearchQueries(
            rawQueries = moviePlan.priorityQueries,
            fallbackTitle = "Duna: Část druhá",
            maxQueries = 6,
            preferAscii = true
        )
        assertTrue(asciiSelected.all { QueryNormalizer.stripDiacritics(it) == it })

        // Compound hyphenated title generates collapsed equivalent
        val spiderPlan = QueryNormalizer.buildMovieSearchPlan(
            title = "Spider-Man: Bez domova",
            year = "2021",
            originalTitle = "Spider-Man: No Way Home"
        )
        assertTrue(spiderPlan.candidateTitles.any { it.contains("Spiderman", ignoreCase = true) })

        // Non-sequel movie MUST NOT invent sequel numbers
        val dune1Plan = QueryNormalizer.buildMovieSearchPlan(
            title = "Duna",
            year = "2021",
            originalTitle = "Dune"
        )
        assertFalse(dune1Plan.candidateTitles.any { it.contains("2") })

        // Episode plan interleaves original & localized SxxEyy queries first
        val epPlan = QueryNormalizer.buildEpisodeSearchPlan(
            showTitle = "Perníkový táta",
            seasonNumber = 1,
            episodeNumber = 5,
            originalShowTitle = "Breaking Bad"
        )
        val epSelected = QueryNormalizer.selectTextSearchQueries(
            rawQueries = epPlan.priorityQueries,
            fallbackTitle = "Perníkový táta",
            maxQueries = 4
        )
        assertTrue(epSelected.any { it.contains("Breaking Bad S01E05") })
        assertTrue(epSelected.any { it.contains("Perníkový táta S01E05") || it.contains("Pernikovy tata S01E05") })
    }

    @Test
    fun testMediaTagParserCzechSlovakCompoundsAndMultiSubsFix() {
        // Regression fix: "CZ+SK titulky" MUST NOT leak bare "CZ" into audioLanguages!
        val czSkSubs = MediaTagParser.parse("Oppenheimer.2023.1080p.WEB-DL.EN.CZ.SK.titulky.mkv")
        assertFalse(czSkSubs.hasCzAudio, "CZ subtitles must not be misclassified as CZ audio dub")
        assertFalse(czSkSubs.hasSkAudio, "SK subtitles must not be misclassified as SK audio dub")
        assertTrue(czSkSubs.hasCzSubtitles)
        assertTrue(czSkSubs.hasSkSubtitles)
        assertTrue("EN" in czSkSubs.audioLanguages)
        assertFalse(StreamQuickFilter.CZ_DUB.matches(czSkSubs))
        assertTrue(StreamQuickFilter.CZ_SK.matches(czSkSubs))

        val czSkSlashSubs = MediaTagParser.parse("Dune.2021.2160p.WEB-DL.CZ/SK.tit.mkv")
        assertFalse(czSkSlashSubs.hasCzAudio)
        assertTrue(czSkSlashSubs.hasCzSubtitles)
        assertTrue(czSkSlashSubs.hasSkSubtitles)

        // Negated subtitle phrase must not be detected as subtitles
        val noSubs = MediaTagParser.parse("Film.2022.1080p.EN.bez.titulky.mkv")
        assertFalse(noSubs.hasCzSubtitles)
        assertEquals("EN", noSubs.language)

        // Compound audio tokens (CZSK, CZEN, MULTICZ)
        val czSkCompound = MediaTagParser.parse("Matrix.1999.1080p.BluRay.x.265.CZSK.DDP5 1.mkv")
        assertTrue(czSkCompound.hasCzAudio)
        assertTrue(czSkCompound.hasSkAudio)
        assertEquals("HEVC", czSkCompound.videoCodec)
        assertEquals("DD+", czSkCompound.audioCodec)
        assertEquals("5.1", czSkCompound.audioChannels)

        val czEnCompound = MediaTagParser.parse("Interstellar.2014.3840x1600.Open.Matte.CZEN.mkv")
        assertEquals("2160p", czEnCompound.resolution)
        assertTrue(czEnCompound.hasCzAudio)
        assertTrue("EN" in czEnCompound.audioLanguages)
        assertTrue("Open Matte" in czEnCompound.editions)

        val multiCz = MediaTagParser.parse("Inception.2010.HD1080p.MULTICZ.LPCM.mkv")
        assertEquals("1080p", multiCz.resolution)
        assertTrue(multiCz.hasCzAudio)
        assertTrue(multiCz.isMultiLanguage)
        assertEquals("LPCM", multiCz.audioCodec)
    }

    @Test
    fun testStreamProcessorExtensionlessReleasesYearInTitleExtrasAndScoringBalance() {
        // 1. Extensionless dotted release names ending in codec/language/group MUST NOT be rejected
        assertFalse(StreamProcessor.hasExplicitNonVideoExtension("dune.2021.1080p.web-dl.ddp5.1.x265"))
        assertFalse(StreamProcessor.hasExplicitNonVideoExtension("dune.2021.1080p.web-dl.hevc"))
        assertFalse(StreamProcessor.hasExplicitNonVideoExtension("dune.2021.1080p.cz"))
        assertFalse(StreamProcessor.hasExplicitNonVideoExtension("dune.2021.1080p.web-dl.aac"))
        assertTrue(StreamProcessor.hasExplicitNonVideoExtension("dune.2021.soundtrack.mp3"))
        assertTrue(StreamProcessor.hasExplicitNonVideoExtension("dune.2021.subtitles.srt"))
        assertTrue(StreamProcessor.hasExplicitNonVideoExtension("dune.2021.archive.r01"))
        assertTrue(StreamProcessor.hasExplicitNonVideoExtension("track01.aac"))

        // 2. Movies with years IN THEIR TITLE (Blade Runner 2049 [2017], 1917 [2019], 2001 [1968])
        val br2049 = setOf("Blade Runner 2049")
        assertTrue(StreamProcessor.matchMovieStrict("Blade.Runner.2049.1080p.BluRay.CZ.mkv", br2049, "2017") > 0)
        assertEquals(5, StreamProcessor.matchMovieStrict("Blade.Runner.2049.2017.2160p.HDR.CZ.mkv", br2049, "2017"))
        assertEquals(0, StreamProcessor.matchMovieStrict("Blade.Runner.1982.1080p.BluRay.CZ.mkv", br2049, "2017"))

        val m1917 = setOf("1917")
        assertTrue(StreamProcessor.matchMovieStrict("1917.1080p.WEB-DL.CZ.mkv", m1917, "2019") > 0)
        assertEquals(5, StreamProcessor.matchMovieStrict("1917.2019.2160p.BluRay.CZ.mkv", m1917, "2019"))

        // 3. Leading bracketed tags & year-less Czech uploads with trailing uploader names
        val duneCandidates = setOf("Duna", "Dune")
        assertTrue(StreamProcessor.matchMovieStrict("[CZ] Duna 2021 1080p WEB-DL.mkv", duneCandidates, "2021") == 5)
        assertTrue(StreamProcessor.matchMovieStrict("Duna CZ dabing x265 - UploaderXY.mkv", duneCandidates, "2021") > 0)

        // 4. Sequel matching with bilingual title + numeral alias
        val dune2Plan = QueryNormalizer.buildMovieSearchPlan("Duna: Část druhá", "2024", "Dune: Part Two")
        assertEquals(
            5,
            StreamProcessor.matchMovieStrict(
                "Duna 2 - Dune Part Two (2024) 2160p WEB-DL CZ.mkv",
                dune2Plan.candidateTitles,
                "2024"
            )
        )
        assertEquals(
            0,
            StreamProcessor.matchMovieStrict(
                "Dune 3 Messiah (2024) 1080p.mkv",
                dune2Plan.candidateTitles,
                "2024"
            )
        )

        // 5. Reject trailers, samples, soundtracks, tiny files, protected files, and heavily downvoted spam
        val candidatesWithJunk = listOf(
            RawStreamCandidate("Dune.2021.1080p.Official.Trailer.mp4", 45_000_000L, identifierOrUrl = "id:trailer", sourceId = "a1"),
            RawStreamCandidate("Dune.2021.1080p.Sample.mkv", 35_000_000L, identifierOrUrl = "id:sample", sourceId = "a1"),
            RawStreamCandidate("Dune.2021.1080p.WEB-DL.CZ.mkv", 8_000_000L, identifierOrUrl = "id:tiny", sourceId = "a1"),
            RawStreamCandidate("Dune.2021.1080p.WEB-DL.CZ.mkv", 4_000_000_000L, identifierOrUrl = "id:locked", sourceId = "a1", isProtected = true),
            RawStreamCandidate("Dune.2021.1080p.WEB-DL.CZ.mkv", 4_100_000_000L, identifierOrUrl = "id:spam", sourceId = "a1", positiveVotes = 0, negativeVotes = 7),
            RawStreamCandidate("Duna.1080p.WEB-DL.HEVC.CZ.mkv", 4_500_000_000L, identifierOrUrl = "id:cz_noyear", sourceId = "a1"),
            RawStreamCandidate("Dune.2021.720p.WEB-DL.EN.x264", 1_800_000_000L, identifierOrUrl = "id:en_720p_year", sourceId = "a1")
        )
        val filtered = StreamProcessor.filterAndScore(
            candidates = candidatesWithJunk,
            mediaType = MediaType.MOVIE,
            candidateTitles = duneCandidates,
            year = "2021",
            preferences = StreamFilterPreferences(preferredAudioLanguages = listOf("CZ", "SK", "EN")),
            runtimeMinutes = 155
        )
        assertEquals(2, filtered.size, "Only the two valid non-junk streams should survive")
        // 1080p CZ (without year in filename) MUST beat 720p EN (with year in filename)!
        assertEquals("a1:id:cz_noyear", filtered[0].id)
        assertEquals("a1:id:en_720p_year", filtered[1].id)
    }

    @Test
    fun testEpisodeMatchingOrdinalsSeason1MiniseriesLeadingTagAndYearGuard() {
        // Czech/Slovak ordinal formats
        assertTrue(StreamProcessor.matchesEpisodeNumbers("Perníkový táta 1. série 5. díl CZ.mkv", 1, 5))
        assertTrue(StreamProcessor.matchesEpisodeNumbers("Pernikovy tata 01. rada - 05. epizoda.mp4", 1, 5))
        assertTrue(StreamProcessor.matchesEpisodeNumbers("Seriál 2. sezóna 3. časť SK.mkv", 2, 3))
        assertFalse(StreamProcessor.matchesEpisodeNumbers("Perníkový táta 1. série 6. díl CZ.mkv", 1, 5))

        // Season-1 miniseries episode-only markers
        assertTrue(StreamProcessor.matchesEpisodeNumbers("Chernobyl E03 1080p CZ.mkv", 1, 3))
        assertTrue(StreamProcessor.matchesEpisodeNumbers("Cernobyl - 03. dil (CZ).mp4", 1, 3))
        assertTrue(StreamProcessor.matchesEpisodeNumbers("Chernobyl Epizoda 3 CZ.mkv", 1, 3))
        // Must NOT match season 2 when searching season 1, nor match E03 when searching season 2
        assertFalse(StreamProcessor.matchesEpisodeNumbers("Chernobyl S02E03 1080p.mkv", 1, 3))
        assertFalse(StreamProcessor.matchesEpisodeNumbers("Chernobyl E03 1080p.mkv", 2, 3))
        assertFalse(StreamProcessor.matchesEpisodeNumbers("Chernobyl E01-E05 Complete.mkv", 1, 3))

        // Leading SxxEyy before show title works while anonymous "S01E01 - Pilot.mkv" stays rejected
        assertTrue(StreamProcessor.checkEpisodeTitleMatchesAny("S01E01 - Breaking Bad 1080p CZ.mkv", setOf("Breaking Bad")))
        assertFalse(StreamProcessor.checkEpisodeTitleMatchesAny("S01E01 - Pilot.mkv", setOf("Breaking Bad")))

        // Series premiere year guard: 1990 show must be rejected when searching 2014 remake,
        // while 2018 episode air year is allowed
        val flashCandidates = listOf(
            RawStreamCandidate("The.Flash.1990.S01E01.1080p.mkv", 1_500_000_000L, identifierOrUrl = "id:old", sourceId = "a1"),
            RawStreamCandidate("The.Flash.2014.S01E01.1080p.CZ.mkv", 1_500_000_000L, identifierOrUrl = "id:2014", sourceId = "a1"),
            RawStreamCandidate("The.Flash.S01E01.2015.1080p.CZ.mkv", 1_400_000_000L, identifierOrUrl = "id:2015", sourceId = "a1")
        )
        val flashResults = StreamProcessor.filterAndScore(
            candidates = flashCandidates,
            mediaType = MediaType.SERIES,
            candidateTitles = setOf("The Flash", "Flash"),
            year = "2014",
            seasonNumber = 1,
            episodeNumber = 1
        )
        assertEquals(2, flashResults.size)
        assertTrue(flashResults.none { it.title.contains("1990") })
    }

    @Test
    fun testDeclarativeEngineV2XmlSelfClosingSessionReloginPaginationHtmlAndValidation() = runTest {
        // 1. Self-closing XML tag regression check (<password/> must NOT swallow later </password>)
        val trickyXml = """
            <response>
              <file>
                <ident>f_open</ident>
                <name>Duna.2021.1080p.WEB-DL.CZ.mkv</name>
                <size>4.2 GB</size>
                <password/>
                <positive_votes>9</positive_votes>
                <negative_votes>0</negative_votes>
              </file>
              <file>
                <ident>f_locked</ident>
                <name>Duna.2021.2160p.WEB-DL.CZ.mkv</name>
                <size>14500000000</size>
                <password>1</password>
                <positive_votes>0</positive_votes>
                <negative_votes>0</negative_votes>
              </file>
            </response>
        """.trimIndent()
        val blocks = DeclarativeJsonAddonResolver.extractXmlListBlocks(trickyXml, "response/file")
        assertEquals(2, blocks.size)
        assertEquals("", DeclarativeJsonAddonResolver.extractXmlValue(blocks[0].second, "password"))
        assertEquals("1", DeclarativeJsonAddonResolver.extractXmlValue(blocks[1].second, "password"))
        assertEquals(4_509_715_661L, DeclarativeJsonAddonResolver.parseSizeBytes("4.2 GB"))
        assertEquals(14_500_000_000L, DeclarativeJsonAddonResolver.parseSizeBytes("14 500 000 000"))

        // 2. End-to-end declarative v2 addon: session expiry during search triggers automatic re-login + retry,
        // pagination stops cleanly, excludeWhen filters locked files, and chained template filters work
        var loginCalls = 0
        var searchCalls = 0
        val v2AddonJson = """
            {
              "manifest": {
                "id": "org.example.v2.xml",
                "name": "Example V2 XML Index",
                "version": "2.0.0",
                "schemaVersion": 2
              },
              "auth": {
                "type": "credentials",
                "tokenVariable": "session_tok",
                "expiredPattern": "<status>EXPIRED</status>",
                "fields": [
                  {"key": "username", "label": "User", "required": true},
                  {"key": "password", "label": "Pass", "isSecret": true, "required": true}
                ],
                "login": [
                  {"action": "sha256", "input": "{{username}}:{{password}}", "output": "sig"},
                  {"action": "http", "method": "POST", "url": "https://api.example.org/auth", "body": "sig={{sig}}", "responseType": "xml", "outputs": {"session_tok": "token"}}
                ]
              },
              "search": {
                "maxQueries": 2,
                "maxPages": 2,
                "pageSize": 2,
                "preferAscii": true,
                "steps": [
                  {
                    "action": "http",
                    "method": "GET",
                    "url": "https://api.example.org/search?q={{query|trim|ascii|urlencode}}&offset={{offset}}&limit={{limit}}&tok={{session_tok}}",
                    "responseType": "xml",
                    "listElement": "response/file",
                    "itemMapping": {
                      "link": "ident",
                      "title": "name",
                      "size": "size",
                      "password": "password",
                      "positiveVotes": "positive_votes",
                      "negativeVotes": "negative_votes"
                    },
                    "excludeWhen": {
                      "password": "1"
                    }
                  }
                ]
              },
              "streamUrl": {
                "result": "https://cdn.example.org/stream/{{identifier}}"
              }
            }
        """.trimIndent()

        val mockHttp = HttpClient(MockEngine) {
            engine {
                dispatcher = Dispatchers.Unconfined
                addHandler { req ->
                    val path = req.url.encodedPath
                    when {
                        path.endsWith("/auth") -> {
                            loginCalls++
                            val tok = if (loginCalls == 1) "stale_tok" else "fresh_tok"
                            respond("<response><token>$tok</token></response>", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Text.Xml.toString()))
                        }
                        path.endsWith("/search") -> {
                            searchCalls++
                            val tok = req.url.parameters["tok"]
                            val offset = req.url.parameters["offset"]?.toIntOrNull() ?: 0
                            if (tok == "stale_tok") {
                                respond("<response><status>EXPIRED</status></response>", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Text.Xml.toString()))
                            } else if (offset == 0) {
                                respond(trickyXml, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Text.Xml.toString()))
                            } else {
                                respond(
                                    """
                                        <response>
                                          <file>
                                            <ident>f_page2</ident>
                                            <name>Duna.2021.2160p.UHD.WEB-DL.HEVC.HDR.CZ.mkv</name>
                                            <size>14.5 GB</size>
                                            <password/>
                                          </file>
                                        </response>
                                    """.trimIndent(),
                                    HttpStatusCode.OK,
                                    headersOf(HttpHeaders.ContentType, ContentType.Text.Xml.toString())
                                )
                            }
                        }
                        else -> respond("", HttpStatusCode.NotFound)
                    }
                }
            }
        }

        val registry = AddonRegistryManager(httpClient = mockHttp)
        val installed = registry.installDeclarativeJsonAddon(
            rawDefinitionJson = v2AddonJson,
            credentials = mapOf("username" to "demo", "password" to "pass")
        )
        assertTrue(installed.isAuthenticated)
        assertEquals(1, loginCalls)

        val resolver = registry.getResolverById(installed.manifest.id) as DeclarativeJsonAddonResolver
        val found = resolver.resolveStreams(
            request = StreamResolveRequest(MediaType.MOVIE, title = "Duna", originalTitle = "Dune", year = "2021"),
            normalizedQueries = listOf("Duna 2021")
        )
        // Must have re-authenticated on expired XML response, skipped password=1 item, and paginated to page 2
        assertEquals(2, loginCalls)
        assertTrue(searchCalls >= 3)
        assertEquals(2, found.size)
        assertTrue(found.none { it.identifierOrUrl.contains("f_locked") })
        // Direct URL without streamUrl.steps resolves via streamUrl.result template cleanly
        assertEquals("https://cdn.example.org/stream/f_page2", found.first().directUrl)
        assertEquals("https://cdn.example.org/stream/f_page2", resolver.resolvePlayableUrl(found.first().identifierOrUrl))

        // 3. HTML regex list extraction (`listPattern`) + relative URL resolution
        val htmlAddonJson = """
            {
              "manifest": {
                "id": "org.example.html.index",
                "name": "Example HTML Directory",
                "version": "2.0.0",
                "schemaVersion": 2
              },
              "search": {
                "steps": [
                  {
                    "action": "http",
                    "method": "GET",
                    "url": "https://files.example.org/browse/?q={{query|urlencode}}",
                    "responseType": "html",
                    "listPattern": "<a href=\"([^\"]+\\.mkv)\">([^<]+)</a>\\s*<span>([^<]+)</span>",
                    "itemMapping": {
                      "link": "1",
                      "title": "2",
                      "size": "3"
                    }
                  }
                ]
              }
            }
        """.trimIndent()
        val htmlHttp = HttpClient(MockEngine) {
            engine {
                dispatcher = Dispatchers.Unconfined
                addHandler {
                    respond(
                        content = """<html><body><a href="/media/Matrix.1999.1080p.CZ.mkv">Matrix.1999.1080p.CZ.mkv</a> <span>5.4 GB</span></body></html>""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString())
                    )
                }
            }
        }
        val htmlDef = StremioAddonClient.DefaultStremioJson.decodeFromString<DeclarativeAddonDefinition>(htmlAddonJson)
        val htmlResolver = DeclarativeJsonAddonResolver(htmlHttp, htmlDef)
        val htmlItems = htmlResolver.searchByQuery("Matrix 1999")
        assertEquals(1, htmlItems.size)
        assertEquals("https://files.example.org/media/Matrix.1999.1080p.CZ.mkv", htmlItems.first().directUrl)
        assertTrue(htmlItems.first().sizeBytes > 5_000_000_000L)

        // 4. Validation catches hard structural errors before installation, while unknown actions stay v1-compatible no-ops
        val invalidAddonJson = """
            {
              "manifest": { "id": "", "name": "Broken" },
              "search": {
                "steps": [
                  { "action": "http", "url": "" },
                  { "action": "regex", "pattern": "[unclosed" }
                ]
              }
            }
        """.trimIndent()
        assertFailsWith<IllegalArgumentException> {
            registry.installDeclarativeJsonAddon(invalidAddonJson)
        }

        val forwardCompatV1Json = """
            {
              "manifest": { "id": "org.example.v1.compat", "name": "V1 Forward Compat" },
              "search": {
                "steps": [
                  { "action": "future_custom_op", "value": "noop" },
                  {
                    "action": "http",
                    "method": "GET",
                    "url": "https://api.example.org/search?q={{query|urlencode}}&tok=fresh_tok&offset=0",
                    "responseType": "xml",
                    "listElement": "response/file",
                    "itemMapping": { "link": "ident", "title": "name", "size": "size" }
                  }
                ]
              }
            }
        """.trimIndent()
        val forwardCompatDef = StremioAddonClient.DefaultStremioJson.decodeFromString<DeclarativeAddonDefinition>(forwardCompatV1Json)
        assertTrue(DeclarativeJsonAddonResolver.validateDefinition(forwardCompatDef).isEmpty())
        assertEquals(1, DeclarativeJsonAddonResolver.lintDefinition(forwardCompatDef).size)
        val installedCompat = registry.installDeclarativeJsonAddon(forwardCompatV1Json)
        assertEquals("org.example.v1.compat", installedCompat.manifest.id)
    }

    @Test
    fun testAdaptiveFallbackFindsYearlessCzechStreamsAndRawFileSearchSupportsEpisodes() = runTest {
        val adaptiveAddonJson = """
            {
              "manifest": {
                "id": "org.example.adaptive",
                "name": "Example Adaptive Index",
                "version": "2.0.0"
              },
              "search": {
                "steps": [
                  {
                    "action": "http",
                    "method": "GET",
                    "url": "https://api.example.org/search?q={{query|urlencode}}",
                    "responseType": "json",
                    "listElement": "items",
                    "itemMapping": {
                      "link": "id",
                      "title": "filename||name",
                      "size": "size"
                    }
                  }
                ]
              },
              "streamUrl": {
                "result": "https://cdn.example.org/dl/{{identifier}}"
              }
            }
        """.trimIndent()

        val mockHttp = HttpClient(MockEngine) {
            engine {
                dispatcher = Dispatchers.Unconfined
                addHandler { req ->
                    val q = req.url.parameters["q"].orEmpty()
                    val jsonBody = when {
                        q.contains("2021") -> """
                            {
                              "items": [
                                {"id": "en_720", "name": "Dune.2021.720p.WEB-DL.EN.mkv", "size": 1800000000}
                              ]
                            }
                        """.trimIndent()
                        q.contains("S01E01", ignoreCase = true) -> """
                            {
                              "items": [
                                {"id": "bb_s01e01", "filename": "Breaking.Bad.S01E01.1080p.WEB-DL.CZ.mkv", "size": 1600000000}
                              ]
                            }
                        """.trimIndent()
                        else -> """
                            {
                              "items": [
                                {"id": "cz_4k", "filename": "Duna 2160p WEB-DL HEVC DV CZ.mkv", "size": 16500000000},
                                {"id": "cz_1080", "filename": "Duna 1080p BluRay CZ.mkv", "size": 6500000000}
                              ]
                            }
                        """.trimIndent()
                    }
                    respond(jsonBody, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
                }
            }
        }

        val registry = AddonRegistryManager(httpClient = mockHttp)
        registry.installDeclarativeJsonAddon(adaptiveAddonJson)
        val orchestrator = ParallelStreamSearchOrchestrator(addonRegistry = registry)

        // Priority query only returns 1 English 720p hit -> adaptive fallback MUST trigger and find year-less CZ 4K & 1080p!
        val updates = orchestrator.searchStreamsFlow(
            request = StreamResolveRequest(
                mediaType = MediaType.MOVIE,
                title = "Duna",
                originalTitle = "Dune",
                year = "2021",
                runtimeMinutes = 155
            ),
            filterPreferences = StreamFilterPreferences(preferredAudioLanguages = listOf("CZ", "SK", "EN"))
        ).toList()

        val finalUpdate = updates.last()
        assertTrue(finalUpdate.isFinished)
        assertEquals(
            3,
            finalUpdate.streams.size,
            "Expected 3 streams, got ${finalUpdate.streams.size}, failedAddons=${finalUpdate.failedAddons}, updates=${updates.size}, plan=${finalUpdate.searchPlan}"
        )
        // Top stream must be the 4K CZ release discovered via adaptive fallback
        assertTrue(finalUpdate.streams.first().title.contains("2160p"))
        assertTrue(finalUpdate.streams.first().title.contains("CZ"))
        // Intermediate progressive emission should have delivered the priority hit before finishing
        assertTrue(updates.any { !it.isFinished && it.streams.isNotEmpty() })

        // Raw file search mode MUST find TV episodes (`S01E01`) instead of rejecting them as movies!
        val rawUpdates = orchestrator.searchRawFilesFlow(
            query = "Breaking Bad S01E01",
            filterPreferences = StreamFilterPreferences(preferredAudioLanguages = listOf("CZ", "SK", "EN"))
        ).toList()
        val finalRaw = rawUpdates.last()
        assertTrue(finalRaw.isFinished)
        assertEquals(1, finalRaw.streams.size)
        assertNotNull(finalRaw.streams.first().parsedTags)
        assertTrue(finalRaw.streams.first().title.contains("S01E01"))
    }

    @Test
    fun testDeclarativePipelineParallelIfCookiesIdModeItemFilterAndAutoDetect() = runTest {
        val advancedJson = """
            {
              "manifest": {
                "id": "org.example.advanced.v2",
                "name": "Example Advanced Pipeline",
                "version": "2.0.0",
                "schemaVersion": 2
              },
              "auth": {
                "type": "credentials",
                "fields": [
                  {"key": "username", "label": "User", "required": true},
                  {"key": "password", "label": "Pass", "isSecret": true, "required": true}
                ],
                "login": [
                  {
                    "action": "parallel",
                    "steps": [
                      {"action": "base64_encode", "input": "{{username}}", "output": "b64_user"},
                      {"action": "replace", "input": "{{password}}", "pattern": "\\s+", "replacement": "", "output": "clean_pass"}
                    ]
                  },
                  {"action": "base64_decode", "input": "{{b64_user}}", "output": "decoded_user"},
                  {"action": "assert", "variable": "decoded_user", "equals": "{{username}}"},
                  {
                    "action": "http",
                    "method": "POST",
                    "url": "https://api.example.org/session",
                    "body": "u={{decoded_user}}&p={{clean_pass}}",
                    "responseType": "json",
                    "outputs": {"token": "data.token"}
                  }
                ]
              },
              "search": {
                "queryMode": "id",
                "movieSteps": [
                  {
                    "action": "if",
                    "variable": "imdbId",
                    "notEmpty": true,
                    "steps": [
                      {"action": "set", "output": "lookup_key", "value": "{{imdbId}}"}
                    ]
                  },
                  {
                    "action": "http",
                    "method": "GET",
                    "url": "https://api.example.org/by-id/{{lookup_key}}?type={{mediaType}}",
                    "headers": {"Cookie": "{{_cookies}}", "Authorization": "Bearer {{token}}"},
                    "responseType": "json",
                    "listElement": "results[?(@.kind=='video')]",
                    "itemMapping": {
                      "link": "href",
                      "title": "title",
                      "size": "size_label",
                      "extra": "{{lang_tag}} {{quality_tag}}",
                      "lang_tag": "lang",
                      "quality_tag": "quality",
                      "score_num": "rating"
                    },
                    "itemFilter": {
                      "score_num": ">=5",
                      "title": "~2160p|1080p"
                    }
                  }
                ]
              }
            }
        """.trimIndent()

        var seenCookieHeader: String? = null
        val stremioManifest = """
            {
              "id": "org.example.stremio.base",
              "version": "1.0.0",
              "name": "Example Base Stremio",
              "types": ["movie"],
              "resources": ["stream"]
            }
        """.trimIndent()

        val mockHttp = HttpClient(MockEngine) {
            engine {
                dispatcher = Dispatchers.Unconfined
                addHandler { req ->
                    val path = req.url.encodedPath
                    when {
                        path == "/session" -> respond(
                            content = """{"data": {"token": "tok_v2"}}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(
                                HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                                HttpHeaders.SetCookie to listOf("sid=abc123; Path=/; HttpOnly")
                            )
                        )
                        path.startsWith("/by-id/tt1160419") -> {
                            seenCookieHeader = req.headers[HttpHeaders.Cookie]
                            respond(
                                content = """
                                    {
                                      "results": [
                                        {"kind": "video", "href": "/cdn/dune_4k.mkv", "title": "Dune.2021.2160p.WEB-DL.mkv", "size_label": "12.5 GB", "lang": "CZ", "quality": "HDR10", "rating": 9},
                                        {"kind": "video", "href": "/cdn/dune_low.mkv", "title": "Dune.2021.1080p.WEB-DL.mkv", "size_label": "3.2 GB", "lang": "EN", "quality": "SDR", "rating": 2},
                                        {"kind": "audio", "href": "/cdn/dune_ost.mp3", "title": "Dune.2021.1080p.OST.mp3", "size_label": "120 MB", "lang": "EN", "quality": "", "rating": 10}
                                      ]
                                    }
                                """.trimIndent(),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                            )
                        }
                        path == "/base-addon" -> respond("Not Found", HttpStatusCode.NotFound)
                        path == "/base-addon/manifest.json" -> respond(
                            content = stremioManifest,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                        )
                        else -> respond("", HttpStatusCode.NotFound)
                    }
                }
            }
        }

        val registry = AddonRegistryManager(httpClient = mockHttp)

        // 1. Auto-detect raw pasted JSON definition directly
        val installedKelp = registry.installAddonAutoDetectFromUrl(advancedJson)
        assertEquals(AddonProtocolType.DECLARATIVE_JSON, installedKelp.manifest.protocolType)
        assertTrue(registry.authenticateAddon(installedKelp.manifest.id, mapOf("username" to "alice", "password" to "s e c r e t")))

        // 2. Auto-detect Stremio base URL even when root returns HTTP 404 (falls back to /manifest.json)
        val installedStremio = registry.installAddonAutoDetectFromUrl("https://stremio.example.org/base-addon")
        assertEquals(AddonProtocolType.STREMIO_V3, installedStremio.manifest.protocolType)

        // 3. ID-mode search uses movieSteps, filters JSON array & itemFilter, forwards Set-Cookie, and merges extraMetadata
        val resolver = registry.getResolverById(installedKelp.manifest.id) as DeclarativeJsonAddonResolver
        assertTrue(resolver.isIdOnlySearchMode)
        val hits = resolver.resolveStreams(
            request = StreamResolveRequest(MediaType.MOVIE, title = "Duna", originalTitle = "Dune", year = "2021", imdbId = "tt1160419"),
            normalizedQueries = listOf("Dune 2021")
        )
        assertEquals(1, hits.size, "Only the high-rated video item should pass JSON filter + itemFilter")
        assertEquals("https://api.example.org/cdn/dune_4k.mkv", hits.first().directUrl)
        assertTrue(hits.first().extraMetadata.contains("CZ"))
        assertTrue(hits.first().extraMetadata.contains("HDR10"))
        assertEquals("sid=abc123", seenCookieHeader)

        // Verify MediaTagParser picks up the extraMetadata language & HDR tags
        val parsed = MediaTagParser.parse(hits.first().name, hits.first().extraMetadata)
        assertTrue(parsed.hasCzAudio)
        assertTrue(parsed.isHdr)
    }

    @Test
    fun testOrchestratorTimeoutIsolationAndUserFilterPreferences() = runTest {
        val fastAddon = """
            {
              "manifest": { "id": "org.example.fast", "name": "Fast Addon" },
              "search": {
                "steps": [
                  {
                    "action": "http",
                    "method": "GET",
                    "url": "https://fast.example.org/search?q={{query|urlencode}}",
                    "responseType": "json",
                    "listElement": "$",
                    "itemMapping": { "link": "url", "title": "name", "size": "size" }
                  }
                ]
              }
            }
        """.trimIndent()
        val slowAddon = """
            {
              "manifest": { "id": "org.example.slow", "name": "Slow Addon" },
              "search": {
                "steps": [
                  {
                    "action": "http",
                    "method": "GET",
                    "url": "https://slow.example.org/search?q={{query|urlencode}}",
                    "responseType": "json",
                    "listElement": "$",
                    "itemMapping": { "link": "url", "title": "name", "size": "size" }
                  }
                ]
              }
            }
        """.trimIndent()

        val mockHttp = HttpClient(MockEngine) {
            engine {
                dispatcher = Dispatchers.Unconfined
                addHandler { req ->
                    if (req.url.host == "slow.example.org") {
                        delay(5_000L)
                    }
                    respond(
                        content = """
                            [
                              {"url": "https://cdn.example.org/1.mkv", "name": "Dune.2021.1080p.HDCAM.CZ.mkv", "size": 2100000000},
                              {"url": "https://cdn.example.org/2.mkv", "name": "Dune.2021.2160p.WEB-DL.HDR10.CZ.mkv", "size": 15000000000},
                              {"url": "https://cdn.example.org/3.mkv", "name": "Dune.2021.1080p.3D.HSBS.EN.mkv", "size": 8000000000}
                            ]
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    )
                }
            }
        }

        val registry = AddonRegistryManager(httpClient = mockHttp)
        registry.installDeclarativeJsonAddon(fastAddon, priority = 100)
        registry.installDeclarativeJsonAddon(slowAddon, priority = 90)

        val orchestrator = ParallelStreamSearchOrchestrator(
            addonRegistry = registry,
            priorityTimeoutMs = 400L,
            fallbackTimeoutMs = 400L
        )
        val updates = orchestrator.searchStreamsFlow(
            request = StreamResolveRequest(MediaType.MOVIE, title = "Duna", originalTitle = "Dune", year = "2021"),
            filterPreferences = StreamFilterPreferences(
                excludeCam = true,
                exclude3D = true,
                hdrMode = HdrFilterMode.HDR_ONLY,
                requiredLanguages = setOf("CZ")
            )
        ).toList()

        val finalUpdate = updates.last()
        assertTrue(finalUpdate.isFinished)
        assertEquals(2, finalUpdate.completedAddons)
        assertEquals(1, finalUpdate.failedAddons, "Slow addon must time out cleanly without blocking fast addon")
        assertEquals(1, finalUpdate.streams.size, "excludeCam + exclude3D + HDR_ONLY + CZ must keep only the 4K HDR CZ stream")
        assertTrue(finalUpdate.streams.first().title.contains("HDR10"))
    }

    @Test
    fun testStreamProcessorJunkDottedNamesSequelsMultiEpPacksAndTrustedById() {
        // 1. Dotted release names containing ".part.", ".ass.", ".opus.", ".sub." MUST NOT be rejected as junk!
        assertFalse(StreamProcessor.isJunkFile("Dune.Part.Two.2024.1080p.WEB-DL.CZ.mkv"))
        assertFalse(StreamProcessor.isJunkFile("Kick.Ass.2010.1080p.BluRay.mkv"))
        assertFalse(StreamProcessor.isJunkFile("Magnum.Opus.2023.1080p.WEB-DL.mkv"))
        assertFalse(StreamProcessor.isJunkFile("Film.2021.1080p.CZ.sub.mkv"))
        assertTrue(StreamProcessor.isJunkFile("Dune.2021.1080p.mkv.part"))
        assertTrue(StreamProcessor.isJunkFile("Dune.2021.subtitles.ass"))
        assertTrue(StreamProcessor.isJunkFile("Dune.2021.audio.opus"))
        assertTrue(StreamProcessor.isJunkFile("Dune.2021.cz.sub"))

        // 2. Non-sequel vs sequel rejection WITHOUT year (both digits and Roman numerals)
        assertEquals(0, StreamProcessor.matchMovieStrict("Toy.Story.3.CZ.1080p.mkv", setOf("Toy Story"), "1995"))
        assertEquals(0, StreamProcessor.matchMovieStrict("Dune.2.CZ.1080p.mkv", setOf("Dune", "Duna"), "2021"))
        assertEquals(0, StreamProcessor.matchMovieStrict("Rocky.V.CZ.1080p.mkv", setOf("Rocky"), "1976"))
        assertFalse(StreamProcessor.checkEpisodeTitleMatchesAny("Fargo.2.S01E01.1080p.mkv", setOf("Fargo")))
        // Positive: Czech preposition "v" in "Duna v CZ" MUST NOT be mistaken for Roman V!
        assertTrue(StreamProcessor.matchMovieStrict("Duna v CZ 1080p.mkv", setOf("Duna", "Dune"), "2021") > 0)

        // 3. Multi-episode pack guard: 3+ chained episodes rejected, 2-part double episode accepted
        assertFalse(StreamProcessor.matchesEpisodeNumbers("Show.S01E01E02E03.1080p.mkv", 1, 1))
        assertFalse(StreamProcessor.matchesEpisodeNumbers("Show.S01E01E02E03.1080p.mkv", 1, 2))
        assertFalse(StreamProcessor.matchesEpisodeNumbers("Show.S01E01E02E03.1080p.mkv", 1, 3))
        assertTrue(StreamProcessor.matchesEpisodeNumbers("Show.S01E01E02.1080p.mkv", 1, 1))
        assertTrue(StreamProcessor.matchesEpisodeNumbers("Show.S01E01E02.1080p.mkv", 1, 2))
        assertFalse(StreamProcessor.matchesEpisodeNumbers("Show.S01E01E02.1080p.mkv", 1, 3))

        // 4. Per-candidate trustedById bypasses strict filename title match (e.g. hybrid addon ID lookup hits)
        val trustedResults = StreamProcessor.filterAndScore(
            candidates = listOf(
                RawStreamCandidate(
                    name = "2160p.WEB-DL.HEVC.CZ.mkv",
                    sizeBytes = 12_000_000_000L,
                    identifierOrUrl = "id:trusted",
                    sourceId = "hybrid1",
                    trustedById = true
                ),
                RawStreamCandidate(
                    name = "2160p.WEB-DL.HEVC.CZ.mkv",
                    sizeBytes = 12_000_000_000L,
                    identifierOrUrl = "id:untrusted",
                    sourceId = "hybrid1",
                    trustedById = false
                )
            ),
            mediaType = MediaType.MOVIE,
            candidateTitles = setOf("Dune", "Duna"),
            year = "2021"
        )
        assertEquals(1, trustedResults.size)
        assertEquals("hybrid1:id:trusted", trustedResults.first().id)
    }

    @Test
    fun testQueryNormalizerApostrophesRomanRestraintAndStemDiversity() {
        // Apostrophe collapse in both query generation and matching
        val dontLookUp = QueryNormalizer.buildMovieSearchPlan(
            title = "K zemi hleď!",
            year = "2021",
            originalTitle = "Don't Look Up"
        )
        assertTrue(dontLookUp.priorityQueries.any { it.equals("Dont Look Up 2021", ignoreCase = true) })
        assertTrue(dontLookUp.priorityQueries.none { it.contains("Don t", ignoreCase = true) })
        assertTrue(
            StreamProcessor.matchMovieStrict(
                "Dont.Look.Up.2021.1080p.WEB-DL.CZ.mkv",
                dontLookUp.candidateTitles,
                "2021"
            ) == 5
        )
        assertTrue(
            StreamProcessor.matchMovieStrict(
                "Don.t.Look.Up.2021.1080p.WEB-DL.CZ.mkv",
                dontLookUp.candidateTitles,
                "2021"
            ) == 5
        )

        val schindler = QueryNormalizer.buildMovieSearchPlan("Schindlerův seznam", "1993", "Schindler's List")
        assertTrue(
            StreamProcessor.matchMovieStrict(
                "Schindlers.List.1993.1080p.BluRay.CZ.mkv",
                schindler.candidateTitles,
                "1993"
            ) == 5
        )

        val oceans = QueryNormalizer.buildMovieSearchPlan("Dannyho parťáci", "2001", "Ocean's Eleven")
        assertTrue(
            StreamProcessor.matchMovieStrict(
                "Oceans.Eleven.2001.1080p.BluRay.CZ.mkv",
                oceans.candidateTitles,
                "2001"
            ) == 5
        )

        // Roman numeral restraint: do NOT rewrite single-letter X or convert Arabic -> Roman
        val malcolmX = QueryNormalizer.buildMovieSearchPlan("Malcolm X", "1992", "Malcolm X")
        assertFalse(malcolmX.candidateTitles.any { it.contains("10") })

        val district9 = QueryNormalizer.buildMovieSearchPlan("District 9", "2009", "District 9")
        assertFalse(district9.candidateTitles.any { it.contains("IX", ignoreCase = true) })

        val rocky2 = QueryNormalizer.buildMovieSearchPlan("Rocky II", "1979", "Rocky II")
        assertTrue(rocky2.candidateTitles.any { it.equals("Rocky 2", ignoreCase = true) })

        // selectTextSearchQueries must round-robin across distinct title stems instead of starving localized/alias stems
        val diverse = QueryNormalizer.selectTextSearchQueries(
            rawQueries = listOf(
                "Alpha Beta 2020",
                "Alpha Beta",
                "Alpha Beta CZ",
                "Gamma Delta 2020",
                "Gamma Delta",
                "Epsilon Zeta 2020"
            ),
            fallbackTitle = "Alpha Beta",
            maxQueries = 3
        )
        assertEquals(3, diverse.size)
        assertTrue(diverse.any { it.startsWith("Alpha Beta") })
        assertTrue(diverse.any { it.startsWith("Gamma Delta") })
        assertTrue(diverse.any { it.startsWith("Epsilon Zeta") })
    }

    @Test
    fun testMediaTagParserMultiSubGroupsTitleContaminationDciAndHdr() {
        // Multi-language subtitle spans
        val multiSubs = MediaTagParser.parse("Film.2022.1080p.CZ.SK.EN.titulky.mkv")
        assertFalse(multiSubs.hasCzAudio)
        assertFalse(multiSubs.hasSkAudio)
        assertTrue(multiSubs.hasCzSubtitles)
        assertTrue(multiSubs.hasSkSubtitles)
        assertTrue("EN" in multiSubs.subtitleLanguages)

        val czEnSubs = MediaTagParser.parse("Film.2022.1080p.CZ.EN.titulky.mkv")
        assertFalse(czEnSubs.hasCzAudio)
        assertTrue(czEnSubs.hasCzSubtitles)
        assertTrue("EN" in czEnSubs.subtitleLanguages)

        val subsPrefix = MediaTagParser.parse("Film.2022.1080p.titulky.CZ.SK.EN.mkv")
        assertFalse(subsPrefix.hasCzAudio)
        assertTrue(subsPrefix.hasCzSubtitles)
        assertTrue(subsPrefix.hasSkSubtitles)
        assertTrue("EN" in subsPrefix.subtitleLanguages)

        // EN audio + CZ subtitles must keep EN audio and CZ subtitles distinct
        val enAudioCzSubs = MediaTagParser.parse("Breaking.Bad.S01E01.1080p.EN.CZ.titulky.mkv")
        assertTrue("EN" in enAudioCzSubs.audioLanguages)
        assertFalse(enAudioCzSubs.hasCzAudio)
        assertTrue(enAudioCzSubs.hasCzSubtitles)

        // Title tokens MUST NOT contaminate language or CAM/source tags
        val bringItOn = MediaTagParser.parse("Bring.It.On.2000.1080p.BluRay.mkv")
        assertFalse("IT" in bringItOn.audioLanguages, "'It' in movie title must not be parsed as Italian audio")

        val camMovie = MediaTagParser.parse("Cam.2018.1080p.WEB-DL.mkv")
        assertEquals(StreamSourceTier.WEB_DL, camMovie.sourceTier, "'Cam' in movie title must not be parsed as CAM rip")
        val camFiltered = StreamProcessor.filterAndScore(
            candidates = listOf(
                RawStreamCandidate("Cam.2018.1080p.WEB-DL.mkv", 3_200_000_000L, identifierOrUrl = "id:cam", sourceId = "a1")
            ),
            mediaType = MediaType.MOVIE,
            candidateTitles = setOf("Cam"),
            year = "2018",
            preferences = StreamFilterPreferences(excludeCam = true)
        )
        assertEquals(1, camFiltered.size)

        // DCI 4K, ultrawide 1080p, 360p, combined HDR10+DV, and unknown resolution = "?" (never "Auto")
        assertEquals("2160p", MediaTagParser.parse("Movie.2023.4096x2160.HEVC.mkv").resolution)
        assertEquals("1080p", MediaTagParser.parse("Movie.2023.2560x1080.x264.mkv").resolution)
        assertEquals("360p", MediaTagParser.parse("Movie.2023.360p.mp4").resolution)
        assertEquals("?", MediaTagParser.parse("Movie.2023.mkv").resolution)

        val comboHdr = MediaTagParser.parse("Movie.2024.2160p.WEB-DL.HDR10+DV.HEVC.mkv")
        assertTrue("DV" in comboHdr.hdrTags)
        assertTrue("HDR10+" in comboHdr.hdrTags)
    }

    @Test
    fun testDeclarativeXmlAttributesHtmlDecodeCdataSizesPathsAndV1Regex() = runTest {
        // 1. Attributed self-closing XML tags & strict opening-tag @attr boundary matching
        val attrXml = """
            <list>
              <item id="1" href="https://a.example/b"/><item id="2" data-id="99"><child id="77"/>B</item>
            </list>
        """.trimIndent()
        val blocks = DeclarativeJsonAddonResolver.extractXmlListBlocks(attrXml, "list/item")
        assertEquals(2, blocks.size)
        assertEquals("1", DeclarativeJsonAddonResolver.extractXmlValue(blocks[0].first, "@id"))
        assertEquals("https://a.example/b", DeclarativeJsonAddonResolver.extractXmlValue(blocks[0].first, "@href"))
        assertEquals("2", DeclarativeJsonAddonResolver.extractXmlValue(blocks[1].first, "@id"))
        assertNull(
            DeclarativeJsonAddonResolver.extractXmlValue(
                """<item data-id="99"><child id="77"/></item>""",
                "@id"
            )
        )

        // 2. HTML entity decoding (&amp; last, supplementary UTF-16 codepoints, literal CDATA)
        assertEquals("&lt;", DeclarativeJsonAddonResolver.htmlDecode("&amp;lt;"))
        assertEquals("\uD83C\uDFAC", DeclarativeJsonAddonResolver.htmlDecode("&#x1F3AC;"))
        assertEquals("\uD83C\uDFAC", DeclarativeJsonAddonResolver.htmlDecode("&#127916;"))
        assertEquals(
            "A &amp; B <tag>",
            DeclarativeJsonAddonResolver.cleanXmlText("<![CDATA[A &amp; B <tag>]]>")
        )

        // 3. Size parsing (comma-grouped thousands + shorthand G/M/K units)
        assertEquals(1_234_567L, DeclarativeJsonAddonResolver.parseSizeBytes("1,234,567"))
        assertTrue(DeclarativeJsonAddonResolver.parseSizeBytes("1.4G") > 1_500_000_000L)
        assertTrue(DeclarativeJsonAddonResolver.parseSizeBytes("750M") > 780_000_000L)

        // 4. Local file:// URI normalization (Windows drive letters & percent-decoding)
        assertEquals(
            "C:/My Addons/test.json",
            AddonRegistryManager.normalizeLocalFilePath("file:///C:/My%20Addons/test.json")
        )
        assertEquals(
            "/home/user/my addon.json",
            AddonRegistryManager.normalizeLocalFilePath("file:///home/user/my%20addon.json")
        )

        // 5. v1 regex step defaults to dotAll=false ('.*' does not cross '\n'), while dotAll=true crosses '\n'
        val regexHttp = HttpClient(MockEngine) {
            engine {
                dispatcher = Dispatchers.Unconfined
                addHandler {
                    respond(
                        content = "START\nhttps://cdn.example.org/video.mkv\nEND",
                        status = HttpStatusCode.OK
                    )
                }
            }
        }
        val defNoDotAll = StremioAddonClient.DefaultStremioJson.decodeFromString<DeclarativeAddonDefinition>(
            """
            {
              "manifest": { "id": "org.example.regex.v1", "name": "Regex V1" },
              "streamUrl": {
                "steps": [
                  { "action": "http", "method": "GET", "url": "https://api.example.org/page" },
                  { "action": "regex", "input": "{{_response}}", "pattern": "START(.*)END", "output": "url" }
                ],
                "result": "{{url}}"
              }
            }
            """.trimIndent()
        )
        val defWithDotAll = defNoDotAll.copy(
            streamUrl = defNoDotAll.streamUrl.copy(
                steps = defNoDotAll.streamUrl.steps.mapIndexed { idx, s ->
                    if (idx == 1) s.copy(dotAll = true, pattern = """START\n(.*)\nEND""") else s
                }
            )
        )
        assertNull(DeclarativeJsonAddonResolver(regexHttp, defNoDotAll).resolvePlayableUrl("org.example.regex.v1://id1"))
        assertEquals(
            "https://cdn.example.org/video.mkv",
            DeclarativeJsonAddonResolver(regexHttp, defWithDotAll).resolvePlayableUrl("org.example.regex.v1://id1")
        )
    }

    @Test
    fun testDeclarativeAuthDedupPlayableReloginParallelCookiesClearRegexEscapeAndModes() = runTest {
        // 1. Concurrent session expiry across 4 parallel queries triggers at most 1 re-login
        var loginCount = 0
        val dedupJson = """
            {
              "manifest": { "id": "org.example.dedup", "name": "Dedup Auth" },
              "auth": {
                "type": "credentials",
                "tokenVariable": "tok",
                "login": [
                  { "action": "http", "method": "POST", "url": "https://auth.example.org/login", "responseType": "json", "outputs": { "tok": "token" } }
                ]
              },
              "search": {
                "maxQueries": 4,
                "maxConcurrency": 4,
                "steps": [
                  {
                    "action": "http",
                    "method": "GET",
                    "url": "https://auth.example.org/search?q={{query|urlencode}}&tok={{tok}}",
                    "responseType": "json",
                    "listElement": "items",
                    "itemMapping": { "link": "id", "title": "name", "size": "size" }
                  }
                ]
              },
              "streamUrl": {
                "steps": [
                  { "action": "http", "method": "GET", "url": "https://auth.example.org/resolve/{{identifier}}?tok={{tok}}", "responseType": "json", "outputs": { "url": "downloadUrl" } }
                ],
                "result": "{{url}}"
              }
            }
        """.trimIndent()

        var expirePlayableOnce = true
        val dedupHttp = HttpClient(MockEngine) {
            engine {
                dispatcher = Dispatchers.Unconfined
                addHandler { req ->
                    val path = req.url.encodedPath
                    when {
                        path == "/login" -> {
                            loginCount++
                            val tok = "tok_$loginCount"
                            respond("""{"token":"$tok"}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
                        }
                        path == "/search" -> {
                            val tok = req.url.parameters["tok"]
                            val q = req.url.parameters["q"].orEmpty()
                            if (tok == "tok_1") {
                                respond("Expired", HttpStatusCode.Unauthorized)
                            } else {
                                respond(
                                    """{"items":[{"id":"id_$q","name":"Dune.2021.1080p.mkv","size":4000000000}]}""",
                                    HttpStatusCode.OK,
                                    headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                                )
                            }
                        }
                        path == "/resolve/need_relogin" -> {
                            if (expirePlayableOnce) {
                                expirePlayableOnce = false
                                respond("Expired", HttpStatusCode.Unauthorized)
                            } else {
                                respond("""{"downloadUrl":"https://cdn.example.org/ok.mkv"}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
                            }
                        }
                        path == "/resolve/not_found" -> {
                            respond("Missing", HttpStatusCode.NotFound)
                        }
                        else -> respond("", HttpStatusCode.NotFound)
                    }
                }
            }
        }
        val dedupDef = StremioAddonClient.DefaultStremioJson.decodeFromString<DeclarativeAddonDefinition>(dedupJson)
        val dedupResolver = DeclarativeJsonAddonResolver(dedupHttp, dedupDef)
        assertTrue(dedupResolver.authenticate(emptyMap()))
        assertEquals(1, loginCount)

        val dedupResults = dedupResolver.resolveStreams(
            request = StreamResolveRequest(MediaType.MOVIE, title = "Dune", year = "2021"),
            normalizedQueries = listOf("q1", "q2", "q3", "q4")
        )
        assertEquals(4, dedupResults.size)
        assertEquals(2, loginCount, "4 concurrent expired queries must coalesce into exactly 1 re-login")

        // resolvePlayableUrl: 401 expiry triggers 1 re-login and succeeds; plain 404 does NOT trigger re-login
        assertEquals("https://cdn.example.org/ok.mkv", dedupResolver.resolvePlayableUrl("org.example.dedup://need_relogin"))
        assertEquals(3, loginCount)
        assertNull(dedupResolver.resolvePlayableUrl("org.example.dedup://not_found"))
        assertEquals(3, loginCount, "Non-expired 404 failure must NOT trigger re-login")

        // 2. parallel step merges _cookies from branches and propagates `clear` removals
        var seenMergedCookies: String? = null
        var seenClearedQueryVal: String? = null
        val parallelCookieJson = """
            {
              "manifest": { "id": "org.example.parallel.cookies", "name": "Parallel Cookies" },
              "auth": {
                "type": "credentials",
                "login": [
                  { "action": "set", "output": "ephemeral", "value": "should_be_cleared" },
                  {
                    "action": "parallel",
                    "steps": [
                      { "action": "http", "method": "GET", "url": "https://par.example.org/c1" },
                      { "action": "http", "method": "GET", "url": "https://par.example.org/c2" },
                      { "action": "clear", "variable": "ephemeral" }
                    ]
                  },
                  {
                    "action": "http",
                    "method": "GET",
                    "url": "https://par.example.org/verify?eph={{ephemeral}}",
                    "headers": { "Cookie": "{{_cookies}}" },
                    "responseType": "json",
                    "outputs": { "token": "ok" }
                  }
                ]
              }
            }
        """.trimIndent()
        val parallelHttp = HttpClient(MockEngine) {
            engine {
                dispatcher = Dispatchers.Unconfined
                addHandler { req ->
                    when (req.url.encodedPath) {
                        "/c1" -> respond("ok", HttpStatusCode.OK, headersOf(HttpHeaders.SetCookie, "a=1; Path=/"))
                        "/c2" -> respond("ok", HttpStatusCode.OK, headersOf(HttpHeaders.SetCookie, "b=2; Path=/"))
                        "/verify" -> {
                            seenMergedCookies = req.headers[HttpHeaders.Cookie]
                            seenClearedQueryVal = req.url.parameters["eph"]
                            respond("""{"ok":"yes"}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
                        }
                        else -> respond("", HttpStatusCode.NotFound)
                    }
                }
            }
        }
        val parallelDef = StremioAddonClient.DefaultStremioJson.decodeFromString<DeclarativeAddonDefinition>(parallelCookieJson)
        val parallelResolver = DeclarativeJsonAddonResolver(parallelHttp, parallelDef)
        assertTrue(parallelResolver.authenticate(emptyMap()))
        assertTrue(seenMergedCookies?.contains("a=1") == true && seenMergedCookies?.contains("b=2") == true)
        assertEquals("", seenClearedQueryVal)

        // 3. itemFilter `~{{query}}` escapes regex metacharacters like "C++" AND per-request timeout preserves partial results
        val regexTimeoutJson = """
            {
              "manifest": { "id": "org.example.regex.timeout", "name": "Regex And Timeout" },
              "search": {
                "maxQueries": 2,
                "maxConcurrency": 2,
                "steps": [
                  {
                    "action": "http",
                    "method": "GET",
                    "url": "https://rt.example.org/search?q={{query|urlencode}}",
                    "responseType": "json",
                    "listElement": "items",
                    "itemMapping": { "link": "id", "title": "title", "size": "size" },
                    "itemFilter": { "title": "~{{query}}" }
                  }
                ]
              }
            }
        """.trimIndent()
        val rtHttp = HttpClient(MockEngine) {
            engine {
                dispatcher = Dispatchers.Unconfined
                addHandler { req ->
                    val q = req.url.parameters["q"].orEmpty()
                    if (q == "slow_query") {
                        delay(2_000L)
                    }
                    respond(
                        """
                        {
                          "items": [
                            {"id": "cpp1", "title": "C++ Tutorial 1080p.mkv", "size": 500000000},
                            {"id": "other1", "title": "Cxx Tutorial 1080p.mkv", "size": 500000000}
                          ]
                        }
                        """.trimIndent(),
                        HttpStatusCode.OK,
                        headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    )
                }
            }
        }
        val rtDef = StremioAddonClient.DefaultStremioJson.decodeFromString<DeclarativeAddonDefinition>(regexTimeoutJson)
        val rtResolver = DeclarativeJsonAddonResolver(rtHttp, rtDef, defaultHttpTimeoutMs = 150L)
        val partialHits = rtResolver.resolveStreams(
            request = StreamResolveRequest(MediaType.MOVIE, title = "C++"),
            normalizedQueries = listOf("C++", "slow_query")
        )
        assertEquals(1, partialHits.size, "Fast query with C++ metacharacters must succeed even when sibling query times out")
        assertEquals("C++ Tutorial 1080p.mkv", partialHits.first().name)

        // 4. queryMode="id" never falls back to text & is skipped in searchRawFilesFlow; queryMode="hybrid" marks ID hits trustedById
        val idOnlyJson = """
            {
              "manifest": { "id": "org.example.idonly", "name": "ID Only" },
              "search": {
                "queryMode": "id",
                "steps": [
                  {
                    "action": "http",
                    "method": "GET",
                    "url": "https://mode.example.org/id?imdb={{imdbId}}",
                    "responseType": "json",
                    "listElement": "items",
                    "itemMapping": { "link": "id", "title": "title", "size": "size" }
                  }
                ]
              }
            }
        """.trimIndent()
        val hybridJson = """
            {
              "manifest": { "id": "org.example.hybrid", "name": "Hybrid" },
              "search": {
                "queryMode": "hybrid",
                "steps": [
                  {
                    "action": "http",
                    "method": "GET",
                    "url": "https://mode.example.org/hybrid?imdb={{imdbId}}&q={{query|urlencode}}",
                    "responseType": "json",
                    "listElement": "items",
                    "itemMapping": { "link": "id", "title": "title", "size": "size" }
                  }
                ]
              }
            }
        """.trimIndent()
        var idOnlyRequests = 0
        val modeHttp = HttpClient(MockEngine) {
            engine {
                dispatcher = Dispatchers.Unconfined
                addHandler { req ->
                    when (req.url.encodedPath) {
                        "/id" -> {
                            idOnlyRequests++
                            respond("""{"items":[{"id":"i1","title":"1080p.mkv","size":2000000000}]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
                        }
                        "/hybrid" -> {
                            val imdb = req.url.parameters["imdb"].orEmpty()
                            val title = if (imdb.isNotBlank()) "2160p.WEB-DL.CZ.mkv" else "Dune.2021.1080p.CZ.mkv"
                            respond("""{"items":[{"id":"h1","title":"$title","size":6000000000}]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
                        }
                        else -> respond("", HttpStatusCode.NotFound)
                    }
                }
            }
        }
        val modeRegistry = AddonRegistryManager(httpClient = modeHttp)
        modeRegistry.installDeclarativeJsonAddon(idOnlyJson)
        modeRegistry.installDeclarativeJsonAddon(hybridJson)
        val idResolver = modeRegistry.getResolverById("org.example.idonly") as DeclarativeJsonAddonResolver
        val hybridResolver = modeRegistry.getResolverById("org.example.hybrid") as DeclarativeJsonAddonResolver

        // Without canonical ID, id-only addon MUST return empty and make 0 HTTP requests
        assertTrue(
            idResolver.resolveStreams(
                StreamResolveRequest(MediaType.MOVIE, title = "Dune", year = "2021"),
                listOf("Dune 2021")
            ).isEmpty()
        )
        assertTrue(idResolver.searchByQuery("Dune 2021").isEmpty())
        assertEquals(0, idOnlyRequests)

        // Raw file search skips id-only addons while still querying hybrid/text addons
        val modeOrch = ParallelStreamSearchOrchestrator(modeRegistry)
        val rawModeFinal = modeOrch.searchRawFilesFlow("Dune 2021").toList().last()
        assertEquals(0, idOnlyRequests, "searchRawFilesFlow must skip queryMode='id' addons")
        assertEquals(1, rawModeFinal.streams.size)

        // Hybrid addon with canonical ID marks hits trustedById = true so even title-less filenames survive
        val hybridIdHits = hybridResolver.resolveStreams(
            StreamResolveRequest(MediaType.MOVIE, title = "Dune", year = "2021", imdbId = "tt1160419"),
            listOf("Dune 2021")
        )
        assertEquals(1, hybridIdHits.size)
        assertTrue(hybridIdHits.first().trustedById)
    }

    @Test
    fun testCookieOnlyRealConcurrencyReloginDedupAndPerStepTimeout() = runTest {
        // Real multithreaded concurrency via Dispatchers.Default (NOT Dispatchers.Unconfined):
        // Cookie-only session with NO tokenVariable expires across 4 parallel queries -> MUST trigger exactly 1 re-login!
        val countLock = Mutex()
        var loginCount = 0

        val cookieOnlyJson = """
            {
              "manifest": { "id": "org.example.cookie.only", "name": "Cookie Only Auth" },
              "auth": {
                "type": "credentials",
                "login": [
                  { "action": "http", "method": "POST", "url": "https://cookie.example.org/login" }
                ]
              },
              "search": {
                "maxQueries": 4,
                "maxConcurrency": 4,
                "steps": [
                  {
                    "action": "http",
                    "method": "GET",
                    "url": "https://cookie.example.org/search?q={{query|urlencode}}",
                    "headers": { "Cookie": "{{_cookies}}" },
                    "timeoutMs": 300,
                    "responseType": "json",
                    "listElement": "items",
                    "itemMapping": { "link": "id", "title": "title", "size": "size" }
                  }
                ]
              }
            }
        """.trimIndent()

        val realConcurrentHttp = HttpClient(MockEngine) {
            engine {
                dispatcher = Dispatchers.Default
                addHandler { req ->
                    when (req.url.encodedPath) {
                        "/login" -> {
                            delay(40)
                            val n = countLock.withLock {
                                loginCount += 1
                                loginCount
                            }
                            respond(
                                content = "ok",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.SetCookie, "sid=session_$n; Path=/")
                            )
                        }
                        "/search" -> {
                            val q = req.url.parameters["q"].orEmpty()
                            val cookie = req.headers[HttpHeaders.Cookie].orEmpty()
                            if (q == "hangstep") {
                                delay(1_500)
                            }
                            if (cookie.contains("sid=session_1")) {
                                delay(25)
                                respond("Expired", HttpStatusCode.Unauthorized)
                            } else {
                                respond(
                                    content = """{"items":[{"id":"c_$q","title":"Dune.2021.1080p.mkv","size":4000000000}]}""",
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                                )
                            }
                        }
                        else -> respond("", HttpStatusCode.NotFound)
                    }
                }
            }
        }

        withContext(Dispatchers.Default) {
            val def = StremioAddonClient.DefaultStremioJson.decodeFromString<DeclarativeAddonDefinition>(cookieOnlyJson)
            val resolver = DeclarativeJsonAddonResolver(realConcurrentHttp, def, defaultHttpTimeoutMs = 5_000L)
            assertTrue(resolver.authenticate(emptyMap()))
            assertTrue(resolver.isAuthenticated())
            assertEquals(1, loginCount)

            val hits = resolver.resolveStreams(
                request = StreamResolveRequest(MediaType.MOVIE, title = "Dune", year = "2021"),
                normalizedQueries = listOf("q1", "q2", "q3", "q4")
            )
            assertEquals(4, hits.size)
            assertEquals(2, loginCount, "4 concurrently expiring cookie-only queries must coalesce into exactly 1 re-login")

            // Per-step timeoutMs (300ms) overrides defaultHttpTimeoutMs (5000ms) and preserves sibling results
            val partial = resolver.resolveStreams(
                request = StreamResolveRequest(MediaType.MOVIE, title = "Dune", year = "2021"),
                normalizedQueries = listOf("fastok", "hangstep")
            )
            assertEquals(1, partial.size)
            assertEquals("org.example.cookie.only://c_fastok", partial.first().identifierOrUrl)
        }
    }

    @Test
    fun testReferencedIdLookupGuardSeriesTrustedContradictionAndAudioChannelDigits() = runTest {
        // 1. M2 Root Cause 1: tmdbId-only request MUST NOT execute an {{imdbId}}-only lookup or mark hits trustedById
        var idEndpointCalls = 0
        var hybridCalls = mutableListOf<String>()
        val imdbTemplateIdJson = """
            {
              "manifest": { "id": "org.example.imdb.only", "name": "IMDb Only" },
              "search": {
                "queryMode": "id",
                "steps": [
                  {
                    "action": "http",
                    "method": "GET",
                    "url": "https://idguard.example.org/imdb?id={{imdbId}}",
                    "responseType": "json",
                    "listElement": "items",
                    "itemMapping": { "link": "id", "title": "title", "size": "size" }
                  }
                ]
              }
            }
        """.trimIndent()
        val imdbTemplateHybridJson = """
            {
              "manifest": { "id": "org.example.imdb.hybrid", "name": "IMDb Hybrid" },
              "search": {
                "queryMode": "hybrid",
                "steps": [
                  {
                    "action": "http",
                    "method": "GET",
                    "url": "https://idguard.example.org/hybrid?imdb={{imdbId}}&q={{query|urlencode}}",
                    "responseType": "json",
                    "listElement": "items",
                    "itemMapping": { "link": "id", "title": "title", "size": "size" }
                  }
                ]
              }
            }
        """.trimIndent()
        val guardHttp = HttpClient(MockEngine) {
            engine {
                dispatcher = Dispatchers.Unconfined
                addHandler { req ->
                    when (req.url.encodedPath) {
                        "/imdb" -> {
                            idEndpointCalls++
                            respond("""{"items":[{"id":"bogus","title":"Random.Unrelated.Movie.mkv","size":5000000000}]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
                        }
                        "/hybrid" -> {
                            hybridCalls.add(req.url.parameters["q"].orEmpty())
                            respond("""{"items":[{"id":"text_hit","title":"Dune.2021.1080p.CZ.mkv","size":5000000000}]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
                        }
                        else -> respond("", HttpStatusCode.NotFound)
                    }
                }
            }
        }
        val imdbOnlyDef = StremioAddonClient.DefaultStremioJson.decodeFromString<DeclarativeAddonDefinition>(imdbTemplateIdJson)
        val imdbHybridDef = StremioAddonClient.DefaultStremioJson.decodeFromString<DeclarativeAddonDefinition>(imdbTemplateHybridJson)
        val imdbOnlyResolver = DeclarativeJsonAddonResolver(guardHttp, imdbOnlyDef)
        val imdbHybridResolver = DeclarativeJsonAddonResolver(guardHttp, imdbHybridDef)

        val tmdbOnlyReq = StreamResolveRequest(MediaType.MOVIE, title = "Dune", year = "2021", tmdbId = 438631, imdbId = null)
        assertTrue(imdbOnlyResolver.resolveStreams(tmdbOnlyReq, listOf("Dune 2021")).isEmpty())
        assertEquals(0, idEndpointCalls, "tmdbId-only request must NOT invoke {{imdbId}}-only endpoint")

        val hybridFallbackHits = imdbHybridResolver.resolveStreams(tmdbOnlyReq, listOf("Dune 2021"))
        assertEquals(1, hybridFallbackHits.size)
        assertFalse(hybridFallbackHits.first().trustedById, "Hybrid text fallback without imdbId must NOT be marked trustedById")
        assertTrue(hybridCalls.none { it.startsWith("tmdb:") })

        // 2. M2 Root Cause 2: Series trustedById hit MUST reject contradicting SxxEyy / season-pack markers while keeping unmarked & matching hits
        val seriesTrustedResults = StreamProcessor.filterAndScore(
            candidates = listOf(
                RawStreamCandidate("Breaking.Bad.S01E02.1080p.CZ.mkv", 1_600_000_000L, identifierOrUrl = "id:wrong_ep", sourceId = "s1", trustedById = true),
                RawStreamCandidate("Breaking.Bad.S01E01-E07.Complete.mkv", 9_000_000_000L, identifierOrUrl = "id:pack", sourceId = "s1", trustedById = true),
                RawStreamCandidate("Breaking.Bad.Season.2.Complete.mkv", 8_000_000_000L, identifierOrUrl = "id:wrong_season", sourceId = "s1", trustedById = true),
                RawStreamCandidate("2160p.WEB-DL.HEVC.CZ.mkv", 3_000_000_000L, identifierOrUrl = "id:unmarked_ok", sourceId = "s1", trustedById = true),
                RawStreamCandidate("Breaking.Bad.S01E01.1080p.CZ.mkv", 1_800_000_000L, identifierOrUrl = "id:exact_ok", sourceId = "s1", trustedById = true)
            ),
            mediaType = MediaType.SERIES,
            candidateTitles = setOf("Breaking Bad"),
            year = "2008",
            seasonNumber = 1,
            episodeNumber = 1
        )
        assertEquals(2, seriesTrustedResults.size, "Only unmarked and matching S01E01 trusted hits should survive")
        assertTrue(seriesTrustedResults.any { it.id == "s1:id:unmarked_ok" })
        assertTrue(seriesTrustedResults.any { it.id == "s1:id:exact_ok" })

        // 3. L1: Audio-channel digits in year-less movie filenames MUST NOT be rejected as sequel numerals
        val gladTitles = setOf("Gladiator")
        assertTrue(StreamProcessor.matchMovieStrict("Gladiator.DTS.5.1.1080p.mkv", gladTitles, "2000") > 0)
        assertTrue(StreamProcessor.matchMovieStrict("Gladiator.DD5.1.1080p.mkv", gladTitles, "2000") > 0)
        assertTrue(StreamProcessor.matchMovieStrict("Gladiator.AAC2.0.1080p.mkv", gladTitles, "2000") > 0)
        assertTrue(StreamProcessor.matchMovieStrict("Gladiator.5.1.1080p.mkv", gladTitles, "2000") > 0)
        assertEquals(0, StreamProcessor.matchMovieStrict("Gladiator.2.1080p.mkv", gladTitles, "2000"))
    }

    @Test
    fun testTmdbAliasesOrderingCacheGuardCancellationExpectedStatusRegexEscapeAndLint() = runTest {
        // 1. TmdbApiClient alias priority (translations -> CZ/SK -> US/GB -> Latin other), non-Latin filter, and no empty-cache poisoning
        var failTmdb = true
        val tmdbHttp = HttpClient(MockEngine) {
            engine {
                dispatcher = Dispatchers.Unconfined
                addHandler { req ->
                    if (failTmdb) {
                        respond("Service Unavailable", HttpStatusCode.ServiceUnavailable)
                    } else if (req.url.encodedPath.endsWith("/translations")) {
                        respond(
                            content = """
                                {
                                  "translations": [
                                    {"iso_639_1": "cs", "data": {"title": "Cesta do fantazie"}},
                                    {"iso_639_1": "sk", "data": {"title": "Cesta do krajiny duchov"}}
                                  ]
                                }
                            """.trimIndent(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                        )
                    } else {
                        respond(
                            content = """
                                {
                                  "titles": [
                                    {"iso_3166_1": "JP", "title": "千と千尋の神隠し"},
                                    {"iso_3166_1": "JP", "title": "Sen to Chihiro no Kamikakushi"},
                                    {"iso_3166_1": "US", "title": "Spirited Away"},
                                    {"iso_3166_1": "CZ", "title": "Cesta do fantazie CZ"}
                                  ]
                                }
                            """.trimIndent(),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                        )
                    }
                }
            }
        }
        val tmdb = TmdbApiClient(httpClient = tmdbHttp, bearerToken = "test_token")
        assertTrue(tmdb.fetchAliases(MediaType.MOVIE, 129).isEmpty())

        // After network recovers, previous failure must NOT have poisoned the alias cache
        failTmdb = false
        val aliases = tmdb.fetchAliases(MediaType.MOVIE, 129)
        assertEquals(
            listOf("Cesta do fantazie", "Cesta do krajiny duchov", "Cesta do fantazie CZ", "Spirited Away", "Sen to Chihiro no Kamikakushi"),
            aliases
        )

        // 2. CancellationException propagation in TmdbApiClient, DeclarativeJsonAddonResolver, and restorePersistedAddons
        val cancellingHttp = HttpClient(MockEngine) {
            engine {
                dispatcher = Dispatchers.Unconfined
                addHandler { throw CancellationException("cancelled") }
            }
        }
        val cancellingTmdb = TmdbApiClient(httpClient = cancellingHttp, bearerToken = "test_token")
        assertFailsWith<CancellationException> {
            cancellingTmdb.fetchAliases(MediaType.MOVIE, 999)
        }

        val authDefJson = """
            {
              "manifest": { "id": "org.example.cancel", "name": "Cancel Test" },
              "auth": {
                "type": "credentials",
                "fields": [{"key": "user", "label": "User", "required": true}],
                "login": [{"action": "http", "method": "GET", "url": "https://cancel.example.org/login"}]
              },
              "search": {
                "steps": [
                  {
                    "action": "http",
                    "method": "GET",
                    "url": "https://cancel.example.org/s?q={{query}}",
                    "responseType": "json",
                    "listElement": "items",
                    "itemMapping": { "link": "id", "title": "title" }
                  }
                ]
              }
            }
        """.trimIndent()
        val cancelDef = StremioAddonClient.DefaultStremioJson.decodeFromString<DeclarativeAddonDefinition>(authDefJson)
        val cancelResolver = DeclarativeJsonAddonResolver(cancellingHttp, cancelDef)
        assertFailsWith<CancellationException> {
            cancelResolver.authenticate(mapOf("user" to "u"))
        }
        val cancelRegistry = AddonRegistryManager(httpClient = cancellingHttp)
        assertFailsWith<CancellationException> {
            cancelRegistry.restorePersistedAddons(
                listOf(
                    InstalledAddonEntry(
                        manifest = AddonManifest(
                            id = "org.example.cancel",
                            name = "Cancel Test",
                            protocolType = AddonProtocolType.DECLARATIVE_JSON,
                            endpointUrl = "https://cancel.example.org"
                        ),
                        rawConfigJson = authDefJson,
                        credentials = mapOf("user" to "u")
                    )
                )
            )
        }

        // 3. L4 expectedStatus: 403 does NOT trigger session expiry, AND explicit |regexescape filter works
        var expected403Logins = 0
        val miscDefJson = """
            {
              "manifest": { "id": "org.example.misc", "name": "Misc Checks" },
              "auth": {
                "type": "credentials",
                "login": [{"action": "http", "method": "POST", "url": "https://misc.example.org/login", "responseType": "json", "outputs": {"token": "t"}}]
              },
              "streamUrl": {
                "steps": [
                  { "action": "http", "method": "GET", "url": "https://misc.example.org/probe", "expectedStatus": 403, "extractHeaders": {"next": "X-Next"} },
                  { "action": "set", "output": "escaped", "value": "{{identifier|regexescape}}" }
                ],
                "result": "{{next}}?e={{escaped}}"
              }
            }
        """.trimIndent()
        val miscHttp = HttpClient(MockEngine) {
            engine {
                dispatcher = Dispatchers.Unconfined
                addHandler { req ->
                    when (req.url.encodedPath) {
                        "/login" -> {
                            expected403Logins++
                            respond("""{"t":"ok"}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
                        }
                        "/probe" -> respond(
                            content = "Forbidden challenge",
                            status = HttpStatusCode.Forbidden,
                            headers = headersOf("X-Next", "https://cdn.example.org/ok.mkv")
                        )
                        else -> respond("", HttpStatusCode.NotFound)
                    }
                }
            }
        }
        val miscDef = StremioAddonClient.DefaultStremioJson.decodeFromString<DeclarativeAddonDefinition>(miscDefJson)
        val miscResolver = DeclarativeJsonAddonResolver(miscHttp, miscDef)
        assertTrue(miscResolver.authenticate(emptyMap()))
        assertEquals(1, expected403Logins)
        val resolved403 = miscResolver.resolvePlayableUrl("org.example.misc://a+b")
        assertNotNull(resolved403)
        assertTrue(resolved403.startsWith("https://cdn.example.org/ok.mkv?e="))
        assertTrue(resolved403.contains("""\Q""") || resolved403.contains("""\+"""))
        assertEquals(1, expected403Logins, "Step expecting HTTP 403 must NOT trigger session expiry re-login")

        // 4. L5 list step with empty itemMapping stays v1-compatible (passes validateDefinition, warns in lintDefinition)
        val emptyMappingDef = StremioAddonClient.DefaultStremioJson.decodeFromString<DeclarativeAddonDefinition>(
            """
            {
              "manifest": { "id": "org.example.v1.emptymap", "name": "Empty Map V1" },
              "search": {
                "steps": [
                  { "action": "http", "method": "GET", "url": "https://example.org/s", "listElement": "items" }
                ]
              }
            }
            """.trimIndent()
        )
        assertTrue(DeclarativeJsonAddonResolver.validateDefinition(emptyMappingDef).isEmpty())
        assertTrue(DeclarativeJsonAddonResolver.lintDefinition(emptyMappingDef).any { it.contains("itemMapping") })
    }
}
