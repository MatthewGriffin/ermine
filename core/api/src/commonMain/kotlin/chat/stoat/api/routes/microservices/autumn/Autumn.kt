package chat.stoat.api.routes.microservices.autumn

import chat.stoat.api.HitRateLimitException
import chat.stoat.api.StoatAPI
import chat.stoat.api.StoatHttp
import chat.stoat.api.StoatJson
import chat.stoat.core.model.data.STOAT_FILES
import chat.stoat.core.model.schemas.AutumnError
import chat.stoat.core.model.schemas.AutumnId
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.onUpload
import io.ktor.client.plugins.retry
import io.ktor.client.plugins.timeout
import io.ktor.client.request.forms.InputProvider
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.io.Buffer
import kotlinx.io.Source

const val MAX_ATTACHMENTS_PER_MESSAGE = 5

/** Bigger files than this aren't sent again from the start when something goes wrong. */
private const val RETRY_LIMIT_BYTES = 10_000_000L

/** The server is silent while it checks, encrypts and stores a file, which takes a while for big ones. */
private const val UPLOAD_SILENCE_MILLIS = 10 * 60_000L

/** The server refused a file. [maxBytes] is this account's limit if the file was too big. */
class UploadRejectedException(val type: String, val maxBytes: Long? = null) : Exception(type) {
    val tooLarge get() = type == "FileTooLarge"
}

suspend fun uploadToAutumn(
    bytes: ByteArray,
    name: String,
    tag: String,
    contentType: ContentType,
    onProgress: (Long, Long) -> Unit = { _, _ -> }
): String = uploadToAutumn(
    size = bytes.size.toLong(),
    source = { Buffer().apply { write(bytes) } },
    name = name,
    tag = tag,
    contentType = contentType,
    onProgress = onProgress,
)

/**
 * Uploads a file piece by piece, so its size doesn't matter to this device's memory.
 *
 * @param size the file's size, or null if it isn't known
 * @param source opens the file from its start
 */
suspend fun uploadToAutumn(
    size: Long?,
    source: () -> Source,
    name: String,
    tag: String,
    contentType: ContentType,
    onProgress: (Long, Long) -> Unit = { _, _ -> }
): String {
    val response = StoatHttp.post("$STOAT_FILES/$tag") {
        setBody(
            MultiPartFormDataContent(
                formData {
                    append(
                        "file",
                        InputProvider(size) { source() },
                        Headers.build {
                            append(HttpHeaders.ContentType, contentType.toString())
                            append(HttpHeaders.ContentDisposition, "filename=\"$name\"")
                        }
                    )
                }
            )
        )
        header(StoatAPI.TOKEN_HEADER_NAME, StoatAPI.sessionToken)
        timeout {
            requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
            socketTimeoutMillis = UPLOAD_SILENCE_MILLIS
        }
        if (size == null || size > RETRY_LIMIT_BYTES) retry { noRetry() }
        onUpload { bytesSentTotal, contentLength ->
            (contentLength ?: size)?.let { onProgress(bytesSentTotal, it) }
        }
    }

    val body = response.bodyAsText()
    if (response.status.isSuccess()) {
        return StoatJson.decodeFromString(AutumnId.serializer(), body).id
    }
    if (response.status == HttpStatusCode.TooManyRequests) throw HitRateLimitException()

    val error = runCatching { StoatJson.decodeFromString(AutumnError.serializer(), body) }.getOrNull()
    throw when {
        error != null -> UploadRejectedException(error.type, error.max)
        response.status == HttpStatusCode.PayloadTooLarge -> UploadRejectedException("FileTooLarge")
        else -> UploadRejectedException("HTTP ${response.status.value}")
    }
}
