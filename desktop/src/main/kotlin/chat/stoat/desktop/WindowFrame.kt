package chat.stoat.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitDragOrCancellation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowScope
import androidx.compose.ui.window.WindowState
import com.jetbrains.JBR
import com.jetbrains.WindowDecorations.CustomTitleBar
import java.awt.Frame
import java.awt.MouseInfo
import java.awt.Point
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.MouseEvent

private const val TITLE_BAR_HEIGHT = 32

/** The app's own title bar, so that it looks the same whatever draws the windows of the system. */
@Composable
fun WindowScope.TitleBar(state: WindowState, onClose: () -> Unit) {
    val nativeTitleBar = remember { createNativeTitleBar() }
    val maximised = state.placement == WindowPlacement.Maximized
    fun toggleMaximised() {
        if (!maximised && nativeTitleBar == null) keepTaskbarVisible()
        state.placement = if (maximised) WindowPlacement.Floating else WindowPlacement.Maximized
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(TITLE_BAR_HEIGHT.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest),
    ) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .then(
                    if (nativeTitleBar != null) {
                        Modifier.pointerInput(Unit) { giveMouseTo(nativeTitleBar, system = true) }
                    } else {
                        Modifier
                            .pointerInput(maximised) { detectTapGestures(onDoubleTap = { toggleMaximised() }) }
                            .pointerInput(state) { dragWindow(window, state) }
                    }
                ),
        ) {
            Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.fillMaxHeight()) {
                Text(
                    text = "Stoatmeal",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
        }
        TitleButton("Minimise", nativeTitleBar, onClick = { state.isMinimized = true }) { colour ->
            drawLine(colour, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx())
        }
        TitleButton(if (maximised) "Restore" else "Maximise", nativeTitleBar, onClick = ::toggleMaximised) { colour ->
            val line = Stroke(1.dp.toPx())
            if (maximised) {
                val gap = 2.dp.toPx()
                val box = Size(size.width - gap, size.height - gap)
                drawRect(colour, Offset(0f, gap), box, style = line)
                drawLine(colour, Offset(gap, 0f), Offset(size.width, 0f), line.width)
                drawLine(colour, Offset(size.width, 0f), Offset(size.width, size.height - gap), line.width)
            } else {
                drawRect(colour, style = line)
            }
        }
        TitleButton("Close", nativeTitleBar, onClick = onClose, danger = true) { colour ->
            drawLine(colour, Offset.Zero, Offset(size.width, size.height), 1.dp.toPx())
            drawLine(colour, Offset(size.width, 0f), Offset(0f, size.height), 1.dp.toPx())
        }
    }
}

@Composable
private fun TitleButton(
    label: String,
    nativeTitleBar: CustomTitleBar?,
    onClick: () -> Unit,
    danger: Boolean = false,
    icon: DrawScope.(Color) -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val colours = MaterialTheme.colorScheme
    val background = when {
        !hovered -> Color.Transparent
        danger -> colours.error
        else -> colours.surfaceContainerHighest
    }
    val foreground = if (hovered && danger) colours.onError else colours.onSurfaceVariant
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .width(44.dp)
            .fillMaxHeight()
            .background(background)
            .pointerInput(nativeTitleBar) { nativeTitleBar?.let { giveMouseTo(it, system = false) } }
            .hoverable(interactions)
            // Or Tab gets here first, and Enter closes the window
            .focusProperties { canFocus = false }
            .clickable(interactions, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Canvas(Modifier.size(10.dp)) { icon(foreground) }
    }
}

/**
 * Whether the window has the frame of Windows, with its title bar hidden under our own. Only then
 * does Windows let it snap to the sides of the screen. Linux does that for windows without a frame too.
 */
val hasNativeFrame = System.getProperty("os.name").startsWith("Windows") && JBR.isWindowDecorationsSupported()

private fun WindowScope.createNativeTitleBar(): CustomTitleBar? {
    val frame = (window as? Frame)?.takeIf { hasNativeFrame } ?: return null
    // Square like on Linux
    if (JBR.isRoundedCornersManagerSupported()) JBR.getRoundedCornersManager().setRoundedCorners(frame, "none")
    return JBR.getWindowDecorations().createCustomTitleBar().also {
        it.height = TITLE_BAR_HEIGHT.toFloat()
        it.putProperty("controls.visible", false)
        JBR.getWindowDecorations().setCustomTitleBar(frame, it)
    }
}

/** Lets either the system or the app handle the mouse here. The choice only holds until it moves on. */
private suspend fun PointerInputScope.giveMouseTo(titleBar: CustomTitleBar, system: Boolean) =
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Initial)
            titleBar.forceHitTest(!system)
        }
    }

/**
 * Moves the window along with the pointer. The system does it if it can, as it then also offers
 * the sides of the screen, and whatever else it has for windows that are moved.
 */
private suspend fun PointerInputScope.dragWindow(window: Window, state: WindowState) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    // The title bar starts in the window's corner, so this is also the place in the window
    val held = Point((down.position.x / density).toInt(), (down.position.y / density).toInt())
    val start = Point(window.x + held.x, window.y + held.y)
    val startWidth = window.width
    fun holdAt(pointer: Point) {
        // The window gets narrower when it's restored, and has to stay under the pointer
        window.setLocation(pointer.x - held.x * window.width / startWidth, pointer.y - held.y)
    }

    awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
    // Not every system restores a maximised window that it's told to move. It takes a moment.
    val restoring = state.placement != WindowPlacement.Floating
    state.placement = WindowPlacement.Floating
    while (true) {
        if (JBR.isWindowMoveSupported() && (!restoring || window.width != startWidth)) {
            // The system moves it as far as the pointer has come since the click
            if (restoring) holdAt(start)
            JBR.getWindowMove().startMovingTogetherWithMouse(window, MouseEvent.BUTTON1)
            break
        }
        val change = awaitDragOrCancellation(down.id) ?: break
        change.consume()
        // Not from the event, whose place is in the window that moves
        MouseInfo.getPointerInfo()?.let { holdAt(it.location) }
    }
}

/** Windows without the system's frame would otherwise cover the taskbar too. */
private fun WindowScope.keepTaskbarVisible() {
    val frame = window as? java.awt.Frame ?: return
    val screen = frame.graphicsConfiguration ?: return
    val insets = Toolkit.getDefaultToolkit().getScreenInsets(screen)
    frame.maximizedBounds = Rectangle(
        insets.left,
        insets.top,
        screen.bounds.width - insets.left - insets.right,
        screen.bounds.height - insets.top - insets.bottom,
    )
}
