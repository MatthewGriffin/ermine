package chat.stoat.desktop

import androidx.compose.ui.ImageComposeScene
import java.awt.Color
import java.awt.image.BufferedImage
import org.junit.Before
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class IconCountTest {
    /** Nothing can be drawn until something of Compose has started. */
    @Before
    fun startCompose() = ImageComposeScene(1, 1).close()

    private fun BufferedImage.pixels() = getRGB(0, 0, width, height, null, 0, width).toList()

    @Test
    fun theNumberIsOnlyThereIfSomethingWaits() {
        assertEquals(appPicture(32).pixels(), appPicture(32, 0).pixels())
        assertTrue(appPicture(32).pixels() != appPicture(32, 1).pixels())
        assertTrue(appPicture(32, 1).pixels() != appPicture(32, 2).pixels())
        assertEquals(appPicture(32, 10).pixels(), appPicture(32, 250).pixels())
    }

    @Test
    fun theNumberIsReadableAndInTheMiddle() {
        for (size in listOf(14, 32, 169)) for (count in listOf(1, 4, 8, 9, 12)) {
            val picture = countPicture(size, count)
            val light = (0 until size * size).filter { Color(picture.getRGB(it % size, it / size), true).run { alpha > 200 && green > 180 } }
            assertTrue("$count at $size", light.size > size * size / 30)
            val left = light.minOf { it % size }
            val right = size - 1 - light.maxOf { it % size }
            assertTrue("$count at $size: $left and $right", left > 0 && right > 0 && kotlin.math.abs(left - right) <= 1 + size / 16)
        }
        System.getenv("ICON_COUNT_PICTURE")?.let { path ->
            val sheet = BufferedImage(1200, 220, BufferedImage.TYPE_INT_ARGB)
            var x = 10
            for (size in listOf(22, 32, 48, 128)) for (count in listOf(0, 1, 7, 12)) {
                sheet.createGraphics().drawImage(appPicture(size, count), x, 20, null)
                x += size + 10
            }
            sheet.createGraphics().drawImage(countPicture(32, 5), x, 20, null)
            javax.imageio.ImageIO.write(sheet, "png", java.io.File(path))
        }
    }
}
