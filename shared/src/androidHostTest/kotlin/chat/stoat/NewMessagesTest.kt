package chat.stoat

import chat.stoat.core.model.schemas.Message
import chat.stoat.screens.chat.views.channel.ChannelScreenItem
import chat.stoat.screens.chat.views.channel.NewMessages
import chat.stoat.screens.chat.views.channel.RecentChats
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class NewMessagesTest {
    private val items = androidx.compose.runtime.mutableStateListOf<ChannelScreenItem>()
    private val new = NewMessages(items) { "me" }

    private fun message(id: String, author: String = "them") =
        ChannelScreenItem.RegularMessage(Message(id = id, author = author), null)

    private fun show(vararg ids: String) {
        items.clear()
        items.addAll(ids.map { message(it) })
    }

    @Test
    fun `counts what came after the last read message`() {
        new.start("2")
        show("5", "4", "3", "2", "1")
        assertEquals(3, new.count)
        assertEquals("3", new.firstId)
    }

    @Test
    fun `works if the last read message was deleted`() {
        new.start("2")
        show("5", "4", "1")
        assertEquals("4", new.firstId)
    }

    @Test
    fun `leaves out your own`() {
        new.start("1")
        items.addAll(listOf(message("3"), message("2", "me"), message("1")))
        assertEquals(1, new.count)
        assertEquals("3", new.firstId)
    }

    @Test
    fun `has no start while older ones aren't loaded`() {
        new.start("1")
        show("5", "4")
        new.canLoadOlder = true
        assertNull(new.firstId)
        assertTrue(new.goesFurtherBack)
        show("5", "4", "1")
        assertEquals("4", new.firstId)
        assertFalse(new.goesFurtherBack)
    }

    @Test
    fun `nothing is new without a last read message`() {
        new.start(null)
        show("2", "1")
        assertEquals(0, new.count)
        assertNull(new.firstId)
    }

    @Test
    fun `starts again with what arrives while nobody looks`() {
        new.start(null)
        show("2", "1")
        new.arrivedUnseen()
        show("3", "2", "1")
        assertEquals("3", new.firstId)
        // More of them don't move the start
        new.arrivedUnseen()
        show("4", "3", "2", "1")
        assertEquals("3", new.firstId)
        // Unless the earlier ones were seen
        new.isBannerDone = true
        new.arrivedUnseen()
        show("5", "4", "3", "2", "1")
        assertEquals("5", new.firstId)
        assertFalse(new.isBannerDone)
    }

    @Test
    fun `what comes while someone looks is never new`() {
        new.start("2")
        show("2", "1")
        new.onLatestLoaded()
        show("3", "2", "1")
        assertEquals(0, new.count)
    }

    @Test
    fun `keeps only the latest chats and messages`() {
        val chats = RecentChats()
        for (chat in 1..RecentChats.CHATS + 1) {
            chats.keep("$chat", (100 downTo 1).map { message("$it") } + ChannelScreenItem.Loading)
        }
        assertNull(chats["1"])
        assertEquals(RecentChats.MESSAGES, chats["2"]?.size)
    }
}
