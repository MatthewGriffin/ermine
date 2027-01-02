package chat.stoat.core.designsystem.theme

import androidx.compose.runtime.remember
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import chat.stoat.core.model.data.OverridableColourScheme
import chat.stoat.core.model.settings.Theme
import chat.stoat.core.model.settings.UserInterfaceFont

val LightColorScheme = lightColorScheme(
    primary = Colour.PrimaryLight,
    onPrimary = Colour.OnPrimaryLight,
    primaryContainer = Colour.PrimaryContainerLight,
    onPrimaryContainer = Colour.OnPrimaryContainerLight,
    inversePrimary = Colour.InversePrimaryLight,
    secondary = Colour.SecondaryLight,
    onSecondary = Colour.OnSecondaryLight,
    secondaryContainer = Colour.SecondaryContainerLight,
    onSecondaryContainer = Colour.OnSecondaryContainerLight,
    tertiary = Colour.TertiaryLight,
    onTertiary = Colour.OnTertiaryLight,
    tertiaryContainer = Colour.TertiaryContainerLight,
    onTertiaryContainer = Colour.OnTertiaryContainerLight,
    background = Colour.BackgroundLight,
    onBackground = Colour.OnBackgroundLight,
    surface = Colour.SurfaceLight,
    onSurface = Colour.OnSurfaceLight,
    surfaceVariant = Colour.SurfaceVariantLight,
    onSurfaceVariant = Colour.OnSurfaceVariantLight,
    surfaceTint = Colour.SurfaceTintLight,
    inverseSurface = Colour.InverseSurfaceLight,
    inverseOnSurface = Colour.InverseOnSurfaceLight,
    error = Colour.ErrorLight,
    onError = Colour.OnErrorLight,
    errorContainer = Colour.ErrorContainerLight,
    onErrorContainer = Colour.OnErrorContainerLight,
    outline = Colour.OutlineLight,
    outlineVariant = Colour.OutlineVariantLight,
    scrim = Colour.ScrimLight,
    surfaceBright = Colour.SurfaceBrightLight,
    surfaceContainer = Colour.SurfaceContainerLight,
    surfaceContainerHigh = Colour.SurfaceContainerHighLight,
    surfaceContainerHighest = Colour.SurfaceContainerHighestLight,
    surfaceContainerLow = Colour.SurfaceContainerLowLight,
    surfaceContainerLowest = Colour.SurfaceContainerLowestLight,
    surfaceDim = Colour.SurfaceDimLight,
    primaryFixed = Colour.PrimaryFixed,
    primaryFixedDim = Colour.PrimaryFixedDim,
    onPrimaryFixed = Colour.OnPrimaryFixed,
    onPrimaryFixedVariant = Colour.OnPrimaryFixedVariant,
    secondaryFixed = Colour.SecondaryFixed,
    secondaryFixedDim = Colour.SecondaryFixedDim,
    onSecondaryFixed = Colour.OnSecondaryFixed,
    onSecondaryFixedVariant = Colour.OnSecondaryFixedVariant,
    tertiaryFixed = Colour.TertiaryFixed,
    tertiaryFixedDim = Colour.TertiaryFixedDim,
    onTertiaryFixed = Colour.OnTertiaryFixed,
    onTertiaryFixedVariant = Colour.OnTertiaryFixedVariant,
)

val DarkColorScheme = darkColorScheme(
    primary = Colour.PrimaryDark,
    onPrimary = Colour.OnPrimaryDark,
    primaryContainer = Colour.PrimaryContainerDark,
    onPrimaryContainer = Colour.OnPrimaryContainerDark,
    inversePrimary = Colour.InversePrimaryDark,
    secondary = Colour.SecondaryDark,
    onSecondary = Colour.OnSecondaryDark,
    secondaryContainer = Colour.SecondaryContainerDark,
    onSecondaryContainer = Colour.OnSecondaryContainerDark,
    tertiary = Colour.TertiaryDark,
    onTertiary = Colour.OnTertiaryDark,
    tertiaryContainer = Colour.TertiaryContainerDark,
    onTertiaryContainer = Colour.OnTertiaryContainerDark,
    background = Colour.BackgroundDark,
    onBackground = Colour.OnBackgroundDark,
    surface = Colour.SurfaceDark,
    onSurface = Colour.OnSurfaceDark,
    surfaceVariant = Colour.SurfaceVariantDark,
    onSurfaceVariant = Colour.OnSurfaceVariantDark,
    surfaceTint = Colour.SurfaceTintDark,
    inverseSurface = Colour.InverseSurfaceDark,
    inverseOnSurface = Colour.InverseOnSurfaceDark,
    error = Colour.ErrorDark,
    onError = Colour.OnErrorDark,
    errorContainer = Colour.ErrorContainerDark,
    onErrorContainer = Colour.OnErrorContainerDark,
    outline = Colour.OutlineDark,
    outlineVariant = Colour.OutlineVariantDark,
    scrim = Colour.ScrimDark,
    surfaceBright = Colour.SurfaceBrightDark,
    surfaceContainer = Colour.SurfaceContainerDark,
    surfaceContainerHigh = Colour.SurfaceContainerHighDark,
    surfaceContainerHighest = Colour.SurfaceContainerHighestDark,
    surfaceContainerLow = Colour.SurfaceContainerLowDark,
    surfaceContainerLowest = Colour.SurfaceContainerLowestDark,
    surfaceDim = Colour.SurfaceDimDark,
    primaryFixed = Colour.PrimaryFixed,
    primaryFixedDim = Colour.PrimaryFixedDim,
    onPrimaryFixed = Colour.OnPrimaryFixed,
    onPrimaryFixedVariant = Colour.OnPrimaryFixedVariant,
    secondaryFixed = Colour.SecondaryFixed,
    secondaryFixedDim = Colour.SecondaryFixedDim,
    onSecondaryFixed = Colour.OnSecondaryFixed,
    onSecondaryFixedVariant = Colour.OnSecondaryFixedVariant,
    tertiaryFixed = Colour.TertiaryFixed,
    tertiaryFixedDim = Colour.TertiaryFixedDim,
    onTertiaryFixed = Colour.OnTertiaryFixed,
    onTertiaryFixedVariant = Colour.OnTertiaryFixedVariant,
)

val AmoledColorScheme = DarkColorScheme.copy(
    background = Color(0xff000000),
    onBackground = Color(0xffffffff),
    surfaceVariant = Color(0xff131313),
    onSurfaceVariant = Color(0xffffffff),
    surface = Color(0xff000000),
    onSurface = Color(0xffffffff),
    surfaceContainerLowest = Color(0xff000000),
    surfaceContainerLow = Color(0xff000000),
    surfaceContainer = Color(0xff000000),
    surfaceContainerHigh = Color(0xff000000),
    surfaceContainerHighest = Color(0xff000000),
    surfaceBright = Color(0xff393b3d),
    surfaceDim = Color(0xff121314),
    inverseSurface = Color(0xffe3e4e6),
    outlineVariant = Color(0xff383b3e),
)

@Composable
fun getColorScheme(
    requestedTheme: Theme,
    colourOverrides: OverridableColourScheme? = null,
    accent: Color? = null,
): ColorScheme {
    val systemInDarkTheme = isSystemInDarkTheme()
    val m3Supported = systemSupportsDynamicColors()

    val baseScheme = when {
        m3Supported && requestedTheme == Theme.M3Dynamic -> dynamicColorScheme(systemInDarkTheme)

        requestedTheme == Theme.Default -> DarkColorScheme
        requestedTheme == Theme.Light -> LightColorScheme
        requestedTheme == Theme.Amoled -> AmoledColorScheme
        requestedTheme == Theme.None && systemInDarkTheme -> DarkColorScheme
        requestedTheme == Theme.None && !systemInDarkTheme -> LightColorScheme
        else -> DarkColorScheme
    }.copy()

    val colorSchemeIsDark = when {
        m3Supported && requestedTheme == Theme.M3Dynamic -> isSystemInDarkTheme()
        requestedTheme == Theme.Default -> true
        requestedTheme == Theme.Light -> false
        requestedTheme == Theme.Amoled -> true
        requestedTheme == Theme.None && systemInDarkTheme -> true
        requestedTheme == Theme.None && !systemInDarkTheme -> false
        else -> true
    }

    // Wallpaper colours replace the accent, since choosing them is itself a choice of colour.
    val usesWallpaper = m3Supported && requestedTheme == Theme.M3Dynamic
    val accented = remember(accent, requestedTheme, colorSchemeIsDark) {
        accent?.takeUnless { usesWallpaper }?.let { baseScheme.withAccent(it, colorSchemeIsDark) }
    }
    val colorScheme = accented ?: baseScheme

    SystemBarAppearance(isDark = colorSchemeIsDark)

    if (colourOverrides == null) return colorScheme
    return colourOverrides.applyTo(colorScheme)
}

/** Whether the active theme is dark, including themes that follow the system setting. */
val LocalThemeIsDark = staticCompositionLocalOf { true }

@Composable
fun StoatTheme(
    requestedTheme: Theme,
    requestedUserInterfaceFont: UserInterfaceFont,
    colourOverrides: OverridableColourScheme? = null,
    accent: Color? = null,
    content: @Composable () -> Unit
) {
    // Settings are shared between devices, so it may have been chosen on one that has wallpaper colours
    val theme = if (requestedTheme == Theme.M3Dynamic && !systemSupportsDynamicColors()) Theme.None else requestedTheme
    val colorScheme = getColorScheme(theme, colourOverrides, accent)
    val typography = when (requestedUserInterfaceFont) {
        UserInterfaceFont.Default -> StoatTypography
        UserInterfaceFont.GoogleSansFlex -> GoogleTypography
    }

    CompositionLocalProvider(LocalThemeIsDark provides isThemeDark(theme)) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = StoatShapes,
            typography = typography,
            content = content
        )
    }
}

/** Follows the system light or dark setting with the app's own colours. */
fun getDefaultTheme(): Theme = Theme.None

fun isThemeDark(theme: Theme, systemIsDark: Boolean): Boolean {
    return when (theme) {
        Theme.Default, Theme.Amoled -> true
        Theme.Light -> false
        Theme.M3Dynamic, Theme.None -> systemIsDark
    }
}

@Composable
fun isThemeDark(theme: Theme) = isThemeDark(theme, isSystemInDarkTheme())
