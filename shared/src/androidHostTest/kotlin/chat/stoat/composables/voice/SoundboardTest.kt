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
        findSounds(sounds, wanted).flatMap { it.second }.map { (pack, inPack) -> pack to inPack.map { it.name } }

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

    @Test
    fun `their own sounds come first, apart from everyone's with the same group`() {
        val parts = findSounds(sounds + ServerSound("mine", "d", 1, "Memes", own = true), "")
        assertEquals(listOf(true, false), parts.map { it.first })
        assertEquals(listOf("Memes" to listOf("mine")), parts[0].second.map { (pack, all) -> pack to all.map { it.name } })
        assertEquals(listOf(null, "Memes", "games"), parts[1].second.map { it.first })
    }
}
