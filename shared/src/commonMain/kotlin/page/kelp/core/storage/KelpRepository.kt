package page.kelp.core.storage

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlSchema
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import page.kelp.core.addon.AddonManifest
import page.kelp.core.addon.InstalledAddonEntry
import page.kelp.core.addon.StremioAddonClient
import page.kelp.core.model.AppProfile
import page.kelp.core.model.CompletionThresholds
import page.kelp.core.model.SyncOperation
import page.kelp.core.model.SyncQueueItem
import page.kelp.core.model.UpNextItem
import page.kelp.core.model.WatchedItem
import page.kelp.core.model.WatchedStatus
import page.kelp.core.model.WatchedType
import page.kelp.core.platform.currentTimeMillis

object KelpDatabaseSchema : SqlSchema<QueryResult.Value<Unit>> {
    override val version: Long = 1L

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
                trakt_username TEXT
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

        return QueryResult.Unit
    }

    override fun migrate(
        driver: SqlDriver,
        oldVersion: Long,
        newVersion: Long,
        vararg callbacks: app.cash.sqldelight.db.AfterVersion
    ): QueryResult.Value<Unit> = create(driver)
}

/**
 * Multiplatform SQLite repository managing user profiles, per-profile playback progress,
 * offline Trakt sync queues, Up Next calculations, and local metadata TTL cache.
 */
class KelpStorageRepository(
    private val driver: SqlDriver,
    private val json: Json = StremioAddonClient.DefaultStremioJson
) {
    private val _profiles = MutableStateFlow<List<AppProfile>>(emptyList())
    val profiles: StateFlow<List<AppProfile>> = _profiles.asStateFlow()

    private val _activeProfile = MutableStateFlow(
        AppProfile(
            id = DEFAULT_PROFILE_ID,
            name = "Hlavní profil",
            createdAtEpochMs = currentTimeMillis()
        )
    )
    val activeProfile: StateFlow<AppProfile> = _activeProfile.asStateFlow()

    private val _watchedItems = MutableStateFlow<List<WatchedItem>>(emptyList())
    val watchedItems: StateFlow<List<WatchedItem>> = _watchedItems.asStateFlow()

    private val _upNextItems = MutableStateFlow<List<UpNextItem>>(emptyList())
    val upNextItems: StateFlow<List<UpNextItem>> = _upNextItems.asStateFlow()

    init {
        KelpDatabaseSchema.create(driver)
        purgeExpiredMetadataCache()
        ensureDefaultProfile()
        reloadProfileState()
    }

    fun purgeExpiredMetadataCache() {
        val now = currentTimeMillis()
        runCatching {
            driver.execute(null, "DELETE FROM metadata_cache WHERE expires_at_ms <= ?;", 1) {
                bindLong(0, now)
            }
        }
    }

    private fun ensureDefaultProfile() {
        val loaded = loadAllProfiles()
        if (loaded.isEmpty()) {
            val defaultProfile = AppProfile(
                id = DEFAULT_PROFILE_ID,
                name = "Hlavní profil",
                createdAtEpochMs = currentTimeMillis()
            )
            saveProfile(defaultProfile)
        }
        val currentProfiles = loadAllProfiles()
        _profiles.value = currentProfiles
        _activeProfile.value = currentProfiles.first()
    }

    fun selectProfile(profileId: String) {
        val target = _profiles.value.firstOrNull { it.id == profileId } ?: return
        _activeProfile.value = target
        reloadProfileState()
    }

    fun saveProfile(profile: AppProfile) {
        driver.execute(
            null,
            """
            INSERT OR REPLACE INTO user_profiles (
                id, name, avatar_url, is_kids, created_at_ms,
                trakt_access_token, trakt_refresh_token, trakt_username
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?);
            """.trimIndent(),
            8
        ) {
            bindString(0, profile.id)
            bindString(1, profile.name)
            bindString(2, profile.avatarUrl)
            bindLong(3, if (profile.isKids) 1L else 0L)
            bindLong(4, profile.createdAtEpochMs)
            bindString(5, profile.traktAccessToken)
            bindString(6, profile.traktRefreshToken)
            bindString(7, profile.traktUsername)
        }
        _profiles.value = loadAllProfiles()
        if (_activeProfile.value.id == profile.id) {
            _activeProfile.value = profile
        }
    }

    fun deleteProfile(profileId: String) {
        if (profileId == DEFAULT_PROFILE_ID) return
        driver.execute(null, "DELETE FROM user_profiles WHERE id = ?;", 1) {
            bindString(0, profileId)
        }
        driver.execute(null, "DELETE FROM watched_items WHERE profile_id = ?;", 1) {
            bindString(0, profileId)
        }
        _profiles.value = loadAllProfiles()
        if (_activeProfile.value.id == profileId) {
            _activeProfile.value = _profiles.value.first()
            reloadProfileState()
        }
    }

    private fun loadAllProfiles(): List<AppProfile> {
        val list = mutableListOf<AppProfile>()
        driver.executeQuery(
            null,
            "SELECT id, name, avatar_url, is_kids, created_at_ms, trakt_access_token, trakt_refresh_token, trakt_username FROM user_profiles ORDER BY created_at_ms ASC;",
            mapper = { cursor: SqlCursor ->
                while (cursor.next().value) {
                    list.add(
                        AppProfile(
                            id = cursor.getString(0) ?: DEFAULT_PROFILE_ID,
                            name = cursor.getString(1) ?: "Profil",
                            avatarUrl = cursor.getString(2),
                            isKids = (cursor.getLong(3) ?: 0L) != 0L,
                            createdAtEpochMs = cursor.getLong(4) ?: 0L,
                            traktAccessToken = cursor.getString(5),
                            traktRefreshToken = cursor.getString(6),
                            traktUsername = cursor.getString(7)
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
        showTmdbId: Int? = null,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
        showTitle: String? = null,
        externalSync: Boolean = false,
        periodicSave: Boolean = false
    ): WatchedItem? {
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

        val item = WatchedItem(
            id = itemId,
            type = type,
            tmdbId = tmdbId,
            title = title,
            posterPath = posterPath ?: existing?.posterPath,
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

        upsertWatchedItem(profileId, item)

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
            enqueueSyncOperation(
                profileId = profileId,
                watchedItemId = item.id,
                operation = op,
                payloadJson = json.encodeToString(WatchedItem.serializer(), item)
            )
        }

        reloadProfileState()
        return item
    }

    fun getResumePositionSeconds(itemId: String): Int {
        val item = getWatchedItem(itemId) ?: return 0
        return if (item.isResumable) item.watchedDurationSeconds ?: 0 else 0
    }

    fun getWatchedItem(itemId: String): WatchedItem? =
        _watchedItems.value.firstOrNull { it.id == itemId }

    fun clearHistoryForActiveProfile() {
        val profileId = _activeProfile.value.id
        driver.execute(null, "DELETE FROM watched_items WHERE profile_id = ?;", 1) {
            bindString(0, profileId)
        }
        driver.execute(null, "DELETE FROM sync_queue WHERE profile_id = ?;", 1) {
            bindString(0, profileId)
        }
        reloadProfileState()
    }

    private fun upsertWatchedItem(profileId: String, item: WatchedItem) {
        driver.execute(
            null,
            """
            INSERT OR REPLACE INTO watched_items (
                profile_id, id, type, tmdb_id, title, poster_path,
                created_at_ms, updated_at_ms, status, progress,
                duration_sec, watched_duration_sec, synced_to_trakt,
                trakt_ids_json, show_tmdb_id, season_number, episode_number, show_title
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?);
            """.trimIndent(),
            18
        ) {
            bindString(0, profileId)
            bindString(1, item.id)
            bindString(2, item.type.name)
            bindLong(3, item.tmdbId.toLong())
            bindString(4, item.title)
            bindString(5, item.posterPath)
            bindLong(6, item.createdAtEpochMs)
            bindLong(7, item.updatedAtEpochMs)
            bindString(8, item.status.name)
            bindDouble(9, item.progress)
            bindLong(10, item.durationSeconds?.toLong())
            bindLong(11, item.watchedDurationSeconds?.toLong())
            bindLong(12, if (item.syncedToTrakt) 1L else 0L)
            bindString(13, item.traktIdsJson)
            bindLong(14, item.showTmdbId?.toLong())
            bindLong(15, item.seasonNumber?.toLong())
            bindLong(16, item.episodeNumber?.toLong())
            bindString(17, item.showTitle)
        }
    }

    private fun enqueueSyncOperation(
        profileId: String,
        watchedItemId: String,
        operation: SyncOperation,
        payloadJson: String
    ) {
        if (operation == SyncOperation.WATCHED) {
            // Collapse any pending PROGRESS operations for the same item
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

    fun getPendingSyncQueue(): List<SyncQueueItem> {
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
        return list
    }

    fun putCachedMetadata(key: String, payloadJson: String, ttlMillis: Long) {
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

    fun getCachedMetadata(key: String): String? {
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

    fun saveInstalledAddon(entry: InstalledAddonEntry) {
        val profileId = _activeProfile.value.id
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
        val profileId = _activeProfile.value.id
        driver.execute(
            null,
            "DELETE FROM installed_addons WHERE profile_id = ? AND addon_id = ?;",
            2
        ) {
            bindString(0, profileId)
            bindString(1, addonId)
        }
    }

    fun loadInstalledAddons(): List<InstalledAddonEntry> {
        val profileId = _activeProfile.value.id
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

    private fun reloadProfileState() {
        val profileId = _activeProfile.value.id
        val items = mutableListOf<WatchedItem>()
        driver.executeQuery(
            null,
            """
            SELECT id, type, tmdb_id, title, poster_path, created_at_ms, updated_at_ms,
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
                    val status = runCatching { WatchedStatus.valueOf(cursor.getString(7).orEmpty()) }
                        .getOrDefault(WatchedStatus.IN_PROGRESS)
                    items.add(
                        WatchedItem(
                            id = cursor.getString(0).orEmpty(),
                            type = type,
                            tmdbId = (cursor.getLong(2) ?: 0L).toInt(),
                            title = cursor.getString(3).orEmpty(),
                            posterPath = cursor.getString(4),
                            createdAtEpochMs = cursor.getLong(5) ?: 0L,
                            updatedAtEpochMs = cursor.getLong(6) ?: 0L,
                            status = status,
                            progress = cursor.getDouble(8) ?: 0.0,
                            durationSeconds = cursor.getLong(9)?.toInt(),
                            watchedDurationSeconds = cursor.getLong(10)?.toInt(),
                            syncedToTrakt = (cursor.getLong(11) ?: 0L) != 0L,
                            traktIdsJson = cursor.getString(12),
                            showTmdbId = cursor.getLong(13)?.toInt(),
                            seasonNumber = cursor.getLong(14)?.toInt(),
                            episodeNumber = cursor.getLong(15)?.toInt(),
                            showTitle = cursor.getString(16)
                        )
                    )
                }
                QueryResult.Unit
            },
            parameters = 1
        ) {
            bindString(0, profileId)
        }
        _watchedItems.value = items
        _upNextItems.value = UpNextCalculator.computeUpNext(items)
    }

    companion object {
        const val DEFAULT_PROFILE_ID = "default_profile"
    }
}

/**
 * Computes the "Rozkoukané tituly / Up Next" rail from watched history:
 * 1. In-progress movies with > 240s remaining.
 * 2. In-progress episodes (resume position).
 * 3. Next episode (`SxxE(yy+1)`) for shows whose latest episode was completed.
 */
object UpNextCalculator {
    fun computeUpNext(watchedItems: List<WatchedItem>, limit: Int = 30): List<UpNextItem> {
        val result = mutableListOf<UpNextItem>()
        val seenShows = mutableSetOf<Int>()

        for (item in watchedItems.sortedByDescending { it.updatedAtEpochMs }) {
            if (result.size >= limit) break

            if (item.type == WatchedType.MOVIE) {
                val duration = item.durationSeconds ?: 0
                val pos = item.watchedDurationSeconds ?: 0
                val remaining = duration - pos
                if (item.status == WatchedStatus.IN_PROGRESS && pos > 0 && (duration == 0 || remaining > 240)) {
                    result.add(
                        UpNextItem(
                            id = "upnext_${item.id}",
                            type = WatchedType.MOVIE,
                            tmdbId = item.tmdbId,
                            title = item.title,
                            subtitle = "Pokračovat v přehrávání (${(item.progress * 100).toInt()} %)",
                            posterUrl = item.posterPath,
                            resumePositionSeconds = pos,
                            progress = item.progress,
                            isNextEpisode = false
                        )
                    )
                }
            } else {
                val showId = item.showTmdbId ?: item.tmdbId
                if (!seenShows.add(showId)) continue

                val season = item.seasonNumber ?: 1
                val episode = item.episodeNumber ?: 1
                val showName = item.showTitle ?: item.title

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
                            posterUrl = item.posterPath,
                            resumePositionSeconds = item.watchedDurationSeconds ?: 0,
                            progress = item.progress,
                            isNextEpisode = false,
                            seasonNumber = season,
                            episodeNumber = episode
                        )
                    )
                } else {
                    val nextEp = episode + 1
                    val sStr = season.toString().padStart(2, '0')
                    val eStr = nextEp.toString().padStart(2, '0')
                    result.add(
                        UpNextItem(
                            id = "upnext_show_${showId}_s${season}_e$nextEp",
                            type = WatchedType.EPISODE,
                            tmdbId = showId,
                            showTmdbId = showId,
                            title = showName,
                            subtitle = "Další díl • S${sStr}E$eStr",
                            posterUrl = item.posterPath,
                            resumePositionSeconds = 0,
                            progress = 0.0,
                            isNextEpisode = true,
                            seasonNumber = season,
                            episodeNumber = nextEp
                        )
                    )
                }
            }
        }
        return result
    }
}
