package chat.stoat.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.stoat.core.designsystem.theme.FragmentMono
import chat.stoat.core.designsystem.theme.StoatTheme
import chat.stoat.core.designsystem.theme.getDefaultFont
import chat.stoat.core.model.settings.Theme
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Draws the same things on every system. The pictures are kept, so that they can be compared. */
class LookTest {
    @Test
    fun `emoji and flags are drawn in colour`() {
        val scene = ImageComposeScene(720, 420, Density(2f)) {
            val ready = rememberBundledEmoji()
            StoatTheme(requestedTheme = Theme.Default, requestedUserInterfaceFont = getDefaultFont()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(16.dp),
                ) {
                    if (ready) {
                        val colour = MaterialTheme.colorScheme.onBackground
                        Text("🇬🇧🇺🇦🇯🇵😀🦊👋🏽❤️👨‍👩‍👧", fontSize = 32.sp, color = colour)
                        Text("Your people, your server.", style = MaterialTheme.typography.headlineSmall, color = colour)
                        Text("Hello from desktop 😀🦊🇬🇧", style = MaterialTheme.typography.bodyLarge, color = colour)
                        Text("val code = 1", fontFamily = FragmentMono, color = colour)
                        Button(onClick = {}) { Text("Log In") }
                    }
                }
            }
        }
        val picture = runBlocking {
            // Fonts load in the background
            repeat(40) { scene.render(it * 16_000_000L); delay(50) }
            scene.render(1_000_000_000L)
        }
        scene.close()

        val system = System.getProperty("os.name").substringBefore(' ').lowercase()
        File("build/look").apply { mkdirs() }.resolve("$system.png")
            .writeBytes(picture.encodeToData(EncodedImageFormat.PNG)!!.bytes)

        // The first three emoji are flags. Windows itself would write their letters instead.
        val colourful = colourfulPixels(picture, 32 until 240, 24 until 110)
        assertTrue("Only $colourful pixels of the flags are in colour", colourful > 2_000)
    }

    private fun colourfulPixels(picture: Image, xs: IntRange, ys: IntRange): Int {
        val bitmap = Bitmap.makeFromImage(picture)
        return ys.sumOf { y ->
            xs.count { x ->
                val pixel = bitmap.getColor(x, y)
                val parts = listOf(pixel shr 16 and 0xFF, pixel shr 8 and 0xFF, pixel and 0xFF)
                parts.max() - parts.min() > 80
            }
        }
    }
}
