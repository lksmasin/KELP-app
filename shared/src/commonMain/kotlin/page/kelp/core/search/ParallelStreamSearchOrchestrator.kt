package page.kelp.core.search

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import page.kelp.core.addon.AddonProtocolType
import page.kelp.core.addon.AddonRegistryManager
import page.kelp.core.addon.DeclarativeJsonAddonResolver
import page.kelp.core.addon.MediaSourceResolver
import page.kelp.core.addon.RawStreamCandidate
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.addon.StreamResolveRequest
import page.kelp.core.model.MediaType
import page.kelp.core.model.StreamFilterPreferences

/**
 * Provider interface for fetching localized and international aliases from TMDb.
 */
fun interface TmdbAliasProvider {
    suspend fun fetchAliases(mediaType: MediaType, tmdbId: Int): List<String>
}

@Serializable
data class StreamSearchUpdate(
    val searchPlan: NormalizedSearchPlan,
    val streams: List<ResolvedStream>,
    val completedAddons: Int,
    val totalAddons: Int,
    val isFinished: Boolean,
    val activeAddonNames: List<String> = emptyList(),
    val failedAddons: Int = 0
)

/**
 * Parallel stream search orchestrator.
 * Normalizes queries (including TMDb aliases), fans out across all active resolvers concurrently
 * with timeout protection and adaptive fallback, and streams scored, deduplicated results into
 * the UI immediately via Kotlin [Flow].
 */
class ParallelStreamSearchOrchestrator(
    private val addonRegistry: AddonRegistryManager,
    private val aliasProvider: TmdbAliasProvider? = null,
    private val priorityTimeoutMs: Long = PRIORITY_SEARCH_TIMEOUT_MS,
    private val fallbackTimeoutMs: Long = FALLBACK_SEARCH_TIMEOUT_MS,
    private val rawSearchTimeoutMs: Long = RAW_SEARCH_TIMEOUT_MS
) {

    fun searchStreamsFlow(
        request: StreamResolveRequest,
        filterPreferences: StreamFilterPreferences? = null
    ): Flow<StreamSearchUpdate> = channelFlow {
        val activeResolvers = addonRegistry.getActiveResolvers()
        val fetchedAliases = if (request.tmdbId != null && aliasProvider != null) {
            withTimeoutOrNull(3_000L) {
                try {
                    aliasProvider.fetchAliases(request.mediaType, request.tmdbId)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    emptyList()
                }
            }.orEmpty()
        } else {
            emptyList()
        }
        val allAliases = (request.alternativeTitles + fetchedAliases).distinct()

        val preferredLangs = (filterPreferences?.preferredAudioLanguages?.takeIf { it.isNotEmpty() }
            ?: listOf("CZ", "SK", "EN")).map { it.uppercase() }
        val primaryPreferredLang = preferredLangs.firstOrNull()
        val queryLanguageHints = when (primaryPreferredLang) {
            "CZ" -> listOf("CZ")
            "SK" -> listOf("SK")
            else -> emptyList()
        }

        val searchPlan = if (request.mediaType == MediaType.SERIES &&
            request.seasonNumber != null &&
            request.episodeNumber != null
        ) {
            QueryNormalizer.buildEpisodeSearchPlan(
                showTitle = request.title,
                seasonNumber = request.seasonNumber,
                episodeNumber = request.episodeNumber,
                originalShowTitle = request.originalTitle,
                episodeTitle = request.episodeTitle,
                aliases = allAliases,
                year = request.year,
                includeLanguageHints = queryLanguageHints
            )
        } else {
            QueryNormalizer.buildMovieSearchPlan(
                title = request.title,
                year = request.year,
                originalTitle = request.originalTitle,
                aliases = allAliases,
                includeLanguageHints = queryLanguageHints
            )
        }

        if (activeResolvers.isEmpty()) {
            send(
                StreamSearchUpdate(
                    searchPlan = searchPlan,
                    streams = emptyList(),
                    completedAddons = 0,
                    totalAddons = 0,
                    isFinished = true
                )
            )
            return@channelFlow
        }

        val mutex = Mutex()
        val accumulatedRaw = mutableListOf<RawStreamCandidate>()
        val trustedIdResolvedSources = activeResolvers
            .filter { resolver ->
                (resolver.manifest.protocolType == AddonProtocolType.STREMIO_V3 && request.toStremioId() != null) ||
                    ((resolver as? DeclarativeJsonAddonResolver)?.isIdOnlySearchMode == true &&
                        (!request.imdbId.isNullOrBlank() || request.tmdbId != null))
            }
            .map { it.id }
            .toSet()

        var completedCount = 0
        var failedCount = 0
        val totalCount = activeResolvers.size
        val activeAddonNames = activeResolvers.map { it.name }
        val enrichedRequest = request.copy(alternativeTitles = allAliases)

        val addonPriorityById = addonRegistry.installedAddons.value.associate { it.manifest.id to it.priority }

        fun scoreAccumulated(snapshot: List<RawStreamCandidate>): List<ResolvedStream> =
            StreamProcessor.filterAndScore(
                candidates = snapshot,
                mediaType = request.mediaType,
                candidateTitles = searchPlan.candidateTitles,
                year = request.year,
                seasonNumber = request.seasonNumber ?: 0,
                episodeNumber = request.episodeNumber ?: 0,
                preferences = filterPreferences,
                trustedIdResolvedSources = trustedIdResolvedSources,
                runtimeMinutes = request.runtimeMinutes,
                addonPriorityById = addonPriorityById
            )

        // Emit initial starting state
        send(
            StreamSearchUpdate(
                searchPlan = searchPlan,
                streams = emptyList(),
                completedAddons = 0,
                totalAddons = totalCount,
                isFinished = false,
                activeAddonNames = activeAddonNames
            )
        )

        supervisorScope {
            val jobs = activeResolvers.map { resolver ->
                async {
                    val isIdResolver = resolver.id in trustedIdResolvedSources ||
                        (resolver as? DeclarativeJsonAddonResolver)?.isIdOnlySearchMode == true
                    var hadError = false

                    val priorityHits = withTimeoutOrNull(priorityTimeoutMs) {
                        try {
                            resolver.resolveStreams(
                                request = enrichedRequest,
                                normalizedQueries = searchPlan.priorityQueries
                            )
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            hadError = true
                            emptyList()
                        }
                    } ?: run {
                        hadError = true
                        emptyList()
                    }

                    val validPriority = StreamProcessor.filterAndScore(
                        candidates = priorityHits,
                        mediaType = request.mediaType,
                        candidateTitles = searchPlan.candidateTitles,
                        year = request.year,
                        seasonNumber = request.seasonNumber ?: 0,
                        episodeNumber = request.episodeNumber ?: 0,
                        preferences = filterPreferences,
                        trustedIdResolvedSources = trustedIdResolvedSources,
                        runtimeMinutes = request.runtimeMinutes
                    )

                    val needsFallback = !isIdResolver &&
                        !hadError &&
                        searchPlan.fallbackQueries.isNotEmpty() &&
                        shouldRunAdaptiveFallback(validPriority, primaryPreferredLang)

                    if (needsFallback) {
                        // Stream priority hits immediately before starting fallback queries
                        if (priorityHits.isNotEmpty()) {
                            mutex.withLock {
                                accumulatedRaw.addAll(priorityHits)
                                val interimScored = scoreAccumulated(accumulatedRaw.toList())
                                send(
                                    StreamSearchUpdate(
                                        searchPlan = searchPlan,
                                        streams = interimScored,
                                        completedAddons = completedCount,
                                        totalAddons = totalCount,
                                        isFinished = false,
                                        activeAddonNames = activeAddonNames,
                                        failedAddons = failedCount
                                    )
                                )
                            }
                        }

                        val fallbackHits = withTimeoutOrNull(fallbackTimeoutMs) {
                            try {
                                resolver.resolveStreams(
                                    request = enrichedRequest,
                                    normalizedQueries = searchPlan.fallbackQueries
                                )
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (_: Throwable) {
                                emptyList()
                            }
                        }.orEmpty()

                        mutex.withLock {
                            accumulatedRaw.addAll(fallbackHits)
                            completedCount++
                            val scored = scoreAccumulated(accumulatedRaw.toList())
                            send(
                                StreamSearchUpdate(
                                    searchPlan = searchPlan,
                                    streams = scored,
                                    completedAddons = completedCount,
                                    totalAddons = totalCount,
                                    isFinished = completedCount >= totalCount,
                                    activeAddonNames = activeAddonNames,
                                    failedAddons = failedCount
                                )
                            )
                        }
                    } else {
                        mutex.withLock {
                            accumulatedRaw.addAll(priorityHits)
                            completedCount++
                            if (hadError) failedCount++
                            val scored = scoreAccumulated(accumulatedRaw.toList())
                            send(
                                StreamSearchUpdate(
                                    searchPlan = searchPlan,
                                    streams = scored,
                                    completedAddons = completedCount,
                                    totalAddons = totalCount,
                                    isFinished = completedCount >= totalCount,
                                    activeAddonNames = activeAddonNames,
                                    failedAddons = failedCount
                                )
                            )
                        }
                    }
                }
            }
            jobs.forEach { it.await() }
        }
    }

    /**
     * Direct free-text file search across all active resolvers (works for both movies and episodes
     * without applying strict movie-only episode rejection).
     */
    fun searchRawFilesFlow(
        query: String,
        filterPreferences: StreamFilterPreferences? = null
    ): Flow<StreamSearchUpdate> = channelFlow {
        val trimmed = query.trim()
        val searchPlan = NormalizedSearchPlan(
            priorityQueries = if (trimmed.isNotEmpty()) listOf(trimmed) else emptyList(),
            fallbackQueries = emptyList(),
            candidateTitles = if (trimmed.isNotEmpty()) setOf(trimmed) else emptySet()
        )
        val activeResolvers = addonRegistry.getActiveResolvers()
            .filterNot { (it as? DeclarativeJsonAddonResolver)?.isIdOnlySearchMode == true }
        if (trimmed.isEmpty() || activeResolvers.isEmpty()) {
            send(
                StreamSearchUpdate(
                    searchPlan = searchPlan,
                    streams = emptyList(),
                    completedAddons = 0,
                    totalAddons = 0,
                    isFinished = true
                )
            )
            return@channelFlow
        }

        val mutex = Mutex()
        val accumulatedRaw = mutableListOf<RawStreamCandidate>()
        var completedCount = 0
        var failedCount = 0
        val totalCount = activeResolvers.size
        val activeAddonNames = activeResolvers.map { it.name }

        send(
            StreamSearchUpdate(
                searchPlan = searchPlan,
                streams = emptyList(),
                completedAddons = 0,
                totalAddons = totalCount,
                isFinished = false,
                activeAddonNames = activeAddonNames
            )
        )

        supervisorScope {
            val jobs = activeResolvers.map { resolver: MediaSourceResolver ->
                async {
                    var hadError = false
                    val hits = withTimeoutOrNull(rawSearchTimeoutMs) {
                        try {
                            resolver.searchByQuery(trimmed, page = 1)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            hadError = true
                            emptyList()
                        }
                    } ?: run {
                        hadError = true
                        emptyList()
                    }

                    mutex.withLock {
                        accumulatedRaw.addAll(hits)
                        completedCount++
                        if (hadError) failedCount++
                        val scored = StreamProcessor.filterAndScoreRawFileSearch(
                            candidates = accumulatedRaw.toList(),
                            rawQuery = trimmed,
                            preferences = filterPreferences
                        )
                        send(
                            StreamSearchUpdate(
                                searchPlan = searchPlan,
                                streams = scored,
                                completedAddons = completedCount,
                                totalAddons = totalCount,
                                isFinished = completedCount >= totalCount,
                                activeAddonNames = activeAddonNames,
                                failedAddons = failedCount
                            )
                        )
                    }
                }
            }
            jobs.forEach { it.await() }
        }
    }

    companion object {
        private const val PRIORITY_SEARCH_TIMEOUT_MS = 20_000L
        private const val FALLBACK_SEARCH_TIMEOUT_MS = 12_000L
        private const val RAW_SEARCH_TIMEOUT_MS = 18_000L
        private const val MIN_QUALITY_HITS_BEFORE_SKIPPING_FALLBACK = 4

        internal fun shouldRunAdaptiveFallback(
            validPriority: List<ResolvedStream>,
            primaryPreferredLang: String?
        ): Boolean {
            val cleanHits = validPriority.filterNot { it.resolvedTags().isLowQualityCam }
            if (cleanHits.size < MIN_QUALITY_HITS_BEFORE_SKIPPING_FALLBACK) {
                return true
            }
            if (!primaryPreferredLang.isNullOrBlank() && primaryPreferredLang != "EN") {
                val hasPrimaryLangHit = cleanHits.any { stream ->
                    val tags = stream.resolvedTags()
                    primaryPreferredLang in tags.audioLanguages || primaryPreferredLang in tags.subtitleLanguages
                }
                if (!hasPrimaryLangHit) {
                    return true
                }
            }
            return false
        }
    }
}
