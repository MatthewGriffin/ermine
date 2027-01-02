package chat.stoat.composables.chat

import chat.stoat.composables.markdown.prose.ansiText
import chat.stoat.composables.markdown.prose.withoutAnsi
import chat.stoat.composables.markdown.withoutFormatting
import chat.stoat.markdown.StoatMarkdownFlavour
import chat.stoat.markdown.markupLines
import chat.stoat.markdown.messageMarkup
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.parser.MarkdownParser
import org.junit.Assert.assertEquals
import org.junit.Test

class DiscordMarkupTest {
    /** The web app has the same cases. */
    @Test
    fun blocksBecomeMarkdown() {
        val cases = javaClass.getResource("/markup.json")!!.readText()
        val wrong = Json.parseToJsonElement(cases).jsonArray.mapNotNull { case ->
            fun value(name: String) = case.jsonObject.getValue(name).jsonPrimitive.content
            val result = markupLines(value("text")).joinToString("\n") { it.text }
            if (result == value("markdown")) null else "${value("name")}:\n$result\ninstead of\n${value("markdown")}"
        }
        assertEquals("", wrong.joinToString("\n\n"))
    }

    private fun tree(text: String): String {
        val content = messageMarkup(text)
        fun show(node: ASTNode): String = node.type.name + if (node.children.isEmpty()) "" else
            node.children.joinToString(" ", "(", ")", transform = ::show)
        return show(MarkdownParser(StoatMarkdownFlavour(content)).buildMarkdownTreeFromString(content))
    }

    @Test
    fun knowsWhatIsNoFormula() {
        assertEquals(false, "MATH" in tree("costs \$5 and \$10"))
        assertEquals(true, "BLOCK_MATH" in tree("\$\$x\$\$"))
    }

    @Test
    fun knowsSpoilersAndSmallText() {
        listOf("# ||x||", "**||x||**", "a ||b|| c", "- ||x||", "> ||x||").forEach { assertEquals(it, true, "SPOILER(" in tree(it)) }
        assertEquals(false, "SPOILER(" in tree("\\||x||"))
        assertEquals(true, "ATX_6" in tree("a\n-# b\nd"))
        assertEquals(false, "ATX" in tree("#### a"))
    }

    @Test
    fun picturesAreLinks() {
        assertEquals(false, "IMAGE" in tree("![a](https://a.b/c.png)"))
        assertEquals(true, "INLINE_LINK" in tree("![a](https://a.b/c.png)"))
    }

    @Test
    fun hidesAllOfALongSpoiler() {
        assertEquals("a ||b||\n\n||c|| d", messageMarkup("a ||b\n\nc|| d"))
        assertEquals("- ||a||\n- ||b||\n\n||c||", messageMarkup("- ||a\n- b\nc||").replace("  \n", "\n"))
        assertEquals("||a  \nb||", messageMarkup("||a\nb||"))
        assertEquals("if a || b\n\nc", messageMarkup("if a || b\n\nc"))
        assertEquals("▒▒▒▒\n\n▒▒▒▒ d", withoutFormatting("||a\n\nb|| d", hideSpoilers = true))
    }

    /** Whatever somebody sends, it can be read, and quickly. */
    @Test
    fun survivesAnything() {
        val parts = listOf(
            "`", "``", "```", "````", "\n", "\n\n", " ", "    ", "\t", "> ", ">", ">>> ", "- ", "* ", "1. ", "-# ", "# ",
            "#### ", "a", "b|c", "||", "__", "**", "~~", "~~~", "---", "|---|", "\\", "<b>", "[a]:", "[a](", ")", "\$\$", "+ ", "2) ",
        )
        val random = kotlin.random.Random(1)
        fun letters(text: String) = text.filter { it in "abc" }
        val messages = List(4000) { n -> List(random.nextInt(1, if (n % 100 == 0) 700 else 15)) { parts.random(random) }.joinToString("") } +
            listOf("> ", ">", "- ", "1. ", "__", "**", "||", "[", "`", "\$\$", "<").map { it.repeat(2000 / it.length) + "a" } +
            List(50) { " ".repeat(it) + "- a" }.joinToString("\n")
        messages.forEach { message ->
            val started = System.nanoTime()
            assertEquals(message, letters(message), letters(messageMarkup(message)))
            runCatching { tree(message) }.onFailure { throw AssertionError("can't read $message", it) }
            withoutFormatting(message)
            val took = (System.nanoTime() - started) / 1_000_000
            assertEquals("${message.take(60)}: $took ms", true, took < 3000)
        }
    }

    @Test
    fun coloursCode() {
        val code = "a \u001B[1;31mred\u001B[0m \u001B[4;44mblue\u001B[m end"
        assertEquals("a red blue end", withoutAnsi(code))
        val text = ansiText(code)
        assertEquals("a red blue end", text.text)
        assertEquals(listOf("red", "blue"), text.spanStyles.filter { it.item != androidx.compose.ui.text.SpanStyle() }
            .map { text.text.substring(it.start, it.end) })
    }
}
