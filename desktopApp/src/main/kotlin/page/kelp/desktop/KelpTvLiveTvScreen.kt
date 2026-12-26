package page.kelp.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import page.kelp.core.i18n.KelpStrings
import page.kelp.core.i18n.LocalKelpStrings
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
import kotlin.math.roundToInt

private val DESKTOP_EPG_SHIFT_PRESETS = listOf(-180, -120, -60, -30, 0, 30, 60, 120, 180)
private const val DESKTOP_TIMELINE_DP_PER_MIN = 4.2f

/**
 * Redesigned Desktop Live TV & EPG Screen (Linux & Windows, Mouse + Keyboard + Touch).
 *
 * Strictly follows `docs/DESIGN_SYSTEM.md` & `desktopApp/AGENTS.md`:
 * - Zero spotlight dimming (`alpha = 1.0f`), pure OLED `#000000` canvas, monochrome `#FFFFFF`/`#000000` inversion.
 * - Uses `DesktopLazyColumn`, `DesktopLazyRow`, `Modifier.desktopHorizontalScroll`, `.tvActiveState`, `PointerIcon.Hand`.
 * - Inline live search (`BasicTextField`) filtering channels AND active/upcoming EPG programs.
 * - View 1 (Default): 2-column Channel Guide with real channel logos, direct favorite stars, hover preview,
 *   day picker (`Včera / Dnes / Zítra / ...`), auto-scroll to running program, program detail modal, and channel options.
 * - View 2: Smooth 24-hour 2D EPG Timeline Grid with synchronized `desktopHorizontalScroll`, vertical white "Now" line,
 *   `Teď` / `-2 h` / `+2 h` jump buttons, top hovered-program preview bar, and click-to-detail/play.
 * - Native Desktop Sources Manager with direct `BasicTextField` inputs, `Ctrl+V` Paste, Edit, Enable/Disable,
 *   Xtream `TS / HLS (.m3u8)`, EPG shift, per-source diagnostics, and confirmed deletion.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun TvLiveTvScreen(
    controller: KelpAppController
) {
    val s = LocalKelpStrings.current
    val liveTvState by controller.liveTvState.collectAsState()
    val nowSec by controller.nowEpochSeconds.collectAsState()
    val scope = rememberCoroutineScope()

    val sources = liveTvState.sources
    val selectedGroup = liveTvState.selectedGroup
    val isLoading = liveTvState.isLoading
    val isTimelineMode = liveTvState.isTimelineMode
    val searchQuery = liveTvState.searchQuery
    val prefs = liveTvState.channelPreferences

    var showSourcesManager by remember { mutableStateOf(false) }
    var editingSource by remember { mutableStateOf<LiveTvSource?>(null) }
    var activeAddMode by remember { mutableStateOf<LiveTvSourceType?>(null) }
    var selectedProgramDetail by remember { mutableStateOf<Pair<LiveChannel, EpgProgram>?>(null) }
    var channelOptionsTarget by remember { mutableStateOf<LiveChannel?>(null) }
    var sourceDeleteConfirmTarget by remember { mutableStateOf<LiveTvSource?>(null) }

    var activeChannelId by remember { mutableStateOf<String?>(null) }
    var selectedDayOffset by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        controller.refreshLiveClockNow()
    }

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

    val activeChannel = remember(visibleChannels, activeChannelId) {
        visibleChannels.firstOrNull { it.id == activeChannelId } ?: visibleChannels.firstOrNull()
    }

    LaunchedEffect(activeChannel?.id) {
        if (activeChannel != null) {
            controller.fetchXtreamShortEpgIfMissing(activeChannel)
        }
    }

    // ESC BackHandler hierarchy
    BackHandler(enabled = sourceDeleteConfirmTarget != null) { sourceDeleteConfirmTarget = null }
    BackHandler(enabled = sourceDeleteConfirmTarget == null && selectedProgramDetail != null) { selectedProgramDetail = null }
    BackHandler(enabled = sourceDeleteConfirmTarget == null && selectedProgramDetail == null && channelOptionsTarget != null) {
        channelOptionsTarget = null
    }
    BackHandler(
        enabled = sourceDeleteConfirmTarget == null &&
            selectedProgramDetail == null &&
            channelOptionsTarget == null &&
            activeAddMode != null
    ) {
        activeAddMode = null
        editingSource = null
    }
    BackHandler(
        enabled = sourceDeleteConfirmTarget == null &&
            selectedProgramDetail == null &&
            channelOptionsTarget == null &&
            activeAddMode == null &&
            showSourcesManager
    ) {
        showSourcesManager = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TvPalette.Background)
    ) {
        if (showSourcesManager) {
            DesktopLiveSourcesManager(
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
                onStartAdd = { mode ->
                    editingSource = null
                    activeAddMode = mode
                },
                onStartEdit = { src ->
                    editingSource = src
                    activeAddMode = src.type
                },
                onToggleEnabled = { controller.toggleLiveTvSourceEnabled(it.id) },
                onRequestDelete = { sourceDeleteConfirmTarget = it },
                onSaveM3u = { edit, name, url, epgUrl, shift, ua ->
                    if (edit != null) {
                        controller.updateLiveTvSource(
                            edit.copy(
                                name = name,
                                url = url,
                                isLocal = !url.startsWith("http", ignoreCase = true),
                                epgUrlOverride = epgUrl.takeIf { it.isNotBlank() },
                                epgShiftMinutes = shift,
                                userAgent = ua.takeIf { it.isNotBlank() }
                            )
                        )
                    } else {
                        controller.addLiveTvM3uSource(
                            name = name,
                            urlOrPath = url,
                            isLocal = !url.startsWith("http", ignoreCase = true),
                            epgUrlOverride = epgUrl.takeIf { it.isNotBlank() },
                            epgShiftMinutes = shift,
                            userAgent = ua.takeIf { it.isNotBlank() }
                        )
                    }
                    activeAddMode = null
                    editingSource = null
                },
                onSaveXtream = { edit, name, url, user, pass, fmt, epgUrl, shift, ua ->
                    if (edit != null) {
                        controller.updateLiveTvSource(
                            edit.copy(
                                name = name,
                                url = url,
                                username = user,
                                password = pass,
                                xtreamOutputFormat = fmt,
                                epgUrlOverride = epgUrl.takeIf { it.isNotBlank() },
                                epgShiftMinutes = shift,
                                userAgent = ua.takeIf { it.isNotBlank() }
                            )
                        )
                    } else {
                        controller.addLiveTvXtreamSource(
                            name = name,
                            serverUrl = url,
                            username = user,
                            password = pass,
                            outputFormat = fmt,
                            epgUrlOverride = epgUrl.takeIf { it.isNotBlank() },
                            epgShiftMinutes = shift,
                            userAgent = ua.takeIf { it.isNotBlank() }
                        )
                    }
                    activeAddMode = null
                    editingSource = null
                },
                onSaveEpg = { edit, name, url, shift, ua ->
                    if (edit != null) {
                        controller.updateLiveTvSource(
                            edit.copy(
                                name = name,
                                url = url,
                                epgShiftMinutes = shift,
                                userAgent = ua.takeIf { it.isNotBlank() }
                            )
                        )
                    } else {
                        controller.addLiveTvEpgSource(
                            name = name,
                            epgUrl = url,
                            epgShiftMinutes = shift,
                            userAgent = ua.takeIf { it.isNotBlank() }
                        )
                    }
                    activeAddMode = null
                    editingSource = null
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 48.dp, end = 48.dp, top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Top Header Bar: Inline Search + Group Pills + View Mode Toggle + Sources + Refresh
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Inline live search field
                    DesktopLiveSearchBox(
                        value = searchQuery,
                        placeholder = s.liveTvSearchPlaceholder,
                        onValueChange = { controller.setLiveTvSearchQuery(it) },
                        modifier = Modifier.width(236.dp)
                    )

                    // Group pills
                    DesktopLazyRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        itemsIndexed(groups, key = { _, g -> "dt_grp_$g" }) { _, group ->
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
                            DesktopLivePill(
                                label = label,
                                icon = icon,
                                selected = selectedGroup == group,
                                onClick = { controller.selectLiveTvGroup(group) }
                            )
                        }
                    }

                    // View Toggle (Guide <-> 2D EPG Grid)
                    DesktopLivePill(
                        label = if (isTimelineMode) s.liveTvViewGuide else s.liveTvViewTimeline,
                        icon = if (isTimelineMode) KelpIconType.TIMELINE_LIST else KelpIconType.EPG_GRID,
                        selected = isTimelineMode,
                        onClick = { controller.toggleLiveTvTimelineMode() }
                    )

                    // Sources button
                    DesktopLivePill(
                        label = s.liveTvSourcesButton(sources.size),
                        icon = KelpIconType.SLIDERS,
                        selected = false,
                        onClick = { showSourcesManager = true }
                    )

                    // Refresh button
                    DesktopLivePill(
                        label = if (isLoading) (liveTvState.loadingStatusText ?: s.commonLoadingEllipsis) else s.commonRefresh,
                        icon = KelpIconType.REFRESH,
                        selected = false,
                        onClick = { controller.refreshAllLiveTvSources(force = true) }
                    )
                }

                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(Color.White.copy(alpha = 0.20f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(0.36f)
                                .background(Color.White)
                        )
                    }
                }

                when {
                    liveTvState.channels.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Column(
                                modifier = Modifier.width(640.dp),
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
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    DesktopLivePill(
                                        label = s.liveTvAddM3uShort,
                                        icon = KelpIconType.PLUS,
                                        selected = true,
                                        onClick = {
                                            editingSource = null
                                            activeAddMode = LiveTvSourceType.M3U
                                            showSourcesManager = true
                                        }
                                    )
                                    DesktopLivePill(
                                        label = s.liveTvConnectXtreamShort,
                                        icon = KelpIconType.LINK,
                                        selected = false,
                                        onClick = {
                                            editingSource = null
                                            activeAddMode = LiveTvSourceType.XTREAM
                                            showSourcesManager = true
                                        }
                                    )
                                    DesktopLivePill(
                                        label = s.liveTvAddEpgShort,
                                        icon = KelpIconType.TIMELINE_LIST,
                                        selected = false,
                                        onClick = {
                                            editingSource = null
                                            activeAddMode = LiveTvSourceType.EPG
                                            showSourcesManager = true
                                        }
                                    )
                                }
                            }
                        }
                    }

                    visibleChannels.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(s.liveTvNoSearchMatches, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                DesktopLivePill(
                                    label = s.commonClear,
                                    icon = KelpIconType.CLOSE,
                                    selected = true,
                                    onClick = {
                                        controller.setLiveTvSearchQuery("")
                                        controller.selectLiveTvGroup(LiveTvViewState.ALL_CHANNELS_GROUP)
                                    }
                                )
                            }
                        }
                    }

                    isTimelineMode -> {
                        // VIEW 2: 24-HOUR SMOOTH SCROLLABLE 2D EPG TIMELINE GRID
                        DesktopEpgTimelineGridView(
                            controller = controller,
                            s = s,
                            channels = visibleChannels,
                            liveTvState = liveTvState,
                            nowSec = nowSec,
                            selectedDayOffset = selectedDayOffset,
                            onSelectDayOffset = { selectedDayOffset = it },
                            onOpenProgramDetail = { ch, prog -> selectedProgramDetail = ch to prog },
                            onPlayChannelLive = { ch -> controller.playLiveChannel(ch, channelPool = visibleChannels) },
                            onOpenChannelOptions = { ch -> channelOptionsTarget = ch },
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        )
                    }

                    else -> {
                        // VIEW 1 (Default): 2-COLUMN CHANNEL GUIDE + DAY-FILTERED EPG (ZERO DIMMING)
                        val channelListState = rememberLazyListState()
                        val epgListState = rememberLazyListState()

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(28.dp)
                        ) {
                            // LEFT: Channels list (390dp)
                            DesktopLazyColumn(
                                state = channelListState,
                                modifier = Modifier
                                    .width(390.dp)
                                    .fillMaxHeight(),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                contentPadding = PaddingValues(vertical = 2.dp)
                            ) {
                                itemsIndexed(
                                    items = visibleChannels,
                                    key = { idx, ch -> "dt_ch_${ch.id}_$idx" }
                                ) { idx, channel ->
                                    val progs = remember(liveTvState.epgByChannel, liveTvState.channelPreferences, channel) {
                                        controller.resolveProgramsForChannel(channel, liveTvState)
                                    }
                                    val currentProg = remember(progs, nowSec) {
                                        progs.firstOrNull { it.isRunningAt(nowSec) }
                                    }
                                    val isFav = prefs[channel.preferenceKey]?.isFavorite == true
                                    val isSelected = activeChannel?.id == channel.id

                                    DesktopChannelRowCard(
                                        channel = channel,
                                        displayNumber = channel.channelNumber ?: (idx + 1),
                                        currentProgram = currentProg,
                                        nowSec = nowSec,
                                        isFavorite = isFav,
                                        isSelected = isSelected,
                                        controller = controller,
                                        s = s,
                                        onHoverSelect = { activeChannelId = channel.id },
                                        onClickPlay = {
                                            activeChannelId = channel.id
                                            controller.playLiveChannel(channel, channelPool = visibleChannels)
                                        },
                                        onToggleFavorite = { controller.toggleLiveChannelFavorite(channel) },
                                        onOpenOptions = { channelOptionsTarget = channel }
                                    )
                                }
                            }

                            // RIGHT: Selected Channel Detail + Day Selector + EPG List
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

                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    // Header Row
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        DesktopChannelLogoTile(channel = activeChannel, controller = controller, sizeDp = 52)
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            val metaBits = buildList {
                                                activeChannel.channelNumber?.let { add("#$it") }
                                                activeChannel.group?.takeIf { it.isNotBlank() }?.let { add(it) }
                                                if (activeChannel.hasCatchup) add(s.liveTvCatchupDays(activeChannel.catchupDays.coerceAtLeast(1)))
                                            }
                                            if (metaBits.isNotEmpty()) {
                                                Text(
                                                    text = metaBits.joinToString("  •  "),
                                                    color = TvPalette.TextMuted,
                                                    fontSize = 12.sp,
                                                    maxLines = 1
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
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            DesktopLivePill(
                                                label = s.liveTvStartLive,
                                                icon = KelpIconType.PLAY,
                                                selected = true,
                                                onClick = { controller.playLiveChannel(activeChannel, channelPool = visibleChannels) }
                                            )
                                            DesktopLivePill(
                                                label = if (isFav) s.liveTvFavoritesGroup else s.liveTvAddToFavorites,
                                                icon = KelpIconType.STAR,
                                                selected = isFav,
                                                onClick = { controller.toggleLiveChannelFavorite(activeChannel) }
                                            )
                                            DesktopLivePill(
                                                label = s.commonMore,
                                                icon = KelpIconType.SLIDERS,
                                                selected = false,
                                                onClick = { channelOptionsTarget = activeChannel }
                                            )
                                        }
                                    }

                                    // Current Program Summary Card
                                    if (currentProg != null) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Color.White.copy(alpha = 0.05f))
                                                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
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
                                                listOfNotNull(currentProg.category, currentProg.episodeNum, currentProg.rating)
                                                    .takeIf { it.isNotEmpty() }
                                                    ?.let { tags ->
                                                        Text("•  ${tags.joinToString("  •  ")}", color = TvPalette.TextMuted, fontSize = 12.sp, maxLines = 1)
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

                                    // Day Picker Row
                                    DesktopLazyRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        itemsIndexed(dayOffsets, key = { _, d -> "dt_day_$d" }) { _, offset ->
                                            DesktopLivePill(
                                                label = formatDesktopDayOffset(offset, s),
                                                selected = selectedDayOffset == offset,
                                                compact = true,
                                                onClick = { selectedDayOffset = offset }
                                            )
                                        }
                                    }

                                    // EPG Schedule List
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
                                        DesktopLazyColumn(
                                            state = epgListState,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(5.dp),
                                            contentPadding = PaddingValues(bottom = 12.dp)
                                        ) {
                                            itemsIndexed(
                                                items = dayPrograms,
                                                key = { idx, p -> "dt_epg_${activeChannel.id}_${p.startEpochSeconds}_$idx" }
                                            ) { _, prog ->
                                                val isRunning = prog.isRunningAt(nowSec)
                                                val isPast = prog.stopEpochSeconds <= nowSec
                                                val canArchive = isPast && activeChannel.hasCatchup
                                                var isActive by remember { mutableStateOf(false) }

                                                Surface(
                                                    onClick = { selectedProgramDetail = activeChannel to prog },
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .pointerHoverIcon(PointerIcon.Hand)
                                                        .tvActiveState { isActive = it },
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
                                                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.008f)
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
                                                            color = if (isActive) Color.Black else if (isRunning) Color.White else TvPalette.TextSecondary,
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            modifier = Modifier.width(88.dp)
                                                        )
                                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                            Text(
                                                                text = prog.title,
                                                                color = if (isActive) Color.Black else if (isPast && !canArchive) Color.White.copy(alpha = 0.56f) else Color.White,
                                                                fontSize = 14.sp,
                                                                fontWeight = if (isRunning || isActive) FontWeight.Bold else FontWeight.Medium,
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
                                                                    color = if (isActive) Color.Black.copy(alpha = 0.70f) else TvPalette.TextMuted,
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
                                                                        if (isActive) Color.Black
                                                                        else if (isRunning) Color.White
                                                                        else Color.White.copy(alpha = 0.14f)
                                                                    )
                                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                                            ) {
                                                                Text(
                                                                    text = badgeText,
                                                                    color = if (isActive) Color.White else if (isRunning) Color.Black else Color.White,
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

        // =====================================================================
        // DESKTOP MODAL OVERLAYS
        // =====================================================================

        selectedProgramDetail?.let { (channel, program) ->
            DesktopProgramDetailModal(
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

        channelOptionsTarget?.let { channel ->
            DesktopChannelOptionsModal(
                s = s,
                channel = channel,
                liveTvState = liveTvState,
                onPlayLive = {
                    channelOptionsTarget = null
                    controller.playLiveChannel(channel, channelPool = visibleChannels)
                },
                onToggleFavorite = { controller.toggleLiveChannelFavorite(channel) },
                onAssignEpgChannel = { controller.setLiveChannelEpgOverride(channel, it) },
                onSetShiftMinutes = { controller.setLiveChannelEpgShift(channel, it) },
                onHideChannel = {
                    channelOptionsTarget = null
                    controller.setLiveChannelHidden(channel, true)
                },
                onDismiss = { channelOptionsTarget = null }
            )
        }

        sourceDeleteConfirmTarget?.let { src ->
            DesktopConfirmModal(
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
    }
}

// =============================================================================
// 24-HOUR SMOOTH SCROLLABLE 2D EPG TIMELINE GRID (DESKTOP)
// =============================================================================

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DesktopEpgTimelineGridView(
    controller: KelpAppController,
    s: KelpStrings,
    channels: List<LiveChannel>,
    liveTvState: LiveTvViewState,
    nowSec: Long,
    selectedDayOffset: Int,
    onSelectDayOffset: (Int) -> Unit,
    onOpenProgramDetail: (LiveChannel, EpgProgram) -> Unit,
    onPlayChannelLive: (LiveChannel) -> Unit,
    onOpenChannelOptions: (LiveChannel) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val horizScroll = rememberScrollState()
    val vertListState = rememberLazyListState()

    val dayStartSec = localMidnightEpochSeconds(selectedDayOffset)
    val dayEndSec = dayStartSec + 86_400L
    val totalTimelineDp = (24f * 60f * DESKTOP_TIMELINE_DP_PER_MIN).dp
    val channelColWidth = 224.dp

    var previewChannel by remember(channels) { mutableStateOf(channels.firstOrNull()) }
    var previewProgram by remember { mutableStateOf<EpgProgram?>(null) }

    fun scrollTimelineToEpoch(targetSec: Long) {
        val minutesFromDayStart = ((targetSec - dayStartSec) / 60f - 30f).coerceIn(0f, 23f * 60f)
        val px = with(density) { (minutesFromDayStart * DESKTOP_TIMELINE_DP_PER_MIN).dp.toPx() }.roundToInt()
        scope.launch { horizScroll.animateScrollTo(px) }
    }

    LaunchedEffect(selectedDayOffset) {
        val target = if (selectedDayOffset == 0) nowSec else dayStartSec + 18L * 3600L
        val minutesFromDayStart = ((target - dayStartSec) / 60f - 30f).coerceIn(0f, 23f * 60f)
        val px = with(density) { (minutesFromDayStart * DESKTOP_TIMELINE_DP_PER_MIN).dp.toPx() }.roundToInt()
        horizScroll.scrollTo(px)
    }

    val dayOffsets = remember { listOf(-3, -2, -1, 0, 1, 2, 3) }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Top Preview Bar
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
            previewChannel?.let { ch ->
                DesktopChannelLogoTile(channel = ch, controller = controller, sizeDp = 42)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                val ch = previewChannel
                val prog = previewProgram
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(ch?.name ?: "", color = TvPalette.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
                    }
                }
                Text(
                    text = prog?.title ?: s.liveTvNoEpgForChannelShort,
                    color = Color.White,
                    fontSize = 16.sp,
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
            previewChannel?.let { ch ->
                DesktopLivePill(
                    label = s.liveTvStartLive,
                    icon = KelpIconType.PLAY,
                    selected = true,
                    compact = true,
                    onClick = { onPlayChannelLive(ch) }
                )
            }
        }

        // Day & Time Jump Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            DesktopLivePill(
                label = s.liveTvJumpToNow,
                icon = KelpIconType.CLOCK,
                selected = selectedDayOffset == 0,
                compact = true,
                onClick = {
                    if (selectedDayOffset != 0) onSelectDayOffset(0) else scrollTimelineToEpoch(nowSec)
                }
            )
            DesktopLivePill(
                label = "-2 h",
                selected = false,
                compact = true,
                onClick = {
                    val deltaPx = with(density) { (120f * DESKTOP_TIMELINE_DP_PER_MIN).dp.toPx() }.roundToInt()
                    scope.launch { horizScroll.animateScrollTo((horizScroll.value - deltaPx).coerceAtLeast(0)) }
                }
            )
            DesktopLivePill(
                label = "+2 h",
                selected = false,
                compact = true,
                onClick = {
                    val deltaPx = with(density) { (120f * DESKTOP_TIMELINE_DP_PER_MIN).dp.toPx() }.roundToInt()
                    scope.launch { horizScroll.animateScrollTo((horizScroll.value + deltaPx).coerceAtMost(horizScroll.maxValue)) }
                }
            )
            Spacer(Modifier.width(8.dp))
            dayOffsets.forEach { offset ->
                DesktopLivePill(
                    label = formatDesktopDayOffset(offset, s),
                    selected = selectedDayOffset == offset,
                    compact = true,
                    onClick = { onSelectDayOffset(offset) }
                )
            }
        }

        // Time Ruler synchronized with horizScroll
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.width(channelColWidth)) {
                Text(
                    text = formatDesktopDayOffset(selectedDayOffset, s),
                    color = TvPalette.TextMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .desktopHorizontalScroll(horizScroll)
            ) {
                Box(modifier = Modifier.width(totalTimelineDp).height(20.dp)) {
                    for (halfHour in 0 until 48) {
                        val tickSec = dayStartSec + halfHour * 1800L
                        val xDp = (halfHour * 30f * DESKTOP_TIMELINE_DP_PER_MIN).dp
                        Text(
                            text = formatEpochClockHm(tickSec),
                            color = TvPalette.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.offset(x = xDp)
                        )
                    }
                }
            }
        }

        // Vertically scrollable channels + horizontally synchronized 24h timeline rows
        DesktopLazyColumn(
            state = vertListState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp),
            contentPadding = PaddingValues(bottom = 12.dp)
        ) {
            itemsIndexed(channels, key = { idx, ch -> "dt_grid_${ch.id}_$idx" }) { _, channel ->
                val dayProgs = remember(liveTvState.epgByChannel, liveTvState.channelPreferences, channel, dayStartSec) {
                    controller.resolveProgramsForChannel(channel, liveTvState)
                        .filter { it.stopEpochSeconds > dayStartSec && it.startEpochSeconds < dayEndSec }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Left Sticky-Style Channel Cell
                    var chActive by remember { mutableStateOf(false) }
                    Surface(
                        onClick = { onPlayChannelLive(channel) },
                        modifier = Modifier
                            .width(channelColWidth)
                            .fillMaxHeight()
                            .padding(end = 8.dp)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .tvActiveState { active ->
                                chActive = active
                                if (active) previewChannel = channel
                            },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = Color.White.copy(alpha = 0.04f),
                            focusedContainerColor = Color.White,
                            contentColor = Color.White,
                            focusedContentColor = Color.Black
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DesktopChannelLogoTile(channel = channel, controller = controller, sizeDp = 34, inverted = chActive)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = channel.name,
                                    color = if (chActive) Color.Black else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (channel.hasCatchup) {
                                    Text(
                                        text = s.liveTvArchiveBadge,
                                        color = if (chActive) Color.Black.copy(alpha = 0.65f) else TvPalette.TextMuted,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .clickable { onOpenChannelOptions(channel) },
                                contentAlignment = Alignment.Center
                            ) {
                                KelpIcon(
                                    icon = KelpIconType.MORE_VERT,
                                    color = if (chActive) Color.Black else TvPalette.TextMuted,
                                    size = 14.dp
                                )
                            }
                        }
                    }

                    // Right Scrollable 24h Program Strip
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .desktopHorizontalScroll(horizScroll)
                    ) {
                        Box(modifier = Modifier.width(totalTimelineDp).fillMaxHeight()) {
                            if (dayProgs.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.White.copy(alpha = 0.03f))
                                        .padding(horizontal = 12.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Text(s.liveTvNoEpgForChannelShort, color = TvPalette.TextMuted, fontSize = 11.sp)
                                }
                            } else {
                                dayProgs.forEach { prog ->
                                    val cStart = prog.startEpochSeconds.coerceIn(dayStartSec, dayEndSec)
                                    val cEnd = prog.stopEpochSeconds.coerceIn(dayStartSec, dayEndSec)
                                    val leftDp = (((cStart - dayStartSec) / 60f) * DESKTOP_TIMELINE_DP_PER_MIN).dp
                                    val widthDp = ((((cEnd - cStart) / 60f) * DESKTOP_TIMELINE_DP_PER_MIN) - 3f).coerceAtLeast(28f).dp
                                    val isRunning = prog.isRunningAt(nowSec)
                                    var cellActive by remember { mutableStateOf(false) }

                                    Surface(
                                        onClick = { onOpenProgramDetail(channel, prog) },
                                        modifier = Modifier
                                            .offset(x = leftDp)
                                            .width(widthDp)
                                            .fillMaxHeight()
                                            .pointerHoverIcon(PointerIcon.Hand)
                                            .tvActiveState { active ->
                                                cellActive = active
                                                if (active) {
                                                    previewChannel = channel
                                                    previewProgram = prog
                                                }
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
                                        )
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(horizontal = 8.dp, vertical = 5.dp),
                                            verticalArrangement = Arrangement.Center
                                        ) {
                                            Text(
                                                text = prog.title,
                                                color = if (cellActive) Color.Black else Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = if (cellActive || isRunning) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = formatEpochClockHm(prog.startEpochSeconds),
                                                color = if (cellActive) Color.Black.copy(alpha = 0.7f) else TvPalette.TextMuted,
                                                fontSize = 10.sp,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }

                            // Crisp vertical "Now" marker
                            if (nowSec in dayStartSec..dayEndSec) {
                                val nowDp = (((nowSec - dayStartSec) / 60f) * DESKTOP_TIMELINE_DP_PER_MIN).dp
                                Box(
                                    modifier = Modifier
                                        .offset(x = nowDp)
                                        .width(2.dp)
                                        .fillMaxHeight()
                                        .background(Color.White.copy(alpha = 0.90f))
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// DESKTOP CHANNEL ROW & LOGO TILE
// =============================================================================

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DesktopChannelRowCard(
    channel: LiveChannel,
    displayNumber: Int,
    currentProgram: EpgProgram?,
    nowSec: Long,
    isFavorite: Boolean,
    isSelected: Boolean,
    controller: KelpAppController,
    s: KelpStrings,
    onHoverSelect: () -> Unit,
    onClickPlay: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenOptions: () -> Unit
) {
    var isActive by remember { mutableStateOf(false) }

    Surface(
        onClick = onClickPlay,
        modifier = Modifier
            .fillMaxWidth()
            .pointerHoverIcon(PointerIcon.Hand)
            .tvActiveState { active ->
                isActive = active
                if (active) onHoverSelect()
            },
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
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f)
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
                color = if (isActive) Color.Black.copy(alpha = 0.65f) else TvPalette.TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.width(24.dp)
            )
            DesktopChannelLogoTile(channel = channel, controller = controller, sizeDp = 38, inverted = isActive)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = channel.name,
                        color = if (isActive) Color.Black else Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (channel.hasCatchup) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (isActive) Color.Black.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.14f))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = s.liveTvArchiveBadge,
                                color = if (isActive) Color.Black else Color.White,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                Text(
                    text = currentProgram?.let { "${formatEpochClockHm(it.startEpochSeconds)}  ${it.title}" }
                        ?: (channel.group ?: s.liveTvLiveBroadcast),
                    color = if (isActive) Color.Black.copy(alpha = 0.72f) else TvPalette.TextSecondary,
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
                            .background(if (isActive) Color.Black.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.16f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(frac)
                                .background(if (isActive) Color.Black else Color.White)
                        )
                    }
                }
            }

            // Direct Favorite toggle button
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable { onToggleFavorite() },
                contentAlignment = Alignment.Center
            ) {
                KelpIcon(
                    icon = KelpIconType.STAR,
                    color = when {
                        isFavorite && isActive -> Color.Black
                        isFavorite -> Color.White
                        isActive -> Color.Black.copy(alpha = 0.35f)
                        else -> Color.White.copy(alpha = 0.24f)
                    },
                    size = 14.dp
                )
            }

            // Direct Options button
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable { onOpenOptions() },
                contentAlignment = Alignment.Center
            ) {
                KelpIcon(
                    icon = KelpIconType.MORE_VERT,
                    color = if (isActive) Color.Black.copy(alpha = 0.7f) else TvPalette.TextMuted,
                    size = 14.dp
                )
            }
        }
    }
}

@Composable
private fun DesktopChannelLogoTile(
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
// NATIVE DESKTOP SOURCES MANAGER (Direct BasicTextField + Ctrl+V + Diagnostics)
// =============================================================================

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DesktopLiveSourcesManager(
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
    onStartAdd: (LiveTvSourceType) -> Unit,
    onStartEdit: (LiveTvSource) -> Unit,
    onToggleEnabled: (LiveTvSource) -> Unit,
    onRequestDelete: (LiveTvSource) -> Unit,
    onSaveM3u: (LiveTvSource?, String, String, String, Int, String) -> Unit,
    onSaveXtream: (LiveTvSource?, String, String, String, String, String, String, Int, String) -> Unit,
    onSaveEpg: (LiveTvSource?, String, String, Int, String) -> Unit,
    onCancelForm: () -> Unit,
    onRefreshAll: () -> Unit,
    onUnhideAllChannels: () -> Unit,
    onBackToGuide: () -> Unit
) {
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 52.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            DesktopLivePill(
                label = if (activeAddMode != null) s.liveTvBackToSources else s.liveTvBackToGuide,
                icon = KelpIconType.ARROW_LEFT,
                selected = false,
                onClick = { if (activeAddMode != null) onCancelForm() else onBackToGuide() }
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when {
                        activeAddMode == null -> s.liveTvManageSourcesTitle
                        editingSource != null -> "${s.liveTvEditSourceTitle}  •  ${editingSource.name}"
                        activeAddMode == LiveTvSourceType.M3U -> s.liveTvAddM3uFull
                        activeAddMode == LiveTvSourceType.XTREAM -> s.liveTvConnectXtreamFull
                        else -> s.liveTvAddEpgFull
                    },
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = when {
                        isLoading -> loadingStatus ?: s.liveTvDownloadingPlaylists
                        !errorMessage.isNullOrBlank() -> errorMessage
                        else -> s.liveTvActiveChannelsStats(channelsCount, sources.size)
                    },
                    color = TvPalette.TextSecondary,
                    fontSize = 12.sp
                )
            }
            if (activeAddMode == null) {
                if (hiddenChannelsCount > 0) {
                    DesktopLivePill(
                        label = "${s.liveTvShowHiddenChannels} ($hiddenChannelsCount)",
                        icon = KelpIconType.EYE,
                        selected = false,
                        onClick = onUnhideAllChannels
                    )
                }
                DesktopLivePill(
                    label = if (isLoading) s.commonLoadingEllipsis else s.liveTvRefreshAllNow,
                    icon = KelpIconType.REFRESH,
                    selected = false,
                    onClick = onRefreshAll
                )
            }
        }

        if (activeAddMode == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DesktopLivePill(
                    label = s.liveTvAddM3uFull,
                    icon = KelpIconType.PLUS,
                    selected = true,
                    onClick = { onStartAdd(LiveTvSourceType.M3U) }
                )
                DesktopLivePill(
                    label = s.liveTvConnectXtreamFull,
                    icon = KelpIconType.LINK,
                    selected = false,
                    onClick = { onStartAdd(LiveTvSourceType.XTREAM) }
                )
                DesktopLivePill(
                    label = s.liveTvAddEpgFull,
                    icon = KelpIconType.TIMELINE_LIST,
                    selected = false,
                    onClick = { onStartAdd(LiveTvSourceType.EPG) }
                )
            }

            if (sources.isEmpty()) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(s.liveTvNoSourcesAdded, color = TvPalette.TextSecondary, fontSize = 14.sp)
                }
            } else {
                DesktopLazyColumn(
                    modifier = Modifier.weight(1f).width(860.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 20.dp)
                ) {
                    itemsIndexed(sources, key = { i, src -> "dt_src_${src.id}_$i" }) { _, src ->
                        val diag = diagnostics[src.id]
                        val diagLine = formatDesktopSourceDiag(src, diag, s)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            KelpIcon(icon = KelpIconType.LIVE_TV, color = if (src.enabled) Color.White else TvPalette.TextMuted, size = 20.dp)
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = src.name,
                                        color = if (src.enabled) Color.White else TvPalette.TextMuted,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color.White.copy(alpha = 0.12f))
                                            .padding(horizontal = 6.dp, vertical = 1.dp)
                                    ) {
                                        Text(src.type.name, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                    if (!src.enabled) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color.White.copy(alpha = 0.08f))
                                                .padding(horizontal = 6.dp, vertical = 1.dp)
                                        ) {
                                            Text(s.liveTvSourceDisabledBadge, color = TvPalette.TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                                Text(
                                    text = diagLine,
                                    color = TvPalette.TextSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = src.url,
                                    color = TvPalette.TextMuted,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            DesktopLivePill(
                                label = if (src.enabled) s.commonEnabled else s.commonDisabled,
                                selected = src.enabled,
                                compact = true,
                                onClick = { onToggleEnabled(src) }
                            )
                            DesktopLivePill(
                                label = s.commonEdit,
                                icon = KelpIconType.EDIT,
                                selected = false,
                                compact = true,
                                onClick = { onStartEdit(src) }
                            )
                            DesktopLivePill(
                                label = s.commonDelete,
                                icon = KelpIconType.TRASH,
                                selected = false,
                                compact = true,
                                onClick = { onRequestDelete(src) }
                            )
                        }
                    }
                }
            }
        } else {
            // Native Inline BasicTextField Form
            var name by remember(activeAddMode, editingSource?.id) {
                mutableStateOf(
                    editingSource?.name ?: when (activeAddMode) {
                        LiveTvSourceType.M3U -> "M3U Playlist"
                        LiveTvSourceType.XTREAM -> "Xtream TV"
                        LiveTvSourceType.EPG -> "XMLTV EPG"
                    }
                )
            }
            var url by remember(activeAddMode, editingSource?.id) { mutableStateOf(editingSource?.url.orEmpty()) }
            var epgUrl by remember(activeAddMode, editingSource?.id) { mutableStateOf(editingSource?.epgUrlOverride.orEmpty()) }
            var user by remember(activeAddMode, editingSource?.id) { mutableStateOf(editingSource?.username.orEmpty()) }
            var pass by remember(activeAddMode, editingSource?.id) { mutableStateOf(editingSource?.password.orEmpty()) }
            var ua by remember(activeAddMode, editingSource?.id) { mutableStateOf(editingSource?.userAgent.orEmpty()) }
            var shift by remember(activeAddMode, editingSource?.id) { mutableIntStateOf(editingSource?.epgShiftMinutes ?: 0) }
            var fmt by remember(activeAddMode, editingSource?.id) { mutableStateOf(editingSource?.xtreamOutputFormat ?: "ts") }

            Column(
                modifier = Modifier
                    .width(720.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.04f))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                DesktopFormTextField(
                    label = s.liveTvSourceName,
                    value = name,
                    placeholder = s.liveTvSourceNameOptional,
                    onValueChange = { name = it }
                )
                DesktopFormTextField(
                    label = when (activeAddMode) {
                        LiveTvSourceType.M3U -> s.liveTvM3uUrlTitle
                        LiveTvSourceType.XTREAM -> s.liveTvXtreamUrlTitle
                        LiveTvSourceType.EPG -> s.liveTvEpgUrlTitle
                    },
                    value = url,
                    placeholder = if (activeAddMode == LiveTvSourceType.XTREAM) s.liveTvServerUrlPlaceholder else s.liveTvUrlPlaceholder,
                    onValueChange = { url = it },
                    onPaste = { clipboard.getText()?.text?.trim()?.let { url = it } },
                    pasteLabel = s.commonPasteCtrlV
                )
                if (activeAddMode == LiveTvSourceType.M3U) {
                    DesktopFormTextField(
                        label = s.liveTvOptionalEpgTitle,
                        value = epgUrl,
                        placeholder = s.liveTvAutoFromM3u,
                        onValueChange = { epgUrl = it },
                        onPaste = { clipboard.getText()?.text?.trim()?.let { epgUrl = it } },
                        pasteLabel = s.commonPaste
                    )
                }
                if (activeAddMode == LiveTvSourceType.XTREAM) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DesktopFormTextField(
                            label = s.liveTvUsername,
                            value = user,
                            placeholder = s.liveTvUsername,
                            onValueChange = { user = it },
                            modifier = Modifier.weight(1f)
                        )
                        DesktopFormTextField(
                            label = s.liveTvPassword,
                            value = pass,
                            placeholder = s.liveTvPassword,
                            isSecret = true,
                            onValueChange = { pass = it },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(s.liveTvXtreamFormatTitle, color = TvPalette.TextSecondary, fontSize = 13.sp)
                        DesktopLivePill(
                            label = "MPEG-TS (.ts)",
                            selected = !fmt.equals("m3u8", ignoreCase = true),
                            compact = true,
                            onClick = { fmt = "ts" }
                        )
                        DesktopLivePill(
                            label = "HLS (.m3u8)",
                            selected = fmt.equals("m3u8", ignoreCase = true),
                            compact = true,
                            onClick = { fmt = "m3u8" }
                        )
                    }
                    DesktopFormTextField(
                        label = s.liveTvXtreamEpgOverrideTitle,
                        value = epgUrl,
                        placeholder = s.liveTvXtreamEpgOverrideHint,
                        onValueChange = { epgUrl = it },
                        onPaste = { clipboard.getText()?.text?.trim()?.let { epgUrl = it } },
                        pasteLabel = s.commonPaste
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    DesktopFormTextField(
                        label = s.liveTvUserAgentTitle,
                        value = ua,
                        placeholder = s.liveTvUserAgentOptional,
                        onValueChange = { ua = it },
                        modifier = Modifier.weight(1f)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(s.liveTvEpgShiftTitle, color = TvPalette.TextSecondary, fontSize = 12.sp)
                        DesktopLivePill(
                            label = s.liveTvEpgShiftValue(shift),
                            icon = KelpIconType.CLOCK,
                            selected = shift != 0,
                            compact = true,
                            onClick = {
                                val i = DESKTOP_EPG_SHIFT_PRESETS.indexOf(shift)
                                shift = DESKTOP_EPG_SHIFT_PRESETS[(i + 1) % DESKTOP_EPG_SHIFT_PRESETS.size]
                            }
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DesktopLivePill(
                        label = s.commonCancel,
                        selected = false,
                        onClick = onCancelForm
                    )
                    DesktopLivePill(
                        label = s.commonSave,
                        icon = KelpIconType.CHECK,
                        selected = true,
                        onClick = {
                            when (activeAddMode) {
                                LiveTvSourceType.M3U -> if (url.isNotBlank()) onSaveM3u(editingSource, name, url, epgUrl, shift, ua)
                                LiveTvSourceType.XTREAM -> if (url.isNotBlank() && user.isNotBlank() && pass.isNotBlank()) {
                                    onSaveXtream(editingSource, name, url, user, pass, fmt, epgUrl, shift, ua)
                                }
                                LiveTvSourceType.EPG -> if (url.isNotBlank()) onSaveEpg(editingSource, name, url, shift, ua)
                            }
                        }
                    )
                }
            }
        }
    }
}

// =============================================================================
// DESKTOP MODALS & SHARED CONTROLS
// =============================================================================

@Composable
private fun DesktopProgramDetailModal(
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.78f))
            .clickable { onDismiss() },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(600.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF101010))
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                .clickable(enabled = false) {}
                .padding(26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "${channel.name}  •  ${formatEpochClockHm(program.startEpochSeconds)}–${formatEpochClockHm(program.stopEpochSeconds)} (${program.durationMinutes} min)",
                color = TvPalette.TextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = program.title,
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )
            val meta = listOfNotNull(program.subtitle, program.category, program.episodeNum, program.rating)
                .filter { it.isNotBlank() }
                .joinToString("  •  ")
            if (meta.isNotBlank()) {
                Text(meta, color = TvPalette.TextSecondary, fontSize = 13.sp)
            }
            if (!program.description.isNullOrBlank()) {
                Text(
                    text = program.description!!,
                    color = Color.White.copy(alpha = 0.86f),
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            }
            val notice = when {
                isPast && !canArchive -> s.liveTvProgramEndedNoArchive
                !isRunning && !isPast -> s.liveTvProgramNotStartedYet
                else -> null
            }
            if (notice != null) {
                Text(notice, color = TvPalette.TextMuted, fontSize = 12.sp)
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DesktopLivePill(
                    label = when {
                        isRunning -> s.liveTvStartLive
                        canArchive -> s.liveTvPlayFromArchive
                        else -> s.liveTvSwitchToChannel
                    },
                    icon = if (canArchive) KelpIconType.ARCHIVE else KelpIconType.PLAY,
                    selected = true,
                    onClick = if (canArchive) onPlayArchive else onPlayLive
                )
                DesktopLivePill(
                    label = s.commonClose,
                    icon = KelpIconType.CLOSE,
                    selected = false,
                    onClick = onDismiss
                )
            }
        }
    }
}

@Composable
private fun DesktopChannelOptionsModal(
    s: KelpStrings,
    channel: LiveChannel,
    liveTvState: LiveTvViewState,
    onPlayLive: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAssignEpgChannel: (String?) -> Unit,
    onSetShiftMinutes: (Int) -> Unit,
    onHideChannel: () -> Unit,
    onDismiss: () -> Unit
) {
    val pref = liveTvState.channelPreferences[channel.preferenceKey]
    val isFav = pref?.isFavorite == true
    val curShift = pref?.epgShiftMinutes ?: 0
    val curOverride = pref?.epgOverrideChannelId
    var epgFilter by remember { mutableStateOf("") }

    val filteredEpgMeta = remember(liveTvState.epgChannelsMeta, epgFilter) {
        val q = epgFilter.trim().lowercase()
        liveTvState.epgChannelsMeta
            .filter { q.isEmpty() || it.primaryLabel.lowercase().contains(q) || it.id.lowercase().contains(q) }
            .sortedBy { it.primaryLabel.lowercase() }
            .take(80)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.78f))
            .clickable { onDismiss() },
        contentAlignment = Alignment.CenterEnd
    ) {
        Column(
            modifier = Modifier
                .width(440.dp)
                .fillMaxHeight()
                .background(Color(0xFF0E0E0E))
                .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)))
                .clickable(enabled = false) {}
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(channel.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(channel.group ?: s.liveTvChannelOptionsTitle, color = TvPalette.TextSecondary, fontSize = 12.sp)
                }
                DesktopLivePill(label = s.commonClose, icon = KelpIconType.CLOSE, selected = false, compact = true, onClick = onDismiss)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DesktopLivePill(label = s.liveTvStartLive, icon = KelpIconType.PLAY, selected = true, compact = true, onClick = onPlayLive)
                DesktopLivePill(
                    label = if (isFav) s.liveTvRemoveFromFavorites else s.liveTvAddToFavorites,
                    icon = KelpIconType.STAR,
                    selected = isFav,
                    compact = true,
                    onClick = onToggleFavorite
                )
                DesktopLivePill(label = s.liveTvHideChannel, icon = KelpIconType.EYE_OFF, selected = false, compact = true, onClick = onHideChannel)
            }

            // EPG Shift Selector
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${s.liveTvEpgShiftTitle}: ${s.liveTvEpgShiftValue(curShift)}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                DesktopLazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(DESKTOP_EPG_SHIFT_PRESETS, key = { _, m -> "dt_sh_$m" }) { _, mins ->
                        DesktopLivePill(
                            label = s.liveTvEpgShiftValue(mins),
                            selected = curShift == mins,
                            compact = true,
                            onClick = { onSetShiftMinutes(mins) }
                        )
                    }
                }
            }

            // Manual EPG Channel Override
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(s.liveTvEpgMapChannelTitle, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                DesktopLiveSearchBox(
                    value = epgFilter,
                    placeholder = s.navSearch,
                    onValueChange = { epgFilter = it },
                    modifier = Modifier.fillMaxWidth()
                )
                DesktopLazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    item(key = "epg_auto") {
                        DesktopChoiceRow(
                            title = s.liveTvEpgMapAuto,
                            subtitle = channel.epgId ?: channel.name,
                            selected = curOverride == null,
                            onClick = { onAssignEpgChannel(null) }
                        )
                    }
                    itemsIndexed(filteredEpgMeta, key = { i, m -> "dt_em_${m.id}_$i" }) { _, meta ->
                        DesktopChoiceRow(
                            title = meta.primaryLabel,
                            subtitle = meta.id,
                            selected = curOverride == meta.id,
                            onClick = { onAssignEpgChannel(meta.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopChoiceRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    var active by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .pointerHoverIcon(PointerIcon.Hand)
            .tvActiveState { active = it },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.04f),
            focusedContainerColor = Color.White,
            contentColor = Color.White,
            focusedContentColor = Color.Black
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = if (active) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = if (active) Color.Black.copy(alpha = 0.65f) else TvPalette.TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (selected) {
                KelpIcon(icon = KelpIconType.CHECK, color = if (active) Color.Black else Color.White, size = 14.dp)
            }
        }
    }
}

@Composable
private fun DesktopConfirmModal(
    title: String,
    body: String,
    confirmLabel: String,
    cancelLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.80f))
            .clickable { onDismiss() },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(480.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF101010))
                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
                .clickable(enabled = false) {}
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(body, color = TvPalette.TextSecondary, fontSize = 14.sp, lineHeight = 20.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DesktopLivePill(label = cancelLabel, selected = true, onClick = onDismiss)
                DesktopLivePill(label = confirmLabel, icon = KelpIconType.TRASH, selected = false, onClick = onConfirm)
            }
        }
    }
}

@Composable
private fun DesktopLiveSearchBox(
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        KelpIcon(icon = KelpIconType.SEARCH, color = TvPalette.TextSecondary, size = 14.dp)
        Box(modifier = Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(placeholder, color = TvPalette.TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                cursorBrush = SolidColor(Color.White),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (value.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable { onValueChange("") },
                contentAlignment = Alignment.Center
            ) {
                KelpIcon(icon = KelpIconType.CLOSE, color = TvPalette.TextSecondary, size = 12.dp)
            }
        }
    }
}

@Composable
private fun DesktopFormTextField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    isSecret: Boolean = false,
    onPaste: (() -> Unit)? = null,
    pasteLabel: String = ""
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = TvPalette.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.07f))
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(modifier = Modifier.weight(1f)) {
                if (value.isEmpty()) {
                    Text(placeholder, color = TvPalette.TextMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                    cursorBrush = SolidColor(Color.White),
                    visualTransformation = if (isSecret) PasswordVisualTransformation() else VisualTransformation.None,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (onPaste != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.12f))
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { onPaste() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(pasteLabel, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DesktopLivePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: KelpIconType? = null,
    compact: Boolean = false
) {
    var isActive by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        modifier = modifier
            .height(if (compact) 32.dp else 36.dp)
            .pointerHoverIcon(PointerIcon.Hand)
            .tvActiveState { isActive = it },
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
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = if (compact) 11.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (icon != null) {
                KelpIcon(
                    icon = icon,
                    color = if (isActive) Color.Black else Color.White,
                    size = if (compact) 13.dp else 14.dp
                )
            }
            Text(
                text = label,
                color = if (isActive) Color.Black else Color.White,
                fontSize = if (compact) 12.sp else 13.sp,
                fontWeight = if (selected || isActive) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

private fun formatDesktopDayOffset(dayOffset: Int, s: KelpStrings): String = when (dayOffset) {
    -1 -> s.liveTvDayYesterday
    0 -> s.liveTvDayToday
    1 -> s.liveTvDayTomorrow
    else -> formatEpochDayShort(localMidnightEpochSeconds(dayOffset) + 12L * 3600L)
}

private fun formatDesktopSourceDiag(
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
