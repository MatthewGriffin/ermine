package chat.stoat.composables.chat

import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import chat.stoat.api.internals.originalUrl
import chat.stoat.core.model.data.STOAT_FILES
import chat.stoat.core.model.schemas.AutumnResource

private val ChatMediaMaxWidth = 420.dp

/** About as tall as a portrait photo is in a phone's chat. */
private val ChatMediaMaxHeight = 460.dp

/** The server's previews are this big at most. */
private const val PREVIEW_SIDE_PX = 1280

/** How big a picture or video is in chat: never bigger than it is, and small enough to see whole. */
internal fun chatMediaSize(width: Long?, height: Long?): DpSize {
    if (width == null || height == null || width <= 0 || height <= 0) {
        return DpSize(ChatMediaMaxWidth, ChatMediaMaxWidth)
    }
    val scale = minOf(1f, ChatMediaMaxWidth.value / width, ChatMediaMaxHeight.value / height)
    return DpSize(
        (width * scale).coerceAtLeast(1f).dp,
        (height * scale).coerceAtLeast(1f).dp,
    )
}

/** Takes up [size], or less in the same shape when there's no room for it. */
internal fun Modifier.chatMedia(size: DpSize): Modifier =
    widthIn(max = size.width).fillMaxWidth().aspectRatio(size.width / size.height)

/** Photos from phones are huge, so chat shows the server's smaller copy. Opening one shows the original. */
internal val AutumnResource.chatImageUrl: String
    get() {
        val side = maxOf(metadata?.width ?: 0, metadata?.height ?: 0)
        val still = metadata?.animated == false || contentType == "image/jpeg"
        return if (still && side > PREVIEW_SIDE_PX) "$STOAT_FILES/attachments/$id"
        else originalUrl()
    }
