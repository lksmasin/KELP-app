package page.kelp

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import page.kelp.desktop.KelpTvRootApp
import page.kelp.ui.KelpAppController

fun main() = application {
    val windowState = rememberWindowState(
        placement = WindowPlacement.Floating,
        size = DpSize(1440.dp, 900.dp)
    )
    Window(
        onCloseRequest = ::exitApplication,
        state = windowState,
        title = "KELP - Neutral Open-Source Media Center",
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
        KelpTvRootApp(controller = controller)
    }
}
