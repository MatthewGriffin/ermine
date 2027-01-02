package chat.stoat.voice

import io.livekit.android.audio.AudioProcessorInterface
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Adds sounds to what the microphone sends. This runs after the echo and noise removal, which would
 * otherwise take them for noise.
 */
class SoundMixer : AudioProcessorInterface {
    private class Playing(val samples: ShortArray, var position: Double = 0.0)

    @Volatile
    private var playing: Playing? = null

    fun play(samples: ShortArray) {
        playing = Playing(samples)
    }

    fun stop() {
        playing = null
    }

    override fun isEnabled() = true
    override fun getName() = "stoatmeal-sound-mixer"
    override fun initializeAudioProcessing(sampleRateHz: Int, numChannels: Int) = Unit
    override fun resetAudioProcessing(newRate: Int) = Unit

    /** [buffer] holds 10 ms as floats on the scale of 16-bit samples. */
    override fun processAudio(numBands: Int, numFrames: Int, buffer: ByteBuffer) {
        val sound = playing ?: return
        val out = buffer.order(ByteOrder.nativeOrder()).asFloatBuffer()
        val step = SAMPLES_PER_10_MS.toDouble() / numFrames
        for (i in 0 until minOf(numFrames, out.remaining())) {
            val index = sound.position.toInt()
            if (index >= sound.samples.size) {
                if (playing === sound) playing = null
                return
            }
            val here = sound.samples[index].toFloat()
            val next = sound.samples.getOrElse(index + 1) { 0 }.toFloat()
            val sample = here + (next - here) * (sound.position - index).toFloat()
            out.put(i, (out.get(i) + sample).coerceIn(-32768f, 32767f))
            sound.position += step
        }
    }

    companion object {
        const val SAMPLE_RATE = 48_000
        private const val SAMPLES_PER_10_MS = SAMPLE_RATE / 100

        /** Reads the 48 kHz mono 16-bit WAV files that the server's bot makes. */
        fun readWav(bytes: ByteArray): ShortArray {
            val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            require(bytes.size > 12 && data.getInt(0) == RIFF && data.getInt(8) == WAVE) { "Not a WAV file" }
            var at = 12
            var supported = false
            while (at + 8 <= bytes.size) {
                val id = data.getInt(at)
                val size = data.getInt(at + 4)
                at += 8
                require(size >= 0 && size <= bytes.size - at) { "Damaged WAV file" }
                when (id) {
                    FMT -> supported = size >= 16 && data.getShort(at).toInt() == 1 &&
                            data.getShort(at + 2).toInt() == 1 && data.getInt(at + 4) == SAMPLE_RATE &&
                            data.getShort(at + 14).toInt() == 16

                    DATA -> {
                        require(supported) { "Unsupported WAV file" }
                        return ShortArray(size / 2) { data.getShort(at + it * 2) }
                    }
                }
                at += size + size % 2
            }
            throw IllegalArgumentException("WAV file without sound")
        }

        private const val RIFF = 0x46464952
        private const val WAVE = 0x45564157
        private const val FMT = 0x20746D66
        private const val DATA = 0x61746164
    }
}
