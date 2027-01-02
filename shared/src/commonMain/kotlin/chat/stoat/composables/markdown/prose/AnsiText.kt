package chat.stoat.composables.markdown.prose

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle

private val CODES = Regex("\u001B\\[([0-9;]*)m")

// The colours Discord has for 30 to 37 and 40 to 47
private val TEXT = listOf(0xFF4F545C, 0xFFDC322F, 0xFF859900, 0xFFB58900, 0xFF268BD2, 0xFFD33682, 0xFF2AA198, 0xFFFFFFFF)
private val BEHIND = listOf(0xFF002B36, 0xFFCB4B16, 0xFF586E75, 0xFF657B83, 0xFF839496, 0xFF6C71C4, 0xFF93A1A1, 0xFFFDF6E3)

internal fun withoutAnsi(code: String) = code.replace(CODES, "")

/** [code] in the colours of its codes, as terminals show it. */
internal fun ansiText(code: String): AnnotatedString = buildAnnotatedString {
    var style = SpanStyle()
    var at = 0
    fun addUntil(end: Int) = withStyle(style) { append(code, at, end) }
    CODES.findAll(code).forEach { match ->
        addUntil(match.range.first)
        at = match.range.last + 1
        match.groupValues[1].split(';').forEach { number ->
            when (val value = if (number.isEmpty()) 0 else number.toIntOrNull()) {
                0 -> style = SpanStyle()
                1 -> style = style.copy(fontWeight = FontWeight.Bold)
                4 -> style = style.copy(textDecoration = TextDecoration.Underline)
                in 30..37 -> style = style.copy(color = Color(TEXT[value!! - 30]))
                in 40..47 -> style = style.copy(background = Color(BEHIND[value!! - 40]))
                else -> Unit
            }
        }
    }
    addUntil(code.length)
}
