package chat.stoat.composables.chat

import chat.stoat.api.routes.custom.isSticker
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import chat.stoat.callbacks.Action
import chat.stoat.callbacks.ActionChannel
import chat.stoat.composables.media.AudioPlayer
import chat.stoat.composables.media.VoiceMessagePlayer
import chat.stoat.composables.media.rememberAttachmentOpener
import chat.stoat.core.designsystem.components.RemoteImage
import chat.stoat.core.designsystem.icons.StoatIcons
import chat.stoat.core.designsystem.icons.painter
import chat.stoat.core.model.data.STOAT_FILES
import chat.stoat.core.model.schemas.AutumnResource
import chat.stoat.navigation.Route
import chat.stoat.screens.attachments.attachmentIcon
import chat.stoat.screens.attachments.isTextAttachment
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.attachment_spoiler
import chat.stoat.shared.resources.media_viewer_play
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

private fun AutumnResource.fileIcon() = attachmentIcon(filename, contentType, metadata?.type)

@Composable
fun FileAttachment(attachment: AutumnResource) {

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = attachment.fileIcon().painter(),
                contentDescription = null
            )

            Spacer(modifier = Modifier.width(8.dp))

            Column {
                Text(
                    text = attachment.filename ?: "File",
                    maxLines = 1,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = shortFileSize(attachment.size ?: 0),
                    maxLines = 1,
                    color = LocalContentColor.current.copy(alpha = 0.7f),
                    fontWeight = FontWeight.Normal
                )
            }
        }
    }
}

@Composable
fun ImageAttachment(attachment: AutumnResource) {
    val url = "$STOAT_FILES/attachments/${attachment.id}/${attachment.filename}"
    var spoilerShown by remember { mutableStateOf(false) }
    val isSpoiler = attachment.filename?.startsWith("SPOILER_") == true

    if (attachment.isSticker) {
        RemoteImage(
            url = url,
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(160.dp),
            description = attachment.filename!!,
        )
        return
    }

    BoxWithConstraints {
        RemoteImage(
            url = url,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .width(attachment.metadata?.width?.toInt()?.dp ?: maxWidth)
                .aspectRatio(
                    attachment.metadata!!.width!!.toFloat() / attachment.metadata!!.height!!.toFloat()
                ),
            description = attachment.filename ?: "Image",
            blurred = isSpoiler && !spoilerShown
        )
        if (isSpoiler && !spoilerShown) {
            Box(
                modifier = Modifier
                    .width(attachment.metadata?.width?.toInt()?.dp ?: maxWidth)
                    .aspectRatio(
                        attachment.metadata!!.width!!.toFloat() / attachment.metadata!!.height!!.toFloat()
                    )
                    .clickable { spoilerShown = true },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(8.dp)
                ) {
                    Text(stringResource(Res.string.attachment_spoiler))
                }
            }
        }
    }
}

@Composable
fun VideoPlayButton() {
    Box(
        modifier = Modifier
            .width(48.dp)
            .aspectRatio(1f)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainer)
    )

    Icon(
        painter = StoatIcons.Play.painter(),
        contentDescription = stringResource(Res.string.media_viewer_play),
        modifier = Modifier
            .width(32.dp)
            .aspectRatio(1f)
    )
}

@Composable
fun VideoAttachment(attachment: AutumnResource) {
    val url = "$STOAT_FILES/attachments/${attachment.id}/${attachment.filename}"

    BoxWithConstraints {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .width(attachment.metadata?.width?.toInt()?.dp ?: maxWidth)
                .aspectRatio(
                    attachment.metadata!!.width!!.toFloat() / attachment.metadata!!.height!!.toFloat()
                )
        ) {
            // Turns out that when you give Glide a video URL, you get a perfectly cromulent thumbnail.
            RemoteImage(
                url = url,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(
                        attachment.metadata!!.width!!.toFloat() / attachment.metadata!!.height!!.toFloat()
                    ),
                description = attachment.filename ?: "Video"
            )

            VideoPlayButton()
        }
    }
}

@Composable
fun AudioAttachment(
    attachment: AutumnResource,
) {
    val url = "$STOAT_FILES/attachments/${attachment.id}/${attachment.filename}"
    AudioPlayer(
        url = url,
        filename = attachment.filename ?: "Audio",
        contentType = attachment.contentType ?: "audio/mpeg",
    )
}

@Composable
fun VoiceMessageAttachment(
    attachment: AutumnResource,
    waveform: List<Int>,
    durationMillis: Long,
) {
    val url = "$STOAT_FILES/attachments/${attachment.id}/${attachment.filename}"
    VoiceMessagePlayer(
        url = url,
        waveform = waveform,
        durationMillis = durationMillis,
    )
}

@Composable
fun TextAttachment(attachment: AutumnResource) {
    // FIXME Write bespoke viewer for text attachments.
    FileAttachment(attachment)
}

@Composable
fun MessageAttachment(
    attachment: AutumnResource,
    waveform: List<Int>? = null,
    waveformDurationMillis: Long? = null,
    onAttachmentClick: (AutumnResource) -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(if (waveform != null) CircleShape else MaterialTheme.shapes.medium)
            .clickable { onAttachmentClick(attachment) }
    ) {
        if (waveform != null) {
            VoiceMessageAttachment(
                attachment = attachment,
                waveform = waveform,
                durationMillis = requireNotNull(waveformDurationMillis),
            )
            return
        }

        if (attachment.metadata?.type == null) {
            FileAttachment(attachment)
            return
        }

        when (attachment.metadata!!.type) {
            "Image" -> ImageAttachment(attachment)
            "Video" -> VideoAttachment(attachment)
            "Audio" -> AudioAttachment(attachment)
            "Text" -> TextAttachment(attachment)
            else -> FileAttachment(attachment)
        }
    }
}

/**
 * What happens when someone taps a file, wherever it's shown.
 *
 * @param navigate opens a screen. The default only works while a chat is on screen.
 */
@Composable
fun rememberFileOpener(navigate: ((Route) -> Unit)? = null): (AutumnResource) -> Unit {
    val openMedia = rememberAttachmentOpener()
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()

    return { attachment ->
        val id = attachment.id
        when (attachment.metadata?.type) {
            "Image" -> openMedia(attachment, false)
            "Video" -> openMedia(attachment, true)
            "Audio" -> Unit // plays where it is
            else -> if (id != null && isTextAttachment(attachment.filename, attachment.contentType, attachment.metadata?.type)) {
                val route = Route.TextAttachment(
                    attachmentId = id,
                    filename = attachment.filename ?: id,
                    contentType = attachment.contentType,
                    sizeBytes = attachment.size,
                )
                if (navigate != null) navigate(route)
                else scope.launch { ActionChannel.send(Action.TopNavigate(route)) }
            } else {
                uriHandler.openUri(attachmentUrl(attachment))
            }
        }
    }
}
