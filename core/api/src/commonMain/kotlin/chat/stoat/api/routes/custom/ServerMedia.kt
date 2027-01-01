package chat.stoat.api.routes.custom

import chat.stoat.api.StoatHttp
import chat.stoat.api.StoatJson
import chat.stoat.api.routes.sync.getKeys
import chat.stoat.core.model.data.ActiveInstance
import chat.stoat.core.model.data.STOAT_WEB_APP
import chat.stoat.core.model.schemas.AutumnResource
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** Stickers and sounds that a server's admins added with its bot. See `server/README.md`. */
@Serializable
data class ServerMedia(
    val stickers: List<ServerSticker> = emptyList(),
    val sounds: List<ServerSound> = emptyList(),
)

@Serializable
data class ServerSticker(
    val name: String,
    val file: String,
    val width: Int,
    val height: Int,
    val pack: String? = null,
    /** Only in this person's own list. */
    @Transient val own: Boolean = false,
) {
    val url get() = serverMediaUrl(file)

    /** Other apps show stickers as pictures. This name is how we know to show them small. */
    val sentAs get() = "sticker-$name.webp"
}

@Serializable
data class ServerSound(
    val name: String,
    val file: String,
    val ms: Long,
    val pack: String? = null,
    /** Only in this person's own list. */
    @Transient val own: Boolean = false,
) {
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

/** Someone this person posts as. Messages can start with [before] or end with [after] instead of picking them. */
@Serializable
data class OwnCharacter(
    val name: String,
    val file: String? = null,
    val before: String = "",
    val after: String = "",
) {
    val avatar get() = file?.let(::serverMediaUrl)
}

@Serializable
private data class OwnCharacters(val characters: List<OwnCharacter> = emptyList())

private const val OWN_CHARACTERS = "own_characters"
private val characterFile = Regex("faces/[0-9a-f]{32}\\.webp")

internal fun readOwnCharacters(text: String): List<OwnCharacter> =
    StoatJson.decodeFromString(OwnCharacters.serializer(), text).characters
        .filter { it.name.length in 1..32 && it.file?.matches(characterFile) != false }
        .distinctBy { it.name }

suspend fun fetchOwnCharacters(): List<OwnCharacter> = fetchOwn(OWN_CHARACTERS, ::readOwnCharacters)

/**
 * Who [text] is meant to come from, going by what's before and after it, and what they say. Null if it's
 * nobody's, or if there'd be nothing left of it.
 */
fun List<OwnCharacter>.speakerOf(text: String): Pair<OwnCharacter, String>? = this
    .filter { it.before.isNotEmpty() || it.after.isNotEmpty() }
    .sortedByDescending { it.before.length + it.after.length }
    .firstNotNullOfOrNull { character ->
        if (text.length < character.before.length + character.after.length) return@firstNotNullOfOrNull null
        if (!text.startsWith(character.before, true) || !text.endsWith(character.after, true)) return@firstNotNullOfOrNull null
        text.substring(character.before.length, text.length - character.after.length).trim()
            .takeIf { it.isNotEmpty() }?.let { character to it }
    }

/** Whether [url] is a picture the server's own web app has, which needs no detour past the link previews. */
fun isServerMedia(url: String) = url.startsWith(serverMediaUrl(""))

private const val OWN_STICKERS = "own_stickers"
private const val OWN_SOUNDS = "own_sounds"
private val ownSticker = Regex("own/[0-9a-f]{32}\\.webp")
private val ownSound = Regex("own/[0-9a-f]{32}\\.wav")

internal fun readOwnStickers(text: String): List<ServerSticker> =
    StoatJson.decodeFromString(ServerMedia.serializer(), text).stickers
        .filter { it.file.matches(ownSticker) }
        .distinctBy { it.file }
        .map { it.copy(own = true) }

internal fun readOwnSounds(text: String): List<ServerSound> =
    StoatJson.decodeFromString(ServerMedia.serializer(), text).sounds
        .filter { it.file.matches(ownSound) }
        .distinctBy { it.file }
        .map { it.copy(own = true) }

suspend fun fetchOwnStickers(): List<ServerSticker> = fetchOwn(OWN_STICKERS, ::readOwnStickers)

/** This person's own sounds, and then the ones everyone has. */
suspend fun fetchSounds(): List<ServerSound> = coroutineScope {
    val own = async { fetchOwn(OWN_SOUNDS, ::readOwnSounds) }
    val shared = async { fetchServerMedia().sounds }
    own.await() + shared.await()
}

/** The bot keeps what people added for themselves in their account's settings, which only they can read. */
private suspend fun <T> fetchOwn(key: String, read: (String) -> List<T>): List<T> {
    if (ActiveInstance.current.official) return emptyList()
    return try {
        getKeys(key)[key]?.let { read(it.value) }.orEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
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
