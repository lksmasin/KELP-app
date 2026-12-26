package page.kelp.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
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

private enum class LiveSourceFormMode {
    NONE, M3U, XTREAM, EPG
}

private val MOBILE_EPG_SHIFT_PRESETS = listOf(-180, -120, -60, -30, 0, 30, 60, 120, 180)
private const val MOBILE_TIMELINE_DP_PER_MIN = 3.6f

/**
 * Redesigned Mobile & Tablet Live TV & EPG Screen.
 *
 * - Strictly OLED `#000000` + monochrome `#FFFFFF`/`#000000` inversion, zero dimming, touch-first.
 * - Live ticking clock via `controller.nowEpochSeconds` + fuzzy/override EPG via `controller.resolveProgramsForChannel`.
 * - Inline live search (`MobileTextFieldBox`), smart groups (`Oblíbené`, `Naposledy`, `Všechny kanály`, groups).
 * - Guide mode: Phone cards + rich EPG ModalBottomSheet (day picker, auto-scroll to running program, channel options);
 *   Tablet (`MEDIUM` / `EXPANDED`) 2-column split (channels left + live EPG right).
 * - 2D EPG Timeline Grid mode on both Phone & Tablet with `Teď` jump, day selector, and vertical white "Now" line.
 * - Sources sheet with per-source diagnostics, Edit, Enable/Disable, Xtream TS/HLS, EPG shift, and delete confirmation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileLiveTvScreen(
    controller: KelpAppController,
    layoutClass: MobileLayoutClass
) {
    val s = LocalKelpStrings.current
    val liveState by controller.liveTvState.collectAsState()
    val nowSec by controller.nowEpochSeconds.collectAsState()

    val prefs = liveState.channelPreferences
    val isTimelineMode = liveState.isTimelineMode
    val isTablet = layoutClass != MobileLayoutClass.COMPACT
    val horizontalPad = if (isTablet) 24.dp else 16.dp

    var showSourcesSheet by remember { mutableStateOf(false) }
    var formMode by remember { mutableStateOf(LiveSourceFormMode.NONE) }
    var editingSource by remember { mutableStateOf<LiveTvSource?>(null) }
    var pendingDeleteSource by remember { mutableStateOf<LiveTvSource?>(null) }

    var selectedChannelForSheet by remember { mutableStateOf<LiveChannel?>(null) }
    var tabletSelectedChannelId by remember { mutableStateOf<String?>(null) }
    var selectedProgramDetail by remember { mutableStateOf<Pair<LiveChannel, EpgProgram>?>(null) }
    var channelOptionsTarget by remember { mutableStateOf<LiveChannel?>(null) }
    var selectedDayOffset by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        controller.refreshLiveClockNow()
    }

    val hiddenChannelsCount = remember(liveState.channels, prefs) {
        liveState.channels.count { prefs[it.preferenceKey]?.isHidden == true }
    }
    val hasFavorites = remember(liveState.channels, prefs) {
        liveState.channels.any { prefs[it.preferenceKey]?.isFavorite == true && prefs[it.preferenceKey]?.isHidden != true }
    }
    val hasRecent = remember(liveState.channels, prefs) {
        liveState.channels.any { (prefs[it.preferenceKey]?.lastWatchedAtMs ?: 0L) > 0L && prefs[it.preferenceKey]?.isHidden != true }
    }
    val groups = remember(liveState.channels, liveState.hiddenGroups, hasFavorites, hasRecent) {
        buildList {
            if (hasFavorites) add(LiveTvViewState.FAVORITES_GROUP)
            if (hasRecent) add(LiveTvViewState.RECENT_GROUP)
            add(LiveTvViewState.ALL_CHANNELS_GROUP)
            addAll(
                liveState.channels
                    .mapNotNull { it.group?.takeIf { g -> g.isNotBlank() && g !in liveState.hiddenGroups } }
                    .distinct()
            )
        }
    }

    val visibleChannels = remember(
        liveState.channels,
        liveState.selectedGroup,
        liveState.searchQuery,
        liveState.channelPreferences,
        liveState.hiddenGroups,
        liveState.epgByChannel,
        nowSec / 60L
    ) {
        controller.getVisibleLiveChannels(liveState)
    }

    val tabletActiveChannel = remember(visibleChannels, tabletSelectedChannelId) {
        visibleChannels.firstOrNull { it.id == tabletSelectedChannelId } ?: visibleChannels.firstOrNull()
    }

    LaunchedEffect(tabletActiveChannel?.id, selectedChannelForSheet?.id) {
        val ch = selectedChannelForSheet ?: if (isTablet) tabletActiveChannel else null
        if (ch != null) controller.fetchXtreamShortEpgIfMissing(ch)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MobilePalette.Background),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Search Bar (when channels exist)
        if (liveState.channels.isNotEmpty()) {
            Box(modifier = Modifier.padding(horizontal = horizontalPad)) {
                MobileTextFieldBox(
                    value = liveState.searchQuery,
                    onValueChange = { controller.setLiveTvSearchQuery(it) },
                    placeholder = s.liveTvSearchPlaceholder,
                    trailing = if (liveState.searchQuery.isNotEmpty()) {
                        {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .clickable { controller.setLiveTvSearchQuery("") },
                                contentAlignment = Alignment.Center
                            ) {
                                KelpIcon(icon = KelpIconType.CLOSE, color = MobilePalette.TextSecondary, size = 14.dp)
                            }
                        }
                    } else null
                )
            }
        }

        // Top Actions + Group Pills
        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPad),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (liveState.channels.isNotEmpty()) {
                item(key = "mob_ltv_view") {
                    MobilePill(
                        text = if (isTimelineMode) s.liveTvViewGuide else s.liveTvViewTimeline,
                        selected = isTimelineMode,
                        icon = if (isTimelineMode) KelpIconType.TIMELINE_LIST else KelpIconType.EPG_GRID,
                        onClick = { controller.toggleLiveTvTimelineMode() }
                    )
                }
            }
            item(key = "mob_ltv_sources") {
                MobilePill(
                    text = s.liveTvSourcesButton(liveState.sources.size),
                    selected = false,
                    icon = KelpIconType.SLIDERS,
                    onClick = {
                        editingSource = null
                        formMode = LiveSourceFormMode.NONE
                        showSourcesSheet = true
                    }
                )
            }
            if (liveState.sources.isNotEmpty()) {
                item(key = "mob_ltv_refresh") {
                    MobilePill(
                        text = if (liveState.isLoading) (liveState.loadingStatusText ?: s.commonLoadingEllipsis) else s.commonRefresh,
                        selected = false,
                        icon = KelpIconType.REFRESH,
                        onClick = { controller.refreshAllLiveTvSources(force = true) }
                    )
                }
            }
            items(groups, key = { "mob_ltv_grp_$it" }) { group ->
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
                MobilePill(
                    text = label,
                    selected = liveState.selectedGroup == group,
                    icon = icon,
                    onClick = { controller.selectLiveTvGroup(group) }
                )
            }
        }

        if (liveState.isLoading && liveState.channels.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPad)
                    .height(2.dp)
                    .background(Color.White.copy(alpha = 0.20f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(0.38f)
                        .background(Color.White)
                )
            }
        }

        // Main Content Area
        when {
            liveState.channels.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (liveState.isLoading) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                            Text(
                                text = liveState.loadingStatusText ?: s.liveTvLoadingShort,
                                color = MobilePalette.TextSecondary,
                                fontSize = 14.sp
                            )
                        } else {
                            KelpIcon(icon = KelpIconType.LIVE_TV, color = MobilePalette.TextMuted, size = 36.dp)
                            Text(
                                text = s.liveTvNoSourcesYet,
                                color = Color.White,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = liveState.errorMessage ?: s.liveTvEmptyMobilePrompt,
                                color = MobilePalette.TextSecondary,
                                fontSize = 13.sp
                            )
                            MobilePrimaryButton(
                                text = s.liveTvAddM3uBtn,
                                icon = KelpIconType.PLUS,
                                onClick = {
                                    editingSource = null
                                    formMode = LiveSourceFormMode.M3U
                                    showSourcesSheet = true
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            MobileSecondaryButton(
                                text = s.liveTvConnectXtreamBtn,
                                icon = KelpIconType.LINK,
                                onClick = {
                                    editingSource = null
                                    formMode = LiveSourceFormMode.XTREAM
                                    showSourcesSheet = true
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            MobileSecondaryButton(
                                text = s.liveTvAddEpgBtn,
                                icon = KelpIconType.TIMELINE_LIST,
                                onClick = {
                                    editingSource = null
                                    formMode = LiveSourceFormMode.EPG
                                    showSourcesSheet = true
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            visibleChannels.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(s.liveTvNoSearchMatches, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        MobileSecondaryButton(
                            text = s.commonClear,
                            icon = KelpIconType.CLOSE,
                            onClick = {
                                controller.setLiveTvSearchQuery("")
                                controller.selectLiveTvGroup(LiveTvViewState.ALL_CHANNELS_GROUP)
                            }
                        )
                    }
                }
            }

            isTimelineMode -> {
                // 2D EPG TIMELINE GRID (Phone & Tablet)
                MobileEpgTimelineGrid(
                    controller = controller,
                    s = s,
                    channels = visibleChannels,
                    liveState = liveState,
                    nowSec = nowSec,
                    selectedDayOffset = selectedDayOffset,
                    horizontalPad = horizontalPad,
                    onSelectDayOffset = { selectedDayOffset = it },
                    onOpenProgramDetail = { ch, prog -> selectedProgramDetail = ch to prog },
                    onPlayChannelLive = { ch -> controller.playLiveChannel(ch, channelPool = visibleChannels) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }

            isTablet -> {
                // TABLET 2-COLUMN SPLIT GUIDE
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPad),
                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .width(340.dp)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 4.dp)
                    ) {
                        itemsIndexed(visibleChannels, key = { idx, ch -> "tab_ch_${ch.id}_$idx" }) { idx, channel ->
                            val progs = remember(liveState.epgByChannel, liveState.channelPreferences, channel) {
                                controller.resolveProgramsForChannel(channel, liveState)
                            }
                            val currentProg = remember(progs, nowSec) { progs.firstOrNull { it.isRunningAt(nowSec) } }
                            val isFav = prefs[channel.preferenceKey]?.isFavorite == true
                            val isSelected = tabletActiveChannel?.id == channel.id

                            MobileLiveChannelCard(
                                channel = channel,
                                displayNumber = channel.channelNumber ?: (idx + 1),
                                currentProgram = currentProg,
                                nowSec = nowSec,
                                isFavorite = isFav,
                                isSelected = isSelected,
                                controller = controller,
                                s = s,
                                onCardClick = { tabletSelectedChannelId = channel.id },
                                onPlayClick = { controller.playLiveChannel(channel, channelPool = visibleChannels) },
                                onToggleFavorite = { controller.toggleLiveChannelFavorite(channel) }
                            )
                        }
                    }

                    tabletActiveChannel?.let { activeCh ->
                        MobileChannelEpgDetailPane(
                            channel = activeCh,
                            controller = controller,
                            liveState = liveState,
                            nowSec = nowSec,
                            selectedDayOffset = selectedDayOffset,
                            s = s,
                            onSelectDayOffset = { selectedDayOffset = it },
                            onPlayLive = { controller.playLiveChannel(activeCh, channelPool = visibleChannels) },
                            onOpenProgram = { prog -> selectedProgramDetail = activeCh to prog },
                            onOpenOptions = { channelOptionsTarget = activeCh },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                }
            }

            else -> {
                // PHONE CHANNEL LIST
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(visibleChannels, key = { idx, ch -> "mob_ch_${ch.id}_$idx" }) { idx, channel ->
                        val progs = remember(liveState.epgByChannel, liveState.channelPreferences, channel) {
                            controller.resolveProgramsForChannel(channel, liveState)
                        }
                        val currentProg = remember(progs, nowSec) { progs.firstOrNull { it.isRunningAt(nowSec) } }
                        val isFav = prefs[channel.preferenceKey]?.isFavorite == true

                        MobileLiveChannelCard(
                            channel = channel,
                            displayNumber = channel.channelNumber ?: (idx + 1),
                            currentProgram = currentProg,
                            nowSec = nowSec,
                            isFavorite = isFav,
                            isSelected = false,
                            controller = controller,
                            s = s,
                            onCardClick = { selectedChannelForSheet = channel },
                            onPlayClick = { controller.playLiveChannel(channel, channelPool = visibleChannels) },
                            onToggleFavorite = { controller.toggleLiveChannelFavorite(channel) }
                        )
                    }
                }
            }
        }
    }

    // =========================================================================
    // MODAL BOTTOM SHEETS
    // =========================================================================

    // 1. Phone Channel EPG & Actions Bottom Sheet
    selectedChannelForSheet?.let { ch ->
        ModalBottomSheet(
            onDismissRequest = { selectedChannelForSheet = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MobilePalette.Sheet,
            contentColor = Color.White
        ) {
            MobileChannelEpgDetailPane(
                channel = ch,
                controller = controller,
                liveState = liveState,
                nowSec = nowSec,
                selectedDayOffset = selectedDayOffset,
                s = s,
                onSelectDayOffset = { selectedDayOffset = it },
                onPlayLive = {
                    selectedChannelForSheet = null
                    controller.playLiveChannel(ch, channelPool = visibleChannels)
                },
                onOpenProgram = { prog -> selectedProgramDetail = ch to prog },
                onOpenOptions = { channelOptionsTarget = ch },
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.82f)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 6.dp)
            )
        }
    }

    // 2. Program Detail Bottom Sheet
    selectedProgramDetail?.let { (channel, program) ->
        val isRunning = program.isRunningAt(nowSec)
        val isPast = program.stopEpochSeconds <= nowSec
        val canArchive = isPast && channel.hasCatchup
        ModalBottomSheet(
            onDismissRequest = { selectedProgramDetail = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MobilePalette.Sheet,
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "${channel.name}  •  ${formatEpochClockHm(program.startEpochSeconds)}–${formatEpochClockHm(program.stopEpochSeconds)} (${program.durationMinutes} min)",
                    color = MobilePalette.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = program.title,
                    color = Color.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold
                )
                val meta = listOfNotNull(program.subtitle, program.category, program.episodeNum, program.rating)
                    .filter { it.isNotBlank() }
                    .joinToString("  •  ")
                if (meta.isNotBlank()) {
                    Text(meta, color = MobilePalette.TextSecondary, fontSize = 13.sp)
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
                    Text(notice, color = MobilePalette.TextMuted, fontSize = 12.sp)
                }
                MobilePrimaryButton(
                    text = when {
                        isRunning -> s.liveTvStartLive
                        canArchive -> s.liveTvPlayFromArchive
                        else -> s.liveTvSwitchToChannel
                    },
                    icon = if (canArchive) KelpIconType.ARCHIVE else KelpIconType.PLAY,
                    onClick = {
                        selectedProgramDetail = null
                        selectedChannelForSheet = null
                        if (canArchive) {
                            controller.playLiveChannel(channel, catchupProgram = program, channelPool = visibleChannels)
                        } else {
                            controller.playLiveChannel(channel, channelPool = visibleChannels)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
            }
        }
    }

    // 3. Channel Options Bottom Sheet (Favorite, EPG Override, Shift, Hide)
    channelOptionsTarget?.let { channel ->
        val pref = prefs[channel.preferenceKey]
        val isFav = pref?.isFavorite == true
        val curShift = pref?.epgShiftMinutes ?: 0
        val curOverride = pref?.epgOverrideChannelId
        var epgQuery by remember(channel.id) { mutableStateOf("") }
        val filteredEpgMeta = remember(liveState.epgChannelsMeta, epgQuery) {
            val q = epgQuery.trim().lowercase()
            liveState.epgChannelsMeta
                .filter { q.isEmpty() || it.primaryLabel.lowercase().contains(q) || it.id.lowercase().contains(q) }
                .sortedBy { it.primaryLabel.lowercase() }
                .take(60)
        }

        ModalBottomSheet(
            onDismissRequest = { channelOptionsTarget = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MobilePalette.Sheet,
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.80f)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(channel.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MobilePill(
                        text = if (isFav) s.liveTvRemoveFromFavorites else s.liveTvAddToFavorites,
                        selected = isFav,
                        icon = KelpIconType.STAR,
                        onClick = { controller.toggleLiveChannelFavorite(channel) }
                    )
                    MobilePill(
                        text = s.liveTvHideChannel,
                        selected = false,
                        icon = KelpIconType.EYE_OFF,
                        onClick = {
                            controller.setLiveChannelHidden(channel, true)
                            channelOptionsTarget = null
                            selectedChannelForSheet = null
                        }
                    )
                }

                Text("${s.liveTvEpgShiftTitle}: ${s.liveTvEpgShiftValue(curShift)}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(MOBILE_EPG_SHIFT_PRESETS, key = { "msh_$it" }) { mins ->
                        MobilePill(
                            text = s.liveTvEpgShiftValue(mins),
                            selected = curShift == mins,
                            onClick = { controller.setLiveChannelEpgShift(channel, mins) }
                        )
                    }
                }

                HorizontalDivider(color = MobilePalette.Divider)
                Text(s.liveTvEpgMapChannelTitle, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                MobileTextFieldBox(
                    value = epgQuery,
                    onValueChange = { epgQuery = it },
                    placeholder = s.navSearch
                )
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item(key = "mob_epg_auto") {
                        MobileSheetActionRow(
                            title = s.liveTvEpgMapAuto,
                            subtitle = channel.epgId ?: channel.name,
                            icon = KelpIconType.TIMELINE_LIST,
                            trailingIcon = if (curOverride == null) KelpIconType.CHECK else null,
                            onClick = { controller.setLiveChannelEpgOverride(channel, null) }
                        )
                    }
                    itemsIndexed(filteredEpgMeta, key = { i, m -> "mob_epg_m_${m.id}_$i" }) { _, meta ->
                        MobileSheetActionRow(
                            title = meta.primaryLabel,
                            subtitle = meta.id,
                            icon = KelpIconType.LIVE_TV,
                            trailingIcon = if (curOverride == meta.id) KelpIconType.CHECK else null,
                            onClick = { controller.setLiveChannelEpgOverride(channel, meta.id) }
                        )
                    }
                }
            }
        }
    }

    // 4. Sources Manager Sheet (Diagnostics, Edit, Enable/Disable, Confirmed Delete, Add/Edit Forms)
    if (showSourcesSheet) {
        val clipboard = LocalClipboardManager.current
        var nameInput by remember(formMode, editingSource?.id) { mutableStateOf(editingSource?.name.orEmpty()) }
        var urlInput by remember(formMode, editingSource?.id) { mutableStateOf(editingSource?.url.orEmpty()) }
        var epgUrlInput by remember(formMode, editingSource?.id) { mutableStateOf(editingSource?.epgUrlOverride.orEmpty()) }
        var userInput by remember(formMode, editingSource?.id) { mutableStateOf(editingSource?.username.orEmpty()) }
        var passInput by remember(formMode, editingSource?.id) { mutableStateOf(editingSource?.password.orEmpty()) }
        var uaInput by remember(formMode, editingSource?.id) { mutableStateOf(editingSource?.userAgent.orEmpty()) }
        var shiftInput by remember(formMode, editingSource?.id) { mutableIntStateOf(editingSource?.epgShiftMinutes ?: 0) }
        var xtreamFormatInput by remember(formMode, editingSource?.id) { mutableStateOf(editingSource?.xtreamOutputFormat ?: "ts") }

        ModalBottomSheet(
            onDismissRequest = {
                showSourcesSheet = false
                formMode = LiveSourceFormMode.NONE
                editingSource = null
                pendingDeleteSource = null
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MobilePalette.Sheet,
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (pendingDeleteSource != null) {
                    val target = pendingDeleteSource!!
                    Text(s.liveTvDeleteSourceConfirmTitle, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text(s.liveTvDeleteSourceConfirmBody(target.name), color = MobilePalette.TextSecondary, fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        MobileSecondaryButton(
                            text = s.commonCancel,
                            onClick = { pendingDeleteSource = null },
                            modifier = Modifier.weight(1f)
                        )
                        MobilePrimaryButton(
                            text = s.commonDelete,
                            icon = KelpIconType.TRASH,
                            onClick = {
                                controller.removeLiveTvSource(target.id)
                                pendingDeleteSource = null
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    Text(
                        text = when {
                            formMode == LiveSourceFormMode.NONE -> s.liveTvSourcesSheetTitle
                            editingSource != null -> "${s.liveTvEditSourceTitle}  •  ${editingSource!!.name}"
                            formMode == LiveSourceFormMode.M3U -> s.liveTvAddM3uBtn
                            formMode == LiveSourceFormMode.XTREAM -> s.liveTvConnectXtreamBtn
                            else -> s.liveTvAddEpgBtn
                        },
                        color = Color.White,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )

                    if (formMode == LiveSourceFormMode.NONE) {
                        if (liveState.sources.isEmpty()) {
                            Text(s.liveTvNoSourcesAdded, color = MobilePalette.TextSecondary, fontSize = 13.sp)
                        } else {
                            liveState.sources.forEach { src ->
                                val diag = liveState.sourceDiagnostics[src.id]
                                val diagLine = formatMobileSourceDiag(src, diag, s)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.White.copy(alpha = 0.06f))
                                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        KelpIcon(icon = KelpIconType.LIVE_TV, color = if (src.enabled) Color.White else MobilePalette.TextMuted, size = 18.dp)
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = src.name,
                                                color = if (src.enabled) Color.White else MobilePalette.TextMuted,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                            Text(
                                                text = "${src.type.name}  •  $diagLine",
                                                color = MobilePalette.TextSecondary,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        MobilePill(
                                            text = if (src.enabled) s.commonEnabled else s.commonDisabled,
                                            selected = src.enabled,
                                            onClick = { controller.toggleLiveTvSourceEnabled(src.id) }
                                        )
                                        MobilePill(
                                            text = s.commonEdit,
                                            selected = false,
                                            icon = KelpIconType.EDIT,
                                            onClick = {
                                                editingSource = src
                                                formMode = when (src.type) {
                                                    LiveTvSourceType.M3U -> LiveSourceFormMode.M3U
                                                    LiveTvSourceType.XTREAM -> LiveSourceFormMode.XTREAM
                                                    LiveTvSourceType.EPG -> LiveSourceFormMode.EPG
                                                }
                                            }
                                        )
                                        MobilePill(
                                            text = s.commonDelete,
                                            selected = false,
                                            icon = KelpIconType.TRASH,
                                            onClick = { pendingDeleteSource = src }
                                        )
                                    }
                                }
                            }
                        }

                        if (hiddenChannelsCount > 0) {
                            MobileSecondaryButton(
                                text = "${s.liveTvShowHiddenChannels} ($hiddenChannelsCount)",
                                icon = KelpIconType.EYE,
                                onClick = {
                                    liveState.channels.forEach { ch ->
                                        if (prefs[ch.preferenceKey]?.isHidden == true) {
                                            controller.setLiveChannelHidden(ch, false)
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        HorizontalDivider(color = MobilePalette.Divider)
                        MobileSecondaryButton(
                            text = s.liveTvAddM3uBtn,
                            icon = KelpIconType.PLUS,
                            onClick = {
                                editingSource = null
                                formMode = LiveSourceFormMode.M3U
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        MobileSecondaryButton(
                            text = s.liveTvConnectXtreamBtn,
                            icon = KelpIconType.LINK,
                            onClick = {
                                editingSource = null
                                formMode = LiveSourceFormMode.XTREAM
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        MobileSecondaryButton(
                            text = s.liveTvAddEpgBtn,
                            icon = KelpIconType.TIMELINE_LIST,
                            onClick = {
                                editingSource = null
                                formMode = LiveSourceFormMode.EPG
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        MobileTextFieldBox(
                            value = nameInput,
                            onValueChange = { nameInput = it },
                            placeholder = s.liveTvSourceNameOptional
                        )
                        MobileTextFieldBox(
                            value = urlInput,
                            onValueChange = { urlInput = it },
                            placeholder = if (formMode == LiveSourceFormMode.XTREAM) s.liveTvServerUrlPlaceholder else s.liveTvUrlPlaceholder,
                            trailing = {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.White.copy(alpha = 0.12f))
                                        .clickable { clipboard.getText()?.text?.trim()?.let { urlInput = it } }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(s.commonPaste, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        )
                        if (formMode == LiveSourceFormMode.M3U) {
                            MobileTextFieldBox(
                                value = epgUrlInput,
                                onValueChange = { epgUrlInput = it },
                                placeholder = s.liveTvOptionalEpgTitle
                            )
                        }
                        if (formMode == LiveSourceFormMode.XTREAM) {
                            MobileTextFieldBox(
                                value = userInput,
                                onValueChange = { userInput = it },
                                placeholder = s.liveTvUsername
                            )
                            MobileTextFieldBox(
                                value = passInput,
                                onValueChange = { passInput = it },
                                placeholder = s.liveTvPassword,
                                isSecret = true
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(s.liveTvXtreamFormatTitle, color = MobilePalette.TextSecondary, fontSize = 12.sp)
                                MobilePill(
                                    text = "TS",
                                    selected = !xtreamFormatInput.equals("m3u8", ignoreCase = true),
                                    onClick = { xtreamFormatInput = "ts" }
                                )
                                MobilePill(
                                    text = "HLS (.m3u8)",
                                    selected = xtreamFormatInput.equals("m3u8", ignoreCase = true),
                                    onClick = { xtreamFormatInput = "m3u8" }
                                )
                            }
                            MobileTextFieldBox(
                                value = epgUrlInput,
                                onValueChange = { epgUrlInput = it },
                                placeholder = s.liveTvXtreamEpgOverrideTitle
                            )
                        }
                        MobileTextFieldBox(
                            value = uaInput,
                            onValueChange = { uaInput = it },
                            placeholder = s.liveTvUserAgentOptional
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(s.liveTvEpgShiftTitle, color = MobilePalette.TextSecondary, fontSize = 12.sp)
                            MobilePill(
                                text = s.liveTvEpgShiftValue(shiftInput),
                                selected = shiftInput != 0,
                                icon = KelpIconType.CLOCK,
                                onClick = {
                                    val i = MOBILE_EPG_SHIFT_PRESETS.indexOf(shiftInput)
                                    shiftInput = MOBILE_EPG_SHIFT_PRESETS[(i + 1) % MOBILE_EPG_SHIFT_PRESETS.size]
                                }
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            MobileSecondaryButton(
                                text = s.commonBack,
                                onClick = {
                                    formMode = LiveSourceFormMode.NONE
                                    editingSource = null
                                },
                                modifier = Modifier.weight(1f)
                            )
                            MobilePrimaryButton(
                                text = s.commonSave,
                                icon = KelpIconType.CHECK,
                                onClick = {
                                    val edit = editingSource
                                    when (formMode) {
                                        LiveSourceFormMode.M3U -> if (urlInput.isNotBlank()) {
                                            if (edit != null) {
                                                controller.updateLiveTvSource(
                                                    edit.copy(
                                                        name = nameInput,
                                                        url = urlInput,
                                                        epgUrlOverride = epgUrlInput.takeIf { it.isNotBlank() },
                                                        epgShiftMinutes = shiftInput,
                                                        userAgent = uaInput.takeIf { it.isNotBlank() }
                                                    )
                                                )
                                            } else {
                                                controller.addLiveTvM3uSource(
                                                    name = nameInput,
                                                    urlOrPath = urlInput,
                                                    epgUrlOverride = epgUrlInput.takeIf { it.isNotBlank() },
                                                    epgShiftMinutes = shiftInput,
                                                    userAgent = uaInput.takeIf { it.isNotBlank() }
                                                )
                                            }
                                        }
                                        LiveSourceFormMode.XTREAM -> if (urlInput.isNotBlank() && userInput.isNotBlank() && passInput.isNotBlank()) {
                                            if (edit != null) {
                                                controller.updateLiveTvSource(
                                                    edit.copy(
                                                        name = nameInput,
                                                        url = urlInput,
                                                        username = userInput,
                                                        password = passInput,
                                                        xtreamOutputFormat = xtreamFormatInput,
                                                        epgUrlOverride = epgUrlInput.takeIf { it.isNotBlank() },
                                                        epgShiftMinutes = shiftInput,
                                                        userAgent = uaInput.takeIf { it.isNotBlank() }
                                                    )
                                                )
                                            } else {
                                                controller.addLiveTvXtreamSource(
                                                    name = nameInput,
                                                    serverUrl = urlInput,
                                                    username = userInput,
                                                    password = passInput,
                                                    outputFormat = xtreamFormatInput,
                                                    epgUrlOverride = epgUrlInput.takeIf { it.isNotBlank() },
                                                    epgShiftMinutes = shiftInput,
                                                    userAgent = uaInput.takeIf { it.isNotBlank() }
                                                )
                                            }
                                        }
                                        LiveSourceFormMode.EPG -> if (urlInput.isNotBlank()) {
                                            if (edit != null) {
                                                controller.updateLiveTvSource(
                                                    edit.copy(
                                                        name = nameInput,
                                                        url = urlInput,
                                                        epgShiftMinutes = shiftInput,
                                                        userAgent = uaInput.takeIf { it.isNotBlank() }
                                                    )
                                                )
                                            } else {
                                                controller.addLiveTvEpgSource(
                                                    name = nameInput,
                                                    epgUrl = urlInput,
                                                    epgShiftMinutes = shiftInput,
                                                    userAgent = uaInput.takeIf { it.isNotBlank() }
                                                )
                                            }
                                        }
                                        LiveSourceFormMode.NONE -> {}
                                    }
                                    formMode = LiveSourceFormMode.NONE
                                    editingSource = null
                                    showSourcesSheet = false
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

// =============================================================================
// REUSABLE CHANNEL CARD, EPG DETAIL PANE & 2D TIMELINE GRID (MOBILE)
// =============================================================================

@Composable
private fun MobileLiveChannelCard(
    channel: LiveChannel,
    displayNumber: Int,
    currentProgram: EpgProgram?,
    nowSec: Long,
    isFavorite: Boolean,
    isSelected: Boolean,
    controller: KelpAppController,
    s: KelpStrings,
    onCardClick: () -> Unit,
    onPlayClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val progFrac = currentProgram?.progressAt(nowSec)?.toFloat()?.coerceIn(0f, 1f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.06f))
            .border(
                width = 1.dp,
                color = if (isSelected) Color.White.copy(alpha = 0.36f) else Color.White.copy(alpha = 0.10f),
                shape = RoundedCornerShape(10.dp)
            )
            .clickable { onCardClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = displayNumber.toString(),
            color = MobilePalette.TextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(22.dp)
        )
        MobileChannelLogoTile(channel = channel, controller = controller, sizeDp = 40)

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = channel.name,
                    color = Color.White,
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
                            .background(Color.White.copy(alpha = 0.14f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(s.liveTvArchiveBadge, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Text(
                text = currentProgram?.let { "${formatEpochClockHm(it.startEpochSeconds)}  ${it.title}" }
                    ?: (channel.group ?: s.liveTvLiveBroadcast),
                color = MobilePalette.TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (progFrac != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(Color.White.copy(alpha = 0.16f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progFrac)
                            .background(Color.White)
                    )
                }
            }
        }

        // Favorite star tap target
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .clickable { onToggleFavorite() },
            contentAlignment = Alignment.Center
        ) {
            KelpIcon(
                icon = KelpIconType.STAR,
                color = if (isFavorite) Color.White else Color.White.copy(alpha = 0.24f),
                size = 16.dp
            )
        }

        // Instant Play button
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color.White)
                .clickable { onPlayClick() },
            contentAlignment = Alignment.Center
        ) {
            KelpIcon(icon = KelpIconType.PLAY, color = Color.Black, size = 16.dp)
        }
    }
}

@Composable
private fun MobileChannelEpgDetailPane(
    channel: LiveChannel,
    controller: KelpAppController,
    liveState: LiveTvViewState,
    nowSec: Long,
    selectedDayOffset: Int,
    s: KelpStrings,
    onSelectDayOffset: (Int) -> Unit,
    onPlayLive: () -> Unit,
    onOpenProgram: (EpgProgram) -> Unit,
    onOpenOptions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val epgListState = rememberLazyListState()
    val allPrograms = remember(liveState.epgByChannel, liveState.channelPreferences, liveState.sources, channel) {
        controller.resolveProgramsForChannel(channel, liveState)
    }
    val minDayOffset = remember(channel.catchupDays, allPrograms) {
        if (channel.hasCatchup) -(channel.catchupDays.coerceIn(1, 7))
        else if (allPrograms.any { it.startEpochSeconds < localMidnightEpochSeconds(0) }) -1
        else 0
    }
    val dayOffsets = remember(minDayOffset) { (minDayOffset..3).toList() }
    LaunchedEffect(dayOffsets) {
        if (selectedDayOffset !in dayOffsets) onSelectDayOffset(0)
    }

    val dayStart = localMidnightEpochSeconds(selectedDayOffset)
    val dayEnd = dayStart + 86_400L
    val dayPrograms = remember(allPrograms, dayStart, dayEnd) {
        allPrograms.filter { it.stopEpochSeconds > dayStart && it.startEpochSeconds < dayEnd }
    }

    LaunchedEffect(channel.id, selectedDayOffset, dayPrograms.size) {
        if (dayPrograms.isNotEmpty()) {
            val targetIdx = if (selectedDayOffset == 0) {
                dayPrograms.indexOfFirst { it.isRunningAt(nowSec) }
                    .takeIf { it >= 0 }
                    ?: dayPrograms.indexOfFirst { it.startEpochSeconds >= nowSec }.coerceAtLeast(0)
            } else 0
            epgListState.scrollToItem((targetIdx - 1).coerceAtLeast(0))
        }
    }

    val isFav = liveState.channelPreferences[channel.preferenceKey]?.isFavorite == true

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MobileChannelLogoTile(channel = channel, controller = controller, sizeDp = 46)
            Column(modifier = Modifier.weight(1f)) {
                Text(channel.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = buildList {
                    channel.group?.takeIf { it.isNotBlank() }?.let { add(it) }
                    if (channel.hasCatchup) add(s.liveTvCatchupDays(channel.catchupDays.coerceAtLeast(1)))
                }.joinToString("  •  ")
                if (meta.isNotBlank()) {
                    Text(meta, color = MobilePalette.TextSecondary, fontSize = 12.sp)
                }
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.09f))
                    .clickable { controller.toggleLiveChannelFavorite(channel) },
                contentAlignment = Alignment.Center
            ) {
                KelpIcon(icon = KelpIconType.STAR, color = if (isFav) Color.White else MobilePalette.TextMuted, size = 16.dp)
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.09f))
                    .clickable { onOpenOptions() },
                contentAlignment = Alignment.Center
            ) {
                KelpIcon(icon = KelpIconType.SLIDERS, color = Color.White, size = 16.dp)
            }
        }

        MobilePrimaryButton(
            text = s.liveTvStartLive,
            icon = KelpIconType.PLAY,
            onClick = onPlayLive,
            modifier = Modifier.fillMaxWidth()
        )

        // Day Selector Pills
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(dayOffsets, key = { "mob_day_$it" }) { offset ->
                MobilePill(
                    text = formatMobileDayOffset(offset, s),
                    selected = selectedDayOffset == offset,
                    onClick = { onSelectDayOffset(offset) }
                )
            }
        }

        HorizontalDivider(color = MobilePalette.Divider)

        if (dayPrograms.isEmpty()) {
            Text(
                text = if (liveState.epgByChannel.isEmpty()) s.liveTvNoEpgLoaded else s.liveTvNoEpgForChannelShort,
                color = MobilePalette.TextSecondary,
                fontSize = 13.sp
            )
        } else {
            LazyColumn(
                state = epgListState,
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(dayPrograms, key = { idx, p -> "mob_epg_${channel.id}_${p.startEpochSeconds}_$idx" }) { _, prog ->
                    val isNow = prog.isRunningAt(nowSec)
                    val isPast = prog.stopEpochSeconds <= nowSec
                    val canArchive = isPast && channel.hasCatchup
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isNow) Color.White else Color.White.copy(alpha = 0.06f))
                            .clickable { onOpenProgram(prog) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "${formatEpochClockHm(prog.startEpochSeconds)}–${formatEpochClockHm(prog.stopEpochSeconds)}",
                            color = if (isNow) Color.Black else MobilePalette.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = prog.title,
                                color = if (isNow) Color.Black else if (isPast && !canArchive) Color.White.copy(alpha = 0.56f) else Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sub = listOfNotNull(prog.category, prog.episodeNum, prog.description).firstOrNull { !it.isNullOrBlank() }
                            if (!sub.isNullOrBlank()) {
                                Text(
                                    text = sub,
                                    color = if (isNow) Color(0xFF333333) else MobilePalette.TextMuted,
                                    fontSize = 11.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (isNow) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color.Black)
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Text(s.liveTvLiveBadge, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            }
                        } else if (canArchive) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color.White.copy(alpha = 0.16f))
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Text(s.liveTvArchiveBadge, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileEpgTimelineGrid(
    controller: KelpAppController,
    s: KelpStrings,
    channels: List<LiveChannel>,
    liveState: LiveTvViewState,
    nowSec: Long,
    selectedDayOffset: Int,
    horizontalPad: androidx.compose.ui.unit.Dp,
    onSelectDayOffset: (Int) -> Unit,
    onOpenProgramDetail: (LiveChannel, EpgProgram) -> Unit,
    onPlayChannelLive: (LiveChannel) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val horizScroll = rememberScrollState()
    val dayStartSec = localMidnightEpochSeconds(selectedDayOffset)
    val dayEndSec = dayStartSec + 86_400L
    val totalTimelineDp = (24f * 60f * MOBILE_TIMELINE_DP_PER_MIN).dp
    val channelColWidth = 108.dp
    val dayOffsets = remember { listOf(-2, -1, 0, 1, 2) }

    fun scrollToNow() {
        val mins = ((nowSec - dayStartSec) / 60f - 25f).coerceIn(0f, 23f * 60f)
        val px = with(density) { (mins * MOBILE_TIMELINE_DP_PER_MIN).dp.toPx() }.roundToInt()
        scope.launch { horizScroll.animateScrollTo(px) }
    }

    LaunchedEffect(selectedDayOffset) {
        val target = if (selectedDayOffset == 0) nowSec else dayStartSec + 18L * 3600L
        val mins = ((target - dayStartSec) / 60f - 25f).coerceIn(0f, 23f * 60f)
        val px = with(density) { (mins * MOBILE_TIMELINE_DP_PER_MIN).dp.toPx() }.roundToInt()
        horizScroll.scrollTo(px)
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Day Pills + Jump to Now
        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPad),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item(key = "mg_now") {
                MobilePill(
                    text = s.liveTvJumpToNow,
                    selected = selectedDayOffset == 0,
                    icon = KelpIconType.CLOCK,
                    onClick = { if (selectedDayOffset != 0) onSelectDayOffset(0) else scrollToNow() }
                )
            }
            items(dayOffsets, key = { "mg_d_$it" }) { offset ->
                MobilePill(
                    text = formatMobileDayOffset(offset, s),
                    selected = selectedDayOffset == offset,
                    onClick = { onSelectDayOffset(offset) }
                )
            }
        }

        // Time Ruler
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPad),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.width(channelColWidth)) {
                Text(formatMobileDayOffset(selectedDayOffset, s), color = MobilePalette.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(horizScroll)
            ) {
                Box(modifier = Modifier.width(totalTimelineDp).height(18.dp)) {
                    for (halfHour in 0 until 48) {
                        val tickSec = dayStartSec + halfHour * 1800L
                        Text(
                            text = formatEpochClockHm(tickSec),
                            color = MobilePalette.TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.offset(x = (halfHour * 30f * MOBILE_TIMELINE_DP_PER_MIN).dp)
                        )
                    }
                }
            }
        }

        // Rows
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            itemsIndexed(channels, key = { idx, ch -> "mg_ch_${ch.id}_$idx" }) { _, channel ->
                val dayProgs = remember(liveState.epgByChannel, liveState.channelPreferences, channel, dayStartSec) {
                    controller.resolveProgramsForChannel(channel, liveState)
                        .filter { it.stopEpochSeconds > dayStartSec && it.startEpochSeconds < dayEndSec }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .width(channelColWidth)
                            .fillMaxHeight()
                            .padding(end = 6.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.05f))
                            .clickable { onPlayChannelLive(channel) }
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MobileChannelLogoTile(channel = channel, controller = controller, sizeDp = 28)
                        Text(
                            text = channel.name,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .horizontalScroll(horizScroll)
                    ) {
                        Box(modifier = Modifier.width(totalTimelineDp).fillMaxHeight()) {
                            if (dayProgs.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.White.copy(alpha = 0.03f))
                                        .padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Text(s.liveTvNoEpgForChannelShort, color = MobilePalette.TextMuted, fontSize = 11.sp)
                                }
                            } else {
                                dayProgs.forEach { prog ->
                                    val cStart = prog.startEpochSeconds.coerceIn(dayStartSec, dayEndSec)
                                    val cEnd = prog.stopEpochSeconds.coerceIn(dayStartSec, dayEndSec)
                                    val leftDp = (((cStart - dayStartSec) / 60f) * MOBILE_TIMELINE_DP_PER_MIN).dp
                                    val widthDp = ((((cEnd - cStart) / 60f) * MOBILE_TIMELINE_DP_PER_MIN) - 3f).coerceAtLeast(24f).dp
                                    val isRunning = prog.isRunningAt(nowSec)
                                    Box(
                                        modifier = Modifier
                                            .offset(x = leftDp)
                                            .width(widthDp)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (isRunning) Color.White else Color.White.copy(alpha = 0.06f))
                                            .border(
                                                1.dp,
                                                Color.White.copy(alpha = if (isRunning) 0.4f else 0.08f),
                                                RoundedCornerShape(6.dp)
                                            )
                                            .clickable { onOpenProgramDetail(channel, prog) }
                                            .padding(horizontal = 7.dp, vertical = 4.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Column {
                                            Text(
                                                text = prog.title,
                                                color = if (isRunning) Color.Black else Color.White,
                                                fontSize = 11.sp,
                                                fontWeight = if (isRunning) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = formatEpochClockHm(prog.startEpochSeconds),
                                                color = if (isRunning) Color.Black.copy(alpha = 0.65f) else MobilePalette.TextMuted,
                                                fontSize = 9.sp,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }

                            if (nowSec in dayStartSec..dayEndSec) {
                                val nowDp = (((nowSec - dayStartSec) / 60f) * MOBILE_TIMELINE_DP_PER_MIN).dp
                                Box(
                                    modifier = Modifier
                                        .offset(x = nowDp)
                                        .width(2.dp)
                                        .fillMaxHeight()
                                        .background(Color.White.copy(alpha = 0.9f))
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileChannelLogoTile(
    channel: LiveChannel,
    controller: KelpAppController,
    sizeDp: Int
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MobilePalette.Surface),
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
                    .padding(3.dp),
                fallbackContent = {
                    Text(
                        text = channel.name.take(2).uppercase(),
                        color = Color.White,
                        fontSize = (sizeDp * 0.30f).sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            )
        } else {
            Text(
                text = channel.name.take(2).uppercase(),
                color = Color.White,
                fontSize = (sizeDp * 0.30f).sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

private fun formatMobileDayOffset(dayOffset: Int, s: KelpStrings): String = when (dayOffset) {
    -1 -> s.liveTvDayYesterday
    0 -> s.liveTvDayToday
    1 -> s.liveTvDayTomorrow
    else -> formatEpochDayShort(localMidnightEpochSeconds(dayOffset) + 12L * 3600L)
}

private fun formatMobileSourceDiag(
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
