package chat.stoat.composables.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import chat.stoat.core.designsystem.icons.StoatIcons
import chat.stoat.core.designsystem.icons.painter
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.new_messages
import chat.stoat.shared.resources.new_messages_dismiss
import chat.stoat.shared.resources.new_messages_line
import chat.stoat.shared.resources.new_messages_more
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Above a chat, while its new messages start somewhere further up. */
@Composable
fun NewMessagesBanner(count: Int, hasMore: Boolean, onJump: () -> Unit, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = CircleShape,
        shadowElevation = 4.dp,
    ) {
        Row(Modifier.clickable(onClick = onJump).padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (hasMore) stringResource(Res.string.new_messages_more, count)
                else pluralStringResource(Res.plurals.new_messages, count, count),
                style = MaterialTheme.typography.labelLarge,
            )
            IconButton(onDismiss, Modifier.padding(start = 4.dp).size(40.dp)) {
                Icon(StoatIcons.Dismiss.painter(), stringResource(Res.string.new_messages_dismiss), Modifier.size(18.dp))
            }
        }
    }
}

/** Sits above the first new message. */
@Composable
fun NewMessagesLine() {
    val colour = MaterialTheme.colorScheme.error
    Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        HorizontalDivider(Modifier.weight(1f), color = colour)
        Text(
            stringResource(Res.string.new_messages_line),
            Modifier.padding(start = 8.dp),
            color = colour,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}
