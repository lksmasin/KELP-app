package page.kelp.core.platform

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.serialization.Serializable
import page.kelp.core.update.UpdateLaunchResult
import kotlin.concurrent.Volatile

@Serializable
data class LocalMediaFileEntry(
    val name: String,
    val absolutePath: String,
    val sizeBytes: Long,
    val parentDirPath: String
)

data class HttpDownloadResult(
    val success: Boolean,
    val httpStatusCode: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val contentType: String? = null,
    val errorMessage: String? = null,
    val cancelled: Boolean = false
)

expect fun currentTimeMillis(): Long

expect fun currentClockHmString(offsetSeconds: Long = 0L): String

expect fun localTimeZoneOffsetSecondsAt(epochSeconds: Long): Long

expect fun formatEpochClockHm(epochSeconds: Long): String

expect fun formatEpochDayShort(epochSeconds: Long): String

expect fun localMidnightEpochSeconds(dayOffsetFromToday: Int = 0): Long

expect fun decodeImageBitmapOrNull(bytes: ByteArray): ImageBitmap?

expect fun getAppDataDirectoryPath(): String

expect fun scanLocalMediaDirectory(
    rootPath: String,
    allowedExtensions: Set<String>,
    maxDepth: Int = 5
): List<LocalMediaFileEntry>

expect fun readTextFileOrNull(path: String): String?

expect fun writeTextFile(path: String, content: String): Boolean

expect fun readBytesFileOrNull(path: String): ByteArray?

expect fun writeBytesFile(path: String, bytes: ByteArray): Boolean

expect fun fileExists(path: String): Boolean

expect fun getFileSizeBytes(path: String): Long

expect fun deleteFileOrDirectory(path: String): Boolean

expect fun moveFileReplacing(sourcePath: String, targetPath: String): Boolean

expect fun getAvailableDiskSpaceBytes(path: String): Long

expect fun getDirectorySizeBytes(path: String): Long

expect suspend fun streamHttpDownloadToFile(
    url: String,
    headers: Map<String, String> = emptyMap(),
    partFilePath: String,
    resumeFromBytes: Long = 0L,
    onProgress: (downloadedBytes: Long, totalBytes: Long, speedBytesPerSec: Long) -> Unit = { _, _, _ -> }
): HttpDownloadResult

expect fun generateSecureRandomBytes(size: Int): ByteArray

expect fun aesGcmEncrypt(key256: ByteArray, iv96: ByteArray, plaintext: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray

expect fun aesGcmDecrypt(key256: ByteArray, iv96: ByteArray, ciphertextWithTag: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray

expect fun sha1Hex(input: String): String

expect fun md5Hex(input: String): String

expect fun md5Bytes(input: ByteArray): ByteArray

expect fun sha256Bytes(input: ByteArray): ByteArray

expect fun sha256Hex(input: String): String

expect fun gzipCompress(input: ByteArray): ByteArray

expect fun gzipDecompress(input: ByteArray): ByteArray

expect fun getLocalLanIpv4Addresses(): List<String>

expect fun defaultSyncDeviceName(): String

expect fun currentPlatformKind(): String

expect fun currentDistributionChannel(): String

fun interface PlatformUpdateHandler {
    fun installOrOpenUpdate(filePath: String?, fallbackUrl: String): UpdateLaunchResult
}

object PlatformRuntimeHints {
    /**
     * Explicit runtime form-factor hint set by entry modules (`ANDROID_TV`, `ANDROID_MOBILE`, `DESKTOP`).
     */
    @Volatile
    var devicePlatformKindOverride: String? = null

    /**
     * Explicit distribution channel hint (`sideload`, `play`, `desktop`) for diagnostics & logging.
     */
    @Volatile
    var distributionChannelOverride: String? = null

    /**
     * Enables GitHub in-app updater on Android only for direct `sideload` APK builds.
     * Defaults to `false` (fail-closed) so Google Play builds never check or install external APKs.
     */
    @Volatile
    var androidInAppUpdaterEnabled: Boolean = false

    /**
     * Android APK install handler registered exclusively by the `sideload` flavor (`:androidUpdater`).
     */
    @Volatile
    var androidUpdateHandler: PlatformUpdateHandler? = null
}

expect fun directoryExists(path: String): Boolean
