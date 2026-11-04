package page.kelp.core.addon

import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class InstalledAddonEntry(
    val manifest: AddonManifest,
    val enabled: Boolean = true,
    val priority: Int = 100,
    val rawConfigJson: String? = null,
    val credentials: Map<String, String> = emptyMap()
)

/**
 * Dynamic, in-app addon registry and lifecycle manager.
 * Allows users to install, remove, enable/disable, and reorder Stremio v3 manifests,
 * WebDAV servers, local disk folders, and declarative JSON resolvers at runtime without touching the binary.
 */
class AddonRegistryManager(
    private val httpClient: HttpClient,
    private val json: Json = StremioAddonClient.DefaultStremioJson
) {
    private val mutex = Mutex()
    private val resolversById = linkedMapOf<String, MediaSourceResolver>()
    private val _installedAddons = MutableStateFlow<List<InstalledAddonEntry>>(emptyList())

    val installedAddons: StateFlow<List<InstalledAddonEntry>> = _installedAddons.asStateFlow()

    /**
     * Installs a Stremio v3 addon from its remote `manifest.json` URL (or `stremio://` link).
     */
    suspend fun installStremioAddonFromUrl(
        manifestOrBaseUrl: String,
        priority: Int = 100
    ): InstalledAddonEntry {
        val client = StremioAddonClient.fetchAndCreate(
            httpClient = httpClient,
            manifestOrBaseUrl = manifestOrBaseUrl,
            priority = priority,
            json = json
        )
        return registerResolver(
            resolver = client,
            rawConfigJson = json.encodeToString(StremioManifest.serializer(), client.rawStremioManifest),
            priority = priority
        )
    }

    /**
     * Installs a Stremio v3 addon directly from an already fetched `StremioManifest` + base URL.
     */
    suspend fun installStremioManifest(
        baseUrl: String,
        stremioManifest: StremioManifest,
        priority: Int = 100
    ): InstalledAddonEntry {
        val client = StremioAddonClient(
            httpClient = httpClient,
            baseUrl = StremioAddonClient.normalizeBaseUrl(baseUrl),
            stremioManifest = stremioManifest,
            priority = priority,
            json = json
        )
        return registerResolver(
            resolver = client,
            rawConfigJson = json.encodeToString(StremioManifest.serializer(), stremioManifest),
            priority = priority
        )
    }

    /**
     * Installs a user-configured HTTP/WebDAV media source.
     */
    suspend fun installWebDavSource(
        id: String,
        name: String,
        baseUrl: String,
        username: String? = null,
        password: String? = null,
        priority: Int = 90
    ): InstalledAddonEntry {
        val resolver = WebDavMediaSourceResolver(
            httpClient = httpClient,
            serverId = id,
            displayName = name,
            baseUrl = baseUrl,
            priority = priority,
            username = username,
            password = password
        )
        val creds = buildMap {
            if (!username.isNullOrBlank()) put("username", username)
            if (!password.isNullOrBlank()) put("password", password)
        }
        return registerResolver(resolver = resolver, priority = priority, credentials = creds)
    }

    /**
     * Installs a local disk directory source.
     */
    suspend fun installLocalDiskSource(
        id: String = "local_disk",
        name: String = "Local Storage",
        directoryPaths: List<String>,
        priority: Int = 110
    ): InstalledAddonEntry {
        val resolver = LocalDiskMediaSourceResolver(
            sourceId = id,
            displayName = name,
            directoryPaths = directoryPaths,
            priority = priority
        )
        return registerResolver(resolver = resolver, priority = priority)
    }

    /**
     * Installs a declarative JSON pipeline addon from its raw JSON definition.
     */
    suspend fun installDeclarativeJsonAddon(
        rawDefinitionJson: String,
        priority: Int = 80,
        credentials: Map<String, String> = emptyMap()
    ): InstalledAddonEntry {
        val def = json.decodeFromString<DeclarativeAddonDefinition>(rawDefinitionJson)
        val resolver = DeclarativeJsonAddonResolver(
            httpClient = httpClient,
            definition = def,
            priority = priority,
            json = json
        )
        if (credentials.isNotEmpty()) {
            resolver.authenticate(credentials)
        }
        return registerResolver(
            resolver = resolver,
            rawConfigJson = rawDefinitionJson,
            priority = priority,
            credentials = credentials
        )
    }

    suspend fun registerResolver(
        resolver: MediaSourceResolver,
        rawConfigJson: String? = null,
        priority: Int = resolver.priority,
        credentials: Map<String, String> = emptyMap(),
        enabled: Boolean = true
    ): InstalledAddonEntry = mutex.withLock {
        resolver.initialize()
        resolversById[resolver.id] = resolver
        val entry = InstalledAddonEntry(
            manifest = resolver.manifest,
            enabled = enabled,
            priority = priority,
            rawConfigJson = rawConfigJson,
            credentials = credentials
        )
        val updated = _installedAddons.value
            .filterNot { it.manifest.id == resolver.id }
            .plus(entry)
            .sortedByDescending { it.priority }
        _installedAddons.value = updated
        entry
    }

    suspend fun setAddonEnabled(addonId: String, enabled: Boolean) = mutex.withLock {
        _installedAddons.value = _installedAddons.value.map {
            if (it.manifest.id == addonId) it.copy(enabled = enabled) else it
        }
    }

    suspend fun updateAddonPriority(addonId: String, newPriority: Int) = mutex.withLock {
        _installedAddons.value = _installedAddons.value.map {
            if (it.manifest.id == addonId) it.copy(priority = newPriority) else it
        }.sortedByDescending { it.priority }
    }

    suspend fun uninstallAddon(addonId: String) = mutex.withLock {
        resolversById.remove(addonId)?.dispose()
        _installedAddons.value = _installedAddons.value.filterNot { it.manifest.id == addonId }
    }

    /**
     * Returns all enabled `MediaSourceResolver` instances sorted by descending user priority.
     */
    fun getActiveResolvers(): List<MediaSourceResolver> {
        val activeEntries = _installedAddons.value
            .filter { it.enabled }
            .sortedByDescending { it.priority }
        return activeEntries.mapNotNull { resolversById[it.manifest.id] }
    }

    fun getResolverById(addonId: String): MediaSourceResolver? = resolversById[addonId]
}
