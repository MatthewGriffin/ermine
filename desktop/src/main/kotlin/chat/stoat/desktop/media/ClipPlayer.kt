package chat.stoat.desktop.media

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chat.stoat.composables.media.AudioPlaybacks
import chat.stoat.composables.media.ClosableAudioPlayback
import chat.stoat.desktop.voice.SoundDevices
import co.touchlab.kermit.Logger
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import javax.sound.sampled.SourceDataLine
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

private const val BYTES_PER_MILLI = 48 * 4

/** The names of uploads are in their addresses as they are, with spaces and everything. */
internal fun encodeFileName(url: String): String {
    val start = url.lastIndexOf('/') + 1
    return url.substring(0, start) + URLEncoder.encode(url.substring(start), Charsets.UTF_8).replace("+", "%20")
}

/** [speaker] is the name of the sound output to use. Null for the system's own choice. */
class ClipPlayers(private val speaker: () -> String?) : AudioPlaybacks {
    private val active = AtomicReference<ClipPlayer?>()

    /** For when something else is going to make sound. */
    fun pause() {
        active.get()?.pause()
    }

    override fun open(url: String, onUnplayable: () -> Unit): ClosableAudioPlayback =
        ClipPlayer(url, speaker, onUnplayable, onPlay = { player ->
            active.getAndSet(player)?.takeIf { it !== player }?.pause()
        })
}

private class ClipPlayer(
    private val url: String,
    private val speaker: () -> String?,
    private val onUnplayable: () -> Unit,
    private val onPlay: (ClipPlayer) -> Unit,
) : ClosableAudioPlayback {
    override var currentTimeMillis by mutableLongStateOf(0L)
        private set
    override var durationMillis by mutableLongStateOf(-1L)
        private set
    override var isPlaying by mutableStateOf(false)
        private set
    override var isBuffering by mutableStateOf(false)
        private set

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()

    // Guarded by the lock
    private var wantsToPlay = false
    private var seekTarget: Long? = null
    private var isClosed = false
    private var source: HttpSource? = null

    init {
        thread(name = "clip", isDaemon = true) { run() }
    }

    override fun togglePlayback() {
        val starts = lock.withLock {
            wantsToPlay = !wantsToPlay
            isBuffering = wantsToPlay
            changed.signalAll()
            wantsToPlay
        }
        if (starts) onPlay(this)
    }

    fun pause() = lock.withLock {
        wantsToPlay = false
        isBuffering = false
        changed.signalAll()
    }

    override fun seekTo(positionMillis: Long) = lock.withLock {
        seekTarget = positionMillis
        currentTimeMillis = positionMillis
        changed.signalAll()
    }

    override fun close() {
        lock.withLock {
            isClosed = true
            wantsToPlay = false
            changed.signalAll()
            source
        }?.close() // It may be waiting for data
    }

    private fun run() {
        while (true) {
            playUntilItFails()
            // The connection may be back when someone tries again
            lock.withLock {
                while (!wantsToPlay && !isClosed) changed.await()
                if (isClosed) return
            }
        }
    }

    private fun playUntilItFails() {
        val source = HttpSource(encodeFileName(url))
        lock.withLock {
            if (isClosed) return
            this.source = source
        }
        var decoder: AudioDecoder? = null
        var line: SourceDataLine? = null
        try {
            decoder = AudioDecoder(source)
            durationMillis = decoder.durationMillis
            // Nobody may ever play it
            source.disconnect()

            while (true) {
                val target = lock.withLock {
                    while (!wantsToPlay && seekTarget == null && !isClosed) {
                        if (line != null) break
                        changed.await()
                    }
                    if (isClosed) return
                    seekTarget.also { seekTarget = null }
                }
                if (target != null) {
                    line?.flush()
                    decoder.seek(target)
                }
                if (!lock.withLock { wantsToPlay }) {
                    // Let go of the speaker and the connection while it's paused
                    line?.run { drain(); close() }
                    line = null
                    isPlaying = false
                    source.disconnect()
                    if (target == null) currentTimeMillis = decoder.positionMillis
                    continue
                }

                val sound = decoder.read()
                val speakers = line ?: SoundDevices.openSpeaker(speaker()).also { it.start(); line = it }
                if (sound == null) {
                    speakers.drain()
                    decoder.seek(0)
                    lock.withLock { if (seekTarget == null) wantsToPlay = false }
                    currentTimeMillis = 0
                    continue
                }
                speakers.write(sound, 0, sound.size)
                lock.withLock {
                    if (wantsToPlay && seekTarget == null) {
                        isPlaying = true
                        isBuffering = false
                        val waiting = (speakers.bufferSize - speakers.available()) / BYTES_PER_MILLI
                        currentTimeMillis = (decoder.positionMillis - waiting).coerceAtLeast(0)
                    }
                }
            }
        } catch (e: Throwable) {
            val wasWanted = lock.withLock {
                if (isClosed) return
                if (seekTarget == null && currentTimeMillis > 0) seekTarget = currentTimeMillis
                wantsToPlay.also { wantsToPlay = false }
            }
            Logger.withTag("ClipPlayer").w(e) { "Can't play this" }
            if (wasWanted && decoder == null) onUnplayable()
        } finally {
            isPlaying = false
            isBuffering = false
            line?.close()
            decoder?.close() ?: source.close()
        }
    }
}
