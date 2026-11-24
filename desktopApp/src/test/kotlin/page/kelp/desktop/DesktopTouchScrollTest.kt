package page.kelp.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopTouchScrollTest {

    private fun ImageComposeScene.renderAtMs(ms: Long) {
        render(ms * 1_000_000L)
    }

    private fun ImageComposeScene.performEmulatedLinuxTouchDrag(
        start: Offset,
        end: Offset,
        steps: Int = 12,
        stepMs: Long = 16L,
        startTimeMs: Long = 100L,
        buttons: PointerButtons = PointerButtons(isPrimaryPressed = true),
        button: PointerButton = PointerButton.Primary
    ): Long {
        var nowMs = startTimeMs
        renderAtMs(nowMs)
        sendPointerEvent(
            eventType = PointerEventType.Press,
            position = start,
            timeMillis = nowMs,
            type = PointerType.Mouse,
            buttons = buttons,
            button = button
        )
        renderAtMs(nowMs)

        for (i in 1..steps) {
            nowMs += stepMs
            val t = i.toFloat() / steps.toFloat()
            val pos = Offset(
                x = start.x + (end.x - start.x) * t,
                y = start.y + (end.y - start.y) * t
            )
            sendPointerEvent(
                eventType = PointerEventType.Move,
                position = pos,
                timeMillis = nowMs,
                type = PointerType.Mouse,
                buttons = buttons
            )
            renderAtMs(nowMs)
        }

        nowMs += stepMs
        sendPointerEvent(
            eventType = PointerEventType.Release,
            position = end,
            timeMillis = nowMs,
            type = PointerType.Mouse,
            buttons = PointerButtons(),
            button = button
        )
        renderAtMs(nowMs)
        return nowMs
    }

    private fun totalScrolledPx(state: LazyListState, approxItemPx: Int = 80): Int =
        state.firstVisibleItemIndex * approxItemPx + state.firstVisibleItemScrollOffset

    @Test
    fun desktopLazyColumnScrollsOnLinuxTouchDragWithoutClickingItems() {
        val listState = LazyListState()
        val clicked = mutableListOf<Int>()

        ImageComposeScene(width = 480, height = 600, density = Density(1f)) {
            val baseViewConfig = LocalViewConfiguration.current
            val scaledConfig = DesktopScaledViewConfiguration(baseViewConfig, computeDesktopTouchSlopPx(Density(1f)))
            CompositionLocalProvider(LocalViewConfiguration provides scaledConfig) {
                DesktopLazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(30) { idx ->
                        Surface(
                            onClick = { clicked += idx },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(80.dp)
                        ) {
                            Box(Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }.use { scene ->
            scene.performEmulatedLinuxTouchDrag(
                start = Offset(200f, 480f),
                end = Offset(200f, 120f)
            )
        }

        assertTrue(
            totalScrolledPx(listState) > 150,
            "Expected DesktopLazyColumn to scroll down on mouse-emulated touch drag, got index=${listState.firstVisibleItemIndex}, offset=${listState.firstVisibleItemScrollOffset}"
        )
        assertTrue(
            clicked.isEmpty(),
            "Dragging to scroll must cancel clickable items instead of firing onClick, clicked=$clicked"
        )
    }

    @Test
    fun desktopLazyColumnStillClicksOnShortTap() {
        val listState = LazyListState()
        val clicked = mutableListOf<Int>()

        ImageComposeScene(width = 480, height = 600, density = Density(1f)) {
            val baseViewConfig = LocalViewConfiguration.current
            val scaledConfig = DesktopScaledViewConfiguration(baseViewConfig, computeDesktopTouchSlopPx(Density(1f)))
            CompositionLocalProvider(LocalViewConfiguration provides scaledConfig) {
                DesktopLazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(30) { idx ->
                        Surface(
                            onClick = { clicked += idx },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(80.dp)
                        ) {
                            Box(Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }.use { scene ->
            // Short tap with 2px finger wobble (< 10dp touch slop)
            scene.performEmulatedLinuxTouchDrag(
                start = Offset(200f, 40f),
                end = Offset(201f, 42f),
                steps = 2
            )
        }

        assertEquals(listOf(0), clicked, "Short touch tap should still activate clickable item")
        assertEquals(0, totalScrolledPx(listState), "Short touch tap should not scroll list")
    }

    @Test
    fun nestedDesktopLazyRowInsideDesktopLazyColumnCoordinatesAxes() {
        val columnState = LazyListState()
        val rowStates = List(10) { LazyListState() }
        val clicked = mutableListOf<String>()

        ImageComposeScene(width = 640, height = 600, density = Density(1f)) {
            val baseViewConfig = LocalViewConfiguration.current
            val scaledConfig = DesktopScaledViewConfiguration(baseViewConfig, computeDesktopTouchSlopPx(Density(1f)))
            CompositionLocalProvider(LocalViewConfiguration provides scaledConfig) {
                DesktopLazyColumn(
                    state = columnState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(rowStates.size) { rowIdx ->
                        DesktopLazyRow(
                            state = rowStates[rowIdx],
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(140.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(15) { colIdx ->
                                Card(
                                    onClick = { clicked += "$rowIdx:$colIdx" },
                                    modifier = Modifier.size(width = 180.dp, height = 140.dp)
                                ) {
                                    Box(Modifier.fillMaxSize())
                                }
                            }
                        }
                    }
                }
            }
        }.use { scene ->
            // 1. Horizontal swipe on row 0 -> scrolls row 0, does NOT scroll vertical column or click cards
            var t = scene.performEmulatedLinuxTouchDrag(
                start = Offset(520f, 70f),
                end = Offset(140f, 74f),
                startTimeMs = 100L
            )
            // Let fling fully settle before starting the vertical gesture
            var settleSteps = 0
            while (rowStates[0].isScrollInProgress && settleSteps < 150) {
                t += 16L
                scene.renderAtMs(t)
                settleSteps++
            }
            val row0AfterHoriz = totalScrolledPx(rowStates[0], approxItemPx = 192)
            assertTrue(row0AfterHoriz > 150, "Expected horizontal swipe to scroll inner DesktopLazyRow, got $row0AfterHoriz")
            assertEquals(0, totalScrolledPx(columnState, approxItemPx = 152), "Horizontal swipe should not scroll outer DesktopLazyColumn")
            assertTrue(clicked.isEmpty(), "Horizontal swipe must not trigger card click")

            // 2. Slightly diagonal vertical swipe starting inside row 0 -> yields to outer DesktopLazyColumn
            t = scene.performEmulatedLinuxTouchDrag(
                start = Offset(300f, 500f),
                end = Offset(320f, 120f),
                startTimeMs = t + 200L
            )
            settleSteps = 0
            while (columnState.isScrollInProgress && settleSteps < 150) {
                t += 16L
                scene.renderAtMs(t)
                settleSteps++
            }
            val colAfterVert = totalScrolledPx(columnState, approxItemPx = 152)
            assertTrue(colAfterVert > 150, "Expected vertical swipe inside row to scroll outer DesktopLazyColumn, got $colAfterVert")
            assertEquals(row0AfterHoriz, totalScrolledPx(rowStates[0], approxItemPx = 192), "Vertical swipe should not disturb inner row scroll")
            assertTrue(clicked.isEmpty(), "Vertical swipe must not trigger card click")

            // 3. Short tap on a visible card still clicks cleanly
            scene.performEmulatedLinuxTouchDrag(
                start = Offset(100f, 200f),
                end = Offset(102f, 201f),
                steps = 2,
                startTimeMs = t + 200L
            )
            assertEquals(1, clicked.size, "Short tap inside nested row should trigger card click, got $clicked")
        }
    }

    @Test
    fun desktopLazyVerticalGridScrollsOnTouchDrag() {
        val gridState = LazyGridState()
        val clicked = mutableListOf<Int>()

        ImageComposeScene(width = 600, height = 500, density = Density(1f)) {
            DesktopLazyVerticalGrid(
                columns = GridCells.Fixed(3),
                state = gridState,
                modifier = Modifier.fillMaxSize()
            ) {
                items(30) { idx ->
                    Card(
                        onClick = { clicked += idx },
                        modifier = Modifier.height(140.dp)
                    ) {
                        Box(Modifier.fillMaxSize())
                    }
                }
            }
        }.use { scene ->
            scene.performEmulatedLinuxTouchDrag(
                start = Offset(300f, 440f),
                end = Offset(300f, 100f)
            )
        }

        assertTrue(
            gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 100,
            "Expected DesktopLazyVerticalGrid to scroll on touch drag"
        )
        assertTrue(clicked.isEmpty(), "Grid touch drag must not click items")
    }

    @Test
    fun desktopVerticalAndHorizontalScrollModifiersWorkOnTouchDrag() {
        val vState = ScrollState(0)
        val hState = ScrollState(0)
        var vClicked = false
        var hClicked = false

        ImageComposeScene(width = 480, height = 500, density = Density(1f)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .desktopVerticalScroll(vState)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .desktopHorizontalScroll(hState)
                ) {
                    repeat(10) {
                        Surface(
                            onClick = { hClicked = true },
                            modifier = Modifier.width(160.dp).height(120.dp)
                        ) { Box(Modifier.fillMaxSize()) }
                    }
                }
                repeat(15) {
                    Surface(
                        onClick = { vClicked = true },
                        modifier = Modifier.fillMaxWidth().height(90.dp)
                    ) { Box(Modifier.fillMaxSize()) }
                }
            }
        }.use { scene ->
            val t = scene.performEmulatedLinuxTouchDrag(
                start = Offset(400f, 60f),
                end = Offset(80f, 62f),
                startTimeMs = 100L
            )
            scene.performEmulatedLinuxTouchDrag(
                start = Offset(240f, 450f),
                end = Offset(242f, 150f),
                startTimeMs = t + 300L
            )
        }

        assertTrue(hState.value > 150, "Expected desktopHorizontalScroll to scroll horizontally, got ${hState.value}")
        assertTrue(vState.value > 150, "Expected desktopVerticalScroll to scroll vertically, got ${vState.value}")
        assertFalse(hClicked, "Horizontal drag should not fire click")
        assertFalse(vClicked, "Vertical drag should not fire click")
    }

    @Test
    fun desktopTouchDragScrollIgnoresSecondaryMouseButton() {
        val listState = LazyListState()

        ImageComposeScene(width = 480, height = 500, density = Density(1f)) {
            DesktopLazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize()
            ) {
                items(30) {
                    Box(Modifier.fillMaxWidth().height(80.dp))
                }
            }
        }.use { scene ->
            scene.performEmulatedLinuxTouchDrag(
                start = Offset(200f, 440f),
                end = Offset(200f, 100f),
                buttons = PointerButtons(isSecondaryPressed = true),
                button = PointerButton.Secondary
            )
        }

        assertEquals(0, totalScrolledPx(listState), "Right-click drag should not scroll the list")
    }

    @Test
    fun desktopTouchDragScrollCoastsWithInertialFling() {
        val listState = LazyListState()
        var offsetAtRelease = 0

        ImageComposeScene(width = 480, height = 600, density = Density(1f)) {
            DesktopLazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize()
            ) {
                items(80) {
                    Box(Modifier.fillMaxWidth().height(80.dp))
                }
            }
        }.use { scene ->
            var t = scene.performEmulatedLinuxTouchDrag(
                start = Offset(240f, 520f),
                end = Offset(240f, 120f),
                steps = 6,
                stepMs = 12L
            )
            offsetAtRelease = totalScrolledPx(listState)
            repeat(25) {
                t += 16L
                scene.renderAtMs(t)
            }
        }

        val offsetAfterFling = totalScrolledPx(listState)
        assertTrue(
            offsetAfterFling > offsetAtRelease + 50,
            "Expected inertial fling to keep scrolling after fast swipe release (release=$offsetAtRelease, afterFling=$offsetAfterFling)"
        )
    }

    @Test
    fun tappingFlingingListStopsFlingWithoutClickingItem() {
        val listState = LazyListState()
        val clicked = mutableListOf<Int>()
        var offsetOnCatch = 0
        var offsetAfterWait = 0

        ImageComposeScene(width = 480, height = 600, density = Density(1f)) {
            DesktopLazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize()
            ) {
                items(100) { idx ->
                    Surface(
                        onClick = { clicked += idx },
                        modifier = Modifier.fillMaxWidth().height(80.dp)
                    ) {
                        Box(Modifier.fillMaxSize())
                    }
                }
            }
        }.use { scene ->
            // Fast flick to start a long fling
            var t = scene.performEmulatedLinuxTouchDrag(
                start = Offset(240f, 540f),
                end = Offset(240f, 100f),
                steps = 5,
                stepMs = 10L
            )
            // Advance a couple frames so fling is actively running
            repeat(3) {
                t += 16L
                scene.renderAtMs(t)
            }
            // Tap to catch & stop the fling
            t = scene.performEmulatedLinuxTouchDrag(
                start = Offset(240f, 240f),
                end = Offset(240f, 240f),
                steps = 1,
                stepMs = 16L,
                startTimeMs = t + 16L
            )
            offsetOnCatch = totalScrolledPx(listState)
            repeat(20) {
                t += 16L
                scene.renderAtMs(t)
            }
            offsetAfterWait = totalScrolledPx(listState)
        }

        assertEquals(offsetOnCatch, offsetAfterWait, "Tapping a flinging list should immediately stop fling coasting")
        assertTrue(clicked.isEmpty(), "Catching an active fling with a tap must not fire item onClick, clicked=$clicked")
    }

    @Test
    fun pureTouchHelpersMatchContract() {
        // Primary mouse / Linux touchscreen -> accept
        assertTrue(shouldAcceptDesktopTouchDrag(false, false, false, false, hasMousePointer = true))
        // Right / middle / nav buttons -> reject
        assertFalse(shouldAcceptDesktopTouchDrag(true, false, false, false, hasMousePointer = true))
        assertFalse(shouldAcceptDesktopTouchDrag(false, true, false, false, hasMousePointer = true))
        assertFalse(shouldAcceptDesktopTouchDrag(false, false, true, false, hasMousePointer = true))
        assertFalse(shouldAcceptDesktopTouchDrag(false, false, false, true, hasMousePointer = true))
        // Native PointerType.Touch (no mouse pointer) -> defer to Compose built-in ScrollableNode
        assertFalse(shouldAcceptDesktopTouchDrag(false, false, false, false, hasMousePointer = false))

        // Density-aware touch slop
        assertEquals(10f, computeDesktopTouchSlopPx(Density(1f)))
        assertEquals(20f, computeDesktopTouchSlopPx(Density(2f)))
        assertEquals(8f, computeDesktopTouchSlopPx(Density(0.5f)))

        // Video player OSD move-vs-tap guard
        assertFalse(shouldTogglePlayPauseOnVideoTap(osdVisible = false, nowMs = 5000L, osdRevealedByMoveAtMs = 0L))
        assertFalse(shouldTogglePlayPauseOnVideoTap(osdVisible = true, nowMs = 1200L, osdRevealedByMoveAtMs = 1000L))
        assertTrue(shouldTogglePlayPauseOnVideoTap(osdVisible = true, nowMs = 1500L, osdRevealedByMoveAtMs = 1000L))
    }
}
