package chat.stoat.desktop.media

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpusFileTest {
    @Test
    fun whatIsRecordedCanBePlayed() {
        val file = File.createTempFile("opus-test", ".ogg")
        try {
            var at = 0
            OpusFile(file).use { opus ->
                repeat(150) {
                    val piece = ByteBuffer.allocate(opus.pieceBytes).order(ByteOrder.LITTLE_ENDIAN)
                    repeat(opus.pieceBytes / 2) { piece.putShort((8000 * sin(2 * PI * 440 * at++ / 48_000)).toInt().toShort()) }
                    opus.write(piece.array())
                }
                opus.finish()
            }
            assertTrue("${file.length()} bytes", file.length() in 5_000..20_000)
            val bytes = file.readBytes()
            val source = object : ByteSource {
                private val input = java.io.RandomAccessFile(file, "r")
                override val size get() = bytes.size.toLong()
                override fun seek(position: Long) = input.seek(position)
                override fun read(into: ByteArray, length: Int) = input.read(into, 0, length)
                override fun close() = input.close()
            }
            AudioDecoder(source).use { decoder ->
                assertEquals(3000.0, decoder.durationMillis.toDouble(), 30.0)
                val all = generateSequence { decoder.read() }.fold(ByteArray(0)) { sum, next -> sum + next }
                val stereo = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                val left = (4800 until stereo.limit() / 2 - 4800).map { stereo[it * 2] }
                val pitch = left.zipWithNext().count { (a, b) -> a < 0 && b >= 0 } / (left.size / 48_000.0)
                assertEquals(440.0, pitch, 4.0)
                // One channel is spread over two speakers at equal power
                assertEquals(8000 / sqrt(2.0), left.maxOf { it.toInt() }.toDouble(), 400.0)
            }
        } finally {
            file.delete()
        }
    }
}
