package chat.stoat.composables.chat

import androidx.compose.runtime.Composable
import chat.stoat.core.model.schemas.Message

@Composable
actual fun MessageMenuArea(
    message: Message,
    canReply: Boolean,
    onReply: () -> Unit,
    onForward: () -> Unit,
    onMore: () -> Unit,
    content: @Composable () -> Unit,
) = content()
