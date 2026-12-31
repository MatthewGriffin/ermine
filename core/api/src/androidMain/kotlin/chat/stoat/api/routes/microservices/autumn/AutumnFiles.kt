package chat.stoat.api.routes.microservices.autumn

import chat.stoat.api.StoatHttp
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.jvm.javaio.copyTo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.asSource
import kotlinx.io.buffered
import java.io.File
import java.io.OutputStream

suspend fun uploadToAutumn(
    file: File,
    name: String,
    tag: String,
    contentType: ContentType,
    onProgress: (Long, Long) -> Unit = { _, _ -> }
): String = uploadToAutumn(
    size = file.length(),
    source = { file.inputStream().asSource().buffered() },
    name = name,
    tag = tag,
    contentType = contentType,
    onProgress = onProgress,
)

/** Downloads a file into [output] as it arrives, so its size doesn't matter to this device's memory. */
suspend fun downloadTo(url: String, output: OutputStream) = withContext(Dispatchers.IO) {
    StoatHttp.prepareGet(url).execute { response ->
        if (!response.status.isSuccess()) error("Failed to download: ${response.status}")
        response.bodyAsChannel().copyTo(output)
    }
}
