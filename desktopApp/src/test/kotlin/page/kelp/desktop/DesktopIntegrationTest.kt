package page.kelp.desktop

import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DesktopIntegrationTest {

    @Test
    fun testWindowStateRestoreValidatesMultiMonitorBoundsAndClamping() {
        val defaultSize = DpSize(1280.dp, 720.dp)
        val primaryOnly = listOf(DesktopScreenBounds(0, 0, 1920, 1080))
        val dualMonitor = listOf(
            DesktopScreenBounds(0, 0, 1920, 1080),
            DesktopScreenBounds(1920, 0, 2560, 1440)
        )

        // 1. Valid window on secondary monitor restores exact coordinates and placement
        val onSecondary = PersistedDesktopWindowState(
            x = 2100f,
            y = 120f,
            width = 1600f,
            height = 900f,
            placement = "MAXIMIZED"
        )
        val resolvedDual = DesktopWindowStateStore.resolveWindowConfig(onSecondary, defaultSize, dualMonitor)
        assertEquals(WindowPlacement.Maximized, resolvedDual.placement)
        assertEquals(DpSize(1600.dp, 900.dp), resolvedDual.size)
        assertEquals(WindowPosition.Absolute(2100.dp, 120.dp), resolvedDual.position)

        // 2. After unplugging secondary monitor, window safely falls back to centered on primary
        val resolvedUnplugged = DesktopWindowStateStore.resolveWindowConfig(onSecondary, defaultSize, primaryOnly)
        assertEquals(WindowPosition.Aligned(Alignment.Center), resolvedUnplugged.position)

        // 3. Undersized / oversized dimensions are clamped within safe bounds
        val tinyPersisted = PersistedDesktopWindowState(x = 50f, y = 50f, width = 200f, height = 100f, placement = "FLOATING")
        val resolvedClamped = DesktopWindowStateStore.resolveWindowConfig(tinyPersisted, defaultSize, primaryOnly)
        assertEquals(DpSize(840.dp, 520.dp), resolvedClamped.size)
        assertEquals(WindowPlacement.Floating, resolvedClamped.placement)

        assertTrue(DesktopWindowStateStore.isVisibleOnAnyScreen(100f, 100f, 1280f, 720f, primaryOnly))
        assertFalse(DesktopWindowStateStore.isVisibleOnAnyScreen(5000f, 5000f, 1280f, 720f, primaryOnly))
    }

    @Test
    fun testDbusWireCodecRoundtripAndSocketPathParsing() {
        val bodyWriter = DbusWireCodec.Writer().apply {
            writeString("org.mpris.MediaPlayer2.Player")
            writeString("PlaybackStatus")
        }
        val original = DbusMessage(
            type = DbusWireCodec.TYPE_METHOD_CALL,
            flags = 0,
            serial = 42,
            path = "/org/mpris/MediaPlayer2",
            iface = "org.freedesktop.DBus.Properties",
            member = "Get",
            destination = "org.mpris.MediaPlayer2.kelp",
            signature = "ss",
            body = bodyWriter.toByteArray()
        )

        val encoded = DbusWireCodec.encodeMessage(original)
        var cursor = 0
        val decoded = DbusWireCodec.decodeHeaderAndReadBody { count ->
            if (cursor + count > encoded.size) null
            else {
                val slice = encoded.copyOfRange(cursor, cursor + count)
                cursor += count
                slice
            }
        }

        assertNotNull(decoded)
        assertEquals(original.type, decoded.type)
        assertEquals(original.serial, decoded.serial)
        assertEquals(original.path, decoded.path)
        assertEquals(original.iface, decoded.iface)
        assertEquals(original.member, decoded.member)
        assertEquals(original.destination, decoded.destination)
        assertEquals(original.signature, decoded.signature)
        assertEquals(encoded.size, cursor)

        val bodyReader = DbusWireCodec.Reader(decoded.body)
        assertEquals("org.mpris.MediaPlayer2.Player", bodyReader.readString())
        assertEquals("PlaybackStatus", bodyReader.readString())

        assertEquals(
            "/run/user/1000/bus",
            DbusWireCodec.parseUnixSocketPath("unix:path=/run/user/1000/bus,guid=abcdef")
        )
        assertEquals(
            "/tmp/my bus/socket",
            DbusWireCodec.parseUnixSocketPath("unix:path=/tmp/my%20bus/socket")
        )
    }
}
