package chat.stoat.desktop.voice

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.util.UUID

/**
 * Asks a Linux desktop for a screen, window or camera, which shows its own question, and gets a PipeWire
 * connection back. The connection is a file descriptor, which the app's other D-Bus library can't receive,
 * so this uses GLib, which GStreamer needs anyway. Everything runs on the thread that made the object.
 */
internal class Portal : AutoCloseable {
    @Suppress("FunctionName")
    interface GLib : Library {
        fun g_variant_parse(type: Pointer?, text: String, limit: Pointer?, end: Pointer?, error: PointerByReference): Pointer?
        fun g_variant_print(value: Pointer, types: Int): Pointer
        fun g_variant_unref(value: Pointer)
        fun g_free(memory: Pointer)
        fun g_error_free(error: Pointer)
        fun g_main_context_new(): Pointer
        fun g_main_context_push_thread_default(context: Pointer)
        fun g_main_context_pop_thread_default(context: Pointer)
        fun g_main_context_iteration(context: Pointer, mayBlock: Int): Int
        fun g_main_context_unref(context: Pointer)
    }

    @Suppress("FunctionName")
    private interface Gio : Library {
        fun g_object_unref(item: Pointer)
        fun g_dbus_address_get_for_bus_sync(type: Int, cancellable: Pointer?, error: PointerByReference): Pointer?
        fun g_dbus_connection_new_for_address_sync(
            address: Pointer, flags: Int, observer: Pointer?, cancellable: Pointer?, error: PointerByReference,
        ): Pointer?
        fun g_dbus_connection_get_unique_name(connection: Pointer): String
        fun g_dbus_connection_close_sync(connection: Pointer, cancellable: Pointer?, error: Pointer?): Int
        fun g_dbus_connection_signal_subscribe(
            connection: Pointer, sender: String?, face: String, member: String, path: String, arg0: String?,
            flags: Int, callback: Signal, data: Pointer?, free: Pointer?,
        ): Int
        fun g_dbus_connection_signal_unsubscribe(connection: Pointer, id: Int)
        fun g_dbus_connection_call_with_unix_fd_list_sync(
            connection: Pointer, name: String, path: String, face: String, method: String, parameters: Pointer?,
            reply: Pointer?, flags: Int, timeout: Int, sent: Pointer?, received: PointerByReference?,
            cancellable: Pointer?, error: PointerByReference,
        ): Pointer?
        fun g_unix_fd_list_get(list: Pointer, index: Int, error: PointerByReference): Int
    }

    private fun interface Signal : Callback {
        fun invoke(connection: Pointer, sender: Pointer, path: Pointer, face: Pointer, member: Pointer, parameters: Pointer, data: Pointer?)
    }

    private val context = glib.g_main_context_new().also(glib::g_main_context_push_thread_default)
    private val connection = try {
        connect()
    } catch (e: Throwable) {
        dropContext()
        throw e
    }

    // Kept here, as nothing else stops them from being garbage collected
    private val signals = ArrayList<Signal>()
    private var session: String? = null

    /** The desktop ended it, for example through its own stop button. */
    var isClosed = false
        private set

    private fun connect(): Pointer {
        val error = PointerByReference()
        val address = gio.g_dbus_address_get_for_bus_sync(SESSION_BUS, null, error) ?: fail(error)
        try {
            return gio.g_dbus_connection_new_for_address_sync(address, CLIENT_ON_BUS, null, null, error) ?: fail(error)
        } finally {
            glib.g_free(address)
        }
    }

    /** What was shared: PipeWire's number for it (none for a camera), and the connection that may use it. */
    class Shared(val node: Long?, val descriptor: Int)

    fun shareScreen(isStopped: () -> Boolean): Shared {
        // The pointer is part of what people want to show. Older desktops can't draw it.
        val pointer = if (number(SCREEN_CAST, "AvailableCursorModes") and 2 != 0) ", 'cursor_mode': <uint32 2>" else ""
        val kinds = (number(SCREEN_CAST, "AvailableSourceTypes") and 3).takeIf { it != 0 } ?: 1
        val created = ask(SCREEN_CAST, "CreateSession", "", "'session_handle_token': <'${token()}'>", isStopped)
        val session = sessionHandle.find(created)?.groupValues?.get(1)
            ?: throw CaptureFailed(CaptureFailed.Reason.OTHER, "No session in $created")
        this.session = session
        subscribe("org.freedesktop.portal.Session", "Closed", session) { isClosed = true }
        ask(SCREEN_CAST, "SelectSources", "objectpath '$session', ", "'types': <uint32 $kinds>, 'multiple': <false>$pointer", isStopped)
        val started = ask(SCREEN_CAST, "Start", "objectpath '$session', '', ", "", isStopped)
        val node = streamNode.find(started)?.groupValues?.get(1)?.toLong()
            ?: throw CaptureFailed(CaptureFailed.Reason.OTHER, "No stream in $started")
        return Shared(node, openPipeWire(SCREEN_CAST, "(objectpath '$session', @a{sv} {})"))
    }

    fun shareCamera(isStopped: () -> Boolean): Shared {
        if ("true" !in property(CAMERA, "IsCameraPresent")) throw CaptureFailed(CaptureFailed.Reason.NO_CAMERA)
        ask(CAMERA, "AccessCamera", "", "", isStopped)
        return Shared(null, openPipeWire(CAMERA, "(@a{sv} {},)"))
    }

    /** As red, green and blue from 0 to 1. Outside of that, none was chosen. */
    fun accentColour(): List<Float>? {
        val answer = call(PORTAL_PATH, "org.freedesktop.portal.Settings", "Read", "('org.freedesktop.appearance', 'accent-color')")
        return colour.find(answer)?.groupValues?.drop(1)?.map { it.toFloat() }?.takeIf { parts -> parts.all { it in 0f..1f } }
    }

    /** Lets signals arrive. Doesn't wait for them. */
    fun listen() {
        while (glib.g_main_context_iteration(context, 0) != 0) Unit
    }

    private fun openPipeWire(face: String, parameters: String): Int {
        val descriptors = PointerByReference()
        call(PORTAL_PATH, face, "OpenPipeWireRemote", parameters, descriptors)
        val list = descriptors.value ?: throw CaptureFailed(CaptureFailed.Reason.OTHER, "No PipeWire connection")
        try {
            val error = PointerByReference()
            return gio.g_unix_fd_list_get(list, 0, error).also { if (it < 0) fail(error) }
        } finally {
            gio.g_object_unref(list)
        }
    }

    /** Calls something that answers later, usually after asking the person. Returns its results as text. */
    private fun ask(face: String, method: String, before: String, options: String, isStopped: () -> Boolean): String {
        val token = token()
        val sender = gio.g_dbus_connection_get_unique_name(connection).removePrefix(":").replace('.', '_')
        var answer: String? = null
        val id = subscribe("org.freedesktop.portal.Request", "Response", "$PORTAL_PATH/request/$sender/$token") { answer = it }
        try {
            val extra = if (options.isEmpty()) "" else ", $options"
            val one = if (before.isEmpty()) "," else ""
            call(PORTAL_PATH, face, method, "($before{'handle_token': <'$token'>$extra}$one)")
            while (answer == null) {
                if (isStopped()) {
                    runCatching { call("$PORTAL_PATH/request/$sender/$token", "org.freedesktop.portal.Request", "Close", "()") }
                    throw CaptureFailed(CaptureFailed.Reason.CANCELLED)
                }
                listen()
                Thread.sleep(20)
            }
        } finally {
            gio.g_dbus_connection_signal_unsubscribe(connection, id)
        }
        return when (responseCode.find(answer)?.groupValues?.get(1)) {
            "0" -> answer
            "1" -> throw CaptureFailed(CaptureFailed.Reason.CANCELLED)
            else -> throw CaptureFailed(CaptureFailed.Reason.NOT_ALLOWED, answer)
        }
    }

    private fun subscribe(face: String, member: String, path: String, onSignal: (String) -> Unit): Int {
        val signal = Signal { _, _, _, _, _, parameters, _ -> runCatching { onSignal(print(parameters)) } }.also(signals::add)
        return gio.g_dbus_connection_signal_subscribe(connection, PORTAL, face, member, path, null, 0, signal, null, null)
    }

    private fun property(face: String, name: String) =
        call(PORTAL_PATH, "org.freedesktop.DBus.Properties", "Get", "('$face', '$name')")

    private fun number(face: String, name: String): Int =
        runCatching { uint.find(property(face, name))?.groupValues?.get(1)?.toInt() }.getOrNull() ?: 0

    /** [parameters] and the result are written the way GLib's `gdbus` tool does it. */
    private fun call(path: String, face: String, method: String, parameters: String, descriptors: PointerByReference? = null): String {
        val error = PointerByReference()
        val given = glib.g_variant_parse(null, parameters, null, null, error) ?: fail(error)
        try {
            val result = gio.g_dbus_connection_call_with_unix_fd_list_sync(
                connection, PORTAL, path, face, method, given, null, 0, TIMEOUT_MILLIS, null, descriptors, null, error,
            ) ?: fail(error)
            return print(result).also { glib.g_variant_unref(result) }
        } finally {
            glib.g_variant_unref(given)
        }
    }

    private fun print(value: Pointer): String {
        val text = glib.g_variant_print(value, 1)
        return text.getString(0, "UTF-8").also { glib.g_free(text) }
    }

    private fun dropContext() {
        glib.g_main_context_pop_thread_default(context)
        glib.g_main_context_unref(context)
    }

    override fun close() {
        session?.takeIf { !isClosed }?.let { runCatching { call(it, "org.freedesktop.portal.Session", "Close", "()") } }
        gio.g_dbus_connection_close_sync(connection, null, null)
        gio.g_object_unref(connection)
        listen()
        dropContext()
    }

    companion object {
        private const val PORTAL = "org.freedesktop.portal.Desktop"
        private const val PORTAL_PATH = "/org/freedesktop/portal/desktop"
        private const val SCREEN_CAST = "org.freedesktop.portal.ScreenCast"
        private const val CAMERA = "org.freedesktop.portal.Camera"
        private const val SESSION_BUS = 2
        private const val CLIENT_ON_BUS = 1 or 8
        private const val TIMEOUT_MILLIS = 15_000

        private val sessionHandle = Regex("'session_handle': <(?:objectpath )?'([^']+)'>")
        private val streamNode = Regex("'streams': <(?:@a\\(ua\\{sv\\}\\) )?\\[\\((?:uint32 )?(\\d+)")
        private val responseCode = Regex("^\\(uint32 (\\d+)")
        private val colour = Regex("\\(([\\d.e-]+), ([\\d.e-]+), ([\\d.e-]+)\\)")
        private val uint = Regex("uint32 (\\d+)")

        val glib: GLib by lazy { Native.load("libglib-2.0.so.0", GLib::class.java) }
        private val gio: Gio by lazy { Native.load("libgio-2.0.so.0", Gio::class.java) }

        private fun token() = "stoatmeal" + UUID.randomUUID().toString().replace("-", "")

        /** The message of a GError, which is a number, a code and a text. */
        fun messageOf(error: PointerByReference): String {
            val item = error.value ?: return "Unknown error"
            return (item.getPointer(8)?.getString(0, "UTF-8") ?: "Unknown error").also {
                glib.g_error_free(item)
                error.value = null
            }
        }

        private fun fail(error: PointerByReference): Nothing {
            val message = messageOf(error)
            val reason = when {
                "NotAllowed" in message || "AccessDenied" in message -> CaptureFailed.Reason.NOT_ALLOWED
                "ServiceUnknown" in message || "UnknownMethod" in message || "UnknownInterface" in message -> CaptureFailed.Reason.MISSING_PARTS
                else -> CaptureFailed.Reason.OTHER
            }
            throw CaptureFailed(reason, message)
        }

        /** Asks nobody anything. */
        fun canShareScreens(): Boolean = runCatching { Portal().use { it.number(SCREEN_CAST, "AvailableSourceTypes") != 0 } }.getOrDefault(false)
    }
}

/** Shows what a Linux desktop shares, through GStreamer, which every desktop with PipeWire has or can install. */
internal class PortalCapture(private val isCamera: Boolean) : Capture() {
    @Suppress("FunctionName")
    private interface GStreamer : Library {
        fun gst_init_check(count: Pointer?, arguments: Pointer?, error: PointerByReference): Int
        fun gst_parse_launch(text: String, error: PointerByReference): Pointer?
        fun gst_bin_get_by_name(bin: Pointer, name: String): Pointer?
        fun gst_element_set_state(element: Pointer, state: Int): Int
        fun gst_element_get_bus(element: Pointer): Pointer
        fun gst_bus_pop_filtered(bus: Pointer, types: Int): Pointer?
        fun gst_message_parse_error(message: Pointer, error: PointerByReference, debug: PointerByReference)
        fun gst_object_unref(item: Pointer)
        fun gst_mini_object_unref(item: Pointer)
        fun gst_sample_get_buffer(sample: Pointer): Pointer?
        fun gst_sample_get_caps(sample: Pointer): Pointer?
        fun gst_caps_get_structure(caps: Pointer, index: Int): Pointer
        fun gst_structure_get_int(structure: Pointer, name: String, value: IntByReference): Int
        fun gst_buffer_map(buffer: Pointer, info: Pointer, flags: Int): Int
        fun gst_buffer_unmap(buffer: Pointer, info: Pointer)
    }

    @Suppress("FunctionName")
    private interface AppSink : Library {
        fun gst_app_sink_try_pull_sample(sink: Pointer, nanoseconds: Long): Pointer?
    }

    private interface C : Library {
        fun close(descriptor: Int): Int
    }

    override fun run(taker: PictureTaker) {
        val (gst, apps) = libraries
        Portal().use { portal ->
            val shared = if (isCamera) portal.shareCamera { isStopped } else portal.shareScreen { isStopped }
            try {
                show(gst, apps, portal, shared, taker)
            } finally {
                c.close(shared.descriptor)
            }
        }
    }

    private fun show(gst: GStreamer, apps: AppSink, portal: Portal, shared: Portal.Shared, taker: PictureTaker) {
        val error = PointerByReference()
        // A screen on which nothing changes sends nothing, so the last picture is repeated for people who join later
        val from = "pipewiresrc fd=${shared.descriptor} do-timestamp=true keepalive-time=500" + shared.node?.let { " path=$it" }.orEmpty()
        // Most cameras only manage 30 pictures a second as JPEG. What comes first is preferred.
        val decode = if (isCamera) {
            val size = "width=(int)1280,height=(int)720,framerate=(fraction)30/1"
            " ! capsfilter caps=\"image/jpeg,$size;video/x-raw,$size;video/x-raw;image/jpeg\" ! decodebin"
        } else ""
        val pipeline = gst.gst_parse_launch(
            "$from$decode ! videorate drop-only=true max-rate=$FRAMES_PER_SECOND ! videoconvert ! video/x-raw,format=BGRx ! " +
                "appsink name=out max-buffers=1 drop=true sync=false",
            error,
        )
        if (pipeline == null || error.value != null) {
            pipeline?.let(gst::gst_object_unref)
            throw CaptureFailed(CaptureFailed.Reason.MISSING_PARTS, Portal.messageOf(error))
        }
        val sink = checkNotNull(gst.gst_bin_get_by_name(pipeline, "out"))
        val bus = gst.gst_element_get_bus(pipeline)
        val map = Memory(MAP_INFO_BYTES)
        val fitter = PictureFitter()
        val width = IntByReference()
        val height = IntByReference()
        try {
            gst.gst_element_set_state(pipeline, PLAYING)
            while (!isStopped && !portal.isClosed) {
                portal.listen()
                gst.gst_bus_pop_filtered(bus, ERROR_OR_END)?.let { message ->
                    val isError = message.getInt(GST_MESSAGE_TYPE_OFFSET) == ERROR
                    val text = if (isError) {
                        gst.gst_message_parse_error(message, error, PointerByReference())
                        Portal.messageOf(error)
                    } else null
                    gst.gst_mini_object_unref(message)
                    if (text != null) throw CaptureFailed(CaptureFailed.Reason.OTHER, text)
                    return
                }
                val sample = apps.gst_app_sink_try_pull_sample(sink, 100_000_000) ?: continue
                try {
                    val structure = gst.gst_caps_get_structure(gst.gst_sample_get_caps(sample) ?: continue, 0)
                    gst.gst_structure_get_int(structure, "width", width)
                    gst.gst_structure_get_int(structure, "height", height)
                    val buffer = gst.gst_sample_get_buffer(sample) ?: continue
                    if (gst.gst_buffer_map(buffer, map, 1) == 0) continue
                    try {
                        if (map.getLong(24) >= width.value * 4L * height.value) {
                            fitter.fit(Pointer.nativeValue(map.getPointer(16)), width.value, height.value, taker)
                        }
                    } finally {
                        gst.gst_buffer_unmap(buffer, map)
                    }
                } finally {
                    gst.gst_mini_object_unref(sample)
                }
            }
        } finally {
            gst.gst_element_set_state(pipeline, STOPPED)
            listOf(sink, bus, pipeline).forEach(gst::gst_object_unref)
            fitter.close()
        }
    }

    private companion object {
        const val PLAYING = 4
        const val STOPPED = 1
        const val ERROR = 2
        const val ERROR_OR_END = ERROR or 1
        const val MAP_INFO_BYTES = 104L

        /** After GstMiniObject, which every message starts with. */
        const val GST_MESSAGE_TYPE_OFFSET = 64L

        val c: C by lazy { Native.load("c", C::class.java) }
        val libraries: Pair<GStreamer, AppSink> by lazy {
            try {
                val gst = Native.load("libgstreamer-1.0.so.0", GStreamer::class.java)
                val error = PointerByReference()
                if (gst.gst_init_check(null, null, error) == 0) throw CaptureFailed(CaptureFailed.Reason.MISSING_PARTS, Portal.messageOf(error))
                gst to Native.load("libgstapp-1.0.so.0", AppSink::class.java)
            } catch (e: UnsatisfiedLinkError) {
                throw CaptureFailed(CaptureFailed.Reason.MISSING_PARTS, e.message)
            }
        }
    }
}
