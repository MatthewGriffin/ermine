package chat.stoat.desktop

import chat.stoat.composables.chat.namesForIds
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationTextTest {
    private val id = "01ARZ3NDEKTSV4RRFFQ69G5FAV"
    private fun names(text: String) = namesForIds(text, { "Bob" }, { "Admins" }, { "general" }, { "wave" })
    private fun noNames(text: String, unknown: String?) = namesForIds(text, { null }, { null }, { null }, { null }, unknown)
    private fun read(text: String) = readableText(text, ::names)

    @Test
    fun `names take the place of ids`() {
        assertEquals("@Bob @Admins #general :wave:", read("<@$id> <%$id> <#$id> :$id:"))
        assertEquals("@…", noNames("<@$id>", "…"))
        assertEquals("<@$id>", noNames("<@$id>", null))
    }

    @Test
    fun `spoilers stay hidden and long texts end`() {
        assertEquals("the end: ▒▒▒▒", read("the **end**: ||he wakes up||"))
        assertEquals(300, read("a".repeat(5000)).length)
    }

    @Test
    fun `messages can't add links or pictures`() {
        assertEquals("&lt;a href=\"x\"&gt;&amp;amp;", escapeMarkup("<a href=\"x\">&amp;"))
    }
}
