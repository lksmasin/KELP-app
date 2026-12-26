package page.kelp.core.storage

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlSchema
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import page.kelp.core.addon.AddonManifest
import page.kelp.core.addon.AddonProtocolType
import page.kelp.core.addon.InstalledAddonEntry
import page.kelp.core.addon.StremioAddonClient
import page.kelp.core.model.AppProfile
import page.kelp.core.model.CompletionThresholds
import page.kelp.core.model.DatabaseDiagnostics
import page.kelp.core.model.DatabaseIntegrityResult
import page.kelp.core.model.EpgProgram
import page.kelp.core.model.LibraryBackupBundle
import page.kelp.core.model.LibraryCollectionBackup
import page.kelp.core.model.LibraryImportSummary
import page.kelp.core.model.LiveChannel
import page.kelp.core.model.LiveChannelEpgChannelMeta
import page.kelp.core.model.LiveChannelPreference
import page.kelp.core.model.MediaList
import page.kelp.core.model.MediaListType
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.OfflineDownloadItem
import page.kelp.core.model.PROFILE_ICON_MONOGRAM
import page.kelp.core.model.ProfileStatsSummary
import page.kelp.core.model.SeriesProgressInfo
import page.kelp.core.model.SyncOperation
import page.kelp.core.model.SyncQueueItem
import page.kelp.core.model.TvEpisode
import page.kelp.core.model.UpNextItem
import page.kelp.core.model.WatchedItem
import page.kelp.core.model.WatchedStatus
import page.kelp.core.model.WatchedType
import page.kelp.core.model.epochMsToUtcIsoDate
import page.kelp.core.platform.currentTimeMillis
import page.kelp.core.sync.SyncCollectionItemRecord
import page.kelp.core.sync.SyncEntityType
import page.kelp.core.sync.SyncPeerInfo
import page.kelp.core.sync.SyncPlatformKind
import page.kelp.core.sync.SyncProfileSnapshot
import page.kelp.core.sync.SyncTombstone

object KelpDatabaseSchema : SqlSchema<QueryResult.Value<Unit>> {
    override val version: Long = 6L

    override fun create(driver: SqlDriver): QueryResult.Value<Unit> {
        driver.execute(
            null,
            """
            CREATE TABLE IF NOT EXISTS user_profiles (
                id TEXT PRIMARY KEY NOT NULL,
                name TEXT NOT NULL,
                avatar_url TEXT,
                is_kids INTEGER NOT NULL DEFAULT 0,
                created_at_ms INTEGER NOT NULL,
                trakt_access_token TEXT,
                trakt_refresh_token TEXT,
                trakt_username TEXT,
                avatar_color_hex TEXT,
                avatar_icon TEXT NOT NULL DEFAULT 'MONOGRAM',
                pin_hash TEXT,
                pin_salt TEXT,
                kids_max_age INTEGER NOT NULL DEFAULT 12,
                preferred_language TEXT,
                preferred_audio_lang TEXT,
                preferred_subtitle_lang TEXT,
                stream_lang_profile TEXT,
                sort_order INTEGER NOT NULL DEFAULT 0,
                updated_at_ms INTEGER NOT NULL DEFAULT 0,
                last_used_at_ms INTEGER NOT NULL DEFAULT 0
            );
            """.trimIndent(),
            0
        )

        driver.execute(
            null,
            """
            CREATE TABLE IF NOT EXISTS watched_items (
                profile_id TEXT NOT NULL,
                id TEXT NOT NULL,
                type TEXT NOT NULL,
                tmdb_id INTEGER NOT NULL,
                title TEXT NOT NULL,
                poster_path TEXT,
                backdrop_path TEXT,
                created_at_ms INTEGER NOT NULL,
                updated_at_ms INTEGER NOT NULL,
                status TEXT NOT NULL,
                progress REAL NOT NULL,
                duration_sec INTEGER,
                watched_duration_sec INTEGER,
                synced_to_trakt INTEGER NOT NULL DEFAULT 0,
                trakt_ids_json TEXT,
                show_tmdb_id INTEGER,
                season_number INTEGER,
                episode_number INTEGER,
                show_title TEXT,
                PRIMARY KEY (profile_id, id)
            );
            """.trimIndent(),
            0
        )

        driver.execute(
            null,
            """
            CREATE TABLE IF NOT EXISTS sync_queue (
                profile_id TEXT NOT NULL,
                id TEXT NOT NULL,
                watched_item_id TEXT NOT NULL,
                operation TEXT NOT NULL,
                payload_json TEXT NOT NULL,
                created_at_ms INTEGER NOT NULL,
                retry_count INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (profile_id, id)
            );
            """.trimIndent(),
            0
        )

        driver.execute(
            null,
            """
            CREATE TABLE IF NOT EXISTS metadata_cache (
                cache_key TEXT PRIMARY KEY NOT NULL,
                payload_json TEXT NOT NULL,
                expires_at_ms INTEGER NOT NULL
            );
            """.trimIndent(),
            0
        )

        driver.execute(
            null,
            """
            CREATE TABLE IF NOT EXISTS installed_addons (
                profile_id TEXT NOT NULL,
                addon_id TEXT NOT NULL,
                manifest_json TEXT NOT NULL,
                enabled INTEGER NOT NULL DEFAULT 1,
                priority INTEGER NOT NULL DEFAULT 100,
                raw_config_json TEXT,
                credentials_json TEXT,
                PRIMARY KEY (profile_id, addon_id)
            );
            """.trimIndent(),
            0
        )

        driver.execute(
            null,
            """
            CREATE TABLE IF NOT EXISTS watchlist_items (
                profile_id TEXT NOT NULL,
                media_id TEXT NOT NULL,
                tmdb_id INTEGER,
                media_type TEXT NOT NULL,
                added_at_ms INTEGER NOT NULL,
                summary_json TEXT NOT NULL,
                PRIMARY KEY (profile_id, media_id)
            );
            """.trimIndent(),
            0
        )

        driver.execute(
            null,
            """
            CREATE TABLE IF NOT EXISTS media_lists (
                profile_id TEXT NOT NULL,
                id TEXT NOT NULL,
                name TEXT NOT NULL,
                description TEXT,
                list_type TEXT NOT NULL DEFAULT 'LOCAL',
                is_public INTEGER NOT NULL DEFAULT 0,
                updated_at_ms INTEGER NOT NULL,
                trakt_slug TEXT,
                PRIMARY KEY (profile_id, id)
            );
            """.trimIndent(),
            0
        )

        driver.execute(
            null,
            """
            CREATE TABLE IF NOT EXISTS media_list_items (
                profile_id TEXT NOT NULL,
                list_id TEXT NOT NULL,
                media_id TEXT NOT NULL,
                tmdb_id INTEGER,
                media_type TEXT NOT NULL,
                added_at_ms INTEGER NOT NULL,
                summary_json TEXT NOT NULL,
                PRIMARY KEY (profile_id, list_id, media_id)
            );
            """.trimIndent(),
            0
        )

        driver.execute(
            null,
            """
            CREATE TABLE IF NOT EXISTS offline_downloads (
                profile_id TEXT NOT NULL,
                id TEXT NOT NULL,
                payload_json TEXT NOT NULL,
                updated_at_ms INTEGER NOT NULL,
                PRIMARY KEY (profile_id, id)
            );
            """.trimIndent(),
            0
        )

        driver.execute(
            null,
            """
            CREATE TABLE IF NOT EXISTS sync_tombstones (
                entity_type TEXT NOT NULL,
                profile_id TEXT NOT NULL,
                entity_key TEXT NOT NULL,
                deleted_at_ms INTEGER NOT NULL,
                PRIMARY KEY (entity_type, profile_id, entity_key)
            );
            """.trimIndent(),
            0
        )

        driver.execute(
            null,
            """
            CREATE TABLE IF NOT EXISTS sync_peers (
                device_id TEXT PRIMARY KEY NOT NULL,
                name TEXT NOT NULL,
                platform TEXT NOT NULL,
                last_host TEXT,
                last_port INTEGER NOT NULL DEFAULT 0,
                last_seen_ms INTEGER NOT NULL DEFAULT 0,
                last_synced_ms INTEGER NOT NULL DEFAULT 0
            );
            """.trimIndent(),
            0
        )

        driver.execute(
            null,
            """
            CREATE TABLE IF NOT EXISTS sync_remote_etags (
                device_id TEXT PRIMARY KEY NOT NULL,
                etag TEXT NOT NULL,
                updated_at_ms INTEGER NOT NULL
            );
            """.trimIndent(),
            0
        )

        driver.execute(
            null,
            """
            CREATE TABLE IF NOT EXISTS live_tv_channels_cache (
                source_id TEXT NOT NULL,
                channel_id TEXT NOT NULL,
                sort_order INTEGER NOT NULL,
                payload_json TEXT NOT NULL,
                updated_at_ms INTEGER NOT NULL,
                PRIMARY KEY (source_id, channel_id)
            );
            """.trimIndent(),
            0
        )

        driver.execute(
            null,
            """
            CREATE TABLE IF NOT EXISTS live_tv_epg_cache (
                channel_key TEXT NOT NULL,
                start_sec INTEGER NOT NULL,
                stop_sec INTEGER NOT NULL,
                payload_json TEXT NOT NULL,
                PRIMARY KEY (channel_key, start_sec, stop_sec)
            );
            """.trimIndent(),
            0
        )

        driver.execute(
            null,
            """
            CREATE TABLE IF NOT EXISTS live_tv_channel_prefs (
                profile_id TEXT NOT NULL,
                channel_key TEXT NOT NULL,
                is_favorite INTEGER NOT NULL DEFAULT 0,
                favorite_order INTEGER NOT NULL DEFAULT 0,
                is_hidden INTEGER NOT NULL DEFAULT 0,
                last_watched_at_ms INTEGER NOT NULL DEFAULT 0,
                epg_override_id TEXT,
                epg_shift_minutes INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (profile_id, channel_key)
            );
            """.trimIndent(),
            0
        )

        driver.execute(
            null,
            """
            CREATE TABLE IF NOT EXISTS live_tv_group_prefs (
                profile_id TEXT NOT NULL,
                group_name TEXT NOT NULL,
                is_hidden INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (profile_id, group_name)
            );
            """.trimIndent(),
            0
        )

        driver.execute(
            null,
            "CREATE INDEX IF NOT EXISTS idx_watched_profile_updated ON watched_items (profile_id, updated_at_ms DESC);",
            0
        )
        driver.execute(
            null,
            "CREATE INDEX IF NOT EXISTS idx_sync_queue_profile_created ON sync_queue (profile_id, created_at_ms ASC);",
            0
        )
        driver.execute(
            null,
            "CREATE INDEX IF NOT EXISTS idx_metadata_cache_expires ON metadata_cache (expires_at_ms);",
            0
        )
        driver.execute(
            null,
            "CREATE INDEX IF NOT EXISTS idx_watchlist_profile_added ON watchlist_items (profile_id, added_at_ms DESC);",
            0
        )
        driver.execute(
            null,
            "CREATE INDEX IF NOT EXISTS idx_media_list_items_list ON media_list_items (profile_id, list_id, added_at_ms DESC);",
            0
        )
        driver.execute(
            null,
            "CREATE INDEX IF NOT EXISTS idx_offline_profile_updated ON offline_downloads (profile_id, updated_at_ms DESC);",
            0
        )
        driver.execute(
            null,
            "CREATE INDEX IF NOT EXISTS idx_sync_tombstones_deleted ON sync_tombstones (deleted_at_ms);",
            0
        )
        driver.execute(
            null,
            "CREATE INDEX IF NOT EXISTS idx_live_channels_sort ON live_tv_channels_cache (sort_order ASC);",
            0
        )
        driver.execute(
            null,
            "CREATE INDEX IF NOT EXISTS idx_live_epg_channel_stop ON live_tv_epg_cache (channel_key, stop_sec);",
            0
        )
        driver.execute(
            null,
            "CREATE INDEX IF NOT EXISTS idx_live_prefs_profile_recent ON live_tv_channel_prefs (profile_id, last_watched_at_ms DESC);",
            0
        )

        return QueryResult.Unit
    }

    fun ensureUserProfilesV5Columns(driver: SqlDriver) {
        val alterStatements = listOf(
            "ALTER TABLE user_profiles ADD COLUMN avatar_color_hex TEXT;",
            "ALTER TABLE user_profiles ADD COLUMN avatar_icon TEXT NOT NULL DEFAULT 'MONOGRAM';",
            "ALTER TABLE user_profiles ADD COLUMN pin_hash TEXT;",
            "ALTER TABLE user_profiles ADD COLUMN pin_salt TEXT;",
            "ALTER TABLE user_profiles ADD COLUMN kids_max_age INTEGER NOT NULL DEFAULT 12;",
            "ALTER TABLE user_profiles ADD COLUMN preferred_language TEXT;",
            "ALTER TABLE user_profiles ADD COLUMN preferred_audio_lang TEXT;",
            "ALTER TABLE user_profiles ADD COLUMN preferred_subtitle_lang TEXT;",
            "ALTER TABLE user_profiles ADD COLUMN stream_lang_profile TEXT;",
            "ALTER TABLE user_profiles ADD COLUMN sort_order INTEGER NOT NULL DEFAULT 0;",
            "ALTER TABLE user_profiles ADD COLUMN updated_at_ms INTEGER NOT NULL DEFAULT 0;",
            "ALTER TABLE user_profiles ADD COLUMN last_used_at_ms INTEGER NOT NULL DEFAULT 0;"
        )
        alterStatements.forEach { sql ->
            runCatching { driver.execute(null, sql, 0) }
        }
        runCatching {
            driver.execute(
                null,
                "UPDATE user_profiles SET updated_at_ms = created_at_ms WHERE updated_at_ms = 0;",
                0
            )
        }
    }

    fun ensureWatchedItemsV6Columns(driver: SqlDriver) {
        runCatching {
            driver.execute(null, "ALTER TABLE watched_items ADD COLUMN backdrop_path TEXT;", 0)
        }
    }

    override fun migrate(
        driver: SqlDriver,
        oldVersion: Long,
        newVersion: Long,
        vararg callbacks: app.cash.sqldelight.db.AfterVersion
    ): QueryResult.Value<Unit> {
        create(driver)
        if (oldVersion < 5L) {
            ensureUserProfilesV5Columns(driver)
        }
        if (oldVersion < 6L) {
            ensureWatchedItemsV6Columns(driver)
        }
        return QueryResult.Unit
    }
}

/**
 * Multiplatform SQLite repository managing user profiles, per-profile playback progress,
 * offline Trakt sync queues, Up Next calculations, Watchlist, custom Collections,
 * Offline download packages, and local metadata TTL cache.
 */
class KelpStorageRepository(
    private val driver: SqlDriver,
    private val json: Json = StremioAddonClient.DefaultStremioJson
) {
    private val dbLock = Any()

    /**
     * Optional hook invoked whenever syncable user data changes locally (profiles, watched progress,
     * collections, or installed addons). Suppressed during periodic playback ticks and remote sync apply.
     */
    var onSyncableDataMutated: (() -> Unit)? = null
    private var suppressSyncMutationHook: Boolean = false

    private fun notifySyncMutation() {
        if (!suppressSyncMutationHook) {
            onSyncableDataMutated?.invoke()
        }
    }

    private val _profiles = MutableStateFlow<List<AppProfile>>(emptyList())
    val profiles: StateFlow<List<AppProfile>> = _profiles.asStateFlow()

    private val _activeProfile = MutableStateFlow(
        AppProfile(
            id = DEFAULT_PROFILE_ID,
            name = page.kelp.core.i18n.KelpI18n.current.profileMainDefault,
            createdAtEpochMs = currentTimeMillis()
        )
    )
    val activeProfile: StateFlow<AppProfile> = _activeProfile.asStateFlow()

    private val _watchedItems = MutableStateFlow<List<WatchedItem>>(emptyList())
    val watchedItems: StateFlow<List<WatchedItem>> = _watchedItems.asStateFlow()

    private val _upNextItems = MutableStateFlow<List<UpNextItem>>(emptyList())
    val upNextItems: StateFlow<List<UpNextItem>> = _upNextItems.asStateFlow()

    private val _watchlistItems = MutableStateFlow<List<MediaSummary>>(emptyList())
    val watchlistItems: StateFlow<List<MediaSummary>> = _watchlistItems.asStateFlow()

    private val _mediaLists = MutableStateFlow<List<MediaList>>(emptyList())
    val mediaLists: StateFlow<List<MediaList>> = _mediaLists.asStateFlow()

    private val _mediaListItemsByListId = MutableStateFlow<Map<String, List<MediaSummary>>>(emptyMap())
    val mediaListItemsByListId: StateFlow<Map<String, List<MediaSummary>>> = _mediaListItemsByListId.asStateFlow()

    private val _offlineDownloads = MutableStateFlow<List<OfflineDownloadItem>>(emptyList())
    val offlineDownloads: StateFlow<List<OfflineDownloadItem>> = _offlineDownloads.asStateFlow()

    private val _liveTvChannelPrefs = MutableStateFlow<Map<String, LiveChannelPreference>>(emptyMap())
    val liveTvChannelPrefs: StateFlow<Map<String, LiveChannelPreference>> = _liveTvChannelPrefs.asStateFlow()

    private val _hiddenLiveTvGroups = MutableStateFlow<Set<String>>(emptySet())
    val hiddenLiveTvGroups: StateFlow<Set<String>> = _hiddenLiveTvGroups.asStateFlow()

    private val seriesProgressCatalog = mutableMapOf<Int, SeriesProgressInfo>()

    init {
        synchronized(dbLock) {
            KelpDatabaseSchema.create(driver)
            KelpDatabaseSchema.ensureUserProfilesV5Columns(driver)
            KelpDatabaseSchema.ensureWatchedItemsV6Columns(driver)
            purgeExpiredMetadataCacheLocked()
            ensureDefaultProfileLocked()
            reloadProfileStateLocked()
        }
    }

    fun purgeExpiredMetadataCache() = synchronized(dbLock) {
        purgeExpiredMetadataCacheLocked()
    }

    private fun purgeExpiredMetadataCacheLocked() {
        val now = currentTimeMillis()
        runCatching {
            driver.execute(null, "DELETE FROM metadata_cache WHERE expires_at_ms <= ?;", 1) {
                bindLong(0, now)
            }
        }
    }

    private fun ensureDefaultProfileLocked() {
        val loaded = loadAllProfilesLocked()
        if (loaded.isEmpty()) {
            val now = currentTimeMillis()
            val defaultProfile = AppProfile(
                id = DEFAULT_PROFILE_ID,
                name = page.kelp.core.i18n.KelpI18n.current.profileMainDefault,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
                lastUsedAtEpochMs = now
            )
            saveProfileLocked(defaultProfile)
        }
        val currentProfiles = loadAllProfilesLocked()
        _profiles.value = currentProfiles
        val rememberedId = getCachedMetadataLocked(LAST_ACTIVE_PROFILE_CACHE_KEY)
        _activeProfile.value = currentProfiles.firstOrNull { it.id == rememberedId }
            ?: currentProfiles.first()
    }

    fun selectProfile(profileId: String): Unit = synchronized(dbLock) {
        val target = _profiles.value.firstOrNull { it.id == profileId } ?: return
        val now = currentTimeMillis()
        val updated = target.copy(lastUsedAtEpochMs = now)
        runCatching {
            driver.execute(null, "UPDATE user_profiles SET last_used_at_ms = ? WHERE id = ?;", 2) {
                bindLong(0, now)
                bindString(1, profileId)
            }
        }
        putCachedMetadataLocked(LAST_ACTIVE_PROFILE_CACHE_KEY, profileId, ttlMillis = 3650L * 24 * 3600 * 1000)
        _profiles.value = loadAllProfilesLocked()
        _activeProfile.value = _profiles.value.firstOrNull { it.id == profileId } ?: updated
        reloadProfileStateLocked()
    }

    fun saveProfile(profile: AppProfile) {
        synchronized(dbLock) {
            val now = currentTimeMillis()
            val normalized = profile.copy(
                updatedAtEpochMs = maxOf(profile.updatedAtEpochMs, now)
            )
            saveProfileLocked(normalized)
            clearTombstoneLocked(SyncEntityType.PROFILE, "", normalized.id)
        }
        notifySyncMutation()
    }

    private fun saveProfileLocked(profile: AppProfile) {
        driver.execute(
            null,
            """
            INSERT OR REPLACE INTO user_profiles (
                id, name, avatar_url, is_kids, created_at_ms,
                trakt_access_token, trakt_refresh_token, trakt_username,
                avatar_color_hex, avatar_icon, pin_hash, pin_salt, kids_max_age,
                preferred_language, preferred_audio_lang, preferred_subtitle_lang,
                stream_lang_profile, sort_order, updated_at_ms, last_used_at_ms
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?);
            """.trimIndent(),
            20
        ) {
            bindString(0, profile.id)
            bindString(1, profile.name)
            bindString(2, profile.avatarUrl)
            bindLong(3, if (profile.isKids) 1L else 0L)
            bindLong(4, profile.createdAtEpochMs)
            bindString(5, profile.traktAccessToken)
            bindString(6, profile.traktRefreshToken)
            bindString(7, profile.traktUsername)
            bindString(8, profile.avatarColorHex)
            bindString(9, profile.avatarIcon.ifBlank { PROFILE_ICON_MONOGRAM })
            bindString(10, profile.pinHash)
            bindString(11, profile.pinSalt)
            bindLong(12, profile.effectiveKidsMaxAgeRating.toLong())
            bindString(13, profile.preferredLanguage)
            bindString(14, profile.preferredAudioLanguage)
            bindString(15, profile.preferredSubtitleLanguage)
            bindString(16, profile.streamPreferredLanguageProfile)
            bindLong(17, profile.sortOrder.toLong())
            bindLong(18, if (profile.updatedAtEpochMs > 0L) profile.updatedAtEpochMs else profile.createdAtEpochMs)
            bindLong(19, profile.lastUsedAtEpochMs)
        }
        _profiles.value = loadAllProfilesLocked()
        if (_activeProfile.value.id == profile.id) {
            _activeProfile.value = _profiles.value.firstOrNull { it.id == profile.id } ?: profile
        }
    }

    fun deleteProfile(profileId: String): Boolean {
        var mutated = false
        synchronized(dbLock) {
            if (profileId == DEFAULT_PROFILE_ID) return false
            val existing = loadAllProfilesLocked()
            if (existing.size <= 1 || existing.none { it.id == profileId }) return false
            driver.execute(null, "DELETE FROM user_profiles WHERE id = ?;", 1) {
                bindString(0, profileId)
            }
            driver.execute(null, "DELETE FROM watched_items WHERE profile_id = ?;", 1) {
                bindString(0, profileId)
            }
            driver.execute(null, "DELETE FROM sync_queue WHERE profile_id = ?;", 1) {
                bindString(0, profileId)
            }
            driver.execute(null, "DELETE FROM installed_addons WHERE profile_id = ?;", 1) {
                bindString(0, profileId)
            }
            driver.execute(null, "DELETE FROM watchlist_items WHERE profile_id = ?;", 1) {
                bindString(0, profileId)
            }
            driver.execute(null, "DELETE FROM media_lists WHERE profile_id = ?;", 1) {
                bindString(0, profileId)
            }
            driver.execute(null, "DELETE FROM media_list_items WHERE profile_id = ?;", 1) {
                bindString(0, profileId)
            }
            driver.execute(null, "DELETE FROM offline_downloads WHERE profile_id = ?;", 1) {
                bindString(0, profileId)
            }
            driver.execute(null, "DELETE FROM live_tv_channel_prefs WHERE profile_id = ?;", 1) {
                bindString(0, profileId)
            }
            driver.execute(null, "DELETE FROM live_tv_group_prefs WHERE profile_id = ?;", 1) {
                bindString(0, profileId)
            }
            deleteCachedMetadataLocked("kelp_hidden_upnext_$profileId")
            deleteCachedMetadataLocked("kelp_search_history_$profileId")
            recordTombstoneLocked(SyncEntityType.PROFILE, "", profileId, currentTimeMillis())
            _profiles.value = loadAllProfilesLocked()
            if (getCachedMetadataLocked(LAST_ACTIVE_PROFILE_CACHE_KEY) == profileId) {
                val fallbackId = _profiles.value.firstOrNull()?.id ?: DEFAULT_PROFILE_ID
                putCachedMetadataLocked(LAST_ACTIVE_PROFILE_CACHE_KEY, fallbackId, ttlMillis = 3650L * 24 * 3600 * 1000)
            }
            if (_activeProfile.value.id == profileId) {
                _activeProfile.value = _profiles.value.first()
                putCachedMetadataLocked(LAST_ACTIVE_PROFILE_CACHE_KEY, _activeProfile.value.id, ttlMillis = 3650L * 24 * 3600 * 1000)
                reloadProfileStateLocked()
            }
            mutated = true
        }
        if (mutated) notifySyncMutation()
        return mutated
    }

    /**
     * Copies remote/network add-ons (excluding device-local `LOCAL_DISK`) from [sourceProfileId]
     * into [targetProfileId]. Returns the number of add-ons copied.
     */
    fun copyAddonsBetweenProfiles(
        sourceProfileId: String,
        targetProfileId: String,
        overwriteExisting: Boolean = false
    ): Int {
        if (sourceProfileId == targetProfileId) return 0
        var copied = 0
        synchronized(dbLock) {
            val sourceAddons = loadInstalledAddonsForProfileLocked(sourceProfileId)
                .filter { it.manifest.protocolType != AddonProtocolType.LOCAL_DISK && it.manifest.id != "local_disk" }
            if (sourceAddons.isEmpty()) return 0
            val existingTargetIds = loadInstalledAddonsForProfileLocked(targetProfileId)
                .map { it.manifest.id }
                .toSet()
            sourceAddons.forEach { entry ->
                if (overwriteExisting || entry.manifest.id !in existingTargetIds) {
                    saveInstalledAddonForProfileLocked(targetProfileId, entry)
                    clearTombstoneLocked(SyncEntityType.ADDON, targetProfileId, entry.manifest.id)
                    copied++
                }
            }
        }
        if (copied > 0) notifySyncMutation()
        return copied
    }

    /**
     * Loads lightweight per-profile usage statistics (in-progress, watched, collections, add-ons, offline storage).
     */
    fun loadProfileStatsMap(): Map<String, ProfileStatsSummary> = synchronized(dbLock) {
        val allProfiles = loadAllProfilesLocked()
        allProfiles.associate { profile ->
            val pid = profile.id
            var inProgress = 0
            var watched = 0
            driver.executeQuery(
                null,
                "SELECT status, COUNT(*) FROM watched_items WHERE profile_id = ? GROUP BY status;",
                mapper = { cursor ->
                    while (cursor.next().value) {
                        val st = cursor.getString(0).orEmpty()
                        val cnt = (cursor.getLong(1) ?: 0L).toInt()
                        if (st == WatchedStatus.WATCHED.name) watched += cnt
                        else if (st == WatchedStatus.IN_PROGRESS.name) inProgress += cnt
                    }
                    QueryResult.Unit
                },
                parameters = 1
            ) { bindString(0, pid) }

            val collections = countRowsForProfileLocked("media_lists", pid)
            val savedItems = countRowsForProfileLocked("media_list_items", pid)
            val addons = loadInstalledAddonsForProfileLocked(pid)
                .count { it.manifest.id != "local_disk" && it.manifest.protocolType != AddonProtocolType.LOCAL_DISK }
            val offlineItems = loadOfflineDownloadsForProfileLocked(pid)
            val offlineCompleted = offlineItems.filter { it.isCompleted }
            val offlineBytes = offlineItems.sumOf { maxOf(it.downloadedBytes, it.totalBytes) }

            pid to ProfileStatsSummary(
                profileId = pid,
                inProgressCount = inProgress,
                watchedCount = watched,
                collectionCount = collections,
                savedItemsCount = savedItems,
                addonCount = addons,
                offlineCount = offlineCompleted.size,
                offlineBytes = offlineBytes
            )
        }
    }

    private fun countRowsForProfileLocked(tableName: String, profileId: String): Int {
        var count = 0
        runCatching {
            driver.executeQuery(
                null,
                "SELECT COUNT(*) FROM $tableName WHERE profile_id = ?;",
                mapper = { cursor ->
                    if (cursor.next().value) count = (cursor.getLong(0) ?: 0L).toInt()
                    QueryResult.Unit
                },
                parameters = 1
            ) { bindString(0, profileId) }
        }
        return count
    }

    fun loadOfflineDownloadsForProfile(profileId: String): List<OfflineDownloadItem> = synchronized(dbLock) {
        loadOfflineDownloadsForProfileLocked(profileId)
    }

    private fun loadOfflineDownloadsForProfileLocked(profileId: String): List<OfflineDownloadItem> {
        val list = mutableListOf<OfflineDownloadItem>()
        driver.executeQuery(
            null,
            "SELECT payload_json FROM offline_downloads WHERE profile_id = ? ORDER BY updated_at_ms DESC;",
            mapper = { cursor ->
                while (cursor.next().value) {
                    val raw = cursor.getString(0).orEmpty()
                    runCatching {
                        json.decodeFromString(OfflineDownloadItem.serializer(), raw)
                    }.getOrNull()?.let { list.add(it) }
                }
                QueryResult.Unit
            },
            parameters = 1
        ) {
            bindString(0, profileId)
        }
        return list
    }

    fun clearAllDataForProfile(profileId: String) {
        synchronized(dbLock) {
            val now = currentTimeMillis()
            loadWatchedItemsForProfileLocked(profileId).forEach {
                recordTombstoneLocked(SyncEntityType.WATCHED, profileId, it.id, now)
            }
            loadMediaListsForProfileLocked(profileId).forEach { list ->
                if (list.id != FAVORITES_LIST_ID) {
                    recordTombstoneLocked(SyncEntityType.COLLECTION, profileId, list.id, now)
                }
            }
            loadMediaListItemsWithTimestampLocked(profileId).forEach { item ->
                recordTombstoneLocked(SyncEntityType.COLLECTION_ITEM, profileId, "${item.listId}:${item.summary.id}", now)
            }
            driver.execute(null, "DELETE FROM watched_items WHERE profile_id = ?;", 1) { bindString(0, profileId) }
            driver.execute(null, "DELETE FROM sync_queue WHERE profile_id = ?;", 1) { bindString(0, profileId) }
            driver.execute(null, "DELETE FROM watchlist_items WHERE profile_id = ?;", 1) { bindString(0, profileId) }
            driver.execute(null, "DELETE FROM media_list_items WHERE profile_id = ?;", 1) { bindString(0, profileId) }
            driver.execute(null, "DELETE FROM media_lists WHERE profile_id = ? AND id != ?;", 2) {
                bindString(0, profileId)
                bindString(1, FAVORITES_LIST_ID)
            }
            driver.execute(null, "DELETE FROM offline_downloads WHERE profile_id = ?;", 1) { bindString(0, profileId) }
            driver.execute(null, "DELETE FROM live_tv_channel_prefs WHERE profile_id = ?;", 1) { bindString(0, profileId) }
            driver.execute(null, "DELETE FROM live_tv_group_prefs WHERE profile_id = ?;", 1) { bindString(0, profileId) }
            saveHiddenUpNextKeysLocked(profileId, emptySet())
            deleteCachedMetadataLocked("kelp_search_history_$profileId")
            if (_activeProfile.value.id == profileId) {
                reloadProfileStateLocked()
            }
        }
        notifySyncMutation()
    }

    private fun loadAllProfilesLocked(): List<AppProfile> {
        val list = mutableListOf<AppProfile>()
        driver.executeQuery(
            null,
            """
            SELECT id, name, avatar_url, is_kids, created_at_ms,
                   trakt_access_token, trakt_refresh_token, trakt_username,
                   avatar_color_hex, avatar_icon, pin_hash, pin_salt, kids_max_age,
                   preferred_language, preferred_audio_lang, preferred_subtitle_lang,
                   stream_lang_profile, sort_order, updated_at_ms, last_used_at_ms
            FROM user_profiles
            ORDER BY sort_order ASC, created_at_ms ASC;
            """.trimIndent(),
            mapper = { cursor: SqlCursor ->
                while (cursor.next().value) {
                    val created = cursor.getLong(4) ?: 0L
                    val updated = cursor.getLong(18)?.takeIf { it > 0L } ?: created
                    list.add(
                        AppProfile(
                            id = cursor.getString(0) ?: DEFAULT_PROFILE_ID,
                            name = cursor.getString(1) ?: page.kelp.core.i18n.KelpI18n.current.profileTitle,
                            avatarUrl = cursor.getString(2),
                            isKids = (cursor.getLong(3) ?: 0L) != 0L,
                            createdAtEpochMs = created,
                            traktAccessToken = cursor.getString(5),
                            traktRefreshToken = cursor.getString(6),
                            traktUsername = cursor.getString(7),
                            avatarColorHex = cursor.getString(8)?.takeIf { it.isNotBlank() },
                            avatarIcon = cursor.getString(9)?.takeIf { it.isNotBlank() } ?: PROFILE_ICON_MONOGRAM,
                            pinHash = cursor.getString(10)?.takeIf { it.isNotBlank() },
                            pinSalt = cursor.getString(11)?.takeIf { it.isNotBlank() },
                            kidsMaxAgeRating = (cursor.getLong(12) ?: 12L).toInt(),
                            preferredLanguage = cursor.getString(13)?.takeIf { it.isNotBlank() },
                            preferredAudioLanguage = cursor.getString(14)?.takeIf { it.isNotBlank() },
                            preferredSubtitleLanguage = cursor.getString(15)?.takeIf { it.isNotBlank() },
                            streamPreferredLanguageProfile = cursor.getString(16)?.takeIf { it.isNotBlank() },
                            sortOrder = (cursor.getLong(17) ?: 0L).toInt(),
                            updatedAtEpochMs = updated,
                            lastUsedAtEpochMs = cursor.getLong(19) ?: 0L
                        )
                    )
                }
                QueryResult.Unit
            },
            parameters = 0
        )
        return list
    }

    /**
     * Records or updates playback progress for a movie or episode under the active profile.
     * Automatically marks items as WATCHED once they cross [CompletionThresholds] (92% movie, 95% episode)
     * and enqueues debounced Trakt sync operations.
     */
    fun updatePlaybackProgress(
        type: WatchedType,
        tmdbId: Int,
        title: String,
        positionSeconds: Int,
        durationSeconds: Int,
        posterPath: String? = null,
        backdropPath: String? = null,
        showTmdbId: Int? = null,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
        showTitle: String? = null,
        externalSync: Boolean = false,
        periodicSave: Boolean = false
    ): WatchedItem? = synchronized(dbLock) {
        if (durationSeconds <= 0 || positionSeconds < 0) return null
        val progress = (positionSeconds.toDouble() / durationSeconds.toDouble()).coerceIn(0.0, 1.0)
        if (positionSeconds < 5 && progress < CompletionThresholds.MIN_PROGRESS_THRESHOLD && !externalSync) return null

        val profileId = _activeProfile.value.id
        val itemId = if (type == WatchedType.MOVIE) {
            WatchedItem.movieId(tmdbId)
        } else {
            WatchedItem.episodeId(showTmdbId ?: tmdbId, seasonNumber ?: 1, episodeNumber ?: 1)
        }

        val existing = getWatchedItem(itemId)
        val now = currentTimeMillis()
        val isCompleted = CompletionThresholds.isCompleted(type, progress)
        val status = if (isCompleted) {
            WatchedStatus.WATCHED
        } else {
            WatchedStatus.IN_PROGRESS
        }
        val cleanPoster = posterPath?.takeIf { it.isNotBlank() } ?: existing?.posterPath
        val cleanBackdrop = backdropPath?.takeIf { it.isNotBlank() && it != cleanPoster }
            ?: existing?.backdropPath?.takeIf { it.isNotBlank() && it != cleanPoster }

        val item = WatchedItem(
            id = itemId,
            type = type,
            tmdbId = tmdbId,
            title = title,
            posterPath = cleanPoster,
            backdropPath = cleanBackdrop,
            createdAtEpochMs = existing?.createdAtEpochMs ?: now,
            updatedAtEpochMs = now,
            status = status,
            progress = if (isCompleted) 1.0 else progress,
            durationSeconds = durationSeconds,
            watchedDurationSeconds = positionSeconds,
            syncedToTrakt = externalSync,
            traktIdsJson = existing?.traktIdsJson,
            showTmdbId = showTmdbId,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            showTitle = showTitle ?: existing?.showTitle
        )

        upsertWatchedItemLocked(profileId, item)
        clearTombstoneLocked(SyncEntityType.WATCHED, profileId, item.id)

        // If the title was previously dismissed from Continue Watching, unhide it when watched again
        val hiddenKey = upNextHiddenKey(type, if (type == WatchedType.EPISODE) (showTmdbId ?: tmdbId) else tmdbId)
        unhideUpNextKeyLocked(profileId, hiddenKey)

        // During 10s periodic ticks while playing, avoid full SQLite table scan, sync_queue JSON churn,
        // and background Home/Player recompositions unless the item is new or just transitioned to WATCHED.
        if (periodicSave && existing != null && existing.status == status) {
            val currentList = _watchedItems.value
            val idx = currentList.indexOfFirst { it.id == itemId }
            if (idx >= 0) {
                val mutable = currentList.toMutableList()
                mutable[idx] = item
                _watchedItems.value = mutable
            }
            return item
        }

        if (!externalSync) {
            val op = if (isCompleted) SyncOperation.WATCHED else SyncOperation.PROGRESS
            enqueueSyncOperationLocked(
                profileId = profileId,
                watchedItemId = item.id,
                operation = op,
                payloadJson = json.encodeToString(WatchedItem.serializer(), item)
            )
        }

        reloadWatchedStateLocked(profileId)
        if (!periodicSave && !externalSync) {
            notifySyncMutation()
        }
        return item
    }

    fun getResumePositionSeconds(itemId: String): Int {
        val item = getWatchedItem(itemId) ?: return 0
        return if (item.isResumable) item.watchedDurationSeconds ?: 0 else 0
    }

    fun getWatchedItem(itemId: String): WatchedItem? =
        _watchedItems.value.firstOrNull { it.id == itemId }

    fun removeWatchedItem(itemId: String) {
        synchronized(dbLock) {
            val profileId = _activeProfile.value.id
            driver.execute(null, "DELETE FROM watched_items WHERE profile_id = ? AND id = ?;", 2) {
                bindString(0, profileId)
                bindString(1, itemId)
            }
            driver.execute(null, "DELETE FROM sync_queue WHERE profile_id = ? AND watched_item_id = ?;", 2) {
                bindString(0, profileId)
                bindString(1, itemId)
            }
            recordTombstoneLocked(SyncEntityType.WATCHED, profileId, itemId, currentTimeMillis())
            reloadWatchedStateLocked(profileId)
        }
        notifySyncMutation()
    }

    fun removeShowWatchedHistory(showTmdbId: Int) {
        synchronized(dbLock) {
            val profileId = _activeProfile.value.id
            val now = currentTimeMillis()
            val removedIds = _watchedItems.value
                .filter { it.type == WatchedType.EPISODE && (it.showTmdbId == showTmdbId || it.tmdbId == showTmdbId) }
                .map { it.id }
            driver.execute(
                null,
                "DELETE FROM watched_items WHERE profile_id = ? AND type = 'EPISODE' AND (show_tmdb_id = ? OR tmdb_id = ?);",
                3
            ) {
                bindString(0, profileId)
                bindLong(1, showTmdbId.toLong())
                bindLong(2, showTmdbId.toLong())
            }
            removedIds.forEach { recordTombstoneLocked(SyncEntityType.WATCHED, profileId, it, now) }
            reloadWatchedStateLocked(profileId)
        }
        notifySyncMutation()
    }

    fun dismissFromUpNext(type: WatchedType, tmdbId: Int) {
        synchronized(dbLock) {
            val profileId = _activeProfile.value.id
            val currentHidden = loadHiddenUpNextKeysLocked(profileId).toMutableSet()
            currentHidden.add(upNextHiddenKey(type, tmdbId))
            saveHiddenUpNextKeysLocked(profileId, currentHidden)
            _upNextItems.value = UpNextCalculator.computeUpNext(
                watchedItems = _watchedItems.value,
                hiddenKeys = currentHidden,
                seriesCatalogByShowId = seriesProgressCatalog.toMap()
            )
        }
        notifySyncMutation()
    }

    fun upsertSeriesProgressInfo(info: SeriesProgressInfo, persistToCache: Boolean = true) {
        synchronized(dbLock) {
            seriesProgressCatalog[info.tmdbId] = info
            if (persistToCache) {
                val encoded = runCatching {
                    json.encodeToString(SeriesProgressInfo.serializer(), info)
                }.getOrNull()
                if (encoded != null) {
                    putCachedMetadataLocked(
                        key = "series_progress_${info.tmdbId}",
                        payloadJson = encoded,
                        ttlMillis = 12L * 60L * 60L * 1000L
                    )
                }
            }
            val profileId = _activeProfile.value.id
            val hiddenKeys = loadHiddenUpNextKeysLocked(profileId)
            _upNextItems.value = UpNextCalculator.computeUpNext(
                watchedItems = _watchedItems.value,
                hiddenKeys = hiddenKeys,
                seriesCatalogByShowId = seriesProgressCatalog.toMap()
            )
        }
    }

    fun getCachedSeriesProgressInfo(showTmdbId: Int): SeriesProgressInfo? = synchronized(dbLock) {
        seriesProgressCatalog[showTmdbId]?.let { return@synchronized it }
        val raw = getCachedMetadataLocked("series_progress_$showTmdbId") ?: return@synchronized null
        val decoded = runCatching {
            json.decodeFromString(SeriesProgressInfo.serializer(), raw)
        }.getOrNull() ?: return@synchronized null
        seriesProgressCatalog[showTmdbId] = decoded
        decoded
    }

    fun updateWatchedItemArtwork(
        type: WatchedType,
        tmdbId: Int,
        posterPath: String?,
        backdropPath: String?
    ) {
        val cleanBackdrop = backdropPath?.takeIf { it.isNotBlank() && it != posterPath }
        val cleanPoster = posterPath?.takeIf { it.isNotBlank() }
        if (cleanBackdrop == null && cleanPoster == null) return
        synchronized(dbLock) {
            val profileId = _activeProfile.value.id
            val matching = _watchedItems.value.filter { item ->
                if (type == WatchedType.MOVIE) {
                    item.type == WatchedType.MOVIE && item.tmdbId == tmdbId
                } else {
                    item.type == WatchedType.EPISODE && (item.showTmdbId == tmdbId || item.tmdbId == tmdbId)
                }
            }
            var changed = false
            for (item in matching) {
                val nextPoster = cleanPoster ?: item.posterPath
                val nextBackdrop = cleanBackdrop?.takeIf { it != nextPoster } ?: item.backdropPath
                if (nextPoster != item.posterPath || nextBackdrop != item.backdropPath) {
                    upsertWatchedItemLocked(
                        profileId,
                        item.copy(posterPath = nextPoster, backdropPath = nextBackdrop)
                    )
                    changed = true
                }
            }
            if (changed) {
                reloadWatchedStateLocked(profileId)
            }
        }
    }

    fun updateCollectionItemArtwork(
        tmdbId: Int,
        type: MediaType,
        posterUrl: String?,
        backdropUrl: String?
    ) {
        val cleanBackdrop = backdropUrl?.takeIf { it.isNotBlank() && it != posterUrl }
        val cleanPoster = posterUrl?.takeIf { it.isNotBlank() }
        if (cleanBackdrop == null && cleanPoster == null) return
        synchronized(dbLock) {
            val profileId = _activeProfile.value.id
            var changed = false
            val updates = mutableListOf<Triple<String, String, String>>() // listId, mediaId, updatedSummaryJson
            driver.executeQuery(
                null,
                """
                SELECT list_id, media_id, summary_json
                FROM media_list_items
                WHERE profile_id = ? AND tmdb_id = ? AND media_type = ?;
                """.trimIndent(),
                mapper = { cursor ->
                    while (cursor.next().value) {
                        val listId = cursor.getString(0).orEmpty()
                        val mediaId = cursor.getString(1).orEmpty()
                        val raw = cursor.getString(2).orEmpty()
                        val summary = runCatching {
                            json.decodeFromString(MediaSummary.serializer(), raw)
                        }.getOrNull() ?: continue
                        val nextPoster = cleanPoster ?: summary.posterUrl
                        val nextBackdrop = cleanBackdrop?.takeIf { it != nextPoster } ?: summary.backdropUrl
                        if (nextPoster != summary.posterUrl || nextBackdrop != summary.backdropUrl) {
                            val updatedJson = json.encodeToString(
                                MediaSummary.serializer(),
                                summary.copy(posterUrl = nextPoster, backdropUrl = nextBackdrop)
                            )
                            updates.add(Triple(listId, mediaId, updatedJson))
                        }
                    }
                    QueryResult.Unit
                },
                parameters = 3
            ) {
                bindString(0, profileId)
                bindLong(1, tmdbId.toLong())
                bindString(2, type.name)
            }
            for ((listId, mediaId, updatedJson) in updates) {
                driver.execute(
                    null,
                    "UPDATE media_list_items SET summary_json = ? WHERE profile_id = ? AND list_id = ? AND media_id = ?;",
                    4
                ) {
                    bindString(0, updatedJson)
                    bindString(1, profileId)
                    bindString(2, listId)
                    bindString(3, mediaId)
                }
                changed = true
            }
            if (changed) {
                reloadCollectionsLocked(profileId)
            }
        }
    }

    fun markSeasonWatched(
        showTmdbId: Int,
        showTitle: String,
        posterPath: String?,
        seasonNumber: Int,
        episodes: List<TvEpisode>,
        backdropPath: String? = null
    ) {
        synchronized(dbLock) {
            val profileId = _activeProfile.value.id
            val now = currentTimeMillis()
            episodes.forEachIndexed { idx, ep ->
                val durSec = ((ep.runtime ?: 45) * 60).coerceAtLeast(600)
                val epId = WatchedItem.episodeId(showTmdbId, seasonNumber, ep.episodeNumber)
                val existing = getWatchedItem(epId)
                val cleanPoster = posterPath?.takeIf { it.isNotBlank() } ?: existing?.posterPath
                val cleanBackdrop = backdropPath?.takeIf { it.isNotBlank() && it != cleanPoster }
                    ?: existing?.backdropPath?.takeIf { it.isNotBlank() && it != cleanPoster }
                val item = WatchedItem(
                    id = epId,
                    type = WatchedType.EPISODE,
                    tmdbId = showTmdbId,
                    title = ep.name.ifBlank { showTitle },
                    posterPath = cleanPoster,
                    backdropPath = cleanBackdrop,
                    createdAtEpochMs = existing?.createdAtEpochMs ?: (now + idx),
                    updatedAtEpochMs = now + idx,
                    status = WatchedStatus.WATCHED,
                    progress = 1.0,
                    durationSeconds = durSec,
                    watchedDurationSeconds = durSec,
                    syncedToTrakt = false,
                    traktIdsJson = existing?.traktIdsJson,
                    showTmdbId = showTmdbId,
                    seasonNumber = seasonNumber,
                    episodeNumber = ep.episodeNumber,
                    showTitle = showTitle
                )
                upsertWatchedItemLocked(profileId, item)
                clearTombstoneLocked(SyncEntityType.WATCHED, profileId, epId)
            }
            unhideUpNextKeyLocked(profileId, upNextHiddenKey(WatchedType.EPISODE, showTmdbId))
            reloadWatchedStateLocked(profileId)
        }
        notifySyncMutation()
    }

    fun markSeasonUnwatched(showTmdbId: Int, seasonNumber: Int) {
        synchronized(dbLock) {
            val profileId = _activeProfile.value.id
            val now = currentTimeMillis()
            val removedIds = _watchedItems.value
                .filter {
                    it.type == WatchedType.EPISODE &&
                        (it.showTmdbId == showTmdbId || it.tmdbId == showTmdbId) &&
                        it.seasonNumber == seasonNumber
                }
                .map { it.id }
            driver.execute(
                null,
                "DELETE FROM watched_items WHERE profile_id = ? AND type = 'EPISODE' AND (show_tmdb_id = ? OR tmdb_id = ?) AND season_number = ?;",
                4
            ) {
                bindString(0, profileId)
                bindLong(1, showTmdbId.toLong())
                bindLong(2, showTmdbId.toLong())
                bindLong(3, seasonNumber.toLong())
            }
            removedIds.forEach { recordTombstoneLocked(SyncEntityType.WATCHED, profileId, it, now) }
            reloadWatchedStateLocked(profileId)
        }
        notifySyncMutation()
    }

    fun clearHistoryForActiveProfile() {
        synchronized(dbLock) {
            val profileId = _activeProfile.value.id
            val now = currentTimeMillis()
            _watchedItems.value.forEach { recordTombstoneLocked(SyncEntityType.WATCHED, profileId, it.id, now) }
            driver.execute(null, "DELETE FROM watched_items WHERE profile_id = ?;", 1) {
                bindString(0, profileId)
            }
            driver.execute(null, "DELETE FROM sync_queue WHERE profile_id = ?;", 1) {
                bindString(0, profileId)
            }
            saveHiddenUpNextKeysLocked(profileId, emptySet())
            reloadWatchedStateLocked(profileId)
        }
        notifySyncMutation()
    }

    // ==================== DEFAULT COLLECTION ALIASES (UNIFIED WITH COLLECTIONS) ====================

    fun toggleWatchlistItem(summary: MediaSummary): Boolean =
        toggleMediaInList(FAVORITES_LIST_ID, summary)

    fun addToWatchlist(summary: MediaSummary) {
        synchronized(dbLock) {
            val profileId = _activeProfile.value.id
            val now = currentTimeMillis()
            ensureDefaultFavoritesListLocked(profileId)
            insertMediaListItemLocked(profileId, FAVORITES_LIST_ID, summary, now)
            clearTombstoneLocked(SyncEntityType.COLLECTION_ITEM, profileId, "$FAVORITES_LIST_ID:${summary.id}")
            driver.execute(
                null,
                "UPDATE media_lists SET updated_at_ms = ? WHERE profile_id = ? AND id = ?;",
                3
            ) {
                bindLong(0, now)
                bindString(1, profileId)
                bindString(2, FAVORITES_LIST_ID)
            }
            reloadCollectionsLocked(profileId)
        }
        notifySyncMutation()
    }

    fun removeFromWatchlist(mediaId: String) {
        synchronized(dbLock) {
            val profileId = _activeProfile.value.id
            driver.execute(
                null,
                "DELETE FROM media_list_items WHERE profile_id = ? AND list_id = ? AND media_id = ?;",
                3
            ) {
                bindString(0, profileId)
                bindString(1, FAVORITES_LIST_ID)
                bindString(2, mediaId)
            }
            recordTombstoneLocked(SyncEntityType.COLLECTION_ITEM, profileId, "$FAVORITES_LIST_ID:$mediaId", currentTimeMillis())
            reloadCollectionsLocked(profileId)
        }
        notifySyncMutation()
    }

    fun clearWatchlistForActiveProfile() {
        synchronized(dbLock) {
            val profileId = _activeProfile.value.id
            val now = currentTimeMillis()
            _mediaListItemsByListId.value[FAVORITES_LIST_ID].orEmpty().forEach {
                recordTombstoneLocked(SyncEntityType.COLLECTION_ITEM, profileId, "$FAVORITES_LIST_ID:${it.id}", now)
            }
            driver.execute(
                null,
                "DELETE FROM media_list_items WHERE profile_id = ? AND list_id = ?;",
                2
            ) {
                bindString(0, profileId)
                bindString(1, FAVORITES_LIST_ID)
            }
            reloadCollectionsLocked(profileId)
        }
        notifySyncMutation()
    }

    // ==================== COLLECTIONS (SQLite) ====================

    fun createMediaList(name: String, description: String? = null): MediaList {
        val list = synchronized(dbLock) {
            val profileId = _activeProfile.value.id
            val now = currentTimeMillis()
            val created = MediaList(
                id = "list_${now}_${(name.hashCode() and 0x7FFF)}",
                name = name.trim().ifBlank { page.kelp.core.i18n.KelpI18n.current.collectionNew },
                description = description?.trim()?.takeIf { it.isNotBlank() },
                type = MediaListType.LOCAL,
                isPublic = false,
                updatedAtEpochMs = now
            )
            upsertMediaListLocked(profileId, created)
            reloadCollectionsLocked(profileId)
            created
        }
        notifySyncMutation()
        return list
    }

    fun renameMediaList(listId: String, newName: String, newDescription: String? = null) {
        var mutated = false
        synchronized(dbLock) {
            val trimmed = newName.trim()
            if (trimmed.isBlank()) return
            val profileId = _activeProfile.value.id
            val existing = _mediaLists.value.firstOrNull { it.id == listId } ?: return
            val updated = existing.copy(
                name = trimmed,
                description = newDescription?.trim()?.takeIf { it.isNotBlank() } ?: existing.description,
                updatedAtEpochMs = currentTimeMillis()
            )
            upsertMediaListLocked(profileId, updated)
            reloadCollectionsLocked(profileId)
            mutated = true
        }
        if (mutated) notifySyncMutation()
    }

    fun deleteMediaList(listId: String) {
        var mutated = false
        synchronized(dbLock) {
            if (listId == FAVORITES_LIST_ID) return
            val profileId = _activeProfile.value.id
            val now = currentTimeMillis()
            driver.execute(null, "DELETE FROM media_list_items WHERE profile_id = ? AND list_id = ?;", 2) {
                bindString(0, profileId)
                bindString(1, listId)
            }
            driver.execute(null, "DELETE FROM media_lists WHERE profile_id = ? AND id = ?;", 2) {
                bindString(0, profileId)
                bindString(1, listId)
            }
            recordTombstoneLocked(SyncEntityType.COLLECTION, profileId, listId, now)
            reloadCollectionsLocked(profileId)
            mutated = true
        }
        if (mutated) notifySyncMutation()
    }

    fun toggleMediaInList(listId: String, summary: MediaSummary): Boolean {
        val added = synchronized(dbLock) {
            val profileId = _activeProfile.value.id
            val existingItems = _mediaListItemsByListId.value[listId].orEmpty()
            val exists = existingItems.any { it.id == summary.id }
            val now = currentTimeMillis()
            if (exists) {
                driver.execute(
                    null,
                    "DELETE FROM media_list_items WHERE profile_id = ? AND list_id = ? AND media_id = ?;",
                    3
                ) {
                    bindString(0, profileId)
                    bindString(1, listId)
                    bindString(2, summary.id)
                }
                recordTombstoneLocked(SyncEntityType.COLLECTION_ITEM, profileId, "$listId:${summary.id}", now)
            } else {
                insertMediaListItemLocked(profileId, listId, summary, now)
                clearTombstoneLocked(SyncEntityType.COLLECTION_ITEM, profileId, "$listId:${summary.id}")
            }
            driver.execute(
                null,
                "UPDATE media_lists SET updated_at_ms = ? WHERE profile_id = ? AND id = ?;",
                3
            ) {
                bindLong(0, now)
                bindString(1, profileId)
                bindString(2, listId)
            }
            reloadCollectionsLocked(profileId)
            !exists
        }
        notifySyncMutation()
        return added
    }

    fun isMediaInList(listId: String, mediaId: String): Boolean =
        _mediaListItemsByListId.value[listId]?.any { it.id == mediaId } == true

    fun getListIdsContainingMedia(mediaId: String): Set<String> =
        _mediaListItemsByListId.value
            .filterValues { list -> list.any { it.id == mediaId } }
            .keys

    private fun upsertMediaListLocked(profileId: String, list: MediaList) {
        driver.execute(
            null,
            """
            INSERT OR REPLACE INTO media_lists (
                profile_id, id, name, description, list_type, is_public, updated_at_ms, trakt_slug
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?);
            """.trimIndent(),
            8
        ) {
            bindString(0, profileId)
            bindString(1, list.id)
            bindString(2, list.name)
            bindString(3, list.description)
            bindString(4, list.type.name)
            bindLong(5, if (list.isPublic) 1L else 0L)
            bindLong(6, list.updatedAtEpochMs)
            bindString(7, list.traktSlug)
        }
    }

    private fun insertMediaListItemLocked(profileId: String, listId: String, summary: MediaSummary, addedAtMs: Long) {
        driver.execute(
            null,
            """
            INSERT OR REPLACE INTO media_list_items (
                profile_id, list_id, media_id, tmdb_id, media_type, added_at_ms, summary_json
            ) VALUES (?, ?, ?, ?, ?, ?, ?);
            """.trimIndent(),
            7
        ) {
            bindString(0, profileId)
            bindString(1, listId)
            bindString(2, summary.id)
            bindLong(3, summary.tmdbId?.toLong())
            bindString(4, summary.type.name)
            bindLong(5, addedAtMs)
            bindString(6, json.encodeToString(MediaSummary.serializer(), summary))
        }
    }

    // ==================== OFFLINE DOWNLOADS (SQLite) ====================

    fun saveOfflineDownload(item: OfflineDownloadItem) = synchronized(dbLock) {
        val profileId = item.profileId.ifBlank { _activeProfile.value.id }
        val normalized = if (item.profileId == profileId) item else item.copy(profileId = profileId)
        driver.execute(
            null,
            """
            INSERT OR REPLACE INTO offline_downloads (
                profile_id, id, payload_json, updated_at_ms
            ) VALUES (?, ?, ?, ?);
            """.trimIndent(),
            4
        ) {
            bindString(0, profileId)
            bindString(1, normalized.id)
            bindString(2, json.encodeToString(OfflineDownloadItem.serializer(), normalized))
            bindLong(3, normalized.updatedAtEpochMs)
        }
        if (profileId == _activeProfile.value.id) {
            val current = _offlineDownloads.value.toMutableList()
            val idx = current.indexOfFirst { it.id == normalized.id }
            if (idx >= 0) {
                current[idx] = normalized
            } else {
                current.add(0, normalized)
            }
            _offlineDownloads.value = current.sortedByDescending { it.updatedAtEpochMs }
        }
    }

    fun deleteOfflineDownload(id: String) = synchronized(dbLock) {
        val profileId = _activeProfile.value.id
        driver.execute(
            null,
            "DELETE FROM offline_downloads WHERE profile_id = ? AND id = ?;",
            2
        ) {
            bindString(0, profileId)
            bindString(1, id)
        }
        _offlineDownloads.value = _offlineDownloads.value.filterNot { it.id == id }
    }

    fun clearOfflineDownloadsForActiveProfile() = synchronized(dbLock) {
        val profileId = _activeProfile.value.id
        driver.execute(null, "DELETE FROM offline_downloads WHERE profile_id = ?;", 1) {
            bindString(0, profileId)
        }
        _offlineDownloads.value = emptyList()
    }

    // ==================== LIBRARY BACKUP EXPORT / IMPORT ====================

    fun exportLibraryBackupJson(): String = synchronized(dbLock) {
        val profile = _activeProfile.value
        val lists = _mediaLists.value
        val listItems = _mediaListItemsByListId.value
        val bundle = LibraryBackupBundle(
            version = 1,
            exportedAtEpochMs = currentTimeMillis(),
            profileName = profile.name,
            watchlist = _watchlistItems.value,
            collections = lists.map { list ->
                LibraryCollectionBackup(
                    list = list,
                    items = listItems[list.id].orEmpty()
                )
            },
            watchedItems = _watchedItems.value
        )
        json.encodeToString(LibraryBackupBundle.serializer(), bundle)
    }

    fun importLibraryBackupJson(rawJson: String): LibraryImportSummary = synchronized(dbLock) {
        val bundle = json.decodeFromString(LibraryBackupBundle.serializer(), rawJson)
        val profileId = _activeProfile.value.id
        val baseNow = currentTimeMillis()

        var watchlistCount = 0
        bundle.watchlist.forEachIndexed { idx, summary ->
            insertMediaListItemLocked(profileId, FAVORITES_LIST_ID, summary, baseNow - idx)
            watchlistCount++
        }

        var collectionsCount = 0
        bundle.collections.forEach { col ->
            upsertMediaListLocked(profileId, col.list)
            col.items.forEachIndexed { idx, summary ->
                insertMediaListItemLocked(profileId, col.list.id, summary, baseNow - idx)
            }
            collectionsCount++
        }

        var watchedCount = 0
        bundle.watchedItems.forEach { item ->
            val existing = getWatchedItem(item.id)
            if (existing == null || item.updatedAtEpochMs >= existing.updatedAtEpochMs) {
                upsertWatchedItemLocked(profileId, item)
        clearTombstoneLocked(SyncEntityType.WATCHED, profileId, item.id)
                watchedCount++
            }
        }

        reloadProfileStateLocked()
        LibraryImportSummary(
            watchlistImported = watchlistCount,
            collectionsImported = collectionsCount,
            watchedImported = watchedCount
        )
    }

    private fun upsertWatchedItemLocked(profileId: String, item: WatchedItem) {
        driver.execute(
            null,
            """
            INSERT OR REPLACE INTO watched_items (
                profile_id, id, type, tmdb_id, title, poster_path, backdrop_path,
                created_at_ms, updated_at_ms, status, progress,
                duration_sec, watched_duration_sec, synced_to_trakt,
                trakt_ids_json, show_tmdb_id, season_number, episode_number, show_title
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?);
            """.trimIndent(),
            19
        ) {
            bindString(0, profileId)
            bindString(1, item.id)
            bindString(2, item.type.name)
            bindLong(3, item.tmdbId.toLong())
            bindString(4, item.title)
            bindString(5, item.posterPath)
            bindString(6, item.backdropPath)
            bindLong(7, item.createdAtEpochMs)
            bindLong(8, item.updatedAtEpochMs)
            bindString(9, item.status.name)
            bindDouble(10, item.progress)
            bindLong(11, item.durationSeconds?.toLong())
            bindLong(12, item.watchedDurationSeconds?.toLong())
            bindLong(13, if (item.syncedToTrakt) 1L else 0L)
            bindString(14, item.traktIdsJson)
            bindLong(15, item.showTmdbId?.toLong())
            bindLong(16, item.seasonNumber?.toLong())
            bindLong(17, item.episodeNumber?.toLong())
            bindString(18, item.showTitle)
        }
    }

    private fun enqueueSyncOperationLocked(
        profileId: String,
        watchedItemId: String,
        operation: SyncOperation,
        payloadJson: String
    ) {
        if (operation == SyncOperation.WATCHED) {
            driver.execute(
                null,
                "DELETE FROM sync_queue WHERE profile_id = ? AND watched_item_id = ? AND operation = 'PROGRESS';",
                2
            ) {
                bindString(0, profileId)
                bindString(1, watchedItemId)
            }
        }
        val queueId = "${watchedItemId}_${operation.name}"
        driver.execute(
            null,
            """
            INSERT OR REPLACE INTO sync_queue (
                profile_id, id, watched_item_id, operation, payload_json, created_at_ms, retry_count
            ) VALUES (?, ?, ?, ?, ?, ?, 0);
            """.trimIndent(),
            6
        ) {
            bindString(0, profileId)
            bindString(1, queueId)
            bindString(2, watchedItemId)
            bindString(3, operation.name)
            bindString(4, payloadJson)
            bindLong(5, currentTimeMillis())
        }
    }

    fun getPendingSyncQueue(): List<SyncQueueItem> = synchronized(dbLock) {
        val profileId = _activeProfile.value.id
        val list = mutableListOf<SyncQueueItem>()
        driver.executeQuery(
            null,
            "SELECT id, watched_item_id, operation, payload_json, created_at_ms, retry_count FROM sync_queue WHERE profile_id = ? ORDER BY created_at_ms ASC;",
            mapper = { cursor ->
                while (cursor.next().value) {
                    val opStr = cursor.getString(2) ?: SyncOperation.PROGRESS.name
                    val op = runCatching { SyncOperation.valueOf(opStr) }.getOrDefault(SyncOperation.PROGRESS)
                    list.add(
                        SyncQueueItem(
                            id = cursor.getString(0).orEmpty(),
                            watchedItemId = cursor.getString(1).orEmpty(),
                            operation = op,
                            payloadJson = cursor.getString(3).orEmpty(),
                            createdAtEpochMs = cursor.getLong(4) ?: 0L,
                            retryCount = (cursor.getLong(5) ?: 0L).toInt()
                        )
                    )
                }
                QueryResult.Unit
            },
            parameters = 1
        ) {
            bindString(0, profileId)
        }
        list
    }

    fun putCachedMetadata(key: String, payloadJson: String, ttlMillis: Long) = synchronized(dbLock) {
        putCachedMetadataLocked(key, payloadJson, ttlMillis)
    }

    private fun putCachedMetadataLocked(key: String, payloadJson: String, ttlMillis: Long) {
        val expiresAt = currentTimeMillis() + ttlMillis
        driver.execute(
            null,
            "INSERT OR REPLACE INTO metadata_cache (cache_key, payload_json, expires_at_ms) VALUES (?, ?, ?);",
            3
        ) {
            bindString(0, key)
            bindString(1, payloadJson)
            bindLong(2, expiresAt)
        }
    }

    fun getCachedMetadata(key: String): String? = synchronized(dbLock) {
        getCachedMetadataLocked(key)
    }

    private fun getCachedMetadataLocked(key: String): String? {
        val now = currentTimeMillis()
        var result: String? = null
        driver.executeQuery(
            null,
            "SELECT payload_json, expires_at_ms FROM metadata_cache WHERE cache_key = ?;",
            mapper = { cursor ->
                if (cursor.next().value) {
                    val payload = cursor.getString(0)
                    val expires = cursor.getLong(1) ?: 0L
                    if (expires > now) {
                        result = payload
                    }
                }
                QueryResult.Unit
            },
            parameters = 1
        ) {
            bindString(0, key)
        }
        return result
    }

    private fun deleteCachedMetadataLocked(key: String) {
        driver.execute(null, "DELETE FROM metadata_cache WHERE cache_key = ?;", 1) {
            bindString(0, key)
        }
    }

    fun saveInstalledAddon(entry: InstalledAddonEntry) {
        synchronized(dbLock) {
            val profileId = _activeProfile.value.id
            saveInstalledAddonForProfileLocked(profileId, entry)
            clearTombstoneLocked(SyncEntityType.ADDON, profileId, entry.manifest.id)
        }
        notifySyncMutation()
    }

    private fun saveInstalledAddonForProfileLocked(profileId: String, entry: InstalledAddonEntry) {
        driver.execute(
            null,
            """
            INSERT OR REPLACE INTO installed_addons (
                profile_id, addon_id, manifest_json, enabled, priority, raw_config_json, credentials_json
            ) VALUES (?, ?, ?, ?, ?, ?, ?);
            """.trimIndent(),
            7
        ) {
            bindString(0, profileId)
            bindString(1, entry.manifest.id)
            bindString(2, json.encodeToString(InstalledAddonEntry.serializer(), entry))
            bindLong(3, if (entry.enabled) 1L else 0L)
            bindLong(4, entry.priority.toLong())
            bindString(5, entry.rawConfigJson)
            bindString(6, json.encodeToString(MapSerializer(String.serializer(), String.serializer()), entry.credentials))
        }
    }

    fun deleteInstalledAddon(addonId: String) {
        synchronized(dbLock) {
            val profileId = _activeProfile.value.id
            driver.execute(
                null,
                "DELETE FROM installed_addons WHERE profile_id = ? AND addon_id = ?;",
                2
            ) {
                bindString(0, profileId)
                bindString(1, addonId)
            }
            recordTombstoneLocked(SyncEntityType.ADDON, profileId, addonId, currentTimeMillis())
        }
        notifySyncMutation()
    }

    fun loadInstalledAddons(): List<InstalledAddonEntry> = synchronized(dbLock) {
        loadInstalledAddonsForProfileLocked(_activeProfile.value.id)
    }

    private fun loadInstalledAddonsForProfileLocked(profileId: String): List<InstalledAddonEntry> {
        val list = mutableListOf<InstalledAddonEntry>()
        driver.executeQuery(
            null,
            """
            SELECT manifest_json, enabled, priority, raw_config_json, credentials_json
            FROM installed_addons
            WHERE profile_id = ?
            ORDER BY priority DESC;
            """.trimIndent(),
            mapper = { cursor ->
                while (cursor.next().value) {
                    val rawJson = cursor.getString(0).orEmpty()
                    val enabled = (cursor.getLong(1) ?: 1L) != 0L
                    val priority = (cursor.getLong(2) ?: 100L).toInt()
                    val rawConfig = cursor.getString(3)
                    val credsJson = cursor.getString(4).orEmpty()
                    val creds = runCatching {
                        json.decodeFromString(MapSerializer(String.serializer(), String.serializer()), credsJson)
                    }.getOrDefault(emptyMap())

                    val parsedEntry = runCatching {
                        json.decodeFromString(InstalledAddonEntry.serializer(), rawJson)
                    }.getOrElse {
                        runCatching {
                            val manifest = json.decodeFromString(AddonManifest.serializer(), rawJson)
                            InstalledAddonEntry(
                                manifest = manifest,
                                enabled = enabled,
                                priority = priority,
                                rawConfigJson = rawConfig,
                                credentials = creds
                            )
                        }.getOrNull()
                    }
                    if (parsedEntry != null) {
                        list.add(
                            parsedEntry.copy(
                                enabled = enabled,
                                priority = priority,
                                rawConfigJson = rawConfig ?: parsedEntry.rawConfigJson,
                                credentials = if (creds.isNotEmpty()) creds else parsedEntry.credentials
                            )
                        )
                    }
                }
                QueryResult.Unit
            },
            parameters = 1
        ) {
            bindString(0, profileId)
        }
        return list
    }

    // ==================== MULTI-DEVICE SYNC STORAGE (v3) ====================

    fun recordSyncTombstone(entityType: String, profileId: String, entityKey: String, deletedAtMs: Long = currentTimeMillis()) =
        synchronized(dbLock) {
            recordTombstoneLocked(entityType, profileId, entityKey, deletedAtMs)
        }

    private fun recordTombstoneLocked(entityType: String, profileId: String, entityKey: String, deletedAtMs: Long) {
        driver.execute(
            null,
            "INSERT OR REPLACE INTO sync_tombstones (entity_type, profile_id, entity_key, deleted_at_ms) VALUES (?, ?, ?, ?);",
            4
        ) {
            bindString(0, entityType)
            bindString(1, profileId)
            bindString(2, entityKey)
            bindLong(3, deletedAtMs)
        }
    }

    private fun clearTombstoneLocked(entityType: String, profileId: String, entityKey: String) {
        driver.execute(
            null,
            "DELETE FROM sync_tombstones WHERE entity_type = ? AND profile_id = ? AND entity_key = ?;",
            3
        ) {
            bindString(0, entityType)
            bindString(1, profileId)
            bindString(2, entityKey)
        }
    }

    fun loadAllSyncTombstones(): List<SyncTombstone> = synchronized(dbLock) {
        loadAllSyncTombstonesLocked()
    }

    private fun loadAllSyncTombstonesLocked(): List<SyncTombstone> {
        val list = mutableListOf<SyncTombstone>()
        driver.executeQuery(
            null,
            "SELECT entity_type, profile_id, entity_key, deleted_at_ms FROM sync_tombstones;",
            mapper = { cursor ->
                while (cursor.next().value) {
                    list.add(
                        SyncTombstone(
                            entityType = cursor.getString(0).orEmpty(),
                            profileId = cursor.getString(1).orEmpty(),
                            entityKey = cursor.getString(2).orEmpty(),
                            deletedAtEpochMs = cursor.getLong(3) ?: 0L
                        )
                    )
                }
                QueryResult.Unit
            },
            parameters = 0
        )
        return list
    }

    fun loadSyncPeers(): List<SyncPeerInfo> = synchronized(dbLock) {
        // Purge any legacy synthetic bootstrap peer rows (`lan_*`) that should never be persisted
        runCatching {
            driver.execute(null, "DELETE FROM sync_peers WHERE device_id LIKE 'lan_%';", 0)
        }
        val list = mutableListOf<SyncPeerInfo>()
        driver.executeQuery(
            null,
            "SELECT device_id, name, platform, last_host, last_port, last_seen_ms, last_synced_ms FROM sync_peers ORDER BY last_seen_ms DESC;",
            mapper = { cursor ->
                while (cursor.next().value) {
                    val devId = cursor.getString(0).orEmpty()
                    if (devId.isBlank() || devId.startsWith("lan_")) continue
                    list.add(
                        SyncPeerInfo(
                            deviceId = devId,
                            name = cursor.getString(1).orEmpty(),
                            platform = SyncPlatformKind.fromWireName(cursor.getString(2)),
                            lastHost = cursor.getString(3),
                            lastPort = (cursor.getLong(4) ?: 0L).toInt(),
                            lastSeenEpochMs = cursor.getLong(5) ?: 0L,
                            lastSyncedEpochMs = cursor.getLong(6) ?: 0L,
                            isOnlineOnLan = false
                        )
                    )
                }
                QueryResult.Unit
            },
            parameters = 0
        )
        list
    }

    fun saveSyncPeer(peer: SyncPeerInfo) = synchronized(dbLock) {
        if (peer.deviceId.isBlank() || peer.deviceId.startsWith("lan_")) return@synchronized
        driver.execute(
            null,
            """
            INSERT OR REPLACE INTO sync_peers (
                device_id, name, platform, last_host, last_port, last_seen_ms, last_synced_ms
            ) VALUES (?, ?, ?, ?, ?, ?, ?);
            """.trimIndent(),
            7
        ) {
            bindString(0, peer.deviceId)
            bindString(1, peer.name)
            bindString(2, peer.platform.name)
            bindString(3, peer.lastHost)
            bindLong(4, peer.lastPort.toLong())
            bindLong(5, peer.lastSeenEpochMs)
            bindLong(6, peer.lastSyncedEpochMs)
        }
    }

    fun deleteSyncPeer(deviceId: String) = synchronized(dbLock) {
        driver.execute(null, "DELETE FROM sync_peers WHERE device_id = ?;", 1) {
            bindString(0, deviceId)
        }
        driver.execute(null, "DELETE FROM sync_remote_etags WHERE device_id = ?;", 1) {
            bindString(0, deviceId)
        }
    }

    fun clearSyncPeersAndEtags() = synchronized(dbLock) {
        driver.execute(null, "DELETE FROM sync_peers;", 0)
        driver.execute(null, "DELETE FROM sync_remote_etags;", 0)
    }

    // ==================== DATABASE DIAGNOSTICS, MAINTENANCE & RESET ====================

    private fun countTableRowsLocked(tableName: String): Int {
        var count = 0
        runCatching {
            driver.executeQuery(
                null,
                "SELECT COUNT(*) FROM $tableName;",
                mapper = { cursor ->
                    if (cursor.next().value) {
                        count = (cursor.getLong(0) ?: 0L).toInt()
                    }
                    QueryResult.Unit
                },
                parameters = 0
            )
        }
        return count
    }

    private fun countTransientMetadataCacheLocked(): Int {
        var count = 0
        runCatching {
            driver.executeQuery(
                null,
                """
                SELECT COUNT(*) FROM metadata_cache
                WHERE cache_key NOT IN (
                    'kelp_app_settings',
                    'kelp_search_history',
                    'kelp_livetv_sources',
                    'kelp_sync_config_v1',
                    'kelp_onboarding_completed_v1',
                    'kelp_last_active_profile_id'
                ) AND cache_key NOT LIKE 'kelp_hidden_upnext_%'
                  AND cache_key NOT LIKE 'kelp_search_history_%';
                """.trimIndent(),
                mapper = { cursor ->
                    if (cursor.next().value) {
                        count = (cursor.getLong(0) ?: 0L).toInt()
                    }
                    QueryResult.Unit
                },
                parameters = 0
            )
        }
        return count
    }

    fun getDatabaseDiagnostics(
        databasePath: String = "",
        databaseSizeBytes: Long = 0L
    ): DatabaseDiagnostics = synchronized(dbLock) {
        DatabaseDiagnostics(
            databasePath = databasePath,
            databaseSizeBytes = databaseSizeBytes,
            profileCount = countTableRowsLocked("user_profiles"),
            watchedCount = countTableRowsLocked("watched_items"),
            collectionCount = countTableRowsLocked("media_lists"),
            collectionItemCount = countTableRowsLocked("media_list_items"),
            addonCount = countTableRowsLocked("installed_addons"),
            offlineCount = countTableRowsLocked("offline_downloads"),
            metadataCacheCount = countTableRowsLocked("metadata_cache"),
            transientCacheCount = countTransientMetadataCacheLocked(),
            syncQueueCount = countTableRowsLocked("sync_queue"),
            syncTombstoneCount = countTableRowsLocked("sync_tombstones"),
            syncPeerCount = countTableRowsLocked("sync_peers")
        )
    }

    /**
     * Deletes transient metadata cache entries (e.g. Intro/Outro segments, expired entries)
     * while preserving persisted app settings, search history, Live TV sources, sync config,
     * onboarding completion, and hidden Up Next flags.
     */
    fun clearTransientMetadataCache(): Int = synchronized(dbLock) {
        val before = countTransientMetadataCacheLocked()
        runCatching {
            driver.execute(
                null,
                """
                DELETE FROM metadata_cache
                WHERE cache_key NOT IN (
                    'kelp_app_settings',
                    'kelp_search_history',
                    'kelp_livetv_sources',
                    'kelp_sync_config_v1',
                    'kelp_onboarding_completed_v1',
                    'kelp_last_active_profile_id'
                ) AND cache_key NOT LIKE 'kelp_hidden_upnext_%'
                  AND cache_key NOT LIKE 'kelp_search_history_%';
                """.trimIndent(),
                0
            )
        }
        val after = countTransientMetadataCacheLocked()
        (before - after).coerceAtLeast(0)
    }

    /**
     * Runs SQLite WAL checkpoint (best-effort), VACUUM, and ANALYZE to reclaim freed disk pages
     * and refresh query planner statistics.
     */
    fun vacuumAndAnalyze(): Boolean = synchronized(dbLock) {
        runCatching {
            runCatching {
                driver.executeQuery(
                    null,
                    "PRAGMA wal_checkpoint(TRUNCATE);",
                    mapper = { cursor ->
                        while (cursor.next().value) { /* drain */ }
                        QueryResult.Unit
                    },
                    parameters = 0
                )
            }
            driver.execute(null, "VACUUM;", 0)
            driver.execute(null, "ANALYZE;", 0)
            true
        }.getOrDefault(false)
    }

    /**
     * Runs SQLite `PRAGMA integrity_check;` and returns whether the database passed cleanly.
     */
    fun checkIntegrity(): DatabaseIntegrityResult = synchronized(dbLock) {
        val messages = mutableListOf<String>()
        val ok = runCatching {
            driver.executeQuery(
                null,
                "PRAGMA integrity_check;",
                mapper = { cursor ->
                    while (cursor.next().value) {
                        cursor.getString(0)?.takeIf { it.isNotBlank() }?.let { messages.add(it) }
                    }
                    QueryResult.Unit
                },
                parameters = 0
            )
            messages.size == 1 && messages.first().equals("ok", ignoreCase = true)
        }.getOrElse { err ->
            messages.add(err.message ?: err::class.simpleName.orEmpty())
            false
        }
        DatabaseIntegrityResult(
            ok = ok,
            details = messages.joinToString("; ").ifBlank { if (ok) "ok" else "error" }
        )
    }

    /**
     * Prunes expired sync tombstones, clears stale sync_queue entries and remote ETag cache so
     * the next multi-device sync runs cleanly from fresh state.
     */
    fun pruneSyncMaintenanceData(tombstoneMaxAgeMs: Long = 90L * 24L * 3600L * 1000L): Int = synchronized(dbLock) {
        val cutoff = currentTimeMillis() - tombstoneMaxAgeMs
        val before = countTableRowsLocked("sync_tombstones") +
            countTableRowsLocked("sync_queue") +
            countTableRowsLocked("sync_remote_etags")
        runCatching {
            driver.execute(null, "DELETE FROM sync_tombstones WHERE deleted_at_ms < ?;", 1) {
                bindLong(0, cutoff)
            }
            driver.execute(null, "DELETE FROM sync_queue;", 0)
            driver.execute(null, "DELETE FROM sync_remote_etags;", 0)
        }
        val after = countTableRowsLocked("sync_tombstones") +
            countTableRowsLocked("sync_queue") +
            countTableRowsLocked("sync_remote_etags")
        (before - after).coerceAtLeast(0)
    }

    /**
     * Clears watched history, custom collections, favorites items, hidden Up Next entries,
     * sync queue, and offline records for the currently active profile while keeping the profile itself.
     */
    fun clearAllDataForActiveProfile() {
        synchronized(dbLock) {
            val profileId = _activeProfile.value.id
            val now = currentTimeMillis()
            _watchedItems.value.forEach { recordTombstoneLocked(SyncEntityType.WATCHED, profileId, it.id, now) }
            _mediaLists.value.forEach { list ->
                if (list.id != FAVORITES_LIST_ID) {
                    recordTombstoneLocked(SyncEntityType.COLLECTION, profileId, list.id, now)
                }
            }
            _mediaListItemsByListId.value.forEach { (listId, items) ->
                items.forEach { item ->
                    recordTombstoneLocked(SyncEntityType.COLLECTION_ITEM, profileId, "$listId:${item.id}", now)
                }
            }
            driver.execute(null, "DELETE FROM watched_items WHERE profile_id = ?;", 1) { bindString(0, profileId) }
            driver.execute(null, "DELETE FROM sync_queue WHERE profile_id = ?;", 1) { bindString(0, profileId) }
            driver.execute(null, "DELETE FROM watchlist_items WHERE profile_id = ?;", 1) { bindString(0, profileId) }
            driver.execute(null, "DELETE FROM media_list_items WHERE profile_id = ?;", 1) { bindString(0, profileId) }
            driver.execute(null, "DELETE FROM media_lists WHERE profile_id = ? AND id != ?;", 2) {
                bindString(0, profileId)
                bindString(1, FAVORITES_LIST_ID)
            }
            driver.execute(null, "DELETE FROM offline_downloads WHERE profile_id = ?;", 1) { bindString(0, profileId) }
            driver.execute(null, "DELETE FROM live_tv_channel_prefs WHERE profile_id = ?;", 1) { bindString(0, profileId) }
            driver.execute(null, "DELETE FROM live_tv_group_prefs WHERE profile_id = ?;", 1) { bindString(0, profileId) }
            saveHiddenUpNextKeysLocked(profileId, emptySet())
            reloadProfileStateLocked()
        }
        notifySyncMutation()
    }

    /**
     * Complete factory reset of all SQLite tables, followed by VACUUM and recreation of a fresh
     * default main profile. Suppresses sync mutation hooks so a wiped device never broadcasts deletions.
     */
    fun factoryResetEntireDatabase() = synchronized(dbLock) {
        suppressSyncMutationHook = true
        try {
            val tables = listOf(
                "user_profiles",
                "watched_items",
                "sync_queue",
                "metadata_cache",
                "installed_addons",
                "watchlist_items",
                "media_lists",
                "media_list_items",
                "offline_downloads",
                "sync_tombstones",
                "sync_peers",
                "sync_remote_etags",
                "live_tv_channels_cache",
                "live_tv_epg_cache",
                "live_tv_channel_prefs",
                "live_tv_group_prefs"
            )
            tables.forEach { table ->
                runCatching { driver.execute(null, "DELETE FROM $table;", 0) }
            }
            runCatching { driver.execute(null, "VACUUM;", 0) }
            ensureDefaultProfileLocked()
            reloadProfileStateLocked()
        } finally {
            suppressSyncMutationHook = false
        }
    }

    fun getRemoteEtag(deviceId: String): String? = synchronized(dbLock) {
        var result: String? = null
        driver.executeQuery(
            null,
            "SELECT etag FROM sync_remote_etags WHERE device_id = ?;",
            mapper = { cursor ->
                if (cursor.next().value) result = cursor.getString(0)
                QueryResult.Unit
            },
            parameters = 1
        ) {
            bindString(0, deviceId)
        }
        result
    }

    fun saveRemoteEtag(deviceId: String, etag: String) = synchronized(dbLock) {
        driver.execute(
            null,
            "INSERT OR REPLACE INTO sync_remote_etags (device_id, etag, updated_at_ms) VALUES (?, ?, ?);",
            3
        ) {
            bindString(0, deviceId)
            bindString(1, etag)
            bindLong(2, currentTimeMillis())
        }
    }

    fun exportAllProfilesSyncSnapshots(): Pair<List<SyncProfileSnapshot>, List<SyncTombstone>> = synchronized(dbLock) {
        val allProfiles = loadAllProfilesLocked()
        val snapshots = allProfiles.map { profile ->
            val pid = profile.id
            val watched = loadWatchedItemsForProfileLocked(pid)
            val lists = loadMediaListsForProfileLocked(pid)
            val listItems = loadMediaListItemsWithTimestampLocked(pid)
            val addons = loadInstalledAddonsForProfileLocked(pid)
            val hiddenKeys = loadHiddenUpNextKeysLocked(pid)
            val maxUpdated = maxOf(
                profile.updatedAtEpochMs,
                profile.createdAtEpochMs,
                watched.maxOfOrNull { it.updatedAtEpochMs } ?: 0L,
                lists.maxOfOrNull { it.updatedAtEpochMs } ?: 0L
            )
            SyncProfileSnapshot(
                profile = profile,
                updatedAtEpochMs = maxUpdated,
                watchedItems = watched,
                mediaLists = lists,
                listItems = listItems,
                addons = addons,
                hiddenUpNextKeys = hiddenKeys
            )
        }
        snapshots to loadAllSyncTombstonesLocked()
    }

    fun applyMergedSyncSnapshots(
        snapshots: List<SyncProfileSnapshot>,
        tombstones: List<SyncTombstone>,
        applyAddons: Boolean
    ) = synchronized(dbLock) {
        suppressSyncMutationHook = true
        try {
            val activeIdBefore = _activeProfile.value.id
            val mergedProfileIds = snapshots.map { it.profile.id }.toSet()

            // Remove profiles deleted via tombstone (never delete DEFAULT_PROFILE_ID)
            loadAllProfilesLocked().forEach { existing ->
                if (existing.id != DEFAULT_PROFILE_ID && existing.id !in mergedProfileIds) {
                    driver.execute(null, "DELETE FROM user_profiles WHERE id = ?;", 1) { bindString(0, existing.id) }
                    driver.execute(null, "DELETE FROM watched_items WHERE profile_id = ?;", 1) { bindString(0, existing.id) }
                    driver.execute(null, "DELETE FROM sync_queue WHERE profile_id = ?;", 1) { bindString(0, existing.id) }
                    driver.execute(null, "DELETE FROM watchlist_items WHERE profile_id = ?;", 1) { bindString(0, existing.id) }
                    driver.execute(null, "DELETE FROM media_lists WHERE profile_id = ?;", 1) { bindString(0, existing.id) }
                    driver.execute(null, "DELETE FROM media_list_items WHERE profile_id = ?;", 1) { bindString(0, existing.id) }
                    driver.execute(null, "DELETE FROM installed_addons WHERE profile_id = ?;", 1) { bindString(0, existing.id) }
                    driver.execute(null, "DELETE FROM offline_downloads WHERE profile_id = ?;", 1) { bindString(0, existing.id) }
                    driver.execute(null, "DELETE FROM live_tv_channel_prefs WHERE profile_id = ?;", 1) { bindString(0, existing.id) }
                    driver.execute(null, "DELETE FROM live_tv_group_prefs WHERE profile_id = ?;", 1) { bindString(0, existing.id) }
                    deleteCachedMetadataLocked("kelp_hidden_upnext_${existing.id}")
                    deleteCachedMetadataLocked("kelp_search_history_${existing.id}")
                }
            }

            // Upsert merged snapshots per profile
            for (snap in snapshots) {
                val pid = snap.profile.id
                saveProfileLocked(snap.profile)

                driver.execute(null, "DELETE FROM watched_items WHERE profile_id = ?;", 1) { bindString(0, pid) }
                snap.watchedItems.forEach { upsertWatchedItemLocked(pid, it) }

                driver.execute(null, "DELETE FROM media_lists WHERE profile_id = ?;", 1) { bindString(0, pid) }
                snap.mediaLists.forEach { upsertMediaListLocked(pid, it) }
                ensureDefaultFavoritesListLocked(pid)

                driver.execute(null, "DELETE FROM media_list_items WHERE profile_id = ?;", 1) { bindString(0, pid) }
                snap.listItems.forEach { rec ->
                    insertMediaListItemLocked(pid, rec.listId, rec.summary, rec.addedAtEpochMs)
                }

                if (applyAddons) {
                    driver.execute(null, "DELETE FROM installed_addons WHERE profile_id = ?;", 1) { bindString(0, pid) }
                    snap.addons.forEach { saveInstalledAddonForProfileLocked(pid, it) }
                }

                saveHiddenUpNextKeysLocked(pid, snap.hiddenUpNextKeys)
            }

            driver.execute(null, "DELETE FROM sync_tombstones;", 0)
            tombstones.forEach { tomb ->
                recordTombstoneLocked(tomb.entityType, tomb.profileId, tomb.entityKey, tomb.deletedAtEpochMs)
            }

            ensureDefaultProfileLocked()
            val refreshedProfiles = loadAllProfilesLocked()
            _profiles.value = refreshedProfiles
            _activeProfile.value = refreshedProfiles.firstOrNull { it.id == activeIdBefore } ?: refreshedProfiles.first()
            reloadProfileStateLocked()
        } finally {
            suppressSyncMutationHook = false
        }
    }

    private fun loadWatchedItemsForProfileLocked(profileId: String): List<WatchedItem> {
        val items = mutableListOf<WatchedItem>()
        driver.executeQuery(
            null,
            """
            SELECT id, type, tmdb_id, title, poster_path, backdrop_path, created_at_ms, updated_at_ms,
                   status, progress, duration_sec, watched_duration_sec, synced_to_trakt,
                   trakt_ids_json, show_tmdb_id, season_number, episode_number, show_title
            FROM watched_items
            WHERE profile_id = ?
            ORDER BY updated_at_ms DESC;
            """.trimIndent(),
            mapper = { cursor ->
                while (cursor.next().value) {
                    val type = runCatching { WatchedType.valueOf(cursor.getString(1).orEmpty()) }
                        .getOrDefault(WatchedType.MOVIE)
                    val status = runCatching { WatchedStatus.valueOf(cursor.getString(8).orEmpty()) }
                        .getOrDefault(WatchedStatus.IN_PROGRESS)
                    items.add(
                        WatchedItem(
                            id = cursor.getString(0).orEmpty(),
                            type = type,
                            tmdbId = (cursor.getLong(2) ?: 0L).toInt(),
                            title = cursor.getString(3).orEmpty(),
                            posterPath = cursor.getString(4),
                            backdropPath = cursor.getString(5),
                            createdAtEpochMs = cursor.getLong(6) ?: 0L,
                            updatedAtEpochMs = cursor.getLong(7) ?: 0L,
                            status = status,
                            progress = cursor.getDouble(9) ?: 0.0,
                            durationSeconds = cursor.getLong(10)?.toInt(),
                            watchedDurationSeconds = cursor.getLong(11)?.toInt(),
                            syncedToTrakt = (cursor.getLong(12) ?: 0L) != 0L,
                            traktIdsJson = cursor.getString(13),
                            showTmdbId = cursor.getLong(14)?.toInt(),
                            seasonNumber = cursor.getLong(15)?.toInt(),
                            episodeNumber = cursor.getLong(16)?.toInt(),
                            showTitle = cursor.getString(17)
                        )
                    )
                }
                QueryResult.Unit
            },
            parameters = 1
        ) {
            bindString(0, profileId)
        }
        return items
    }

    private fun loadMediaListsForProfileLocked(profileId: String): List<MediaList> {
        val lists = mutableListOf<MediaList>()
        driver.executeQuery(
            null,
            """
            SELECT id, name, description, list_type, is_public, updated_at_ms, trakt_slug
            FROM media_lists
            WHERE profile_id = ?
            ORDER BY CASE WHEN id = 'favorites' THEN 0 ELSE 1 END, updated_at_ms DESC;
            """.trimIndent(),
            mapper = { cursor ->
                while (cursor.next().value) {
                    val listType = runCatching {
                        MediaListType.valueOf(cursor.getString(3).orEmpty())
                    }.getOrDefault(MediaListType.LOCAL)
                    lists.add(
                        MediaList(
                            id = cursor.getString(0).orEmpty(),
                            name = cursor.getString(1).orEmpty(),
                            description = cursor.getString(2),
                            type = listType,
                            isPublic = (cursor.getLong(4) ?: 0L) != 0L,
                            updatedAtEpochMs = cursor.getLong(5) ?: 0L,
                            traktSlug = cursor.getString(6)
                        )
                    )
                }
                QueryResult.Unit
            },
            parameters = 1
        ) {
            bindString(0, profileId)
        }
        return lists
    }

    private fun loadMediaListItemsWithTimestampLocked(profileId: String): List<SyncCollectionItemRecord> {
        val result = mutableListOf<SyncCollectionItemRecord>()
        driver.executeQuery(
            null,
            """
            SELECT list_id, added_at_ms, summary_json
            FROM media_list_items
            WHERE profile_id = ?
            ORDER BY added_at_ms DESC;
            """.trimIndent(),
            mapper = { cursor ->
                while (cursor.next().value) {
                    val listId = cursor.getString(0).orEmpty()
                    val addedAt = cursor.getLong(1) ?: 0L
                    val raw = cursor.getString(2).orEmpty()
                    val summary = runCatching {
                        json.decodeFromString(MediaSummary.serializer(), raw)
                    }.getOrNull() ?: continue
                    result.add(
                        SyncCollectionItemRecord(
                            listId = listId,
                            addedAtEpochMs = addedAt,
                            summary = summary
                        )
                    )
                }
                QueryResult.Unit
            },
            parameters = 1
        ) {
            bindString(0, profileId)
        }
        return result
    }

    private fun reloadProfileStateLocked() {
        val profileId = _activeProfile.value.id
        reloadWatchedStateLocked(profileId)
        ensureDefaultFavoritesListLocked(profileId)
        migrateLegacyWatchlistIfNeededLocked(profileId)
        reloadCollectionsLocked(profileId)
        reloadOfflineDownloadsLocked(profileId)
        reloadLiveTvPrefsLocked(profileId)
    }

    private fun reloadWatchedStateLocked(profileId: String) {
        val items = loadWatchedItemsForProfileLocked(profileId)
        // Hydrate any cached SeriesProgressInfo from metadata_cache for shows in watch history
        for (item in items) {
            if (item.type == WatchedType.EPISODE) {
                val sid = item.showTmdbId ?: item.tmdbId
                if (sid !in seriesProgressCatalog) {
                    val raw = getCachedMetadataLocked("series_progress_$sid")
                    if (raw != null) {
                        runCatching {
                            json.decodeFromString(SeriesProgressInfo.serializer(), raw)
                        }.getOrNull()?.let { seriesProgressCatalog[sid] = it }
                    }
                }
            }
        }
        _watchedItems.value = items
        val hiddenKeys = loadHiddenUpNextKeysLocked(profileId)
        _upNextItems.value = UpNextCalculator.computeUpNext(
            watchedItems = items,
            hiddenKeys = hiddenKeys,
            seriesCatalogByShowId = seriesProgressCatalog.toMap()
        )
    }

    private fun migrateLegacyWatchlistIfNeededLocked(profileId: String) {
        val baseNow = currentTimeMillis()
        // 1. Migrate legacy metadata_cache key into default collection
        val legacyKey = "kelp_watchlist_$profileId"
        val legacyRaw = getCachedMetadataLocked(legacyKey)
        if (legacyRaw != null) {
            val legacyItems = runCatching {
                json.decodeFromString(ListSerializer(MediaSummary.serializer()), legacyRaw)
            }.getOrNull().orEmpty()
            legacyItems.forEachIndexed { idx, summary ->
                insertMediaListItemLocked(profileId, FAVORITES_LIST_ID, summary, baseNow - idx)
            }
            deleteCachedMetadataLocked(legacyKey)
        }
        // 2. Migrate any rows from standalone watchlist_items table into default collection
        val tableItems = mutableListOf<Pair<Long, MediaSummary>>()
        driver.executeQuery(
            null,
            "SELECT added_at_ms, summary_json FROM watchlist_items WHERE profile_id = ? ORDER BY added_at_ms DESC;",
            mapper = { cursor ->
                while (cursor.next().value) {
                    val ts = cursor.getLong(0) ?: baseNow
                    val raw = cursor.getString(1).orEmpty()
                    runCatching { json.decodeFromString(MediaSummary.serializer(), raw) }
                        .getOrNull()
                        ?.let { tableItems.add(ts to it) }
                }
                QueryResult.Unit
            },
            parameters = 1
        ) {
            bindString(0, profileId)
        }
        if (tableItems.isNotEmpty()) {
            tableItems.forEach { (ts, summary) ->
                insertMediaListItemLocked(profileId, FAVORITES_LIST_ID, summary, ts)
            }
            driver.execute(null, "DELETE FROM watchlist_items WHERE profile_id = ?;", 1) {
                bindString(0, profileId)
            }
        }
    }

    private fun ensureDefaultFavoritesListLocked(profileId: String) {
        var hasFavorites = false
        driver.executeQuery(
            null,
            "SELECT id FROM media_lists WHERE profile_id = ? AND id = ?;",
            mapper = { cursor ->
                hasFavorites = cursor.next().value
                QueryResult.Unit
            },
            parameters = 2
        ) {
            bindString(0, profileId)
            bindString(1, FAVORITES_LIST_ID)
        }
        if (!hasFavorites) {
            upsertMediaListLocked(
                profileId,
                MediaList(
                    id = FAVORITES_LIST_ID,
                    name = page.kelp.core.i18n.KelpI18n.current.collectionFavorites,
                    description = page.kelp.core.i18n.KelpI18n.current.collectionFavoritesDesc,
                    type = MediaListType.LOCAL,
                    isPublic = false,
                    updatedAtEpochMs = currentTimeMillis()
                )
            )
        }
    }

    private fun reloadCollectionsLocked(profileId: String) {
        val lists = mutableListOf<MediaList>()
        driver.executeQuery(
            null,
            """
            SELECT id, name, description, list_type, is_public, updated_at_ms, trakt_slug
            FROM media_lists
            WHERE profile_id = ?
            ORDER BY CASE WHEN id = 'favorites' THEN 0 ELSE 1 END, updated_at_ms DESC;
            """.trimIndent(),
            mapper = { cursor ->
                while (cursor.next().value) {
                    val listType = runCatching {
                        MediaListType.valueOf(cursor.getString(3).orEmpty())
                    }.getOrDefault(MediaListType.LOCAL)
                    lists.add(
                        MediaList(
                            id = cursor.getString(0).orEmpty(),
                            name = cursor.getString(1).orEmpty(),
                            description = cursor.getString(2),
                            type = listType,
                            isPublic = (cursor.getLong(4) ?: 0L) != 0L,
                            updatedAtEpochMs = cursor.getLong(5) ?: 0L,
                            traktSlug = cursor.getString(6)
                        )
                    )
                }
                QueryResult.Unit
            },
            parameters = 1
        ) {
            bindString(0, profileId)
        }

        val itemsByList = linkedMapOf<String, MutableList<MediaSummary>>()
        lists.forEach { itemsByList[it.id] = mutableListOf() }

        driver.executeQuery(
            null,
            """
            SELECT list_id, summary_json
            FROM media_list_items
            WHERE profile_id = ?
            ORDER BY added_at_ms DESC;
            """.trimIndent(),
            mapper = { cursor ->
                while (cursor.next().value) {
                    val listId = cursor.getString(0).orEmpty()
                    val raw = cursor.getString(1).orEmpty()
                    val summary = runCatching {
                        json.decodeFromString(MediaSummary.serializer(), raw)
                    }.getOrNull() ?: continue
                    itemsByList.getOrPut(listId) { mutableListOf() }.add(summary)
                }
                QueryResult.Unit
            },
            parameters = 1
        ) {
            bindString(0, profileId)
        }

        val mapped = itemsByList.mapValues { it.value.toList() }
        _mediaLists.value = lists
        _mediaListItemsByListId.value = mapped
        _watchlistItems.value = mapped[FAVORITES_LIST_ID].orEmpty()
    }

    private fun reloadOfflineDownloadsLocked(profileId: String) {
        val list = mutableListOf<OfflineDownloadItem>()
        driver.executeQuery(
            null,
            "SELECT payload_json FROM offline_downloads WHERE profile_id = ? ORDER BY updated_at_ms DESC;",
            mapper = { cursor ->
                while (cursor.next().value) {
                    val raw = cursor.getString(0).orEmpty()
                    runCatching {
                        json.decodeFromString(OfflineDownloadItem.serializer(), raw)
                    }.getOrNull()?.let { list.add(it) }
                }
                QueryResult.Unit
            },
            parameters = 1
        ) {
            bindString(0, profileId)
        }
        _offlineDownloads.value = list
    }

    private fun upNextHiddenKey(type: WatchedType, tmdbId: Int): String = "${type.name}:$tmdbId"

    private fun loadHiddenUpNextKeysLocked(profileId: String): Set<String> {
        val raw = getCachedMetadataLocked("kelp_hidden_upnext_$profileId") ?: return emptySet()
        return runCatching {
            json.decodeFromString(SetSerializer(String.serializer()), raw)
        }.getOrDefault(emptySet())
    }

    private fun saveHiddenUpNextKeysLocked(profileId: String, keys: Set<String>) {
        if (keys.isEmpty()) {
            deleteCachedMetadataLocked("kelp_hidden_upnext_$profileId")
        } else {
            putCachedMetadataLocked(
                "kelp_hidden_upnext_$profileId",
                json.encodeToString(SetSerializer(String.serializer()), keys),
                ttlMillis = 3650L * 24 * 3600 * 1000
            )
        }
    }

    private fun unhideUpNextKeyLocked(profileId: String, key: String) {
        val current = loadHiddenUpNextKeysLocked(profileId)
        if (key in current) {
            saveHiddenUpNextKeysLocked(profileId, current - key)
        }
    }

    // ==================== LIVE TV CACHE & PER-PROFILE CHANNEL PREFERENCES ====================

    fun saveLiveTvChannelsCache(channels: List<LiveChannel>, updatedAtMs: Long) = synchronized(dbLock) {
        runCatching {
            driver.execute(null, "BEGIN TRANSACTION;", 0)
            try {
                driver.execute(null, "DELETE FROM live_tv_channels_cache;", 0)
                channels.forEachIndexed { idx, ch ->
                    val payload = json.encodeToString(LiveChannel.serializer(), ch)
                    driver.execute(
                        null,
                        """
                        INSERT OR REPLACE INTO live_tv_channels_cache (
                            source_id, channel_id, sort_order, payload_json, updated_at_ms
                        ) VALUES (?, ?, ?, ?, ?);
                        """.trimIndent(),
                        5
                    ) {
                        bindString(0, ch.sourceId)
                        bindString(1, ch.id)
                        bindLong(2, idx.toLong())
                        bindString(3, payload)
                        bindLong(4, updatedAtMs)
                    }
                }
                driver.execute(null, "COMMIT;", 0)
            } catch (e: Throwable) {
                runCatching { driver.execute(null, "ROLLBACK;", 0) }
                throw e
            }
        }
    }

    fun loadLiveTvChannelsCache(): Pair<List<LiveChannel>, Long> = synchronized(dbLock) {
        val out = mutableListOf<LiveChannel>()
        var latestUpdated = 0L
        runCatching {
            driver.executeQuery(
                null,
                "SELECT payload_json, updated_at_ms FROM live_tv_channels_cache ORDER BY sort_order ASC;",
                mapper = { cursor ->
                    while (cursor.next().value) {
                        val raw = cursor.getString(0) ?: continue
                        val upd = cursor.getLong(1) ?: 0L
                        if (upd > latestUpdated) latestUpdated = upd
                        runCatching { json.decodeFromString(LiveChannel.serializer(), raw) }
                            .getOrNull()?.let { out.add(it) }
                    }
                    QueryResult.Unit
                },
                parameters = 0
            )
        }
        out to latestUpdated
    }

    fun saveLiveTvEpgCache(
        epgByChannel: Map<String, List<EpgProgram>>,
        aliases: Map<String, String>,
        channelsMeta: List<LiveChannelEpgChannelMeta>,
        updatedAtMs: Long
    ) = synchronized(dbLock) {
        runCatching {
            driver.execute(null, "BEGIN TRANSACTION;", 0)
            try {
                driver.execute(null, "DELETE FROM live_tv_epg_cache;", 0)
                for ((channelKey, programs) in epgByChannel) {
                    for (prog in programs) {
                        val payload = json.encodeToString(EpgProgram.serializer(), prog)
                        driver.execute(
                            null,
                            """
                            INSERT OR REPLACE INTO live_tv_epg_cache (
                                channel_key, start_sec, stop_sec, payload_json
                            ) VALUES (?, ?, ?, ?);
                            """.trimIndent(),
                            4
                        ) {
                            bindString(0, channelKey)
                            bindLong(1, prog.startEpochSeconds)
                            bindLong(2, prog.stopEpochSeconds)
                            bindString(3, payload)
                        }
                    }
                }
                driver.execute(null, "COMMIT;", 0)
            } catch (e: Throwable) {
                runCatching { driver.execute(null, "ROLLBACK;", 0) }
                throw e
            }

            val ttl = 14L * 24 * 3600 * 1000
            putCachedMetadataLocked(
                "kelp_livetv_epg_aliases",
                json.encodeToString(MapSerializer(String.serializer(), String.serializer()), aliases),
                ttl
            )
            putCachedMetadataLocked(
                "kelp_livetv_epg_meta",
                json.encodeToString(ListSerializer(LiveChannelEpgChannelMeta.serializer()), channelsMeta.take(6000)),
                ttl
            )
            putCachedMetadataLocked("kelp_livetv_epg_updated_ms", updatedAtMs.toString(), ttl)
        }
    }

    data class CachedLiveTvEpgBundle(
        val epgByChannel: Map<String, List<EpgProgram>>,
        val aliases: Map<String, String>,
        val channelsMeta: List<LiveChannelEpgChannelMeta>,
        val updatedAtMs: Long
    )

    fun loadLiveTvEpgCache(minStopEpochSec: Long): CachedLiveTvEpgBundle = synchronized(dbLock) {
        val epgMap = mutableMapOf<String, MutableList<EpgProgram>>()
        runCatching {
            driver.executeQuery(
                null,
                """
                SELECT channel_key, payload_json
                FROM live_tv_epg_cache
                WHERE stop_sec >= ?
                ORDER BY channel_key ASC, start_sec ASC;
                """.trimIndent(),
                mapper = { cursor ->
                    while (cursor.next().value) {
                        val chKey = cursor.getString(0) ?: continue
                        val raw = cursor.getString(1) ?: continue
                        runCatching { json.decodeFromString(EpgProgram.serializer(), raw) }
                            .getOrNull()?.let { prog ->
                                epgMap.getOrPut(chKey) { mutableListOf() }.add(prog)
                            }
                    }
                    QueryResult.Unit
                },
                parameters = 1
            ) {
                bindLong(0, minStopEpochSec)
            }
        }

        val aliases = getCachedMetadataLocked("kelp_livetv_epg_aliases")?.let { raw ->
            runCatching {
                json.decodeFromString(MapSerializer(String.serializer(), String.serializer()), raw)
            }.getOrNull()
        }.orEmpty()

        val channelsMeta = getCachedMetadataLocked("kelp_livetv_epg_meta")?.let { raw ->
            runCatching {
                json.decodeFromString(ListSerializer(LiveChannelEpgChannelMeta.serializer()), raw)
            }.getOrNull()
        }.orEmpty()

        val updatedAtMs = getCachedMetadataLocked("kelp_livetv_epg_updated_ms")?.toLongOrNull() ?: 0L

        CachedLiveTvEpgBundle(
            epgByChannel = epgMap,
            aliases = aliases,
            channelsMeta = channelsMeta,
            updatedAtMs = updatedAtMs
        )
    }

    fun clearLiveTvCache() = synchronized(dbLock) {
        runCatching { driver.execute(null, "DELETE FROM live_tv_channels_cache;", 0) }
        runCatching { driver.execute(null, "DELETE FROM live_tv_epg_cache;", 0) }
        deleteCachedMetadataLocked("kelp_livetv_epg_aliases")
        deleteCachedMetadataLocked("kelp_livetv_epg_meta")
        deleteCachedMetadataLocked("kelp_livetv_epg_updated_ms")
    }

    fun saveLiveTvChannelPreference(pref: LiveChannelPreference) = synchronized(dbLock) {
        val profileId = _activeProfile.value.id
        driver.execute(
            null,
            """
            INSERT OR REPLACE INTO live_tv_channel_prefs (
                profile_id, channel_key, is_favorite, favorite_order,
                is_hidden, last_watched_at_ms, epg_override_id, epg_shift_minutes
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?);
            """.trimIndent(),
            8
        ) {
            bindString(0, profileId)
            bindString(1, pref.channelKey)
            bindLong(2, if (pref.isFavorite) 1L else 0L)
            bindLong(3, pref.favoriteOrder.toLong())
            bindLong(4, if (pref.isHidden) 1L else 0L)
            bindLong(5, pref.lastWatchedAtMs)
            bindString(6, pref.epgOverrideChannelId)
            bindLong(7, pref.epgShiftMinutes.toLong())
        }
        reloadLiveTvPrefsLocked(profileId)
    }

    fun setLiveTvGroupHidden(groupName: String, hidden: Boolean) = synchronized(dbLock) {
        val profileId = _activeProfile.value.id
        if (hidden) {
            driver.execute(
                null,
                "INSERT OR REPLACE INTO live_tv_group_prefs (profile_id, group_name, is_hidden) VALUES (?, ?, 1);",
                2
            ) {
                bindString(0, profileId)
                bindString(1, groupName)
            }
        } else {
            driver.execute(
                null,
                "DELETE FROM live_tv_group_prefs WHERE profile_id = ? AND group_name = ?;",
                2
            ) {
                bindString(0, profileId)
                bindString(1, groupName)
            }
        }
        reloadLiveTvPrefsLocked(profileId)
    }

    private fun reloadLiveTvPrefsLocked(profileId: String) {
        val prefs = mutableMapOf<String, LiveChannelPreference>()
        runCatching {
            driver.executeQuery(
                null,
                """
                SELECT channel_key, is_favorite, favorite_order, is_hidden,
                       last_watched_at_ms, epg_override_id, epg_shift_minutes
                FROM live_tv_channel_prefs
                WHERE profile_id = ?;
                """.trimIndent(),
                mapper = { cursor ->
                    while (cursor.next().value) {
                        val key = cursor.getString(0) ?: continue
                        prefs[key] = LiveChannelPreference(
                            channelKey = key,
                            isFavorite = (cursor.getLong(1) ?: 0L) != 0L,
                            favoriteOrder = (cursor.getLong(2) ?: 0L).toInt(),
                            isHidden = (cursor.getLong(3) ?: 0L) != 0L,
                            lastWatchedAtMs = cursor.getLong(4) ?: 0L,
                            epgOverrideChannelId = cursor.getString(5)?.takeIf { it.isNotBlank() },
                            epgShiftMinutes = (cursor.getLong(6) ?: 0L).toInt()
                        )
                    }
                    QueryResult.Unit
                },
                parameters = 1
            ) {
                bindString(0, profileId)
            }
        }
        _liveTvChannelPrefs.value = prefs

        val hiddenGroups = mutableSetOf<String>()
        runCatching {
            driver.executeQuery(
                null,
                "SELECT group_name FROM live_tv_group_prefs WHERE profile_id = ? AND is_hidden != 0;",
                mapper = { cursor ->
                    while (cursor.next().value) {
                        cursor.getString(0)?.takeIf { it.isNotBlank() }?.let { hiddenGroups.add(it) }
                    }
                    QueryResult.Unit
                },
                parameters = 1
            ) {
                bindString(0, profileId)
            }
        }
        _hiddenLiveTvGroups.value = hiddenGroups
    }

    companion object {
        const val DEFAULT_PROFILE_ID = "default_profile"
        const val FAVORITES_LIST_ID = "favorites"
        const val LAST_ACTIVE_PROFILE_CACHE_KEY = "kelp_last_active_profile_id"
    }
}

/**
 * Computes the "Rozkoukané tituly / Up Next" rail from watched history:
 * 1. In-progress movies with > 240s remaining.
 * 2. In-progress episodes (resume position).
 * 3. Next existing & aired episode (`SxxE(yy+1)` or `S(xx+1)E01`) for shows whose latest episode was completed;
 *    omits ended/caught-up shows when [seriesCatalogByShowId] confirms no further aired episode exists.
 */
object UpNextCalculator {
    fun computeUpNext(
        watchedItems: List<WatchedItem>,
        limit: Int = 30,
        hiddenKeys: Set<String> = emptySet(),
        seriesCatalogByShowId: Map<Int, SeriesProgressInfo> = emptyMap(),
        todayIsoDate: String? = epochMsToUtcIsoDate(currentTimeMillis())
    ): List<UpNextItem> {
        val result = mutableListOf<UpNextItem>()
        val seenShows = mutableSetOf<Int>()

        val watchedEpisodesByShow = mutableMapOf<Int, MutableSet<Pair<Int, Int>>>()
        for (item in watchedItems) {
            if (item.type == WatchedType.EPISODE &&
                (item.status == WatchedStatus.WATCHED || item.progress >= 0.90)
            ) {
                val sid = item.showTmdbId ?: item.tmdbId
                val sNum = item.seasonNumber ?: 1
                val eNum = item.episodeNumber ?: 1
                watchedEpisodesByShow.getOrPut(sid) { mutableSetOf() }.add(sNum to eNum)
            }
        }

        for (item in watchedItems.sortedByDescending { it.updatedAtEpochMs }) {
            if (result.size >= limit) break

            if (item.type == WatchedType.MOVIE) {
                if ("${WatchedType.MOVIE.name}:${item.tmdbId}" in hiddenKeys) continue
                val duration = item.durationSeconds ?: 0
                val pos = item.watchedDurationSeconds ?: 0
                val remaining = duration - pos
                if (item.status == WatchedStatus.IN_PROGRESS && pos > 0 && (duration == 0 || remaining > 240)) {
                    val distinctBackdrop = item.backdropPath?.takeIf { it.isNotBlank() && it != item.posterPath }
                    result.add(
                        UpNextItem(
                            id = "upnext_${item.id}",
                            type = WatchedType.MOVIE,
                            tmdbId = item.tmdbId,
                            title = item.title,
                            subtitle = page.kelp.core.i18n.KelpI18n.current.libraryResumeContinueSubtitle((item.progress * 100).toInt()),
                            posterUrl = item.posterPath,
                            backdropUrl = distinctBackdrop,
                            resumePositionSeconds = pos,
                            progress = item.progress,
                            isNextEpisode = false
                        )
                    )
                }
            } else {
                val showId = item.showTmdbId ?: item.tmdbId
                if ("${WatchedType.EPISODE.name}:$showId" in hiddenKeys) continue
                if (!seenShows.add(showId)) continue

                val season = item.seasonNumber ?: 1
                val episode = item.episodeNumber ?: 1
                val showName = item.showTitle ?: item.title
                val seriesInfo = seriesCatalogByShowId[showId]
                val resolvedPoster = item.posterPath?.takeIf { it.isNotBlank() } ?: seriesInfo?.posterUrl
                val resolvedBackdrop = item.backdropPath?.takeIf { it.isNotBlank() && it != resolvedPoster }
                    ?: seriesInfo?.backdropUrl?.takeIf { it.isNotBlank() && it != resolvedPoster }

                if (item.status == WatchedStatus.IN_PROGRESS && item.progress < 0.90) {
                    val sStr = season.toString().padStart(2, '0')
                    val eStr = episode.toString().padStart(2, '0')
                    result.add(
                        UpNextItem(
                            id = "upnext_${item.id}",
                            type = WatchedType.EPISODE,
                            tmdbId = item.tmdbId,
                            showTmdbId = showId,
                            title = showName,
                            subtitle = "S${sStr}E$eStr • ${item.title}",
                            posterUrl = resolvedPoster,
                            backdropUrl = resolvedBackdrop,
                            resumePositionSeconds = item.watchedDurationSeconds ?: 0,
                            progress = item.progress,
                            isNextEpisode = false,
                            seasonNumber = season,
                            episodeNumber = episode
                        )
                    )
                } else {
                    val nextPair = resolveNextAiredEpisode(
                        currentSeason = season,
                        currentEpisode = episode,
                        watchedEpisodes = watchedEpisodesByShow[showId].orEmpty(),
                        seriesInfo = seriesInfo,
                        todayIsoDate = todayIsoDate
                    ) ?: continue

                    val (nextSeason, nextEp) = nextPair
                    val sStr = nextSeason.toString().padStart(2, '0')
                    val eStr = nextEp.toString().padStart(2, '0')
                    result.add(
                        UpNextItem(
                            id = "upnext_show_${showId}_s${nextSeason}_e$nextEp",
                            type = WatchedType.EPISODE,
                            tmdbId = showId,
                            showTmdbId = showId,
                            title = showName,
                            subtitle = page.kelp.core.i18n.KelpI18n.current.libraryNextEpisodeSubtitle(sStr, eStr),
                            posterUrl = resolvedPoster,
                            backdropUrl = resolvedBackdrop,
                            resumePositionSeconds = 0,
                            progress = 0.0,
                            isNextEpisode = true,
                            seasonNumber = nextSeason,
                            episodeNumber = nextEp
                        )
                    )
                }
            }
        }
        return result
    }

    internal fun resolveNextAiredEpisode(
        currentSeason: Int,
        currentEpisode: Int,
        watchedEpisodes: Set<Pair<Int, Int>>,
        seriesInfo: SeriesProgressInfo?,
        todayIsoDate: String?
    ): Pair<Int, Int>? {
        if (seriesInfo == null) {
            return currentSeason to (currentEpisode + 1)
        }
        val regularSeasons = seriesInfo.seasons
            .filter { it.seasonNumber > 0 && it.episodeCount > 0 }
            .sortedBy { it.seasonNumber }
        if (regularSeasons.isEmpty()) {
            return if (seriesInfo.status.equals("Ended", ignoreCase = true) ||
                seriesInfo.status.equals("Canceled", ignoreCase = true)
            ) {
                null
            } else {
                currentSeason to (currentEpisode + 1)
            }
        }

        fun isAiredDate(airDate: String?): Boolean {
            val clean = airDate?.trim()?.take(10)
            if (clean.isNullOrBlank() || todayIsoDate.isNullOrBlank()) return true
            return clean <= todayIsoDate
        }

        val lastAired = seriesInfo.lastEpisodeToAir?.takeIf { it.seasonNumber > 0 && it.episodeNumber > 0 }
        val nextToAir = seriesInfo.nextEpisodeToAir?.takeIf { it.seasonNumber > 0 && it.episodeNumber > 0 }

        var candSeason = currentSeason
        var candEp = currentEpisode + 1

        // Safety bound against pathological inputs
        repeat(500) {
            val seasonObj = regularSeasons.firstOrNull { it.seasonNumber == candSeason }
            if (seasonObj == null) {
                val nextSeasonObj = regularSeasons.firstOrNull { it.seasonNumber > candSeason } ?: return null
                candSeason = nextSeasonObj.seasonNumber
                candEp = 1
                return@repeat
            }

            if (candEp > seasonObj.episodeCount) {
                val nextSeasonObj = regularSeasons.firstOrNull { it.seasonNumber > candSeason } ?: return null
                candSeason = nextSeasonObj.seasonNumber
                candEp = 1
                return@repeat
            }

            if ((candSeason to candEp) in watchedEpisodes) {
                candEp += 1
                return@repeat
            }

            // Reject seasons whose premiere air date is strictly in the future
            if (!seasonObj.airDate.isNullOrBlank() && !isAiredDate(seasonObj.airDate)) {
                return null
            }

            // If TMDb reports last_episode_to_air, never propose episodes beyond what has aired
            if (lastAired != null) {
                val beyondLastAired = candSeason > lastAired.seasonNumber ||
                    (candSeason == lastAired.seasonNumber && candEp > lastAired.episodeNumber)
                if (beyondLastAired) {
                    val matchesAiredNext = nextToAir != null &&
                        nextToAir.seasonNumber == candSeason &&
                        nextToAir.episodeNumber == candEp &&
                        !nextToAir.airDate.isNullOrBlank() &&
                        isAiredDate(nextToAir.airDate)
                    return if (matchesAiredNext) (candSeason to candEp) else null
                }
            }

            return candSeason to candEp
        }
        return null
    }
}
