package chat.stoat.desktop.voice

import com.sun.jna.Memory
import java.io.ByteArrayOutputStream
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundTest {
    private fun frame(value: Int) = ShortArray(4) { value.toShort() }
    private fun ready(value: Int, volume: Float = 1f) = Incoming().apply {
        this.volume = volume
        repeat(3) { add(frame(value)) }
    }

    @Test
    fun `sound starts once there's enough of it, and starts over after a gap`() {
        val track = Incoming()
        repeat(2) { track.add(frame(1)) }
        assertNull(track.next())
        track.add(frame(1))
        repeat(3) { assertNotNull(track.next()) }
        assertNull(track.next())
        track.add(frame(1))
        assertNull(track.next())
    }

    @Test
    fun `sound that piles up is skipped, so that nobody falls behind`() {
        val track = Incoming()
        for (i in 1..13) track.add(frame(i))
        assertEquals(11, track.next()!![0].toInt())
    }

    @Test
    fun `people are mixed at their own volume, without wrapping around`() {
        val out = ShortArray(4)
        mix(listOf(ready(1000), ready(1000, 0.5f), ready(9999, 0f)), out)
        assertArrayEquals(frame(1500), out)
        mix(listOf(ready(30_000), ready(30_000)), out)
        assertArrayEquals(frame(32_767), out)
        mix(emptyList(), out)
        assertArrayEquals(frame(0), out)
    }

    @Test
    fun `a clip is added to what plays, and then ends`() {
        val clip = Clip(ShortArray(6) { 5 })
        val first = frame(1)
        assertTrue(clip.addTo(first))
        assertArrayEquals(frame(6), first)
        val last = frame(1)
        assertFalse(clip.addTo(last))
        assertArrayEquals(shortArrayOf(6, 6, 1, 1), last)
    }

    @Test
    fun `the soundboard's mono files can be played in stereo`() {
        val samples = byteArrayOf(1, 0, 0, -1) // 1 and -256
        val wav = ByteArrayOutputStream().also {
            val format = AudioFormat(48_000f, 16, 1, true, false)
            AudioSystem.write(AudioInputStream(samples.inputStream(), format, 2), AudioFileFormat.Type.WAVE, it)
        }.toByteArray()
        assertArrayEquals(shortArrayOf(1, -256), Clip.read(wav, 1))
        assertArrayEquals(shortArrayOf(1, 1, -256, -256), Clip.read(wav, 2))
    }

    @Test
    fun `every sound of the app can be read`() {
        for (name in listOf("join", "leave", "mute", "unmute", "deafen", "undeafen", "stream_start", "stream_end")) {
            assertTrue(Clip.read(javaClass.getResource("/sounds/$name.wav")!!.readBytes(), 2).size > 1000)
        }
    }

    /** Loads the real library, so this fails if its numbers don't match ours or it can't run here. */
    @Test
    fun `the call engine works on this system`() {
        assertTrue(CallEngine.isAvailable)
        val apm = CallEngine.request(EngineRequest(newApm = EngineRequest.NewApm(true, true, true, true))).newApm!!.item.handle.id
        val sound = Memory(FRAME * 2L).apply { clear() }
        val process = EngineRequest.ApmProcess(apm, address(sound), FRAME * 2, SAMPLE_RATE, 1)
        assertNull(CallEngine.request(EngineRequest(apmProcessReverse = process)).apmProcessReverse!!.error)
        assertNull(CallEngine.request(EngineRequest(apmProcess = process)).apmProcess!!.error)
        val options = EngineRequest.AudioSourceOptions(false, false, false)
        val source = CallEngine.request(
            EngineRequest(newAudioSource = EngineRequest.NewAudioSource(0, options, SAMPLE_RATE, 1, 100))
        ).newAudioSource!!.item.handle.id
        val track = CallEngine.request(EngineRequest(createAudioTrack = EngineRequest.CreateAudioTrack("test", source)))
        assertEquals(Track.AUDIO, track.createAudioTrack!!.track.info.kind)
        listOf(track.createAudioTrack.track.handle.id, source, apm).forEach(CallEngine::release)
    }
}
