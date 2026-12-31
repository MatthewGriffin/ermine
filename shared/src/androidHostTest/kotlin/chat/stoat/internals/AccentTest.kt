package chat.stoat.internals

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import chat.stoat.core.designsystem.theme.AmoledColorScheme
import chat.stoat.core.designsystem.theme.DarkColorScheme
import chat.stoat.core.designsystem.theme.LightColorScheme
import chat.stoat.core.designsystem.theme.withAccent
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class AccentTest {
    private val bases = listOf(DarkColorScheme to true, LightColorScheme to false, AmoledColorScheme to true)

    private fun contrast(a: Color, b: Color): Float {
        val (x, y) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (x + 0.05f) / (y + 0.05f)
    }

    private fun assertReadable(scheme: ColorScheme, name: String) = with(scheme) {
        listOf(
            "button text" to contrast(primary, onPrimary),
            "container text" to contrast(primaryContainer, onPrimaryContainer),
            "secondary container text" to contrast(secondaryContainer, onSecondaryContainer),
            "link" to contrast(primary, surface),
            "link on a card" to contrast(primary, surfaceContainerHigh),
            "text" to contrast(onSurface, surface),
            "quiet text" to contrast(onSurfaceVariant, surfaceContainerHigh),
        ).forEach { (what, ratio) -> assertTrue("$name: $what has contrast $ratio", ratio >= 4.4f) }
    }

    @Test
    fun ownColoursAreReadable() = bases.forEach { (base, dark) -> assertReadable(base, "default dark=$dark") }

    @Test
    fun anyAccentStaysReadable() {
        val steps = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)
        for (r in steps) for (g in steps) for (b in steps) for ((base, dark) in bases) {
            assertReadable(base.withAccent(Color(r, g, b), dark), "($r,$g,$b) dark=$dark")
        }
    }

    @Test
    fun accentLeavesBackgroundsAlone() = bases.forEach { (base, dark) ->
        val scheme = base.withAccent(Color.Red, dark)
        assertEquals(base.surface, scheme.surface)
        assertEquals(base.surfaceContainerHigh, scheme.surfaceContainerHigh)
        assertTrue(scheme.primary != base.primary)
    }
}
