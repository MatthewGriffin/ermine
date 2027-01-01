package chat.stoat.desktop.media

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI

/** A file that can be read from any place in it. */
internal interface ByteSource : Closeable {
    /** Negative if unknown. */
    val size: Long

    /** Reads up to [length] bytes, or returns -1 at the end. */
    fun read(into: ByteArray, length: Int): Int

    fun seek(position: Long)
}

/** Loads only what's needed of the file at [url], from any thread but one at a time. */
internal class HttpSource(private val url: String) : ByteSource {
    private var connection: HttpURLConnection? = null
    private var stream: InputStream? = null
    private var position = 0L

    @Volatile
    private var closed = false

    override var size = -1L
        private set

    override fun seek(position: Long) {
        if (position == this.position) return
        disconnect()
        this.position = position
    }

    override fun read(into: ByteArray, length: Int): Int {
        if (size in 0..position) return -1
        var failures = 0
        while (true) {
            try {
                val read = (stream ?: connect()).read(into, 0, length)
                if (read > 0) position += read
                // A lost connection can look like the end
                if (read < 0 && position < size) throw IOException("The connection was lost")
                return read
            } catch (e: IOException) {
                disconnect()
                if (closed || ++failures > 2) throw e
            }
        }
    }

    private fun connect(): InputStream {
        if (closed) throw IOException("Closed")
        val new = URI(url).toURL().openConnection() as HttpURLConnection
        connection = new
        new.connectTimeout = 15_000
        new.readTimeout = 30_000
        new.setRequestProperty("Accept-Encoding", "identity")
        if (position > 0) new.setRequestProperty("Range", "bytes=$position-")
        val input = when (val status = new.responseCode) {
            206 -> {
                if (size < 0) size = new.contentLengthLong.let { if (it < 0) -1 else it + position }
                new.inputStream
            }

            200 -> {
                size = new.contentLengthLong
                // This server always starts from the beginning
                new.inputStream.also { it.skipNBytes(position) }
            }

            else -> throw IOException("Status $status")
        }
        stream = input
        return input
    }

    /** Lets go of the connection. Reading goes on with a new one. */
    fun disconnect() {
        stream = null
        connection?.disconnect()
        connection = null
    }

    override fun close() {
        closed = true
        disconnect()
    }
}
