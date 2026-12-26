package page.kelp.core.model

data class XmlTvStreamLoadResult(
    val parsed: XmlTvParser.ParsedXmlTv? = null,
    val httpStatus: Int? = null,
    val errorMessage: String? = null
)

/**
 * Streams and parses an XMLTV EPG source (HTTP/HTTPS with cross-protocol redirects, local file,
 * or Android content:// URI; transparently supporting plain `.xml`, `.xml.gz` GZIP, and `.zip`)
 * directly into [XmlTvParser.ParsedXmlTv] without buffering the full XML text in memory.
 */
expect suspend fun streamAndParseXmlTvSource(
    urlOrPath: String,
    userAgent: String? = null,
    preferredLang: String = "cs",
    allowedNormalizedKeys: Set<String>? = null,
    minStopEpochSec: Long? = null,
    maxStartEpochSec: Long? = null
): XmlTvStreamLoadResult
