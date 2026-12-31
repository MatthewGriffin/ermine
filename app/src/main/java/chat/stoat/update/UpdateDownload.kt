package chat.stoat.update

import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import kotlin.coroutines.coroutineContext

/**
 * Downloads [size] bytes to [file], going on from what an earlier try left there.
 * It does not check the contents, so compare the checksum before using them.
 */
internal suspend fun downloadResuming(
    file: File,
    size: Long,
    connect: () -> HttpURLConnection,
    onProgress: (Long) -> Unit,
) {
    file.parentFile?.mkdirs()
    if (file.length() > size) file.delete()
    var done = file.length()
    onProgress(done)
    if (done == size) return

    val connection = connect()
    try {
        connection.setRequestProperty("Accept-Encoding", "identity")
        if (done > 0) connection.setRequestProperty("Range", "bytes=$done-")
        when (val status = connection.responseCode) {
            206 -> if (connection.getHeaderField("Content-Range")?.startsWith("bytes $done-") != true) {
                file.delete()
                throw IOException("Got a different part than asked for")
            }

            200 -> done = 0 // Everything, from the start.
            416 -> {
                file.delete()
                throw IOException("The server has a different file")
            }

            else -> throw IOException("Status $status")
        }
        connection.inputStream.use { input ->
            FileOutputStream(file, done > 0).use { output ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    coroutineContext.ensureActive()
                    if (read < 0) break
                    if (done + read > size) throw IOException("The download is too long")
                    output.write(buffer, 0, read)
                    done += read
                    onProgress(done)
                }
            }
        }
        if (done < size) throw IOException("The download stopped early")
    } finally {
        connection.disconnect()
    }
}
