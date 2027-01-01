package chat.stoat.composables.chat

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import chat.stoat.api.StoatAPI
import chat.stoat.core.model.data.STOAT_WEB_APP
import chat.stoat.core.model.schemas.Message
import chat.stoat.internals.Platform

/** Opens a small menu on right click, where there's a mouse. [onMore] opens the full one. */
@Composable
expect fun MessageMenuArea(
    message: Message,
    canReply: Boolean,
    onReply: () -> Unit,
    onForward: () -> Unit,
    onMore: () -> Unit,
    content: @Composable () -> Unit,
)

/** Lets people drag over a message's text to select it. With touch, that would get in the way of scrolling. */
@Composable
fun SelectableWithMouse(content: @Composable () -> Unit) {
    if (Platform.usesMouseAndKeyboard()) SelectionContainer(content = content) else content()
}

fun webLinkTo(message: Message): String {
    val server = StoatAPI.channelCache[message.channel]?.server?.let { "/server/$it" }.orEmpty()
    return "$STOAT_WEB_APP$server/channel/${message.channel}/${message.id}"
}
