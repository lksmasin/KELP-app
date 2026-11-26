package page.kelp.desktop

import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import java.awt.GraphicsEnvironment
import kotlinx.serialization.Serializable
import page.kelp.core.addon.StremioAddonClient
import page.kelp.core.platform.getAppDataDirectoryPath
import page.kelp.core.platform.readTextFileOrNull
import page.kelp.core.platform.writeTextFile

@Serializable
data class PersistedDesktopWindowState(
    val x: Float? = null,
    val y: Float? = null,
    val width: Float = 1280f,
    val height: Float = 720f,
    val placement: String = "FLOATING"
)

data class DesktopScreenBounds(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int
)

data class ResolvedDesktopWindowConfig(
    val placement: WindowPlacement,
    val size: DpSize,
    val position: WindowPosition
)

/**
 * Persists and restores Desktop window size, position, and placement (`Floating`, `Maximized`, `Fullscreen`)
 * with multi-monitor bounds validation so unplugging a secondary monitor never leaves KELP off-screen.
 */
object DesktopWindowStateStore {
    private const val FILE_NAME = "desktop_window_state.json"
    private const val MIN_WIDTH_DP = 840f
    private const val MIN_HEIGHT_DP = 520f
    private const val MIN_VISIBLE_OVERLAP_PX = 100

    private fun stateFilePath(): String =
        "${getAppDataDirectoryPath().trimEnd('/', '\\')}/$FILE_NAME"

    fun querySystemScreenBounds(): List<DesktopScreenBounds> = runCatching {
        if (GraphicsEnvironment.isHeadless()) return emptyList()
        GraphicsEnvironment.getLocalGraphicsEnvironment()
            .screenDevices
            .mapNotNull { device ->
                val b = device.defaultConfiguration?.bounds ?: return@mapNotNull null
                if (b.width > 0 && b.height > 0) {
                    DesktopScreenBounds(b.x, b.y, b.width, b.height)
                } else null
            }
    }.getOrDefault(emptyList())

    fun load(defaultSize: DpSize): ResolvedDesktopWindowConfig {
        val raw = readTextFileOrNull(stateFilePath())
        val persisted = raw?.let {
            runCatching {
                StremioAddonClient.DefaultStremioJson.decodeFromString(
                    PersistedDesktopWindowState.serializer(),
                    it
                )
            }.getOrNull()
        }
        return resolveWindowConfig(
            persisted = persisted,
            defaultSize = defaultSize,
            screens = querySystemScreenBounds()
        )
    }

    internal fun resolveWindowConfig(
        persisted: PersistedDesktopWindowState?,
        defaultSize: DpSize,
        screens: List<DesktopScreenBounds>
    ): ResolvedDesktopWindowConfig {
        if (persisted == null) {
            return ResolvedDesktopWindowConfig(
                placement = WindowPlacement.Floating,
                size = defaultSize,
                position = WindowPosition.Aligned(Alignment.Center)
            )
        }

        val maxW = screens.maxOfOrNull { it.width.toFloat() }?.coerceAtLeast(MIN_WIDTH_DP) ?: 3840f
        val maxH = screens.maxOfOrNull { it.height.toFloat() }?.coerceAtLeast(MIN_HEIGHT_DP) ?: 2160f

        val clampedW = persisted.width.takeIf { it.isFinite() && it > 0f }
            ?.coerceIn(MIN_WIDTH_DP, maxW)
            ?: defaultSize.width.value
        val clampedH = persisted.height.takeIf { it.isFinite() && it > 0f }
            ?.coerceIn(MIN_HEIGHT_DP, maxH)
            ?: defaultSize.height.value

        val placement = when (persisted.placement.uppercase()) {
            "MAXIMIZED" -> WindowPlacement.Maximized
            "FULLSCREEN" -> WindowPlacement.Fullscreen
            else -> WindowPlacement.Floating
        }

        val px = persisted.x?.takeIf { it.isFinite() }
        val py = persisted.y?.takeIf { it.isFinite() }
        val position = if (px != null && py != null && isVisibleOnAnyScreen(px, py, clampedW, clampedH, screens)) {
            WindowPosition.Absolute(x = px.dp, y = py.dp)
        } else {
            WindowPosition.Aligned(Alignment.Center)
        }

        return ResolvedDesktopWindowConfig(
            placement = placement,
            size = DpSize(clampedW.dp, clampedH.dp),
            position = position
        )
    }

    internal fun isVisibleOnAnyScreen(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        screens: List<DesktopScreenBounds>
    ): Boolean {
        if (screens.isEmpty()) return true
        val winLeft = x
        val winRight = x + width
        val winTop = y
        val winBottom = y + height
        return screens.any { s ->
            val overlapX = minOf(winRight, (s.x + s.width).toFloat()) - maxOf(winLeft, s.x.toFloat())
            val overlapY = minOf(winBottom, (s.y + s.height).toFloat()) - maxOf(winTop, s.y.toFloat())
            // Keep title bar accessible inside screen vertical bounds too
            val titleBarVisible = winTop >= (s.y - 24).toFloat() && winTop <= (s.y + s.height - 60).toFloat()
            overlapX >= MIN_VISIBLE_OVERLAP_PX && overlapY >= MIN_VISIBLE_OVERLAP_PX && titleBarVisible
        }
    }

    fun save(
        windowState: WindowState,
        lastFloatingSize: DpSize,
        lastFloatingPosition: WindowPosition
    ) {
        if (windowState.isMinimized) return
        val placementWire = when (windowState.placement) {
            WindowPlacement.Maximized -> "MAXIMIZED"
            WindowPlacement.Fullscreen -> "FULLSCREEN"
            WindowPlacement.Floating -> "FLOATING"
        }
        val effectiveSize = if (windowState.placement == WindowPlacement.Floating) {
            windowState.size
        } else {
            lastFloatingSize
        }
        val effectivePos = if (windowState.placement == WindowPlacement.Floating) {
            windowState.position
        } else {
            lastFloatingPosition
        }
        val (posX, posY) = if (effectivePos is WindowPosition.Absolute) {
            effectivePos.x.value to effectivePos.y.value
        } else {
            null to null
        }
        val payload = PersistedDesktopWindowState(
            x = posX,
            y = posY,
            width = effectiveSize.width.value.coerceAtLeast(MIN_WIDTH_DP),
            height = effectiveSize.height.value.coerceAtLeast(MIN_HEIGHT_DP),
            placement = placementWire
        )
        runCatching {
            val encoded = StremioAddonClient.DefaultStremioJson.encodeToString(
                PersistedDesktopWindowState.serializer(),
                payload
            )
            writeTextFile(stateFilePath(), encoded)
        }
    }
}
