package page.kelp.core.addon

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import page.kelp.core.platform.readTextFileOrNull

@Serializable
data class InstalledAddonEntry(
    val manifest: AddonManifest,
    val enabled: Boolean = true,
    val priority: Int = 100,
    val rawConfigJson: String? = null,
    val credentials: Map<String, String> = emptyMap(),
    val isAuthenticated: Boolean = false,
    val sourceUrl: String? = null
)

/**
 * Dynamic, in-app addon registry and lifecycle manager.
 * Allows users to install, remove, enable/disable, authenticate, and reorder:
 * - Original KELP Declarative JSON Addons (`AddonDefinition` from URL, local `.json` file, or pasted JSON)
 * - Stremio Addon Protocol v3 manifests (`manifest.json` or `stremio://` links)
 * - WebDAV servers and local disk folders
 * at runtime without touching the binary.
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
     * Auto-detects whether a remote URL points to an Original KELP Declarative JSON Addon
     * (`manifest` + `search`/`streamUrl`) or a Stremio v3 `manifest.json` (`id`, `name`, `resources`/`catalogs`),
     * and installs the appropriate resolver.
     */
    suspend fun installAddonAutoDetectFromUrl(
        url: String,
        priority: Int = 95
    ): InstalledAddonEntry {
        val cleanUrl = url.trim().let {
            if (it.startsWith("stremio://", ignoreCase = true)) {
                "https://" + it.substring("stremio://".length)
            } else {
                it
            }
        }
        val response = httpClient.get(cleanUrl)
        val rawText = response.bodyAsText()
        val rootObj = json.parseToJsonElement(rawText) as? JsonObject

        return if (rootObj != null && rootObj.containsKey("manifest") &&
            (rootObj.containsKey("search") || rootObj.containsKey("streamUrl"))
        ) {
            installDeclarativeJsonAddon(
                rawDefinitionJson = rawText,
                priority = priority,
                sourceUrl = cleanUrl
            )
        } else {
            installStremioAddonFromUrl(manifestOrBaseUrl = url, priority = priority)
        }
    }

    /**
     * Installs an Original KELP Declarative JSON Addon from a remote URL (`http://` or `https://`).
     */
    suspend fun installKelpJsonAddonFromUrl(
        url: String,
        priority: Int = 85,
        credentials: Map<String, String> = emptyMap()
    ): InstalledAddonEntry {
        val cleanUrl = url.trim()
        require(cleanUrl.startsWith("http://", ignoreCase = true) || cleanUrl.startsWith("https://", ignoreCase = true)) {
            "Neplatná URL – musí začínat http:// nebo https://"
        }
        val response = httpClient.get(cleanUrl)
        require(response.status.value == 200) {
            "Server vrátil chybu ${response.status.value}"
        }
        val rawDefinitionJson = response.bodyAsText()
        return installDeclarativeJsonAddon(
            rawDefinitionJson = rawDefinitionJson,
            priority = priority,
            credentials = credentials,
            sourceUrl = cleanUrl
        )
    }

    /**
     * Installs an Original KELP Declarative JSON Addon from a local `.json` file on disk.
     */
    suspend fun installKelpJsonAddonFromFile(
        filePath: String,
        priority: Int = 85,
        credentials: Map<String, String> = emptyMap()
    ): InstalledAddonEntry {
        val rawDefinitionJson = readTextFileOrNull(filePath.trim())
            ?: throw IllegalArgumentException("Soubor nelze přečíst nebo neexistuje: $filePath")
        return installDeclarativeJsonAddon(
            rawDefinitionJson = rawDefinitionJson,
            priority = priority,
            credentials = credentials,
            sourceUrl = filePath.trim()
        )
    }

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
            priority = priority,
            isAuthenticated = true,
            sourceUrl = manifestOrBaseUrl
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
            priority = priority,
            isAuthenticated = true,
            sourceUrl = baseUrl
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
        return registerResolver(
            resolver = resolver,
            priority = priority,
            credentials = creds,
            isAuthenticated = true,
            sourceUrl = baseUrl
        )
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
        return registerResolver(
            resolver = resolver,
            priority = priority,
            isAuthenticated = true
        )
    }

    /**
     * Installs a declarative JSON pipeline addon (Original KELP format) from its raw JSON definition.
     */
    suspend fun installDeclarativeJsonAddon(
        rawDefinitionJson: String,
        priority: Int = 85,
        credentials: Map<String, String> = emptyMap(),
        sourceUrl: String? = null
    ): InstalledAddonEntry {
        val def = json.decodeFromString<DeclarativeAddonDefinition>(rawDefinitionJson)
        val resolver = DeclarativeJsonAddonResolver(
            httpClient = httpClient,
            definition = def,
            priority = priority,
            sourceUrl = sourceUrl,
            json = json
        )
        val authed = if (credentials.isNotEmpty()) {
            resolver.authenticate(credentials)
        } else {
            resolver.isAuthenticated()
        }
        return registerResolver(
            resolver = resolver,
            rawConfigJson = rawDefinitionJson,
            priority = priority,
            credentials = credentials,
            isAuthenticated = authed,
            sourceUrl = sourceUrl
        )
    }

    /**
     * Authenticates an installed addon with user-supplied credentials (`auth.fields`).
     */
    suspend fun authenticateAddon(
        addonId: String,
        credentials: Map<String, String>
    ): Boolean = mutex.withLock {
        val resolver = resolversById[addonId] ?: return@withLock false
        val ok = resolver.authenticate(credentials)
        _installedAddons.value = _installedAddons.value.map {
            if (it.manifest.id == addonId) {
                it.copy(credentials = credentials, isAuthenticated = ok)
            } else {
                it
            }
        }
        ok
    }

    /**
     * Logs out an installed addon and clears its stored credentials.
     */
    suspend fun logoutAddon(addonId: String) = mutex.withLock {
        val resolver = resolversById[addonId]
        resolver?.logout()
        val requiresAuth = resolver?.manifest?.authFields?.isNotEmpty() == true
        _installedAddons.value = _installedAddons.value.map {
            if (it.manifest.id == addonId) {
                it.copy(credentials = emptyMap(), isAuthenticated = !requiresAuth)
            } else {
                it
            }
        }
    }

    suspend fun registerResolver(
        resolver: MediaSourceResolver,
        rawConfigJson: String? = null,
        priority: Int = resolver.priority,
        credentials: Map<String, String> = emptyMap(),
        enabled: Boolean = true,
        isAuthenticated: Boolean = false,
        sourceUrl: String? = null
    ): InstalledAddonEntry = mutex.withLock {
        resolver.initialize()
        resolversById[resolver.id] = resolver
        val authed = isAuthenticated || runCatching { resolver.isAuthenticated() }.getOrDefault(false)
        val entry = InstalledAddonEntry(
            manifest = resolver.manifest,
            enabled = enabled,
            priority = priority,
            rawConfigJson = rawConfigJson,
            credentials = credentials,
            isAuthenticated = authed,
            sourceUrl = sourceUrl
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
