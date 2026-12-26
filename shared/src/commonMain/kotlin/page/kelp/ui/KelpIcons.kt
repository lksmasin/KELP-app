package page.kelp.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Vector icon set for KELP replacing all text emojis with crisp, resolution-independent
 * Compose Canvas vector paths optimized for 10-foot TV and desktop HiDPI displays.
 */
enum class KelpIconType {
    PLAY,
    PAUSE,
    STOP,
    SKIP_NEXT,
    SKIP_BACK,
    SKIP_FORWARD,
    SEARCH,
    HOME,
    MOVIE,
    SERIES,
    LIVE_TV,
    LIBRARY,
    SETTINGS,
    PLUS,
    MINUS,
    CHECK,
    CLOSE,
    ARROW_LEFT,
    ARROW_RIGHT,
    ARROW_UP,
    ARROW_DOWN,
    CHEVRON_RIGHT,
    INFO,
    SUBTITLES,
    AUDIO_WAVE,
    CHAPTERS,
    ASPECT_RATIO,
    EXTENSION_ADDON,
    FOLDER,
    CLOUD_TRAKT,
    QR_CODE,
    DATABASE,
    PALETTE,
    TRASH,
    WARNING,
    SHIELD_LEGAL,
    STAR,
    USER_PROFILE,
    REFRESH,
    LOCK,
    KEY,
    LINK,
    FILE_JSON,
    SLIDERS,
    GRID,
    TIMELINE_LIST,
    EYE,
    DOWNLOAD,
    OFFLINE_CHECK,
    COLLECTION,
    HEART,
    SORT,
    FILTER,
    MORE_VERT,
    HARD_DRIVE,
    SYNC,
    QR_SCAN,
    CAST,
    BRIGHTNESS,
    VOLUME,
    VOLUME_MUTE,
    UNLOCK,
    PIP,
    ROTATE,
    WIFI,
    PHONE,
    DESKTOP,
    SPEED,
    COPY,
    PASTE,
    SHARE,
    EPG_GRID,
    CLOCK,
    ARCHIVE,
    EDIT,
    EYE_OFF,
    RADIO_LIVE,
    EXTERNAL_OPEN,
    POWER
}

@Composable
fun KelpIcon(
    icon: KelpIconType,
    color: Color = Color.White,
    size: Dp = 20.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeWidth = (w * 0.095f).coerceAtLeast(1.6f)
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)

        when (icon) {
            KelpIconType.PLAY -> {
                val path = Path().apply {
                    moveTo(w * 0.26f, h * 0.16f)
                    lineTo(w * 0.84f, h * 0.50f)
                    lineTo(w * 0.26f, h * 0.84f)
                    close()
                }
                drawPath(path, color = color)
            }

            KelpIconType.PAUSE -> {
                val barW = w * 0.22f
                val barH = h * 0.68f
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.22f, h * 0.16f),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(barW * 0.3f, barW * 0.3f)
                )
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.56f, h * 0.16f),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(barW * 0.3f, barW * 0.3f)
                )
            }

            KelpIconType.STOP -> {
                val side = w * 0.62f
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.19f, h * 0.19f),
                    size = Size(side, side),
                    cornerRadius = CornerRadius(side * 0.18f, side * 0.18f)
                )
            }

            KelpIconType.SKIP_NEXT -> {
                val path = Path().apply {
                    moveTo(w * 0.18f, h * 0.20f)
                    lineTo(w * 0.66f, h * 0.50f)
                    lineTo(w * 0.18f, h * 0.80f)
                    close()
                }
                drawPath(path, color = color)
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.72f, h * 0.20f),
                    size = Size(w * 0.10f, h * 0.60f),
                    cornerRadius = CornerRadius(w * 0.04f, w * 0.04f)
                )
            }

            KelpIconType.SKIP_BACK -> {
                drawArc(
                    color = color,
                    startAngle = -90f,
                    sweepAngle = 290f,
                    useCenter = false,
                    topLeft = Offset(w * 0.18f, h * 0.22f),
                    size = Size(w * 0.64f, h * 0.64f),
                    style = stroke
                )
                val arrow = Path().apply {
                    moveTo(w * 0.50f, h * 0.10f)
                    lineTo(w * 0.34f, h * 0.22f)
                    lineTo(w * 0.50f, h * 0.34f)
                }
                drawPath(arrow, color = color, style = stroke)
            }

            KelpIconType.SKIP_FORWARD -> {
                drawArc(
                    color = color,
                    startAngle = -90f,
                    sweepAngle = -290f,
                    useCenter = false,
                    topLeft = Offset(w * 0.18f, h * 0.22f),
                    size = Size(w * 0.64f, h * 0.64f),
                    style = stroke
                )
                val arrow = Path().apply {
                    moveTo(w * 0.50f, h * 0.10f)
                    lineTo(w * 0.66f, h * 0.22f)
                    lineTo(w * 0.50f, h * 0.34f)
                }
                drawPath(arrow, color = color, style = stroke)
            }

            KelpIconType.SEARCH -> {
                val r = w * 0.28f
                val cx = w * 0.43f
                val cy = h * 0.43f
                drawCircle(color = color, radius = r, center = Offset(cx, cy), style = stroke)
                drawLine(
                    color = color,
                    start = Offset(cx + r * 0.72f, cy + r * 0.72f),
                    end = Offset(w * 0.84f, h * 0.84f),
                    strokeWidth = strokeWidth * 1.15f,
                    cap = StrokeCap.Round
                )
            }

            KelpIconType.HOME -> {
                val path = Path().apply {
                    moveTo(w * 0.14f, h * 0.46f)
                    lineTo(w * 0.50f, h * 0.16f)
                    lineTo(w * 0.86f, h * 0.46f)
                    lineTo(w * 0.86f, h * 0.84f)
                    lineTo(w * 0.60f, h * 0.84f)
                    lineTo(w * 0.60f, h * 0.58f)
                    lineTo(w * 0.40f, h * 0.58f)
                    lineTo(w * 0.40f, h * 0.84f)
                    lineTo(w * 0.14f, h * 0.84f)
                    close()
                }
                drawPath(path, color = color, style = stroke)
            }

            KelpIconType.MOVIE -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.14f, h * 0.20f),
                    size = Size(w * 0.72f, h * 0.62f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = stroke
                )
                drawLine(color, Offset(w * 0.14f, h * 0.38f), Offset(w * 0.86f, h * 0.38f), strokeWidth)
                drawLine(color, Offset(w * 0.34f, h * 0.20f), Offset(w * 0.26f, h * 0.38f), strokeWidth)
                drawLine(color, Offset(w * 0.56f, h * 0.20f), Offset(w * 0.48f, h * 0.38f), strokeWidth)
                drawLine(color, Offset(w * 0.78f, h * 0.20f), Offset(w * 0.70f, h * 0.38f), strokeWidth)
            }

            KelpIconType.SERIES -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.12f, h * 0.26f),
                    size = Size(w * 0.76f, h * 0.50f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = stroke
                )
                drawLine(color, Offset(w * 0.32f, h * 0.86f), Offset(w * 0.68f, h * 0.86f), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(w * 0.50f, h * 0.76f), Offset(w * 0.50f, h * 0.86f), strokeWidth)
                val tri = Path().apply {
                    moveTo(w * 0.43f, h * 0.40f)
                    lineTo(w * 0.61f, h * 0.51f)
                    lineTo(w * 0.43f, h * 0.62f)
                    close()
                }
                drawPath(tri, color = color)
            }

            KelpIconType.LIVE_TV -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.14f, h * 0.30f),
                    size = Size(w * 0.72f, h * 0.52f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = stroke
                )
                drawLine(color, Offset(w * 0.34f, h * 0.14f), Offset(w * 0.50f, h * 0.30f), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(w * 0.66f, h * 0.14f), Offset(w * 0.50f, h * 0.30f), strokeWidth, StrokeCap.Round)
                drawCircle(color = color, radius = w * 0.06f, center = Offset(w * 0.50f, h * 0.56f))
            }

            KelpIconType.LIBRARY -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.24f, h * 0.16f),
                    size = Size(w * 0.52f, h * 0.68f),
                    cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
                    style = stroke
                )
                val ribbon = Path().apply {
                    moveTo(w * 0.38f, h * 0.16f)
                    lineTo(w * 0.38f, h * 0.52f)
                    lineTo(w * 0.50f, h * 0.43f)
                    lineTo(w * 0.62f, h * 0.52f)
                    lineTo(w * 0.62f, h * 0.16f)
                }
                drawPath(ribbon, color = color, style = stroke)
            }

            KelpIconType.SETTINGS -> {
                val cx = w * 0.50f
                val cy = h * 0.50f
                drawCircle(color = color, radius = w * 0.15f, center = Offset(cx, cy), style = stroke)
                drawCircle(color = color, radius = w * 0.31f, center = Offset(cx, cy), style = stroke)
                val dirs = listOf(
                    Offset(0f, -1f), Offset(0f, 1f), Offset(-1f, 0f), Offset(1f, 0f),
                    Offset(-0.707f, -0.707f), Offset(0.707f, -0.707f),
                    Offset(-0.707f, 0.707f), Offset(0.707f, 0.707f)
                )
                for (d in dirs) {
                    drawLine(
                        color = color,
                        start = Offset(cx + d.x * w * 0.30f, cy + d.y * h * 0.30f),
                        end = Offset(cx + d.x * w * 0.41f, cy + d.y * h * 0.41f),
                        strokeWidth = strokeWidth * 1.15f,
                        cap = StrokeCap.Round
                    )
                }
            }

            KelpIconType.PLUS -> {
                drawLine(color, Offset(w * 0.50f, h * 0.20f), Offset(w * 0.50f, h * 0.80f), strokeWidth * 1.1f, StrokeCap.Round)
                drawLine(color, Offset(w * 0.20f, h * 0.50f), Offset(w * 0.80f, h * 0.50f), strokeWidth * 1.1f, StrokeCap.Round)
            }

            KelpIconType.MINUS -> {
                drawLine(color, Offset(w * 0.22f, h * 0.50f), Offset(w * 0.78f, h * 0.50f), strokeWidth * 1.1f, StrokeCap.Round)
            }

            KelpIconType.CHECK -> {
                val path = Path().apply {
                    moveTo(w * 0.18f, h * 0.52f)
                    lineTo(w * 0.41f, h * 0.75f)
                    lineTo(w * 0.83f, h * 0.26f)
                }
                drawPath(path, color = color, style = Stroke(width = strokeWidth * 1.15f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }

            KelpIconType.CLOSE -> {
                drawLine(color, Offset(w * 0.24f, h * 0.24f), Offset(w * 0.76f, h * 0.76f), strokeWidth * 1.1f, StrokeCap.Round)
                drawLine(color, Offset(w * 0.76f, h * 0.24f), Offset(w * 0.24f, h * 0.76f), strokeWidth * 1.1f, StrokeCap.Round)
            }

            KelpIconType.ARROW_LEFT -> {
                drawLine(color, Offset(w * 0.80f, h * 0.50f), Offset(w * 0.22f, h * 0.50f), strokeWidth, StrokeCap.Round)
                val head = Path().apply {
                    moveTo(w * 0.46f, h * 0.24f)
                    lineTo(w * 0.20f, h * 0.50f)
                    lineTo(w * 0.46f, h * 0.76f)
                }
                drawPath(head, color = color, style = stroke)
            }

            KelpIconType.ARROW_RIGHT -> {
                drawLine(color, Offset(w * 0.20f, h * 0.50f), Offset(w * 0.78f, h * 0.50f), strokeWidth, StrokeCap.Round)
                val head = Path().apply {
                    moveTo(w * 0.54f, h * 0.24f)
                    lineTo(w * 0.80f, h * 0.50f)
                    lineTo(w * 0.54f, h * 0.76f)
                }
                drawPath(head, color = color, style = stroke)
            }

            KelpIconType.ARROW_UP -> {
                drawLine(color, Offset(w * 0.50f, h * 0.80f), Offset(w * 0.50f, h * 0.22f), strokeWidth, StrokeCap.Round)
                val head = Path().apply {
                    moveTo(w * 0.26f, h * 0.46f)
                    lineTo(w * 0.50f, h * 0.20f)
                    lineTo(w * 0.74f, h * 0.46f)
                }
                drawPath(head, color = color, style = stroke)
            }

            KelpIconType.ARROW_DOWN -> {
                drawLine(color, Offset(w * 0.50f, h * 0.20f), Offset(w * 0.50f, h * 0.78f), strokeWidth, StrokeCap.Round)
                val head = Path().apply {
                    moveTo(w * 0.26f, h * 0.54f)
                    lineTo(w * 0.50f, h * 0.80f)
                    lineTo(w * 0.74f, h * 0.54f)
                }
                drawPath(head, color = color, style = stroke)
            }

            KelpIconType.CHEVRON_RIGHT -> {
                val path = Path().apply {
                    moveTo(w * 0.36f, h * 0.22f)
                    lineTo(w * 0.66f, h * 0.50f)
                    lineTo(w * 0.36f, h * 0.78f)
                }
                drawPath(path, color = color, style = stroke)
            }

            KelpIconType.INFO -> {
                drawCircle(color = color, radius = w * 0.38f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
                drawCircle(color = color, radius = strokeWidth * 0.65f, center = Offset(w * 0.50f, h * 0.31f))
                drawLine(color, Offset(w * 0.50f, h * 0.45f), Offset(w * 0.50f, h * 0.71f), strokeWidth, StrokeCap.Round)
            }

            KelpIconType.SUBTITLES -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.12f, h * 0.22f),
                    size = Size(w * 0.76f, h * 0.56f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = stroke
                )
                drawLine(color, Offset(w * 0.26f, h * 0.45f), Offset(w * 0.54f, h * 0.45f), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(w * 0.64f, h * 0.45f), Offset(w * 0.74f, h * 0.45f), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(w * 0.26f, h * 0.61f), Offset(w * 0.42f, h * 0.61f), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(w * 0.52f, h * 0.61f), Offset(w * 0.74f, h * 0.61f), strokeWidth, StrokeCap.Round)
            }

            KelpIconType.AUDIO_WAVE -> {
                drawLine(color, Offset(w * 0.20f, h * 0.38f), Offset(w * 0.20f, h * 0.62f), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(w * 0.35f, h * 0.22f), Offset(w * 0.35f, h * 0.78f), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(w * 0.50f, h * 0.14f), Offset(w * 0.50f, h * 0.86f), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(w * 0.65f, h * 0.28f), Offset(w * 0.65f, h * 0.72f), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(w * 0.80f, h * 0.40f), Offset(w * 0.80f, h * 0.60f), strokeWidth, StrokeCap.Round)
            }

            KelpIconType.CHAPTERS -> {
                for (idx in 0..2) {
                    val y = h * (0.28f + idx * 0.22f)
                    drawCircle(color = color, radius = strokeWidth * 0.6f, center = Offset(w * 0.22f, y))
                    drawLine(color, Offset(w * 0.36f, y), Offset(w * 0.82f, y), strokeWidth, StrokeCap.Round)
                }
            }

            KelpIconType.ASPECT_RATIO -> {
                val p1 = Path().apply {
                    moveTo(w * 0.16f, h * 0.38f)
                    lineTo(w * 0.16f, h * 0.20f)
                    lineTo(w * 0.36f, h * 0.20f)
                }
                val p2 = Path().apply {
                    moveTo(w * 0.64f, h * 0.20f)
                    lineTo(w * 0.84f, h * 0.20f)
                    lineTo(w * 0.84f, h * 0.38f)
                }
                val p3 = Path().apply {
                    moveTo(w * 0.84f, h * 0.62f)
                    lineTo(w * 0.84f, h * 0.80f)
                    lineTo(w * 0.64f, h * 0.80f)
                }
                val p4 = Path().apply {
                    moveTo(w * 0.36f, h * 0.80f)
                    lineTo(w * 0.16f, h * 0.80f)
                    lineTo(w * 0.16f, h * 0.62f)
                }
                drawPath(p1, color = color, style = stroke)
                drawPath(p2, color = color, style = stroke)
                drawPath(p3, color = color, style = stroke)
                drawPath(p4, color = color, style = stroke)
            }

            KelpIconType.EXTENSION_ADDON -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.18f, h * 0.26f),
                    size = Size(w * 0.56f, h * 0.56f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = stroke
                )
                drawCircle(color = color, radius = w * 0.11f, center = Offset(w * 0.46f, h * 0.18f), style = stroke)
                drawCircle(color = color, radius = w * 0.11f, center = Offset(w * 0.81f, h * 0.54f), style = stroke)
            }

            KelpIconType.FOLDER -> {
                val path = Path().apply {
                    moveTo(w * 0.12f, h * 0.24f)
                    lineTo(w * 0.40f, h * 0.24f)
                    lineTo(w * 0.48f, h * 0.34f)
                    lineTo(w * 0.88f, h * 0.34f)
                    lineTo(w * 0.88f, h * 0.78f)
                    lineTo(w * 0.12f, h * 0.78f)
                    close()
                }
                drawPath(path, color = color, style = stroke)
            }

            KelpIconType.CLOUD_TRAKT -> {
                val path = Path().apply {
                    moveTo(w * 0.26f, h * 0.74f)
                    lineTo(w * 0.74f, h * 0.74f)
                    arcTo(Rect(w * 0.60f, h * 0.42f, w * 0.88f, h * 0.74f), 90f, -180f, false)
                    arcTo(Rect(w * 0.30f, h * 0.22f, w * 0.70f, h * 0.62f), 0f, -180f, false)
                    arcTo(Rect(w * 0.12f, h * 0.42f, w * 0.40f, h * 0.74f), 270f, -180f, false)
                    close()
                }
                drawPath(path, color = color, style = stroke)
            }

            KelpIconType.QR_CODE -> {
                val boxSize = Size(w * 0.28f, h * 0.28f)
                drawRoundRect(color, Offset(w * 0.14f, h * 0.14f), boxSize, CornerRadius(2f, 2f), style = stroke)
                drawRoundRect(color, Offset(w * 0.58f, h * 0.14f), boxSize, CornerRadius(2f, 2f), style = stroke)
                drawRoundRect(color, Offset(w * 0.14f, h * 0.58f), boxSize, CornerRadius(2f, 2f), style = stroke)
                drawRect(color, Offset(w * 0.58f, h * 0.58f), Size(w * 0.12f, h * 0.12f))
                drawRect(color, Offset(w * 0.74f, h * 0.74f), Size(w * 0.12f, h * 0.12f))
                drawRect(color, Offset(w * 0.58f, h * 0.74f), Size(w * 0.08f, h * 0.08f))
            }

            KelpIconType.DATABASE -> {
                drawOval(color, Offset(w * 0.18f, h * 0.16f), Size(w * 0.64f, h * 0.22f), style = stroke)
                drawLine(color, Offset(w * 0.18f, h * 0.27f), Offset(w * 0.18f, h * 0.73f), strokeWidth)
                drawLine(color, Offset(w * 0.82f, h * 0.27f), Offset(w * 0.82f, h * 0.73f), strokeWidth)
                drawArc(color, 0f, 180f, false, Offset(w * 0.18f, h * 0.39f), Size(w * 0.64f, h * 0.22f), style = stroke)
                drawArc(color, 0f, 180f, false, Offset(w * 0.18f, h * 0.62f), Size(w * 0.64f, h * 0.22f), style = stroke)
            }

            KelpIconType.PALETTE -> {
                drawCircle(color, radius = w * 0.38f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
                drawCircle(color, radius = w * 0.06f, center = Offset(w * 0.35f, h * 0.38f))
                drawCircle(color, radius = w * 0.06f, center = Offset(w * 0.50f, h * 0.28f))
                drawCircle(color, radius = w * 0.06f, center = Offset(w * 0.66f, h * 0.38f))
                drawCircle(color, radius = w * 0.08f, center = Offset(w * 0.60f, h * 0.64f), style = stroke)
            }

            KelpIconType.TRASH -> {
                drawLine(color, Offset(w * 0.18f, h * 0.26f), Offset(w * 0.82f, h * 0.26f), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(w * 0.38f, h * 0.16f), Offset(w * 0.62f, h * 0.16f), strokeWidth, StrokeCap.Round)
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.26f, h * 0.26f),
                    size = Size(w * 0.48f, h * 0.58f),
                    cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
                    style = stroke
                )
                drawLine(color, Offset(w * 0.42f, h * 0.40f), Offset(w * 0.42f, h * 0.70f), strokeWidth * 0.85f, StrokeCap.Round)
                drawLine(color, Offset(w * 0.58f, h * 0.40f), Offset(w * 0.58f, h * 0.70f), strokeWidth * 0.85f, StrokeCap.Round)
            }

            KelpIconType.WARNING -> {
                val path = Path().apply {
                    moveTo(w * 0.50f, h * 0.16f)
                    lineTo(w * 0.88f, h * 0.82f)
                    lineTo(w * 0.12f, h * 0.82f)
                    close()
                }
                drawPath(path, color = color, style = stroke)
                drawLine(color, Offset(w * 0.50f, h * 0.38f), Offset(w * 0.50f, h * 0.58f), strokeWidth, StrokeCap.Round)
                drawCircle(color, radius = strokeWidth * 0.65f, center = Offset(w * 0.50f, h * 0.70f))
            }

            KelpIconType.SHIELD_LEGAL -> {
                val path = Path().apply {
                    moveTo(w * 0.50f, h * 0.12f)
                    lineTo(w * 0.84f, h * 0.26f)
                    lineTo(w * 0.84f, h * 0.54f)
                    lineTo(w * 0.50f, h * 0.88f)
                    lineTo(w * 0.16f, h * 0.54f)
                    lineTo(w * 0.16f, h * 0.26f)
                    close()
                }
                drawPath(path, color = color, style = stroke)
                val check = Path().apply {
                    moveTo(w * 0.35f, h * 0.50f)
                    lineTo(w * 0.46f, h * 0.61f)
                    lineTo(w * 0.66f, h * 0.39f)
                }
                drawPath(check, color = color, style = stroke)
            }

            KelpIconType.STAR -> {
                val path = Path().apply {
                    moveTo(w * 0.50f, h * 0.12f)
                    lineTo(w * 0.62f, h * 0.38f)
                    lineTo(w * 0.90f, h * 0.41f)
                    lineTo(w * 0.69f, h * 0.60f)
                    lineTo(w * 0.75f, h * 0.88f)
                    lineTo(w * 0.50f, h * 0.74f)
                    lineTo(w * 0.25f, h * 0.88f)
                    lineTo(w * 0.31f, h * 0.60f)
                    lineTo(w * 0.10f, h * 0.41f)
                    lineTo(w * 0.38f, h * 0.38f)
                    close()
                }
                drawPath(path, color = color)
            }

            KelpIconType.USER_PROFILE -> {
                drawCircle(color, radius = w * 0.18f, center = Offset(w * 0.50f, h * 0.32f), style = stroke)
                drawArc(
                    color = color,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.18f, h * 0.56f),
                    size = Size(w * 0.64f, h * 0.48f),
                    style = stroke
                )
            }

            KelpIconType.REFRESH -> {
                drawArc(
                    color = color,
                    startAngle = -60f,
                    sweepAngle = 290f,
                    useCenter = false,
                    topLeft = Offset(w * 0.18f, h * 0.18f),
                    size = Size(w * 0.64f, h * 0.64f),
                    style = stroke
                )
                val arrow = Path().apply {
                    moveTo(w * 0.60f, h * 0.12f)
                    lineTo(w * 0.76f, h * 0.24f)
                    lineTo(w * 0.58f, h * 0.32f)
                }
                drawPath(arrow, color = color, style = stroke)
            }

            KelpIconType.LOCK -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.22f, h * 0.44f),
                    size = Size(w * 0.56f, h * 0.42f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = stroke
                )
                drawArc(
                    color = color,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.32f, h * 0.18f),
                    size = Size(w * 0.36f, h * 0.42f),
                    style = stroke
                )
                drawCircle(color, radius = w * 0.05f, center = Offset(w * 0.50f, h * 0.64f))
            }

            KelpIconType.KEY -> {
                drawCircle(color, radius = w * 0.18f, center = Offset(w * 0.32f, h * 0.50f), style = stroke)
                drawLine(color, Offset(w * 0.50f, h * 0.50f), Offset(w * 0.86f, h * 0.50f), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(w * 0.72f, h * 0.50f), Offset(w * 0.72f, h * 0.66f), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(w * 0.84f, h * 0.50f), Offset(w * 0.84f, h * 0.62f), strokeWidth, StrokeCap.Round)
            }

            KelpIconType.LINK -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.14f, h * 0.34f),
                    size = Size(w * 0.38f, h * 0.32f),
                    cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
                    style = stroke
                )
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.48f, h * 0.34f),
                    size = Size(w * 0.38f, h * 0.32f),
                    cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
                    style = stroke
                )
                drawLine(color, Offset(w * 0.36f, h * 0.50f), Offset(w * 0.64f, h * 0.50f), strokeWidth, StrokeCap.Round)
            }

            KelpIconType.FILE_JSON -> {
                val doc = Path().apply {
                    moveTo(w * 0.22f, h * 0.14f)
                    lineTo(w * 0.60f, h * 0.14f)
                    lineTo(w * 0.78f, h * 0.32f)
                    lineTo(w * 0.78f, h * 0.86f)
                    lineTo(w * 0.22f, h * 0.86f)
                    close()
                }
                drawPath(doc, color = color, style = stroke)
                drawLine(color, Offset(w * 0.36f, h * 0.48f), Offset(w * 0.64f, h * 0.48f), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(w * 0.36f, h * 0.64f), Offset(w * 0.56f, h * 0.64f), strokeWidth, StrokeCap.Round)
            }

            KelpIconType.SLIDERS -> {
                drawLine(color, Offset(w * 0.18f, h * 0.28f), Offset(w * 0.82f, h * 0.28f), strokeWidth, StrokeCap.Round)
                drawCircle(color, radius = w * 0.08f, center = Offset(w * 0.36f, h * 0.28f))
                drawLine(color, Offset(w * 0.18f, h * 0.52f), Offset(w * 0.82f, h * 0.52f), strokeWidth, StrokeCap.Round)
                drawCircle(color, radius = w * 0.08f, center = Offset(w * 0.64f, h * 0.52f))
                drawLine(color, Offset(w * 0.18f, h * 0.76f), Offset(w * 0.82f, h * 0.76f), strokeWidth, StrokeCap.Round)
                drawCircle(color, radius = w * 0.08f, center = Offset(w * 0.44f, h * 0.76f))
            }

            KelpIconType.GRID -> {
                val s = Size(w * 0.30f, h * 0.30f)
                val cr = CornerRadius(w * 0.05f, w * 0.05f)
                drawRoundRect(color, Offset(w * 0.16f, h * 0.16f), s, cr, style = stroke)
                drawRoundRect(color, Offset(w * 0.54f, h * 0.16f), s, cr, style = stroke)
                drawRoundRect(color, Offset(w * 0.16f, h * 0.54f), s, cr, style = stroke)
                drawRoundRect(color, Offset(w * 0.54f, h * 0.54f), s, cr, style = stroke)
            }

            KelpIconType.TIMELINE_LIST -> {
                for (idx in 0..2) {
                    val y = h * (0.24f + idx * 0.24f)
                    drawRoundRect(color, Offset(w * 0.16f, y - h * 0.06f), Size(w * 0.16f, h * 0.12f), CornerRadius(3f, 3f), style = stroke)
                    drawLine(color, Offset(w * 0.40f, y), Offset(w * 0.84f, y), strokeWidth, StrokeCap.Round)
                }
            }

            KelpIconType.EYE -> {
                val path = Path().apply {
                    moveTo(w * 0.10f, h * 0.50f)
                    quadraticTo(w * 0.50f, h * 0.16f, w * 0.90f, h * 0.50f)
                    quadraticTo(w * 0.50f, h * 0.84f, w * 0.10f, h * 0.50f)
                    close()
                }
                drawPath(path, color = color, style = stroke)
                drawCircle(color, radius = w * 0.12f, center = Offset(w * 0.50f, h * 0.50f))
            }

            KelpIconType.DOWNLOAD -> {
                drawLine(color, Offset(w * 0.50f, h * 0.16f), Offset(w * 0.50f, h * 0.64f), strokeWidth, StrokeCap.Round)
                val arrow = Path().apply {
                    moveTo(w * 0.30f, h * 0.46f)
                    lineTo(w * 0.50f, h * 0.66f)
                    lineTo(w * 0.70f, h * 0.46f)
                }
                drawPath(arrow, color = color, style = stroke)
                val tray = Path().apply {
                    moveTo(w * 0.18f, h * 0.68f)
                    lineTo(w * 0.18f, h * 0.82f)
                    lineTo(w * 0.82f, h * 0.82f)
                    lineTo(w * 0.82f, h * 0.68f)
                }
                drawPath(tray, color = color, style = stroke)
            }

            KelpIconType.OFFLINE_CHECK -> {
                drawCircle(color = color, radius = w * 0.38f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
                val check = Path().apply {
                    moveTo(w * 0.33f, h * 0.52f)
                    lineTo(w * 0.46f, h * 0.64f)
                    lineTo(w * 0.68f, h * 0.38f)
                }
                drawPath(check, color = color, style = stroke)
            }

            KelpIconType.COLLECTION -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.16f, h * 0.28f),
                    size = Size(w * 0.56f, h * 0.56f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = stroke
                )
                val back = Path().apply {
                    moveTo(w * 0.32f, h * 0.28f)
                    lineTo(w * 0.32f, h * 0.16f)
                    lineTo(w * 0.84f, h * 0.16f)
                    lineTo(w * 0.84f, h * 0.68f)
                    lineTo(w * 0.72f, h * 0.68f)
                }
                drawPath(back, color = color, style = stroke)
            }

            KelpIconType.HEART -> {
                val path = Path().apply {
                    moveTo(w * 0.50f, h * 0.80f)
                    cubicTo(w * 0.14f, h * 0.56f, w * 0.12f, h * 0.24f, w * 0.32f, h * 0.20f)
                    cubicTo(w * 0.42f, h * 0.18f, w * 0.48f, h * 0.26f, w * 0.50f, h * 0.32f)
                    cubicTo(w * 0.52f, h * 0.26f, w * 0.58f, h * 0.18f, w * 0.68f, h * 0.20f)
                    cubicTo(w * 0.88f, h * 0.24f, w * 0.86f, h * 0.56f, w * 0.50f, h * 0.80f)
                    close()
                }
                drawPath(path, color = color, style = stroke)
            }

            KelpIconType.SORT -> {
                drawLine(color, Offset(w * 0.16f, h * 0.28f), Offset(w * 0.84f, h * 0.28f), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(w * 0.16f, h * 0.50f), Offset(w * 0.64f, h * 0.50f), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(w * 0.16f, h * 0.72f), Offset(w * 0.44f, h * 0.72f), strokeWidth, StrokeCap.Round)
            }

            KelpIconType.FILTER -> {
                val funnel = Path().apply {
                    moveTo(w * 0.16f, h * 0.22f)
                    lineTo(w * 0.84f, h * 0.22f)
                    lineTo(w * 0.58f, h * 0.52f)
                    lineTo(w * 0.58f, h * 0.80f)
                    lineTo(w * 0.42f, h * 0.72f)
                    lineTo(w * 0.42f, h * 0.52f)
                    close()
                }
                drawPath(funnel, color = color, style = stroke)
            }

            KelpIconType.MORE_VERT -> {
                drawCircle(color, radius = w * 0.08f, center = Offset(w * 0.50f, h * 0.24f))
                drawCircle(color, radius = w * 0.08f, center = Offset(w * 0.50f, h * 0.50f))
                drawCircle(color, radius = w * 0.08f, center = Offset(w * 0.50f, h * 0.76f))
            }

            KelpIconType.HARD_DRIVE -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.14f, h * 0.26f),
                    size = Size(w * 0.72f, h * 0.48f),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                    style = stroke
                )
                drawLine(color, Offset(w * 0.14f, h * 0.54f), Offset(w * 0.86f, h * 0.54f), strokeWidth)
                drawCircle(color, radius = w * 0.05f, center = Offset(w * 0.70f, h * 0.64f))
                drawCircle(color, radius = w * 0.05f, center = Offset(w * 0.54f, h * 0.64f))
            }

            KelpIconType.SYNC -> {
                drawArc(
                    color = color,
                    startAngle = -145f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(w * 0.18f, h * 0.18f),
                    size = Size(w * 0.64f, h * 0.64f),
                    style = stroke
                )
                drawArc(
                    color = color,
                    startAngle = 35f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(w * 0.18f, h * 0.18f),
                    size = Size(w * 0.64f, h * 0.64f),
                    style = stroke
                )
                val topArrow = Path().apply {
                    moveTo(w * 0.72f, h * 0.22f)
                    lineTo(w * 0.84f, h * 0.44f)
                    lineTo(w * 0.62f, h * 0.40f)
                }
                drawPath(topArrow, color = color, style = stroke)
                val botArrow = Path().apply {
                    moveTo(w * 0.28f, h * 0.78f)
                    lineTo(w * 0.16f, h * 0.56f)
                    lineTo(w * 0.38f, h * 0.60f)
                }
                drawPath(botArrow, color = color, style = stroke)
            }

            KelpIconType.QR_SCAN -> {
                val c = w * 0.22f
                val m = w * 0.16f
                val e = w * 0.84f
                // Top-left bracket
                drawLine(color, Offset(m, m + c), Offset(m, m), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(m, m), Offset(m + c, m), strokeWidth, StrokeCap.Round)
                // Top-right bracket
                drawLine(color, Offset(e - c, m), Offset(e, m), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(e, m), Offset(e, m + c), strokeWidth, StrokeCap.Round)
                // Bottom-left bracket
                drawLine(color, Offset(m, e - c), Offset(m, e), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(m, e), Offset(m + c, e), strokeWidth, StrokeCap.Round)
                // Bottom-right bracket
                drawLine(color, Offset(e - c, e), Offset(e, e), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(e, e), Offset(e, e - c), strokeWidth, StrokeCap.Round)
                // Center scan line
                drawLine(color, Offset(w * 0.24f, h * 0.50f), Offset(w * 0.76f, h * 0.50f), strokeWidth, StrokeCap.Round)
            }

            KelpIconType.CAST -> {
                val frame = Path().apply {
                    moveTo(w * 0.14f, h * 0.36f)
                    lineTo(w * 0.14f, h * 0.22f)
                    lineTo(w * 0.86f, h * 0.22f)
                    lineTo(w * 0.86f, h * 0.78f)
                    lineTo(w * 0.58f, h * 0.78f)
                }
                drawPath(frame, color = color, style = stroke)
                drawCircle(color, radius = w * 0.055f, center = Offset(w * 0.18f, h * 0.76f))
                drawArc(
                    color = color,
                    startAngle = -90f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(w * 0.02f, h * 0.60f),
                    size = Size(w * 0.32f, h * 0.32f),
                    style = stroke
                )
                drawArc(
                    color = color,
                    startAngle = -90f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(-w * 0.12f, h * 0.46f),
                    size = Size(w * 0.60f, h * 0.60f),
                    style = stroke
                )
            }

            KelpIconType.BRIGHTNESS -> {
                drawCircle(color = color, radius = w * 0.18f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
                val dirs = listOf(
                    Offset(0f, -1f), Offset(0f, 1f), Offset(-1f, 0f), Offset(1f, 0f),
                    Offset(-0.707f, -0.707f), Offset(0.707f, -0.707f),
                    Offset(-0.707f, 0.707f), Offset(0.707f, 0.707f)
                )
                dirs.forEach { d ->
                    drawLine(
                        color = color,
                        start = Offset(w * 0.50f + d.x * w * 0.28f, h * 0.50f + d.y * h * 0.28f),
                        end = Offset(w * 0.50f + d.x * w * 0.39f, h * 0.50f + d.y * h * 0.39f),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round
                    )
                }
            }

            KelpIconType.VOLUME -> {
                val speaker = Path().apply {
                    moveTo(w * 0.16f, h * 0.38f)
                    lineTo(w * 0.32f, h * 0.38f)
                    lineTo(w * 0.52f, h * 0.22f)
                    lineTo(w * 0.52f, h * 0.78f)
                    lineTo(w * 0.32f, h * 0.62f)
                    lineTo(w * 0.16f, h * 0.62f)
                    close()
                }
                drawPath(speaker, color = color, style = stroke)
                drawArc(
                    color = color,
                    startAngle = -45f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(w * 0.50f, h * 0.34f),
                    size = Size(w * 0.22f, h * 0.32f),
                    style = stroke
                )
                drawArc(
                    color = color,
                    startAngle = -50f,
                    sweepAngle = 100f,
                    useCenter = false,
                    topLeft = Offset(w * 0.54f, h * 0.22f),
                    size = Size(w * 0.32f, h * 0.56f),
                    style = stroke
                )
            }

            KelpIconType.VOLUME_MUTE -> {
                val speaker = Path().apply {
                    moveTo(w * 0.14f, h * 0.38f)
                    lineTo(w * 0.30f, h * 0.38f)
                    lineTo(w * 0.50f, h * 0.22f)
                    lineTo(w * 0.50f, h * 0.78f)
                    lineTo(w * 0.30f, h * 0.62f)
                    lineTo(w * 0.14f, h * 0.62f)
                    close()
                }
                drawPath(speaker, color = color, style = stroke)
                drawLine(color, Offset(w * 0.64f, h * 0.38f), Offset(w * 0.86f, h * 0.62f), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(w * 0.86f, h * 0.38f), Offset(w * 0.64f, h * 0.62f), strokeWidth, StrokeCap.Round)
            }

            KelpIconType.UNLOCK -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.22f, h * 0.44f),
                    size = Size(w * 0.56f, h * 0.40f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = stroke
                )
                drawArc(
                    color = color,
                    startAngle = 180f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(w * 0.32f, h * 0.16f),
                    size = Size(w * 0.36f, h * 0.40f),
                    style = stroke
                )
                drawLine(color, Offset(w * 0.32f, h * 0.36f), Offset(w * 0.32f, h * 0.44f), strokeWidth)
            }

            KelpIconType.PIP -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.12f, h * 0.20f),
                    size = Size(w * 0.76f, h * 0.60f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = stroke
                )
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.48f, h * 0.48f),
                    size = Size(w * 0.32f, h * 0.24f),
                    cornerRadius = CornerRadius(w * 0.05f, w * 0.05f)
                )
            }

            KelpIconType.ROTATE -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.28f, h * 0.24f),
                    size = Size(w * 0.44f, h * 0.52f),
                    cornerRadius = CornerRadius(w * 0.07f, w * 0.07f),
                    style = stroke
                )
                drawArc(
                    color = color,
                    startAngle = -60f,
                    sweepAngle = 110f,
                    useCenter = false,
                    topLeft = Offset(w * 0.12f, h * 0.12f),
                    size = Size(w * 0.76f, h * 0.76f),
                    style = stroke
                )
                val arrow = Path().apply {
                    moveTo(w * 0.80f, h * 0.20f)
                    lineTo(w * 0.84f, h * 0.34f)
                    lineTo(w * 0.70f, h * 0.32f)
                }
                drawPath(arrow, color = color, style = stroke)
            }

            KelpIconType.WIFI -> {
                drawCircle(color, radius = w * 0.06f, center = Offset(w * 0.50f, h * 0.78f))
                drawArc(
                    color = color,
                    startAngle = -135f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(w * 0.32f, h * 0.52f),
                    size = Size(w * 0.36f, h * 0.36f),
                    style = stroke
                )
                drawArc(
                    color = color,
                    startAngle = -135f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(w * 0.16f, h * 0.32f),
                    size = Size(w * 0.68f, h * 0.68f),
                    style = stroke
                )
            }

            KelpIconType.PHONE -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.26f, h * 0.12f),
                    size = Size(w * 0.48f, h * 0.76f),
                    cornerRadius = CornerRadius(w * 0.09f, w * 0.09f),
                    style = stroke
                )
                drawLine(color, Offset(w * 0.44f, h * 0.76f), Offset(w * 0.56f, h * 0.76f), strokeWidth, StrokeCap.Round)
            }

            KelpIconType.DESKTOP -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.12f, h * 0.18f),
                    size = Size(w * 0.76f, h * 0.50f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = stroke
                )
                drawLine(color, Offset(w * 0.50f, h * 0.68f), Offset(w * 0.50f, h * 0.82f), strokeWidth)
                drawLine(color, Offset(w * 0.32f, h * 0.82f), Offset(w * 0.68f, h * 0.82f), strokeWidth, StrokeCap.Round)
            }

            KelpIconType.SPEED -> {
                drawArc(
                    color = color,
                    startAngle = 150f,
                    sweepAngle = 240f,
                    useCenter = false,
                    topLeft = Offset(w * 0.14f, h * 0.18f),
                    size = Size(w * 0.72f, h * 0.72f),
                    style = stroke
                )
                drawLine(color, Offset(w * 0.50f, h * 0.56f), Offset(w * 0.70f, h * 0.36f), strokeWidth, StrokeCap.Round)
                drawCircle(color, radius = w * 0.06f, center = Offset(w * 0.50f, h * 0.56f))
            }

            KelpIconType.COPY -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.30f, h * 0.28f),
                    size = Size(w * 0.52f, h * 0.56f),
                    cornerRadius = CornerRadius(w * 0.07f, w * 0.07f),
                    style = stroke
                )
                val back = Path().apply {
                    moveTo(w * 0.68f, h * 0.28f)
                    lineTo(w * 0.68f, h * 0.16f)
                    lineTo(w * 0.18f, h * 0.16f)
                    lineTo(w * 0.18f, h * 0.72f)
                    lineTo(w * 0.30f, h * 0.72f)
                }
                drawPath(back, color = color, style = stroke)
            }

            KelpIconType.PASTE -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.20f, h * 0.22f),
                    size = Size(w * 0.60f, h * 0.64f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = stroke
                )
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.34f, h * 0.14f),
                    size = Size(w * 0.32f, h * 0.14f),
                    cornerRadius = CornerRadius(w * 0.04f, w * 0.04f),
                    style = stroke
                )
            }

            KelpIconType.SHARE -> {
                drawCircle(color, radius = w * 0.10f, center = Offset(w * 0.72f, h * 0.24f), style = stroke)
                drawCircle(color, radius = w * 0.10f, center = Offset(w * 0.26f, h * 0.50f), style = stroke)
                drawCircle(color, radius = w * 0.10f, center = Offset(w * 0.72f, h * 0.76f), style = stroke)
                drawLine(color, Offset(w * 0.35f, h * 0.45f), Offset(w * 0.63f, h * 0.29f), strokeWidth)
                drawLine(color, Offset(w * 0.35f, h * 0.55f), Offset(w * 0.63f, h * 0.71f), strokeWidth)
            }

            KelpIconType.EPG_GRID -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.12f, h * 0.16f),
                    size = Size(w * 0.76f, h * 0.68f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = stroke
                )
                drawLine(color, Offset(w * 0.12f, h * 0.38f), Offset(w * 0.88f, h * 0.38f), strokeWidth)
                drawLine(color, Offset(w * 0.12f, h * 0.61f), Offset(w * 0.88f, h * 0.61f), strokeWidth)
                drawLine(color, Offset(w * 0.36f, h * 0.16f), Offset(w * 0.36f, h * 0.84f), strokeWidth)
                drawLine(color, Offset(w * 0.64f, h * 0.38f), Offset(w * 0.64f, h * 0.61f), strokeWidth)
            }

            KelpIconType.CLOCK -> {
                drawCircle(color, radius = w * 0.36f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
                drawLine(color, Offset(w * 0.50f, h * 0.28f), Offset(w * 0.50f, h * 0.50f), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(w * 0.50f, h * 0.50f), Offset(w * 0.68f, h * 0.58f), strokeWidth, StrokeCap.Round)
            }

            KelpIconType.ARCHIVE -> {
                drawArc(
                    color = color,
                    startAngle = -50f,
                    sweepAngle = 275f,
                    useCenter = false,
                    topLeft = Offset(w * 0.16f, h * 0.16f),
                    size = Size(w * 0.68f, h * 0.68f),
                    style = stroke
                )
                val arrow = Path().apply {
                    moveTo(w * 0.14f, h * 0.22f)
                    lineTo(w * 0.16f, h * 0.42f)
                    lineTo(w * 0.34f, h * 0.36f)
                }
                drawPath(arrow, color = color, style = stroke)
                drawLine(color, Offset(w * 0.50f, h * 0.34f), Offset(w * 0.50f, h * 0.52f), strokeWidth, StrokeCap.Round)
                drawLine(color, Offset(w * 0.50f, h * 0.52f), Offset(w * 0.64f, h * 0.58f), strokeWidth, StrokeCap.Round)
            }

            KelpIconType.EDIT -> {
                val pen = Path().apply {
                    moveTo(w * 0.20f, h * 0.80f)
                    lineTo(w * 0.26f, h * 0.60f)
                    lineTo(w * 0.68f, h * 0.18f)
                    lineTo(w * 0.82f, h * 0.32f)
                    lineTo(w * 0.40f, h * 0.74f)
                    close()
                }
                drawPath(pen, color = color, style = stroke)
            }

            KelpIconType.EYE_OFF -> {
                val topArc = Path().apply {
                    moveTo(w * 0.12f, h * 0.50f)
                    cubicTo(w * 0.30f, h * 0.22f, w * 0.70f, h * 0.22f, w * 0.88f, h * 0.50f)
                }
                val bottomArc = Path().apply {
                    moveTo(w * 0.12f, h * 0.50f)
                    cubicTo(w * 0.30f, h * 0.78f, w * 0.70f, h * 0.78f, w * 0.88f, h * 0.50f)
                }
                drawPath(topArc, color = color, style = stroke)
                drawPath(bottomArc, color = color, style = stroke)
                drawLine(color, Offset(w * 0.18f, h * 0.18f), Offset(w * 0.82f, h * 0.82f), strokeWidth, StrokeCap.Round)
            }

            KelpIconType.RADIO_LIVE -> {
                drawCircle(color, radius = w * 0.12f, center = Offset(w * 0.50f, h * 0.50f))
                drawArc(
                    color = color,
                    startAngle = -45f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(w * 0.26f, h * 0.26f),
                    size = Size(w * 0.48f, h * 0.48f),
                    style = stroke
                )
                drawArc(
                    color = color,
                    startAngle = 135f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(w * 0.26f, h * 0.26f),
                    size = Size(w * 0.48f, h * 0.48f),
                    style = stroke
                )
                drawArc(
                    color = color,
                    startAngle = -52f,
                    sweepAngle = 104f,
                    useCenter = false,
                    topLeft = Offset(w * 0.10f, h * 0.10f),
                    size = Size(w * 0.80f, h * 0.80f),
                    style = stroke
                )
                drawArc(
                    color = color,
                    startAngle = 128f,
                    sweepAngle = 104f,
                    useCenter = false,
                    topLeft = Offset(w * 0.10f, h * 0.10f),
                    size = Size(w * 0.80f, h * 0.80f),
                    style = stroke
                )
            }

            KelpIconType.EXTERNAL_OPEN -> {
                val boxPath = Path().apply {
                    moveTo(w * 0.52f, h * 0.22f)
                    lineTo(w * 0.22f, h * 0.22f)
                    lineTo(w * 0.22f, h * 0.78f)
                    lineTo(w * 0.78f, h * 0.78f)
                    lineTo(w * 0.78f, h * 0.48f)
                }
                drawPath(boxPath, color = color, style = stroke)
                val arrowHead = Path().apply {
                    moveTo(w * 0.56f, h * 0.18f)
                    lineTo(w * 0.82f, h * 0.18f)
                    lineTo(w * 0.82f, h * 0.44f)
                }
                drawPath(arrowHead, color = color, style = stroke)
                drawLine(color, Offset(w * 0.46f, h * 0.54f), Offset(w * 0.80f, h * 0.20f), strokeWidth, StrokeCap.Round)
            }

            KelpIconType.POWER -> {
                drawArc(
                    color = color,
                    startAngle = -55f,
                    sweepAngle = 290f,
                    useCenter = false,
                    topLeft = Offset(w * 0.16f, h * 0.18f),
                    size = Size(w * 0.68f, h * 0.68f),
                    style = stroke
                )
                drawLine(
                    color = color,
                    start = Offset(w * 0.50f, h * 0.12f),
                    end = Offset(w * 0.50f, h * 0.50f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}
