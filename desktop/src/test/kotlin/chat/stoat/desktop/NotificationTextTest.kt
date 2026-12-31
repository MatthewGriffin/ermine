package chat.stoat.desktop

import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationTextTest {
    private val id = "01ARZ3NDEKTSV4RRFFQ69G5FAV"
    private fun read(text: String) = readableText(text, { "Bob" }, { "Admins" }, { "general" }, { "wave" })

    @Test
    fun `names take the place of ids`() {
        assertEquals("@Bob @Admins #general :wave:", read("<@$id> <%$id> <#$id> :$id:"))
        assertEquals("@…", readableText("<@$id>", { null }, { null }, { null }, { null }))
    }

    @Test
    fun `spoilers stay hidden and long texts end`() {
        assertEquals("the end: ▒▒▒▒", read("the **end**: !!he wakes up!!"))
        assertEquals(300, read("a".repeat(5000)).length)
    }

    @Test
    fun `messages can't add links or pictures`() {
        assertEquals("&lt;a href=\"x\"&gt;&amp;amp;", escapeMarkup("<a href=\"x\">&amp;"))
    }
}
