package page.kelp.core.i18n

/**
 * Compile-time checked string contract for all user-facing text in KELP across
 * Android TV, Android Mobile & Tablet, Desktop (Linux / Windows), and shared KMP logic.
 *
 * Every language implementation ([CzechStrings], [SlovakStrings], [EnglishStrings]) MUST
 * implement every property and formatter method so no string can ever be missing or hardcoded.
 */
interface KelpStrings {
    val language: KelpLanguage

    // =========================================================================
    // 1. Brand, Navigation & Common Actions
    // =========================================================================
    val brandTagline: String
    val brandAppIconDesc: String
    val brandBannerDesc: String

    val navHome: String
    val navMovies: String
    val navSeries: String
    val navLiveTv: String
    val navLibrary: String
    val navSearch: String

    val commonBack: String
    val commonClose: String
    val commonCancel: String
    val commonConfirm: String
    val commonSave: String
    val commonCreate: String
    val commonAdd: String
    val commonAdded: String
    val commonDelete: String
    val commonDeleteAll: String
    val commonClear: String
    val commonClearAll: String
    val commonEdit: String
    val commonRename: String
    val commonChange: String
    val commonRefresh: String
    val commonRetry: String
    val commonApply: String
    val commonSelect: String
    val commonSelectAll: String
    val commonPaste: String
    val commonPasteCtrlV: String
    val commonCopy: String
    val commonDone: String
    val commonSkip: String
    val commonContinue: String
    val commonMore: String
    val commonMoreOptions: String
    val commonAll: String
    val commonLoading: String
    val commonLoadingEllipsis: String
    val commonOn: String
    val commonOff: String
    val commonEnabled: String
    val commonDisabled: String
    val commonActive: String
    val commonAuto: String
    val commonNotSet: String
    val commonExpand: String
    val commonHide: String
    val commonOpenDetail: String
    val commonDetail: String
    val commonStart: String
    val commonConnect: String
    val commonInstall: String
    val commonInstalling: String
    val commonVerify: String
    val commonSend: String
    val commonError: String
    val commonUnknown: String
    val commonBackToClose: String
    val commonReturnPrevious: String

    // =========================================================================
    // 2. Media Types, Plurals, Genres & Metadata
    // =========================================================================
    val mediaMovie: String
    val mediaMovies: String
    val mediaSeries: String
    val mediaSeriesPlural: String
    val mediaMovieBadge: String
    val mediaSeriesBadge: String
    val mediaOffline: String
    val mediaOfflineBadge: String
    val mediaWatched: String
    val mediaWatchedBadge: String
    val mediaInProgress: String
    val mediaInProgressBadge: String
    val mediaUnwatched: String
    val mediaMinutesShort: String
    val mediaHoursShort: String
    val mediaHoursUnit: String
    val mediaMinutesUnit: String

    fun seasonsCount(count: Int): String
    fun episodesCount(count: Int): String
    fun itemsCount(count: Int): String
    fun addonsCount(count: Int): String
    fun liveTvSourcesCount(count: Int): String
    fun sourcesCount(count: Int): String
    fun devicesCount(count: Int): String
    fun collectionsCount(count: Int): String
    fun watchedMoviesEpisodesHours(movies: Int, episodes: Int, hours: Int): String
    fun seasonNumberLabel(seasonNumber: Int): String
    fun episodeNumberLabel(episodeNumber: Int): String
    fun seasonDotNumber(seasonNumber: Int): String
    fun ratingPercent(percent: Int): String
    fun durationHoursMinutes(hours: Int, minutes: Int): String
    fun durationMinutes(minutes: Int): String
    fun genreName(genreId: Int): String

    // =========================================================================
    // 3. Home, Discovery & Fallback Catalog
    // =========================================================================
    val homeLoadingFeed: String
    val homeEmptyTitles: String
    val homeRowRecommendedToWatch: String
    val homeRowRecommendedMovies: String
    val homeRowRecommendedSeries: String
    val homeRowTopPickToday: String
    val homeRowTopPickMovies: String
    val homeRowTopPickSeries: String
    val homeRowTodaySelection: String
    val homeRowPopularMovies: String
    val homeRowPopularSeries: String
    val homeRowTopRatedMovies: String
    val homeRowTopRatedSeries: String
    val homeRowNewlyAdded: String
    val homeRowNewlyAddedMovies: String
    val homeRowNewlyAddedSeries: String
    val homeRowNowInTheaters: String
    val homeRowOnTheAirSeries: String
    val homeRowTrendingWeek: String
    val homeRowTrendingMovies: String
    val homeRowTrendingSeries: String
    val homeRowContinueWatching: String
    val homeRowHeroBanner: String
    val homeRowCatalogNewlyAdded: String
    val homeRowRecommendedForYou: String
    val homeOpenAndPlay: String
    val homeFavorites: String
    val homeInFavorites: String

    // Fallback offline catalog (when TMDb is unreachable)
    val fallbackDune2Title: String
    val fallbackDune2Overview: String
    val fallbackDuneTitle: String
    val fallbackDuneOverview: String
    val fallbackBreakingBadTitle: String
    val fallbackBreakingBadOverview: String
    val fallbackSeveranceTitle: String
    val fallbackSeveranceOverview: String
    val fallbackOppenheimerTitle: String
    val fallbackOppenheimerOverview: String
    val fallbackLastOfUsTitle: String
    val fallbackLastOfUsOverview: String

    // =========================================================================
    // 4. Media Detail, Seasons & Episodes
    // =========================================================================
    val detailNoOverview: String
    val detailNoEpisodeOverview: String
    val detailShowFullOverview: String
    val detailSelectEpisode: String
    val detailSelectSeason: String
    val detailSelectSeasonDesc: String
    val detailEpisodes: String
    val detailLoadingSeasons: String
    val detailLoadingEpisodes: String
    val detailNoSeasons: String
    val detailNoEpisodesInSeason: String
    val detailPlayMovie: String
    val detailPlayAgain: String
    val detailPlayOffline: String
    fun detailPlayOfflineResume(clock: String): String
    fun detailPlayOfflineEpisode(epCode: String): String
    fun detailPlayEpisode(epCode: String): String
    fun detailResumeFrom(clock: String): String
    val detailOtherSources: String
    val detailSelectOtherOnlineSource: String
    val detailSelectOnlineStream: String
    val detailSelectStreamToPlay: String
    val detailSaveToCollection: String
    val detailAddToCollection: String
    fun detailInCollections(count: Int): String
    val detailMarkWatched: String
    val detailMarkWatchedShort: String
    val detailResetWatchedState: String
    val detailResetSeriesHistory: String
    val detailResetSeriesHistoryDesc: String
    val detailMarkEpisodeWatched: String
    val detailMarkEpisodeUnwatched: String
    val detailToggleWatchedState: String
    val detailMarkSeason: String
    val detailSeasonWatched: String
    val detailMarkSeasonWatched: String
    val detailMarkSeasonUnwatched: String
    fun detailSeasonMarkedWatchedToast(seasonNumber: Int): String
    fun detailSeasonWatchedClearedToast(seasonNumber: Int): String
    val detailOpenSeason: String
    val detailSimilarTitles: String
    val detailSendToTv: String
    val detailSendEpisodeToTv: String
    val detailOpenOnAnotherDevice: String
    fun detailOpenOnAnotherDeviceDesc(title: String): String
    val detailLongPressHint: String
    fun detailSeasonOptionsTitle(seasonNumber: Int): String
    val detailSeasonOptionsSubtitle: String
    fun detailTitleSelectSeason(seriesTitle: String): String
    fun detailTitleSeason(seriesTitle: String, seasonNumber: Int): String
    fun detailOfflineSavedSize(sizeLabel: String): String
    fun detailOfflineMovieMeta(sizeLabel: String): String
    fun detailOfflineEpisodesMeta(count: Int): String
    fun detailOfflineShortCount(count: Int): String
    fun detailInProgressFrom(clock: String): String

    // Detail Offline Actions & Batch Modal
    val detailPrepareOffline: String
    val detailPrepareOfflineMovieDesc: String
    val detailPrepareEpisodeOffline: String
    val detailPrepareEpisodeOfflineDesc: String
    val detailDownloadEpisodeToPhone: String
    val detailPrepareSeasonOffline: String
    fun detailPrepareSeasonOfflineTitle(seasonNumber: Int): String
    val detailDownloadSeasonShort: String
    val detailDownloadWholeSeasonOffline: String
    val detailDownloadWholeSeasonDesc: String
    fun detailWholeSeasonCount(count: Int): String
    val detailDownloadMissingSeasonDesc: String
    val detailDownloadUnwatchedOnly: String
    fun detailUnwatchedOnlyCount(count: Int): String
    val detailSkipWatchedEpisodesDesc: String
    val detailDownloadNext3Unwatched: String
    fun detailNextNUnwatched(count: Int): String
    val detailQuickPrepSmallStorageDesc: String
    val detailIdealForTravelDesc: String
    fun detailBatchModalSubtitle(seriesTitle: String, seasonNumber: Int): String
    val detailDeleteOffline: String
    val detailDeleteOfflineCopy: String
    fun detailDeleteOfflineCopySize(sizeLabel: String): String
    val detailDeleteOfflineEpisodeCopy: String
    fun detailDeleteSeasonOfflineCopies(count: Int): String
    val detailFreeSeasonSpaceDesc: String
    fun detailDeleteAllOfflineEpisodes(count: Int): String
    val detailFreeAllSeasonsSpaceDesc: String
    val detailOfflineCopyDeletedToast: String
    fun detailOfflineEpisodeDeletedToast(epTag: String): String
    val detailPauseDownload: String
    fun detailPauseDownloadPercent(percent: Int): String
    fun detailDownloadingPauseLabel(percent: Int): String
    val detailQueuedPauseLabel: String
    val detailResumeDownload: String
    val detailResumeDownloadShort: String
    val detailRetryDownload: String
    val detailCancelAndDeleteDownload: String
    val detailWaitingInQueue: String
    fun detailDownloadingOfflineProgress(percent: Int): String
    fun detailDownloadingShortProgress(percent: Int): String
    fun detailNoEpisodesFoundForSeason(seasonNumber: Int): String
    fun detailNoUnwatchedInSeason(seasonNumber: Int): String

    // =========================================================================
    // 5. Stream Picker, Sorting, Filters & Badges
    // =========================================================================
    val streamSortRecommended: String
    val streamSortResolution: String
    val streamSortLanguage: String
    val streamSortSizeDesc: String
    val streamSortSizeAsc: String

    val streamFilterAll: String
    val streamFilterCzDub: String
    val streamFilterCzSk: String
    val streamFilter4k: String
    val streamFilter1080p: String
    val streamFilterHdrDv: String

    val streamBadgeDub: String
    val streamBadgeSub: String
    val streamBadgeOnDevice: String
    val streamBadgeStored: String
    val streamBadgeRecommended: String
    val streamBadgeLowQuality: String
    val streamOfflineAddonName: String

    val streamSearchingAddons: String
    val streamSearchingInstalledAddons: String
    val streamSearchingAvailable: String
    fun streamSearchedAddonsFound(completed: Int, total: Int, foundCount: Int): String
    fun streamSearchingProgress(searched: Int, total: Int, foundCount: Int): String
    fun streamAvailableSourcesCount(count: Int): String
    fun streamSelectToPlay(count: Int): String
    fun streamSelectToDownload(count: Int): String
    val streamSelectToDownloadShort: String
    fun streamSelectBatchPattern(episodesCount: Int): String
    fun streamSelectBatchPatternShort(episodesCount: Int): String
    fun streamSelectForOfflineStart(count: Int): String
    val streamSelectReplacementSource: String
    fun streamShownOfTotal(shown: Int, total: Int, filterLabel: String?): String
    val streamNoStreamsFound: String
    fun streamNoneMatchFilter(filterLabel: String): String
    val streamNoneMatchFilterGeneric: String
    val streamActionPlay: String
    val streamActionDownload: String
    val streamActionUsePattern: String
    val streamActionAssign: String
    fun streamSortChip(sortLabel: String): String
    fun streamSourceChip(sourceLabel: String): String
    fun streamSourceInspector(sourceName: String): String
    fun streamContainerInspector(container: String): String
    fun streamExtSubtitlesInspector(count: Int): String
    fun streamExtSubtitlesShort(count: Int): String
    val streamHighBitrateWarning: String
    fun streamOkActionHint(action: String): String

    // =========================================================================
    // 6. Search Screen
    // =========================================================================
    val searchPlaceholder: String
    val searchEnterTitlePrompt: String
    val searchSearching: String
    val searchSearchingTitles: String
    val searchCategories: String
    val searchAllTitles: String
    fun searchFilterChip(label: String): String
    fun searchAllCount(count: Int): String
    fun searchMoviesCount(count: Int): String
    fun searchSeriesCount(count: Int): String
    val searchPopularTitles: String
    fun searchResultsCount(count: Int): String
    val searchRecentSearches: String
    val searchClearHistory: String
    val searchNoResultsForQuery: (String) -> String
    fun searchNoneMatchFilter(filterLabel: String): String
    val searchNoResultsInCategory: String
    val searchRightArrowHint: String
    val searchShowOsk: String
    val searchHideOsk: String

    // =========================================================================
    // 7. Live TV & EPG
    // =========================================================================
    val liveTvTitle: String
    val liveTvTitleAndEpg: String
    val liveTvSubtitle: String
    val liveTvAllChannels: String
    val liveTvOtherGroup: String
    val liveTvUnknownChannel: String
    fun liveTvChannelNumber(id: String): String
    val liveTvLiveBroadcast: String
    val liveTvLiveBroadcastUpper: String
    val liveTvArchiveBadge: String
    val liveTvNowPlayingPlayBadge: String
    val liveTvArchivePlayBadge: String
    val liveTvUpNextBadge: String
    val liveTvStartLive: String
    fun liveTvCatchupDays(days: Int): String
    fun liveTvSourcesButton(count: Int): String
    val liveTvAddSourceTitle: String
    val liveTvManageSourcesTitle: String
    val liveTvSourcesSheetTitle: String
    val liveTvNoChannelsYet: String
    val liveTvNoSourcesYet: String
    val liveTvNoSourcesAdded: String
    val liveTvEmptyPrompt: String
    val liveTvEmptyMobilePrompt: String
    val liveTvLoadingChannelsAndEpg: String
    val liveTvLoadingShort: String
    val liveTvDownloadingPlaylists: String
    fun liveTvActiveChannelsStats(channels: Int, epgCount: Int): String
    val liveTvBackToGuide: String
    val liveTvBackToGuideDesc: String
    val liveTvBackToSources: String
    val liveTvCancelAddSource: String
    val liveTvRefreshAllNow: String
    val liveTvRefreshAllDesc: String
    val liveTvRemoveSource: String
    val liveTvEpgGuideTitle: String
    val liveTvNoEpgLoaded: String
    val liveTvNoEpgForChannel: String
    val liveTvNoEpgForChannelShort: String
    fun liveTvNoProgramsForChannel(channelName: String): String
    fun liveTvNowPlayingLine(start: String, stop: String, title: String): String
    fun liveTvUserTag(username: String): String

    // Live TV Source Forms
    val liveTvAddM3uShort: String
    val liveTvAddM3uBtn: String
    val liveTvAddM3uFull: String
    val liveTvAddM3uDesc: String
    val liveTvConnectXtreamBtn: String
    val liveTvConnectXtreamShort: String
    val liveTvConnectXtreamFull: String
    val liveTvConnectXtreamDesc: String
    val liveTvAddEpgBtn: String
    val liveTvAddEpgShort: String
    val liveTvAddEpgFull: String
    val liveTvAddEpgDesc: String
    val liveTvFormInstructions: String
    val liveTvSourceName: String
    val liveTvSourceNameOptional: String
    val liveTvSourceNameDesc: String
    val liveTvSourceNamePrompt: String
    val liveTvM3uUrlTitle: String
    val liveTvM3uUrlDesc: String
    val liveTvM3uUrlPrompt: String
    val liveTvOptionalEpgTitle: String
    val liveTvOptionalEpgDesc: String
    val liveTvOptionalEpgShortDesc: String
    val liveTvAutoFromM3u: String
    val liveTvEnterUrlPrompt: String
    val liveTvEnterServerUrlPrompt: String
    val liveTvEnterEpgUrlPrompt: String
    val liveTvEnterUsernamePrompt: String
    val liveTvEnterPasswordPrompt: String
    val liveTvUrlPlaceholder: String
    val liveTvServerUrlPlaceholder: String
    val liveTvServerUrlExample: String
    val liveTvServerUrlExampleProvider: String
    val liveTvUsername: String
    val liveTvUsernameDesc: String
    val liveTvUsernamePrompt: String
    val liveTvPassword: String
    val liveTvPasswordDesc: String
    val liveTvPasswordPrompt: String
    val liveTvXtreamTitle: String
    val liveTvXtreamUrlTitle: String
    val liveTvXtreamUsernameTitle: String
    val liveTvXtreamPasswordTitle: String
    val liveTvEpgUrlTitle: String
    val liveTvEpgUrlDesc: String
    val liveTvEpgUrlPrompt: String
    val liveTvSaveAndLoadM3u: String
    val liveTvSaveAndLoadM3uDesc: String
    val liveTvEnterM3uUrlFirst: String
    val liveTvConnectXtreamAndLoad: String
    val liveTvConnectXtreamAndLoadDesc: String
    val liveTvFillXtreamFieldsFirst: String
    val liveTvSaveAndLoadEpg: String
    val liveTvSaveAndLoadEpgDesc: String
    val liveTvEnterEpgUrlFirst: String
    fun liveTvFailedLoadM3u(name: String): String
    fun liveTvFailedLoadXtream(name: String): String

    // =========================================================================
    // 8. Library, Collections & Offline Manager
    // =========================================================================
    val librarySectionContinue: String
    val librarySectionCollections: String
    val librarySectionDownloads: String
    val librarySectionHistory: String
    val libraryFilterTitle: String
    val librarySortTitle: String
    val librarySortRecent: String
    val librarySortAZ: String
    val librarySortNameAZ: String
    val librarySortYear: String
    val librarySortRating: String
    val libraryFilterPlaceholder: String
    val libraryFilterPlaceholderShort: String
    fun libraryProfileTitle(profileName: String): String
    val libraryNoTitles: String
    val libraryNoItems: String
    val libraryEmptyContinue: String
    val libraryEmptyContinueShort: String
    val libraryEmptyHistory: String
    val libraryEmptyHistoryShort: String
    val libraryEmptyCollectionSimple: String
    fun libraryEmptyCollection(name: String): String
    fun libraryNoneMatchFilter(filterLabel: String): String
    val libraryNoneMatchFilterGeneric: String
    val libraryEmptyDownloadsTv: String
    val libraryEmptyDownloadsDesktop: String
    val libraryEmptyDownloadsMobileTitle: String
    val libraryEmptyDownloadsMobileDesc: String

    // Collections
    val collectionFavorites: String
    val collectionFavoritesDesc: String
    val collectionNew: String
    val collectionNewShort: String
    val collectionNewEllipsis: String
    val collectionNewNameTitle: String
    val collectionNewNameSubtitle: String
    val collectionNewNamePrompt: String
    val collectionNewNamePlaceholder: String
    val collectionNamePlaceholder: String
    val collectionNameExamples: String
    val collectionNameExamplesMobile: String
    val collectionCreateAndAdd: String
    val collectionCreateAndSave: String
    val collectionCreateNew: String
    val collectionEdit: String
    val collectionRenameTitle: String
    val collectionCustomName: String
    val collectionCustomNameDesc: String
    val collectionInCollection: String
    fun collectionSelectedCount(count: Int): String
    fun collectionAddedToast(name: String): String
    fun collectionRemovedToast(name: String): String
    fun collectionCreatedToast(name: String): String
    fun collectionRemoveFrom(name: String): String
    val collectionRemoveFromCurrent: String
    val collectionPresetWatchSoon: String
    val collectionPresetSciFiAction: String
    val collectionPresetFamily: String
    val collectionPresetComedy: String
    val collectionPresetHorror: String
    val collectionPresetClassics: String
    val collectionPresetTravel: String

    // Library item actions & statuses
    val libraryRemoveFromContinue: String
    val libraryKeepWatchHistoryDesc: String
    val libraryRemoveFromHistory: String
    val libraryBackToOptions: String
    val libraryOpenMovieDetail: String
    val libraryOpenSeriesDetail: String
    fun libraryResumeContinueSubtitle(percent: Int): String
    fun libraryNextEpisodeSubtitle(sCode: String, eCode: String): String
    fun libraryNextEpisodeShort(season: Int, episode: Int): String
    fun libraryEpisodeResumeLine(season: Int, episode: Int, clock: String): String
    fun libraryWatchedEpisodeLine(season: Int, episode: Int): String
    fun libraryWatchedLastEpisodeLine(season: Int, episode: Int): String
    fun libraryInProgressEpisodeLine(season: Int, episode: Int, clock: String): String
    fun libraryInProgressClock(clock: String): String

    // Offline Manager
    val offlineManageDownloads: String
    val offlinePauseAll: String
    val offlineResumeAll: String
    val offlinePause: String
    val offlineQueueTitle: (Int) -> String
    val offlineDownloadedMovies: (Int) -> String
    val offlineDownloadedSeries: (Int) -> String
    val offlineHideEpisodes: String
    fun offlineShowEpisodes(count: Int): String
    fun offlineStorageHeader(used: String, available: String): String
    fun offlineStorageStatsLine(completed: Int, queued: Int, limitLabel: String): String
    fun offlineCompactStats(completed: Int, used: String): String
    fun offlineMobileStats(completed: Int, used: String, available: String): String
    fun offlineSeriesDownloadedSummary(count: Int, sizeLabel: String): String
    fun offlineSeriesRowSummary(count: Int, sizeLabel: String): String
    val offlineWaitingWifi: String
    val offlineQueued: String
    val offlineQueuedEllipsis: String
    val offlineResolving: String
    val offlineResolvingShort: String
    val offlinePaused: String
    fun offlinePausedPercent(percent: Int): String
    fun offlinePausedPercentBytes(percent: Int, bytesLabel: String): String
    fun offlineDownloadingPercentBytes(percent: Int, downloadedLabel: String, totalLabel: String?, speedLabel: String?): String
    fun offlineDownloadingMobile(percent: Int, speedLabel: String?): String
    fun offlineReadySize(sizeLabel: String): String
    val offlineNeedsSource: String
    val offlineNeedsSourceShort: String
    val offlineSelectSource: String
    val offlineSelectSourceManual: String
    val offlineOtherSource: String
    val offlineSelectOtherSource: String
    val offlineDownloadError: String
    fun offlineErrorPrefix(detail: String): String
    val offlineCancelAndDelete: String

    // Offline errors & toasts
    val offlineErrAutoSelectNotFound: String
    val offlineErrNoStreamUrl: String
    fun offlineErrNotEnoughSpace(available: String): String
    fun offlineErrStorageLimitExceeded(limitGb: Int): String
    val offlineErrLocalFileMissing: String
    val offlineErrUnexpected: String
    val offlineErrSaveVideoFailed: String
    fun offlineErrHttpFailed(code: Int): String
    val offlineErrHlsLoadFailed: String
    val offlineErrHlsNoSegments: String
    fun offlineErrHlsSegmentFailed(index: Int, total: Int): String
    val offlineErrHlsIndexSaveFailed: String
    fun offlineToastBatchEnqueued(count: Int, title: String, season: Int): String
    val offlineToastSourceAssigned: String
    fun offlineToastMovieEnqueued(title: String): String
    fun offlineToastEpisodeEnqueued(title: String, epTag: String): String

    // =========================================================================
    // 9. Video Player, OSD, Modals, Gestures, PiP & Subtitles
    // =========================================================================
    val playerPause: String
    val playerPlay: String
    val playerStop: String
    val playerEpisodes: String
    val playerOptions: String
    val playerAudio: String
    val playerAudioTrack: String
    val playerSubtitles: String
    val playerSubtitlesOff: String
    val playerSubtitlesOffDesc: String
    val playerPlaybackSpeed: String
    val playerSpeed2x: String
    val playerSpeedNormal: String
    fun playerSpeedChip(speed: String): String
    val playerSkipIntro: String
    val playerSkipRecap: String
    val playerNextEpisodeUpper: String
    fun playerNextEpisodeHeader(season: Int, episode: Int): String
    fun playerNextEpisodeCountdown(seconds: Int): String
    val playerPlayNextEpisode: String
    fun playerPlayNextEpisodeTarget(season: Int, episode: Int): String
    val playerSearchNextEpisodeStreams: String
    val playerSearchingBestNextStream: String
    val playerSelectStreamManual: String
    val playerOtherStream: String
    val playerSelectOtherStream: String
    val playerLoadingStream: String
    val playerLoadingVideo: String
    val playerPlaybackError: String
    val playerPlaybackFailed: String
    val playerUnlock: String
    val playerResizeFit: String
    val playerResizeFill: String
    val playerResizeFillCrop: String
    val playerResizeFillScreen: String
    val playerResizeStretch: String
    fun playerAspectRatioTitle(modeLabel: String): String
    val playerAspectRatioDesc: String
    val playerAfrLabel: String
    fun playerChapterNumber(index: Int): String
    fun playerJumpToChapter(clock: String): String
    fun playerEpisodesModalTitle(season: Int): String
    fun playerEpisodesSheetTitle(season: Int): String
    val playerNoItemsForStream: String
    val playerNoMoreAudioTracks: String
    fun playerBrightnessOverlay(percent: Int): String
    fun playerVolumeOverlay(percent: Int): String
    fun playerInProgressClock(clock: String): String
    // PiP
    val pipBack10: String
    val pipBack10Desc: String
    val pipForward10: String
    val pipForward10Desc: String
    val pipPause: String
    val pipPauseDesc: String
    val pipPlay: String
    val pipPlayDesc: String
    // Player backend errors & track names
    fun playerErrPlayback(detail: String): String
    fun playerErrCode(code: Int): String
    val playerErrContextNotInit: String
    val playerErrAppContextUnavailable: String
    fun playerErrCannotOpenStream(detail: String): String
    val playerErrInvalidAddress: String
    val playerErrResolveStreamCheckSettings: String
    val playerErrResolveValidUrl: String
    val playerErrMissingLibmpvLinux: String
    val playerErrMissingLibmpvWindows: String
    fun playerAudioTrackFallback(index: Int): String
    fun playerTrackFallback(index: Int): String
    fun playerSubtitleTrackFallback(index: Int): String
    val playerOriginalAudioTrack: String
    fun playerVolumeLabel(percent: Int): String
    val playerMutedLabel: String

    // =========================================================================
    // 10. Settings (All Categories)
    // =========================================================================
    val settingsTitle: String
    val settingsCatAddons: String
    val settingsCatSync: String
    val settingsCatSyncAndDevices: String
    val settingsCatPlayer: String
    val settingsCatSubtitles: String
    val settingsCatOfflineBackup: String
    val settingsCatAppearanceApp: String
    // Legacy/shared enum labels
    val settingsCatApp: String
    val settingsCatAddonsLong: String
    val settingsCatLocalStorage: String
    val settingsCatLiveTvLong: String
    val settingsCatQrSync: String
    val settingsCatDataStorage: String
    val settingsCatAppearance: String
    val themeModern: String
    val themeModernDesc: String
    val themeClassicMc: String
    val themeClassicMcDesc: String

    // Settings Mobile hub subtitles
    val settingsHubSyncDesc: String
    val settingsHubAddonsDesc: String
    val settingsHubPlayerDesc: String
    val settingsHubSubtitlesDesc: String
    val settingsHubOfflineDesc: String
    val settingsHubAppDesc: String
    fun settingsSummaryAddons(count: Int): String
    fun settingsProfileRowDesc(addonsCount: Int): String

    // Settings — Add-ons
    val settingsInstallAddonUrl: String
    val settingsInstallAddonUrlLong: String
    val settingsInstallAddonBtn: String
    val settingsInstallAddonSupportDesc: String
    val settingsInstallAddonPrompt: String
    val settingsInstallAddonUrlPlaceholder: String
    val settingsAddonVerifyingAndInstalling: String
    val settingsNoAddonsInstalled: String
    val settingsBackToAddons: String
    val settingsEnableAddon: String
    val settingsEnableAddonDesc: String
    val settingsAddonCredentials: String
    val settingsAddonRequiresLogin: String
    val settingsAddonLoginVerify: String
    val settingsAddonSaveVerify: String
    val settingsAddonLoggedIn: String
    val settingsAddonStatusActive: String
    val settingsAddonStatusLoggedOut: String
    val settingsAddonEnterSecret: String
    val settingsAddonEnterCredential: String
    fun settingsAddonEnterFieldPrompt(label: String): String
    fun settingsAddonFieldSaved(label: String): String
    fun settingsAddonInstalledToast(name: String): String
    fun settingsAddonInstallError(message: String): String
    fun settingsAddonLoginSuccess(name: String): String
    val settingsAddonLoginSuccessShort: String
    val settingsAddonLoginFailed: String
    val settingsAddonLoginFailedVerify: String
    fun settingsAddonSavedAndLoggedIn(name: String): String
    val settingsAddonSavedLoginFailed: String
    val settingsAddonLogout: String
    val settingsAddonLogoutBtn: String
    val settingsAddonLogoutDesc: String
    val settingsAddonLogoutShort: String
    fun settingsAddonLoggedOutToast(name: String): String
    val settingsAddonUninstall: String
    val settingsAddonUninstallBtn: String
    fun settingsAddonUninstallDesc(name: String): String
    fun settingsAddonUninstalledToast(name: String): String

    // Settings — Player
    val settingsAfrTitle: String
    val settingsAfrTvDesc: String
    val settingsAfrDesktopDesc: String
    val settingsAfrMobileDesc: String
    val settingsSkipIntroTitle: String
    val settingsSkipIntroDesc: String
    val settingsSkipIntroMobileDesc: String
    val settingsUpNextTitle: String
    val settingsUpNextDesc: String
    val settingsUpNextMobileDesc: String
    val settingsAutoPlayNextTitle: String
    val settingsAutoPlayNextDesc: String
    val settingsAutoPlayNextMobileDesc: String
    val settingsMobileAutoLandscapeTitle: String
    val settingsMobileAutoLandscapeDesc: String
    val settingsMobileGesturesTitle: String
    val settingsMobileGesturesDesc: String
    val settingsMobilePipTitle: String
    val settingsMobilePipDesc: String

    // Settings — Subtitles
    val settingsSubFontSize: String
    val settingsSubFontSizeShort: String
    val settingsSubSizeSmall: String
    val settingsSubSizeStandard: String
    val settingsSubSizeLarge: String
    val settingsSubSizeExtraLarge: String
    val settingsSubFontColor: String
    val settingsSubFontColorShort: String
    val settingsSubColorWhite: String
    val settingsSubColorYellow: String
    val settingsSubColorCyan: String
    val settingsSubColorGreen: String
    val settingsSubBgOpacity: String
    val settingsSubBgOpacityShort: String
    val settingsSubBgNone: String
    val settingsSubBgSoft: String
    val settingsSubBgStandard: String
    val settingsSubBgDark: String
    val settingsSubBottomOffset: String
    val settingsSubOffsetLow: String
    val settingsSubOffsetStandard: String
    val settingsSubOffsetHigh: String
    val settingsSubFontWeight: String
    val settingsSubFontWeightShort: String
    val settingsSubWeightNormal: String
    val settingsSubWeightBold: String
    val settingsSubPreviewSample: String

    // Settings — Offline & Backup
    val settingsOfflineConcurrent: String
    val settingsOfflineLimit: String
    val settingsOfflineNoLimit: String
    val settingsOfflineAutoDelete: String
    val settingsOfflineAutoDeleteDesc: String
    val settingsOfflineAutoDeleteMobileDesc: String
    val settingsOfflineWifiOnly: String
    val settingsOfflineWifiOnlyDesc: String
    val settingsOfflineFolderTitle: String
    val settingsOfflineDefaultFolder: String
    val settingsOfflineFolderModalTitle: String
    val settingsOfflineFolderPrompt: String
    val settingsOfflineFolderDefaultRestored: String
    fun settingsOfflineFolderSetToast(path: String): String
    fun settingsOfflineStorageUsage(used: String, available: String): String
    val settingsExportBackup: String
    val settingsExportBackupBtn: String
    fun settingsExportBackupTvDesc(offlineCount: Int): String
    fun settingsExportBackupDesktopDesc(path: String): String
    val settingsExportBackupMobileDesc: String
    fun settingsExportSavedToast(path: String): String
    val settingsExportSuccessToast: String
    val settingsExportFailedToast: String
    fun settingsExportErrorToast(message: String): String
    val settingsImportBackup: String
    val settingsImportBackupBtn: String
    val settingsImportBackupModalTitle: String
    val settingsImportBackupPrompt: String
    fun settingsImportBackupTvDesc(path: String): String
    fun settingsImportBackupDesktopDesc(profileName: String): String
    val settingsImportBackupMobileDesc: String
    fun settingsImportSuccessToast(collections: Int, watched: Int): String
    fun settingsImportFileNotFoundToast(path: String): String
    val settingsImportFailedDesktopToast: String
    fun settingsImportErrorToast(message: String): String
    val settingsCleanupPartTitle: String
    val settingsCleanupPartBtn: String
    val settingsCleanupPartDesc: String
    fun settingsCleanupFreedToast(freedBytesLabel: String): String
    val settingsDeleteAllOfflineTitle: String
    fun settingsDeleteAllOfflineDesc(count: Int, usedLabel: String): String
    val settingsDeleteAllOfflineDoneToast: String

    // Settings — Appearance & App
    val settingsUiScaleTitle: String
    val settingsUiScaleTvAutoDesc: String
    val settingsUiScaleDesktopShortcuts: String
    val settingsUiScaleAutoToast: String
    fun settingsUiScalePercentToast(percent: Int): String
    fun settingsUiScaleHudPercent(percent: Int): String
    fun settingsUiScaleHudAuto(autoPercent: Int): String
    fun uiScaleDiagnosticsSummary(physW: Int, physH: Int, effectivePct: Int, logW: Int, logH: Int): String
    val settingsFontScaleTitle: String
    fun settingsFontScaleSetToast(percent: Int): String
    val settingsLanguageTitle: String
    fun settingsLanguageChangedToast(languageLabel: String): String
    val settingsClearSearchHistory: String
    val settingsClearSearchHistoryDesc: String
    val settingsClearSearchHistoryToast: String
    val settingsClearWatchHistory: String
    fun settingsClearWatchHistoryDesc(profileName: String): String
    fun settingsClearWatchHistoryToast(profileName: String): String
    val settingsRunOnboarding: String
    val settingsRunOnboardingDesc: String

    // =========================================================================
    // 11. Profiles, Accounts & About
    // =========================================================================
    val profileTitle: String
    val profileMainDefault: String
    val profileActiveAccount: String
    val profileActiveProfile: String
    val profileSwitchAccount: String
    val profileSwitchBtn: String
    val profileManageAccounts: String
    val profileManageAccountsTitle: String
    val profileManageProfiles: String
    val profileManageProfilesTitle: String
    val profileManageProfilesDesc: String
    val profileStandardProfile: String
    val profileStandardAccount: String
    val profileKidsProfile: String
    val profileKidsAccount: String
    val profileKidsMode: String
    val profileAdult: String
    val profileKidsShort: String
    val profileNewProfile: String
    val profileNamePlaceholder: String
    val profileCreateNewAccount: String
    val profileCreateNewAccountDesc: String
    val profileCreateKidsAccount: String
    val profileCreateKidsAccountDesc: String
    fun profileDefaultIndexed(index: Int): String
    fun profileKidsIndexed(index: Int): String
    fun profileDeleteAccount(name: String): String
    val profileDeleteAccountDesc: String
    val profileCloseManageAccounts: String

    val profileWhoIsWatching: String
    val profileAddProfile: String
    val profileEditProfile: String
    val profileCreateProfileTitle: String
    val profileSwitchProfile: String
    val profileDoneEditing: String
    val profileEditModeHint: String
    val profileKidsBadgeUpper: String
    val profileDefaultMainBadge: String
    val profileProtectedByPin: String
    val profileNoPin: String
    val profileNameLabel: String
    val profileAvatarColorLabel: String
    val profileAvatarStyleLabel: String
    val profileAvatarMonogram: String
    fun profileAvatarColorName(colorId: String): String
    fun profileAvatarIconName(iconId: String): String
    val profileKidsToggleDesc: String
    val profileKidsAgeLimitTitle: String
    val profileKidsAge7: String
    val profileKidsAge12: String
    val profilePinLockTitle: String
    val profilePinSetAction: String
    val profilePinChangeAction: String
    val profilePinRemoveAction: String
    fun profilePinEnterTitle(profileName: String): String
    val profilePinParentalTitle: String
    val profilePinParentalSubtitle: String
    val profilePinCreateTitle: String
    val profilePinConfirmTitle: String
    val profilePinMismatchError: String
    fun profilePinWrongAttempts(remaining: Int): String
    fun profilePinLockedOut(seconds: Int): String
    val profilePinSavedToast: String
    val profilePinRemovedToast: String
    val profileSectionIdentity: String
    val profileSectionParental: String
    val profileSectionPreferences: String
    val profileSectionAddonsData: String
    val profileInheritAppDefault: String
    val profilePrefLanguageTitle: String
    val profilePrefAudioTitle: String
    val profilePrefSubtitlesTitle: String
    val profilePrefStreamLangTitle: String
    val profileCopyAddonsOnCreateTitle: String
    fun profileCopyAddonsOnCreateDesc(count: Int, sourceName: String): String
    val profileCopyAddonsFromTitle: String
    fun profileCopyAddonsFromDesc(sourceName: String, count: Int): String
    fun profileCopyAddonsDoneToast(count: Int): String
    val profileCopyAddonsNoneToast: String
    val profileCopyAction: String
    val profileStartupPromptTitle: String
    val profileStartupPromptMulti: String
    val profileStartupPromptAlways: String
    val profileStartupPromptNever: String
    val profileSettingsEntryTitle: String
    fun profileSettingsEntryDesc(count: Int, activeName: String): String
    fun profileStatsCompact(inProgress: Int, watched: Int, addons: Int): String
    fun profileStatsOfflineLine(count: Int, sizeLabel: String): String
    val profileClearDataAction: String
    val profileClearDataDesc: String
    fun profileDeleteConfirmTitle(name: String): String
    fun profileDeleteConfirmBody(name: String, watched: Int, collections: Int, offlineCount: Int, offlineSize: String): String
    val profileMainCannotDeleteHint: String
    fun profileCreatedToast(name: String): String
    fun profileUpdatedToast(name: String): String
    fun profileDeletedToast(name: String): String
    fun profileCountLabel(count: Int): String
    val profileNameRequiredError: String

    val aboutTitle: String
    val aboutTitleFull: String
    val aboutVersionLabel: String
    val aboutPlayerLabel: String
    val aboutUiLabel: String
    val aboutInstalledAddonsLabel: String
    val aboutDesktopUiValue: String
    val aboutTvPlayerValue: String
    val aboutTvUiValue: String
    val aboutMobileVersionLine: String
    val aboutMobileSubtitle: String
    val aboutNeutralDisclaimer: String
    val aboutMobileDescription: String

    // =========================================================================
    // 12. Sync, Pairing & QR Scanner
    // =========================================================================
    val syncPlatformTv: String
    val syncPlatformMobile: String
    val syncPlatformDesktop: String
    val syncDisabled: String
    val syncActive: String
    val syncActiveE2ee: String
    val syncActiveShort: String
    val syncActiveBanner: String
    val syncReady: String
    val syncSyncing: String
    val syncSyncingLibraryBanner: String
    val syncPaused: String
    val syncDisconnected: String
    val syncWithoutSync: String
    fun syncActivePeersBadge(count: Int): String
    val syncStatusEnabledScanQr: String
    val syncStatusEnabledToast: String
    val syncStatusEnabledMobileToast: String
    val syncStatusEnabledDesktopOnboarding: String
    val syncStatusEnabledMobileOnboarding: String
    val syncStatusQrReady: String
    fun syncShortCodeStatus(code: String): String
    fun syncShortCodeResult(code: String): String
    val syncShortCodeFailed: String
    val syncPairedStartingSync: String
    val syncVerifyingCode: String
    val syncCodeAcceptedStartingSync: String
    val syncCodeNotFoundOrExpired: String
    val syncPairedDeviceFallback: String
    val syncTargetUnavailableLan: String
    val syncInvalidKey: String
    fun syncSentToPeer(peerName: String): String
    fun syncPeerNotRespondingLan(peerName: String): String
    fun syncLanSuccessWithPeer(deviceName: String): String
    fun syncSummaryLanAndRelay(lanCount: Int): String
    fun syncSummaryLanOnly(lanCount: Int): String
    fun syncSummaryRelayPulled(pulledCount: Int): String
    val syncSummaryRelayBackedUp: String
    val syncErrNoLanNoRelay: String
    val syncErrNoLanPeers: String
    val syncCryptoErrKeyLen: String
    val syncCryptoErrVaultMismatch: String
    val syncCryptoErrCodeLen: String
    val syncCryptoErrEmptyInput: String
    val syncCryptoErrInvalidQrKey: String
    val syncCryptoErrUnrecognized: String

    // Sync UI controls
    val syncEnableAndShowQr: String
    val syncEnableMobilePhone: String
    val syncEnableBtn: String
    val syncEnableDesc: String
    val syncScanQrHintTv: String
    val syncScanQrHintDesktop: String
    val syncMobileIntroDesc: String
    val syncScanQrFromTvPc: String
    val syncScanQrBtn: String
    val syncConnectTvOrDesktop: String
    val syncNow: String
    val syncNowShort: String
    val syncNowDesc: String
    val syncStarting: String
    val syncGenerateCode6: String
    val syncGenerateCodeShort: String
    val syncGenerateCodeTvDesc: String
    val syncGenerateCodeDesktopDesc: String
    val syncGeneratingCode: String
    fun syncPairCodeBadge(code: String): String
    val syncCodeValid5MinHint: String
    val syncPairByCode6: String
    val syncPairByCode6OrKey: String
    val syncPairByCodeBtn: String
    val syncPairActionBtn: String
    val syncPairTitleFromPhonePc: String
    val syncPairTitleFromPhoneTv: String
    val syncPairOtherGroup: String
    val syncPairOtherGroupTvDesc: String
    val syncPairOtherGroupDesktopDesc: String
    val syncPairPromptTv: String
    val syncPairPromptTvShort: String
    val syncPairPromptDesktop: String
    val syncPairPromptDesktopShort: String
    val syncPairPromptShort: String
    val syncPairPromptMobile: String
    val syncPairCodeLabel: String
    val syncPairInputPlaceholder: String
    val syncCopyKey256: String
    val syncCopyKeyShort: String
    val syncCopySyncKeyBtn: String
    val syncCopyKeyDesc: String
    val syncKeyCopiedToast: String
    val syncLanTitleTv: String
    val syncLanDescTv: String
    val syncLanTitleDesktop: String
    val syncLanDescDesktop: String
    val syncLanTitleMobile: String
    val syncLanDescMobile: String
    val syncRelayTitle: String
    val syncRelayDesc: String
    val syncRelayMobileDesc: String
    val syncAddonsLiveTvTitle: String
    val syncAddonsLiveTvDesc: String
    val syncAddonsTitleMobile: String
    val syncAddonsDescMobile: String
    val syncLiveTvTitleMobile: String
    val syncLiveTvDescMobile: String
    val syncSharedSettingsTitleMobile: String
    val syncSharedSettingsDescMobile: String
    val syncRelayServerTitle: String
    val syncRelayServerModalTitle: String
    fun syncRelayServerDefaultHint(url: String): String
    fun syncRelayServerSavedToast(url: String): String
    val syncAdvancedTitle: String
    val syncAdvancedHide: String
    val syncDeviceNameLabel: String
    val syncSaveAdvanced: String
    val syncSaveAdvancedToast: String
    val syncDisconnectTvTitle: String
    val syncDisconnectTvDesc: String
    val syncDisconnectDesktopTitle: String
    val syncDisconnectDesktopDesc: String
    val syncDisconnectMobileTitle: String
    val syncDisconnectBtn: String
    val syncDisconnectedToast: String
    val syncDisconnectedMobileToast: String
    fun syncPairedDevicesPrefix(count: Int): String
    fun syncPairedDevicesTitle(count: Int): String
    fun syncPairedDevicesInline(names: String): String
    fun syncPeerLanOnline(host: String): String
    val syncPeerRemoteOffline: String
    fun syncPeerLanTag(name: String): String
    fun syncRemoteOpenedToast(sender: String, title: String): String
    fun syncRemoteOpenedMobileToast(sender: String, title: String): String

    // QR Scanner (Mobile)
    val qrScannerPointCamera: String
    val qrScannerEnterCodeManual: String
    val qrScannerBackToCamera: String
    val qrScannerNoCameraPermission: String
    val qrScannerEnterCodeTitle: String
    val qrScannerEnterCodeDesc: String
    val qrScannerConnectDevice: String
    val qrScannerGrantCamera: String

    // =========================================================================
    // 13. Onboarding Wizard (All 4 Steps across TV, Desktop, Mobile)
    // =========================================================================
    val onboardingStep1Title: String
    val onboardingStep1Subtitle: String
    val onboardingStep2Title: String
    val onboardingStep2Subtitle: String
    val onboardingStep3Title: String
    val onboardingStep3Subtitle: String
    val onboardingStep4Title: String
    val onboardingStep4Subtitle: String
    fun onboardingStepCounter(current: Int, total: Int): String
    fun onboardingStepCounterUpper(current: Int, total: Int): String

    // Feature cards
    val onboardingFeatSourcesTitle: String
    val onboardingFeatSourcesTitleDesktop: String
    val onboardingFeatSourcesTitleMobile: String
    val onboardingFeatSourcesDescTv: String
    val onboardingFeatSourcesDescDesktop: String
    val onboardingFeatSourcesDescMobile: String
    val onboardingFeatSyncTitle: String
    val onboardingFeatSyncTitleDesktop: String
    val onboardingFeatSyncTitleMobile: String
    val onboardingFeatSyncDescTv: String
    val onboardingFeatSyncDescDesktop: String
    val onboardingFeatSyncDescMobile: String
    val onboardingFeatPlayerTitleTv: String
    val onboardingFeatPlayerTitleDesktop: String
    val onboardingFeatPlayerTitleMobile: String
    val onboardingFeatPlayerDescTv: String
    val onboardingFeatPlayerDescDesktop: String
    val onboardingFeatPlayerDescMobile: String

    // Step 1 CTA
    val onboardingStartNewSetup: String
    val onboardingAlreadyHaveKelp: String
    val onboardingAlreadyHaveKelpTv: String

    // Step 2 Language & Profile
    val onboardingLanguageHeading: String
    val onboardingLanguageTvHint: String
    val onboardingProfileNameHeading: String
    val onboardingProfileQuickPick: String
    val onboardingProfileCustomName: String
    val onboardingProfileCustomNameHint: String
    val onboardingProfileNamePrompt: String
    val onboardingProfileNamePlaceholderDesktop: String
    val onboardingProfileNamePlaceholderMobile: String
    val onboardingProfilePreviewUpper: String
    val onboardingKidsProfileDescTv: String
    val onboardingKidsProfileDesc: String
    val onboardingDesktopShortcutsTip: String
    val onboardingProfilePresetLivingRoom: String
    val onboardingProfilePresetBedroom: String
    val onboardingProfilePresetFamily: String
    val onboardingProfilePresetKids: String

    // Step 3 Sources
    val onboardingTvTipTitle: String
    val onboardingTvTipBody: String
    fun onboardingAddedSourcesTv(summary: String): String
    fun onboardingAddedSourcesHeading(summary: String): String
    val onboardingInstallAddonDescTv: String
    val onboardingInstallAddonDescDesktop: String
    val onboardingInstallAddonDescMobile: String
    val onboardingInstallAddonPromptTv: String
    val onboardingAddLiveTvM3u: String
    val onboardingAddLiveTvM3uShort: String
    val onboardingAddLiveTvM3uDescTv: String
    val onboardingAddLiveTvM3uDescDesktop: String
    val onboardingAddLiveTvM3uPrompt: String
    val onboardingLiveTvAddedToast: String
    val onboardingContinueWithoutAddons: String
    fun onboardingAddonVersionSub(version: String): String

    // Step 4 Sync & Finish
    val onboardingInstantPairingTvTitle: String
    val onboardingInstantPairingTvBody: String
    val onboardingEnableAndShowQrTv: String
    val onboardingEnableAndShowQrTvDesc: String
    val onboardingSyncNowDesc: String
    val onboardingShowQrBtn: String
    val onboardingEnterCodeTvTitle: String
    val onboardingEnterCodeTvDesc: String
    val onboardingEnterCodeTvPrompt: String
    val onboardingGenerateCodeTvTitle: String
    val onboardingPairExistingTitle: String
    val onboardingPairExistingDescDesktop: String
    val onboardingPairFromThisPc: String
    val onboardingPairFromThisPcDesc: String
    val onboardingEnableAndShowQr: String
    val onboardingCreateNewSyncGroup: String
    val onboardingEnableShowQrMobile: String
    val onboardingEnterCodeOrLinkMobile: String
    val onboardingLaunchKelp: String

    // =========================================================================
    // 14. On-Screen Keyboard, Notifications & Misc Backend Errors
    // =========================================================================
    val keyboardSpace: String
    val keyboardUppercase: String
    val keyboardLowercase: String
    val keyboardDeleteChar: String
    val keyboardDeleteCharWithGlyph: String
    val keyboardHintTv: String
    val keyboardHintDesktop: String
    val keyboardEnterNameEllipsis: String

    fun settingsConcurrentDownloadsOption(count: Int): String
    val settingsFontScaleDefault: String
    val syncGenerateAction: String
    val settingsEnterUrlShort: String
    val settingsExportAction: String
    val settingsImportAction: String
    val settingsCleanupAction: String
    val liveTvElapsedBadge: String
    fun detailRatingLabel(percent: Int): String
    val offlineQueueBadge: String
    val offlinePauseBadge: String
    val offlineErrorBadge: String
    val offlineStatusFailedShort: String

    val notifChannelName: String
    val notifChannelDesc: String
    val notifPreparingTitle: String
    val notifBackgroundText: String
    fun notifMoreActive(primaryTitle: String, extraCount: Int): String

    val errInvalidUrlScheme: String
    fun errServerHttp(statusCode: Int): String
    fun errFileUnreadable(filePath: String): String
    fun errInvalidAddonDefinition(details: String): String
    fun errInvalidRedirect(code: Int): String
    val errCancelled: String
    val errDownloadGeneric: String
    fun errBackupWriteFailed(path: String): String
    fun errBackupExportError(message: String): String
    fun errBackupFileMissing(path: String): String
    fun errBackupInvalidJson(message: String): String
    val qrLegacyPrompt: String
    val qrLegacyKeyGenerated: String
    fun qrLegacySuccess(profiles: Int, addons: Int): String
    val qrLegacyError: String
    val localStorageName: String
    val localStorageDesc: String
    val webDavDesc: String

    // =========================================================================
    // 15. Advanced Settings: Player, Streams, Memory, Database & Resets
    // =========================================================================
    val settingsCatStreams: String
    val settingsCatStorageDb: String
    val settingsHubStreamsDesc: String
    val settingsHubStorageDbDesc: String
    val settingsSectionPlayback: String
    val settingsSectionAudioLang: String
    val settingsSectionDecodingBuffer: String
    val settingsSectionLocalFolders: String
    val settingsSectionMemoryCache: String
    val settingsSectionDatabase: String
    val settingsSectionBackups: String
    val settingsSectionOffline: String
    val settingsSectionDiagnostics: String
    val settingsSectionResetZone: String

    val settingsSeekStepTitle: String
    fun settingsSeekStepOption(seconds: Int): String
    val settingsDefaultResizeTitle: String
    val settingsSkipIntroModeTitle: String
    val settingsSkipIntroModeOff: String
    val settingsSkipIntroModeButton: String
    val settingsSkipIntroModeAuto: String
    val settingsUpNextCountdownTitle: String
    val settingsResumePlaybackTitle: String
    val settingsResumePlaybackDesc: String
    val settingsDefaultSpeedTitle: String
    val settingsPreferredAudioLangTitle: String
    val settingsPreferredSubLangTitle: String
    val settingsLangFollowApp: String
    val settingsLangOriginal: String
    val settingsLangCzech: String
    val settingsLangSlovak: String
    val settingsLangEnglish: String
    val settingsAudioChannelsTitle: String
    val settingsAudioChannelsAuto: String
    val settingsAudioChannelsStereo: String
    val settingsLoudnessNormTitle: String
    val settingsLoudnessNormDesc: String
    val settingsAudioPassthroughTitle: String
    val settingsAudioPassthroughDesc: String
    val settingsAudioExclusiveTitle: String
    val settingsAudioExclusiveDesc: String
    val settingsDecoderModeTitle: String
    val settingsDecoderAuto: String
    val settingsDecoderHw: String
    val settingsDecoderSw: String
    val settingsDecoderDesktopCpu: String
    val settingsDecoderDesktopHwCopy: String
    val settingsResetCodecsTitle: String
    val settingsResetCodecsDesc: String
    fun settingsResetCodecsDone(count: Int): String
    val settingsTunnelingTitle: String
    val settingsTunnelingDesc: String
    val settingsDesktopRenderResTitle: String
    val settingsDesktopRenderRes720: String
    val settingsDesktopRenderRes1080: String
    val settingsDesktopRenderRes1440: String
    val settingsDesktopRenderRes2160: String
    val settingsAllowInsecureTlsTitle: String
    val settingsAllowInsecureTlsDesc: String
    val settingsDeinterlaceTitle: String
    val settingsBufferProfileTitle: String
    val settingsBufferLow: String
    val settingsBufferBalanced: String
    val settingsBufferHigh: String
    val settingsBufferMax: String
    val settingsNetworkTimeoutTitle: String
    val settingsSubDelayTitle: String
    fun settingsSubDelayValue(delayMs: Int): String
    fun playerSubDelayTitle(label: String): String
    val playerSubDelayDesc: String
    fun playerSpeedOptionTitle(speedLabel: String): String
    val playerSpeedOptionDesc: String

    val settingsSubBgColorTitle: String
    val settingsSubBgBlack: String
    val settingsSubBgDarkGray: String
    val settingsSubBgNavy: String
    val settingsSubPaddingTitle: String
    val settingsSubPaddingCompact: String
    val settingsSubPaddingStandard: String
    val settingsSubPaddingSpacious: String

    val settingsStreamAutoSelectTitle: String
    val settingsStreamAutoSelectDesc: String
    val settingsStreamLangProfileTitle: String
    val settingsStreamLangCzSkEn: String
    val settingsStreamLangSkCzEn: String
    val settingsStreamLangEnCzSk: String
    val settingsStreamDefaultSortTitle: String
    val settingsStreamExcludeCamTitle: String
    val settingsStreamExcludeCamDesc: String
    val settingsStreamExclude3dTitle: String
    val settingsStreamExclude3dDesc: String
    val settingsStreamHdrModeTitle: String
    val settingsStreamHdrAll: String
    val settingsStreamHdrSdrOnly: String
    val settingsStreamHdrOnly: String
    val settingsStreamMinResTitle: String
    val settingsStreamMinResAny: String
    val settingsStreamMaxSizeTitle: String

    val settingsLocalFoldersToggleTitle: String
    val settingsLocalFoldersToggleDesc: String
    val settingsLocalFolderAddTitle: String
    val settingsLocalFolderAddDesc: String
    val settingsLocalFolderAddPrompt: String
    fun settingsLocalFolderAddedToast(path: String): String
    fun settingsLocalFolderRemovedToast(path: String): String
    val settingsLocalFolderRemoveAction: String

    val settingsDiagMemoryTitle: String
    fun settingsDiagMemorySummary(imgUsed: String, imgMax: String, imgCount: Int, tmdbEntries: Int): String
    val settingsDiagDbTitle: String
    fun settingsDiagDbSummary(dbSize: String, profiles: Int, watched: Int, collections: Int, addons: Int, cacheRows: Int): String
    val settingsDiagRuntimeTitle: String
    val settingsImageCacheLimitTitle: String
    val settingsImageCacheLow: String
    val settingsImageCacheStandard: String
    val settingsImageCacheHigh: String
    val settingsClearMemoryCacheTitle: String
    val settingsClearMemoryCacheDesc: String
    fun settingsClearMemoryCacheToast(freed: String): String
    val settingsClearMetadataCacheTitle: String
    fun settingsClearMetadataCacheDesc(count: Int): String
    fun settingsClearMetadataCacheToast(count: Int): String
    val settingsVacuumDbTitle: String
    fun settingsVacuumDbDesc(sizeLabel: String): String
    fun settingsVacuumDbToast(before: String, after: String): String
    val settingsIntegrityDbTitle: String
    val settingsIntegrityDbDesc: String
    val settingsIntegrityDbOkToast: String
    fun settingsIntegrityDbFailToast(details: String): String
    val settingsPruneSyncDbTitle: String
    fun settingsPruneSyncDbDesc(tombstones: Int, queue: Int): String
    fun settingsPruneSyncDbToast(count: Int): String
    val settingsFullBackupExportTitle: String
    val settingsFullBackupExportDesc: String
    val settingsFullBackupImportTitle: String
    fun settingsFullBackupImportDesc(path: String): String
    fun settingsFullBackupImportSuccess(profiles: Int, addons: Int, liveTv: Int): String
    val settingsRefreshDiagnostics: String
    val settingsOptimizeAction: String
    val settingsVerifyAction: String

    val settingsResetDefaultsTitle: String
    val settingsResetDefaultsDesc: String
    val settingsResetDefaultsDoneToast: String
    val settingsClearProfileDataTitle: String
    fun settingsClearProfileDataDesc(profileName: String): String
    fun settingsClearProfileDataDoneToast(profileName: String): String
    val settingsFactoryResetTitle: String
    val settingsFactoryResetDesc: String
    val settingsFactoryResetConfirmTitle: String
    val settingsFactoryResetConfirmBody: String
    val settingsConfirmProceed: String
    val settingsResetAction: String
    val settingsFactoryResetAction: String
    fun settingsClearAllOfflineConfirmBody(count: Int, size: String): String
    fun settingsClearWatchHistoryConfirmBody(profileName: String): String
    val settingsDisconnectSyncConfirmBody: String
    val settingsResetDefaultsConfirmBody: String
    fun settingsClearProfileDataConfirmBody(profileName: String): String

    // =========================================================================
    // 10. Live TV v2 — EPG Timeline, Channel Controls, Source Diagnostics & Live Player
    // =========================================================================
    val liveTvFavoritesGroup: String
    val liveTvRecentGroup: String
    val liveTvViewGuide: String
    val liveTvViewTimeline: String
    val liveTvSearchPlaceholder: String
    val liveTvDayYesterday: String
    val liveTvDayToday: String
    val liveTvDayTomorrow: String
    val liveTvJumpToNow: String
    val liveTvLiveBadge: String
    val liveTvBehindLiveBadge: String
    fun liveTvBehindLiveOffset(offsetClock: String): String
    val liveTvGoLive: String
    val liveTvNextUpPrefix: String
    fun liveTvNextUpLine(start: String, title: String): String
    val liveTvPrevChannel: String
    val liveTvNextChannel: String
    val liveTvChannelsAndEpg: String
    val liveTvResumeLive: String
    val liveTvReconnecting: String
    val liveTvAddToFavorites: String
    val liveTvRemoveFromFavorites: String
    val liveTvHideChannel: String
    val liveTvShowHiddenChannels: String
    val liveTvChannelOptionsTitle: String
    val liveTvChannelLongPressHint: String
    val liveTvEpgMapChannelTitle: String
    val liveTvEpgMapAuto: String
    val liveTvEpgShiftTitle: String
    fun liveTvEpgShiftValue(minutes: Int): String
    val liveTvEditSourceTitle: String
    val liveTvSourceEnabledTitle: String
    val liveTvSourceDisabledBadge: String
    val liveTvDeleteSourceConfirmTitle: String
    fun liveTvDeleteSourceConfirmBody(name: String): String
    fun liveTvSourceStatsLine(channels: Int, epgMatched: Int): String
    fun liveTvEpgSourceStatsLine(programs: Int): String
    val liveTvXtreamFormatTitle: String
    val liveTvUserAgentTitle: String
    val liveTvUserAgentOptional: String
    val liveTvProgramDetailTitle: String
    val liveTvPlayFromArchive: String
    val liveTvSwitchToChannel: String
    val liveTvProgramNotStartedYet: String
    val liveTvProgramEndedNoArchive: String
    val liveTvNoSearchMatches: String
    val liveTvLoadingPlaylistsStep: String
    val liveTvLoadingEpgStep: String
    val liveTvCacheLoadedHint: String
    val liveTvNextInArchive: String
    val liveTvPlayerOptionsLiveDesc: String
    val liveTvDeinterlaceTitle: String
    val liveTvErrorPlaybackTitle: String
    val liveTvErrorBackToGuide: String
    val pipPrevChannel: String
    val pipNextChannel: String

    // =========================================================================
    // 11. Screensaver (Android TV & Desktop)
    // =========================================================================
    val settingsSectionScreensaver: String
    val settingsScreensaverMenuDelayTitle: String
    val settingsScreensaverMenuDelayDesc: String
    val settingsScreensaverSlideIntervalTitle: String
    val settingsScreensaverSlideIntervalDesc: String
    val settingsScreensaverPlayerPauseTitle: String
    val settingsScreensaverPlayerPauseDesc: String
    val settingsScreensaverShowClockTitle: String
    val settingsScreensaverShowClockDesc: String
    val settingsScreensaverShowInfoTitle: String
    val settingsScreensaverShowInfoDesc: String
    val settingsScreensaverPreviewTitle: String
    val settingsScreensaverPreviewDesc: String
    val settingsScreensaverPreviewAction: String
    fun screensaverMinutesOption(minutes: Int): String
    fun screensaverSecondsOption(seconds: Int): String
    val screensaverPausedBadge: String
    fun screensaverRemainingTime(durationLabel: String): String
    fun screensaverEndsAt(clock: String): String
    val screensaverUnderMinute: String

    // =========================================================================
    // 12. Release 7 Beta: Updates, Extended Discovery, External Player & Diagnostics
    // =========================================================================
    val homeRowUpcomingMovies: String
    val homeRowOfflineReady: String
    val homeRowActionAdventure: String
    val homeRowSciFiFantasy: String
    val homeRowComedy: String
    val homeRowFamilyAnimation: String
    val homeRowCrimeThriller: String
    val homeRowDrama: String
    val homeRowGenreAll: String
    fun homeGenreResultsTitle(genreLabel: String): String
    val homeGenreLoading: String
    fun homeAddonCatalogTitle(addonName: String, catalogName: String): String

    val externalPlayerMenuTitle: String
    val externalPlayerPlayInKelp: String
    val externalPlayerOpenChooser: String
    fun externalPlayerOpenWith(playerName: String): String
    val externalPlayerErrorRescue: String
    fun externalPlayerLaunching(playerName: String): String
    val externalPlayerNoneFound: String
    val streamLongPressExternalHintTv: String
    val streamLongPressExternalHintDesktop: String

    val settingsSectionUpdates: String
    val settingsUpdateChannelTitle: String
    val settingsUpdateChannelBeta: String
    val settingsUpdateChannelStable: String
    val settingsAutoCheckUpdatesTitle: String
    val settingsAutoCheckUpdatesDesc: String
    val settingsCheckUpdatesNow: String
    val updateChecking: String
    val updateUpToDate: String
    fun updateAvailableTitle(version: String): String
    fun updateAvailableBanner(version: String): String
    val updateDownloadAndInstall: String
    fun updateDownloadingProgress(percent: Int): String
    val updateInstallNow: String
    val updateOpenReleasePage: String
    val updateLater: String
    val updateChangelogTitle: String
    fun updateErrorMessage(detail: String): String
    val updateUnknownSourcesPermissionPrompt: String

    val settingsExportDiagnosticsTitle: String
    val settingsExportDiagnosticsDesc: String
    val settingsExportDiagnosticsAction: String
    fun diagnosticsExportedToast(path: String): String
    val diagnosticsExportFailedToast: String
    val crashDialogTitle: String
    fun crashDialogBody(exceptionType: String): String
    val crashDialogExport: String
    val crashDialogDismiss: String

    // =========================================================================
    // 13. Subtitle Encoding, Xtream EPG, P2P Torrents, Addon Ordering, Sync & Exit
    // =========================================================================
    val settingsSubEncodingTitle: String
    val settingsSubEncodingDesc: String
    val settingsSubEncodingAuto: String
    val settingsSubEncodingUtf8: String
    val settingsSubEncodingCp1250: String
    val settingsSubEncodingIso2: String
    fun playerSubEncodingTitle(label: String): String
    val playerSubEncodingDesc: String

    val liveTvXtreamEpgOverrideTitle: String
    val liveTvXtreamEpgOverrideHint: String

    val settingsSectionP2p: String
    val settingsP2pModeTitle: String
    val settingsP2pModeDesc: String
    val settingsP2pModeEmbedded: String
    val settingsP2pModeTorrServer: String
    val settingsP2pModeExternal: String
    val settingsP2pModeOff: String
    val settingsTorrServerUrlTitle: String
    val settingsTorrServerUrlDesc: String
    val settingsTorrServerUrlEmpty: String
    val p2pConnectingStatus: String
    val p2pFetchingMetadataStatus: String
    fun p2pBufferingHud(percent: Int, peers: Int, speedLabel: String): String
    val p2pDisabledError: String
    val p2pTorrServerNotConfiguredError: String
    val p2pEmbeddedUnavailableError: String
    val streamSortAddonOrder: String

    val addonMoveUp: String
    val addonMoveDown: String
    val addonInstallFromFileTitle: String
    val addonInstallFromFileDesc: String
    val addonInstallFromUrlDesc: String
    val addonFilePickerTitle: String
    val addonFilePickerEmpty: String
    val addonFilePickerManualPath: String
    val addonSectionStatusOrder: String
    val addonSectionCredentials: String
    val addonSectionManage: String
    val addonUninstallConfirmTitle: String
    fun addonUninstallConfirmBody(name: String): String
    fun addonOrderRank(rank: Int, total: Int): String
    val addonSaveCredentials: String
    val addonCredentialsSavedToast: String

    val settingsCatAppearanceScreensaver: String
    val settingsAdvancedToggleShow: String
    val settingsAdvancedToggleHide: String

    val syncOnboardStartTitle: String
    val syncOnboardStartDesc: String
    val syncOnboardJoinTitle: String
    val syncOnboardJoinDesc: String
    val syncAddDeviceBtn: String
    val syncAddDeviceModalTitle: String
    val syncAddDeviceModalHint: String
    val syncRemoveDeviceAction: String
    val syncRemoveDeviceConfirmTitle: String
    fun syncRemoveDeviceConfirmBody(name: String): String
    val syncNoOtherDevicesHint: String
    val syncQrInvalidCodeToast: String
    val syncQrTapToFocusHint: String

    val drawerExitApp: String

    // =========================================================================
    // 14. Restructured Settings Groups, Categories & Category Descriptions
    // =========================================================================
    val settingsGroupContent: String
    val settingsGroupPlayback: String
    val settingsGroupData: String
    val settingsGroupSystem: String

    val settingsCatLocalFolders: String
    val settingsCatStreamsP2p: String
    val settingsCatPlayback: String
    val settingsCatAudioLang: String
    val settingsCatDecoderNet: String
    val settingsCatOffline: String
    val settingsCatBackupsStorage: String
    val settingsCatProfilesAppearance: String
    val settingsCatScreensaver: String
    val settingsCatSystemMaintenance: String

    val settingsDescAddons: String
    val settingsDescLocalFolders: String
    val settingsDescStreamsP2p: String
    val settingsDescPlayback: String
    val settingsDescAudioLang: String
    val settingsDescSubtitles: String
    val settingsDescDecoderNet: String
    val settingsDescSync: String
    val settingsDescOffline: String
    val settingsDescBackupsStorage: String
    val settingsDescProfilesAppearance: String
    val settingsDescScreensaver: String
    val settingsDescSystemMaintenance: String
    fun settingsSummaryLocalFolders(count: Int): String

    // =========================================================================
    // 15. Sync Modal Compact Actions & Desktop GPU / MPV Advanced Settings
    // =========================================================================
    val syncRegenerateCodeShort: String
    val settingsDesktopHwDetectedLabel: String
    val settingsDesktopActiveConfigLabel: String
    val settingsDesktopAdvancedGpuShow: String
    val settingsDesktopAdvancedGpuHide: String
    val settingsDesktopAdvancedGpuDesc: String
    val settingsDesktopVideoOutputTitle: String
    val settingsDesktopVoAuto: String
    val settingsDesktopVoGpu: String
    val settingsDesktopVoGpuNext: String
    val settingsDesktopVoSw: String
    val settingsDesktopGpuApiTitle: String
    val settingsDesktopGpuApiAuto: String
    val settingsDesktopGpuApiVulkan: String
    val settingsDesktopGpuApiOpenGl: String
    val settingsDesktopGpuApiD3d11: String
    val settingsDesktopHwdecAuto: String
    val settingsDesktopHwdecVaapi: String
    val settingsDesktopHwdecNvdec: String
    val settingsDesktopHwdecD3d11va: String
    val settingsDesktopHwdecVulkan: String
    val settingsDesktopHwdecCopyback: String
    val settingsDesktopHwdecCpuOnly: String
    val settingsDesktopGpuProfileTitle: String
    val settingsDesktopGpuProfileAuto: String
    val settingsDesktopGpuProfileFast: String
    val settingsDesktopGpuProfileDefault: String
    val settingsDesktopGpuProfileHq: String
    val settingsDesktopHdrToneTitle: String
    val settingsDesktopHdrToneAuto: String
    val settingsDesktopHdrToneHable: String
    val settingsDesktopHdrToneBt2390: String
    val settingsDesktopHdrToneSpline: String
    val settingsDesktopHdrToneReinhard: String
    val settingsDesktopHdrToneClip: String
    val settingsDesktopFastSeekTitle: String
    val settingsDesktopFastSeekDesc: String
    val settingsDesktopSwRenderResTitle: String
    val settingsDescDecoderNetDesktop: String
}
