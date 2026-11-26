package page.kelp

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.awt.Taskbar
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import org.jetbrains.skia.Image
import page.kelp.desktop.DesktopDisplayScale
import page.kelp.desktop.KelpTvRootApp
import page.kelp.ui.KelpAppController

private fun loadDesktopWindowIcon(): Painter? {
    val bytes = Thread.currentThread().contextClassLoader
        ?.getResourceAsStream("icons/kelp_icon.png")
        ?.use { it.readBytes() }
        ?: return null

    // Best-effort native taskbar/dock icon on platforms supporting java.awt.Taskbar
    runCatching {
        if (Taskbar.isTaskbarSupported()) {
            val taskbar = Taskbar.getTaskbar()
            if (taskbar.isSupported(Taskbar.Feature.ICON_IMAGE)) {
                ImageIO.read(ByteArrayInputStream(bytes))?.let { taskbar.iconImage = it }
            }
        }
    }

    return runCatching {
        BitmapPainter(Image.makeFromEncoded(bytes).toComposeImageBitmap())
    }.getOrNull()
}

fun main() = application {
    val initialWindowSize = remember { DesktopDisplayScale.computeInitialWindowSize() }
    val windowIcon = remember { loadDesktopWindowIcon() }
    val windowState = rememberWindowState(
        placement = WindowPlacement.Floating,
        size = initialWindowSize
    )
    Window(
        onCloseRequest = ::exitApplication,
        state = windowState,
        title = "KELP",
        icon = windowIcon,
        onPreviewKeyEvent = { event ->
            if (event.type == KeyEventType.KeyDown && event.key == Key.F11) {
                windowState.placement = if (windowState.placement == WindowPlacement.Fullscreen) {
                    WindowPlacement.Floating
                } else {
                    WindowPlacement.Fullscreen
                }
                true
            } else {
                false
            }
        }
    ) {
        val controller = remember { KelpAppController() }
        DisposableEffect(controller) {
            onDispose {
                controller.dispose()
            }
        }
        KelpTvRootApp(
            controller = controller,
            isWindowMinimized = windowState.isMinimized
        )
    }
}
