package chat.stoat.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font

private val emojiFont by lazy {
    val data = object {}.javaClass.getResourceAsStream("/fonts/NotoColorEmoji.ttf")!!.use { it.readBytes() }
    FontFamily(Font("NotoColorEmoji", data))
}

/**
 * Loads the emoji that come with the app, which are then used before the system's own.
 * Windows and Linux would otherwise draw different ones, and Windows has no flags at all.
 */
@Composable
fun rememberBundledEmoji(): Boolean {
    val resolver = LocalFontFamilyResolver.current
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(resolver) {
        resolver.preload(emojiFont)
        ready = true
    }
    return ready
}
