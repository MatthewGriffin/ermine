package chat.stoat.desktop.voice

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import java.awt.GraphicsEnvironment
import kotlin.math.roundToInt
import org.bytedeco.ffmpeg.avcodec.AVCodec
import org.bytedeco.ffmpeg.avdevice.AVDeviceInfoList
import org.bytedeco.ffmpeg.avformat.AVFormatContext
import org.bytedeco.ffmpeg.avutil.AVDictionary
import org.bytedeco.ffmpeg.global.avcodec.av_packet_alloc
import org.bytedeco.ffmpeg.global.avcodec.av_packet_free
import org.bytedeco.ffmpeg.global.avcodec.av_packet_unref
import org.bytedeco.ffmpeg.global.avcodec.avcodec_alloc_context3
import org.bytedeco.ffmpeg.global.avcodec.avcodec_free_context
import org.bytedeco.ffmpeg.global.avcodec.avcodec_open2
import org.bytedeco.ffmpeg.global.avcodec.avcodec_parameters_to_context
import org.bytedeco.ffmpeg.global.avcodec.avcodec_receive_frame
import org.bytedeco.ffmpeg.global.avcodec.avcodec_send_packet
import org.bytedeco.ffmpeg.global.avdevice.avdevice_free_list_devices
import org.bytedeco.ffmpeg.global.avdevice.avdevice_list_input_sources
import org.bytedeco.ffmpeg.global.avdevice.avdevice_register_all
import org.bytedeco.ffmpeg.global.avformat.av_find_best_stream
import org.bytedeco.ffmpeg.global.avformat.av_find_input_format
import org.bytedeco.ffmpeg.global.avformat.av_read_frame
import org.bytedeco.ffmpeg.global.avformat.avformat_close_input
import org.bytedeco.ffmpeg.global.avformat.avformat_find_stream_info
import org.bytedeco.ffmpeg.global.avformat.avformat_open_input
import org.bytedeco.ffmpeg.global.avutil.AVMEDIA_TYPE_VIDEO
import org.bytedeco.ffmpeg.global.avutil.AV_PIX_FMT_BGRA
import org.bytedeco.ffmpeg.global.avutil.av_dict_free
import org.bytedeco.ffmpeg.global.avutil.av_dict_set
import org.bytedeco.ffmpeg.global.avutil.av_frame_alloc
import org.bytedeco.ffmpeg.global.avutil.av_frame_free
import org.bytedeco.ffmpeg.global.swscale.SWS_BILINEAR
import org.bytedeco.ffmpeg.global.swscale.sws_freeContext
import org.bytedeco.ffmpeg.global.swscale.sws_getCachedContext
import org.bytedeco.ffmpeg.global.swscale.sws_getCoefficients
import org.bytedeco.ffmpeg.global.swscale.sws_scale
import org.bytedeco.ffmpeg.global.swscale.sws_setColorspaceDetails
import org.bytedeco.ffmpeg.swscale.SwsContext
import org.bytedeco.javacpp.BytePointer
import org.bytedeco.javacpp.DoublePointer
import org.bytedeco.javacpp.IntPointer
import org.bytedeco.javacpp.PointerPointer

/** [width] by [height], made to fit what calls accept. Both are even, as video needs. */
internal fun fitted(width: Int, height: Int, maxWidth: Int = MAX_WIDTH, maxHeight: Int = MAX_HEIGHT): Pair<Int, Int> {
    val scale = minOf(1.0, maxWidth.toDouble() / width, maxHeight.toDouble() / height)
    fun even(size: Int) = ((size * scale).roundToInt() and 1.inv()).coerceAtLeast(2)
    return even(width) to even(height)
}

/** Makes pictures of any size and format fit for a call, or for the place they're shown in. */
internal class PictureFitter : AutoCloseable {
    var maxWidth = MAX_WIDTH
    var maxHeight = MAX_HEIGHT

    private class Address(at: Long) : BytePointer(null as org.bytedeco.javacpp.Pointer?) {
        init {
            address = at
        }
    }

    private var scaler: SwsContext? = null
    private var memory: BytePointer? = null
    private val planes = PointerPointer<BytePointer>(4L)
    private val strides = IntPointer(4L).put(0, 0, 0, 0)

    /** For BGRA without gaps between its rows. */
    fun fit(address: Long, width: Int, height: Int, taker: PictureTaker) {
        if (fitted(width, height, maxWidth, maxHeight) == width to height) return taker.take(address, width, height)
        PointerPointer<BytePointer>(4L).put(0L, Address(address)).use { from ->
            IntPointer(4L).put(width * 4, 0, 0, 0).use { stride -> fit(from, stride, AV_PIX_FMT_BGRA, width, height, taker) }
        }
    }

    /** [colours] is FFmpeg's number for how the colours were written down, and [fullRange] whether black is really 0. */
    fun fit(
        from: PointerPointer<*>, stride: IntPointer, format: Int, width: Int, height: Int, taker: PictureTaker,
        colours: Int? = null, fullRange: Boolean = false,
    ) {
        val (newWidth, newHeight) = fitted(width, height, maxWidth, maxHeight)
        val before = scaler
        val scaler = sws_getCachedContext(
            before, width, height, format, newWidth, newHeight, AV_PIX_FMT_BGRA, SWS_BILINEAR, null, null, null as DoublePointer?,
        ).also { scaler = it } ?: throw CaptureFailed(CaptureFailed.Reason.OTHER, "Unknown colours")
        if (colours != null && (before == null || before.address() != scaler.address())) {
            val table = sws_getCoefficients(colours)
            sws_setColorspaceDetails(scaler, table, if (fullRange) 1 else 0, table, 1, 0, 1 shl 16, 1 shl 16)
        }
        val size = newWidth * 4L * newHeight
        // A little more, as the fastest ways of scaling write past the end
        val target = memory?.takeIf { it.capacity() >= size + SPARE } ?: BytePointer(size + SPARE).also {
            memory?.deallocate()
            memory = it
        }
        sws_scale(scaler, from, stride, 0, height, planes.put(0L, target), strides.put(0L, newWidth * 4))
        taker.take(target.address(), newWidth, newHeight)
    }

    override fun close() {
        sws_freeContext(scaler)
        scaler = null
        memory?.deallocate()
        planes.deallocate()
        strides.deallocate()
    }

    private companion object {
        const val SPARE = 64L
    }
}

/** One of FFmpeg's input devices: screens on Windows and X11, and cameras on Windows. */
internal class GrabberCapture(
    private val device: String,
    private val name: String,
    private val options: Map<String, String> = emptyMap(),
) : Capture() {
    override fun run(taker: PictureTaker) {
        avdevice_register_all()
        val format = AVFormatContext(null)
        // Cameras offer sizes of their own, and don't open with one that they don't have
        val opened = if (device == "dshow") open(format, mapOf("video_size" to "1280x720")) || open(format, emptyMap()) else open(format, options)
        if (!opened) throw CaptureFailed(CaptureFailed.Reason.OTHER, "Could not open $device")
        val packet = av_packet_alloc()
        val frame = av_frame_alloc()
        val fitter = PictureFitter()
        val decoder = AVCodec(null as org.bytedeco.javacpp.Pointer?)
        val codec = try {
            avformat_find_stream_info(format, null as PointerPointer<*>?)
            val stream = av_find_best_stream(format, AVMEDIA_TYPE_VIDEO, -1, -1, decoder, 0)
            if (stream < 0) throw CaptureFailed(CaptureFailed.Reason.OTHER, "No picture from $device")
            avcodec_alloc_context3(decoder).also {
                avcodec_parameters_to_context(it, format.streams(stream).codecpar())
                check(avcodec_open2(it, decoder, null as AVDictionary?) >= 0) { "No decoder" }
            } to stream
        } catch (e: Throwable) {
            avformat_close_input(format)
            throw e
        }
        try {
            while (!isStopped) {
                val read = av_read_frame(format, packet)
                // The screen can be out of reach for a moment, such as while Windows asks for a password
                if (read < 0) {
                    Thread.sleep(50)
                    if (read == TRY_AGAIN || device == "gdigrab") continue
                    throw CaptureFailed(CaptureFailed.Reason.OTHER, "$device ended with $read")
                }
                if (packet.stream_index() == codec.second) avcodec_send_packet(codec.first, packet)
                av_packet_unref(packet)
                while (avcodec_receive_frame(codec.first, frame) >= 0) {
                    fitter.fit(frame.data(), frame.linesize(), frame.format(), frame.width(), frame.height(), taker)
                }
            }
        } finally {
            fitter.close()
            av_frame_free(frame)
            av_packet_free(packet)
            avcodec_free_context(codec.first)
            avformat_close_input(format)
        }
    }

    private fun open(format: AVFormatContext, with: Map<String, String>): Boolean {
        val input = av_find_input_format(device) ?: throw CaptureFailed(CaptureFailed.Reason.MISSING_PARTS, "No $device")
        val dictionary = AVDictionary(null)
        try {
            with.forEach { (key, value) -> av_dict_set(dictionary, key, value, 0) }
            return avformat_open_input(format, name, input, dictionary) >= 0
        } finally {
            av_dict_free(dictionary)
        }
    }

    companion object {
        private const val TRY_AGAIN = -11

        fun windowsCameras(): List<String> = runCatching {
            avdevice_register_all()
            val list = AVDeviceInfoList(null)
            if (avdevice_list_input_sources(av_find_input_format("dshow"), null as BytePointer?, null, list) < 0) return emptyList()
            try {
                (0 until list.nb_devices()).map { list.devices(it) }
                    .filter { device -> (0 until device.nb_media_types()).any { device.media_types().get(it.toLong()) == AVMEDIA_TYPE_VIDEO } }
                    .map { it.device_description().getString(Charsets.UTF_8) }
            } finally {
                avdevice_free_list_devices(list)
            }
        }.getOrDefault(emptyList())
    }
}

internal object X11Screens {
    fun list(): List<CaptureChoice> = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.mapIndexed { index, screen ->
        val area = screen.defaultConfiguration.bounds
        val scale = screen.defaultConfiguration.defaultTransform.scaleX
        fun real(size: Int) = (size * scale).roundToInt()
        choice(index, real(area.x), real(area.y), real(area.width), real(area.height)) { x, y, size ->
            GrabberCapture(
                "x11grab", "${System.getenv("DISPLAY") ?: ":0"}+$x,$y",
                mapOf("video_size" to size, "framerate" to "$FRAMES_PER_SECOND", "draw_mouse" to "1"),
            )
        }
    }
}

internal object WindowsScreens {
    @Suppress("FunctionName")
    private interface User32 : Library {
        fun EnumDisplayMonitors(context: Pointer?, area: Pointer?, found: Found, data: Pointer?): Boolean
    }

    private fun interface Found : Callback {
        fun invoke(monitor: Pointer, context: Pointer?, area: Pointer, data: Pointer?): Boolean
    }

    /** Java only tells sizes after scaling, which doesn't add up with several screens. */
    fun list(): List<CaptureChoice> {
        val areas = ArrayList<IntArray>()
        val found = Found { _, _, area, _ -> areas.add(area.getIntArray(0, 4)) }
        Native.load("user32", User32::class.java).EnumDisplayMonitors(null, null, found, null)
        return areas.mapIndexed { index, (left, top, right, bottom) ->
            choice(index, left, top, right - left, bottom - top) { x, y, size ->
                GrabberCapture(
                    "gdigrab", "desktop",
                    mapOf("video_size" to size, "offset_x" to "$x", "offset_y" to "$y", "framerate" to "$FRAMES_PER_SECOND", "draw_mouse" to "1"),
                )
            }
        }
    }
}

private fun choice(index: Int, x: Int, y: Int, width: Int, height: Int, capture: (Int, Int, String) -> Capture) =
    CaptureChoice("${index + 1}", width, height) { capture(x, y, "${width}x$height") }
