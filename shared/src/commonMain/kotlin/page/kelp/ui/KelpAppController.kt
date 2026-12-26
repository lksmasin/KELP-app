package page.kelp.ui

import io.ktor.client.HttpClient
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.encodeURLQueryComponent
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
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
import page.kelp.core.model.DatabaseDiagnostics
import page.kelp.core.model.DatabaseIntegrityResult
import page.kelp.core.model.DatabaseVacuumResult
import page.kelp.core.model.EpgProgram
import page.kelp.core.model.FullConfigImportSummary
import page.kelp.core.model.HdrFilterMode
import page.kelp.core.model.HomeWidgetConfig
import page.kelp.core.model.LiveChannel
import page.kelp.core.model.LiveChannelEpgChannelMeta
import page.kelp.core.model.LiveChannelPreference
import page.kelp.core.model.LiveTvSource
import page.kelp.core.model.LiveTvSourceDiagnostics
import page.kelp.core.model.LiveTvSourceSyncState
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
import page.kelp.core.model.PROFILE_ICON_MONOGRAM
import page.kelp.core.model.PROFILE_STARTUP_PROMPT_ALWAYS
import page.kelp.core.model.PROFILE_STARTUP_PROMPT_MULTI
import page.kelp.core.model.PROFILE_STARTUP_PROMPT_NEVER
import page.kelp.core.model.PinVerifyResult
import page.kelp.core.model.ProfileAvatarCatalog
import page.kelp.core.model.ProfilePinChange
import page.kelp.core.model.ProfilePinSecurity
import page.kelp.core.model.ProfileStatsSummary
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
import page.kelp.core.model.epochMsToUtcIsoDate
import page.kelp.core.model.streamAndParseXmlTvSource
import page.kelp.core.diagnostics.KelpCrashReport
import page.kelp.core.diagnostics.KelpDiagnosticsStore
import page.kelp.core.diagnostics.KelpLogger
import page.kelp.core.diagnostics.getPlatformOsSummary
import page.kelp.core.diagnostics.shareOrRevealDiagnosticFile
import page.kelp.core.network.TmdbApiClient
import page.kelp.core.network.TmdbMemoryCacheStats
import page.kelp.core.offline.OfflineDownloadManager
import page.kelp.core.onboarding.BlindRelayClient
import page.kelp.core.onboarding.InMemoryBlindRelayStore
import page.kelp.core.onboarding.OnboardingCatalogData
import page.kelp.core.onboarding.OnboardingSyncBundle
import page.kelp.core.onboarding.QrOnboardingSession
import page.kelp.core.p2p.EmbeddedP2pEngine
import page.kelp.core.p2p.P2pEngineRegistry
import page.kelp.core.p2p.P2pMagnetHelper
import page.kelp.core.p2p.P2pSessionState
import page.kelp.core.p2p.P2pStreamRequest
import page.kelp.core.p2p.P2pStreamSession
import page.kelp.core.p2p.ensurePlatformP2pEngineRegistered
import page.kelp.core.platform.currentTimeMillis
import page.kelp.core.platform.directoryExists
import page.kelp.core.platform.getAppDataDirectoryPath
import page.kelp.core.platform.readTextFileOrNull
import page.kelp.core.platform.writeTextFile
import page.kelp.core.player.ExternalPlayerApp
import page.kelp.core.player.ExternalPlayerRequest
import page.kelp.core.player.ExternalPlayerResult
import page.kelp.core.player.IntroSkipClient
import page.kelp.core.player.MediaPlayerBackend
import page.kelp.core.player.NextEpisodeStreamMatcher
import page.kelp.core.player.PlayerEngineConfig
import page.kelp.core.player.VideoChapter
import page.kelp.core.player.createPlatformPlayerBackend
import page.kelp.core.player.detectInstalledExternalPlayers
import page.kelp.core.player.launchExternalPlayer
import page.kelp.core.update.AppUpdateChecker
import page.kelp.core.update.AppUpdateStatus
import page.kelp.core.update.AppUpdateUiState
import page.kelp.core.update.UpdateChannel
import page.kelp.core.update.installOrOpenUpdate
import page.kelp.core.update.supportsInAppUpdater
import page.kelp.core.search.ParallelStreamSearchOrchestrator
import page.kelp.core.search.StreamSearchUpdate
import page.kelp.core.search.StreamSortMode
import page.kelp.core.storage.KelpStorageRepository
import page.kelp.core.storage.createKelpSqlDriver
import page.kelp.core.storage.getKelpDatabaseDiskUsageBytes
import page.kelp.core.storage.getKelpDatabaseFilePath
import page.kelp.core.sync.RemoteOpenCommand
import page.kelp.core.sync.SyncConfig
import page.kelp.core.sync.SyncCoordinator
import page.kelp.core.sync.SyncEntityType
import page.kelp.core.sync.SyncPeerInfo
import page.kelp.core.sync.SyncProfileSnapshot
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

enum class SettingsCategory(val iconType: KelpIconType) {
    APP(KelpIconType.SETTINGS),
    PLAYER(KelpIconType.PLAY),
    AUDIO(KelpIconType.AUDIO_WAVE),
    DECODER(KelpIconType.SLIDERS),
    STREAMS(KelpIconType.FILTER),
    ADDONS(KelpIconType.EXTENSION_ADDON),
    LOCAL_STORAGE(KelpIconType.FOLDER),
    LIVE_TV(KelpIconType.LIVE_TV),
    QR_SYNC(KelpIconType.QR_CODE),
    OFFLINE(KelpIconType.DOWNLOAD),
    DATA(KelpIconType.DATABASE),
    SUBTITLES(KelpIconType.SUBTITLES),
    APPEARANCE(KelpIconType.PALETTE),
    SCREENSAVER(KelpIconType.CLOCK);

    fun localizedLabel(strings: KelpStrings = KelpI18n.current): String = when (this) {
        APP -> strings.settingsCatSystemMaintenance
        PLAYER -> strings.settingsCatPlayback
        AUDIO -> strings.settingsCatAudioLang
        DECODER -> strings.settingsCatDecoderNet
        STREAMS -> strings.settingsCatStreamsP2p
        ADDONS -> strings.settingsCatAddons
        LOCAL_STORAGE -> strings.settingsCatLocalFolders
        LIVE_TV -> strings.settingsCatLiveTvLong
        QR_SYNC -> strings.settingsCatSync
        OFFLINE -> strings.settingsCatOffline
        DATA -> strings.settingsCatBackupsStorage
        SUBTITLES -> strings.settingsCatSubtitles
        APPEARANCE -> strings.settingsCatProfilesAppearance
        SCREENSAVER -> strings.settingsCatScreensaver
    }

    val label: String
        get() = localizedLabel()
}

data class DiscoveryCustomRow(
    val id: String,
    val title: String,
    val items: List<MediaSummary>,
    val mediaTypeFilter: MediaType? = null
)

data class DiscoveryFeedState(
    val isLoading: Boolean = false,
    val heroItems: List<MediaSummary> = emptyList(),
    val upNext: List<UpNextItem> = emptyList(),
    val trending: List<MediaSummary> = emptyList(),
    val trendingMovies: List<MediaSummary> = emptyList(),
    val trendingTv: List<MediaSummary> = emptyList(),
    val newlyAddedFromCatalogs: List<MediaSummary> = emptyList(),
    val popularMovies: List<MediaSummary> = emptyList(),
    val popularTv: List<MediaSummary> = emptyList(),
    val topRatedMovies: List<MediaSummary> = emptyList(),
    val topRatedTv: List<MediaSummary> = emptyList(),
    val onTheAirTv: List<MediaSummary> = emptyList(),
    val nowPlayingMovies: List<MediaSummary> = emptyList(),
    val upcomingMovies: List<MediaSummary> = emptyList(),
    val recommended: List<MediaSummary> = emptyList(),
    val genreShowcaseRows: List<DiscoveryCustomRow> = emptyList(),
    val addonCatalogRows: List<DiscoveryCustomRow> = emptyList()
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

enum class LivePlaybackMode {
    LIVE,
    CATCHUP
}

data class LivePlaybackSession(
    val channel: LiveChannel,
    val mode: LivePlaybackMode = LivePlaybackMode.LIVE,
    val catchupProgram: EpgProgram? = null,
    val channelPool: List<LiveChannel> = emptyList(),
    val previousChannel: LiveChannel? = null
)

data class LiveTvViewState(
    val sources: List<LiveTvSource> = emptyList(),
    val channels: List<LiveChannel> = emptyList(),
    val epgByChannel: Map<String, List<EpgProgram>> = emptyMap(),
    val epgAliasToChannelId: Map<String, String> = emptyMap(),
    val epgChannelsMeta: List<LiveChannelEpgChannelMeta> = emptyList(),
    val channelPreferences: Map<String, LiveChannelPreference> = emptyMap(),
    val hiddenGroups: Set<String> = emptySet(),
    val sourceDiagnostics: Map<String, LiveTvSourceDiagnostics> = emptyMap(),
    val selectedGroup: String = ALL_CHANNELS_GROUP,
    val searchQuery: String = "",
    val isTimelineMode: Boolean = false,
    val isLoading: Boolean = false,
    val loadingStatusText: String? = null,
    val lastUpdatedEpochMs: Long = 0L,
    val errorMessage: String? = null
) {
    companion object {
        const val ALL_CHANNELS_GROUP = "__KELP_ALL_CHANNELS__"
        const val FAVORITES_GROUP = "__KELP_FAVORITES__"
        const val RECENT_GROUP = "__KELP_RECENT__"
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
    // App & UI Scaling
    val language: String = "cs-CZ",
    val autoUiScale: Boolean = true,
    val uiScalePercent: Int = 100,
    val fontScalePercent: Int = 100,
    // Updates
    val updateChannel: String = "beta", // "beta", "stable"
    val autoCheckUpdatesEnabled: Boolean = true,
    // Player - Audio, AFR & Episodes
    val audioPassthroughEnabled: Boolean = false,
    val audioExclusiveEnabled: Boolean = false,
    val autoFrameRateEnabled: Boolean = false,
    val skipIntroEnabled: Boolean = true,
    val upNextPopupEnabled: Boolean = true,
    val autoPlayNextEpisodeEnabled: Boolean = true,
    val deinterlaceMode: String = "auto",
    // Local storage & Offline
    val localStorageEnabled: Boolean = true,
    val localFolders: List<String> = emptyList(),
    val offlineStorageDir: String = "",
    val offlineMaxConcurrentDownloads: Int = 1,
    val offlineStorageLimitGb: Int = 0,
    val autoDeleteOfflineAfterWatch: Boolean = false,
    // Subtitles
    val subtitleFontSizeSp: Int = 24,
    val subtitleColorHex: String = "#FFFFFF",
    val subtitleBgColorHex: String = "#000000",
    val subtitleBgOpacity: Float = 0.65f,
    val subtitleFontWeight: String = "bold",
    val subtitleBottomOffsetDp: Int = 48,
    val subtitlePaddingDp: Int = 12,
    val subtitleLineHeightMultiplier: Float = 1.3f,
    val subtitleEncoding: String = "auto", // "auto", "utf-8", "windows-1250", "iso-8859-2"
    // Mobile (Android phone & tablet)
    val mobileDownloadWifiOnly: Boolean = true,
    val mobilePlayerGesturesEnabled: Boolean = true,
    val mobilePlayerAutoLandscape: Boolean = true,
    val mobilePipEnabled: Boolean = true,
    // Advanced player behavior, audio, decoding & buffer
    val seekStepSeconds: Int = 10,
    val defaultResizeMode: String = "fit",
    val skipIntroMode: String = "button",            // "off", "button", "auto"
    val upNextCountdownSeconds: Int = 12,
    val resumePlaybackEnabled: Boolean = true,
    val defaultPlaybackSpeed: Float = 1.0f,
    val subtitleDelayMs: Int = 0,
    val preferredAudioLanguage: String = "app",      // "app", "cs", "sk", "en", "original"
    val preferredSubtitleLanguage: String = "off",   // "off", "app", "cs", "sk", "en"
    val audioChannelMode: String = "auto",           // "auto", "stereo"
    val audioLoudnessNormEnabled: Boolean = false,
    val playerDecoderMode: String = "auto",          // "auto", "hw", "sw", "vaapi", "nvdec", "d3d11va", "vulkan"
    val playerTunnelingEnabled: Boolean = false,
    val playerBufferProfile: String = "balanced",    // "low", "balanced", "high", "max"
    val playerNetworkTimeoutSec: Int = 25,
    val desktopRenderResolution: String = "1080p",   // "720p", "1080p", "1440p", "2160p" (SW fallback)
    val desktopVideoOutput: String = "auto",         // "auto", "gpu", "gpu-next", "sw"
    val desktopGpuApi: String = "auto",              // "auto", "vulkan", "opengl", "d3d11"
    val desktopGpuProfile: String = "auto",          // "auto", "fast", "default", "high-quality"
    val desktopHdrToneMapping: String = "auto",      // "auto", "hable", "bt.2390", "spline", "reinhard", "clip"
    val desktopFastSeek: Boolean = true,             // hr-seek=no for fast 4K keyframe seeking
    val allowInsecureTls: Boolean = false,
    // Default stream filters & selection
    val streamPreferredLanguageProfile: String = "app", // "app", "cz_sk_en", "sk_cz_en", "en_cz_sk"
    val streamDefaultSortMode: String = "recommended",  // "recommended", "quality", "size", "language"
    val streamExcludeCam: Boolean = false,
    val streamExclude3D: Boolean = false,
    val streamHdrMode: String = "all",                  // "all", "sdr_only", "hdr_only"
    val streamMinResolution: String = "any",            // "any", "720p", "1080p", "2160p"
    val streamMaxSizeGb: Int = 0,                       // 0 = unlimited
    val autoSelectBestStreamEnabled: Boolean = false,
    // P2P / BitTorrent streaming
    val p2pMode: String = "embedded",                   // "embedded", "torrserver", "external", "off"
    val torrServerUrl: String = "",
    // Memory & cache
    val imageMemoryCacheProfile: String = "standard",   // "low", "standard", "high"
    // Screensaver (Android TV & Desktop)
    val menuScreensaverMinutes: Int = 3,                 // 0 = off, 1, 3, 5, 10, 15
    val screensaverSlideIntervalSeconds: Int = 8,        // 5, 8, 12, 15, 20
    val playerPauseScreensaverSeconds: Int = 15,         // 0 = off, 10, 15, 30, 60
    val screensaverShowClock: Boolean = true,
    val screensaverShowMediaInfo: Boolean = true,
    // Profiles
    val profileStartupPromptMode: String = PROFILE_STARTUP_PROMPT_MULTI, // "multi_only", "always", "never"
    // Sync metadata timestamp for shared settings
    val sharedSettingsUpdatedAtMs: Long = 0L
) {
    val effectiveSkipIntroMode: String
        get() = if (!skipIntroEnabled) "off" else skipIntroMode.lowercase().takeIf { it in setOf("off", "button", "auto") } ?: "button"

    fun toPlayerEngineConfig(profile: AppProfile? = null): PlayerEngineConfig {
        val effectiveLang = profile?.preferredLanguage?.takeIf { it.isNotBlank() } ?: language
        val effectiveAudio = profile?.preferredAudioLanguage?.takeIf { it.isNotBlank() } ?: preferredAudioLanguage
        val effectiveSub = profile?.preferredSubtitleLanguage?.takeIf { it.isNotBlank() } ?: preferredSubtitleLanguage
        return PlayerEngineConfig(
            autoFrameRateEnabled = autoFrameRateEnabled,
            decoderMode = playerDecoderMode,
            tunnelingEnabled = playerTunnelingEnabled,
            bufferProfile = playerBufferProfile,
            networkTimeoutSec = playerNetworkTimeoutSec,
            preferredAudioLanguage = effectiveAudio,
            preferredSubtitleLanguage = effectiveSub,
            appLanguageCode = effectiveLang,
            audioChannelMode = audioChannelMode,
            audioPassthroughEnabled = audioPassthroughEnabled,
            audioExclusiveEnabled = audioExclusiveEnabled,
            audioLoudnessNormEnabled = audioLoudnessNormEnabled,
            deinterlaceMode = deinterlaceMode,
            desktopRenderResolution = desktopRenderResolution,
            desktopVideoOutput = desktopVideoOutput,
            desktopGpuApi = desktopGpuApi,
            desktopGpuProfile = desktopGpuProfile,
            desktopHdrToneMapping = desktopHdrToneMapping,
            desktopFastSeek = desktopFastSeek,
            defaultResizeMode = defaultResizeMode,
            defaultPlaybackSpeed = defaultPlaybackSpeed,
            subtitleDelayMs = subtitleDelayMs,
            subtitleEncoding = subtitleEncoding,
            allowInsecureTls = allowInsecureTls
        )
    }
}

data class StorageAndMemoryDiagnostics(
    val imageCache: ImageCacheStats,
    val tmdbCache: TmdbMemoryCacheStats,
    val database: DatabaseDiagnostics,
    val offlineStorage: OfflineStorageStats,
    val appDataDirectory: String,
    val playerDiagnostic: String,
    val liveTvSourceCount: Int
)

@Serializable
data class FullConfigBackupBundle(
    val version: Int = 2,
    val exportedAtEpochMs: Long,
    val activeProfileId: String = KelpStorageRepository.DEFAULT_PROFILE_ID,
    val settings: KelpAppSettings = KelpAppSettings(),
    val profiles: List<SyncProfileSnapshot> = emptyList(),
    val liveTvSources: List<LiveTvSource> = emptyList()
)

class KelpAppController(
    scope: CoroutineScope? = null,
    val httpClient: HttpClient = HttpClient {
        install(ContentNegotiation) {
            json(StremioAddonClient.DefaultStremioJson)
        }
    },
    private val inMemoryDatabase: Boolean = false,
    val isInAppUpdaterSupported: Boolean = supportsInAppUpdater()
) {
    private val ownsScope: Boolean = scope == null
    val scope: CoroutineScope = scope ?: CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val storage: KelpStorageRepository = KelpStorageRepository(
        driver = createKelpSqlDriver(inMemory = inMemoryDatabase)
    )
    val tmdbClient = TmdbApiClient(httpClient = httpClient)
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
    val updateChecker = AppUpdateChecker(httpClient = httpClient)
    val playerBackend: MediaPlayerBackend = createPlatformPlayerBackend()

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
        scope = this.scope,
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

    private val _p2pSessionState = MutableStateFlow(P2pSessionState())
    val p2pSessionState: StateFlow<P2pSessionState> = _p2pSessionState.asStateFlow()

    private val _p2pStartupError = MutableStateFlow<String?>(null)
    val p2pStartupError: StateFlow<String?> = _p2pStartupError.asStateFlow()

    private var embeddedP2pEngine: EmbeddedP2pEngine? = null
    private var activeP2pSession: P2pStreamSession? = null

    val isEmbeddedP2pSupported: Boolean
        get() {
            ensurePlatformP2pEngineRegistered()
            return P2pEngineRegistry.isEmbeddedSupported()
        }

    private fun stopActiveP2pSession() {
        val current = activeP2pSession
        activeP2pSession = null
        if (current != null) {
            runCatching { current.stop() }
        }
        _p2pSessionState.value = P2pSessionState(isActive = false)
    }

    private val _activeLiveSession = MutableStateFlow<LivePlaybackSession?>(null)
    val activeLiveSession: StateFlow<LivePlaybackSession?> = _activeLiveSession.asStateFlow()

    private val _nowEpochSeconds = MutableStateFlow(currentTimeMillis() / 1000L)
    val nowEpochSeconds: StateFlow<Long> = _nowEpochSeconds.asStateFlow()

    private val _nextEpisodeTarget = MutableStateFlow<NextEpisodeTarget?>(null)
    val nextEpisodeTarget: StateFlow<NextEpisodeTarget?> = _nextEpisodeTarget.asStateFlow()

    private val _qrSession = MutableStateFlow(QrOnboardingSession.generate())
    val qrSession: StateFlow<QrOnboardingSession> = _qrSession.asStateFlow()

    private val _qrSyncStatusMessage = MutableStateFlow(KelpI18n.current.qrLegacyPrompt)
    val qrSyncStatusMessage: StateFlow<String> = _qrSyncStatusMessage.asStateFlow()

    private val _updateState = MutableStateFlow(AppUpdateUiState())
    val updateState: StateFlow<AppUpdateUiState> = _updateState.asStateFlow()

    private val _updateBannerDismissed = MutableStateFlow(false)
    val updateBannerDismissed: StateFlow<Boolean> = _updateBannerDismissed.asStateFlow()

    private val _pendingCrashReport = MutableStateFlow<KelpCrashReport?>(null)
    val pendingCrashReport: StateFlow<KelpCrashReport?> = _pendingCrashReport.asStateFlow()

    private val _selectedMoviesGenreId = MutableStateFlow<Int?>(null)
    val selectedMoviesGenreId: StateFlow<Int?> = _selectedMoviesGenreId.asStateFlow()

    private val _selectedSeriesGenreId = MutableStateFlow<Int?>(null)
    val selectedSeriesGenreId: StateFlow<Int?> = _selectedSeriesGenreId.asStateFlow()

    private val _genreFilteredMovies = MutableStateFlow<List<MediaSummary>>(emptyList())
    val genreFilteredMovies: StateFlow<List<MediaSummary>> = _genreFilteredMovies.asStateFlow()

    private val _genreFilteredSeries = MutableStateFlow<List<MediaSummary>>(emptyList())
    val genreFilteredSeries: StateFlow<List<MediaSummary>> = _genreFilteredSeries.asStateFlow()

    private val _isGenreFilterLoading = MutableStateFlow(false)
    val isGenreFilterLoading: StateFlow<Boolean> = _isGenreFilterLoading.asStateFlow()

    private val _showProfilePickerOnStartup = MutableStateFlow(false)
    val showProfilePickerOnStartup: StateFlow<Boolean> = _showProfilePickerOnStartup.asStateFlow()

    private val _effectiveLanguage = MutableStateFlow("cs-CZ")
    val effectiveLanguage: StateFlow<String> = _effectiveLanguage.asStateFlow()

    private val _profileStatsById = MutableStateFlow<Map<String, ProfileStatsSummary>>(emptyMap())
    val profileStatsById: StateFlow<Map<String, ProfileStatsSummary>> = _profileStatsById.asStateFlow()

    private val pinAttemptsByKey = mutableMapOf<String, Int>()
    private val pinLockoutUntilByKey = mutableMapOf<String, Long>()
    private var lastObservedProfileId: String? = null
    private var lastObservedProfileKids: Boolean? = null
    private var lastObservedProfileKidsAge: Int? = null
    private var lastObservedProfileLang: String? = null

    private var liveTvSourcesUpdatedAtMs: Long = 0L

    val syncCoordinator: SyncCoordinator = SyncCoordinator(
        scope = this.scope,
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
                subtitleEncoding = s.subtitleEncoding,
                p2pMode = s.p2pMode,
                torrServerUrl = s.torrServerUrl,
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
                subtitleEncoding = shared.subtitleEncoding,
                p2pMode = shared.p2pMode,
                torrServerUrl = shared.torrServerUrl,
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
            this.scope.launch {
                val persisted = storage.loadInstalledAddons()
                addonRegistry.restorePersistedAddons(persisted)
            }
        },
        isPlaybackActiveProvider = { _activeStream.value != null }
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
    private var liveClockJob: Job? = null
    private var shortEpgJob: Job? = null
    private var genreFilterJob: Job? = null
    private var updateJob: Job? = null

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

        applyEffectiveLanguageForProfile(storage.activeProfile.value, _appSettings.value)
        _searchState.value = _searchState.value.copy(
            history = loadSearchHistoryForProfile(storage.activeProfile.value.id)
        )

        storage.getCachedMetadata("kelp_livetv_sources")?.let { rawSources ->
            runCatching {
                StremioAddonClient.DefaultStremioJson.decodeFromString(
                    ListSerializer(LiveTvSource.serializer()),
                    rawSources
                )
            }.getOrNull()?.let { savedSources ->
                val (cachedChannels, chUpdatedAt) = storage.loadLiveTvChannelsCache()
                val minStopSec = (currentTimeMillis() / 1000L) - 7L * 86_400L
                val cachedEpg = storage.loadLiveTvEpgCache(minStopSec)
                val lastRefresh = maxOf(chUpdatedAt, cachedEpg.updatedAtMs)
                _liveTvState.value = _liveTvState.value.copy(
                    sources = savedSources,
                    channels = cachedChannels,
                    epgByChannel = cachedEpg.epgByChannel,
                    epgAliasToChannelId = cachedEpg.aliases,
                    epgChannelsMeta = cachedEpg.channelsMeta,
                    channelPreferences = storage.liveTvChannelPrefs.value,
                    hiddenGroups = storage.hiddenLiveTvGroups.value,
                    lastUpdatedEpochMs = lastRefresh
                )
                val cacheAgeMs = currentTimeMillis() - lastRefresh
                val cacheStale = cachedChannels.isEmpty() || lastRefresh <= 0L || cacheAgeMs > LIVE_TV_CACHE_TTL_MS
                if (savedSources.any { it.enabled } && cacheStale) {
                    refreshAllLiveTvSources(force = false)
                }
            }
        }

        this.scope.launch {
            storage.liveTvChannelPrefs.collect { prefs ->
                _liveTvState.value = _liveTvState.value.copy(channelPreferences = prefs)
            }
        }
        this.scope.launch {
            storage.hiddenLiveTvGroups.collect { hidden ->
                _liveTvState.value = _liveTvState.value.copy(hiddenGroups = hidden)
            }
        }
        if (!inMemoryDatabase) {
            liveClockJob = this.scope.launch {
                while (isActive) {
                    _nowEpochSeconds.value = currentTimeMillis() / 1000L
                    delay(15_000L)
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
        _showProfilePickerOnStartup.value = !shouldDisplayOnboarding && when (_appSettings.value.profileStartupPromptMode.lowercase()) {
            PROFILE_STARTUP_PROMPT_ALWAYS -> true
            PROFILE_STARTUP_PROMPT_NEVER -> false
            else -> storage.profiles.value.size > 1
        }
        refreshProfileStats()

        this.scope.launch {
            storage.activeProfile.collect { profile ->
                val profileChanged = lastObservedProfileId != profile.id
                val feedCriteriaChanged = profileChanged ||
                    lastObservedProfileKids != profile.isKids ||
                    lastObservedProfileKidsAge != profile.effectiveKidsMaxAgeRating ||
                    lastObservedProfileLang != profile.preferredLanguage
                lastObservedProfileId = profile.id
                lastObservedProfileKids = profile.isKids
                lastObservedProfileKidsAge = profile.effectiveKidsMaxAgeRating
                lastObservedProfileLang = profile.preferredLanguage

                val prevLang = _effectiveLanguage.value
                applyEffectiveLanguageForProfile(profile, _appSettings.value)
                applyPlayerEngineConfig(_appSettings.value, profile)
                if (prevLang != _effectiveLanguage.value) {
                    _homeWidgets.value = defaultHomeWidgets()
                }

                if (profileChanged) {
                    val profileHistory = loadSearchHistoryForProfile(profile.id)
                    _searchState.value = SearchViewState(history = profileHistory)
                }
                if (feedCriteriaChanged) {
                    _selectedMoviesGenreId.value = null
                    _selectedSeriesGenreId.value = null
                    _genreFilteredMovies.value = emptyList()
                    _genreFilteredSeries.value = emptyList()
                }

                val persistedAddons = storage.loadInstalledAddons()
                addonRegistry.restorePersistedAddons(persistedAddons)
                syncLocalDiskAddon(_appSettings.value.localStorageEnabled, _appSettings.value.localFolders)
                offlineManager.refreshStorageStats()
                refreshProfileStats()
                if (feedCriteriaChanged) {
                    refreshDiscoveryFeeds()
                }
            }
        }
        this.scope.launch {
            storage.upNextItems.collect { upNextList ->
                _discoveryFeed.value = _discoveryFeed.value.copy(upNext = upNextList)
            }
        }
        if (!inMemoryDatabase) {
            this.scope.launch {
                storage.watchedItems.collect { items ->
                    if (items.isNotEmpty()) {
                        scheduleWatchedAndLibraryEnrichment()
                    }
                }
            }
            this.scope.launch {
                storage.mediaListItemsByListId.collect { listsMap ->
                    if (listsMap.values.any { it.isNotEmpty() }) {
                        scheduleWatchedAndLibraryEnrichment()
                    }
                }
            }
        }

        _streamPickerSortMode.value = parseStreamSortMode(_appSettings.value.streamDefaultSortMode)
        applyImageCacheProfile(_appSettings.value.imageMemoryCacheProfile)
        applyPlayerEngineConfig(_appSettings.value, storage.activeProfile.value)

        storage.onSyncableDataMutated = {
            refreshProfileStats()
            syncCoordinator.scheduleAutoSync()
        }
        syncCoordinator.startIfEnabled()

        if (!inMemoryDatabase) {
            KelpLogger.info(
                "APP",
                "KELP ${page.kelp.KelpVersion.NAME} started (lang=${_effectiveLanguage.value}, dist=${page.kelp.core.platform.currentDistributionChannel()})"
            )
            _pendingCrashReport.value = runCatching { KelpDiagnosticsStore.loadPendingCrashReport() }.getOrNull()
            if (isInAppUpdaterSupported && _appSettings.value.autoCheckUpdatesEnabled) {
                val lastCheckMs = storage.getCachedMetadata(UPDATE_LAST_CHECK_CACHE_KEY)?.toLongOrNull() ?: 0L
                val now = currentTimeMillis()
                if (now - lastCheckMs >= UPDATE_AUTO_CHECK_INTERVAL_MS) {
                    this.scope.launch {
                        delay(4_000L)
                        checkForUpdates(manual = false)
                    }
                }
            }
        }
    }

    private var libraryEnrichmentJob: Job? = null
    private val enrichedArtworkKeys = mutableSetOf<String>()
    private val enrichedSeriesProgressIds = mutableSetOf<Int>()

    private fun scheduleWatchedAndLibraryEnrichment() {
        if (inMemoryDatabase) return
        libraryEnrichmentJob?.cancel()
        libraryEnrichmentJob = scope.launch {
            delay(350L)
            val watchedSnapshot = storage.watchedItems.value
            val listItemsSnapshot = storage.mediaListItemsByListId.value.values.flatten()

            // 1. Enrich series progress (status / seasons / last_episode_to_air / next_episode_to_air) & backdrops for watched shows
            val watchedShowIds = watchedSnapshot
                .filter { it.type == WatchedType.EPISODE }
                .map { it.showTmdbId ?: it.tmdbId }
                .filter { it > 0 }
                .distinct()
                .take(25)

            for (showId in watchedShowIds) {
                val needsBackdrop = watchedSnapshot.any {
                    it.type == WatchedType.EPISODE &&
                        (it.showTmdbId == showId || it.tmdbId == showId) &&
                        (it.backdropPath.isNullOrBlank() || it.backdropPath == it.posterPath)
                }
                val cached = storage.getCachedSeriesProgressInfo(showId)
                if (cached != null) {
                    if (needsBackdrop && !cached.backdropUrl.isNullOrBlank()) {
                        storage.updateWatchedItemArtwork(WatchedType.EPISODE, showId, cached.posterUrl, cached.backdropUrl)
                    }
                    continue
                }
                if (showId in enrichedSeriesProgressIds) continue
                enrichedSeriesProgressIds.add(showId)
                val tv = runCatching { tmdbClient.fetchTvDetails(showId) }.getOrNull() ?: continue
                val info = tv.toSeriesProgressInfo(currentTimeMillis())
                storage.upsertSeriesProgressInfo(info)
                val summary = tv.toSummary()
                storage.updateWatchedItemArtwork(WatchedType.EPISODE, showId, summary.posterUrl, summary.backdropUrl)
                storage.updateCollectionItemArtwork(showId, MediaType.SERIES, summary.posterUrl, summary.backdropUrl)
            }

            // 2. Backfill 16:9 backdrops for watched movies missing backdrop_path
            val watchedMovieIdsMissingBackdrop = watchedSnapshot
                .filter {
                    it.type == WatchedType.MOVIE &&
                        it.tmdbId > 0 &&
                        (it.backdropPath.isNullOrBlank() || it.backdropPath == it.posterPath)
                }
                .map { it.tmdbId }
                .distinct()
                .take(25)

            for (movieId in watchedMovieIdsMissingBackdrop) {
                val key = "MOVIE:$movieId"
                if (key in enrichedArtworkKeys) continue
                enrichedArtworkKeys.add(key)
                val movie = runCatching { tmdbClient.fetchMovieDetails(movieId) }.getOrNull() ?: continue
                val summary = movie.toSummary()
                storage.updateWatchedItemArtwork(WatchedType.MOVIE, movieId, summary.posterUrl, summary.backdropUrl)
                storage.updateCollectionItemArtwork(movieId, MediaType.MOVIE, summary.posterUrl, summary.backdropUrl)
            }

            // 3. Backfill 16:9 backdrops for collection items missing a distinct backdropUrl
            val collectionMissingBackdrop = listItemsSnapshot
                .filter {
                    (it.tmdbId ?: 0) > 0 &&
                        (it.backdropUrl.isNullOrBlank() || it.backdropUrl == it.posterUrl)
                }
                .distinctBy { "${it.type.name}:${it.tmdbId}" }
                .take(25)

            for (item in collectionMissingBackdrop) {
                val tid = item.tmdbId ?: continue
                val key = "${item.type.name}:$tid"
                if (key in enrichedArtworkKeys) continue
                enrichedArtworkKeys.add(key)
                if (item.type == MediaType.MOVIE) {
                    val movie = runCatching { tmdbClient.fetchMovieDetails(tid) }.getOrNull() ?: continue
                    val summary = movie.toSummary()
                    storage.updateCollectionItemArtwork(tid, MediaType.MOVIE, summary.posterUrl, summary.backdropUrl)
                } else {
                    val tv = runCatching { tmdbClient.fetchTvDetails(tid) }.getOrNull() ?: continue
                    val summary = tv.toSummary()
                    storage.updateCollectionItemArtwork(tid, MediaType.SERIES, summary.posterUrl, summary.backdropUrl)
                }
            }
        }
    }

    private fun applyEffectiveLanguageForProfile(profile: AppProfile, settings: KelpAppSettings) {
        val resolved = profile.preferredLanguage?.takeIf { it.isNotBlank() } ?: settings.language
        _effectiveLanguage.value = resolved
        KelpI18n.setLanguageCode(resolved)
        tmdbClient.language = resolved
    }

    private fun parseStreamSortMode(raw: String): StreamSortMode = when (raw.lowercase()) {
        "addon_order", "addons" -> StreamSortMode.ADDON_ORDER
        "quality", "resolution" -> StreamSortMode.RESOLUTION
        "size", "size_desc" -> StreamSortMode.SIZE_DESC
        "size_asc" -> StreamSortMode.SIZE_ASC
        "language" -> StreamSortMode.LANGUAGE
        else -> StreamSortMode.RECOMMENDED
    }

    fun moveAddonUp(addonId: String) {
        scope.launch {
            addonRegistry.moveAddonUp(addonId)
        }
    }

    fun moveAddonDown(addonId: String) {
        scope.launch {
            addonRegistry.moveAddonDown(addonId)
        }
    }

    fun reorderAddons(orderedIds: List<String>) {
        scope.launch {
            addonRegistry.reorderAddons(orderedIds)
        }
    }

    private fun applyImageCacheProfile(profile: String) {
        when (profile.lowercase()) {
            "low" -> KelpImageMemoryCache.configureBudget(maxEntries = 45, maxBytes = 28L * 1024L * 1024L)
            "high" -> KelpImageMemoryCache.configureBudget(maxEntries = 180, maxBytes = 112L * 1024L * 1024L)
            else -> KelpImageMemoryCache.configureBudget(
                maxEntries = KelpImageMemoryCache.DEFAULT_MAX_ENTRIES,
                maxBytes = KelpImageMemoryCache.DEFAULT_MAX_BYTES
            )
        }
    }

    private fun applyPlayerEngineConfig(
        settings: KelpAppSettings,
        profile: AppProfile = storage.activeProfile.value
    ) {
        playerBackend.applyEngineConfig(settings.toPlayerEngineConfig(profile))
    }

    private suspend fun syncLocalDiskAddon(enabled: Boolean, folders: List<String>) {
        val cleaned = folders.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (enabled && cleaned.isNotEmpty()) {
            addonRegistry.installLocalDiskSource(
                id = "local_disk",
                name = KelpI18n.current.localStorageName,
                directoryPaths = cleaned,
                priority = 110,
                persist = false
            )
        } else if (addonRegistry.getResolverById("local_disk") != null) {
            addonRegistry.uninstallAddon("local_disk")
        }
    }

    fun addLocalMediaFolder(rawPath: String): Boolean {
        val clean = rawPath.trim()
        if (clean.isBlank()) return false
        val current = _appSettings.value.localFolders
        if (current.any { it.equals(clean, ignoreCase = false) }) return true
        val next = current + clean
        updateSettings { it.copy(localStorageEnabled = true, localFolders = next) }
        return true
    }

    fun removeLocalMediaFolder(path: String) {
        val next = _appSettings.value.localFolders.filterNot { it == path }
        updateSettings { it.copy(localFolders = next) }
    }

    fun adjustSubtitleDelayMs(deltaMs: Int) {
        val next = (_appSettings.value.subtitleDelayMs + deltaMs).coerceIn(-5_000, 5_000)
        updateSettings { it.copy(subtitleDelayMs = next) }
        playerBackend.setSubtitleDelayMs(next)
    }

    fun resetSubtitleDelayMs() {
        updateSettings { it.copy(subtitleDelayMs = 0) }
        playerBackend.setSubtitleDelayMs(0)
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
        val rawCandidate = transform(previous)
        // Keep legacy boolean skipIntroEnabled and new tri-state skipIntroMode in lockstep
        val candidate = when {
            rawCandidate.skipIntroMode != previous.skipIntroMode -> {
                rawCandidate.copy(skipIntroEnabled = !rawCandidate.skipIntroMode.equals("off", ignoreCase = true))
            }
            rawCandidate.skipIntroEnabled != previous.skipIntroEnabled -> {
                val nextMode = if (!rawCandidate.skipIntroEnabled) {
                    "off"
                } else if (rawCandidate.skipIntroMode.equals("off", ignoreCase = true)) {
                    "button"
                } else {
                    rawCandidate.skipIntroMode
                }
                rawCandidate.copy(skipIntroMode = nextMode)
            }
            else -> rawCandidate
        }
        val sharedChanged = previous.language != candidate.language ||
            previous.subtitleFontSizeSp != candidate.subtitleFontSizeSp ||
            previous.subtitleColorHex != candidate.subtitleColorHex ||
            previous.subtitleBgColorHex != candidate.subtitleBgColorHex ||
            previous.subtitleBgOpacity != candidate.subtitleBgOpacity ||
            previous.subtitleFontWeight != candidate.subtitleFontWeight ||
            previous.subtitleBottomOffsetDp != candidate.subtitleBottomOffsetDp ||
            previous.subtitleEncoding != candidate.subtitleEncoding ||
            previous.p2pMode != candidate.p2pMode ||
            previous.torrServerUrl != candidate.torrServerUrl ||
            previous.skipIntroEnabled != candidate.skipIntroEnabled ||
            previous.upNextPopupEnabled != candidate.upNextPopupEnabled ||
            previous.autoPlayNextEpisodeEnabled != candidate.autoPlayNextEpisodeEnabled
        val updated = if (sharedChanged) {
            candidate.copy(sharedSettingsUpdatedAtMs = currentTimeMillis())
        } else {
            candidate
        }
        _appSettings.value = updated
        val prevEffectiveLang = _effectiveLanguage.value
        applyEffectiveLanguageForProfile(storage.activeProfile.value, updated)
        persistSettings(updated)
        if (sharedChanged) {
            syncCoordinator.scheduleAutoSync()
        }
        if (prevEffectiveLang != _effectiveLanguage.value) {
            _homeWidgets.value = defaultHomeWidgets()
            refreshDiscoveryFeeds()
        }
        if (previous.offlineStorageDir != updated.offlineStorageDir) {
            offlineManager.refreshStorageStats()
        }
        if (previous.imageMemoryCacheProfile != updated.imageMemoryCacheProfile) {
            applyImageCacheProfile(updated.imageMemoryCacheProfile)
        }
        if (previous.streamDefaultSortMode != updated.streamDefaultSortMode) {
            _streamPickerSortMode.value = parseStreamSortMode(updated.streamDefaultSortMode)
        }
        if (previous.localStorageEnabled != updated.localStorageEnabled || previous.localFolders != updated.localFolders) {
            scope.launch {
                syncLocalDiskAddon(updated.localStorageEnabled, updated.localFolders)
            }
        }
        val activeProf = storage.activeProfile.value
        if (previous.toPlayerEngineConfig(activeProf) != updated.toPlayerEngineConfig(activeProf)) {
            applyPlayerEngineConfig(updated, activeProf)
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
            val activeProf = storage.activeProfile.value
            val isKids = activeProf.isKids
            val maxAge = activeProf.effectiveKidsMaxAgeRating

            coroutineScope {
                val trendingMoviesDef = async {
                    runCatching {
                        if (isKids) {
                            tmdbClient.discoverKidsMovies(maxAgeRating = maxAge, sortBy = "popularity.desc", page = 1)
                                .map { it.toSummary() }
                        } else {
                            tmdbClient.fetchTrendingMovies(page = 1).map { it.toSummary() }
                        }
                    }.getOrDefault(emptyList())
                }
                val trendingTvDef = async {
                    runCatching {
                        if (isKids) {
                            tmdbClient.discoverKidsTv(maxAgeRating = maxAge, sortBy = "popularity.desc", page = 1)
                                .map { it.toSummary() }
                        } else {
                            tmdbClient.fetchTrendingTv(page = 1).map { it.toSummary() }
                        }
                    }.getOrDefault(emptyList())
                }
                val popMoviesDef = async {
                    runCatching {
                        if (isKids) {
                            tmdbClient.discoverKidsMovies(maxAgeRating = maxAge, sortBy = "popularity.desc", page = 2)
                                .map { it.toSummary() }
                        } else {
                            tmdbClient.fetchPopularMovies(page = 1).map { it.toSummary() }
                        }
                    }.getOrDefault(emptyList())
                }
                val popTvDef = async {
                    runCatching {
                        if (isKids) {
                            tmdbClient.discoverKidsTv(maxAgeRating = maxAge, sortBy = "popularity.desc", page = 2)
                                .map { it.toSummary() }
                        } else {
                            tmdbClient.fetchPopularTv(page = 1).map { it.toSummary() }
                        }
                    }.getOrDefault(emptyList())
                }
                val topMoviesDef = async {
                    runCatching {
                        if (isKids) {
                            tmdbClient.discoverKidsMovies(maxAgeRating = maxAge, sortBy = "vote_average.desc", page = 1)
                                .map { it.toSummary() }
                        } else {
                            tmdbClient.fetchTopRatedMovies(page = 1).map { it.toSummary() }
                        }
                    }.getOrDefault(emptyList())
                }
                val topTvDef = async {
                    runCatching {
                        if (isKids) {
                            tmdbClient.discoverKidsTv(maxAgeRating = maxAge, sortBy = "vote_average.desc", page = 1)
                                .map { it.toSummary() }
                        } else {
                            tmdbClient.fetchTopRatedTv(page = 1).map { it.toSummary() }
                        }
                    }.getOrDefault(emptyList())
                }
                val nowPlayingDef = async {
                    runCatching {
                        if (isKids) {
                            tmdbClient.discoverKidsMovies(maxAgeRating = maxAge, sortBy = "primary_release_date.desc", page = 1)
                                .map { it.toSummary() }
                        } else {
                            tmdbClient.fetchNowPlayingMovies(page = 1).map { it.toSummary() }
                        }
                    }.getOrDefault(emptyList())
                }
                val onTheAirDef = async {
                    runCatching {
                        if (isKids) {
                            tmdbClient.discoverKidsTv(maxAgeRating = maxAge, sortBy = "first_air_date.desc", page = 1)
                                .map { it.toSummary() }
                        } else {
                            tmdbClient.fetchOnTheAirTv(page = 1).map { it.toSummary() }
                        }
                    }.getOrDefault(emptyList())
                }
                val upcomingMoviesDef = async {
                    runCatching {
                        if (isKids) {
                            tmdbClient.discoverKidsMovies(maxAgeRating = maxAge, sortBy = "primary_release_date.desc", page = 2)
                                .map { it.toSummary() }
                        } else {
                            tmdbClient.fetchUpcomingMovies(page = 1).map { it.toSummary() }
                        }
                    }.getOrDefault(emptyList())
                }
                val genreRowsDef = async {
                    val s = KelpI18n.current
                    if (isKids) {
                        val kidsAnimMovies = async {
                            runCatching {
                                tmdbClient.discoverMoviesByGenre(genreId = 16, isKids = true, maxAgeRating = maxAge, page = 1)
                                    .map { it.toSummary() }
                            }.getOrDefault(emptyList())
                        }
                        val kidsFamilyMovies = async {
                            runCatching {
                                tmdbClient.discoverMoviesByGenre(genreId = 10751, isKids = true, maxAgeRating = maxAge, page = 1)
                                    .map { it.toSummary() }
                            }.getOrDefault(emptyList())
                        }
                        val kidsAnimTv = async {
                            runCatching {
                                tmdbClient.discoverTvByGenre(genreId = 16, isKids = true, maxAgeRating = maxAge, page = 1)
                                    .map { it.toSummary() }
                            }.getOrDefault(emptyList())
                        }
                        listOfNotNull(
                            kidsAnimMovies.await().take(20).takeIf { it.isNotEmpty() }?.let {
                                DiscoveryCustomRow("genre_movie_anim", s.homeRowFamilyAnimation, it, MediaType.MOVIE)
                            },
                            kidsFamilyMovies.await().take(20).takeIf { it.isNotEmpty() }?.let {
                                DiscoveryCustomRow("genre_movie_family", s.genreName(10751), it, MediaType.MOVIE)
                            },
                            kidsAnimTv.await().take(20).takeIf { it.isNotEmpty() }?.let {
                                DiscoveryCustomRow("genre_tv_anim", s.homeRowFamilyAnimation, it, MediaType.SERIES)
                            }
                        )
                    } else {
                        val actionMovies = async {
                            runCatching { tmdbClient.discoverMoviesByGenre(genreId = 28, page = 1).map { it.toSummary() } }
                                .getOrDefault(emptyList())
                        }
                        val scifiMovies = async {
                            runCatching { tmdbClient.discoverMoviesByGenre(genreId = 878, page = 1).map { it.toSummary() } }
                                .getOrDefault(emptyList())
                        }
                        val comedyMovies = async {
                            runCatching { tmdbClient.discoverMoviesByGenre(genreId = 35, page = 1).map { it.toSummary() } }
                                .getOrDefault(emptyList())
                        }
                        val crimeTv = async {
                            runCatching { tmdbClient.discoverTvByGenre(genreId = 80, page = 1).map { it.toSummary() } }
                                .getOrDefault(emptyList())
                        }
                        val scifiTv = async {
                            runCatching { tmdbClient.discoverTvByGenre(genreId = 10765, page = 1).map { it.toSummary() } }
                                .getOrDefault(emptyList())
                        }
                        val dramaTv = async {
                            runCatching { tmdbClient.discoverTvByGenre(genreId = 18, page = 1).map { it.toSummary() } }
                                .getOrDefault(emptyList())
                        }
                        listOfNotNull(
                            actionMovies.await().take(20).takeIf { it.isNotEmpty() }?.let {
                                DiscoveryCustomRow("genre_movie_action", s.homeRowActionAdventure, it, MediaType.MOVIE)
                            },
                            scifiMovies.await().take(20).takeIf { it.isNotEmpty() }?.let {
                                DiscoveryCustomRow("genre_movie_scifi", s.homeRowSciFiFantasy, it, MediaType.MOVIE)
                            },
                            comedyMovies.await().take(20).takeIf { it.isNotEmpty() }?.let {
                                DiscoveryCustomRow("genre_movie_comedy", s.homeRowComedy, it, MediaType.MOVIE)
                            },
                            scifiTv.await().take(20).takeIf { it.isNotEmpty() }?.let {
                                DiscoveryCustomRow("genre_tv_scifi", s.homeRowSciFiFantasy, it, MediaType.SERIES)
                            },
                            crimeTv.await().take(20).takeIf { it.isNotEmpty() }?.let {
                                DiscoveryCustomRow("genre_tv_crime", s.homeRowCrimeThriller, it, MediaType.SERIES)
                            },
                            dramaTv.await().take(20).takeIf { it.isNotEmpty() }?.let {
                                DiscoveryCustomRow("genre_tv_drama", s.homeRowDrama, it, MediaType.SERIES)
                            }
                        )
                    }
                }
                val catalogRowsDef = async {
                    val s = KelpI18n.current
                    val catalogAddons = addonRegistry.getActiveResolvers().filter {
                        AddonCapability.CATALOG in it.manifest.capabilities
                    }
                    val customRows = mutableListOf<DiscoveryCustomRow>()
                    val combinedRaw = mutableListOf<MediaSummary>()
                    val tasks = mutableListOf<Pair<String, suspend () -> DiscoveryCustomRow?>>()
                    for (provider in catalogAddons) {
                        if (provider is StremioAddonClient) {
                            val browseable = provider.rawStremioManifest.catalogs
                                .filter { cat ->
                                    cat.extra.none { it.isRequired } &&
                                        cat.type.lowercase() in setOf("movie", "series", "tv")
                                }
                                .take(2)
                            for (cat in browseable) {
                                if (tasks.size >= 4) break
                                val mType = if (cat.type.equals("movie", ignoreCase = true)) MediaType.MOVIE else MediaType.SERIES
                                val rowId = "addon_${provider.id}_${cat.type}_${cat.id}"
                                val rowTitle = s.homeAddonCatalogTitle(provider.manifest.name, cat.name)
                                tasks += rowId to {
                                    val fetched = withTimeoutOrNull(8_000L) {
                                        runCatching { provider.fetchCatalog(mType, catalogId = cat.id) }.getOrDefault(emptyList())
                                    }.orEmpty()
                                    val filtered = if (isKids) {
                                        fetched.filter { TmdbApiClient.isKidsAppropriate(it, maxAge) }
                                    } else {
                                        fetched
                                    }
                                    val deduped = filtered.distinctBy { "${it.type.name}_${it.id}" }.take(20)
                                    if (deduped.isNotEmpty()) DiscoveryCustomRow(rowId, rowTitle, deduped, mType) else null
                                }
                            }
                        } else if (tasks.size < 4) {
                            val rowId = "addon_${provider.id}_top"
                            val rowTitle = provider.manifest.name
                            tasks += rowId to {
                                val fetched = withTimeoutOrNull(8_000L) {
                                    runCatching { provider.fetchCatalog(MediaType.MOVIE, catalogId = "top") }.getOrDefault(emptyList())
                                }.orEmpty()
                                val filtered = if (isKids) {
                                    fetched.filter { TmdbApiClient.isKidsAppropriate(it, maxAge) }
                                } else {
                                    fetched
                                }
                                val deduped = filtered.distinctBy { "${it.type.name}_${it.id}" }.take(20)
                                if (deduped.isNotEmpty()) DiscoveryCustomRow(rowId, rowTitle, deduped, MediaType.MOVIE) else null
                            }
                        }
                    }
                    val resolvedRows = tasks.map { (_, loader) -> async { loader() } }.awaitAll().filterNotNull()
                    customRows.addAll(resolvedRows)
                    resolvedRows.forEach { combinedRaw.addAll(it.items) }
                    combinedRaw.distinctBy { "${it.type.name}_${it.id}" }.take(20) to customRows
                }

                val fallbackList = fallbackDiscoveryCatalog().let { fb ->
                    if (isKids) fb.filter { TmdbApiClient.isKidsAppropriate(it, maxAge) }.ifEmpty { fb } else fb
                }
                val trendingMovies = trendingMoviesDef.await()
                val trendingTv = trendingTvDef.await()
                val combinedTrending = (trendingMovies + trendingTv)
                    .distinctBy { "${it.type.name}_${it.id}" }
                    .sortedByDescending { it.voteAverage }
                    .ifEmpty { fallbackList }

                val popMovies = popMoviesDef.await()
                    .ifEmpty { trendingMovies }
                    .ifEmpty { fallbackList.filter { it.type == MediaType.MOVIE } }
                val popTv = popTvDef.await()
                    .ifEmpty { trendingTv }
                    .ifEmpty { fallbackList.filter { it.type == MediaType.SERIES } }
                val topMovies = topMoviesDef.await().ifEmpty { popMovies }
                val topTv = topTvDef.await().ifEmpty { popTv }
                val nowPlaying = nowPlayingDef.await().ifEmpty { popMovies }
                val upcomingMovies = upcomingMoviesDef.await()
                val onTheAir = onTheAirDef.await().ifEmpty { popTv }
                val (fromCatalogsRaw, addonCatalogRows) = catalogRowsDef.await()
                val fromCatalogs = fromCatalogsRaw.ifEmpty { nowPlaying.take(20) }
                val genreRows = genreRowsDef.await()

                val recommended = (topTv.take(10) + topMovies.take(10)).ifEmpty { fallbackList }
                val heroCandidates = combinedTrending.filter { !it.backdropUrl.isNullOrBlank() }
                    .ifEmpty { combinedTrending }
                    .take(6)

                _discoveryFeed.value = DiscoveryFeedState(
                    isLoading = false,
                    heroItems = heroCandidates,
                    upNext = storage.upNextItems.value,
                    trending = combinedTrending.take(20),
                    trendingMovies = trendingMovies.ifEmpty { popMovies }.take(20),
                    trendingTv = trendingTv.ifEmpty { popTv }.take(20),
                    newlyAddedFromCatalogs = fromCatalogs,
                    popularMovies = popMovies.take(20),
                    popularTv = popTv.take(20),
                    topRatedMovies = topMovies.take(20),
                    topRatedTv = topTv.take(20),
                    onTheAirTv = onTheAir.take(20),
                    nowPlayingMovies = nowPlaying.take(20),
                    upcomingMovies = upcomingMovies.take(20),
                    recommended = recommended,
                    genreShowcaseRows = genreRows,
                    addonCatalogRows = addonCatalogRows
                )
            }
        }
    }

    fun availableGenresFor(mediaType: MediaType, strings: KelpStrings = KelpI18n.current): List<Pair<Int, String>> {
        val isKids = storage.activeProfile.value.isKids
        val ids = when {
            isKids && mediaType == MediaType.MOVIE -> listOf(16, 10751, 12, 35, 14)
            isKids && mediaType == MediaType.SERIES -> listOf(16, 10762, 10751, 35)
            mediaType == MediaType.MOVIE -> listOf(28, 12, 878, 35, 18, 53, 80, 14, 16, 27, 10751, 99)
            else -> listOf(10759, 10765, 18, 35, 80, 9648, 16, 10751, 99)
        }
        return ids.mapNotNull { id ->
            val label = strings.genreName(id)
            if (label.isNotBlank()) id to label else null
        }
    }

    fun selectMoviesGenre(genreId: Int?) {
        _selectedMoviesGenreId.value = genreId
        if (genreId == null) {
            _genreFilteredMovies.value = emptyList()
            _isGenreFilterLoading.value = false
            return
        }
        genreFilterJob?.cancel()
        _isGenreFilterLoading.value = true
        val activeProf = storage.activeProfile.value
        genreFilterJob = scope.launch {
            val items = runCatching {
                tmdbClient.discoverMoviesByGenre(
                    genreId = genreId,
                    isKids = activeProf.isKids,
                    maxAgeRating = activeProf.effectiveKidsMaxAgeRating,
                    page = 1
                ).map { it.toSummary() }
            }.getOrDefault(emptyList())
            if (_selectedMoviesGenreId.value == genreId) {
                _genreFilteredMovies.value = items
                _isGenreFilterLoading.value = false
            }
        }
    }

    fun selectSeriesGenre(genreId: Int?) {
        _selectedSeriesGenreId.value = genreId
        if (genreId == null) {
            _genreFilteredSeries.value = emptyList()
            _isGenreFilterLoading.value = false
            return
        }
        genreFilterJob?.cancel()
        _isGenreFilterLoading.value = true
        val activeProf = storage.activeProfile.value
        genreFilterJob = scope.launch {
            val items = runCatching {
                tmdbClient.discoverTvByGenre(
                    genreId = genreId,
                    isKids = activeProf.isKids,
                    maxAgeRating = activeProf.effectiveKidsMaxAgeRating,
                    page = 1
                ).map { it.toSummary() }
            }.getOrDefault(emptyList())
            if (_selectedSeriesGenreId.value == genreId) {
                _genreFilteredSeries.value = items
                _isGenreFilterLoading.value = false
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
                    val recs = recsDef.await().let { raw ->
                        val prof = storage.activeProfile.value
                        if (prof.isKids) raw.filter { TmdbApiClient.isKidsAppropriate(it, prof.effectiveKidsMaxAgeRating) } else raw
                    }
                    val resolvedSummary = movie?.toSummary() ?: offlineMovie?.toMediaSummary() ?: summary
                    if (movie != null) {
                        storage.updateWatchedItemArtwork(
                            type = WatchedType.MOVIE,
                            tmdbId = tmdbId,
                            posterPath = resolvedSummary.posterUrl,
                            backdropPath = resolvedSummary.backdropUrl
                        )
                        storage.updateCollectionItemArtwork(
                            tmdbId = tmdbId,
                            type = MediaType.MOVIE,
                            posterUrl = resolvedSummary.posterUrl,
                            backdropUrl = resolvedSummary.backdropUrl
                        )
                    }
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
                    val recs = recsDef.await().let { raw ->
                        val prof = storage.activeProfile.value
                        if (prof.isKids) raw.filter { TmdbApiClient.isKidsAppropriate(it, prof.effectiveKidsMaxAgeRating) } else raw
                    }
                    val resolvedSummary = tv?.toSummary() ?: offlineShowItems.firstOrNull()?.toMediaSummary() ?: summary
                    if (tv != null) {
                        storage.upsertSeriesProgressInfo(tv.toSeriesProgressInfo(currentTimeMillis()))
                        storage.updateWatchedItemArtwork(
                            type = WatchedType.EPISODE,
                            tmdbId = tmdbId,
                            posterPath = resolvedSummary.posterUrl,
                            backdropPath = resolvedSummary.backdropUrl
                        )
                        storage.updateCollectionItemArtwork(
                            tmdbId = tmdbId,
                            type = MediaType.SERIES,
                            posterUrl = resolvedSummary.posterUrl,
                            backdropUrl = resolvedSummary.backdropUrl
                        )
                    }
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
        mode: StreamPickerMode = StreamPickerMode.PLAY,
        forceManualPicker: Boolean = false
    ) {
        val current = _detailState.value ?: return
        val shouldAutoSelect = mode == StreamPickerMode.PLAY &&
            !forceManualPicker &&
            _appSettings.value.autoSelectBestStreamEnabled
        _streamPickerSortMode.value = parseStreamSortMode(_appSettings.value.streamDefaultSortMode)
        _detailState.value = current.copy(
            selectedSeason = season,
            selectedEpisode = episode,
            showStreamSelectDialog = true,
            streamPickerMode = mode
        )
        triggerParallelStreamSearch(
            summary = current.summary,
            season = season,
            episode = episode,
            autoSelectOnFinish = shouldAutoSelect
        )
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
                    episodes = eps,
                    backdropPath = current.summary.backdropUrl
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
        episodes: List<TvEpisode>,
        backdropPath: String? = null
    ) {
        storage.markSeasonWatched(showTmdbId, showTitle, posterPath, seasonNumber, episodes, backdropPath)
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
                backdropPath = summary.backdropUrl,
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

    fun triggerParallelStreamSearch(
        summary: MediaSummary,
        season: Int = 1,
        episode: Int = 1,
        autoSelectOnFinish: Boolean = false
    ) {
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
                if (autoSelectOnFinish && update.isFinished) {
                    val activeDetail = _detailState.value
                    if (activeDetail != null &&
                        activeDetail.showStreamSelectDialog &&
                        activeDetail.streamPickerMode == StreamPickerMode.PLAY &&
                        activeDetail.summary.id == summary.id
                    ) {
                        val best = update.streams.firstOrNull { it.parsedTags?.isLowQualityCam != true }
                            ?: update.streams.firstOrNull()
                        if (best != null) {
                            startPlayback(
                                summary = summary,
                                stream = best,
                                season = season,
                                episode = episode
                            )
                        }
                    }
                }
            }
        }
    }

    fun buildDefaultStreamFilterPreferences(): StreamFilterPreferences {
        val cfg = _appSettings.value
        val activeProf = storage.activeProfile.value
        val effectiveLangProfile = activeProf.streamPreferredLanguageProfile?.takeIf { it.isNotBlank() }
            ?: cfg.streamPreferredLanguageProfile
        val effectiveLang = activeProf.preferredLanguage?.takeIf { it.isNotBlank() } ?: cfg.language
        val preferredAudioLangs = when (effectiveLangProfile.lowercase()) {
            "cz_sk_en" -> listOf("CZ", "SK", "EN")
            "sk_cz_en" -> listOf("SK", "CZ", "EN")
            "en_cz_sk" -> listOf("EN", "CZ", "SK")
            else -> {
                val appLangLower = effectiveLang.lowercase()
                when {
                    appLangLower.startsWith("sk") -> listOf("SK", "CZ", "EN")
                    appLangLower.startsWith("en") -> listOf("EN", "CZ", "SK")
                    else -> listOf("CZ", "SK", "EN")
                }
            }
        }
        val hdrMode = when (cfg.streamHdrMode.lowercase()) {
            "hdr_only" -> HdrFilterMode.HDR_ONLY
            "sdr_only" -> HdrFilterMode.SDR_ONLY
            else -> HdrFilterMode.ALL
        }
        val minRes = cfg.streamMinResolution.trim().takeIf {
            it.isNotBlank() && !it.equals("any", ignoreCase = true)
        }
        val maxSizeMb = cfg.streamMaxSizeGb.takeIf { it > 0 }?.let { it * 1024 }
        return StreamFilterPreferences(
            maxSizeMb = maxSizeMb,
            minResolution = minRes,
            preferredAudioLanguages = preferredAudioLangs,
            hdrMode = hdrMode,
            excludeCam = cfg.streamExcludeCam,
            exclude3D = cfg.streamExclude3D
        )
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
                    val ranked = rankAndMergeSearchResults(
                        query = trimmed,
                        movies = moviesDef.await(),
                        shows = showsDef.await()
                    )
                    val activeProf = storage.activeProfile.value
                    if (activeProf.isKids) {
                        ranked.filter { TmdbApiClient.isKidsAppropriate(it, activeProf.effectiveKidsMaxAgeRating) }
                    } else {
                        ranked
                    }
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

    private fun searchHistoryCacheKey(profileId: String): String = "kelp_search_history_$profileId"

    private fun loadSearchHistoryForProfile(profileId: String): List<String> {
        val perProfileRaw = storage.getCachedMetadata(searchHistoryCacheKey(profileId))
        if (perProfileRaw != null) {
            return runCatching {
                StremioAddonClient.DefaultStremioJson.decodeFromString(
                    ListSerializer(String.serializer()),
                    perProfileRaw
                )
            }.getOrDefault(emptyList())
        }
        if (profileId == KelpStorageRepository.DEFAULT_PROFILE_ID) {
            val legacyRaw = storage.getCachedMetadata("kelp_search_history")
            if (legacyRaw != null) {
                val parsed = runCatching {
                    StremioAddonClient.DefaultStremioJson.decodeFromString(
                        ListSerializer(String.serializer()),
                        legacyRaw
                    )
                }.getOrDefault(emptyList())
                if (parsed.isNotEmpty()) {
                    storage.putCachedMetadata(
                        searchHistoryCacheKey(profileId),
                        legacyRaw,
                        ttlMillis = 3650L * 24 * 3600 * 1000
                    )
                }
                return parsed
            }
        }
        return emptyList()
    }

    private fun buildUpdatedSearchHistory(trimmed: String): List<String> {
        val next = (listOf(trimmed) + _searchState.value.history.filterNot {
            it.equals(trimmed, ignoreCase = true)
        }).take(10)
        val profileId = storage.activeProfile.value.id
        runCatching {
            storage.putCachedMetadata(
                searchHistoryCacheKey(profileId),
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

    fun addLiveTvM3uSource(
        name: String,
        urlOrPath: String,
        isLocal: Boolean = false,
        epgUrlOverride: String? = null,
        epgShiftMinutes: Int = 0,
        userAgent: String? = null
    ) {
        val trimmedUrl = urlOrPath.trim()
        if (trimmedUrl.isBlank()) return
        val source = LiveTvSource(
            id = "ltv_m3u_${currentTimeMillis()}",
            name = name.trim().ifBlank { "M3U Playlist" },
            url = trimmedUrl,
            isLocal = isLocal,
            type = LiveTvSourceType.M3U,
            epgUrlOverride = epgUrlOverride?.trim()?.takeIf { it.isNotBlank() },
            epgShiftMinutes = epgShiftMinutes.coerceIn(-720, 720),
            userAgent = userAgent?.trim()?.takeIf { it.isNotBlank() }
        )
        val updatedSources = _liveTvState.value.sources + source
        liveTvSourcesUpdatedAtMs = currentTimeMillis()
        _liveTvState.value = _liveTvState.value.copy(sources = updatedSources, errorMessage = null)
        persistLiveTvSources(updatedSources)
        syncCoordinator.scheduleAutoSync()
        refreshAllLiveTvSources(force = true)
    }

    fun addLiveTvXtreamSource(
        name: String,
        serverUrl: String,
        username: String,
        password: String,
        outputFormat: String = "ts",
        epgUrlOverride: String? = null,
        epgShiftMinutes: Int = 0,
        userAgent: String? = null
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
            password = trimmedPass,
            epgUrlOverride = epgUrlOverride?.trim()?.takeIf { it.isNotBlank() },
            epgShiftMinutes = epgShiftMinutes.coerceIn(-720, 720),
            userAgent = userAgent?.trim()?.takeIf { it.isNotBlank() },
            xtreamOutputFormat = if (outputFormat.equals("m3u8", ignoreCase = true)) "m3u8" else "ts"
        )
        val updatedSources = _liveTvState.value.sources + source
        liveTvSourcesUpdatedAtMs = currentTimeMillis()
        _liveTvState.value = _liveTvState.value.copy(sources = updatedSources, errorMessage = null)
        persistLiveTvSources(updatedSources)
        syncCoordinator.scheduleAutoSync()
        refreshAllLiveTvSources(force = true)
    }

    fun addLiveTvEpgSource(
        name: String,
        epgUrl: String,
        epgShiftMinutes: Int = 0,
        userAgent: String? = null
    ) {
        val trimmedUrl = epgUrl.trim()
        if (trimmedUrl.isBlank()) return
        val source = LiveTvSource(
            id = "ltv_epg_${currentTimeMillis()}",
            name = name.trim().ifBlank { "XMLTV EPG" },
            url = trimmedUrl,
            isLocal = false,
            type = LiveTvSourceType.EPG,
            epgShiftMinutes = epgShiftMinutes.coerceIn(-720, 720),
            userAgent = userAgent?.trim()?.takeIf { it.isNotBlank() }
        )
        val updatedSources = _liveTvState.value.sources + source
        liveTvSourcesUpdatedAtMs = currentTimeMillis()
        _liveTvState.value = _liveTvState.value.copy(sources = updatedSources, errorMessage = null)
        persistLiveTvSources(updatedSources)
        syncCoordinator.scheduleAutoSync()
        refreshAllLiveTvSources(force = true)
    }

    fun updateLiveTvSource(updated: LiveTvSource) {
        val cleaned = updated.copy(
            name = updated.name.trim().ifBlank { updated.type.name },
            url = if (updated.type == LiveTvSourceType.XTREAM) {
                XtreamCodesParser.normalizeServerBaseUrl(updated.url)
            } else {
                updated.url.trim()
            },
            username = updated.username?.trim()?.takeIf { it.isNotBlank() },
            password = updated.password?.trim()?.takeIf { it.isNotBlank() },
            epgUrlOverride = updated.epgUrlOverride?.trim()?.takeIf { it.isNotBlank() },
            epgShiftMinutes = updated.epgShiftMinutes.coerceIn(-720, 720),
            userAgent = updated.userAgent?.trim()?.takeIf { it.isNotBlank() },
            xtreamOutputFormat = if (updated.xtreamOutputFormat.equals("m3u8", ignoreCase = true)) "m3u8" else "ts"
        )
        val current = _liveTvState.value.sources
        if (current.none { it.id == cleaned.id }) return
        val nextSources = current.map { if (it.id == cleaned.id) cleaned else it }
        liveTvSourcesUpdatedAtMs = currentTimeMillis()
        _liveTvState.value = _liveTvState.value.copy(sources = nextSources, errorMessage = null)
        persistLiveTvSources(nextSources)
        syncCoordinator.scheduleAutoSync()
        refreshAllLiveTvSources(force = true)
    }

    fun toggleLiveTvSourceEnabled(sourceId: String) {
        val target = _liveTvState.value.sources.firstOrNull { it.id == sourceId } ?: return
        updateLiveTvSource(target.copy(enabled = !target.enabled))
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
            storage.clearLiveTvCache()
            _liveTvState.value = _liveTvState.value.copy(
                channels = emptyList(),
                epgByChannel = emptyMap(),
                epgAliasToChannelId = emptyMap(),
                epgChannelsMeta = emptyList(),
                sourceDiagnostics = emptyMap(),
                selectedGroup = LiveTvViewState.ALL_CHANNELS_GROUP,
                isLoading = false,
                loadingStatusText = null
            )
        } else {
            refreshAllLiveTvSources(force = true)
        }
    }

    fun refreshLiveClockNow() {
        _nowEpochSeconds.value = currentTimeMillis() / 1000L
    }

    fun refreshAllLiveTvSources(force: Boolean = true) {
        liveTvJob?.cancel()
        val currentSources = _liveTvState.value.sources
        if (currentSources.isEmpty()) {
            _liveTvState.value = _liveTvState.value.copy(
                channels = emptyList(),
                epgByChannel = emptyMap(),
                epgAliasToChannelId = emptyMap(),
                epgChannelsMeta = emptyList(),
                sourceDiagnostics = emptyMap(),
                isLoading = false,
                loadingStatusText = null
            )
            return
        }

        val initialDiag = currentSources.associate { src ->
            src.id to LiveTvSourceDiagnostics(
                sourceId = src.id,
                state = if (src.enabled) LiveTvSourceSyncState.LOADING else LiveTvSourceSyncState.DISABLED
            )
        }
        _liveTvState.value = _liveTvState.value.copy(
            isLoading = true,
            loadingStatusText = KelpI18n.current.liveTvLoadingPlaylistsStep,
            sourceDiagnostics = initialDiag,
            errorMessage = null
        )

        liveTvJob = scope.launch {
            val nowMs = currentTimeMillis()
            val nowSec = nowMs / 1000L
            _nowEpochSeconds.value = nowSec

            data class SourceFetchOutcome(
                val source: LiveTvSource,
                val channels: List<LiveChannel>,
                val epgUrls: List<Pair<String, String?>>, // url to optional User-Agent
                val error: String?
            )

            // Phase 1: Parallel fetch of all enabled M3U & Xtream playlist sources
            val playlistOutcomes = coroutineScope {
                currentSources.filter { it.enabled && it.type != LiveTvSourceType.EPG }.map { source ->
                    async {
                        val ua = source.userAgent?.takeIf { it.isNotBlank() }
                        when (source.type) {
                            LiveTvSourceType.M3U -> {
                                val content = if (source.isLocal) {
                                    readTextFileOrNull(source.url)
                                } else {
                                    withTimeoutOrNull(30_000L) {
                                        runCatching {
                                            val resp = httpClient.get(source.url) {
                                                if (ua != null) header(HttpHeaders.UserAgent, ua)
                                            }
                                            if (resp.status.isSuccess()) resp.bodyAsText() else null
                                        }.getOrNull()
                                    }
                                }
                                if (!content.isNullOrBlank()) {
                                    val parsed = M3uParser.parse(
                                        content = content,
                                        sourceId = source.id,
                                        defaultUserAgent = ua
                                    )
                                    val epgUrls = buildList {
                                        source.epgUrlOverride?.takeIf { it.isNotBlank() }?.let { add(it to ua) }
                                        M3uParser.extractHeaderEpgUrls(content).forEach { add(it to ua) }
                                    }
                                    SourceFetchOutcome(source, parsed, epgUrls, null)
                                } else {
                                    SourceFetchOutcome(
                                        source,
                                        emptyList(),
                                        emptyList(),
                                        KelpI18n.current.liveTvFailedLoadM3u(source.name)
                                    )
                                }
                            }

                            LiveTvSourceType.XTREAM -> {
                                val base = XtreamCodesParser.normalizeServerBaseUrl(source.url)
                                val user = source.username.orEmpty()
                                val pass = source.password.orEmpty()
                                val encUser = user.encodeURLQueryComponent()
                                val encPass = pass.encodeURLQueryComponent()
                                val effectiveUa = ua ?: "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 ${page.kelp.KelpVersion.USER_AGENT_PRODUCT}"
                                if (user.isBlank() || pass.isBlank()) {
                                    SourceFetchOutcome(
                                        source,
                                        emptyList(),
                                        emptyList(),
                                        KelpI18n.current.liveTvFailedLoadXtream(source.name)
                                    )
                                } else {
                                    val categoriesDeferred = async {
                                        withTimeoutOrNull(25_000L) {
                                            runCatching {
                                                val resp = httpClient.get("$base/player_api.php?username=$encUser&password=$encPass&action=get_live_categories") {
                                                    header(HttpHeaders.UserAgent, effectiveUa)
                                                }
                                                if (resp.status.isSuccess()) resp.bodyAsText() else null
                                            }.getOrNull()
                                        }
                                    }
                                    val streamsDeferred = async {
                                        withTimeoutOrNull(30_000L) {
                                            runCatching {
                                                val resp = httpClient.get("$base/player_api.php?username=$encUser&password=$encPass&action=get_live_streams") {
                                                    header(HttpHeaders.UserAgent, effectiveUa)
                                                }
                                                if (resp.status.isSuccess()) resp.bodyAsText() else null
                                            }.getOrNull()
                                        }
                                    }
                                    val categoriesRaw = categoriesDeferred.await()
                                    val streamsRaw = streamsDeferred.await()
                                    val categoriesMap = if (!categoriesRaw.isNullOrBlank()) {
                                        XtreamCodesParser.parseCategoriesJson(categoriesRaw)
                                    } else emptyMap()

                                    if (!streamsRaw.isNullOrBlank()) {
                                        val parsed = XtreamCodesParser.parseLiveStreamsJson(
                                            rawJson = streamsRaw,
                                            serverBaseUrl = base,
                                            username = user,
                                            password = pass,
                                            categoriesById = categoriesMap,
                                            sourceId = source.id,
                                            outputExtension = source.xtreamOutputFormat,
                                            defaultUserAgent = ua
                                        )
                                        val epgUrls = buildList {
                                            source.epgUrlOverride?.takeIf { it.isNotBlank() }?.let { add(it to effectiveUa) }
                                            add("$base/xmltv.php?username=$encUser&password=$encPass" to effectiveUa)
                                        }
                                        SourceFetchOutcome(source, parsed, epgUrls, null)
                                    } else {
                                        SourceFetchOutcome(
                                            source,
                                            emptyList(),
                                            emptyList(),
                                            KelpI18n.current.liveTvFailedLoadXtream(source.name)
                                        )
                                    }
                                }
                            }

                            LiveTvSourceType.EPG -> SourceFetchOutcome(source, emptyList(), emptyList(), null)
                        }
                    }
                }.awaitAll()
            }

            data class EpgRequestMeta(
                val userAgent: String?,
                val ownerSourceId: String?,
                val isDedicatedEpgSource: Boolean
            )
            val loadedChannels = mutableListOf<LiveChannel>()
            val discoveredEpgRequests = linkedMapOf<String, EpgRequestMeta>()
            val diagMap = initialDiag.toMutableMap()
            var lastError: String? = null

            for (outcome in playlistOutcomes) {
                if (outcome.error != null) {
                    lastError = outcome.error
                    diagMap[outcome.source.id] = LiveTvSourceDiagnostics(
                        sourceId = outcome.source.id,
                        state = LiveTvSourceSyncState.ERROR,
                        updatedAtEpochMs = nowMs,
                        errorMessage = outcome.error
                    )
                } else {
                    loadedChannels += outcome.channels
                    outcome.epgUrls.forEach { (url, ua) ->
                        discoveredEpgRequests.putIfAbsent(
                            url,
                            EpgRequestMeta(
                                userAgent = ua,
                                ownerSourceId = outcome.source.id,
                                isDedicatedEpgSource = false
                            )
                        )
                    }
                    diagMap[outcome.source.id] = LiveTvSourceDiagnostics(
                        sourceId = outcome.source.id,
                        state = LiveTvSourceSyncState.OK,
                        channelCount = outcome.channels.size,
                        updatedAtEpochMs = nowMs
                    )
                }
            }

            currentSources.filter { it.enabled && it.type == LiveTvSourceType.EPG && it.url.isNotBlank() }.forEach { src ->
                discoveredEpgRequests[src.url] = EpgRequestMeta(
                    userAgent = src.userAgent?.takeIf { it.isNotBlank() },
                    ownerSourceId = src.id,
                    isDedicatedEpgSource = true
                )
            }

            val dedupedChannelsInitial = loadedChannels.distinctBy { "${it.sourceId}_${it.name}_${it.url}" }

            // Update UI with loaded channels immediately while EPG downloads/parses in Phase 2
            if (dedupedChannelsInitial.isNotEmpty()) {
                _liveTvState.value = _liveTvState.value.copy(
                    channels = dedupedChannelsInitial,
                    sourceDiagnostics = diagMap.toMap(),
                    loadingStatusText = KelpI18n.current.liveTvLoadingEpgStep
                )
            } else {
                _liveTvState.value = _liveTvState.value.copy(
                    sourceDiagnostics = diagMap.toMap(),
                    loadingStatusText = KelpI18n.current.liveTvLoadingEpgStep
                )
            }

            // Build normalized filter keys for fast streaming XMLTV parsing so huge multi-country EPGs
            // don't consume unnecessary RAM on Android TV.
            val allowedKeys: Set<String>? = if (dedupedChannelsInitial.isNotEmpty()) {
                buildSet {
                    for (ch in dedupedChannelsInitial) {
                        ch.epgId?.takeIf { it.isNotBlank() }?.let {
                            add(it.lowercase())
                            XmlTvParser.normalizeChannelKey(it).takeIf { n -> n.isNotEmpty() }?.let { n -> add(n) }
                        }
                        ch.tvgName?.takeIf { it.isNotBlank() }?.let {
                            add(it.lowercase())
                            XmlTvParser.normalizeChannelKey(it).takeIf { n -> n.isNotEmpty() }?.let { n -> add(n) }
                        }
                        add(ch.name.lowercase())
                        XmlTvParser.normalizeChannelKey(ch.name).takeIf { n -> n.isNotEmpty() }?.let { n -> add(n) }
                    }
                    // Also include any user manual EPG overrides
                    storage.liveTvChannelPrefs.value.values.mapNotNull { it.epgOverrideChannelId }.forEach { ov ->
                        add(ov.lowercase())
                        XmlTvParser.normalizeChannelKey(ov).takeIf { n -> n.isNotEmpty() }?.let { n -> add(n) }
                    }
                }
            } else null

            val maxCatchupDays = (dedupedChannelsInitial.maxOfOrNull { it.catchupDays } ?: 1).coerceAtLeast(1).coerceAtMost(14)
            val minStopSec = nowSec - (maxCatchupDays.toLong() * 86_400L) - 3600L
            val maxStartSec = nowSec + 7L * 86_400L
            val appLang = _appSettings.value.language

            // Phase 2: Parallel streaming download & pull-parse of XMLTV (plain .xml, .xml.gz, .zip — zero OOM)
            val epgResults = coroutineScope {
                discoveredEpgRequests.entries.map { (epgUrl, meta) ->
                    async {
                        val loadResult = withTimeoutOrNull(95_000L) {
                            streamAndParseXmlTvSource(
                                urlOrPath = epgUrl,
                                userAgent = meta.userAgent,
                                preferredLang = appLang,
                                allowedNormalizedKeys = allowedKeys,
                                minStopEpochSec = minStopSec,
                                maxStartEpochSec = maxStartSec
                            )
                        } ?: page.kelp.core.model.XmlTvStreamLoadResult(errorMessage = "EPG timeout (95s)")
                        if (loadResult.parsed == null && !loadResult.errorMessage.isNullOrBlank()) {
                            KelpLogger.warn("LIVETV_EPG", "EPG load failed for source=${meta.ownerSourceId}: ${loadResult.errorMessage}")
                        }
                        Triple(epgUrl, meta, loadResult)
                    }
                }.awaitAll()
            }

            val mergedEpg = mutableMapOf<String, MutableList<EpgProgram>>()
            val allAliases = mutableMapOf<String, String>()
            val allMetaById = linkedMapOf<String, LiveChannelEpgChannelMeta>()
            val allIcons = mutableMapOf<String, String>()

            for ((_, meta, loadResult) in epgResults) {
                val parsed = loadResult.parsed
                val ownerId = meta.ownerSourceId
                if (parsed == null) {
                    if (meta.isDedicatedEpgSource && ownerId != null) {
                        diagMap[ownerId] = LiveTvSourceDiagnostics(
                            sourceId = ownerId,
                            state = LiveTvSourceSyncState.ERROR,
                            updatedAtEpochMs = nowMs,
                            errorMessage = loadResult.errorMessage ?: KelpI18n.current.commonError
                        )
                    }
                    continue
                }
                val epgSourceShiftSec = ownerId?.let { id ->
                    currentSources.firstOrNull { it.id == id }?.epgShiftMinutes?.toLong()?.times(60L)
                } ?: 0L

                allAliases.putAll(parsed.aliasToChannelId)
                parsed.normalizedKeyToChannelId.forEach { (norm, targetId) ->
                    allAliases.putIfAbsent(norm, targetId)
                }
                parsed.channelsMeta.forEach { m ->
                    allMetaById.putIfAbsent(m.id, m)
                }
                allIcons.putAll(parsed.channelIconsByKey)

                var totalProgsForSource = 0
                parsed.programsByChannelKey.forEach { (chKey, progs) ->
                    val shiftedProgs = if (epgSourceShiftSec != 0L) progs.map { it.shifted(epgSourceShiftSec) } else progs
                    totalProgsForSource += shiftedProgs.size
                    mergedEpg.getOrPut(chKey) { mutableListOf() }.addAll(shiftedProgs)
                }
                if (meta.isDedicatedEpgSource && ownerId != null) {
                    diagMap[ownerId] = LiveTvSourceDiagnostics(
                        sourceId = ownerId,
                        state = LiveTvSourceSyncState.OK,
                        matchedEpgChannels = parsed.programsByChannelKey.size,
                        programCount = totalProgsForSource,
                        updatedAtEpochMs = nowMs
                    )
                }
            }

            // Deduplicate and sort programs per canonical channel key
            val finalEpg = mergedEpg.mapValues { (_, list) ->
                list.distinctBy { "${it.startEpochSeconds}_${it.title}" }.sortedBy { it.startEpochSeconds }
            }

            // Enrich missing channel logos from XMLTV <channel><icon src="..."/>
            val enrichedChannels = dedupedChannelsInitial.map { ch ->
                if (!ch.logo.isNullOrBlank()) {
                    ch
                } else {
                    val xmlIcon = ch.epgId?.let { allIcons[it] ?: allIcons[it.lowercase()] ?: allIcons[XmlTvParser.normalizeChannelKey(it)] }
                        ?: allIcons[ch.name.lowercase()]
                        ?: allIcons[XmlTvParser.normalizeChannelKey(ch.name)]
                    if (!xmlIcon.isNullOrBlank()) ch.copy(logo = xmlIcon) else ch
                }
            }

            // Count matched EPG channels per playlist source for clear source diagnostics
            val sourceById = currentSources.associateBy { it.id }
            val prefs = storage.liveTvChannelPrefs.value
            val matchedCountBySource = mutableMapOf<String, Int>()
            for (ch in enrichedChannels) {
                val pref = prefs[ch.preferenceKey]
                val progs = XmlTvParser.findProgramsForChannel(
                    channel = ch,
                    epgByChannel = finalEpg,
                    aliasToChannelId = allAliases,
                    overrideEpgChannelId = pref?.epgOverrideChannelId
                )
                if (progs.isNotEmpty()) {
                    matchedCountBySource[ch.sourceId] = (matchedCountBySource[ch.sourceId] ?: 0) + 1
                }
            }
            for ((srcId, matched) in matchedCountBySource) {
                val prev = diagMap[srcId]
                if (prev != null) {
                    diagMap[srcId] = prev.copy(matchedEpgChannels = matched)
                }
            }

            // Persist updated channel & EPG cache to SQLite for instant cold start
            if (enrichedChannels.isNotEmpty() || force) {
                storage.saveLiveTvChannelsCache(enrichedChannels, nowMs)
            }
            if (finalEpg.isNotEmpty()) {
                storage.saveLiveTvEpgCache(
                    epgByChannel = finalEpg,
                    aliases = allAliases,
                    channelsMeta = allMetaById.values.toList(),
                    updatedAtMs = nowMs
                )
            }

            // Update source metadata stats (non-intrusive, local)
            val updatedSourcesMeta = currentSources.map { src ->
                val d = diagMap[src.id]
                if (d != null && src.enabled) {
                    src.copy(
                        lastRefreshEpochMs = nowMs,
                        lastChannelCount = if (src.type != LiveTvSourceType.EPG) d.channelCount else src.lastChannelCount,
                        lastEpgChannelCount = d.matchedEpgChannels,
                        lastError = d.errorMessage
                    )
                } else src
            }
            if (updatedSourcesMeta != currentSources) {
                persistLiveTvSources(updatedSourcesMeta)
            }

            val currentSelectedGroup = _liveTvState.value.selectedGroup
            val validGroups = setOf(
                LiveTvViewState.ALL_CHANNELS_GROUP,
                LiveTvViewState.FAVORITES_GROUP,
                LiveTvViewState.RECENT_GROUP
            ) + enrichedChannels.mapNotNull { it.group }
            val resolvedGroup = if (currentSelectedGroup in validGroups) currentSelectedGroup else LiveTvViewState.ALL_CHANNELS_GROUP

            _liveTvState.value = _liveTvState.value.copy(
                sources = updatedSourcesMeta,
                channels = enrichedChannels,
                epgByChannel = if (finalEpg.isNotEmpty() || force) finalEpg else _liveTvState.value.epgByChannel,
                epgAliasToChannelId = if (allAliases.isNotEmpty() || force) allAliases else _liveTvState.value.epgAliasToChannelId,
                epgChannelsMeta = if (allMetaById.isNotEmpty() || force) allMetaById.values.toList() else _liveTvState.value.epgChannelsMeta,
                sourceDiagnostics = diagMap.toMap(),
                selectedGroup = resolvedGroup,
                isLoading = false,
                loadingStatusText = null,
                lastUpdatedEpochMs = nowMs,
                errorMessage = if (enrichedChannels.isEmpty()) lastError else null
            )
            // Keep reference to sourceById unused-free
            if (sourceById.isEmpty()) return@launch
        }
    }

    fun resolveProgramsForChannel(channel: LiveChannel, state: LiveTvViewState = _liveTvState.value): List<EpgProgram> {
        val pref = state.channelPreferences[channel.preferenceKey]
        val sourceShift = state.sources.firstOrNull { it.id == channel.sourceId }?.epgShiftMinutes ?: 0
        return XmlTvParser.findProgramsForChannel(
            channel = channel,
            epgByChannel = state.epgByChannel,
            aliasToChannelId = state.epgAliasToChannelId,
            overrideEpgChannelId = pref?.epgOverrideChannelId,
            extraShiftMinutes = sourceShift + (pref?.epgShiftMinutes ?: 0)
        )
    }

    fun getVisibleLiveChannels(
        state: LiveTvViewState = _liveTvState.value,
        includeHidden: Boolean = false
    ): List<LiveChannel> {
        val prefs = state.channelPreferences
        val base = if (includeHidden) {
            state.channels
        } else {
            state.channels.filter { ch ->
                val p = prefs[ch.preferenceKey]
                val grpHidden = ch.group != null && ch.group in state.hiddenGroups
                p?.isHidden != true && !grpHidden
            }
        }
        val groupFiltered = when (state.selectedGroup) {
            LiveTvViewState.FAVORITES_GROUP -> base
                .filter { prefs[it.preferenceKey]?.isFavorite == true }
                .sortedWith(compareBy<LiveChannel> { prefs[it.preferenceKey]?.favoriteOrder ?: Int.MAX_VALUE }.thenBy { it.channelNumber ?: Int.MAX_VALUE })
            LiveTvViewState.RECENT_GROUP -> base
                .filter { (prefs[it.preferenceKey]?.lastWatchedAtMs ?: 0L) > 0L }
                .sortedByDescending { prefs[it.preferenceKey]?.lastWatchedAtMs ?: 0L }
            LiveTvViewState.ALL_CHANNELS_GROUP -> base
            else -> base.filter { it.group == state.selectedGroup }
        }
        val query = state.searchQuery.trim()
        if (query.isEmpty()) return groupFiltered
        val qLower = query.lowercase()
        val nowSec = _nowEpochSeconds.value
        return groupFiltered.filter { ch ->
            if (ch.name.contains(qLower, ignoreCase = true)) return@filter true
            if (ch.group?.contains(qLower, ignoreCase = true) == true) return@filter true
            if (ch.channelNumber?.toString() == qLower) return@filter true
            val progs = resolveProgramsForChannel(ch, state)
            progs.any { p ->
                p.stopEpochSeconds >= nowSec &&
                    p.startEpochSeconds <= nowSec + 24L * 3600L &&
                    (p.title.contains(qLower, ignoreCase = true) || (p.category?.contains(qLower, ignoreCase = true) == true))
            }
        }
    }

    fun fetchXtreamShortEpgIfMissing(channel: LiveChannel) {
        val state = _liveTvState.value
        if (resolveProgramsForChannel(channel, state).isNotEmpty()) return
        val source = state.sources.firstOrNull { it.id == channel.sourceId && it.type == LiveTvSourceType.XTREAM } ?: return
        val streamId = channel.id.substringAfter("xtream_", "").takeIf { it.isNotBlank() } ?: return
        val user = source.username.orEmpty()
        val pass = source.password.orEmpty()
        if (user.isBlank() || pass.isBlank()) return

        shortEpgJob?.cancel()
        shortEpgJob = scope.launch {
            val base = XtreamCodesParser.normalizeServerBaseUrl(source.url)
            val encUser = user.encodeURLQueryComponent()
            val encPass = pass.encodeURLQueryComponent()
            val effectiveUa = source.userAgent?.takeIf { it.isNotBlank() }
                ?: "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 ${page.kelp.KelpVersion.USER_AGENT_PRODUCT}"
            val chKey = channel.epgId?.takeIf { it.isNotBlank() } ?: channel.id

            suspend fun fetchAction(actionQuery: String): List<EpgProgram> {
                val raw = withTimeoutOrNull(10_000L) {
                    runCatching {
                        val resp = httpClient.get("$base/player_api.php?username=$encUser&password=$encPass&$actionQuery") {
                            header(HttpHeaders.UserAgent, effectiveUa)
                        }
                        if (resp.status.isSuccess()) resp.bodyAsText() else null
                    }.getOrNull()
                } ?: return emptyList()
                return XtreamCodesParser.parseShortEpgJson(raw, chKey)
            }

            val progs = fetchAction("action=get_short_epg&stream_id=$streamId&limit=20")
                .ifEmpty { fetchAction("action=get_simple_data_table&stream_id=$streamId") }
            if (progs.isNotEmpty()) {
                val shiftSec = source.epgShiftMinutes.toLong() * 60L
                val shifted = if (shiftSec != 0L) progs.map { it.shifted(shiftSec) } else progs
                val nextMap = _liveTvState.value.epgByChannel.toMutableMap()
                nextMap[chKey] = shifted
                _liveTvState.value = _liveTvState.value.copy(epgByChannel = nextMap)
            }
        }
    }

    fun selectLiveTvGroup(group: String) {
        _liveTvState.value = _liveTvState.value.copy(selectedGroup = group)
    }

    fun setLiveTvSearchQuery(query: String) {
        _liveTvState.value = _liveTvState.value.copy(searchQuery = query)
    }

    fun setLiveTvTimelineMode(enabled: Boolean) {
        _liveTvState.value = _liveTvState.value.copy(isTimelineMode = enabled)
    }

    fun toggleLiveTvTimelineMode() {
        _liveTvState.value = _liveTvState.value.copy(isTimelineMode = !_liveTvState.value.isTimelineMode)
    }

    fun toggleLiveChannelFavorite(channel: LiveChannel) {
        val key = channel.preferenceKey
        val existing = _liveTvState.value.channelPreferences[key] ?: LiveChannelPreference(channelKey = key)
        val nextFav = !existing.isFavorite
        val nextOrder = if (nextFav && existing.favoriteOrder == 0) {
            (_liveTvState.value.channelPreferences.values.maxOfOrNull { it.favoriteOrder } ?: 0) + 1
        } else existing.favoriteOrder
        storage.saveLiveTvChannelPreference(existing.copy(isFavorite = nextFav, favoriteOrder = nextOrder))
    }

    fun setLiveChannelHidden(channel: LiveChannel, hidden: Boolean) {
        val key = channel.preferenceKey
        val existing = _liveTvState.value.channelPreferences[key] ?: LiveChannelPreference(channelKey = key)
        storage.saveLiveTvChannelPreference(existing.copy(isHidden = hidden))
    }

    fun setLiveGroupHidden(groupName: String, hidden: Boolean) {
        storage.setLiveTvGroupHidden(groupName, hidden)
    }

    fun setLiveChannelEpgOverride(channel: LiveChannel, epgChannelId: String?) {
        val key = channel.preferenceKey
        val existing = _liveTvState.value.channelPreferences[key] ?: LiveChannelPreference(channelKey = key)
        storage.saveLiveTvChannelPreference(existing.copy(epgOverrideChannelId = epgChannelId?.trim()?.takeIf { it.isNotBlank() }))
    }

    fun setLiveChannelEpgShift(channel: LiveChannel, shiftMinutes: Int) {
        val key = channel.preferenceKey
        val existing = _liveTvState.value.channelPreferences[key] ?: LiveChannelPreference(channelKey = key)
        storage.saveLiveTvChannelPreference(existing.copy(epgShiftMinutes = shiftMinutes.coerceIn(-720, 720)))
    }

    fun playLiveChannel(
        channel: LiveChannel,
        catchupProgram: EpgProgram? = null,
        channelPool: List<LiveChannel>? = null
    ) {
        val nowMs = currentTimeMillis()
        val nowSec = nowMs / 1000L
        _nowEpochSeconds.value = nowSec

        val isCatchup = catchupProgram != null && channel.hasCatchup
        val playUrl = if (isCatchup) {
            channel.buildCatchupUrl(catchupProgram, nowSec)
        } else {
            channel.url
        }

        // Persist last-watched timestamp for the Recent Channels rail (never touches VOD watched_items)
        val prefKey = channel.preferenceKey
        val existingPref = _liveTvState.value.channelPreferences[prefKey] ?: LiveChannelPreference(channelKey = prefKey)
        storage.saveLiveTvChannelPreference(existingPref.copy(lastWatchedAtMs = nowMs))

        val prevSession = _activeLiveSession.value
        val previousCh = prevSession?.channel?.takeIf { it.id != channel.id } ?: prevSession?.previousChannel
        val effectivePool = channelPool?.takeIf { it.isNotEmpty() }
            ?: prevSession?.channelPool?.takeIf { pool -> pool.any { it.id == channel.id } }
            ?: getVisibleLiveChannels().ifEmpty { _liveTvState.value.channels }

        val session = LivePlaybackSession(
            channel = channel,
            mode = if (isCatchup) LivePlaybackMode.CATCHUP else LivePlaybackMode.LIVE,
            catchupProgram = if (isCatchup) catchupProgram else null,
            channelPool = effectivePool,
            previousChannel = previousCh
        )
        _activeLiveSession.value = session

        val s = KelpI18n.current
        val activeProg = catchupProgram ?: resolveProgramsForChannel(channel).firstOrNull { it.isRunningAt(nowSec) }
        val summary = MediaSummary(
            id = "livetv:${channel.id}",
            title = if (isCatchup) "${channel.name}  •  ${catchupProgram.title}" else channel.name,
            originalTitle = channel.group ?: s.liveTvLiveBroadcast,
            type = MediaType.MOVIE,
            posterUrl = channel.logo,
            backdropUrl = activeProg?.iconUrl ?: channel.logo
        )
        val stream = ResolvedStream(
            id = if (isCatchup) "live_${channel.id}_${catchupProgram.startEpochSeconds}" else "live_${channel.id}",
            url = playUrl,
            title = summary.title,
            sourceAddonId = "livetv",
            sourceAddonName = s.liveTvTitle,
            quality = if (isCatchup) s.liveTvArchiveBadge else s.liveTvLiveBadge,
            resolution = "?",
            codecs = "",
            language = "?",
            headers = channel.headers
        )

        playbackJob?.cancel()
        nextEpisodeJob?.cancel()
        streamSearchJob?.cancel()
        stopActiveP2pSession()
        _p2pStartupError.value = null
        _selectedMedia.value = summary
        _activeStream.value = stream
        _nextEpisodeTarget.value = null

        playbackJob = scope.launch {
            KelpLogger.info("LIVE_TV", "Opening live channel '${channel.name}' (mode=${session.mode})")
            applyPlayerEngineConfig(_appSettings.value)
            playerBackend.open(
                url = playUrl,
                headers = channel.headers,
                startPositionMs = 0L,
                externalSubtitles = emptyList(),
                chapters = emptyList(),
                isTvEpisode = false,
                isLiveStream = !isCatchup
            )
        }
    }

    fun zapLiveChannel(delta: Int) {
        val session = _activeLiveSession.value ?: return
        val pool = session.channelPool.ifEmpty { getVisibleLiveChannels() }
        if (pool.size <= 1) return
        val curIdx = pool.indexOfFirst { it.id == session.channel.id }
        val nextIdx = if (curIdx < 0) 0 else ((curIdx + delta) % pool.size + pool.size) % pool.size
        playLiveChannel(pool[nextIdx], catchupProgram = null, channelPool = pool)
    }

    fun zapToChannelNumber(number: Int): Boolean {
        val session = _activeLiveSession.value
        val pool = session?.channelPool?.ifEmpty { getVisibleLiveChannels() } ?: getVisibleLiveChannels()
        if (pool.isEmpty() || number <= 0) return false
        val target = pool.firstOrNull { it.channelNumber == number }
            ?: pool.getOrNull(number - 1)
            ?: return false
        playLiveChannel(target, catchupProgram = null, channelPool = pool)
        return true
    }

    fun zapToPreviousLiveChannel() {
        val session = _activeLiveSession.value ?: return
        val prev = session.previousChannel ?: return
        playLiveChannel(prev, catchupProgram = null, channelPool = session.channelPool)
    }

    fun switchLiveSessionToLiveEdge() {
        val session = _activeLiveSession.value ?: return
        if (session.mode == LivePlaybackMode.CATCHUP) {
            playLiveChannel(session.channel, catchupProgram = null, channelPool = session.channelPool)
        } else {
            playerBackend.seekToLiveEdge()
        }
    }

    fun retryCurrentLiveChannel() {
        val session = _activeLiveSession.value ?: return
        playLiveChannel(
            channel = session.channel,
            catchupProgram = session.catchupProgram,
            channelPool = session.channelPool
        )
    }

    fun playNextArchiveProgram(): Boolean {
        val session = _activeLiveSession.value ?: return false
        val currentProg = session.catchupProgram ?: return false
        val nowSec = currentTimeMillis() / 1000L
        val programs = resolveProgramsForChannel(session.channel)
        val idx = programs.indexOfFirst { it.startEpochSeconds == currentProg.startEpochSeconds && it.title == currentProg.title }
        val nextProg = if (idx >= 0) programs.getOrNull(idx + 1) else programs.firstOrNull { it.startEpochSeconds >= currentProg.stopEpochSeconds }
        if (nextProg == null) return false
        return if (nextProg.isRunningAt(nowSec)) {
            playLiveChannel(session.channel, catchupProgram = null, channelPool = session.channelPool)
            true
        } else if (nextProg.stopEpochSeconds <= nowSec && session.channel.hasCatchup) {
            playLiveChannel(session.channel, catchupProgram = nextProg, channelPool = session.channelPool)
            true
        } else {
            false
        }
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
        stopActiveP2pSession()
        _p2pStartupError.value = null
        _selectedMedia.value = summary
        _detailState.value = _detailState.value?.copy(
            selectedSeason = season,
            selectedEpisode = episode,
            showStreamSelectDialog = false
        )
        _activeStream.value = stream
        _activeLiveSession.value = null
        _nextEpisodeTarget.value = null
        val itemId = if (summary.type == MediaType.MOVIE) {
            "movie_${summary.tmdbId ?: summary.id.hashCode()}"
        } else {
            "episode_${summary.tmdbId ?: summary.id.hashCode()}_${season}_$episode"
        }
        val resumeSec = if (_appSettings.value.resumePlaybackEnabled) {
            storage.getResumePositionSeconds(itemId)
        } else {
            0
        }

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
            val rawCandidateUrl = resolvedUrl?.trim().orEmpty()
            val isP2pTarget = stream.isP2pTorrent ||
                rawCandidateUrl.startsWith("magnet:", ignoreCase = true) ||
                !stream.infoHash.isNullOrBlank()

            val finalUrl = if (isP2pTarget) {
                val cfg = _appSettings.value
                val strings = KelpI18n.current
                val p2pRequest = P2pStreamRequest(
                    magnetUri = rawCandidateUrl,
                    infoHash = stream.infoHash ?: P2pMagnetHelper.extractInfoHash(rawCandidateUrl),
                    fileIdx = stream.fileIdx,
                    trackers = stream.trackers,
                    displayName = stream.title.ifBlank { summary.title }
                )
                val canonicalMagnet = P2pMagnetHelper.buildCanonicalMagnetUri(p2pRequest)
                when (cfg.p2pMode.lowercase()) {
                    "off" -> {
                        _p2pStartupError.value = strings.p2pDisabledError
                        return@launch
                    }
                    "external" -> {
                        val extRes = launchExternalPlayer(
                            ExternalPlayerRequest(
                                url = canonicalMagnet,
                                title = summary.title
                            )
                        )
                        if (extRes.launched) {
                            _activeStream.value = null
                            _libraryStatusMessage.value = strings.externalPlayerLaunching(
                                extRes.playerName ?: strings.externalPlayerMenuTitle
                            )
                        } else {
                            _p2pStartupError.value = extRes.errorMessage ?: strings.externalPlayerNoneFound
                        }
                        return@launch
                    }
                    "torrserver" -> {
                        val tsUrl = P2pMagnetHelper.buildTorrServerStreamUrl(cfg.torrServerUrl, p2pRequest)
                        if (tsUrl.isNullOrBlank()) {
                            _p2pStartupError.value = strings.p2pTorrServerNotConfiguredError
                            return@launch
                        }
                        tsUrl
                    }
                    else -> {
                        ensurePlatformP2pEngineRegistered()
                        val factory = P2pEngineRegistry.embeddedEngineFactory
                        if (factory != null) {
                            val engine = embeddedP2pEngine ?: factory().also { embeddedP2pEngine = it }
                            val session = runCatching {
                                engine.openStream(p2pRequest) { st ->
                                    _p2pSessionState.value = st
                                }
                            }.getOrElse { err ->
                                if (err is kotlinx.coroutines.CancellationException) throw err
                                KelpLogger.error("P2P", "Embedded P2P stream startup failed", err)
                                _p2pSessionState.value = P2pSessionState(isActive = false)
                                _p2pStartupError.value = err.message?.takeIf { it.isNotBlank() }
                                    ?: strings.playerPlaybackError
                                return@launch
                            }
                            activeP2pSession = session
                            session.playableHttpUrl
                        } else {
                            val fallbackTs = P2pMagnetHelper.buildTorrServerStreamUrl(cfg.torrServerUrl, p2pRequest)
                            if (!fallbackTs.isNullOrBlank()) {
                                fallbackTs
                            } else {
                                _p2pStartupError.value = strings.p2pEmbeddedUnavailableError
                                return@launch
                            }
                        }
                    }
                }
            } else {
                rawCandidateUrl.takeIf {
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
            }

            applyPlayerEngineConfig(_appSettings.value)
            KelpLogger.info("PLAYER", "Opening stream '${summary.title}' (addon=${stream.sourceAddonId}, quality=${stream.quality}, p2p=$isP2pTarget, resumeSec=$resumeSec)")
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
        }
    }

    fun getInstalledExternalPlayers(): List<ExternalPlayerApp> = detectInstalledExternalPlayers()

    fun openStreamInExternalPlayer(
        summary: MediaSummary,
        stream: ResolvedStream,
        targetAppId: String? = null,
        season: Int = _detailState.value?.selectedSeason ?: 1,
        episode: Int = _detailState.value?.selectedEpisode ?: 1,
        onResult: (ExternalPlayerResult) -> Unit = {}
    ) {
        scope.launch {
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
            val rawFinalUrl = resolvedUrl?.trim().orEmpty()
            val finalUrl = if (stream.isP2pTorrent || rawFinalUrl.startsWith("magnet:", ignoreCase = true)) {
                P2pMagnetHelper.buildCanonicalMagnetUri(
                    P2pStreamRequest(
                        magnetUri = rawFinalUrl,
                        infoHash = stream.infoHash ?: P2pMagnetHelper.extractInfoHash(rawFinalUrl),
                        fileIdx = stream.fileIdx,
                        trackers = stream.trackers,
                        displayName = stream.title.ifBlank { summary.title }
                    )
                )
            } else {
                rawFinalUrl
            }
            if (finalUrl.isBlank()) {
                val res = ExternalPlayerResult(
                    launched = false,
                    errorMessage = KelpI18n.current.playerErrResolveValidUrl
                )
                _libraryStatusMessage.value = res.errorMessage
                onResult(res)
                return@launch
            }
            val itemId = if (summary.type == MediaType.MOVIE) {
                "movie_${summary.tmdbId ?: summary.id.hashCode()}"
            } else {
                "episode_${summary.tmdbId ?: summary.id.hashCode()}_${season}_$episode"
            }
            val resumeMs = if (_appSettings.value.resumePlaybackEnabled) {
                storage.getResumePositionSeconds(itemId) * 1000L
            } else {
                0L
            }
            val displayTitle = if (summary.type == MediaType.SERIES) {
                val tag = "S${season.toString().padStart(2, '0')}E${episode.toString().padStart(2, '0')}"
                "${summary.title} $tag"
            } else {
                summary.title
            }
            val result = launchExternalPlayer(
                ExternalPlayerRequest(
                    url = finalUrl,
                    title = displayTitle,
                    headers = addonHeaders + stream.headers,
                    startPositionMs = resumeMs,
                    targetAppId = targetAppId
                )
            )
            if (result.launched) {
                KelpLogger.info("EXTERNAL_PLAYER", "Launched '$displayTitle' in ${result.playerName ?: "system chooser"}")
                _libraryStatusMessage.value = KelpI18n.current.externalPlayerLaunching(
                    result.playerName ?: KelpI18n.current.externalPlayerMenuTitle
                )
            } else {
                KelpLogger.warn("EXTERNAL_PLAYER", "Failed to launch external player: ${result.errorMessage}")
                _libraryStatusMessage.value = result.errorMessage ?: KelpI18n.current.externalPlayerNoneFound
            }
            onResult(result)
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

        val todayIso = epochMsToUtcIsoDate(currentTimeMillis())
        val nextAirDate = targetEpObj?.airDate?.trim()?.take(10)
        if (!nextAirDate.isNullOrBlank() && nextAirDate > todayIso) {
            return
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
        val rawSummary = _selectedMedia.value ?: return
        val summary = _detailState.value?.summary?.takeIf { it.id == rawSummary.id } ?: rawSummary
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
            backdropPath = summary.backdropUrl,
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
        _activeStream.value = null
        _nextEpisodeTarget.value = null
        openStreamSelectModal(target.seasonNumber, target.episodeNumber, forceManualPicker = true)
    }

    fun saveCurrentPlaybackProgress(
        season: Int = _detailState.value?.selectedSeason ?: 1,
        episode: Int = _detailState.value?.selectedEpisode ?: 1,
        periodic: Boolean = false
    ) {
        val rawSummary = _selectedMedia.value ?: return
        val summary = _detailState.value?.summary?.takeIf { it.id == rawSummary.id } ?: rawSummary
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
                backdropPath = summary.backdropUrl,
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
        stopActiveP2pSession()
        _p2pStartupError.value = null
        _activeStream.value = null
        _activeLiveSession.value = null
        _nextEpisodeTarget.value = null
    }

    fun dispose() {
        if (_activeStream.value != null && _activeLiveSession.value == null) {
            runCatching { saveCurrentPlaybackProgress(periodic = false) }
        }
        stopActiveP2pSession()
        runCatching { embeddedP2pEngine?.shutdown() }
        embeddedP2pEngine = null
        discoveryJob?.cancel()
        detailJob?.cancel()
        seasonJob?.cancel()
        streamSearchJob?.cancel()
        searchJob?.cancel()
        playbackJob?.cancel()
        nextEpisodeJob?.cancel()
        liveTvJob?.cancel()
        liveClockJob?.cancel()
        shortEpgJob?.cancel()
        genreFilterJob?.cancel()
        updateJob?.cancel()
        runCatching { syncCoordinator.shutdown() }
        runCatching { offlineManager.shutdown() }
        runCatching { playerBackend.release() }
        runCatching { httpClient.close() }
        if (ownsScope) {
            runCatching { scope.cancel() }
        }
    }

    // ==================== IN-APP UPDATE CHECKER (BETA & STABLE) ====================

    fun checkForUpdates(manual: Boolean = true) {
        if (!isInAppUpdaterSupported) return
        updateJob?.cancel()
        val channel = UpdateChannel.fromWire(_appSettings.value.updateChannel)
        _updateState.value = _updateState.value.copy(
            status = AppUpdateStatus.CHECKING,
            errorMessage = null
        )
        updateJob = scope.launch {
            val now = currentTimeMillis()
            val result = updateChecker.checkForUpdate(channel = channel)
            runCatching {
                storage.putCachedMetadata(UPDATE_LAST_CHECK_CACHE_KEY, now.toString(), ttlMillis = 30L * 24 * 3600 * 1000)
            }
            result.onSuccess { release ->
                if (release != null) {
                    KelpLogger.info("UPDATE", "Update available: ${release.versionName} (channel=${channel.wireName})")
                    if (manual) _updateBannerDismissed.value = false
                    _updateState.value = _updateState.value.copy(
                        status = AppUpdateStatus.UPDATE_AVAILABLE,
                        availableRelease = release,
                        lastCheckedEpochMs = now,
                        errorMessage = null
                    )
                } else {
                    KelpLogger.info("UPDATE", "App is up to date (${page.kelp.KelpVersion.NAME}, channel=${channel.wireName})")
                    _updateState.value = _updateState.value.copy(
                        status = AppUpdateStatus.UP_TO_DATE,
                        availableRelease = null,
                        lastCheckedEpochMs = now,
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                KelpLogger.warn("UPDATE", "Update check error: ${err.message}")
                _updateState.value = _updateState.value.copy(
                    status = if (manual) AppUpdateStatus.ERROR else AppUpdateStatus.IDLE,
                    lastCheckedEpochMs = now,
                    errorMessage = if (manual) err.message ?: KelpI18n.current.commonError else null
                )
            }
        }
    }

    fun downloadAndInstallUpdate() {
        if (!isInAppUpdaterSupported) return
        val release = _updateState.value.availableRelease ?: return
        if (release.assetDownloadUrl.isNullOrBlank()) {
            val launched = installOrOpenUpdate(null, release.htmlUrl)
            if (!launched.launched && !launched.message.isNullOrBlank()) {
                _libraryStatusMessage.value = formatUpdateLaunchMessage(launched.message)
            }
            return
        }
        updateJob?.cancel()
        _updateState.value = _updateState.value.copy(
            status = AppUpdateStatus.DOWNLOADING,
            downloadProgress = 0f,
            downloadedBytes = 0L,
            totalBytes = release.assetSizeBytes,
            errorMessage = null
        )
        updateJob = scope.launch {
            KelpLogger.info("UPDATE", "Downloading update asset '${release.assetName}' for ${release.versionName}")
            val dlResult = updateChecker.downloadReleaseAsset(release) { dlBytes, totalBytes ->
                val progress = if (totalBytes > 0L) (dlBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
                _updateState.value = _updateState.value.copy(
                    status = AppUpdateStatus.DOWNLOADING,
                    downloadProgress = progress,
                    downloadedBytes = dlBytes,
                    totalBytes = totalBytes
                )
            }
            dlResult.onSuccess { localPath ->
                KelpLogger.info("UPDATE", "Update downloaded to $localPath")
                _updateState.value = _updateState.value.copy(
                    status = AppUpdateStatus.READY_TO_INSTALL,
                    downloadProgress = 1f,
                    downloadedFilePath = localPath,
                    errorMessage = null
                )
                val installResult = installOrOpenUpdate(localPath, release.htmlUrl)
                if (!installResult.launched && !installResult.message.isNullOrBlank()) {
                    _libraryStatusMessage.value = formatUpdateLaunchMessage(installResult.message)
                }
            }.onFailure { err ->
                KelpLogger.error("UPDATE", "Update download failed", err)
                _updateState.value = _updateState.value.copy(
                    status = AppUpdateStatus.ERROR,
                    errorMessage = err.message ?: KelpI18n.current.errDownloadGeneric
                )
            }
        }
    }

    fun installDownloadedOrOpenReleasePage() {
        if (!isInAppUpdaterSupported) return
        val state = _updateState.value
        val fallbackUrl = state.availableRelease?.htmlUrl ?: AppUpdateChecker.DEFAULT_RELEASES_PAGE_URL
        val res = installOrOpenUpdate(state.downloadedFilePath, fallbackUrl)
        if (!res.launched && !res.message.isNullOrBlank()) {
            _libraryStatusMessage.value = formatUpdateLaunchMessage(res.message)
        }
    }

    private fun formatUpdateLaunchMessage(rawMessage: String): String =
        if (rawMessage == "UNKNOWN_SOURCES_PERMISSION_REQUIRED") {
            KelpI18n.current.updateUnknownSourcesPermissionPrompt
        } else {
            rawMessage
        }

    fun dismissUpdateBanner() {
        _updateBannerDismissed.value = true
    }

    // ==================== DIAGNOSTICS & CRASH REPORTER ====================

    fun dismissPendingCrashReport() {
        _pendingCrashReport.value = null
        runCatching { KelpDiagnosticsStore.clearPendingCrashReport() }
    }

    fun exportDiagnosticsReport(): String? {
        val s = KelpI18n.current
        return runCatching {
            val diag = getStorageAndMemoryDiagnostics()
            val addonSummaries = addonRegistry.installedAddons.value.map { addon ->
                "${addon.manifest.name} v${addon.manifest.version} (${addon.manifest.protocolType.name}, enabled=${addon.enabled})"
            }
            val text = KelpDiagnosticsStore.buildDiagnosticReportText(
                osSummary = getPlatformOsSummary(),
                playerDiagnostic = diag.playerDiagnostic,
                databaseSummary = "size=${diag.database.databaseSizeBytes}B, profiles=${diag.database.profileCount}, watched=${diag.database.watchedCount}, lists=${diag.database.collectionCount}, addons=${diag.database.addonCount}, cache=${diag.database.metadataCacheCount}",
                cacheSummary = "imgBytes=${diag.imageCache.usedBytes}/${diag.imageCache.maxBytes}, imgCount=${diag.imageCache.entryCount}, tmdb=${diag.tmdbCache.totalEntries}",
                offlineSummary = "completed=${diag.offlineStorage.completedCount}, used=${diag.offlineStorage.usedBytes}B, free=${diag.offlineStorage.availableBytes}B",
                addonSummaries = addonSummaries,
                liveTvSourceCount = diag.liveTvSourceCount,
                lastCrash = _pendingCrashReport.value
            )
            val savedPath = KelpDiagnosticsStore.writeDiagnosticBundleFile(text)
            if (savedPath != null) {
                KelpLogger.info("DIAGNOSTICS", "Exported diagnostic bundle to $savedPath")
                shareOrRevealDiagnosticFile(savedPath, "KELP ${page.kelp.KelpVersion.NAME} Diagnostic Report")
                if (_pendingCrashReport.value != null) {
                    dismissPendingCrashReport()
                }
                _libraryStatusMessage.value = s.diagnosticsExportedToast(savedPath)
                savedPath
            } else {
                _libraryStatusMessage.value = s.diagnosticsExportFailedToast
                null
            }
        }.getOrElse { err ->
            KelpLogger.error("DIAGNOSTICS", "Export failed", err)
            _libraryStatusMessage.value = s.diagnosticsExportFailedToast
            null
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

    // ==================== PROFILE MANAGEMENT, PIN SECURITY & PARENTAL CONTROL ====================

    fun refreshProfileStats() {
        _profileStatsById.value = storage.loadProfileStatsMap()
    }

    fun dismissProfilePickerOnStartup() {
        _showProfilePickerOnStartup.value = false
    }

    fun openProfilePicker() {
        refreshProfileStats()
        _showProfilePickerOnStartup.value = true
    }

    fun selectProfile(profileId: String) {
        if (_activeStream.value != null || _activeLiveSession.value != null) {
            stopPlaybackAndSaveProgress()
        }
        _detailState.value = null
        _streamSearchState.value = null
        storage.selectProfile(profileId)
        val active = storage.activeProfile.value
        applyEffectiveLanguageForProfile(active, _appSettings.value)
        applyPlayerEngineConfig(_appSettings.value, active)
        _searchState.value = SearchViewState(history = loadSearchHistoryForProfile(active.id))
        _showProfilePickerOnStartup.value = false
    }

    fun createNewProfile(name: String, isKids: Boolean = false) {
        createProfile(
            name = name,
            isKids = isKids,
            copyAddonsFromProfileId = storage.activeProfile.value.id,
            switchToNewProfile = true
        )
    }

    fun createProfile(
        name: String,
        isKids: Boolean = false,
        avatarColorHex: String? = null,
        avatarIcon: String = PROFILE_ICON_MONOGRAM,
        pin: String? = null,
        kidsMaxAgeRating: Int = 12,
        preferredLanguage: String? = null,
        preferredAudioLanguage: String? = null,
        preferredSubtitleLanguage: String? = null,
        streamPreferredLanguageProfile: String? = null,
        copyAddonsFromProfileId: String? = null,
        switchToNewProfile: Boolean = true
    ): AppProfile? {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return null
        val now = currentTimeMillis()
        val (pinHash, pinSalt) = if (!isKids && !pin.isNullOrBlank() && ProfilePinSecurity.isValidPin(pin)) {
            ProfilePinSecurity.createPinHashAndSalt(pin)
        } else {
            null to null
        }
        val nextSortOrder = (storage.profiles.value.maxOfOrNull { it.sortOrder } ?: 0) + 1
        val normalizedColor = avatarColorHex?.let { ProfileAvatarCatalog.normalizeColorHex(it, isKids) }
        val profile = AppProfile(
            id = "profile_${now}_${(trimmed.hashCode() and 0x7FFF)}",
            name = trimmed,
            isKids = isKids,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            lastUsedAtEpochMs = if (switchToNewProfile) now else 0L,
            avatarColorHex = normalizedColor,
            avatarIcon = ProfileAvatarCatalog.normalizeIconId(avatarIcon),
            pinHash = pinHash,
            pinSalt = pinSalt,
            kidsMaxAgeRating = if (kidsMaxAgeRating <= 7) 7 else 12,
            preferredLanguage = preferredLanguage?.trim()?.takeIf { it.isNotBlank() },
            preferredAudioLanguage = preferredAudioLanguage?.trim()?.takeIf { it.isNotBlank() },
            preferredSubtitleLanguage = preferredSubtitleLanguage?.trim()?.takeIf { it.isNotBlank() },
            streamPreferredLanguageProfile = streamPreferredLanguageProfile?.trim()?.takeIf { it.isNotBlank() },
            sortOrder = nextSortOrder
        )
        storage.saveProfile(profile)
        if (!copyAddonsFromProfileId.isNullOrBlank()) {
            storage.copyAddonsBetweenProfiles(
                sourceProfileId = copyAddonsFromProfileId,
                targetProfileId = profile.id
            )
        }
        if (switchToNewProfile) {
            selectProfile(profile.id)
        } else {
            refreshProfileStats()
        }
        return profile
    }

    fun updateProfile(
        profileId: String,
        name: String,
        isKids: Boolean,
        avatarColorHex: String? = null,
        avatarIcon: String = PROFILE_ICON_MONOGRAM,
        kidsMaxAgeRating: Int = 12,
        preferredLanguage: String? = null,
        preferredAudioLanguage: String? = null,
        preferredSubtitleLanguage: String? = null,
        streamPreferredLanguageProfile: String? = null,
        pinChange: ProfilePinChange = ProfilePinChange.Keep
    ): AppProfile? {
        val existing = storage.profiles.value.firstOrNull { it.id == profileId } ?: return null
        val trimmed = name.trim().ifBlank { existing.name }
        val (nextPinHash, nextPinSalt) = when {
            isKids -> null to null
            pinChange is ProfilePinChange.Remove -> null to null
            pinChange is ProfilePinChange.Set && ProfilePinSecurity.isValidPin(pinChange.pin) -> {
                ProfilePinSecurity.createPinHashAndSalt(pinChange.pin)
            }
            else -> existing.pinHash to existing.pinSalt
        }
        val normalizedColor = avatarColorHex?.let { ProfileAvatarCatalog.normalizeColorHex(it, isKids) }
        val updated = existing.copy(
            name = trimmed,
            isKids = isKids,
            avatarColorHex = normalizedColor,
            avatarIcon = ProfileAvatarCatalog.normalizeIconId(avatarIcon),
            pinHash = nextPinHash,
            pinSalt = nextPinSalt,
            kidsMaxAgeRating = if (kidsMaxAgeRating <= 7) 7 else 12,
            preferredLanguage = preferredLanguage?.trim()?.takeIf { it.isNotBlank() },
            preferredAudioLanguage = preferredAudioLanguage?.trim()?.takeIf { it.isNotBlank() },
            preferredSubtitleLanguage = preferredSubtitleLanguage?.trim()?.takeIf { it.isNotBlank() },
            streamPreferredLanguageProfile = streamPreferredLanguageProfile?.trim()?.takeIf { it.isNotBlank() },
            updatedAtEpochMs = currentTimeMillis()
        )
        storage.saveProfile(updated)
        if (updated.id == storage.activeProfile.value.id) {
            applyEffectiveLanguageForProfile(updated, _appSettings.value)
            applyPlayerEngineConfig(_appSettings.value, updated)
        }
        refreshProfileStats()
        return updated
    }

    fun updateActiveProfile(name: String, isKids: Boolean) {
        val current = storage.activeProfile.value
        val trimmed = name.trim().ifBlank { current.name }
        if (trimmed == current.name && isKids == current.isKids) return
        val nextColor = if (current.avatarColorHex == null) null else current.avatarColorHex
        storage.saveProfile(
            current.copy(
                name = trimmed,
                isKids = isKids,
                avatarColorHex = nextColor,
                updatedAtEpochMs = currentTimeMillis()
            )
        )
        refreshProfileStats()
    }

    fun deleteProfile(profileId: String): Boolean {
        if (profileId == KelpStorageRepository.DEFAULT_PROFILE_ID) return false
        if (storage.profiles.value.size <= 1) return false
        if (storage.activeProfile.value.id == profileId) {
            if (_activeStream.value != null || _activeLiveSession.value != null) {
                stopPlaybackAndSaveProgress()
            }
            _detailState.value = null
            _streamSearchState.value = null
        }
        runCatching { offlineManager.deleteDownloadsForProfile(profileId) }
        val deleted = storage.deleteProfile(profileId)
        if (deleted) {
            val active = storage.activeProfile.value
            applyEffectiveLanguageForProfile(active, _appSettings.value)
            applyPlayerEngineConfig(_appSettings.value, active)
            _searchState.value = SearchViewState(history = loadSearchHistoryForProfile(active.id))
        }
        pinAttemptsByKey.remove(profileId)
        pinLockoutUntilByKey.remove(profileId)
        refreshProfileStats()
        return deleted
    }

    fun copyAddonsToProfile(sourceProfileId: String, targetProfileId: String): Int {
        val copied = storage.copyAddonsBetweenProfiles(
            sourceProfileId = sourceProfileId,
            targetProfileId = targetProfileId,
            overwriteExisting = false
        )
        if (copied > 0 && targetProfileId == storage.activeProfile.value.id) {
            scope.launch {
                val persisted = storage.loadInstalledAddons()
                addonRegistry.restorePersistedAddons(persisted)
                syncLocalDiskAddon(_appSettings.value.localStorageEnabled, _appSettings.value.localFolders)
            }
        }
        refreshProfileStats()
        return copied
    }

    fun clearProfileData(profileId: String) {
        if (profileId == storage.activeProfile.value.id) {
            clearActiveProfileData()
        } else {
            runCatching { offlineManager.deleteDownloadsForProfile(profileId) }
            storage.clearAllDataForProfile(profileId)
        }
        refreshProfileStats()
    }

    fun requiresPinToSwitchTo(targetProfileId: String): Boolean {
        val target = storage.profiles.value.firstOrNull { it.id == targetProfileId } ?: return false
        return target.hasPin && target.id != storage.activeProfile.value.id
    }

    fun requiresParentalPinForProtectedAction(): Boolean {
        if (!storage.activeProfile.value.isKids) return false
        return storage.profiles.value.any { !it.isKids && it.hasPin }
    }

    fun verifyProfilePin(profileId: String, pin: String): PinVerifyResult {
        val target = storage.profiles.value.firstOrNull { it.id == profileId }
            ?: return PinVerifyResult.WrongPin(ProfilePinSecurity.MAX_FAILED_ATTEMPTS)
        if (!target.hasPin) return PinVerifyResult.Success
        return evaluatePinAttempt(profileId) {
            ProfilePinSecurity.verifyPin(pin, target.pinHash, target.pinSalt)
        }
    }

    fun verifyParentalPin(pin: String): PinVerifyResult {
        val adultPinProfiles = storage.profiles.value.filter { !it.isKids && it.hasPin }
        if (adultPinProfiles.isEmpty()) return PinVerifyResult.Success
        return evaluatePinAttempt(PARENTAL_PIN_LOCK_KEY) {
            adultPinProfiles.any { ProfilePinSecurity.verifyPin(pin, it.pinHash, it.pinSalt) }
        }
    }

    private fun evaluatePinAttempt(lockKey: String, predicate: () -> Boolean): PinVerifyResult {
        val now = currentTimeMillis()
        val lockedUntil = pinLockoutUntilByKey[lockKey] ?: 0L
        if (lockedUntil > now) {
            val remainingSec = (((lockedUntil - now) + 999L) / 1000L).toInt().coerceAtLeast(1)
            return PinVerifyResult.LockedOut(remainingSec)
        }
        if (predicate()) {
            pinAttemptsByKey.remove(lockKey)
            pinLockoutUntilByKey.remove(lockKey)
            return PinVerifyResult.Success
        }
        val attempts = (pinAttemptsByKey[lockKey] ?: 0) + 1
        return if (attempts >= ProfilePinSecurity.MAX_FAILED_ATTEMPTS) {
            pinAttemptsByKey[lockKey] = 0
            pinLockoutUntilByKey[lockKey] = now + ProfilePinSecurity.LOCKOUT_DURATION_MS
            PinVerifyResult.LockedOut((ProfilePinSecurity.LOCKOUT_DURATION_MS / 1000L).toInt())
        } else {
            pinAttemptsByKey[lockKey] = attempts
            PinVerifyResult.WrongPin(ProfilePinSecurity.MAX_FAILED_ATTEMPTS - attempts)
        }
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
        val profileId = storage.activeProfile.value.id
        runCatching {
            storage.putCachedMetadata(
                searchHistoryCacheKey(profileId),
                "[]",
                ttlMillis = 3650L * 24 * 3600 * 1000
            )
            if (profileId == KelpStorageRepository.DEFAULT_PROFILE_ID) {
                storage.putCachedMetadata("kelp_search_history", "[]", ttlMillis = 3650L * 24 * 3600 * 1000)
            }
        }
    }

    fun clearWatchedHistory() {
        storage.clearHistoryForActiveProfile()
    }

    // ==================== MEMORY, CACHE, DATABASE MAINTENANCE & FULL BACKUP ====================

    fun getStorageAndMemoryDiagnostics(): StorageAndMemoryDiagnostics {
        offlineManager.refreshStorageStats()
        val dbPath = if (inMemoryDatabase) ":memory:" else (getKelpDatabaseFilePath() ?: "")
        val dbSize = if (inMemoryDatabase) 0L else getKelpDatabaseDiskUsageBytes()
        return StorageAndMemoryDiagnostics(
            imageCache = KelpImageMemoryCache.getStats(),
            tmdbCache = tmdbClient.getMemoryCacheStats(),
            database = storage.getDatabaseDiagnostics(databasePath = dbPath, databaseSizeBytes = dbSize),
            offlineStorage = offlineStorageStats.value,
            appDataDirectory = getAppDataDirectoryPath(),
            playerDiagnostic = playerBackend.getDiagnosticSummary(),
            liveTvSourceCount = _liveTvState.value.sources.size
        )
    }

    fun clearMemoryCaches(): Long {
        val freedImageBytes = KelpImageMemoryCache.clearAndReturnFreedBytes()
        tmdbClient.clearMemoryCaches()
        return freedImageBytes
    }

    fun clearMetadataAndSegmentsCache(): Int = storage.clearTransientMetadataCache()

    fun optimizeDatabase(): DatabaseVacuumResult {
        val before = if (inMemoryDatabase) 0L else getKelpDatabaseDiskUsageBytes()
        val ok = storage.vacuumAndAnalyze()
        val after = if (inMemoryDatabase) 0L else getKelpDatabaseDiskUsageBytes()
        return DatabaseVacuumResult(success = ok, sizeBeforeBytes = before, sizeAfterBytes = after)
    }

    fun verifyDatabaseIntegrity(): DatabaseIntegrityResult = storage.checkIntegrity()

    fun pruneSyncDatabase(): Int = storage.pruneSyncMaintenanceData()

    fun clearBlacklistedPlayerDecoders(): Int = playerBackend.clearBlacklistedDecoders()

    fun exportFullConfigBackupJson(): String {
        val (snapshots, _) = storage.exportAllProfilesSyncSnapshots()
        val bundle = FullConfigBackupBundle(
            version = 2,
            exportedAtEpochMs = currentTimeMillis(),
            activeProfileId = storage.activeProfile.value.id,
            settings = _appSettings.value,
            profiles = snapshots,
            liveTvSources = _liveTvState.value.sources
        )
        return StremioAddonClient.DefaultStremioJson.encodeToString(FullConfigBackupBundle.serializer(), bundle)
    }

    fun exportFullConfigBackupToFile(customPath: String? = null): String? {
        val targetPath = customPath?.trim()?.takeIf { it.isNotBlank() }
            ?: "${getAppDataDirectoryPath().trimEnd('/', '\\')}/kelp_full_backup.json"
        return runCatching {
            val payload = exportFullConfigBackupJson()
            if (writeTextFile(targetPath, payload)) targetPath else null
        }.getOrNull()
    }

    fun importFullConfigBackupJson(rawJson: String): FullConfigImportSummary? = runCatching {
        val bundle = StremioAddonClient.DefaultStremioJson.decodeFromString(
            FullConfigBackupBundle.serializer(),
            rawJson
        )
        if (bundle.profiles.isNotEmpty()) {
            storage.applyMergedSyncSnapshots(
                snapshots = bundle.profiles,
                tombstones = emptyList(),
                applyAddons = true
            )
            if (bundle.activeProfileId.isNotBlank()) {
                storage.selectProfile(bundle.activeProfileId)
            }
        }
        val restoredSettings = bundle.settings
        _appSettings.value = restoredSettings
        applyEffectiveLanguageForProfile(storage.activeProfile.value, restoredSettings)
        persistSettings(restoredSettings)
        applyImageCacheProfile(restoredSettings.imageMemoryCacheProfile)
        applyPlayerEngineConfig(restoredSettings, storage.activeProfile.value)
        _streamPickerSortMode.value = parseStreamSortMode(restoredSettings.streamDefaultSortMode)

        _liveTvState.value = _liveTvState.value.copy(
            sources = bundle.liveTvSources,
            errorMessage = null
        )
        persistLiveTvSources(bundle.liveTvSources)
        if (bundle.liveTvSources.isNotEmpty()) {
            refreshAllLiveTvSources()
        }

        val persistedAddons = storage.loadInstalledAddons()
        scope.launch {
            addonRegistry.restorePersistedAddons(persistedAddons)
            syncLocalDiskAddon(restoredSettings.localStorageEnabled, restoredSettings.localFolders)
        }
        refreshProfileStats()
        _homeWidgets.value = defaultHomeWidgets()
        refreshDiscoveryFeeds()

        FullConfigImportSummary(
            profilesImported = bundle.profiles.size,
            addonsImported = bundle.profiles.sumOf { it.addons.size },
            liveTvSourcesImported = bundle.liveTvSources.size
        )
    }.getOrNull()

    fun importFullConfigBackupFromFile(path: String): FullConfigImportSummary? {
        val cleanPath = path.trim().ifBlank {
            "${getAppDataDirectoryPath().trimEnd('/', '\\')}/kelp_full_backup.json"
        }
        val raw = readTextFileOrNull(cleanPath) ?: return null
        return importFullConfigBackupJson(raw)
    }

    /**
     * Soft reset: restores all `KelpAppSettings` (player, subtitles, stream filters, scaling, cache)
     * to factory defaults while keeping profiles, history, collections, add-ons, Live TV, offline files, and sync.
     */
    fun resetSettingsToDefaults() {
        val preservedLang = _appSettings.value.language
        val defaults = KelpAppSettings(language = preservedLang)
        _appSettings.value = defaults
        KelpI18n.setLanguageCode(defaults.language)
        tmdbClient.language = defaults.language
        persistSettings(defaults)
        applyImageCacheProfile(defaults.imageMemoryCacheProfile)
        applyPlayerEngineConfig(defaults)
        _streamPickerSortMode.value = parseStreamSortMode(defaults.streamDefaultSortMode)
        scope.launch {
            syncLocalDiskAddon(defaults.localStorageEnabled, defaults.localFolders)
        }
    }

    /**
     * Medium reset: wipes watched history, search history, custom collections, favorites items,
     * and offline downloads for the currently active profile, preserving the profile itself and add-ons.
     */
    fun clearActiveProfileData() {
        playbackJob?.cancel()
        nextEpisodeJob?.cancel()
        playerBackend.stop()
        _activeStream.value = null
        _nextEpisodeTarget.value = null
        offlineManager.deleteAllDownloads()
        storage.clearAllDataForActiveProfile()
        clearSearchHistory()
        refreshDetailWatchedFlag()
    }

    /**
     * Complete hard factory reset of the entire KELP installation:
     * cancels playback/jobs, disconnects E2EE sync & clears keys/peers, deletes all offline files across all profiles,
     * wipes all 12 SQLite tables + VACUUM, clears RAM & TMDB caches, resets settings, and restarts Onboarding.
     */
    fun factoryResetToDefaults() {
        discoveryJob?.cancel()
        detailJob?.cancel()
        seasonJob?.cancel()
        streamSearchJob?.cancel()
        searchJob?.cancel()
        playbackJob?.cancel()
        nextEpisodeJob?.cancel()
        liveTvJob?.cancel()
        genreFilterJob?.cancel()
        updateJob?.cancel()

        runCatching { playerBackend.stop() }
        runCatching { syncCoordinator.disconnectSync(clearKey = true) }
        runCatching { offlineManager.deleteAllDownloadsAcrossAllProfilesSync() }
        storage.factoryResetEntireDatabase()
        runCatching { clearMemoryCaches() }
        scope.launch { addonRegistry.clearAllInMemory() }

        _activeStream.value = null
        _activeLiveSession.value = null
        _nextEpisodeTarget.value = null
        _selectedMedia.value = null
        _detailState.value = null
        _streamSearchState.value = null
        _searchState.value = SearchViewState(history = emptyList())
        _liveTvState.value = LiveTvViewState()
        _libraryStatusMessage.value = null
        _selectedMoviesGenreId.value = null
        _selectedSeriesGenreId.value = null
        _genreFilteredMovies.value = emptyList()
        _genreFilteredSeries.value = emptyList()

        val resetLang = if (inMemoryDatabase) "cs-CZ" else detectSystemLanguageCode()
        val resetSettings = KelpAppSettings(language = resetLang)
        _appSettings.value = resetSettings
        applyEffectiveLanguageForProfile(storage.activeProfile.value, resetSettings)
        applyImageCacheProfile(resetSettings.imageMemoryCacheProfile)
        applyPlayerEngineConfig(resetSettings, storage.activeProfile.value)
        _streamPickerSortMode.value = parseStreamSortMode(resetSettings.streamDefaultSortMode)
        _homeWidgets.value = defaultHomeWidgets()
        _currentTab.value = MainNavTab.HOME
        _isSettingsOpen.value = false
        _screenRoute.value = AppScreenRoute.WELCOME
        _showProfilePickerOnStartup.value = false
        pinAttemptsByKey.clear()
        pinLockoutUntilByKey.clear()
        refreshProfileStats()
        _showOnboarding.value = true
    }

    companion object {
        private const val ONBOARDING_COMPLETED_CACHE_KEY = "kelp_onboarding_completed_v1"
        private const val UPDATE_LAST_CHECK_CACHE_KEY = "kelp_update_last_check_ms"
        private const val UPDATE_AUTO_CHECK_INTERVAL_MS = 12L * 3600L * 1000L
        private const val PARENTAL_PIN_LOCK_KEY = "__parental_lock__"
        private const val LIVE_TV_CACHE_TTL_MS = 4L * 3600L * 1000L

        fun defaultHomeWidgets(s: KelpStrings = KelpI18n.current): List<HomeWidgetConfig> = listOf(
            HomeWidgetConfig(id = "hero", title = s.homeRowHeroBanner, dataSource = DataSourceType.TMDB_TRENDING, visualType = WidgetVisualType.HERO),
            HomeWidgetConfig(id = "up_next", title = s.homeRowContinueWatching, dataSource = DataSourceType.UP_NEXT, visualType = WidgetVisualType.LANDSCAPE_LIST),
            HomeWidgetConfig(id = "trending", title = s.homeRowTrendingWeek, dataSource = DataSourceType.TMDB_TRENDING, visualType = WidgetVisualType.POSTER_LIST),
            HomeWidgetConfig(id = "catalog_new", title = s.homeRowCatalogNewlyAdded, dataSource = DataSourceType.CATALOG_NEWLY_ADDED, visualType = WidgetVisualType.POSTER_LIST),
            HomeWidgetConfig(id = "popular_movies", title = s.homeRowPopularMovies, dataSource = DataSourceType.TMDB_POPULAR_MOVIES, visualType = WidgetVisualType.POSTER_LIST),
            HomeWidgetConfig(id = "popular_tv", title = s.homeRowPopularSeries, dataSource = DataSourceType.TMDB_POPULAR_SHOWS, visualType = WidgetVisualType.POSTER_LIST),
            HomeWidgetConfig(id = "recommended", title = s.homeRowRecommendedForYou, dataSource = DataSourceType.HISTORY_LOCAL, visualType = WidgetVisualType.LANDSCAPE_LIST)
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
