package chat.stoat.api.custom

import chat.stoat.api.routes.custom.OwnCharacter
import chat.stoat.api.routes.custom.readOwnCharacters
import chat.stoat.api.routes.custom.speakerOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OwnCharactersTest {
    private val proot = OwnCharacter("Proot", before = "p:")
    private val loud = OwnCharacter("Loud Proot", before = "p:!")
    private val quoted = OwnCharacter("Quoted", before = "[", after = "]")
    private val all = listOf(proot, loud, quoted, OwnCharacter("Plain"))

    @Test
    fun knowsWhoSpeaks() {
        assertEquals(proot to "hello", all.speakerOf("P: hello"))
        assertEquals(loud to "hello", all.speakerOf("p:! hello"))
        assertEquals(quoted to "hi [there]", all.speakerOf("[hi [there]]"))
        listOf("hello", "p:", "p:  ", "[", "[]", "[hello", "").forEach { assertNull(all.speakerOf(it), it) }
    }

    @Test
    fun readsWhatTheBotWrote() {
        val face = "faces/" + "a1".repeat(16) + ".webp"
        val read = readOwnCharacters(
            """{"v":1,"characters":[{"name":"Proot","file":"$face","before":"p:"},{"name":"No face"},{"name":"Bad","file":"../x"}]}"""
        )
        assertEquals(listOf(OwnCharacter("Proot", face, "p:"), OwnCharacter("No face")), read)
    }
}
