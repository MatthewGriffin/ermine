package chat.stoat.desktop.media

import chat.stoat.desktop.voice.Picture
import chat.stoat.desktop.voice.PictureFitter
import java.io.Closeable
import java.io.IOException
import kotlin.math.roundToInt
import org.bytedeco.ffmpeg.avcodec.AVCodec
import org.bytedeco.ffmpeg.avcodec.AVCodecContext
import org.bytedeco.ffmpeg.avcodec.AVPacket
import org.bytedeco.ffmpeg.avformat.AVFormatContext
import org.bytedeco.ffmpeg.avformat.AVStream
import org.bytedeco.ffmpeg.avutil.AVFrame
import org.bytedeco.ffmpeg.global.avcodec.AV_PKT_DATA_DISPLAYMATRIX
import org.bytedeco.ffmpeg.global.avcodec.av_packet_alloc
import org.bytedeco.ffmpeg.global.avcodec.av_packet_free
import org.bytedeco.ffmpeg.global.avcodec.av_packet_side_data_get
import org.bytedeco.ffmpeg.global.avcodec.av_packet_unref
import org.bytedeco.ffmpeg.global.avcodec.avcodec_alloc_context3
import org.bytedeco.ffmpeg.global.avcodec.avcodec_flush_buffers
import org.bytedeco.ffmpeg.global.avcodec.avcodec_free_context
import org.bytedeco.ffmpeg.global.avcodec.avcodec_open2
import org.bytedeco.ffmpeg.global.avcodec.avcodec_parameters_to_context
import org.bytedeco.ffmpeg.global.avcodec.avcodec_receive_frame
import org.bytedeco.ffmpeg.global.avcodec.avcodec_send_packet
import org.bytedeco.ffmpeg.global.avformat.av_find_best_stream
import org.bytedeco.ffmpeg.global.avformat.av_read_frame
import org.bytedeco.ffmpeg.global.avutil.AVCOL_RANGE_JPEG
import org.bytedeco.ffmpeg.global.avutil.AVERROR_EOF
import org.bytedeco.ffmpeg.global.avutil.AVERROR_EAGAIN
import org.bytedeco.ffmpeg.global.avutil.AVMEDIA_TYPE_VIDEO
import org.bytedeco.ffmpeg.global.avutil.AV_NOPTS_VALUE
import org.bytedeco.ffmpeg.global.avutil.av_display_rotation_get
import org.bytedeco.ffmpeg.global.avutil.av_frame_alloc
import org.bytedeco.ffmpeg.global.avutil.av_frame_free
import org.bytedeco.javacpp.IntPointer
import org.bytedeco.javacpp.Pointer
import org.bytedeco.javacpp.PointerPointer

/** The kinds of video that people send each other. See the note in AudioDecoder. */
internal const val VIDEO_FORMATS = "mov,mp4,m4a,3gp,3g2,mj2,matroska,webm,avi,mpegts,mpeg,ogg,flv,asf"

/** One kind of content of a file, such as its sound. For one thread at a time. */
internal class TrackDecoder(private val format: AVFormatContext, kind: Int) : Closeable {
    val index: Int
    private val track: AVStream
    private val codec: AVCodecContext
    private val secondsPerTick: Double
    private val startMillis: Long
    val frame: AVFrame = av_frame_alloc()

    init {
        val decoder = AVCodec(null as Pointer?)
        index = av_find_best_stream(format, kind, -1, -1, decoder, 0)
        check(index, "Nothing of kind $kind in it")
        track = format.streams(index)
        secondsPerTick = track.time_base().num().toDouble() / track.time_base().den()
        startMillis = if (format.start_time() == AV_NOPTS_VALUE) 0 else format.start_time() / 1000
        codec = avcodec_alloc_context3(decoder)
        try {
            check(avcodec_parameters_to_context(codec, track.codecpar()), "Unreadable track")
            // Phones and games make videos that one processor core is too slow for
            codec.thread_count(minOf(Runtime.getRuntime().availableProcessors(), MAX_THREADS))
            check(avcodec_open2(codec, decoder, null as PointerPointer<*>?), "Unreadable track")
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    /** Clockwise, in degrees. Phones turn videos this way instead of turning each picture. */
    val rotation: Int by lazy {
        val data = track.codecpar().let { av_packet_side_data_get(it.coded_side_data(), it.nb_coded_side_data(), AV_PKT_DATA_DISPLAYMATRIX) }
        if (data == null || data.isNull || data.size() < 36) 0
        else av_display_rotation_get(IntPointer(data.data())).let { if (it.isNaN()) 0 else Math.floorMod(-it.roundToInt(), 360) }
    }

    /** Null is for the end: what the decoder still has comes out then. A damaged piece is left out. */
    fun give(packet: AVPacket?) {
        avcodec_send_packet(codec, packet)
    }

    /** Puts the next one in [frame], if there is one. */
    fun hasNext(): Boolean {
        val result = avcodec_receive_frame(codec, frame)
        if (result < 0 && result != AVERROR_EAGAIN() && result != AVERROR_EOF()) throw IOException("Unreadable track ($result)")
        return result >= 0
    }

    /** When [frame] is meant to be seen or heard. Null if the file doesn't say. */
    val frameMillis: Long?
        get() = frame.best_effort_timestamp().takeIf { it != AV_NOPTS_VALUE }?.let(::millis)

    fun millis(ticks: Long) = (ticks * secondsPerTick * 1000).toLong() - startMillis

    fun reset() = avcodec_flush_buffers(codec)

    override fun close() {
        avcodec_free_context(codec)
        av_frame_free(frame)
    }

    private companion object {
        const val MAX_THREADS = 8
    }
}

/** What's in [TrackDecoder.frame], made ready for the screen. */
internal fun PictureFitter.picture(track: TrackDecoder): Picture {
    val frame = track.frame
    var result: Picture? = null
    val colours = when (val known = frame.colorspace()) {
        // Not said, which usually means what's normal for the size
        0, 2 -> if (frame.height() >= 720) BT709 else BT601
        else -> known
    }
    fit(
        frame.data(), frame.linesize(), frame.format(), frame.width(), frame.height(),
        { address, width, height ->
            val pixels = com.sun.jna.Pointer(address).getByteArray(0, width * height * 4)
            val stretch = frame.sample_aspect_ratio().run { if (num() > 0 && den() > 0) num().toFloat() / den() else 1f }
            result = Picture(width, height, pixels, track.rotation, stretch)
        },
        colours, frame.color_range() == AVCOL_RANGE_JPEG,
    )
    return checkNotNull(result)
}

private const val BT709 = 1
private const val BT601 = 5

/** The first picture of a video, for showing before it's played. */
internal fun firstPicture(source: ByteSource, maxWidth: Int, maxHeight: Int): Picture {
    MediaFile(source, VIDEO_FORMATS).use { file ->
        TrackDecoder(file.format, AVMEDIA_TYPE_VIDEO).use { track ->
            PictureFitter().use { fitter ->
                fitter.maxWidth = maxWidth
                fitter.maxHeight = maxHeight
                val packet = av_packet_alloc()
                try {
                    while (true) {
                        val read = av_read_frame(file.format, packet)
                        if (read < 0) track.give(null) else if (packet.stream_index() == track.index) track.give(packet)
                        av_packet_unref(packet)
                        if (track.hasNext()) return fitter.picture(track)
                        if (read < 0) throw IOException("No picture in it")
                    }
                } finally {
                    av_packet_free(packet)
                }
            }
        }
    }
}
