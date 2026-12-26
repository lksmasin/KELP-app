package page.kelp.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import page.kelp.core.i18n.KelpStrings
import page.kelp.core.i18n.kelpStrings
import page.kelp.core.model.EpgProgram
import page.kelp.core.model.LiveChannel
import page.kelp.core.model.LiveTvSource
import page.kelp.core.model.LiveTvSourceDiagnostics
import page.kelp.core.model.LiveTvSourceSyncState
import page.kelp.core.model.LiveTvSourceType
import page.kelp.core.platform.formatEpochClockHm
import page.kelp.core.platform.formatEpochDayShort
import page.kelp.core.platform.localMidnightEpochSeconds
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpAsyncImage
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import page.kelp.ui.LiveTvViewState
import kotlin.math.abs

private data class TvLiveTextInputSpec(
    val title: String,
    val subtitle: String,
    val initialValue: String,
    val isSecret: Boolean = false,
    val onConfirm: (String) -> Unit
)

private enum class TvChannelSheetStep {
    ACTIONS,
    EPG_MAP,
    EPG_SHIFT
}

private enum class TvSourceSheetStep {
    ACTIONS,
    EPG_SHIFT
}

private val EPG_SHIFT_PRESETS_MINUTES = listOf(-180, -120, -60, -30, 0, 30, 60, 120, 180)
private const val TIMELINE_WINDOW_SECONDS = 3L * 3600L // Crisp 3-hour 10-foot EPG window

/**
 * Redesigned 10-foot Android TV Live TV & EPG Screen.
 *
 * Features:
 * - Monochrome OLED design (`#000000` background, `#FFFFFF` / `#000000` focus inversion).
 * - Smart group bar (`Oblíbené`, `Naposledy`, `Všechny kanály`, non-hidden M3U/Xtream groups)
 *   + integrated search, Guide / 2D Timeline Grid toggle, Sources manager, and Refresh.
 * - View 1 (Default): 2-column Channel Guide with real channel logos, live ticking progress bars,
 *   day picker (`Včera / Dnes / Zítra / ...`), auto-scroll to running program, exact channel-index
 *   focus restoration on DPAD_LEFT, program detail dialog, and long-press OK channel options.
 * - View 2: 2D EPG Timeline Grid with top focused-program detail strip, 30-min ruler, crisp white
 *   "Now" marker, time-anchored UP/DOWN channel stepping, and smooth horizontal window panning.
 * - Sources Manager: per-source diagnostics, edit existing source, enable/disable, EPG shift,
 *   Xtream `TS / HLS` output format, custom User-Agent, and confirmed deletion.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun TvLiveTvScreen(
    controller: KelpAppController
) {
    val s = kelpStrings()
    val liveTvState by controller.liveTvState.collectAsState()
    val nowSec by controller.nowEpochSeconds.collectAsState()
    val scope = rememberCoroutineScope()

    val sources = liveTvState.sources
    val selectedGroup = liveTvState.selectedGroup
    val isLoading = liveTvState.isLoading
    val isTimelineMode = liveTvState.isTimelineMode
    val searchQuery = liveTvState.searchQuery

    val fallbackTopTabRequester = remember { FocusRequester() }
    val fallbackEntryRequester = remember { FocusRequester() }
    val topBarActiveTabFocusRequester = LocalTvActiveTabFocusRequester.current ?: fallbackTopTabRequester
    val contentEntryFocusRequester = LocalTvContentEntryFocusRequester.current ?: fallbackEntryRequester

    // Sub-screen & dialog states
    var showSourcesManager by remember { mutableStateOf(false) }
    var editingSource by remember { mutableStateOf<LiveTvSource?>(null) }
    var activeAddMode by remember { mutableStateOf<LiveTvSourceType?>(null) }
    var pendingTextInput by remember { mutableStateOf<TvLiveTextInputSpec?>(null) }
    var selectedProgramDetail by remember { mutableStateOf<Pair<LiveChannel, EpgProgram>?>(null) }
    var channelOptionsTarget by remember { mutableStateOf<LiveChannel?>(null) }
    var sourceOptionsTarget by remember { mutableStateOf<LiveTvSource?>(null) }
    var sourceDeleteConfirmTarget by remember { mutableStateOf<LiveTvSource?>(null) }

    // Draft fields for Add/Edit source form
    var draftName by remember { mutableStateOf("") }
    var draftUrl by remember { mutableStateOf("") }
    var draftUsername by remember { mutableStateOf("") }
    var draftPassword by remember { mutableStateOf("") }
    var draftEpgUrl by remember { mutableStateOf("") }
    var draftUserAgent by remember { mutableStateOf("") }
    var draftShiftMinutes by remember { mutableIntStateOf(0) }
    var draftXtreamFormat by remember { mutableStateOf("ts") }

    fun openAddForm(mode: LiveTvSourceType) {
        editingSource = null
        activeAddMode = mode
        draftShiftMinutes = 0
        draftUserAgent = ""
        draftXtreamFormat = "ts"
        when (mode) {
            LiveTvSourceType.M3U -> {
                draftName = "M3U Playlist"
                draftUrl = ""
                draftEpgUrl = ""
            }
            LiveTvSourceType.XTREAM -> {
                draftName = "Xtream TV"
                draftUrl = ""
                draftUsername = ""
                draftPassword = ""
            }
            LiveTvSourceType.EPG -> {
                draftName = "XMLTV EPG"
                draftUrl = ""
            }
        }
    }

    fun openEditForm(src: LiveTvSource) {
        editingSource = src
        activeAddMode = src.type
        draftName = src.name
        draftUrl = src.url
        draftUsername = src.username.orEmpty()
        draftPassword = src.password.orEmpty()
        draftEpgUrl = src.epgUrlOverride.orEmpty()
        draftUserAgent = src.userAgent.orEmpty()
        draftShiftMinutes = src.epgShiftMinutes
        draftXtreamFormat = src.xtreamOutputFormat
    }

    LaunchedEffect(Unit) {
        controller.refreshLiveClockNow()
    }

    // Compute smart groups (Favorites, Recent, All, non-hidden provider groups)
    val prefs = liveTvState.channelPreferences
    val hiddenChannelsCount = remember(liveTvState.channels, prefs) {
        liveTvState.channels.count { prefs[it.preferenceKey]?.isHidden == true }
    }
    val hasFavorites = remember(liveTvState.channels, prefs) {
        liveTvState.channels.any { prefs[it.preferenceKey]?.isFavorite == true && prefs[it.preferenceKey]?.isHidden != true }
    }
    val hasRecent = remember(liveTvState.channels, prefs) {
        liveTvState.channels.any { (prefs[it.preferenceKey]?.lastWatchedAtMs ?: 0L) > 0L && prefs[it.preferenceKey]?.isHidden != true }
    }
    val groups = remember(liveTvState.channels, liveTvState.hiddenGroups, hasFavorites, hasRecent) {
        buildList {
            if (hasFavorites) add(LiveTvViewState.FAVORITES_GROUP)
            if (hasRecent) add(LiveTvViewState.RECENT_GROUP)
            add(LiveTvViewState.ALL_CHANNELS_GROUP)
            addAll(
                liveTvState.channels
                    .mapNotNull { it.group?.takeIf { g -> g.isNotBlank() && g !in liveTvState.hiddenGroups } }
                    .distinct()
            )
        }
    }

    val visibleChannels = remember(
        liveTvState.channels,
        liveTvState.selectedGroup,
        liveTvState.searchQuery,
        liveTvState.channelPreferences,
        liveTvState.hiddenGroups,
        liveTvState.epgByChannel,
        nowSec / 60L
    ) {
        controller.getVisibleLiveChannels(liveTvState)
    }

    // Channel focus / selection state
    var activeChannelIndex by remember { mutableIntStateOf(0) }
    var isRightPaneFocused by remember { mutableStateOf(false) }
    var selectedDayOffset by remember { mutableIntStateOf(0) }
    var timelineAnchorSec by remember { mutableLongStateOf(nowSec) }

    LaunchedEffect(visibleChannels.size, selectedGroup, searchQuery) {
        if (activeChannelIndex >= visibleChannels.size) {
            activeChannelIndex = 0
        }
    }

    val activeChannel = visibleChannels.getOrNull(activeChannelIndex) ?: visibleChannels.firstOrNull()
    LaunchedEffect(activeChannel?.id) {
        if (activeChannel != null) {
            controller.fetchXtreamShortEpgIfMissing(activeChannel)
        }
    }

    // Back handler hierarchy
    BackHandler(enabled = pendingTextInput != null) {
        pendingTextInput = null
    }
    BackHandler(enabled = pendingTextInput == null && activeAddMode != null) {
        activeAddMode = null
        editingSource = null
    }
    BackHandler(enabled = pendingTextInput == null && activeAddMode == null && showSourcesManager) {
        showSourcesManager = false
    }

    // Sources Manager sub-screen (clean full-pane focus-trapped flow)
    if (showSourcesManager) {
        TvLiveSourcesManagerPane(
            s = s,
            sources = sources,
            diagnostics = liveTvState.sourceDiagnostics,
            channelsCount = liveTvState.channels.size,
            hiddenChannelsCount = hiddenChannelsCount,
            isLoading = isLoading,
            loadingStatus = liveTvState.loadingStatusText,
            errorMessage = liveTvState.errorMessage,
            activeAddMode = activeAddMode,
            editingSource = editingSource,
            draftName = draftName,
            draftUrl = draftUrl,
            draftUsername = draftUsername,
            draftPassword = draftPassword,
            draftEpgUrl = draftEpgUrl,
            draftUserAgent = draftUserAgent,
            draftShiftMinutes = draftShiftMinutes,
            draftXtreamFormat = draftXtreamFormat,
            topBarActiveTabFocusRequester = topBarActiveTabFocusRequester,
            contentEntryFocusRequester = contentEntryFocusRequester,
            onRequestTextInput = { pendingTextInput = it },
            onUpdateDraftName = { draftName = it },
            onUpdateDraftUrl = { draftUrl = it },
            onUpdateDraftUsername = { draftUsername = it },
            onUpdateDraftPassword = { draftPassword = it },
            onUpdateDraftEpgUrl = { draftEpgUrl = it },
            onUpdateDraftUserAgent = { draftUserAgent = it },
            onCycleShift = {
                val idx = EPG_SHIFT_PRESETS_MINUTES.indexOf(draftShiftMinutes)
                draftShiftMinutes = EPG_SHIFT_PRESETS_MINUTES[(idx + 1) % EPG_SHIFT_PRESETS_MINUTES.size]
            },
            onToggleXtreamFormat = {
                draftXtreamFormat = if (draftXtreamFormat.equals("m3u8", ignoreCase = true)) "ts" else "m3u8"
            },
            onOpenAddForm = ::openAddForm,
            onOpenSourceOptions = { sourceOptionsTarget = it },
            onSaveSource = {
                val editing = editingSource
                when (activeAddMode) {
                    LiveTvSourceType.M3U -> if (draftUrl.isNotBlank()) {
                        if (editing != null) {
                            controller.updateLiveTvSource(
                                editing.copy(
                                    name = draftName,
                                    url = draftUrl,
                                    isLocal = !draftUrl.startsWith("http", ignoreCase = true),
                                    epgUrlOverride = draftEpgUrl.takeIf { it.isNotBlank() },
                                    epgShiftMinutes = draftShiftMinutes,
                                    userAgent = draftUserAgent.takeIf { it.isNotBlank() }
                                )
                            )
                        } else {
                            controller.addLiveTvM3uSource(
                                name = draftName,
                                urlOrPath = draftUrl,
                                isLocal = !draftUrl.startsWith("http", ignoreCase = true),
                                epgUrlOverride = draftEpgUrl.takeIf { it.isNotBlank() },
                                epgShiftMinutes = draftShiftMinutes,
                                userAgent = draftUserAgent.takeIf { it.isNotBlank() }
                            )
                        }
                        activeAddMode = null
                        editingSource = null
                    }
                    LiveTvSourceType.XTREAM -> if (draftUrl.isNotBlank() && draftUsername.isNotBlank() && draftPassword.isNotBlank()) {
                        if (editing != null) {
                            controller.updateLiveTvSource(
                                editing.copy(
                                    name = draftName,
                                    url = draftUrl,
                                    username = draftUsername,
                                    password = draftPassword,
                                    xtreamOutputFormat = draftXtreamFormat,
                                    epgUrlOverride = draftEpgUrl.takeIf { it.isNotBlank() },
                                    epgShiftMinutes = draftShiftMinutes,
                                    userAgent = draftUserAgent.takeIf { it.isNotBlank() }
                                )
                            )
                        } else {
                            controller.addLiveTvXtreamSource(
                                name = draftName,
                                serverUrl = draftUrl,
                                username = draftUsername,
                                password = draftPassword,
                                outputFormat = draftXtreamFormat,
                                epgUrlOverride = draftEpgUrl.takeIf { it.isNotBlank() },
                                epgShiftMinutes = draftShiftMinutes,
                                userAgent = draftUserAgent.takeIf { it.isNotBlank() }
                            )
                        }
                        activeAddMode = null
                        editingSource = null
                    }
                    LiveTvSourceType.EPG -> if (draftUrl.isNotBlank()) {
                        if (editing != null) {
                            controller.updateLiveTvSource(
                                editing.copy(
                                    name = draftName,
                                    url = draftUrl,
                                    epgShiftMinutes = draftShiftMinutes,
                                    userAgent = draftUserAgent.takeIf { it.isNotBlank() }
                                )
                            )
                        } else {
                            controller.addLiveTvEpgSource(
                                name = draftName,
                                epgUrl = draftUrl,
                                epgShiftMinutes = draftShiftMinutes,
                                userAgent = draftUserAgent.takeIf { it.isNotBlank() }
                            )
                        }
                        activeAddMode = null
                        editingSource = null
                    }
                    null -> {}
                }
            },
            onCancelForm = {
                activeAddMode = null
                editingSource = null
            },
            onRefreshAll = { controller.refreshAllLiveTvSources(force = true) },
            onUnhideAllChannels = {
                liveTvState.channels.forEach { ch ->
                    if (prefs[ch.preferenceKey]?.isHidden == true) {
                        controller.setLiveChannelHidden(ch, false)
                    }
                }
            },
            onBackToGuide = {
                activeAddMode = null
                editingSource = null
                showSourcesManager = false
            }
        )
    } else {
        // Main Live TV Guide / Timeline Screen
        val activeChannelRowRequesters = remember { mutableStateMapOf<Int, FocusRequester>() }
        val timelineEntryRequester = remember { FocusRequester() }
        val rightPlayButtonRequester = remember { FocusRequester() }
        val channelListState = rememberLazyListState()
        val epgListState = rememberLazyListState()
        val emptyAddM3uRequester = remember { FocusRequester() }
        val emptyAddXtreamRequester = remember { FocusRequester() }
        val emptyAddEpgRequester = remember { FocusRequester() }
        val clearSearchRequester = remember { FocusRequester() }

        // Top control row requesters: Groups + Search + ViewToggle + Sources + Refresh
        val topRowItemsCount = groups.size + 4
        val topRowRequesters = remember(topRowItemsCount) { List(topRowItemsCount) { FocusRequester() } }
        val topRowListState = rememberLazyListState()

        fun focusActiveViewEntry() {
            when {
                liveTvState.channels.isEmpty() -> runCatching { emptyAddM3uRequester.requestFocus() }
                visibleChannels.isEmpty() -> runCatching { clearSearchRequester.requestFocus() }
                isTimelineMode -> runCatching { timelineEntryRequester.requestFocus() }
                else -> {
                    val idx = activeChannelIndex.coerceIn(0, visibleChannels.lastIndex)
                    val targetReq = activeChannelRowRequesters[idx] ?: activeChannelRowRequesters[0]
                    if (targetReq != null) {
                        runCatching { targetReq.requestFocus() }
                    } else {
                        scope.launch {
                            channelListState.scrollToItem(idx)
                            withFrameNanos { }
                            runCatching { activeChannelRowRequesters[idx]?.requestFocus() }
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(TvPalette.Background)
                .padding(start = 52.dp, end = 52.dp, top = 6.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top Bar: View Mode Toggle + Search + Sources + Refresh FIRST (matching Mobile), then Group pills
            LazyRow(
                state = topRowListState,
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 0: Guide / 2D Timeline toggle (pinned at start so users don't scroll past dozens of groups)
                item(key = "tv_action_view_toggle") {
                    val idx = 0
                    TvLivePill(
                        label = if (isTimelineMode) s.liveTvViewGuide else s.liveTvViewTimeline,
                        icon = if (isTimelineMode) KelpIconType.TIMELINE_LIST else KelpIconType.EPG_GRID,
                        selected = isTimelineMode,
                        onClick = {
                            if (!isTimelineMode) timelineAnchorSec = nowSec
                            controller.toggleLiveTvTimelineMode()
                        },
                        modifier = Modifier
                            .focusRequester(contentEntryFocusRequester)
                            .focusRequester(topRowRequesters[idx])
                            .focusProperties { up = topBarActiveTabFocusRequester }
                            .onPreviewKeyEvent { ev ->
                                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                            runCatching { topBarActiveTabFocusRequester.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            focusActiveViewEntry()
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_LEFT -> true
                                        else -> false
                                    }
                                } else false
                            }
                    )
                }

                // 1: Search button
                item(key = "tv_action_search") {
                    val idx = 1
                    val searchLabel = if (searchQuery.isNotBlank()) "„$searchQuery“" else s.navSearch
                    TvLivePill(
                        label = searchLabel,
                        icon = KelpIconType.SEARCH,
                        selected = searchQuery.isNotBlank(),
                        onClick = {
                            pendingTextInput = TvLiveTextInputSpec(
                                title = s.navSearch,
                                subtitle = s.liveTvSearchPlaceholder,
                                initialValue = searchQuery,
                                onConfirm = { controller.setLiveTvSearchQuery(it) }
                            )
                        },
                        modifier = Modifier
                            .focusRequester(topRowRequesters[idx])
                            .focusProperties { up = topBarActiveTabFocusRequester }
                            .onPreviewKeyEvent { ev ->
                                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                            runCatching { topBarActiveTabFocusRequester.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            focusActiveViewEntry()
                                            true
                                        }
                                        else -> false
                                    }
                                } else false
                            }
                    )
                }

                // 2: Sources button
                item(key = "tv_action_sources") {
                    val idx = 2
                    TvLivePill(
                        label = s.liveTvSourcesButton(sources.size),
                        icon = KelpIconType.SLIDERS,
                        selected = false,
                        onClick = { showSourcesManager = true },
                        modifier = Modifier
                            .focusRequester(topRowRequesters[idx])
                            .focusProperties { up = topBarActiveTabFocusRequester }
                            .onPreviewKeyEvent { ev ->
                                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                            runCatching { topBarActiveTabFocusRequester.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            focusActiveViewEntry()
                                            true
                                        }
                                        else -> false
                                    }
                                } else false
                            }
                    )
                }

                // 3: Refresh button
                item(key = "tv_action_refresh") {
                    val idx = 3
                    TvLivePill(
                        label = if (isLoading) (liveTvState.loadingStatusText ?: s.commonLoadingEllipsis) else s.commonRefresh,
                        icon = KelpIconType.REFRESH,
                        selected = false,
                        onClick = { controller.refreshAllLiveTvSources(force = true) },
                        modifier = Modifier
                            .focusRequester(topRowRequesters[idx])
                            .focusProperties { up = topBarActiveTabFocusRequester }
                            .onPreviewKeyEvent { ev ->
                                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                            runCatching { topBarActiveTabFocusRequester.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            focusActiveViewEntry()
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> groups.isEmpty()
                                        else -> false
                                    }
                                } else false
                            }
                    )
                }

                // 4+: Playlist category / group pills
                itemsIndexed(groups, key = { _, g -> "tv_grp_$g" }) { groupIdx, group ->
                    val idx = 4 + groupIdx
                    val label = when (group) {
                        LiveTvViewState.FAVORITES_GROUP -> s.liveTvFavoritesGroup
                        LiveTvViewState.RECENT_GROUP -> s.liveTvRecentGroup
                        LiveTvViewState.ALL_CHANNELS_GROUP -> s.liveTvAllChannels
                        else -> group
                    }
                    val icon = when (group) {
                        LiveTvViewState.FAVORITES_GROUP -> KelpIconType.STAR
                        LiveTvViewState.RECENT_GROUP -> KelpIconType.CLOCK
                        else -> null
                    }
                    TvLivePill(
                        label = label,
                        icon = icon,
                        selected = selectedGroup == group,
                        onClick = {
                            controller.selectLiveTvGroup(group)
                            activeChannelIndex = 0
                        },
                        modifier = Modifier
                            .focusRequester(topRowRequesters[idx])
                            .focusProperties { up = topBarActiveTabFocusRequester }
                            .onPreviewKeyEvent { ev ->
                                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                            runCatching { topBarActiveTabFocusRequester.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                            focusActiveViewEntry()
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> groupIdx == groups.lastIndex
                                        else -> false
                                    }
                                } else false
                            }
                    )
                }
            }

            // Thin white loading progress bar when refreshing in background
            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(Color.White.copy(alpha = 0.22f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(0.38f)
                            .background(Color.White)
                    )
                }
            }

            // Body Content
            when {
                liveTvState.channels.isEmpty() -> {
                    // Empty State — 3 direct add actions
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Column(
                            modifier = Modifier.width(620.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            KelpIcon(icon = KelpIconType.LIVE_TV, color = Color.White.copy(alpha = 0.72f), size = 42.dp)
                            Text(
                                text = if (isLoading) (liveTvState.loadingStatusText ?: s.liveTvLoadingChannelsAndEpg) else s.liveTvNoChannelsYet,
                                color = Color.White,
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = liveTvState.errorMessage ?: s.liveTvEmptyPrompt,
                                color = TvPalette.TextSecondary,
                                fontSize = 14.sp,
                                lineHeight = 20.sp
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TvLivePill(
                                    label = s.liveTvAddM3uShort,
                                    icon = KelpIconType.PLUS,
                                    selected = true,
                                    onClick = {
                                        showSourcesManager = true
                                        openAddForm(LiveTvSourceType.M3U)
                                    },
                                    modifier = Modifier
                                        .focusRequester(emptyAddM3uRequester)
                                        .onPreviewKeyEvent { ev ->
                                            if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                                when (ev.nativeKeyEvent.keyCode) {
                                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                                        runCatching { topRowRequesters[0].requestFocus() }
                                                        true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_DOWN -> true
                                                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                        runCatching { emptyAddXtreamRequester.requestFocus() }
                                                        true
                                                    }
                                                    else -> false
                                                }
                                            } else false
                                        }
                                )
                                TvLivePill(
                                    label = s.liveTvConnectXtreamShort,
                                    icon = KelpIconType.LINK,
                                    selected = false,
                                    onClick = {
                                        showSourcesManager = true
                                        openAddForm(LiveTvSourceType.XTREAM)
                                    },
                                    modifier = Modifier
                                        .focusRequester(emptyAddXtreamRequester)
                                        .onPreviewKeyEvent { ev ->
                                            if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                                when (ev.nativeKeyEvent.keyCode) {
                                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                                        runCatching { topRowRequesters[0].requestFocus() }
                                                        true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                        runCatching { emptyAddM3uRequester.requestFocus() }
                                                        true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                        runCatching { emptyAddEpgRequester.requestFocus() }
                                                        true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_DOWN -> true
                                                    else -> false
                                                }
                                            } else false
                                        }
                                )
                                TvLivePill(
                                    label = s.liveTvAddEpgShort,
                                    icon = KelpIconType.TIMELINE_LIST,
                                    selected = false,
                                    onClick = {
                                        showSourcesManager = true
                                        openAddForm(LiveTvSourceType.EPG)
                                    },
                                    modifier = Modifier
                                        .focusRequester(emptyAddEpgRequester)
                                        .onPreviewKeyEvent { ev ->
                                            if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                                when (ev.nativeKeyEvent.keyCode) {
                                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                                        runCatching { topRowRequesters[0].requestFocus() }
                                                        true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                        runCatching { emptyAddXtreamRequester.requestFocus() }
                                                        true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN -> true
                                                    else -> false
                                                }
                                            } else false
                                        }
                                )
                            }
                        }
                    }
                }

                visibleChannels.isEmpty() -> {
                    // Empty filtered/search state
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(
                                text = s.liveTvNoSearchMatches,
                                color = Color.White,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold
                            )
                            TvLivePill(
                                label = s.commonClear,
                                icon = KelpIconType.CLOSE,
                                selected = true,
                                onClick = {
                                    controller.setLiveTvSearchQuery("")
                                    controller.selectLiveTvGroup(LiveTvViewState.ALL_CHANNELS_GROUP)
                                },
                                modifier = Modifier
                                    .focusRequester(clearSearchRequester)
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                                            ev.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_UP
                                        ) {
                                            runCatching { topRowRequesters[0].requestFocus() }
                                            true
                                        } else false
                                    }
                            )
                        }
                    }
                }

                isTimelineMode -> {
                    // VIEW 2: 2D EPG TIMELINE GRID
                    TvEpgTimelineGridView(
                        controller = controller,
                        s = s,
                        channels = visibleChannels,
                        liveTvState = liveTvState,
                        nowSec = nowSec,
                        selectedDayOffset = selectedDayOffset,
                        anchorEpochSec = timelineAnchorSec,
                        entryFocusRequester = timelineEntryRequester,
                        topRowExitRequester = topRowRequesters[0],
                        onSelectDayOffset = { day ->
                            selectedDayOffset = day
                            timelineAnchorSec = if (day == 0) nowSec else localMidnightEpochSeconds(day) + 18L * 3600L
                        },
                        onJumpToNow = {
                            selectedDayOffset = 0
                            timelineAnchorSec = nowSec
                        },
                        onAnchorChanged = { timelineAnchorSec = it },
                        onOpenProgramDetail = { ch, prog -> selectedProgramDetail = ch to prog },
                        onPlayChannelLive = { ch -> controller.playLiveChannel(ch, channelPool = visibleChannels) },
                        onOpenChannelOptions = { ch -> channelOptionsTarget = ch },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                }

                else -> {
                    // VIEW 1 (Default): 2-COLUMN CHANNEL GUIDE + DAY-FILTERED EPG
                    val leftPaneAlpha by animateFloatAsState(
                        targetValue = if (isRightPaneFocused) 0.45f else 1f,
                        animationSpec = tween(160),
                        label = "tv_live_left_alpha"
                    )
                    val rightPaneAlpha by animateFloatAsState(
                        targetValue = if (isRightPaneFocused) 1f else 0.88f,
                        animationSpec = tween(160),
                        label = "tv_live_right_alpha"
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(28.dp)
                    ) {
                        // LEFT PANE: Channel List with real logos & live EPG progress bars
                        Column(
                            modifier = Modifier
                                .width(396.dp)
                                .fillMaxHeight()
                                .alpha(leftPaneAlpha),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            LazyColumn(
                                state = channelListState,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                contentPadding = PaddingValues(vertical = 2.dp)
                            ) {
                                itemsIndexed(
                                    items = visibleChannels,
                                    key = { idx, ch -> "tv_ch_${ch.id}_$idx" }
                                ) { idx, channel ->
                                    val rowRequester = remember(idx) {
                                        activeChannelRowRequesters.getOrPut(idx) { FocusRequester() }
                                    }
                                    val progs = remember(liveTvState.epgByChannel, liveTvState.channelPreferences, channel) {
                                        controller.resolveProgramsForChannel(channel, liveTvState)
                                    }
                                    val currentProg = remember(progs, nowSec) {
                                        progs.firstOrNull { it.isRunningAt(nowSec) }
                                    }
                                    val isFav = prefs[channel.preferenceKey]?.isFavorite == true
                                    var isFocused by remember { mutableStateOf(false) }

                                    TvLiveChannelRowCard(
                                        channel = channel,
                                        displayNumber = channel.channelNumber ?: (idx + 1),
                                        currentProgram = currentProg,
                                        nowSec = nowSec,
                                        isFavorite = isFav,
                                        isSelected = idx == activeChannelIndex,
                                        isFocused = isFocused,
                                        controller = controller,
                                        s = s,
                                        onClick = { controller.playLiveChannel(channel, channelPool = visibleChannels) },
                                        onLongClick = { channelOptionsTarget = channel },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusRequester(rowRequester)
                                            .onFocusChanged { fs ->
                                                isFocused = fs.isFocused
                                                if (fs.isFocused) {
                                                    isRightPaneFocused = false
                                                    activeChannelIndex = idx
                                                }
                                            }
                                            .onPreviewKeyEvent { ev ->
                                                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                                    when (ev.nativeKeyEvent.keyCode) {
                                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                                            if (idx == 0) {
                                                                runCatching { topRowRequesters[0].requestFocus() }
                                                                true
                                                            } else false
                                                        }
                                                        KeyEvent.KEYCODE_DPAD_DOWN -> idx == visibleChannels.lastIndex
                                                        KeyEvent.KEYCODE_DPAD_LEFT -> true
                                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                            runCatching { rightPlayButtonRequester.requestFocus() }
                                                            true
                                                        }
                                                        KeyEvent.KEYCODE_MENU,
                                                        KeyEvent.KEYCODE_INFO,
                                                        KeyEvent.KEYCODE_BOOKMARK -> {
                                                            channelOptionsTarget = channel
                                                            true
                                                        }
                                                        else -> false
                                                    }
                                                } else false
                                            }
                                    )
                                }
                            }

                            Text(
                                text = s.liveTvChannelLongPressHint,
                                color = Color.White.copy(alpha = 0.42f),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // RIGHT PANE: Channel Detail, Day Selector & Auto-scrolled EPG Timeline
                        if (activeChannel != null) {
                            val channelPrograms = remember(
                                liveTvState.epgByChannel,
                                liveTvState.channelPreferences,
                                liveTvState.sources,
                                activeChannel
                            ) {
                                controller.resolveProgramsForChannel(activeChannel, liveTvState)
                            }
                            val currentProg = remember(channelPrograms, nowSec) {
                                channelPrograms.firstOrNull { it.isRunningAt(nowSec) }
                            }
                            val isFav = prefs[activeChannel.preferenceKey]?.isFavorite == true

                            val minDayOffset = remember(activeChannel.catchupDays, channelPrograms) {
                                if (activeChannel.hasCatchup) -(activeChannel.catchupDays.coerceIn(1, 7))
                                else if (channelPrograms.any { it.startEpochSeconds < localMidnightEpochSeconds(0) }) -1
                                else 0
                            }
                            val dayOffsets = remember(minDayOffset) { (minDayOffset..3).toList() }
                            LaunchedEffect(dayOffsets) {
                                if (selectedDayOffset !in dayOffsets) selectedDayOffset = 0
                            }

                            val dayStart = localMidnightEpochSeconds(selectedDayOffset)
                            val dayEnd = dayStart + 86_400L
                            val dayPrograms = remember(channelPrograms, dayStart, dayEnd) {
                                channelPrograms.filter { it.stopEpochSeconds > dayStart && it.startEpochSeconds < dayEnd }
                            }

                            // Auto-scroll EPG list to currently airing program when viewing Today
                            LaunchedEffect(activeChannel.id, selectedDayOffset, dayPrograms.size) {
                                if (dayPrograms.isNotEmpty()) {
                                    val targetIdx = if (selectedDayOffset == 0) {
                                        dayPrograms.indexOfFirst { it.isRunningAt(nowSec) }
                                            .takeIf { it >= 0 }
                                            ?: dayPrograms.indexOfFirst { it.startEpochSeconds >= nowSec }.coerceAtLeast(0)
                                    } else 0
                                    epgListState.scrollToItem((targetIdx - 1).coerceAtLeast(0))
                                }
                            }

                            val favBtnRequester = remember { FocusRequester() }
                            val optBtnRequester = remember { FocusRequester() }
                            val dayRequesters = remember(dayOffsets.size) { List(dayOffsets.size) { FocusRequester() } }
                            val firstEpgRequester = remember { FocusRequester() }

                            fun returnFocusToActiveChannel() {
                                val targetIdx = activeChannelIndex.coerceIn(0, visibleChannels.lastIndex)
                                val req = activeChannelRowRequesters[targetIdx]
                                if (req != null) {
                                    runCatching { req.requestFocus() }
                                } else {
                                    scope.launch {
                                        channelListState.scrollToItem(targetIdx)
                                        withFrameNanos { }
                                        runCatching { activeChannelRowRequesters[targetIdx]?.requestFocus() }
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .alpha(rightPaneAlpha),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                // Channel Header
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    TvChannelLogoTile(
                                        channel = activeChannel,
                                        controller = controller,
                                        sizeDp = 52
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        val metaBits = buildList {
                                            activeChannel.channelNumber?.let { add("#$it") }
                                            activeChannel.group?.takeIf { it.isNotBlank() }?.let { add(it) }
                                            if (activeChannel.hasCatchup) {
                                                add(s.liveTvCatchupDays(activeChannel.catchupDays.coerceAtLeast(1)))
                                            }
                                        }
                                        if (metaBits.isNotEmpty()) {
                                            Text(
                                                text = metaBits.joinToString("  •  "),
                                                color = TvPalette.TextMuted,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Text(
                                            text = activeChannel.name,
                                            color = Color.White,
                                            fontSize = 28.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                // Action buttons row (3 clean monochrome buttons)
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TvLivePill(
                                        label = s.liveTvStartLive,
                                        icon = KelpIconType.PLAY,
                                        selected = true,
                                        onClick = { controller.playLiveChannel(activeChannel, channelPool = visibleChannels) },
                                        modifier = Modifier
                                            .focusRequester(rightPlayButtonRequester)
                                            .onFocusChanged { if (it.isFocused) isRightPaneFocused = true }
                                            .onPreviewKeyEvent { ev ->
                                                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                                    when (ev.nativeKeyEvent.keyCode) {
                                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                                            runCatching { topRowRequesters[0].requestFocus() }
                                                            true
                                                        }
                                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                            returnFocusToActiveChannel()
                                                            true
                                                        }
                                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                            runCatching { favBtnRequester.requestFocus() }
                                                            true
                                                        }
                                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                            val selDayIdx = dayOffsets.indexOf(selectedDayOffset).coerceAtLeast(0)
                                                            runCatching { dayRequesters.getOrNull(selDayIdx)?.requestFocus() }
                                                            true
                                                        }
                                                        else -> false
                                                    }
                                                } else false
                                            }
                                    )

                                    TvLivePill(
                                        label = if (isFav) s.liveTvFavoritesGroup else s.liveTvAddToFavorites,
                                        icon = KelpIconType.STAR,
                                        selected = isFav,
                                        onClick = { controller.toggleLiveChannelFavorite(activeChannel) },
                                        modifier = Modifier
                                            .focusRequester(favBtnRequester)
                                            .onFocusChanged { if (it.isFocused) isRightPaneFocused = true }
                                            .onPreviewKeyEvent { ev ->
                                                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                                    when (ev.nativeKeyEvent.keyCode) {
                                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                                            runCatching { topRowRequesters[0].requestFocus() }
                                                            true
                                                        }
                                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                            runCatching { rightPlayButtonRequester.requestFocus() }
                                                            true
                                                        }
                                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                            runCatching { optBtnRequester.requestFocus() }
                                                            true
                                                        }
                                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                            val selDayIdx = dayOffsets.indexOf(selectedDayOffset).coerceAtLeast(0)
                                                            runCatching { dayRequesters.getOrNull(selDayIdx)?.requestFocus() }
                                                            true
                                                        }
                                                        else -> false
                                                    }
                                                } else false
                                            }
                                    )

                                    TvLivePill(
                                        label = s.commonMore,
                                        icon = KelpIconType.MORE_VERT,
                                        selected = false,
                                        onClick = { channelOptionsTarget = activeChannel },
                                        modifier = Modifier
                                            .focusRequester(optBtnRequester)
                                            .onFocusChanged { if (it.isFocused) isRightPaneFocused = true }
                                            .onPreviewKeyEvent { ev ->
                                                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                                    when (ev.nativeKeyEvent.keyCode) {
                                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                                            runCatching { topRowRequesters[0].requestFocus() }
                                                            true
                                                        }
                                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                            runCatching { favBtnRequester.requestFocus() }
                                                            true
                                                        }
                                                        KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                            val selDayIdx = dayOffsets.indexOf(selectedDayOffset).coerceAtLeast(0)
                                                            runCatching { dayRequesters.getOrNull(selDayIdx)?.requestFocus() }
                                                            true
                                                        }
                                                        else -> false
                                                    }
                                                } else false
                                            }
                                    )
                                }

                                // Currently airing summary
                                if (currentProg != null) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color.White.copy(alpha = 0.05f))
                                            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(Color.White)
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Text(s.liveTvLiveBadge, color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                            }
                                            Text(
                                                text = "${formatEpochClockHm(currentProg.startEpochSeconds)}–${formatEpochClockHm(currentProg.stopEpochSeconds)}",
                                                color = TvPalette.TextSecondary,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            currentProg.category?.let { cat ->
                                                Text(
                                                    text = "  •  $cat",
                                                    color = TvPalette.TextMuted,
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            currentProg.episodeNum?.let { ep ->
                                                Text(
                                                    text = "  •  $ep",
                                                    color = TvPalette.TextMuted,
                                                    fontSize = 12.sp
                                                )
                                            }
                                        }
                                        Text(
                                            text = currentProg.title,
                                            color = Color.White,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (!currentProg.description.isNullOrBlank()) {
                                            Text(
                                                text = currentProg.description!!,
                                                color = TvPalette.TextSecondary,
                                                fontSize = 12.sp,
                                                lineHeight = 17.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        val frac = currentProg.progressAt(nowSec).toFloat().coerceIn(0f, 1f)
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(3.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(Color.White.copy(alpha = 0.16f))
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxHeight()
                                                    .fillMaxWidth(frac)
                                                    .background(Color.White)
                                            )
                                        }
                                    }
                                }

                                // Day Selector Pills
                                LazyRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    itemsIndexed(dayOffsets, key = { _, d -> "tv_day_$d" }) { dIdx, offset ->
                                        val dayLabel = formatDayOffsetLabel(offset, s)
                                        TvLivePill(
                                            label = dayLabel,
                                            selected = selectedDayOffset == offset,
                                            compact = true,
                                            onClick = { selectedDayOffset = offset },
                                            modifier = Modifier
                                                .focusRequester(dayRequesters[dIdx])
                                                .onFocusChanged { if (it.isFocused) isRightPaneFocused = true }
                                                .onPreviewKeyEvent { ev ->
                                                    if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                                        when (ev.nativeKeyEvent.keyCode) {
                                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                                runCatching { rightPlayButtonRequester.requestFocus() }
                                                                true
                                                            }
                                                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                                if (dIdx == 0) {
                                                                    returnFocusToActiveChannel()
                                                                    true
                                                                } else false
                                                            }
                                                            KeyEvent.KEYCODE_DPAD_RIGHT -> dIdx == dayOffsets.lastIndex
                                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                                if (dayPrograms.isNotEmpty()) {
                                                                    runCatching { firstEpgRequester.requestFocus() }
                                                                }
                                                                true
                                                            }
                                                            else -> false
                                                        }
                                                    } else false
                                                }
                                        )
                                    }
                                }

                                // EPG Schedule List for selected day
                                if (dayPrograms.isEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Text(
                                            text = if (liveTvState.epgByChannel.isEmpty()) s.liveTvNoEpgLoaded else s.liveTvNoEpgForChannel,
                                            color = TvPalette.TextMuted,
                                            fontSize = 14.sp
                                        )
                                    }
                                } else {
                                    LazyColumn(
                                        state = epgListState,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(5.dp),
                                        contentPadding = PaddingValues(bottom = 12.dp)
                                    ) {
                                        itemsIndexed(
                                            items = dayPrograms,
                                            key = { idx, p -> "tv_epg_${activeChannel.id}_${p.startEpochSeconds}_$idx" }
                                        ) { pIdx, prog ->
                                            val isRunning = prog.isRunningAt(nowSec)
                                            val isPast = prog.stopEpochSeconds <= nowSec
                                            val canArchive = isPast && activeChannel.hasCatchup
                                            var isFocused by remember { mutableStateOf(false) }

                                            Surface(
                                                onClick = { selectedProgramDetail = activeChannel to prog },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .then(if (pIdx == 0) Modifier.focusRequester(firstEpgRequester) else Modifier)
                                                    .onFocusChanged { fs ->
                                                        isFocused = fs.isFocused
                                                        if (fs.isFocused) isRightPaneFocused = true
                                                    }
                                                    .onPreviewKeyEvent { ev ->
                                                        if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                                            when (ev.nativeKeyEvent.keyCode) {
                                                                KeyEvent.KEYCODE_DPAD_UP -> {
                                                                    if (pIdx == 0) {
                                                                        val selDayIdx = dayOffsets.indexOf(selectedDayOffset).coerceAtLeast(0)
                                                                        runCatching { dayRequesters.getOrNull(selDayIdx)?.requestFocus() }
                                                                        true
                                                                    } else false
                                                                }
                                                                KeyEvent.KEYCODE_DPAD_DOWN -> pIdx == dayPrograms.lastIndex
                                                                KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                                    returnFocusToActiveChannel()
                                                                    true
                                                                }
                                                                KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                                                else -> false
                                                            }
                                                        } else false
                                                    },
                                                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                                                colors = ClickableSurfaceDefaults.colors(
                                                    containerColor = if (isRunning) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.04f),
                                                    focusedContainerColor = Color.White,
                                                    contentColor = Color.White,
                                                    focusedContentColor = Color.Black
                                                ),
                                                border = ClickableSurfaceDefaults.border(
                                                    border = if (isRunning) Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.28f))) else Border.None,
                                                    focusedBorder = Border.None
                                                ),
                                                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f)
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                                ) {
                                                    Text(
                                                        text = "${formatEpochClockHm(prog.startEpochSeconds)}–${formatEpochClockHm(prog.stopEpochSeconds)}",
                                                        color = if (isFocused) Color.Black else if (isRunning) Color.White else TvPalette.TextSecondary,
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        modifier = Modifier.width(84.dp)
                                                    )
                                                    Column(
                                                        modifier = Modifier.weight(1f),
                                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                                    ) {
                                                        Text(
                                                            text = prog.title,
                                                            color = if (isFocused) Color.Black else if (isPast && !canArchive) Color.White.copy(alpha = 0.56f) else Color.White,
                                                            fontSize = 14.sp,
                                                            fontWeight = if (isRunning || isFocused) FontWeight.Bold else FontWeight.Medium,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        val sub = listOfNotNull(
                                                            prog.subtitle?.takeIf { it.isNotBlank() },
                                                            prog.category?.takeIf { it.isNotBlank() },
                                                            prog.episodeNum?.takeIf { it.isNotBlank() }
                                                        ).joinToString("  •  ")
                                                        if (sub.isNotBlank()) {
                                                            Text(
                                                                text = sub,
                                                                color = if (isFocused) Color.Black.copy(alpha = 0.72f) else TvPalette.TextMuted,
                                                                fontSize = 11.sp,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                    }
                                                    val badgeText = when {
                                                        isRunning -> s.liveTvLiveBadge
                                                        canArchive -> s.liveTvArchiveBadge
                                                        else -> null
                                                    }
                                                    if (badgeText != null) {
                                                        Box(
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(4.dp))
                                                                .background(
                                                                    if (isFocused) Color.Black
                                                                    else if (isRunning) Color.White
                                                                    else Color.White.copy(alpha = 0.14f)
                                                                )
                                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                                        ) {
                                                            Text(
                                                                text = badgeText,
                                                                color = if (isFocused) Color.White else if (isRunning) Color.Black else Color.White,
                                                                fontSize = 10.sp,
                                                                fontWeight = FontWeight.Bold
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // =========================================================================
    // ISOLATED OS DIALOGS (100% D-pad focus trapped)
    // =========================================================================

    // 1. Program Detail Dialog
    selectedProgramDetail?.let { (channel, program) ->
        TvEpgProgramDetailDialog(
            s = s,
            channel = channel,
            program = program,
            nowSec = nowSec,
            onPlayLive = {
                selectedProgramDetail = null
                controller.playLiveChannel(channel, channelPool = visibleChannels)
            },
            onPlayArchive = {
                selectedProgramDetail = null
                controller.playLiveChannel(channel, catchupProgram = program, channelPool = visibleChannels)
            },
            onDismiss = { selectedProgramDetail = null }
        )
    }

    // 2. Channel Options Side Sheet (Favorite, EPG Mapping, Time Shift, Hide)
    channelOptionsTarget?.let { channel ->
        TvLiveChannelOptionsSheet(
            s = s,
            channel = channel,
            liveTvState = liveTvState,
            onPlayLive = {
                channelOptionsTarget = null
                controller.playLiveChannel(channel, channelPool = visibleChannels)
            },
            onToggleFavorite = {
                controller.toggleLiveChannelFavorite(channel)
            },
            onAssignEpgChannel = { epgId ->
                controller.setLiveChannelEpgOverride(channel, epgId)
            },
            onSetShiftMinutes = { mins ->
                controller.setLiveChannelEpgShift(channel, mins)
            },
            onHideChannel = {
                channelOptionsTarget = null
                controller.setLiveChannelHidden(channel, true)
            },
            onDismiss = { channelOptionsTarget = null }
        )
    }

    // 3. Existing Source Options Side Sheet (Edit, Refresh, Toggle Enabled, Shift, Delete)
    sourceOptionsTarget?.let { src ->
        var step by remember(src.id) { mutableStateOf(TvSourceSheetStep.ACTIONS) }
        if (step == TvSourceSheetStep.ACTIONS) {
            val actions = listOf(
                TvSheetAction(
                    id = "src_refresh",
                    title = s.commonRefresh,
                    icon = KelpIconType.REFRESH
                ) {
                    sourceOptionsTarget = null
                    controller.refreshAllLiveTvSources(force = true)
                },
                TvSheetAction(
                    id = "src_edit",
                    title = s.liveTvEditSourceTitle,
                    subtitle = src.url,
                    icon = KelpIconType.EDIT
                ) {
                    sourceOptionsTarget = null
                    openEditForm(src)
                },
                TvSheetAction(
                    id = "src_toggle",
                    title = s.liveTvSourceEnabledTitle,
                    trailing = if (src.enabled) s.commonEnabled else s.commonDisabled,
                    selected = src.enabled,
                    icon = KelpIconType.CHECK
                ) {
                    controller.toggleLiveTvSourceEnabled(src.id)
                    sourceOptionsTarget = null
                },
                TvSheetAction(
                    id = "src_shift",
                    title = s.liveTvEpgShiftTitle,
                    trailing = s.liveTvEpgShiftValue(src.epgShiftMinutes),
                    icon = KelpIconType.CLOCK
                ) {
                    step = TvSourceSheetStep.EPG_SHIFT
                },
                TvSheetAction(
                    id = "src_delete",
                    title = s.liveTvRemoveSource,
                    icon = KelpIconType.TRASH
                ) {
                    sourceOptionsTarget = null
                    sourceDeleteConfirmTarget = src
                }
            )
            TvTrappedSideSheetDialog(
                title = src.name,
                subtitle = "${src.type.name}  •  ${src.url}",
                actions = actions,
                onDismiss = { sourceOptionsTarget = null }
            )
        } else {
            val shiftActions = buildList {
                add(TvSheetAction("shift_back", s.commonBack, icon = KelpIconType.ARROW_LEFT) { step = TvSourceSheetStep.ACTIONS })
                EPG_SHIFT_PRESETS_MINUTES.forEach { mins ->
                    add(
                        TvSheetAction(
                            id = "shift_$mins",
                            title = s.liveTvEpgShiftValue(mins),
                            selected = src.epgShiftMinutes == mins,
                            trailing = if (src.epgShiftMinutes == mins) s.commonActive else null
                        ) {
                            controller.updateLiveTvSource(src.copy(epgShiftMinutes = mins))
                            sourceOptionsTarget = null
                        }
                    )
                }
            }
            TvTrappedSideSheetDialog(
                title = s.liveTvEpgShiftTitle,
                subtitle = src.name,
                actions = shiftActions,
                onDismiss = { step = TvSourceSheetStep.ACTIONS }
            )
        }
    }

    // 4. Delete Source Confirmation Dialog
    sourceDeleteConfirmTarget?.let { src ->
        TvLiveConfirmDialog(
            title = s.liveTvDeleteSourceConfirmTitle,
            body = s.liveTvDeleteSourceConfirmBody(src.name),
            confirmLabel = s.commonDelete,
            cancelLabel = s.commonCancel,
            onConfirm = {
                sourceDeleteConfirmTarget = null
                controller.removeLiveTvSource(src.id)
            },
            onDismiss = { sourceDeleteConfirmTarget = null }
        )
    }

    // 5. Focus-Trapped OSK Dialog for URL / credentials / search input
    pendingTextInput?.let { req ->
        TvLiveOskDialog(
            s = s,
            request = req,
            onDismiss = { pendingTextInput = null }
        )
    }
}

// =============================================================================
// 2D EPG TIMELINE GRID (ANDROID TV 10-FOOT)
// =============================================================================

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvEpgTimelineGridView(
    controller: KelpAppController,
    s: KelpStrings,
    channels: List<LiveChannel>,
    liveTvState: LiveTvViewState,
    nowSec: Long,
    selectedDayOffset: Int,
    anchorEpochSec: Long,
    entryFocusRequester: FocusRequester,
    topRowExitRequester: FocusRequester,
    onSelectDayOffset: (Int) -> Unit,
    onJumpToNow: () -> Unit,
    onAnchorChanged: (Long) -> Unit,
    onOpenProgramDetail: (LiveChannel, EpgProgram) -> Unit,
    onPlayChannelLive: (LiveChannel) -> Unit,
    onOpenChannelOptions: (LiveChannel) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    // Align 3-hour visible window to 30-minute boundary around anchorEpochSec
    val windowStartSec = remember(anchorEpochSec) {
        val raw = anchorEpochSec - 1800L
        (raw / 1800L) * 1800L
    }
    val windowEndSec = windowStartSec + TIMELINE_WINDOW_SECONDS

    var focusedChannel by remember(channels) { mutableStateOf(channels.firstOrNull()) }
    var focusedProgram by remember { mutableStateOf<EpgProgram?>(null) }

    // Map (channelIdx, cellIdx) -> FocusRequester for deterministic 2D navigation
    val cellRequesters = remember { mutableStateMapOf<Pair<Int, Int>, FocusRequester>() }
    val dayOffsets = remember { listOf(-2, -1, 0, 1, 2, 3) }
    val controlsRequesters = remember(dayOffsets.size) { List(dayOffsets.size + 3) { FocusRequester() } }

    // Precompute visible timeline slots for each channel inside [windowStartSec, windowEndSec]
    val slotsByChannelIndex = remember(channels, liveTvState.epgByChannel, liveTvState.channelPreferences, windowStartSec) {
        channels.map { ch ->
            val progs = controller.resolveProgramsForChannel(ch, liveTvState)
                .filter { it.stopEpochSeconds > windowStartSec && it.startEpochSeconds < windowEndSec }
            progs
        }
    }

    fun requestVerticalChannelFocus(targetChannelIdx: Int, keepAnchorSec: Long) {
        val safeIdx = targetChannelIdx.coerceIn(0, channels.lastIndex)
        val targetProgs = slotsByChannelIndex.getOrNull(safeIdx).orEmpty()
        val cellIdx = if (targetProgs.isEmpty()) 0 else {
            targetProgs.indexOfFirst { keepAnchorSec in it.startEpochSeconds until it.stopEpochSeconds }
                .takeIf { it >= 0 }
                ?: targetProgs.indices.minByOrNull { abs(targetProgs[it].startEpochSeconds - keepAnchorSec) }
                ?: 0
        }
        val req = cellRequesters[safeIdx to cellIdx]
        if (req != null) {
            runCatching { req.requestFocus() }
        } else {
            scope.launch {
                listState.scrollToItem(safeIdx)
                withFrameNanos { }
                runCatching { cellRequesters[safeIdx to cellIdx]?.requestFocus() }
            }
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Top Focused-Program Detail Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.05f))
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            focusedChannel?.let { ch ->
                TvChannelLogoTile(channel = ch, controller = controller, sizeDp = 44)
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                val prog = focusedProgram
                val ch = focusedChannel
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = ch?.name ?: "",
                        color = TvPalette.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    if (prog != null) {
                        val isRunning = prog.isRunningAt(nowSec)
                        val isPast = prog.stopEpochSeconds <= nowSec
                        val badge = when {
                            isRunning -> s.liveTvLiveBadge
                            isPast && ch?.hasCatchup == true -> s.liveTvArchiveBadge
                            !isPast -> s.liveTvUpNextBadge
                            else -> null
                        }
                        if (badge != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (isRunning) Color.White else Color.White.copy(alpha = 0.16f))
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = badge,
                                    color = if (isRunning) Color.Black else Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Text(
                            text = "${formatEpochClockHm(prog.startEpochSeconds)}–${formatEpochClockHm(prog.stopEpochSeconds)}",
                            color = TvPalette.TextSecondary,
                            fontSize = 12.sp
                        )
                        prog.category?.let { cat ->
                            Text("•  $cat", color = TvPalette.TextMuted, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
                Text(
                    text = prog?.title ?: s.liveTvNoEpgForChannelShort,
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!prog?.description.isNullOrBlank()) {
                    Text(
                        text = prog!!.description!!,
                        color = TvPalette.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Day & Time Window Navigation Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TvLivePill(
                label = s.liveTvJumpToNow,
                icon = KelpIconType.CLOCK,
                selected = selectedDayOffset == 0 && abs(anchorEpochSec - nowSec) < 2700L,
                compact = true,
                onClick = onJumpToNow,
                modifier = Modifier
                    .focusRequester(controlsRequesters[0])
                    .onPreviewKeyEvent { ev ->
                        if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                            when (ev.nativeKeyEvent.keyCode) {
                                KeyEvent.KEYCODE_DPAD_UP -> {
                                    runCatching { topRowExitRequester.requestFocus() }
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_DOWN -> {
                                    requestVerticalChannelFocus(0, anchorEpochSec)
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_LEFT -> true
                                else -> false
                            }
                        } else false
                    }
            )
            TvLivePill(
                label = "-2 h",
                compact = true,
                selected = false,
                onClick = { onAnchorChanged(anchorEpochSec - 2L * 3600L) },
                modifier = Modifier
                    .focusRequester(controlsRequesters[1])
                    .onPreviewKeyEvent { ev ->
                        if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                            when (ev.nativeKeyEvent.keyCode) {
                                KeyEvent.KEYCODE_DPAD_UP -> {
                                    runCatching { topRowExitRequester.requestFocus() }
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_DOWN -> {
                                    requestVerticalChannelFocus(0, anchorEpochSec)
                                    true
                                }
                                else -> false
                            }
                        } else false
                    }
            )
            TvLivePill(
                label = "+2 h",
                compact = true,
                selected = false,
                onClick = { onAnchorChanged(anchorEpochSec + 2L * 3600L) },
                modifier = Modifier
                    .focusRequester(controlsRequesters[2])
                    .onPreviewKeyEvent { ev ->
                        if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                            when (ev.nativeKeyEvent.keyCode) {
                                KeyEvent.KEYCODE_DPAD_UP -> {
                                    runCatching { topRowExitRequester.requestFocus() }
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_DOWN -> {
                                    requestVerticalChannelFocus(0, anchorEpochSec)
                                    true
                                }
                                else -> false
                            }
                        } else false
                    }
            )
            Spacer(Modifier.width(6.dp))
            dayOffsets.forEachIndexed { dIdx, offset ->
                TvLivePill(
                    label = formatDayOffsetLabel(offset, s),
                    compact = true,
                    selected = selectedDayOffset == offset,
                    onClick = { onSelectDayOffset(offset) },
                    modifier = Modifier
                        .focusRequester(controlsRequesters[3 + dIdx])
                        .onPreviewKeyEvent { ev ->
                            if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                when (ev.nativeKeyEvent.keyCode) {
                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                        runCatching { topRowExitRequester.requestFocus() }
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                                        requestVerticalChannelFocus(0, anchorEpochSec)
                                        true
                                    }
                                    KeyEvent.KEYCODE_DPAD_RIGHT -> dIdx == dayOffsets.lastIndex
                                    else -> false
                                }
                            } else false
                        }
                )
            }
        }

        // Time Ruler Header (6 half-hour ticks across 3 hours)
        val channelColumnWidth = 216.dp
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.width(channelColumnWidth)) {
                Text(
                    text = formatDayOffsetLabel(selectedDayOffset, s),
                    color = TvPalette.TextMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Row(modifier = Modifier.weight(1f)) {
                for (tick in 0 until 6) {
                    val tickSec = windowStartSec + tick * 1800L
                    Box(modifier = Modifier.weight(1f)) {
                        Text(
                            text = formatEpochClockHm(tickSec),
                            color = TvPalette.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // 2D Grid with vertical Now line
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(5.dp),
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                itemsIndexed(
                    items = channels,
                    key = { idx, ch -> "tv_grid_ch_${ch.id}_$idx" }
                ) { chIdx, channel ->
                    val rowProgs = slotsByChannelIndex.getOrNull(chIdx).orEmpty()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Fixed left channel header
                        Row(
                            modifier = Modifier
                                .width(channelColumnWidth)
                                .fillMaxHeight()
                                .padding(end = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TvChannelLogoTile(channel = channel, controller = controller, sizeDp = 34)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = channel.name,
                                    color = if (focusedChannel?.id == channel.id) Color.White else TvPalette.TextSecondary,
                                    fontSize = 13.sp,
                                    fontWeight = if (focusedChannel?.id == channel.id) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (channel.hasCatchup) {
                                    Text(
                                        text = s.liveTvArchiveBadge,
                                        color = TvPalette.TextMuted,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        // Horizontal proportional program cells for [windowStartSec, windowEndSec]
                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            val totalW = maxWidth
                            if (rowProgs.isEmpty()) {
                                val cellReq = remember(chIdx, 0) {
                                    cellRequesters.getOrPut(chIdx to 0) { FocusRequester() }
                                }
                                var isFocused by remember { mutableStateOf(false) }
                                Surface(
                                    onClick = { onPlayChannelLive(channel) },
                                    onLongClick = { onOpenChannelOptions(channel) },
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .then(if (chIdx == 0) Modifier.focusRequester(entryFocusRequester) else Modifier)
                                        .focusRequester(cellReq)
                                        .onFocusChanged { fs ->
                                            isFocused = fs.isFocused
                                            if (fs.isFocused) {
                                                focusedChannel = channel
                                                focusedProgram = null
                                            }
                                        }
                                        .onPreviewKeyEvent { ev ->
                                            if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                                when (ev.nativeKeyEvent.keyCode) {
                                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                                        if (chIdx == 0) runCatching { controlsRequesters[0].requestFocus() }
                                                        else requestVerticalChannelFocus(chIdx - 1, anchorEpochSec)
                                                        true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                        if (chIdx < channels.lastIndex) requestVerticalChannelFocus(chIdx + 1, anchorEpochSec)
                                                        true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                        onAnchorChanged(anchorEpochSec - 3600L)
                                                        true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                        onAnchorChanged(anchorEpochSec + 3600L)
                                                        true
                                                    }
                                                    KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> {
                                                        onOpenChannelOptions(channel)
                                                        true
                                                    }
                                                    else -> false
                                                }
                                            } else false
                                        },
                                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
                                    colors = ClickableSurfaceDefaults.colors(
                                        containerColor = Color.White.copy(alpha = 0.04f),
                                        focusedContainerColor = Color.White,
                                        contentColor = TvPalette.TextMuted,
                                        focusedContentColor = Color.Black
                                    )
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 12.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Text(
                                            text = s.liveTvNoEpgForChannelShort,
                                            color = if (isFocused) Color.Black else TvPalette.TextMuted,
                                            fontSize = 12.sp,
                                            maxLines = 1
                                        )
                                    }
                                }
                            } else {
                                rowProgs.forEachIndexed { cIdx, prog ->
                                    val clippedStart = prog.startEpochSeconds.coerceIn(windowStartSec, windowEndSec)
                                    val clippedEnd = prog.stopEpochSeconds.coerceIn(windowStartSec, windowEndSec)
                                    val startFrac = (clippedStart - windowStartSec).toFloat() / TIMELINE_WINDOW_SECONDS.toFloat()
                                    val spanFrac = ((clippedEnd - clippedStart).toFloat() / TIMELINE_WINDOW_SECONDS.toFloat()).coerceAtLeast(0.035f)
                                    val offsetX = totalW * startFrac
                                    val cellWidth = (totalW * spanFrac - 3.dp).coerceAtLeast(28.dp)
                                    val isRunning = prog.isRunningAt(nowSec)
                                    val cellReq = remember(chIdx, cIdx) {
                                        cellRequesters.getOrPut(chIdx to cIdx) { FocusRequester() }
                                    }
                                    var isFocused by remember { mutableStateOf(false) }

                                    Surface(
                                        onClick = { onOpenProgramDetail(channel, prog) },
                                        onLongClick = { onOpenChannelOptions(channel) },
                                        modifier = Modifier
                                            .offset(x = offsetX)
                                            .width(cellWidth)
                                            .fillMaxHeight()
                                            .then(if (chIdx == 0 && cIdx == 0) Modifier.focusRequester(entryFocusRequester) else Modifier)
                                            .focusRequester(cellReq)
                                            .onFocusChanged { fs ->
                                                isFocused = fs.isFocused
                                                if (fs.isFocused) {
                                                    focusedChannel = channel
                                                    focusedProgram = prog
                                                }
                                            }
                                            .onPreviewKeyEvent { ev ->
                                                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                                    when (ev.nativeKeyEvent.keyCode) {
                                                        KeyEvent.KEYCODE_DPAD_UP -> {
                                                            if (chIdx == 0) runCatching { controlsRequesters[0].requestFocus() }
                                                            else requestVerticalChannelFocus(chIdx - 1, prog.startEpochSeconds.coerceAtLeast(windowStartSec))
                                                            true
                                                        }
                                                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                            if (chIdx < channels.lastIndex) {
                                                                requestVerticalChannelFocus(chIdx + 1, prog.startEpochSeconds.coerceAtLeast(windowStartSec))
                                                            }
                                                            true
                                                        }
                                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                            if (cIdx > 0) {
                                                                runCatching { cellRequesters[chIdx to (cIdx - 1)]?.requestFocus() }
                                                            } else {
                                                                onAnchorChanged(anchorEpochSec - 5400L)
                                                            }
                                                            true
                                                        }
                                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                            if (cIdx < rowProgs.lastIndex) {
                                                                runCatching { cellRequesters[chIdx to (cIdx + 1)]?.requestFocus() }
                                                            } else {
                                                                onAnchorChanged(anchorEpochSec + 5400L)
                                                            }
                                                            true
                                                        }
                                                        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> {
                                                            onOpenChannelOptions(channel)
                                                            true
                                                        }
                                                        else -> false
                                                    }
                                                } else false
                                            },
                                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
                                        colors = ClickableSurfaceDefaults.colors(
                                            containerColor = if (isRunning) Color.White.copy(alpha = 0.13f) else Color.White.copy(alpha = 0.05f),
                                            focusedContainerColor = Color.White,
                                            contentColor = Color.White,
                                            focusedContentColor = Color.Black
                                        ),
                                        border = ClickableSurfaceDefaults.border(
                                            border = Border(BorderStroke(1.dp, Color.White.copy(alpha = if (isRunning) 0.28f else 0.08f))),
                                            focusedBorder = Border.None
                                        ),
                                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f)
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(horizontal = 8.dp, vertical = 6.dp),
                                            verticalArrangement = Arrangement.Center
                                        ) {
                                            Text(
                                                text = prog.title,
                                                color = if (isFocused) Color.Black else Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = if (isFocused || isRunning) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = formatEpochClockHm(prog.startEpochSeconds),
                                                color = if (isFocused) Color.Black.copy(alpha = 0.7f) else TvPalette.TextMuted,
                                                fontSize = 10.sp,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Crisp monochrome vertical "Now" line overlay
            if (nowSec in windowStartSec..windowEndSec) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = channelColumnWidth)
                ) {
                    val nowFrac = (nowSec - windowStartSec).toFloat() / TIMELINE_WINDOW_SECONDS.toFloat()
                    Box(
                        modifier = Modifier
                            .offset(x = maxWidth * nowFrac)
                            .width(2.dp)
                            .fillMaxHeight()
                            .background(Color.White.copy(alpha = 0.85f))
                    )
                }
            }
        }
    }
}

// =============================================================================
// CHANNEL LIST ROW CARD & LOGO TILE
// =============================================================================

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvLiveChannelRowCard(
    channel: LiveChannel,
    displayNumber: Int,
    currentProgram: EpgProgram?,
    nowSec: Long,
    isFavorite: Boolean,
    isSelected: Boolean,
    isFocused: Boolean,
    controller: KelpAppController,
    s: KelpStrings,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (isSelected) Color.White.copy(alpha = 0.11f) else Color.White.copy(alpha = 0.04f),
            focusedContainerColor = Color.White,
            contentColor = Color.White,
            focusedContentColor = Color.Black
        ),
        border = ClickableSurfaceDefaults.border(
            border = if (isSelected) Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.24f))) else Border.None,
            focusedBorder = Border.None
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = displayNumber.toString(),
                color = if (isFocused) Color.Black.copy(alpha = 0.65f) else TvPalette.TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.width(26.dp)
            )
            TvChannelLogoTile(
                channel = channel,
                controller = controller,
                sizeDp = 38,
                inverted = isFocused
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = channel.name,
                        color = if (isFocused) Color.Black else Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isFavorite) {
                        KelpIcon(
                            icon = KelpIconType.STAR,
                            color = if (isFocused) Color.Black else Color.White,
                            size = 12.dp
                        )
                    }
                    if (channel.hasCatchup) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (isFocused) Color.Black.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.14f))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = s.liveTvArchiveBadge,
                                color = if (isFocused) Color.Black else Color.White,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                Text(
                    text = currentProgram?.let { "${formatEpochClockHm(it.startEpochSeconds)}  ${it.title}" }
                        ?: (channel.group ?: s.liveTvLiveBroadcast),
                    color = if (isFocused) Color.Black.copy(alpha = 0.72f) else TvPalette.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (currentProgram != null) {
                    val frac = currentProgram.progressAt(nowSec).toFloat().coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(if (isFocused) Color.Black.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.16f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(frac)
                                .background(if (isFocused) Color.Black else Color.White)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvChannelLogoTile(
    channel: LiveChannel,
    controller: KelpAppController,
    sizeDp: Int,
    inverted: Boolean = false
) {
    val bg = if (inverted) Color.Black.copy(alpha = 0.12f) else Color(0xFF1A1A1A)
    val fg = if (inverted) Color.Black else Color.White
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        if (!channel.logo.isNullOrBlank()) {
            KelpAsyncImage(
                url = channel.logo,
                contentDescription = channel.name,
                httpClient = controller.httpClient,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp),
                fallbackContent = {
                    Text(
                        text = channel.name.take(2).uppercase(),
                        color = fg,
                        fontSize = (sizeDp * 0.32f).sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            )
        } else {
            Text(
                text = channel.name.take(2).uppercase(),
                color = fg,
                fontSize = (sizeDp * 0.32f).sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

// =============================================================================
// PROGRAM DETAIL DIALOG & CHANNEL OPTIONS SHEET
// =============================================================================

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvEpgProgramDetailDialog(
    s: KelpStrings,
    channel: LiveChannel,
    program: EpgProgram,
    nowSec: Long,
    onPlayLive: () -> Unit,
    onPlayArchive: () -> Unit,
    onDismiss: () -> Unit
) {
    val isRunning = program.isRunningAt(nowSec)
    val isPast = program.stopEpochSeconds <= nowSec
    val canArchive = isPast && channel.hasCatchup
    val primaryReq = remember { FocusRequester() }
    val closeReq = remember { FocusRequester() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        LaunchedEffect(Unit) {
            withFrameNanos { }
            delay(30)
            runCatching { primaryReq.requestFocus() }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.78f)),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(600.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF101010))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                    .padding(26.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = channel.name,
                        color = TvPalette.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "•  ${formatEpochClockHm(program.startEpochSeconds)}–${formatEpochClockHm(program.stopEpochSeconds)} (${program.durationMinutes} min)",
                        color = TvPalette.TextMuted,
                        fontSize = 12.sp
                    )
                }

                Text(
                    text = program.title,
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                val metaLine = listOfNotNull(
                    program.subtitle?.takeIf { it.isNotBlank() },
                    program.category?.takeIf { it.isNotBlank() },
                    program.episodeNum?.takeIf { it.isNotBlank() },
                    program.rating?.takeIf { it.isNotBlank() }
                ).joinToString("  •  ")
                if (metaLine.isNotBlank()) {
                    Text(
                        text = metaLine,
                        color = TvPalette.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                if (!program.description.isNullOrBlank()) {
                    Text(
                        text = program.description!!,
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        maxLines = 7,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val statusNotice = when {
                    isPast && !canArchive -> s.liveTvProgramEndedNoArchive
                    !isRunning && !isPast -> s.liveTvProgramNotStartedYet
                    else -> null
                }
                if (statusNotice != null) {
                    Text(
                        text = statusNotice,
                        color = TvPalette.TextMuted,
                        fontSize = 12.sp
                    )
                }

                Spacer(Modifier.height(4.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val primaryLabel = when {
                        isRunning -> s.liveTvStartLive
                        canArchive -> s.liveTvPlayFromArchive
                        else -> s.liveTvSwitchToChannel
                    }
                    val primaryIcon = if (canArchive) KelpIconType.ARCHIVE else KelpIconType.PLAY
                    val primaryAction = if (canArchive) onPlayArchive else onPlayLive

                    TvLivePill(
                        label = primaryLabel,
                        icon = primaryIcon,
                        selected = true,
                        onClick = primaryAction,
                        modifier = Modifier
                            .focusRequester(primaryReq)
                            .onPreviewKeyEvent { ev ->
                                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            runCatching { closeReq.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT -> true
                                        else -> false
                                    }
                                } else false
                            }
                    )
                    TvLivePill(
                        label = s.commonClose,
                        icon = KelpIconType.CLOSE,
                        selected = false,
                        onClick = onDismiss,
                        modifier = Modifier
                            .focusRequester(closeReq)
                            .onPreviewKeyEvent { ev ->
                                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            runCatching { primaryReq.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                        else -> false
                                    }
                                } else false
                            }
                    )
                }
            }
        }
    }
}

@Composable
private fun TvLiveChannelOptionsSheet(
    s: KelpStrings,
    channel: LiveChannel,
    liveTvState: page.kelp.ui.LiveTvViewState,
    onPlayLive: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAssignEpgChannel: (String?) -> Unit,
    onSetShiftMinutes: (Int) -> Unit,
    onHideChannel: () -> Unit,
    onDismiss: () -> Unit
) {
    var step by remember(channel.id) { mutableStateOf(TvChannelSheetStep.ACTIONS) }
    val pref = liveTvState.channelPreferences[channel.preferenceKey]
    val isFav = pref?.isFavorite == true
    val curShift = pref?.epgShiftMinutes ?: 0
    val curEpgOverride = pref?.epgOverrideChannelId

    when (step) {
        TvChannelSheetStep.ACTIONS -> {
            val actions = listOf(
                TvSheetAction("ch_play", s.liveTvStartLive, icon = KelpIconType.PLAY, onClick = onPlayLive),
                TvSheetAction(
                    id = "ch_fav",
                    title = if (isFav) s.liveTvRemoveFromFavorites else s.liveTvAddToFavorites,
                    icon = KelpIconType.STAR,
                    selected = isFav,
                    onClick = {
                        onToggleFavorite()
                        onDismiss()
                    }
                ),
                TvSheetAction(
                    id = "ch_epg_map",
                    title = s.liveTvEpgMapChannelTitle,
                    subtitle = curEpgOverride ?: s.liveTvEpgMapAuto,
                    icon = KelpIconType.TIMELINE_LIST
                ) { step = TvChannelSheetStep.EPG_MAP },
                TvSheetAction(
                    id = "ch_epg_shift",
                    title = s.liveTvEpgShiftTitle,
                    trailing = s.liveTvEpgShiftValue(curShift),
                    icon = KelpIconType.CLOCK
                ) { step = TvChannelSheetStep.EPG_SHIFT },
                TvSheetAction(
                    id = "ch_hide",
                    title = s.liveTvHideChannel,
                    icon = KelpIconType.EYE_OFF,
                    onClick = onHideChannel
                )
            )
            TvTrappedSideSheetDialog(
                title = channel.name,
                subtitle = channel.group ?: s.liveTvChannelOptionsTitle,
                actions = actions,
                onDismiss = onDismiss
            )
        }

        TvChannelSheetStep.EPG_MAP -> {
            val metaList = remember(liveTvState.epgChannelsMeta) {
                liveTvState.epgChannelsMeta.sortedBy { it.primaryLabel.lowercase() }.take(120)
            }
            val actions = buildList {
                add(TvSheetAction("epg_back", s.commonBack, icon = KelpIconType.ARROW_LEFT) { step = TvChannelSheetStep.ACTIONS })
                add(
                    TvSheetAction(
                        id = "epg_auto",
                        title = s.liveTvEpgMapAuto,
                        selected = curEpgOverride == null,
                        trailing = if (curEpgOverride == null) s.commonActive else null
                    ) {
                        onAssignEpgChannel(null)
                        step = TvChannelSheetStep.ACTIONS
                    }
                )
                metaList.forEach { meta ->
                    val selected = curEpgOverride == meta.id
                    add(
                        TvSheetAction(
                            id = "epg_m_${meta.id}",
                            title = meta.primaryLabel,
                            subtitle = meta.id,
                            selected = selected,
                            trailing = if (selected) s.commonActive else null
                        ) {
                            onAssignEpgChannel(meta.id)
                            step = TvChannelSheetStep.ACTIONS
                        }
                    )
                }
            }
            TvTrappedSideSheetDialog(
                title = s.liveTvEpgMapChannelTitle,
                subtitle = channel.name,
                actions = actions,
                onDismiss = { step = TvChannelSheetStep.ACTIONS }
            )
        }

        TvChannelSheetStep.EPG_SHIFT -> {
            val actions = buildList {
                add(TvSheetAction("sh_back", s.commonBack, icon = KelpIconType.ARROW_LEFT) { step = TvChannelSheetStep.ACTIONS })
                EPG_SHIFT_PRESETS_MINUTES.forEach { mins ->
                    add(
                        TvSheetAction(
                            id = "sh_$mins",
                            title = s.liveTvEpgShiftValue(mins),
                            selected = curShift == mins,
                            trailing = if (curShift == mins) s.commonActive else null
                        ) {
                            onSetShiftMinutes(mins)
                            step = TvChannelSheetStep.ACTIONS
                        }
                    )
                }
            }
            TvTrappedSideSheetDialog(
                title = s.liveTvEpgShiftTitle,
                subtitle = channel.name,
                actions = actions,
                onDismiss = { step = TvChannelSheetStep.ACTIONS }
            )
        }
    }
}

// =============================================================================
// SOURCES MANAGER & ADD/EDIT FORM (ANDROID TV)
// =============================================================================

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvLiveSourcesManagerPane(
    s: KelpStrings,
    sources: List<LiveTvSource>,
    diagnostics: Map<String, LiveTvSourceDiagnostics>,
    channelsCount: Int,
    hiddenChannelsCount: Int,
    isLoading: Boolean,
    loadingStatus: String?,
    errorMessage: String?,
    activeAddMode: LiveTvSourceType?,
    editingSource: LiveTvSource?,
    draftName: String,
    draftUrl: String,
    draftUsername: String,
    draftPassword: String,
    draftEpgUrl: String,
    draftUserAgent: String,
    draftShiftMinutes: Int,
    draftXtreamFormat: String,
    topBarActiveTabFocusRequester: FocusRequester,
    contentEntryFocusRequester: FocusRequester,
    onRequestTextInput: (TvLiveTextInputSpec) -> Unit,
    onUpdateDraftName: (String) -> Unit,
    onUpdateDraftUrl: (String) -> Unit,
    onUpdateDraftUsername: (String) -> Unit,
    onUpdateDraftPassword: (String) -> Unit,
    onUpdateDraftEpgUrl: (String) -> Unit,
    onUpdateDraftUserAgent: (String) -> Unit,
    onCycleShift: () -> Unit,
    onToggleXtreamFormat: () -> Unit,
    onOpenAddForm: (LiveTvSourceType) -> Unit,
    onOpenSourceOptions: (LiveTvSource) -> Unit,
    onSaveSource: () -> Unit,
    onCancelForm: () -> Unit,
    onRefreshAll: () -> Unit,
    onUnhideAllChannels: () -> Unit,
    onBackToGuide: () -> Unit
) {
    val formItemsCount = when (activeAddMode) {
        LiveTvSourceType.M3U -> 8
        LiveTvSourceType.XTREAM -> 10
        LiveTvSourceType.EPG -> 6
        null -> 5 + (if (hiddenChannelsCount > 0) 1 else 0) + sources.size
    }
    val requesters = remember(activeAddMode, formItemsCount) { List(formItemsCount.coerceAtLeast(1)) { FocusRequester() } }

    LaunchedEffect(activeAddMode, sources.size) {
        withFrameNanos { }
        delay(30)
        runCatching { requesters.firstOrNull()?.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvPalette.Background)
            .padding(horizontal = 56.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = when {
                activeAddMode == null -> s.liveTvManageSourcesTitle
                editingSource != null -> "${s.liveTvEditSourceTitle}  •  ${editingSource.name}"
                activeAddMode == LiveTvSourceType.M3U -> s.liveTvAddM3uFull
                activeAddMode == LiveTvSourceType.XTREAM -> s.liveTvConnectXtreamFull
                else -> s.liveTvAddEpgFull
            },
            color = Color.White,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = when {
                activeAddMode != null -> s.liveTvFormInstructions
                isLoading -> loadingStatus ?: s.liveTvDownloadingPlaylists
                !errorMessage.isNullOrBlank() -> errorMessage
                else -> s.liveTvActiveChannelsStats(channelsCount, sources.size)
            },
            color = TvPalette.TextSecondary,
            fontSize = 13.sp
        )

        LazyColumn(
            modifier = Modifier
                .width(740.dp)
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            if (activeAddMode == null) {
                var idx = 0
                val backIdx = idx++
                item(key = "src_back") {
                    TvLiveFormRow(
                        title = s.liveTvBackToGuide,
                        subtitle = s.liveTvBackToGuideDesc,
                        icon = KelpIconType.ARROW_LEFT,
                        onClick = onBackToGuide,
                        modifier = Modifier
                            .focusRequester(contentEntryFocusRequester)
                            .tvLiveVerticalNav(backIdx, requesters, topBarActiveTabFocusRequester)
                    )
                }
                val refreshIdx = idx++
                item(key = "src_refresh") {
                    TvLiveFormRow(
                        title = if (isLoading) s.commonLoadingEllipsis else s.liveTvRefreshAllNow,
                        subtitle = s.liveTvRefreshAllDesc,
                        icon = KelpIconType.REFRESH,
                        onClick = onRefreshAll,
                        modifier = Modifier.tvLiveVerticalNav(refreshIdx, requesters, topBarActiveTabFocusRequester)
                    )
                }
                val m3uIdx = idx++
                item(key = "src_add_m3u") {
                    TvLiveFormRow(
                        title = s.liveTvAddM3uFull,
                        subtitle = s.liveTvAddM3uDesc,
                        icon = KelpIconType.PLUS,
                        onClick = { onOpenAddForm(LiveTvSourceType.M3U) },
                        modifier = Modifier.tvLiveVerticalNav(m3uIdx, requesters, topBarActiveTabFocusRequester)
                    )
                }
                val xtreamIdx = idx++
                item(key = "src_add_xtream") {
                    TvLiveFormRow(
                        title = s.liveTvConnectXtreamFull,
                        subtitle = s.liveTvConnectXtreamDesc,
                        icon = KelpIconType.LINK,
                        onClick = { onOpenAddForm(LiveTvSourceType.XTREAM) },
                        modifier = Modifier.tvLiveVerticalNav(xtreamIdx, requesters, topBarActiveTabFocusRequester)
                    )
                }
                val epgIdx = idx++
                item(key = "src_add_epg") {
                    TvLiveFormRow(
                        title = s.liveTvAddEpgFull,
                        subtitle = s.liveTvAddEpgDesc,
                        icon = KelpIconType.TIMELINE_LIST,
                        onClick = { onOpenAddForm(LiveTvSourceType.EPG) },
                        modifier = Modifier.tvLiveVerticalNav(epgIdx, requesters, topBarActiveTabFocusRequester)
                    )
                }
                if (hiddenChannelsCount > 0) {
                    val unhideIdx = idx++
                    item(key = "src_unhide") {
                        TvLiveFormRow(
                            title = "${s.liveTvShowHiddenChannels} ($hiddenChannelsCount)",
                            subtitle = s.liveTvChannelOptionsTitle,
                            icon = KelpIconType.EYE,
                            onClick = onUnhideAllChannels,
                            modifier = Modifier.tvLiveVerticalNav(unhideIdx, requesters, topBarActiveTabFocusRequester)
                        )
                    }
                }
                val baseSrcIdx = idx
                itemsIndexed(sources, key = { i, src -> "tv_src_${src.id}_$i" }) { sIdx, src ->
                    val diag = diagnostics[src.id]
                    val diagText = formatSourceDiagnosticsSummary(src, diag, s)
                    TvLiveFormRow(
                        title = src.name,
                        subtitle = "${src.type.name}  •  $diagText",
                        trailing = if (!src.enabled) s.liveTvSourceDisabledBadge else s.commonMore,
                        icon = KelpIconType.LIVE_TV,
                        onClick = { onOpenSourceOptions(src) },
                        modifier = Modifier.tvLiveVerticalNav(baseSrcIdx + sIdx, requesters, topBarActiveTabFocusRequester)
                    )
                }
            } else {
                var idx = 0
                val cancelIdx = idx++
                item(key = "form_cancel") {
                    TvLiveFormRow(
                        title = s.liveTvBackToSources,
                        subtitle = s.liveTvCancelAddSource,
                        icon = KelpIconType.ARROW_LEFT,
                        onClick = onCancelForm,
                        modifier = Modifier.tvLiveVerticalNav(cancelIdx, requesters, topBarActiveTabFocusRequester)
                    )
                }
                val nameIdx = idx++
                item(key = "form_name") {
                    TvLiveFormRow(
                        title = s.liveTvSourceName,
                        subtitle = draftName.ifBlank { s.commonNotSet },
                        icon = KelpIconType.EDIT,
                        onClick = {
                            onRequestTextInput(
                                TvLiveTextInputSpec(s.liveTvSourceName, s.liveTvSourceNamePrompt, draftName, onConfirm = onUpdateDraftName)
                            )
                        },
                        modifier = Modifier.tvLiveVerticalNav(nameIdx, requesters, topBarActiveTabFocusRequester)
                    )
                }
                val urlIdx = idx++
                val urlTitle = when (activeAddMode) {
                    LiveTvSourceType.M3U -> s.liveTvM3uUrlTitle
                    LiveTvSourceType.XTREAM -> s.liveTvXtreamUrlTitle
                    LiveTvSourceType.EPG -> s.liveTvEpgUrlTitle
                }
                val urlPrompt = when (activeAddMode) {
                    LiveTvSourceType.M3U -> s.liveTvM3uUrlPrompt
                    LiveTvSourceType.XTREAM -> s.liveTvEnterServerUrlPrompt
                    LiveTvSourceType.EPG -> s.liveTvEpgUrlPrompt
                }
                item(key = "form_url") {
                    TvLiveFormRow(
                        title = urlTitle,
                        subtitle = draftUrl.ifBlank { s.commonNotSet },
                        icon = KelpIconType.LINK,
                        onClick = {
                            onRequestTextInput(
                                TvLiveTextInputSpec(urlTitle, urlPrompt, draftUrl, onConfirm = onUpdateDraftUrl)
                            )
                        },
                        modifier = Modifier.tvLiveVerticalNav(urlIdx, requesters, topBarActiveTabFocusRequester)
                    )
                }

                if (activeAddMode == LiveTvSourceType.M3U) {
                    val epgIdx = idx++
                    item(key = "form_m3u_epg") {
                        TvLiveFormRow(
                            title = s.liveTvOptionalEpgTitle,
                            subtitle = draftEpgUrl.ifBlank { s.liveTvAutoFromM3u },
                            icon = KelpIconType.TIMELINE_LIST,
                            onClick = {
                                onRequestTextInput(
                                    TvLiveTextInputSpec(s.liveTvOptionalEpgTitle, s.liveTvEnterEpgUrlPrompt, draftEpgUrl, onConfirm = onUpdateDraftEpgUrl)
                                )
                            },
                            modifier = Modifier.tvLiveVerticalNav(epgIdx, requesters, topBarActiveTabFocusRequester)
                        )
                    }
                }

                if (activeAddMode == LiveTvSourceType.XTREAM) {
                    val userIdx = idx++
                    item(key = "form_xt_user") {
                        TvLiveFormRow(
                            title = s.liveTvXtreamUsernameTitle,
                            subtitle = draftUsername.ifBlank { s.commonNotSet },
                            icon = KelpIconType.USER_PROFILE,
                            onClick = {
                                onRequestTextInput(
                                    TvLiveTextInputSpec(s.liveTvUsername, s.liveTvUsernamePrompt, draftUsername, onConfirm = onUpdateDraftUsername)
                                )
                            },
                            modifier = Modifier.tvLiveVerticalNav(userIdx, requesters, topBarActiveTabFocusRequester)
                        )
                    }
                    val passIdx = idx++
                    item(key = "form_xt_pass") {
                        TvLiveFormRow(
                            title = s.liveTvXtreamPasswordTitle,
                            subtitle = if (draftPassword.isBlank()) s.commonNotSet else "•".repeat(draftPassword.length),
                            icon = KelpIconType.LOCK,
                            onClick = {
                                onRequestTextInput(
                                    TvLiveTextInputSpec(s.liveTvPassword, s.liveTvPasswordPrompt, draftPassword, isSecret = true, onConfirm = onUpdateDraftPassword)
                                )
                            },
                            modifier = Modifier.tvLiveVerticalNav(passIdx, requesters, topBarActiveTabFocusRequester)
                        )
                    }
                    val fmtIdx = idx++
                    item(key = "form_xt_fmt") {
                        TvLiveFormRow(
                            title = s.liveTvXtreamFormatTitle,
                            subtitle = if (draftXtreamFormat.equals("m3u8", ignoreCase = true)) "HLS (.m3u8)" else "MPEG-TS (.ts)",
                            trailing = draftXtreamFormat.uppercase(),
                            icon = KelpIconType.SLIDERS,
                            onClick = onToggleXtreamFormat,
                            modifier = Modifier.tvLiveVerticalNav(fmtIdx, requesters, topBarActiveTabFocusRequester)
                        )
                    }
                    val xtEpgIdx = idx++
                    item(key = "form_xt_epg") {
                        TvLiveFormRow(
                            title = s.liveTvXtreamEpgOverrideTitle,
                            subtitle = draftEpgUrl.ifBlank { s.liveTvXtreamEpgOverrideHint },
                            icon = KelpIconType.TIMELINE_LIST,
                            onClick = {
                                onRequestTextInput(
                                    TvLiveTextInputSpec(s.liveTvXtreamEpgOverrideTitle, s.liveTvEnterEpgUrlPrompt, draftEpgUrl, onConfirm = onUpdateDraftEpgUrl)
                                )
                            },
                            modifier = Modifier.tvLiveVerticalNav(xtEpgIdx, requesters, topBarActiveTabFocusRequester)
                        )
                    }
                }

                val uaIdx = idx++
                item(key = "form_ua") {
                    TvLiveFormRow(
                        title = s.liveTvUserAgentTitle,
                        subtitle = draftUserAgent.ifBlank { s.liveTvUserAgentOptional },
                        icon = KelpIconType.INFO,
                        onClick = {
                            onRequestTextInput(
                                TvLiveTextInputSpec(s.liveTvUserAgentTitle, s.liveTvUserAgentOptional, draftUserAgent, onConfirm = onUpdateDraftUserAgent)
                            )
                        },
                        modifier = Modifier.tvLiveVerticalNav(uaIdx, requesters, topBarActiveTabFocusRequester)
                    )
                }

                val shiftIdx = idx++
                item(key = "form_shift") {
                    TvLiveFormRow(
                        title = s.liveTvEpgShiftTitle,
                        subtitle = s.liveTvEpgShiftValue(draftShiftMinutes),
                        trailing = s.commonChange,
                        icon = KelpIconType.CLOCK,
                        onClick = onCycleShift,
                        modifier = Modifier.tvLiveVerticalNav(shiftIdx, requesters, topBarActiveTabFocusRequester)
                    )
                }

                val saveIdx = idx++
                val saveReady = when (activeAddMode) {
                    LiveTvSourceType.M3U -> draftUrl.isNotBlank()
                    LiveTvSourceType.XTREAM -> draftUrl.isNotBlank() && draftUsername.isNotBlank() && draftPassword.isNotBlank()
                    LiveTvSourceType.EPG -> draftUrl.isNotBlank()
                }
                val saveTitle = when {
                    editingSource != null -> s.commonSave
                    activeAddMode == LiveTvSourceType.M3U -> s.liveTvSaveAndLoadM3u
                    activeAddMode == LiveTvSourceType.XTREAM -> s.liveTvConnectXtreamAndLoad
                    else -> s.liveTvSaveAndLoadEpg
                }
                val saveSub = if (saveReady) {
                    when (activeAddMode) {
                        LiveTvSourceType.M3U -> s.liveTvSaveAndLoadM3uDesc
                        LiveTvSourceType.XTREAM -> s.liveTvConnectXtreamAndLoadDesc
                        LiveTvSourceType.EPG -> s.liveTvSaveAndLoadEpgDesc
                    }
                } else {
                    when (activeAddMode) {
                        LiveTvSourceType.M3U -> s.liveTvEnterM3uUrlFirst
                        LiveTvSourceType.XTREAM -> s.liveTvFillXtreamFieldsFirst
                        LiveTvSourceType.EPG -> s.liveTvEnterEpgUrlFirst
                    }
                }
                item(key = "form_save") {
                    TvLiveFormRow(
                        title = saveTitle,
                        subtitle = saveSub,
                        icon = KelpIconType.CHECK,
                        onClick = onSaveSource,
                        modifier = Modifier.tvLiveVerticalNav(saveIdx, requesters, topBarActiveTabFocusRequester)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvLiveFormRow(
    title: String,
    subtitle: String,
    icon: KelpIconType,
    trailing: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    ListItem(
        selected = false,
        onClick = onClick,
        modifier = modifier.onFocusChanged { isFocused = it.isFocused },
        headlineContent = {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        supportingContent = {
            Text(
                text = subtitle,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingContent = {
            KelpIcon(icon = icon, color = if (isFocused) Color.Black else Color.White, size = 18.dp)
        },
        trailingContent = trailing?.let { tr ->
            {
                Text(
                    text = tr,
                    color = if (isFocused) Color.Black else TvPalette.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        colors = ListItemDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.06f),
            focusedContainerColor = Color.White,
            contentColor = Color.White,
            focusedContentColor = Color.Black
        ),
        shape = ListItemDefaults.shape(RoundedCornerShape(10.dp))
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvLivePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: KelpIconType? = null,
    compact: Boolean = false
) {
    var isFocused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        modifier = modifier
            .height(if (compact) 32.dp else 38.dp)
            .onFocusChanged { isFocused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.07f),
            focusedContainerColor = Color.White,
            contentColor = Color.White,
            focusedContentColor = Color.Black
        ),
        border = ClickableSurfaceDefaults.border(
            border = if (selected) Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.45f))) else Border.None,
            focusedBorder = Border.None
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = if (compact) 12.dp else 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (icon != null) {
                KelpIcon(
                    icon = icon,
                    color = if (isFocused) Color.Black else Color.White,
                    size = if (compact) 13.dp else 15.dp
                )
            }
            Text(
                text = label,
                color = if (isFocused) Color.Black else Color.White,
                fontSize = if (compact) 12.sp else 13.sp,
                fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvLiveConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    cancelLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val cancelReq = remember { FocusRequester() }
    val confirmReq = remember { FocusRequester() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        LaunchedEffect(Unit) {
            withFrameNanos { }
            delay(30)
            runCatching { cancelReq.requestFocus() }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.80f)),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(500.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF101010))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(body, color = TvPalette.TextSecondary, fontSize = 14.sp, lineHeight = 20.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvLivePill(
                        label = cancelLabel,
                        selected = true,
                        onClick = onDismiss,
                        modifier = Modifier
                            .focusRequester(cancelReq)
                            .onPreviewKeyEvent { ev ->
                                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            runCatching { confirmReq.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT -> true
                                        else -> false
                                    }
                                } else false
                            }
                    )
                    TvLivePill(
                        label = confirmLabel,
                        icon = KelpIconType.TRASH,
                        selected = false,
                        onClick = onConfirm,
                        modifier = Modifier
                            .focusRequester(confirmReq)
                            .onPreviewKeyEvent { ev ->
                                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            runCatching { cancelReq.requestFocus() }
                                            true
                                        }
                                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                        else -> false
                                    }
                                } else false
                            }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TvLiveOskDialog(
    s: KelpStrings,
    request: TvLiveTextInputSpec,
    onDismiss: () -> Unit
) {
    var value by remember(request) { mutableStateOf(request.initialValue) }
    var upperCase by remember { mutableStateOf(false) }

    val baseRows = remember {
        listOf(
            listOf("a", "b", "c", "d", "e", "f", "g", "h"),
            listOf("i", "j", "k", "l", "m", "n", "o", "p"),
            listOf("q", "r", "s", "t", "u", "v", "w", "x"),
            listOf("y", "z", "0", "1", "2", "3", "4", "5"),
            listOf("6", "7", "8", "9", ":", "/", ".", "-"),
            listOf("_", "?", "&", "=", "@", "%", "~", " ")
        )
    }
    val charRows = remember(upperCase) {
        baseRows.map { r -> r.map { if (upperCase && it.length == 1 && it[0].isLetter()) it.uppercase() else it } }
    }
    val gridRequesters = remember { List(6) { List(8) { FocusRequester() } } }
    val actionRequesters = remember { List(5) { FocusRequester() } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        LaunchedEffect(Unit) {
            withFrameNanos { }
            delay(30)
            runCatching { gridRequesters[0][0].requestFocus() }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.84f)),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(660.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF101010))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(request.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(request.subtitle, color = TvPalette.TextSecondary, fontSize = 12.sp)

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF1B1B1B))
                        .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    val shown = if (request.isSecret && value.isNotEmpty()) "•".repeat(value.length) else value
                    Text(
                        text = if (shown.isEmpty()) "|" else "$shown|",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    charRows.forEachIndexed { rIdx, row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            row.forEachIndexed { cIdx, keyLabel ->
                                var focused by remember { mutableStateOf(false) }
                                Surface(
                                    onClick = { value += keyLabel },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                        .focusRequester(gridRequesters[rIdx][cIdx])
                                        .onFocusChanged { focused = it.isFocused }
                                        .onPreviewKeyEvent { ev ->
                                            if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                                when (ev.nativeKeyEvent.keyCode) {
                                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                                        if (rIdx > 0) runCatching { gridRequesters[rIdx - 1][cIdx].requestFocus() }
                                                        true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                        if (rIdx < charRows.lastIndex) {
                                                            runCatching { gridRequesters[rIdx + 1][cIdx].requestFocus() }
                                                        } else {
                                                            val aIdx = (cIdx * actionRequesters.size / 8).coerceIn(0, actionRequesters.lastIndex)
                                                            runCatching { actionRequesters[aIdx].requestFocus() }
                                                        }
                                                        true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                        if (cIdx > 0) runCatching { gridRequesters[rIdx][cIdx - 1].requestFocus() }
                                                        true
                                                    }
                                                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                        if (cIdx < row.lastIndex) runCatching { gridRequesters[rIdx][cIdx + 1].requestFocus() }
                                                        true
                                                    }
                                                    KeyEvent.KEYCODE_DEL -> {
                                                        if (value.isNotEmpty()) value = value.dropLast(1)
                                                        true
                                                    }
                                                    else -> false
                                                }
                                            } else false
                                        },
                                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
                                    colors = ClickableSurfaceDefaults.colors(
                                        containerColor = Color(0xFF1D1D1D),
                                        focusedContainerColor = Color.White,
                                        contentColor = Color.White,
                                        focusedContentColor = Color.Black
                                    )
                                ) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = if (keyLabel == " ") s.keyboardSpace else keyLabel,
                                            color = if (focused) Color.Black else Color.White,
                                            fontSize = if (keyLabel == " ") 10.sp else 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(4.dp))

                    val actions = listOf(
                        "https://" to { value = "https://$value" },
                        (if (upperCase) s.keyboardLowercase else s.keyboardUppercase) to { upperCase = !upperCase },
                        s.keyboardDeleteCharWithGlyph to { if (value.isNotEmpty()) value = value.dropLast(1) },
                        s.commonClear to { value = "" },
                        s.commonConfirm to {
                            request.onConfirm(value)
                            onDismiss()
                        }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        actions.forEachIndexed { aIdx, (label, act) ->
                            var focused by remember { mutableStateOf(false) }
                            Surface(
                                onClick = act,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .focusRequester(actionRequesters[aIdx])
                                    .onFocusChanged { focused = it.isFocused }
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                            when (ev.nativeKeyEvent.keyCode) {
                                                KeyEvent.KEYCODE_DPAD_UP -> {
                                                    val col = (aIdx * 8 / actions.size).coerceIn(0, 7)
                                                    runCatching { gridRequesters[5][col].requestFocus() }
                                                    true
                                                }
                                                KeyEvent.KEYCODE_DPAD_DOWN -> true
                                                KeyEvent.KEYCODE_DPAD_LEFT -> {
                                                    if (aIdx > 0) runCatching { actionRequesters[aIdx - 1].requestFocus() }
                                                    true
                                                }
                                                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                    if (aIdx < actions.lastIndex) runCatching { actionRequesters[aIdx + 1].requestFocus() }
                                                    true
                                                }
                                                else -> false
                                            }
                                        } else false
                                    },
                                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = if (aIdx == actions.lastIndex) Color.White.copy(alpha = 0.20f) else Color(0xFF1D1D1D),
                                    focusedContainerColor = Color.White,
                                    contentColor = Color.White,
                                    focusedContentColor = Color.Black
                                )
                            ) {
                                Box(Modifier.fillMaxSize().padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = label,
                                        color = if (focused) Color.Black else Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatDayOffsetLabel(dayOffset: Int, s: KelpStrings): String = when (dayOffset) {
    -1 -> s.liveTvDayYesterday
    0 -> s.liveTvDayToday
    1 -> s.liveTvDayTomorrow
    else -> formatEpochDayShort(localMidnightEpochSeconds(dayOffset) + 12L * 3600L)
}

private fun formatSourceDiagnosticsSummary(
    src: LiveTvSource,
    diag: LiveTvSourceDiagnostics?,
    s: KelpStrings
): String {
    if (!src.enabled || diag?.state == LiveTvSourceSyncState.DISABLED) return s.liveTvSourceDisabledBadge
    if (diag?.state == LiveTvSourceSyncState.LOADING) return s.commonLoadingEllipsis
    val err = diag?.errorMessage ?: src.lastError
    if (!err.isNullOrBlank()) return err
    return if (src.type == LiveTvSourceType.EPG) {
        val count = diag?.programCount ?: 0
        if (count > 0) s.liveTvEpgSourceStatsLine(count) else src.url
    } else {
        val chCount = diag?.channelCount?.takeIf { it > 0 } ?: src.lastChannelCount
        val epgCount = diag?.matchedEpgChannels?.takeIf { it > 0 } ?: src.lastEpgChannelCount
        if (chCount > 0) s.liveTvSourceStatsLine(chCount, epgCount) else src.url
    }
}

private fun Modifier.tvLiveVerticalNav(
    index: Int,
    requesters: List<FocusRequester>,
    topTabRequester: FocusRequester
): Modifier = this
    .then(if (index in requesters.indices) Modifier.focusRequester(requesters[index]) else Modifier)
    .onPreviewKeyEvent { ev ->
        if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
            when (ev.nativeKeyEvent.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (index == 0) runCatching { topTabRequester.requestFocus() }
                    else if (index - 1 in requesters.indices) runCatching { requesters[index - 1].requestFocus() }
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (index + 1 in requesters.indices) runCatching { requesters[index + 1].requestFocus() }
                    true
                }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                else -> false
            }
        } else false
    }
