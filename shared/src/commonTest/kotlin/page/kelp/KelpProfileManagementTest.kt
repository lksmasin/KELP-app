package page.kelp

import page.kelp.core.addon.AddonCapability
import page.kelp.core.addon.AddonManifest
import page.kelp.core.addon.AddonProtocolType
import page.kelp.core.addon.InstalledAddonEntry
import page.kelp.core.i18n.CzechStrings
import page.kelp.core.i18n.EnglishStrings
import page.kelp.core.i18n.SlovakStrings
import page.kelp.core.model.AppProfile
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.PROFILE_ICON_MONOGRAM
import page.kelp.core.model.PinVerifyResult
import page.kelp.core.model.ProfileAvatarCatalog
import page.kelp.core.model.ProfilePinChange
import page.kelp.core.model.ProfilePinSecurity
import page.kelp.core.model.WatchedItem
import page.kelp.core.model.WatchedStatus
import page.kelp.core.model.WatchedType
import page.kelp.core.network.TmdbApiClient
import page.kelp.core.storage.KelpDatabaseSchema
import page.kelp.core.storage.KelpStorageRepository
import page.kelp.core.storage.createKelpSqlDriver
import page.kelp.core.sync.KelpSyncDocument
import page.kelp.core.sync.SyncMergeEngine
import page.kelp.core.sync.SyncPlatformKind
import page.kelp.core.sync.SyncProfileSnapshot
import page.kelp.ui.KelpAppController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KelpProfileManagementTest {

    @Test
    fun pinSecuritySaltedHashVerificationAndFormatValidation() {
        assertTrue(ProfilePinSecurity.isValidPin("0429"))
        assertFalse(ProfilePinSecurity.isValidPin("123"))
        assertFalse(ProfilePinSecurity.isValidPin("12345"))
        assertFalse(ProfilePinSecurity.isValidPin("12a4"))

        val (hash1, salt1) = ProfilePinSecurity.createPinHashAndSalt("2580")
        val (hash2, salt2) = ProfilePinSecurity.createPinHashAndSalt("2580")
        assertNotEquals(salt1, salt2, "Each PIN setup must generate a unique random salt")
        assertNotEquals(hash1, hash2, "Same PIN with different salts must produce distinct hashes")
        assertTrue(ProfilePinSecurity.verifyPin("2580", hash1, salt1))
        assertTrue(ProfilePinSecurity.verifyPin("2580", hash2, salt2))
        assertFalse(ProfilePinSecurity.verifyPin("0000", hash1, salt1))
        assertFalse(ProfilePinSecurity.verifyPin("2580", hash1, salt2))
    }

    @Test
    fun v4DatabaseMigratesLosslesslyToV5AndRemembersActiveProfile() {
        val driver = createKelpSqlDriver(inMemory = true)
        // Drop auto-created v5 table and recreate a legacy v4 table without v5 profile columns
        driver.execute(null, "DROP TABLE IF EXISTS user_profiles;", 0)
        driver.execute(
            null,
            """
            CREATE TABLE user_profiles (
                id TEXT PRIMARY KEY NOT NULL,
                name TEXT NOT NULL,
                avatar_url TEXT,
                is_kids INTEGER NOT NULL DEFAULT 0,
                created_at_ms INTEGER NOT NULL,
                trakt_access_token TEXT,
                trakt_refresh_token TEXT,
                trakt_username TEXT
            );
            """.trimIndent(),
            0
        )
        driver.execute(
            null,
            "INSERT INTO user_profiles (id, name, is_kids, created_at_ms) VALUES ('default_profile', 'Obývák', 0, 1000);",
            0
        )

        KelpDatabaseSchema.migrate(driver, oldVersion = 4L, newVersion = 5L)
        val repo1 = KelpStorageRepository(driver)
        assertEquals("Obývák", repo1.activeProfile.value.name)
        assertEquals(PROFILE_ICON_MONOGRAM, repo1.activeProfile.value.avatarIcon)

        val (pinHash, pinSalt) = ProfilePinSecurity.createPinHashAndSalt("1357")
        val second = AppProfile(
            id = "profile_petr",
            name = "Petr Novák",
            isKids = false,
            createdAtEpochMs = 2000L,
            updatedAtEpochMs = 2500L,
            avatarColorHex = "#2563EB",
            avatarIcon = "STAR",
            pinHash = pinHash,
            pinSalt = pinSalt,
            preferredLanguage = "en-US",
            preferredAudioLanguage = "en",
            preferredSubtitleLanguage = "cs",
            streamPreferredLanguageProfile = "en_cz_sk",
            sortOrder = 2
        )
        repo1.saveProfile(second)
        repo1.selectProfile(second.id)

        // Simulate app restart over the same SQLite driver
        val repo2 = KelpStorageRepository(driver)
        assertEquals("profile_petr", repo2.activeProfile.value.id)
        assertEquals("#2563EB", repo2.activeProfile.value.avatarColorHex)
        assertEquals("STAR", repo2.activeProfile.value.avatarIcon)
        assertEquals("en-US", repo2.activeProfile.value.preferredLanguage)
        assertEquals("en", repo2.activeProfile.value.preferredAudioLanguage)
        assertEquals("cs", repo2.activeProfile.value.preferredSubtitleLanguage)
        assertEquals("en_cz_sk", repo2.activeProfile.value.streamPreferredLanguageProfile)
        assertTrue(repo2.activeProfile.value.hasPin)
        assertTrue(ProfilePinSecurity.verifyPin("1357", repo2.activeProfile.value.pinHash, repo2.activeProfile.value.pinSalt))
        assertEquals("PN", repo2.activeProfile.value.monogram())
    }

    @Test
    fun kidsContentFilteringBlocksAdultAndMatureGenresAcrossAgeRatings() {
        val animationKids = MediaSummary(
            id = "tmdb:1",
            tmdbId = 1,
            title = "Toy Story",
            type = MediaType.MOVIE,
            genreIds = listOf(16, 10751, 35)
        )
        val adventurePg = MediaSummary(
            id = "tmdb:2",
            tmdbId = 2,
            title = "Adventure Movie",
            type = MediaType.MOVIE,
            genreIds = listOf(12, 14)
        )
        val horrorMovie = MediaSummary(
            id = "tmdb:3",
            tmdbId = 3,
            title = "Scary Movie",
            type = MediaType.MOVIE,
            genreIds = listOf(27, 53)
        )
        val adultMovie = MediaSummary(
            id = "tmdb:4",
            tmdbId = 4,
            title = "Adult Title",
            type = MediaType.MOVIE,
            genreIds = listOf(16),
            isAdult = true
        )

        assertTrue(TmdbApiClient.isKidsAppropriate(animationKids, maxAgeRating = 7))
        assertTrue(TmdbApiClient.isKidsAppropriate(animationKids, maxAgeRating = 12))
        assertFalse(TmdbApiClient.isKidsAppropriate(adventurePg, maxAgeRating = 7))
        assertTrue(TmdbApiClient.isKidsAppropriate(adventurePg, maxAgeRating = 12))
        assertFalse(TmdbApiClient.isKidsAppropriate(horrorMovie, maxAgeRating = 12))
        assertFalse(TmdbApiClient.isKidsAppropriate(adultMovie, maxAgeRating = 12))
    }

    @Test
    fun controllerManagesProfilesPinLockoutParentalGateAddonsCopyAndSearchIsolation() {
        val controller = KelpAppController(inMemoryDatabase = true)
        try {
            val mainId = KelpStorageRepository.DEFAULT_PROFILE_ID

            // Add a remote addon + local disk addon to main profile
            val remoteAddon = InstalledAddonEntry(
                manifest = AddonManifest(
                    id = "com.example.streams",
                    name = "Example Streams",
                    version = "1.0.0",
                    protocolType = AddonProtocolType.STREMIO_V3,
                    endpointUrl = "https://example.invalid/manifest.json",
                    capabilities = setOf(AddonCapability.STREAM)
                ),
                credentials = mapOf("token" to "secret123")
            )
            val localAddon = InstalledAddonEntry(
                manifest = AddonManifest(
                    id = "local_disk",
                    name = "Local",
                    version = "1.0.0",
                    protocolType = AddonProtocolType.LOCAL_DISK,
                    endpointUrl = "/media",
                    capabilities = setOf(AddonCapability.STREAM)
                )
            )
            controller.storage.saveInstalledAddon(remoteAddon)
            controller.storage.saveInstalledAddon(localAddon)
            controller.recordSearchHistory("Interstellar")
            assertEquals(listOf("Interstellar"), controller.searchState.value.history)

            // Protect main profile with PIN
            controller.updateProfile(
                profileId = mainId,
                name = "Rodiče",
                isKids = false,
                avatarColorHex = "#7C3AED",
                avatarIcon = "HEART",
                pinChange = ProfilePinChange.Set("4321")
            )
            assertTrue(controller.storage.activeProfile.value.hasPin)

            // Create Kids profile copying remote add-ons from main profile
            val kids = controller.createProfile(
                name = "Děti",
                isKids = true,
                avatarColorHex = ProfileAvatarCatalog.DEFAULT_KIDS_COLOR_HEX,
                kidsMaxAgeRating = 7,
                copyAddonsFromProfileId = mainId,
                switchToNewProfile = true
            )
            assertNotNull(kids)
            assertTrue(kids.isKids)
            assertFalse(kids.hasPin)

            // Search history must be isolated per profile
            assertEquals(emptyList(), controller.searchState.value.history)
            controller.recordSearchHistory("Krteček")
            assertEquals(listOf("Krteček"), controller.searchState.value.history)

            // Copied add-ons should include remote addon (with credentials) but NOT local_disk
            val kidsAddons = controller.storage.loadInstalledAddons()
            assertEquals(1, kidsAddons.size)
            assertEquals("com.example.streams", kidsAddons.first().manifest.id)
            assertEquals("secret123", kidsAddons.first().credentials["token"])

            // In Kids mode with PIN-protected adult profile, parental gate & switch PIN are required
            assertTrue(controller.requiresParentalPinForProtectedAction())
            assertTrue(controller.requiresPinToSwitchTo(mainId))
            assertIs<PinVerifyResult.Success>(controller.verifyParentalPin("4321"))

            // Wrong PIN attempts trigger lockout after MAX_FAILED_ATTEMPTS
            repeat(ProfilePinSecurity.MAX_FAILED_ATTEMPTS - 1) { attempt ->
                val res = controller.verifyProfilePin(mainId, "9999")
                val wrong = assertIs<PinVerifyResult.WrongPin>(res)
                assertEquals(ProfilePinSecurity.MAX_FAILED_ATTEMPTS - 1 - attempt, wrong.attemptsRemaining)
            }
            val locked = assertIs<PinVerifyResult.LockedOut>(controller.verifyProfilePin(mainId, "9999"))
            assertTrue(locked.remainingSeconds > 0)

            // Main profile cannot be deleted, secondary profile can be deleted
            assertFalse(controller.deleteProfile(mainId))
            assertTrue(controller.deleteProfile(kids.id))
            assertEquals(mainId, controller.storage.activeProfile.value.id)
            assertNull(controller.storage.profiles.value.firstOrNull { it.id == kids.id })

            // Profile stats reflect remaining main profile accurately
            val stats = controller.profileStatsById.value[mainId]
            assertNotNull(stats)
            assertEquals(1, stats.addonCount)
        } finally {
            controller.dispose()
        }
    }

    @Test
    fun syncMergePreservesNewerProfileRenameIndependentlyOfWatchedActivity() {
        val localRenamedProfile = AppProfile(
            id = "default_profile",
            name = "Obývák 4K",
            avatarColorHex = "#0D9488",
            avatarIcon = "MOVIE",
            createdAtEpochMs = 1000L,
            updatedAtEpochMs = 5000L
        )
        val remoteOlderMetaButNewerWatch = AppProfile(
            id = "default_profile",
            name = "Hlavní profil",
            createdAtEpochMs = 1000L,
            updatedAtEpochMs = 1000L
        )
        val remoteWatched = WatchedItem(
            id = "movie_100",
            type = WatchedType.MOVIE,
            tmdbId = 100,
            title = "Watched on Phone",
            createdAtEpochMs = 8000L,
            updatedAtEpochMs = 9000L,
            status = WatchedStatus.WATCHED,
            progress = 1.0
        )

        val localDoc = KelpSyncDocument(
            sourceDeviceId = "tv_1",
            sourceDeviceName = "TV",
            sourcePlatform = SyncPlatformKind.ANDROID_TV,
            generatedAtEpochMs = 6000L,
            profiles = listOf(SyncProfileSnapshot(profile = localRenamedProfile, updatedAtEpochMs = 5000L))
        )
        val remoteDoc = KelpSyncDocument(
            sourceDeviceId = "phone_1",
            sourceDeviceName = "Phone",
            sourcePlatform = SyncPlatformKind.ANDROID_MOBILE,
            generatedAtEpochMs = 9500L,
            profiles = listOf(
                SyncProfileSnapshot(
                    profile = remoteOlderMetaButNewerWatch,
                    updatedAtEpochMs = 9000L,
                    watchedItems = listOf(remoteWatched)
                )
            )
        )

        val merged = SyncMergeEngine.merge(local = localDoc, remote = remoteDoc, nowEpochMs = 10_000L)
        val mergedSnap = merged.mergedDocument.profiles.single()
        assertEquals("Obývák 4K", mergedSnap.profile.name, "Newer profile rename must not be clobbered by newer watched item")
        assertEquals("#0D9488", mergedSnap.profile.avatarColorHex)
        assertEquals("MOVIE", mergedSnap.profile.avatarIcon)
        assertEquals(1, mergedSnap.watchedItems.size, "Newer watched item from remote must still merge cleanly")
    }

    @Test
    fun profileI18nStringsArePopulatedAcrossAllLanguages() {
        listOf(CzechStrings, SlovakStrings, EnglishStrings).forEach { s ->
            assertTrue(s.profileWhoIsWatching.isNotBlank())
            assertTrue(s.profileManageProfilesTitle.isNotBlank())
            assertTrue(s.profilePinParentalTitle.isNotBlank())
            assertTrue(s.profilePinWrongAttempts(1).isNotBlank())
            assertTrue(s.profilePinWrongAttempts(3).isNotBlank())
            assertTrue(s.profileCountLabel(1).isNotBlank())
            assertTrue(s.profileCountLabel(3).isNotBlank())
            assertTrue(s.profileCountLabel(6).isNotBlank())
            ProfileAvatarCatalog.colorOptions.forEach { opt ->
                assertTrue(s.profileAvatarColorName(opt.id).isNotBlank())
            }
            ProfileAvatarCatalog.iconIds.forEach { id ->
                assertTrue(s.profileAvatarIconName(id).isNotBlank())
            }
        }
    }
}
