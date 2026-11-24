package page.kelp.core.addon

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.decodeURLQueryComponent
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.platform.currentTimeMillis
import page.kelp.core.platform.md5Bytes
import page.kelp.core.platform.md5Hex
import page.kelp.core.platform.sha1Hex
import page.kelp.core.platform.sha256Hex
import page.kelp.core.search.QueryNormalizer
import kotlin.concurrent.Volatile
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.roundToLong

@Serializable
data class DeclarativeStepDefinition(
    val action: String,
    val method: String = "GET",
    val url: String = "",
    val body: String? = null,
    val contentType: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val responseType: String = "auto",
    val outputs: Map<String, String> = emptyMap(),
    val listElement: String? = null,
    val listPattern: String? = null,
    val itemMapping: Map<String, String> = emptyMap(),
    val itemFilter: Map<String, String> = emptyMap(),
    val excludeWhen: Map<String, String> = emptyMap(),
    val input: String = "",
    val salt: String = "",
    val pattern: String = "",
    val replacement: String = "",
    val output: String = "",
    val value: String = "",
    val variable: String = "",
    val variables: List<String> = emptyList(),
    val steps: List<DeclarativeStepDefinition> = emptyList(),
    val equals: String = "",
    val notEquals: String = "",
    val contains: String = "",
    val notEmpty: Boolean = false,
    val group: Int = 1,
    val dotAll: Boolean = false,
    val optional: Boolean = false,
    val expectedStatus: Int? = null,
    val extractHeaders: Map<String, String> = emptyMap(),
    val timeoutMs: Long? = null,
    val sessionExpiredPattern: String? = null
)

@Serializable
data class DeclarativeAuthSpec(
    val type: String = "none",
    val tokenVariable: String = "token",
    val expiredPattern: String? = null,
    val expiredHttpStatuses: List<Int> = listOf(401, 403),
    val fields: List<AddonAuthField> = emptyList(),
    val login: List<DeclarativeStepDefinition> = emptyList(),
    val check: List<DeclarativeStepDefinition> = emptyList(),
    val logout: List<DeclarativeStepDefinition> = emptyList()
)

@Serializable
data class DeclarativeSearchSpec(
    val steps: List<DeclarativeStepDefinition> = emptyList(),
    val movieSteps: List<DeclarativeStepDefinition> = emptyList(),
    val seriesSteps: List<DeclarativeStepDefinition> = emptyList(),
    val queryMode: String = "text",
    val maxQueries: Int = 8,
    val maxConcurrency: Int = 4,
    val maxPages: Int = 1,
    val pageSize: Int = 25,
    val preferAscii: Boolean = false
)

@Serializable
data class DeclarativeStreamUrlSpec(
    val steps: List<DeclarativeStepDefinition> = emptyList(),
    val result: String = "{{url}}",
    val headers: Map<String, String> = emptyMap()
)

@Serializable
data class DeclarativeManifestMeta(
    val id: String,
    val name: String,
    val version: String = "1.0.0",
    val schemaVersion: Int = 1,
    val description: String = "",
    val author: String = "Unknown",
    val type: String = "api",
    val capabilities: List<String> = listOf("search"),
    val homeUrl: String? = null,
    val iconUrl: String? = null
)

@Serializable
data class DeclarativeAddonDefinition(
    val manifest: DeclarativeManifestMeta,
    val auth: DeclarativeAuthSpec = DeclarativeAuthSpec(),
    val search: DeclarativeSearchSpec = DeclarativeSearchSpec(),
    val streamUrl: DeclarativeStreamUrlSpec = DeclarativeStreamUrlSpec()
)

/**
 * Provider-neutral declarative HTTP pipeline addon resolver (KELP JSON Addon Engine v2).
 * Executes user-defined JSON workflows (`http`, `parallel`, `if`, `set`, `clear`, `assert`,
 * `sha1`, `sha256`, `md5`, `md5crypt`, `base64_encode`, `base64_decode`, `url_encode`,
 * `url_decode`, `regex`, `replace`) with XML, JSON, and HTML-regex list extraction,
 * item filtering, pagination, per-request timeouts, and deduplicated session re-authentication.
 */
class DeclarativeJsonAddonResolver(
    private val httpClient: HttpClient,
    val definition: DeclarativeAddonDefinition,
    override val priority: Int = 85,
    val sourceUrl: String? = null,
    private val json: Json = StremioAddonClient.DefaultStremioJson,
    private val defaultHttpTimeoutMs: Long = DEFAULT_HTTP_TIMEOUT_MS
) : MediaSourceResolver {

    private val authMutex = Mutex()
    private val stateMutex = Mutex()

    @Volatile
    private var variablesSnapshot: Map<String, String> = emptyMap()

    @Volatile
    private var authGeneration: Long = 0L

    @Volatile
    var lastError: String? = null
        private set

    private val tokenVarName: String
        get() = definition.auth.tokenVariable.ifBlank { "token" }

    val isIdOnlySearchMode: Boolean
        get() = definition.search.queryMode.equals("id", ignoreCase = true)

    override val manifest: AddonManifest = AddonManifest(
        id = definition.manifest.id,
        name = definition.manifest.name,
        version = definition.manifest.version,
        description = definition.manifest.description,
        author = definition.manifest.author.ifBlank { "Unknown" },
        addonType = definition.manifest.type.ifBlank { "api" },
        homeUrl = definition.manifest.homeUrl,
        protocolType = AddonProtocolType.DECLARATIVE_JSON,
        endpointUrl = sourceUrl ?: definition.manifest.homeUrl.orEmpty(),
        capabilities = buildSet {
            add(AddonCapability.STREAM)
            add(AddonCapability.SEARCH)
            if (!definition.auth.type.equals("none", ignoreCase = true) || definition.auth.fields.isNotEmpty()) {
                add(AddonCapability.AUTH)
            }
            for (cap in definition.manifest.capabilities) {
                when (cap.lowercase()) {
                    "catalog" -> add(AddonCapability.CATALOG)
                    "meta" -> add(AddonCapability.META)
                    "subtitles" -> add(AddonCapability.SUBTITLES)
                }
            }
        },
        authFields = definition.auth.fields,
        iconUrl = definition.manifest.iconUrl
    )

    suspend fun updateCredentials(credentials: Map<String, String>) {
        if (credentials.isEmpty()) return
        mutateVariables { it.putAll(credentials) }
    }

    private suspend fun mutateVariables(block: (MutableMap<String, String>) -> Unit) {
        stateMutex.withLock {
            val copy = HashMap(variablesSnapshot)
            block(copy)
            variablesSnapshot = copy
        }
    }

    private suspend fun persistCookiesIfUpdated(newCookies: String?) {
        if (newCookies.isNullOrBlank()) return
        mutateVariables { map ->
            val existing = map["_cookies"].orEmpty()
            val merged = mergeCookiePairs(existing, newCookies.split(';').map { it.trim() })
            if (merged.isNotBlank()) map["_cookies"] = merged
        }
    }

    private fun currentVariablesCopy(): MutableMap<String, String> = HashMap(variablesSnapshot)

    private fun hasActiveSession(): Boolean =
        !variablesSnapshot[tokenVarName].isNullOrBlank() ||
            (authGeneration > 0L && !variablesSnapshot["_cookies"].isNullOrBlank())

    override suspend fun authenticate(credentials: Map<String, String>): Boolean {
        lastError = null
        mutateVariables { it.putAll(credentials) }
        if (definition.auth.login.isEmpty()) return true
        val working = currentVariablesCopy()
        val result = executePipelineDetailed(definition.auth.login, working)
        if (result.ok) {
            mutateVariables { map ->
                working.forEach { (k, v) ->
                    if (!k.startsWith("_") || k == "_cookies") map[k] = v
                }
                authGeneration += 1L
            }
        }
        return result.ok
    }

    override suspend fun isAuthenticated(): Boolean {
        if (definition.auth.type.equals("none", ignoreCase = true) && definition.auth.fields.isEmpty()) {
            return true
        }
        if (hasActiveSession()) {
            return true
        }
        if (definition.auth.check.isNotEmpty()) {
            val working = currentVariablesCopy()
            val result = executePipelineDetailed(definition.auth.check, working)
            if (result.ok) {
                mutateVariables { map ->
                    working.forEach { (k, v) -> if (!k.startsWith("_") || k == "_cookies") map[k] = v }
                    authGeneration += 1L
                }
            }
            return result.ok
        }
        if (definition.auth.login.isEmpty() && definition.auth.fields.isNotEmpty()) {
            val snap = variablesSnapshot
            return definition.auth.fields.filter { it.required }.all { !snap[it.key].isNullOrBlank() }
        }
        return hasActiveSession()
    }

    override suspend fun logout() {
        val working = currentVariablesCopy()
        if (definition.auth.logout.isNotEmpty()) {
            executePipelineDetailed(definition.auth.logout, working)
        }
        mutateVariables { map ->
            for (field in definition.auth.fields) {
                map.remove(field.key)
            }
            map.remove(tokenVarName)
            map.remove("token")
            map.remove("_cookies")
            val removedKeys = map.keys.filter { it !in working.keys }
            removedKeys.forEach { map.remove(it) }
            authGeneration = 0L
        }
    }

    private suspend fun ensureLoggedIn(): Boolean {
        if (definition.auth.type.equals("none", ignoreCase = true) &&
            definition.auth.fields.isEmpty() &&
            definition.auth.login.isEmpty()
        ) {
            return true
        }
        if (hasActiveSession()) {
            return true
        }
        if (definition.auth.login.isEmpty() && definition.auth.fields.isNotEmpty()) {
            return true
        }
        return authMutex.withLock {
            if (hasActiveSession()) return@withLock true
            val snap = variablesSnapshot
            val requiredFields = definition.auth.fields.filter { it.required }
            if (requiredFields.all { !snap[it.key].isNullOrBlank() }) {
                val creds = definition.auth.fields.mapNotNull { field ->
                    snap[field.key]?.let { field.key to it }
                }.toMap()
                authenticate(creds)
            } else {
                false
            }
        }
    }

    /**
     * Deduplicated re-authentication using a monotonic [authGeneration] counter: if another concurrent
     * caller already completed login after [generationAtRequest] (for token-based OR cookie-only
     * sessions), immediately returns `true` so callers retry without redundant parallel logins.
     */
    private suspend fun reauthenticateOnce(generationAtRequest: Long): Boolean {
        if (definition.auth.login.isEmpty()) return false
        return authMutex.withLock {
            if (authGeneration > generationAtRequest) {
                return@withLock true
            }
            mutateVariables {
                it.remove(tokenVarName)
                it.remove("token")
                it.remove("_cookies")
            }
            val snap = variablesSnapshot
            val requiredFields = definition.auth.fields.filter { it.required }
            if (requiredFields.all { !snap[it.key].isNullOrBlank() }) {
                val creds = definition.auth.fields.mapNotNull { field ->
                    snap[field.key]?.let { field.key to it }
                }.toMap()
                authenticate(creds)
            } else {
                false
            }
        }
    }

    override suspend fun fetchCatalog(
        type: MediaType,
        catalogId: String,
        searchQuery: String?,
        skip: Int
    ): List<MediaSummary> = emptyList()

    private fun buildContextVars(request: StreamResolveRequest?): Map<String, String> {
        if (request == null) return emptyMap()
        val sNum = request.seasonNumber
        val eNum = request.episodeNumber
        val sPad = sNum?.toString()?.padStart(2, '0').orEmpty()
        val ePad = eNum?.toString()?.padStart(2, '0').orEmpty()
        return buildMap {
            put("mediaType", if (request.mediaType == MediaType.SERIES) "series" else "movie")
            put("isSeries", (request.mediaType == MediaType.SERIES).toString())
            put("title", request.title)
            put("title_ascii", QueryNormalizer.stripDiacritics(request.title))
            put("originalTitle", request.originalTitle ?: request.title)
            put("year", request.year)
            put("imdbId", request.imdbId.orEmpty())
            put("tmdbId", request.tmdbId?.toString().orEmpty())
            put("season", sNum?.toString().orEmpty())
            put("seasonPadded", sPad)
            put("episode", eNum?.toString().orEmpty())
            put("episodePadded", ePad)
            put("episodeTag", if (sNum != null && eNum != null) "S${sPad}E$ePad" else "")
            put("episodeTitle", request.episodeTitle.orEmpty())
        }
    }

    private fun resolveSearchSteps(request: StreamResolveRequest?): List<DeclarativeStepDefinition> {
        if (request == null) return definition.search.steps
        return when (request.mediaType) {
            MediaType.SERIES -> definition.search.seriesSteps.ifEmpty { definition.search.steps }
            MediaType.MOVIE -> definition.search.movieSteps.ifEmpty { definition.search.steps }
        }
    }

    /**
     * Checks whether the addon's search steps actually reference a canonical ID variable that is
     * non-blank in [request]. Prevents running an `{{imdbId}}` lookup with an empty string when
     * only `tmdbId` is supplied (which would otherwise mark arbitrary responses as `trustedById`).
     */
    private fun canExecuteReferencedIdLookup(
        steps: List<DeclarativeStepDefinition>,
        request: StreamResolveRequest
    ): Boolean {
        val hasImdb = !request.imdbId.isNullOrBlank()
        val hasTmdb = request.tmdbId != null
        if (!hasImdb && !hasTmdb) return false

        val referencedVars = mutableSetOf<String>()
        fun scanText(raw: String?) {
            if (raw.isNullOrBlank()) return
            for (m in TEMPLATE_REGEX.findAll(raw)) {
                referencedVars.add(m.groupValues[1])
            }
        }
        fun scanSteps(list: List<DeclarativeStepDefinition>) {
            for (step in list) {
                if (step.variable.isNotBlank()) referencedVars.add(step.variable)
                scanText(step.url)
                scanText(step.body)
                scanText(step.value)
                scanText(step.input)
                scanText(step.equals)
                scanText(step.notEquals)
                scanText(step.contains)
                step.headers.values.forEach(::scanText)
                step.itemMapping.values.forEach(::scanText)
                step.itemFilter.values.forEach(::scanText)
                step.excludeWhen.values.forEach(::scanText)
                if (step.steps.isNotEmpty()) scanSteps(step.steps)
            }
        }
        scanSteps(steps)

        val usesImdb = "imdbId" in referencedVars
        val usesTmdb = "tmdbId" in referencedVars
        val usesQuery = "query" in referencedVars || "query_ascii" in referencedVars
        return when {
            usesImdb && usesTmdb -> hasImdb || hasTmdb
            usesImdb -> hasImdb
            usesTmdb -> hasTmdb
            usesQuery -> hasImdb || hasTmdb
            else -> false
        }
    }

    override suspend fun resolveStreams(
        request: StreamResolveRequest,
        normalizedQueries: List<String>
    ): List<RawStreamCandidate> {
        ensureLoggedIn()
        val contextVars = buildContextVars(request)
        val steps = resolveSearchSteps(request)
        if (steps.isEmpty()) return emptyList()

        val mode = definition.search.queryMode.lowercase()
        val canExecuteIdLookup = canExecuteReferencedIdLookup(steps, request)

        val seenLinks = mutableSetOf<String>()
        val results = mutableListOf<RawStreamCandidate>()

        fun collectUnique(items: List<RawStreamCandidate>, markTrustedById: Boolean = false) {
            for (item in items) {
                if (seenLinks.add(item.identifierOrUrl)) {
                    results.add(if (markTrustedById) item.copy(trustedById = true) else item)
                }
            }
        }

        // ID or Hybrid mode: execute canonical ID lookup ONLY when a referenced ID variable is non-blank
        if (mode == "id" || mode == "hybrid") {
            if (canExecuteIdLookup) {
                val idQuery = request.imdbId?.takeIf { it.isNotBlank() } ?: "tmdb:${request.tmdbId}"
                val idHits = try {
                    searchQueryWithPagination(idQuery, steps, contextVars)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    emptyList()
                }
                collectUnique(idHits, markTrustedById = true)
            }
            // ID-only addons NEVER fall through to text search even when canonical ID is absent
            if (mode == "id" || results.isNotEmpty()) {
                return results
            }
        }

        val effectiveQueries = QueryNormalizer.selectTextSearchQueries(
            rawQueries = normalizedQueries,
            fallbackTitle = request.title,
            maxQueries = definition.search.maxQueries,
            preferAscii = definition.search.preferAscii
        )

        val concurrency = definition.search.maxConcurrency.coerceIn(1, 6)
        for (batch in effectiveQueries.chunked(concurrency)) {
            val batchLists = coroutineScope {
                batch.map { query ->
                    async {
                        try {
                            searchQueryWithPagination(query, steps, contextVars)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            emptyList()
                        }
                    }
                }.awaitAll()
            }
            for (found in batchLists) {
                collectUnique(found)
            }
        }
        return results
    }

    override suspend fun searchByQuery(query: String, page: Int): List<RawStreamCandidate> {
        if (isIdOnlySearchMode) return emptyList()
        ensureLoggedIn()
        return searchByQueryInternal(
            query = query,
            page = page,
            steps = definition.search.steps,
            extraContextVars = emptyMap()
        ).items
    }

    private suspend fun searchQueryWithPagination(
        query: String,
        steps: List<DeclarativeStepDefinition>,
        contextVars: Map<String, String>
    ): List<RawStreamCandidate> {
        val maxPages = definition.search.maxPages.coerceIn(1, 5)
        val pageSize = definition.search.pageSize.coerceIn(1, 500)
        val all = mutableListOf<RawStreamCandidate>()
        val seenIds = mutableSetOf<String>()

        for (page in 1..maxPages) {
            val outcome = searchByQueryInternal(query, page, steps, contextVars)
            var addedThisPage = 0
            for (item in outcome.items) {
                if (seenIds.add(item.identifierOrUrl)) {
                    all.add(item)
                    addedThisPage++
                }
            }
            // Stop paging if this page was short or produced zero new items
            if (outcome.rawExtractedCount < pageSize || addedThisPage == 0) {
                break
            }
        }
        return all.sortedByDescending { it.sizeBytes }
    }

    private data class SearchPageOutcome(
        val items: List<RawStreamCandidate>,
        val rawExtractedCount: Int,
        val sessionExpired: Boolean = false
    )

    private suspend fun searchByQueryInternal(
        query: String,
        page: Int,
        steps: List<DeclarativeStepDefinition>,
        extraContextVars: Map<String, String>,
        allowReloginRetry: Boolean = true
    ): SearchPageOutcome {
        val pageSize = definition.search.pageSize.coerceIn(1, 500)
        val offset = ((page - 1).coerceAtLeast(0)) * pageSize

        val genBeforeRequest = authGeneration
        val localVars = currentVariablesCopy()
        val cookiesBeforeRequest = localVars["_cookies"]
        localVars.putAll(extraContextVars)
        localVars["query"] = query
        localVars["query_ascii"] = QueryNormalizer.stripDiacritics(query)
        localVars["page"] = page.toString()
        localVars["offset"] = offset.toString()
        localVars["limit"] = pageSize.toString()

        val items = mutableListOf<RawStreamCandidate>()
        var rawExtractedCount = 0
        var sessionExpired = false

        for (step in steps) {
            val isListStep = !step.listElement.isNullOrBlank() || !step.listPattern.isNullOrBlank()
            if (isListStep) {
                val listOutcome = executeListHttpStep(step, localVars)
                if (listOutcome.sessionExpired) {
                    sessionExpired = true
                    break
                }
                rawExtractedCount += listOutcome.rawExtractedCount
                items.addAll(listOutcome.items)
            } else {
                val stepResult = executeSingleStepDetailed(step, localVars)
                if (stepResult.sessionExpired) {
                    sessionExpired = true
                    break
                }
                if (!stepResult.ok && !step.optional) break
            }
        }

        val updatedCookies = localVars["_cookies"]
        if (!updatedCookies.isNullOrBlank() && updatedCookies != cookiesBeforeRequest) {
            persistCookiesIfUpdated(updatedCookies)
        }

        if (sessionExpired && allowReloginRetry && reauthenticateOnce(genBeforeRequest)) {
            return searchByQueryInternal(
                query = query,
                page = page,
                steps = steps,
                extraContextVars = extraContextVars,
                allowReloginRetry = false
            )
        }

        return SearchPageOutcome(
            items = items.sortedByDescending { it.sizeBytes },
            rawExtractedCount = rawExtractedCount,
            sessionExpired = sessionExpired
        )
    }

    override suspend fun resolvePlayableUrl(identifierOrUrl: String): String? {
        ensureLoggedIn()
        val rawId = identifierOrUrl.removePrefix("${manifest.id}://")

        if (definition.streamUrl.steps.isEmpty()) {
            val template = definition.streamUrl.result.trim()
            if (template.isBlank() || template == "{{url}}" || template == "{{link}}" || template == "{{identifier}}") {
                return rawId.takeIf { it.isNotBlank() }
            }
            val localVars = currentVariablesCopy()
            localVars["identifier"] = rawId
            localVars["ident"] = rawId
            localVars["link"] = rawId
            localVars["id"] = rawId
            localVars["url"] = rawId
            val resolved = htmlDecode(interpolate(template, localVars))
                .trim()
                .replace(" ", "%20")
            return resolved.takeIf { it.isNotBlank() && !it.startsWith("{{") }
        }

        data class ResolveAttempt(val url: String?, val sessionExpired: Boolean, val genBefore: Long)

        suspend fun attemptResolve(): ResolveAttempt {
            val genBefore = authGeneration
            val localVars = currentVariablesCopy()
            localVars["identifier"] = rawId
            localVars["ident"] = rawId
            localVars["link"] = rawId
            localVars["id"] = rawId
            localVars["url"] = rawId

            val result = executePipelineDetailed(definition.streamUrl.steps, localVars)
            if (!result.ok) {
                return ResolveAttempt(null, result.sessionExpired, genBefore)
            }
            val resolved = htmlDecode(interpolate(definition.streamUrl.result, localVars))
                .trim()
                .replace(" ", "%20")
            val validUrl = resolved.takeIf { it.isNotBlank() && !it.startsWith("{{") }
            return ResolveAttempt(validUrl, sessionExpired = false, genBefore = genBefore)
        }

        val firstTry = attemptResolve()
        if (firstTry.url != null) return firstTry.url

        // Re-authenticate ONLY when the remote server signalled session expiry (never on plain regex/template failures)
        if (firstTry.sessionExpired && reauthenticateOnce(firstTry.genBefore)) {
            return attemptResolve().url
        }
        return null
    }

    override suspend fun getPlaybackHeaders(): Map<String, String> {
        val snap = variablesSnapshot
        return definition.streamUrl.headers.mapValues { (_, v) -> interpolate(v, snap) }
    }

    private data class StepExecutionResult(
        val ok: Boolean,
        val sessionExpired: Boolean = false
    )

    private suspend fun executePipelineDetailed(
        steps: List<DeclarativeStepDefinition>,
        vars: MutableMap<String, String>
    ): StepExecutionResult {
        for (step in steps) {
            val result = executeSingleStepDetailed(step, vars)
            if (result.sessionExpired) {
                return result
            }
            if (!result.ok && !step.optional) {
                if (lastError == null) lastError = "Step '${step.action}' failed"
                return result
            }
        }
        return StepExecutionResult(ok = true)
    }

    private fun evaluateCondition(step: DeclarativeStepDefinition, vars: Map<String, String>): Boolean {
        val actual = vars[step.variable].orEmpty()
        if (step.notEmpty && actual.isBlank()) return false
        if (step.equals.isNotEmpty() && actual != interpolate(step.equals, vars)) return false
        if (step.notEquals.isNotEmpty() && actual == interpolate(step.notEquals, vars)) return false
        if (step.contains.isNotEmpty() && !actual.contains(interpolate(step.contains, vars), ignoreCase = true)) return false
        if (step.equals.isEmpty() && step.notEquals.isEmpty() && step.contains.isEmpty() && !step.notEmpty) {
            return actual.isNotBlank()
        }
        return true
    }

    @OptIn(ExperimentalEncodingApi::class)
    private suspend fun executeSingleStepDetailed(
        step: DeclarativeStepDefinition,
        vars: MutableMap<String, String>
    ): StepExecutionResult {
        return when (step.action.lowercase()) {
            "parallel" -> {
                if (step.steps.isEmpty()) return StepExecutionResult(true)
                val baseSnapshot = HashMap(vars)
                val branchOutcomes = coroutineScope {
                    step.steps.map { sub ->
                        async {
                            val branchVars = HashMap(baseSnapshot)
                            val res = executeSingleStepDetailed(sub, branchVars)
                            Triple(sub, res, branchVars)
                        }
                    }.awaitAll()
                }
                // Merge modified/new keys, cookies, and cleared keys deterministically in step declaration order
                val explicitlyWrittenKeys = mutableSetOf<String>()
                var mergedCookies = baseSnapshot["_cookies"].orEmpty()
                for ((_, _, branchVars) in branchOutcomes) {
                    val branchCookies = branchVars["_cookies"]
                    if (!branchCookies.isNullOrBlank() && branchCookies != baseSnapshot["_cookies"]) {
                        mergedCookies = mergeCookiePairs(
                            mergedCookies,
                            branchCookies.split(';').map { it.trim() }
                        )
                    }
                    for ((k, v) in branchVars) {
                        if (!k.startsWith("_") && baseSnapshot[k] != v) {
                            vars[k] = v
                            explicitlyWrittenKeys.add(k)
                        }
                    }
                }
                if (mergedCookies.isNotBlank() && mergedCookies != baseSnapshot["_cookies"]) {
                    vars["_cookies"] = mergedCookies
                }
                for ((_, _, branchVars) in branchOutcomes) {
                    for (baseKey in baseSnapshot.keys) {
                        if (!baseKey.startsWith("_") && baseKey !in branchVars && baseKey !in explicitlyWrittenKeys) {
                            vars.remove(baseKey)
                        }
                    }
                }
                val expired = branchOutcomes.any { it.second.sessionExpired }
                val allOk = branchOutcomes.all { (sub, res, _) -> res.ok || sub.optional }
                StepExecutionResult(ok = allOk, sessionExpired = expired)
            }
            "if", "when" -> {
                if (evaluateCondition(step, vars)) {
                    executePipelineDetailed(step.steps, vars)
                } else {
                    StepExecutionResult(true)
                }
            }
            "set" -> {
                vars[step.output] = interpolate(step.value, vars)
                StepExecutionResult(true)
            }
            "clear" -> {
                if (step.variable.isNotBlank()) vars.remove(step.variable)
                for (v in step.variables) {
                    if (v.isNotBlank()) vars.remove(v)
                }
                StepExecutionResult(true)
            }
            "assert" -> {
                StepExecutionResult(evaluateCondition(step, vars))
            }
            "sha1" -> {
                vars[step.output] = sha1Hex(interpolate(step.input, vars))
                StepExecutionResult(true)
            }
            "sha256" -> {
                vars[step.output] = sha256Hex(interpolate(step.input, vars))
                StepExecutionResult(true)
            }
            "md5" -> {
                vars[step.output] = md5Hex(interpolate(step.input, vars))
                StepExecutionResult(true)
            }
            "md5crypt" -> {
                val input = interpolate(step.input, vars)
                val salt = interpolate(step.salt, vars)
                vars[step.output] = md5Crypt(input, salt)
                StepExecutionResult(true)
            }
            "base64_encode" -> {
                val input = interpolate(step.input, vars)
                vars[step.output] = Base64.encode(input.encodeToByteArray())
                StepExecutionResult(true)
            }
            "base64_decode" -> {
                val input = interpolate(step.input, vars).trim()
                val decoded = runCatching { Base64.decode(input).decodeToString() }.getOrNull()
                if (decoded == null) {
                    lastError = "Base64 decode failed for '${step.output}'"
                    return StepExecutionResult(false)
                }
                vars[step.output] = decoded
                StepExecutionResult(true)
            }
            "url_encode" -> {
                vars[step.output] = interpolate(step.input, vars).encodeURLParameter()
                StepExecutionResult(true)
            }
            "url_decode" -> {
                val input = interpolate(step.input, vars)
                vars[step.output] = runCatching { input.decodeURLQueryComponent() }.getOrDefault(input)
                StepExecutionResult(true)
            }
            "replace" -> {
                val source = interpolate(step.input, vars)
                val replacement = interpolate(step.replacement, vars)
                vars[step.output] = runCatching {
                    Regex(step.pattern).replace(source, replacement)
                }.getOrElse {
                    source.replace(step.pattern, replacement)
                }
                StepExecutionResult(true)
            }
            "regex" -> {
                if (step.optional && !vars[step.output].isNullOrEmpty()) {
                    return StepExecutionResult(true)
                }
                val source = interpolate(step.input, vars)
                val options = if (step.dotAll) setOf(RegexOption.DOT_MATCHES_ALL) else emptySet()
                val match = runCatching { Regex(step.pattern, options).find(source) }.getOrNull()
                if (match == null) {
                    lastError = "Regex no match for '${step.output}'"
                    return StepExecutionResult(false)
                }
                val value = match.groupValues.getOrNull(step.group) ?: return StepExecutionResult(false)
                vars[step.output] = value
                StepExecutionResult(true)
            }
            "http" -> executeHttpStep(step, vars)
            else -> StepExecutionResult(true)
        }
    }

    private suspend fun executeHttpStep(
        step: DeclarativeStepDefinition,
        vars: MutableMap<String, String>
    ): StepExecutionResult {
        val targetUrl = interpolateUrl(step.url, vars)
        val isFormUrlEncoded = step.contentType?.contains("x-www-form-urlencoded", ignoreCase = true) == true
        val effectiveTimeout = step.timeoutMs?.takeIf { it > 0L } ?: defaultHttpTimeoutMs

        val fetched = try {
            val call: suspend () -> Pair<io.ktor.client.statement.HttpResponse, String> = {
                val resp = httpClient.request(targetUrl) {
                    method = HttpMethod.parse(step.method.uppercase())
                    step.headers.forEach { (k, v) -> header(k, interpolate(v, vars)) }
                    step.contentType?.let { contentType(ContentType.parse(it)) }
                    step.body?.let { rawBody ->
                        setBody(interpolate(rawBody, vars, defaultUrlEncode = isFormUrlEncoded))
                    }
                }
                val text = try {
                    resp.bodyAsText()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    ""
                }
                resp to text
            }
            if (effectiveTimeout > 0L) withTimeoutOrNull(effectiveTimeout) { call() } else call()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            lastError = "HTTP error: ${e.message}"
            return StepExecutionResult(false)
        } ?: run {
            lastError = "HTTP timeout for $targetUrl"
            return StepExecutionResult(false)
        }

        val (response, bodyText) = fetched
        val statusCode = response.status.value
        vars["_response"] = bodyText
        vars["_http_status"] = statusCode.toString()
        response.headers[HttpHeaders.Location]?.let { vars["_location"] = it }

        // Capture Set-Cookie values if present so stateful addons can forward {{_cookies}}
        val setCookies = response.headers.getAll(HttpHeaders.SetCookie).orEmpty()
            .map { it.substringBefore(';').trim() }
            .filter { it.isNotBlank() }
        if (setCookies.isNotEmpty()) {
            vars["_cookies"] = mergeCookiePairs(vars["_cookies"].orEmpty(), setCookies)
        }

        for ((varName, headerName) in step.extractHeaders) {
            response.headers[headerName]?.let { vars[varName] = it }
        }

        val matchesExpectedStatus = step.expectedStatus != null && statusCode == step.expectedStatus
        val expiredPattern = step.sessionExpiredPattern ?: definition.auth.expiredPattern
        val isExpiredStatus = !matchesExpectedStatus && statusCode in definition.auth.expiredHttpStatuses
        val isExpiredBody = !matchesExpectedStatus && !expiredPattern.isNullOrBlank() &&
            runCatching { Regex(expiredPattern, RegexOption.IGNORE_CASE).containsMatchIn(bodyText) }.getOrDefault(false)

        if (isExpiredStatus || isExpiredBody) {
            lastError = "Session expired (HTTP $statusCode)"
            return StepExecutionResult(ok = false, sessionExpired = true)
        }

        val statusOk = if (step.expectedStatus != null) {
            statusCode == step.expectedStatus
        } else {
            statusCode in 200..299
        }
        if (!statusOk) {
            lastError = "HTTP ${step.method.uppercase()} -> $statusCode"
            return StepExecutionResult(false)
        }

        val isXml = when (step.responseType.lowercase()) {
            "xml" -> true
            "json" -> false
            "html", "text", "regex" -> false
            else -> bodyText.trimStart().startsWith("<")
        }

        for ((varName, path) in step.outputs) {
            val extracted = if (isXml) {
                extractXmlValue(bodyText, path)
            } else {
                extractJsonValue(bodyText, path)
            } ?: return StepExecutionResult(false)
            vars[varName] = extracted
        }
        return StepExecutionResult(true)
    }

    private suspend fun executeListHttpStep(
        step: DeclarativeStepDefinition,
        vars: MutableMap<String, String>
    ): SearchPageOutcome {
        val targetUrl = interpolateUrl(step.url, vars)
        val isFormUrlEncoded = step.contentType?.contains("x-www-form-urlencoded", ignoreCase = true) == true
        val effectiveTimeout = step.timeoutMs?.takeIf { it > 0L } ?: defaultHttpTimeoutMs

        val fetched = try {
            val call: suspend () -> Pair<io.ktor.client.statement.HttpResponse, String> = {
                val resp = httpClient.request(targetUrl) {
                    method = HttpMethod.parse(step.method.uppercase())
                    step.headers.forEach { (k, v) -> header(k, interpolate(v, vars)) }
                    step.contentType?.let { contentType(ContentType.parse(it)) }
                    step.body?.let { rawBody ->
                        setBody(interpolate(rawBody, vars, defaultUrlEncode = isFormUrlEncoded))
                    }
                }
                val text = try {
                    resp.bodyAsText()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    ""
                }
                resp to text
            }
            if (effectiveTimeout > 0L) withTimeoutOrNull(effectiveTimeout) { call() } else call()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            return SearchPageOutcome(emptyList(), 0)
        } ?: return SearchPageOutcome(emptyList(), 0)

        val (response, bodyText) = fetched
        val statusCode = response.status.value
        vars["_response"] = bodyText
        vars["_http_status"] = statusCode.toString()

        val setCookies = response.headers.getAll(HttpHeaders.SetCookie).orEmpty()
            .map { it.substringBefore(';').trim() }
            .filter { it.isNotBlank() }
        if (setCookies.isNotEmpty()) {
            vars["_cookies"] = mergeCookiePairs(vars["_cookies"].orEmpty(), setCookies)
        }

        val matchesExpectedStatus = step.expectedStatus != null && statusCode == step.expectedStatus
        val expiredPattern = step.sessionExpiredPattern ?: definition.auth.expiredPattern
        val isExpiredStatus = !matchesExpectedStatus && statusCode in definition.auth.expiredHttpStatuses
        val isExpiredBody = !matchesExpectedStatus && !expiredPattern.isNullOrBlank() &&
            runCatching { Regex(expiredPattern, RegexOption.IGNORE_CASE).containsMatchIn(bodyText) }.getOrDefault(false)
        if (isExpiredStatus || isExpiredBody) {
            return SearchPageOutcome(emptyList(), 0, sessionExpired = true)
        }

        val statusOk = if (step.expectedStatus != null) {
            statusCode == step.expectedStatus
        } else {
            statusCode in 200..299
        }
        if (!statusOk) return SearchPageOutcome(emptyList(), 0)

        // 1. HTML / text regex-based list extraction (`listPattern`)
        val listPattern = step.listPattern
        if (!listPattern.isNullOrBlank()) {
            val regex = runCatching {
                Regex(listPattern, setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            }.getOrNull() ?: return SearchPageOutcome(emptyList(), 0)

            val allMatches = regex.findAll(bodyText).toList()
            val mappedCandidates = allMatches.mapNotNull { match ->
                val rawFields = mutableMapOf<String, String>()
                match.groupValues.forEachIndexed { idx, value ->
                    rawFields[idx.toString()] = cleanXmlText(value)
                }
                buildCandidateFromMappedItem(
                    step = step,
                    rawFieldLookup = { path ->
                        resolveFieldExpression(path, rawFields, vars) { singlePath ->
                            val idxKey = singlePath.removePrefix("$")
                            rawFields[idxKey].orEmpty()
                        }
                    },
                    baseRequestUrl = targetUrl,
                    vars = vars
                )
            }
            return SearchPageOutcome(mappedCandidates, allMatches.size)
        }

        val listPath = step.listElement ?: return SearchPageOutcome(emptyList(), 0)
        val isXml = when (step.responseType.lowercase()) {
            "xml" -> true
            "json" -> false
            else -> bodyText.trimStart().startsWith("<")
        }

        return if (isXml) {
            val blocks = extractXmlListBlocks(bodyText, listPath)
            val candidates = blocks.mapNotNull { (fullElement, innerBlock) ->
                buildCandidateFromMappedItem(
                    step = step,
                    rawFieldLookup = { path ->
                        resolveFieldExpression(path, emptyMap(), vars) { singlePath ->
                            if (singlePath.startsWith("@")) {
                                extractXmlValue(fullElement, singlePath).orEmpty()
                            } else {
                                extractXmlValue(innerBlock, singlePath).orEmpty()
                            }
                        }
                    },
                    baseRequestUrl = targetUrl,
                    vars = vars
                )
            }
            SearchPageOutcome(candidates, blocks.size)
        } else {
            val root = runCatching { json.parseToJsonElement(bodyText) }.getOrNull()
                ?: return SearchPageOutcome(emptyList(), 0)
            val array = navigateJsonElement(root, listPath) as? JsonArray
                ?: return SearchPageOutcome(emptyList(), 0)
            val candidates = array.mapNotNull { element ->
                buildCandidateFromMappedItem(
                    step = step,
                    rawFieldLookup = { path ->
                        resolveFieldExpression(path, emptyMap(), vars) { singlePath ->
                            extractJsonElementAsString(navigateJsonElement(element, singlePath))
                        }
                    },
                    baseRequestUrl = targetUrl,
                    vars = vars
                )
            }
            SearchPageOutcome(candidates, array.size)
        }
    }

    private fun resolveFieldExpression(
        expression: String,
        itemVars: Map<String, String>,
        globalVars: Map<String, String>,
        singlePathExtractor: (String) -> String
    ): String {
        val trimmed = expression.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.contains("{{")) {
            val merged = HashMap(globalVars)
            merged.putAll(itemVars)
            return interpolate(trimmed, merged).trim()
        }
        if (trimmed.contains("||")) {
            for (alt in trimmed.split("||")) {
                val valCandidate = singlePathExtractor(alt.trim()).trim()
                if (valCandidate.isNotEmpty()) return valCandidate
            }
            return ""
        }
        return singlePathExtractor(trimmed).trim()
    }

    private fun interpolateFilterRule(ruleTemplate: String, vars: Map<String, String>): String {
        val trimmed = ruleTemplate.trim()
        val isRegexRule = trimmed.startsWith("~") || trimmed.startsWith("!~")
        return if (isRegexRule) {
            interpolate(trimmed, vars, defaultRegexEscape = true)
        } else {
            interpolate(trimmed, vars)
        }
    }

    private fun buildCandidateFromMappedItem(
        step: DeclarativeStepDefinition,
        rawFieldLookup: (String) -> String,
        baseRequestUrl: String,
        vars: Map<String, String>
    ): RawStreamCandidate? {
        // First pass: evaluate non-template mapped fields so template fields can reference them
        val mapped = mutableMapOf<String, String>()
        val templateMappings = mutableListOf<Pair<String, String>>()
        for ((key, expr) in step.itemMapping) {
            if (expr.contains("{{")) {
                templateMappings.add(key to expr)
            } else {
                mapped[key] = rawFieldLookup(expr)
            }
        }
        if (templateMappings.isNotEmpty()) {
            val combinedVars = HashMap(vars).apply { putAll(mapped) }
            for ((key, expr) in templateMappings) {
                mapped[key] = interpolate(expr, combinedVars).trim()
            }
        }

        // Apply declarative itemFilter (all rules must pass) & excludeWhen (any matching rule drops item)
        if (step.itemFilter.isNotEmpty()) {
            val allMatch = step.itemFilter.all { (field, rule) ->
                val actual = mapped[field] ?: rawFieldLookup(field)
                matchesFilterRule(actual, interpolateFilterRule(rule, vars))
            }
            if (!allMatch) return null
        }
        if (step.excludeWhen.isNotEmpty()) {
            val anyExcluded = step.excludeWhen.any { (field, rule) ->
                val actual = mapped[field] ?: rawFieldLookup(field)
                matchesFilterRule(actual, interpolateFilterRule(rule, vars))
            }
            if (anyExcluded) return null
        }

        // Skip explicitly deleted/blocked entries
        if (isTruthyFlag(mapped["deleted"]) || isTruthyFlag(mapped["blocked"])) {
            return null
        }

        val title = firstNonBlank(mapped["title"], mapped["name"])
        val rawLink = firstNonBlank(mapped["link"], mapped["url"], mapped["ident"], mapped["id"])
        if (title.isBlank() || rawLink.isBlank()) return null

        val sizeBytes = parseSizeBytes(mapped["size"].orEmpty())
        val isProtected = isTruthyFlag(mapped["password"]) || isTruthyFlag(mapped["protected"])
        val positiveVotes = (mapped["positiveVotes"] ?: mapped["positive_votes"])?.toIntOrNull() ?: 0
        val negativeVotes = (mapped["negativeVotes"] ?: mapped["negative_votes"])?.toIntOrNull() ?: 0

        val extraMetadata = listOf(
            mapped["extra"],
            mapped["metadata"],
            mapped["quality"],
            mapped["resolution"],
            mapped["codec"],
            mapped["language"],
            mapped["description"]
        ).filterNotNull().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

        val candidateHeaders = buildMap {
            definition.streamUrl.headers.forEach { (k, v) -> put(k, interpolate(v, vars)) }
            mapped["referer"]?.takeIf { it.isNotBlank() }?.let { put(HttpHeaders.Referrer, it) }
            mapped["userAgent"]?.takeIf { it.isNotBlank() }?.let { put(HttpHeaders.UserAgent, it) }
        }

        val resolvedDirectUrl: String? = if (definition.streamUrl.steps.isEmpty()) {
            val template = definition.streamUrl.result.trim()
            val candidateUrl = if (template.isBlank() || template == "{{url}}" || template == "{{link}}" || template == "{{identifier}}") {
                resolveRelativeHttpUrl(baseRequestUrl, rawLink)
            } else {
                val urlVars = HashMap(vars).apply {
                    putAll(mapped)
                    put("url", rawLink)
                    put("link", rawLink)
                    put("identifier", rawLink)
                    put("ident", rawLink)
                    put("id", rawLink)
                }
                resolveRelativeHttpUrl(baseRequestUrl, htmlDecode(interpolate(template, urlVars)).trim())
            }
            candidateUrl.replace(" ", "%20").takeIf {
                it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
            }
        } else {
            null
        }

        return RawStreamCandidate(
            name = title,
            sizeBytes = sizeBytes,
            sizeLabel = StremioStream.formatByteSize(sizeBytes),
            identifierOrUrl = "${manifest.id}://$rawLink",
            sourceId = manifest.id,
            sourceName = manifest.name,
            directUrl = resolvedDirectUrl,
            headers = candidateHeaders,
            bingeGroup = mapped["bingeGroup"]?.takeIf { it.isNotBlank() },
            extraMetadata = extraMetadata,
            positiveVotes = positiveVotes,
            negativeVotes = negativeVotes,
            isProtected = isProtected
        )
    }

    private fun interpolateUrl(urlTemplate: String, vars: Map<String, String>): String {
        val qIdx = urlTemplate.indexOf('?')
        if (qIdx < 0) return interpolate(urlTemplate, vars, defaultUrlEncode = false)
        val basePart = urlTemplate.substring(0, qIdx)
        val queryPart = urlTemplate.substring(qIdx + 1)
        return interpolate(basePart, vars, defaultUrlEncode = false) + "?" +
            interpolate(queryPart, vars, defaultUrlEncode = true)
    }

    @OptIn(ExperimentalEncodingApi::class)
    internal fun interpolate(
        template: String,
        vars: Map<String, String> = variablesSnapshot,
        defaultUrlEncode: Boolean = false,
        defaultRegexEscape: Boolean = false
    ): String {
        return TEMPLATE_REGEX.replace(template) { match ->
            val key = match.groupValues[1]
            val filterChainRaw = match.groupValues.getOrNull(2).orEmpty()
            val filters = filterChainRaw.split('|').map { it.trim() }.filter { it.isNotEmpty() }

            var value = when (key) {
                "timestamp" -> (currentTimeMillis() / 1000L).toString()
                "timestamp_ms" -> currentTimeMillis().toString()
                else -> vars[key].orEmpty()
            }

            if (filters.isEmpty()) {
                return@replace when {
                    defaultUrlEncode -> value.encodeURLParameter()
                    defaultRegexEscape -> Regex.escape(value)
                    else -> value
                }
            }

            var explicitlyEncodedOrRaw = false
            var explicitlyRegexEscapedOrRaw = false
            for (filter in filters) {
                when (filter.lowercase()) {
                    "urlencode" -> {
                        value = value.encodeURLParameter()
                        explicitlyEncodedOrRaw = true
                    }
                    "urldecode" -> {
                        value = runCatching { value.decodeURLQueryComponent() }.getOrDefault(value)
                    }
                    "raw" -> {
                        explicitlyEncodedOrRaw = true
                        explicitlyRegexEscapedOrRaw = true
                    }
                    "regexescape" -> {
                        value = Regex.escape(value)
                        explicitlyRegexEscapedOrRaw = true
                    }
                    "base64" -> {
                        value = Base64.encode(value.encodeToByteArray())
                    }
                    "base64decode" -> {
                        value = runCatching { Base64.decode(value.trim()).decodeToString() }.getOrDefault(value)
                    }
                    "lowercase" -> value = value.lowercase()
                    "uppercase" -> value = value.uppercase()
                    "trim" -> value = value.trim()
                    "ascii" -> value = QueryNormalizer.stripDiacritics(value)
                    "normalize" -> value = QueryNormalizer.normalizeText(value)
                    "slug" -> value = QueryNormalizer.normalizeText(value).replace(' ', '-')
                    "digits" -> value = value.filter { it.isDigit() }
                    "pad2" -> value = value.trim().padStart(2, '0')
                    "htmldecode" -> value = htmlDecode(value)
                    "jsonescape" -> value = jsonEscape(value)
                    "timestamp" -> value = (currentTimeMillis() / 1000L).toString()
                    "timestamp_ms" -> value = currentTimeMillis().toString()
                    "length" -> value = value.length.toString()
                    "reverse" -> value = value.reversed()
                }
            }
            when {
                defaultUrlEncode && !explicitlyEncodedOrRaw -> value.encodeURLParameter()
                defaultRegexEscape && !explicitlyRegexEscapedOrRaw -> Regex.escape(value)
                else -> value
            }
        }
    }

    companion object {
        const val DEFAULT_HTTP_TIMEOUT_MS = 8_000L

        private val TEMPLATE_REGEX = Regex("""\{\{(\w+)((?:\|\w+)*)\}\}""")
        private val CDATA_REGEX = Regex("""^\s*<!\[CDATA\[(.*?)]]>\s*$""", RegexOption.DOT_MATCHES_ALL)
        private val DEC_ENTITY_REGEX = Regex("""&#(\d{1,7});""")
        private val HEX_ENTITY_REGEX = Regex("""&#x([0-9a-fA-F]{1,6});""")
        private val COMMA_THOUSANDS_INT_REGEX = Regex("""^\d{1,3}(?:,\d{3})+$""")
        private val HUMAN_SIZE_REGEX = Regex("""(\d+(?:[.,]\d+)?)\s*(TB|TiB|GB|GiB|MB|MiB|KB|KiB|T|G|M|K|B)\b""", RegexOption.IGNORE_CASE)
        private val JSON_FILTER_REGEX = Regex("""^([A-Za-z0-9_-]*)\[\?\(@\.([A-Za-z0-9_-]+)\s*(==|!=)\s*['"](.+?)['"]\)\](?:\[(\d+)\])?$""")
        private val JSON_INDEX_REGEX = Regex("""^([A-Za-z0-9_-]*)\[(\d+)\]$""")
        private val OPENING_TAG_REGEX = Regex("""^<[A-Za-z0-9_:-]+(?:\s+(?:[^>"'/]|"[^"]*"|'[^']*')*)?\s*/?>""")
        private const val ITOA64 = "./0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
        private const val MD5_CRYPT_MAGIC = "\$1\$"

        private val SUPPORTED_ACTIONS = setOf(
            "http", "parallel", "if", "when", "set", "clear", "assert",
            "sha1", "sha256", "md5", "md5crypt",
            "base64_encode", "base64_decode", "url_encode", "url_decode",
            "regex", "replace"
        )

        /**
         * Validates hard structural and syntax invariants of a [DeclarativeAddonDefinition].
         * Unknown actions are tolerated as forward-compatible no-ops (matching v1 behavior);
         * use [lintDefinition] to inspect non-fatal warnings such as unknown actions.
         */
        fun validateDefinition(def: DeclarativeAddonDefinition): List<String> {
            val errors = mutableListOf<String>()
            if (def.manifest.id.isBlank()) errors.add("manifest.id must not be blank")
            if (def.manifest.name.isBlank()) errors.add("manifest.name must not be blank")

            fun validateSteps(scopeName: String, steps: List<DeclarativeStepDefinition>) {
                steps.forEachIndexed { idx, step ->
                    val actionLower = step.action.lowercase()
                    if (actionLower == "http" && step.url.isBlank()) {
                        errors.add("$scopeName[$idx]: http step requires non-blank url")
                    }
                    if ((actionLower == "regex" || actionLower == "replace") && step.pattern.isNotBlank()) {
                        runCatching { Regex(step.pattern) }.onFailure {
                            errors.add("$scopeName[$idx]: invalid regex '${step.pattern}': ${it.message}")
                        }
                    }
                    if (!step.listPattern.isNullOrBlank()) {
                        runCatching { Regex(step.listPattern) }.onFailure {
                            errors.add("$scopeName[$idx]: invalid listPattern: ${it.message}")
                        }
                    }
                    if (step.steps.isNotEmpty()) {
                        validateSteps("$scopeName[$idx].steps", step.steps)
                    }
                }
            }

            validateSteps("auth.login", def.auth.login)
            validateSteps("auth.check", def.auth.check)
            validateSteps("auth.logout", def.auth.logout)
            validateSteps("search.steps", def.search.steps)
            validateSteps("search.movieSteps", def.search.movieSteps)
            validateSteps("search.seriesSteps", def.search.seriesSteps)
            validateSteps("streamUrl.steps", def.streamUrl.steps)

            if (!def.auth.expiredPattern.isNullOrBlank()) {
                runCatching { Regex(def.auth.expiredPattern) }.onFailure {
                    errors.add("auth.expiredPattern: invalid regex: ${it.message}")
                }
            }
            return errors
        }

        /**
         * Returns non-fatal advisory warnings (e.g., unrecognized future action names or list steps without itemMapping).
         */
        fun lintDefinition(def: DeclarativeAddonDefinition): List<String> {
            val warnings = mutableListOf<String>()
            fun lintSteps(scopeName: String, steps: List<DeclarativeStepDefinition>) {
                steps.forEachIndexed { idx, step ->
                    if (step.action.lowercase() !in SUPPORTED_ACTIONS) {
                        warnings.add("$scopeName[$idx]: unrecognized action '${step.action}' (will be skipped)")
                    }
                    if ((!step.listElement.isNullOrBlank() || !step.listPattern.isNullOrBlank()) && step.itemMapping.isEmpty()) {
                        warnings.add("$scopeName[$idx]: list step has empty itemMapping (will produce no items)")
                    }
                    if (step.steps.isNotEmpty()) lintSteps("$scopeName[$idx].steps", step.steps)
                }
            }
            lintSteps("auth.login", def.auth.login)
            lintSteps("auth.check", def.auth.check)
            lintSteps("auth.logout", def.auth.logout)
            lintSteps("search.steps", def.search.steps)
            lintSteps("search.movieSteps", def.search.movieSteps)
            lintSteps("search.seriesSteps", def.search.seriesSteps)
            lintSteps("streamUrl.steps", def.streamUrl.steps)
            return warnings
        }

        private fun firstNonBlank(vararg values: String?): String =
            values.firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()

        internal fun isTruthyFlag(raw: String?): Boolean {
            val clean = raw?.trim()?.lowercase().orEmpty()
            return clean == "1" || clean == "true" || clean == "yes"
        }

        internal fun parseSizeBytes(raw: String): Long {
            val cleaned = raw.trim()
            if (cleaned.isEmpty()) return 0L
            // Direct integer bytes (tolerating thin spaces or comma-grouped thousands like "1,234,567")
            val withoutSpaces = cleaned.replace(" ", "").replace("\u00A0", "")
            withoutSpaces.toLongOrNull()?.let { return it.coerceAtLeast(0L) }
            if (COMMA_THOUSANDS_INT_REGEX.matches(withoutSpaces)) {
                withoutSpaces.replace(",", "").toLongOrNull()?.let { return it.coerceAtLeast(0L) }
            }

            val match = HUMAN_SIZE_REGEX.find(cleaned) ?: return 0L
            val number = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return 0L
            val unit = match.groupValues[2].uppercase()
            val multiplier = when {
                unit.startsWith("T") -> 1024.0 * 1024.0 * 1024.0 * 1024.0
                unit.startsWith("G") -> 1024.0 * 1024.0 * 1024.0
                unit.startsWith("M") -> 1024.0 * 1024.0
                unit.startsWith("K") -> 1024.0
                else -> 1.0
            }
            return (number * multiplier).roundToLong().coerceAtLeast(0L)
        }

        internal fun matchesFilterRule(actual: String, rule: String): Boolean {
            val cleanActual = actual.trim()
            val cleanRule = rule.trim()
            return when {
                cleanRule.startsWith("!~") -> {
                    val pat = cleanRule.substring(2)
                    runCatching { !Regex(pat, RegexOption.IGNORE_CASE).containsMatchIn(cleanActual) }.getOrDefault(true)
                }
                cleanRule.startsWith("~") -> {
                    val pat = cleanRule.substring(1)
                    runCatching { Regex(pat, RegexOption.IGNORE_CASE).containsMatchIn(cleanActual) }.getOrDefault(false)
                }
                cleanRule.startsWith(">=") -> {
                    val target = cleanRule.substring(2).trim().toDoubleOrNull() ?: return false
                    (cleanActual.toDoubleOrNull() ?: return false) >= target
                }
                cleanRule.startsWith("<=") -> {
                    val target = cleanRule.substring(2).trim().toDoubleOrNull() ?: return false
                    (cleanActual.toDoubleOrNull() ?: return false) <= target
                }
                cleanRule.startsWith(">") -> {
                    val target = cleanRule.substring(1).trim().toDoubleOrNull() ?: return false
                    (cleanActual.toDoubleOrNull() ?: return false) > target
                }
                cleanRule.startsWith("<") -> {
                    val target = cleanRule.substring(1).trim().toDoubleOrNull() ?: return false
                    (cleanActual.toDoubleOrNull() ?: return false) < target
                }
                cleanRule.startsWith("!") -> {
                    !cleanActual.equals(cleanRule.substring(1).trim(), ignoreCase = true)
                }
                else -> cleanActual.equals(cleanRule, ignoreCase = true)
            }
        }

        internal fun resolveRelativeHttpUrl(baseUrl: String, relativeOrAbsolute: String): String {
            val target = relativeOrAbsolute.trim()
            if (target.isEmpty()) return ""
            if (target.startsWith("http://", ignoreCase = true) ||
                target.startsWith("https://", ignoreCase = true)
            ) {
                return target
            }
            val cleanBase = baseUrl.substringBefore('?').substringBefore('#')
            val schemeIdx = cleanBase.indexOf("://")
            if (schemeIdx <= 0) return target
            val scheme = cleanBase.substring(0, schemeIdx)
            val hostEnd = cleanBase.indexOf('/', schemeIdx + 3)
            val origin = if (hostEnd > 0) cleanBase.substring(0, hostEnd) else cleanBase
            return when {
                target.startsWith("//") -> "$scheme:$target"
                target.startsWith("/") -> "$origin$target"
                else -> {
                    val baseDir = cleanBase.substringBeforeLast('/', origin)
                    "$baseDir/$target"
                }
            }
        }

        private fun mergeCookiePairs(existing: String, newPairs: List<String>): String {
            val map = linkedMapOf<String, String>()
            existing.split(';').map { it.trim() }.filter { it.contains('=') }.forEach { pair ->
                val k = pair.substringBefore('=').trim()
                val v = pair.substringAfter('=').trim()
                if (k.isNotEmpty()) map[k] = v
            }
            newPairs.filter { it.contains('=') }.forEach { pair ->
                val k = pair.substringBefore('=').trim()
                val v = pair.substringAfter('=').trim()
                if (k.isNotEmpty()) map[k] = v
            }
            return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }

        private fun jsonEscape(input: String): String = buildString(input.length + 4) {
            for (ch in input) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
        }

        private fun codePointToUtf16String(cp: Int): String? {
            if (cp < 32 || cp > 0x10FFFF || cp in 0xD800..0xDFFF) return null
            if (cp <= 0xFFFF) return cp.toChar().toString()
            val adjusted = cp - 0x10000
            val high = (0xD800 + (adjusted ushr 10)).toChar()
            val low = (0xDC00 + (adjusted and 0x3FF)).toChar()
            return charArrayOf(high, low).concatToString()
        }

        /**
         * Decodes named and numeric XML/HTML entities. Decodes `&amp;` LAST so double-escaped
         * strings like `&amp;lt;` become `&lt;` rather than `<`.
         */
        internal fun htmlDecode(input: String): String {
            var out = DEC_ENTITY_REGEX.replace(input) { m ->
                val cp = m.groupValues[1].toIntOrNull()
                if (cp != null) codePointToUtf16String(cp) ?: m.value else m.value
            }
            out = HEX_ENTITY_REGEX.replace(out) { m ->
                val cp = m.groupValues[1].toIntOrNull(16)
                if (cp != null) codePointToUtf16String(cp) ?: m.value else m.value
            }
            return out
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
        }

        /**
         * Unwraps CDATA verbatim (without HTML entity decoding) or HTML-decodes plain XML text.
         */
        internal fun cleanXmlText(raw: String): String {
            val trimmed = raw.trim()
            val cdata = CDATA_REGEX.find(trimmed)
            if (cdata != null) {
                return cdata.groupValues[1].trim()
            }
            return htmlDecode(trimmed)
        }

        /**
         * Bit-exact Unix MD5-crypt (`$1$salt$hash`) matching `AddonEngine._md5crypt` in original KELP.
         */
        internal fun md5Crypt(password: String, salt: String): String {
            var cleanSalt = salt
            if (cleanSalt.startsWith(MD5_CRYPT_MAGIC)) {
                cleanSalt = cleanSalt.substring(MD5_CRYPT_MAGIC.length)
            }
            if (cleanSalt.length > 8) {
                cleanSalt = cleanSalt.substring(0, 8)
            }

            val pwBytes = password.encodeToByteArray()
            val magicBytes = MD5_CRYPT_MAGIC.encodeToByteArray()
            val saltBytes = cleanSalt.encodeToByteArray()

            val ctx = ArrayList<Byte>(pwBytes.size + magicBytes.size + saltBytes.size + 32)
            for (b in pwBytes) ctx.add(b)
            for (b in magicBytes) ctx.add(b)
            for (b in saltBytes) ctx.add(b)

            val altResult = md5Bytes("$password$cleanSalt$password".encodeToByteArray())
            val plen = pwBytes.size
            var i = plen
            while (i > 0) {
                val take = if (i > 16) 16 else i
                for (k in 0 until take) ctx.add(altResult[k])
                i -= 16
            }

            i = plen
            while (i > 0) {
                if ((i and 1) != 0) {
                    ctx.add(0)
                } else {
                    ctx.add(if (pwBytes.isNotEmpty()) pwBytes[0] else 0)
                }
                i = i shr 1
            }

            var result = md5Bytes(ctx.toByteArray())

            for (round in 0 until 1000) {
                val ctx2 = ArrayList<Byte>(64)
                if ((round and 1) != 0) {
                    for (b in pwBytes) ctx2.add(b)
                } else {
                    for (b in result) ctx2.add(b)
                }
                if (round % 3 != 0) {
                    for (b in saltBytes) ctx2.add(b)
                }
                if (round % 7 != 0) {
                    for (b in pwBytes) ctx2.add(b)
                }
                if ((round and 1) != 0) {
                    for (b in result) ctx2.add(b)
                } else {
                    for (b in pwBytes) ctx2.add(b)
                }
                result = md5Bytes(ctx2.toByteArray())
            }

            fun u8(idx: Int): Int = result[idx].toInt() and 0xFF

            fun to64(v: Int, n: Int): String {
                val sb = StringBuilder(n)
                var value = v
                repeat(n) {
                    sb.append(ITOA64[value and 0x3F])
                    value = value ushr 6
                }
                return sb.toString()
            }

            return buildString {
                append(MD5_CRYPT_MAGIC)
                append(cleanSalt)
                append('$')
                append(to64((u8(0) shl 16) or (u8(6) shl 8) or u8(12), 4))
                append(to64((u8(1) shl 16) or (u8(7) shl 8) or u8(13), 4))
                append(to64((u8(2) shl 16) or (u8(8) shl 8) or u8(14), 4))
                append(to64((u8(3) shl 16) or (u8(9) shl 8) or u8(15), 4))
                append(to64((u8(4) shl 16) or (u8(10) shl 8) or u8(5), 4))
                append(to64(u8(11), 2))
            }
        }

        private fun buildXmlTagRegex(tagName: String): Regex {
            val escaped = Regex.escape(tagName)
            // Excludes unquoted '/' from attribute char class so attributed self-closing tags
            // (<item id="1" href="https://a/b"/>) never swallow across to a sibling </item>
            return Regex(
                """<$escaped(?:\s+(?:[^>"'/]|"[^"]*"|'[^']*')*)?(?:\s*/>|>(.*?)</$escaped>)""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
        }

        internal fun extractXmlListBlocks(xml: String, listPath: String): List<Pair<String, String>> {
            val segments = listPath.split('/', '.').map { it.trim() }.filter { it.isNotEmpty() }
            if (segments.isEmpty()) return emptyList()
            var container = xml
            for (parent in segments.dropLast(1)) {
                val parentMatch = buildXmlTagRegex(parent).find(container) ?: return emptyList()
                container = parentMatch.groupValues.getOrNull(1) ?: return emptyList()
            }
            val leafTag = segments.last()
            return buildXmlTagRegex(leafTag).findAll(container).map { match ->
                val inner = if (match.value.endsWith("/>")) "" else match.groupValues.getOrNull(1).orEmpty()
                match.value to inner
            }.toList()
        }

        internal fun extractXmlValue(xml: String, path: String): String? {
            if (path.contains("@")) {
                val (rawTagPath, attr) = path.split("@", limit = 2)
                val cleanAttr = Regex.escape(attr.trim())
                val attrRegex = Regex("""(?<![A-Za-z0-9_-])$cleanAttr\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)

                if (rawTagPath.isBlank()) {
                    val openingTag = OPENING_TAG_REGEX.find(xml.trimStart())?.value ?: xml
                    return attrRegex.find(openingTag)?.groupValues?.get(1)?.let { cleanXmlText(it) }
                }
                val segments = rawTagPath.split('/', '.').map { it.trim() }.filter { it.isNotEmpty() }
                var scope = xml
                for (parent in segments.dropLast(1)) {
                    val parentMatch = buildXmlTagRegex(parent).find(scope) ?: return null
                    scope = parentMatch.groupValues.getOrNull(1) ?: return null
                }
                val targetTag = Regex.escape(segments.last())
                val openTagRegex = Regex(
                    """<$targetTag(?:\s+(?:[^>"'/]|"[^"]*"|'[^']*')*)?\s*/?>""",
                    RegexOption.IGNORE_CASE
                )
                val openTag = openTagRegex.find(scope)?.value ?: return null
                return attrRegex.find(openTag)?.groupValues?.get(1)?.let { cleanXmlText(it) }
            }

            val segments = path.split('/', '.').map { it.trim() }.filter { it.isNotEmpty() }
            if (segments.isEmpty()) return null
            var scope = xml
            for (seg in segments.dropLast(1)) {
                val match = buildXmlTagRegex(seg).find(scope) ?: return null
                scope = match.groupValues.getOrNull(1) ?: return null
            }
            val leafMatch = buildXmlTagRegex(segments.last()).find(scope) ?: return null
            // Self-closing tag (<password/> or <item id="1"/>) returns empty string cleanly
            val rawContent = if (leafMatch.value.endsWith("/>")) "" else leafMatch.groupValues.getOrNull(1).orEmpty()
            return cleanXmlText(rawContent)
        }

        private fun extractJsonElementAsString(targetEl: JsonElement?): String = when (targetEl) {
            is JsonPrimitive -> targetEl.contentOrNull.orEmpty()
            is JsonArray -> (targetEl.firstOrNull() as? JsonPrimitive)?.contentOrNull.orEmpty()
            else -> ""
        }

        internal fun extractJsonValue(rawJson: String, path: String): String? {
            val root = runCatching { StremioAddonClient.DefaultStremioJson.parseToJsonElement(rawJson) }.getOrNull()
                ?: return null
            val target = navigateJsonElement(root, path) ?: return null
            return when (target) {
                is JsonPrimitive -> target.contentOrNull
                is JsonArray -> (target.firstOrNull() as? JsonPrimitive)?.contentOrNull
                else -> target.toString()
            }
        }

        private fun splitJsonPathSegments(path: String): List<String> {
            val segments = mutableListOf<String>()
            val sb = StringBuilder()
            var depth = 0
            for (ch in path) {
                when (ch) {
                    '[' -> {
                        depth++
                        sb.append(ch)
                    }
                    ']' -> {
                        depth--
                        sb.append(ch)
                    }
                    '.' -> {
                        if (depth == 0) {
                            if (sb.isNotEmpty()) {
                                segments.add(sb.toString())
                                sb.clear()
                            }
                        } else {
                            sb.append(ch)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            if (sb.isNotEmpty()) segments.add(sb.toString())
            return segments
        }

        internal fun navigateJsonElement(root: JsonElement, path: String): JsonElement? {
            val trimmed = path.trim().removePrefix("$.").removePrefix("$")
            if (trimmed.isBlank() || trimmed == ".") return root
            var current: JsonElement? = root

            for (segment in splitJsonPathSegments(trimmed)) {
                val cur = current ?: return null

                val filterMatch = JSON_FILTER_REGEX.find(segment)
                if (filterMatch != null) {
                    val arrayKey = filterMatch.groupValues[1]
                    val filterKey = filterMatch.groupValues[2]
                    val op = filterMatch.groupValues[3]
                    val filterVal = filterMatch.groupValues[4]
                    val postIndex = filterMatch.groupValues.getOrNull(5)?.toIntOrNull()
                    val arr = if (arrayKey.isEmpty()) {
                        cur as? JsonArray
                    } else {
                        (cur as? JsonObject)?.get(arrayKey) as? JsonArray
                    } ?: return null
                    val filtered = arr.filter { item ->
                        val actual = ((item as? JsonObject)?.get(filterKey) as? JsonPrimitive)?.contentOrNull
                        if (op == "!=") actual != filterVal else actual == filterVal
                    }
                    current = if (postIndex != null) filtered.getOrNull(postIndex) else JsonArray(filtered)
                    continue
                }

                val indexMatch = JSON_INDEX_REGEX.find(segment)
                if (indexMatch != null) {
                    val key = indexMatch.groupValues[1]
                    val idx = indexMatch.groupValues[2].toInt()
                    val arr = if (key.isEmpty()) cur as? JsonArray else (cur as? JsonObject)?.get(key) as? JsonArray
                    current = arr?.getOrNull(idx)
                    continue
                }

                current = when (cur) {
                    is JsonObject -> cur[segment]
                    is JsonArray -> {
                        val idx = segment.toIntOrNull()
                        if (idx != null) cur.getOrNull(idx) else cur.firstOrNull()?.let { (it as? JsonObject)?.get(segment) }
                    }
                    else -> null
                }
            }
            return current
        }
    }
}
