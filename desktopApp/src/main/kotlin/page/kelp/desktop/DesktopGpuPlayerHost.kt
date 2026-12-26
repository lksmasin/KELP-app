package page.kelp.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeDialog
import androidx.compose.ui.awt.SwingDialog
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.platform.unix.X11
import java.awt.Canvas
import java.awt.Dialog
import java.awt.Frame
import java.awt.Graphics
import java.awt.Rectangle
import java.awt.Window
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.HierarchyBoundsAdapter
import java.awt.event.HierarchyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import javax.swing.SwingUtilities
import javax.swing.WindowConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import page.kelp.core.i18n.LocalKelpStrings
import page.kelp.core.player.LibMpvJnaBackend
import page.kelp.ui.LocalUiScaleDiagnostics

/**
 * True when the desktop video player is being rendered inside the translucent Compose overlay
 * floating directly over a native zero-copy `libmpv` GPU surface (`vo=gpu` / `vo=gpu-next` + `wid`).
 */
val LocalDesktopGpuOverlayActive = compositionLocalOf { false }

private class MpvNativeVideoCanvas : Canvas() {
    @Volatile
    var attachedToMpv: Boolean = false

    init {
        background = java.awt.Color.BLACK
        isFocusable = false
        ignoreRepaint = true
    }

    override fun update(g: Graphics?) {
        if (!attachedToMpv) {
            paint(g)
        }
    }

    override fun paint(g: Graphics?) {
        if (!attachedToMpv && g != null) {
            g.color = java.awt.Color.BLACK
            g.fillRect(0, 0, width, height)
        }
    }
}

private fun applyLinuxOverlayWindowHints(window: Window) {
    val isLinux = System.getProperty("os.name").orEmpty().lowercase().contains("linux")
    if (!isLinux || !window.isDisplayable) return
    runCatching {
        val wid = Native.getComponentID(window)
        if (wid <= 0L) return
        val x11 = X11.INSTANCE
        val dpy = x11.XOpenDisplay(null) ?: return
        try {
            val xWin = X11.Window(wid)
            val root = x11.XDefaultRootWindow(dpy)
            val atomWmState = x11.XInternAtom(dpy, "_NET_WM_STATE", false)
            val atomSkipTaskbar = x11.XInternAtom(dpy, "_NET_WM_STATE_SKIP_TASKBAR", false)
            val atomSkipPager = x11.XInternAtom(dpy, "_NET_WM_STATE_SKIP_PAGER", false)
            val atomWmWindowType = x11.XInternAtom(dpy, "_NET_WM_WINDOW_TYPE", false)
            val atomUtility = x11.XInternAtom(dpy, "_NET_WM_WINDOW_TYPE_UTILITY", false)

            val longSize = Native.LONG_SIZE.toLong()
            val stateMem = Memory(longSize * 2L)
            if (Native.LONG_SIZE == 8) {
                stateMem.setLong(0L, atomSkipTaskbar.toLong())
                stateMem.setLong(8L, atomSkipPager.toLong())
            } else {
                stateMem.setInt(0L, atomSkipTaskbar.toInt())
                stateMem.setInt(4L, atomSkipPager.toInt())
            }
            x11.XChangeProperty(
                dpy,
                xWin,
                atomWmState,
                X11.XA_ATOM,
                32,
                X11.PropModeReplace,
                stateMem,
                2
            )

            val typeMem = Memory(longSize)
            if (Native.LONG_SIZE == 8) {
                typeMem.setLong(0L, atomUtility.toLong())
            } else {
                typeMem.setInt(0L, atomUtility.toInt())
            }
            x11.XChangeProperty(
                dpy,
                xWin,
                atomWmWindowType,
                X11.XA_ATOM,
                32,
                X11.PropModeReplace,
                typeMem,
                1
            )

            // Also notify running EWMH window managers (GNOME Mutter / KDE KWin) if already mapped.
            val ev = X11.XEvent()
            ev.type = X11.ClientMessage
            ev.xclient.type = X11.ClientMessage
            ev.xclient.window = xWin
            ev.xclient.message_type = atomWmState
            ev.xclient.format = 32
            ev.xclient.data.setType(Array<NativeLong>::class.java)
            ev.xclient.data.l[0] = NativeLong(1L) // _NET_WM_STATE_ADD
            ev.xclient.data.l[1] = NativeLong(atomSkipTaskbar.toLong())
            ev.xclient.data.l[2] = NativeLong(atomSkipPager.toLong())
            ev.xclient.data.l[3] = NativeLong(1L) // Normal application source indication
            ev.xclient.data.l[4] = NativeLong(0L)
            ev.setType(X11.XClientMessageEvent::class.java)

            x11.XSendEvent(
                dpy,
                root,
                0,
                NativeLong((X11.SubstructureRedirectMask or X11.SubstructureNotifyMask).toLong()),
                ev
            )
            x11.XFlush(dpy)
        } finally {
            x11.XCloseDisplay(dpy)
        }
    }
}

/**
 * Hosts a heavyweight AWT [Canvas] bound to `libmpv`'s native GPU output (`wid` + `vo=gpu` / `vo=gpu-next`
 * with Vulkan / OpenGL EGL / D3D11 and zero-copy HW decoding), paired with a pixel-aligned translucent
 * modeless [ComposeDialog] overlay that renders all KELP Compose OSD, subtitles, modals, and pause showcase
 * seamlessly on top of the 4K video surface.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DesktopGpuPlayerHost(
    hostWindow: Window,
    mpvBackend: LibMpvJnaBackend,
    isWindowMinimized: Boolean,
    onPreviewGlobalKeyEvent: (KeyEvent) -> Boolean,
    overlayContent: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    val videoCanvas = remember { MpvNativeVideoCanvas() }
    var attachedWid by remember { mutableStateOf(0L) }
    var overlayBounds by remember { mutableStateOf<Rectangle?>(null) }
    var hostIconified by remember { mutableStateOf(false) }
    var dialogRef by remember { mutableStateOf<ComposeDialog?>(null) }
    var appliedHintsWid by remember { mutableStateOf(0L) }

    fun ensureLinuxHintsApplied(dlg: ComposeDialog, force: Boolean = false) {
        if (!dlg.isDisplayable) return
        val wid = runCatching { Native.getComponentID(dlg) }.getOrDefault(0L)
        if (wid <= 0L) return
        if (!force && appliedHintsWid == wid) return
        appliedHintsWid = wid
        applyLinuxOverlayWindowHints(dlg)
    }

    fun computeCanvasScreenBounds(): Rectangle? {
        if (!videoCanvas.isDisplayable || !videoCanvas.isShowing) return null
        val w = videoCanvas.width
        val h = videoCanvas.height
        if (w <= 0 || h <= 0) return null
        val loc = runCatching { videoCanvas.locationOnScreen }.getOrNull() ?: return null
        return Rectangle(loc.x, loc.y, w, h)
    }

    fun syncOverlayBoundsNow() {
        val frameIconified = (hostWindow as? Frame)?.let { (it.extendedState and Frame.ICONIFIED) != 0 } ?: false
        hostIconified = frameIconified
        val bounds = if (frameIconified || isWindowMinimized) null else computeCanvasScreenBounds()
        if (bounds != overlayBounds) {
            overlayBounds = bounds
        }
        val dlg = dialogRef
        if (dlg != null && bounds != null && dlg.bounds != bounds) {
            runCatching { dlg.bounds = bounds }
        }
    }

    fun tryAttachMpvCanvas() {
        if (attachedWid != 0L) return
        if (!videoCanvas.isDisplayable || !videoCanvas.isShowing) return
        if (videoCanvas.width <= 0 || videoCanvas.height <= 0) return
        val wid = runCatching { Native.getComponentID(videoCanvas) }.getOrDefault(0L)
        if (wid <= 0L) return
        attachedWid = wid
        videoCanvas.attachedToMpv = true
        syncOverlayBoundsNow()
        scope.launch(Dispatchers.IO) {
            mpvBackend.attachNativeWindow(wid)
        }
    }

    // Track host window & canvas moves, resizes, minimize/restore, and fullscreen transitions
    DisposableEffect(hostWindow, videoCanvas) {
        val canvasComponentListener = object : ComponentAdapter() {
            override fun componentMoved(e: ComponentEvent?) = syncOverlayBoundsNow()
            override fun componentResized(e: ComponentEvent?) {
                tryAttachMpvCanvas()
                syncOverlayBoundsNow()
            }
            override fun componentShown(e: ComponentEvent?) {
                tryAttachMpvCanvas()
                syncOverlayBoundsNow()
            }
        }
        val canvasHierarchyListener = java.awt.event.HierarchyListener { e ->
            if ((e.changeFlags and (HierarchyEvent.DISPLAYABILITY_CHANGED.toLong() or HierarchyEvent.SHOWING_CHANGED.toLong())) != 0L) {
                SwingUtilities.invokeLater {
                    tryAttachMpvCanvas()
                    syncOverlayBoundsNow()
                }
            }
        }
        val canvasHierarchyBoundsListener = object : HierarchyBoundsAdapter() {
            override fun ancestorMoved(e: HierarchyEvent?) = syncOverlayBoundsNow()
            override fun ancestorResized(e: HierarchyEvent?) = syncOverlayBoundsNow()
        }
        val hostComponentListener = object : ComponentAdapter() {
            override fun componentMoved(e: ComponentEvent?) = syncOverlayBoundsNow()
            override fun componentResized(e: ComponentEvent?) = syncOverlayBoundsNow()
        }
        val hostWindowListener = object : WindowAdapter() {
            override fun windowIconified(e: WindowEvent?) {
                hostIconified = true
                overlayBounds = null
            }
            override fun windowDeiconified(e: WindowEvent?) {
                hostIconified = false
                SwingUtilities.invokeLater { syncOverlayBoundsNow() }
            }
            override fun windowStateChanged(e: WindowEvent?) {
                SwingUtilities.invokeLater { syncOverlayBoundsNow() }
            }
        }
        val canvasMouseForwarder = object : MouseAdapter() {
            override fun mousePressed(e: MouseEvent?) {
                dialogRef?.let { dlg ->
                    if (dlg.isVisible) {
                        runCatching { dlg.requestFocus() }
                    }
                }
            }
        }

        videoCanvas.addComponentListener(canvasComponentListener)
        videoCanvas.addHierarchyListener(canvasHierarchyListener)
        videoCanvas.addHierarchyBoundsListener(canvasHierarchyBoundsListener)
        videoCanvas.addMouseListener(canvasMouseForwarder)
        hostWindow.addComponentListener(hostComponentListener)
        hostWindow.addWindowListener(hostWindowListener)
        hostWindow.addWindowStateListener(hostWindowListener)

        onDispose {
            videoCanvas.removeComponentListener(canvasComponentListener)
            videoCanvas.removeHierarchyListener(canvasHierarchyListener)
            videoCanvas.removeHierarchyBoundsListener(canvasHierarchyBoundsListener)
            videoCanvas.removeMouseListener(canvasMouseForwarder)
            hostWindow.removeComponentListener(hostComponentListener)
            hostWindow.removeWindowListener(hostWindowListener)
            hostWindow.removeWindowStateListener(hostWindowListener)

            // CRITICAL: synchronously tear down libmpv's GPU surface BEFORE SwingPanel removes the Canvas!
            val widToDetach = attachedWid
            attachedWid = 0L
            videoCanvas.attachedToMpv = false
            mpvBackend.detachNativeWindow(widToDetach)
        }
    }

    // Gentle reconciliation loop catches compositor/XWayland moves or delayed addNotify without overhead
    LaunchedEffect(videoCanvas, isWindowMinimized) {
        while (isActive) {
            SwingUtilities.invokeLater {
                tryAttachMpvCanvas()
                syncOverlayBoundsNow()
            }
            delay(120L)
        }
    }

    // 1. Native GPU video canvas filling the main window
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        SwingPanel(
            background = Color.Black,
            factory = { videoCanvas },
            modifier = Modifier.fillMaxSize()
        )
    }

    // 2. Pixel-aligned translucent modeless Compose overlay window for OSD, subtitles, modals & pause showcase.
    // Capture parent HiDPI density & CompositionLocals BEFORE SwingDialog because ComposeDialog's internal
    // ComposeScene resets LocalDensity/LocalViewConfiguration to raw AWT 1.0f density on Linux 4K displays.
    val parentDensity = LocalDensity.current
    val parentViewConfig = LocalViewConfiguration.current
    val parentScaleDiag = LocalUiScaleDiagnostics.current
    val parentStrings = LocalKelpStrings.current
    val backDispatcher = LocalDesktopBackDispatcher.current
    val showOverlay = overlayBounds != null && !isWindowMinimized && !hostIconified

    LaunchedEffect(showOverlay) {
        if (showOverlay) {
            delay(40L)
            SwingUtilities.invokeLater {
                dialogRef?.let { dlg ->
                    ensureLinuxHintsApplied(dlg, force = true)
                    if (dlg.isVisible) {
                        runCatching {
                            dlg.toFront()
                            dlg.requestFocus()
                        }
                    }
                }
            }
        }
    }

    SwingDialog(
        visible = showOverlay,
        onPreviewKeyEvent = onPreviewGlobalKeyEvent,
        onKeyEvent = { ev ->
            if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) {
                backDispatcher?.dispatchBack() ?: false
            } else {
                false
            }
        },
        create = {
            ComposeDialog(
                owner = hostWindow,
                modalityType = Dialog.ModalityType.MODELESS
            ).apply {
                // Window.Type.UTILITY keeps the OSD attached to KELP without showing a second window
                // in taskbar, dock, Alt+Tab, or GNOME/KDE overview on Linux and Windows.
                type = Window.Type.UTILITY
                title = ""
                isUndecorated = true
                isTransparent = true
                isResizable = false
                defaultCloseOperation = WindowConstants.DO_NOTHING_ON_CLOSE
                overlayBounds?.let { b -> bounds = b }
                addComponentListener(object : ComponentAdapter() {
                    override fun componentShown(e: ComponentEvent?) {
                        ensureLinuxHintsApplied(this@apply, force = true)
                    }
                })
                dialogRef = this
            }
        },
        dispose = { dlg ->
            if (dialogRef === dlg) {
                dialogRef = null
            }
            appliedHintsWid = 0L
            dlg.dispose()
        },
        update = { dlg ->
            dialogRef = dlg
            val target = overlayBounds
            if (target != null && dlg.bounds != target) {
                runCatching { dlg.bounds = target }
            }
            ensureLinuxHintsApplied(dlg, force = false)
        }
    ) {
        CompositionLocalProvider(
            LocalDensity provides parentDensity,
            LocalViewConfiguration provides parentViewConfig,
            LocalUiScaleDiagnostics provides parentScaleDiag,
            LocalKelpStrings provides parentStrings,
            LocalDesktopBackDispatcher provides backDispatcher,
            LocalDesktopGpuOverlayActive provides true
        ) {
            KelpTvTheme {
                // 1/255 alpha (visually identical to pure transparent) guarantees mouse clicks, hover,
                // and scroll wheel capture on Windows DWM and Linux X11/XWayland without click-through.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 1f / 255f))
                        .trackDesktopInputMode()
                ) {
                    overlayContent()
                }
            }
        }
    }
}
