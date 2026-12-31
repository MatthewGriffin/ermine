package chat.stoat.composables.voice

import chat.stoat.api.routes.custom.ServerSound
import org.junit.Assert.assertEquals
import org.junit.Test

class SoundboardTest {
    private val sounds = listOf(
        ServerSound("Airhorn", "a", 1, "Memes"),
        ServerSound("beep", "b", 1),
        ServerSound("horn", "c", 1, "games"),
    )

    private fun found(wanted: String) =
        findSounds(sounds, wanted).map { (pack, inPack) -> pack to inPack.map { it.name } }

    @Test
    fun `sounds are in groups, with the ones without a group first`() {
        assertEquals(listOf(null to listOf("beep"), "Memes" to listOf("Airhorn"), "games" to listOf("horn")), found(""))
    }

    @Test
    fun `searching looks at names and groups, whatever their capitals`() {
        assertEquals(listOf("Memes" to listOf("Airhorn"), "games" to listOf("horn")), found("HORN"))
        assertEquals(listOf("Memes" to listOf("Airhorn")), found("memes"))
        assertEquals(emptyList<Any>(), found("zzz"))
    }
}
