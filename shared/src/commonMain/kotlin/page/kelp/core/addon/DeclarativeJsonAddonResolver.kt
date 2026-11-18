package page.kelp.core.addon

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
import page.kelp.core.search.QueryNormalizer
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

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
    val itemMapping: Map<String, String> = emptyMap(),
    val input: String = "",
    val salt: String = "",
    val pattern: String = "",
    val output: String = "",
    val value: String = "",
    val variable: String = "",
    val variables: List<String> = emptyList(),
    val steps: List<DeclarativeStepDefinition> = emptyList(),
    val equals: String = "",
    val group: Int = 1,
    val optional: Boolean = false
)

@Serializable
data class DeclarativeAuthSpec(
    val type: String = "none",
    val fields: List<AddonAuthField> = emptyList(),
    val login: List<DeclarativeStepDefinition> = emptyList(),
    val check: List<DeclarativeStepDefinition> = emptyList(),
    val logout: List<DeclarativeStepDefinition> = emptyList()
)

@Serializable
data class DeclarativeSearchSpec(
    val steps: List<DeclarativeStepDefinition> = emptyList()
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
 * Provider-neutral declarative HTTP pipeline addon resolver (Original KELP JSON Addon Engine).
 * Executes user-defined JSON workflows (`http`, `md5crypt`, `sha1`, `md5`, `regex`, `assert`, `clear`, `set`, `parallel`)
 * without any hardcoded hoster logic.
 */
class DeclarativeJsonAddonResolver(
    private val httpClient: HttpClient,
    val definition: DeclarativeAddonDefinition,
    override val priority: Int = 85,
    val sourceUrl: String? = null,
    private val json: Json = StremioAddonClient.DefaultStremioJson
) : MediaSourceResolver {

    private val authMutex = Mutex()
    private val variables = mutableMapOf<String, String>()
    var lastError: String? = null
        private set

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

    fun updateCredentials(credentials: Map<String, String>) {
        variables.putAll(credentials)
    }

    override suspend fun authenticate(credentials: Map<String, String>): Boolean {
        lastError = null
        variables.putAll(credentials)
        if (definition.auth.login.isEmpty()) return true
        return executePipeline(definition.auth.login, variables)
    }

    override suspend fun isAuthenticated(): Boolean {
        if (definition.auth.type.equals("none", ignoreCase = true) && definition.auth.fields.isEmpty()) {
            return true
        }
        if (!variables["token"].isNullOrBlank()) {
            return true
        }
        if (definition.auth.check.isNotEmpty()) {
            return executePipeline(definition.auth.check, variables)
        }
        if (definition.auth.login.isEmpty() && definition.auth.fields.isNotEmpty()) {
            return definition.auth.fields.filter { it.required }.all { !variables[it.key].isNullOrBlank() }
        }
        return !variables["token"].isNullOrBlank()
    }

    override suspend fun logout() {
        if (definition.auth.logout.isNotEmpty()) {
            executePipeline(definition.auth.logout, variables)
        }
        for (field in definition.auth.fields) {
            variables.remove(field.key)
        }
        variables.remove("token")
    }

    private suspend fun ensureLoggedIn() {
        if (definition.auth.type.equals("none", ignoreCase = true) && definition.auth.fields.isEmpty()) {
            return
        }
        if (!variables["token"].isNullOrBlank()) {
            return
        }
        if (definition.auth.login.isEmpty() && definition.auth.fields.isNotEmpty()) {
            return
        }
        authMutex.withLock {
            if (!variables["token"].isNullOrBlank()) return@withLock
            val requiredFields = definition.auth.fields.filter { it.required }
            if (requiredFields.isNotEmpty() && requiredFields.all { !variables[it.key].isNullOrBlank() }) {
                val creds = definition.auth.fields.mapNotNull { field ->
                    variables[field.key]?.let { field.key to it }
                }.toMap()
                authenticate(creds)
            }
        }
    }

    override suspend fun fetchCatalog(
        type: MediaType,
        catalogId: String,
        searchQuery: String?,
        skip: Int
    ): List<MediaSummary> = emptyList()

    /**
     * Deduplicates redundant punctuation/case query variants so text search APIs
     * only receive distinct, high-signal queries, and executes them concurrently.
     */
    private fun selectEffectiveSearchQueries(rawQueries: List<String>, fallbackTitle: String): List<String> {
        val source = rawQueries.ifEmpty { listOf(fallbackTitle) }
        val selected = mutableListOf<String>()
        val seenKeys = mutableSetOf<String>()

        for (q in source) {
            val trimmed = q.trim()
            if (trimmed.isBlank()) continue
            // Skip punctuation-heavy variants (. _ - () or compressed) when a clean space-separated query exists
            val hasPunctuationNoise = trimmed.contains('.') ||
                trimmed.contains('_') ||
                trimmed.contains('(') ||
                trimmed.contains(')')
            if (hasPunctuationNoise && selected.isNotEmpty()) continue

            val normTokens = QueryNormalizer.normalizeText(trimmed)
            if (normTokens.isBlank()) continue
            val isAscii = QueryNormalizer.stripDiacritics(trimmed) == trimmed
            val dedupKey = "${if (isAscii) "ascii" else "utf8"}:$normTokens"
            if (seenKeys.add(dedupKey)) {
                selected.add(trimmed)
                if (selected.size >= 6) break
            }
        }

        if (selected.isEmpty()) {
            return source.take(3)
        }
        return selected
    }

    override suspend fun resolveStreams(
        request: StreamResolveRequest,
        normalizedQueries: List<String>
    ): List<RawStreamCandidate> {
        ensureLoggedIn()
        val effectiveQueries = selectEffectiveSearchQueries(normalizedQueries, request.title)
        val seenLinks = mutableSetOf<String>()
        val results = mutableListOf<RawStreamCandidate>()

        // Execute search queries in parallel batches of up to 4 using isolated variable maps
        for (batch in effectiveQueries.chunked(4)) {
            val batchLists = coroutineScope {
                batch.map { query ->
                    async {
                        runCatching { searchByQueryInternal(query, page = 1) }.getOrDefault(emptyList())
                    }
                }.awaitAll()
            }
            for (found in batchLists) {
                for (item in found) {
                    if (seenLinks.add(item.identifierOrUrl)) {
                        results.add(item)
                    }
                }
            }
        }
        return results
    }

    override suspend fun searchByQuery(query: String, page: Int): List<RawStreamCandidate> {
        ensureLoggedIn()
        return searchByQueryInternal(query, page)
    }

    private suspend fun searchByQueryInternal(query: String, page: Int): List<RawStreamCandidate> {
        val localVars = HashMap(variables)
        localVars["query"] = query
        localVars["page"] = page.toString()

        val items = mutableListOf<RawStreamCandidate>()
        for (step in definition.search.steps) {
            if (!step.listElement.isNullOrBlank()) {
                val extracted = executeListHttpStep(step, localVars)
                items.addAll(extracted)
            } else {
                val ok = executeSingleStep(step, localVars)
                if (!ok && !step.optional) break
            }
        }
        return items.sortedByDescending { it.sizeBytes }
    }

    override suspend fun resolvePlayableUrl(identifierOrUrl: String): String? {
        ensureLoggedIn()
        if (definition.streamUrl.steps.isEmpty()) return identifierOrUrl
        val rawId = identifierOrUrl.removePrefix("${manifest.id}://")

        suspend fun attemptResolve(): String? {
            val localVars = HashMap(variables)
            localVars["identifier"] = rawId
            localVars["ident"] = rawId
            localVars["link"] = rawId
            localVars["id"] = rawId
            localVars["url"] = rawId

            val ok = executePipeline(definition.streamUrl.steps, localVars)
            if (!ok) return null
            val resolved = htmlDecode(interpolate(definition.streamUrl.result, localVars))
                .trim()
                .replace(" ", "%20")
            return resolved.takeIf { it.isNotBlank() && !it.startsWith("{{") }
        }

        val firstTry = attemptResolve()
        if (firstTry != null) return firstTry

        // If the session token expired on the remote server, re-authenticate once and retry
        if (definition.auth.login.isNotEmpty() && definition.auth.fields.isNotEmpty()) {
            authMutex.withLock {
                variables.remove("token")
            }
            ensureLoggedIn()
            return attemptResolve()
        }
        return null
    }

    override suspend fun getPlaybackHeaders(): Map<String, String> =
        definition.streamUrl.headers.mapValues { (_, v) -> interpolate(v, variables) }

    private suspend fun executePipeline(
        steps: List<DeclarativeStepDefinition>,
        vars: MutableMap<String, String>
    ): Boolean {
        for (step in steps) {
            val ok = executeSingleStep(step, vars)
            if (!ok && !step.optional) {
                if (lastError == null) lastError = "Step '${step.action}' failed"
                return false
            }
        }
        return true
    }

    private suspend fun executeSingleStep(
        step: DeclarativeStepDefinition,
        vars: MutableMap<String, String>
    ): Boolean {
        return when (step.action.lowercase()) {
            "parallel" -> {
                if (step.steps.isEmpty()) return true
                coroutineScope {
                    step.steps.map { sub -> async { executeSingleStep(sub, vars) || sub.optional } }
                        .awaitAll()
                        .all { it }
                }
            }
            "set" -> {
                vars[step.output] = interpolate(step.value, vars)
                true
            }
            "clear" -> {
                if (step.variable.isNotBlank()) vars.remove(step.variable)
                for (v in step.variables) {
                    if (v.isNotBlank()) vars.remove(v)
                }
                true
            }
            "assert" -> {
                val actual = vars[step.variable].orEmpty()
                actual == interpolate(step.equals, vars)
            }
            "sha1" -> {
                vars[step.output] = sha1Hex(interpolate(step.input, vars))
                true
            }
            "md5" -> {
                vars[step.output] = md5Hex(interpolate(step.input, vars))
                true
            }
            "md5crypt" -> {
                val input = interpolate(step.input, vars)
                val salt = interpolate(step.salt, vars)
                vars[step.output] = md5Crypt(input, salt)
                true
            }
            "regex" -> {
                if (step.optional && !vars[step.output].isNullOrEmpty()) {
                    return true
                }
                val source = interpolate(step.input, vars)
                val match = Regex(step.pattern).find(source)
                if (match == null) {
                    lastError = "Regex no match for '${step.output}'"
                    return false
                }
                val value = match.groupValues.getOrNull(step.group) ?: return false
                vars[step.output] = value
                true
            }
            "http" -> {
                val targetUrl = interpolateUrl(step.url, vars)
                val isFormUrlEncoded = step.contentType?.contains("x-www-form-urlencoded", ignoreCase = true) == true
                val response = runCatching {
                    httpClient.request(targetUrl) {
                        method = HttpMethod.parse(step.method.uppercase())
                        step.headers.forEach { (k, v) -> header(k, interpolate(v, vars)) }
                        step.contentType?.let { contentType(ContentType.parse(it)) }
                        step.body?.let { rawBody ->
                            setBody(interpolate(rawBody, vars, defaultUrlEncode = isFormUrlEncoded))
                        }
                    }
                }.getOrElse { e ->
                    lastError = "HTTP error: ${e.message}"
                    return false
                }

                val bodyText = response.bodyAsText()
                vars["_response"] = bodyText
                vars["_http_status"] = response.status.value.toString()
                if (response.status.value != 200) {
                    lastError = "HTTP ${step.method.uppercase()} -> ${response.status.value}"
                    return false
                }

                val isXml = when (step.responseType.lowercase()) {
                    "xml" -> true
                    "json" -> false
                    else -> bodyText.trimStart().startsWith("<")
                }

                for ((varName, path) in step.outputs) {
                    val extracted = if (isXml) {
                        extractXmlValue(bodyText, path)
                    } else {
                        extractJsonValue(bodyText, path)
                    } ?: return false
                    vars[varName] = extracted
                }
                true
            }
            else -> true
        }
    }

    private suspend fun executeListHttpStep(
        step: DeclarativeStepDefinition,
        vars: Map<String, String>
    ): List<RawStreamCandidate> {
        val targetUrl = interpolateUrl(step.url, vars)
        val isFormUrlEncoded = step.contentType?.contains("x-www-form-urlencoded", ignoreCase = true) == true
        val response = runCatching {
            httpClient.request(targetUrl) {
                method = HttpMethod.parse(step.method.uppercase())
                step.headers.forEach { (k, v) -> header(k, interpolate(v, vars)) }
                step.contentType?.let { contentType(ContentType.parse(it)) }
                step.body?.let { rawBody ->
                    setBody(interpolate(rawBody, vars, defaultUrlEncode = isFormUrlEncoded))
                }
            }
        }.getOrNull() ?: return emptyList()

        if (response.status.value != 200) return emptyList()
        val bodyText = response.bodyAsText()
        val listPath = step.listElement ?: return emptyList()

        val isXml = when (step.responseType.lowercase()) {
            "xml" -> true
            "json" -> false
            else -> bodyText.trimStart().startsWith("<")
        }

        return if (isXml) {
            val tagRegex = Regex(
                """<$listPath\b[^>]*>(.*?)</$listPath>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
            tagRegex.findAll(bodyText).mapNotNull { match ->
                val fullElement = match.value
                val block = match.groupValues[1]
                val mapped = step.itemMapping.mapValues { (_, path) ->
                    if (path.startsWith("@")) {
                        extractXmlValue(fullElement, path).orEmpty()
                    } else {
                        extractXmlValue(block, path).orEmpty()
                    }
                }
                val title = mapped["title"]?.ifBlank { mapped["name"] } ?: mapped["name"].orEmpty()
                val link = mapped["link"]?.ifBlank { mapped["url"] } ?: mapped["url"].orEmpty()
                if (title.isBlank() || link.isBlank()) return@mapNotNull null
                val sizeBytes = mapped["size"]?.toLongOrNull() ?: 0L
                RawStreamCandidate(
                    name = title,
                    sizeBytes = sizeBytes,
                    sizeLabel = StremioStream.formatByteSize(sizeBytes),
                    identifierOrUrl = "${manifest.id}://$link",
                    sourceId = manifest.id,
                    sourceName = manifest.name
                )
            }.toList()
        } else {
            val root = runCatching { json.parseToJsonElement(bodyText) }.getOrNull() ?: return emptyList()
            val array = navigateJsonElement(root, listPath) as? JsonArray ?: return emptyList()
            array.mapNotNull { element ->
                val mapped = step.itemMapping.mapValues { (_, path) ->
                    val targetEl = navigateJsonElement(element, path)
                    when (targetEl) {
                        is JsonPrimitive -> targetEl.contentOrNull.orEmpty()
                        is JsonArray -> (targetEl.firstOrNull() as? JsonPrimitive)?.contentOrNull.orEmpty()
                        else -> ""
                    }
                }
                val title = mapped["title"]?.ifBlank { mapped["name"] } ?: mapped["name"].orEmpty()
                val link = mapped["link"]?.ifBlank { mapped["url"] } ?: mapped["url"].orEmpty()
                if (title.isBlank() || link.isBlank()) return@mapNotNull null
                val sizeBytes = mapped["size"]?.toLongOrNull() ?: 0L
                RawStreamCandidate(
                    name = title,
                    sizeBytes = sizeBytes,
                    sizeLabel = StremioStream.formatByteSize(sizeBytes),
                    identifierOrUrl = "${manifest.id}://$link",
                    sourceId = manifest.id,
                    sourceName = manifest.name
                )
            }
        }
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
        vars: Map<String, String> = variables,
        defaultUrlEncode: Boolean = false
    ): String {
        return TEMPLATE_REGEX.replace(template) { match ->
            val key = match.groupValues[1]
            val filter = match.groupValues.getOrNull(2).orEmpty()
            val rawVal = when (key) {
                "timestamp" -> (currentTimeMillis() / 1000L).toString()
                "timestamp_ms" -> currentTimeMillis().toString()
                else -> vars[key].orEmpty()
            }
            when (filter.lowercase()) {
                "urlencode" -> rawVal.encodeURLParameter()
                "raw" -> rawVal
                "base64" -> Base64.encode(rawVal.encodeToByteArray())
                "lowercase" -> rawVal.lowercase()
                "uppercase" -> rawVal.uppercase()
                "trim" -> rawVal.trim()
                "htmldecode" -> htmlDecode(rawVal)
                "timestamp" -> (currentTimeMillis() / 1000L).toString()
                "timestamp_ms" -> currentTimeMillis().toString()
                "length" -> rawVal.length.toString()
                "reverse" -> rawVal.reversed()
                else -> if (defaultUrlEncode) rawVal.encodeURLParameter() else rawVal
            }
        }
    }

    companion object {
        private val TEMPLATE_REGEX = Regex("""\{\{(\w+)(?:\|(\w+))?\}\}""")
        private val CDATA_REGEX = Regex("""^\s*<!\[CDATA\[(.*?)]]>\s*$""", RegexOption.DOT_MATCHES_ALL)
        private const val ITOA64 = "./0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
        private const val MD5_CRYPT_MAGIC = "\$1\$"

        internal fun htmlDecode(input: String): String =
            input
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")

        internal fun cleanXmlText(raw: String): String {
            val trimmed = raw.trim()
            val unwrapped = CDATA_REGEX.find(trimmed)?.groupValues?.get(1)?.trim() ?: trimmed
            return htmlDecode(unwrapped)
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

        internal fun extractXmlValue(xml: String, path: String): String? {
            if (path.contains("@")) {
                val (tag, attr) = path.split("@", limit = 2)
                val regex = if (tag.isBlank()) {
                    Regex("""\b$attr\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
                } else {
                    Regex("""<$tag\b[^>]*\b$attr\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
                }
                return regex.find(xml)?.groupValues?.get(1)?.let { cleanXmlText(it) }
            }
            val regex = Regex(
                """<$path\b[^>]*>(.*?)</$path>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
            return regex.find(xml)?.groupValues?.get(1)?.let { cleanXmlText(it) }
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
            if (path.isBlank() || path == ".") return root
            var current: JsonElement? = root
            val filterRegex = Regex("""^(\w+)\[\?\(@\.(\w+)==['"](.+?)['"]\)\]$""")
            val indexRegex = Regex("""^(\w+)\[(\d+)\]$""")

            for (segment in splitJsonPathSegments(path)) {
                val cur = current ?: return null

                val filterMatch = filterRegex.find(segment)
                if (filterMatch != null) {
                    val arrayKey = filterMatch.groupValues[1]
                    val filterKey = filterMatch.groupValues[2]
                    val filterVal = filterMatch.groupValues[3]
                    val arr = (cur as? JsonObject)?.get(arrayKey) as? JsonArray ?: return null
                    val filtered = arr.filter { item ->
                        ((item as? JsonObject)?.get(filterKey) as? JsonPrimitive)?.contentOrNull == filterVal
                    }
                    current = JsonArray(filtered)
                    continue
                }

                val indexMatch = indexRegex.find(segment)
                if (indexMatch != null) {
                    val key = indexMatch.groupValues[1]
                    val idx = indexMatch.groupValues[2].toInt()
                    val arr = (cur as? JsonObject)?.get(key) as? JsonArray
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
