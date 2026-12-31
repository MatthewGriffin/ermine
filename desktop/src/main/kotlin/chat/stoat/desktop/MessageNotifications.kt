package chat.stoat.desktop

import chat.stoat.api.StoatAPI
import chat.stoat.api.routes.server.fetchMember
import chat.stoat.api.routes.user.addUserIfUnknown
import chat.stoat.api.unreads.shouldNotify
import chat.stoat.core.model.schemas.Channel
import chat.stoat.core.model.schemas.ChannelType
import chat.stoat.core.model.schemas.Message
import chat.stoat.core.model.schemas.User
import chat.stoat.c2dm.NotificationDeepLink
import chat.stoat.internals.StoatWebLink
import chat.stoat.persistence.KVStorage
import chat.stoat.platform.LOCAL_NOTIFICATIONS_KEY
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.notification_unreadable
import chat.stoat.shared.resources.reply_message_empty_has_attachments
import chat.stoat.shared.resources.unknown
import co.touchlab.kermit.Logger
import java.awt.KeyboardFocusManager
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString

/** Tells about new messages while the app runs, whether or not its window can be seen. */
class MessageNotifications(private val kvStorage: KVStorage, iconFile: File) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val notifier = systemNotifier(iconFile)
    private val _opened = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emits when someone clicked on a notification, and wants to see the app. */
    val opened = _opened.asSharedFlow()

    fun start() {
        scope.launch {
            StoatAPI.wsFrameChannel
                .filterIsInstance<Message>()
                // The connection waits for whoever listens, so never keep it waiting
                .buffer(64, BufferOverflow.DROP_OLDEST)
                .collect {
                    try {
                        notify(it)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Logger.withTag("Notifications").w("Couldn't show a notification", e)
                    }
                }
        }
    }

    private suspend fun notify(message: Message) {
        val channel = StoatAPI.channelCache[message.channel ?: return] ?: return
        val channelId = channel.id ?: return
        if (kvStorage.getBoolean(LOCAL_NOTIFICATIONS_KEY) == false) return
        if (!shouldNotify(message)) return
        if (isAppInUse() && StoatAPI.unreads.isActiveChannel(channelId)) return

        val title = title(authorName(message, channel), channel)
        val body = text(message)
        // Someone may have logged out while the names were fetched
        if (StoatAPI.selfId == null) return
        notifier.show(channelId, title, body) {
            NotificationDeepLink.pendingNavigation.value = StoatWebLink.Channel(channelId)
            _opened.tryEmit(Unit)
        }
    }

    private fun isAppInUse() = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow != null

    private suspend fun authorName(message: Message, channel: Channel): String {
        (message.masquerade?.name ?: message.webhook?.name)?.let { return it }
        val author = message.author ?: return getString(Res.string.unknown)
        runCatching { addUserIfUnknown(author) }
        val nickname = channel.server?.let { server ->
            (StoatAPI.members.getMember(server, author) ?: runCatching { fetchMember(server, author) }.getOrNull())?.nickname
        }
        return nickname
            ?: StoatAPI.userCache[author]?.let { User.resolveDefaultName(it) }
            ?: getString(Res.string.unknown)
    }

    private fun title(author: String, channel: Channel): String = when (channel.channelType) {
        ChannelType.DirectMessage -> author
        ChannelType.Group -> "$author (${channel.name})"
        else -> "$author (#${channel.name}, ${StoatAPI.serverCache[channel.server]?.name})"
    }

    private suspend fun text(message: Message): String {
        val server = StoatAPI.channelCache[message.channel]?.server
        val content = readableText(
            message.content.orEmpty(),
            user = { id ->
                server?.let { StoatAPI.members.getMember(it, id) }?.nickname
                    ?: StoatAPI.userCache[id]?.let { User.resolveDefaultName(it) }
            },
            role = { id -> StoatAPI.serverCache[server]?.roles?.get(id)?.name },
            channel = { id -> StoatAPI.channelCache[id]?.name },
            emoji = { id -> StoatAPI.emojiCache[id]?.name },
        )
        return when {
            content.isNotBlank() -> content
            !message.attachments.isNullOrEmpty() -> getString(Res.string.reply_message_empty_has_attachments)
            else -> getString(Res.string.notification_unreadable)
        }
    }
}

private const val ID = "([0-9A-HJKMNP-TV-Z]{26})"
private val USER = Regex("<@$ID>")
private val ROLE = Regex("<%$ID>")
private val CHANNEL = Regex("<#$ID>")
private val EMOJI = Regex(":$ID:")
private val SPOILER = Regex("!!.+?!!", RegexOption.DOT_MATCHES_ALL)
private val BOLD = Regex("\\*\\*(.+?)\\*\\*")

/** Turns a message into plain text, with names in place of IDs. */
internal fun readableText(
    content: String,
    user: (String) -> String?,
    role: (String) -> String?,
    channel: (String) -> String?,
    emoji: (String) -> String?,
): String {
    fun String.name(pattern: Regex, sign: String, end: String = "", find: (String) -> String?) =
        replace(pattern) { "$sign${find(it.groupValues[1]) ?: "…"}$end" }

    return content
        .replace(SPOILER, "▒▒▒▒")
        .replace(BOLD, "$1")
        .name(USER, "@", find = user)
        .name(ROLE, "@", find = role)
        .name(CHANNEL, "#", find = channel)
        .name(EMOJI, ":", ":", emoji)
        .trim()
        .let { if (it.length > 300) it.take(299) + "…" else it }
}
