package chat.stoat.desktop.voice

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Needs a real screen, so this only runs on Windows, as on GitHub. */
class WindowsCaptureTest {
    @Test
    fun sharesAScreen() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val screen = Captures.screens().first()
        assertTrue("$screen", screen.width >= 640 && screen.height >= 480)

        val capture = screen.capture()
        var pictures = 0
        var isBlank = true
        val started = System.nanoTime()
        capture.run { address, width, height ->
            assertTrue("$width x $height", width in 2..MAX_WIDTH && height in 2..MAX_HEIGHT)
            val pixels = com.sun.jna.Pointer(address).getIntArray(0, width * height)
            if (pixels.any { it != pixels[0] }) isBlank = false
            if (++pictures == 30) capture.stop()
        }
        println("30 pictures in ${(System.nanoTime() - started) / 1_000_000} ms, blank: $isBlank")
        assertTrue("$pictures pictures", pictures >= 30)
        // Must not fail where there's no camera either
        println("Cameras: ${Captures.cameras()}")
    }
}
