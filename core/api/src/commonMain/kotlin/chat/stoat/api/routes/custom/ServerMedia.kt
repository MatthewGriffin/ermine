package chat.stoat.api.routes.custom

import chat.stoat.api.StoatHttp
import chat.stoat.api.StoatJson
import chat.stoat.core.model.data.ActiveInstance
import chat.stoat.core.model.data.STOAT_WEB_APP
import chat.stoat.core.model.schemas.AutumnResource
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/** Stickers and sounds that a server's admins added with its bot. See `server/README.md`. */
@Serializable
data class ServerMedia(
    val stickers: List<ServerSticker> = emptyList(),
    val sounds: List<ServerSound> = emptyList(),
)

@Serializable
data class ServerSticker(val name: String, val file: String, val width: Int, val height: Int) {
    val url get() = serverMediaUrl(file)

    /** Other apps show stickers as pictures. This name is how we know to show them small. */
    val sentAs get() = "sticker-$name.webp"
}

@Serializable
data class ServerSound(val name: String, val file: String, val ms: Long) {
    val url get() = serverMediaUrl(file)
}

private fun serverMediaUrl(file: String) = "${STOAT_WEB_APP.trimEnd('/')}/stoat-assets/custom/$file"

/** Empty on servers without any, which may answer with an error or with their web page. */
suspend fun fetchServerMedia(): ServerMedia {
    if (ActiveInstance.current.official) return ServerMedia()
    return try {
        val response = StoatHttp.get(serverMediaUrl("media.json"))
        if (!response.status.isSuccess()) return ServerMedia()
        StoatJson.decodeFromString(ServerMedia.serializer(), response.bodyAsText())
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        ServerMedia()
    }
}

suspend fun fetchServerMediaFile(url: String): ByteArray {
    val response = StoatHttp.get(url)
    check(response.status.isSuccess()) { "HTTP ${response.status.value}" }
    return response.bodyAsBytes()
}

private val stickerName = Regex("sticker-[a-z0-9_-]{1,32}\\.webp")

val AutumnResource.isSticker: Boolean
    get() = metadata?.type == "Image" && filename?.matches(stickerName) == true
