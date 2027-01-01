package chat.stoat.internals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForwardingTest {
    @Test
    fun quotesEveryLineUnderTheComment() {
        assertEquals(
            listOf("look\n\n> From **bob**\n>\n> one\n>  \n> two"),
            forwardedText("From **bob**", "one\n\ntwo\n", " look "),
        )
        assertEquals(listOf("> From **bob**"), forwardedText("From **bob**", "", ""))
    }

    @Test
    fun splitsWhatIsTooLongWithoutLosingAnything() {
        val text = (1..400).joinToString("\n") { "line $it" } + "\n" + "x".repeat(5000)
        val messages = forwardedText("From **bob**", text, "c".repeat(1995))
        assertTrue(messages.all { it.length <= 2000 })
        val quoted = messages.drop(1).joinToString("\n").lines().map { it.removePrefix(">").removePrefix(" ") }.drop(2)
        assertEquals(text.replace("\n", ""), quoted.joinToString(""))
    }

    @Test
    fun notifiesNobody() {
        assertFalse(forwardedText("From **bob**", "hey @everyone and @online", "").single().contains(Regex("@(everyone|online)")))
    }
}
