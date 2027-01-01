package chat.stoat.composables.chat

import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.vinceglb.filekit.PlatformFile

@OptIn(ExperimentalComposeUiApi::class)
@Composable
actual fun Modifier.receiveDroppedFiles(
    enabled: Boolean,
    hint: String,
    onFiles: (List<PlatformFile>) -> Unit,
): Modifier {
    val isEnabled by rememberUpdatedState(enabled)
    val deliver by rememberUpdatedState(onFiles)
    var isOver by remember { mutableStateOf(false) }
    val target = remember {
        prepareForFiles()
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) {
                isOver = true
            }

            override fun onExited(event: DragAndDropEvent) {
                isOver = false
            }

            override fun onEnded(event: DragAndDropEvent) {
                isOver = false
            }

            override fun onDrop(event: DragAndDropEvent): Boolean {
                isOver = false
                if (!isEnabled) return false
                val files = event.awtTransferable.readableFiles()
                deliver(files.map(::PlatformFile))
                return files.isNotEmpty()
            }
        }
    }

    val text = rememberTextMeasurer().measure(
        hint,
        MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.onSurface),
    )
    val cover = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
    val outline = MaterialTheme.colorScheme.primary
    return dragAndDropTarget(
        shouldStartDragAndDrop = { isEnabled && it.awtTransferable.hasFiles() },
        target = target,
    ).drawWithContent {
        drawContent()
        if (!isOver) return@drawWithContent
        drawRect(cover)
        val margin = 16.dp.toPx()
        drawRoundRect(
            color = outline,
            topLeft = Offset(margin, margin),
            size = Size(size.width - margin * 2, size.height - margin * 2),
            cornerRadius = CornerRadius(margin),
            style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))),
        )
        drawText(text, topLeft = Offset((size.width - text.size.width) / 2, (size.height - text.size.height) / 2))
    }
}
