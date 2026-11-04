package page.kelp.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.ktor.client.HttpClient
import page.kelp.ui.AppScreenRoute
import page.kelp.ui.KelpAppController
import page.kelp.ui.KelpAsyncImage
import page.kelp.ui.KelpIcon
import page.kelp.ui.KelpIconType

object MobilePalette {
    val Background = Color(0xFF0B0B0E)
    val Surface = Color(0xFF14141B)
    val SurfaceVariant = Color(0xFF1E1E28)
    val Crimson = Color(0xFFE50914)
    val MatchGreen = Color(0xFF46D369)
    val Gold = Color(0xFFF59E0B)
    val Cyan = Color(0xFF06B6D4)
    val TextPrimary = Color(0xFFF9FAFB)
    val TextSecondary = Color(0xFFB0B5C3)
}

enum class MobileSectionTab(val label: String, val icon: KelpIconType) {
    HOME("Domů", KelpIconType.HOME),
    SEARCH("Hledat", KelpIconType.SEARCH),
    LIVE_TV("Živá TV", KelpIconType.LIVE_TV),
    LIBRARY("Knihovna", KelpIconType.LIBRARY),
    SETTINGS("Možnosti", KelpIconType.SETTINGS)
}

@Composable
fun KelpMobileTheme(content: @Composable () -> Unit) {
    val colorScheme = remember {
        darkColorScheme(
            primary = MobilePalette.Crimson,
            onPrimary = Color.White,
            primaryContainer = MobilePalette.Crimson.copy(alpha = 0.22f),
            onPrimaryContainer = Color.White,
            secondary = MobilePalette.MatchGreen,
            onSecondary = Color.Black,
            background = MobilePalette.Background,
            onBackground = MobilePalette.TextPrimary,
            surface = MobilePalette.Surface,
            onSurface = MobilePalette.TextPrimary,
            surfaceVariant = MobilePalette.SurfaceVariant,
            onSurfaceVariant = MobilePalette.TextSecondary
        )
    }
    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}

@Composable
fun MobileAsyncPoster(
    url: String?,
    titleFallback: String,
    httpClient: HttpClient,
    modifier: Modifier = Modifier
) {
    KelpAsyncImage(
        url = url,
        contentDescription = titleFallback,
        httpClient = httpClient,
        modifier = modifier,
        fallbackContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(MobilePalette.SurfaceVariant, MobilePalette.Surface)
                        )
                    )
                    .padding(10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = titleFallback,
                    color = MobilePalette.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

/**
 * Root Composable for the Native Android Mobile/Tablet UI.
 * Uses native Android Material 3 (`androidx.compose.material3`) widgets:
 * `Scaffold`, `TopAppBar`, `NavigationBar`, `NavigationBarItem`, `ModalBottomSheet`, and `AlertDialog`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KelpMobileRootApp(
    controller: KelpAppController
) {
    val screenRoute by controller.screenRoute.collectAsState()
    val detailState by controller.detailState.collectAsState()
    val activeStream by controller.activeStream.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    val profiles by controller.storage.profiles.collectAsState()

    var activeTab by remember { mutableStateOf(MobileSectionTab.HOME) }
    var showProfileSheet by remember { mutableStateOf(false) }
    val isStreamDialogOpen = detailState?.showStreamSelectDialog == true

    // Native Android Back gesture handling
    BackHandler(
        enabled = activeStream != null || isStreamDialogOpen || detailState != null || activeTab != MobileSectionTab.HOME
    ) {
        when {
            activeStream != null -> controller.stopPlaybackAndSaveProgress()
            isStreamDialogOpen -> controller.closeStreamSelectModal()
            detailState != null -> controller.closeMediaDetail()
            activeTab != MobileSectionTab.HOME -> activeTab = MobileSectionTab.HOME
        }
    }

    KelpMobileTheme {
        if (activeStream != null) {
            MobilePlayerScreen(
                controller = controller,
                stream = activeStream!!
            )
            return@KelpMobileTheme
        }

        // First-run Welcome / Neutrality Native AlertDialog
        if (screenRoute == AppScreenRoute.INTRO || screenRoute == AppScreenRoute.WELCOME) {
            AlertDialog(
                onDismissRequest = { controller.navigateToRoute(AppScreenRoute.MAIN) },
                containerColor = MobilePalette.Surface,
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MobilePalette.Crimson),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("K", color = Color.White, fontWeight = FontWeight.Black)
                        }
                        Text("Vítejte v KELP 2.0", fontWeight = FontWeight.Black)
                    }
                },
                text = {
                    Text(
                        text = "KELP je legální a neutrální open-source multimediální centrum. V Možnosti -> Doplňky si můžete přidat své vlastní KELP JSON nebo Stremio v3 doplňky a v Možnosti -> QR Synchronizace přenést konfiguraci do Android TV přes QR kód.",
                        color = MobilePalette.TextSecondary
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { controller.navigateToRoute(AppScreenRoute.MAIN) },
                        colors = ButtonDefaults.buttonColors(containerColor = MobilePalette.Crimson)
                    ) {
                        Text("Začít používat KELP", fontWeight = FontWeight.Bold)
                    }
                }
            )
        }

        Scaffold(
            containerColor = MobilePalette.Background,
            topBar = {
                if (detailState == null) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MobilePalette.Background,
                            titleContentColor = Color.White
                        ),
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MobilePalette.Crimson),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "K",
                                        color = Color.White,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                }
                                Text(
                                    text = "KELP",
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 1.5.sp
                                )
                            }
                        },
                        actions = {
                            IconButton(onClick = { activeTab = MobileSectionTab.SEARCH }) {
                                KelpIcon(icon = KelpIconType.SEARCH, color = Color.White, size = 20.dp)
                            }
                            IconButton(
                                onClick = { controller.updateSettings { it.copy(tvModeEnabled = true) } }
                            ) {
                                KelpIcon(icon = KelpIconType.GRID, color = MobilePalette.TextSecondary, size = 20.dp)
                            }
                            FilledTonalButton(
                                onClick = { showProfileSheet = true },
                                modifier = Modifier.padding(end = 8.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MobilePalette.SurfaceVariant,
                                    contentColor = Color.White
                                )
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(if (activeProfile.isKids) MobilePalette.MatchGreen else MobilePalette.Crimson),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = activeProfile.name.take(1).uppercase(),
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = activeProfile.name,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    )
                }
            },
            bottomBar = {
                if (detailState == null) {
                    NavigationBar(
                        containerColor = MobilePalette.Surface,
                        contentColor = Color.White
                    ) {
                        MobileSectionTab.entries.forEach { tab ->
                            val selected = tab == activeTab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { activeTab = tab },
                                icon = {
                                    KelpIcon(
                                        icon = tab.icon,
                                        color = if (selected) Color.White else MobilePalette.TextSecondary,
                                        size = 20.dp
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        fontSize = 11.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Color.White,
                                    selectedTextColor = MobilePalette.Crimson,
                                    indicatorColor = MobilePalette.Crimson.copy(alpha = 0.28f),
                                    unselectedIconColor = MobilePalette.TextSecondary,
                                    unselectedTextColor = MobilePalette.TextSecondary
                                )
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (detailState != null) {
                    MobileMediaDetailScreen(controller = controller)
                } else {
                    when (activeTab) {
                        MobileSectionTab.HOME -> MobileHomeScreen(controller = controller)
                        MobileSectionTab.SEARCH -> MobileSearchScreen(controller = controller)
                        MobileSectionTab.LIVE_TV -> MobileLiveTvScreen(controller = controller)
                        MobileSectionTab.LIBRARY -> MobileLibraryScreen(controller = controller)
                        MobileSectionTab.SETTINGS -> MobileSettingsScreen(controller = controller)
                    }
                }
            }
        }

        // Native Material 3 ModalBottomSheet for Stream Selection
        if (isStreamDialogOpen) {
            MobileStreamPickerBottomSheet(controller = controller)
        }

        // Native Material 3 ModalBottomSheet for Profile Switching
        if (showProfileSheet || screenRoute == AppScreenRoute.PROFILE_SELECTION) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            var newProfileName by remember { mutableStateOf("") }
            var newProfileKids by remember { mutableStateOf(false) }

            ModalBottomSheet(
                onDismissRequest = {
                    showProfileSheet = false
                    if (screenRoute == AppScreenRoute.PROFILE_SELECTION) {
                        controller.navigateToRoute(AppScreenRoute.MAIN)
                    }
                },
                sheetState = sheetState,
                containerColor = MobilePalette.Surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Přepnout nebo vytvořit profil",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black
                    )

                    profiles.forEach { prof ->
                        val isCurrent = prof.id == activeProfile.id
                        OutlinedCard(
                            onClick = {
                                controller.storage.selectProfile(prof.id)
                                showProfileSheet = false
                                controller.navigateToRoute(AppScreenRoute.MAIN)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(if (prof.isKids) MobilePalette.MatchGreen else MobilePalette.Crimson),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = prof.name.take(1).uppercase(),
                                            color = Color.White,
                                            fontWeight = FontWeight.Black
                                        )
                                    }
                                    Column {
                                        Text(prof.name, color = Color.White, fontWeight = FontWeight.Bold)
                                        Text(
                                            text = if (prof.isKids) "Dětský profil" else "Standardní profil",
                                            color = MobilePalette.TextSecondary,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                                if (isCurrent) {
                                    FilterChip(
                                        selected = true,
                                        onClick = {},
                                        label = { Text("Aktivní") }
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MobilePalette.SurfaceVariant)

                    OutlinedTextField(
                        value = newProfileName,
                        onValueChange = { newProfileName = it },
                        label = { Text("Název nového profilu") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Switch(checked = newProfileKids, onCheckedChange = { newProfileKids = it })
                            Text("Dětský profil", color = Color.White, fontSize = 14.sp)
                        }
                        Button(
                            onClick = {
                                if (newProfileName.isNotBlank()) {
                                    controller.createNewProfile(newProfileName, newProfileKids)
                                    newProfileName = ""
                                    showProfileSheet = false
                                    controller.navigateToRoute(AppScreenRoute.MAIN)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MobilePalette.Crimson)
                        ) {
                            Text("Vytvořit profil", fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}
