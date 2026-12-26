package page.kelp.core.model

import android.net.Uri
import android.util.Xml
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.PushbackInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import page.kelp.core.diagnostics.KelpLogger
import page.kelp.core.storage.AndroidSqlDriverContext

private const val DEFAULT_EPG_USER_AGENT = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 KELP/7.0"

actual suspend fun streamAndParseXmlTvSource(
    urlOrPath: String,
    userAgent: String?,
    preferredLang: String,
    allowedNormalizedKeys: Set<String>?,
    minStopEpochSec: Long?,
    maxStartEpochSec: Long?
): XmlTvStreamLoadResult = withContext(Dispatchers.IO) {
    val trimmed = urlOrPath.trim()
    if (trimmed.isBlank()) {
        return@withContext XmlTvStreamLoadResult(errorMessage = "Empty EPG URL")
    }

    var connection: HttpURLConnection? = null
    try {
        val rawStream: InputStream
        var statusCode: Int? = null
        var contentEncoding: String? = null

        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            val opened = openHttpStreamWithRedirects(
                initialUrl = trimmed,
                userAgent = userAgent?.takeIf { it.isNotBlank() } ?: DEFAULT_EPG_USER_AGENT
            )
            connection = opened.connection
            statusCode = opened.statusCode
            contentEncoding = opened.contentEncoding
            if (opened.stream == null) {
                return@withContext XmlTvStreamLoadResult(
                    httpStatus = statusCode,
                    errorMessage = opened.errorMessage ?: "HTTP $statusCode"
                )
            }
            rawStream = opened.stream
        } else if (trimmed.startsWith("content://", ignoreCase = true)) {
            val ctx = AndroidSqlDriverContext.appContext
                ?: return@withContext XmlTvStreamLoadResult(errorMessage = "App context unavailable")
            rawStream = ctx.contentResolver.openInputStream(Uri.parse(trimmed))
                ?: return@withContext XmlTvStreamLoadResult(errorMessage = "Cannot open content URI")
        } else {
            val file = File(trimmed.removePrefix("file://"))
            if (!file.isFile) {
                return@withContext XmlTvStreamLoadResult(errorMessage = "EPG file not found")
            }
            rawStream = FileInputStream(file)
        }

        rawStream.use { baseIn ->
            val xmlStream = unwrapCompressedXmlStream(baseIn, contentEncoding)
            val parsed = parseXmlTvWithPullParser(
                inputStream = xmlStream,
                preferredLang = preferredLang,
                allowedNormalizedKeys = allowedNormalizedKeys,
                minStopEpochSec = minStopEpochSec,
                maxStartEpochSec = maxStartEpochSec
            )
            XmlTvStreamLoadResult(parsed = parsed, httpStatus = statusCode)
        }
    } catch (t: Throwable) {
        KelpLogger.warn("LIVETV_EPG", "Streaming XMLTV parse failed: ${t::class.simpleName}: ${t.message}")
        XmlTvStreamLoadResult(errorMessage = t.message ?: t::class.simpleName)
    } finally {
        runCatching { connection?.disconnect() }
    }
}

private data class OpenedHttpStream(
    val connection: HttpURLConnection?,
    val stream: InputStream?,
    val statusCode: Int?,
    val contentEncoding: String?,
    val errorMessage: String? = null
)

private fun openHttpStreamWithRedirects(initialUrl: String, userAgent: String): OpenedHttpStream {
    var currentUrl = initialUrl
    var redirects = 0
    while (redirects <= 5) {
        val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 20_000
            readTimeout = 90_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", "application/xml, text/xml, application/gzip, */*")
            setRequestProperty("Accept-Encoding", "gzip")
        }
        val code = conn.responseCode
        if (code in setOf(301, 302, 303, 307, 308)) {
            val location = conn.getHeaderField("Location")?.trim()
            conn.disconnect()
            if (location.isNullOrBlank()) {
                return OpenedHttpStream(null, null, code, null, "Redirect without Location ($code)")
            }
            currentUrl = URL(URL(currentUrl), location).toString()
            redirects++
            continue
        }
        if (code !in 200..299) {
            conn.disconnect()
            return OpenedHttpStream(null, null, code, null, "HTTP $code")
        }
        return OpenedHttpStream(
            connection = conn,
            stream = conn.inputStream,
            statusCode = code,
            contentEncoding = conn.contentEncoding
        )
    }
    return OpenedHttpStream(null, null, null, null, "Too many redirects")
}

private fun unwrapCompressedXmlStream(rawStream: InputStream, contentEncoding: String?): InputStream {
    val buffered = BufferedInputStream(rawStream, 64 * 1024)
    val pb = PushbackInputStream(buffered, 4)
    val header = ByteArray(4)
    val read = pb.read(header)
    if (read > 0) {
        pb.unread(header, 0, read)
    }
    val isGzipMagic = read >= 2 && header[0] == 0x1F.toByte() && header[1] == 0x8B.toByte()
    val isZipMagic = read >= 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
    val hasGzipHeader = contentEncoding?.contains("gzip", ignoreCase = true) == true

    return when {
        isGzipMagic || hasGzipHeader -> {
            val gunzip = BufferedInputStream(GZIPInputStream(pb, 64 * 1024), 64 * 1024)
            // Handle double-wrapped .xml.gz served with Content-Encoding: gzip
            val pb2 = PushbackInputStream(gunzip, 4)
            val h2 = ByteArray(4)
            val r2 = pb2.read(h2)
            if (r2 > 0) pb2.unread(h2, 0, r2)
            if (r2 >= 2 && h2[0] == 0x1F.toByte() && h2[1] == 0x8B.toByte()) {
                BufferedInputStream(GZIPInputStream(pb2, 64 * 1024), 64 * 1024)
            } else {
                pb2
            }
        }
        isZipMagic -> {
            val zis = ZipInputStream(pb)
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && (entry.name.endsWith(".xml", ignoreCase = true) || !entry.name.contains('.'))) {
                    break
                }
                entry = zis.nextEntry
            }
            BufferedInputStream(zis, 64 * 1024)
        }
        else -> pb
    }
}

private fun parseXmlTvWithPullParser(
    inputStream: InputStream,
    preferredLang: String,
    allowedNormalizedKeys: Set<String>?,
    minStopEpochSec: Long?,
    maxStartEpochSec: Long?
): XmlTvParser.ParsedXmlTv {
    val acc = XmlTvParser.XmlTvStreamAccumulator(
        preferredLang = preferredLang,
        allowedNormalizedKeys = allowedNormalizedKeys,
        minStopEpochSec = minStopEpochSec,
        maxStartEpochSec = maxStartEpochSec
    )
    val parser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        setInput(inputStream, null)
    }

    var inChannel = false
    var chId = ""
    val chDisplayNames = mutableListOf<String>()
    var chIcon: String? = null

    var inProgramme = false
    var progAccepted = false
    var progChannel = ""
    var progStart: String? = null
    var progStop: String? = null
    var progTitle: String? = null
    var progTitleExactLang = false
    var progSubtitle: String? = null
    var progSubtitleExactLang = false
    var progDesc: String? = null
    var progDescExactLang = false
    var progCategory: String? = null
    var progCategoryExactLang = false
    var progIcon: String? = null
    var progEpisode: String? = null
    var progEpisodePriority = 0
    var progRating: String? = null
    var inRating = false

    fun attrIgnoreCase(name: String): String? {
        for (i in 0 until parser.attributeCount) {
            if (parser.getAttributeName(i).equals(name, ignoreCase = true)) {
                return parser.getAttributeValue(i)
            }
        }
        return null
    }

    try {
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name?.lowercase().orEmpty()
                    when {
                        tag == "channel" && !inProgramme -> {
                            inChannel = true
                            chId = attrIgnoreCase("id").orEmpty().trim()
                            chDisplayNames.clear()
                            chIcon = null
                        }
                        inChannel && tag == "display-name" -> {
                            val txt = runCatching { parser.nextText() }.getOrNull()?.trim().orEmpty()
                            if (txt.isNotEmpty()) chDisplayNames += txt
                        }
                        inChannel && tag == "icon" -> {
                            if (chIcon == null) {
                                chIcon = attrIgnoreCase("src")?.trim()?.takeIf {
                                    it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
                                }
                            }
                        }
                        tag == "programme" && !inChannel -> {
                            inProgramme = true
                            progChannel = attrIgnoreCase("channel").orEmpty().trim()
                            progStart = attrIgnoreCase("start")
                            progStop = attrIgnoreCase("stop")
                            progAccepted = progChannel.isNotEmpty() && acc.shouldAcceptProgrammeChannel(progChannel)
                            progTitle = null
                            progTitleExactLang = false
                            progSubtitle = null
                            progSubtitleExactLang = false
                            progDesc = null
                            progDescExactLang = false
                            progCategory = null
                            progCategoryExactLang = false
                            progIcon = null
                            progEpisode = null
                            progEpisodePriority = 0
                            progRating = null
                            inRating = false
                        }
                        inProgramme && progAccepted -> {
                            when (tag) {
                                "title" -> {
                                    val lang = attrIgnoreCase("lang")?.lowercase()?.substringBefore('-')
                                    val txt = runCatching { parser.nextText() }.getOrNull()?.trim().orEmpty()
                                    if (txt.isNotEmpty() && (!progTitleExactLang || lang == acc.langShort)) {
                                        if (progTitle == null || lang == acc.langShort) {
                                            progTitle = txt
                                            if (lang == acc.langShort) progTitleExactLang = true
                                        }
                                    }
                                }
                                "sub-title" -> {
                                    val lang = attrIgnoreCase("lang")?.lowercase()?.substringBefore('-')
                                    val txt = runCatching { parser.nextText() }.getOrNull()?.trim().orEmpty()
                                    if (txt.isNotEmpty() && (!progSubtitleExactLang || lang == acc.langShort)) {
                                        if (progSubtitle == null || lang == acc.langShort) {
                                            progSubtitle = txt
                                            if (lang == acc.langShort) progSubtitleExactLang = true
                                        }
                                    }
                                }
                                "desc" -> {
                                    val lang = attrIgnoreCase("lang")?.lowercase()?.substringBefore('-')
                                    val txt = runCatching { parser.nextText() }.getOrNull()?.trim().orEmpty()
                                    if (txt.isNotEmpty() && (!progDescExactLang || lang == acc.langShort)) {
                                        if (progDesc == null || lang == acc.langShort) {
                                            progDesc = txt
                                            if (lang == acc.langShort) progDescExactLang = true
                                        }
                                    }
                                }
                                "category" -> {
                                    val lang = attrIgnoreCase("lang")?.lowercase()?.substringBefore('-')
                                    val txt = runCatching { parser.nextText() }.getOrNull()?.trim().orEmpty()
                                    if (txt.isNotEmpty() && (!progCategoryExactLang || lang == acc.langShort)) {
                                        if (progCategory == null || lang == acc.langShort) {
                                            progCategory = txt
                                            if (lang == acc.langShort) progCategoryExactLang = true
                                        }
                                    }
                                }
                                "icon" -> {
                                    if (progIcon == null) {
                                        progIcon = attrIgnoreCase("src")?.trim()?.takeIf {
                                            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
                                        }
                                    }
                                }
                                "episode-num" -> {
                                    val sys = attrIgnoreCase("system").orEmpty().lowercase()
                                    val txt = runCatching { parser.nextText() }.getOrNull().orEmpty()
                                    val formatted = XmlTvParser.formatEpisodeNumValue(sys, txt)
                                    val prio = when (sys) {
                                        "xmltv_ns" -> 3
                                        "onscreen" -> 2
                                        else -> 1
                                    }
                                    if (formatted != null && prio > progEpisodePriority) {
                                        progEpisode = formatted
                                        progEpisodePriority = prio
                                    }
                                }
                                "rating" -> inRating = true
                                "value" -> if (inRating && progRating == null) {
                                    progRating = runCatching { parser.nextText() }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                                }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name?.lowercase().orEmpty()
                    when (tag) {
                        "channel" -> if (inChannel) {
                            acc.onChannel(chId, chDisplayNames.toList(), chIcon)
                            inChannel = false
                        }
                        "rating" -> inRating = false
                        "programme" -> if (inProgramme) {
                            if (progAccepted) {
                                acc.onProgramme(
                                    channelId = progChannel,
                                    startRaw = progStart,
                                    stopRaw = progStop,
                                    title = progTitle,
                                    subtitle = progSubtitle,
                                    description = progDesc,
                                    category = progCategory,
                                    iconUrl = progIcon,
                                    episodeNum = progEpisode,
                                    rating = progRating
                                )
                            }
                            inProgramme = false
                            progAccepted = false
                        }
                    }
                }
            }
            event = parser.next()
        }
    } catch (t: Throwable) {
        if (acc.acceptedProgramCount == 0) {
            throw t
        }
        KelpLogger.warn("LIVETV_EPG", "Partial XMLTV recovery after ${acc.acceptedProgramCount} programs: ${t.message}")
    }
    return acc.build()
}
