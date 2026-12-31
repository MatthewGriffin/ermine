package chat.stoat.api.unreads

import chat.stoat.api.internals.MessageFlag
import chat.stoat.core.model.schemas.Channel
import chat.stoat.core.model.schemas.ChannelType
import chat.stoat.core.model.schemas.Message
import chat.stoat.core.model.schemas.NotificationMute
import chat.stoat.core.model.schemas.NotificationSettings
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShouldNotifyTest {
    private val role = "01ARZ3NDEKTSV4RRFFQ69G5FAV"
    private val direct = Channel(id = "dm", channelType = ChannelType.DirectMessage)
    private val room = Channel(id = "room", server = "server", channelType = ChannelType.TextChannel)
    private val hello = Message(id = "1", author = "bob", content = "hello")
    private val mention = hello.copy(mentions = listOf("me"))

    private fun check(
        message: Message,
        channel: Channel,
        settings: NotificationSettings = NotificationSettings(),
        presence: String? = null,
        blocked: Boolean = false,
    ) = shouldNotify(message, channel, "me", listOf(role), presence, blocked, settings, now = 1000)

    @Test
    fun conversationsAlwaysAndServersOnlyForMentions() {
        assertTrue(check(hello, direct))
        assertTrue(check(hello, direct.copy(channelType = ChannelType.Group)))
        assertFalse(check(hello, room))
        assertTrue(check(mention, room))
        assertTrue(check(hello.copy(content = "<%$role>"), room))
        assertTrue(check(hello.copy(flags = MessageFlag.MentionsEveryone.value), room))
    }

    @Test
    fun neverForOwnBlockedOrSilentMessages() {
        assertFalse(check(hello.copy(author = "me"), direct))
        assertFalse(check(hello, direct, blocked = true))
        assertFalse(check(hello.copy(flags = MessageFlag.SuppressNotifications.value), direct))
        assertFalse(check(hello, direct.copy(channelType = ChannelType.SavedMessages)))
    }

    @Test
    fun followsWhatWasChosenForAChannelOrServer() {
        assertTrue(check(hello, room, NotificationSettings(server = mapOf("server" to "all"))))
        assertFalse(check(mention, room, NotificationSettings(server = mapOf("server" to "none"))))
        assertFalse(check(hello, room, NotificationSettings(mapOf("room" to "mention"), mapOf("server" to "all"))))
        assertFalse(check(hello, direct, NotificationSettings(channel = mapOf("dm" to "none"))))
    }

    @Test
    fun mutesFromBothAppsCountUntilTheyRunOut() {
        fun muted(until: Double?) = NotificationSettings(serverMutes = mapOf("server" to NotificationMute(until)))
        assertFalse(check(mention, room, muted(null)))
        assertFalse(check(mention, room, muted(1001.0)))
        assertTrue(check(mention, room, muted(999.0)))
        assertFalse(check(hello, direct, NotificationSettings(channelMutes = mapOf("dm" to NotificationMute()))))
        assertFalse(check(mention, room, NotificationSettings(channel = mapOf("room" to "muted"))))
    }

    @Test
    fun staysQuietWhenBusy() {
        assertFalse(check(mention, room, presence = "Busy"))
        assertFalse(check(hello, direct, presence = "Focus"))
        assertTrue(check(mention, room, presence = "Focus"))
    }
}
