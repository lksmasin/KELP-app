package page.kelp.core.offline

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import page.kelp.core.addon.AddonRegistryManager
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.addon.StreamResolveRequest
import page.kelp.core.addon.StremioAddonClient
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.Movie
import page.kelp.core.model.OfflineDownloadItem
import page.kelp.core.model.OfflineDownloadLiveProgress
import page.kelp.core.model.OfflineDownloadStatus
import page.kelp.core.model.OfflineStorageStats
import page.kelp.core.model.OfflineSubtitleEntry
import page.kelp.core.model.TvEpisode
import page.kelp.core.model.TvShow
import page.kelp.core.platform.currentTimeMillis
import page.kelp.core.platform.deleteFileOrDirectory
import page.kelp.core.platform.fileExists
import page.kelp.core.platform.getAppDataDirectoryPath
import page.kelp.core.platform.getAvailableDiskSpaceBytes
import page.kelp.core.platform.getDirectorySizeBytes
import page.kelp.core.platform.getFileSizeBytes
import page.kelp.core.platform.moveFileReplacing
import page.kelp.core.platform.streamHttpDownloadToFile
import page.kelp.core.platform.writeBytesFile
import page.kelp.core.platform.writeTextFile
import page.kelp.core.player.IntroSkipClient
import page.kelp.core.player.NextEpisodeStreamMatcher
import page.kelp.core.search.ParallelStreamSearchOrchestrator
import page.kelp.core.storage.KelpStorageRepository

/**
 * In-process resumable Offline Download Manager for movies, episodes, and full TV seasons.
 * Bundles video streams (progressive or HLS), external subtitles, local artwork, and Intro/Outro chapters
 * into self-contained offline packages persisted in SQLite.
 */
class OfflineDownloadManager(
    private val scope: CoroutineScope,
    private val storage: KelpStorageRepository,
    private val httpClient: HttpClient,
    private val addonRegistry: AddonRegistryManager,
    private val searchOrchestrator: ParallelStreamSearchOrchestrator,
    private val customStorageDirProvider: () -> String = { "" },
    private val maxConcurrentDownloadsProvider: () -> Int = { 1 },
    private val storageLimitGbProvider: () -> Int = { 0 },
    private val json: Json = StremioAddonClient.DefaultStremioJson
) {
    val downloads: StateFlow<List<OfflineDownloadItem>> = storage.offlineDownloads

    private val _liveProgress = MutableStateFlow<Map<String, OfflineDownloadLiveProgress>>(emptyMap())
    val liveProgress: StateFlow<Map<String, OfflineDownloadLiveProgress>> = _liveProgress.asStateFlow()

    private val _storageStats = MutableStateFlow(OfflineStorageStats())
    val storageStats: StateFlow<OfflineStorageStats> = _storageStats.asStateFlow()

    private val queueMutex = Mutex()
    private val activeJobs = mutableMapOf<String, Job>()

    init {
        recoverInterruptedDownloads()
        refreshStorageStats()
    }

    fun resolveStorageRootDir(): String {
        val custom = customStorageDirProvider().trim().trimEnd('/', '\\')
        return if (custom.isNotBlank()) custom else "${getAppDataDirectoryPath().trimEnd('/', '\\')}/offline"
    }

    private fun recoverInterruptedDownloads() {
        val current = storage.offlineDownloads.value
        val now = currentTimeMillis()
        current.forEach { item ->
            if (item.status == OfflineDownloadStatus.DOWNLOADING ||
                item.status == OfflineDownloadStatus.RESOLVING ||
                item.status == OfflineDownloadStatus.QUEUED
            ) {
                storage.saveOfflineDownload(
                    item.copy(
                        status = OfflineDownloadStatus.PAUSED,
                        errorMessage = null,
                        updatedAtEpochMs = now
                    )
                )
            }
        }
    }

    fun enqueueMovieDownload(
        summary: MediaSummary,
        stream: ResolvedStream,
        movieDetail: Movie? = null,
        clearLogoUrl: String? = null
    ): OfflineDownloadItem {
        val profileId = storage.activeProfile.value.id
        val tmdbId = summary.tmdbId ?: summary.id.hashCode()
        val id = OfflineDownloadItem.itemId(MediaType.MOVIE, tmdbId)
        val now = currentTimeMillis()
        val existing = storage.offlineDownloads.value.firstOrNull { it.id == id }
        val itemDir = "${resolveStorageRootDir()}/$profileId/$id"

        val item = OfflineDownloadItem(
            id = id,
            profileId = profileId,
            mediaType = MediaType.MOVIE,
            tmdbId = tmdbId,
            imdbId = summary.imdbId ?: movieDetail?.imdbId,
            title = movieDetail?.title?.takeIf { it.isNotBlank() } ?: summary.title,
            originalTitle = movieDetail?.originalTitle?.takeIf { it.isNotBlank() } ?: summary.originalTitle,
            year = movieDetail?.releaseYear?.takeIf { it.isNotBlank() } ?: summary.year,
            overview = movieDetail?.overview?.takeIf { it.isNotBlank() } ?: summary.overview,
            genres = movieDetail?.genres?.takeIf { it.isNotEmpty() } ?: summary.genres,
            voteAverage = movieDetail?.voteAverage?.takeIf { it > 0.0 } ?: summary.voteAverage,
            runtimeMinutes = movieDetail?.runtime,
            status = OfflineDownloadStatus.QUEUED,
            downloadedBytes = 0L,
            totalBytes = stream.sizeBytes,
            localDirPath = itemDir,
            localVideoPath = "",
            remotePosterUrl = summary.posterUrl,
            remoteBackdropUrl = summary.backdropUrl,
            remoteClearLogoUrl = clearLogoUrl,
            sourceAddonId = stream.sourceAddonId,
            sourceAddonName = stream.sourceAddonName,
            originalStreamUrl = stream.url,
            streamHeaders = stream.headers,
            streamQuality = stream.quality,
            streamResolution = stream.resolution,
            streamCodecs = stream.codecs,
            streamLanguage = stream.language,
            streamTitle = stream.title,
            externalSubtitleSources = stream.externalSubtitles,
            errorMessage = null,
            createdAtEpochMs = existing?.createdAtEpochMs ?: now,
            updatedAtEpochMs = now
        )
        storage.saveOfflineDownload(item)
        refreshStorageStats()
        pumpQueue()
        return item
    }

    fun enqueueEpisodeDownload(
        summary: MediaSummary,
        stream: ResolvedStream,
        seasonNumber: Int,
        episodeNumber: Int,
        episode: TvEpisode? = null,
        tvDetail: TvShow? = null,
        clearLogoUrl: String? = null
    ): OfflineDownloadItem {
        val profileId = storage.activeProfile.value.id
        val tmdbId = summary.tmdbId ?: summary.id.hashCode()
        val id = OfflineDownloadItem.itemId(MediaType.SERIES, tmdbId, seasonNumber, episodeNumber)
        val now = currentTimeMillis()
        val existing = storage.offlineDownloads.value.firstOrNull { it.id == id }
        val itemDir = "${resolveStorageRootDir()}/$profileId/$id"
        val showName = tvDetail?.name?.takeIf { it.isNotBlank() } ?: summary.title

        val item = OfflineDownloadItem(
            id = id,
            profileId = profileId,
            mediaType = MediaType.SERIES,
            tmdbId = tmdbId,
            imdbId = summary.imdbId ?: tvDetail?.externalIds?.imdbId,
            title = showName,
            originalTitle = tvDetail?.originalName?.takeIf { it.isNotBlank() } ?: summary.originalTitle,
            year = tvDetail?.firstAirYear?.takeIf { it.isNotBlank() } ?: summary.year,
            overview = tvDetail?.overview?.takeIf { it.isNotBlank() } ?: summary.overview,
            genres = tvDetail?.genres?.takeIf { it.isNotEmpty() } ?: summary.genres,
            voteAverage = tvDetail?.voteAverage?.takeIf { it > 0.0 } ?: summary.voteAverage,
            runtimeMinutes = episode?.runtime,
            showTitle = showName,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            episodeTitle = episode?.name?.takeIf { it.isNotBlank() },
            episodeOverview = episode?.overview?.takeIf { it.isNotBlank() },
            status = OfflineDownloadStatus.QUEUED,
            downloadedBytes = 0L,
            totalBytes = stream.sizeBytes,
            localDirPath = itemDir,
            localVideoPath = "",
            remotePosterUrl = summary.posterUrl,
            remoteBackdropUrl = summary.backdropUrl,
            remoteStillUrl = episode?.fullStillUrl,
            remoteClearLogoUrl = clearLogoUrl,
            sourceAddonId = stream.sourceAddonId,
            sourceAddonName = stream.sourceAddonName,
            originalStreamUrl = stream.url,
            streamHeaders = stream.headers,
            streamQuality = stream.quality,
            streamResolution = stream.resolution,
            streamCodecs = stream.codecs,
            streamLanguage = stream.language,
            streamTitle = stream.title,
            externalSubtitleSources = stream.externalSubtitles,
            referenceStreamJson = runCatching { json.encodeToString(ResolvedStream.serializer(), stream) }.getOrNull(),
            errorMessage = null,
            createdAtEpochMs = existing?.createdAtEpochMs ?: now,
            updatedAtEpochMs = now
        )
        storage.saveOfflineDownload(item)
        refreshStorageStats()
        pumpQueue()
        return item
    }

    fun enqueueSeasonBatchDownload(
        summary: MediaSummary,
        referenceStream: ResolvedStream,
        seasonNumber: Int,
        episodes: List<TvEpisode>,
        tvDetail: TvShow? = null,
        clearLogoUrl: String? = null,
        referenceEpisodeNumber: Int? = null
    ): List<OfflineDownloadItem> {
        val profileId = storage.activeProfile.value.id
        val tmdbId = summary.tmdbId ?: summary.id.hashCode()
        val baseNow = currentTimeMillis()
        val refJson = runCatching { json.encodeToString(ResolvedStream.serializer(), referenceStream) }.getOrNull()
        val showName = tvDetail?.name?.takeIf { it.isNotBlank() } ?: summary.title
        val enqueued = mutableListOf<OfflineDownloadItem>()

        episodes.sortedBy { it.episodeNumber }.forEachIndexed { idx, ep ->
            val id = OfflineDownloadItem.itemId(MediaType.SERIES, tmdbId, seasonNumber, ep.episodeNumber)
            val existing = storage.offlineDownloads.value.firstOrNull { it.id == id }
            if (existing != null && existing.isCompleted && fileExists(existing.localVideoPath)) {
                return@forEachIndexed
            }
            val isReferenceEp = referenceEpisodeNumber != null && ep.episodeNumber == referenceEpisodeNumber
            val itemDir = "${resolveStorageRootDir()}/$profileId/$id"
            val item = OfflineDownloadItem(
                id = id,
                profileId = profileId,
                mediaType = MediaType.SERIES,
                tmdbId = tmdbId,
                imdbId = summary.imdbId ?: tvDetail?.externalIds?.imdbId,
                title = showName,
                originalTitle = tvDetail?.originalName?.takeIf { it.isNotBlank() } ?: summary.originalTitle,
                year = tvDetail?.firstAirYear?.takeIf { it.isNotBlank() } ?: summary.year,
                overview = tvDetail?.overview?.takeIf { it.isNotBlank() } ?: summary.overview,
                genres = tvDetail?.genres?.takeIf { it.isNotEmpty() } ?: summary.genres,
                voteAverage = tvDetail?.voteAverage?.takeIf { it > 0.0 } ?: summary.voteAverage,
                runtimeMinutes = ep.runtime,
                showTitle = showName,
                seasonNumber = seasonNumber,
                episodeNumber = ep.episodeNumber,
                episodeTitle = ep.name.takeIf { it.isNotBlank() },
                episodeOverview = ep.overview.takeIf { it.isNotBlank() },
                status = OfflineDownloadStatus.QUEUED,
                downloadedBytes = 0L,
                totalBytes = if (isReferenceEp) referenceStream.sizeBytes else 0L,
                localDirPath = itemDir,
                localVideoPath = "",
                remotePosterUrl = summary.posterUrl,
                remoteBackdropUrl = summary.backdropUrl,
                remoteStillUrl = ep.fullStillUrl,
                remoteClearLogoUrl = clearLogoUrl,
                sourceAddonId = if (isReferenceEp) referenceStream.sourceAddonId else "",
                sourceAddonName = if (isReferenceEp) referenceStream.sourceAddonName else "",
                originalStreamUrl = if (isReferenceEp) referenceStream.url else "",
                streamHeaders = if (isReferenceEp) referenceStream.headers else emptyMap(),
                streamQuality = referenceStream.quality,
                streamResolution = referenceStream.resolution,
                streamCodecs = referenceStream.codecs,
                streamLanguage = referenceStream.language,
                streamTitle = if (isReferenceEp) referenceStream.title else "",
                externalSubtitleSources = if (isReferenceEp) referenceStream.externalSubtitles else emptyList(),
                referenceStreamJson = refJson,
                errorMessage = null,
                createdAtEpochMs = baseNow + idx,
                updatedAtEpochMs = baseNow + idx
            )
            storage.saveOfflineDownload(item)
            enqueued.add(item)
        }

        refreshStorageStats()
        pumpQueue()
        return enqueued
    }

    fun assignStreamAndStart(itemId: String, stream: ResolvedStream) {
        val existing = storage.offlineDownloads.value.firstOrNull { it.id == itemId } ?: return
        val updated = existing.copy(
            status = OfflineDownloadStatus.QUEUED,
            sourceAddonId = stream.sourceAddonId,
            sourceAddonName = stream.sourceAddonName,
            originalStreamUrl = stream.url,
            streamHeaders = stream.headers,
            streamQuality = stream.quality,
            streamResolution = stream.resolution,
            streamCodecs = stream.codecs,
            streamLanguage = stream.language,
            streamTitle = stream.title,
            totalBytes = stream.sizeBytes,
            externalSubtitleSources = stream.externalSubtitles,
            errorMessage = null,
            updatedAtEpochMs = currentTimeMillis()
        )
        storage.saveOfflineDownload(updated)
        refreshStorageStats()
        pumpQueue()
    }

    fun pauseDownload(itemId: String) {
        scope.launch {
            queueMutex.withLock {
                activeJobs.remove(itemId)?.cancel()
            }
            removeLiveProgress(itemId)
            val existing = storage.offlineDownloads.value.firstOrNull { it.id == itemId } ?: return@launch
            if (existing.status != OfflineDownloadStatus.COMPLETED) {
                storage.saveOfflineDownload(
                    existing.copy(
                        status = OfflineDownloadStatus.PAUSED,
                        updatedAtEpochMs = currentTimeMillis()
                    )
                )
            }
            refreshStorageStats()
            pumpQueue()
        }
    }

    fun resumeDownload(itemId: String) {
        val existing = storage.offlineDownloads.value.firstOrNull { it.id == itemId } ?: return
        if (existing.status == OfflineDownloadStatus.COMPLETED) return
        storage.saveOfflineDownload(
            existing.copy(
                status = OfflineDownloadStatus.QUEUED,
                errorMessage = null,
                updatedAtEpochMs = currentTimeMillis()
            )
        )
        refreshStorageStats()
        pumpQueue()
    }

    fun retryDownload(itemId: String) = resumeDownload(itemId)

    fun pauseAll() {
        scope.launch {
            queueMutex.withLock {
                activeJobs.values.forEach { it.cancel() }
                activeJobs.clear()
            }
            _liveProgress.value = emptyMap()
            val now = currentTimeMillis()
            storage.offlineDownloads.value.forEach { item ->
                if (item.isActive) {
                    storage.saveOfflineDownload(
                        item.copy(status = OfflineDownloadStatus.PAUSED, updatedAtEpochMs = now)
                    )
                }
            }
            refreshStorageStats()
        }
    }

    fun resumeAll() {
        val now = currentTimeMillis()
        storage.offlineDownloads.value.forEach { item ->
            if (item.status == OfflineDownloadStatus.PAUSED || item.status == OfflineDownloadStatus.FAILED) {
                storage.saveOfflineDownload(
                    item.copy(
                        status = OfflineDownloadStatus.QUEUED,
                        errorMessage = null,
                        updatedAtEpochMs = now
                    )
                )
            }
        }
        refreshStorageStats()
        pumpQueue()
    }

    fun cancelAndDeleteDownload(itemId: String) {
        scope.launch {
            queueMutex.withLock {
                activeJobs.remove(itemId)?.cancel()
            }
            removeLiveProgress(itemId)
            val existing = storage.offlineDownloads.value.firstOrNull { it.id == itemId }
            if (existing != null && existing.localDirPath.isNotBlank()) {
                deleteFileOrDirectory(existing.localDirPath)
            }
            storage.deleteOfflineDownload(itemId)
            refreshStorageStats()
            pumpQueue()
        }
    }

    fun deleteSeasonDownloads(tmdbId: Int, seasonNumber: Int) {
        val toDelete = storage.offlineDownloads.value.filter {
            it.mediaType == MediaType.SERIES && it.tmdbId == tmdbId && it.seasonNumber == seasonNumber
        }
        toDelete.forEach { cancelAndDeleteDownload(it.id) }
    }

    fun deleteSeriesDownloads(tmdbId: Int) {
        val toDelete = storage.offlineDownloads.value.filter {
            it.mediaType == MediaType.SERIES && it.tmdbId == tmdbId
        }
        toDelete.forEach { cancelAndDeleteDownload(it.id) }
    }

    fun cleanupPartialFiles(): Long {
        var reclaimed = 0L
        storage.offlineDownloads.value.forEach { item ->
            if (!item.isCompleted && !item.isActive && item.localDirPath.isNotBlank()) {
                reclaimed += getDirectorySizeBytes(item.localDirPath)
                deleteFileOrDirectory(item.localDirPath)
                storage.saveOfflineDownload(
                    item.copy(
                        downloadedBytes = 0L,
                        localVideoPath = "",
                        updatedAtEpochMs = currentTimeMillis()
                    )
                )
            }
        }
        refreshStorageStats()
        return reclaimed
    }

    fun deleteAllDownloads() {
        scope.launch {
            queueMutex.withLock {
                activeJobs.values.forEach { it.cancel() }
                activeJobs.clear()
            }
            _liveProgress.value = emptyMap()
            storage.offlineDownloads.value.forEach { item ->
                if (item.localDirPath.isNotBlank()) {
                    deleteFileOrDirectory(item.localDirPath)
                }
            }
            storage.clearOfflineDownloadsForActiveProfile()
            refreshStorageStats()
        }
    }

    /**
     * Cancels any active download jobs belonging to [profileId] and deletes its offline files on disk.
     * Must be invoked before or alongside removing the profile from SQLite so no orphan GB remain on disk.
     */
    fun deleteDownloadsForProfile(profileId: String) {
        val items = storage.loadOfflineDownloadsForProfile(profileId)
        val itemIds = items.map { it.id }.toSet()
        if (itemIds.isNotEmpty()) {
            itemIds.forEach { id ->
                activeJobs.remove(id)?.cancel()
            }
            _liveProgress.value = _liveProgress.value - itemIds
            items.forEach { item ->
                if (item.localDirPath.isNotBlank()) {
                    deleteFileOrDirectory(item.localDirPath)
                }
            }
        }
        val activeRoot = resolveStorageRootDir()
        if (activeRoot.isNotBlank()) {
            deleteFileOrDirectory("$activeRoot/$profileId")
        }
        val defaultRoot = "${getAppDataDirectoryPath().trimEnd('/', '\\')}/offline"
        if (defaultRoot != activeRoot) {
            deleteFileOrDirectory("$defaultRoot/$profileId")
        }
        refreshStorageStats()
    }

    /**
     * Cancels all active downloads and removes every offline package directory across all profiles
     * (used during full application factory reset).
     */
    fun deleteAllDownloadsAcrossAllProfilesSync() {
        activeJobs.values.forEach { it.cancel() }
        activeJobs.clear()
        _liveProgress.value = emptyMap()
        storage.offlineDownloads.value.forEach { item ->
            if (item.localDirPath.isNotBlank()) {
                deleteFileOrDirectory(item.localDirPath)
            }
        }
        val activeRoot = resolveStorageRootDir()
        if (activeRoot.isNotBlank()) {
            deleteFileOrDirectory(activeRoot)
        }
        val defaultRoot = "${getAppDataDirectoryPath().trimEnd('/', '\\')}/offline"
        if (defaultRoot != activeRoot) {
            deleteFileOrDirectory(defaultRoot)
        }
        storage.clearOfflineDownloadsForActiveProfile()
        refreshStorageStats()
    }

    fun getCompletedOfflineItem(
        mediaType: MediaType,
        tmdbId: Int,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null
    ): OfflineDownloadItem? {
        val targetId = OfflineDownloadItem.itemId(mediaType, tmdbId, seasonNumber, episodeNumber)
        val item = storage.offlineDownloads.value.firstOrNull { it.id == targetId } ?: return null
        if (!item.isCompleted) return null
        return if (fileExists(item.localVideoPath)) item else null
    }

    fun getCompletedOfflineItemsForShow(tmdbId: Int): List<OfflineDownloadItem> =
        storage.offlineDownloads.value.filter {
            it.mediaType == MediaType.SERIES &&
                it.tmdbId == tmdbId &&
                it.isCompleted &&
                fileExists(it.localVideoPath)
        }.sortedWith(compareBy({ it.seasonNumber ?: 0 }, { it.episodeNumber ?: 0 }))

    fun onItemWatched(
        mediaType: MediaType,
        tmdbId: Int,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
        autoDeleteEnabled: Boolean
    ) {
        if (!autoDeleteEnabled) return
        val existing = getCompletedOfflineItem(mediaType, tmdbId, seasonNumber, episodeNumber) ?: return
        cancelAndDeleteDownload(existing.id)
    }

    fun refreshStorageStats() {
        scope.launch(Dispatchers.Default) {
            val rootDir = resolveStorageRootDir()
            val all = storage.offlineDownloads.value
            val usedBytes = getDirectorySizeBytes(rootDir)
            val availableBytes = getAvailableDiskSpaceBytes(rootDir)
            _storageStats.value = OfflineStorageStats(
                storagePath = rootDir,
                usedBytes = usedBytes,
                availableBytes = availableBytes,
                completedCount = all.count { it.isCompleted },
                activeCount = all.count { it.isActive },
                totalCount = all.size
            )
        }
    }

    fun shutdown() {
        val jobsSnapshot = activeJobs.values.toList()
        jobsSnapshot.forEach { it.cancel() }
        activeJobs.clear()
        _liveProgress.value = emptyMap()
    }

    private fun pumpQueue() {
        scope.launch {
            queueMutex.withLock {
                // Clean up finished jobs
                val doneIds = activeJobs.filterValues { !it.isActive }.keys.toList()
                doneIds.forEach { activeJobs.remove(it) }

                val limit = maxConcurrentDownloadsProvider().coerceIn(1, 2)
                if (activeJobs.size >= limit) return@withLock

                val queuedCandidates = storage.offlineDownloads.value
                    .filter { it.status == OfflineDownloadStatus.QUEUED && it.id !in activeJobs }
                    .sortedBy { it.createdAtEpochMs }

                for (candidate in queuedCandidates) {
                    if (activeJobs.size >= limit) break
                    val job = scope.launch(Dispatchers.Default) {
                        processDownloadItem(candidate.id)
                    }
                    activeJobs[candidate.id] = job
                }
            }
        }
    }

    private suspend fun processDownloadItem(itemId: String) {
        try {
            var item = storage.offlineDownloads.value.firstOrNull { it.id == itemId } ?: return
            if (item.status != OfflineDownloadStatus.QUEUED) return

            item = item.copy(
                status = OfflineDownloadStatus.RESOLVING,
                errorMessage = null,
                updatedAtEpochMs = currentTimeMillis()
            )
            storage.saveOfflineDownload(item)

            // Step 1: If stream URL is missing (batch season episode), search & match against reference stream
            if (item.originalStreamUrl.isBlank()) {
                val referenceStream = item.referenceStreamJson?.let { raw ->
                    runCatching { json.decodeFromString(ResolvedStream.serializer(), raw) }.getOrNull()
                }
                val req = StreamResolveRequest(
                    mediaType = item.mediaType,
                    title = item.showTitle ?: item.title,
                    originalTitle = item.originalTitle.ifBlank { item.showTitle ?: item.title },
                    year = item.year,
                    tmdbId = item.tmdbId,
                    imdbId = item.imdbId,
                    seasonNumber = item.seasonNumber,
                    episodeNumber = item.episodeNumber,
                    episodeTitle = item.episodeTitle
                )
                var latestStreams: List<ResolvedStream> = emptyList()
                withTimeoutOrNull(25_000L) {
                    searchOrchestrator.searchStreamsFlow(req).collect { update ->
                        latestStreams = update.streams
                    }
                }
                val matched = NextEpisodeStreamMatcher.selectBestNextEpisodeStream(
                    currentStream = referenceStream,
                    candidates = latestStreams
                )
                if (matched == null) {
                    storage.saveOfflineDownload(
                        item.copy(
                            status = OfflineDownloadStatus.NEEDS_STREAM_SELECTION,
                            errorMessage = page.kelp.core.i18n.KelpI18n.current.offlineErrAutoSelectNotFound,
                            updatedAtEpochMs = currentTimeMillis()
                        )
                    )
                    return
                }
                item = item.copy(
                    sourceAddonId = matched.sourceAddonId,
                    sourceAddonName = matched.sourceAddonName,
                    originalStreamUrl = matched.url,
                    streamHeaders = matched.headers,
                    streamQuality = matched.quality,
                    streamResolution = matched.resolution,
                    streamCodecs = matched.codecs,
                    streamLanguage = matched.language,
                    streamTitle = matched.title,
                    totalBytes = matched.sizeBytes.takeIf { it > 0L } ?: item.totalBytes,
                    externalSubtitleSources = matched.externalSubtitles,
                    updatedAtEpochMs = currentTimeMillis()
                )
                storage.saveOfflineDownload(item)
            }

            // Step 2: Resolve final playable URL via addon resolver
            val resolver = addonRegistry.getResolverById(item.sourceAddonId)
            var playableUrl = if (resolver != null) {
                runCatching { resolver.resolvePlayableUrl(item.originalStreamUrl) }.getOrNull()
            } else {
                item.originalStreamUrl
            }.orEmpty()
            val headers = (if (resolver != null) {
                runCatching { resolver.getPlaybackHeaders() }.getOrDefault(emptyMap())
            } else {
                emptyMap()
            }) + item.streamHeaders

            if (playableUrl.isBlank()) {
                failItem(item, page.kelp.core.i18n.KelpI18n.current.offlineErrNoStreamUrl)
                return
            }

            val rootDir = resolveStorageRootDir()
            val itemDir = item.localDirPath.ifBlank { "$rootDir/${item.profileId}/${item.id}" }
            item = item.copy(localDirPath = itemDir)

            // Step 3: Disk space & storage limit check
            val availableBytes = getAvailableDiskSpaceBytes(rootDir)
            val neededBytes = (item.totalBytes - item.downloadedBytes).coerceAtLeast(0L)
            val minSafetyBytes = 250L * 1024L * 1024L
            if (availableBytes in 1L until (neededBytes + minSafetyBytes)) {
                failItem(
                    item,
                    page.kelp.core.i18n.KelpI18n.current.offlineErrNotEnoughSpace(
                        page.kelp.core.model.formatOfflineBytes(availableBytes)
                    )
                )
                return
            }
            val limitGb = storageLimitGbProvider()
            if (limitGb > 0) {
                val limitBytes = limitGb.toLong() * 1024L * 1024L * 1024L
                val currentUsed = getDirectorySizeBytes(rootDir)
                if (currentUsed + neededBytes > limitBytes) {
                    failItem(item, page.kelp.core.i18n.KelpI18n.current.offlineErrStorageLimitExceeded(limitGb))
                    return
                }
            }

            // Step 4: Download sidecar artwork, external subtitles, and Intro/Outro segments
            item = downloadSidecars(item, itemDir, headers)
            storage.saveOfflineDownload(item)

            // Step 5: Handle already-local file source
            if (playableUrl.startsWith("file://", ignoreCase = true) || playableUrl.startsWith("/")) {
                val rawPath = playableUrl.removePrefix("file://")
                if (!fileExists(rawPath)) {
                    failItem(item, page.kelp.core.i18n.KelpI18n.current.offlineErrLocalFileMissing)
                    return
                }
                val size = getFileSizeBytes(rawPath)
                storage.saveOfflineDownload(
                    item.copy(
                        status = OfflineDownloadStatus.COMPLETED,
                        localVideoPath = rawPath,
                        downloadedBytes = size,
                        totalBytes = size,
                        errorMessage = null,
                        updatedAtEpochMs = currentTimeMillis()
                    )
                )
                return
            }

            // Step 6: Download Video (HLS or Direct HTTP Progressive with Resume)
            val isHls = playableUrl.lowercase().substringBefore('?').endsWith(".m3u8")
            if (isHls) {
                val hlsPath = downloadHlsStream(item, playableUrl, headers, itemDir)
                if (hlsPath != null) {
                    val totalHlsSize = getDirectorySizeBytes("$itemDir/hls")
                    storage.saveOfflineDownload(
                        item.copy(
                            status = OfflineDownloadStatus.COMPLETED,
                            localVideoPath = hlsPath,
                            downloadedBytes = totalHlsSize,
                            totalBytes = totalHlsSize,
                            errorMessage = null,
                            updatedAtEpochMs = currentTimeMillis()
                        )
                    )
                }
            } else {
                downloadProgressiveStream(item, playableUrl, headers, itemDir) {
                    resolver?.let { r -> runCatching { r.resolvePlayableUrl(item.originalStreamUrl) }.getOrNull() }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val latest = storage.offlineDownloads.value.firstOrNull { it.id == itemId }
            if (latest != null && latest.status != OfflineDownloadStatus.PAUSED) {
                failItem(latest, t.message ?: page.kelp.core.i18n.KelpI18n.current.offlineErrUnexpected)
            }
        } finally {
            removeLiveProgress(itemId)
            queueMutex.withLock {
                activeJobs.remove(itemId)
            }
            refreshStorageStats()
            pumpQueue()
        }
    }

    private suspend fun downloadSidecars(
        item: OfflineDownloadItem,
        itemDir: String,
        headers: Map<String, String>
    ): OfflineDownloadItem {
        var updated = item

        suspend fun fetchAsset(url: String?, targetFileName: String, existingLocal: String?): String? {
            if (!existingLocal.isNullOrBlank() && fileExists(existingLocal)) return existingLocal
            if (url.isNullOrBlank() || !url.startsWith("http", ignoreCase = true)) return existingLocal
            val targetPath = "$itemDir/$targetFileName"
            val bytes = runCatching {
                val resp = httpClient.get(url)
                if (resp.status.isSuccess()) resp.readRawBytes() else null
            }.getOrNull() ?: return existingLocal
            return if (bytes.isNotEmpty() && writeBytesFile(targetPath, bytes)) targetPath else existingLocal
        }

        val posterLocal = fetchAsset(updated.remotePosterUrl, "poster.jpg", updated.localPosterPath)
        val backdropLocal = fetchAsset(updated.remoteBackdropUrl, "backdrop.jpg", updated.localBackdropPath)
        val stillLocal = fetchAsset(updated.remoteStillUrl, "still.jpg", updated.localStillPath)
        val logoLocal = fetchAsset(updated.remoteClearLogoUrl, "clearlogo.png", updated.localClearLogoPath)

        val localSubs = updated.localSubtitles.toMutableList()
        if (localSubs.isEmpty() && updated.externalSubtitleSources.isNotEmpty()) {
            updated.externalSubtitleSources.take(8).forEachIndexed { idx, sub ->
                val ext = sub.format.lowercase().ifBlank { "srt" }.take(6)
                val safeLang = sub.language.replace(Regex("[^a-zA-Z0-9_-]"), "").ifBlank { "und" }
                val subPath = "$itemDir/sub_${idx}_$safeLang.$ext"
                val ok = runCatching {
                    val resp = httpClient.get(sub.url) {
                        headers.forEach { (k, v) -> header(k, v) }
                    }
                    if (resp.status.isSuccess()) {
                        val rawBytes = resp.readRawBytes()
                        if (rawBytes.isNotEmpty()) {
                            val utf8Bytes = page.kelp.core.player.SubtitleCharsetDecoder.transcodeToUtf8Bytes(rawBytes)
                            writeBytesFile(subPath, utf8Bytes)
                        } else false
                    } else false
                }.getOrDefault(false)
                if (ok) {
                    localSubs.add(
                        OfflineSubtitleEntry(
                            id = sub.id,
                            language = sub.language,
                            format = sub.format,
                            localPath = subPath
                        )
                    )
                }
            }
        }

        val chapters = if (updated.chapters.isEmpty() &&
            updated.mediaType == MediaType.SERIES &&
            updated.seasonNumber != null &&
            updated.episodeNumber != null
        ) {
            runCatching {
                IntroSkipClient.fetchEpisodeSegments(
                    httpClient = httpClient,
                    tmdbId = updated.tmdbId,
                    imdbId = updated.imdbId,
                    seasonNumber = updated.seasonNumber,
                    episodeNumber = updated.episodeNumber
                )
            }.getOrDefault(emptyList())
        } else {
            updated.chapters
        }

        updated = updated.copy(
            localPosterPath = posterLocal,
            localBackdropPath = backdropLocal,
            localStillPath = stillLocal,
            localClearLogoPath = logoLocal,
            localSubtitles = localSubs,
            chapters = chapters
        )
        return updated
    }

    private suspend fun downloadProgressiveStream(
        initialItem: OfflineDownloadItem,
        initialUrl: String,
        headers: Map<String, String>,
        itemDir: String,
        reResolveUrl: suspend () -> String?
    ) {
        val ext = inferVideoExtension(initialItem.streamTitle, initialUrl)
        val finalVideoPath = "$itemDir/video$ext"
        val partPath = "$finalVideoPath.part"

        var currentUrl = initialUrl
        var item = initialItem
        var attempt = 0

        while (attempt < 2) {
            val resumeOffset = getFileSizeBytes(partPath).coerceAtLeast(0L)
            item = item.copy(
                status = OfflineDownloadStatus.DOWNLOADING,
                downloadedBytes = resumeOffset,
                updatedAtEpochMs = currentTimeMillis()
            )
            storage.saveOfflineDownload(item)

            var lastPersistMs = currentTimeMillis()
            var lastPersistBytes = resumeOffset

            val result = streamHttpDownloadToFile(
                url = currentUrl,
                headers = headers,
                partFilePath = partPath,
                resumeFromBytes = resumeOffset
            ) { dlBytes, totalBytes, speed ->
                val resolvedTotal = if (totalBytes > 0L) totalBytes else item.totalBytes
                updateLiveProgress(
                    OfflineDownloadLiveProgress(
                        itemId = item.id,
                        downloadedBytes = dlBytes,
                        totalBytes = resolvedTotal,
                        speedBytesPerSec = speed
                    )
                )
                val now = currentTimeMillis()
                if (now - lastPersistMs >= 2500L || dlBytes - lastPersistBytes >= 8L * 1024L * 1024L) {
                    lastPersistMs = now
                    lastPersistBytes = dlBytes
                    item = item.copy(
                        downloadedBytes = dlBytes,
                        totalBytes = resolvedTotal,
                        updatedAtEpochMs = now
                    )
                    storage.saveOfflineDownload(item)
                }
            }

            if (result.cancelled) {
                val latest = storage.offlineDownloads.value.firstOrNull { it.id == item.id }
                if (latest != null && latest.status != OfflineDownloadStatus.COMPLETED) {
                    storage.saveOfflineDownload(
                        latest.copy(
                            status = OfflineDownloadStatus.PAUSED,
                            downloadedBytes = getFileSizeBytes(partPath).coerceAtLeast(result.downloadedBytes),
                            totalBytes = if (result.totalBytes > 0L) result.totalBytes else latest.totalBytes,
                            updatedAtEpochMs = currentTimeMillis()
                        )
                    )
                }
                return
            }

            if (result.success) {
                val moved = moveFileReplacing(partPath, finalVideoPath)
                if (!moved) {
                    failItem(item, page.kelp.core.i18n.KelpI18n.current.offlineErrSaveVideoFailed)
                    return
                }
                val finalSize = getFileSizeBytes(finalVideoPath).coerceAtLeast(result.downloadedBytes)
                storage.saveOfflineDownload(
                    item.copy(
                        status = OfflineDownloadStatus.COMPLETED,
                        localVideoPath = finalVideoPath,
                        downloadedBytes = finalSize,
                        totalBytes = finalSize,
                        errorMessage = null,
                        updatedAtEpochMs = currentTimeMillis()
                    )
                )
                return
            }

            // Auto re-resolve expired signed CDN URL on 401/403/410
            if (attempt == 0 && result.httpStatusCode in setOf(401, 403, 410)) {
                val refreshed = reResolveUrl()
                if (!refreshed.isNullOrBlank() && refreshed != currentUrl) {
                    currentUrl = refreshed
                    attempt++
                    continue
                }
            }

            failItem(
                item.copy(
                    downloadedBytes = getFileSizeBytes(partPath).coerceAtLeast(result.downloadedBytes),
                    totalBytes = if (result.totalBytes > 0L) result.totalBytes else item.totalBytes
                ),
                result.errorMessage ?: page.kelp.core.i18n.KelpI18n.current.offlineErrHttpFailed(result.httpStatusCode)
            )
            return
        }
    }

    private suspend fun downloadHlsStream(
        initialItem: OfflineDownloadItem,
        playlistUrl: String,
        headers: Map<String, String>,
        itemDir: String
    ): String? {
        val hlsDir = "$itemDir/hls"
        var item = initialItem.copy(
            status = OfflineDownloadStatus.DOWNLOADING,
            updatedAtEpochMs = currentTimeMillis()
        )
        storage.saveOfflineDownload(item)

        val masterResp = runCatching {
            httpClient.get(playlistUrl) { headers.forEach { (k, v) -> header(k, v) } }
        }.getOrNull()
        if (masterResp == null || !masterResp.status.isSuccess()) {
            failItem(item, page.kelp.core.i18n.KelpI18n.current.offlineErrHlsLoadFailed)
            return null
        }
        var mediaPlaylistUrl = playlistUrl
        var playlistText = masterResp.bodyAsText()

        // If master playlist, pick highest bandwidth variant
        if (playlistText.contains("#EXT-X-STREAM-INF")) {
            val lines = playlistText.lines().map { it.trim() }
            var bestBw = -1L
            var bestUri: String? = null
            for (i in lines.indices) {
                val line = lines[i]
                if (line.startsWith("#EXT-X-STREAM-INF")) {
                    val bw = Regex("BANDWIDTH=(\\d+)").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    val nextUri = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                    if (nextUri != null && bw >= bestBw) {
                        bestBw = bw
                        bestUri = nextUri
                    }
                }
            }
            if (bestUri != null) {
                mediaPlaylistUrl = resolveRelativeUrl(playlistUrl, bestUri)
                val variantResp = runCatching {
                    httpClient.get(mediaPlaylistUrl) { headers.forEach { (k, v) -> header(k, v) } }
                }.getOrNull()
                if (variantResp != null && variantResp.status.isSuccess()) {
                    playlistText = variantResp.bodyAsText()
                }
            }
        }

        val originalLines = playlistText.lines()
        val segmentEntries = mutableListOf<Pair<Int, String>>()
        originalLines.forEachIndexed { idx, rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isNotBlank() && !trimmed.startsWith("#")) {
                segmentEntries.add(idx to resolveRelativeUrl(mediaPlaylistUrl, trimmed))
            }
        }
        if (segmentEntries.isEmpty()) {
            failItem(item, page.kelp.core.i18n.KelpI18n.current.offlineErrHlsNoSegments)
            return null
        }

        val rewrittenLines = originalLines.toMutableList()
        var totalDownloaded = 0L
        val totalSegments = segmentEntries.size
        val startMs = currentTimeMillis()

        // Download encryption key / init map if present
        originalLines.forEachIndexed { idx, line ->
            if (line.startsWith("#EXT-X-KEY:") || line.startsWith("#EXT-X-MAP:")) {
                val uriMatch = Regex("""URI="([^"]+)"""").find(line)
                if (uriMatch != null) {
                    val remoteKeyUrl = resolveRelativeUrl(mediaPlaylistUrl, uriMatch.groupValues[1])
                    val localKeyName = if (line.startsWith("#EXT-X-KEY:")) "key_$idx.bin" else "init_$idx.mp4"
                    val keyBytes = runCatching {
                        val r = httpClient.get(remoteKeyUrl) { headers.forEach { (k, v) -> header(k, v) } }
                        if (r.status.isSuccess()) r.readRawBytes() else null
                    }.getOrNull()
                    if (keyBytes != null && writeBytesFile("$hlsDir/$localKeyName", keyBytes)) {
                        rewrittenLines[idx] = line.replace(uriMatch.value, """URI="$localKeyName"""")
                    }
                }
            }
        }

        for ((segOrder, pair) in segmentEntries.withIndex()) {
            if (!kotlinx.coroutines.currentCoroutineContext().isActive) {
                storage.saveOfflineDownload(
                    item.copy(
                        status = OfflineDownloadStatus.PAUSED,
                        downloadedBytes = totalDownloaded,
                        updatedAtEpochMs = currentTimeMillis()
                    )
                )
                return null
            }
            val (lineIdx, segUrl) = pair
            val segExt = segUrl.substringBefore('?').substringAfterLast('.', "ts").take(6)
            val segFileName = "seg_${segOrder.toString().padStart(5, '0')}.$segExt"
            val segPath = "$hlsDir/$segFileName"
            if (fileExists(segPath) && getFileSizeBytes(segPath) > 0L) {
                totalDownloaded += getFileSizeBytes(segPath)
                rewrittenLines[lineIdx] = segFileName
                continue
            }
            val segBytes = runCatching {
                val r = httpClient.get(segUrl) { headers.forEach { (k, v) -> header(k, v) } }
                if (r.status.isSuccess()) r.readRawBytes() else null
            }.getOrNull()
            if (segBytes == null || !writeBytesFile(segPath, segBytes)) {
                failItem(item, page.kelp.core.i18n.KelpI18n.current.offlineErrHlsSegmentFailed(segOrder + 1, totalSegments))
                return null
            }
            totalDownloaded += segBytes.size.toLong()
            rewrittenLines[lineIdx] = segFileName

            val elapsedSec = ((currentTimeMillis() - startMs) / 1000.0).coerceAtLeast(0.5)
            val speed = (totalDownloaded / elapsedSec).toLong()
            val estimatedTotal = ((totalDownloaded.toDouble() / (segOrder + 1)) * totalSegments).toLong()
            updateLiveProgress(
                OfflineDownloadLiveProgress(
                    itemId = item.id,
                    downloadedBytes = totalDownloaded,
                    totalBytes = estimatedTotal.coerceAtLeast(totalDownloaded),
                    speedBytesPerSec = speed
                )
            )
            if (segOrder % 10 == 0 || segOrder == totalSegments - 1) {
                item = item.copy(
                    downloadedBytes = totalDownloaded,
                    totalBytes = estimatedTotal.coerceAtLeast(totalDownloaded),
                    updatedAtEpochMs = currentTimeMillis()
                )
                storage.saveOfflineDownload(item)
            }
        }

        val localIndexPath = "$hlsDir/index.m3u8"
        if (!writeTextFile(localIndexPath, rewrittenLines.joinToString("\n"))) {
            failItem(item, page.kelp.core.i18n.KelpI18n.current.offlineErrHlsIndexSaveFailed)
            return null
        }
        return localIndexPath
    }

    private fun failItem(item: OfflineDownloadItem, message: String) {
        storage.saveOfflineDownload(
            item.copy(
                status = OfflineDownloadStatus.FAILED,
                errorMessage = message,
                updatedAtEpochMs = currentTimeMillis()
            )
        )
    }

    private fun updateLiveProgress(progress: OfflineDownloadLiveProgress) {
        _liveProgress.value = _liveProgress.value + (progress.itemId to progress)
    }

    private fun removeLiveProgress(itemId: String) {
        if (itemId in _liveProgress.value) {
            _liveProgress.value = _liveProgress.value - itemId
        }
    }

    companion object {
        private val SUPPORTED_VIDEO_EXTS = setOf(".mkv", ".mp4", ".avi", ".webm", ".mov", ".m4v", ".ts")

        internal fun inferVideoExtension(streamTitle: String, url: String): String {
            val urlClean = url.substringBefore('?').lowercase()
            SUPPORTED_VIDEO_EXTS.firstOrNull { urlClean.endsWith(it) }?.let { return it }
            val titleLower = streamTitle.lowercase()
            SUPPORTED_VIDEO_EXTS.firstOrNull { titleLower.endsWith(it) || titleLower.contains("$it ") }?.let { return it }
            return ".mkv"
        }

        internal fun resolveRelativeUrl(baseUrl: String, relative: String): String {
            if (relative.startsWith("http://", ignoreCase = true) ||
                relative.startsWith("https://", ignoreCase = true)
            ) {
                return relative
            }
            val cleanBase = baseUrl.substringBefore('?')
            return if (relative.startsWith("/")) {
                val schemeIdx = cleanBase.indexOf("://")
                if (schemeIdx > 0) {
                    val hostEnd = cleanBase.indexOf('/', schemeIdx + 3)
                    val origin = if (hostEnd > 0) cleanBase.substring(0, hostEnd) else cleanBase
                    "$origin$relative"
                } else {
                    relative
                }
            } else {
                val baseDir = cleanBase.substringBeforeLast('/', cleanBase)
                "$baseDir/$relative"
            }
        }
    }
}
