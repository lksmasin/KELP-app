package page.kelp

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import page.kelp.core.addon.AddonRegistryManager
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.addon.StremioManifest
import page.kelp.core.platform.getAppDataDirectoryPath
import page.kelp.core.platform.writeTextFile
import page.kelp.core.search.StreamProcessor
import page.kelp.core.search.StreamSortMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AddonOrderAndFileInstallTest {

    private fun mockHttpClient(): HttpClient = HttpClient(MockEngine {
        respond("{}", HttpStatusCode.OK)
    })

    @Test
    fun moveAddonUpAndDownUpdatesPrioritiesAndOrder() = runTest {
        val registry = AddonRegistryManager(mockHttpClient())
        registry.installStremioManifest(
            baseUrl = "https://addon-a.example.org",
            stremioManifest = StremioManifest(id = "addon_a", name = "Addon A"),
            priority = 100
        )
        registry.installStremioManifest(
            baseUrl = "https://addon-b.example.org",
            stremioManifest = StremioManifest(id = "addon_b", name = "Addon B"),
            priority = 90
        )
        registry.installStremioManifest(
            baseUrl = "https://addon-c.example.org",
            stremioManifest = StremioManifest(id = "addon_c", name = "Addon C"),
            priority = 80
        )

        assertEquals(
            listOf("addon_a", "addon_b", "addon_c"),
            registry.installedAddons.value.map { it.manifest.id }
        )

        assertTrue(registry.moveAddonUp("addon_c"))
        assertEquals(
            listOf("addon_a", "addon_c", "addon_b"),
            registry.installedAddons.value.map { it.manifest.id }
        )

        assertTrue(registry.moveAddonDown("addon_a"))
        assertEquals(
            listOf("addon_c", "addon_a", "addon_b"),
            registry.installedAddons.value.map { it.manifest.id }
        )
        assertTrue(registry.installedAddons.value[0].priority > registry.installedAddons.value[1].priority)
        assertTrue(registry.installedAddons.value[1].priority > registry.installedAddons.value[2].priority)
    }

    @Test
    fun sortStreamsByAddonOrderRespectsPriorityWhileKeepingOfflinePinned() {
        val offline = ResolvedStream(
            id = "offline_1",
            url = "/local/movie.mkv",
            title = "Movie.1080p.mkv",
            sourceAddonId = "kelp_offline",
            sourceAddonName = "Offline",
            quality = "1080p",
            resolution = "1080p",
            codecs = "HEVC",
            language = "CZ",
            score = 100
        )
        val fromAddonLow = ResolvedStream(
            id = "low_1",
            url = "https://low.example/1.mkv",
            title = "Movie.2160p.CZ.mkv",
            sourceAddonId = "addon_low",
            sourceAddonName = "Addon Low",
            quality = "2160p",
            resolution = "2160p",
            codecs = "HEVC",
            language = "CZ",
            score = 9000
        )
        val fromAddonHigh = ResolvedStream(
            id = "high_1",
            url = "https://high.example/1.mkv",
            title = "Movie.1080p.EN.mkv",
            sourceAddonId = "addon_high",
            sourceAddonName = "Addon High",
            quality = "1080p",
            resolution = "1080p",
            codecs = "H.264",
            language = "EN",
            score = 3000
        )

        val sorted = StreamProcessor.sortStreams(
            streams = listOf(fromAddonLow, fromAddonHigh, offline),
            sortMode = StreamSortMode.ADDON_ORDER,
            addonPriorityById = mapOf("addon_high" to 200, "addon_low" to 100)
        )
        assertEquals(listOf("offline_1", "high_1", "low_1"), sorted.map { it.id })
    }

    @Test
    fun installDeclarativeJsonFromLocalFileWithUtf8BomSucceeds() = runTest {
        val registry = AddonRegistryManager(mockHttpClient())
        val sampleJson = "\uFEFF" + """
            {
              "manifest": {
                "id": "org.example.local.bom",
                "name": "Local BOM Test Addon",
                "version": "1.0.0",
                "description": "Test addon loaded from local storage"
              },
              "search": {
                "url": "https://example.org/search?q={{query}}",
                "method": "GET",
                "itemsPath": "items",
                "fields": {
                  "name": "title",
                  "identifier": "id"
                }
              },
              "streamUrl": {
                "url": "https://example.org/stream/{{identifier}}",
                "method": "GET",
                "resultPath": "url"
              }
            }
        """.trimIndent()

        val testPath = "${getAppDataDirectoryPath().trimEnd('/', '\\')}/test_local_bom_addon.json"
        assertTrue(writeTextFile(testPath, sampleJson))

        val entry = registry.installAddonAutoDetectFromUrl("file://$testPath")
        assertEquals("org.example.local.bom", entry.manifest.id)
        assertEquals("Local BOM Test Addon", entry.manifest.name)
    }
}
