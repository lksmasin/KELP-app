package page.kelp.mobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.ktor.client.HttpClient
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.KelpStrings
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.model.AppProfile
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.sync.SyncRunState
import page.kelp.core.sync.SyncStatusUiState
import page.kelp.ui.KelpAppIcon
import page.kelp.ui.KelpAsyncImage
import page.kelp.ui.KelpBrandLogo
import page.kelp.ui.KelpBrandMark
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType

/**
 * Pure OLED black palette aligned with `docs/DESIGN_SYSTEM.md`.
 * Monochrome high-contrast inversion everywhere; Crimson & MatchGreen strictly reserved for profile avatars & logo.
 */
object MobilePalette {
    val Background = Color(0xFF000000)
    val Chrome = Color(0xFF0A0A0A)
    val Sheet = Color(0xFF0E0E0E)
    val Elevated = Color(0xFF121212)
    val Card = Color(0xFF141414)
    val Surface = Color(0xFF181818)
    val Divider = Color(0xFF222222)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFB3B3B3)
    val TextMuted = Color(0xFF757575)
    val Crimson = Color(0xFFE50914)
    val MatchGreen = Color(0xFF46D369)
}

enum class MobileNavTab(val icon: KelpIconType) {
    HOME(KelpIconType.HOME),
    SEARCH(KelpIconType.SEARCH),
    LIVE_TV(KelpIconType.LIVE_TV),
    LIBRARY(KelpIconType.LIBRARY);

    fun localizedLabel(s: KelpStrings): String = when (this) {
        HOME -> s.navHome
        SEARCH -> s.navSearch
        LIVE_TV -> s.navLiveTv
        LIBRARY -> s.navLibrary
    }
}

enum class MobileLayoutClass {
    COMPACT, // Phones portrait (< 600.dp)
    MEDIUM,  // Foldables / small tablets (600..839.dp)
    EXPANDED // Large tablets / landscape (>= 840.dp)
}

@Composable
fun KelpMobileTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = Color.White,
        onPrimary = Color.Black,
        secondary = MobilePalette.Surface,
        onSecondary = Color.White,
        background = MobilePalette.Background,
        onBackground = Color.White,
        surface = MobilePalette.Sheet,
        onSurface = Color.White,
        surfaceVariant = MobilePalette.Surface,
        onSurfaceVariant = MobilePalette.TextSecondary,
        outline = Color.White.copy(alpha = 0.16f)
    )
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun MobileProfileAvatarSquare(
    profile: AppProfile,
    size: Dp = 28.dp,
    modifier: Modifier = Modifier
) {
    val bg = if (profile.isKids) MobilePalette.MatchGreen else MobilePalette.Crimson
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(4.dp))
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        KelpIcon(
            icon = KelpIconType.USER_PROFILE,
            color = Color.White,
            size = size * 0.64f
        )
    }
}

@Composable
fun MobilePrimaryButton(
    text: String,
    icon: KelpIconType? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 46.dp
) {
    Surface(
        onClick = onClick,
        color = Color.White,
        contentColor = Color.Black,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier.height(height)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            if (icon != null) {
                KelpIcon(icon = icon, color = Color.Black, size = 16.dp)
            }
            Text(
                text = text,
                color = Color.Black,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun MobileSecondaryButton(
    text: String,
    icon: KelpIconType? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp
) {
    Surface(
        onClick = onClick,
        color = Color.White.copy(alpha = 0.10f),
        contentColor = Color.White,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
        modifier = modifier.height(height)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            if (icon != null) {
                KelpIcon(icon = icon, color = Color.White, size = 16.dp)
            }
            Text(
                text = text,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun MobilePill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    icon: KelpIconType? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = if (selected) Color.White else Color.White.copy(alpha = 0.08f),
        contentColor = if (selected) Color.Black else Color.White,
        shape = RoundedCornerShape(50),
        border = if (selected) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (icon != null) {
                KelpIcon(
                    icon = icon,
                    color = if (selected) Color.Black else Color.White,
                    size = 14.dp
                )
            }
            Text(
                text = text,
                color = if (selected) Color.Black else Color.White,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun MobilePosterCard(
    summary: MediaSummary,
    httpClient: HttpClient,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    topLeftBadge: String? = null,
    topRightBadge: String? = null,
    progressFraction: Float? = null,
    showCaption: Boolean = true
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(10.dp))
                .background(MobilePalette.Surface)
                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
        ) {
            KelpAsyncImage(
                url = summary.posterUrl ?: summary.backdropUrl,
                contentDescription = summary.title,
                httpClient = httpClient,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                fallbackContent = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MobilePalette.Surface)
                            .padding(8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = summary.title,
                            color = MobilePalette.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            )

            if (!topLeftBadge.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.White)
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = topLeftBadge,
                        color = Color.Black,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1
                    )
                }
            }

            if (!topRightBadge.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = topRightBadge,
                        color = Color.White,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }

            if (progressFraction != null && progressFraction > 0.01f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color.Black.copy(alpha = 0.65f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progressFraction.coerceIn(0f, 1f))
                            .background(Color.White)
                    )
                }
            }
        }

        if (showCaption) {
            Text(
                text = summary.title,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileChromeScaffold(
    activeTab: MobileNavTab,
    onSelectTab: (MobileNavTab) -> Unit,
    activeProfile: AppProfile,
    profiles: List<AppProfile>,
    syncStatus: SyncStatusUiState,
    installedAddonsCount: Int,
    onSelectProfile: (String) -> Unit,
    onCreateProfile: (String, Boolean) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSyncSettings: () -> Unit,
    onTriggerQuickSync: () -> Unit,
    content: @Composable (layoutClass: MobileLayoutClass, contentPadding: PaddingValues) -> Unit
) {
    val s = LocalKelpStrings.current
    var showProfileSheet by remember { mutableStateOf(false) }
    var showAboutSheet by remember { mutableStateOf(false) }
    var showManageProfilesSheet by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MobilePalette.Background)
    ) {
        val layoutClass = when {
            maxWidth >= 840.dp -> MobileLayoutClass.EXPANDED
            maxWidth >= 600.dp -> MobileLayoutClass.MEDIUM
            else -> MobileLayoutClass.COMPACT
        }

        if (layoutClass == MobileLayoutClass.COMPACT) {
            // Phone layout: Top bar + Content + Bottom Navigation Bar
            Column(modifier = Modifier.fillMaxSize()) {
                MobileCompactTopBar(
                    activeProfile = activeProfile,
                    syncStatus = syncStatus,
                    onSyncClick = {
                        if (syncStatus.runState == SyncRunState.DISABLED) {
                            onOpenSyncSettings()
                        } else {
                            onTriggerQuickSync()
                        }
                    },
                    onProfileClick = { showProfileSheet = true }
                )

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    content(layoutClass, PaddingValues(bottom = 16.dp))
                }

                MobileBottomNavBar(
                    activeTab = activeTab,
                    onSelectTab = onSelectTab
                )
            }
        } else {
            // Tablet / Foldable layout: Left NavigationRail + Content
            Row(modifier = Modifier.fillMaxSize()) {
                MobileSideNavRail(
                    activeTab = activeTab,
                    onSelectTab = onSelectTab,
                    activeProfile = activeProfile,
                    syncStatus = syncStatus,
                    onSyncClick = {
                        if (syncStatus.runState == SyncRunState.DISABLED) {
                            onOpenSyncSettings()
                        } else {
                            onTriggerQuickSync()
                        }
                    },
                    onProfileClick = { showProfileSheet = true }
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .statusBarsPadding()
                ) {
                    content(layoutClass, PaddingValues(bottom = 24.dp))
                }
            }
        }

        // Profile & Navigation Menu Sheet
        if (showProfileSheet) {
            ModalBottomSheet(
                onDismissRequest = { showProfileSheet = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = MobilePalette.Sheet,
                contentColor = Color.White,
                dragHandle = {
                    Box(
                        modifier = Modifier
                            .padding(vertical = 10.dp)
                            .width(36.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.25f))
                    )
                }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MobileProfileAvatarSquare(profile = activeProfile, size = 40.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (KelpI18n.isDefaultMainProfileName(activeProfile.name)) s.profileMainDefault else activeProfile.name,
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (activeProfile.isKids) s.profileKidsProfile else s.profileStandardProfile,
                                color = MobilePalette.TextSecondary,
                                fontSize = 13.sp
                            )
                        }
                        KelpBrandLogo(height = 18.dp)
                    }

                    HorizontalDivider(color = MobilePalette.Divider)

                    // Quick profile switchers
                    profiles.forEach { profile ->
                        val isCurrent = profile.id == activeProfile.id
                        MobileSheetActionRow(
                            title = if (KelpI18n.isDefaultMainProfileName(profile.name)) s.profileMainDefault else profile.name,
                            subtitle = if (profile.isKids) s.profileKidsMode else s.profileTitle,
                            leading = { MobileProfileAvatarSquare(profile = profile, size = 28.dp) },
                            trailingIcon = if (isCurrent) KelpIconType.CHECK else null,
                            onClick = {
                                onSelectProfile(profile.id)
                                showProfileSheet = false
                            }
                        )
                    }

                    MobileSheetActionRow(
                        title = s.profileManageProfiles,
                        subtitle = s.profileManageProfilesDesc,
                        icon = KelpIconType.USER_PROFILE,
                        onClick = {
                            showProfileSheet = false
                            showManageProfilesSheet = true
                        }
                    )

                    HorizontalDivider(color = MobilePalette.Divider)

                    MobileSheetActionRow(
                        title = s.settingsCatSyncAndDevices,
                        subtitle = syncStatus.statusText,
                        icon = KelpIconType.SYNC,
                        onClick = {
                            showProfileSheet = false
                            onOpenSyncSettings()
                        }
                    )

                    MobileSheetActionRow(
                        title = s.settingsTitle,
                        subtitle = s.settingsProfileRowDesc(installedAddonsCount),
                        icon = KelpIconType.SETTINGS,
                        onClick = {
                            showProfileSheet = false
                            onOpenSettings()
                        }
                    )

                    MobileSheetActionRow(
                        title = s.aboutTitleFull,
                        subtitle = s.aboutMobileSubtitle,
                        icon = KelpIconType.INFO,
                        onClick = {
                            showProfileSheet = false
                            showAboutSheet = true
                        }
                    )

                    Spacer(Modifier.height(10.dp))
                }
            }
        }

        if (showManageProfilesSheet) {
            MobileManageProfilesSheet(
                profiles = profiles,
                activeProfileId = activeProfile.id,
                onCreate = onCreateProfile,
                onDelete = onDeleteProfile,
                onSelect = onSelectProfile,
                onDismiss = { showManageProfilesSheet = false }
            )
        }

        if (showAboutSheet) {
            ModalBottomSheet(
                onDismissRequest = { showAboutSheet = false },
                containerColor = MobilePalette.Sheet,
                contentColor = Color.White
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    KelpAppIcon(size = 64.dp, cornerRadius = 16.dp)
                    KelpBrandLogo(height = 24.dp)
                    Text(
                        text = s.aboutMobileVersionLine,
                        color = MobilePalette.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = s.aboutMobileDescription,
                        color = MobilePalette.TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                    MobilePrimaryButton(
                        text = s.commonClose,
                        onClick = { showAboutSheet = false },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun MobileCompactTopBar(
    activeProfile: AppProfile,
    syncStatus: SyncStatusUiState,
    onSyncClick: () -> Unit,
    onProfileClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MobilePalette.Background)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        KelpBrandLogo(height = 22.dp)

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(
                        if (syncStatus.runState == SyncRunState.SYNCING) Color.White else Color.White.copy(alpha = 0.08f)
                    )
                    .clickable(onClick = onSyncClick),
                contentAlignment = Alignment.Center
            ) {
                KelpIcon(
                    icon = KelpIconType.SYNC,
                    color = if (syncStatus.runState == SyncRunState.SYNCING) Color.Black else Color.White,
                    size = 17.dp
                )
            }

            MobileProfileAvatarSquare(
                profile = activeProfile,
                size = 30.dp,
                modifier = Modifier.clickable(onClick = onProfileClick)
            )
        }
    }
}

@Composable
private fun MobileBottomNavBar(
    activeTab: MobileNavTab,
    onSelectTab: (MobileNavTab) -> Unit
) {
    val s = LocalKelpStrings.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MobilePalette.Chrome)
    ) {
        HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            MobileNavTab.entries.forEach { tab ->
                val selected = tab == activeTab
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelectTab(tab) }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) Color.White else Color.Transparent)
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        KelpIcon(
                            icon = tab.icon,
                            color = if (selected) Color.Black else MobilePalette.TextMuted,
                            size = 18.dp
                        )
                    }
                    Text(
                        text = tab.localizedLabel(s),
                        color = if (selected) Color.White else MobilePalette.TextMuted,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun MobileSideNavRail(
    activeTab: MobileNavTab,
    onSelectTab: (MobileNavTab) -> Unit,
    activeProfile: AppProfile,
    syncStatus: SyncStatusUiState,
    onSyncClick: () -> Unit,
    onProfileClick: () -> Unit
) {
    val s = LocalKelpStrings.current
    Row(modifier = Modifier.fillMaxHeight()) {
        Column(
            modifier = Modifier
                .width(78.dp)
                .fillMaxHeight()
                .background(MobilePalette.Chrome)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            KelpBrandMark(height = 24.dp)

            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                MobileNavTab.entries.forEach { tab ->
                    val selected = tab == activeTab
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelectTab(tab) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (selected) Color.White else Color.Transparent)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            KelpIcon(
                                icon = tab.icon,
                                color = if (selected) Color.Black else MobilePalette.TextMuted,
                                size = 19.dp
                            )
                        }
                        Text(
                            text = tab.localizedLabel(s),
                            color = if (selected) Color.White else MobilePalette.TextMuted,
                            fontSize = 10.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(
                            if (syncStatus.runState == SyncRunState.SYNCING) Color.White else Color.White.copy(alpha = 0.08f)
                        )
                        .clickable(onClick = onSyncClick),
                    contentAlignment = Alignment.Center
                ) {
                    KelpIcon(
                        icon = KelpIconType.SYNC,
                        color = if (syncStatus.runState == SyncRunState.SYNCING) Color.Black else Color.White,
                        size = 18.dp
                    )
                }
                MobileProfileAvatarSquare(
                    profile = activeProfile,
                    size = 34.dp,
                    modifier = Modifier.clickable(onClick = onProfileClick)
                )
            }
        }
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(Color.White.copy(alpha = 0.10f))
        )
    }
}

@Composable
fun MobileSheetActionRow(
    title: String,
    subtitle: String? = null,
    icon: KelpIconType? = null,
    leading: (@Composable () -> Unit)? = null,
    trailingText: String? = null,
    trailingIcon: KelpIconType? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (leading != null) {
            leading()
        } else if (icon != null) {
            KelpIcon(icon = icon, color = Color.White, size = 18.dp)
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = MobilePalette.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!trailingText.isNullOrBlank()) {
            Text(
                text = trailingText,
                color = MobilePalette.TextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        if (trailingIcon != null) {
            KelpIcon(icon = trailingIcon, color = Color.White, size = 16.dp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileManageProfilesSheet(
    profiles: List<AppProfile>,
    activeProfileId: String,
    onCreate: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalKelpStrings.current
    var newName by remember { mutableStateOf("") }
    var isKids by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MobilePalette.Sheet,
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = s.profileManageProfilesTitle,
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )

            profiles.forEach { profile ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable {
                            onSelect(profile.id)
                            onDismiss()
                        }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    MobileProfileAvatarSquare(profile = profile, size = 32.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (KelpI18n.isDefaultMainProfileName(profile.name)) s.profileMainDefault else profile.name,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (profile.id == activeProfileId) s.profileActiveProfile else if (profile.isKids) s.profileKidsProfile else s.profileTitle,
                            color = MobilePalette.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    if (profile.id != page.kelp.core.storage.KelpStorageRepository.DEFAULT_PROFILE_ID) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.08f))
                                .clickable { onDelete(profile.id) },
                            contentAlignment = Alignment.Center
                        ) {
                            KelpIcon(icon = KelpIconType.TRASH, color = Color.White, size = 16.dp)
                        }
                    }
                }
            }

            HorizontalDivider(color = MobilePalette.Divider)

            Text(
                text = s.profileNewProfile,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )

            MobileTextFieldBox(
                value = newName,
                onValueChange = { newName = it },
                placeholder = s.profileNamePlaceholder
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MobilePill(
                    text = s.profileAdult,
                    selected = !isKids,
                    onClick = { isKids = false }
                )
                MobilePill(
                    text = s.profileKidsShort,
                    selected = isKids,
                    onClick = { isKids = true }
                )
                Spacer(Modifier.weight(1f))
                MobilePrimaryButton(
                    text = s.commonAdd,
                    icon = KelpIconType.PLUS,
                    onClick = {
                        if (newName.isNotBlank()) {
                            onCreate(newName.trim(), isKids)
                            newName = ""
                            isKids = false
                        }
                    },
                    height = 40.dp
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
fun MobileTextFieldBox(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    isSecret: Boolean = false,
    singleLine: Boolean = true,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(modifier = Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = MobilePalette.TextMuted,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            androidx.compose.foundation.text.BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                textStyle = androidx.compose.ui.text.TextStyle(
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                ),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
                visualTransformation = if (isSecret) {
                    androidx.compose.ui.text.input.PasswordVisualTransformation()
                } else {
                    androidx.compose.ui.text.input.VisualTransformation.None
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
        trailing?.invoke()
    }
}

fun formatSeasonsCz(count: Int, s: KelpStrings = KelpI18n.current): String = s.seasonsCount(count)

fun formatDurationMinutesCz(minutes: Int?, s: KelpStrings = KelpI18n.current): String? {
    if (minutes == null || minutes <= 0) return null
    val h = minutes / 60
    val m = minutes % 60
    return if (h > 0) s.durationHoursMinutes(h, m) else s.durationMinutes(m)
}

fun formatPlayerTime(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    val h = safe / 3600
    val m = (safe % 3600) / 60
    val s = safe % 60
    return if (h > 0) {
        "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    } else {
        "${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    }
}

fun parseHexColorSafe(hex: String, fallback: Color = Color.White): Color = runCatching {
    Color(android.graphics.Color.parseColor(hex))
}.getOrDefault(fallback)
