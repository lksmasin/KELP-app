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
import page.kelp.core.platform.md5Hex
import page.kelp.core.platform.sha1Hex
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
    val responseType: String = "json",
    val outputs: Map<String, String> = emptyMap(),
    val listElement: String? = null,
    val itemMapping: Map<String, String> = emptyMap(),
    val input: String = "",
    val pattern: String = "",
    val output: String = "",
    val value: String = "",
    val variable: String = "",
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
    val author: String = "",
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
 * Provider-neutral declarative HTTP pipeline addon resolver.
 * Executes user-defined JSON workflows without any hardcoded hoster logic.
 */
class DeclarativeJsonAddonResolver(
    private val httpClient: HttpClient,
    val definition: DeclarativeAddonDefinition,
    override val priority: Int = 80,
    private val json: Json = StremioAddonClient.DefaultStremioJson
) : MediaSourceResolver {

    private val variables = mutableMapOf<String, String>()

    override val manifest: AddonManifest = AddonManifest(
        id = definition.manifest.id,
        name = definition.manifest.name,
        version = definition.manifest.version,
        description = definition.manifest.description,
        protocolType = AddonProtocolType.DECLARATIVE_JSON,
        capabilities = setOf(AddonCapability.STREAM, AddonCapability.SEARCH, AddonCapability.AUTH),
        authFields = definition.auth.fields,
        iconUrl = definition.manifest.iconUrl
    )

    override suspend fun authenticate(credentials: Map<String, String>): Boolean {
        variables.putAll(credentials)
        if (definition.auth.login.isEmpty()) return true
        return executePipeline(definition.auth.login)
    }

    override suspend fun isAuthenticated(): Boolean {
        if (definition.auth.type.equals("none", ignoreCase = true)) return true
        if (definition.auth.check.isNotEmpty()) {
            return executePipeline(definition.auth.check)
        }
        return !variables["token"].isNullOrBlank()
    }

    override suspend fun logout() {
        if (definition.auth.logout.isNotEmpty()) {
            executePipeline(definition.auth.logout)
        }
        variables.remove("token")
    }

    override suspend fun fetchCatalog(
        type: MediaType,
        catalogId: String,
        searchQuery: String?,
        skip: Int
    ): List<MediaSummary> = emptyList()

    override suspend fun resolveStreams(
        request: StreamResolveRequest,
        normalizedQueries: List<String>
    ): List<RawStreamCandidate> {
        val seenLinks = mutableSetOf<String>()
        val results = mutableListOf<RawStreamCandidate>()
        val queries = normalizedQueries.ifEmpty { listOf(request.title) }

        for (query in queries) {
            val found = searchByQuery(query, page = 1)
            for (item in found) {
                if (seenLinks.add(item.identifierOrUrl)) {
                    results.add(item)
                }
            }
        }
        return results
    }

    override suspend fun searchByQuery(query: String, page: Int): List<RawStreamCandidate> {
        variables["query"] = query
        variables["page"] = page.toString()

        val items = mutableListOf<RawStreamCandidate>()
        for (step in definition.search.steps) {
            if (!step.listElement.isNullOrBlank()) {
                val extracted = executeListHttpStep(step)
                items.addAll(extracted)
            } else {
                val ok = executeSingleStep(step)
                if (!ok && !step.optional) break
            }
        }
        return items.sortedByDescending { it.sizeBytes }
    }

    override suspend fun resolvePlayableUrl(identifierOrUrl: String): String? {
        if (definition.streamUrl.steps.isEmpty()) return identifierOrUrl
        val rawId = identifierOrUrl.removePrefix("${manifest.id}://")
        variables["identifier"] = rawId
        val ok = executePipeline(definition.streamUrl.steps)
        if (!ok) return null
        val resolved = interpolate(definition.streamUrl.result).replace(" ", "%20").trim()
        return resolved.takeIf { it.isNotBlank() }
    }

    override suspend fun getPlaybackHeaders(): Map<String, String> =
        definition.streamUrl.headers.mapValues { (_, v) -> interpolate(v) }

    private suspend fun executePipeline(steps: List<DeclarativeStepDefinition>): Boolean {
        for (step in steps) {
            val ok = executeSingleStep(step)
            if (!ok && !step.optional) return false
        }
        return true
    }

    private suspend fun executeSingleStep(step: DeclarativeStepDefinition): Boolean {
        return when (step.action.lowercase()) {
            "set" -> {
                variables[step.output] = interpolate(step.value)
                true
            }
            "clear" -> {
                if (step.variable.isNotBlank()) variables.remove(step.variable)
                true
            }
            "assert" -> {
                val actual = variables[step.variable].orEmpty()
                actual == interpolate(step.equals)
            }
            "sha1" -> {
                variables[step.output] = sha1Hex(interpolate(step.input))
                true
            }
            "md5" -> {
                variables[step.output] = md5Hex(interpolate(step.input))
                true
            }
            "regex" -> {
                val source = interpolate(step.input)
                val match = Regex(step.pattern).find(source) ?: return false
                val value = match.groupValues.getOrNull(step.group) ?: return false
                variables[step.output] = value
                true
            }
            "http" -> {
                val targetUrl = interpolate(step.url)
                val response = runCatching {
                    httpClient.request(targetUrl) {
                        method = HttpMethod.parse(step.method.uppercase())
                        step.headers.forEach { (k, v) -> header(k, interpolate(v)) }
                        step.contentType?.let { contentType(ContentType.parse(it)) }
                        step.body?.let { setBody(interpolate(it)) }
                    }
                }.getOrNull() ?: return false

                val bodyText = response.bodyAsText()
                variables["_response"] = bodyText
                variables["_http_status"] = response.status.value.toString()
                if (response.status.value != 200) return false

                for ((varName, path) in step.outputs) {
                    val extracted = if (step.responseType.equals("xml", ignoreCase = true)) {
                        extractXmlValue(bodyText, path)
                    } else {
                        extractJsonValue(bodyText, path)
                    } ?: return false
                    variables[varName] = extracted
                }
                true
            }
            else -> true
        }
    }

    private suspend fun executeListHttpStep(step: DeclarativeStepDefinition): List<RawStreamCandidate> {
        val targetUrl = interpolate(step.url)
        val response = runCatching {
            httpClient.request(targetUrl) {
                method = HttpMethod.parse(step.method.uppercase())
                step.headers.forEach { (k, v) -> header(k, interpolate(v)) }
                step.contentType?.let { contentType(ContentType.parse(it)) }
                step.body?.let { setBody(interpolate(it)) }
            }
        }.getOrNull() ?: return emptyList()

        if (response.status.value != 200) return emptyList()
        val bodyText = response.bodyAsText()
        val listPath = step.listElement ?: return emptyList()

        return if (step.responseType.equals("xml", ignoreCase = true)) {
            val tagRegex = Regex(
                """<$listPath\b[^>]*>(.*?)</$listPath>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
            tagRegex.findAll(bodyText).mapNotNull { match ->
                val block = match.groupValues[1]
                val mapped = step.itemMapping.mapValues { (_, path) -> extractXmlValue(block, path).orEmpty() }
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
                    (navigateJsonElement(element, path) as? JsonPrimitive)?.contentOrNull.orEmpty()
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

    @OptIn(ExperimentalEncodingApi::class)
    internal fun interpolate(template: String): String {
        return TEMPLATE_REGEX.replace(template) { match ->
            val key = match.groupValues[1]
            val filter = match.groupValues.getOrNull(2).orEmpty()
            val rawVal = when (key) {
                "timestamp" -> (currentTimeMillis() / 1000L).toString()
                "timestamp_ms" -> currentTimeMillis().toString()
                else -> variables[key].orEmpty()
            }
            when (filter.lowercase()) {
                "urlencode" -> rawVal.encodeURLParameter()
                "base64" -> Base64.encode(rawVal.encodeToByteArray())
                "lowercase" -> rawVal.lowercase()
                "uppercase" -> rawVal.uppercase()
                "trim" -> rawVal.trim()
                "length" -> rawVal.length.toString()
                "reverse" -> rawVal.reversed()
                else -> rawVal
            }
        }
    }

    companion object {
        private val TEMPLATE_REGEX = Regex("""\{\{(\w+)(?:\|(\w+))?\}\}""")

        internal fun extractXmlValue(xml: String, path: String): String? {
            if (path.contains("@")) {
                val (tag, attr) = path.split("@", limit = 2)
                val regex = if (tag.isBlank()) {
                    Regex("""\b$attr\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
                } else {
                    Regex("""<$tag\b[^>]*\b$attr\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
                }
                return regex.find(xml)?.groupValues?.get(1)
            }
            val regex = Regex(
                """<$path\b[^>]*>(.*?)</$path>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
            return regex.find(xml)?.groupValues?.get(1)?.trim()
        }

        internal fun extractJsonValue(rawJson: String, path: String): String? {
            val root = runCatching { StremioAddonClient.DefaultStremioJson.parseToJsonElement(rawJson) }.getOrNull()
                ?: return null
            return (navigateJsonElement(root, path) as? JsonPrimitive)?.contentOrNull
        }

        internal fun navigateJsonElement(root: JsonElement, path: String): JsonElement? {
            if (path.isBlank() || path == ".") return root
            var current: JsonElement? = root
            for (segment in path.split('.').filter { it.isNotBlank() }) {
                val cur = current ?: return null
                val indexMatch = Regex("""^(\w+)\[(\d+)\]$""").find(segment)
                current = if (indexMatch != null) {
                    val key = indexMatch.groupValues[1]
                    val idx = indexMatch.groupValues[2].toInt()
                    val arr = (cur as? JsonObject)?.get(key) as? JsonArray
                    arr?.getOrNull(idx)
                } else {
                    (cur as? JsonObject)?.get(segment)
                }
            }
            return current
        }
    }
}
