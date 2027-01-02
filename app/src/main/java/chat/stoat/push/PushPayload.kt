package chat.stoat.push

import chat.stoat.api.StoatJson
import chat.stoat.api.instance.segmentsBelow
import chat.stoat.core.model.data.ActiveInstance
import chat.stoat.core.model.data.Instance
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

sealed interface PushPayload {
    data class Message(
        val channelId: String,
        val messageId: String,
        val authorId: String,
        /** The account's username. Servers send this even for people with a display name. */
        val authorName: String,
        val authorIcon: String,
        val body: String,
        val serverId: String? = null,
        /** What the sender goes by in this channel, when the server included it. */
        val displayName: String? = null,
    ) : PushPayload

    /** Friend requests, calls and server announcements. */
    data class Notice(val title: String?, val body: String) : PushPayload {
        /** The server sends nothing but this text, which is the same in all languages. */
        val isAboutFriends: Boolean
            get() = title == null &&
                    (body.endsWith(" sent you a friend request") || body.endsWith(" accepted your friend request"))
    }

    companion object {
        /** Null when the message is malformed or came from a server other than [instance]. */
        fun parse(content: String, instance: Instance = ActiveInstance.current): PushPayload? {
            val json = runCatching { StoatJson.parseToJsonElement(content) as JsonObject }.getOrNull()
                ?: return null
            fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

            val body = json.text("body") ?: return null
            val url = json.text("url") ?: return Notice(json.text("title"), body)
            val segments = segmentsBelow(url, instance.webApp) ?: return null
            if (segments.size != 3 || segments[0] != "channel") return null

            fun JsonObject.child(key: String) = this[key] as? JsonObject

            val author = json.text("author") ?: return null
            val message = json.child("message")
            return Message(
                channelId = segments[1],
                messageId = segments[2],
                // Newer servers leave the message object out to save space.
                authorId = message?.text("author") ?: author,
                authorName = author,
                authorIcon = json.text("icon").orEmpty(),
                body = body,
                serverId = json.child("channel")?.text("server"),
                displayName = message?.child("masquerade")?.text("name")
                    ?: message?.child("member")?.text("nickname")
                    ?: message?.child("user")?.text("display_name"),
            )
        }
    }
}
