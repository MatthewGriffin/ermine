package chat.stoat.desktop.media

import org.bytedeco.ffmpeg.avcodec.AVCodec
import org.bytedeco.ffmpeg.avcodec.AVCodecContext
import org.bytedeco.ffmpeg.global.avcodec.av_packet_alloc
import org.bytedeco.ffmpeg.global.avcodec.av_packet_free
import org.bytedeco.ffmpeg.global.avcodec.av_packet_unref
import org.bytedeco.ffmpeg.global.avcodec.avcodec_alloc_context3
import org.bytedeco.ffmpeg.global.avcodec.avcodec_flush_buffers
import org.bytedeco.ffmpeg.global.avcodec.avcodec_free_context
import org.bytedeco.ffmpeg.global.avcodec.avcodec_open2
import org.bytedeco.ffmpeg.global.avcodec.avcodec_parameters_to_context
import org.bytedeco.ffmpeg.global.avcodec.avcodec_receive_frame
import org.bytedeco.ffmpeg.global.avcodec.avcodec_send_packet
import org.bytedeco.ffmpeg.global.avformat.AVSEEK_FLAG_BACKWARD
import org.bytedeco.ffmpeg.global.avformat.av_find_best_stream
import org.bytedeco.ffmpeg.global.avformat.av_read_frame
import org.bytedeco.ffmpeg.global.avformat.av_seek_frame
import org.bytedeco.ffmpeg.global.avutil.AVERROR_EOF
import org.bytedeco.ffmpeg.global.avutil.AVMEDIA_TYPE_AUDIO
import org.bytedeco.ffmpeg.global.avutil.AV_NOPTS_VALUE
import org.bytedeco.ffmpeg.global.avutil.av_frame_alloc
import org.bytedeco.ffmpeg.global.avutil.av_frame_free
import org.bytedeco.javacpp.PointerPointer
import java.io.Closeable
import java.io.IOException

/**
 * What people send each other. The rest stays out, as some formats, such as playlists, make FFmpeg
 * open other files and addresses.
 */
private const val FORMATS = "mp3,mov,mp4,m4a,3gp,3g2,mj2,ogg,wav,w64,flac,matroska,webm,aac,aiff,amr,caf,asf,ac3,eac3,ape,wv,au"

/** Turns any common audio file into 16-bit stereo at 48 kHz. Not for use by several threads at once. */
internal class AudioDecoder(private val source: ByteSource) : Closeable {
    private val file = MediaFile(source, FORMATS)
    private val format = file.format
    private var codec: AVCodecContext? = null
    private val sound = SoundConverter()
    private val packet = av_packet_alloc()
    private val frame = av_frame_alloc()
    private var stream = -1
    private var secondsPerTick = 0.0
    private var startMillis = 0L
    private var isOgg = false
    private var skipUntil = 0L
    private var isDraining = false

    private class Piece(val samples: ByteArray, val millis: Double)

    /** After a jump, until the file tells where that led. Ogg only does so once in a while. */
    private var isLost = false
    private val unplaced = ArrayList<Piece>()

    /** Where in the file the sound begins, and where it went on after a jump. */
    private var beginning = -1L
    private var entered = -1L

    /**
     * Set after jumping into the last page of an Ogg file, where FFmpeg makes the times up.
     * It's short, so its place can be counted back from the end.
     */
    private var hasWrongTimes = false
    private val ready = ArrayDeque<Piece>()

    /** Negative if the file doesn't say. */
    var durationMillis = -1L
        private set

    /** Where the sound that [read] returns next starts. */
    val positionMillis get() = exactMillis.toLong()
    private var exactMillis = 0.0

    init {
        try {
            start()
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    private fun start() {
        val context = format
        isOgg = context.iformat().name().string == "ogg"

        val decoder = AVCodec(null)
        stream = av_find_best_stream(context, AVMEDIA_TYPE_AUDIO, -1, -1, decoder, 0)
        check(stream, "No audio in it")
        val track = context.streams(stream)
        for (i in 0 until context.nb_streams()) if (i != stream) context.streams(i).discard(DISCARD_ALL)
        secondsPerTick = track.time_base().num().toDouble() / track.time_base().den()
        startMillis = if (track.start_time() == AV_NOPTS_VALUE) 0 else millis(track.start_time())
        durationMillis = when {
            context.duration() > 0 -> context.duration() / 1000
            track.duration() > 0 -> millis(track.duration())
            else -> -1
        }
        codec = avcodec_alloc_context3(decoder).also {
            check(avcodec_parameters_to_context(it, track.codecpar()), "Unreadable audio")
            check(avcodec_open2(it, decoder, null as PointerPointer<*>?), "Unreadable audio")
        }
    }

    private fun millis(ticks: Long) = (ticks * secondsPerTick * 1000).toLong()

    fun seek(millis: Long) {
        val target = millis.coerceAtLeast(0)
        check(av_seek_frame(format, -1, (target + startMillis) * 1000, AVSEEK_FLAG_BACKWARD), "Can't go there")
        avcodec_flush_buffers(codec)
        sound.reset()
        isDraining = false
        skipUntil = target
        exactMillis = target.toDouble()
        isLost = true
        hasWrongTimes = false
        entered = -1
        unplaced.clear()
        ready.clear()
    }

    /** The next piece of sound, or null at the end. */
    fun read(): ByteArray? {
        while (true) {
            ready.removeFirstOrNull()?.let { piece ->
                exactMillis += piece.millis
                return piece.samples
            }
            val received = avcodec_receive_frame(codec, frame)
            if (received >= 0) {
                place()
                continue
            }
            if (isDraining) {
                if (unplaced.isEmpty()) return null
                val length = unplaced.sumOf { it.millis }.toLong()
                found(if (durationMillis > 0) durationMillis - length else positionMillis)
                continue
            }
            val next = av_read_frame(format, packet)
            if (next < 0) {
                if (next != AVERROR_EOF()) throw IOException("The audio stopped early ($next)")
                isDraining = true
                avcodec_send_packet(codec, null)
                continue
            }
            // A damaged piece is left out
            if (packet.stream_index() == stream) {
                if (beginning < 0) beginning = packet.pos()
                if (entered < 0) entered = packet.pos()
                avcodec_send_packet(codec, packet)
            }
            av_packet_unref(packet)
        }
    }

    /** Works out when the sound in [frame] is heard. */
    private fun place() {
        val time = frame.best_effort_timestamp()
        if (isLost && isOgg && entered > beginning && durationMillis > 0) {
            hasWrongTimes = source.size >= 0 && entered >= source.size - LARGEST_OGG_PAGE
        }
        val start = if (time == AV_NOPTS_VALUE || hasWrongTimes) null else millis(time) - startMillis
        val piece = Piece(sound.convert(frame) ?: return, frame.nb_samples() * 1000.0 / frame.sample_rate())
        when {
            start != null && (isLost || start > positionMillis + GAP_MILLIS) -> {
                val before = unplaced.sumOf { it.millis }.toLong()
                unplaced += piece
                found(start - before)
            }

            isLost -> unplaced += piece
            else -> ready += piece
        }
    }

    /** What's been waiting starts at [start]. Files can only be entered before the wanted place, so some is left out. */
    private fun found(start: Long) {
        var at = start.toDouble()
        unplaced.forEach { piece ->
            at += piece.millis
            if (at > skipUntil) {
                if (ready.isEmpty()) exactMillis = at - piece.millis
                ready += piece
            }
        }
        unplaced.clear()
        isLost = false
    }

    override fun close() {
        sound.reset()
        codec?.let { avcodec_free_context(it) }
        codec = null
        av_packet_free(packet)
        av_frame_free(frame)
        file.close()
    }

    private companion object {
        const val DISCARD_ALL = 48
        const val GAP_MILLIS = 200
        const val LARGEST_OGG_PAGE = 65_307
    }
}
