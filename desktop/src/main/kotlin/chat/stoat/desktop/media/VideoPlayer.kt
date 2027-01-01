package chat.stoat.desktop.media

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chat.stoat.desktop.voice.Picture
import chat.stoat.desktop.voice.PictureFitter
import chat.stoat.desktop.voice.SoundDevices
import chat.stoat.platform.legalUrl
import co.touchlab.kermit.Logger
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import javax.sound.sampled.SourceDataLine
import kotlin.concurrent.thread
import kotlin.concurrent.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import org.bytedeco.ffmpeg.avcodec.AVPacket
import org.bytedeco.ffmpeg.global.avcodec.av_packet_alloc
import org.bytedeco.ffmpeg.global.avcodec.av_packet_free
import org.bytedeco.ffmpeg.global.avformat.AVSEEK_FLAG_BACKWARD
import org.bytedeco.ffmpeg.global.avformat.av_read_frame
import org.bytedeco.ffmpeg.global.avformat.av_seek_frame
import org.bytedeco.ffmpeg.global.avutil.AVERROR_EOF
import org.bytedeco.ffmpeg.global.avutil.AVMEDIA_TYPE_AUDIO
import org.bytedeco.ffmpeg.global.avutil.AVMEDIA_TYPE_VIDEO
import org.bytedeco.ffmpeg.global.avutil.AV_NOPTS_VALUE

/**
 * Plays the video at [url]. One thread reads the file, one plays its sound and one shows its pictures at the
 * time the sound has reached. Without sound they follow the clock.
 *
 * @param speaker the name of the sound output to use. Null for the system's own choice.
 * @param isLoop for moving pictures: silent, and starts over at the end.
 */
@Stable
class VideoPlayer(
    private val url: String,
    private val speaker: () -> String?,
    private val isLoop: Boolean = false,
) : AutoCloseable {
    val picture = MutableStateFlow<Picture?>(null)
    var currentTimeMillis by mutableLongStateOf(0L)
        private set
    var durationMillis by mutableLongStateOf(-1L)
        private set
    var isPlaying by mutableStateOf(true)
        private set
    var isBuffering by mutableStateOf(true)
        private set
    var hasFailed by mutableStateOf(false)
        private set
    var hasSound by mutableStateOf(false)
        private set
    var volume by mutableFloatStateOf(1f)

    /** How large it's shown, as larger pictures are only more work. */
    @Volatile
    var shownWidth = 1920

    @Volatile
    var shownHeight = 1080

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()

    /** Null at the end of the file. */
    private class Piece(val packet: AVPacket?, val millis: Long, val bytes: Int)

    /** Pieces that were read but not yet used. Everything in here is guarded by the lock. */
    private inner class Waiting {
        private val pieces = ArrayDeque<Piece>()
        var bytes = 0
            private set
        val millis get() = if (pieces.size < 2) 0 else pieces.last().millis - pieces.first().millis

        fun add(piece: Piece) {
            pieces += piece
            bytes += piece.bytes
            changed.signalAll()
        }

        fun clear() {
            pieces.forEach { it.packet?.let(::av_packet_free) }
            pieces.clear()
            bytes = 0
        }

        /** Waits for the next one. Null once [round] is over. */
        fun take(round: Int): Piece? {
            while (!isClosed && this@VideoPlayer.round == round) {
                pieces.removeFirstOrNull()?.let {
                    bytes -= it.bytes
                    changed.signalAll()
                    return it
                }
                changed.await()
            }
            return null
        }
    }

    // Guarded by the lock
    private val sounds = Waiting()
    private val pictures = Waiting()
    private var wantsToPlay = true
    private var seekTarget: Long? = null
    private var isClosed = false

    /** Goes up with every jump, which makes everything from before it worthless. */
    private var round = 0
    private var roundStart = 0L
    private var source: HttpSource? = null

    /** Where the sound that was handed to the speakers ends. Null before the first of a round. */
    private var writtenMillis: Long? = null
    private var line: SourceDataLine? = null
    private var isSilent = true

    /** For when there's no sound (left) to follow. */
    private var clockMillis = 0L
    private var clockSince: Long? = null

    /** Call once it's on screen: what's found out before that could get lost, as Compose wouldn't know this yet. */
    fun start() {
        thread(name = "video", isDaemon = true) { run() }
    }

    fun togglePlayback() = play(!lock.withLock { wantsToPlay })

    fun pause() = play(false)

    private fun play(wanted: Boolean) = lock.withLock {
        if (wantsToPlay == wanted) return
        // The clock stands still meanwhile
        clockSince?.takeIf { !wanted }?.let {
            clockMillis += (System.nanoTime() - it) / 1_000_000
            clockSince = null
        }
        wantsToPlay = wanted
        isPlaying = wanted
        line?.run { if (wanted) start() else stop() }
        changed.signalAll()
    }

    fun seekTo(millis: Long) = lock.withLock {
        seekTarget = millis.coerceAtLeast(0)
        currentTimeMillis = millis.coerceAtLeast(0)
        // Whoever is waiting for room in it goes on
        line?.flush()
        changed.signalAll()
    }

    override fun close() {
        lock.withLock {
            isClosed = true
            line?.run { stop(); flush() }
            changed.signalAll()
            source
        }?.close() // It may be waiting for data
    }

    /** How far it is. Null while that depends on sound that isn't there yet. */
    private fun now(): Long? {
        if (!isSilent) {
            val line = line ?: return null
            return writtenMillis?.let { it - (line.bufferSize - line.available()) / BYTES_PER_MILLI }
        }
        if (clockSince == null && wantsToPlay) clockSince = System.nanoTime()
        return clockMillis + (clockSince?.let { (System.nanoTime() - it) / 1_000_000 } ?: 0)
    }

    private fun setClock(millis: Long) {
        clockMillis = millis
        clockSince = null
    }

    private fun run() {
        val source = HttpSource(legalUrl(url))
        lock.withLock {
            if (isClosed) return
            this.source = source
        }
        var file: MediaFile? = null
        var seen: TrackDecoder? = null
        var heard: TrackDecoder? = null
        val workers = ArrayList<Thread>()
        try {
            file = MediaFile(source, VIDEO_FORMATS)
            val format = file.format
            seen = TrackDecoder(format, AVMEDIA_TYPE_VIDEO)
            heard = if (isLoop) null else runCatching { TrackDecoder(format, AVMEDIA_TYPE_AUDIO) }.getOrNull()
            for (i in 0 until format.nb_streams()) if (i != seen.index && i != heard?.index) format.streams(i).discard(DISCARD_ALL)
            durationMillis = if (format.duration() > 0) format.duration() / 1000 else -1
            hasSound = heard != null
            lock.withLock { isSilent = heard == null }
            workers += worker("video-pictures") { showPictures(seen) }
            if (heard != null) workers += worker("video-sound") { playSound(heard) }
            read(file, seen, heard, source)
        } catch (e: Throwable) {
            fail(e)
        } finally {
            lock.withLock {
                isClosed = true
                changed.signalAll()
            }
            workers.forEach { it.join() }
            lock.withLock {
                sounds.clear()
                pictures.clear()
            }
            seen?.close()
            heard?.close()
            file?.close() ?: source.close()
        }
    }

    private fun worker(name: String, work: () -> Unit) = thread(name = name, isDaemon = true) {
        runCatching(work).onFailure(::fail)
    }

    private fun fail(problem: Throwable) {
        val wasClosed = lock.withLock { isClosed.also { isClosed = true; changed.signalAll() } }
        if (wasClosed) return
        Logger.withTag("VideoPlayer").w(problem) { "Can't play this" }
        isPlaying = false
        isBuffering = false
        hasFailed = true
    }

    private fun read(file: MediaFile, seen: TrackDecoder, heard: TrackDecoder?, source: HttpSource) {
        var isAtEnd = false
        while (true) {
            var hasLetGo = false
            val target = lock.withLock {
                while (!isClosed && seekTarget == null && (isAtEnd || hasEnough(heard != null))) {
                    // The server may not like connections on which nothing happens
                    if (!wantsToPlay && !hasLetGo) {
                        hasLetGo = true
                        source.disconnect()
                    }
                    changed.await()
                }
                if (isClosed) return
                seekTarget.also { seekTarget = null }
            }
            if (target != null) {
                val start = if (file.format.start_time() == AV_NOPTS_VALUE) 0 else file.format.start_time()
                check(av_seek_frame(file.format, -1, target * 1000 + start, AVSEEK_FLAG_BACKWARD), "Can't go there")
                lock.withLock {
                    sounds.clear()
                    pictures.clear()
                    round++
                    roundStart = target
                    writtenMillis = null
                    isSilent = heard == null
                    setClock(target)
                    line?.flush()
                    isBuffering = true
                    changed.signalAll()
                }
                isAtEnd = false
            }

            val packet = av_packet_alloc()
            val result = av_read_frame(file.format, packet)
            if (result < 0) {
                av_packet_free(packet)
                // Show what there is of a file that ends too early
                if (result != AVERROR_EOF() && lock.withLock { isClosed }) return
                isAtEnd = true
                lock.withLock {
                    pictures.add(Piece(null, 0, 0))
                    sounds.add(Piece(null, 0, 0))
                }
                continue
            }
            val track = listOfNotNull(seen, heard).firstOrNull { it.index == packet.stream_index() }
            if (track == null) {
                av_packet_free(packet)
                continue
            }
            val time = packet.dts().takeIf { it != AV_NOPTS_VALUE } ?: packet.pts()
            val piece = Piece(packet, if (time == AV_NOPTS_VALUE) 0 else track.millis(time), packet.size())
            lock.withLock { (if (track === seen) pictures else sounds).add(piece) }
        }
    }

    /** Sound and pictures of the same moment can be a while apart in the file. */
    private fun hasEnough(needsSound: Boolean): Boolean =
        pictures.bytes + sounds.bytes > ENOUGH_BYTES ||
            (pictures.millis > ENOUGH_MILLIS && (!needsSound || isSilent || sounds.millis > ENOUGH_MILLIS))

    /** Runs [use] with each piece. Starts again with the next round when there is one. */
    private fun follow(pieces: Waiting, onRound: (start: Long) -> Unit, use: (AVPacket?, round: Int) -> Unit) {
        var round = lock.withLock { round }
        while (true) {
            val piece = lock.withLock { pieces.take(round) }
            if (piece == null) {
                val start = lock.withLock {
                    if (isClosed) return
                    round = this.round
                    roundStart
                }
                onRound(start)
                continue
            }
            try {
                use(piece.packet, round)
            } finally {
                piece.packet?.let(::av_packet_free)
            }
        }
    }

    private fun playSound(track: TrackDecoder) {
        val converter = SoundConverter()
        var skipUntil = 0L
        var next = 0L
        val speakers = runCatching { SoundDevices.openSpeaker(speaker(), SPEAKER_FRAMES) }.getOrNull()
        if (speakers == null) {
            // It can still be watched
            lock.withLock {
                isSilent = true
                setClock(currentTimeMillis)
                changed.signalAll()
            }
            return
        }
        try {
            lock.withLock {
                line = speakers
                if (wantsToPlay) speakers.start()
            }
            follow(sounds, onRound = { start ->
                track.reset()
                converter.reset()
                speakers.flush()
                skipUntil = start
                next = start
            }) { packet, round ->
                track.give(packet)
                while (track.hasNext()) {
                    val samples = converter.convert(track.frame) ?: continue
                    val start = track.frameMillis ?: next
                    next = start + samples.size / BYTES_PER_MILLI
                    if (next <= skipUntil) continue
                    val goesOn = lock.withLock {
                        while (!wantsToPlay && !isClosed && this.round == round) changed.await()
                        !isClosed && this.round == round && seekTarget == null
                    }
                    if (!goesOn) break
                    adjust(samples, volume)
                    speakers.write(samples, 0, samples.size)
                    lock.withLock { if (this.round == round && seekTarget == null) writtenMillis = next }
                }
                if (packet == null) {
                    if (lock.withLock { wantsToPlay && this.round == round && !isClosed }) speakers.drain()
                    lock.withLock {
                        // Some videos go on after their sound
                        if (this.round == round) {
                            isSilent = true
                            setClock(next)
                            changed.signalAll()
                        }
                    }
                }
            }
        } finally {
            lock.withLock { line = null }
            converter.reset()
            speakers.close()
        }
    }

    private fun adjust(samples: ByteArray, volume: Float) {
        if (volume >= 1f) return
        for (i in 0 until samples.size - 1 step 2) {
            val sample = (samples[i].toInt() and 0xff) or (samples[i + 1].toInt() shl 8)
            val quieter = (sample * volume * volume).toInt()
            samples[i] = quieter.toByte()
            samples[i + 1] = (quieter shr 8).toByte()
        }
    }

    private fun showPictures(track: TrackDecoder) {
        PictureFitter().use { fitter ->
            var skipUntil = 0L
            var isFirst = true
            var lastShown = 0L
            var next = 0L
            follow(pictures, onRound = { start ->
                track.reset()
                skipUntil = start
                next = start
                isFirst = true
            }) { packet, round ->
                track.give(packet)
                while (track.hasNext()) {
                    val time = track.frameMillis ?: next
                    val length = track.frame.duration().takeIf { it > 0 }?.let { track.millis(it) - track.millis(0) } ?: 33
                    next = time + length
                    if (next <= skipUntil) continue
                    // The first one is shown even while it's paused, so that people see where they are
                    val late = if (isFirst) 0 else waitFor(time, round) ?: break
                    if (late > LATE_MILLIS && System.nanoTime() - lastShown < LONGEST_GAP_NANOS) continue
                    fitter.maxWidth = shownWidth.coerceIn(16, MAX_SIDE)
                    fitter.maxHeight = shownHeight.coerceIn(16, MAX_SIDE)
                    if (track.rotation % 180 != 0) fitter.maxWidth = fitter.maxHeight.also { fitter.maxHeight = fitter.maxWidth }
                    picture.value = fitter.picture(track)
                    lastShown = System.nanoTime()
                    isFirst = false
                    lock.withLock {
                        if (this.round == round && seekTarget == null) {
                            currentTimeMillis = time.coerceAtLeast(0)
                            isBuffering = false
                        }
                    }
                }
                if (packet == null) {
                    waitFor(next, round) ?: return@follow
                    // From the start: at once for a moving picture, or when someone presses play
                    if (!isLoop) pause()
                    lock.withLock { if (this.round == round && seekTarget == null) seekTo(0) }
                }
            }
        }
    }

    /** Waits until [time], and returns how much later than that it is. Null if that won't come anymore. */
    private fun waitFor(time: Long, round: Int): Long? = lock.withLock {
        while (!isClosed && this.round == round && seekTarget == null) {
            val now = if (wantsToPlay) now() else null
            if (now != null && now >= time) return now - time
            val wait = if (now == null) 10 else (time - now).coerceAtMost(20)
            if (wantsToPlay) changed.await(wait, TimeUnit.MILLISECONDS) else changed.await()
        }
        null
    }

    private companion object {
        const val BYTES_PER_MILLI = 48 * 4
        const val SPEAKER_FRAMES = 20
        const val ENOUGH_MILLIS = 2_000
        const val ENOUGH_BYTES = 32 * 1024 * 1024
        const val LATE_MILLIS = 60
        const val LONGEST_GAP_NANOS = 300_000_000L
        const val DISCARD_ALL = 48
        const val MAX_SIDE = 3840
    }
}
