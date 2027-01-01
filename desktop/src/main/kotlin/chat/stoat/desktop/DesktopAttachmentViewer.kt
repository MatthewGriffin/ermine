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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import chat.stoat.api.internals.originalUrl
import chat.stoat.composables.chat.AttachmentViewer
import chat.stoat.composables.media.MediaViewerDialog
import chat.stoat.composables.media.MediaViewerRequest
import chat.stoat.core.designsystem.components.DetailedImage
import chat.stoat.core.designsystem.components.RemoteImage
import chat.stoat.core.designsystem.icons.StoatIcons
import chat.stoat.core.designsystem.icons.painter
import chat.stoat.core.model.schemas.AutumnResource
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
            Picture(resource, resource.filename.takeUnless { request.hideFileDetails }, { uriHandler.openUri(url) }, close)
        }
    }
}

private val MarginAtSides = 24.dp
private val MarginAtTop = 64.dp

/** The wheel zooms, dragging moves the picture, and a double click goes back or zooms in. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Picture(resource: AutumnResource, name: String?, onOpenInBrowser: () -> Unit, onClose: () -> Unit) {
    val url = resource.originalUrl()
    val copyPicture = rememberPictureCopier()
    var area by remember { mutableStateOf(IntSize.Zero) }
    var showsDetail by remember { mutableStateOf(false) }
    val margins = with(LocalDensity.current) { Size(MarginAtSides.toPx(), MarginAtTop.toPx()) }
    val own = Size((resource.metadata?.width ?: 0).toFloat(), (resource.metadata?.height ?: 0).toFloat())
    /** How much smaller than its own size the picture shows, without zoom. */
    fun fit() = if (own.minDimension <= 0f || area == IntSize.Zero) 0f else {
        minOf((area.width - 2 * margins.width) / own.width, (area.height - 2 * margins.height) / own.height).coerceAtLeast(0f)
    }
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    /** So the picture can't be moved out of sight. */
    fun inSight(moved: Offset, zoom: Float): Offset {
        val fit = fit()
        // Its size isn't known
        if (fit == 0f) return moved
        fun limit(shown: Float, room: Int, margin: Float) = if (shown > room) (shown - room) / 2 + margin else 0f
        val x = limit(own.width * fit * zoom, area.width, margins.width)
        val y = limit(own.height * fit * zoom, area.height, margins.height)
        return Offset(moved.x.coerceIn(-x, x), moved.y.coerceIn(-y, y))
    }

    fun zoomTo(target: Float, around: Offset) {
        val atOwnSize = fit().let { if (it > 0f) 1 / it else 1f }
        val next = target.coerceIn(1f, maxOf(10f, atOwnSize * 2))
        // Keeps what's under the pointer where it is
        offset = if (next == 1f) Offset.Zero else inSight(around - (around - offset) * (next / zoom), next)
        zoom = next
        if (next > 1f) showsDetail = true
    }

    /** Wide and tall pictures fill the window, unless that makes them bigger than they are. */
    fun closerLook(): Float {
        val fit = fit()
        if (fit == 0f) return 2.5f
        val fills = maxOf(area.width / (own.width * fit), area.height / (own.height * fit))
        return maxOf(2.5f, minOf(fills, 1 / fit))
    }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { area = it }
            .background(Color.Black.copy(alpha = 0.85f))
            .onPointerEvent(PointerEventType.Scroll) { event ->
                val change = event.changes.first()
                val centre = Offset(size.width / 2f, size.height / 2f)
                zoomTo(zoom * 1.2f.pow(-change.scrollDelta.y), change.position - centre)
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        zoomTo(if (zoom > 1f) 1f else closerLook(), it - Offset(size.width / 2f, size.height / 2f))
                    },
                    onTap = { if (zoom == 1f) onClose() },
                )
            }
            .pointerInput(Unit) {
                detectDragGestures { change, moved ->
                    change.consume()
                    if (zoom > 1f) offset = inSight(offset + moved, zoom)
                }
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(horizontal = MarginAtSides, vertical = MarginAtTop)
                .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = offset.x
                    translationY = offset.y
                },
        ) {
            RemoteImage(
                url = url,
                description = name,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            // Moving pictures have it already
            if (showsDetail && resource.metadata?.animated != true) {
                DetailedImage(url, resource.metadata?.width, resource.metadata?.height, Modifier.fillMaxSize())
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                // A zoomed picture can be underneath
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent)))
                .padding(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 16.dp),
        ) {
            Text(
                text = name.orEmpty(),
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { copyPicture(url) }) { Text(stringResource(Res.string.copy_image), color = Color.White) }
            TextButton(onClick = onOpenInBrowser) { Text(stringResource(Res.string.media_viewer_open_in_browser), color = Color.White) }
            IconButton(onClick = onClose) { Icon(StoatIcons.CancelEditing.painter(), contentDescription = "Close", tint = Color.White) }
        }
    }
}
