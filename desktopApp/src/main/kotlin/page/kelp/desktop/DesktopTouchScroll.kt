package page.kelp.desktop

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isForwardPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

private const val MIN_FLING_VELOCITY_PX_PER_SEC = 40f

/**
 * Determines whether a desktop pointer press should initiate touch-emulated drag scrolling.
 *
 * On Linux X11 / Wayland+XWayland tablets, OpenJDK AWT delivers single-finger touch input as
 * `MouseEvent`s (`PointerType.Mouse`, primary button or `NOBUTTON`), whereas Compose's built-in
 * `ScrollableNode` rejects `PointerType.Mouse` drags (`CanDragCalculation = { it != PointerType.Mouse }`)
 * and Compose's `Modifier.draggable` scales touch slop down by `1 / 144` (`0.125.dp`) for
 * `PointerType.Mouse`, which would cancel finger taps on 1px wobble.
 *
 * We explicitly:
 * - Accept primary / buttonless `PointerType.Mouse` drags (touchscreens, styluses, and mouse left-drag).
 * - Reject secondary / tertiary / navigation mouse buttons (right-click, middle-click, back/forward).
 * - Defer native `PointerType.Touch` events (if a future runtime sends them directly) to Compose's
 *   built-in `ScrollableNode` so gestures are never double-scrolled.
 */
internal fun shouldAcceptDesktopTouchDrag(
    isSecondaryPressed: Boolean,
    isTertiaryPressed: Boolean,
    isBackPressed: Boolean,
    isForwardPressed: Boolean,
    hasMousePointer: Boolean
): Boolean {
    val isNonPrimaryMouseButton = isSecondaryPressed || isTertiaryPressed || isBackPressed || isForwardPressed
    return !isNonPrimaryMouseButton && hasMousePointer
}

/**
 * Pure helper computing a responsive touch slop in physical pixels for the active UI density.
 *
 * Compose Desktop's default `DesktopViewConfiguration.touchSlop` uses `18.dp` in raw AWT density,
 * which feels sluggish on 1080p/HiDPI touchscreens and ignores our overridden `LocalDensity`.
 * Scaling `10.dp` by the active UI density matches Android's crisp 8–10 dp touch slop while keeping
 * a safe minimum (`8f` px) so slight finger wobble or mouse jitter never accidentally cancels clicks.
 */
internal fun computeDesktopTouchSlopPx(effectiveDensity: Density): Float =
    with(effectiveDensity) { 10.dp.toPx() }.coerceAtLeast(8f)

/**
 * Pure guard preventing a touchscreen tap from accidentally pausing video playback when
 * XWayland/AWT dispatches a synthetic `MOUSE_MOVED` (which wakes the OSD) immediately before
 * `MOUSE_PRESSED` + `MOUSE_RELEASED`.
 */
internal fun shouldTogglePlayPauseOnVideoTap(
    osdVisible: Boolean,
    nowMs: Long,
    osdRevealedByMoveAtMs: Long,
    guardWindowMs: Long = 350L
): Boolean {
    if (!osdVisible) return false
    val elapsedMs = nowMs - osdRevealedByMoveAtMs
    return elapsedMs < 0L || elapsedMs >= guardWindowMs
}

/**
 * Wraps the platform [ViewConfiguration] with a density-aware touch slop calibrated to our
 * overridden `LocalDensity` on HiDPI Linux tablets.
 */
internal class DesktopScaledViewConfiguration(
    private val delegate: ViewConfiguration,
    override val touchSlop: Float
) : ViewConfiguration by delegate

private class DesktopTouchDragController {
    var isTouchFlinging: Boolean = false
    var flingGeneration: Long = 0L
    var flingJob: Job? = null

    fun cancelActiveFling() {
        flingGeneration++
        flingJob?.cancel()
        flingJob = null
        isTouchFlinging = false
    }
}

/**
 * Enables direct touch/pointer drag-to-scroll with inertial fling on any Desktop [ScrollableState].
 *
 * Why a dedicated pointer recognizer (instead of `Modifier.draggable`):
 * Compose's `Modifier.draggable` divides `touchSlop` by `144` (`0.125.dp` ~ `0.07px`) for
 * `PointerType.Mouse`, which causes normal touchscreen taps with 1–2 px finger wobble on Linux
 * tablets (where AWT reports touch as `PointerType.Mouse`) to cancel `clickable`!
 *
 * This recognizer uses the full density-scaled `viewConfiguration.touchSlop` (`10.dp`):
 * - Short taps (< `touchSlop`) pass through unconsumed so `clickable` works reliably.
 * - Dominant-axis drags (> `touchSlop` and `|main| >= |cross|`) consume `Move` in `Main` pass,
 *   cleanly cancelling child `clickable` in `Final` pass and coordinating seamlessly between nested
 *   `DesktopLazyRow` inside `DesktopLazyColumn`.
 * - Dragging inside `BasicTextField` still selects text because `BasicTextField` consumes drag events
 *   in `Main` pass before this parent modifier runs.
 * - Tapping a list that is currently coasting from a touch fling consumes `Press` in `Initial` pass,
 *   immediately stopping the fling without firing a stray click on any card underneath.
 */
fun Modifier.desktopTouchDragScroll(
    state: ScrollableState,
    orientation: Orientation,
    enabled: Boolean = true,
    reverseScrolling: Boolean = false,
    flingBehavior: FlingBehavior? = null
): Modifier = composed {
    val coroutineScope = rememberCoroutineScope()
    val layoutDirection = LocalLayoutDirection.current
    val resolvedFlingBehavior = flingBehavior ?: ScrollableDefaults.flingBehavior()
    val reverseDirection = ScrollableDefaults.reverseDirection(
        layoutDirection = layoutDirection,
        orientation = orientation,
        reverseScrolling = reverseScrolling
    )
    val signMultiplier = if (reverseDirection) -1f else 1f
    val controller = remember(state) { DesktopTouchDragController() }

    this.pointerInput(state, orientation, enabled, signMultiplier, resolvedFlingBehavior) {
        if (!enabled) return@pointerInput

        val velocityTracker = VelocityTracker()

        awaitPointerEventScope {
            while (true) {
                // 1. Wait for a fresh press in Initial pass (parent -> child) so we can catch active flings.
                val initialEvent = awaitPointerEvent(PointerEventPass.Initial)
                if (initialEvent.type != PointerEventType.Press) continue
                val down = initialEvent.changes.firstOrNull { it.changedToDownIgnoreConsumed() } ?: continue
                if (down.isConsumed) continue

                val accepted = shouldAcceptDesktopTouchDrag(
                    isSecondaryPressed = initialEvent.buttons.isSecondaryPressed,
                    isTertiaryPressed = initialEvent.buttons.isTertiaryPressed,
                    isBackPressed = initialEvent.buttons.isBackPressed,
                    isForwardPressed = initialEvent.buttons.isForwardPressed,
                    hasMousePointer = initialEvent.changes.any { it.type == PointerType.Mouse }
                )
                if (!accepted) continue

                val pointerId = down.id
                val touchSlop = viewConfiguration.touchSlop
                velocityTracker.resetTracking()
                velocityTracker.addPointerInputChange(down)

                var dragStarted = false
                var initialPostSlopDelta = 0f

                if (controller.isTouchFlinging) {
                    // Catching an active touch fling: consume Press in Initial so children never click.
                    down.consume()
                    controller.cancelActiveFling()
                    dragStarted = true
                }

                // Finish the Press event's Main & Final passes so we don't mistake Clickable's
                // consumption of `down` in Main pass for another gesture stealing a Move event.
                awaitPointerEvent(PointerEventPass.Final)

                // 2. Touch-slop & axis-dominance phase (unless we already caught an active fling).
                if (!dragStarted) {
                    var totalDelta = Offset.Zero
                    var gestureAborted = false

                    while (!dragStarted && !gestureAborted) {
                        val mainEvent = awaitPointerEvent(PointerEventPass.Main)
                        val change = mainEvent.changes.firstOrNull { it.id == pointerId }
                        if (change == null || !change.pressed || change.changedToUpIgnoreConsumed()) {
                            // Finger lifted before crossing touch slop -> allow normal click!
                            gestureAborted = true
                            break
                        }
                        if (change.isConsumed) {
                            // A child (e.g. BasicTextField selection or inner DesktopLazyRow) claimed it.
                            gestureAborted = true
                            break
                        }

                        velocityTracker.addPointerInputChange(change)
                        totalDelta += change.positionChangeIgnoreConsumed()

                        val mainDelta = if (orientation == Orientation.Horizontal) totalDelta.x else totalDelta.y
                        val crossDelta = if (orientation == Orientation.Horizontal) totalDelta.y else totalDelta.x
                        val absMain = abs(mainDelta)
                        val absCross = abs(crossDelta)

                        if (absMain > touchSlop && absMain >= absCross) {
                            // Main axis crossed touch slop and dominates cross axis -> claim gesture!
                            change.consume()
                            initialPostSlopDelta = mainDelta - sign(mainDelta) * touchSlop
                            dragStarted = true
                            // Still advance through Final pass of this Move event before entering drag loop.
                            awaitPointerEvent(PointerEventPass.Final)
                        } else {
                            // Not claimed on Main pass; check Final pass in case a parent (e.g. outer
                            // DesktopLazyColumn) claimed a perpendicular drag so we yield cleanly.
                            val finalEvent = awaitPointerEvent(PointerEventPass.Final)
                            val finalChange = finalEvent.changes.firstOrNull { it.id == pointerId }
                            if (finalChange == null || finalChange.isConsumed) {
                                gestureAborted = true
                            }
                        }
                    }

                    if (!dragStarted) continue
                }

                // 3. Active dragging phase: hold ScrollableState.scroll(UserInput) across the entire drag.
                controller.cancelActiveFling()
                val dragChannel = Channel<Float>(capacity = Channel.UNLIMITED)
                val scrollJob = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        state.scroll(MutatePriority.UserInput) {
                            for (pixels in dragChannel) {
                                scrollBy(pixels)
                            }
                        }
                    } catch (_: CancellationException) {
                        // Interrupted cleanly
                    }
                }

                if (initialPostSlopDelta != 0f) {
                    dragChannel.trySend(initialPostSlopDelta * signMultiplier)
                }

                var cancelled = false
                try {
                    while (true) {
                        val moveEvent = awaitPointerEvent(PointerEventPass.Main)
                        val change = moveEvent.changes.firstOrNull { it.id == pointerId }
                        if (change == null) {
                            cancelled = true
                            break
                        }
                        if (!change.pressed || change.changedToUpIgnoreConsumed()) {
                            change.consume()
                            break
                        }
                        if (change.isConsumed) {
                            cancelled = true
                            break
                        }

                        velocityTracker.addPointerInputChange(change)
                        val delta = change.positionChange()
                        val axisDelta = if (orientation == Orientation.Horizontal) delta.x else delta.y
                        change.consume()
                        if (axisDelta != 0f) {
                            dragChannel.trySend(axisDelta * signMultiplier)
                        }
                    }
                } finally {
                    dragChannel.close()
                }

                // 4. Inertial fling phase on clean finger release.
                if (!cancelled) {
                    val maxVel = viewConfiguration.maximumFlingVelocity
                    val velocity = velocityTracker.calculateVelocity(Velocity(maxVel, maxVel))
                    val axisVelocity = (if (orientation == Orientation.Horizontal) velocity.x else velocity.y) * signMultiplier
                    if (abs(axisVelocity) > MIN_FLING_VELOCITY_PX_PER_SEC) {
                        val myGeneration = ++controller.flingGeneration
                        controller.flingJob?.cancel()
                        controller.flingJob = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                            scrollJob.join()
                            controller.isTouchFlinging = true
                            try {
                                state.scroll(MutatePriority.UserInput) {
                                    with(resolvedFlingBehavior) {
                                        performFling(axisVelocity)
                                    }
                                }
                            } catch (_: CancellationException) {
                                // Interrupted by new drag, catch-tap, wheel, or keyboard
                            } finally {
                                if (controller.flingGeneration == myGeneration) {
                                    controller.isTouchFlinging = false
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Vertical scroll modifier with both native wheel/trackpad scrolling and direct touch-drag scrolling.
 * Applies [desktopTouchDragScroll] outside [verticalScroll] so drag coordinates stay in viewport space.
 */
fun Modifier.desktopVerticalScroll(
    state: ScrollState,
    enabled: Boolean = true,
    flingBehavior: FlingBehavior? = null,
    reverseScrolling: Boolean = false
): Modifier = this
    .desktopTouchDragScroll(
        state = state,
        orientation = Orientation.Vertical,
        enabled = enabled,
        reverseScrolling = reverseScrolling,
        flingBehavior = flingBehavior
    )
    .verticalScroll(
        state = state,
        enabled = enabled,
        flingBehavior = flingBehavior,
        reverseScrolling = reverseScrolling
    )

/**
 * Horizontal scroll modifier with both native wheel/trackpad scrolling and direct touch-drag scrolling.
 * Applies [desktopTouchDragScroll] outside [horizontalScroll] so drag coordinates stay in viewport space.
 */
fun Modifier.desktopHorizontalScroll(
    state: ScrollState,
    enabled: Boolean = true,
    flingBehavior: FlingBehavior? = null,
    reverseScrolling: Boolean = false
): Modifier = this
    .desktopTouchDragScroll(
        state = state,
        orientation = Orientation.Horizontal,
        enabled = enabled,
        reverseScrolling = reverseScrolling,
        flingBehavior = flingBehavior
    )
    .horizontalScroll(
        state = state,
        enabled = enabled,
        flingBehavior = flingBehavior,
        reverseScrolling = reverseScrolling
    )

/**
 * Desktop `LazyColumn` with full mouse-wheel, keyboard, and Linux tablet touch-drag + fling scrolling.
 */
@Composable
fun DesktopLazyColumn(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    verticalArrangement: Arrangement.Vertical =
        if (!reverseLayout) Arrangement.Top else Arrangement.Bottom,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    content: LazyListScope.() -> Unit
) {
    LazyColumn(
        modifier = modifier.desktopTouchDragScroll(
            state = state,
            orientation = Orientation.Vertical,
            enabled = userScrollEnabled,
            reverseScrolling = reverseLayout,
            flingBehavior = flingBehavior
        ),
        state = state,
        contentPadding = contentPadding,
        reverseLayout = reverseLayout,
        verticalArrangement = verticalArrangement,
        horizontalAlignment = horizontalAlignment,
        flingBehavior = flingBehavior,
        userScrollEnabled = userScrollEnabled,
        content = content
    )
}

/**
 * Desktop `LazyRow` with full mouse-wheel, keyboard, and Linux tablet touch-drag + fling scrolling.
 * Coordinates drag angle automatically when nested inside a [DesktopLazyColumn].
 */
@Composable
fun DesktopLazyRow(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    horizontalArrangement: Arrangement.Horizontal =
        if (!reverseLayout) Arrangement.Start else Arrangement.End,
    verticalAlignment: Alignment.Vertical = Alignment.Top,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    content: LazyListScope.() -> Unit
) {
    LazyRow(
        modifier = modifier.desktopTouchDragScroll(
            state = state,
            orientation = Orientation.Horizontal,
            enabled = userScrollEnabled,
            reverseScrolling = reverseLayout,
            flingBehavior = flingBehavior
        ),
        state = state,
        contentPadding = contentPadding,
        reverseLayout = reverseLayout,
        horizontalArrangement = horizontalArrangement,
        verticalAlignment = verticalAlignment,
        flingBehavior = flingBehavior,
        userScrollEnabled = userScrollEnabled,
        content = content
    )
}

/**
 * Desktop `LazyVerticalGrid` with full mouse-wheel, keyboard, and Linux tablet touch-drag + fling scrolling.
 */
@Composable
fun DesktopLazyVerticalGrid(
    columns: GridCells,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    verticalArrangement: Arrangement.Vertical =
        if (!reverseLayout) Arrangement.Top else Arrangement.Bottom,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    content: LazyGridScope.() -> Unit
) {
    LazyVerticalGrid(
        columns = columns,
        modifier = modifier.desktopTouchDragScroll(
            state = state,
            orientation = Orientation.Vertical,
            enabled = userScrollEnabled,
            reverseScrolling = reverseLayout,
            flingBehavior = flingBehavior
        ),
        state = state,
        contentPadding = contentPadding,
        reverseLayout = reverseLayout,
        verticalArrangement = verticalArrangement,
        horizontalArrangement = horizontalArrangement,
        flingBehavior = flingBehavior,
        userScrollEnabled = userScrollEnabled,
        content = content
    )
}
