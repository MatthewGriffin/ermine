package chat.stoat.desktop.media

import chat.stoat.platform.legalUrl
import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioDecoderTest {
    private val kinds = listOf("mp3", "m4a", "ogg", "opus", "flac", "wav", "webm")

    private class Bytes(private val all: ByteArray) : ByteSource {
        private var at = 0
        override val size get() = all.size.toLong()
        override fun seek(position: Long) { at = position.toInt() }
        override fun close() = Unit
        override fun read(into: ByteArray, length: Int): Int {
            if (at >= all.size) return -1
            val count = minOf(length, all.size - at)
            all.copyInto(into, 0, at, at + count)
            at += count
            return count
        }
    }

    private fun sound(kind: String) = javaClass.getResourceAsStream("/sounds/tone.$kind")!!.readBytes()

    private fun AudioDecoder.rest(): ShortArray {
        val all = generateSequence { read() }.fold(ByteArray(0)) { sum, next -> sum + next }
        return ShortArray(all.size / 2).also { ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
    }

    /** How often the left channel goes up through zero in a second. */
    private fun pitch(samples: ShortArray): Double {
        val left = samples.filterIndexed { i, _ -> i % 2 == 0 }.drop(4800).dropLast(4800)
        return left.zipWithNext().count { (a, b) -> a < 0 && b >= 0 } / (left.size / 48_000.0)
    }

    @Test
    fun playsEveryCommonKind() = kinds.forEach { kind ->
        AudioDecoder(Bytes(sound(kind))).use { decoder ->
            assertEquals(kind, 2000.0, decoder.durationMillis.toDouble(), 80.0)
            val samples = decoder.rest()
            assertEquals(kind, 2.0, samples.size / 96_000.0, 0.08)
            assertEquals(kind, 440.0, pitch(samples), 4.0)
        }
    }

    @Test
    fun goesToAnyPlaceAndBack() = kinds.forEach { kind ->
        AudioDecoder(Bytes(sound(kind))).use { decoder ->
            decoder.rest()
            decoder.seek(1500)
            assertEquals(kind, 1500.0, decoder.positionMillis.toDouble(), 1.0)
            assertEquals(kind, 0.5, decoder.rest().size / 96_000.0, 0.1)
            assertEquals(kind, 2000.0, decoder.positionMillis.toDouble(), 80.0)
            decoder.seek(0)
            assertEquals(kind, 2.0, decoder.rest().size / 96_000.0, 0.1)
        }
    }

    @Test
    fun manyCanBeOpenAtOnce() {
        val decoders = List(40) { AudioDecoder(Bytes(sound(kinds[it % kinds.size]))) }
        decoders.forEach { assertEquals(2.0, it.rest().size / 96_000.0, 0.08) }
        decoders.forEach { it.close() }
    }

    @Test
    fun namesOfUploadsCanHaveAnythingInThem() {
        assertEquals("https://a.b/c/my%20song%20%C3%BC+%E3%80%90.mp3?a=1#b", legalUrl("https://a.b/c/my song%20ü+【.mp3?a=1#b"))
        assertEquals("https://a.b/100%25.png", legalUrl("https://a.b/100%.png"))
    }

    @Test
    fun refusesOtherFiles() {
        listOf("not audio at all".repeat(500), "#EXTM3U\n#EXTINF:1,\nfile:///etc/passwd\n", "").forEach {
            assertThrows(IOException::class.java) { AudioDecoder(Bytes(it.toByteArray())) }
        }
    }

    @Test
    fun streamsFromServersWithAndWithoutRanges() = listOf(true, false).forEach { ranges ->
        val file = sound("m4a")
        val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/") { exchange ->
            val from = exchange.requestHeaders.getFirst("Range")?.takeIf { ranges }
                ?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()
            val part = file.drop(from ?: 0).toByteArray()
            runCatching {
                exchange.sendResponseHeaders(if (from != null) 206 else 200, part.size.toLong())
                exchange.responseBody.use { it.write(part) }
            }
        }
        server.start()
        try {
            AudioDecoder(HttpSource("http://localhost:${server.address.port}/a.m4a")).use { decoder ->
                decoder.seek(1000)
                assertTrue(decoder.rest().size > 80_000)
            }
        } finally {
            server.stop(0)
        }
    }
}
