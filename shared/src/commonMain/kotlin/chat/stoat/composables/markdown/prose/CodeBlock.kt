package chat.stoat.composables.markdown.prose

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import chat.stoat.core.designsystem.icons.StoatIcons
import chat.stoat.core.designsystem.icons.painter
import chat.stoat.core.designsystem.theme.LocalThemeIsDark
import chat.stoat.platform.plainTextClipEntry
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.copied
import chat.stoat.shared.resources.copy_code
import com.mikepenz.markdown.compose.LocalMarkdownColors
import com.mikepenz.markdown.compose.LocalMarkdownDimens
import com.mikepenz.markdown.compose.LocalMarkdownPadding
import com.mikepenz.markdown.compose.elements.MarkdownCodeBackground
import com.mikepenz.markdown.compose.elements.MarkdownHighlightedCode
import com.mikepenz.markdown.model.MarkdownColors
import com.mikepenz.markdown.model.MarkdownPadding
import dev.snipme.highlights.Highlights
import dev.snipme.highlights.model.SyntaxThemes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Short names, which the highlighter doesn't know. */
private val LANGUAGES = mapOf(
    "py" to "python", "js" to "javascript", "jsx" to "javascript", "ts" to "typescript", "tsx" to "typescript",
    "sh" to "shell", "bash" to "shell", "zsh" to "shell", "kt" to "kotlin", "kts" to "kotlin", "rs" to "rust",
    "rb" to "ruby", "cs" to "csharp", "c#" to "csharp", "c++" to "cpp", "h" to "c", "hpp" to "cpp", "golang" to "go",
    "pl" to "perl", "coffee" to "coffeescript",
)

/** A block of code, with its language and a button to copy it above. */
@Composable
internal fun CodeBlock(language: String?, code: String, style: TextStyle) {
    if (code.isBlank()) return
    // One for each block: it remembers the code it's working on
    val isDarkTheme = LocalThemeIsDark.current
    val highlightsBuilder = remember(isDarkTheme) {
        Highlights.Builder().theme(SyntaxThemes.atom(darkMode = isDarkTheme))
    }
    val isAnsi = language.equals("ansi", ignoreCase = true)
    val padding = LocalMarkdownPadding.current
    val paddingInside = remember(padding) {
        object : MarkdownPadding by padding {
            override val codeBlock = PaddingValues(start = 12.dp, end = 12.dp, bottom = 4.dp)
        }
    }
    val colors = LocalMarkdownColors.current
    // The code would draw the same background again
    val colorsInside = remember(colors) {
        object : MarkdownColors by colors {
            override val codeBackground = Color.Transparent
        }
    }
    MarkdownCodeBackground(
        color = colors.codeBackground,
        shape = RoundedCornerShape(LocalMarkdownDimens.current.codeBackgroundCornerSize),
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        language = language,
    ) {
        Column {
            DisableSelection {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 2.dp),
                ) {
                    Text(
                        text = language.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    CopyCodeButton(if (isAnsi) withoutAnsi(code) else code)
                }
            }
            if (isAnsi) {
                Text(
                    text = remember(code) { ansiText(code) },
                    style = style,
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                )
                return@Column
            }
            CompositionLocalProvider(
                LocalMarkdownColors provides colorsInside,
                LocalMarkdownPadding provides paddingInside,
            ) {
                MarkdownHighlightedCode(
                    code = code,
                    language = language?.let { LANGUAGES[it.lowercase()] ?: it },
                    highlightsBuilder = highlightsBuilder,
                    style = style,
                )
            }
        }
    }
}

@Composable
private fun CopyCodeButton(code: String) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copies by remember { mutableIntStateOf(0) }
    var justCopied by remember { mutableStateOf(false) }
    LaunchedEffect(copies) {
        if (copies == 0) return@LaunchedEffect
        justCopied = true
        delay(1500)
        justCopied = false
    }
    IconButton(
        onClick = {
            scope.launch {
                clipboard.setClipEntry(plainTextClipEntry("Code", code))
                copies++
            }
        },
        modifier = Modifier.size(36.dp),
    ) {
        Icon(
            painter = (if (justCopied) StoatIcons.Confirm else StoatIcons.Copy).painter(),
            contentDescription = stringResource(if (justCopied) Res.string.copied else Res.string.copy_code),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}
