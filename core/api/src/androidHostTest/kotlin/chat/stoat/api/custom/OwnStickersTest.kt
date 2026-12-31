package chat.stoat.api.custom

import chat.stoat.api.routes.custom.readOwnSounds
import chat.stoat.api.routes.custom.readOwnStickers
import kotlin.test.Test
import kotlin.test.assertEquals

class OwnStickersTest {
    private fun list(vararg files: String) = files.joinToString(",", "{\"stickers\":[", "]}") {
        """{"name":"wave","file":"$it","width":320,"height":320,"pack":"cats"}"""
    }

    @Test
    fun readsTheListAndMarksItAsTheirOwn() {
        val file = "own/${"0a".repeat(16)}.webp"
        val read = readOwnStickers(list(file, file))
        assertEquals(1, read.size)
        assertEquals(file, read[0].file)
        assertEquals("cats", read[0].pack)
        assertEquals(true, read[0].own)
    }

    @Test
    fun ignoresAddressesThatAreNotOwnStickers() {
        assertEquals(emptyList(), readOwnStickers(list("../../x.webp", "stickers/1f3a.webp", "own/short.webp")))
    }

    @Test
    fun `own sounds are read, but only from where the bot puts them`() {
        val file = "own/${"0a".repeat(16)}.wav"
        fun list(vararg files: String) =
            files.joinToString(",", """{"sounds":[""", "]}") { """{"name":"horn","file":"$it","ms":900,"pack":"memes"}""" }
        val read = readOwnSounds(list(file, file)).single()
        assertEquals(listOf(file, "memes", true), listOf(read.file, read.pack, read.own))
        assertEquals(emptyList(), readOwnSounds(list("../../x.wav", "sounds/1f3a.wav", file.replace("wav", "webp"))))
    }
}
