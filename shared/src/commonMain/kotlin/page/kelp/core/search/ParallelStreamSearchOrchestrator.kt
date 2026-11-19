package page.kelp.core.search

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import page.kelp.core.addon.AddonProtocolType
import page.kelp.core.addon.AddonRegistryManager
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
    val activeAddonNames: List<String> = emptyList()
)

/**
 * Parallel stream search orchestrator.
 * Normalizes queries (including TMDb aliases), fans out across all active resolvers concurrently,
 * and streams scored, deduplicated results into the UI immediately via Kotlin [Flow].
 */
class ParallelStreamSearchOrchestrator(
    private val addonRegistry: AddonRegistryManager,
    private val aliasProvider: TmdbAliasProvider? = null
) {

    fun searchStreamsFlow(
        request: StreamResolveRequest,
        filterPreferences: StreamFilterPreferences? = null
    ): Flow<StreamSearchUpdate> = channelFlow {
        val activeResolvers = addonRegistry.getActiveResolvers()
        val fetchedAliases = if (request.tmdbId != null && aliasProvider != null) {
            runCatching { aliasProvider.fetchAliases(request.mediaType, request.tmdbId) }
                .getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val allAliases = (request.alternativeTitles + fetchedAliases).distinct()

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
                aliases = allAliases
            )
        } else {
            QueryNormalizer.buildMovieSearchPlan(
                title = request.title,
                year = request.year,
                originalTitle = request.originalTitle,
                aliases = allAliases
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
        val trustedStremioIds = activeResolvers
            .filter { it.manifest.protocolType == AddonProtocolType.STREMIO_V3 && request.toStremioId() != null }
            .map { it.id }
            .toSet()

        var completedCount = 0
        val totalCount = activeResolvers.size

        // Emit initial starting state
        send(
            StreamSearchUpdate(
                searchPlan = searchPlan,
                streams = emptyList(),
                completedAddons = 0,
                totalAddons = totalCount,
                isFinished = false,
                activeAddonNames = activeResolvers.map { it.name }
            )
        )

        supervisorScope {
            val jobs = activeResolvers.map { resolver ->
                async {
                    val found = runCatching {
                        val priorityHits = resolver.resolveStreams(
                            request = request.copy(alternativeTitles = allAliases),
                            normalizedQueries = searchPlan.priorityQueries
                        )
                        val validPriority = StreamProcessor.filterAndScore(
                            candidates = priorityHits,
                            mediaType = request.mediaType,
                            candidateTitles = searchPlan.candidateTitles,
                            year = request.year,
                            seasonNumber = request.seasonNumber ?: 0,
                            episodeNumber = request.episodeNumber ?: 0,
                            preferences = filterPreferences,
                            trustedIdResolvedSources = trustedStremioIds,
                            runtimeMinutes = request.runtimeMinutes
                        )
                        if (validPriority.isNotEmpty() || searchPlan.fallbackQueries.isEmpty()) {
                            priorityHits
                        } else {
                            priorityHits + resolver.resolveStreams(
                                request = request.copy(alternativeTitles = allAliases),
                                normalizedQueries = searchPlan.fallbackQueries
                            )
                        }
                    }.getOrDefault(emptyList())

                    mutex.withLock {
                        accumulatedRaw.addAll(found)
                        completedCount++
                        val scored = StreamProcessor.filterAndScore(
                            candidates = accumulatedRaw.toList(),
                            mediaType = request.mediaType,
                            candidateTitles = searchPlan.candidateTitles,
                            year = request.year,
                            seasonNumber = request.seasonNumber ?: 0,
                            episodeNumber = request.episodeNumber ?: 0,
                            preferences = filterPreferences,
                            trustedIdResolvedSources = trustedStremioIds,
                            runtimeMinutes = request.runtimeMinutes
                        )
                        send(
                            StreamSearchUpdate(
                                searchPlan = searchPlan,
                                streams = scored,
                                completedAddons = completedCount,
                                totalAddons = totalCount,
                                isFinished = completedCount >= totalCount,
                                activeAddonNames = activeResolvers.map { it.name }
                            )
                        )
                    }
                }
            }
            jobs.forEach { it.await() }
        }
    }
}
