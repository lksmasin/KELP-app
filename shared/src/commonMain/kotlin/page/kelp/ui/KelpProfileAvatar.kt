package page.kelp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.model.AppProfile
import page.kelp.core.model.PROFILE_ICON_MONOGRAM
import page.kelp.core.model.ProfileAvatarCatalog

/**
 * Resolves a stored [AppProfile.avatarIcon] key into its corresponding vector [KelpIconType],
 * or `null` when the avatar should render uppercase monogram initials.
 */
fun resolveProfileAvatarIcon(iconKey: String?): KelpIconType? = when (iconKey?.trim()?.uppercase()) {
    "USER_PROFILE" -> KelpIconType.USER_PROFILE
    "STAR" -> KelpIconType.STAR
    "MOVIE" -> KelpIconType.MOVIE
    "SERIES" -> KelpIconType.SERIES
    "HEART" -> KelpIconType.HEART
    "PLAY" -> KelpIconType.PLAY
    "LIVE_TV" -> KelpIconType.LIVE_TV
    "COLLECTION" -> KelpIconType.COLLECTION
    else -> null
}

/**
 * Shared profile avatar component used across Android TV, Desktop, and Android Mobile & Tablet.
 * Renders a curated accent color tile with crisp white initials or a vector [KelpIcon] (zero emojis),
 * plus optional minimalist monochrome LOCK / KIDS badges.
 */
@Composable
fun KelpProfileAvatar(
    name: String,
    isKids: Boolean = false,
    avatarColorHex: String? = null,
    avatarIcon: String = PROFILE_ICON_MONOGRAM,
    hasPin: Boolean = false,
    size: Dp = 32.dp,
    cornerRadius: Dp = (size * 0.14f).coerceIn(4.dp, 14.dp),
    showLockBadge: Boolean = false,
    showKidsBadge: Boolean = false,
    kidsBadgeLabel: String = "KIDS",
    modifier: Modifier = Modifier
) {
    val bgHex = ProfileAvatarCatalog.normalizeColorHex(avatarColorHex, isKids)
    val bgColor = parseKelpHexColor(bgHex, fallback = if (isKids) Color(0xFF46D369) else Color(0xFFE50914))
    val iconType = resolveProfileAvatarIcon(avatarIcon)
    val shape = RoundedCornerShape(cornerRadius)

    val monogram = run {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        when {
            parts.isEmpty() -> "K"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> "${parts[0].first().uppercaseChar()}${parts[1].first().uppercaseChar()}"
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        if (iconType != null) {
            KelpIcon(
                icon = iconType,
                color = Color.White,
                size = (size * 0.56f).coerceAtLeast(14.dp)
            )
        } else {
            val fontSizeSp = (size.value * if (monogram.length >= 2) 0.36f else 0.44f).coerceIn(10f, 48f)
            BasicText(
                text = monogram,
                maxLines = 1,
                style = TextStyle(
                    color = Color.White,
                    fontSize = fontSizeSp.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = if (size >= 64.dp) 1.sp else 0.3.sp
                )
            )
        }

        if (showKidsBadge && isKids && size >= 56.dp) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding((size * 0.06f).coerceIn(4.dp, 8.dp))
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.78f))
                    .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                BasicText(
                    text = kidsBadgeLabel.uppercase(),
                    maxLines = 1,
                    style = TextStyle(
                        color = Color.White,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.6.sp
                    )
                )
            }
        }

        if (showLockBadge && hasPin && size >= 36.dp) {
            val badgeSize = (size * 0.24f).coerceIn(16.dp, 28.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding((size * 0.05f).coerceIn(3.dp, 8.dp))
                    .size(badgeSize)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.84f))
                    .border(1.dp, Color.White.copy(alpha = 0.32f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                KelpIcon(
                    icon = KelpIconType.LOCK,
                    color = Color.White,
                    size = (badgeSize * 0.56f).coerceAtLeast(9.dp)
                )
            }
        }
    }
}

@Composable
fun KelpProfileAvatar(
    profile: AppProfile,
    displayName: String = if (KelpI18n.isDefaultMainProfileName(profile.name)) {
        KelpI18n.current.profileMainDefault
    } else {
        profile.name
    },
    size: Dp = 32.dp,
    cornerRadius: Dp = (size * 0.14f).coerceIn(4.dp, 14.dp),
    showLockBadge: Boolean = false,
    showKidsBadge: Boolean = false,
    kidsBadgeLabel: String = KelpI18n.current.profileKidsBadgeUpper,
    modifier: Modifier = Modifier
) {
    KelpProfileAvatar(
        name = displayName,
        isKids = profile.isKids,
        avatarColorHex = profile.avatarColorHex,
        avatarIcon = profile.avatarIcon,
        hasPin = profile.hasPin,
        size = size,
        cornerRadius = cornerRadius,
        showLockBadge = showLockBadge,
        showKidsBadge = showKidsBadge,
        kidsBadgeLabel = kidsBadgeLabel,
        modifier = modifier
    )
}
