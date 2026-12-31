package chat.stoat.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme as generateColorScheme

/**
 * Recolours buttons, links and highlights to match [accent]. Backgrounds stay as they are, so a strong
 * accent does not tint the whole app. Shades are generated to stay readable whatever was picked.
 */
fun ColorScheme.withAccent(accent: Color, isDark: Boolean): ColorScheme {
    val generated = generateColorScheme(
        seedColor = accent.copy(alpha = 1f),
        isDark = isDark,
        isAmoled = false,
        style = PaletteStyle.Content,
    )
    return copy(
        primary = generated.primary,
        onPrimary = generated.onPrimary,
        primaryContainer = generated.primaryContainer,
        onPrimaryContainer = generated.onPrimaryContainer,
        inversePrimary = generated.inversePrimary,
        surfaceTint = generated.primary,
        secondary = generated.secondary,
        onSecondary = generated.onSecondary,
        secondaryContainer = generated.secondaryContainer,
        onSecondaryContainer = generated.onSecondaryContainer,
        tertiary = generated.tertiary,
        onTertiary = generated.onTertiary,
        tertiaryContainer = generated.tertiaryContainer,
        onTertiaryContainer = generated.onTertiaryContainer,
        primaryFixed = generated.primaryFixed,
        primaryFixedDim = generated.primaryFixedDim,
        onPrimaryFixed = generated.onPrimaryFixed,
        onPrimaryFixedVariant = generated.onPrimaryFixedVariant,
        secondaryFixed = generated.secondaryFixed,
        secondaryFixedDim = generated.secondaryFixedDim,
        onSecondaryFixed = generated.onSecondaryFixed,
        onSecondaryFixedVariant = generated.onSecondaryFixedVariant,
        tertiaryFixed = generated.tertiaryFixed,
        tertiaryFixedDim = generated.tertiaryFixedDim,
        onTertiaryFixed = generated.onTertiaryFixed,
        onTertiaryFixedVariant = generated.onTertiaryFixedVariant,
    )
}
