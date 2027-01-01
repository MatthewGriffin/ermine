package chat.stoat.desktop.media

import chat.stoat.desktop.voice.Picture
import chat.stoat.platform.legalUrl
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Plays a small silent video that's red for a second and then blue, lying on its side. */
class VideoTest {
    private val video = VideoTest::class.java.getResource("/red-then-blue.mp4")!!.readBytes()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
    private val url get() = "http://localhost:${server.address.port}/a video.mp4"

    @Before
    fun serve() {
        server.createContext("/") { exchange ->
            val start = exchange.requestHeaders.getFirst("Range")?.removePrefix("bytes=")?.substringBefore('-')?.toInt() ?: 0
            exchange.sendResponseHeaders(if (start > 0) 206 else 200, (video.size - start).toLong())
            runCatching { exchange.responseBody.use { it.write(video, start, video.size - start) } }
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private fun Picture.colour(): String {
        val middle = (height / 2 * width + width / 2) * 4
        val (blue, _, red) = pixels.slice(middle..middle + 2).map { it.toInt() and 0xff }
        return if (red > 200 && blue < 50) "red" else if (blue > 200 && red < 50) "blue" else "$red and $blue"
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!condition()) {
            assertTrue("Still waiting: $what", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    @Test
    fun showsThePreview() {
        val picture = firstPicture(HttpSource(legalUrl(url)), 32, 32)
        assertEquals(listOf(32, 18), listOf(picture.width, picture.height))
        assertEquals("red", picture.colour())
        assertTrue("Turned by ${picture.rotation}", picture.rotation == 90 || picture.rotation == 270)

        val upright = picture.upright()
        assertEquals(listOf(18, 32), listOf(upright.width, upright.height))
        for ((x, y) in listOf(1 to 1, 16 to 1, 9 to 16, 1 to 30, 16 to 30)) {
            val colour = upright.getColor(x, y)
            assertTrue("$x, $y: ${colour.toUInt().toString(16)}", colour shr 16 and 0xff > 200 && colour and 0xff < 50)
        }
    }

    @Test
    fun playsAtTheRightSpeedAndJumps() {
        VideoPlayer(url, { null }, isLoop = true).use { player ->
            player.start()
            waitFor("the first picture") { player.picture.value != null }
            val start = System.nanoTime()
            assertEquals(2000L, player.durationMillis)
            assertEquals("red", player.picture.value!!.colour())
            waitFor("blue") { player.picture.value!!.colour() == "blue" }
            val millis = (System.nanoTime() - start) / 1_000_000
            assertTrue("Blue after $millis ms", millis in 800..1400)
            waitFor("the start again") { player.picture.value!!.colour() == "red" }

            player.pause()
            player.seekTo(1500)
            waitFor("blue after a jump") { player.picture.value!!.colour() == "blue" && !player.isBuffering }
            Thread.sleep(300)
            assertTrue("At ${player.currentTimeMillis}", player.currentTimeMillis in 1400..1600)
            player.seekTo(0)
            waitFor("red after going back") { player.picture.value!!.colour() == "red" }
        }
    }
}
