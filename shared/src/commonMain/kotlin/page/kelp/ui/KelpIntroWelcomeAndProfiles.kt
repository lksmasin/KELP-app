package page.kelp.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import page.kelp.core.model.AppProfile

/**
 * IntroScreen ported from `puvodni/lib/screens/intro_screen.dart`
 */
@Composable
fun KelpIntroScreen(
    onFinished: () -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 800)
    )
    val scale by animateFloatAsState(
        targetValue = if (visible) 1f else 0.85f,
        animationSpec = tween(durationMillis = 900)
    )

    LaunchedEffect(Unit) {
        visible = true
        delay(2200L)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBlack)
            .clickable { onFinished() },
        contentAlignment = Alignment.Center
    ) {
        // Radial ambient red glow behind logo (matching intro_screen.dart)
        Box(
            modifier = Modifier
                .size(340.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            CinemaRed.copy(alpha = 0.22f),
                            CinemaRed.copy(alpha = 0.05f),
                            Color.Transparent
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .scale(scale)
                .alpha(alpha),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(112.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(CinemaSurface)
                    .border(1.5.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(28.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "K",
                    color = Color.White,
                    fontSize = 56.sp,
                    fontWeight = FontWeight.Black
                )
            }

            Text(
                text = "KELP",
                color = Color.White,
                fontSize = 42.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 8.sp
            )

            Text(
                text = "Entertains Lazy People",
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 2.sp
            )
        }
    }
}

/**
 * WelcomeScreen ported from `puvodni/lib/screens/welcome_screen.dart`
 * 4-step wizard: 0 = Intro, 1 = Language, 2 = Theme Mode (Modern vs Classic MC), 3 = Trakt / Local / QR Sync
 */
@Composable
fun KelpWelcomeScreen(
    controller: KelpAppController,
    onFinishWelcome: () -> Unit
) {
    val settings by controller.appSettings.collectAsState()
    val qrSession by controller.qrSession.collectAsState()
    val qrStatus by controller.qrSyncStatusMessage.collectAsState()
    val traktCode by controller.traktDeviceCode.collectAsState()
    var step by remember { mutableStateOf(0) }
    val totalSteps = 4

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBlack)
            .padding(horizontal = 48.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Top Step Indicator Dots
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (i in 0 until totalSteps) {
                val active = i == step
                val completed = i < step
                Box(
                    modifier = Modifier
                        .width(if (active) 28.dp else 10.dp)
                        .height(10.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                active -> Color.White
                                completed -> Color.White.copy(alpha = 0.55f)
                                else -> Color.White.copy(alpha = 0.16f)
                            }
                        )
                        .clickable { step = i }
                )
            }
        }

        // Step Content
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            when (step) {
                0 -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        modifier = Modifier.width(560.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(96.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(CinemaSurface)
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(24.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("K", color = Color.White, fontSize = 46.sp, fontWeight = FontWeight.Black)
                        }
                        Text(
                            text = "KELP",
                            color = Color.White,
                            fontSize = 40.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 6.sp
                        )
                        Text(
                            text = "Moderní multiplatformní multimediální centrum pro Android TV, mobil a počítač. Podpora deklarativních doplňků, Stremio v3 manifestů, WebDAV serverů, Živé TV a synchronizace Trakt.tv.",
                            color = CinemaTextSecondary,
                            fontSize = 15.sp,
                            textAlign = TextAlign.Center,
                            lineHeight = 22.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        KelpWhitePillButton(
                            text = "Začít průvodce nastavením",
                            leadingSymbol = "→",
                            onClick = { step = 1 }
                        )
                    }
                }

                1 -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.width(520.dp)
                    ) {
                        Text(
                            text = "Vyberte jazyk aplikace a metadat",
                            color = Color.White,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Jazyk ovlivňuje uživatelské rozhraní i stahovaná metadata a plakáty z TMDb.",
                            color = CinemaTextSecondary,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(8.dp))

                        val languages = listOf(
                            Triple("cs-CZ", "Čeština", "🇨🇿"),
                            Triple("sk-SK", "Slovenčina", "🇸🇰"),
                            Triple("en-US", "English", "🇬🇧")
                        )
                        languages.forEach { (code, name, flag) ->
                            val selected = settings.language == code
                            WelcomeOptionCard(
                                title = "$flag  $name",
                                subtitle = "Kód lokalizace TMDb: $code",
                                selected = selected,
                                onClick = {
                                    controller.updateSettings { it.copy(language = code) }
                                    controller.refreshDiscoveryFeeds()
                                    step = 2
                                }
                            )
                        }
                    }
                }

                2 -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.width(620.dp)
                    ) {
                        Text(
                            text = "Zvolte styl rozhraní",
                            color = Color.White,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Styl domovské obrazovky můžete kdykoliv změnit v Nastavení → Vzhled.",
                            color = CinemaTextSecondary,
                            fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))

                        ThemeModeStyle.entries.forEach { mode ->
                            WelcomeOptionCard(
                                title = mode.label,
                                subtitle = mode.subtitle,
                                selected = settings.themeMode == mode,
                                onClick = {
                                    controller.updateSettings { it.copy(themeMode = mode) }
                                    step = 3
                                }
                            )
                        }
                    }
                }

                3 -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.width(660.dp)
                    ) {
                        Text(
                            text = "Profil a synchronizace",
                            color = Color.White,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Propojte svůj účet Trakt.tv, přeneste nastavení přes QR kód z telefonu, nebo pokračujte s lokálním profilem.",
                            color = CinemaTextSecondary,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(CinemaSurface)
                                    .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(18.dp))
                                    .padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text("☁ Trakt.tv Synchronizace", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                Text(
                                    text = "Automatická synchronizace rozkoukaných filmů, seriálů a historie.",
                                    color = CinemaTextSecondary,
                                    fontSize = 13.sp
                                )
                                traktCode?.let { dc ->
                                    Text(
                                        text = "Kód: ${dc.userCode} (${dc.verificationUrl})",
                                        color = Color.White,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 15.sp
                                    )
                                }
                                KelpSecondaryButton(
                                    text = "Přihlásit přes Trakt.tv",
                                    onClick = { controller.startTraktDeviceAuth() }
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(CinemaSurface)
                                    .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(18.dp))
                                    .padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text("📱 QR Import z telefonu", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                Text(
                                    text = "E2EE AES-256-GCM jednorázový přenos doplňků: Session ${qrSession.sessionId.take(8)}…",
                                    color = CinemaTextSecondary,
                                    fontSize = 13.sp
                                )
                                Text(text = qrStatus, color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, maxLines = 2)
                                KelpSecondaryButton(
                                    text = "Otestovat QR E2EE přenos",
                                    onClick = { controller.runSelfTestQrBlindRelaySync() }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        KelpWhitePillButton(
                            text = "Pokračovat do aplikace KELP",
                            leadingSymbol = "✓",
                            onClick = onFinishWelcome
                        )
                    }
                }
            }
        }

        // Bottom navigation bar for wizard
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (step > 0) {
                KelpSecondaryButton(text = "← Zpět", onClick = { step -= 1 })
            } else {
                Spacer(modifier = Modifier.width(80.dp))
            }
            KelpSecondaryButton(text = "Přeskočit průvodce", onClick = onFinishWelcome)
        }
    }
}

@Composable
private fun WelcomeOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected || isFocused) Color.White.copy(alpha = 0.14f) else CinemaSurface)
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused || selected) Color.White.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.1f),
                shape = RoundedCornerShape(16.dp)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable { onClick() }
            .padding(horizontal = 22.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text = title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text(text = subtitle, color = CinemaTextSecondary, fontSize = 13.sp)
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                Text("✓", color = CinemaBlack, fontWeight = FontWeight.Black, fontSize = 14.sp)
            }
        }
    }
}

/**
 * ProfileSelectionScreen ported from `puvodni/lib/screens/profile_selection_screen.dart` ("Kdo se dívá?")
 */
@Composable
fun KelpProfileSelectionScreen(
    controller: KelpAppController,
    onProfileSelected: () -> Unit
) {
    val profiles by controller.storage.profiles.collectAsState()
    val activeProfile by controller.storage.activeProfile.collectAsState()
    var isManageMode by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var newProfileName by remember { mutableStateOf("") }
    var newProfileIsKids by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBlack)
            .padding(48.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(32.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (isManageMode) "Správa profilů" else "Kdo se dívá?",
                    color = Color.White,
                    fontSize = 36.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "Každý profil má vlastní historii sledování, rozkoukané tituly a seznamy.",
                    color = CinemaTextSecondary,
                    fontSize = 15.sp
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                profiles.forEach { profile ->
                    ProfileAvatarCard(
                        profile = profile,
                        isActive = profile.id == activeProfile.id,
                        isManageMode = isManageMode,
                        onSelect = {
                            controller.storage.selectProfile(profile.id)
                            onProfileSelected()
                        },
                        onDelete = {
                            if (profiles.size > 1) {
                                controller.storage.deleteProfile(profile.id)
                            }
                        }
                    )
                }

                // "+ Přidat profil" tile
                var addFocused by remember { mutableStateOf(false) }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .onFocusChanged { addFocused = it.isFocused }
                        .focusable()
                        .clickable { showAddDialog = true }
                ) {
                    Box(
                        modifier = Modifier
                            .size(140.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(CinemaSurface)
                            .border(
                                width = if (addFocused) 2.dp else 1.dp,
                                color = if (addFocused) Color.White else Color.White.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(24.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("＋", color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Light)
                    }
                    Text(
                        text = "Přidat profil",
                        color = if (addFocused) Color.White else CinemaTextSecondary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (showAddDialog) {
                Column(
                    modifier = Modifier
                        .width(440.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(CinemaSurface)
                        .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(20.dp))
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text("Nový profil", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = newProfileName,
                        onValueChange = { newProfileName = it },
                        placeholder = { Text("Jméno profilu (např. Obývák, Děti)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        KelpSecondaryButton(
                            text = if (newProfileIsKids) "✓ Dětský profil" else "Dětský profil",
                            selected = newProfileIsKids,
                            onClick = { newProfileIsKids = !newProfileIsKids }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        KelpSecondaryButton(
                            text = "Zrušit",
                            onClick = { showAddDialog = false }
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        KelpWhitePillButton(
                            text = "Vytvořit profil",
                            onClick = {
                                if (newProfileName.isNotBlank()) {
                                    controller.createNewProfile(newProfileName, newProfileIsKids)
                                    newProfileName = ""
                                    newProfileIsKids = false
                                    showAddDialog = false
                                    onProfileSelected()
                                }
                            }
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                KelpSecondaryButton(
                    text = if (isManageMode) "Hotovo" else "Spravovat profily",
                    selected = isManageMode,
                    onClick = { isManageMode = !isManageMode }
                )
                KelpSecondaryButton(
                    text = "Průvodce nastavením",
                    onClick = { controller.navigateToRoute(AppScreenRoute.WELCOME) }
                )
            }
        }
    }
}

@Composable
private fun ProfileAvatarCard(
    profile: AppProfile,
    isActive: Boolean,
    isManageMode: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.06f else 1.0f,
        animationSpec = tween(durationMillis = 150)
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable { onSelect() }
    ) {
        Box(
            modifier = Modifier
                .size(140.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(
                    Brush.linearGradient(
                        if (profile.isKids) {
                            listOf(Color(0xFF1E3C72), Color(0xFF2A5298))
                        } else {
                            listOf(Color(0xFF252730), Color(0xFF181920))
                        }
                    )
                )
                .border(
                    width = if (isFocused || isActive) 2.5.dp else 1.dp,
                    color = if (isFocused) Color.White else if (isActive) Color.White.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(24.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = profile.name.take(1).uppercase(),
                color = Color.White,
                fontSize = 52.sp,
                fontWeight = FontWeight.Black
            )

            if (!profile.traktAccessToken.isNullOrBlank() || !profile.traktUsername.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text("☁", color = CinemaBlack, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        Text(
            text = profile.name,
            color = if (isFocused || isActive) Color.White else CinemaTextSecondary,
            fontSize = 16.sp,
            fontWeight = if (isFocused || isActive) FontWeight.Bold else FontWeight.Medium
        )

        if (isManageMode) {
            KelpSecondaryButton(
                text = "Smazat",
                isDestructive = true,
                onClick = onDelete
            )
        }
    }
}
