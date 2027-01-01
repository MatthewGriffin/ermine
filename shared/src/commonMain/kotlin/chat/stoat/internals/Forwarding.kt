package chat.stoat.internals

import chat.stoat.api.StoatAPI
import chat.stoat.api.StoatHttp
import chat.stoat.api.StoatJson
import chat.stoat.api.internals.PermissionBit
import chat.stoat.api.internals.Roles
import chat.stoat.api.internals.has
import chat.stoat.api.internals.originalUrl
import chat.stoat.api.routes.channel.ackChannel
import chat.stoat.api.routes.channel.sendMessage
import chat.stoat.api.routes.microservices.autumn.copyUpload
import chat.stoat.api.routes.microservices.autumn.discardUpload
import chat.stoat.composables.chat.textWithNames
import chat.stoat.composables.generic.uploadAttachment
import chat.stoat.core.model.schemas.AutumnResource
import chat.stoat.core.model.schemas.Channel
import chat.stoat.core.model.schemas.ChannelType
import chat.stoat.core.model.schemas.Message
import chat.stoat.core.model.schemas.User
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.cacheDir
import io.github.vinceglb.filekit.createDirectories
import io.github.vinceglb.filekit.delete
import io.github.vinceglb.filekit.div
import io.github.vinceglb.filekit.parent
import io.github.vinceglb.filekit.sink
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlinx.io.buffered
import kotlin.uuid.Uuid

/** What servers take in one message, unless they're set up differently. */
private const val MESSAGE_LENGTH = 2000

private val EVERYONE = Regex("@(?=everyone|online)")

/**
 * The messages that pass on [text], as a quote under the [heading]. More than one if it doesn't fit.
 * Nobody gets notified about what they were already told elsewhere.
 */
internal fun forwardedText(heading: String, text: String, comment: String, limit: Int = MESSAGE_LENGTH): List<String> {
    val lines = text.trim().replace(EVERYONE, "@\u200b").takeIf { it.isNotEmpty() }?.lines().orEmpty()
        .flatMap { it.ifEmpty { " " }.chunked(limit / 2) }
    val messages = mutableListOf<String>()
    var current = if (comment.isBlank()) "> $heading" else comment.trim() + "\n\n> $heading"
    if (current.length > limit) {
        messages += comment.trim()
        current = "> $heading"
    }
    for (line in lines) {
        // An empty line in between, or both become one
        val next = if (current.endsWith(heading)) "$current\n>\n> $line" else "$current\n> $line"
        if (next.length > limit) {
            messages += current
            current = "> $line"
        } else {
            current = next
        }
    }
    return messages + current
}

/** The chats the user can write in, with the latest first. */
internal fun chatsToForwardTo(): List<Channel> {
    val self = StoatAPI.userCache[StoatAPI.selfId]
    return StoatAPI.channelCache.values.filter { channel ->
        when (channel.channelType) {
            ChannelType.SavedMessages, ChannelType.Group -> true
            ChannelType.DirectMessage -> channel.active == true
            else -> {
                val member = channel.server?.let { server -> self?.id?.let { StoatAPI.members.getMember(server, it) } }
                val permissions = Roles.permissionFor(channel, self, member)
                permissions has PermissionBit.ViewChannel && permissions has PermissionBit.SendMessage
            }
        }
    }.sortedByDescending { it.lastMessageID.orEmpty() }
}

internal fun forwardedAuthor(message: Message): String? {
    (message.masquerade?.name ?: message.webhook?.name)?.let { return it }
    val author = message.author ?: return null
    return StoatAPI.channelCache[message.channel]?.server?.let { StoatAPI.members.getMember(it, author) }?.nickname
        ?: StoatAPI.userCache[author]?.let { User.resolveDefaultName(it) }
}

/** Sends [message] to the chat [channelId] too. */
internal suspend fun forwardMessage(message: Message, channelId: String, heading: String, comment: String) {
    val files = mutableListOf<String>()
    val texts = forwardedText(heading, textWithNames(message, keepEmoji = true), comment)
    try {
        message.attachments.orEmpty().forEach { files += useAgain(it) }
        val chat = StoatAPI.channelCache[channelId]
        val wasUnread = chat?.lastMessageID?.let { StoatAPI.unreads.hasUnread(channelId, it, chat.server) } ?: false
        var sent = ""
        texts.forEachIndexed { index, text ->
            sent = sendMessage(channelId, text, attachments = files.takeIf { index == texts.lastIndex && it.isNotEmpty() }?.toList())
        }
        // Or it would count as unread because of the user's own message
        // By its own ID, as this device's clock can be behind
        if (!wasUnread) runCatching {
            ackChannel(channelId, checkNotNull(StoatJson.decodeFromString(Message.serializer(), sent).id))
        }
    } catch (e: Throwable) {
        // Used ones stay, the server sees to that
        withContext(NonCancellable) { files.forEach { discardUpload(it, "attachments") } }
        throw e
    }
}

private suspend fun useAgain(file: AutumnResource): String {
    file.id?.let { copyUpload(it) }?.let { return it }

    // Only our own file server can do that. Others need the file once more.
    val name = file.filename ?: "file"
    val copy = FileKit.cacheDir / "attachments" / Uuid.random().toString() / name
    try {
        withContext(Dispatchers.IO) {
            copy.parent()?.createDirectories()
            StoatHttp.prepareGet(file.originalUrl()) {
                timeout { requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS }
            }.execute { response ->
                if (!response.status.isSuccess()) throw IOException("HTTP ${response.status.value}")
                val body = response.bodyAsChannel()
                val part = ByteArray(64 * 1024)
                copy.sink().buffered().use { sink ->
                    while (true) {
                        val count = body.readAvailable(part)
                        if (count < 0) break
                        sink.write(part, 0, count)
                    }
                }
            }
        }
        return uploadAttachment(copy, name, file.contentType ?: "application/octet-stream") { _, _ -> }
    } finally {
        withContext(NonCancellable) { runCatching { copy.delete() } }
    }
}
