package page.kelp.ui

import io.ktor.client.HttpClient
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import page.kelp.core.addon.AddonCapability
import page.kelp.core.addon.AddonRegistryManager
import page.kelp.core.addon.ExternalSubtitleTrack
import page.kelp.core.addon.ResolvedStream
import page.kelp.core.addon.StreamResolveRequest
import page.kelp.core.addon.StremioAddonClient
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.KelpStrings
import page.kelp.core.i18n.detectSystemLanguageCode
import page.kelp.core.model.AppProfile
import page.kelp.core.model.DataSourceType
import page.kelp.core.model.EpgProgram
import page.kelp.core.model.HomeWidgetConfig
import page.kelp.core.model.LiveChannel
import page.kelp.core.model.LiveTvSource
import page.kelp.core.model.LiveTvSourceType
import page.kelp.core.model.LibraryImportSummary
import page.kelp.core.model.M3uParser
import page.kelp.core.model.MediaList
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.Movie
import page.kelp.core.model.OfflineDownloadItem
import page.kelp.core.model.OfflineDownloadLiveProgress
import page.kelp.core.model.OfflineStorageStats
import page.kelp.core.model.StreamFilterPreferences
import page.kelp.core.model.TvEpisode
import page.kelp.core.model.TvSeason
import page.kelp.core.model.TvShow
import page.kelp.core.model.UpNextItem
import page.kelp.core.model.WatchedItem
import page.kelp.core.model.WatchedStatus
import page.kelp.core.model.WatchedType
import page.kelp.core.model.WidgetVisualType
import page.kelp.core.model.XmlTvParser
import page.kelp.core.model.XtreamCodesParser
import page.kelp.core.network.TmdbApiClient
import page.kelp.core.network.TraktApiClient
import page.kelp.core.network.TraktDeviceCodeResponse
import page.kelp.core.offline.OfflineDownloadManager
import page.kelp.core.onboarding.BlindRelayClient
import page.kelp.core.onboarding.InMemoryBlindRelayStore
import page.kelp.core.onboarding.OnboardingCatalogData
import page.kelp.core.onboarding.OnboardingSyncBundle
import page.kelp.core.onboarding.QrOnboardingSession
import page.kelp.core.platform.currentTimeMillis
import page.kelp.core.platform.getAppDataDirectoryPath
import page.kelp.core.platform.readTextFileOrNull
import page.kelp.core.platform.writeTextFile
import page.kelp.core.player.DiscordActivityPayload
import page.kelp.core.player.DiscordRichPresenceService
import page.kelp.core.player.IntroSkipClient
import page.kelp.core.player.MediaPlayerBackend
import page.kelp.core.player.NextEpisodeStreamMatcher
import page.kelp.core.player.VideoChapter
import page.kelp.core.player.createDiscordRichPresenceService
import page.kelp.core.player.createPlatformPlayerBackend
import page.kelp.core.search.ParallelStreamSearchOrchestrator
import page.kelp.core.search.StreamSearchUpdate
import page.kelp.core.search.StreamSortMode
import page.kelp.core.storage.KelpStorageRepository
import page.kelp.core.storage.createKelpSqlDriver
import page.kelp.core.sync.RemoteOpenCommand
import page.kelp.core.sync.SyncConfig
import page.kelp.core.sync.SyncCoordinator
import page.kelp.core.sync.SyncEntityType
import page.kelp.core.sync.SyncPeerInfo
import page.kelp.core.sync.SyncSharedSettings
import page.kelp.core.sync.SyncStatusUiState
import kotlin.math.ln

enum class AppScreenRoute {
    INTRO,
    WELCOME,
    PROFILE_SELECTION,
    MAIN,
    FULL_HISTORY,
    HOME_EDIT
}

enum class MainNavTab {
    HOME,
    LIVE_TV,
    LIBRARY;

    fun localizedLabel(strings: KelpStrings = KelpI18n.current): String = when (this) {
        HOME -> strings.navHome
        LIVE_TV -> strings.navLiveTv
        LIBRARY -> strings.navLibrary
    }

    val label: String
        get() = localizedLabel()
}

enum class ThemeModeStyle {
    MODERN,
    CLASSIC_MC;

    fun localizedLabel(strings: KelpStrings = KelpI18n.current): String = when (this) {
        MODERN -> strings.themeModern
        CLASSIC_MC -> strings.themeClassicMc
    }

    fun localizedSubtitle(strings: KelpStrings = KelpI18n.current): String = when (this) {
        MODERN -> strings.themeModernDesc
        CLASSIC_MC -> strings.themeClassicMcDesc
    }

    val label: String
        get() = localizedLabel()

    val subtitle: String
        get() = localizedSubtitle()
}

enum class SettingsCategory(val iconType: KelpIconType) {
    APP(KelpIconType.SETTINGS),
    PLAYER(KelpIconType.PLAY),
    ADDONS(KelpIconType.EXTENSION_ADDON),
    LOCAL_STORAGE(KelpIconType.FOLDER),
    LIVE_TV(KelpIconType.LIVE_TV),
    TRAKT(KelpIconType.CLOUD_TRAKT),
    QR_SYNC(KelpIconType.QR_CODE),
    DATA(KelpIconType.DATABASE),
    SUBTITLES(KelpIconType.SUBTITLES),
    APPEARANCE(KelpIconType.PALETTE);

    fun localizedLabel(strings: KelpStrings = KelpI18n.current): String = when (this) {
        APP -> strings.settingsCatApp
        PLAYER -> strings.settingsCatPlayer
        ADDONS -> strings.settingsCatAddonsLong
        LOCAL_STORAGE -> strings.settingsCatLocalStorage
        LIVE_TV -> strings.settingsCatLiveTvLong
        TRAKT -> "Trakt.tv"
        QR_SYNC -> strings.settingsCatQrSync
        DATA -> strings.settingsCatDataStorage
        SUBTITLES -> strings.settingsCatSubtitles
        APPEARANCE -> strings.settingsCatAppearance
    }

    val label: String
        get() = localizedLabel()
}

data class DiscoveryFeedState(
    val isLoading: Boolean = false,
    val heroItems: List<MediaSummary> = emptyList(),
    val upNext: List<UpNextItem> = emptyList(),
    val trending: List<MediaSummary> = emptyList(),
    val newlyAddedFromCatalogs: List<MediaSummary> = emptyList(),
    val popularMovies: List<MediaSummary> = emptyList(),
    val popularTv: List<MediaSummary> = emptyList(),
    val topRatedMovies: List<MediaSummary> = emptyList(),
    val topRatedTv: List<MediaSummary> = emptyList(),
    val onTheAirTv: List<MediaSummary> = emptyList(),
    val nowPlayingMovies: List<MediaSummary> = emptyList(),
    val recommended: List<MediaSummary> = emptyList()
)

sealed class StreamPickerMode {
    data object PLAY : StreamPickerMode()
    data object DOWNLOAD_SINGLE : StreamPickerMode()
    data class DOWNLOAD_SEASON_BATCH(val episodesToDownload: List<TvEpisode>) : StreamPickerMode()
    data class ASSIGN_OFFLINE_ITEM(val offlineItemId: String) : StreamPickerMode()
}

data class ContentDetailViewState(
    val summary: MediaSummary,
    val isLoading: Boolean = false,
    val movieDetail: Movie? = null,
    val tvDetail: TvShow? = null,
    val clearLogoUrl: String? = null,
    val selectedSeason: Int = 1,
    val selectedEpisode: Int = 1,
    val episodes: List<TvEpisode> = emptyList(),
    val recommendations: List<MediaSummary> = emptyList(),
    val isInWatchlist: Boolean = false,
    val isWatched: Boolean = false,
    val inCollectionIds: Set<String> = emptySet(),
    val showStreamSelectDialog: Boolean = false,
    val streamPickerMode: StreamPickerMode = StreamPickerMode.PLAY
)

data class SearchViewState(
    val isOpen: Boolean = false,
    val query: String = "",
    val isFileMode: Boolean = false,
    val isSearching: Boolean = false,
    val mediaResults: List<MediaSummary> = emptyList(),
    val fileResults: List<ResolvedStream> = emptyList(),
    val history: List<String> = emptyList()
)

data class LiveTvViewState(
    val sources: List<LiveTvSource> = emptyList(),
    val channels: List<LiveChannel> = emptyList(),
    val epgByChannel: Map<String, List<EpgProgram>> = emptyMap(),
    val selectedGroup: String = ALL_CHANNELS_GROUP,
    val isTimelineMode: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
) {
    companion object {
        const val ALL_CHANNELS_GROUP = "__KELP_ALL_CHANNELS__"
    }
}

data class NextEpisodeTarget(
    val summary: MediaSummary,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val episodeTitle: String? = null,
    val stillUrl: String? = null,
    val matchedStream: ResolvedStream? = null,
    val isSearchingStream: Boolean = false
)

@Serializable
data class KelpAppSettings(
    // Aplikace & Škálování
    val language: String = "cs-CZ",
    val themeMode: ThemeModeStyle = ThemeModeStyle.MODERN,
    val introAnimationEnabled: Boolean = true,
    val uiSoundsEnabled: Boolean = true,
    val discordRpcEnabled: Boolean = true,
    val debugModeEnabled: Boolean = false,
    val tvModeEnabled: Boolean = true,
    val autoUiScale: Boolean = true,
    val uiScalePercent: Int = 100,
    val fontScalePercent: Int = 100,
    // Přehrávač - Základní
    val playerEngine: String = "Auto (Media3 / libmpv)",
    val hwAccelerationEnabled: Boolean = true,
    val bufferSizeMb: Int = 64,
    val videoSyncMode: String = "audio",
    val hwDecMode: String = "auto",
    val renderDriver: String = "gpu",
    val audioPassthroughEnabled: Boolean = false,
    val audioPassthroughMode: String = "disabled",
    val audioExclusiveEnabled: Boolean = false,
    val hdrToneMappingEnabled: Boolean = true,
    val hdrToneMappingMode: String = "auto",
    // Přehrávač - AFR (Automatická obnovovací frekvence) & Epizody
    val autoFrameRateEnabled: Boolean = false,
    val afrTargetMode: String = "auto",
    val skipIntroEnabled: Boolean = true,
    val upNextPopupEnabled: Boolean = true,
    val autoPlayNextEpisodeEnabled: Boolean = true,
    // Přehrávač - Hardware & Rendering
    val gpuContext: String = "auto",
    val gpuApi: String = "auto",
    val videoOutput: String = "gpu",
    val hwDecCodecs: String = "all",
    val deinterlaceEnabled: Boolean = false,
    val deinterlaceMode: String = "auto",
    // Přehrávač - Cache & Demuxer
    val cacheSecs: Int = 120,
    val demuxerMaxBytesMb: Int = 150,
    val demuxerMaxBackBytesMb: Int = 75,
    // Přehrávač - Kvalita videa & Scalery
    val interpolationEnabled: Boolean = false,
    val debandEnabled: Boolean = false,
    val correctDownscalingEnabled: Boolean = true,
    val sigmoidUpscalingEnabled: Boolean = true,
    val upscalerType: String = "bilinear",
    val downscalerType: String = "bilinear",
    // Lokální úložiště, Offline & Trakt
    val localStorageEnabled: Boolean = true,
    val localFolders: List<String> = emptyList(),
    val offlineStorageDir: String = "",
    val offlineMaxConcurrentDownloads: Int = 1,
    val offlineStorageLimitGb: Int = 0,
    val autoDeleteOfflineAfterWatch: Boolean = false,
    val traktAutoSyncEnabled: Boolean = true,
    // Titulky
    val subtitleFontSizeSp: Int = 24,
    val subtitleColorHex: String = "#FFFFFF",
    val subtitleBgColorHex: String = "#000000",
    val subtitleBgOpacity: Float = 0.65f,
    val subtitleFontWeight: String = "bold",
    val subtitleTextAlign: String = "center",
    val subtitleBottomOffsetDp: Int = 48,
    val subtitlePaddingDp: Int = 12,
    val subtitleLetterSpacingSp: Float = 0.0f,
    val subtitleWordSpacingSp: Float = 0.0f,
    val subtitleLineHeightMultiplier: Float = 1.3f,
    // Mobilní nastavení (Android telefon & tablet)
    val mobileDownloadWifiOnly: Boolean = true,
    val mobilePlayerGesturesEnabled: Boolean = true,
    val mobilePlayerAutoLandscape: Boolean = true,
    val mobilePipEnabled: Boolean = true,
    // Sync metadata timestamp pro sdílená nastavení
    val sharedSettingsUpdatedAtMs: Long = 0L
)

class KelpAppController(
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    val httpClient: HttpClient = HttpClient {
        install(ContentNegotiation) {
            json(StremioAddonClient.DefaultStremioJson)
        }
    },
    inMemoryDatabase: Boolean = false
) {
    val storage: KelpStorageRepository = KelpStorageRepository(
        driver = createKelpSqlDriver(inMemory = inMemoryDatabase)
    )
    val tmdbClient = TmdbApiClient(httpClient = httpClient)
    val traktClient = TraktApiClient(httpClient = httpClient)
    val addonRegistry = AddonRegistryManager(httpClient = httpClient)
    val searchOrchestrator = ParallelStreamSearchOrchestrator(
        addonRegistry = addonRegistry,
        aliasProvider = tmdbClient
    )
    val blindRelayStore = InMemoryBlindRelayStore()
    val blindRelayClient = BlindRelayClient(
        httpClient = httpClient,
        localFallbackRelay = blindRelayStore
    )
    val playerBackend: MediaPlayerBackend = createPlatformPlayerBackend()
    val discordRpc: DiscordRichPresenceService = createDiscordRichPresenceService()

    private val _screenRoute = MutableStateFlow(AppScreenRoute.MAIN)
    val screenRoute: StateFlow<AppScreenRoute> = _screenRoute.asStateFlow()

    private val _showOnboarding = MutableStateFlow(false)
    val showOnboarding: StateFlow<Boolean> = _showOnboarding.asStateFlow()

    private val _currentTab = MutableStateFlow(MainNavTab.HOME)
    val currentTab: StateFlow<MainNavTab> = _currentTab.asStateFlow()

    private val _isSettingsOpen = MutableStateFlow(false)
    val isSettingsOpen: StateFlow<Boolean> = _isSettingsOpen.asStateFlow()

    private val _selectedSettingsCategory = MutableStateFlow(SettingsCategory.APP)
    val selectedSettingsCategory: StateFlow<SettingsCategory> = _selectedSettingsCategory.asStateFlow()

    private val _appSettings = MutableStateFlow(KelpAppSettings())
    val appSettings: StateFlow<KelpAppSettings> = _appSettings.asStateFlow()

    val offlineManager: OfflineDownloadManager = OfflineDownloadManager(
        scope = scope,
        storage = storage,
        httpClient = httpClient,
        addonRegistry = addonRegistry,
        searchOrchestrator = searchOrchestrator,
        customStorageDirProvider = { _appSettings.value.offlineStorageDir },
        maxConcurrentDownloadsProvider = { _appSettings.value.offlineMaxConcurrentDownloads },
        storageLimitGbProvider = { _appSettings.value.offlineStorageLimitGb }
    )

    private val _homeWidgets = MutableStateFlow(defaultHomeWidgets())
    val homeWidgets: StateFlow<List<HomeWidgetConfig>> = _homeWidgets.asStateFlow()

    private val _discoveryFeed = MutableStateFlow(DiscoveryFeedState(isLoading = true))
    val discoveryFeed: StateFlow<DiscoveryFeedState> = _discoveryFeed.asStateFlow()

    private val _selectedMedia = MutableStateFlow<MediaSummary?>(null)
    val selectedMedia: StateFlow<MediaSummary?> = _selectedMedia.asStateFlow()

    private val _detailState = MutableStateFlow<ContentDetailViewState?>(null)
    val detailState: StateFlow<ContentDetailViewState?> = _detailState.asStateFlow()

    private val _searchState = MutableStateFlow(SearchViewState())
    val searchState: StateFlow<SearchViewState> = _searchState.asStateFlow()

    private val _liveTvState = MutableStateFlow(LiveTvViewState())
    val liveTvState: StateFlow<LiveTvViewState> = _liveTvState.asStateFlow()

    val watchlist: StateFlow<List<MediaSummary>> = storage.watchlistItems
    val mediaLists: StateFlow<List<MediaList>> = storage.mediaLists
    val mediaListItemsByListId: StateFlow<Map<String, List<MediaSummary>>> = storage.mediaListItemsByListId
    val offlineDownloads: StateFlow<List<OfflineDownloadItem>> = offlineManager.downloads
    val offlineLiveProgress: StateFlow<Map<String, OfflineDownloadLiveProgress>> = offlineManager.liveProgress
    val offlineStorageStats: StateFlow<OfflineStorageStats> = offlineManager.storageStats

    private val _libraryStatusMessage = MutableStateFlow<String?>(null)
    val libraryStatusMessage: StateFlow<String?> = _libraryStatusMessage.asStateFlow()

    private val _streamSearchState = MutableStateFlow<StreamSearchUpdate?>(null)
    val streamSearchState: StateFlow<StreamSearchUpdate?> = _streamSearchState.asStateFlow()

    private val _streamPickerSortMode = MutableStateFlow(StreamSortMode.RECOMMENDED)
    val streamPickerSortMode: StateFlow<StreamSortMode> = _streamPickerSortMode.asStateFlow()

    fun setStreamPickerSortMode(mode: StreamSortMode) {
        _streamPickerSortMode.value = mode
    }

    private val _activeStream = MutableStateFlow<ResolvedStream?>(null)
    val activeStream: StateFlow<ResolvedStream?> = _activeStream.asStateFlow()

    private val _nextEpisodeTarget = MutableStateFlow<NextEpisodeTarget?>(null)
    val nextEpisodeTarget: StateFlow<NextEpisodeTarget?> = _nextEpisodeTarget.asStateFlow()

    private val _qrSession = MutableStateFlow(QrOnboardingSession.generate())
    val qrSession: StateFlow<QrOnboardingSession> = _qrSession.asStateFlow()

    private val _qrSyncStatusMessage = MutableStateFlow(KelpI18n.current.qrLegacyPrompt)
    val qrSyncStatusMessage: StateFlow<String> = _qrSyncStatusMessage.asStateFlow()

    private val _traktDeviceCode = MutableStateFlow<TraktDeviceCodeResponse?>(null)
    val traktDeviceCode: StateFlow<TraktDeviceCodeResponse?> = _traktDeviceCode.asStateFlow()

    private val _traktStatusMessage = MutableStateFlow<String?>(null)
    val traktStatusMessage: StateFlow<String?> = _traktStatusMessage.asStateFlow()

    private var liveTvSourcesUpdatedAtMs: Long = 0L

    val syncCoordinator: SyncCoordinator = SyncCoordinator(
        scope = scope,
        storage = storage,
        httpClient = httpClient,
        liveTvSourcesProvider = { _liveTvState.value.sources to liveTvSourcesUpdatedAtMs },
        sharedSettingsProvider = {
            val s = _appSettings.value
            SyncSharedSettings(
                updatedAtEpochMs = s.sharedSettingsUpdatedAtMs,
                language = s.language,
                subtitleFontSizeSp = s.subtitleFontSizeSp,
                subtitleColorHex = s.subtitleColorHex,
                subtitleBgColorHex = s.subtitleBgColorHex,
                subtitleBgOpacity = s.subtitleBgOpacity,
                subtitleFontWeight = s.subtitleFontWeight,
                subtitleBottomOffsetDp = s.subtitleBottomOffsetDp,
                skipIntroEnabled = s.skipIntroEnabled,
                upNextPopupEnabled = s.upNextPopupEnabled,
                autoPlayNextEpisodeEnabled = s.autoPlayNextEpisodeEnabled
            )
        },
        onRemoteLiveTvSourcesApplied = { syncedSources, updatedAt ->
            liveTvSourcesUpdatedAtMs = updatedAt
            _liveTvState.value = _liveTvState.value.copy(sources = syncedSources, errorMessage = null)
            persistLiveTvSources(syncedSources)
            if (syncedSources.isNotEmpty()) {
                refreshAllLiveTvSources()
            }
        },
        onRemoteSharedSettingsApplied = { shared ->
            val current = _appSettings.value
            val merged = current.copy(
                language = shared.language,
                subtitleFontSizeSp = shared.subtitleFontSizeSp,
                subtitleColorHex = shared.subtitleColorHex,
                subtitleBgColorHex = shared.subtitleBgColorHex,
                subtitleBgOpacity = shared.subtitleBgOpacity,
                subtitleFontWeight = shared.subtitleFontWeight,
                subtitleBottomOffsetDp = shared.subtitleBottomOffsetDp,
                skipIntroEnabled = shared.skipIntroEnabled,
                upNextPopupEnabled = shared.upNextPopupEnabled,
                autoPlayNextEpisodeEnabled = shared.autoPlayNextEpisodeEnabled,
                sharedSettingsUpdatedAtMs = shared.updatedAtEpochMs
            )
            _appSettings.value = merged
            KelpI18n.setLanguageCode(merged.language)
            tmdbClient.language = merged.language
            persistSettings(merged)
            if (current.language != merged.language) {
                _homeWidgets.value = defaultHomeWidgets()
                refreshDiscoveryFeeds()
            }
        },
        onAddonsReloadRequested = {
            scope.launch {
                val persisted = storage.loadInstalledAddons()
                addonRegistry.restorePersistedAddons(persisted)
            }
        }
    )
    val syncConfig: StateFlow<SyncConfig> = syncCoordinator.config
    val syncStatus: StateFlow<SyncStatusUiState> = syncCoordinator.status
    val syncPeers: StateFlow<List<SyncPeerInfo>> = syncCoordinator.peers
    val incomingRemoteOpen: StateFlow<RemoteOpenCommand?> = syncCoordinator.incomingRemoteOpen

    private var discoveryJob: Job? = null
    private var detailJob: Job? = null
    private var seasonJob: Job? = null
    private var streamSearchJob: Job? = null
    private var searchJob: Job? = null
    private var playbackJob: Job? = null
    private var nextEpisodeJob: Job? = null
    private var liveTvJob: Job? = null

    init {
        addonRegistry.onAddonSaved = { entry ->
            storage.saveInstalledAddon(entry)
        }
        addonRegistry.onAddonRemoved = { addonId ->
            storage.deleteInstalledAddon(addonId)
        }

        var hasSavedSettings = false
        storage.getCachedMetadata("kelp_app_settings")?.let { rawSettings ->
            hasSavedSettings = true
            runCatching {
                StremioAddonClient.DefaultStremioJson.decodeFromString(KelpAppSettings.serializer(), rawSettings)
            }.getOrNull()?.let { savedSettings ->
                _appSettings.value = savedSettings
                KelpI18n.setLanguageCode(savedSettings.language)
                tmdbClient.language = savedSettings.language
            }
        }
        if (!hasSavedSettings && !inMemoryDatabase) {
            val detectedLang = detectSystemLanguageCode()
            val initialSettings = _appSettings.value.copy(language = detectedLang)
            _appSettings.value = initialSettings
            KelpI18n.setLanguageCode(detectedLang)
            tmdbClient.language = detectedLang
        } else if (!hasSavedSettings) {
            KelpI18n.setLanguageCode(_appSettings.value.language)
            tmdbClient.language = _appSettings.value.language
        }

        storage.getCachedMetadata("kelp_search_history")?.let { rawHistory ->
            runCatching {
                StremioAddonClient.DefaultStremioJson.decodeFromString(
                    ListSerializer(String.serializer()),
                    rawHistory
                )
            }.getOrNull()?.let { savedHistory ->
                _searchState.value = _searchState.value.copy(history = savedHistory)
            }
        }

        storage.getCachedMetadata("kelp_livetv_sources")?.let { rawSources ->
            runCatching {
                StremioAddonClient.DefaultStremioJson.decodeFromString(
                    ListSerializer(LiveTvSource.serializer()),
                    rawSources
                )
            }.getOrNull()?.let { savedSources ->
                _liveTvState.value = _liveTvState.value.copy(sources = savedSources)
                if (savedSources.isNotEmpty()) {
                    refreshAllLiveTvSources()
                }
            }
        }

        val onboardingCompletedFlag = storage.getCachedMetadata(ONBOARDING_COMPLETED_CACHE_KEY) == "1"
        val shouldDisplayOnboarding = OnboardingCatalogData.shouldShowOnStartup(
            explicitlyCompleted = onboardingCompletedFlag,
            hasSavedSettings = hasSavedSettings,
            hasInstalledAddons = storage.loadInstalledAddons().isNotEmpty(),
            hasSyncConfigured = syncCoordinator.config.value.isConfigured,
            hasWatchedHistory = storage.watchedItems.value.isNotEmpty(),
            hasLiveTvSources = _liveTvState.value.sources.isNotEmpty(),
            profileCount = storage.profiles.value.size
        )
        _showOnboarding.value = shouldDisplayOnboarding
        if (!shouldDisplayOnboarding && !onboardingCompletedFlag) {
            storage.putCachedMetadata(ONBOARDING_COMPLETED_CACHE_KEY, "1", ttlMillis = 3650L * 24 * 3600 * 1000)
        }

        scope.launch {
            storage.activeProfile.collect {
                val persistedAddons = storage.loadInstalledAddons()
                addonRegistry.restorePersistedAddons(persistedAddons)
                offlineManager.refreshStorageStats()
                refreshDiscoveryFeeds()
            }
        }
        scope.launch {
            storage.upNextItems.collect { upNextList ->
                _discoveryFeed.value = _discoveryFeed.value.copy(upNext = upNextList)
            }
        }

        storage.onSyncableDataMutated = {
            syncCoordinator.scheduleAutoSync()
        }
        syncCoordinator.startIfEnabled()
    }

    private fun persistSettings(settings: KelpAppSettings) {
        runCatching {
            val serialized = StremioAddonClient.DefaultStremioJson.encodeToString(
                KelpAppSettings.serializer(),
                settings
            )
            storage.putCachedMetadata("kelp_app_settings", serialized, ttlMillis = 3650L * 24 * 3600 * 1000)
        }
    }

    fun updateSettings(transform: (KelpAppSettings) -> KelpAppSettings) {
        val previous = _appSettings.value
        val candidate = transform(previous)
        val sharedChanged = previous.language != candidate.language ||
            previous.subtitleFontSizeSp != candidate.subtitleFontSizeSp ||
            previous.subtitleColorHex != candidate.subtitleColorHex ||
            previous.subtitleBgColorHex != candidate.subtitleBgColorHex ||
            previous.subtitleBgOpacity != candidate.subtitleBgOpacity ||
            previous.subtitleFontWeight != candidate.subtitleFontWeight ||
            previous.subtitleBottomOffsetDp != candidate.subtitleBottomOffsetDp ||
            previous.skipIntroEnabled != candidate.skipIntroEnabled ||
            previous.upNextPopupEnabled != candidate.upNextPopupEnabled ||
            previous.autoPlayNextEpisodeEnabled != candidate.autoPlayNextEpisodeEnabled
        val updated = if (sharedChanged) {
            candidate.copy(sharedSettingsUpdatedAtMs = currentTimeMillis())
        } else {
            candidate
        }
        _appSettings.value = updated
        KelpI18n.setLanguageCode(updated.language)
        tmdbClient.language = updated.language
        persistSettings(updated)
        if (sharedChanged) {
            syncCoordinator.scheduleAutoSync()
        }
        if (previous.language != updated.language) {
            _homeWidgets.value = defaultHomeWidgets()
            refreshDiscoveryFeeds()
        }
        if (previous.offlineStorageDir != updated.offlineStorageDir) {
            offlineManager.refreshStorageStats()
        }
    }

    fun navigateToRoute(route: AppScreenRoute) {
        _screenRoute.value = route
    }

    fun selectTab(tab: MainNavTab) {
        _currentTab.value = tab
        _isSettingsOpen.value = false
        _searchState.value = _searchState.value.copy(isOpen = false)
    }

    fun openSearch() {
        _searchState.value = _searchState.value.copy(isOpen = true)
        _isSettingsOpen.value = false
    }

    fun closeSearch() {
        _searchState.value = _searchState.value.copy(isOpen = false)
    }

    fun openSettings(category: SettingsCategory = SettingsCategory.APP) {
        _selectedSettingsCategory.value = category
        _isSettingsOpen.value = true
        _searchState.value = _searchState.value.copy(isOpen = false)
    }

    fun closeSettings() {
        _isSettingsOpen.value = false
    }

    fun selectSettingsCategory(category: SettingsCategory) {
        _selectedSettingsCategory.value = category
    }

    fun refreshDiscoveryFeeds() {
        discoveryJob?.cancel()
        discoveryJob = scope.launch {
            _discoveryFeed.value = _discoveryFeed.value.copy(isLoading = true)

            coroutineScope {
                val trendingMoviesDef = async {
                    runCatching { tmdbClient.fetchTrendingMovies(page = 1).map { it.toSummary() } }.getOrDefault(emptyList())
                }
                val trendingTvDef = async {
                    runCatching { tmdbClient.fetchTrendingTv(page = 1).map { it.toSummary() } }.getOrDefault(emptyList())
                }
                val popMoviesDef = async {
                    runCatching { tmdbClient.fetchPopularMovies(page = 1).map { it.toSummary() } }.getOrDefault(emptyList())
                }
                val popTvDef = async {
                    runCatching { tmdbClient.fetchPopularTv(page = 1).map { it.toSummary() } }.getOrDefault(emptyList())
                }
                val topMoviesDef = async {
                    runCatching { tmdbClient.fetchTopRatedMovies(page = 1).map { it.toSummary() } }.getOrDefault(emptyList())
                }
                val topTvDef = async {
                    runCatching { tmdbClient.fetchTopRatedTv(page = 1).map { it.toSummary() } }.getOrDefault(emptyList())
                }
                val nowPlayingDef = async {
                    runCatching { tmdbClient.fetchNowPlayingMovies(page = 1).map { it.toSummary() } }.getOrDefault(emptyList())
                }
                val onTheAirDef = async {
                    runCatching { tmdbClient.fetchOnTheAirTv(page = 1).map { it.toSummary() } }.getOrDefault(emptyList())
                }
                val catalogAddonsDef = async {
                    val catalogAddons = addonRegistry.getActiveResolvers().filter {
                        AddonCapability.CATALOG in it.manifest.capabilities
                    }
                    catalogAddons.flatMap { provider ->
                        runCatching { provider.fetchCatalog(MediaType.MOVIE, catalogId = "top") }.getOrDefault(emptyList())
                    }.take(20)
                }

                val trendingMovies = trendingMoviesDef.await()
                val trendingTv = trendingTvDef.await()
                val combinedTrending = (trendingMovies + trendingTv)
                    .sortedByDescending { it.voteAverage }
                    .ifEmpty { fallbackDiscoveryCatalog() }

                val popMovies = popMoviesDef.await()
                    .ifEmpty { fallbackDiscoveryCatalog().filter { it.type == MediaType.MOVIE } }
                val popTv = popTvDef.await()
                    .ifEmpty { fallbackDiscoveryCatalog().filter { it.type == MediaType.SERIES } }
                val topMovies = topMoviesDef.await().ifEmpty { popMovies }
                val topTv = topTvDef.await().ifEmpty { popTv }
                val nowPlaying = nowPlayingDef.await().ifEmpty { popMovies }
                val onTheAir = onTheAirDef.await().ifEmpty { popTv }
                val fromCatalogs = catalogAddonsDef.await().ifEmpty { nowPlaying.take(20) }

                val recommended = (topTv.take(10) + topMovies.take(10)).ifEmpty { fallbackDiscoveryCatalog() }
                val heroCandidates = combinedTrending.filter { !it.backdropUrl.isNullOrBlank() }
                    .ifEmpty { combinedTrending }
                    .take(6)

                _discoveryFeed.value = DiscoveryFeedState(
                    isLoading = false,
                    heroItems = heroCandidates,
                    upNext = storage.upNextItems.value,
                    trending = combinedTrending.take(20),
                    newlyAddedFromCatalogs = fromCatalogs,
                    popularMovies = popMovies.take(20),
                    popularTv = popTv.take(20),
                    topRatedMovies = topMovies.take(20),
                    topRatedTv = topTv.take(20),
                    onTheAirTv = onTheAir.take(20),
                    nowPlayingMovies = nowPlaying.take(20),
                    recommended = recommended
                )
            }
        }
    }

    fun openMediaDetail(summary: MediaSummary, season: Int = 1, episode: Int = 1, autoOpenStreamDialog: Boolean = false) {
        detailJob?.cancel()
        seasonJob?.cancel()
        _selectedMedia.value = summary
        val inList = storage.watchlistItems.value.any { it.id == summary.id }
        val inCollections = storage.getListIdsContainingMedia(summary.id)
        val targetId = summary.tmdbId ?: summary.id.hashCode()
        val latestSeriesProgress = if (summary.type == MediaType.SERIES && season == 1 && episode == 1) {
            storage.watchedItems.value
                .filter { it.type == WatchedType.EPISODE && (it.showTmdbId == targetId || it.tmdbId == targetId) }
                .maxByOrNull { it.updatedAtEpochMs }
        } else null
        val offlineShowItems = if (summary.type == MediaType.SERIES) {
            offlineManager.getCompletedOfflineItemsForShow(targetId)
        } else {
            emptyList()
        }
        val initialSeason = latestSeriesProgress?.seasonNumber
            ?: (if (season == 1 && offlineShowItems.isNotEmpty() && offlineShowItems.none { it.seasonNumber == 1 }) {
                offlineShowItems.firstOrNull()?.seasonNumber ?: 1
            } else season)
        val initialEpisode = latestSeriesProgress?.episodeNumber ?: episode

        val watchedKey = if (summary.type == MediaType.MOVIE) {
            WatchedItem.movieId(targetId)
        } else {
            WatchedItem.episodeId(targetId, initialSeason, initialEpisode)
        }
        val isWatched = storage.watchedItems.value.any { it.id == watchedKey && it.status == WatchedStatus.WATCHED }
        val offlineMovie = if (summary.type == MediaType.MOVIE) {
            offlineManager.getCompletedOfflineItem(MediaType.MOVIE, targetId)
        } else null
        val localLogoUri = (offlineMovie?.localClearLogoPath ?: offlineShowItems.firstOrNull()?.localClearLogoPath)
            ?.let { OfflineDownloadItem.toFileUri(it) }
        val cachedClearLogo = summary.tmdbId?.let { tmdbClient.getCachedClearLogoUrl(summary.type, it) } ?: localLogoUri

        // Seed immediate offline detail/episodes so opening detail works seamlessly with zero internet
        val initialOfflineMovieDetail = offlineMovie?.let { buildOfflineMovieDetail(it) }
        val initialOfflineTvDetail = if (offlineShowItems.isNotEmpty()) buildOfflineTvShowDetail(offlineShowItems) else null
        val initialOfflineEpisodes = if (offlineShowItems.isNotEmpty()) {
            buildOfflineSeasonEpisodes(offlineShowItems, initialSeason)
        } else emptyList()

        _detailState.value = ContentDetailViewState(
            summary = summary,
            isLoading = true,
            movieDetail = initialOfflineMovieDetail,
            tvDetail = initialOfflineTvDetail,
            clearLogoUrl = cachedClearLogo,
            selectedSeason = initialSeason,
            selectedEpisode = initialEpisode,
            episodes = initialOfflineEpisodes,
            isInWatchlist = inList,
            isWatched = isWatched,
            inCollectionIds = inCollections,
            showStreamSelectDialog = autoOpenStreamDialog,
            streamPickerMode = StreamPickerMode.PLAY
        )

        if (autoOpenStreamDialog) {
            triggerParallelStreamSearch(summary, initialSeason, initialEpisode)
        }

        val tmdbId = summary.tmdbId ?: run {
            _detailState.value = _detailState.value?.copy(isLoading = false)
            return
        }
        detailJob = scope.launch {
            coroutineScope {
                val clearLogoDef = async { runCatching { tmdbClient.fetchClearLogoUrl(summary.type, tmdbId) }.getOrNull() }
                if (summary.type == MediaType.MOVIE) {
                    val movieDef = async { runCatching { tmdbClient.fetchMovieDetails(tmdbId) }.getOrNull() }
                    val recsDef = async { runCatching { tmdbClient.fetchMovieRecommendations(tmdbId).map { it.toSummary() } }.getOrDefault(emptyList()) }
                    val clearLogo = clearLogoDef.await() ?: localLogoUri
                    val movie = movieDef.await() ?: initialOfflineMovieDetail
                    val recs = recsDef.await()
                    val resolvedSummary = movie?.toSummary() ?: offlineMovie?.toMediaSummary() ?: summary
                    _detailState.value = _detailState.value?.copy(
                        isLoading = false,
                        movieDetail = movie,
                        clearLogoUrl = clearLogo,
                        recommendations = recs.ifEmpty { _discoveryFeed.value.popularMovies.take(12) },
                        summary = resolvedSummary
                    )
                } else {
                    val tvDef = async { runCatching { tmdbClient.fetchTvDetails(tmdbId) }.getOrNull() }
                    val recsDef = async { runCatching { tmdbClient.fetchTvRecommendations(tmdbId).map { it.toSummary() } }.getOrDefault(emptyList()) }
                    val tv = tvDef.await() ?: initialOfflineTvDetail
                    val validSeasons = tv?.seasons?.filter { it.seasonNumber > 0 }.orEmpty()
                    val resolvedSeasonNum = if (validSeasons.any { it.seasonNumber == initialSeason }) {
                        initialSeason
                    } else {
                        validSeasons.firstOrNull()?.seasonNumber ?: initialSeason
                    }
                    val fetchedEps = runCatching { tmdbClient.fetchSeasonEpisodes(tmdbId, resolvedSeasonNum) }.getOrDefault(emptyList())
                    val eps = fetchedEps.ifEmpty { buildOfflineSeasonEpisodes(offlineShowItems, resolvedSeasonNum) }
                    val clearLogo = clearLogoDef.await() ?: localLogoUri
                    val recs = recsDef.await()
                    val resolvedSummary = tv?.toSummary() ?: offlineShowItems.firstOrNull()?.toMediaSummary() ?: summary
                    _detailState.value = _detailState.value?.copy(
                        isLoading = false,
                        tvDetail = tv,
                        clearLogoUrl = clearLogo,
                        selectedSeason = resolvedSeasonNum,
                        selectedEpisode = initialEpisode,
                        episodes = eps,
                        recommendations = recs.ifEmpty { _discoveryFeed.value.popularTv.take(12) },
                        summary = resolvedSummary
                    )
                }
            }
        }
    }

    private fun buildOfflineMovieDetail(item: OfflineDownloadItem): Movie = Movie(
        id = item.tmdbId,
        title = item.title,
        originalTitle = item.originalTitle,
        posterPath = item.localPosterPath?.let { OfflineDownloadItem.toFileUri(it) } ?: item.remotePosterUrl,
        backdropPath = item.localBackdropPath?.let { OfflineDownloadItem.toFileUri(it) } ?: item.remoteBackdropUrl,
        logoPath = item.localClearLogoPath?.let { OfflineDownloadItem.toFileUri(it) },
        overview = item.overview,
        releaseDate = if (item.year.isNotBlank()) "${item.year}-01-01" else null,
        imdbId = item.imdbId,
        voteAverage = item.voteAverage,
        genres = item.genres,
        runtime = item.runtimeMinutes
    )

    private fun buildOfflineTvShowDetail(items: List<OfflineDownloadItem>): TvShow {
        val first = items.first()
        val seasons = items
            .groupBy { it.seasonNumber ?: 1 }
            .toSortedMap()
            .map { (seasonNum, eps) ->
                TvSeason(
                    id = seasonNum,
                    seasonNumber = seasonNum,
                    name = KelpI18n.current.seasonNumberLabel(seasonNum),
                    episodeCount = eps.size
                )
            }
        return TvShow(
            id = first.tmdbId,
            name = first.showTitle ?: first.title,
            originalName = first.originalTitle,
            posterPath = first.localPosterPath?.let { OfflineDownloadItem.toFileUri(it) } ?: first.remotePosterUrl,
            backdropPath = first.localBackdropPath?.let { OfflineDownloadItem.toFileUri(it) } ?: first.remoteBackdropUrl,
            logoPath = first.localClearLogoPath?.let { OfflineDownloadItem.toFileUri(it) },
            overview = first.overview,
            firstAirDate = if (first.year.isNotBlank()) "${first.year}-01-01" else null,
            voteAverage = first.voteAverage,
            genres = first.genres,
            seasons = seasons
        )
    }

    private fun buildOfflineSeasonEpisodes(items: List<OfflineDownloadItem>, seasonNumber: Int): List<TvEpisode> =
        items
            .filter { (it.seasonNumber ?: 1) == seasonNumber }
            .sortedBy { it.episodeNumber ?: 0 }
            .map { ep ->
                TvEpisode(
                    id = (ep.tmdbId * 10000) + ((ep.seasonNumber ?: 1) * 100) + (ep.episodeNumber ?: 1),
                    episodeNumber = ep.episodeNumber ?: 1,
                    seasonNumber = ep.seasonNumber ?: 1,
                    name = ep.episodeTitle ?: KelpI18n.current.episodeNumberLabel(ep.episodeNumber ?: 1),
                    overview = ep.episodeOverview.orEmpty(),
                    stillPath = ep.localStillPath?.let { OfflineDownloadItem.toFileUri(it) } ?: ep.remoteStillUrl,
                    runtime = ep.runtimeMinutes
                )
            }

    fun selectSeasonInDetail(seasonNumber: Int) {
        val current = _detailState.value ?: return
        val tmdbId = current.summary.tmdbId ?: return
        seasonJob?.cancel()
        _detailState.value = current.copy(selectedSeason = seasonNumber, isLoading = true)
        seasonJob = scope.launch {
            val fetched = runCatching { tmdbClient.fetchSeasonEpisodes(tmdbId, seasonNumber) }.getOrDefault(emptyList())
            val eps = fetched.ifEmpty {
                buildOfflineSeasonEpisodes(offlineManager.getCompletedOfflineItemsForShow(tmdbId), seasonNumber)
            }
            _detailState.value = _detailState.value?.copy(
                isLoading = false,
                selectedSeason = seasonNumber,
                episodes = eps
            )
        }
    }

    fun openStreamSelectModal(
        season: Int = 1,
        episode: Int = 1,
        mode: StreamPickerMode = StreamPickerMode.PLAY
    ) {
        val current = _detailState.value ?: return
        // TODO(auto-select): Once an "Automatic stream selection" setting is added in the future,
        // PLAY mode can optionally run `triggerParallelStreamSearch` in the background and directly
        // invoke `playResolvedStream(bestStream)` using the top-ranked non-CAM result instead of
        // opening the modal (falling back to the modal if no suitable stream matches).
        _detailState.value = current.copy(
            selectedSeason = season,
            selectedEpisode = episode,
            showStreamSelectDialog = true,
            streamPickerMode = mode
        )
        triggerParallelStreamSearch(current.summary, season, episode)
    }

    fun openDownloadPickerForCurrentDetail(season: Int = 1, episode: Int = 1) {
        openStreamSelectModal(season = season, episode = episode, mode = StreamPickerMode.DOWNLOAD_SINGLE)
    }

    fun openSeasonBatchDownloadPicker(episodesToDownload: List<TvEpisode>) {
        if (episodesToDownload.isEmpty()) return
        val firstEp = episodesToDownload.minByOrNull { it.episodeNumber } ?: episodesToDownload.first()
        openStreamSelectModal(
            season = firstEp.seasonNumber,
            episode = firstEp.episodeNumber,
            mode = StreamPickerMode.DOWNLOAD_SEASON_BATCH(episodesToDownload)
        )
    }

    fun openSeasonBatchDownloadPickerForSeason(
        seasonNumber: Int,
        unwatchedOnly: Boolean = false,
        maxCount: Int? = null
    ) {
        val current = _detailState.value ?: return
        val tmdbId = current.summary.tmdbId ?: return
        scope.launch {
            val eps = if (current.selectedSeason == seasonNumber && current.episodes.isNotEmpty()) {
                current.episodes
            } else {
                val fetched = runCatching { tmdbClient.fetchSeasonEpisodes(tmdbId, seasonNumber) }.getOrDefault(emptyList())
                fetched.ifEmpty {
                    buildOfflineSeasonEpisodes(offlineManager.getCompletedOfflineItemsForShow(tmdbId), seasonNumber)
                }
            }
            if (eps.isEmpty()) {
                _libraryStatusMessage.value = KelpI18n.current.detailNoEpisodesFoundForSeason(seasonNumber)
                return@launch
            }
            val watchedEpNums = storage.watchedItems.value
                .filter {
                    it.type == WatchedType.EPISODE &&
                        (it.showTmdbId == tmdbId || it.tmdbId == tmdbId) &&
                        it.seasonNumber == seasonNumber &&
                        it.status == WatchedStatus.WATCHED
                }
                .mapNotNull { it.episodeNumber }
                .toSet()
            var target = if (unwatchedOnly) eps.filter { it.episodeNumber !in watchedEpNums } else eps
            if (maxCount != null && maxCount > 0) {
                target = target.take(maxCount)
            }
            if (target.isEmpty()) {
                _libraryStatusMessage.value = KelpI18n.current.detailNoUnwatchedInSeason(seasonNumber)
                return@launch
            }
            _detailState.value = _detailState.value?.copy(
                selectedSeason = seasonNumber,
                episodes = eps
            )
            openSeasonBatchDownloadPicker(target)
        }
    }

    fun toggleSeasonWatchedByNumber(seasonNumber: Int, markAsWatched: Boolean) {
        val current = _detailState.value ?: return
        val tmdbId = current.summary.tmdbId ?: return
        if (!markAsWatched) {
            markSeasonUnwatched(tmdbId, seasonNumber)
            return
        }
        scope.launch {
            val eps = if (current.selectedSeason == seasonNumber && current.episodes.isNotEmpty()) {
                current.episodes
            } else {
                val fetched = runCatching { tmdbClient.fetchSeasonEpisodes(tmdbId, seasonNumber) }.getOrDefault(emptyList())
                fetched.ifEmpty {
                    val count = current.tvDetail?.seasons?.firstOrNull { it.seasonNumber == seasonNumber }?.episodeCount ?: 0
                    (1..count).map { num -> TvEpisode(episodeNumber = num, seasonNumber = seasonNumber, name = KelpI18n.current.episodeNumberLabel(num)) }
                }
            }
            if (eps.isNotEmpty()) {
                markSeasonWatched(
                    showTmdbId = tmdbId,
                    showTitle = current.summary.title,
                    posterPath = current.summary.posterUrl,
                    seasonNumber = seasonNumber,
                    episodes = eps
                )
            }
        }
    }

    fun openStreamPickerForOfflineAssignment(item: OfflineDownloadItem) {
        val summary = item.toMediaSummary()
        val s = item.seasonNumber ?: 1
        val e = item.episodeNumber ?: 1
        openMediaDetail(summary, season = s, episode = e, autoOpenStreamDialog = false)
        _detailState.value = _detailState.value?.copy(
            selectedSeason = s,
            selectedEpisode = e,
            showStreamSelectDialog = true,
            streamPickerMode = StreamPickerMode.ASSIGN_OFFLINE_ITEM(item.id)
        )
        triggerParallelStreamSearch(summary, s, e)
    }

    fun onStreamSelectedInPicker(stream: ResolvedStream) {
        val detail = _detailState.value ?: return
        when (val mode = detail.streamPickerMode) {
            StreamPickerMode.PLAY -> {
                startPlayback(
                    summary = detail.summary,
                    stream = stream,
                    season = detail.selectedSeason,
                    episode = detail.selectedEpisode
                )
            }

            StreamPickerMode.DOWNLOAD_SINGLE -> {
                enqueueDownloadFromDetail(stream, detail.selectedSeason, detail.selectedEpisode)
                closeStreamSelectModal()
            }

            is StreamPickerMode.DOWNLOAD_SEASON_BATCH -> {
                val enqueued = offlineManager.enqueueSeasonBatchDownload(
                    summary = detail.summary,
                    referenceStream = stream,
                    seasonNumber = detail.selectedSeason,
                    episodes = mode.episodesToDownload,
                    tvDetail = detail.tvDetail,
                    clearLogoUrl = detail.clearLogoUrl,
                    referenceEpisodeNumber = detail.selectedEpisode
                )
                _libraryStatusMessage.value = KelpI18n.current.offlineToastBatchEnqueued(
                    count = enqueued.size,
                    title = detail.summary.title,
                    season = detail.selectedSeason
                )
                closeStreamSelectModal()
            }

            is StreamPickerMode.ASSIGN_OFFLINE_ITEM -> {
                offlineManager.assignStreamAndStart(mode.offlineItemId, stream)
                _libraryStatusMessage.value = KelpI18n.current.offlineToastSourceAssigned
                closeStreamSelectModal()
            }
        }
    }

    fun enqueueDownloadFromDetail(
        stream: ResolvedStream,
        season: Int = _detailState.value?.selectedSeason ?: 1,
        episode: Int = _detailState.value?.selectedEpisode ?: 1
    ) {
        val detail = _detailState.value ?: return
        if (detail.summary.type == MediaType.MOVIE) {
            offlineManager.enqueueMovieDownload(
                summary = detail.summary,
                stream = stream,
                movieDetail = detail.movieDetail,
                clearLogoUrl = detail.clearLogoUrl
            )
            _libraryStatusMessage.value = KelpI18n.current.offlineToastMovieEnqueued(detail.summary.title)
        } else {
            val epObj = detail.episodes.firstOrNull { it.episodeNumber == episode }
            offlineManager.enqueueEpisodeDownload(
                summary = detail.summary,
                stream = stream,
                seasonNumber = season,
                episodeNumber = episode,
                episode = epObj,
                tvDetail = detail.tvDetail,
                clearLogoUrl = detail.clearLogoUrl
            )
            val tag = "S${season.toString().padStart(2, '0')}E${episode.toString().padStart(2, '0')}"
            _libraryStatusMessage.value = KelpI18n.current.offlineToastEpisodeEnqueued(detail.summary.title, tag)
        }
    }

    fun getCompletedOfflineItem(
        mediaType: MediaType,
        tmdbId: Int,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null
    ): OfflineDownloadItem? = offlineManager.getCompletedOfflineItem(mediaType, tmdbId, seasonNumber, episodeNumber)

    fun playOfflineItemDirectly(item: OfflineDownloadItem) {
        if (!item.isCompleted) return
        val summary = item.toMediaSummary()
        startPlayback(
            summary = summary,
            stream = item.toResolvedOfflineStream(),
            season = item.seasonNumber ?: 1,
            episode = item.episodeNumber ?: 1
        )
    }

    fun playOfflineOrOpenPicker(summary: MediaSummary, season: Int = 1, episode: Int = 1) {
        val tmdbId = summary.tmdbId ?: summary.id.hashCode()
        val offline = offlineManager.getCompletedOfflineItem(
            mediaType = summary.type,
            tmdbId = tmdbId,
            seasonNumber = if (summary.type == MediaType.SERIES) season else null,
            episodeNumber = if (summary.type == MediaType.SERIES) episode else null
        )
        if (offline != null) {
            startPlayback(summary, offline.toResolvedOfflineStream(), season, episode)
        } else {
            openStreamSelectModal(season, episode, StreamPickerMode.PLAY)
        }
    }

    fun closeStreamSelectModal() {
        streamSearchJob?.cancel()
        streamSearchJob = null
        _detailState.value = _detailState.value?.copy(
            showStreamSelectDialog = false,
            streamPickerMode = StreamPickerMode.PLAY
        )
    }

    fun closeMediaDetail() {
        detailJob?.cancel()
        seasonJob?.cancel()
        streamSearchJob?.cancel()
        detailJob = null
        seasonJob = null
        streamSearchJob = null
        _selectedMedia.value = null
        _detailState.value = null
        _streamSearchState.value = null
    }

    fun toggleWatchlist(summary: MediaSummary) {
        val nowInWatchlist = storage.toggleWatchlistItem(summary)
        if (_detailState.value?.summary?.id == summary.id) {
            _detailState.value = _detailState.value?.copy(isInWatchlist = nowInWatchlist)
        }
    }

    fun createCollection(name: String, description: String? = null): MediaList =
        storage.createMediaList(name, description)

    fun renameCollection(listId: String, newName: String, newDescription: String? = null) {
        storage.renameMediaList(listId, newName, newDescription)
    }

    fun deleteCollection(listId: String) {
        storage.deleteMediaList(listId)
    }

    fun toggleMediaInCollection(listId: String, summary: MediaSummary): Boolean {
        val added = storage.toggleMediaInList(listId, summary)
        if (_detailState.value?.summary?.id == summary.id) {
            _detailState.value = _detailState.value?.copy(
                inCollectionIds = storage.getListIdsContainingMedia(summary.id)
            )
        }
        return added
    }

    fun clearWatchHistory() {
        storage.clearHistoryForActiveProfile()
    }

    fun removeWatchedItem(itemId: String) {
        storage.removeWatchedItem(itemId)
        refreshDetailWatchedFlag()
    }

    fun removeShowWatchedHistory(showTmdbId: Int) {
        storage.removeShowWatchedHistory(showTmdbId)
        refreshDetailWatchedFlag()
    }

    fun dismissFromContinueWatching(type: WatchedType, tmdbId: Int) {
        storage.dismissFromUpNext(type, tmdbId)
    }

    fun markSeasonWatched(
        showTmdbId: Int,
        showTitle: String,
        posterPath: String?,
        seasonNumber: Int,
        episodes: List<TvEpisode>
    ) {
        storage.markSeasonWatched(showTmdbId, showTitle, posterPath, seasonNumber, episodes)
        refreshDetailWatchedFlag()
    }

    fun markSeasonUnwatched(showTmdbId: Int, seasonNumber: Int) {
        storage.markSeasonUnwatched(showTmdbId, seasonNumber)
        refreshDetailWatchedFlag()
    }

    fun toggleWatchedState(summary: MediaSummary, season: Int = 1, episode: Int = 1) {
        val tmdbId = summary.tmdbId ?: summary.id.hashCode()
        val itemId = if (summary.type == MediaType.SERIES) {
            WatchedItem.episodeId(tmdbId, season, episode)
        } else {
            WatchedItem.movieId(tmdbId)
        }
        val existing = storage.getWatchedItem(itemId)
        val alreadyWatched = existing?.status == WatchedStatus.WATCHED
        if (alreadyWatched) {
            storage.removeWatchedItem(itemId)
            if (_detailState.value?.summary?.id == summary.id) {
                _detailState.value = _detailState.value?.copy(isWatched = false)
            }
        } else {
            storage.updatePlaybackProgress(
                type = if (summary.type == MediaType.SERIES) WatchedType.EPISODE else WatchedType.MOVIE,
                tmdbId = tmdbId,
                title = summary.title,
                positionSeconds = 3600,
                durationSeconds = 3600,
                posterPath = summary.posterUrl,
                showTmdbId = if (summary.type == MediaType.SERIES) tmdbId else null,
                seasonNumber = if (summary.type == MediaType.SERIES) season else null,
                episodeNumber = if (summary.type == MediaType.SERIES) episode else null,
                showTitle = if (summary.type == MediaType.SERIES) summary.title else null
            )
            if (_detailState.value?.summary?.id == summary.id) {
                _detailState.value = _detailState.value?.copy(isWatched = true)
            }
        }
    }

    private fun refreshDetailWatchedFlag() {
        val detail = _detailState.value ?: return
        val targetId = detail.summary.tmdbId ?: detail.summary.id.hashCode()
        val watchedKey = if (detail.summary.type == MediaType.MOVIE) {
            WatchedItem.movieId(targetId)
        } else {
            WatchedItem.episodeId(targetId, detail.selectedSeason, detail.selectedEpisode)
        }
        val isWatched = storage.watchedItems.value.any { it.id == watchedKey && it.status == WatchedStatus.WATCHED }
        _detailState.value = detail.copy(isWatched = isWatched)
    }

    fun exportLibraryBackupToFile(customPath: String? = null): String? {
        val targetPath = customPath?.trim()?.takeIf { it.isNotBlank() }
            ?: "${getAppDataDirectoryPath().trimEnd('/', '\\')}/kelp_library_backup.json"
        return runCatching {
            val payload = storage.exportLibraryBackupJson()
            if (writeTextFile(targetPath, payload)) {
                _libraryStatusMessage.value = KelpI18n.current.settingsExportSavedToast(targetPath)
                targetPath
            } else {
                _libraryStatusMessage.value = KelpI18n.current.errBackupWriteFailed(targetPath)
                null
            }
        }.getOrElse { e ->
            _libraryStatusMessage.value = KelpI18n.current.errBackupExportError(e.message.orEmpty())
            null
        }
    }

    fun importLibraryBackupFromFile(path: String): LibraryImportSummary? {
        val cleanPath = path.trim().ifBlank {
            "${getAppDataDirectoryPath().trimEnd('/', '\\')}/kelp_library_backup.json"
        }
        val raw = readTextFileOrNull(cleanPath)
        if (raw.isNullOrBlank()) {
            _libraryStatusMessage.value = KelpI18n.current.errBackupFileMissing(cleanPath)
            return null
        }
        return importLibraryBackupFromJson(raw)
    }

    fun importLibraryBackupFromJson(rawJson: String): LibraryImportSummary? =
        runCatching {
            val result = storage.importLibraryBackupJson(rawJson)
            _libraryStatusMessage.value = KelpI18n.current.settingsImportSuccessToast(
                collections = result.collectionsImported,
                watched = result.watchedImported
            )
            result
        }.getOrElse { e ->
            _libraryStatusMessage.value = KelpI18n.current.errBackupInvalidJson(e.message.orEmpty())
            null
        }

    fun clearLibraryStatusMessage() {
        _libraryStatusMessage.value = null
    }

    fun triggerParallelStreamSearch(summary: MediaSummary, season: Int = 1, episode: Int = 1) {
        streamSearchJob?.cancel()
        _streamSearchState.value = null
        streamSearchJob = scope.launch {
            val detail = _detailState.value
            val imdbId = summary.imdbId
                ?: detail?.movieDetail?.imdbId
                ?: detail?.tvDetail?.externalIds?.imdbId
            val episodeObj = if (summary.type == MediaType.SERIES) {
                detail?.episodes?.firstOrNull { it.episodeNumber == episode }
            } else null
            val runtimeMinutes = if (summary.type == MediaType.SERIES) {
                episodeObj?.runtime
            } else {
                detail?.movieDetail?.runtime
            }
            val filterPrefs = buildDefaultStreamFilterPreferences()
            val req = StreamResolveRequest(
                mediaType = summary.type,
                title = summary.title,
                originalTitle = summary.originalTitle,
                year = summary.year,
                tmdbId = summary.tmdbId,
                imdbId = imdbId,
                seasonNumber = if (summary.type == MediaType.SERIES) season else null,
                episodeNumber = if (summary.type == MediaType.SERIES) episode else null,
                episodeTitle = episodeObj?.name?.takeIf { it.isNotBlank() },
                runtimeMinutes = runtimeMinutes
            )
            searchOrchestrator.searchStreamsFlow(req, filterPreferences = filterPrefs).collect { update ->
                _streamSearchState.value = update
            }
        }
    }

    private fun buildDefaultStreamFilterPreferences(): StreamFilterPreferences {
        val appLangLower = _appSettings.value.language.lowercase()
        val preferredAudioLangs = when {
            appLangLower.startsWith("sk") -> listOf("SK", "CZ", "EN")
            appLangLower.startsWith("en") -> listOf("EN", "CZ", "SK")
            else -> listOf("CZ", "SK", "EN")
        }
        return StreamFilterPreferences(preferredAudioLanguages = preferredAudioLangs)
    }

    fun executeSearch(
        query: String,
        isFileMode: Boolean = _searchState.value.isFileMode,
        commitHistory: Boolean = false
    ) {
        searchJob?.cancel()
        val trimmed = query.trim()
        val updatedHistory = if (commitHistory && trimmed.length >= 2) {
            buildUpdatedSearchHistory(trimmed)
        } else {
            _searchState.value.history
        }
        _searchState.value = _searchState.value.copy(
            query = query,
            isFileMode = isFileMode,
            isSearching = trimmed.isNotEmpty(),
            history = updatedHistory
        )
        if (trimmed.isEmpty()) {
            _searchState.value = _searchState.value.copy(
                isSearching = false,
                mediaResults = emptyList(),
                fileResults = emptyList()
            )
            return
        }

        searchJob = scope.launch {
            if (!isFileMode) {
                val merged = coroutineScope {
                    val moviesDef = async {
                        runCatching { tmdbClient.searchMovies(trimmed) }.getOrDefault(emptyList())
                    }
                    val showsDef = async {
                        runCatching { tmdbClient.searchTv(trimmed) }.getOrDefault(emptyList())
                    }
                    rankAndMergeSearchResults(
                        query = trimmed,
                        movies = moviesDef.await(),
                        shows = showsDef.await()
                    )
                }
                _searchState.value = _searchState.value.copy(
                    isSearching = false,
                    mediaResults = merged
                )
            } else {
                searchOrchestrator.searchRawFilesFlow(
                    query = trimmed,
                    filterPreferences = buildDefaultStreamFilterPreferences()
                ).collect { update ->
                    _searchState.value = _searchState.value.copy(
                        isSearching = !update.isFinished,
                        fileResults = update.streams
                    )
                }
            }
        }
    }

    fun recordSearchHistory(query: String) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return
        val next = buildUpdatedSearchHistory(trimmed)
        _searchState.value = _searchState.value.copy(history = next)
    }

    private fun buildUpdatedSearchHistory(trimmed: String): List<String> {
        val next = (listOf(trimmed) + _searchState.value.history.filterNot {
            it.equals(trimmed, ignoreCase = true)
        }).take(10)
        runCatching {
            storage.putCachedMetadata(
                "kelp_search_history",
                StremioAddonClient.DefaultStremioJson.encodeToString(ListSerializer(String.serializer()), next),
                ttlMillis = 3650L * 24 * 3600 * 1000
            )
        }
        return next
    }

    private fun persistLiveTvSources(sources: List<LiveTvSource>) {
        runCatching {
            val serialized = StremioAddonClient.DefaultStremioJson.encodeToString(
                ListSerializer(LiveTvSource.serializer()),
                sources
            )
            storage.putCachedMetadata(
                "kelp_livetv_sources",
                serialized,
                ttlMillis = 3650L * 24 * 3600 * 1000
            )
        }
    }

    fun addLiveTvM3uSource(name: String, urlOrPath: String, isLocal: Boolean = false) {
        val trimmedUrl = urlOrPath.trim()
        if (trimmedUrl.isBlank()) return
        val source = LiveTvSource(
            id = "ltv_m3u_${currentTimeMillis()}",
            name = name.trim().ifBlank { "M3U Playlist" },
            url = trimmedUrl,
            isLocal = isLocal,
            type = LiveTvSourceType.M3U
        )
        val updatedSources = _liveTvState.value.sources + source
        liveTvSourcesUpdatedAtMs = currentTimeMillis()
        _liveTvState.value = _liveTvState.value.copy(sources = updatedSources, errorMessage = null)
        persistLiveTvSources(updatedSources)
        syncCoordinator.scheduleAutoSync()
        refreshAllLiveTvSources()
    }

    fun addLiveTvXtreamSource(
        name: String,
        serverUrl: String,
        username: String,
        password: String
    ) {
        val trimmedUrl = serverUrl.trim()
        val trimmedUser = username.trim()
        val trimmedPass = password.trim()
        if (trimmedUrl.isBlank() || trimmedUser.isBlank() || trimmedPass.isBlank()) return
        val normalizedServer = XtreamCodesParser.normalizeServerBaseUrl(trimmedUrl)
        val source = LiveTvSource(
            id = "ltv_xtream_${currentTimeMillis()}",
            name = name.trim().ifBlank { "Xtream ($trimmedUser)" },
            url = normalizedServer,
            isLocal = false,
            type = LiveTvSourceType.XTREAM,
            username = trimmedUser,
            password = trimmedPass
        )
        val updatedSources = _liveTvState.value.sources + source
        liveTvSourcesUpdatedAtMs = currentTimeMillis()
        _liveTvState.value = _liveTvState.value.copy(sources = updatedSources, errorMessage = null)
        persistLiveTvSources(updatedSources)
        syncCoordinator.scheduleAutoSync()
        refreshAllLiveTvSources()
    }

    fun addLiveTvEpgSource(name: String, epgUrl: String) {
        val trimmedUrl = epgUrl.trim()
        if (trimmedUrl.isBlank()) return
        val source = LiveTvSource(
            id = "ltv_epg_${currentTimeMillis()}",
            name = name.trim().ifBlank { "XMLTV EPG" },
            url = trimmedUrl,
            isLocal = false,
            type = LiveTvSourceType.EPG
        )
        val updatedSources = _liveTvState.value.sources + source
        liveTvSourcesUpdatedAtMs = currentTimeMillis()
        _liveTvState.value = _liveTvState.value.copy(sources = updatedSources, errorMessage = null)
        persistLiveTvSources(updatedSources)
        syncCoordinator.scheduleAutoSync()
        refreshAllLiveTvSources()
    }

    fun removeLiveTvSource(sourceId: String) {
        val updatedSources = _liveTvState.value.sources.filterNot { it.id == sourceId }
        val now = currentTimeMillis()
        liveTvSourcesUpdatedAtMs = now
        storage.recordSyncTombstone(SyncEntityType.LIVE_TV_SOURCE, "", sourceId, now)
        _liveTvState.value = _liveTvState.value.copy(sources = updatedSources, errorMessage = null)
        persistLiveTvSources(updatedSources)
        syncCoordinator.scheduleAutoSync()
        if (updatedSources.isEmpty()) {
            _liveTvState.value = _liveTvState.value.copy(
                channels = emptyList(),
                epgByChannel = emptyMap(),
                selectedGroup = LiveTvViewState.ALL_CHANNELS_GROUP,
                isLoading = false
            )
        } else {
            refreshAllLiveTvSources()
        }
    }

    fun refreshAllLiveTvSources() {
        liveTvJob?.cancel()
        val currentSources = _liveTvState.value.sources
        if (currentSources.isEmpty()) {
            _liveTvState.value = _liveTvState.value.copy(
                channels = emptyList(),
                epgByChannel = emptyMap(),
                isLoading = false
            )
            return
        }
        _liveTvState.value = _liveTvState.value.copy(isLoading = true, errorMessage = null)
        liveTvJob = scope.launch {
            val loadedChannels = mutableListOf<LiveChannel>()
            val discoveredEpgUrls = mutableSetOf<String>()
            var lastError: String? = null

            for (source in currentSources) {
                when (source.type) {
                    LiveTvSourceType.M3U -> {
                        val content = if (source.isLocal) {
                            readTextFileOrNull(source.url)
                        } else {
                            runCatching {
                                val resp = httpClient.get(source.url)
                                if (resp.status.isSuccess()) resp.bodyAsText() else null
                            }.getOrNull()
                        }
                        if (!content.isNullOrBlank()) {
                            loadedChannels += M3uParser.parse(content)
                            M3uParser.extractHeaderEpgUrl(content)?.let { discoveredEpgUrls += it }
                        } else {
                            lastError = KelpI18n.current.liveTvFailedLoadM3u(source.name)
                        }
                    }

                    LiveTvSourceType.XTREAM -> {
                        val base = XtreamCodesParser.normalizeServerBaseUrl(source.url)
                        val user = source.username.orEmpty()
                        val pass = source.password.orEmpty()
                        if (user.isNotBlank() && pass.isNotBlank()) {
                            val categoriesRaw = runCatching {
                                val resp = httpClient.get("$base/player_api.php?username=$user&password=$pass&action=get_live_categories")
                                if (resp.status.isSuccess()) resp.bodyAsText() else null
                            }.getOrNull()
                            val categoriesMap = if (!categoriesRaw.isNullOrBlank()) {
                                XtreamCodesParser.parseCategoriesJson(categoriesRaw)
                            } else emptyMap()

                            val streamsRaw = runCatching {
                                val resp = httpClient.get("$base/player_api.php?username=$user&password=$pass&action=get_live_streams")
                                if (resp.status.isSuccess()) resp.bodyAsText() else null
                            }.getOrNull()

                            if (!streamsRaw.isNullOrBlank()) {
                                val parsed = XtreamCodesParser.parseLiveStreamsJson(
                                    rawJson = streamsRaw,
                                    serverBaseUrl = base,
                                    username = user,
                                    password = pass,
                                    categoriesById = categoriesMap
                                )
                                loadedChannels += parsed
                                discoveredEpgUrls += "$base/xmltv.php?username=$user&password=$pass"
                            } else {
                                lastError = KelpI18n.current.liveTvFailedLoadXtream(source.name)
                            }
                        }
                    }

                    LiveTvSourceType.EPG -> {
                        if (source.url.isNotBlank()) {
                            discoveredEpgUrls += source.url
                        }
                    }
                }
            }

            val mergedEpg = mutableMapOf<String, MutableList<EpgProgram>>()
            val allAliases = mutableMapOf<String, String>()
            for (epgUrl in discoveredEpgUrls) {
                val xmlText = runCatching {
                    val resp = httpClient.get(epgUrl)
                    if (resp.status.isSuccess()) resp.bodyAsText() else null
                }.getOrNull()
                if (!xmlText.isNullOrBlank()) {
                    val parsed = XmlTvParser.parse(xmlText)
                    allAliases.putAll(parsed.aliasToChannelId)
                    parsed.programsByChannelKey.forEach { (chKey, progs) ->
                        mergedEpg.getOrPut(chKey) { mutableListOf() }.addAll(progs)
                        mergedEpg.getOrPut(chKey.lowercase()) { mutableListOf() }.addAll(progs)
                    }
                }
            }

            // Also index EPG by display-name aliases so channels match by name or tvg-id seamlessly
            allAliases.forEach { (aliasLower, targetChannelId) ->
                val progs = mergedEpg[targetChannelId] ?: mergedEpg[targetChannelId.lowercase()]
                if (progs != null && !mergedEpg.containsKey(aliasLower)) {
                    mergedEpg[aliasLower] = progs
                }
            }

            val dedupedChannels = loadedChannels.distinctBy { "${it.name}_${it.url}" }
            val finalEpg = mergedEpg.mapValues { (_, list) ->
                list.distinctBy { "${it.startEpochSeconds}_${it.title}" }.sortedBy { it.startEpochSeconds }
            }

            val currentSelectedGroup = _liveTvState.value.selectedGroup
            val validGroups = setOf(LiveTvViewState.ALL_CHANNELS_GROUP) + dedupedChannels.mapNotNull { it.group }
            val resolvedGroup = if (currentSelectedGroup in validGroups) currentSelectedGroup else LiveTvViewState.ALL_CHANNELS_GROUP

            _liveTvState.value = _liveTvState.value.copy(
                channels = dedupedChannels,
                epgByChannel = finalEpg,
                selectedGroup = resolvedGroup,
                isLoading = false,
                errorMessage = if (dedupedChannels.isEmpty()) lastError else null
            )
        }
    }

    fun selectLiveTvGroup(group: String) {
        _liveTvState.value = _liveTvState.value.copy(selectedGroup = group)
    }

    fun toggleLiveTvTimelineMode() {
        _liveTvState.value = _liveTvState.value.copy(isTimelineMode = !_liveTvState.value.isTimelineMode)
    }

    fun playLiveChannel(channel: LiveChannel, catchupProgram: EpgProgram? = null) {
        val nowSec = currentTimeMillis() / 1000L
        val playUrl = if (catchupProgram != null && channel.hasCatchup) {
            channel.buildCatchupUrl(catchupProgram, nowSec)
        } else {
            channel.url
        }
        val s = KelpI18n.current
        val summary = MediaSummary(
            id = "livetv:${channel.id}",
            title = if (catchupProgram != null) "${channel.name} • ${catchupProgram.title}" else channel.name,
            originalTitle = channel.group ?: s.liveTvLiveBroadcast,
            type = MediaType.MOVIE,
            posterUrl = channel.logo,
            backdropUrl = channel.logo
        )
        val stream = ResolvedStream(
            id = "live_${channel.id}",
            url = playUrl,
            title = summary.title,
            sourceAddonId = "livetv",
            sourceAddonName = s.liveTvTitle,
            quality = "LIVE STREAM",
            resolution = "1080p",
            codecs = "H.264 / AAC",
            language = "CZ"
        )
        _selectedMedia.value = summary
        startPlayback(summary, stream)
    }

    fun startPlayback(
        summary: MediaSummary,
        stream: ResolvedStream,
        season: Int = _detailState.value?.selectedSeason ?: 1,
        episode: Int = _detailState.value?.selectedEpisode ?: 1
    ) {
        playbackJob?.cancel()
        nextEpisodeJob?.cancel()
        streamSearchJob?.cancel()
        _selectedMedia.value = summary
        _detailState.value = _detailState.value?.copy(
            selectedSeason = season,
            selectedEpisode = episode,
            showStreamSelectDialog = false
        )
        _activeStream.value = stream
        _nextEpisodeTarget.value = null
        val itemId = if (summary.type == MediaType.MOVIE) {
            "movie_${summary.tmdbId ?: summary.id.hashCode()}"
        } else {
            "episode_${summary.tmdbId ?: summary.id.hashCode()}_${season}_$episode"
        }
        val resumeSec = storage.getResumePositionSeconds(itemId)

        // Cached Intro/Outro segments if already fetched previously OR stored in offline package
        val introCacheKey = "kelp_segments_${summary.tmdbId ?: summary.id}_${season}_$episode"
        val offlineRecord = summary.tmdbId?.let { tid ->
            offlineManager.getCompletedOfflineItem(
                mediaType = summary.type,
                tmdbId = tid,
                seasonNumber = if (summary.type == MediaType.SERIES) season else null,
                episodeNumber = if (summary.type == MediaType.SERIES) episode else null
            )
        }
        val cachedChapters = if (summary.type == MediaType.SERIES) {
            val offlineChapters = offlineRecord?.chapters.orEmpty()
            if (offlineChapters.isNotEmpty()) {
                offlineChapters
            } else {
                storage.getCachedMetadata(introCacheKey)?.let { raw ->
                    runCatching {
                        StremioAddonClient.DefaultStremioJson.decodeFromString(
                            ListSerializer(VideoChapter.serializer()),
                            raw
                        )
                    }.getOrNull()
                }.orEmpty()
            }
        } else {
            emptyList()
        }

        playbackJob = scope.launch {
            val isOfflineStream = stream.sourceAddonId == "kelp_offline"
            val resolver = if (isOfflineStream) null else addonRegistry.getResolverById(stream.sourceAddonId)
            val resolvedUrl = if (resolver != null) {
                runCatching { resolver.resolvePlayableUrl(stream.url) }.getOrNull()
            } else {
                stream.url
            }
            val addonHeaders = if (resolver != null) {
                runCatching { resolver.getPlaybackHeaders() }.getOrDefault(emptyMap())
            } else {
                emptyMap()
            }
            val finalUrl = resolvedUrl?.takeIf {
                it.startsWith("http://", ignoreCase = true) ||
                    it.startsWith("https://", ignoreCase = true) ||
                    it.startsWith("file://", ignoreCase = true) ||
                    it.startsWith("content://", ignoreCase = true) ||
                    it.startsWith("rtsp://", ignoreCase = true) ||
                    it.startsWith("rtmp://", ignoreCase = true) ||
                    it.startsWith("udp://", ignoreCase = true) ||
                    it.startsWith("av://", ignoreCase = true) ||
                    it.startsWith("/")
            }.orEmpty()

            playerBackend.open(
                url = finalUrl,
                headers = addonHeaders + stream.headers,
                startPositionMs = resumeSec * 1000L,
                externalSubtitles = stream.externalSubtitles,
                chapters = cachedChapters,
                isTvEpisode = summary.type == MediaType.SERIES
            )

            // Fetch online Intro/Outro segments & prepare Next Episode in the background for series
            if (summary.type == MediaType.SERIES) {
                val matchingTvDetail = _detailState.value?.tvDetail?.takeIf {
                    summary.tmdbId != null && it.id == summary.tmdbId
                }
                val initialImdbId = summary.imdbId
                    ?: matchingTvDetail?.externalIds?.imdbId
                    ?: offlineRecord?.imdbId
                val initialTvdbId = matchingTvDetail?.externalIds?.tvdbId
                if (cachedChapters.isEmpty()) {
                    launch {
                        var resolvedImdbId = initialImdbId
                        var resolvedTvdbId = initialTvdbId
                        if ((resolvedImdbId.isNullOrBlank() || resolvedTvdbId == null) && summary.tmdbId != null) {
                            val fetchedShow = runCatching { tmdbClient.fetchTvDetails(summary.tmdbId) }.getOrNull()
                            if (resolvedImdbId.isNullOrBlank()) {
                                resolvedImdbId = fetchedShow?.externalIds?.imdbId
                            }
                            if (resolvedTvdbId == null) {
                                resolvedTvdbId = fetchedShow?.externalIds?.tvdbId
                            }
                        }
                        val knownDurationMs = playerBackend.state.value.durationMs.takeIf { it > 120_000L }
                        val fetchedSegments = IntroSkipClient.fetchEpisodeSegments(
                            httpClient = httpClient,
                            tmdbId = summary.tmdbId,
                            imdbId = resolvedImdbId,
                            seasonNumber = season,
                            episodeNumber = episode,
                            tvdbId = resolvedTvdbId,
                            durationMs = knownDurationMs
                        )
                        if (fetchedSegments.isNotEmpty() && _activeStream.value?.id == stream.id) {
                            playerBackend.setExternalChapters(fetchedSegments)
                            runCatching {
                                storage.putCachedMetadata(
                                    introCacheKey,
                                    StremioAddonClient.DefaultStremioJson.encodeToString(
                                        ListSerializer(VideoChapter.serializer()),
                                        fetchedSegments
                                    ),
                                    ttlMillis = 30L * 24 * 3600 * 1000
                                )
                            }
                        }
                    }
                }

                nextEpisodeJob = scope.launch {
                    val nextImdbId = initialImdbId ?: summary.tmdbId?.let { tid ->
                        runCatching { tmdbClient.fetchTvDetails(tid)?.externalIds?.imdbId }.getOrNull()
                    }
                    prepareNextEpisodeTarget(summary, stream, season, episode, nextImdbId)
                }
            }

            if (finalUrl.isNotBlank() && _appSettings.value.discordRpcEnabled) {
                discordRpc.updateActivity(
                    DiscordActivityPayload(
                        details = summary.title,
                        state = if (summary.type == MediaType.SERIES) {
                            "S${season.toString().padStart(2, '0')}E${episode.toString().padStart(2, '0')}"
                        } else {
                            KelpI18n.current.discordMovieYear(summary.year)
                        },
                        posterUrl = summary.posterUrl,
                        isPlaying = true,
                        startEpochSeconds = currentTimeMillis() / 1000L
                    )
                )
            }
        }
    }

    private suspend fun prepareNextEpisodeTarget(
        summary: MediaSummary,
        currentStream: ResolvedStream,
        currentSeason: Int,
        currentEpisode: Int,
        imdbId: String?
    ) {
        val tmdbId = summary.tmdbId ?: return
        val detail = _detailState.value
        val offlineShowItems = offlineManager.getCompletedOfflineItemsForShow(tmdbId)
        val currentSeasonEpisodes = if (detail?.selectedSeason == currentSeason && detail.episodes.isNotEmpty()) {
            detail.episodes
        } else {
            runCatching { tmdbClient.fetchSeasonEpisodes(tmdbId, currentSeason) }
                .getOrDefault(emptyList())
                .ifEmpty { buildOfflineSeasonEpisodes(offlineShowItems, currentSeason) }
        }

        val nextInSameSeason = currentSeasonEpisodes.firstOrNull { it.episodeNumber == currentEpisode + 1 }
        val (targetSeason, targetEpisode, targetEpObj) = if (nextInSameSeason != null) {
            Triple(currentSeason, currentEpisode + 1, nextInSameSeason)
        } else {
            val tvDetail = detail?.tvDetail
                ?: runCatching { tmdbClient.fetchTvDetails(tmdbId) }.getOrNull()
                ?: if (offlineShowItems.isNotEmpty()) buildOfflineTvShowDetail(offlineShowItems) else null
            val hasNextSeason = tvDetail?.seasons?.any { it.seasonNumber == currentSeason + 1 && it.episodeCount > 0 } == true
            if (hasNextSeason) {
                val nextSeasonEps = runCatching { tmdbClient.fetchSeasonEpisodes(tmdbId, currentSeason + 1) }
                    .getOrDefault(emptyList())
                    .ifEmpty { buildOfflineSeasonEpisodes(offlineShowItems, currentSeason + 1) }
                val firstEp = nextSeasonEps.firstOrNull { it.episodeNumber == 1 } ?: nextSeasonEps.firstOrNull()
                if (firstEp != null) {
                    Triple(currentSeason + 1, firstEp.episodeNumber, firstEp)
                } else {
                    return
                }
            } else if (currentSeasonEpisodes.isEmpty()) {
                Triple(currentSeason, currentEpisode + 1, null)
            } else {
                return
            }
        }

        // Offline-first check: if next episode is already downloaded locally, resolve instantly with zero network!
        val offlineNext = offlineManager.getCompletedOfflineItem(
            mediaType = MediaType.SERIES,
            tmdbId = tmdbId,
            seasonNumber = targetSeason,
            episodeNumber = targetEpisode
        )
        if (offlineNext != null) {
            _nextEpisodeTarget.value = NextEpisodeTarget(
                summary = summary,
                seasonNumber = targetSeason,
                episodeNumber = targetEpisode,
                episodeTitle = targetEpObj?.name ?: offlineNext.episodeTitle,
                stillUrl = offlineNext.localStillPath?.let { OfflineDownloadItem.toFileUri(it) }
                    ?: targetEpObj?.fullStillUrl
                    ?: summary.backdropUrl
                    ?: summary.posterUrl,
                matchedStream = offlineNext.toResolvedOfflineStream(),
                isSearchingStream = false
            )
            return
        }

        val initialTarget = NextEpisodeTarget(
            summary = summary,
            seasonNumber = targetSeason,
            episodeNumber = targetEpisode,
            episodeTitle = targetEpObj?.name,
            stillUrl = targetEpObj?.fullStillUrl ?: summary.backdropUrl ?: summary.posterUrl,
            matchedStream = null,
            isSearchingStream = true
        )
        _nextEpisodeTarget.value = initialTarget

        val req = StreamResolveRequest(
            mediaType = MediaType.SERIES,
            title = summary.title,
            originalTitle = summary.originalTitle,
            year = summary.year,
            tmdbId = tmdbId,
            imdbId = imdbId,
            seasonNumber = targetSeason,
            episodeNumber = targetEpisode,
            episodeTitle = targetEpObj?.name?.takeIf { it.isNotBlank() },
            runtimeMinutes = targetEpObj?.runtime
        )

        searchOrchestrator.searchStreamsFlow(
            request = req,
            filterPreferences = buildDefaultStreamFilterPreferences()
        ).collect { update ->
            if (_activeStream.value?.id != currentStream.id) return@collect
            val bestMatch = NextEpisodeStreamMatcher.selectBestNextEpisodeStream(
                currentStream = currentStream,
                candidates = update.streams
            )
            _nextEpisodeTarget.value = initialTarget.copy(
                matchedStream = bestMatch,
                isSearchingStream = !update.isFinished
            )
        }
    }

    fun markEpisodeCompleted(season: Int, episode: Int) {
        val summary = _selectedMedia.value ?: return
        if (summary.type != MediaType.SERIES) return
        val tmdbId = summary.tmdbId ?: summary.id.hashCode()
        val durSec = playerBackend.state.value.durationSeconds.takeIf { it > 60 } ?: 2700
        storage.updatePlaybackProgress(
            type = WatchedType.EPISODE,
            tmdbId = tmdbId,
            title = summary.title,
            positionSeconds = durSec,
            durationSeconds = durSec,
            posterPath = summary.posterUrl,
            showTmdbId = tmdbId,
            seasonNumber = season,
            episodeNumber = episode,
            showTitle = summary.title
        )
        offlineManager.onItemWatched(
            mediaType = MediaType.SERIES,
            tmdbId = tmdbId,
            seasonNumber = season,
            episodeNumber = episode,
            autoDeleteEnabled = _appSettings.value.autoDeleteOfflineAfterWatch
        )
    }

    fun playNextEpisodeImmediate(currentSeason: Int, currentEpisode: Int) {
        val target = _nextEpisodeTarget.value ?: return
        markEpisodeCompleted(currentSeason, currentEpisode)
        if (_detailState.value?.selectedSeason != target.seasonNumber) {
            selectSeasonInDetail(target.seasonNumber)
        }
        val matched = target.matchedStream
        if (matched != null) {
            startPlayback(
                summary = target.summary,
                stream = matched,
                season = target.seasonNumber,
                episode = target.episodeNumber
            )
        } else {
            playbackJob?.cancel()
            nextEpisodeJob?.cancel()
            playerBackend.stop()
            discordRpc.clearActivity()
            _activeStream.value = null
            _nextEpisodeTarget.value = null
            openStreamSelectModal(target.seasonNumber, target.episodeNumber)
        }
    }

    fun openNextEpisodeStreamSelection(currentSeason: Int, currentEpisode: Int) {
        val target = _nextEpisodeTarget.value ?: return
        markEpisodeCompleted(currentSeason, currentEpisode)
        if (_detailState.value?.selectedSeason != target.seasonNumber) {
            selectSeasonInDetail(target.seasonNumber)
        }
        playbackJob?.cancel()
        nextEpisodeJob?.cancel()
        playerBackend.stop()
        discordRpc.clearActivity()
        _activeStream.value = null
        _nextEpisodeTarget.value = null
        openStreamSelectModal(target.seasonNumber, target.episodeNumber)
    }

    fun saveCurrentPlaybackProgress(
        season: Int = _detailState.value?.selectedSeason ?: 1,
        episode: Int = _detailState.value?.selectedEpisode ?: 1,
        periodic: Boolean = false
    ) {
        val summary = _selectedMedia.value ?: return
        val pState = playerBackend.state.value
        if (!summary.id.startsWith("livetv:") && pState.durationSeconds > 0 && pState.positionSeconds > 5) {
            val tmdbId = summary.tmdbId ?: summary.id.hashCode()
            val updated = storage.updatePlaybackProgress(
                type = if (summary.type == MediaType.SERIES) WatchedType.EPISODE else WatchedType.MOVIE,
                tmdbId = tmdbId,
                title = summary.title,
                positionSeconds = pState.positionSeconds,
                durationSeconds = pState.durationSeconds,
                posterPath = summary.posterUrl,
                showTmdbId = if (summary.type == MediaType.SERIES) tmdbId else null,
                seasonNumber = if (summary.type == MediaType.SERIES) season else null,
                episodeNumber = if (summary.type == MediaType.SERIES) episode else null,
                showTitle = if (summary.type == MediaType.SERIES) summary.title else null,
                periodicSave = periodic
            )
            if (updated?.status == WatchedStatus.WATCHED && !periodic) {
                offlineManager.onItemWatched(
                    mediaType = summary.type,
                    tmdbId = tmdbId,
                    seasonNumber = if (summary.type == MediaType.SERIES) season else null,
                    episodeNumber = if (summary.type == MediaType.SERIES) episode else null,
                    autoDeleteEnabled = _appSettings.value.autoDeleteOfflineAfterWatch
                )
            }
        }
    }

    fun stopPlaybackAndSaveProgress(
        season: Int = _detailState.value?.selectedSeason ?: 1,
        episode: Int = _detailState.value?.selectedEpisode ?: 1
    ) {
        playbackJob?.cancel()
        nextEpisodeJob?.cancel()
        playbackJob = null
        nextEpisodeJob = null
        saveCurrentPlaybackProgress(season, episode, periodic = false)
        playerBackend.stop()
        discordRpc.clearActivity()
        _activeStream.value = null
        _nextEpisodeTarget.value = null
    }

    fun dispose() {
        discoveryJob?.cancel()
        detailJob?.cancel()
        seasonJob?.cancel()
        streamSearchJob?.cancel()
        searchJob?.cancel()
        playbackJob?.cancel()
        nextEpisodeJob?.cancel()
        liveTvJob?.cancel()
        runCatching { syncCoordinator.shutdown() }
        runCatching { offlineManager.shutdown() }
        runCatching { playerBackend.release() }
        runCatching { discordRpc.clearActivity() }
        runCatching { httpClient.close() }
    }

    fun startTraktDeviceAuth() {
        scope.launch {
            val s = KelpI18n.current
            _traktStatusMessage.value = s.traktGeneratingCode
            val code = traktClient.startDeviceCodeFlow()
            if (code != null) {
                _traktDeviceCode.value = code
                _traktStatusMessage.value = s.traktEnterCode(code.userCode, code.verificationUrl)
            } else {
                _traktStatusMessage.value = s.traktApiError
            }
        }
    }

    fun regenerateQrOnboardingSession() {
        _qrSession.value = QrOnboardingSession.generate()
        _qrSyncStatusMessage.value = KelpI18n.current.qrLegacyKeyGenerated
    }

    fun runSelfTestQrBlindRelaySync() {
        scope.launch {
            val session = _qrSession.value
            val bundle = OnboardingSyncBundle(
                profiles = storage.profiles.value,
                installedAddons = addonRegistry.installedAddons.value
            )
            blindRelayClient.pushOnboardingBundle(session.qrUri, bundle)
            val decrypted = blindRelayClient.pollAndDecryptBundle(session)
            val s = KelpI18n.current
            if (decrypted != null) {
                _qrSyncStatusMessage.value = s.qrLegacySuccess(decrypted.profiles.size, decrypted.installedAddons.size)
            } else {
                _qrSyncStatusMessage.value = s.qrLegacyError
            }
        }
    }

    fun createNewProfile(name: String, isKids: Boolean = false) {
        if (name.isBlank()) return
        val profile = AppProfile(
            id = "profile_${currentTimeMillis()}",
            name = name.trim(),
            isKids = isKids,
            createdAtEpochMs = currentTimeMillis()
        )
        storage.saveProfile(profile)
        storage.selectProfile(profile.id)
    }

    fun updateActiveProfile(name: String, isKids: Boolean) {
        val current = storage.activeProfile.value
        val trimmed = name.trim().ifBlank { current.name }
        if (trimmed == current.name && isKids == current.isKids) return
        storage.saveProfile(current.copy(name = trimmed, isKids = isKids))
    }

    fun completeOnboarding() {
        _showOnboarding.value = false
        runCatching {
            storage.putCachedMetadata(ONBOARDING_COMPLETED_CACHE_KEY, "1", ttlMillis = 3650L * 24 * 3600 * 1000)
        }
        persistSettings(_appSettings.value)
        if (syncCoordinator.config.value.isConfigured) {
            syncCoordinator.scheduleAutoSync(delayMs = 500L)
        }
        refreshDiscoveryFeeds()
    }

    fun restartOnboarding() {
        _isSettingsOpen.value = false
        _showOnboarding.value = true
    }

    fun moveHomeWidget(index: Int, delta: Int) {
        val list = _homeWidgets.value.toMutableList()
        val target = index + delta
        if (index in list.indices && target in list.indices) {
            val item = list.removeAt(index)
            list.add(target, item)
            _homeWidgets.value = list
        }
    }

    fun removeHomeWidget(id: String) {
        _homeWidgets.value = _homeWidgets.value.filterNot { it.id == id }
    }

    fun resetHomeWidgets() {
        _homeWidgets.value = defaultHomeWidgets()
    }

    fun clearSearchHistory() {
        _searchState.value = _searchState.value.copy(history = emptyList())
        runCatching {
            storage.putCachedMetadata("kelp_search_history", "[]", ttlMillis = 3650L * 24 * 3600 * 1000)
        }
    }

    fun clearWatchedHistory() {
        storage.clearHistoryForActiveProfile()
    }

    fun factoryResetToDefaults() {
        storage.clearHistoryForActiveProfile()
        storage.clearWatchlistForActiveProfile()
        offlineManager.deleteAllDownloads()
        _searchState.value = SearchViewState(history = emptyList())
        val resetSettings = KelpAppSettings(language = detectSystemLanguageCode())
        _appSettings.value = resetSettings
        KelpI18n.setLanguageCode(resetSettings.language)
        tmdbClient.language = resetSettings.language
        _homeWidgets.value = defaultHomeWidgets()
        _isSettingsOpen.value = false
        _screenRoute.value = AppScreenRoute.WELCOME
        _showOnboarding.value = true
        runCatching {
            storage.putCachedMetadata(ONBOARDING_COMPLETED_CACHE_KEY, "0", ttlMillis = 3650L * 24 * 3600 * 1000)
        }
    }

    fun exportHistoryToTrakt() {
        val count = storage.watchedItems.value.size
        _traktStatusMessage.value = KelpI18n.current.traktExportedCount(count)
    }

    fun importHistoryFromTrakt() {
        _traktStatusMessage.value = KelpI18n.current.traktImported
    }

    companion object {
        private const val ONBOARDING_COMPLETED_CACHE_KEY = "kelp_onboarding_completed_v1"

        fun defaultHomeWidgets(s: KelpStrings = KelpI18n.current): List<HomeWidgetConfig> = listOf(
            HomeWidgetConfig(id = "hero", title = s.homeRowHeroBanner, dataSource = DataSourceType.TMDB_TRENDING, visualType = WidgetVisualType.HERO),
            HomeWidgetConfig(id = "up_next", title = s.homeRowContinueWatching, dataSource = DataSourceType.UP_NEXT, visualType = WidgetVisualType.LANDSCAPE_LIST),
            HomeWidgetConfig(id = "trending", title = s.homeRowTrendingWeek, dataSource = DataSourceType.TMDB_TRENDING, visualType = WidgetVisualType.POSTER_LIST),
            HomeWidgetConfig(id = "catalog_new", title = s.homeRowCatalogNewlyAdded, dataSource = DataSourceType.CATALOG_NEWLY_ADDED, visualType = WidgetVisualType.POSTER_LIST),
            HomeWidgetConfig(id = "popular_movies", title = s.homeRowPopularMovies, dataSource = DataSourceType.TMDB_POPULAR_MOVIES, visualType = WidgetVisualType.POSTER_LIST),
            HomeWidgetConfig(id = "popular_tv", title = s.homeRowPopularSeries, dataSource = DataSourceType.TMDB_POPULAR_SHOWS, visualType = WidgetVisualType.POSTER_LIST),
            HomeWidgetConfig(id = "recommended", title = s.homeRowRecommendedForYou, dataSource = DataSourceType.TRAKT_RECOMMENDATIONS_MOVIES, visualType = WidgetVisualType.LANDSCAPE_LIST)
        )

        fun fallbackDiscoveryCatalog(s: KelpStrings = KelpI18n.current): List<MediaSummary> = listOf(
            MediaSummary(
                id = "tmdb:693134",
                tmdbId = 693134,
                imdbId = "tt15239678",
                title = s.fallbackDune2Title,
                originalTitle = "Dune: Part Two",
                type = MediaType.MOVIE,
                year = "2024",
                overview = s.fallbackDune2Overview,
                voteAverage = 8.4,
                genres = listOf(s.genreName(878), s.genreName(12))
            ),
            MediaSummary(
                id = "tmdb:438631",
                tmdbId = 438631,
                imdbId = "tt1160419",
                title = s.fallbackDuneTitle,
                originalTitle = "Dune",
                type = MediaType.MOVIE,
                year = "2021",
                overview = s.fallbackDuneOverview,
                voteAverage = 8.0,
                genres = listOf(s.genreName(878), s.genreName(12))
            ),
            MediaSummary(
                id = "tmdb:1396",
                tmdbId = 1396,
                imdbId = "tt0903747",
                title = s.fallbackBreakingBadTitle,
                originalTitle = "Breaking Bad",
                type = MediaType.SERIES,
                year = "2008",
                overview = s.fallbackBreakingBadOverview,
                voteAverage = 8.9,
                genres = listOf(s.genreName(18), s.genreName(80))
            ),
            MediaSummary(
                id = "tmdb:95396",
                tmdbId = 95396,
                imdbId = "tt11280740",
                title = s.fallbackSeveranceTitle,
                originalTitle = "Severance",
                type = MediaType.SERIES,
                year = "2022",
                overview = s.fallbackSeveranceOverview,
                voteAverage = 8.7,
                genres = listOf(s.genreName(878), s.genreName(53), s.genreName(18))
            ),
            MediaSummary(
                id = "tmdb:872585",
                tmdbId = 872585,
                imdbId = "tt15398776",
                title = s.fallbackOppenheimerTitle,
                originalTitle = "Oppenheimer",
                type = MediaType.MOVIE,
                year = "2023",
                overview = s.fallbackOppenheimerOverview,
                voteAverage = 8.1,
                genres = listOf(s.genreName(18), s.genreName(36))
            ),
            MediaSummary(
                id = "tmdb:100088",
                tmdbId = 100088,
                imdbId = "tt3581920",
                title = s.fallbackLastOfUsTitle,
                originalTitle = "The Last of Us",
                type = MediaType.SERIES,
                year = "2023",
                overview = s.fallbackLastOfUsOverview,
                voteAverage = 8.6,
                genres = listOf(s.genreName(18), s.genreName(28), s.genreName(878))
            )
        )

        /**
         * Merges movie and TV search results while preventing duplicate `(type, id)` entries
         * (TMDB uses separate numeric ID namespaces for movies and TV shows, so e.g. Movie `121`
         * and TV Show `121` must both coexist safely) and ranks by title relevance + popularity/votes
         * instead of letting obscure 1-vote `10.0` entries outrank exact popular matches.
         */
        fun rankAndMergeSearchResults(
            query: String,
            movies: List<Movie>,
            shows: List<TvShow>
        ): List<MediaSummary> {
            val q = query.trim().lowercase()
            data class Scored(val summary: MediaSummary, val score: Double)

            val allCandidates = buildList(movies.size + shows.size) {
                movies.forEachIndexed { idx, movie ->
                    add(Triple(movie.toSummary(), movie.voteCount, idx))
                }
                shows.forEachIndexed { idx, show ->
                    add(Triple(show.toSummary(), show.voteCount, idx))
                }
            }

            return allCandidates
                .distinctBy { (summary, _, _) -> "${summary.type.name}_${summary.id}" }
                .map { (summary, voteCount, tmdbRank) ->
                    val title = summary.title.trim().lowercase()
                    val orig = summary.originalTitle.trim().lowercase()
                    val matchBonus = when {
                        q.isNotEmpty() && (title == q || orig == q) -> 100_000.0
                        q.isNotEmpty() && (title.startsWith(q) || orig.startsWith(q)) -> 42_000.0
                        q.isNotEmpty() && (title.contains(q) || orig.contains(q)) -> 16_000.0
                        else -> 0.0
                    }
                    val artworkBonus = if (!summary.posterUrl.isNullOrBlank() || !summary.backdropUrl.isNullOrBlank()) {
                        12_000.0
                    } else {
                        0.0
                    }
                    val votePopularityScore = ln(1.0 + voteCount.coerceAtLeast(0).toDouble()) * 2_400.0
                    val ratingBonus = if (voteCount >= 10) summary.voteAverage * 350.0 else 0.0
                    val orderBonus = (40 - tmdbRank).coerceAtLeast(0) * 120.0
                    Scored(summary, matchBonus + artworkBonus + votePopularityScore + ratingBonus + orderBonus)
                }
                .sortedByDescending { it.score }
                .map { it.summary }
        }
    }
}
