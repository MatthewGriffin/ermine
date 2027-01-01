package chat.stoat.sheets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import chat.stoat.api.StoatAPI
import chat.stoat.api.internals.ChannelUtils
import chat.stoat.composables.chat.textWithNames
import chat.stoat.composables.generic.GroupIcon
import chat.stoat.composables.generic.UserAvatar
import chat.stoat.composables.screens.chat.ChannelIcon
import chat.stoat.core.model.schemas.Channel
import chat.stoat.core.model.schemas.ChannelType
import chat.stoat.core.model.schemas.Message
import chat.stoat.internals.chatsToForwardTo
import chat.stoat.internals.forwardMessage
import chat.stoat.internals.forwardedAuthor
import chat.stoat.platform.LocalToaster
import chat.stoat.platform.show
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.channel_notes
import chat.stoat.shared.resources.forward
import chat.stoat.shared.resources.forward_comment
import chat.stoat.shared.resources.forward_done
import chat.stoat.shared.resources.forward_failed
import chat.stoat.shared.resources.forward_heading
import chat.stoat.shared.resources.forward_search
import chat.stoat.shared.resources.forward_sending
import chat.stoat.shared.resources.forward_title
import chat.stoat.shared.resources.unknown
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Lets the user pick chats to send [message] to as well. */
@Composable
fun ForwardSheet(message: Message, onDone: suspend () -> Unit) {
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val notes = stringResource(Res.string.channel_notes)
    val unknown = stringResource(Res.string.unknown)
    val heading = stringResource(Res.string.forward_heading, forwardedAuthor(message) ?: unknown)
    val done = stringResource(Res.string.forward_done)
    val failed = stringResource(Res.string.forward_failed)

    // Names don't change while this is open, and the order shouldn't
    val chats = remember {
        chatsToForwardTo().map { chat ->
            val name = if (chat.channelType == ChannelType.SavedMessages) notes else ChannelUtils.resolveName(chat) ?: unknown
            Triple(chat, name, chat.server?.let { StoatAPI.serverCache[it]?.name })
        }
    }
    var search by rememberSaveable { mutableStateOf("") }
    var comment by rememberSaveable { mutableStateOf("") }
    var picked by remember { mutableStateOf(emptySet<String>()) }
    var isSending by remember { mutableStateOf(false) }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp),
    ) {
        Text(stringResource(Res.string.forward_title), style = MaterialTheme.typography.titleLarge)
        val preview = textWithNames(message).ifBlank { message.attachments.orEmpty().mapNotNull { it.filename }.joinToString() }
        Text(
            preview,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            label = { Text(stringResource(Res.string.forward_search)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        // Always as high, or everything would move while searching
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).height(340.dp)) {
            val found = chats.filter { (_, name, server) ->
                name.contains(search.trim(), ignoreCase = true) || server?.contains(search.trim(), ignoreCase = true) == true
            }
            items(found, key = { it.first.id.orEmpty() }) { (chat, name, server) ->
                val id = chat.id ?: return@items
                ChatRow(chat, name, server, isPicked = id in picked, enabled = !isSending) {
                    picked = if (id in picked) picked - id else picked + id
                }
            }
        }
        OutlinedTextField(
            value = comment,
            onValueChange = { comment = it },
            label = { Text(stringResource(Res.string.forward_comment)) },
            maxLines = 4,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            enabled = picked.isNotEmpty() && !isSending,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                isSending = true
                scope.launch {
                    for (id in picked) {
                        try {
                            forwardMessage(message, id, heading, comment)
                            // So that another try doesn't send it there twice
                            picked = picked - id
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Logger.withTag("Forward").e("Couldn't forward a message", e)
                        }
                    }
                    isSending = false
                    if (picked.isEmpty()) {
                        toaster.show(done)
                        onDone()
                    } else {
                        toaster.show(failed)
                    }
                }
            },
        ) {
            Text(stringResource(if (isSending) Res.string.forward_sending else Res.string.forward))
        }
    }
}

@Composable
private fun ChatRow(chat: Channel, name: String, server: String?, isPicked: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(36.dp)) {
            when (chat.channelType) {
                ChannelType.DirectMessage -> {
                    val partner = chat.recipients?.firstOrNull { it != StoatAPI.selfId }.orEmpty()
                    UserAvatar(name, partner, avatar = StoatAPI.userCache[partner]?.avatar, size = 36.dp)
                }

                ChannelType.Group -> GroupIcon(name, icon = chat.icon, size = 36.dp)
                else -> ChannelIcon(chat.channelType ?: ChannelType.TextChannel)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (server != null) {
                Text(
                    server,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Checkbox(checked = isPicked, onCheckedChange = null, enabled = enabled)
    }
}
