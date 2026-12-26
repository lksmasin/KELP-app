package page.kelp

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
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
import kotlinx.coroutines.delay
import org.jetbrains.skia.Image
import page.kelp.core.diagnostics.installKelpCrashReporter
import page.kelp.core.player.LibMpvJnaBackend
import page.kelp.desktop.DesktopDisplayScale
import page.kelp.desktop.DesktopMediaKeyActions
import page.kelp.desktop.DesktopMediaKeysBridge
import page.kelp.desktop.DesktopMediaPlaybackMeta
import page.kelp.desktop.DesktopSleepInhibitor
import page.kelp.desktop.DesktopWindowStateStore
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

fun main() {
    installKelpCrashReporter()
    application {
        val initialWindowSize = remember { DesktopDisplayScale.computeInitialWindowSize() }
        val initialWindowConfig = remember(initialWindowSize) {
            DesktopWindowStateStore.load(initialWindowSize)
        }
        val windowIcon = remember { loadDesktopWindowIcon() }
        val windowState = rememberWindowState(
            placement = initialWindowConfig.placement,
            size = initialWindowConfig.size,
            position = initialWindowConfig.position
        )
        var lastFloatingSize by remember { mutableStateOf(initialWindowConfig.size) }
        var lastFloatingPosition by remember { mutableStateOf(initialWindowConfig.position) }
        var controllerRef by remember { mutableStateOf<KelpAppController?>(null) }

        fun toggleFullscreen() {
            windowState.placement = if (windowState.placement == WindowPlacement.Fullscreen) {
                WindowPlacement.Floating
            } else {
                WindowPlacement.Fullscreen
            }
        }

        LaunchedEffect(windowState.size, windowState.position, windowState.placement, windowState.isMinimized) {
            if (windowState.placement == WindowPlacement.Floating && !windowState.isMinimized) {
                lastFloatingSize = windowState.size
                lastFloatingPosition = windowState.position
            }
            delay(500L)
            DesktopWindowStateStore.save(
                windowState = windowState,
                lastFloatingSize = lastFloatingSize,
                lastFloatingPosition = lastFloatingPosition
            )
        }

        fun handleGlobalKeyEvent(event: KeyEvent): Boolean {
            if (event.type != KeyEventType.KeyDown) {
                return false
            }
            return when (event.key) {
                Key.F11 -> {
                    toggleFullscreen()
                    true
                }
                Key.MediaPlayPause -> {
                    val c = controllerRef
                    if (c != null && c.activeStream.value != null) {
                        c.playerBackend.togglePlayPause()
                        true
                    } else false
                }
                Key.MediaPlay -> {
                    val c = controllerRef
                    if (c != null && c.activeStream.value != null) {
                        c.playerBackend.play()
                        true
                    } else false
                }
                Key.MediaPause -> {
                    val c = controllerRef
                    if (c != null && c.activeStream.value != null) {
                        c.playerBackend.pause()
                        true
                    } else false
                }
                Key.MediaStop -> {
                    val c = controllerRef
                    if (c != null && c.activeStream.value != null) {
                        val d = c.detailState.value
                        c.stopPlaybackAndSaveProgress(d?.selectedSeason ?: 1, d?.selectedEpisode ?: 1)
                        true
                    } else false
                }
                Key.MediaNext -> {
                    val c = controllerRef
                    if (c != null && c.activeLiveSession.value != null) {
                        c.zapLiveChannel(+1)
                        true
                    } else if (c != null && c.activeStream.value != null) {
                        val d = c.detailState.value
                        if (c.nextEpisodeTarget.value != null) {
                            c.playNextEpisodeImmediate(d?.selectedSeason ?: 1, d?.selectedEpisode ?: 1)
                        } else {
                            val stepMs = c.appSettings.value.seekStepSeconds.coerceIn(5, 60) * 1_000L
                            c.playerBackend.seekTo(c.playerBackend.state.value.positionMs + stepMs)
                        }
                        true
                    } else false
                }
                Key.MediaPrevious -> {
                    val c = controllerRef
                    if (c != null && c.activeLiveSession.value != null) {
                        c.zapLiveChannel(-1)
                        true
                    } else if (c != null && c.activeStream.value != null) {
                        val stepMs = c.appSettings.value.seekStepSeconds.coerceIn(5, 60) * 1_000L
                        c.playerBackend.seekTo((c.playerBackend.state.value.positionMs - stepMs).coerceAtLeast(0L))
                        true
                    } else false
                }
                Key.VolumeMute -> {
                    val c = controllerRef
                    if (c != null && c.activeStream.value != null) {
                        c.playerBackend.toggleMute()
                        true
                    } else false
                }
                Key.VolumeUp -> {
                    val c = controllerRef
                    if (c != null && c.activeStream.value != null) {
                        val next = (c.playerBackend.state.value.volumePercent + 5).coerceIn(0, 150)
                        c.playerBackend.setVolume(next)
                        true
                    } else false
                }
                Key.VolumeDown -> {
                    val c = controllerRef
                    if (c != null && c.activeStream.value != null) {
                        val next = (c.playerBackend.state.value.volumePercent - 5).coerceIn(0, 150)
                        c.playerBackend.setVolume(next)
                        true
                    } else false
                }
                else -> false
            }
        }

        Window(
            onCloseRequest = {
                controllerRef?.let { c ->
                    if (c.activeStream.value != null && c.activeLiveSession.value == null) {
                        c.saveCurrentPlaybackProgress(periodic = false)
                    }
                    c.dispose()
                }
                DesktopWindowStateStore.save(
                    windowState = windowState,
                    lastFloatingSize = lastFloatingSize,
                    lastFloatingPosition = lastFloatingPosition
                )
                exitApplication()
            },
            state = windowState,
            title = "KELP",
            icon = windowIcon,
            onPreviewKeyEvent = ::handleGlobalKeyEvent
        ) {
            val controller = remember {
                KelpAppController().also { c ->
                    (c.playerBackend as? LibMpvJnaBackend)?.enableNativeWindowSupport(true)
                }
            }
            SideEffect { controllerRef = controller }

            val activeStream by controller.activeStream.collectAsState()
            val activeLiveSession by controller.activeLiveSession.collectAsState()
            val playerState by controller.playerBackend.state.collectAsState()
            val selectedMedia by controller.selectedMedia.collectAsState()

            val sleepInhibitor = remember { DesktopSleepInhibitor() }
            DisposableEffect(sleepInhibitor) {
                onDispose { sleepInhibitor.dispose() }
            }
            LaunchedEffect(activeStream != null, playerState.isPlaying) {
                sleepInhibitor.setInhibited(activeStream != null && playerState.isPlaying)
            }

            val mediaKeysBridge = remember(controller) {
                DesktopMediaKeysBridge(
                    actions = DesktopMediaKeyActions(
                        onPlayPause = {
                            if (controller.activeStream.value != null) {
                                controller.playerBackend.togglePlayPause()
                            }
                        },
                        onPlay = {
                            if (controller.activeStream.value != null) {
                                controller.playerBackend.play()
                            }
                        },
                        onPause = {
                            if (controller.activeStream.value != null) {
                                controller.playerBackend.pause()
                            }
                        },
                        onStop = {
                            if (controller.activeStream.value != null) {
                                val d = controller.detailState.value
                                controller.stopPlaybackAndSaveProgress(d?.selectedSeason ?: 1, d?.selectedEpisode ?: 1)
                            }
                        },
                        onNext = {
                            if (controller.activeLiveSession.value != null) {
                                controller.zapLiveChannel(+1)
                            } else if (controller.activeStream.value != null) {
                                val d = controller.detailState.value
                                if (controller.nextEpisodeTarget.value != null) {
                                    controller.playNextEpisodeImmediate(d?.selectedSeason ?: 1, d?.selectedEpisode ?: 1)
                                } else {
                                    val stepMs = controller.appSettings.value.seekStepSeconds.coerceIn(5, 60) * 1_000L
                                    controller.playerBackend.seekTo(controller.playerBackend.state.value.positionMs + stepMs)
                                }
                            }
                        },
                        onPrevious = {
                            if (controller.activeLiveSession.value != null) {
                                controller.zapLiveChannel(-1)
                            } else if (controller.activeStream.value != null) {
                                val stepMs = controller.appSettings.value.seekStepSeconds.coerceIn(5, 60) * 1_000L
                                controller.playerBackend.seekTo((controller.playerBackend.state.value.positionMs - stepMs).coerceAtLeast(0L))
                            }
                        }
                    )
                )
            }
            DisposableEffect(mediaKeysBridge) {
                mediaKeysBridge.start()
                onDispose { mediaKeysBridge.stop() }
            }
            LaunchedEffect(activeStream, activeLiveSession, playerState.isPlaying, selectedMedia) {
                val hasMedia = activeStream != null
                val title = activeLiveSession?.channel?.name
                    ?: selectedMedia?.title
                    ?: activeStream?.title
                    ?: ""
                val subtitle = activeLiveSession?.channel?.group
                    ?: activeStream?.sourceAddonName
                    ?: ""
                mediaKeysBridge.updateState(
                    DesktopMediaPlaybackMeta(
                        hasMedia = hasMedia,
                        isPlaying = hasMedia && playerState.isPlaying,
                        title = title,
                        subtitle = subtitle
                    )
                )
            }

            DisposableEffect(controller) {
                onDispose {
                    controller.dispose()
                }
            }
            KelpTvRootApp(
                controller = controller,
                hostWindow = window,
                isWindowMinimized = windowState.isMinimized,
                onPreviewGlobalKeyEvent = ::handleGlobalKeyEvent,
                onToggleFullscreen = ::toggleFullscreen,
                onExitApp = {
                    if (controller.activeStream.value != null && controller.activeLiveSession.value == null) {
                        controller.saveCurrentPlaybackProgress(periodic = false)
                    }
                    DesktopWindowStateStore.save(
                        windowState = windowState,
                        lastFloatingSize = lastFloatingSize,
                        lastFloatingPosition = lastFloatingPosition
                    )
                    controller.dispose()
                    exitApplication()
                }
            )
        }
    }
}
