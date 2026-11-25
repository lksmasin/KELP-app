package page.kelp.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.isSuccess
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import page.kelp.core.platform.decodeImageBitmapOrNull
import page.kelp.core.platform.readBytesFileOrNull

data class ImageCacheStats(
    val entryCount: Int = 0,
    val maxEntries: Int = 90,
    val usedBytes: Long = 0L,
    val maxBytes: Long = 56L * 1024L * 1024L
)

/**
 * Byte-bounded LRU memory cache with in-flight download deduplication.
 * Default cap is 56 MiB / 90 decoded bitmaps to prevent OutOfMemoryError and GC stalls on Android TV and Desktop,
 * and can be tuned at runtime from Settings.
 */
object KelpImageMemoryCache {
    const val DEFAULT_MAX_ENTRIES = 90
    const val DEFAULT_MAX_BYTES = 56L * 1024L * 1024L

    private val lock = Any()
    private var maxEntries: Int = DEFAULT_MAX_ENTRIES
    private var maxBytes: Long = DEFAULT_MAX_BYTES
    private val cache = LinkedHashMap<String, ImageBitmap>(64, 0.75f, true)
    private val byteSizes = HashMap<String, Long>(64)
    private val inFlight = HashMap<String, CompletableDeferred<ImageBitmap?>>()
    private var currentTotalBytes: Long = 0L

    private fun estimateBytes(bitmap: ImageBitmap): Long =
        (bitmap.width.toLong().coerceAtLeast(1L)) * (bitmap.height.toLong().coerceAtLeast(1L)) * 4L

    fun configureBudget(maxEntries: Int, maxBytes: Long) = synchronized(lock) {
        this.maxEntries = maxEntries.coerceIn(16, 400)
        this.maxBytes = maxBytes.coerceIn(8L * 1024L * 1024L, 256L * 1024L * 1024L)
        trimToBudgetLocked()
    }

    fun getStats(): ImageCacheStats = synchronized(lock) {
        ImageCacheStats(
            entryCount = cache.size,
            maxEntries = maxEntries,
            usedBytes = currentTotalBytes,
            maxBytes = maxBytes
        )
    }

    fun get(url: String): ImageBitmap? = synchronized(lock) {
        cache[url]
    }

    fun put(url: String, bitmap: ImageBitmap) = synchronized(lock) {
        val bytes = estimateBytes(bitmap)
        val prevBytes = byteSizes.put(url, bytes)
        if (prevBytes != null) {
            currentTotalBytes = (currentTotalBytes - prevBytes).coerceAtLeast(0L)
        }
        cache[url] = bitmap
        currentTotalBytes += bytes
        trimToBudgetLocked()
    }

    private fun trimToBudgetLocked() {
        val iterator = cache.entries.iterator()
        while (iterator.hasNext() && (cache.size > maxEntries || currentTotalBytes > maxBytes)) {
            val eldest = iterator.next()
            iterator.remove()
            val removedBytes = byteSizes.remove(eldest.key) ?: 0L
            currentTotalBytes = (currentTotalBytes - removedBytes).coerceAtLeast(0L)
        }
    }

    suspend fun getOrFetch(url: String, httpClient: HttpClient): ImageBitmap? {
        get(url)?.let { return it }

        var existingDeferred: CompletableDeferred<ImageBitmap?>? = null
        var ownedDeferred: CompletableDeferred<ImageBitmap?>? = null

        synchronized(lock) {
            cache[url]?.let { return it }
            val currentInFlight = inFlight[url]
            if (currentInFlight != null) {
                existingDeferred = currentInFlight
            } else {
                val created = CompletableDeferred<ImageBitmap?>()
                inFlight[url] = created
                ownedDeferred = created
            }
        }

        existingDeferred?.let { return it.await() }
        val deferred = ownedDeferred ?: return null

        return try {
            val loaded = withContext(Dispatchers.Default) {
                runCatching {
                    val bytes = when {
                        url.startsWith("file://", ignoreCase = true) -> {
                            readBytesFileOrNull(url.removePrefix("file://"))
                        }
                        url.startsWith("/") -> {
                            readBytesFileOrNull(url) ?: run {
                                val response = httpClient.get("https://image.tmdb.org/t/p/w500$url")
                                if (response.status.isSuccess()) response.readRawBytes() else null
                            }
                        }
                        else -> {
                            val response = httpClient.get(url)
                            if (response.status.isSuccess()) response.readRawBytes() else null
                        }
                    }
                    if (bytes != null && bytes.isNotEmpty()) decodeImageBitmapOrNull(bytes) else null
                }.getOrNull()
            }
            if (loaded != null) {
                put(url, loaded)
            }
            deferred.complete(loaded)
            loaded
        } catch (t: Throwable) {
            deferred.complete(null)
            null
        } finally {
            synchronized(lock) {
                inFlight.remove(url)
            }
        }
    }

    fun clear() = synchronized(lock) {
        cache.clear()
        byteSizes.clear()
        currentTotalBytes = 0L
    }

    fun clearAndReturnFreedBytes(): Long = synchronized(lock) {
        val freed = currentTotalBytes
        cache.clear()
        byteSizes.clear()
        currentTotalBytes = 0L
        freed
    }
}

@Composable
fun KelpAsyncImage(
    url: String?,
    contentDescription: String?,
    httpClient: HttpClient,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    fallbackContent: @Composable () -> Unit = {}
) {
    var bitmap by remember(url) {
        mutableStateOf(url?.let { KelpImageMemoryCache.get(it) })
    }

    LaunchedEffect(url) {
        if (!url.isNullOrBlank() && bitmap == null) {
            val loaded = KelpImageMemoryCache.getOrFetch(url, httpClient)
            if (loaded != null) {
                bitmap = loaded
            }
        }
    }

    val currentBitmap = bitmap
    if (currentBitmap != null) {
        Image(
            bitmap = currentBitmap,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier
        )
    } else {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            fallbackContent()
        }
    }
}

fun parseKelpHexColor(hex: String, fallback: Color = Color.White): Color = runCatching {
    val clean = hex.trim().removePrefix("#")
    val argb = when (clean.length) {
        6 -> (0xFF000000L or clean.toLong(16))
        8 -> clean.toLong(16)
        else -> return fallback
    }
    Color(argb)
}.getOrDefault(fallback)
