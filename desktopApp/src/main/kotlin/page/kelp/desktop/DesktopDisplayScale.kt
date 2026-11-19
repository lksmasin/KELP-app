package page.kelp.desktop

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class DesktopDisplayProbe(
    val screenWidthPx: Int,
    val screenHeightPx: Int,
    val awtScale: Float,
    val detectedLinuxHiDpiFactor: Float
)

/**
 * Detects real HiDPI scale on Linux X11 / Wayland+XWayland (where OpenJDK AWT frequently reports
 * `density = 1.0` on 4K tablets and monitors) without ever double-scaling macOS, Windows, or
 * Linux sessions where AWT is already scaled (`awtScale > 1.05f`).
 */
object DesktopDisplayScale {

    private val XFT_DPI_REGEX = Regex("""(?im)^\s*Xft\.dpi\s*:\s*([0-9]+(?:\.[0-9]+)?)""")

    @Volatile
    private var cachedProbe: DesktopDisplayProbe? = null

    fun probe(): DesktopDisplayProbe {
        cachedProbe?.let { return it }
        val result = runCatching { performProbe() }.getOrElse {
            DesktopDisplayProbe(
                screenWidthPx = 1920,
                screenHeightPx = 1080,
                awtScale = 1f,
                detectedLinuxHiDpiFactor = 1f
            )
        }
        cachedProbe = result
        return result
    }

    /**
     * Computes a sensible initial floating window size that fills ~75-85% of the screen even when
     * AWT reports `scale = 1.0` on a 3K/4K Linux tablet, while preserving `1440×900` on Full HD.
     */
    fun computeInitialWindowSize(): DpSize {
        val info = probe()
        val desiredLogicalW = 1440f
        val desiredLogicalH = 900f

        val extraScale = if (info.awtScale <= 1.05f) info.detectedLinuxHiDpiFactor else 1f
        val maxAvailDpW = ((info.screenWidthPx / info.awtScale) * 0.88f).coerceAtLeast(960f)
        val maxAvailDpH = ((info.screenHeightPx / info.awtScale) * 0.86f).coerceAtLeast(600f)

        val targetW = (desiredLogicalW * extraScale).coerceAtMost(maxAvailDpW).roundToInt()
        val targetH = (desiredLogicalH * extraScale).coerceAtMost(maxAvailDpH).roundToInt()
        return DpSize(targetW.dp, targetH.dp)
    }

    private fun performProbe(): DesktopDisplayProbe {
        val ge = GraphicsEnvironment.getLocalGraphicsEnvironment()
        val device = ge.defaultScreenDevice
        val mode = device.displayMode
        val awtScale = runCatching {
            device.defaultConfiguration.defaultTransform.scaleX.toFloat().coerceIn(0.5f, 4f)
        }.getOrDefault(1f)

        val rawW = mode.width.takeIf { it > 0 } ?: 1920
        val rawH = mode.height.takeIf { it > 0 } ?: 1080
        // Some platforms report logical bounds in displayMode while others report physical pixels;
        // ensure physical width/height reflects at least `raw * awtScale` when needed.
        val physW = if (awtScale > 1.05f && rawW <= 2200) (rawW * awtScale).roundToInt() else rawW
        val physH = if (awtScale > 1.05f && rawH <= 1400) (rawH * awtScale).roundToInt() else rawH

        // If AWT already detected HiDPI scaling (macOS Retina, Windows HiDPI, Linux GDK_SCALE=2), do not stack another factor.
        if (awtScale > 1.05f) {
            return DesktopDisplayProbe(
                screenWidthPx = physW,
                screenHeightPx = physH,
                awtScale = awtScale,
                detectedLinuxHiDpiFactor = 1f
            )
        }

        val osName = System.getProperty("os.name").orEmpty().lowercase()
        val isLinux = osName.contains("linux")

        var detectedFactor = 1f
        if (isLinux) {
            // 1. Standard Linux DE scale environment variables
            val gdkScale = System.getenv("GDK_SCALE")?.trim()?.toFloatOrNull() ?: 1f
            val gdkDpiScale = System.getenv("GDK_DPI_SCALE")?.trim()?.toFloatOrNull() ?: 1f
            val qtScale = System.getenv("QT_SCALE_FACTOR")?.trim()?.toFloatOrNull() ?: 1f
            val elmScale = System.getenv("ELM_SCALE")?.trim()?.toFloatOrNull() ?: 1f

            val envFactor = max(
                gdkScale * gdkDpiScale,
                max(qtScale, elmScale)
            )
            if (envFactor > 1.05f) {
                detectedFactor = max(detectedFactor, envFactor)
            }

            // 2. X11 / XWayland Xft.dpi (populated by KDE Plasma, GNOME Wayland/X11, XFCE, Cinnamon, etc.)
            val xftFactor = readXftDpiScaleOrNull()
            if (xftFactor != null && xftFactor > 1.05f) {
                detectedFactor = max(detectedFactor, xftFactor)
            }

            // 3. AWT Toolkit screenResolution fallback (when X server reports true DPI > 96)
            val toolkitDpi = runCatching { Toolkit.getDefaultToolkit().screenResolution }.getOrDefault(96)
            if (toolkitDpi > 108) {
                detectedFactor = max(detectedFactor, toolkitDpi / 96f)
            }
        }

        // 4. High-resolution physical screen fallback (catches 3K/4K Linux tablets where Wayland/XWayland leaves Xft.dpi at 96)
        if (physW >= 2400 && physH >= 1350) {
            val resFactor = min(physW / 1920f, physH / 1080f)
            detectedFactor = max(detectedFactor, resFactor)
        }

        return DesktopDisplayProbe(
            screenWidthPx = physW,
            screenHeightPx = physH,
            awtScale = awtScale,
            detectedLinuxHiDpiFactor = detectedFactor.coerceIn(1f, 2.75f)
        )
    }

    private fun readXftDpiScaleOrNull(): Float? = runCatching {
        val process = ProcessBuilder("xrdb", "-query")
            .redirectErrorStream(true)
            .start()
        val finished = process.waitFor(400, TimeUnit.MILLISECONDS)
        if (!finished) {
            process.destroyForcibly()
            return@runCatching null
        }
        val output = process.inputStream.bufferedReader().use { it.readText() }
        val dpi = XFT_DPI_REGEX.find(output)?.groupValues?.getOrNull(1)?.toFloatOrNull() ?: return@runCatching null
        if (dpi in 72f..480f) dpi / 96f else null
    }.getOrNull()
}
