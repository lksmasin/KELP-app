package page.kelp.core.platform

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.serialization.Serializable

@Serializable
data class LocalMediaFileEntry(
    val name: String,
    val absolutePath: String,
    val sizeBytes: Long,
    val parentDirPath: String
)

expect fun currentTimeMillis(): Long

expect fun currentClockHmString(offsetSeconds: Long = 0L): String

expect fun decodeImageBitmapOrNull(bytes: ByteArray): ImageBitmap?

expect fun getAppDataDirectoryPath(): String

expect fun scanLocalMediaDirectory(
    rootPath: String,
    allowedExtensions: Set<String>,
    maxDepth: Int = 5
): List<LocalMediaFileEntry>

expect fun readTextFileOrNull(path: String): String?

expect fun writeTextFile(path: String, content: String): Boolean

expect fun generateSecureRandomBytes(size: Int): ByteArray

expect fun aesGcmEncrypt(key256: ByteArray, iv96: ByteArray, plaintext: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray

expect fun aesGcmDecrypt(key256: ByteArray, iv96: ByteArray, ciphertextWithTag: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray

expect fun sha1Hex(input: String): String

expect fun md5Hex(input: String): String

expect fun md5Bytes(input: ByteArray): ByteArray

expect fun directoryExists(path: String): Boolean
