package chat.stoat.desktop.media

import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import org.bytedeco.ffmpeg.avformat.AVFormatContext
import org.bytedeco.ffmpeg.avformat.AVIOContext
import org.bytedeco.ffmpeg.avformat.Read_packet_Pointer_BytePointer_int
import org.bytedeco.ffmpeg.avformat.Seek_Pointer_long_int
import org.bytedeco.ffmpeg.avutil.AVChannelLayout
import org.bytedeco.ffmpeg.avutil.AVDictionary
import org.bytedeco.ffmpeg.avutil.AVFrame
import org.bytedeco.ffmpeg.global.avformat.AVSEEK_SIZE
import org.bytedeco.ffmpeg.global.avformat.avformat_alloc_context
import org.bytedeco.ffmpeg.global.avformat.avformat_close_input
import org.bytedeco.ffmpeg.global.avformat.avformat_find_stream_info
import org.bytedeco.ffmpeg.global.avformat.avformat_open_input
import org.bytedeco.ffmpeg.global.avformat.avio_alloc_context
import org.bytedeco.ffmpeg.global.avformat.avio_context_free
import org.bytedeco.ffmpeg.global.avutil.AVERROR_EOF
import org.bytedeco.ffmpeg.global.avutil.AV_LOG_QUIET
import org.bytedeco.ffmpeg.global.avutil.AV_SAMPLE_FMT_S16
import org.bytedeco.ffmpeg.global.avutil.av_channel_layout_default
import org.bytedeco.ffmpeg.global.avutil.av_dict_free
import org.bytedeco.ffmpeg.global.avutil.av_dict_set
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

private const val IO_BUFFER = 32 * 1024
private const val IO_ERROR = -5
internal const val OUTPUT_RATE = 48_000
private const val OUTPUT_FRAME_BYTES = 4

internal fun check(result: Int, problem: String) {
    if (result < 0) throw IOException("$problem ($result)")
}

/** Lets FFmpeg read [source], which this closes. [formats] are the kinds of file it may be. */
internal class MediaFile(private val source: ByteSource, formats: String) : Closeable {
    private val bytes = ByteArray(IO_BUFFER)
    private var place = 0L
    private val id = LongPointer(1L).put(nextId.incrementAndGet()).also { open[it.get()] = this }
    private var io: AVIOContext? = null
    private var opened: AVFormatContext? = null
    val format get() = checkNotNull(opened) { "Closed" }

    init {
        try {
            av_log_set_level(AV_LOG_QUIET)
            io = avio_alloc_context(BytePointer(av_malloc(IO_BUFFER.toLong())), IO_BUFFER, 0, id, reader, null, seeker)
            val context = avformat_alloc_context().also { it.pb(io) }
            val options = AVDictionary(null)
            av_dict_set(options, "format_whitelist", formats, 0)
            // This also frees the context if it fails
            val result = avformat_open_input(context, null as String?, null, options)
            av_dict_free(options)
            check(result, "Not a known kind of file")
            opened = context
            check(avformat_find_stream_info(context, null as PointerPointer<*>?), "Unreadable file")
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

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

    override fun close() {
        opened?.let { avformat_close_input(it) }
        opened = null
        // FFmpeg may have replaced the buffer it was given
        io?.let {
            av_free(it.buffer())
            avio_context_free(it)
        }
        io = null
        open.remove(id.get())
        id.close()
        source.close()
    }

    private companion object {
        val nextId = AtomicLong()
        val open = ConcurrentHashMap<Long, MediaFile>()

        // For all files together, as there can only be ten of each of these. Exceptions mustn't get out.
        val reader = object : Read_packet_Pointer_BytePointer_int() {
            override fun call(opaque: Pointer, into: BytePointer, length: Int): Int =
                runCatching { open.getValue(LongPointer(opaque).get()).readInto(into, length) }.getOrDefault(IO_ERROR)
        }
        val seeker = object : Seek_Pointer_long_int() {
            override fun call(opaque: Pointer, offset: Long, whence: Int): Long =
                runCatching { open.getValue(LongPointer(opaque).get()).goTo(offset, whence) }
                    .getOrDefault(IO_ERROR.toLong())
        }
    }
}

/** Turns decoded sound of any kind into 16-bit stereo at 48 kHz. */
internal class SoundConverter {
    private val stereo = AVChannelLayout().also { av_channel_layout_default(it, 2) }
    private var resampler: SwrContext? = null
    private var input: Triple<Int, Int, Int>? = null

    fun convert(frame: AVFrame): ByteArray? {
        val samples = frame.nb_samples()
        val rate = frame.sample_rate()
        val kind = Triple(frame.format(), rate, frame.ch_layout().nb_channels())
        if (kind != input) {
            reset()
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
            input = kind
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

    /** Before sound from elsewhere in the file, and when done. */
    fun reset() {
        resampler?.let { swr_free(it) }
        resampler = null
        input = null
    }
}
