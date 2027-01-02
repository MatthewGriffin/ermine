package chat.stoat.desktop.voice

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.LongByReference
import com.sun.jna.ptr.PointerByReference
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicLong
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.protobuf.ProtoBuf

/** LiveKit's native engine. It's a separate file next to the app, see `callEngine` in the build script. */
@OptIn(ExperimentalSerializationApi::class)
object CallEngine {
    private interface Events : Callback {
        fun invoke(data: Pointer, length: Long)
    }

    @Suppress("FunctionName")
    private interface Ffi : Library {
        fun livekit_ffi_initialize(callback: Events, captureLogs: Byte, sdk: String, version: String)
        fun livekit_ffi_request(data: ByteArray, length: Long, result: PointerByReference, size: LongByReference): Long
        fun livekit_ffi_drop_handle(handle: Long): Byte
    }

    private val ids = AtomicLong(1)
    private val listeners = CopyOnWriteArraySet<(EngineEvent) -> Unit>()

    // The engine keeps calling this, so it must never be garbage collected
    private val events = object : Events {
        override fun invoke(data: Pointer, length: Long) {
            // Nothing may be thrown into native code
            runCatching {
                val event = ProtoBuf.decodeFromByteArray(EngineEvent.serializer(), data.getByteArray(0, length.toInt()))
                listeners.forEach { it(event) }
            }
        }
    }

    private val file: File? by lazy {
        val name = if (System.getProperty("os.name").startsWith("Windows")) "livekit_ffi.dll" else "liblivekit_ffi.so"
        val folder = System.getProperty("ermine.call.engine") ?: System.getProperty("compose.application.resources.dir")
        folder?.let { File(it, name) }?.takeIf { it.isFile }
    }

    val isAvailable: Boolean get() = file != null

    private val ffi: Ffi by lazy {
        Native.load(checkNotNull(file) { "The call engine is missing" }.absolutePath, Ffi::class.java).also {
            it.livekit_ffi_initialize(events, 0, "stoatmeal", "1")
        }
    }

    fun nextId(): Long = ids.getAndIncrement()

    /** [listener] runs on the engine's threads, so it must be quick. */
    fun listen(listener: (EngineEvent) -> Unit) = listeners.add(listener)

    fun stopListening(listener: (EngineEvent) -> Unit) = listeners.remove(listener)

    fun request(request: EngineRequest): EngineResponse {
        val bytes = ProtoBuf.encodeToByteArray(EngineRequest.serializer(), request)
        val result = PointerByReference()
        val size = LongByReference()
        val handle = ffi.livekit_ffi_request(bytes, bytes.size.toLong(), result, size)
        check(handle != 0L) { "The call engine refused a request" }
        try {
            return ProtoBuf.decodeFromByteArray(EngineResponse.serializer(), result.value.getByteArray(0, size.value.toInt()))
        } finally {
            release(handle)
        }
    }

    fun release(handle: Long) {
        ffi.livekit_ffi_drop_handle(handle)
    }
}
