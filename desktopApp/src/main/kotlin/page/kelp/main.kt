package page.kelp

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState

fun main() = application {
    val windowState = rememberWindowState(
        placement = WindowPlacement.Floating,
        size = DpSize(1440.dp, 900.dp)
    )
    Window(
        onCloseRequest = ::exitApplication,
        state = windowState,
        title = "KELP - Neutral Open-Source Media Center"
    ) {
        App()
    }
}
