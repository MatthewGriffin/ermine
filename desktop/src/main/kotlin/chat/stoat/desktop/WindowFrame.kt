package chat.stoat.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowScope
import androidx.compose.ui.window.WindowState
import java.awt.Rectangle
import java.awt.Toolkit

/** The app's own title bar, so that it looks the same whatever draws the windows of the system. */
@Composable
fun WindowScope.TitleBar(state: WindowState, onClose: () -> Unit) {
    val maximised = state.placement == WindowPlacement.Maximized
    fun toggleMaximised() {
        if (!maximised) keepTaskbarVisible()
        state.placement = if (maximised) WindowPlacement.Floating else WindowPlacement.Maximized
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest),
    ) {
        WindowDraggableArea(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .pointerInput(maximised) { detectTapGestures(onDoubleTap = { toggleMaximised() }) },
        ) {
            Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.fillMaxHeight()) {
                Text(
                    text = "Ermine",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
        }
        TitleButton("Minimise", onClick = { state.isMinimized = true }) { colour ->
            drawLine(colour, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx())
        }
        TitleButton(if (maximised) "Restore" else "Maximise", onClick = ::toggleMaximised) { colour ->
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
        TitleButton("Close", onClick = onClose, danger = true) { colour ->
            drawLine(colour, Offset.Zero, Offset(size.width, size.height), 1.dp.toPx())
            drawLine(colour, Offset(size.width, 0f), Offset(0f, size.height), 1.dp.toPx())
        }
    }
}

@Composable
private fun TitleButton(
    label: String,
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
            .hoverable(interactions)
            .clickable(interactions, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Canvas(Modifier.size(10.dp)) { icon(foreground) }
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
