package page.kelp

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.KelpLanguage
import page.kelp.core.model.AppProfile
import page.kelp.core.model.HdrFilterMode
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.WatchedType
import page.kelp.core.network.TmdbApiClient
import page.kelp.core.player.PlayerEngineConfig
import page.kelp.core.search.StreamSortMode
import page.kelp.core.storage.KelpStorageRepository
import page.kelp.core.storage.createKelpSqlDriver
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpAppSettings
import page.kelp.ui.KelpImageMemoryCache
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KelpAdvancedSettingsTest {

    @Test
    fun testPlayerEngineConfigLanguageResolutionAndSettingsMapping() {
        assertEquals(listOf("cs", "ces", "cze", "sk", "slk", "slo"), PlayerEngineConfig.resolveLanguageCodes("app", "cs-CZ"))
        assertEquals(listOf("sk", "slk", "slo", "cs", "ces", "cze"), PlayerEngineConfig.resolveLanguageCodes("app", "sk-SK"))
        assertEquals(listOf("en", "eng"), PlayerEngineConfig.resolveLanguageCodes("app", "en-US"))
        assertEquals(listOf("cs", "ces", "cze", "sk", "slk", "slo"), PlayerEngineConfig.resolveLanguageCodes("cs", "en-US"))
        assertEquals(emptyList(), PlayerEngineConfig.resolveLanguageCodes("original", "cs-CZ"))
        assertEquals(emptyList(), PlayerEngineConfig.resolveLanguageCodes("off", "cs-CZ"))

        val legacyOff = KelpAppSettings(skipIntroEnabled = false, skipIntroMode = "button")
        assertEquals("off", legacyOff.effectiveSkipIntroMode)
        val autoMode = KelpAppSettings(skipIntroEnabled = true, skipIntroMode = "auto")
        assertEquals("auto", autoMode.effectiveSkipIntroMode)

        val custom = KelpAppSettings(
            language = "sk-SK",
            playerDecoderMode = "sw",
            playerBufferProfile = "high",
            playerTunnelingEnabled = true,
            audioChannelMode = "stereo",
            audioPassthroughEnabled = true,
            audioExclusiveEnabled = true,
            audioLoudnessNormEnabled = true,
            preferredAudioLanguage = "app",
            preferredSubtitleLanguage = "cs",
            desktopRenderResolution = "1080p",
            deinterlaceMode = "yes",
            playerNetworkTimeoutSec = 45,
            defaultResizeMode = "zoom",
            defaultPlaybackSpeed = 1.5f,
            subtitleDelayMs = -500
        )
        val cfg = custom.toPlayerEngineConfig()
        assertEquals("sw", cfg.decoderMode)
        assertEquals("high", cfg.bufferProfile)
        assertTrue(cfg.tunnelingEnabled)
        assertEquals("stereo", cfg.audioChannelMode)
        assertTrue(cfg.audioPassthroughEnabled)
        assertTrue(cfg.audioExclusiveEnabled)
        assertTrue(cfg.audioLoudnessNormEnabled)
        assertEquals("sk-SK", cfg.appLanguageCode)
        assertEquals("app", cfg.preferredAudioLanguage)
        assertEquals("cs", cfg.preferredSubtitleLanguage)
        assertEquals("1080p", cfg.desktopRenderResolution)
        assertEquals("yes", cfg.deinterlaceMode)
        assertEquals(45, cfg.networkTimeoutSec)
        assertEquals("zoom", cfg.defaultResizeMode)
        assertEquals(1.5f, cfg.defaultPlaybackSpeed)
        assertEquals(-500, cfg.subtitleDelayMs)
    }

    @Test
    fun testImageMemoryCacheBudgetAndClear() {
        KelpImageMemoryCache.clearAndReturnFreedBytes()
        // Lower bounds are clamped safely (16 entries / 8 MB)
        KelpImageMemoryCache.configureBudget(maxEntries = 10, maxBytes = 1024L * 1024L)
        val clamped = KelpImageMemoryCache.getStats()
        assertEquals(16, clamped.maxEntries)
        assertEquals(8L * 1024L * 1024L, clamped.maxBytes)

        // Valid custom budget applies directly
        KelpImageMemoryCache.configureBudget(maxEntries = 32, maxBytes = 16L * 1024L * 1024L)
        val custom = KelpImageMemoryCache.getStats()
        assertEquals(32, custom.maxEntries)
        assertEquals(16L * 1024L * 1024L, custom.maxBytes)
        assertEquals(0, custom.entryCount)

        KelpImageMemoryCache.configureBudget(
            maxEntries = KelpImageMemoryCache.DEFAULT_MAX_ENTRIES,
            maxBytes = KelpImageMemoryCache.DEFAULT_MAX_BYTES
        )
        val freed = KelpImageMemoryCache.clearAndReturnFreedBytes()
        assertTrue(freed >= 0L)
    }

    @Test
    fun testTmdbMemoryCacheStatsAndClear() = runTest {
        val mockEngine = MockEngine {
            respond(
                content = """{"id":693134,"titles":[{"iso_3166_1":"CZ","title":"Duna: Část druhá"},{"iso_3166_1":"US","title":"Dune: Part Two"}]}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            )
        }
        val client = TmdbApiClient(HttpClient(mockEngine), language = "cs-CZ")
        val initial = client.getMemoryCacheStats()
        assertEquals(0, initial.totalEntries)

        val aliases = client.fetchAliases(MediaType.MOVIE, 693134)
        assertTrue(aliases.isNotEmpty())
        assertTrue(client.getMemoryCacheStats().aliasEntries >= 1)

        val cleared = client.clearMemoryCaches()
        assertTrue(cleared >= 1)
        assertEquals(0, client.getMemoryCacheStats().totalEntries)
    }

    @Test
    fun testDatabaseDiagnosticsTransientCacheClearVacuumIntegrityAndFactoryReset() {
        val driver = createKelpSqlDriver(inMemory = true)
        val repo = KelpStorageRepository(driver)

        // Seed persistent system keys AND transient cache entries
        repo.putCachedMetadata("kelp_app_settings", """{"language":"en-US"}""", ttlMillis = 3650L * 24 * 3600 * 1000)
        repo.putCachedMetadata("kelp_onboarding_completed_v1", "1", ttlMillis = 3650L * 24 * 3600 * 1000)
        repo.putCachedMetadata("kelp_sync_config_v1", """{"deviceId":"d1"}""", ttlMillis = 3650L * 24 * 3600 * 1000)
        repo.putCachedMetadata("kelp_search_history", """["Dune"]""", ttlMillis = 3650L * 24 * 3600 * 1000)
        repo.putCachedMetadata("kelp_hidden_upnext_v1_profile_main", "[]", ttlMillis = 3650L * 24 * 3600 * 1000)
        repo.putCachedMetadata("kelp_segments_1396_s1e1", """{"introStart":10}""", ttlMillis = 86_400_000L)
        repo.putCachedMetadata("tmdb_ephemeral_blob", """{"x":1}""", ttlMillis = 86_400_000L)

        // Add a watched item, a custom collection, and a secondary profile
        val movie = MediaSummary(id = "tmdb:438631", tmdbId = 438631, title = "Duna", type = MediaType.MOVIE)
        repo.updatePlaybackProgress(tmdbId = 438631, type = WatchedType.MOVIE, title = "Duna", positionSeconds = 900, durationSeconds = 7200)
        val customList = repo.createMediaList("Sci-Fi")
        repo.toggleMediaInList(customList.id, movie)
        val secondProfile = AppProfile(
            id = "profile_guest",
            name = "Host",
            isKids = false,
            createdAtEpochMs = 1_700_000_000_000L
        )
        repo.saveProfile(secondProfile)

        val diag = repo.getDatabaseDiagnostics(databasePath = ":memory:", databaseSizeBytes = 0L)
        assertEquals(2, diag.profileCount)
        assertEquals(1, diag.watchedCount)
        assertTrue(diag.collectionCount >= 2)
        assertEquals(7, diag.metadataCacheCount)
        assertEquals(2, diag.transientCacheCount)

        // Clearing transient cache removes only non-system entries
        val cleared = repo.clearTransientMetadataCache()
        assertEquals(2, cleared)
        assertNotNull(repo.getCachedMetadata("kelp_app_settings"))
        assertNotNull(repo.getCachedMetadata("kelp_onboarding_completed_v1"))
        assertNotNull(repo.getCachedMetadata("kelp_sync_config_v1"))
        assertNotNull(repo.getCachedMetadata("kelp_search_history"))
        assertNotNull(repo.getCachedMetadata("kelp_hidden_upnext_v1_profile_main"))
        assertNull(repo.getCachedMetadata("kelp_segments_1396_s1e1"))
        assertNull(repo.getCachedMetadata("tmdb_ephemeral_blob"))

        // Integrity check & VACUUM
        val integrity = repo.checkIntegrity()
        assertTrue(integrity.ok)
        assertTrue(repo.vacuumAndAnalyze())

        // Medium reset: clear active profile data only (default main profile)
        repo.clearAllDataForActiveProfile()
        assertEquals(0, repo.watchedItems.value.size)
        assertEquals(1, repo.mediaLists.value.size) // Only default Favorites remains (empty)
        assertEquals(2, repo.profiles.value.size) // Secondary profile still intact
        assertTrue(repo.profiles.value.any { it.id == secondProfile.id })

        // Complete hard factory reset: wipes all tables including secondary profile & settings
        repo.factoryResetEntireDatabase()
        assertEquals(1, repo.profiles.value.size)
        assertEquals(KelpStorageRepository.DEFAULT_PROFILE_ID, repo.activeProfile.value.id)
        assertEquals(0, repo.watchedItems.value.size)
        assertNull(repo.getCachedMetadata("kelp_app_settings"))
        assertNull(repo.getCachedMetadata("kelp_onboarding_completed_v1"))
        assertNull(repo.getCachedMetadata("kelp_sync_config_v1"))

        driver.close()
    }

    @Test
    fun testControllerStreamFiltersBackupSoftMediumAndHardFactoryReset() = runTest {
        val mockEngine = MockEngine {
            respond(
                content = """{"results":[]}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            )
        }
        val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = KelpAppController(
            scope = controllerScope,
            httpClient = HttpClient(mockEngine),
            inMemoryDatabase = true
        )
        try {
            // 1. Stream filter preferences & settings updates
            controller.updateSettings {
                it.copy(
                    language = "en-US",
                    skipIntroMode = "auto",
                    seekStepSeconds = 30,
                    autoSelectBestStreamEnabled = true,
                    streamPreferredLanguageProfile = "sk_cz_en",
                    streamDefaultSortMode = "resolution",
                    streamExcludeCam = true,
                    streamExclude3D = true,
                    streamHdrMode = "sdr_only",
                    streamMinResolution = "1080p",
                    streamMaxSizeGb = 15,
                    imageMemoryCacheProfile = "low",
                    discordRpcEnabled = false
                )
            }
            val prefs = controller.buildDefaultStreamFilterPreferences()
            assertEquals(listOf("SK", "CZ", "EN"), prefs.preferredAudioLanguages)
            assertTrue(prefs.excludeCam)
            assertTrue(prefs.exclude3D)
            assertEquals(HdrFilterMode.SDR_ONLY, prefs.hdrMode)
            assertEquals("1080p", prefs.minResolution)
            assertEquals(15 * 1024, prefs.maxSizeMb)
            assertEquals(StreamSortMode.RESOLUTION, controller.streamPickerSortMode.value)
            assertTrue(controller.appSettings.value.skipIntroEnabled)
            assertEquals("auto", controller.appSettings.value.effectiveSkipIntroMode)
            assertEquals(28L * 1024L * 1024L, KelpImageMemoryCache.getStats().maxBytes)

            // Local folders add/remove (blank rejected, duplicate deduplicated)
            assertFalse(controller.addLocalMediaFolder("   "))
            assertTrue(controller.addLocalMediaFolder("/mnt/media/movies"))
            assertTrue(controller.addLocalMediaFolder("/mnt/media/movies"))
            assertEquals(listOf("/mnt/media/movies"), controller.appSettings.value.localFolders)
            controller.removeLocalMediaFolder("/mnt/media/movies")
            assertTrue(controller.appSettings.value.localFolders.isEmpty())

            // 2. Seed library, secondary profile & Live TV source, then export full config JSON
            val movie = MediaSummary(id = "tmdb:872585", tmdbId = 872585, title = "Oppenheimer", type = MediaType.MOVIE)
            controller.storage.updatePlaybackProgress(
                tmdbId = 872585,
                type = WatchedType.MOVIE,
                title = "Oppenheimer",
                positionSeconds = 1200,
                durationSeconds = 10800
            )
            val col = controller.createCollection("Večerní filmy")
            controller.toggleMediaInCollection(col.id, movie)
            controller.createNewProfile("Děti", isKids = true)
            controller.storage.selectProfile(KelpStorageRepository.DEFAULT_PROFILE_ID)
            controller.addLiveTvM3uSource(
                name = "Test M3U",
                urlOrPath = "https://example.org/playlist.m3u",
                isLocal = false
            )

            val fullBackupJson = controller.exportFullConfigBackupJson()
            assertTrue(fullBackupJson.contains("Oppenheimer"))
            assertTrue(fullBackupJson.contains("Test M3U"))
            assertTrue(fullBackupJson.contains("sdr_only"))

            // 3. Soft reset: resets settings to defaults while preserving language, profiles, watched & Live TV
            controller.resetSettingsToDefaults()
            assertEquals("en-US", controller.appSettings.value.language)
            assertEquals(10, controller.appSettings.value.seekStepSeconds)
            assertFalse(controller.appSettings.value.autoSelectBestStreamEnabled)
            assertEquals("all", controller.appSettings.value.streamHdrMode)
            assertEquals(2, controller.storage.profiles.value.size)
            assertEquals(1, controller.storage.watchedItems.value.size)
            assertEquals(1, controller.liveTvState.value.sources.size)

            // 4. Medium reset: clears active profile watched history & custom collections, keeps secondary profile & Live TV
            controller.clearActiveProfileData()
            assertEquals(0, controller.storage.watchedItems.value.size)
            assertEquals(1, controller.storage.mediaLists.value.size)
            assertEquals(2, controller.storage.profiles.value.size)
            assertEquals(1, controller.liveTvState.value.sources.size)

            // 5. Hard factory reset: wipes everything and opens onboarding
            controller.factoryResetToDefaults()
            assertTrue(controller.showOnboarding.value)
            assertEquals(1, controller.storage.profiles.value.size)
            assertEquals(0, controller.storage.watchedItems.value.size)
            assertEquals(0, controller.liveTvState.value.sources.size)
            assertEquals("cs-CZ", controller.appSettings.value.language)
            assertEquals(10, controller.appSettings.value.seekStepSeconds)

            // 6. Full Config Restore from previously exported JSON brings everything back
            val importSummary = controller.importFullConfigBackupJson(fullBackupJson)
            assertNotNull(importSummary)
            assertEquals(2, importSummary.profilesImported)
            assertEquals(1, importSummary.liveTvSourcesImported)
            assertEquals("en-US", controller.appSettings.value.language)
            assertEquals(30, controller.appSettings.value.seekStepSeconds)
            assertEquals("sdr_only", controller.appSettings.value.streamHdrMode)
            assertEquals(2, controller.storage.profiles.value.size)
            assertEquals(1, controller.liveTvState.value.sources.size)
            assertTrue(controller.storage.watchedItems.value.any { it.tmdbId == 872585 })
        } finally {
            controller.syncCoordinator.disconnectSync(clearKey = true)
            controller.playerBackend.release()
            controllerScope.cancel()
            KelpI18n.setLanguageCode("cs-CZ")
            KelpImageMemoryCache.configureBudget(
                maxEntries = KelpImageMemoryCache.DEFAULT_MAX_ENTRIES,
                maxBytes = KelpImageMemoryCache.DEFAULT_MAX_BYTES
            )
        }
    }

    @Test
    fun testAllLanguagesProvideAdvancedSettingsStrings() {
        KelpLanguage.entries.forEach { lang ->
            val s = KelpI18n.stringsFor(lang)
            assertTrue(s.settingsCatStreams.isNotBlank())
            assertTrue(s.settingsCatStorageDb.isNotBlank())
            assertTrue(s.settingsFactoryResetConfirmTitle.isNotBlank())
            assertTrue(s.settingsFactoryResetConfirmBody.isNotBlank())
            assertTrue(s.settingsSeekStepOption(15).contains("15"))
            assertTrue(s.settingsSubDelayValue(-250).contains("-"))
            assertTrue(s.settingsSubDelayValue(500).contains("+"))
            assertTrue(s.settingsSubDelayValue(0).contains("0"))
            assertTrue(s.settingsDiagMemorySummary("10 MB", "96 MB", 4, 12).contains("10 MB"))
            assertTrue(s.settingsDiagDbSummary("2 MB", 2, 15, 3, 1, 5).contains("2 MB"))
            assertTrue(s.settingsFullBackupImportSuccess(2, 3, 1).contains("2"))
        }
    }
}
