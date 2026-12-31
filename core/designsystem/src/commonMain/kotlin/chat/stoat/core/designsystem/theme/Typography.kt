package chat.stoat.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import chat.stoat.core.designsystem.resources.Res
import chat.stoat.core.designsystem.resources.fragmentmono_italic
import chat.stoat.core.designsystem.resources.fragmentmono_regular
import chat.stoat.core.designsystem.resources.googlesansflex
import chat.stoat.core.designsystem.resources.inter_variable
import chat.stoat.core.designsystem.resources.inter_variable_italic
import org.jetbrains.compose.resources.Font

/** Every weight comes out of one file. [opticalSize] is 14 for text, and 32 for the finer shapes of large titles. */
@OptIn(ExperimentalTextApi::class)
// Our Inter files lack its ❤, ☀, ⚠ and a few more, which desktop would draw instead of the emoji.
@Composable
private fun interFamily(opticalSize: Float) = FontFamily(
    listOf(FontStyle.Normal, FontStyle.Italic).flatMap { style ->
        (100..900 step 100).map { weight ->
            Font(
                if (style == FontStyle.Normal) Res.font.inter_variable else Res.font.inter_variable_italic,
                FontWeight(weight),
                style,
                variationSettings = FontVariation.Settings(
                    FontVariation.weight(weight),
                    FontVariation.Setting("opsz", opticalSize),
                )
            )
        }
    }
)

val Inter: FontFamily
    @Composable get() = interFamily(14f)
private val InterDisplay: FontFamily
    @Composable get() = interFamily(32f)
val FragmentMono: FontFamily
    @Composable get() = FontFamily(
        listOf(
            Font(Res.font.fragmentmono_regular, FontWeight.Normal),
            Font(Res.font.fragmentmono_italic, FontWeight.Normal, FontStyle.Italic),
        ) + monospaceFallbackFonts
    )

@OptIn(ExperimentalTextApi::class)
val GoogleSansFlex: FontFamily
    @Composable get() = FontFamily(
        Font(
            Res.font.googlesansflex,
            FontWeight.Thin,
            FontStyle.Normal,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(100),
                FontVariation.width(100f),
                FontVariation.slant(0f),
            )
        ),
        Font(
            Res.font.googlesansflex,
            FontWeight.ExtraLight,
            FontStyle.Normal,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(200),
                FontVariation.width(100f),
                FontVariation.slant(0f),
            )
        ),
        Font(
            Res.font.googlesansflex,
            FontWeight.Light,
            FontStyle.Normal,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(300),
                FontVariation.width(100f),
                FontVariation.slant(0f),
            )
        ),
        Font(
            Res.font.googlesansflex,
            FontWeight.Normal,
            FontStyle.Normal,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(400),
                FontVariation.width(100f),
                FontVariation.slant(0f),
            )
        ),
        Font(
            Res.font.googlesansflex,
            FontWeight.Medium,
            FontStyle.Normal,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(500),
                FontVariation.width(100f),
                FontVariation.slant(0f),
            )
        ),
        Font(
            Res.font.googlesansflex,
            FontWeight.SemiBold,
            FontStyle.Normal,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(600),
                FontVariation.width(100f),
                FontVariation.slant(0f),
            )
        ),
        Font(
            Res.font.googlesansflex,
            FontWeight.Bold,
            FontStyle.Normal,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(700),
                FontVariation.width(100f),
                FontVariation.slant(0f),
            )
        ),
        Font(
            Res.font.googlesansflex,
            FontWeight.ExtraBold,
            FontStyle.Normal,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(800),
                FontVariation.width(100f),
                FontVariation.slant(0f),
            )
        ),
        Font(
            Res.font.googlesansflex,
            FontWeight.Black,
            FontStyle.Normal,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(900),
                FontVariation.width(100f),
                FontVariation.slant(0f),
            )
        ),
        Font(
            Res.font.googlesansflex,
            FontWeight.Thin,
            FontStyle.Italic,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(100),
                FontVariation.width(100f),
                FontVariation.slant(-10f),
            )
        ),
        Font(
            Res.font.googlesansflex,
            FontWeight.ExtraLight,
            FontStyle.Italic,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(200),
                FontVariation.width(100f),
                FontVariation.slant(-10f),
            )
        ),
        Font(
            Res.font.googlesansflex,
            FontWeight.Light,
            FontStyle.Italic,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(300),
                FontVariation.width(100f),
                FontVariation.slant(-10f),
            )
        ),
        Font(
            Res.font.googlesansflex,
            FontWeight.Normal,
            FontStyle.Italic,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(400),
                FontVariation.width(100f),
                FontVariation.slant(-10f),
            )
        ),
        Font(
            Res.font.googlesansflex,
            FontWeight.Medium,
            FontStyle.Italic,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(500),
                FontVariation.width(100f),
                FontVariation.slant(-10f),
            )
        ),
        Font(
            Res.font.googlesansflex,
            FontWeight.SemiBold,
            FontStyle.Italic,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(600),
                FontVariation.width(100f),
                FontVariation.slant(-10f),
            )
        ),
        Font(
            Res.font.googlesansflex,
            FontWeight.Bold,
            FontStyle.Italic,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(700),
                FontVariation.width(100f),
                FontVariation.slant(-10f),
            )
        ),
        Font(
            Res.font.googlesansflex,
            FontWeight.ExtraBold,
            FontStyle.Italic,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(800),
                FontVariation.width(100f),
                FontVariation.slant(-10f),
            )
        ),
        Font(
            Res.font.googlesansflex,
            FontWeight.Black,
            FontStyle.Italic,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(900),
                FontVariation.width(100f),
                FontVariation.slant(-10f),
            )
        )
    )

val StoatTypography: Typography
    @Composable get() = Typography(
        displayLarge = TextStyle(
            fontFamily = InterDisplay,
            fontWeight = FontWeight.Black,
            fontSize = 57.sp
        ),
        displayMedium = TextStyle(
            fontFamily = InterDisplay,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 45.sp
        ),
        displaySmall = TextStyle(
            fontFamily = InterDisplay,
            fontWeight = FontWeight.Bold,
            fontSize = 36.sp
        ),

        headlineLarge = TextStyle(
            fontFamily = InterDisplay,
            fontWeight = FontWeight.SemiBold,
            fontSize = 32.sp
        ),
        headlineMedium = TextStyle(
            fontFamily = InterDisplay,
            fontWeight = FontWeight.SemiBold,
            fontSize = 28.sp
        ),
        headlineSmall = TextStyle(
            fontFamily = InterDisplay,
            fontWeight = FontWeight.Bold,
            fontSize = 24.sp
        ),

        titleLarge = TextStyle(
            fontFamily = InterDisplay,
            fontWeight = FontWeight.SemiBold,
            fontSize = 22.sp
        ),
        titleMedium = TextStyle(
            fontFamily = InterDisplay,
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp
        ),
        titleSmall = TextStyle(
            fontFamily = InterDisplay,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp
        ),

        labelLarge = TextStyle(
            fontFamily = Inter,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp
        ),
        labelMedium = TextStyle(
            fontFamily = Inter,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp
        ),
        labelSmall = TextStyle(
            fontFamily = Inter,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp
        ),

        bodyLarge = TextStyle(
            fontFamily = Inter,
            fontWeight = FontWeight.Normal,
            fontSize = 16.sp
        ),
        bodyMedium = TextStyle(
            fontFamily = Inter,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp
        ),
        bodySmall = TextStyle(
            fontFamily = Inter,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp
        )
    )

val GoogleTypography: Typography
    @Composable get() = Typography(
        displayLarge = TextStyle(
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.Black,
            fontSize = 57.sp
        ),
        displayMedium = TextStyle(
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 45.sp
        ),
        displaySmall = TextStyle(
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.Bold,
            fontSize = 36.sp
        ),
        headlineLarge = TextStyle(
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.SemiBold,
            fontSize = 32.sp
        ),
        headlineMedium = TextStyle(
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.SemiBold,
            fontSize = 28.sp
        ),
        headlineSmall = TextStyle(
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.Bold,
            fontSize = 24.sp
        ),
        titleLarge = TextStyle(
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.SemiBold,
            fontSize = 22.sp
        ),
        titleMedium = TextStyle(
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp
        ),
        titleSmall = TextStyle(
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp
        ),
        labelLarge = TextStyle(
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp
        ),
        labelMedium = TextStyle(
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp
        ),
        labelSmall = TextStyle(
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp
        ),
        bodyLarge = TextStyle(
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.Normal,
            fontSize = 16.sp
        ),
        bodyMedium = TextStyle(
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp
        ),
        bodySmall = TextStyle(
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp
        )
    )
