package chat.stoat.api.unreads

import chat.stoat.api.StoatAPI
import chat.stoat.api.internals.MessageFlag
import chat.stoat.api.internals.has
import chat.stoat.api.settings.SyncedSettings
import chat.stoat.api.settings.isMuted
import chat.stoat.core.model.schemas.Channel
import chat.stoat.core.model.schemas.ChannelType
import chat.stoat.core.model.schemas.Message
import chat.stoat.core.model.schemas.NotificationSettings
import kotlin.time.Clock

/** For apps that show notifications themselves. With push, the server decides. */
fun shouldNotify(message: Message): Boolean {
    val selfId = StoatAPI.selfId ?: return false
    val channel = StoatAPI.channelCache[message.channel ?: return false] ?: return false
    val self = StoatAPI.userCache[selfId]
    return shouldNotify(
        message = message,
        channel = channel,
        selfId = selfId,
        selfRoles = channel.server?.let { StoatAPI.members.getMember(it, selfId) }?.roles,
        presence = self?.status?.presence,
        authorIsBlocked = StoatAPI.userCache[message.author]?.relationship == "Blocked",
        settings = SyncedSettings.notifications,
        now = Clock.System.now().toEpochMilliseconds(),
    )
}

/** The same rules as in the web app. */
internal fun shouldNotify(
    message: Message,
    channel: Channel,
    selfId: String,
    selfRoles: Collection<String>?,
    presence: String?,
    authorIsBlocked: Boolean,
    settings: NotificationSettings,
    now: Long,
): Boolean {
    val channelId = channel.id ?: return false
    if (message.author == null || message.author == selfId || message.system != null) return false
    if (authorIsBlocked || message.flags has MessageFlag.SuppressNotifications) return false
    if (channel.channelType == ChannelType.SavedMessages || presence == "Busy") return false
    if (settings.isMuted(channelId, channel.server, now)) return false

    val isMentioned = doesMessageMentionUser(message, selfId, selfRoles, selfIsOnline = true, authorIsBlocked = false)
    if (presence == "Focus" && !isMentioned) return false

    val isConversation = channel.channelType == ChannelType.DirectMessage || channel.channelType == ChannelType.Group
    return when (settings.channel[channelId] ?: channel.server?.let { settings.server[it] }) {
        "all" -> true
        "mention" -> isMentioned
        "none" -> false
        else -> isConversation || isMentioned
    }
}
