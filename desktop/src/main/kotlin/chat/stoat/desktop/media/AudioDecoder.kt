package chat.stoat.desktop.media

import org.bytedeco.ffmpeg.avcodec.AVCodec
import org.bytedeco.ffmpeg.avcodec.AVCodecContext
import org.bytedeco.ffmpeg.avformat.AVFormatContext
import org.bytedeco.ffmpeg.avformat.AVIOContext
import org.bytedeco.ffmpeg.avformat.Read_packet_Pointer_BytePointer_int
import org.bytedeco.ffmpeg.avformat.Seek_Pointer_long_int
import org.bytedeco.ffmpeg.avutil.AVChannelLayout
import org.bytedeco.ffmpeg.avutil.AVDictionary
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
import org.bytedeco.ffmpeg.global.avformat.AVSEEK_SIZE
import org.bytedeco.ffmpeg.global.avformat.AVSEEK_FLAG_BACKWARD
import org.bytedeco.ffmpeg.global.avformat.av_find_best_stream
import org.bytedeco.ffmpeg.global.avformat.av_read_frame
import org.bytedeco.ffmpeg.global.avformat.av_seek_frame
import org.bytedeco.ffmpeg.global.avformat.avformat_alloc_context
import org.bytedeco.ffmpeg.global.avformat.avformat_close_input
import org.bytedeco.ffmpeg.global.avformat.avformat_find_stream_info
import org.bytedeco.ffmpeg.global.avformat.avformat_open_input
import org.bytedeco.ffmpeg.global.avformat.avio_alloc_context
import org.bytedeco.ffmpeg.global.avformat.avio_context_free
import org.bytedeco.ffmpeg.global.avutil.AVERROR_EOF
import org.bytedeco.ffmpeg.global.avutil.AVMEDIA_TYPE_AUDIO
import org.bytedeco.ffmpeg.global.avutil.AV_LOG_QUIET
import org.bytedeco.ffmpeg.global.avutil.AV_NOPTS_VALUE
import org.bytedeco.ffmpeg.global.avutil.AV_SAMPLE_FMT_S16
import org.bytedeco.ffmpeg.global.avutil.av_channel_layout_default
import org.bytedeco.ffmpeg.global.avutil.av_dict_free
import org.bytedeco.ffmpeg.global.avutil.av_dict_set
import org.bytedeco.ffmpeg.global.avutil.av_frame_alloc
import org.bytedeco.ffmpeg.global.avutil.av_frame_free
import org.bytedeco.ffmpeg.global.avutil.av_free
import org.bytedeco.ffmpeg.global.avutil.av_log_set_level
import org.bytedeco.ffmpeg.global.avutil.av_malloc
import org.bytedeco.ffmpeg.global.swresample.swr_alloc_set_opts2
import org.bytedeco.ffmpeg.global.swresample.swr_convert
import org.bytedeco.ffmpeg.global.swresample.swr_free
import org.bytedeco.ffmpeg.global.swresample.swr_init
import org.bytedeco.ffmpeg.swresample.SwrContext
import org.bytedeco.javacpp.BytePointer
import org.bytedeco.javacpp.LongPointer
import org.bytedeco.javacpp.Pointer
import org.bytedeco.javacpp.PointerPointer
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

private const val IO_BUFFER = 32 * 1024
private const val OUTPUT_RATE = 48_000
private const val OUTPUT_FRAME_BYTES = 4

/**
 * What people send each other. The rest stays out, as some formats, such as playlists, make FFmpeg
 * open other files and addresses.
 */
private const val FORMATS = "mp3,mov,mp4,m4a,3gp,3g2,mj2,ogg,wav,w64,flac,matroska,webm,aac,aiff,amr,caf,asf,ac3,eac3,ape,wv,au"

/** Turns any common audio file into 16-bit stereo at 48 kHz. Not for use by several threads at once. */
internal class AudioDecoder(private val source: ByteSource) : Closeable {
    private val bytes = ByteArray(IO_BUFFER)
    private var place = 0L

    private val id = LongPointer(1L).put(nextId.incrementAndGet()).also { open[it.get()] = this }

    private fun readInto(into: BytePointer, length: Int): Int {
        val read = source.read(bytes, minOf(length, bytes.size))
        if (read <= 0) return AVERROR_EOF()
        into.put(bytes, 0, read)
        place += read
        return read
    }

    private fun goTo(offset: Long, whence: Int): Long {
        if (whence and AVSEEK_SIZE != 0) return source.size.takeIf { it >= 0 } ?: IO_ERROR.toLong()
        val target = when (whence and 0xffff) {
            0 -> offset
            1 -> place + offset
            2 -> if (source.size >= 0) source.size + offset else return IO_ERROR.toLong()
            else -> return IO_ERROR.toLong()
        }
        if (target < 0) return IO_ERROR.toLong()
        source.seek(target)
        place = target
        return target
    }

    private var io: AVIOContext? = null
    private var format: AVFormatContext? = null
    private var codec: AVCodecContext? = null
    private var resampler: SwrContext? = null
    private var resamplerInput: Triple<Int, Int, Int>? = null
    private val packet = av_packet_alloc()
    private val frame = av_frame_alloc()
    private val stereo = AVChannelLayout().also { av_channel_layout_default(it, 2) }
    private var stream = -1
    private var secondsPerTick = 0.0
    private var startMillis = 0L
    private var isOgg = false
    private var skipUntil = 0L
    private var isDraining = false

    private class Piece(val sound: ByteArray, val millis: Double)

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
        av_log_set_level(AV_LOG_QUIET)
        val buffer = BytePointer(av_malloc(IO_BUFFER.toLong()))
        io = avio_alloc_context(buffer, IO_BUFFER, 0, id, reader, null, seeker)
        val context = avformat_alloc_context().also { it.pb(io) }
        val options = AVDictionary(null)
        av_dict_set(options, "format_whitelist", FORMATS, 0)
        val opened = avformat_open_input(context, null as String?, null, options)
        av_dict_free(options)
        check(opened, "Not a known audio file")
        format = context
        isOgg = context.iformat().name().string == "ogg"
        check(avformat_find_stream_info(context, null as PointerPointer<*>?), "Unreadable audio")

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

    private fun check(result: Int, problem: String) {
        if (result < 0) throw IOException("$problem ($result)")
    }

    fun seek(millis: Long) {
        val target = millis.coerceAtLeast(0)
        check(av_seek_frame(format, -1, (target + startMillis) * 1000, AVSEEK_FLAG_BACKWARD), "Can't go there")
        avcodec_flush_buffers(codec)
        freeResampler()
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
                return piece.sound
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
        val piece = Piece(convert() ?: return, frame.nb_samples() * 1000.0 / frame.sample_rate())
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

    private fun convert(): ByteArray? {
        val samples = frame.nb_samples()
        val rate = frame.sample_rate()
        val input = Triple(frame.format(), rate, frame.ch_layout().nb_channels())
        if (input != resamplerInput) {
            freeResampler()
            val layout = frame.ch_layout()
            if (layout.order() == 0) av_channel_layout_default(layout, layout.nb_channels())
            val new = SwrContext()
            check(
                swr_alloc_set_opts2(
                    new, stereo, AV_SAMPLE_FMT_S16, OUTPUT_RATE, layout, frame.format(), rate, 0, null,
                ),
                "Unknown kind of sound",
            )
            resampler = new
            check(swr_init(new), "Unknown kind of sound")
            resamplerInput = input
        }

        val room = (samples.toLong() * OUTPUT_RATE / rate).toInt() + 256
        BytePointer((room * OUTPUT_FRAME_BYTES).toLong()).use { out ->
            PointerPointer<BytePointer>(1L).use { outs ->
                outs.put(0, out)
                val converted = swr_convert(resampler, outs, room, frame.extended_data(), samples)
                check(converted, "Unreadable sound")
                if (converted == 0) return null
                return ByteArray(converted * OUTPUT_FRAME_BYTES).also { out.get(it) }
            }
        }
    }

    private fun freeResampler() {
        resampler?.let { swr_free(it) }
        resampler = null
        resamplerInput = null
    }

    override fun close() {
        freeResampler()
        codec?.let { avcodec_free_context(it) }
        codec = null
        format?.let { avformat_close_input(it) }
        format = null
        // FFmpeg may have replaced the buffer it was given
        io?.let {
            av_free(it.buffer())
            avio_context_free(it)
        }
        io = null
        av_packet_free(packet)
        av_frame_free(frame)
        open.remove(id.get())
        id.close()
        source.close()
    }

    private companion object {
        val nextId = AtomicLong()
        val open = ConcurrentHashMap<Long, AudioDecoder>()

        // For all decoders together, as there can only be ten of each of these. Exceptions mustn't get out.
        val reader = object : Read_packet_Pointer_BytePointer_int() {
            override fun call(opaque: Pointer, into: BytePointer, length: Int): Int =
                runCatching { open.getValue(LongPointer(opaque).get()).readInto(into, length) }.getOrDefault(IO_ERROR)
        }
        val seeker = object : Seek_Pointer_long_int() {
            override fun call(opaque: Pointer, offset: Long, whence: Int): Long =
                runCatching { open.getValue(LongPointer(opaque).get()).goTo(offset, whence) }
                    .getOrDefault(IO_ERROR.toLong())
        }

        const val IO_ERROR = -5
        const val DISCARD_ALL = 48
        const val GAP_MILLIS = 200
        const val LARGEST_OGG_PAGE = 65_307
    }
}
