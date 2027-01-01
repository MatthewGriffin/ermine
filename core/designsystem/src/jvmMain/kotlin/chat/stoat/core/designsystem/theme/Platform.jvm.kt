package chat.stoat.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import chat.stoat.core.model.settings.UserInterfaceFont
import com.materialkolor.dynamicColorScheme as generateColorScheme

/** The colour chosen in the system's own settings. None if it doesn't say, or before it has answered. */
object SystemAccent {
    var colour: Color? by mutableStateOf(null)
}

actual fun systemSupportsDynamicColors(): Boolean = SystemAccent.colour != null

actual fun getDefaultFont(): UserInterfaceFont = UserInterfaceFont.Default

@Composable
actual fun dynamicColorScheme(dark: Boolean): ColorScheme {
    val seed = checkNotNull(SystemAccent.colour) { "The system didn't say which colour it uses" }
    return remember(seed, dark) { generateColorScheme(seedColor = seed, isDark = dark, isAmoled = false) }
}

@Composable
internal actual fun SystemBarAppearance(isDark: Boolean) = Unit

internal actual val monospaceFallbackFonts: List<Font> = emptyList()
