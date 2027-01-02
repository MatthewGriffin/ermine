package chat.stoat.desktop

import chat.stoat.composables.markdown.withoutFormatting
import chat.stoat.api.StoatAPI
import chat.stoat.api.internals.ResourceLocations
import chat.stoat.api.routes.server.fetchMember
import chat.stoat.api.routes.user.addUserIfUnknown
import chat.stoat.api.unreads.shouldNotify
import chat.stoat.core.model.schemas.Channel
import chat.stoat.core.model.schemas.ChannelType
import chat.stoat.core.model.schemas.Message
import chat.stoat.core.model.schemas.User
import chat.stoat.c2dm.NotificationDeepLink
import chat.stoat.composables.chat.authorAvatarUrl
import chat.stoat.composables.chat.textWithNames
import chat.stoat.internals.StoatWebLink
import chat.stoat.persistence.KVStorage
import chat.stoat.platform.LOCAL_NOTIFICATIONS_KEY
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.notification_unreadable
import chat.stoat.shared.resources.notification_view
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

    /** Something about the app itself. */
    fun tell(title: String, body: String) {
        scope.launch { runCatching { notifier.show(title, body, getString(Res.string.notification_view)) { _opened.tryEmit(Unit) } } }
    }

    private suspend fun notify(message: Message) {
        val channel = StoatAPI.channelCache[message.channel ?: return] ?: return
        val channelId = channel.id ?: return
        if (kvStorage.getBoolean(LOCAL_NOTIFICATIONS_KEY) == false) return
        if (!shouldNotify(message)) return
        if (isAppInUse() && StoatAPI.unreads.isActiveChannel(channelId)) return

        val title = title(authorName(message, channel), channel)
        val body = text(message)
        val picture = if (notifier.showsPictures) picture(message) else null
        // Someone may have logged out while the names were fetched
        if (StoatAPI.selfId == null) return
        notifier.show(title, body, getString(Res.string.notification_view), picture) {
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

    private suspend fun picture(message: Message): NotificationPicture? = try {
        notificationPicture(authorAvatarUrl(message) ?: ResourceLocations.userAvatarUrl(StoatAPI.userCache[message.author]))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Logger.withTag("Notifications").w("Couldn't get a picture", e)
        null
    }

    private fun title(author: String, channel: Channel): String = when (channel.channelType) {
        ChannelType.DirectMessage -> author
        ChannelType.Group -> "$author (${channel.name})"
        else -> "$author (#${channel.name}, ${StoatAPI.serverCache[channel.server]?.name})"
    }

    private suspend fun text(message: Message): String {
        val content = readableText(message.content.orEmpty()) { textWithNames(message, it, unknown = "…") }
        return when {
            content.isNotBlank() -> content
            !message.attachments.isNullOrEmpty() -> getString(Res.string.reply_message_empty_has_attachments)
            else -> getString(Res.string.notification_unreadable)
        }
    }
}

/** Turns a message into short, plain text. */
internal fun readableText(content: String, withNames: (String) -> String): String =
    withNames(withoutFormatting(content, hideSpoilers = true))
        .trim()
        .let { if (it.length > 300) it.take(299) + "…" else it }
