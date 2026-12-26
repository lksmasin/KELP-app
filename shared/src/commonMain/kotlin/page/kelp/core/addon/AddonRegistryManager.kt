package page.kelp.core.addon

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.decodeURLPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import page.kelp.core.platform.LocalMediaFileEntry
import page.kelp.core.platform.getAppDataDirectoryPath
import page.kelp.core.platform.readTextFileOrNull
import page.kelp.core.platform.scanLocalMediaDirectory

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
    private val json: Json = StremioAddonClient.DefaultStremioJson,
    var onAddonSaved: ((InstalledAddonEntry) -> Unit)? = null,
    var onAddonRemoved: ((String) -> Unit)? = null
) {
    private val mutex = Mutex()
    private val resolversById = linkedMapOf<String, MediaSourceResolver>()
    private val _installedAddons = MutableStateFlow<List<InstalledAddonEntry>>(emptyList())

    val installedAddons: StateFlow<List<InstalledAddonEntry>> = _installedAddons.asStateFlow()

    /**
     * Auto-detects whether the input is:
     * - Raw pasted KELP Declarative JSON (`{ "manifest": ... }`)
     * - A local `.json` file path (`/path/to/addon.json`, `file:///...`, or `C:\...`)
     * - A remote URL pointing to a KELP Declarative JSON Addon (`manifest` + `search`/`streamUrl`)
     * - A Stremio v3 `manifest.json` URL (or base URL / `stremio://` link)
     * and installs the appropriate resolver.
     */
    suspend fun installAddonAutoDetectFromUrl(
        url: String,
        priority: Int = 95
    ): InstalledAddonEntry {
        val trimmed = url.trim().removePrefix("\uFEFF").trim()
        // 1. Pasted raw KELP JSON definition
        if (trimmed.startsWith("{")) {
            return installDeclarativeJsonAddon(
                rawDefinitionJson = trimmed,
                priority = priority
            )
        }
        // 2. Local JSON file path or Android SAF content:// URI
        val isLocalPath = trimmed.startsWith("content://", ignoreCase = true) ||
            trimmed.startsWith("file://", ignoreCase = true) ||
            trimmed.startsWith("/") ||
            (trimmed.length >= 3 && trimmed[1] == ':' && (trimmed[2] == '\\' || trimmed[2] == '/'))
        if (isLocalPath) {
            val cleanPath = if (trimmed.startsWith("content://", ignoreCase = true)) {
                trimmed
            } else {
                normalizeLocalFilePath(trimmed)
            }
            return installKelpJsonAddonFromFile(filePath = cleanPath, priority = priority)
        }

        val cleanUrl = if (trimmed.startsWith("stremio://", ignoreCase = true)) {
            "https://" + trimmed.substring("stremio://".length)
        } else {
            trimmed
        }
        val response = httpClient.get(cleanUrl)
        if (response.status.value !in 200..299) {
            // Base Stremio URLs (without /manifest.json) may return 404 on root; let Stremio client try /manifest.json
            if (!cleanUrl.endsWith(".json", ignoreCase = true)) {
                return installStremioAddonFromUrl(manifestOrBaseUrl = trimmed, priority = priority)
            }
            throw IllegalArgumentException(
                page.kelp.core.i18n.KelpI18n.current.errServerHttp(response.status.value)
            )
        }
        val rawText = response.bodyAsText()
        val rootObj = runCatching { json.parseToJsonElement(rawText) as? JsonObject }.getOrNull()

        return if (rootObj != null && rootObj.containsKey("manifest") &&
            (rootObj.containsKey("search") || rootObj.containsKey("streamUrl"))
        ) {
            installDeclarativeJsonAddon(
                rawDefinitionJson = rawText,
                priority = priority,
                sourceUrl = cleanUrl
            )
        } else {
            installStremioAddonFromUrl(manifestOrBaseUrl = trimmed, priority = priority)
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
            page.kelp.core.i18n.KelpI18n.current.errInvalidUrlScheme
        }
        val response = httpClient.get(cleanUrl)
        require(response.status.value == 200) {
            page.kelp.core.i18n.KelpI18n.current.errServerHttp(response.status.value)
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
        val rawDefinitionJson = readTextFileOrNull(filePath.trim())?.removePrefix("\uFEFF")?.trim()
            ?: throw IllegalArgumentException(page.kelp.core.i18n.KelpI18n.current.errFileUnreadable(filePath))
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
        name: String = page.kelp.core.i18n.KelpI18n.current.localStorageName,
        directoryPaths: List<String>,
        priority: Int = 110,
        persist: Boolean = true
    ): InstalledAddonEntry {
        val cleanedDirs = directoryPaths.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val resolver = LocalDiskMediaSourceResolver(
            sourceId = id,
            displayName = name,
            directoryPaths = cleanedDirs,
            priority = priority
        )
        val rawDirsJson = json.encodeToString(ListSerializer(String.serializer()), cleanedDirs)
        return registerResolver(
            resolver = resolver,
            rawConfigJson = rawDirsJson,
            priority = priority,
            isAuthenticated = true,
            persist = persist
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
        val cleanJson = rawDefinitionJson.removePrefix("\uFEFF").trim()
        val def = json.decodeFromString<DeclarativeAddonDefinition>(cleanJson)
        val validationErrors = DeclarativeJsonAddonResolver.validateDefinition(def)
        require(validationErrors.isEmpty()) {
            page.kelp.core.i18n.KelpI18n.current.errInvalidAddonDefinition(validationErrors.joinToString("; "))
        }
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
            rawConfigJson = cleanJson,
            priority = priority,
            credentials = credentials,
            isAuthenticated = authed,
            sourceUrl = sourceUrl
        )
    }

    /**
     * Immediately saves partial or complete credentials for an installed addon and persists them to SQLite.
     */
    suspend fun saveAddonCredentials(
        addonId: String,
        credentials: Map<String, String>
    ): InstalledAddonEntry? = mutex.withLock {
        (resolversById[addonId] as? DeclarativeJsonAddonResolver)?.updateCredentials(credentials)
        var updatedEntry: InstalledAddonEntry? = null
        _installedAddons.value = _installedAddons.value.map {
            if (it.manifest.id == addonId) {
                it.copy(credentials = credentials).also { u -> updatedEntry = u }
            } else {
                it
            }
        }
        updatedEntry?.let { onAddonSaved?.invoke(it) }
        updatedEntry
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
        var updatedEntry: InstalledAddonEntry? = null
        _installedAddons.value = _installedAddons.value.map {
            if (it.manifest.id == addonId) {
                it.copy(credentials = credentials, isAuthenticated = ok).also { u -> updatedEntry = u }
            } else {
                it
            }
        }
        updatedEntry?.let { onAddonSaved?.invoke(it) }
        ok
    }

    /**
     * Logs out an installed addon and clears its stored credentials.
     */
    suspend fun logoutAddon(addonId: String) = mutex.withLock {
        val resolver = resolversById[addonId]
        resolver?.logout()
        val requiresAuth = resolver?.manifest?.authFields?.isNotEmpty() == true
        var updatedEntry: InstalledAddonEntry? = null
        _installedAddons.value = _installedAddons.value.map {
            if (it.manifest.id == addonId) {
                it.copy(credentials = emptyMap(), isAuthenticated = !requiresAuth).also { u -> updatedEntry = u }
            } else {
                it
            }
        }
        updatedEntry?.let { onAddonSaved?.invoke(it) }
    }

    suspend fun registerResolver(
        resolver: MediaSourceResolver,
        rawConfigJson: String? = null,
        priority: Int = resolver.priority,
        credentials: Map<String, String> = emptyMap(),
        enabled: Boolean = true,
        isAuthenticated: Boolean = false,
        sourceUrl: String? = null,
        persist: Boolean = true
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
        if (persist) {
            onAddonSaved?.invoke(entry)
        }
        entry
    }

    suspend fun setAddonEnabled(addonId: String, enabled: Boolean) = mutex.withLock {
        var updatedEntry: InstalledAddonEntry? = null
        _installedAddons.value = _installedAddons.value.map {
            if (it.manifest.id == addonId) {
                it.copy(enabled = enabled).also { u -> updatedEntry = u }
            } else {
                it
            }
        }
        updatedEntry?.let { onAddonSaved?.invoke(it) }
    }

    suspend fun updateAddonPriority(addonId: String, newPriority: Int) = mutex.withLock {
        var updatedEntry: InstalledAddonEntry? = null
        _installedAddons.value = _installedAddons.value.map {
            if (it.manifest.id == addonId) {
                it.copy(priority = newPriority).also { u -> updatedEntry = u }
            } else {
                it
            }
        }.sortedByDescending { it.priority }
        updatedEntry?.let { onAddonSaved?.invoke(it) }
    }

    /**
     * Moves an installed addon one position higher in priority order and persists the updated order.
     */
    suspend fun moveAddonUp(addonId: String): Boolean {
        val current = _installedAddons.value
        val idx = current.indexOfFirst { it.manifest.id == addonId }
        if (idx <= 0) return false
        val reorderedIds = current.map { it.manifest.id }.toMutableList()
        val moved = reorderedIds.removeAt(idx)
        reorderedIds.add(idx - 1, moved)
        return reorderAddons(reorderedIds)
    }

    /**
     * Moves an installed addon one position lower in priority order and persists the updated order.
     */
    suspend fun moveAddonDown(addonId: String): Boolean {
        val current = _installedAddons.value
        val idx = current.indexOfFirst { it.manifest.id == addonId }
        if (idx < 0 || idx >= current.lastIndex) return false
        val reorderedIds = current.map { it.manifest.id }.toMutableList()
        val moved = reorderedIds.removeAt(idx)
        reorderedIds.add(idx + 1, moved)
        return reorderAddons(reorderedIds)
    }

    /**
     * Reassigns deterministic descending priorities (`1000, 990, 980, ...`) matching [orderedIds]
     * and persists every modified addon entry so ordering survives restarts and syncs across devices.
     */
    suspend fun reorderAddons(orderedIds: List<String>): Boolean = mutex.withLock {
        val current = _installedAddons.value
        if (current.size <= 1) return@withLock false
        val byId = current.associateBy { it.manifest.id }
        val finalOrder = buildList {
            for (id in orderedIds) {
                byId[id]?.let { add(it) }
            }
            for (entry in current) {
                if (none { it.manifest.id == entry.manifest.id }) {
                    add(entry)
                }
            }
        }
        val modified = mutableListOf<InstalledAddonEntry>()
        val renumbered = finalOrder.mapIndexed { idx, entry ->
            val targetPriority = (1000 - idx * 10).coerceAtLeast(10)
            if (entry.priority != targetPriority) {
                entry.copy(priority = targetPriority).also { modified += it }
            } else {
                entry
            }
        }
        if (modified.isEmpty()) return@withLock false
        _installedAddons.value = renumbered
        modified.forEach { onAddonSaved?.invoke(it) }
        true
    }

    suspend fun uninstallAddon(addonId: String) = mutex.withLock {
        resolversById.remove(addonId)?.dispose()
        _installedAddons.value = _installedAddons.value.filterNot { it.manifest.id == addonId }
        onAddonRemoved?.invoke(addonId)
    }

    suspend fun clearAllInMemory() = mutex.withLock {
        resolversById.values.forEach { runCatching { it.dispose() } }
        resolversById.clear()
        _installedAddons.value = emptyList()
    }

    suspend fun restorePersistedAddons(entries: List<InstalledAddonEntry>) {
        mutex.withLock {
            resolversById.values.forEach { runCatching { it.dispose() } }
            resolversById.clear()
            _installedAddons.value = emptyList()
        }
        for (entry in entries) {
            if (entry.manifest.protocolType == AddonProtocolType.LOCAL_DISK) {
                val dirs = runCatching {
                    val raw = entry.rawConfigJson
                    if (!raw.isNullOrBlank()) {
                        json.decodeFromString(ListSerializer(String.serializer()), raw)
                    } else {
                        listOfNotNull(entry.manifest.endpointUrl.takeIf { it.isNotBlank() })
                    }
                }.getOrDefault(listOfNotNull(entry.manifest.endpointUrl.takeIf { it.isNotBlank() }))
                if (dirs.isNotEmpty()) {
                    val resolver = LocalDiskMediaSourceResolver(
                        sourceId = entry.manifest.id,
                        displayName = entry.manifest.name,
                        directoryPaths = dirs,
                        priority = entry.priority
                    )
                    registerResolver(
                        resolver = resolver,
                        rawConfigJson = json.encodeToString(ListSerializer(String.serializer()), dirs),
                        priority = entry.priority,
                        enabled = entry.enabled,
                        isAuthenticated = true,
                        persist = false
                    )
                }
                continue
            }
            if (entry.manifest.protocolType == AddonProtocolType.WEBDAV) {
                val baseUrl = entry.sourceUrl ?: entry.manifest.endpointUrl
                if (baseUrl.isNotBlank()) {
                    val resolver = WebDavMediaSourceResolver(
                        httpClient = httpClient,
                        serverId = entry.manifest.id,
                        displayName = entry.manifest.name,
                        baseUrl = baseUrl,
                        priority = entry.priority,
                        username = entry.credentials["username"],
                        password = entry.credentials["password"],
                        bearerToken = entry.credentials["token"]
                    )
                    registerResolver(
                        resolver = resolver,
                        priority = entry.priority,
                        credentials = entry.credentials,
                        enabled = entry.enabled,
                        isAuthenticated = true,
                        sourceUrl = baseUrl,
                        persist = false
                    )
                }
                continue
            }
            val raw = entry.rawConfigJson
            if (raw.isNullOrBlank()) continue
            try {
                val rootObj = json.parseToJsonElement(raw) as? JsonObject
                if (rootObj != null && rootObj.containsKey("manifest") &&
                    (rootObj.containsKey("search") || rootObj.containsKey("streamUrl"))
                ) {
                    val def = json.decodeFromString<DeclarativeAddonDefinition>(raw)
                    val resolver = DeclarativeJsonAddonResolver(
                        httpClient = httpClient,
                        definition = def,
                        priority = entry.priority,
                        sourceUrl = entry.sourceUrl,
                        json = json
                    )
                    val authed = if (entry.credentials.isNotEmpty()) {
                        resolver.updateCredentials(entry.credentials)
                        kotlinx.coroutines.withTimeoutOrNull(6_000L) {
                            try {
                                resolver.authenticate(entry.credentials)
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (_: Throwable) {
                                null
                            }
                        } ?: entry.isAuthenticated
                    } else {
                        resolver.isAuthenticated()
                    }
                    registerResolver(
                        resolver = resolver,
                        rawConfigJson = raw,
                        priority = entry.priority,
                        credentials = entry.credentials,
                        enabled = entry.enabled,
                        isAuthenticated = authed,
                        sourceUrl = entry.sourceUrl,
                        persist = false
                    )
                } else if (!entry.sourceUrl.isNullOrBlank()) {
                    val stremioManifest = json.decodeFromString<StremioManifest>(raw)
                    val client = StremioAddonClient(
                        httpClient = httpClient,
                        baseUrl = StremioAddonClient.normalizeBaseUrl(entry.sourceUrl),
                        stremioManifest = stremioManifest,
                        priority = entry.priority,
                        json = json
                    )
                    registerResolver(
                        resolver = client,
                        rawConfigJson = raw,
                        priority = entry.priority,
                        credentials = entry.credentials,
                        enabled = entry.enabled,
                        isAuthenticated = true,
                        sourceUrl = entry.sourceUrl,
                        persist = false
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Skip malformed persisted addon entry without blocking other entries
            }
        }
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

    companion object {
        private val EXCLUDED_INTERNAL_JSON_NAMES = setOf(
            "kelp_library_backup.json",
            "kelp_full_backup.json",
            "window_state.json",
            "crash_report.json"
        )

        /**
         * Scans common user-accessible directories for `.json` addon files (used as a 10-foot
         * D-pad file browser fallback on Android TV boxes lacking a system document picker).
         */
        fun discoverLocalAddonJsonFiles(): List<LocalMediaFileEntry> {
            val candidateDirs = listOf(
                "/storage/emulated/0/Download",
                "/storage/emulated/0/Downloads",
                "/storage/emulated/0/Documents",
                "/sdcard/Download",
                "/sdcard/Documents",
                "${getAppDataDirectoryPath().trimEnd('/', '\\')}/addons",
                getAppDataDirectoryPath()
            ).distinct()
            val found = mutableListOf<LocalMediaFileEntry>()
            val seenPaths = mutableSetOf<String>()
            for (dir in candidateDirs) {
                val entries = runCatching {
                    scanLocalMediaDirectory(
                        rootPath = dir,
                        allowedExtensions = setOf("json"),
                        maxDepth = 2
                    )
                }.getOrDefault(emptyList())
                for (entry in entries) {
                    val lowerName = entry.name.lowercase()
                    if (lowerName in EXCLUDED_INTERNAL_JSON_NAMES) continue
                    if (entry.sizeBytes <= 0L || entry.sizeBytes > 2L * 1024L * 1024L) continue
                    if (seenPaths.add(entry.absolutePath)) {
                        found += entry
                    }
                }
            }
            return found.sortedBy { it.name.lowercase() }
        }

        internal fun normalizeLocalFilePath(rawInput: String): String {
            val trimmed = rawInput.trim()
            if (!trimmed.startsWith("file://", ignoreCase = true)) return trimmed
            var stripped = trimmed.substring("file://".length)
            if (stripped.startsWith("localhost/", ignoreCase = true)) {
                stripped = stripped.substring("localhost".length)
            }
            val decoded = runCatching { stripped.decodeURLPart() }.getOrDefault(stripped)
            // Handle Windows file:///C:/path -> C:/path
            return if (decoded.length >= 4 && decoded[0] == '/' && decoded[2] == ':' && (decoded[3] == '/' || decoded[3] == '\\')) {
                decoded.substring(1)
            } else {
                decoded
            }
        }
    }
}
