package chat.stoat.api.internals

import chat.stoat.api.StoatJson
import chat.stoat.api.realtime.frames.receivable.UserRelationshipFrame
import chat.stoat.core.model.schemas.User
import kotlin.test.Test
import kotlin.test.assertEquals

class FriendRequestsTest {
    private val asked = User(id = "A", username = "ann", relationship = "Incoming", online = false)

    @Test
    fun acceptingMakesAFriend() {
        // What Stoat 0.16 sends
        val frame = StoatJson.decodeFromString(
            UserRelationshipFrame.serializer(),
            """{"type":"UserRelationship","id":"ME","user":{"_id":"A","username":"ann","discriminator":"0001","relationship":"Friend","online":true}}""",
        )
        val now = frame.user.afterRelationshipChange(asked, frame.status)
        assertEquals("Friend", now.relationship)
        assertEquals(true, now.online)
    }

    @Test
    fun oldServersSendTheStatusApart() {
        assertEquals("Blocked", User(id = "A").afterRelationshipChange(asked, "Blocked").relationship)
        assertEquals("None", User(id = "A").afterRelationshipChange(asked, null).relationship)
    }

    @Test
    fun changesWhileDisconnectedCount() {
        val known = mapOf(
            "A" to asked,
            "B" to User(id = "B", relationship = "Friend", online = true),
            "C" to User(id = "C", relationship = "Friend"),
            "D" to User(id = "D", relationship = "None"),
            "ME" to User(id = "ME", relationship = "User"),
        )
        val ended = endedRelationships(known, setOf("C", "ME"))
        assertEquals(setOf("A", "B"), ended.keys)
        assertEquals(listOf("None", "None"), ended.values.map { it.relationship })
        assertEquals(false, ended.getValue("B").online)
    }
}
