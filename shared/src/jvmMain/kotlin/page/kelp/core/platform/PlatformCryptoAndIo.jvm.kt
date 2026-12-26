package page.kelp.core.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

actual fun currentTimeMillis(): Long = System.currentTimeMillis()

actual fun currentClockHmString(offsetSeconds: Long): String {
    val date = Date(System.currentTimeMillis() + (offsetSeconds * 1000L))
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(date)
}

actual fun localTimeZoneOffsetSecondsAt(epochSeconds: Long): Long =
    java.util.TimeZone.getDefault().getOffset(epochSeconds * 1000L) / 1000L

actual fun formatEpochClockHm(epochSeconds: Long): String {
    if (epochSeconds <= 0L) return ""
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(epochSeconds * 1000L))
}

actual fun formatEpochDayShort(epochSeconds: Long): String {
    if (epochSeconds <= 0L) return ""
    return SimpleDateFormat("EEE d. M.", Locale.getDefault()).format(Date(epochSeconds * 1000L))
}

actual fun localMidnightEpochSeconds(dayOffsetFromToday: Int): Long {
    val cal = java.util.Calendar.getInstance()
    cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
    cal.set(java.util.Calendar.MINUTE, 0)
    cal.set(java.util.Calendar.SECOND, 0)
    cal.set(java.util.Calendar.MILLISECOND, 0)
    if (dayOffsetFromToday != 0) {
        cal.add(java.util.Calendar.DAY_OF_YEAR, dayOffsetFromToday)
    }
    return cal.timeInMillis / 1000L
}

actual fun decodeImageBitmapOrNull(bytes: ByteArray): ImageBitmap? = runCatching {
    if (bytes.isEmpty()) return null
    Image.makeFromEncoded(bytes).use { skiaImage ->
        skiaImage.toComposeImageBitmap()
    }
}.getOrNull()

actual fun getAppDataDirectoryPath(): String {
    val home = System.getProperty("user.home") ?: "."
    val dir = File(home, ".kelp_data")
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
    val trimmed = path.trim()
    val clean = if (trimmed.startsWith("file://", ignoreCase = true)) {
        runCatching { File(URI(trimmed)).absolutePath }.getOrDefault(trimmed.removePrefix("file://"))
    } else {
        trimmed
    }
    val file = File(clean)
    if (file.exists() && file.isFile) file.readText(Charsets.UTF_8).removePrefix("\uFEFF") else null
}.getOrNull()

actual fun writeTextFile(path: String, content: String): Boolean = runCatching {
    val file = File(path)
    file.parentFile?.mkdirs()
    file.writeText(content, Charsets.UTF_8)
    true
}.getOrDefault(false)

actual fun readBytesFileOrNull(path: String): ByteArray? = runCatching {
    val file = File(path)
    if (file.exists() && file.isFile) file.readBytes() else null
}.getOrNull()

actual fun writeBytesFile(path: String, bytes: ByteArray): Boolean = runCatching {
    val file = File(path)
    file.parentFile?.mkdirs()
    file.writeBytes(bytes)
    true
}.getOrDefault(false)

actual fun fileExists(path: String): Boolean = runCatching {
    val file = File(path)
    file.exists() && file.isFile
}.getOrDefault(false)

actual fun getFileSizeBytes(path: String): Long = runCatching {
    val file = File(path)
    if (file.exists() && file.isFile) file.length() else 0L
}.getOrDefault(0L)

actual fun deleteFileOrDirectory(path: String): Boolean = runCatching {
    val file = File(path)
    if (!file.exists()) true else file.deleteRecursively()
}.getOrDefault(false)

actual fun moveFileReplacing(sourcePath: String, targetPath: String): Boolean = runCatching {
    val src = File(sourcePath)
    val dst = File(targetPath)
    dst.parentFile?.mkdirs()
    Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
    true
}.getOrDefault(false)

actual fun getAvailableDiskSpaceBytes(path: String): Long = runCatching {
    var dir: File? = File(path)
    while (dir != null && !dir.exists()) {
        dir = dir.parentFile
    }
    (dir ?: File(getAppDataDirectoryPath())).usableSpace
}.getOrDefault(0L)

actual fun getDirectorySizeBytes(path: String): Long = runCatching {
    val root = File(path)
    if (!root.exists()) return 0L
    if (root.isFile) return root.length()
    root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}.getOrDefault(0L)

actual suspend fun streamHttpDownloadToFile(
    url: String,
    headers: Map<String, String>,
    partFilePath: String,
    resumeFromBytes: Long,
    onProgress: (downloadedBytes: Long, totalBytes: Long, speedBytesPerSec: Long) -> Unit
): HttpDownloadResult = withContext(Dispatchers.IO) {
    val partFile = File(partFilePath)
    partFile.parentFile?.mkdirs()
    val actualResume = if (resumeFromBytes > 0L && partFile.exists() && partFile.isFile) {
        partFile.length().coerceAtLeast(0L)
    } else {
        0L
    }

    var currentUrl = url
    var connection: HttpURLConnection? = null
    try {
        var redirects = 0
        while (true) {
            if (!isActive) {
                return@withContext HttpDownloadResult(
                    success = false,
                    downloadedBytes = actualResume,
                    cancelled = true
                )
            }
            val conn = (URI(currentUrl).toURL().openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 30_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", headers["User-Agent"] ?: desktopDefaultUserAgent())
                headers.forEach { (k, v) ->
                    if (k.isNotBlank() && !k.equals("Range", ignoreCase = true)) {
                        setRequestProperty(k, v)
                    }
                }
                if (actualResume > 0L) {
                    setRequestProperty("Range", "bytes=$actualResume-")
                }
            }
            connection = conn
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308) && redirects < 8) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    return@withContext HttpDownloadResult(
                        success = false,
                        httpStatusCode = code,
                        downloadedBytes = actualResume,
                        errorMessage = page.kelp.core.i18n.KelpI18n.current.errInvalidRedirect(code)
                    )
                }
                currentUrl = URI(currentUrl).resolve(location).toString()
                redirects++
                continue
            }

            if (code == 416 && actualResume > 0L) {
                conn.disconnect()
                return@withContext HttpDownloadResult(
                    success = true,
                    httpStatusCode = 206,
                    downloadedBytes = actualResume,
                    totalBytes = actualResume
                )
            }

            if (code !in 200..299) {
                conn.disconnect()
                return@withContext HttpDownloadResult(
                    success = false,
                    httpStatusCode = code,
                    downloadedBytes = actualResume,
                    errorMessage = page.kelp.core.i18n.KelpI18n.current.errServerHttp(code)
                )
            }

            val isPartial = code == 206 && actualResume > 0L
            val contentLength = conn.contentLengthLong
            val totalBytes = when {
                isPartial && contentLength > 0L -> actualResume + contentLength
                !isPartial && contentLength > 0L -> contentLength
                else -> parseTotalFromContentRange(conn.getHeaderField("Content-Range")) ?: 0L
            }
            val contentType = conn.contentType
            var downloaded = if (isPartial) actualResume else 0L
            var lastTickMs = System.currentTimeMillis()
            var bytesSinceLastTick = 0L

            onProgress(downloaded, totalBytes, 0L)

            conn.inputStream.use { input ->
                FileOutputStream(partFile, isPartial).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        if (!isActive) {
                            output.flush()
                            return@withContext HttpDownloadResult(
                                success = false,
                                httpStatusCode = code,
                                downloadedBytes = downloaded,
                                totalBytes = totalBytes,
                                contentType = contentType,
                                cancelled = true
                            )
                        }
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read > 0) {
                            output.write(buffer, 0, read)
                            downloaded += read
                            bytesSinceLastTick += read
                            val now = System.currentTimeMillis()
                            val elapsed = now - lastTickMs
                            if (elapsed >= 400L) {
                                val speed = (bytesSinceLastTick * 1000L) / elapsed.coerceAtLeast(1L)
                                onProgress(downloaded, totalBytes, speed)
                                lastTickMs = now
                                bytesSinceLastTick = 0L
                            }
                        }
                    }
                    output.flush()
                }
            }

            val finalTotal = if (totalBytes > 0L) totalBytes else downloaded
            onProgress(downloaded, finalTotal, 0L)
            return@withContext HttpDownloadResult(
                success = true,
                httpStatusCode = code,
                downloadedBytes = downloaded,
                totalBytes = finalTotal,
                contentType = contentType
            )
        }
        @Suppress("UNREACHABLE_CODE")
        HttpDownloadResult(success = false, errorMessage = page.kelp.core.i18n.KelpI18n.current.errCancelled)
    } catch (ce: CancellationException) {
        HttpDownloadResult(
            success = false,
            downloadedBytes = if (partFile.exists()) partFile.length() else actualResume,
            cancelled = true
        )
    } catch (e: Throwable) {
        HttpDownloadResult(
            success = false,
            downloadedBytes = if (partFile.exists()) partFile.length() else actualResume,
            errorMessage = e.message ?: e::class.simpleName ?: page.kelp.core.i18n.KelpI18n.current.errDownloadGeneric
        )
    } finally {
        runCatching { connection?.disconnect() }
    }
}

private fun desktopDefaultUserAgent(): String {
    val os = System.getProperty("os.name").orEmpty().lowercase()
    val platformToken = when {
        os.contains("win") -> "Windows NT 10.0; Win64; x64"
        os.contains("mac") -> "Macintosh; Intel Mac OS X 14_0"
        else -> "X11; Linux x86_64"
    }
    return "Mozilla/5.0 ($platformToken) ${page.kelp.KelpVersion.USER_AGENT_PRODUCT}"
}

private fun parseTotalFromContentRange(header: String?): Long? {
    if (header.isNullOrBlank()) return null
    val slashIdx = header.lastIndexOf('/')
    if (slashIdx < 0 || slashIdx >= header.lastIndex) return null
    return header.substring(slashIdx + 1).trim().toLongOrNull()
}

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

actual fun sha256Bytes(input: ByteArray): ByteArray =
    MessageDigest.getInstance("SHA-256").digest(input)

actual fun sha256Hex(input: String): String =
    sha256Bytes(input.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

actual fun gzipCompress(input: ByteArray): ByteArray {
    val bos = java.io.ByteArrayOutputStream()
    java.util.zip.GZIPOutputStream(bos).use { it.write(input) }
    return bos.toByteArray()
}

actual fun gzipDecompress(input: ByteArray): ByteArray {
    java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(input)).use { return it.readBytes() }
}

actual fun getLocalLanIpv4Addresses(): List<String> = runCatching {
    val result = mutableListOf<String>()
    val interfaces = java.net.NetworkInterface.getNetworkInterfaces() ?: return emptyList()
    while (interfaces.hasMoreElements()) {
        val ni = interfaces.nextElement()
        if (!ni.isUp || ni.isLoopback || ni.isVirtual) continue
        val nameLower = ni.name.lowercase()
        if (nameLower.startsWith("docker") || nameLower.startsWith("br-") || nameLower.startsWith("veth")) continue
        val addrs = ni.inetAddresses
        while (addrs.hasMoreElements()) {
            val addr = addrs.nextElement()
            if (addr is java.net.Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                addr.hostAddress?.takeIf { it.isNotBlank() }?.let { result.add(it) }
            }
        }
    }
    result.distinct()
}.getOrDefault(emptyList())

actual fun defaultSyncDeviceName(): String {
    val host = runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull()
        ?.substringBefore('.')
        ?.trim()
        ?.takeIf { it.isNotBlank() && !it.equals("localhost", ignoreCase = true) }
    val os = System.getProperty("os.name").orEmpty().trim()
    val fallback = when {
        os.contains("win", ignoreCase = true) -> "Windows PC"
        os.contains("linux", ignoreCase = true) -> "Linux PC"
        os.contains("mac", ignoreCase = true) -> "Mac"
        else -> "Desktop"
    }
    return (host ?: fallback).take(36)
}

actual fun currentPlatformKind(): String =
    PlatformRuntimeHints.devicePlatformKindOverride ?: "DESKTOP"

actual fun currentDistributionChannel(): String =
    PlatformRuntimeHints.distributionChannelOverride ?: "desktop"

actual fun directoryExists(path: String): Boolean = runCatching {
    val file = File(path)
    file.exists() && file.isDirectory
}.getOrDefault(false)
