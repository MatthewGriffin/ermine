package chat.stoat.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import chat.stoat.api.internals.originalUrl
import chat.stoat.composables.chat.AttachmentViewer
import chat.stoat.composables.media.MediaViewerDialog
import chat.stoat.composables.media.MediaViewerRequest
import chat.stoat.core.designsystem.components.RemoteImage
import chat.stoat.core.designsystem.icons.StoatIcons
import chat.stoat.core.designsystem.icons.painter
import chat.stoat.desktop.media.VideoScreen
import chat.stoat.platform.rememberPictureCopier
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.copy_image
import chat.stoat.shared.resources.media_viewer_open_in_browser
import kotlin.math.pow
import org.jetbrains.compose.resources.stringResource

class DesktopAttachmentViewer(private val speaker: () -> String?, private val onVideo: () -> Unit) : AttachmentViewer {
    @Composable
    override fun Show(request: MediaViewerRequest, onClose: () -> Unit) {
        val uriHandler = LocalUriHandler.current
        val resource = request.resource
        val url = resource.originalUrl()
        if (resource.id == null) {
            LaunchedEffect(request) { onClose() }
            return
        }
        if (request.isVideo) {
            LaunchedEffect(request) { onVideo() }
            MediaViewerDialog(onClose = onClose) { close ->
                VideoScreen(url, resource.filename, speaker, onOpenInBrowser = { uriHandler.openUri(url) }, onClose = close)
            }
            return
        }
        MediaViewerDialog(onClose = onClose) { close ->
            Picture(url, resource.filename.takeUnless { request.hideFileDetails }, { uriHandler.openUri(url) }, close)
        }
    }
}

/** The wheel zooms, dragging moves the picture, and a double click goes back or zooms in. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Picture(url: String, name: String?, onOpenInBrowser: () -> Unit, onClose: () -> Unit) {
    val copyPicture = rememberPictureCopier()
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    fun zoomTo(target: Float, around: Offset) {
        val next = target.coerceIn(1f, 10f)
        // Keeps what's under the pointer where it is
        offset = if (next == 1f) Offset.Zero else around - (around - offset) * (next / zoom)
        zoom = next
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.85f))
            .onPointerEvent(PointerEventType.Scroll) { event ->
                val change = event.changes.first()
                val centre = Offset(size.width / 2f, size.height / 2f)
                zoomTo(zoom * 1.2f.pow(-change.scrollDelta.y), change.position - centre)
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        zoomTo(if (zoom > 1f) 1f else 2.5f, it - Offset(size.width / 2f, size.height / 2f))
                    },
                    onTap = { if (zoom == 1f) onClose() },
                )
            }
            .pointerInput(Unit) {
                detectDragGestures { change, moved ->
                    change.consume()
                    if (zoom > 1f) offset += moved
                }
            },
    ) {
        RemoteImage(
            url = url,
            description = name,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 64.dp)
                .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = offset.x
                    translationY = offset.y
                },
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 8.dp),
        ) {
            Text(
                text = name.orEmpty(),
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { copyPicture(url) }) { Text(stringResource(Res.string.copy_image)) }
            TextButton(onClick = onOpenInBrowser) { Text(stringResource(Res.string.media_viewer_open_in_browser)) }
            IconButton(onClick = onClose) { Icon(StoatIcons.CancelEditing.painter(), contentDescription = "Close", tint = Color.White) }
        }
    }
}
