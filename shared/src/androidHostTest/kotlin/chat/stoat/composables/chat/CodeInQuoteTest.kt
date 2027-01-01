package chat.stoat.composables.chat

import chat.stoat.composables.markdown.prose.codeInQuote
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.parser.MarkdownParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CodeInQuoteTest {
    private fun code(text: String): Pair<String?, String>? {
        fun find(node: ASTNode): ASTNode? =
            if (node.type == MarkdownElementTypes.CODE_FENCE) node else node.children.firstNotNullOfOrNull(::find)
        return codeInQuote(text, find(MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(text))!!)
    }

    @Test
    fun leavesOutTheSignsOfTheQuote() {
        assertEquals("kotlin" to "val a = 1\n  b > 2", code("> hi\n> ```kotlin\n> val a = 1\n>   b > 2\n> ```"))
        assertEquals(null to "one", code("> ```\n> one\n> ```\n> after"))
        assertNull(code("```\n> one\n```"))
    }
}
