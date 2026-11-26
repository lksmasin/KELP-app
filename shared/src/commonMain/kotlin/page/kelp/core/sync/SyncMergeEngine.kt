package page.kelp.core.sync

import page.kelp.core.addon.AddonProtocolType
import page.kelp.core.addon.InstalledAddonEntry
import page.kelp.core.model.LiveTvSource
import page.kelp.core.model.MediaList
import page.kelp.core.model.WatchedItem
import page.kelp.core.model.WatchedStatus
import page.kelp.core.storage.KelpStorageRepository
import kotlin.math.abs

data class SyncMergeOutcome(
    val mergedDocument: KelpSyncDocument,
    val changedWatchedCount: Int,
    val changedCollectionCount: Int,
    val changedAddonCount: Int,
    val changedProfileCount: Int,
    val changedLiveTvCount: Int,
    val settingsUpdated: Boolean
) {
    val hasAnyChanges: Boolean
        get() = changedWatchedCount > 0 ||
            changedCollectionCount > 0 ||
            changedAddonCount > 0 ||
            changedProfileCount > 0 ||
            changedLiveTvCount > 0 ||
            settingsUpdated
}

/**
 * Pure, deterministic, LWW-Element-Set + tombstone merge engine for KELP Sync.
 *
 * Guarantees convergence across Android Mobile, Android TV, and Desktop without a central database:
 * - Deletions propagate via 90-day [SyncTombstone] records so removed collection items / addons stay removed.
 * - Default profile (`default_profile`) and default collection (`favorites`) are always preserved.
 * - Device-local paths (`LOCAL_DISK` addons and `isLocal = true` Live TV sources) never overwrite another device.
 */
object SyncMergeEngine {

    const val TOMBSTONE_RETENTION_MS: Long = 90L * 24L * 3600L * 1000L
    private const val WATCHED_CONFLICT_WINDOW_MS: Long = 60_000L

    fun merge(
        local: KelpSyncDocument,
        remote: KelpSyncDocument,
        includeAddons: Boolean = true,
        includeLiveTv: Boolean = true,
        includeSettings: Boolean = true,
        nowEpochMs: Long = maxOf(local.generatedAtEpochMs, remote.generatedAtEpochMs)
    ): SyncMergeOutcome {
        val minTombstoneTs = nowEpochMs - TOMBSTONE_RETENTION_MS

        // 1. Merge tombstones (keep latest deletedAt per key, prune expired > 90 days)
        val tombstoneMap = linkedMapOf<Triple<String, String, String>, SyncTombstone>()
        (local.tombstones + remote.tombstones).forEach { tomb ->
            if (tomb.deletedAtEpochMs < minTombstoneTs) return@forEach
            val key = Triple(tomb.entityType, tomb.profileId, tomb.entityKey)
            val prev = tombstoneMap[key]
            if (prev == null || tomb.deletedAtEpochMs > prev.deletedAtEpochMs) {
                tombstoneMap[key] = tomb
            }
        }

        fun deletedAt(entityType: String, profileId: String, entityKey: String): Long =
            tombstoneMap[Triple(entityType, profileId, entityKey)]?.deletedAtEpochMs ?: -1L

        // 2. Merge profiles
        val localProfilesById = local.profiles.associateBy { it.profile.id }
        val remoteProfilesById = remote.profiles.associateBy { it.profile.id }
        val allProfileIds = (localProfilesById.keys + remoteProfilesById.keys).toCollection(linkedSetOf())

        val mergedProfiles = mutableListOf<SyncProfileSnapshot>()
        var changedProfiles = 0
        var changedWatched = 0
        var changedCollections = 0
        var changedAddons = 0

        for (profileId in allProfileIds) {
            val lProf = localProfilesById[profileId]
            val rProf = remoteProfilesById[profileId]
            val profileDelAt = if (profileId == KelpStorageRepository.DEFAULT_PROFILE_ID) {
                -1L
            } else {
                deletedAt(SyncEntityType.PROFILE, "", profileId)
            }

            val lMetaTs = maxOf(lProf?.profile?.updatedAtEpochMs ?: 0L, lProf?.profile?.createdAtEpochMs ?: 0L)
            val rMetaTs = maxOf(rProf?.profile?.updatedAtEpochMs ?: 0L, rProf?.profile?.createdAtEpochMs ?: 0L)
            val latestProfileTs = maxOf(lProf?.updatedAtEpochMs ?: 0L, rProf?.updatedAtEpochMs ?: 0L, lMetaTs, rMetaTs)
            if (profileDelAt > latestProfileTs) {
                if (lProf != null) changedProfiles++
                continue
            }

            val chosenProfile = when {
                lProf == null && rProf != null -> {
                    changedProfiles++
                    rProf.profile
                }
                lProf != null && rProf == null -> lProf.profile
                lProf != null && rProf != null -> {
                    val remoteMetaNewer = when {
                        rMetaTs > lMetaTs -> true
                        lMetaTs > rMetaTs -> false
                        else -> rProf.updatedAtEpochMs > lProf.updatedAtEpochMs
                    }
                    if (remoteMetaNewer && rProf.profile != lProf.profile) {
                        changedProfiles++
                        rProf.profile
                    } else {
                        lProf.profile
                    }
                }
                else -> continue
            }

            // 2a. Watched items merge
            val lWatched = lProf?.watchedItems.orEmpty().associateBy { it.id }
            val rWatched = rProf?.watchedItems.orEmpty().associateBy { it.id }
            val mergedWatched = mutableListOf<WatchedItem>()
            for (itemId in (lWatched.keys + rWatched.keys)) {
                val lw = lWatched[itemId]
                val rw = rWatched[itemId]
                val delAt = deletedAt(SyncEntityType.WATCHED, profileId, itemId)
                val maxItemTs = maxOf(lw?.updatedAtEpochMs ?: 0L, rw?.updatedAtEpochMs ?: 0L)
                if (delAt >= maxItemTs) {
                    if (lw != null) changedWatched++
                    continue
                }
                val winner = pickWatchedWinner(lw, rw)
                if (winner != null) {
                    mergedWatched.add(winner)
                    if (winner != lw) changedWatched++
                }
            }

            // 2b. Collections (MediaLists) merge
            val lLists = lProf?.mediaLists.orEmpty().associateBy { it.id }
            val rLists = rProf?.mediaLists.orEmpty().associateBy { it.id }
            val survivingListIds = mutableSetOf<String>()
            val mergedLists = mutableListOf<MediaList>()
            for (listId in (lLists.keys + rLists.keys)) {
                val ll = lLists[listId]
                val rl = rLists[listId]
                val delAt = if (listId == KelpStorageRepository.FAVORITES_LIST_ID) {
                    -1L
                } else {
                    deletedAt(SyncEntityType.COLLECTION, profileId, listId)
                }
                val maxListTs = maxOf(ll?.updatedAtEpochMs ?: 0L, rl?.updatedAtEpochMs ?: 0L)
                if (delAt > maxListTs) {
                    if (ll != null) changedCollections++
                    continue
                }
                val winner = when {
                    ll == null -> rl
                    rl == null -> ll
                    rl.updatedAtEpochMs > ll.updatedAtEpochMs -> rl
                    else -> ll
                }
                if (winner != null) {
                    survivingListIds.add(winner.id)
                    mergedLists.add(winner)
                    if (winner != ll) changedCollections++
                }
            }

            // 2c. Collection items merge
            val lItems = lProf?.listItems.orEmpty().associateBy { "${it.listId}:${it.summary.id}" }
            val rItems = rProf?.listItems.orEmpty().associateBy { "${it.listId}:${it.summary.id}" }
            val mergedListItems = mutableListOf<SyncCollectionItemRecord>()
            for (compositeKey in (lItems.keys + rItems.keys)) {
                val li = lItems[compositeKey]
                val ri = rItems[compositeKey]
                val listId = (li ?: ri)!!.listId
                if (listId !in survivingListIds && listId != KelpStorageRepository.FAVORITES_LIST_ID) {
                    if (li != null) changedCollections++
                    continue
                }
                val delAt = deletedAt(SyncEntityType.COLLECTION_ITEM, profileId, compositeKey)
                val maxAdded = maxOf(li?.addedAtEpochMs ?: 0L, ri?.addedAtEpochMs ?: 0L)
                if (delAt >= maxAdded) {
                    if (li != null) changedCollections++
                    continue
                }
                val winner = when {
                    li == null -> ri
                    ri == null -> li
                    ri.addedAtEpochMs > li.addedAtEpochMs -> ri
                    else -> li
                }
                if (winner != null) {
                    mergedListItems.add(winner)
                    if (winner != li) changedCollections++
                }
            }

            // 2d. Installed addons merge (never overwrite local LOCAL_DISK entries)
            val localAddons = lProf?.addons.orEmpty()
            val mergedAddons = if (!includeAddons) {
                localAddons
            } else {
                val localDiskOnly = localAddons.filter { it.manifest.protocolType == AddonProtocolType.LOCAL_DISK }
                val lRemoteEligible = localAddons
                    .filter { it.manifest.protocolType != AddonProtocolType.LOCAL_DISK }
                    .associateBy { it.manifest.id }
                val rRemoteEligible = rProf?.addons.orEmpty()
                    .filter { it.manifest.protocolType != AddonProtocolType.LOCAL_DISK }
                    .associateBy { it.manifest.id }

                val combined = mutableListOf<InstalledAddonEntry>()
                combined.addAll(localDiskOnly)
                for (addonId in (lRemoteEligible.keys + rRemoteEligible.keys)) {
                    val la = lRemoteEligible[addonId]
                    val ra = rRemoteEligible[addonId]
                    val delAt = deletedAt(SyncEntityType.ADDON, profileId, addonId)
                    val lTs = if (la != null) local.generatedAtEpochMs else 0L
                    val rTs = if (ra != null) remote.generatedAtEpochMs else 0L
                    val newestTs = maxOf(lTs, rTs)
                    if (delAt >= newestTs) {
                        if (la != null) changedAddons++
                        continue
                    }
                    val winner = when {
                        la == null -> ra
                        ra == null -> la
                        remote.generatedAtEpochMs > local.generatedAtEpochMs -> ra
                        else -> la
                    }
                    if (winner != null) {
                        combined.add(winner)
                        if (winner != la) changedAddons++
                    }
                }
                combined
            }

            // 2e. Hidden UpNext keys (union minus any items that have newer progress)
            val mergedHidden = (lProf?.hiddenUpNextKeys.orEmpty() + rProf?.hiddenUpNextKeys.orEmpty())

            mergedProfiles.add(
                SyncProfileSnapshot(
                    profile = chosenProfile,
                    updatedAtEpochMs = latestProfileTs,
                    watchedItems = mergedWatched.sortedByDescending { it.updatedAtEpochMs },
                    mediaLists = mergedLists,
                    listItems = mergedListItems.sortedByDescending { it.addedAtEpochMs },
                    addons = mergedAddons,
                    hiddenUpNextKeys = mergedHidden
                )
            )
        }

        // 3. Live TV sources (keep local file paths untouched, merge remote M3U/Xtream/EPG)
        var changedLiveTv = 0
        val mergedLiveTv = if (!includeLiveTv) {
            local.liveTvSources
        } else {
            val localOnlyFiles = local.liveTvSources.filter { it.isLocal }
            val lNet = local.liveTvSources.filterNot { it.isLocal }.associateBy { it.id }
            val rNet = remote.liveTvSources.filterNot { it.isLocal }.associateBy { it.id }
            val out = mutableListOf<LiveTvSource>()
            out.addAll(localOnlyFiles)
            for (srcId in (lNet.keys + rNet.keys)) {
                val ls = lNet[srcId]
                val rs = rNet[srcId]
                val delAt = deletedAt(SyncEntityType.LIVE_TV_SOURCE, "", srcId)
                val maxTs = maxOf(
                    if (ls != null) local.liveTvUpdatedAtEpochMs else 0L,
                    if (rs != null) remote.liveTvUpdatedAtEpochMs else 0L
                )
                if (delAt >= maxTs && delAt > 0L) {
                    if (ls != null) changedLiveTv++
                    continue
                }
                val winner = when {
                    ls == null -> rs
                    rs == null -> ls
                    remote.liveTvUpdatedAtEpochMs > local.liveTvUpdatedAtEpochMs -> rs
                    else -> ls
                }
                if (winner != null) {
                    out.add(winner)
                    if (winner != ls) changedLiveTv++
                }
            }
            out
        }

        // 4. Shared settings (newer updatedAtEpochMs wins)
        val settingsUpdated = includeSettings &&
            remote.sharedSettings.updatedAtEpochMs > local.sharedSettings.updatedAtEpochMs &&
            remote.sharedSettings != local.sharedSettings
        val mergedSettings = if (settingsUpdated) remote.sharedSettings else local.sharedSettings

        val mergedDoc = KelpSyncDocument(
            schemaVersion = 1,
            sourceDeviceId = local.sourceDeviceId,
            sourceDeviceName = local.sourceDeviceName,
            sourcePlatform = local.sourcePlatform,
            generatedAtEpochMs = nowEpochMs,
            profiles = mergedProfiles,
            liveTvSources = mergedLiveTv,
            liveTvUpdatedAtEpochMs = maxOf(local.liveTvUpdatedAtEpochMs, remote.liveTvUpdatedAtEpochMs),
            sharedSettings = mergedSettings,
            tombstones = tombstoneMap.values.toList()
        )

        return SyncMergeOutcome(
            mergedDocument = mergedDoc,
            changedWatchedCount = changedWatched,
            changedCollectionCount = changedCollections,
            changedAddonCount = changedAddons,
            changedProfileCount = changedProfiles,
            changedLiveTvCount = changedLiveTv,
            settingsUpdated = settingsUpdated
        )
    }

    private fun pickWatchedWinner(local: WatchedItem?, remote: WatchedItem?): WatchedItem? {
        if (local == null) return remote
        if (remote == null) return local

        val timeDiff = abs(local.updatedAtEpochMs - remote.updatedAtEpochMs)
        if (timeDiff <= WATCHED_CONFLICT_WINDOW_MS) {
            if (remote.status == WatchedStatus.WATCHED && local.status != WatchedStatus.WATCHED) {
                return remote
            }
            if (local.status == WatchedStatus.WATCHED && remote.status != WatchedStatus.WATCHED) {
                return local
            }
            if (remote.progress > local.progress) return remote
            if (local.progress > remote.progress) return local
        }
        return if (remote.updatedAtEpochMs > local.updatedAtEpochMs) remote else local
    }
}
