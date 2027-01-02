package chat.stoat.markdown

import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.intellij.markdown.parser.sequentialparsers.RangesListBuilder
import org.intellij.markdown.parser.sequentialparsers.SequentialParser
import org.intellij.markdown.parser.sequentialparsers.TokensCache

/** Formulas between `$$`. A single `$` is money, as in the web app and on Discord. */
class MathSequentialParser : SequentialParser {
    override fun parse(tokens: TokensCache, rangesToGlue: List<IntRange>): SequentialParser.ParsingResult {
        val result = SequentialParser.ParsingResultBuilder()
        val rest = RangesListBuilder()
        var iterator: TokensCache.Iterator = tokens.RangesListIterator(rangesToGlue)
        while (iterator.type != null) {
            val end = if (isSign(iterator)) endFrom(iterator.advance()) else null
            if (end != null) {
                result.withNode(SequentialParser.Node(iterator.index..end.index + 1, GFMElementTypes.BLOCK_MATH))
                iterator = end.advance()
            } else {
                rest.put(iterator.index)
                iterator = iterator.advance()
            }
        }
        return result.withFurtherProcessing(rest.get())
    }

    private fun isSign(iterator: TokensCache.Iterator) = iterator.type == GFMTokenTypes.DOLLAR && iterator.length == 2

    private fun endFrom(start: TokensCache.Iterator): TokensCache.Iterator? =
        generateSequence(start) { it.advance() }.takeWhile { it.type != null }.firstOrNull(::isSign)
}
