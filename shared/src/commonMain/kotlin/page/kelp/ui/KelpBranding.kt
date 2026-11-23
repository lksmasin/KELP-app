package page.kelp.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kelp.shared.generated.resources.Res
import kelp.shared.generated.resources.kelp_banner
import kelp.shared.generated.resources.kelp_icon
import org.jetbrains.compose.resources.painterResource
import page.kelp.core.i18n.LocalKelpStrings

/**
 * Authentic KELP brand assets and vector brand marks derived from the official KELP identity.
 *
 * Provides resolution-independent vector rendering for the KELP Play mark and horizontal
 * wordmark lockup (safe on 4K Android TV and HiDPI desktop displays) alongside the official
 * raster app icon and Android TV banner packaged via Compose Multiplatform resources.
 */
object KelpBrandPaths {
    /** Official KELP rounded Play triangle path in the 320x180 brand viewBox (x: 57.25..121.74, y: 52.04..126.96). */
    const val PLAY_MARK_PATH =
        "M115.7 78.5232C123.747 83.629 123.747 95.371 115.7 100.477" +
            "L95.125 113.532L77.2149 124.896" +
            "C68.5597 130.388 57.25 124.17 57.25 113.92" +
            "L57.25 89.5L57.25 65.0804" +
            "C57.25 54.8299 68.5598 48.6118 77.2149 54.1036" +
            "L95.125 65.4678L115.7 78.5232Z"

    /** Official geometric bold "KELP" wordmark path in the 320x180 brand viewBox (x: 140.95..266.23, y: 72.4..108.0). */
    const val WORDMARK_PATH =
        "M162.55 108L150.1 89.45L161.95 72.4H174L160.3 90.9V87.7L174.55 108H162.55Z" +
            "M140.95 108V72.4H150.95V108H140.95Z" +
            "M176.936 108V72.4H186.936V108H176.936Z" +
            "M185.036 108V99.7H204.136V108H185.036Z" +
            "M185.036 93.9V85.8H202.286V93.9H185.036Z" +
            "M185.036 80.7V72.4H203.836V80.7H185.036Z" +
            "M208.87 108V72.4H218.87V108H208.87Z" +
            "M217.02 108V99.5H233.67V108H217.02Z" +
            "M245.583 95.5V88.3H252.033" +
            "C252.8 88.3 253.5 88.15 254.133 87.85" +
            "C254.8 87.5167 255.333 87.0333 255.733 86.4" +
            "C256.133 85.7333 256.333 84.9167 256.333 83.95" +
            "C256.333 82.9833 256.133 82.1833 255.733 81.55" +
            "C255.333 80.8833 254.8 80.4 254.133 80.1" +
            "C253.5 79.7667 252.8 79.6 252.033 79.6" +
            "H245.583V72.4H253.983" +
            "C256.283 72.4 258.35 72.8667 260.183 73.8" +
            "C262.05 74.7 263.517 76.0167 264.583 77.75" +
            "C265.683 79.45 266.233 81.5167 266.233 83.95" +
            "C266.233 86.35 265.683 88.4167 264.583 90.15" +
            "C263.517 91.8833 262.05 93.2167 260.183 94.15" +
            "C258.35 95.05 256.283 95.5 253.983 95.5H245.583Z" +
            "M237.483 108V72.4H247.483V108H237.483Z"

    internal const val LOCKUP_MIN_X = 57.25f
    internal const val LOCKUP_MIN_Y = 52.04f
    internal const val LOCKUP_WIDTH = 208.983f
    internal const val LOCKUP_HEIGHT = 74.92f
    internal const val LOCKUP_ASPECT_RATIO = LOCKUP_WIDTH / LOCKUP_HEIGHT

    internal const val MARK_MIN_X = 57.25f
    internal const val MARK_MIN_Y = 52.04f
    internal const val MARK_WIDTH = 64.49f
    internal const val MARK_HEIGHT = 74.92f
    internal const val MARK_ASPECT_RATIO = MARK_WIDTH / MARK_HEIGHT

    val GradientStart = Color(0xFFC80082)
    val GradientMid = Color(0xFFC60638)
    val GradientEnd = Color(0xFFD20522)
}

/**
 * Official KELP horizontal brand lockup: the magenta-to-crimson rounded Play glyph followed
 * by the bold geometric white "KELP" wordmark. Designed to float cleanly on `#000000` OLED chrome.
 */
@Composable
fun KelpBrandLogo(
    height: Dp = 28.dp,
    modifier: Modifier = Modifier,
    alpha: Float = 1f,
    wordmarkColor: Color = Color.White
) {
    val playPath = remember { PathParser().parsePathString(KelpBrandPaths.PLAY_MARK_PATH).toPath() }
    val wordmarkPath = remember { PathParser().parsePathString(KelpBrandPaths.WORDMARK_PATH).toPath() }
    val gradientBrush = remember(alpha) {
        Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to KelpBrandPaths.GradientStart.copy(alpha = alpha),
                0.55f to KelpBrandPaths.GradientMid.copy(alpha = alpha),
                1.0f to KelpBrandPaths.GradientEnd.copy(alpha = alpha)
            ),
            start = Offset(57.7926f, 57.7496f),
            end = Offset(103.091f, 125.73f)
        )
    }

    Canvas(
        modifier = modifier.size(
            width = height * KelpBrandPaths.LOCKUP_ASPECT_RATIO,
            height = height
        )
    ) {
        val scale = size.height / KelpBrandPaths.LOCKUP_HEIGHT
        withTransform({
            scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
            translate(left = -KelpBrandPaths.LOCKUP_MIN_X, top = -KelpBrandPaths.LOCKUP_MIN_Y)
        }) {
            drawPath(path = playPath, brush = gradientBrush)
            drawPath(path = wordmarkPath, color = wordmarkColor.copy(alpha = alpha))
        }
    }
}

/**
 * Standalone official KELP rounded Play glyph without wordmark.
 */
@Composable
fun KelpBrandMark(
    height: Dp = 26.dp,
    modifier: Modifier = Modifier,
    alpha: Float = 1f
) {
    val playPath = remember { PathParser().parsePathString(KelpBrandPaths.PLAY_MARK_PATH).toPath() }
    val gradientBrush = remember(alpha) {
        Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to KelpBrandPaths.GradientStart.copy(alpha = alpha),
                0.55f to KelpBrandPaths.GradientMid.copy(alpha = alpha),
                1.0f to KelpBrandPaths.GradientEnd.copy(alpha = alpha)
            ),
            start = Offset(57.7926f, 57.7496f),
            end = Offset(103.091f, 125.73f)
        )
    }

    Canvas(
        modifier = modifier.size(
            width = height * KelpBrandPaths.MARK_ASPECT_RATIO,
            height = height
        )
    ) {
        val scale = size.height / KelpBrandPaths.MARK_HEIGHT
        withTransform({
            scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
            translate(left = -KelpBrandPaths.MARK_MIN_X, top = -KelpBrandPaths.MARK_MIN_Y)
        }) {
            drawPath(path = playPath, brush = gradientBrush)
        }
    }
}

/**
 * Official KELP rounded square app icon (512x512 raster artwork) for About dialogs and badges.
 */
@Composable
fun KelpAppIcon(
    size: Dp = 56.dp,
    cornerRadius: Dp = 14.dp,
    showBorder: Boolean = true,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(cornerRadius)
    val strings = LocalKelpStrings.current
    Image(
        painter = painterResource(Res.drawable.kelp_icon),
        contentDescription = strings.brandAppIconDesc,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(shape)
            .then(
                if (showBorder) {
                    Modifier.border(1.dp, Color.White.copy(alpha = 0.16f), shape)
                } else {
                    Modifier
                }
            )
    )
}

/**
 * Official 16:9 KELP TV banner artwork.
 */
@Composable
fun KelpAppBanner(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp
) {
    val shape = RoundedCornerShape(cornerRadius)
    val strings = LocalKelpStrings.current
    Image(
        painter = painterResource(Res.drawable.kelp_banner),
        contentDescription = strings.brandBannerDesc,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .clip(shape)
            .border(1.dp, Color.White.copy(alpha = 0.14f), shape)
    )
}
