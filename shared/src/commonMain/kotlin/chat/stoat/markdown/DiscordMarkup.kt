package chat.stoat.markdown

// Messages are written with Discord's rules, which aren't those of Markdown. This rewrites the blocks of a
// message into Markdown that looks the same. The web app does the same in `discord.ts`, and both are tested
// with the cases in `markup.json`.

internal enum class LineKind { Text, Code, Blank, Separator }

internal class MarkupLine(val text: String, val kind: LineKind)

private val LIST_ITEM = Regex("""^([-*]|\d{1,9}\.)[ \t]+(\S.*)$""")
private val LIST_SIGN = Regex("""^([-*]|\d{1,9}\.)[ \t]*$""")
private val LANGUAGE = Regex("""^([A-Za-z0-9_+\-.#]+)[ \t]*\n""")
private val SUBTEXT = Regex("""^-#[ \t]+(?=\S)""")
private val HEADING = Regex("""^#{1,3}[ \t]+\S""")
private val LOOKS_LIKE_HEADING = Regex("""^#+([ \t]|$)""")
private val LINE_OR_UNDERLINE = Regex("""^(=+|-+|([-*_])([ \t]*\2){2,})[ \t]*$""")
private val OTHER_LIST = Regex("""^\+([ \t]|$)""")
private val OTHER_NUMBER = Regex("""^(\d{1,9})\)(?=[ \t]|$)""")
private val DEFINITION = Regex("""^\[[^\]]*]:""")
private val NESTED = Regex("""^((([-*]|\d{1,9}\.)[ \t]+|>[ \t]*)){3}""")
private val TABLE_SIGNS = Regex("""^[ \t]*\|?[ \t]*:?-+:?[ \t]*(\|[ \t]*:?-+:?[ \t]*)*\|?[ \t]*$""")

/** How many quotes or lists can be within each other. Without an end, one message could stop the app. */
private const val DEEPEST = 5

private val HTML = Regex("""^<(?=[A-Za-z/!?])(?![A-Za-z][A-Za-z0-9+.\-]*:)""")

/** [body] without what would make it a block that Discord doesn't have. */
private fun plainBlock(body: String): String = when {
    SUBTEXT.containsMatchIn(body) -> {
        // The smallest heading, which Discord doesn't have, is drawn as small text
        val text = body.replace(SUBTEXT, "").trimEnd()
        "###### " + if (text.endsWith('#')) text.dropLast(1) + "\\#" else text
    }
    LOOKS_LIKE_HEADING.containsMatchIn(body) && !HEADING.containsMatchIn(body) -> "\\" + body
    LINE_OR_UNDERLINE.matches(body) || OTHER_LIST.containsMatchIn(body) || body.startsWith("~~~") ||
        NESTED.containsMatchIn(body) || DEFINITION.containsMatchIn(body) || HTML.containsMatchIn(body) -> "\\" + body
    else -> OTHER_NUMBER.replace(body, "$1\\\\)")
}

private class Fence(val start: Int, val end: Int, val language: String, val code: String)

private fun signsAt(text: String, start: Int): Int {
    var end = start
    while (end < text.length && text[end] == '`') end++
    return end - start
}

/** The first code block that starts in the line at [from]. It may start and end anywhere in a line. */
private fun fenceIn(text: String, from: Int): Fence? {
    val lineEnd = text.indexOf('\n', from).let { if (it < 0) text.length else it }
    var at = from
    while (at < lineEnd) {
        if (text[at] == '\\') {
            at += 2
            continue
        }
        val signs = signsAt(text, at)
        if (signs == 0) {
            at++
            continue
        }
        var close = at + signs
        while (close < text.length) {
            val closing = signsAt(text, close)
            if (if (signs < 3) closing == signs else closing >= signs) break
            close += maxOf(closing, 1)
        }
        if (close < text.length && signs >= 3) {
            var inside = text.substring(at + signs, close)
            val language = LANGUAGE.find(inside)
            if (language != null) inside = inside.substring(language.range.last + 1)
            val code = inside.dropWhile { it == '\n' }.trimEnd('\n', ' ', '\t')
            if (code.isNotBlank()) {
                return Fence(at, close + signsAt(text, close), language?.groupValues?.get(1).orEmpty(), code)
            }
        }
        // A piece of code in the line
        at = if (signs < 3 && close < text.length) close + signs else at + signs
    }
    return null
}

/** [line] with the signs of blocks that have no end as text. */
private fun withoutOpenFences(line: String): String = buildString {
    var at = 0
    while (at < line.length) {
        val signs = signsAt(line, at)
        when {
            line[at] == '\\' && at + 1 < line.length -> append(line, at, at + 2).also { at += 2 }
            signs == 0 -> append(line[at++])
            signs >= 3 -> append("\\`".repeat(signs)).also { at += signs }
            else -> {
                var close = at + signs
                while (close < line.length && signsAt(line, close) != signs) close += maxOf(signsAt(line, close), 1)
                val end = if (close < line.length) close + signs else at + signs
                append(line, at, end)
                at = end
            }
        }
    }
}

private fun isQuoted(line: String) = line.startsWith("> ") || line == ">"

private class Item(val writtenAt: Int, val textAt: Int)

/** The lines of [text] as Markdown. */
internal fun markupLines(text: String, depth: Int = 0): List<MarkupLine> {
    val lines = mutableListOf<MarkupLine>()
    val items = ArrayDeque<Item>()
    var isAfterQuote = false
    var isInTable = false

    fun add(line: String, kind: LineKind = LineKind.Text) {
        lines += MarkupLine(line, kind)
    }

    fun separate() {
        if (lines.isNotEmpty() && lines.last().kind != LineKind.Blank) add("", LineKind.Separator)
    }

    fun endBlocks() {
        if (isAfterQuote || items.isNotEmpty()) separate()
        isAfterQuote = false
        items.clear()
    }

    /** How far in something is that was written [indent] in. */
    fun depthAt(indent: Int) = items.lastOrNull { it.writtenAt < indent }?.textAt ?: 0

    /** Starts an item of a list, and returns what its line starts with. */
    fun startItem(indent: Int, sign: String): String {
        if (isAfterQuote) endBlocks()
        if (items.isEmpty() && lines.lastOrNull()?.kind == LineKind.Text) separate()
        while (items.isNotEmpty() && (items.last().writtenAt >= indent || items.size >= DEEPEST)) items.removeLast()
        val depth = items.lastOrNull()?.textAt ?: 0
        items += Item(indent, depth + sign.length + 1)
        return " ".repeat(depth) + sign + " "
    }

    fun addLine(line: String) {
        val body = line.trimStart(' ', '\t')
        if (body.isBlank()) return add("", LineKind.Blank)
        val indent = line.take(line.length - body.length).sumOf { if (it == '\t') 4 else 1 }
        val item = LIST_ITEM.find(body)?.takeUnless { LINE_OR_UNDERLINE.matches(body) }
        if (item != null) {
            val (sign, content) = item.destructured
            return add(startItem(indent, sign) + plainBlock(content))
        }
        val plain = if (body.startsWith(">")) "\\" + body else plainBlock(body)
        if (items.isNotEmpty() && indent > 0) return add(" ".repeat(depthAt(indent)) + plain)
        // Headings start anywhere. An empty line before them would only make a gap.
        if (plain.startsWith("#")) {
            items.clear()
            isAfterQuote = false
        } else {
            endBlocks()
        }
        // Further in, it would be code
        add((if (indent >= 4) "\u00A0".repeat(indent) else "") + plain)
    }

    fun addFence(fence: Fence, before: String) {
        val indent = before.takeWhile { it == ' ' || it == '\t' }.length
        val start = before.trim()
        var first = ""
        if (LIST_SIGN.matches(start)) {
            first = startItem(indent, start)
        } else {
            if (start.isNotEmpty()) addLine(before.trimEnd())
            if (start.isEmpty() && indent == 0) {
                items.clear()
                isAfterQuote = false
            }
        }
        val depth = if (items.isEmpty()) 0 else if (start.isEmpty()) depthAt(indent) else items.last().textAt
        val margin = " ".repeat(depth)
        var longest = 2
        var at = 0
        while (at < fence.code.length) {
            val signs = signsAt(fence.code, at)
            longest = maxOf(longest, signs)
            at += maxOf(signs, 1)
        }
        val signs = "`".repeat(longest + 1)
        add(first.ifEmpty { margin } + signs + fence.language, LineKind.Code)
        fence.code.split('\n').forEach { line ->
            add(margin + line.drop(line.take(indent).takeWhile { it == ' ' }.length), LineKind.Code)
        }
        add(margin + signs, LineKind.Code)
    }

    /** A table needs to stand on its own. */
    fun startOrEndTable(line: String, next: String) {
        val isRow = '|' in line
        if (isInTable && !isRow) {
            separate()
            isInTable = false
        } else if (!isInTable && isRow && items.isEmpty() && '|' in next && TABLE_SIGNS.matches(next)) {
            if (lines.lastOrNull()?.kind == LineKind.Text) separate()
            isInTable = true
        }
    }

    fun addQuote(inside: String) {
        items.clear()
        markupLines(inside, depth + 1).forEach { line ->
            add(if (line.text.isEmpty()) ">" else "> " + line.text, line.kind)
        }
        isAfterQuote = true
    }

    var at = 0
    while (at <= text.length) {
        val lineEnd = text.indexOf('\n', at).let { if (it < 0) text.length else it }
        val line = text.substring(at, lineEnd)
        val canQuote = depth < DEEPEST
        if (canQuote && line.startsWith(">>> ")) {
            addQuote(text.substring(at + 4))
            break
        }
        if (canQuote && line.startsWith("> ")) {
            val quoted = mutableListOf<String>()
            var next = at
            while (next <= text.length) {
                val end = text.indexOf('\n', next).let { if (it < 0) text.length else it }
                val other = text.substring(next, end)
                if (!isQuoted(other)) break
                quoted += other.drop(2)
                next = end + 1
            }
            addQuote(quoted.joinToString("\n"))
            at = next
            continue
        }
        val fence = fenceIn(text, at)
        if (fence == null) {
            // Without an end, it's text
            val next = if (lineEnd < text.length) text.substring(lineEnd + 1).substringBefore('\n') else ""
            startOrEndTable(line, next)
            addLine(withoutOpenFences(line))
            at = lineEnd + 1
            continue
        }
        addFence(fence, text.substring(at, fence.start))
        at = fence.end
        while (at < text.length && (text[at] == ' ' || text[at] == '\t')) at++
        if (at >= text.length) break
        if (text[at] == '\n') at++
    }
    return lines
}

private val BLOCK_SIGNS = Regex("""^(>[ ]?|([-*]|\d{1,9}\.)[ ]+|#{1,6}[ ]+|[ ]+)*""")

/** Where the signs of spoilers are in [line], but for those in code. */
private fun spoilerSigns(line: String): List<Int> = buildList {
    // A row of a table has empty cells
    if (line.startsWith("|") && !line.startsWith("||")) return@buildList
    var at = 0
    while (at < line.length - 1) {
        val signs = signsAt(line, at)
        when {
            line[at] == '\\' -> at += 2
            signs > 0 -> {
                var close = at + signs
                while (close < line.length && signsAt(line, close) != signs) close += maxOf(signsAt(line, close), 1)
                at = if (close < line.length) close + signs else at + signs
            }
            line.startsWith("||", at) -> add(at).also { at += 2 }
            else -> at++
        }
    }
}

/** Spoilers only work within a block, so one over several blocks becomes one in each of their lines. */
private fun splitSpoilers(lines: List<MarkupLine>): List<MarkupLine> {
    val result = lines.toMutableList()
    fun isPlain(line: MarkupLine) = line.kind == LineKind.Text && BLOCK_SIGNS.find(line.text)!!.value.isEmpty()
    fun signsIn(index: Int) = if (lines[index].kind == LineKind.Text) spoilerSigns(lines[index].text) else emptyList()

    var first = 0
    while (first < lines.size) {
        val opening = signsIn(first)
        if (opening.size % 2 == 0) {
            first++
            continue
        }
        val last = (first + 1..lines.lastIndex).firstOrNull { signsIn(it).size % 2 == 1 } ?: break
        val inside = first + 1..last
        val isOneBlock = inside.all { isPlain(lines[it]) }
        if (!isOneBlock && inside.none { lines[it].kind == LineKind.Code }) {
            for (index in first..last) {
                val line = lines[index]
                if (line.kind != LineKind.Text) continue
                val start = if (index == first) opening.last() + 2 else BLOCK_SIGNS.find(line.text)!!.value.length
                val end = if (index == last) signsIn(last).first() else line.text.trimEnd().length
                val hidden = line.text.substring(start, maxOf(start, end))
                val before = line.text.substring(0, if (index == first) opening.last() else start)
                val after = if (index == last) line.text.substring(end + 2) else ""
                val spoiler = if (hidden.isBlank()) "" else "||$hidden||"
                result[index] = MarkupLine(before + spoiler + after, line.kind)
            }
        }
        first = last + 1
    }
    return result
}

/** [content] as Markdown, in which each line of a text stays a line. */
fun messageMarkup(content: String): String {
    val lines = splitSpoilers(markupLines(content))
    return lines.withIndex().joinToString("\n") { (index, line) ->
        val isFollowed = lines.getOrNull(index + 1)?.kind == LineKind.Text
        if (line.kind == LineKind.Text && isFollowed) line.text + "  " else line.text
    }
}

/** [content] as Markdown, without the empty lines that only keep blocks apart. */
internal fun compactMarkup(content: String): String =
    splitSpoilers(markupLines(content)).filter { it.kind != LineKind.Separator }.joinToString("\n") { it.text }
