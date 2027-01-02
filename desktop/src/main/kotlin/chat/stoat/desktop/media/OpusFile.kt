package chat.stoat.desktop.media

import java.io.Closeable
import java.io.File
import java.io.IOException
import org.bytedeco.ffmpeg.avcodec.AVCodecContext
import org.bytedeco.ffmpeg.avcodec.AVPacket
import org.bytedeco.ffmpeg.avformat.AVFormatContext
import org.bytedeco.ffmpeg.avformat.AVIOContext
import org.bytedeco.ffmpeg.avformat.AVStream
import org.bytedeco.ffmpeg.avutil.AVDictionary
import org.bytedeco.ffmpeg.avutil.AVFrame
import org.bytedeco.ffmpeg.global.avcodec.AV_CODEC_FLAG_GLOBAL_HEADER
import org.bytedeco.ffmpeg.global.avcodec.av_packet_alloc
import org.bytedeco.ffmpeg.global.avcodec.av_packet_free
import org.bytedeco.ffmpeg.global.avcodec.av_packet_rescale_ts
import org.bytedeco.ffmpeg.global.avcodec.avcodec_alloc_context3
import org.bytedeco.ffmpeg.global.avcodec.avcodec_find_encoder_by_name
import org.bytedeco.ffmpeg.global.avcodec.avcodec_free_context
import org.bytedeco.ffmpeg.global.avcodec.avcodec_open2
import org.bytedeco.ffmpeg.global.avcodec.avcodec_parameters_from_context
import org.bytedeco.ffmpeg.global.avcodec.avcodec_receive_packet
import org.bytedeco.ffmpeg.global.avcodec.avcodec_send_frame
import org.bytedeco.ffmpeg.global.avformat.AVIO_FLAG_WRITE
import org.bytedeco.ffmpeg.global.avformat.av_interleaved_write_frame
import org.bytedeco.ffmpeg.global.avformat.av_write_trailer
import org.bytedeco.ffmpeg.global.avformat.avformat_alloc_output_context2
import org.bytedeco.ffmpeg.global.avformat.avformat_free_context
import org.bytedeco.ffmpeg.global.avformat.avformat_new_stream
import org.bytedeco.ffmpeg.global.avformat.avformat_write_header
import org.bytedeco.ffmpeg.global.avformat.avio_closep
import org.bytedeco.ffmpeg.global.avformat.avio_open
import org.bytedeco.ffmpeg.global.avutil.AV_SAMPLE_FMT_S16
import org.bytedeco.ffmpeg.global.avutil.av_channel_layout_copy
import org.bytedeco.ffmpeg.global.avutil.av_channel_layout_default
import org.bytedeco.ffmpeg.global.avutil.av_frame_alloc
import org.bytedeco.ffmpeg.global.avutil.av_frame_free
import org.bytedeco.ffmpeg.global.avutil.av_frame_get_buffer
import org.bytedeco.ffmpeg.global.avutil.av_frame_make_writable
import org.bytedeco.ffmpeg.global.avutil.av_make_q

/** Writes mono sound of 48 kHz in 16 bits to [file], in the same form as Stoatmeal on Android. */
internal class OpusFile(file: File) : Closeable {
    private val output = AVFormatContext(null)
    private var coder: AVCodecContext? = null
    private var stream: AVStream? = null
    private var frame: AVFrame? = null
    private var packet: AVPacket? = null
    private var samples = 0L

    init {
        try {
            check(avformat_alloc_output_context2(output, null, "ogg", file.path), "Can't make a sound file")
            val codec = avcodec_find_encoder_by_name("libopus") ?: throw IOException("Opus is missing")
            val rate = av_make_q(1, OUTPUT_RATE)
            val coder = avcodec_alloc_context3(codec).also { coder = it }
            coder.bit_rate(BIT_RATE)
            coder.sample_rate(OUTPUT_RATE)
            coder.sample_fmt(AV_SAMPLE_FMT_S16)
            av_channel_layout_default(coder.ch_layout(), 1)
            coder.time_base(rate)
            coder.flags(coder.flags() or AV_CODEC_FLAG_GLOBAL_HEADER)
            check(avcodec_open2(coder, codec, null as AVDictionary?), "Can't compress the sound")

            val stream = avformat_new_stream(output, codec).also { stream = it }
            check(avcodec_parameters_from_context(stream.codecpar(), coder), "Can't describe the sound")
            stream.time_base(rate)
            val io = AVIOContext(null)
            check(avio_open(io, file.path, AVIO_FLAG_WRITE), "Can't write the file")
            output.pb(io)
            check(avformat_write_header(output, null as AVDictionary?), "Can't write the file")

            packet = av_packet_alloc()
            frame = av_frame_alloc().also {
                it.format(AV_SAMPLE_FMT_S16)
                it.sample_rate(OUTPUT_RATE)
                it.nb_samples(coder.frame_size())
                check(av_channel_layout_copy(it.ch_layout(), coder.ch_layout()), "Can't describe the sound")
                check(av_frame_get_buffer(it, 0), "Not enough memory")
            }
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    /** What [write] takes, in bytes. */
    val pieceBytes = frame!!.nb_samples() * 2

    fun write(piece: ByteArray) {
        val frame = checkNotNull(frame) { "Closed" }
        require(piece.size == pieceBytes)
        check(av_frame_make_writable(frame), "Not enough memory")
        frame.data(0).put(piece, 0, piece.size)
        frame.pts(samples)
        samples += frame.nb_samples()
        send(frame)
    }

    /** Without this, the file isn't complete. */
    fun finish() {
        send(null)
        check(av_write_trailer(output), "Can't finish the file")
    }

    private fun send(frame: AVFrame?) {
        check(avcodec_send_frame(coder, frame), "Can't compress the sound")
        // Ends when it wants more, or after the last one
        while (avcodec_receive_packet(coder, packet) >= 0) {
            av_packet_rescale_ts(packet, coder!!.time_base(), stream!!.time_base())
            packet!!.stream_index(0)
            check(av_interleaved_write_frame(output, packet), "Can't write the file")
        }
    }

    override fun close() {
        packet?.let { av_packet_free(it) }
        packet = null
        frame?.let { av_frame_free(it) }
        frame = null
        coder?.let { avcodec_free_context(it) }
        coder = null
        stream = null
        if (!output.isNull) {
            output.pb()?.let { avio_closep(it) }
            output.pb(null)
            avformat_free_context(output)
            output.setNull()
        }
    }

    private companion object {
        const val BIT_RATE = 32_000L
    }
}
