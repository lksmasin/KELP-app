package page.kelp.core.update

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import page.kelp.KelpVersion
import page.kelp.core.addon.StremioAddonClient
import page.kelp.core.diagnostics.KelpLogger
import page.kelp.core.platform.currentPlatformKind
import page.kelp.core.platform.streamHttpDownloadToFile

enum class UpdateChannel(val wireName: String) {
    BETA("beta"),
    STABLE("stable");

    companion object {
        fun fromWire(raw: String?): UpdateChannel =
            if (raw.equals("stable", ignoreCase = true)) STABLE else BETA
    }
}

enum class UpdatePlatformTarget {
    ANDROID_TV,
    ANDROID_MOBILE,
    DESKTOP_WINDOWS,
    DESKTOP_LINUX,
    DESKTOP_MACOS
}

data class ParsedSemVer(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val prereleaseTag: String = "",
    val prereleaseNumber: Int = 0
) : Comparable<ParsedSemVer> {

    val isPrerelease: Boolean get() = prereleaseTag.isNotBlank()

    override fun compareTo(other: ParsedSemVer): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        // Stable release (no prerelease tag) is always newer than any prerelease of the same X.Y.Z
        if (!isPrerelease && other.isPrerelease) return 1
        if (isPrerelease && !other.isPrerelease) return -1
        if (!isPrerelease && !other.isPrerelease) return 0
        val tagCmp = prereleaseRank(prereleaseTag).compareTo(prereleaseRank(other.prereleaseTag))
        if (tagCmp != 0) return tagCmp
        if (prereleaseNumber != other.prereleaseNumber) return prereleaseNumber.compareTo(other.prereleaseNumber)
        return prereleaseTag.compareTo(other.prereleaseTag, ignoreCase = true)
    }

    companion object {
        private val SEMVER_REGEX = Regex(
            """^[vV]?(\d+)(?:\.(\d+))?(?:\.(\d+))?(?:[-_.]([a-zA-Z]+)[._-]?(\d*))?"""
        )

        fun parseOrNull(raw: String?): ParsedSemVer? {
            val cleaned = raw?.trim().orEmpty()
            if (cleaned.isEmpty()) return null
            val match = SEMVER_REGEX.find(cleaned) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: 0
            val patch = match.groupValues[3].toIntOrNull() ?: 0
            val preTag = match.groupValues[4].lowercase()
            val preNum = match.groupValues[5].toIntOrNull() ?: 0
            return ParsedSemVer(major, minor, patch, preTag, preNum)
        }

        private fun prereleaseRank(tag: String): Int = when (tag.lowercase()) {
            "dev", "nightly", "snapshot" -> 1
            "alpha", "a" -> 2
            "beta", "b" -> 3
            "rc" -> 4
            else -> 2
        }
    }
}

@Serializable
internal data class GitHubReleaseAssetDto(
    val name: String = "",
    @SerialName("browser_download_url")
    val browserDownloadUrl: String = "",
    val size: Long = 0L
)

@Serializable
internal data class GitHubReleaseDto(
    @SerialName("tag_name")
    val tagName: String = "",
    val name: String = "",
    val body: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @SerialName("published_at")
    val publishedAt: String = "",
    @SerialName("html_url")
    val htmlUrl: String = "",
    val assets: List<GitHubReleaseAssetDto> = emptyList()
)

@Serializable
data class AppUpdateRelease(
    val tagName: String,
    val versionName: String,
    val isPrerelease: Boolean,
    val publishedAt: String = "",
    val releaseNotes: String = "",
    val htmlUrl: String = "",
    val assetName: String? = null,
    val assetDownloadUrl: String? = null,
    val assetSizeBytes: Long = 0L
)

enum class AppUpdateStatus {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    UPDATE_AVAILABLE,
    DOWNLOADING,
    READY_TO_INSTALL,
    ERROR
}

data class AppUpdateUiState(
    val status: AppUpdateStatus = AppUpdateStatus.IDLE,
    val currentVersion: String = KelpVersion.NAME,
    val availableRelease: AppUpdateRelease? = null,
    val downloadProgress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val downloadedFilePath: String? = null,
    val lastCheckedEpochMs: Long = 0L,
    val errorMessage: String? = null
)

data class UpdateLaunchResult(
    val launched: Boolean,
    val message: String? = null
)

class AppUpdateChecker(
    private val httpClient: HttpClient,
    private val releasesApiUrl: String = DEFAULT_RELEASES_API_URL,
    private val json: Json = StremioAddonClient.DefaultStremioJson
) {
    suspend fun checkForUpdate(
        channel: UpdateChannel,
        currentVersion: String = KelpVersion.NAME,
        platformTarget: UpdatePlatformTarget = detectUpdatePlatformTarget()
    ): Result<AppUpdateRelease?> {
        return runCatching {
            val currentSemVer = ParsedSemVer.parseOrNull(currentVersion)
                ?: error("Invalid current version: $currentVersion")
            val response = httpClient.get(releasesApiUrl) {
                header(HttpHeaders.UserAgent, "${KelpVersion.USER_AGENT_PRODUCT} (${currentPlatformKind()})")
                header(HttpHeaders.Accept, "application/vnd.github+json")
            }
            if (!response.status.isSuccess()) {
                error("HTTP ${response.status.value}")
            }
            val releases = json.decodeFromString<List<GitHubReleaseDto>>(response.bodyAsText())
            selectBestUpdateRelease(
                releases = releases,
                channel = channel,
                currentSemVer = currentSemVer,
                platformTarget = platformTarget
            )
        }.onFailure { err ->
            KelpLogger.warn("UPDATE", "Update check failed: ${err.message}")
        }
    }

    internal fun selectBestUpdateRelease(
        releases: List<GitHubReleaseDto>,
        channel: UpdateChannel,
        currentSemVer: ParsedSemVer,
        platformTarget: UpdatePlatformTarget
    ): AppUpdateRelease? {
        val candidates = releases
            .filterNot { it.draft }
            .mapNotNull { dto ->
                val rawVer = dto.tagName.ifBlank { dto.name }
                val parsed = ParsedSemVer.parseOrNull(rawVer) ?: return@mapNotNull null
                val isPre = dto.prerelease || parsed.isPrerelease
                if (channel == UpdateChannel.STABLE && isPre) return@mapNotNull null
                if (parsed <= currentSemVer) return@mapNotNull null
                Triple(parsed, dto, isPre)
            }
            .sortedByDescending { it.first }

        val best = candidates.firstOrNull() ?: return null
        val (_, dto, isPre) = best
        val matchedAsset = pickAssetForPlatform(dto.assets, platformTarget)
        val cleanVersion = dto.tagName.trim().removePrefix("v").removePrefix("V")
            .ifBlank { dto.name.trim() }

        return AppUpdateRelease(
            tagName = dto.tagName,
            versionName = cleanVersion,
            isPrerelease = isPre,
            publishedAt = dto.publishedAt,
            releaseNotes = dto.body.trim(),
            htmlUrl = dto.htmlUrl.ifBlank { DEFAULT_RELEASES_PAGE_URL },
            assetName = matchedAsset?.name,
            assetDownloadUrl = matchedAsset?.browserDownloadUrl,
            assetSizeBytes = matchedAsset?.size ?: 0L
        )
    }

    suspend fun downloadReleaseAsset(
        release: AppUpdateRelease,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<String> {
        val url = release.assetDownloadUrl?.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalStateException("No downloadable asset for this platform"))
        val fileName = release.assetName?.takeIf { it.isNotBlank() }
            ?: "KELP-${release.versionName}-update"
        val targetPath = resolveUpdateDownloadFilePath(fileName)
        val result = streamHttpDownloadToFile(
            url = url,
            headers = mapOf(
                HttpHeaders.UserAgent to "${KelpVersion.USER_AGENT_PRODUCT} (${currentPlatformKind()})"
            ),
            partFilePath = targetPath,
            resumeFromBytes = 0L,
            onProgress = { dl, total, _ -> onProgress(dl, if (total > 0L) total else release.assetSizeBytes) }
        )
        return if (result.success) {
            Result.success(targetPath)
        } else {
            Result.failure(IllegalStateException(result.errorMessage ?: "Download failed"))
        }
    }

    companion object {
        const val DEFAULT_RELEASES_API_URL = "https://api.github.com/repos/lksmasin/KELP-app/releases?per_page=15"
        const val DEFAULT_RELEASES_PAGE_URL = "https://github.com/lksmasin/KELP-app/releases"

        internal fun pickAssetForPlatform(
            assets: List<GitHubReleaseAssetDto>,
            target: UpdatePlatformTarget
        ): GitHubReleaseAssetDto? {
            if (assets.isEmpty()) return null
            val scored = assets.mapNotNull { asset ->
                val name = asset.name.lowercase()
                if (name.endsWith(".txt") || name.endsWith(".sha256") || name.endsWith(".aab")) {
                    return@mapNotNull null
                }
                val score = when (target) {
                    UpdatePlatformTarget.ANDROID_TV -> when {
                        name.contains("android-tv") && name.endsWith(".apk") -> 100
                        name.contains("tv") && name.endsWith(".apk") -> 80
                        else -> 0
                    }
                    UpdatePlatformTarget.ANDROID_MOBILE -> when {
                        name.contains("android-mobile") && name.endsWith(".apk") -> 100
                        name.contains("mobile") && name.endsWith(".apk") -> 80
                        else -> 0
                    }
                    UpdatePlatformTarget.DESKTOP_WINDOWS -> when {
                        name.contains("windows") && name.endsWith(".msi") -> 100
                        name.endsWith(".msi") -> 90
                        name.contains("windows") && name.endsWith(".zip") -> 70
                        else -> 0
                    }
                    UpdatePlatformTarget.DESKTOP_LINUX -> when {
                        name.contains("linux") && name.endsWith(".deb") -> 95
                        name.contains("linux") && name.endsWith(".appimage") -> 90
                        name.contains("linux") && name.endsWith(".rpm") -> 85
                        name.contains("linux") && name.endsWith(".tar.gz") -> 80
                        name.contains("linux") && name.endsWith(".zip") -> 70
                        else -> 0
                    }
                    UpdatePlatformTarget.DESKTOP_MACOS -> when {
                        name.endsWith(".dmg") -> 100
                        else -> 0
                    }
                }
                if (score > 0) asset to score else null
            }
            return scored.maxByOrNull { it.second }?.first
        }
    }
}

expect fun supportsInAppUpdater(): Boolean
expect fun detectUpdatePlatformTarget(): UpdatePlatformTarget
expect fun resolveUpdateDownloadFilePath(fileName: String): String
expect fun installOrOpenUpdate(filePath: String?, fallbackUrl: String): UpdateLaunchResult
