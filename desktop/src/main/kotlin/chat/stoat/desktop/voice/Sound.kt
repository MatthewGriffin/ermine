package chat.stoat.desktop.voice

import com.sun.jna.Memory
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.LockSupport
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.Line
import javax.sound.sampled.Mixer
import javax.sound.sampled.SourceDataLine
import javax.sound.sampled.TargetDataLine
import kotlin.concurrent.thread

internal const val SAMPLE_RATE = 48_000

/** All sound moves in pieces of 10 ms, as the echo canceller needs it. */
internal const val FRAME = SAMPLE_RATE / 100

/** The sound of one track, waiting to be played. Stereo. */
class Incoming {
    @Volatile
    var volume = 1f

    private val waiting = ArrayDeque<ShortArray>()
    private var playing = false

    @Synchronized
    fun add(frame: ShortArray) {
        waiting.addLast(frame)
        // The two ends run on different clocks. Rather skip a little than fall behind.
        if (waiting.size > MOST) repeat(waiting.size - START) { waiting.removeFirst() }
    }

    /** Null while there isn't enough to play without gaps. */
    @Synchronized
    fun next(): ShortArray? {
        if (!playing && waiting.size < START) return null
        return waiting.removeFirstOrNull().also { playing = it != null }
    }

    companion object {
        private const val START = 3
        private const val MOST = 12
    }
}

/** Adds up what plays at the same time. Loud parts are capped rather than wrapping around. */
internal fun mix(tracks: Collection<Incoming>, into: ShortArray) {
    val sum = FloatArray(into.size)
    for (track in tracks) {
        val frame = track.next() ?: continue
        val volume = track.volume
        if (volume > 0f) for (i in 0 until minOf(sum.size, frame.size)) sum[i] += frame[i] * volume
    }
    for (i in into.indices) into[i] = sum[i].coerceIn(-32768f, 32767f).toInt().toShort()
}

/** A short sound that plays once. */
class Clip(private val samples: ShortArray) {
    private var position = 0

    /** False once it's over. */
    fun addTo(frame: ShortArray): Boolean {
        val count = minOf(frame.size, samples.size - position)
        for (i in 0 until count) {
            frame[i] = (frame[i] + samples[position + i]).coerceIn(-32768, 32767).toShort()
        }
        position += count
        return position < samples.size
    }

    companion object {
        /** Reads a 48 kHz 16-bit WAV file, or fails. [channels] is what comes out. */
        fun read(wav: ByteArray, channels: Int): ShortArray = AudioSystem.getAudioInputStream(wav.inputStream()).use { input ->
            AudioSystem.getAudioInputStream(format(channels), input).use { it.readAllBytes() }
        }.let { bytes -> ShortArray(bytes.size / 2) { ((bytes[it * 2 + 1].toInt() shl 8) or (bytes[it * 2].toInt() and 255)).toShort() } }
    }
}

private fun ShortArray.toBytes(into: ByteArray) {
    for (i in indices) {
        into[i * 2] = this[i].toByte()
        into[i * 2 + 1] = (this[i].toInt() shr 8).toByte()
    }
}

private fun format(channels: Int) = AudioFormat(SAMPLE_RATE.toFloat(), 16, channels, true, false)

/** Microphones and speakers, by the names the system gives them. */
object SoundDevices {
    private fun names(line: DataLine.Info): List<String> = AudioSystem.getMixerInfo()
        .filter { info -> runCatching { AudioSystem.getMixer(info).isLineSupported(line) }.getOrDefault(false) }
        .map(Mixer.Info::getName)
        // Linux lists its own choice too
        .filterNot { it.startsWith("default ") }
        .distinct()

    fun microphones() = names(DataLine.Info(TargetDataLine::class.java, format(1)))
    fun speakers() = names(DataLine.Info(SourceDataLine::class.java, format(2)))

    internal fun openMicrophone(name: String?): TargetDataLine =
        open(name, DataLine.Info(TargetDataLine::class.java, format(1))) { line ->
            (line as TargetDataLine).apply { open(format(1), FRAME * 2 * 4) }
        }

    internal fun openSpeaker(name: String?, frames: Int = SPEAKER_FRAMES): SourceDataLine =
        open(name, DataLine.Info(SourceDataLine::class.java, format(2))) { line ->
            (line as SourceDataLine).apply { open(format(2), FRAME * 4 * frames) }
        }

    /** The system's own choice if [name] can't be used, for instance because it was unplugged. */
    private fun <T> open(name: String?, line: DataLine.Info, open: (Line) -> T): T {
        AudioSystem.getMixerInfo().firstOrNull { it.name == name }?.let { info ->
            runCatching { return open(AudioSystem.getMixer(info).getLine(line)) }
        }
        return open(AudioSystem.getLine(line))
    }

    internal const val SPEAKER_FRAMES = 5
}

/**
 * Plays [tracks] and records the microphone, without the echo of one in the other. [send] gets 10 ms
 * of mono sound at a time and must be done with it when it returns.
 */
class CallSound(private val send: (Memory) -> Unit) {
    val tracks = ConcurrentHashMap<String, Incoming>()

    /** Stereo sounds for this person only, such as someone joining. */
    private val clips = ConcurrentHashMap.newKeySet<Clip>()

    /** A mono sound that everyone in the call hears. */
    @Volatile
    var shared: Clip? = null

    @Volatile
    var isDeafened = false

    /** The microphone is closed while muted, so the system shows that nothing is listening. */
    @Volatile
    var isMuted = false

    /** Null for the system's own choice. Changes apply right away. */
    @Volatile
    var microphone: String? = null

    @Volatile
    var speaker: String? = null

    @Volatile
    var microphoneFailed = false
        private set

    @Volatile
    private var running = false
    private var apm = 0L
    private var threads = emptyList<Thread>()

    fun stopClips() = clips.clear()

    fun play(clip: Clip) {
        if (running) clips += clip
    }

    fun start() {
        apm = checkNotNull(
            CallEngine.request(EngineRequest(newApm = EngineRequest.NewApm(true, true, true, true))).newApm
        ).item.handle.id
        CallEngine.request(EngineRequest(apmDelay = EngineRequest.ApmDelay(apm, SPEAKER_FRAMES_MS)))
        running = true
        threads = listOf(
            thread(name = "call-speaker", isDaemon = true, priority = Thread.MAX_PRIORITY) { play() },
            thread(name = "call-microphone", isDaemon = true, priority = Thread.MAX_PRIORITY) { record() },
        )
    }

    fun stop() {
        if (!running) return
        running = false
        threads.forEach { it.join(1_000) }
        // A thread stuck in a sound driver may still use it
        if (threads.none { it.isAlive }) CallEngine.release(apm)
    }

    private fun play() {
        val sound = ShortArray(FRAME * 2)
        val bytes = ByteArray(sound.size * 2)
        val forEcho = Memory(bytes.size.toLong())
        var line: SourceDataLine? = null
        var name: String? = null
        var retryAt = 0L
        try {
            while (running) {
                if (line != null && name != speaker) {
                    line.close()
                    line = null
                    retryAt = 0
                }
                if (line == null && System.nanoTime() >= retryAt) {
                    name = speaker
                    line = runCatching { SoundDevices.openSpeaker(name).apply { start() } }.getOrNull()
                    retryAt = System.nanoTime() + RETRY_NANOS
                }
                mix(tracks.values, sound)
                if (isDeafened) sound.fill(0)
                clips.removeIf { !it.addTo(sound) }
                sound.toBytes(bytes)
                forEcho.write(0, bytes, 0, bytes.size)
                CallEngine.request(
                    EngineRequest(apmProcessReverse = EngineRequest.ApmProcess(apm, address(forEcho), bytes.size, SAMPLE_RATE, 2))
                )
                val open = line
                // Without a speaker, keep the same pace
                if (open == null) {
                    LockSupport.parkNanos(FRAME_NANOS)
                } else if (open.write(bytes, 0, bytes.size) < bytes.size) {
                    open.close()
                    line = null
                }
            }
        } finally {
            line?.close()
        }
    }

    private fun record() {
        val bytes = ByteArray(FRAME * 2)
        val frame = Memory(bytes.size.toLong())
        var line: TargetDataLine? = null
        var name: String? = null
        try {
            while (running) {
                if (line != null && (isMuted || name != microphone)) {
                    line.close()
                    line = null
                }
                if (isMuted) {
                    shared = null
                    LockSupport.parkNanos(FRAME_NANOS)
                    continue
                }
                if (line == null) {
                    name = microphone
                    line = runCatching { SoundDevices.openMicrophone(name).apply { start() } }.getOrNull()
                    microphoneFailed = line == null
                    if (line == null) {
                        LockSupport.parkNanos(RETRY_NANOS / 4)
                        continue
                    }
                }
                if (line.read(bytes, 0, bytes.size) < bytes.size) {
                    line.close()
                    line = null
                    continue
                }
                frame.write(0, bytes, 0, bytes.size)
                CallEngine.request(
                    EngineRequest(apmProcess = EngineRequest.ApmProcess(apm, address(frame), bytes.size, SAMPLE_RATE, 1))
                )
                shared?.let { clip ->
                    val samples = frame.getShortArray(0, FRAME)
                    if (!clip.addTo(samples)) shared = null
                    frame.write(0, samples, 0, FRAME)
                }
                send(frame)
            }
        } finally {
            line?.close()
        }
    }

    companion object {
        private const val FRAME_NANOS = 10_000_000L
        private const val RETRY_NANOS = 2_000_000_000L
        private const val SPEAKER_FRAMES_MS = SoundDevices.SPEAKER_FRAMES * 10
    }
}

internal fun address(memory: com.sun.jna.Pointer) = com.sun.jna.Pointer.nativeValue(memory)
