package page.kelp.core.diagnostics

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import page.kelp.KelpVersion
import page.kelp.core.addon.StremioAddonClient
import page.kelp.core.platform.currentDistributionChannel
import page.kelp.core.platform.currentPlatformKind
import page.kelp.core.platform.currentTimeMillis
import page.kelp.core.platform.deleteFileOrDirectory
import page.kelp.core.platform.getAppDataDirectoryPath
import page.kelp.core.platform.readTextFileOrNull
import page.kelp.core.platform.writeTextFile

enum class KelpLogLevel {
    INFO,
    WARN,
    ERROR
}

@Serializable
data class KelpLogEntry(
    val timestampMs: Long,
    val level: String,
    val category: String,
    val message: String
)

@Serializable
data class KelpCrashReport(
    val timestampMs: Long,
    val appVersion: String = KelpVersion.NAME,
    val platform: String = currentPlatformKind(),
    val osInfo: String = "",
    val threadName: String = "",
    val exceptionType: String = "",
    val message: String = "",
    val stackTrace: String = "",
    val recentLogs: List<KelpLogEntry> = emptyList()
)

/**
 * Thread-safe in-memory diagnostic ring buffer & secret redactor for beta testing reports.
 * Never logs or exports passwords, bearer tokens, E2EE sync keys, PIN hashes, or addon credentials.
 */
object KelpLogger {
    private const val MAX_ENTRIES = 500
    private val lock = Any()
    private val entries = ArrayDeque<KelpLogEntry>(MAX_ENTRIES)

    private val REDACT_PATTERNS = listOf(
        Regex("""(Bearer\s+)[A-Za-z0-9._\-+/=]+""", RegexOption.IGNORE_CASE) to "$1[REDACTED]",
        Regex("""(Basic\s+)[A-Za-z0-9._\-+/=]+""", RegexOption.IGNORE_CASE) to "$1[REDACTED]",
        Regex("""([?&](?:pass|password|pwd|token|auth|key|apikey|api_key|secret|syncKey|k)=)[^&\s"'"]+""", RegexOption.IGNORE_CASE) to "$1[REDACTED]",
        Regex("""("(?:password|pass|token|accessToken|refreshToken|syncKeyBase64Url|authToken|pinHash|pinSalt|credentials|secret|authorization)"\s*:\s*")[^"]*(")""", RegexOption.IGNORE_CASE) to "$1[REDACTED]$2",
        Regex("""(://[^:@/\s]+:)[^@/\s]+(@)""") to "$1[REDACTED]$2",
        Regex("""(X-Kelp-Auth\s*[:=]\s*)[A-Za-z0-9._\-+/=]+""", RegexOption.IGNORE_CASE) to "$1[REDACTED]"
    )

    fun redactSecrets(raw: String): String {
        var result = raw
        for ((regex, replacement) in REDACT_PATTERNS) {
            result = regex.replace(result, replacement)
        }
        return result
    }

    fun info(category: String, message: String) = log(KelpLogLevel.INFO, category, message)
    fun warn(category: String, message: String) = log(KelpLogLevel.WARN, category, message)
    fun error(category: String, message: String, throwable: Throwable? = null) {
        val suffix = throwable?.let { " | ${it::class.simpleName}: ${it.message.orEmpty()}" }.orEmpty()
        log(KelpLogLevel.ERROR, category, "$message$suffix")
    }

    fun log(level: KelpLogLevel, category: String, message: String) {
        val entry = KelpLogEntry(
            timestampMs = currentTimeMillis(),
            level = level.name,
            category = category.uppercase().take(24),
            message = redactSecrets(message).take(600)
        )
        synchronized(lock) {
            if (entries.size >= MAX_ENTRIES) {
                entries.removeFirst()
            }
            entries.addLast(entry)
        }
    }

    fun snapshot(limit: Int = 200): List<KelpLogEntry> = synchronized(lock) {
        if (entries.size <= limit) entries.toList() else entries.takeLast(limit)
    }

    fun clear() = synchronized(lock) {
        entries.clear()
    }
}

object KelpDiagnosticsStore {
    private val json: Json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    fun diagnosticsDirPath(): String =
        "${getAppDataDirectoryPath().trimEnd('/', '\\')}/diagnostics"

    fun pendingCrashFilePath(): String =
        "${diagnosticsDirPath()}/last_crash.json"

    fun saveCrashReport(report: KelpCrashReport): String? {
        val path = pendingCrashFilePath()
        val sanitized = report.copy(
            message = KelpLogger.redactSecrets(report.message),
            stackTrace = KelpLogger.redactSecrets(report.stackTrace).take(8_000)
        )
        val encoded = runCatching {
            json.encodeToString(KelpCrashReport.serializer(), sanitized)
        }.getOrNull() ?: return null
        return if (writeTextFile(path, encoded)) path else null
    }

    fun loadPendingCrashReport(): KelpCrashReport? {
        val raw = readTextFileOrNull(pendingCrashFilePath()) ?: return null
        return runCatching {
            StremioAddonClient.DefaultStremioJson.decodeFromString(KelpCrashReport.serializer(), raw)
        }.getOrNull()
    }

    fun clearPendingCrashReport() {
        deleteFileOrDirectory(pendingCrashFilePath())
    }

    fun buildDiagnosticReportText(
        osSummary: String,
        playerDiagnostic: String,
        databaseSummary: String,
        cacheSummary: String,
        offlineSummary: String,
        addonSummaries: List<String>,
        liveTvSourceCount: Int,
        lastCrash: KelpCrashReport?
    ): String = buildString {
        appendLine("=== KELP DIAGNOSTIC REPORT ===")
        appendLine("Version: ${KelpVersion.NAME} (baseCode=${KelpVersion.BASE_VERSION_CODE}, dist=${currentDistributionChannel()})")
        appendLine("Platform: ${currentPlatformKind()}")
        appendLine("OS / Runtime: $osSummary")
        appendLine("GeneratedAtEpochMs: ${currentTimeMillis()}")
        appendLine()
        appendLine("--- Runtime & Storage ---")
        appendLine("Player: $playerDiagnostic")
        appendLine("Database: $databaseSummary")
        appendLine("Caches: $cacheSummary")
        appendLine("Offline: $offlineSummary")
        appendLine("Live TV sources: $liveTvSourceCount")
        appendLine("Installed add-ons (anonymized, ${addonSummaries.size}):")
        if (addonSummaries.isEmpty()) {
            appendLine("  (none)")
        } else {
            addonSummaries.forEach { appendLine("  - ${KelpLogger.redactSecrets(it)}") }
        }
        if (lastCrash != null) {
            appendLine()
            appendLine("--- Last Uncaught Crash Report ---")
            appendLine("CrashTimeMs: ${lastCrash.timestampMs}")
            appendLine("CrashVersion: ${lastCrash.appVersion} (${lastCrash.platform})")
            appendLine("Thread: ${lastCrash.threadName}")
            appendLine("Exception: ${lastCrash.exceptionType}: ${KelpLogger.redactSecrets(lastCrash.message)}")
            appendLine(KelpLogger.redactSecrets(lastCrash.stackTrace))
        }
        appendLine()
        val logs = KelpLogger.snapshot(limit = 200)
        appendLine("--- Recent Logs (${logs.size}) ---")
        logs.forEach { entry ->
            appendLine("[${entry.timestampMs}] [${entry.level}] [${entry.category}] ${entry.message}")
        }
    }

    fun writeDiagnosticBundleFile(reportText: String): String? {
        val fileName = "kelp-diagnostics-${KelpVersion.NAME}-${currentTimeMillis()}.txt"
        val path = "${diagnosticsDirPath()}/$fileName"
        return if (writeTextFile(path, reportText)) path else null
    }
}

expect fun installKelpCrashReporter()
expect fun getPlatformOsSummary(): String
expect fun shareOrRevealDiagnosticFile(filePath: String, reportSummary: String): Boolean
