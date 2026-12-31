package chat.stoat.composables.generic

import chat.stoat.api.routes.microservices.autumn.UploadRejectedException
import chat.stoat.api.routes.microservices.autumn.uploadToAutumn
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.upload_failed
import chat.stoat.shared.resources.upload_rejected
import chat.stoat.shared.resources.upload_too_large
import chat.stoat.shared.resources.upload_too_large_limit
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.size
import io.github.vinceglb.filekit.source
import io.ktor.http.ContentType
import kotlinx.io.buffered
import org.jetbrains.compose.resources.getString

/** Uploads a message attachment without loading it into memory. */
suspend fun uploadAttachment(
    file: PlatformFile,
    name: String,
    contentType: String,
    onProgress: (Long, Long) -> Unit,
): String = uploadToAutumn(
    size = runCatching { file.size() }.getOrNull()?.takeIf { it > 0 },
    source = { file.source().buffered() },
    name = name,
    tag = "attachments",
    contentType = ContentType.parse(contentType),
    onProgress = onProgress,
)

/** What to tell the user when [filename] couldn't be uploaded. */
suspend fun uploadErrorMessage(error: Exception, filename: String): String {
    val rejected = error as? UploadRejectedException
        ?: return getString(Res.string.upload_failed, filename)
    val limit = rejected.maxBytes
    return when {
        rejected.tooLarge && limit != null ->
            getString(Res.string.upload_too_large_limit, filename, uploadLimitText(limit))

        rejected.tooLarge -> getString(Res.string.upload_too_large, filename)
        else -> getString(Res.string.upload_rejected, filename)
    }
}

/** Limits are set in round decimal units, so show them that way: 100 MB, 1.5 GB. */
internal fun uploadLimitText(bytes: Long): String {
    val (unit, name) = when {
        bytes >= 1_000_000_000 -> 1_000_000_000L to "GB"
        bytes >= 1_000_000 -> 1_000_000L to "MB"
        else -> 1_000L to "KB"
    }
    val tenths = bytes * 10 / unit
    return if (tenths % 10 == 0L) "${tenths / 10} $name" else "${tenths / 10}.${tenths % 10} $name"
}
