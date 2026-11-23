package page.kelp.mobile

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.model.EpgProgram
import page.kelp.core.model.LiveChannel
import page.kelp.core.model.LiveTvSourceType
import page.kelp.core.platform.currentTimeMillis
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpAsyncImage
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType
import page.kelp.ui.LiveTvViewState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class LiveSourceAddMode {
    NONE, M3U, XTREAM, EPG
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileLiveTvScreen(
    controller: KelpAppController,
    layoutClass: MobileLayoutClass
) {
    val s = LocalKelpStrings.current
    val liveState by controller.liveTvState.collectAsState()
    var showSourcesSheet by remember { mutableStateOf(false) }
    var addMode by remember { mutableStateOf(LiveSourceAddMode.NONE) }
    var selectedChannelForEpg by remember { mutableStateOf<LiveChannel?>(null) }

    val groups = remember(liveState.channels) {
        listOf(LiveTvViewState.ALL_CHANNELS_GROUP) + liveState.channels.mapNotNull { it.group?.takeIf { g -> g.isNotBlank() } }.distinct()
    }
    val visibleChannels = remember(liveState.channels, liveState.selectedGroup) {
        if (liveState.selectedGroup == LiveTvViewState.ALL_CHANNELS_GROUP) liveState.channels
        else liveState.channels.filter { it.group == liveState.selectedGroup }
    }

    val nowSec = currentTimeMillis() / 1000L
    val horizontalPad = if (layoutClass == MobileLayoutClass.COMPACT) 16.dp else 24.dp

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MobilePalette.Background),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Top Groups + Sources + Refresh
        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPad),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item(key = "ltv_sources_btn") {
                MobilePill(
                    text = s.liveTvSourcesButton(liveState.sources.size),
                    selected = false,
                    icon = KelpIconType.SLIDERS,
                    onClick = {
                        addMode = LiveSourceAddMode.NONE
                        showSourcesSheet = true
                    }
                )
            }
            if (liveState.sources.isNotEmpty()) {
                item(key = "ltv_refresh_btn") {
                    MobilePill(
                        text = if (liveState.isLoading) s.commonLoadingEllipsis else s.commonRefresh,
                        selected = false,
                        icon = KelpIconType.REFRESH,
                        onClick = { controller.refreshAllLiveTvSources() }
                    )
                }
            }
            items(groups, key = { "ltv_grp_$it" }) { group ->
                MobilePill(
                    text = if (group == LiveTvViewState.ALL_CHANNELS_GROUP) s.liveTvAllChannels else group,
                    selected = liveState.selectedGroup == group,
                    onClick = { controller.selectLiveTvGroup(group) }
                )
            }
        }

        if (liveState.channels.isEmpty()) {
            // Empty state with 3 direct add actions (matching DESIGN_SYSTEM.md)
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
                        Text(s.liveTvLoadingShort, color = MobilePalette.TextSecondary, fontSize = 14.sp)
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
                                addMode = LiveSourceAddMode.M3U
                                showSourcesSheet = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        MobileSecondaryButton(
                            text = s.liveTvConnectXtreamBtn,
                            icon = KelpIconType.LINK,
                            onClick = {
                                addMode = LiveSourceAddMode.XTREAM
                                showSourcesSheet = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        MobileSecondaryButton(
                            text = s.liveTvAddEpgBtn,
                            icon = KelpIconType.TIMELINE_LIST,
                            onClick = {
                                addMode = LiveSourceAddMode.EPG
                                showSourcesSheet = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(
                    items = visibleChannels,
                    key = { idx, ch -> "ch_${ch.id}_$idx" }
                ) { _, channel ->
                    val programs = remember(liveState.epgByChannel, channel) {
                        findChannelPrograms(liveState.epgByChannel, channel)
                    }
                    val currentProg = remember(programs, nowSec) {
                        programs.firstOrNull { it.isRunningAt(nowSec) }
                    }
                    val progFrac = currentProg?.progressAt(nowSec)?.toFloat()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
                            .clickable { selectedChannelForEpg = channel }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Channel logo / monogram box
                        Box(
                            modifier = Modifier
                                .size(42.dp)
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
                                    modifier = Modifier.fillMaxSize().padding(4.dp),
                                    fallbackContent = {
                                        Text(
                                            text = channel.name.take(2).uppercase(),
                                            color = Color.White,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                )
                            } else {
                                Text(
                                    text = channel.name.take(2).uppercase(),
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                                text = currentProg?.title ?: (channel.group ?: s.liveTvLiveBroadcast),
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

                        // Instant Play button
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                                .clickable { controller.playLiveChannel(channel) },
                            contentAlignment = Alignment.Center
                        ) {
                            KelpIcon(icon = KelpIconType.PLAY, color = Color.Black, size = 16.dp)
                        }
                    }
                }
            }
        }
    }

    // Channel Detail + EPG Timeline Sheet
    selectedChannelForEpg?.let { ch ->
        val programs = remember(liveState.epgByChannel, ch, nowSec) {
            findChannelPrograms(liveState.epgByChannel, ch)
                .filter { it.stopEpochSeconds >= nowSec - 12L * 3600L }
                .take(40)
        }
        ModalBottomSheet(
            onDismissRequest = { selectedChannelForEpg = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MobilePalette.Sheet,
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.78f)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(ch.name, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                MobilePrimaryButton(
                    text = s.liveTvStartLive,
                    icon = KelpIconType.PLAY,
                    onClick = {
                        selectedChannelForEpg = null
                        controller.playLiveChannel(ch)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                HorizontalDivider(color = MobilePalette.Divider)
                if (programs.isEmpty()) {
                    Text(
                        text = s.liveTvNoEpgForChannelShort,
                        color = MobilePalette.TextSecondary,
                        fontSize = 13.sp
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(programs, key = { idx, p -> "epg_${p.startEpochSeconds}_$idx" }) { _, prog ->
                            val isNow = prog.isRunningAt(nowSec)
                            val isPast = prog.stopEpochSeconds < nowSec
                            val canPlayArchive = isPast && ch.hasCatchup
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isNow) Color.White else Color.White.copy(alpha = 0.06f))
                                    .clickable(enabled = isNow || canPlayArchive) {
                                        selectedChannelForEpg = null
                                        if (canPlayArchive) {
                                            controller.playLiveChannel(ch, catchupProgram = prog)
                                        } else {
                                            controller.playLiveChannel(ch)
                                        }
                                    }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = formatEpgTimeRange(prog.startEpochSeconds, prog.stopEpochSeconds),
                                    color = if (isNow) Color.Black else MobilePalette.TextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = prog.title,
                                        color = if (isNow) Color.Black else Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (!prog.description.isNullOrBlank()) {
                                        Text(
                                            text = prog.description!!,
                                            color = if (isNow) Color(0xFF333333) else MobilePalette.TextMuted,
                                            fontSize = 11.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (canPlayArchive) {
                                    Text(s.liveTvArchiveBadge, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Live TV Sources Sheet (M3U / Xtream / XMLTV)
    if (showSourcesSheet) {
        val clipboard = LocalClipboardManager.current
        var nameInput by remember(addMode) { mutableStateOf("") }
        var urlInput by remember(addMode) { mutableStateOf("") }
        var userInput by remember(addMode) { mutableStateOf("") }
        var passInput by remember(addMode) { mutableStateOf("") }

        ModalBottomSheet(
            onDismissRequest = {
                showSourcesSheet = false
                addMode = LiveSourceAddMode.NONE
            },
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
                    text = when (addMode) {
                        LiveSourceAddMode.NONE -> s.liveTvSourcesSheetTitle
                        LiveSourceAddMode.M3U -> s.liveTvAddM3uBtn
                        LiveSourceAddMode.XTREAM -> s.liveTvConnectXtreamBtn
                        LiveSourceAddMode.EPG -> s.liveTvAddEpgBtn
                    },
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )

                if (addMode == LiveSourceAddMode.NONE) {
                    if (liveState.sources.isEmpty()) {
                        Text(s.liveTvNoSourcesAdded, color = MobilePalette.TextSecondary, fontSize = 13.sp)
                    } else {
                        liveState.sources.forEach { src ->
                            MobileSheetActionRow(
                                title = src.name,
                                subtitle = "${src.type.name}  •  ${src.url}",
                                icon = KelpIconType.LIVE_TV,
                                trailingIcon = KelpIconType.TRASH,
                                onClick = { controller.removeLiveTvSource(src.id) }
                            )
                        }
                    }
                    HorizontalDivider(color = MobilePalette.Divider)
                    MobileSecondaryButton(
                        text = s.liveTvAddM3uBtn,
                        icon = KelpIconType.PLUS,
                        onClick = { addMode = LiveSourceAddMode.M3U },
                        modifier = Modifier.fillMaxWidth()
                    )
                    MobileSecondaryButton(
                        text = s.liveTvConnectXtreamBtn,
                        icon = KelpIconType.LINK,
                        onClick = { addMode = LiveSourceAddMode.XTREAM },
                        modifier = Modifier.fillMaxWidth()
                    )
                    MobileSecondaryButton(
                        text = s.liveTvAddEpgBtn,
                        icon = KelpIconType.TIMELINE_LIST,
                        onClick = { addMode = LiveSourceAddMode.EPG },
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
                        placeholder = if (addMode == LiveSourceAddMode.XTREAM) s.liveTvServerUrlPlaceholder else s.liveTvUrlPlaceholder,
                        trailing = {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .clickable {
                                        clipboard.getText()?.text?.trim()?.let { urlInput = it }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(s.commonPaste, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    )
                    if (addMode == LiveSourceAddMode.XTREAM) {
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
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        MobileSecondaryButton(
                            text = s.commonBack,
                            onClick = { addMode = LiveSourceAddMode.NONE },
                            modifier = Modifier.weight(1f)
                        )
                        MobilePrimaryButton(
                            text = s.commonSave,
                            icon = KelpIconType.CHECK,
                            onClick = {
                                when (addMode) {
                                    LiveSourceAddMode.M3U -> controller.addLiveTvM3uSource(nameInput, urlInput)
                                    LiveSourceAddMode.XTREAM -> controller.addLiveTvXtreamSource(nameInput, urlInput, userInput, passInput)
                                    LiveSourceAddMode.EPG -> controller.addLiveTvEpgSource(nameInput, urlInput)
                                    LiveSourceAddMode.NONE -> {}
                                }
                                addMode = LiveSourceAddMode.NONE
                                showSourcesSheet = false
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

private fun findChannelPrograms(
    epgByChannel: Map<String, List<EpgProgram>>,
    channel: LiveChannel
): List<EpgProgram> {
    val keys = listOfNotNull(
        channel.epgId,
        channel.epgId?.lowercase(),
        channel.name,
        channel.name.lowercase()
    )
    for (k in keys) {
        epgByChannel[k]?.let { if (it.isNotEmpty()) return it }
    }
    return emptyList()
}

private fun formatEpgTimeRange(startSec: Long, endSec: Long): String {
    val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    return "${fmt.format(Date(startSec * 1000L))}–${fmt.format(Date(endSec * 1000L))}"
}
