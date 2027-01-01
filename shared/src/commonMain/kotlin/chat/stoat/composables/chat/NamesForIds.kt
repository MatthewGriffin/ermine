package chat.stoat.composables.chat

import chat.stoat.api.StoatAPI
import chat.stoat.core.model.schemas.Message
import chat.stoat.core.model.schemas.User

private const val ID = "([0-9A-HJKMNP-TV-Z]{26})"
private val USER = Regex("<@$ID>")
private val ROLE = Regex("<%$ID>")
private val CHANNEL = Regex("<#$ID>")
private val EMOJI = Regex(":$ID:")

/** Messages refer to people and other things by ID. IDs without a name stay as they are, unless there's an [unknown]. */
fun namesForIds(
    content: String,
    user: (String) -> String?,
    role: (String) -> String?,
    channel: (String) -> String?,
    emoji: (String) -> String?,
    unknown: String? = null,
): String {
    fun String.name(pattern: Regex, sign: String, end: String = "", find: (String) -> String?) =
        replace(pattern) { match -> (find(match.groupValues[1]) ?: unknown)?.let { "$sign$it$end" } ?: match.value }

    return content
        .name(USER, "@", find = user)
        .name(ROLE, "@", find = role)
        .name(CHANNEL, "#", find = channel)
        .name(EMOJI, ":", ":", emoji)
}

/** The text of a [message] as people see it, with [content] in place of its own if given. */
fun textWithNames(message: Message, content: String = message.content.orEmpty(), unknown: String? = null, keepEmoji: Boolean = false): String {
    val server = StoatAPI.channelCache[message.channel]?.server
    return namesForIds(
        content,
        user = { id ->
            server?.let { StoatAPI.members.getMember(it, id) }?.nickname
                ?: StoatAPI.userCache[id]?.let { User.resolveDefaultName(it) }
        },
        role = { id -> StoatAPI.serverCache[server]?.roles?.get(id)?.name },
        channel = { id -> StoatAPI.channelCache[id]?.name },
        emoji = { id -> if (keepEmoji) id else StoatAPI.emojiCache[id]?.name },
        unknown = unknown,
    )
}
