package page.kelp.core.platform

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object AndroidAppContextHolder {
    @Volatile
    var filesDirPath: String? = null
}

actual fun currentTimeMillis(): Long = System.currentTimeMillis()

actual fun currentClockHmString(offsetSeconds: Long): String {
    val date = Date(System.currentTimeMillis() + (offsetSeconds * 1000L))
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(date)
}

actual fun decodeImageBitmapOrNull(bytes: ByteArray): ImageBitmap? = runCatching {
    if (bytes.isEmpty()) return null
    val boundsOpts = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
    }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
    val maxDim = 1280
    var sampleSize = 1
    while (boundsOpts.outWidth / (sampleSize * 2) >= maxDim || boundsOpts.outHeight / (sampleSize * 2) >= maxDim) {
        sampleSize *= 2
    }
    val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
    }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)?.asImageBitmap()
}.getOrNull()

actual fun getAppDataDirectoryPath(): String {
    val base = AndroidAppContextHolder.filesDirPath ?: System.getProperty("java.io.tmpdir") ?: "/data/local/tmp"
    val dir = File(base, "kelp_data")
    if (!dir.exists()) dir.mkdirs()
    return dir.absolutePath
}

actual fun scanLocalMediaDirectory(
    rootPath: String,
    allowedExtensions: Set<String>,
    maxDepth: Int
): List<LocalMediaFileEntry> {
    val root = File(rootPath)
    if (!root.exists() || !root.isDirectory) return emptyList()
    val normalizedExts = allowedExtensions.map { it.lowercase().removePrefix(".") }.toSet()

    return root.walkTopDown()
        .maxDepth(maxDepth)
        .filter { file ->
            file.isFile && file.extension.lowercase() in normalizedExts
        }
        .map { file ->
            LocalMediaFileEntry(
                name = file.name,
                absolutePath = file.absolutePath,
                sizeBytes = file.length(),
                parentDirPath = file.parentFile?.absolutePath.orEmpty()
            )
        }
        .toList()
}

actual fun readTextFileOrNull(path: String): String? = runCatching {
    val file = File(path)
    if (file.exists() && file.isFile) file.readText(Charsets.UTF_8) else null
}.getOrNull()

actual fun writeTextFile(path: String, content: String): Boolean = runCatching {
    val file = File(path)
    file.parentFile?.mkdirs()
    file.writeText(content, Charsets.UTF_8)
    true
}.getOrDefault(false)

actual fun generateSecureRandomBytes(size: Int): ByteArray {
    val bytes = ByteArray(size)
    SecureRandom().nextBytes(bytes)
    return bytes
}

actual fun aesGcmEncrypt(
    key256: ByteArray,
    iv96: ByteArray,
    plaintext: ByteArray,
    aad: ByteArray
): ByteArray {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    val keySpec = SecretKeySpec(key256, "AES")
    val gcmSpec = GCMParameterSpec(128, iv96)
    cipher.init(Cipher.ENCRYPT_MODE, keySpec, gcmSpec)
    if (aad.isNotEmpty()) cipher.updateAAD(aad)
    return cipher.doFinal(plaintext)
}

actual fun aesGcmDecrypt(
    key256: ByteArray,
    iv96: ByteArray,
    ciphertextWithTag: ByteArray,
    aad: ByteArray
): ByteArray {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    val keySpec = SecretKeySpec(key256, "AES")
    val gcmSpec = GCMParameterSpec(128, iv96)
    cipher.init(Cipher.DECRYPT_MODE, keySpec, gcmSpec)
    if (aad.isNotEmpty()) cipher.updateAAD(aad)
    return cipher.doFinal(ciphertextWithTag)
}

actual fun sha1Hex(input: String): String =
    MessageDigest.getInstance("SHA-1")
        .digest(input.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

actual fun md5Hex(input: String): String =
    MessageDigest.getInstance("MD5")
        .digest(input.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

actual fun md5Bytes(input: ByteArray): ByteArray =
    MessageDigest.getInstance("MD5").digest(input)

actual fun directoryExists(path: String): Boolean = runCatching {
    val file = File(path)
    file.exists() && file.isDirectory
}.getOrDefault(false)
