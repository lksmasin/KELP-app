package page.kelp

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import page.kelp.core.addon.AddonCapability
import page.kelp.core.addon.AddonManifest
import page.kelp.core.addon.AddonProtocolType
import page.kelp.core.addon.InstalledAddonEntry
import page.kelp.core.addon.StremioAddonClient
import page.kelp.core.model.AppProfile
import page.kelp.core.model.LiveTvSource
import page.kelp.core.model.LiveTvSourceType
import page.kelp.core.model.MediaList
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.WatchedItem
import page.kelp.core.model.WatchedStatus
import page.kelp.core.model.WatchedType
import page.kelp.core.storage.KelpStorageRepository
import page.kelp.core.storage.createKelpSqlDriver
import page.kelp.core.sync.EncryptedShortPairDrop
import page.kelp.core.sync.EncryptedSyncEnvelope
import page.kelp.core.sync.KelpSyncDocument
import page.kelp.core.sync.ParsedPairingInput
import page.kelp.core.sync.RelaySyncClient
import page.kelp.core.sync.RemoteOpenCommand
import page.kelp.core.sync.SyncCollectionItemRecord
import page.kelp.core.sync.SyncCrypto
import page.kelp.core.sync.SyncEntityType
import page.kelp.core.sync.SyncMergeEngine
import page.kelp.core.sync.SyncPairingInfo
import page.kelp.core.sync.SyncPlatformKind
import page.kelp.core.sync.SyncProfileSnapshot
import page.kelp.core.sync.SyncSharedSettings
import page.kelp.core.sync.SyncTombstone
import page.kelp.core.sync.createPlatformLanSyncTransport
import page.kelp.ui.encodeQrMatrix
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class KelpSyncTest {

    private val json: Json = StremioAddonClient.DefaultStremioJson

    @Test
    fun testZeroKnowledgeCryptoRoundtripAndTamperRejection() {
        val key = SyncCrypto.generateSyncKeyBase64Url()
        val material = SyncCrypto.deriveVaultMaterial(key)
        assertEquals(32, material.vaultId.length)
        assertEquals(64, material.authToken.length)
        assertEquals(16, material.lanGroupHash.length)
        assertEquals(32, material.encKey256.size)
        assertNotEquals(material.vaultId, material.authToken)

        val doc = KelpSyncDocument(
            sourceDeviceId = "dev_phone_1",
            sourceDeviceName = "Pixel 9",
            sourcePlatform = SyncPlatformKind.ANDROID_MOBILE,
            generatedAtEpochMs = 1_700_000_000_000L,
            profiles = listOf(
                SyncProfileSnapshot(
                    profile = AppProfile(id = "default_profile", name = "Hlavní profil", createdAtEpochMs = 1000L),
                    watchedItems = listOf(
                        WatchedItem(
                            id = "movie_693134",
                            type = WatchedType.MOVIE,
                            tmdbId = 693134,
                            title = "Duna: Část druhá",
                            createdAtEpochMs = 1000L,
                            updatedAtEpochMs = 2000L,
                            status = WatchedStatus.IN_PROGRESS,
                            progress = 0.45,
                            durationSeconds = 9960,
                            watchedDurationSeconds = 4482
                        )
                    )
                )
            ),
            sharedSettings = SyncSharedSettings(updatedAtEpochMs = 5000L, subtitleFontSizeSp = 30)
        )

        val envelope = SyncCrypto.encryptDocument(doc, material)
        val decrypted = SyncCrypto.decryptDocument(envelope, material)
        assertEquals(doc, decrypted)

        // Wrong key must fail authentication tag check
        val wrongMaterial = SyncCrypto.deriveVaultMaterial(SyncCrypto.generateSyncKeyBase64Url())
        assertFails {
            SyncCrypto.decryptDocument(envelope, wrongMaterial)
        }

        // Tampered deviceId (AAD mismatch) must fail authentication
        assertFails {
            SyncCrypto.decryptDocument(envelope.copy(deviceId = "dev_attacker"), material)
        }
    }

    @Test
    fun testPairingQrUriAndShortCodeCrypto() {
        val key = SyncCrypto.generateSyncKeyBase64Url()
        val info = SyncPairingInfo(
            syncKeyBase64Url = key,
            relayBaseUrl = "https://relay.kelp.page",
            lanHost = "192.168.1.42",
            lanPort = 48155,
            senderName = "Obývák TV",
            senderPlatform = SyncPlatformKind.ANDROID_TV
        )
        val qrUri = SyncCrypto.buildPairingQrUri(info)
        // Default relay URL is omitted to keep QR codes compact and easier to scan from TVs
        assertFalse(qrUri.contains("relay="))
        val parsed = SyncCrypto.parsePairingInput(qrUri)
        val direct = assertIs<ParsedPairingInput.DirectPairing>(parsed)
        assertEquals(key, direct.info.syncKeyBase64Url)
        assertEquals("https://relay.kelp.page", direct.info.relayBaseUrl)
        assertEquals("192.168.1.42", direct.info.lanHost)
        assertEquals(48155, direct.info.lanPort)
        assertEquals("Obývák TV", direct.info.senderName)
        assertEquals(SyncPlatformKind.ANDROID_TV, direct.info.senderPlatform)

        // Canonical content hash ignores volatile generatedAtEpochMs timestamp
        val docA = KelpSyncDocument(
            sourceDeviceId = "dev_1",
            sourceDeviceName = "TV",
            sourcePlatform = SyncPlatformKind.ANDROID_TV,
            generatedAtEpochMs = 1_000L
        )
        val docB = docA.copy(generatedAtEpochMs = 9_999_999L)
        assertEquals(SyncCrypto.computeDocumentContentHash(docA), SyncCrypto.computeDocumentContentHash(docB))
        val docC = docA.copy(sharedSettings = SyncSharedSettings(subtitleFontSizeSp = 30))
        assertNotEquals(SyncCrypto.computeDocumentContentHash(docA), SyncCrypto.computeDocumentContentHash(docC))

        // Short 6-char code roundtrip
        val shortCode = SyncCrypto.generateShortPairCode()
        val parsedShort = assertIs<ParsedPairingInput.ShortRelayCode>(SyncCrypto.parsePairingInput(shortCode))
        assertEquals(6, parsedShort.normalizedCode.length)

        val encryptedDrop = SyncCrypto.encryptShortPairDrop(info, shortCode)
        val decryptedInfo = SyncCrypto.decryptShortPairDrop(encryptedDrop, parsedShort.normalizedCode)
        assertEquals(info, decryptedInfo)

        // Vector QR matrix generation must work on JVM/Android
        val matrix = encodeQrMatrix(qrUri)
        assertNotNull(matrix)
        assertTrue(matrix.size >= 21)
    }

    @Test
    fun testMergeEngineLwwAndTombstoneDeletionPropagation() {
        val movie1 = MediaSummary(id = "tmdb:100", tmdbId = 100, title = "Film A", type = MediaType.MOVIE)
        val movie2 = MediaSummary(id = "tmdb:200", tmdbId = 200, title = "Film B", type = MediaType.MOVIE)

        val localDiskAddon = InstalledAddonEntry(
            manifest = AddonManifest(
                id = "local_disk_1",
                name = "Místní složka",
                version = "1.0",
                protocolType = AddonProtocolType.LOCAL_DISK,
                endpointUrl = "/mnt/movies",
                capabilities = setOf(AddonCapability.STREAM)
            )
        )
        val stremioAddon = InstalledAddonEntry(
            manifest = AddonManifest(
                id = "stremio_addon_1",
                name = "Veřejný katalog",
                version = "1.0",
                protocolType = AddonProtocolType.STREMIO_V3,
                endpointUrl = "https://example.org/manifest.json",
                capabilities = setOf(AddonCapability.STREAM)
            )
        )

        val localDoc = KelpSyncDocument(
            sourceDeviceId = "dev_tv",
            sourceDeviceName = "TV",
            sourcePlatform = SyncPlatformKind.ANDROID_TV,
            generatedAtEpochMs = 10_000L,
            profiles = listOf(
                SyncProfileSnapshot(
                    profile = AppProfile(id = "default_profile", name = "Hlavní profil", createdAtEpochMs = 1_000L),
                    updatedAtEpochMs = 10_000L,
                    watchedItems = listOf(
                        WatchedItem(
                            id = "movie_100",
                            type = WatchedType.MOVIE,
                            tmdbId = 100,
                            title = "Film A",
                            createdAtEpochMs = 1_000L,
                            updatedAtEpochMs = 5_000L,
                            status = WatchedStatus.IN_PROGRESS,
                            progress = 0.25,
                            durationSeconds = 6000,
                            watchedDurationSeconds = 1500
                        )
                    ),
                    mediaLists = listOf(
                        MediaList(id = "favorites", name = "Oblíbené", updatedAtEpochMs = 5_000L)
                    ),
                    listItems = listOf(
                        SyncCollectionItemRecord("favorites", 2_000L, movie1),
                        SyncCollectionItemRecord("favorites", 3_000L, movie2)
                    ),
                    addons = listOf(localDiskAddon)
                )
            ),
            liveTvSources = listOf(
                LiveTvSource(id = "local_m3u", name = "Lokální M3U", url = "/tmp/tv.m3u", isLocal = true, type = LiveTvSourceType.M3U)
            ),
            liveTvUpdatedAtEpochMs = 5_000L,
            sharedSettings = SyncSharedSettings(updatedAtEpochMs = 4_000L, subtitleFontSizeSp = 24)
        )

        // Phone finished Film A, deleted Film B from favorites, added a Stremio addon & remote Live TV source, changed subtitles
        val remoteDoc = KelpSyncDocument(
            sourceDeviceId = "dev_phone",
            sourceDeviceName = "Telefon",
            sourcePlatform = SyncPlatformKind.ANDROID_MOBILE,
            generatedAtEpochMs = 20_000L,
            profiles = listOf(
                SyncProfileSnapshot(
                    profile = AppProfile(id = "default_profile", name = "Hlavní profil", createdAtEpochMs = 1_000L),
                    updatedAtEpochMs = 20_000L,
                    watchedItems = listOf(
                        WatchedItem(
                            id = "movie_100",
                            type = WatchedType.MOVIE,
                            tmdbId = 100,
                            title = "Film A",
                            createdAtEpochMs = 1_000L,
                            updatedAtEpochMs = 18_000L,
                            status = WatchedStatus.WATCHED,
                            progress = 1.0,
                            durationSeconds = 6000,
                            watchedDurationSeconds = 6000
                        )
                    ),
                    mediaLists = listOf(
                        MediaList(id = "favorites", name = "Oblíbené", updatedAtEpochMs = 19_000L)
                    ),
                    listItems = listOf(
                        SyncCollectionItemRecord("favorites", 2_000L, movie1)
                    ),
                    addons = listOf(stremioAddon)
                )
            ),
            liveTvSources = listOf(
                LiveTvSource(id = "remote_m3u", name = "IPTV", url = "https://example.org/playlist.m3u", isLocal = false, type = LiveTvSourceType.M3U)
            ),
            liveTvUpdatedAtEpochMs = 19_000L,
            sharedSettings = SyncSharedSettings(updatedAtEpochMs = 19_500L, subtitleFontSizeSp = 30),
            tombstones = listOf(
                SyncTombstone(
                    entityType = SyncEntityType.COLLECTION_ITEM,
                    profileId = "default_profile",
                    entityKey = "favorites:tmdb:200",
                    deletedAtEpochMs = 19_000L
                )
            )
        )

        val outcome = SyncMergeEngine.merge(localDoc, remoteDoc, nowEpochMs = 25_000L)
        assertTrue(outcome.hasAnyChanges)
        val mergedProfile = outcome.mergedDocument.profiles.first { it.profile.id == "default_profile" }

        // Watched item upgraded to WATCHED from phone
        assertEquals(WatchedStatus.WATCHED, mergedProfile.watchedItems.first { it.id == "movie_100" }.status)
        // Film B deleted via tombstone must NOT resurrect
        assertEquals(listOf("tmdb:100"), mergedProfile.listItems.map { it.summary.id })
        // Local disk addon preserved AND remote Stremio addon added
        assertEquals(setOf("local_disk_1", "stremio_addon_1"), mergedProfile.addons.map { it.manifest.id }.toSet())
        // Local M3U preserved AND remote M3U added
        assertEquals(setOf("local_m3u", "remote_m3u"), outcome.mergedDocument.liveTvSources.map { it.id }.toSet())
        // Newer shared settings won
        assertTrue(outcome.settingsUpdated)
        assertEquals(30, outcome.mergedDocument.sharedSettings.subtitleFontSizeSp)
    }

    @Test
    fun testRepositorySyncSnapshotAndTombstonePersistence() {
        val repo = KelpStorageRepository(driver = createKelpSqlDriver(inMemory = true))
        val film = MediaSummary(id = "tmdb:555", tmdbId = 555, title = "Matrix", type = MediaType.MOVIE)

        repo.addToWatchlist(film)
        assertTrue(repo.watchlistItems.value.any { it.id == "tmdb:555" })

        repo.removeFromWatchlist("tmdb:555")
        assertFalse(repo.watchlistItems.value.any { it.id == "tmdb:555" })

        val (snaps, tombstones) = repo.exportAllProfilesSyncSnapshots()
        assertEquals(1, snaps.size)
        assertTrue(tombstones.any { it.entityType == SyncEntityType.COLLECTION_ITEM && it.entityKey == "favorites:tmdb:555" })
    }

    @Test
    fun testRelaySyncClientVaultAndShortCodeEndpoints() = runTest {
        val vaultStore = mutableMapOf<String, String>()
        val pairStore = mutableMapOf<String, String>()

        val mockEngine = MockEngine { req ->
            val path = req.url.encodedPath
            when {
                path.startsWith("/v1/vault/") && path.endsWith("/devices") -> {
                    val entries = vaultStore.keys.joinToString(",") { devId ->
                        """{"deviceId":"$devId","etag":"etag_$devId","updatedAtEpochMs":1000}"""
                    }
                    respond(
                        content = """{"devices":[$entries]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    )
                }
                path.startsWith("/v1/vault/") && req.method.value == "PUT" -> {
                    val devId = path.substringAfterLast('/')
                    vaultStore[devId] = (req.body as? TextContent)?.text.orEmpty()
                    respond("""{"ok":true}""", HttpStatusCode.OK)
                }
                path.startsWith("/v1/vault/") && req.method.value == "GET" -> {
                    val devId = path.substringAfterLast('/')
                    val body = vaultStore[devId]
                    if (body != null) {
                        respond(
                            content = body,
                            status = HttpStatusCode.OK,
                            headers = headersOf(
                                HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                                HttpHeaders.ETag to listOf("etag_$devId")
                            )
                        )
                    } else {
                        respond("""{"error":"not_found"}""", HttpStatusCode.NotFound)
                    }
                }
                path.startsWith("/v1/pair/") && req.method.value == "POST" -> {
                    val slot = path.substringAfterLast('/')
                    pairStore[slot] = (req.body as? TextContent)?.text.orEmpty()
                    respond("""{"ok":true}""", HttpStatusCode.OK)
                }
                path.startsWith("/v1/pair/") && req.method.value == "GET" -> {
                    val slot = path.substringAfterLast('/')
                    val body = pairStore.remove(slot)
                    if (body != null) {
                        respond(
                            content = body,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                        )
                    } else {
                        respond("""{"error":"not_found"}""", HttpStatusCode.NotFound)
                    }
                }
                else -> respond("""{"error":"unknown"}""", HttpStatusCode.NotFound)
            }
        }

        val client = RelaySyncClient(HttpClient(mockEngine))
        val key = SyncCrypto.generateSyncKeyBase64Url()
        val material = SyncCrypto.deriveVaultMaterial(key)

        // Deposit & claim short code
        val pairInfo = SyncPairingInfo(syncKeyBase64Url = key, relayBaseUrl = "https://relay.kelp.page", senderName = "TV")
        val shortCode = client.depositShortPairCode("https://relay.kelp.page", pairInfo)
        assertNotNull(shortCode)
        val claimed = client.claimShortPairCode("https://relay.kelp.page", shortCode)
        assertEquals(pairInfo, claimed)

        // Upload, list, download encrypted device blob
        val doc = KelpSyncDocument(
            sourceDeviceId = "dev_a",
            sourceDeviceName = "Linux PC",
            sourcePlatform = SyncPlatformKind.DESKTOP,
            generatedAtEpochMs = 9_999L
        )
        val env = SyncCrypto.encryptDocument(doc, material)
        assertTrue(client.uploadDeviceEnvelope("https://relay.kelp.page", material, env))
        val list = client.listVaultDevices("https://relay.kelp.page", material)
        assertNotNull(list)
        assertEquals(listOf("dev_a"), list.map { it.deviceId })

        val downloaded = client.downloadDeviceEnvelope("https://relay.kelp.page", material, "dev_a")
        assertNotNull(downloaded)
        assertEquals(doc, SyncCrypto.decryptDocument(downloaded.first, material))
    }

    @Test
    fun testLanLoopbackExchangeAndRemoteOpen() = runTest {
        val transport = createPlatformLanSyncTransport()
        val key = SyncCrypto.generateSyncKeyBase64Url()
        val material = SyncCrypto.deriveVaultMaterial(key)

        val serverDoc = KelpSyncDocument(
            sourceDeviceId = "dev_tv_loopback",
            sourceDeviceName = "TV",
            sourcePlatform = SyncPlatformKind.ANDROID_TV,
            generatedAtEpochMs = 42_000L
        )
        var receivedRemoteTitle: String? = null

        val handle = transport.startServer(
            preferredPort = 0,
            beaconProvider = { null },
            onExchangeRequest = { incoming ->
                SyncCrypto.decryptDocument(incoming, material)
                SyncCrypto.encryptDocument(serverDoc, material)
            },
            onRemoteOpenRequest = { incoming ->
                val cmd = SyncCrypto.decryptRemoteOpen(incoming, material)
                receivedRemoteTitle = cmd.summary.title
                true
            },
            onPeerDiscovered = { _, _ -> }
        )
        assertNotNull(handle)
        try {
            val clientDoc = KelpSyncDocument(
                sourceDeviceId = "dev_mobile_loopback",
                sourceDeviceName = "Telefon",
                sourcePlatform = SyncPlatformKind.ANDROID_MOBILE,
                generatedAtEpochMs = 43_000L
            )
            val reply = transport.exchangeWithPeer(
                host = "127.0.0.1",
                port = handle.boundPort,
                localEnvelope = SyncCrypto.encryptDocument(clientDoc, material)
            )
            assertNotNull(reply)
            assertEquals("dev_tv_loopback", SyncCrypto.decryptDocument(reply, material).sourceDeviceId)

            val openCmd = RemoteOpenCommand(
                summary = MediaSummary(id = "tmdb:693134", tmdbId = 693134, title = "Duna: Část druhá", type = MediaType.MOVIE),
                senderDeviceName = "Telefon",
                sentAtEpochMs = 44_000L
            )
            val sent = transport.sendRemoteOpen(
                host = "127.0.0.1",
                port = handle.boundPort,
                envelope = SyncCrypto.encryptRemoteOpen(openCmd, "dev_mobile_loopback", material)
            )
            assertTrue(sent)
            assertEquals("Duna: Část druhá", receivedRemoteTitle)
        } finally {
            handle.stop()
        }
    }
}
