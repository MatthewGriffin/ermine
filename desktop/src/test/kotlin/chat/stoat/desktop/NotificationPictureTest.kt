package chat.stoat.desktop

import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.IRect
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationPictureTest {
    @Test
    fun `a wide picture becomes a circle from its middle`() {
        val red = 0xFFFF0000.toInt()
        val blue = 0xFF0000FF.toInt()
        val picture = Bitmap().use {
            it.allocN32Pixels(300, 100)
            it.erase(blue)
            it.erase(red, IRect.makeXYWH(100, 0, 100, 100))
            roundPicture(it)
        }
        fun pixel(x: Int, y: Int) = (y * picture.bytesInRow + x * 4).let { picture.pixels.copyOfRange(it, it + 4) }

        assertEquals(picture.width * 4, picture.bytesInRow)
        assertEquals(picture.height * picture.bytesInRow, picture.pixels.size)
        val middle = picture.width / 2
        assertArrayEquals(byteArrayOf(-1, 0, 0, -1), pixel(middle, middle))
        assertArrayEquals(byteArrayOf(-1, 0, 0, -1), pixel(3, middle))
        assertEquals("corners are see-through", 0, pixel(0, 0)[3].toInt())
    }
}
