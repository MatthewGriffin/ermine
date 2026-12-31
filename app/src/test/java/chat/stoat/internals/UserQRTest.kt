package chat.stoat.internals

import chat.stoat.api.internals.UserQR
import chat.stoat.core.model.schemas.User
import org.junit.Assert.assertEquals
import org.junit.Test

class UserQRTest {
    @Test
    fun readsItsOwnCodes() {
        // Names of every length, so that the code ends in none, one and two equals signs
        for (name in listOf("a", "ab", "abc", "abcd", "ünï ☺", "~~~???>>>")) {
            val user = User(id = "01MB5EBG0JSQTYMMS4JRPM601B", username = "alice", discriminator = "0540", displayName = name)
            val read = UserQR.fromUri(UserQR.contents(user))
            assertEquals(name, read?.displayName)
            assertEquals(name, read?.shownName)
            assertEquals(user.id, read?.id)
        }
    }

    @Test
    fun missingNamesAndPicturesAreNotShownAsIds() {
        val read = UserQR.fromUri(UserQR.contents(User(id = "1", username = "alice", discriminator = "0540")))
        assertEquals("alice", read?.shownName)
        assertEquals(null, read?.avatarId)
    }
}
