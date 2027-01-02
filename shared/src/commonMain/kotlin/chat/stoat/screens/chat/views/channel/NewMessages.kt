package chat.stoat.screens.chat.views.channel

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chat.stoat.api.StoatAPI

/** Which of a chat's messages came after the last one that was read. [items] go from new to old. */
class NewMessages(
    private val items: List<ChannelScreenItem>,
    private val selfId: () -> String? = { StoatAPI.selfId },
) {
    /** The last message that was read before, or null if nothing is new. */
    var readUpTo by mutableStateOf<String?>(null)
        private set

    /** Whether the server has messages from before [items]. */
    var canLoadOlder by mutableStateOf(false)

    /** Set once someone saw where the new messages start, or doesn't care. */
    var isBannerDone by mutableStateOf(false)

    private val newIds by derivedStateOf {
        val read = readUpTo ?: return@derivedStateOf emptyList()
        items.mapNotNull { item ->
            val message = when (item) {
                is ChannelScreenItem.RegularMessage -> item.message
                is ChannelScreenItem.SystemMessage -> item.message
                else -> null
            }
            message?.id?.takeIf { it > read && message.author != selfId() }
        }
    }

    /** Whether there are more new messages than those in [items]. */
    val goesFurtherBack by derivedStateOf {
        val read = readUpTo ?: return@derivedStateOf false
        canLoadOlder && items.none { item -> item.messageIdOrNull()?.let { it <= read } == true }
    }

    val count by derivedStateOf { newIds.size }

    /** The first new message, unless it isn't loaded yet. */
    val firstId by derivedStateOf { if (goesFurtherBack) null else newIds.minOrNull() }

    fun start(readUpTo: String?) {
        this.readUpTo = readUpTo
        canLoadOlder = false
        isBannerDone = false
    }

    fun clear() = start(null)

    /** If nothing was new by now, what comes next is seen as it arrives. */
    fun onLatestLoaded() {
        if (count == 0) clear()
    }

    /** A message is about to join [items] while nobody is looking. */
    fun arrivedUnseen() {
        // Those from last time that were seen are old now
        if (readUpTo != null && !isBannerDone && count > 0) return
        readUpTo = items.mapNotNull { it.messageIdOrNull() }.maxOrNull() ?: return
        isBannerDone = false
    }
}

/** Keeps the latest messages of a few chats. They're fetched again anyway, so it doesn't matter if they're outdated. */
internal class RecentChats {
    private val chats = LinkedHashMap<String, List<ChannelScreenItem>>()

    operator fun get(channelId: String): List<ChannelScreenItem>? = chats[channelId]

    fun keep(channelId: String, items: List<ChannelScreenItem>) {
        chats.remove(channelId)
        val messages = items
            .filter { it is ChannelScreenItem.RegularMessage || it is ChannelScreenItem.SystemMessage }
            .take(MESSAGES)
        if (messages.isEmpty()) return
        chats[channelId] = messages
        while (chats.size > CHATS) chats.remove(chats.keys.first())
    }

    companion object {
        const val CHATS = 20
        const val MESSAGES = 50
    }
}
