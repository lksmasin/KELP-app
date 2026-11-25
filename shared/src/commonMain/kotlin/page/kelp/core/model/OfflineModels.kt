package page.kelp.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import page.kelp.core.addon.ExternalSubtitleTrack
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.player.VideoChapter

@Serializable
enum class OfflineDownloadStatus {
    @SerialName("queued")
    QUEUED,

    @SerialName("resolving")
    RESOLVING,

    @SerialName("downloading")
    DOWNLOADING,

    @SerialName("paused")
    PAUSED,

    @SerialName("completed")
    COMPLETED,

    @SerialName("failed")
    FAILED,

    @SerialName("needs_stream")
    NEEDS_STREAM_SELECTION
}

@Serializable
data class OfflineSubtitleEntry(
    val id: String,
    val language: String,
    val format: String,
    val localPath: String
)

/**
 * Persistent record representing a movie or TV episode prepared (or queued) for offline playback.
 * Bundles local video path, local subtitles, local artwork, Intro/Outro chapters, and full metadata
 * so playback, library browsing, detail inspection, Skip Intro, and Up Next all work with zero network.
 */
@Serializable
data class OfflineDownloadItem(
    val id: String,
    val profileId: String,
    val mediaType: MediaType,
    val tmdbId: Int,
    val imdbId: String? = null,
    val title: String,
    val originalTitle: String = "",
    val year: String = "",
    val overview: String = "",
    val genres: List<String> = emptyList(),
    val voteAverage: Double = 0.0,
    val runtimeMinutes: Int? = null,
    val showTitle: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
    val episodeOverview: String? = null,
    val status: OfflineDownloadStatus = OfflineDownloadStatus.QUEUED,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val localDirPath: String = "",
    val localVideoPath: String = "",
    val localPosterPath: String? = null,
    val localBackdropPath: String? = null,
    val localStillPath: String? = null,
    val localClearLogoPath: String? = null,
    val remotePosterUrl: String? = null,
    val remoteBackdropUrl: String? = null,
    val remoteStillUrl: String? = null,
    val remoteClearLogoUrl: String? = null,
    val localSubtitles: List<OfflineSubtitleEntry> = emptyList(),
    val chapters: List<VideoChapter> = emptyList(),
    val sourceAddonId: String = "",
    val sourceAddonName: String = "",
    val originalStreamUrl: String = "",
    val streamHeaders: Map<String, String> = emptyMap(),
    val streamQuality: String = "",
    val streamResolution: String = "",
    val streamCodecs: String = "",
    val streamLanguage: String = "",
    val streamTitle: String = "",
    val externalSubtitleSources: List<ExternalSubtitleTrack> = emptyList(),
    val referenceStreamJson: String? = null,
    val errorMessage: String? = null,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
) {
    val isCompleted: Boolean
        get() = status == OfflineDownloadStatus.COMPLETED && localVideoPath.isNotBlank()

    val isActive: Boolean
        get() = status == OfflineDownloadStatus.QUEUED ||
            status == OfflineDownloadStatus.RESOLVING ||
            status == OfflineDownloadStatus.DOWNLOADING

    val progressFraction: Float
        get() = when {
            status == OfflineDownloadStatus.COMPLETED -> 1f
            totalBytes > 0L -> (downloadedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
            else -> 0f
        }

    val episodeTag: String?
        get() = if (mediaType == MediaType.SERIES && seasonNumber != null && episodeNumber != null) {
            "S${seasonNumber.toString().padStart(2, '0')}E${episodeNumber.toString().padStart(2, '0')}"
        } else null

    val displayTitle: String
        get() = if (mediaType == MediaType.SERIES) {
            val baseShow = showTitle?.takeIf { it.isNotBlank() } ?: title
            val tag = episodeTag
            val ep = episodeTitle?.takeIf { it.isNotBlank() }
            when {
                tag != null && ep != null -> "$baseShow • $tag • $ep"
                tag != null -> "$baseShow • $tag"
                else -> baseShow
            }
        } else {
            title
        }

    val effectiveSizeBytes: Long
        get() = if (status == OfflineDownloadStatus.COMPLETED && downloadedBytes > 0L) {
            downloadedBytes
        } else if (totalBytes > 0L) {
            totalBytes
        } else {
            downloadedBytes
        }

    val sizeLabel: String
        get() = formatOfflineBytes(effectiveSizeBytes)

    fun toMediaSummary(): MediaSummary = MediaSummary(
        id = "tmdb:$tmdbId",
        tmdbId = tmdbId,
        imdbId = imdbId,
        title = if (mediaType == MediaType.SERIES) (showTitle?.takeIf { it.isNotBlank() } ?: title) else title,
        originalTitle = originalTitle.ifBlank { title },
        type = mediaType,
        year = year,
        posterUrl = localPosterPath?.let { toFileUri(it) } ?: remotePosterUrl,
        backdropUrl = localBackdropPath?.let { toFileUri(it) } ?: remoteBackdropUrl ?: localPosterPath?.let { toFileUri(it) } ?: remotePosterUrl,
        overview = overview,
        voteAverage = voteAverage,
        genres = genres
    )

    fun toResolvedOfflineStream(): ResolvedStream {
        val localSubs = localSubtitles.map { sub ->
            ExternalSubtitleTrack(
                id = sub.id,
                url = toFileUri(sub.localPath),
                language = sub.language,
                format = sub.format
            )
        }
        return ResolvedStream(
            id = "offline_$id",
            url = toFileUri(localVideoPath),
            title = streamTitle.ifBlank { displayTitle },
            sourceAddonId = "kelp_offline",
            sourceAddonName = page.kelp.core.i18n.KelpI18n.current.streamOfflineAddonName,
            quality = streamQuality.ifBlank { streamResolution.ifBlank { "OFFLINE" } },
            resolution = streamResolution.ifBlank { "OFFLINE" },
            codecs = streamCodecs,
            language = streamLanguage,
            sizeBytes = effectiveSizeBytes,
            sizeLabel = sizeLabel,
            externalSubtitles = localSubs,
            score = 999_999
        )
    }

    companion object {
        fun itemId(mediaType: MediaType, tmdbId: Int, seasonNumber: Int? = null, episodeNumber: Int? = null): String =
            if (mediaType == MediaType.SERIES) {
                "offline_tv_${tmdbId}_s${seasonNumber ?: 1}_e${episodeNumber ?: 1}"
            } else {
                "offline_movie_$tmdbId"
            }

        fun toFileUri(path: String): String =
            if (path.startsWith("file://", ignoreCase = true)) path else "file://$path"
    }
}

data class OfflineDownloadLiveProgress(
    val itemId: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f) else 0f

    val speedLabel: String
        get() = if (speedBytesPerSec > 0L) "${formatOfflineBytes(speedBytesPerSec)}/s" else ""

    val etaSeconds: Long?
        get() = if (speedBytesPerSec > 0L && totalBytes > downloadedBytes) {
            (totalBytes - downloadedBytes) / speedBytesPerSec
        } else null
}

data class OfflineStorageStats(
    val storagePath: String = "",
    val usedBytes: Long = 0L,
    val availableBytes: Long = 0L,
    val completedCount: Int = 0,
    val activeCount: Int = 0,
    val totalCount: Int = 0
)

@Serializable
data class LibraryCollectionBackup(
    val list: MediaList,
    val items: List<MediaSummary>
)

@Serializable
data class LibraryBackupBundle(
    val version: Int = 1,
    val exportedAtEpochMs: Long,
    val profileName: String = "",
    val watchlist: List<MediaSummary> = emptyList(),
    val collections: List<LibraryCollectionBackup> = emptyList(),
    val watchedItems: List<WatchedItem> = emptyList()
)

data class LibraryImportSummary(
    val watchlistImported: Int,
    val collectionsImported: Int,
    val watchedImported: Int
)

data class DatabaseDiagnostics(
    val databasePath: String = "",
    val databaseSizeBytes: Long = 0L,
    val profileCount: Int = 0,
    val watchedCount: Int = 0,
    val collectionCount: Int = 0,
    val collectionItemCount: Int = 0,
    val addonCount: Int = 0,
    val offlineCount: Int = 0,
    val metadataCacheCount: Int = 0,
    val transientCacheCount: Int = 0,
    val syncQueueCount: Int = 0,
    val syncTombstoneCount: Int = 0,
    val syncPeerCount: Int = 0
)

data class DatabaseVacuumResult(
    val success: Boolean,
    val sizeBeforeBytes: Long,
    val sizeAfterBytes: Long
) {
    val reclaimedBytes: Long
        get() = (sizeBeforeBytes - sizeAfterBytes).coerceAtLeast(0L)
}

data class DatabaseIntegrityResult(
    val ok: Boolean,
    val details: String
)

data class FullConfigImportSummary(
    val profilesImported: Int,
    val addonsImported: Int,
    val liveTvSourcesImported: Int
)

fun formatOfflineBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> "${((gb * 100).toLong() / 100.0)} GB"
        mb >= 1.0 -> "${((mb * 10).toLong() / 10.0)} MB"
        kb >= 1.0 -> "${kb.toLong()} KB"
        else -> "$bytes B"
    }
}
