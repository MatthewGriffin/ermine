package chat.stoat.desktop.media

import chat.stoat.desktop.voice.SoundDevices
import chat.stoat.media.Recording
import chat.stoat.media.VoiceRecorder
import chat.stoat.media.buildWaveform
import co.touchlab.kermit.Logger
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.FutureTask
import javax.sound.sampled.TargetDataLine
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Records with the [microphone] chosen for calls. */
internal class DesktopVoiceRecorder(private val microphone: () -> String?) : VoiceRecorder {
    private var line: TargetDataLine? = null
    private var result: FutureTask<Recording>? = null

    override fun start() {
        check(line == null) { "Recording already running" }
        val line = SoundDevices.openMicrophone(microphone())
        try {
            line.start()
            this.line = line
            result = FutureTask { record(line) }.also { thread(name = "voice recorder", isDaemon = true) { it.run() } }
        } catch (e: Exception) {
            line.close()
            this.line = null
            throw e
        }
    }

    override suspend fun finish(): Recording? {
        val result = result ?: return null
        return withContext(Dispatchers.IO) {
            // Reading then ends with what's left
            line?.stop()
            line?.close()
            line = null
            this@DesktopVoiceRecorder.result = null
            runCatching { result.get() }
                .onFailure { Logger.withTag("DesktopVoiceRecorder").w(it) { "Recording failed" } }
                .getOrNull()
        }
    }

    private fun record(line: TargetDataLine): Recording {
        val file = File.createTempFile("stoatmeal-voice", ".ogg")
        try {
            val loudness = mutableListOf<Int>()
            var millis = 0L
            OpusFile(file).use { opus ->
                val piece = ByteArray(opus.pieceBytes)
                while (line.isOpen && millis < VoiceRecorder.MAX_DURATION_MILLIS) {
                    val count = line.read(piece, 0, piece.size)
                    if (count <= 0) break
                    piece.fill(0, count)
                    opus.write(piece)
                    loudness += loudest(piece)
                    millis = loudness.size * (piece.size / 2) * 1000L / OUTPUT_RATE
                }
                opus.finish()
            }
            return Recording(
                bytes = file.readBytes(),
                mimeType = "audio/ogg",
                fileExtension = "ogg",
                durationMillis = millis,
                waveform = buildWaveform(loudness),
                isSilent = (loudness.maxOrNull() ?: 0) < VoiceRecorder.SILENCE_AMPLITUDE_THRESHOLD,
            )
        } finally {
            line.close()
            file.delete()
        }
    }

    private fun loudest(piece: ByteArray): Int {
        val samples = ByteBuffer.wrap(piece).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return (0 until samples.limit()).maxOf { abs(samples[it].toInt()) }
    }
}
