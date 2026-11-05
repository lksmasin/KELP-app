package page.kelp.desktop

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@RequiresOptIn(message = "Desktop TV Material3 compatibility API")
@Retention(AnnotationRetention.BINARY)
annotation class ExperimentalTvMaterial3Api

/**
 * Desktop key code constants matching `android.view.KeyEvent` so all TV D-pad & keyboard handlers work identically.
 */
object KeyEvent {
    const val ACTION_DOWN = 0
    const val ACTION_UP = 1

    const val KEYCODE_UNKNOWN = 0
    const val KEYCODE_BACK = 4
    const val KEYCODE_DPAD_UP = 19
    const val KEYCODE_DPAD_DOWN = 20
    const val KEYCODE_DPAD_LEFT = 21
    const val KEYCODE_DPAD_RIGHT = 22
    const val KEYCODE_DPAD_CENTER = 23
    const val KEYCODE_SPACE = 62
    const val KEYCODE_ENTER = 66
    const val KEYCODE_SEARCH = 84
    const val KEYCODE_MEDIA_PLAY_PAUSE = 85
    const val KEYCODE_ESCAPE = 111
    const val KEYCODE_TV = 170
    const val KEYCODE_GUIDE = 172
}

val Any.action: Int
    get() = when (this) {
        is java.awt.event.KeyEvent -> when (id) {
            java.awt.event.KeyEvent.KEY_PRESSED -> KeyEvent.ACTION_DOWN
            java.awt.event.KeyEvent.KEY_RELEASED -> KeyEvent.ACTION_UP
            else -> KeyEvent.ACTION_UP
        }
        else -> KeyEvent.ACTION_UP
    }

val Any.keyCode: Int
    get() = when (this) {
        is java.awt.event.KeyEvent -> when (keyCode) {
            java.awt.event.KeyEvent.VK_UP, java.awt.event.KeyEvent.VK_KP_UP -> KeyEvent.KEYCODE_DPAD_UP
            java.awt.event.KeyEvent.VK_DOWN, java.awt.event.KeyEvent.VK_KP_DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
            java.awt.event.KeyEvent.VK_LEFT, java.awt.event.KeyEvent.VK_KP_LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
            java.awt.event.KeyEvent.VK_RIGHT, java.awt.event.KeyEvent.VK_KP_RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
            java.awt.event.KeyEvent.VK_ENTER -> KeyEvent.KEYCODE_ENTER
            java.awt.event.KeyEvent.VK_ESCAPE -> KeyEvent.KEYCODE_ESCAPE
            java.awt.event.KeyEvent.VK_SPACE -> KeyEvent.KEYCODE_SPACE
            java.awt.event.KeyEvent.VK_F3 -> KeyEvent.KEYCODE_SEARCH
            java.awt.event.KeyEvent.VK_F4 -> KeyEvent.KEYCODE_TV
            else -> KeyEvent.KEYCODE_UNKNOWN
        }
        else -> KeyEvent.KEYCODE_UNKNOWN
    }

/**
 * LIFO Back/Escape handler dispatcher for Desktop.
 */
class DesktopBackDispatcher {
    private val entries = mutableStateListOf<Entry>()

    class Entry(
        var enabled: Boolean,
        var onBack: () -> Unit
    )

    fun register(entry: Entry) {
        entries.add(entry)
    }

    fun unregister(entry: Entry) {
        entries.remove(entry)
    }

    fun dispatchBack(): Boolean {
        val active = entries.lastOrNull { it.enabled } ?: return false
        active.onBack()
        return true
    }
}

val LocalDesktopBackDispatcher = compositionLocalOf<DesktopBackDispatcher?> { null }

@Composable
fun BackHandler(
    enabled: Boolean = true,
    onBack: () -> Unit
) {
    val dispatcher = LocalDesktopBackDispatcher.current ?: return
    val currentOnBack by rememberUpdatedState(onBack)
    val entry = remember {
        DesktopBackDispatcher.Entry(enabled = enabled, onBack = { currentOnBack() })
    }
    SideEffect {
        entry.enabled = enabled
        entry.onBack = { currentOnBack() }
    }
    DisposableEffect(dispatcher) {
        dispatcher.register(entry)
        onDispose {
            dispatcher.unregister(entry)
        }
    }
}

// ============================================================================
// Desktop input mode (Mouse vs. Keyboard)
// ============================================================================

/**
 * Tracks whether the user is currently driving the UI with the keyboard or with the mouse.
 *
 * On Desktop the TV-style "focus" highlight is only meaningful while navigating with the keyboard.
 * As soon as the mouse moves, focus visuals are hidden and only mouse hover highlights are shown,
 * so items never stay "selected" or dimmed just because they once received focus.
 */
object DesktopInputMode {
    var isKeyboard by mutableStateOf(false)
}

/** Keys that switch the UI into keyboard-navigation mode (focus highlight becomes visible). */
internal fun isKeyboardNavigationKey(key: Key): Boolean = when (key) {
    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.Tab -> true
    else -> false
}

/**
 * Root modifier that switches [DesktopInputMode] to mouse mode on any pointer movement / press / scroll
 * and to keyboard mode on arrow / Tab key presses. Never consumes any event.
 */
fun Modifier.trackDesktopInputMode(): Modifier = this
    .onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown && isKeyboardNavigationKey(event.key)) {
            DesktopInputMode.isKeyboard = true
        }
        false
    }
    .pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Move ||
                    event.type == PointerEventType.Press ||
                    event.type == PointerEventType.Scroll
                ) {
                    if (DesktopInputMode.isKeyboard) DesktopInputMode.isKeyboard = false
                }
            }
        }
    }

/** `true` while the enclosing TV component is hovered by the mouse or keyboard-focused. */
val LocalTvItemActive = compositionLocalOf { false }

/**
 * Reports the Desktop "active" state of the element (mouse hover, or keyboard focus while in keyboard mode).
 * Use instead of `onFocusChanged { isFocused = it.isFocused }` for purely visual state (text/icon colors),
 * so visuals always match the container highlight of the TV component shims below.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvActiveState(onActiveChanged: (Boolean) -> Unit): Modifier = this
    .onPointerEvent(PointerEventType.Enter) { onActiveChanged(true) }
    .onPointerEvent(PointerEventType.Exit) { onActiveChanged(false) }
    .onFocusChanged { state ->
        onActiveChanged(state.isFocused && DesktopInputMode.isKeyboard)
    }

/**
 * Hover tracking helper for custom (non-shim) Desktop widgets.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.onHoverChanged(onHover: (Boolean) -> Unit): Modifier = this
    .onPointerEvent(PointerEventType.Enter) { onHover(true) }
    .onPointerEvent(PointerEventType.Exit) { onHover(false) }

// ============================================================================
// Desktop TV Material3 Component Shims (Keyboard Focus + Mouse Hover + Click)
// ============================================================================

data class Border(
    val border: BorderStroke = BorderStroke(0.dp, Color.Transparent),
    val shape: Shape = RoundedCornerShape(8.dp)
) {
    companion object {
        val None = Border(BorderStroke(0.dp, Color.Transparent), RoundedCornerShape(0.dp))
    }
}

data class Glow(
    val elevationColor: Color = Color.Transparent,
    val elevation: Dp = 0.dp
) {
    companion object {
        val None = Glow(Color.Transparent, 0.dp)
    }
}

data class TvSurfaceColors(
    val containerColor: Color = Color.Transparent,
    val contentColor: Color = Color.White,
    val focusedContainerColor: Color = Color.White,
    val focusedContentColor: Color = Color.Black
)

data class TvSurfaceBorder(
    val border: Border = Border.None,
    val focusedBorder: Border = Border.None
)

data class TvSurfaceScale(
    val scale: Float = 1.0f,
    val focusedScale: Float = 1.03f
)

data class TvSurfaceGlow(
    val glow: Glow = Glow.None,
    val focusedGlow: Glow = Glow.None
)

object ClickableSurfaceDefaults {
    fun shape(shape: Shape = RoundedCornerShape(8.dp)): Shape = shape

    fun colors(
        containerColor: Color = Color.Transparent,
        contentColor: Color = Color.White,
        focusedContainerColor: Color = Color.White,
        focusedContentColor: Color = Color.Black
    ) = TvSurfaceColors(
        containerColor = containerColor,
        contentColor = contentColor,
        focusedContainerColor = focusedContainerColor,
        focusedContentColor = focusedContentColor
    )

    fun border(
        border: Border = Border.None,
        focusedBorder: Border = Border.None
    ) = TvSurfaceBorder(border = border, focusedBorder = focusedBorder)

    fun scale(
        scale: Float = 1.0f,
        focusedScale: Float = 1.03f
    ) = TvSurfaceScale(scale = scale, focusedScale = focusedScale)

    fun glow(
        glow: Glow = Glow.None,
        focusedGlow: Glow = Glow.None
    ) = TvSurfaceGlow(glow = glow, focusedGlow = focusedGlow)
}

object CardDefaults {
    fun shape(shape: Shape = RoundedCornerShape(8.dp)): Shape = shape

    fun colors(
        containerColor: Color = Color(0xFF181818),
        contentColor: Color = Color.White,
        focusedContainerColor: Color = Color(0xFF181818),
        focusedContentColor: Color = Color.White
    ) = TvSurfaceColors(
        containerColor = containerColor,
        contentColor = contentColor,
        focusedContainerColor = focusedContainerColor,
        focusedContentColor = focusedContentColor
    )

    fun border(
        border: Border = Border.None,
        focusedBorder: Border = Border(BorderStroke(2.dp, Color.White), RoundedCornerShape(8.dp))
    ) = TvSurfaceBorder(border = border, focusedBorder = focusedBorder)

    fun scale(
        scale: Float = 1.0f,
        focusedScale: Float = 1.04f
    ) = TvSurfaceScale(scale = scale, focusedScale = focusedScale)

    fun glow(
        glow: Glow = Glow.None,
        focusedGlow: Glow = Glow.None
    ) = TvSurfaceGlow(glow = glow, focusedGlow = focusedGlow)
}

@Composable
fun Surface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp),
    colors: TvSurfaceColors = ClickableSurfaceDefaults.colors(),
    border: TvSurfaceBorder = ClickableSurfaceDefaults.border(),
    scale: TvSurfaceScale = ClickableSurfaceDefaults.scale(),
    glow: TvSurfaceGlow = ClickableSurfaceDefaults.glow(),
    content: @Composable BoxScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    var isFocused by remember { mutableStateOf(false) }
    val selfFocusRequester = remember { FocusRequester() }

    // Desktop: mouse hover never moves focus; focus highlight is only shown while navigating with the keyboard.
    val isActive = isHovered || (isFocused && DesktopInputMode.isKeyboard)
    val animScale by animateFloatAsState(
        targetValue = if (isActive) scale.focusedScale else scale.scale,
        animationSpec = tween(durationMillis = 140),
        label = "desktopSurfaceScale"
    )
    val activeBorder = if (isActive) border.focusedBorder else border.border
    val bgColor = if (isActive) colors.focusedContainerColor else colors.containerColor
    val fgColor = if (isActive) colors.focusedContentColor else colors.contentColor

    Box(
        modifier = modifier
            .hoverable(interactionSource)
            .pointerHoverIcon(PointerIcon.Hand)
            .scale(animScale)
            .clip(shape)
            .background(bgColor, shape)
            .then(
                if (activeBorder.border.width > 0.dp) {
                    Modifier.border(activeBorder.border, shape)
                } else {
                    Modifier
                }
            )
            .focusRequester(selfFocusRequester)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .onKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown &&
                    (event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.Spacebar)
                ) {
                    onClick()
                    true
                } else {
                    false
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    runCatching { selfFocusRequester.requestFocus() }
                    onClick()
                }
            )
    ) {
        CompositionLocalProvider(
            LocalContentColor provides fgColor,
            LocalTvItemActive provides isActive
        ) {
            content()
        }
    }
}

@Composable
fun Card(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp),
    colors: TvSurfaceColors = CardDefaults.colors(),
    border: TvSurfaceBorder = CardDefaults.border(),
    scale: TvSurfaceScale = CardDefaults.scale(),
    glow: TvSurfaceGlow = CardDefaults.glow(),
    content: @Composable BoxScope.() -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = shape,
        colors = colors,
        border = border,
        scale = scale,
        glow = glow,
        content = content
    )
}

data class TvListItemColors(
    val containerColor: Color = Color.Transparent,
    val contentColor: Color = Color.White,
    val focusedContainerColor: Color = Color.White,
    val focusedContentColor: Color = Color.Black,
    val selectedContainerColor: Color = Color(0xFF1F1F1F),
    val selectedContentColor: Color = Color.White,
    val focusedSelectedContainerColor: Color = Color.White,
    val focusedSelectedContentColor: Color = Color.Black
)

object ListItemDefaults {
    fun colors(
        containerColor: Color = Color.Transparent,
        contentColor: Color = Color.White,
        focusedContainerColor: Color = Color.White,
        focusedContentColor: Color = Color.Black,
        selectedContainerColor: Color = Color(0xFF1F1F1F),
        selectedContentColor: Color = Color.White,
        focusedSelectedContainerColor: Color = Color.White,
        focusedSelectedContentColor: Color = Color.Black
    ) = TvListItemColors(
        containerColor = containerColor,
        contentColor = contentColor,
        focusedContainerColor = focusedContainerColor,
        focusedContentColor = focusedContentColor,
        selectedContainerColor = selectedContainerColor,
        selectedContentColor = selectedContentColor,
        focusedSelectedContainerColor = focusedSelectedContainerColor,
        focusedSelectedContentColor = focusedSelectedContentColor
    )

    fun scale(
        scale: Float = 1.0f,
        focusedScale: Float = 1.01f
    ) = TvSurfaceScale(scale = scale, focusedScale = focusedScale)
}

@Composable
fun ListItem(
    selected: Boolean,
    onClick: () -> Unit,
    headlineContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    colors: TvListItemColors = ListItemDefaults.colors(),
    scale: TvSurfaceScale = ListItemDefaults.scale()
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    var isFocused by remember { mutableStateOf(false) }
    val selfFocusRequester = remember { FocusRequester() }

    val isActive = isHovered || (isFocused && DesktopInputMode.isKeyboard)
    val animScale by animateFloatAsState(
        targetValue = if (isActive) scale.focusedScale else scale.scale,
        animationSpec = tween(durationMillis = 120),
        label = "desktopListItemScale"
    )

    val bgColor = when {
        isActive && selected -> colors.focusedSelectedContainerColor
        isActive -> colors.focusedContainerColor
        selected -> colors.selectedContainerColor
        else -> colors.containerColor
    }
    val fgColor = when {
        isActive && selected -> colors.focusedSelectedContentColor
        isActive -> colors.focusedContentColor
        selected -> colors.selectedContentColor
        else -> colors.contentColor
    }

    Row(
        modifier = modifier
            .hoverable(interactionSource)
            .pointerHoverIcon(PointerIcon.Hand)
            .scale(animScale)
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor, RoundedCornerShape(8.dp))
            .focusRequester(selfFocusRequester)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .onKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown &&
                    (event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.Spacebar)
                ) {
                    onClick()
                    true
                } else {
                    false
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    runCatching { selfFocusRequester.requestFocus() }
                    onClick()
                }
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        CompositionLocalProvider(
            LocalContentColor provides fgColor,
            LocalTvItemActive provides isActive
        ) {
            if (leadingContent != null) {
                Box(contentAlignment = Alignment.Center) {
                    leadingContent()
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                headlineContent()
                if (supportingContent != null) {
                    supportingContent()
                }
            }
            if (trailingContent != null) {
                Box(contentAlignment = Alignment.CenterEnd) {
                    trailingContent()
                }
            }
        }
    }
}

data class TvSwitchColors(
    val checkedThumbColor: Color = Color.Black,
    val checkedTrackColor: Color = Color.White,
    val uncheckedThumbColor: Color = Color(0xFF8E8E8E),
    val uncheckedTrackColor: Color = Color(0xFF262626)
)

object SwitchDefaults {
    fun colors(
        checkedThumbColor: Color = Color.Black,
        checkedTrackColor: Color = Color.White,
        uncheckedThumbColor: Color = Color(0xFF8E8E8E),
        uncheckedTrackColor: Color = Color(0xFF262626)
    ) = TvSwitchColors(
        checkedThumbColor = checkedThumbColor,
        checkedTrackColor = checkedTrackColor,
        uncheckedThumbColor = uncheckedThumbColor,
        uncheckedTrackColor = uncheckedTrackColor
    )
}

@Composable
fun Switch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    colors: TvSwitchColors = SwitchDefaults.colors()
) {
    val trackColor = if (checked) colors.checkedTrackColor else colors.uncheckedTrackColor
    val thumbColor = if (checked) colors.checkedThumbColor else colors.uncheckedThumbColor

    Box(
        modifier = modifier
            .width(42.dp)
            .height(24.dp)
            .clip(RoundedCornerShape(50))
            .background(trackColor)
            .then(
                if (onCheckedChange != null) {
                    Modifier
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { onCheckedChange(!checked) }
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(thumbColor)
        )
    }
}

data class TvTabColors(
    val contentColor: Color = Color(0xFFB3B3B3),
    val selectedContentColor: Color = Color.White,
    val focusedContentColor: Color = Color.White,
    val focusedSelectedContentColor: Color = Color.White
)

object TabDefaults {
    fun pillIndicatorTabColors(
        contentColor: Color = Color(0xFFB3B3B3),
        selectedContentColor: Color = Color.White,
        focusedContentColor: Color = Color.White,
        focusedSelectedContentColor: Color = Color.White
    ) = TvTabColors(
        contentColor = contentColor,
        selectedContentColor = selectedContentColor,
        focusedContentColor = focusedContentColor,
        focusedSelectedContentColor = focusedSelectedContentColor
    )
}

object TabRowDefaults {
    @Composable
    fun PillIndicator(
        currentTabPosition: Any,
        doesTabRowHaveFocus: Boolean,
        activeColor: Color = Color(0xFF282828),
        inactiveColor: Color = Color(0xFF282828)
    ) {
        // Rendered directly inside Tab for crisp layout on Desktop
    }
}

@Composable
fun TabRow(
    selectedTabIndex: Int,
    modifier: Modifier = Modifier,
    indicator: @Composable (tabPositions: List<Any>, doesTabRowHaveFocus: Boolean) -> Unit = { _, _ -> },
    tabs: @Composable () -> Unit
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        tabs()
    }
}

@Composable
fun Tab(
    selected: Boolean,
    onFocus: () -> Unit,
    onClick: () -> Unit = onFocus,
    modifier: Modifier = Modifier,
    colors: TvTabColors = TabDefaults.pillIndicatorTabColors(),
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    var isFocused by remember { mutableStateOf(false) }
    val selfFocusRequester = remember { FocusRequester() }

    val isActive = isHovered || (isFocused && DesktopInputMode.isKeyboard)
    val bgColor = when {
        selected && isActive -> Color(0xFF383838)
        selected -> Color(0xFF282828)
        isActive -> Color(0xFF1F1F1F)
        else -> Color.Transparent
    }
    val fgColor = when {
        selected && isActive -> colors.focusedSelectedContentColor
        isActive -> colors.focusedContentColor
        selected -> colors.selectedContentColor
        else -> colors.contentColor
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(bgColor, RoundedCornerShape(50))
            .pointerHoverIcon(PointerIcon.Hand)
            .hoverable(interactionSource)
            .focusRequester(selfFocusRequester)
            .onFocusChanged { state ->
                val wasFocused = isFocused
                isFocused = state.isFocused
                // Desktop: only switch tabs on focus while navigating with the keyboard (mouse uses click).
                if (state.isFocused && !wasFocused && DesktopInputMode.isKeyboard) {
                    onFocus()
                }
            }
            .focusable()
            .onKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown &&
                    (event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.Spacebar)
                ) {
                    onClick()
                    true
                } else {
                    false
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides fgColor) {
            content()
        }
    }
}

object ButtonDefaults {
    fun colors(
        containerColor: Color = Color.White,
        contentColor: Color = Color.Black,
        focusedContainerColor: Color = Color.White,
        focusedContentColor: Color = Color.Black
    ) = TvSurfaceColors(
        containerColor = containerColor,
        contentColor = contentColor,
        focusedContainerColor = focusedContainerColor,
        focusedContentColor = focusedContentColor
    )
}

@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    colors: TvSurfaceColors = ButtonDefaults.colors(),
    content: @Composable RowScope.() -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        colors = colors
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            content = content
        )
    }
}

@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)), RoundedCornerShape(8.dp)),
            focusedBorder = Border(BorderStroke(2.dp, Color.White), RoundedCornerShape(8.dp))
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            content = content
        )
    }
}

object FilterChipDefaults {
    fun colors(
        containerColor: Color = Color(0xFF181818),
        focusedContainerColor: Color = Color.White,
        selectedContainerColor: Color = Color(0xFF282828),
        focusedSelectedContainerColor: Color = Color.White,
        contentColor: Color = Color(0xFFB3B3B3),
        focusedContentColor: Color = Color.Black,
        selectedContentColor: Color = Color.White,
        focusedSelectedContentColor: Color = Color.Black
    ) = TvListItemColors(
        containerColor = containerColor,
        focusedContainerColor = focusedContainerColor,
        selectedContainerColor = selectedContainerColor,
        focusedSelectedContainerColor = focusedSelectedContainerColor,
        contentColor = contentColor,
        focusedContentColor = focusedContentColor,
        selectedContentColor = selectedContentColor,
        focusedSelectedContentColor = focusedSelectedContentColor
    )
}

@Composable
fun FilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    colors: TvListItemColors = FilterChipDefaults.colors(),
    content: @Composable () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(50),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) colors.selectedContainerColor else colors.containerColor,
            contentColor = if (selected) colors.selectedContentColor else colors.contentColor,
            focusedContainerColor = if (selected) colors.focusedSelectedContainerColor else colors.focusedContainerColor,
            focusedContentColor = if (selected) colors.focusedSelectedContentColor else colors.focusedContentColor
        )
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}

@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: androidx.compose.ui.unit.TextUnit = androidx.compose.ui.unit.TextUnit.Unspecified,
    fontStyle: androidx.compose.ui.text.font.FontStyle? = null,
    fontWeight: androidx.compose.ui.text.font.FontWeight? = null,
    letterSpacing: androidx.compose.ui.unit.TextUnit = androidx.compose.ui.unit.TextUnit.Unspecified,
    textAlign: androidx.compose.ui.text.style.TextAlign? = null,
    lineHeight: androidx.compose.ui.unit.TextUnit = androidx.compose.ui.unit.TextUnit.Unspecified,
    overflow: androidx.compose.ui.text.style.TextOverflow = androidx.compose.ui.text.style.TextOverflow.Clip,
    maxLines: Int = Int.MAX_VALUE,
    style: androidx.compose.ui.text.TextStyle = androidx.compose.material3.LocalTextStyle.current
) {
    val resolvedColor = if (color != Color.Unspecified) color else LocalContentColor.current
    androidx.compose.material3.Text(
        text = text,
        modifier = modifier,
        color = resolvedColor,
        fontSize = fontSize,
        fontStyle = fontStyle,
        fontWeight = fontWeight,
        letterSpacing = letterSpacing,
        textAlign = textAlign,
        lineHeight = lineHeight,
        overflow = overflow,
        maxLines = maxLines,
        style = style
    )
}
