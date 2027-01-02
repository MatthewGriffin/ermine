package chat.stoat.composables.chat

import chat.stoat.composables.markdown.withoutFormatting
import org.junit.Assert.assertEquals
import org.junit.Test

class PlainTextTest {
    private fun check(expected: String, text: String) = assertEquals(expected, withoutFormatting(text))

    @Test
    fun leavesOutOnlyWhatFormats() {
        check("Hey @bob, look at this now", "Hey @bob, **look** at *this* ~~now~~")
        check("Title\nbold and both", "# Title\n**bold** and ***both***")
        check("run a_b * 2 * c", "run `a_b * 2` * c")
        check("3 * 4 * 5, snake_case_name, ~5", "3 * 4 * 5, snake_case_name, ~5")
        check("the site (https://a.b/c_d_e) https://x.y/a_b_c", "[the **site**](https://a.b/c_d_e) https://x.y/a_b_c")
        check("- one\n- two", "- one\n- **two**")
    }

    @Test
    fun keepsCodeAndQuotes() {
        check("before\n\nval a = b * c * d\n  next\n\nafter", "before\n\n```kotlin\nval a = b * c * d\n  next\n```\n\nafter")
        check("Forwarded from alice\n\nhello\ncode\nend", "> Forwarded from **alice**\n>\n> hello\n> ```\n> code\n> ```\n> end")
        check("def a():\n    return 1", "```python\ndef a():\n    return 1\n```")
        check("is a > b?", "> is **a > b**?")
    }

    @Test
    fun knowsDiscordsSigns() {
        check("under and hidden and small\nsmall", "__under__ and ||hidden|| and small\n-# small")
        check("all\nof it", ">>> all\nof it")
        check(">:( #### no heading", ">:( #### no heading")
        check("*not slanted*", "\\*not slanted\\*")
    }
}
