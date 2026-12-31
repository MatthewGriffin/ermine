package chat.stoat.voice

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SoundMixerTest {
    private fun wav(samples: ShortArray, rate: Int = 48_000, channels: Int = 1, extra: ByteArray = ByteArray(0)): ByteArray {
        val size = 12 + 24 + extra.size + 8 + samples.size * 2
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(size - 8).put("WAVE".toByteArray())
            put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(channels.toShort())
            putInt(rate).putInt(rate * channels * 2).putShort((channels * 2).toShort()).putShort(16)
            put(extra)
            put("data".toByteArray()).putInt(samples.size * 2)
            samples.forEach { putShort(it) }
        }.array()
    }

    private fun SoundMixer.process(frames: Int, microphone: Float = 0f): FloatArray {
        val buffer = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.nativeOrder())
        repeat(frames) { buffer.putFloat(it * 4, microphone) }
        processAudio(1, frames, buffer)
        return FloatArray(frames) { buffer.getFloat(it * 4) }
    }

    @Test
    fun readsSamplesAndSkipsOtherChunks() {
        val samples = shortArrayOf(1, -2, 32767, -32768)
        assertArrayEquals(samples, SoundMixer.readWav(wav(samples)))
        val list = "LIST".toByteArray() + byteArrayOf(3, 0, 0, 0, 1, 2, 3, 0)
        assertArrayEquals(samples, SoundMixer.readWav(wav(samples, extra = list)))
    }

    @Test
    fun refusesWhatItCannotPlay() {
        val samples = shortArrayOf(1, 2)
        val wrong = listOf(
            ByteArray(0), "<!DOCTYPE html><html></html>".toByteArray(), wav(samples, rate = 44_100),
            wav(samples, channels = 2), wav(samples).copyOf(44 + 2), wav(samples).copyOf(36),
        )
        wrong.forEach { assertThrows(IllegalArgumentException::class.java) { SoundMixer.readWav(it) } }
    }

    @Test
    fun addsTheSoundToTheMicrophoneAndStopsAtItsEnd() {
        val mixer = SoundMixer()
        mixer.play(ShortArray(500) { 1000 })
        assertArrayEquals(FloatArray(480) { 1200f }, mixer.process(480, 200f), 0f)
        val end = mixer.process(480, 200f)
        assertEquals(1200f, end[18], 0f)
        assertEquals(200f, end[20], 0f)
        assertArrayEquals(FloatArray(480) { 200f }, mixer.process(480, 200f), 0f)
    }

    @Test
    fun keepsItsSpeedAtOtherSampleRates() {
        val mixer = SoundMixer()
        mixer.play(ShortArray(960) { it.toShort() })
        val out = mixer.process(160) + mixer.process(160)
        assertEquals(300f, out[100], 0.01f)
        assertEquals(900f, out[300], 0.01f)
        assertEquals(0f, mixer.process(160).max(), 0f)
    }

    @Test
    fun staysInRangeAndCanBeStopped() {
        val mixer = SoundMixer()
        mixer.play(ShortArray(4800) { 30_000 })
        assertEquals(32767f, mixer.process(480, 20_000f)[0], 0f)
        mixer.stop()
        assertEquals(5f, mixer.process(480, 5f)[0], 0f)
    }
}
