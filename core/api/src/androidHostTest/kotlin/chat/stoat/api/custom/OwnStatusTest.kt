package chat.stoat.api.custom

import chat.stoat.core.model.schemas.Status
import chat.stoat.core.model.schemas.User
import kotlin.test.Test
import kotlin.test.assertEquals

class OwnStatusTest {
    private val me = User(id = "me", username = "me", online = true, status = Status("hello", "Busy"))

    @Test
    fun `an answer from before the connection doesn't turn you offline`() {
        val late = me.copy(online = false)
        assertEquals(true, late.selfAfterFetch(me).online)
        assertEquals(false, late.selfAfterFetch(null).online)
        assertEquals(false, late.selfAfterFetch(me.copy(id = "someone else")).online)
    }

    @Test
    fun `a status picked on another device is followed, also out of invisible`() {
        fun User.after(presence: String): User {
            val update = User(status = Status(presence = presence))
            return mergeWithPartial(update).selfAfterUpdate(update)
        }
        assertEquals(false, me.after("Invisible").online)
        assertEquals(true, me.after("Invisible").after("Idle").online)
        assertEquals(true, me.selfAfterUpdate(User(displayName = "x")).online)
    }

    @Test
    fun `cleared parts of the status go away`() {
        assertEquals(Status(null, "Busy"), me.cleared(listOf("StatusText")).status)
        assertEquals(Status("hello", null), me.cleared(listOf("StatusPresence")).status)
    }
}
