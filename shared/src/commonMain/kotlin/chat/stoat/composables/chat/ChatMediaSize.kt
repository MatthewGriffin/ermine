package chat.stoat.composables.chat

import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import chat.stoat.api.internals.originalUrl
import chat.stoat.core.model.data.STOAT_FILES
import chat.stoat.core.model.schemas.AutumnResource

private val ChatMediaMaxWidth = 420.dp

/** About as tall as a portrait photo is in a phone's chat. */
private val ChatMediaMaxHeight = 460.dp

/** Wide and tall pictures would be strips too thin to make out, so they show a part of this size. */
private val ChatMediaMinWidth = 184.dp
private val ChatMediaMinHeight = 105.dp

/** Above this, the preview is fetched even if it's less sharp. */
private const val MAX_ORIGINAL_BYTES = 10_000_000L

/** The server's previews are this big at most. */
private const val PREVIEW_SIDE_PX = 1280

/** How big a picture or video is in chat: never bigger than it is, and whole unless it's very wide or tall. */
internal fun chatMediaSize(width: Long?, height: Long?): DpSize {
    if (width == null || height == null || width <= 0 || height <= 0) {
        return DpSize(ChatMediaMaxWidth, ChatMediaMaxWidth)
    }
    val scale = minOf(1f, ChatMediaMaxWidth.value / width, ChatMediaMaxHeight.value / height)
    return DpSize(
        maxOf(width * scale, minOf(width.toFloat(), ChatMediaMinWidth.value)).dp,
        maxOf(height * scale, minOf(height.toFloat(), ChatMediaMinHeight.value)).dp,
    )
}

/** Whether only a part shows at [chatMediaSize]. */
private fun isCutInChat(width: Long, height: Long): Boolean {
    if (width <= 0 || height <= 0) return false
    val size = chatMediaSize(width, height)
    return size.width.value / size.height.value !in (width.toFloat() / height).let { it * 0.98f..it * 1.02f }
}

/** Long screenshots start at the top. */
internal fun chatMediaAlignment(width: Long?, height: Long?): Alignment =
    if ((height ?: 0) > (width ?: 0)) Alignment.TopCenter else Alignment.Center

/** Takes up [size], or less in the same shape when there's no room for it. */
internal fun Modifier.chatMedia(size: DpSize): Modifier =
    widthIn(max = size.width).fillMaxWidth().aspectRatio(size.width / size.height)

/** Photos from phones are huge, so chat shows the server's smaller copy. Opening one shows the original. */
internal val AutumnResource.chatImageUrl: String
    get() {
        val side = maxOf(metadata?.width ?: 0, metadata?.height ?: 0)
        // Only a few pixels would be left of the short side
        val isCut = isCutInChat(metadata?.width ?: 0, metadata?.height ?: 0) && (size ?: Long.MAX_VALUE) <= MAX_ORIGINAL_BYTES
        val still = metadata?.animated == false || contentType == "image/jpeg"
        return if (still && !isCut && side > PREVIEW_SIDE_PX) "$STOAT_FILES/attachments/$id"
        else originalUrl()
    }
