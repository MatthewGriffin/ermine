package chat.stoat.composables.markdown

import chat.stoat.composables.markdown.prose.codeInFence
import chat.stoat.markdown.SPOILER_DELIMITER_TOKEN_TYPE
import chat.stoat.markdown.SPOILER_ELEMENT_TYPE
import chat.stoat.markdown.StoatMarkdownFlavour
import chat.stoat.markdown.compactMarkup
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.findChildOfType
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.parser.MarkdownParser

private val EMPHASIS = setOf(MarkdownElementTypes.EMPH, MarkdownElementTypes.STRONG, GFMElementTypes.STRIKETHROUGH)
private val ESCAPED = Regex("""\\([!-/:-@\[-`{-~])""")
private val QUOTE_SIGNS = Regex("[> ]*>[> ]*")

/** [text] as it reads, without the signs that format it. Code and the points of lists stay as they are. */
fun withoutFormatting(message: String, hideSpoilers: Boolean = false): String {
    val text = compactMarkup(message)
    val plain = StringBuilder()
    fun add(node: ASTNode, parent: ASTNode?) {
        fun addChildren(children: List<ASTNode> = node.children) = children.forEach { add(it, node) }
        when {
            node.type == MarkdownElementTypes.CODE_FENCE -> plain.append(codeInFence(text, node).second)
            node.type == MarkdownTokenTypes.ATX_HEADER || node.type == MarkdownTokenTypes.BLOCK_QUOTE -> Unit
            // On the later lines of a quote, they're no tokens of their own
            node.children.isEmpty() && (node.startOffset == 0 || text[node.startOffset - 1] == '\n') &&
                text.substring(node.startOffset, node.endOffset).matches(QUOTE_SIGNS) &&
                generateSequence(parent) { it.parent }.any { it.type == MarkdownElementTypes.BLOCK_QUOTE } -> Unit
            // Single ones are part of the text
            node.children.isEmpty() && parent?.type in EMPHASIS &&
                text.substring(node.startOffset, node.endOffset).all { it == '*' || it == '_' || it == '~' } -> Unit
            hideSpoilers && node.type == SPOILER_ELEMENT_TYPE -> plain.append("▒▒▒▒")
            node.type == SPOILER_DELIMITER_TOKEN_TYPE && parent?.type == SPOILER_ELEMENT_TYPE -> Unit
            node.type == MarkdownTokenTypes.BACKTICK && parent?.type == MarkdownElementTypes.CODE_SPAN -> Unit
            node.type == MarkdownElementTypes.INLINE_LINK -> {
                val label = node.findChildOfType(MarkdownElementTypes.LINK_TEXT)
                if (label != null) addChildren(label.children.drop(1).dropLast(1))
                (node.findChildOfType(MarkdownElementTypes.LINK_DESTINATION)
                    ?: node.findChildOfType(MarkdownElementTypes.AUTOLINK)?.children?.getOrNull(1))
                    ?.let { plain.append(" (").append(text, it.startOffset, it.endOffset).append(')') }
            }
            node.children.isEmpty() && parent?.type == MarkdownElementTypes.CODE_SPAN ->
                plain.append(text, node.startOffset, node.endOffset)
            node.children.isEmpty() -> plain.append(text.substring(node.startOffset, node.endOffset).replace(ESCAPED, "$1"))
            else -> addChildren()
        }
    }
    add(MarkdownParser(StoatMarkdownFlavour(text)).buildMarkdownTreeFromString(text), null)
    return plain.lines().joinToString("\n") { it.trimEnd() }.replace(Regex("(?m)^ (?=\\S)"), "").trim()
}
