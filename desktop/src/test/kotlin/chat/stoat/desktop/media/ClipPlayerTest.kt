package chat.stoat.desktop.media

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

/** Without sound: what happens before there's any. */
class ClipPlayerTest {
    private fun waitFor(what: String, check: () -> Boolean) {
        repeat(500) { if (check()) return else Thread.sleep(10) }
        throw AssertionError(what)
    }

    @Test
    fun onlyClipsThatStayUnplayableAreHandedOver() {
        val file = javaClass.getResourceAsStream("/sounds/tone.mp3")!!.readBytes()
        val requests = AtomicInteger()
        var status = 500
        val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/") { exchange ->
            requests.incrementAndGet()
            runCatching {
                exchange.sendResponseHeaders(status, if (status == 200) file.size.toLong() else -1)
                if (status == 200) exchange.responseBody.use { it.write(file) } else exchange.close()
            }
        }
        server.start()
        val handedOver = AtomicInteger()
        try {
            ClipPlayers { null }.open("http://localhost:${server.address.port}/a b.mp3") { handedOver.incrementAndGet() }.use { clip ->
                waitFor("tries on its own") { requests.get() >= 3 }
                Thread.sleep(200)
                assertEquals(0, handedOver.get())
                clip.togglePlayback()
                waitFor("handed over") { handedOver.get() == 1 }
                waitFor("stops") { !clip.isBuffering && !clip.isPlaying }
                assertEquals(-1L, clip.durationMillis)
            }
            status = 200
            ClipPlayers { null }.open("http://localhost:${server.address.port}/a b.mp3") { handedOver.incrementAndGet() }.use { clip ->
                waitFor("length") { clip.durationMillis > 0 }
                assertTrue(clip.durationMillis in 1900..2100)
            }
            assertEquals(1, handedOver.get())
        } finally {
            server.stop(0)
        }
    }
}
