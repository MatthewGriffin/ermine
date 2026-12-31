package chat.stoat.api.routes.microservices.gifbox

import chat.stoat.api.StoatAPIHost
import chat.stoat.api.StoatHttp
import chat.stoat.api.StoatJson
import chat.stoat.core.model.data.ActiveInstance
import io.ktor.client.plugins.retry
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The GIF service that other servers than the official one run themselves. It passes everything on
 * to Gifbox with the server's own key, and doesn't work when the server has none.
 */
internal object ServerGifbox {
    private var workingOn: String? = null
    private var failed: Pair<String, TimeMark>? = null

    suspend fun isAvailable(): Boolean {
        val server = ActiveInstance.current
        if (server.official || !StoatAPIHost.config.offersServerGifs) return false
        val gifs = server.gifs ?: return false
        if (workingOn == gifs) return true
        // Asked for with every channel that's opened
        if (failed?.let { (url, at) -> url == gifs && at.elapsedNow() < 5.minutes } == true) return false
        return try {
            categories()
            workingOn = gifs
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = gifs to TimeSource.Monotonic.markNow()
            false
        }
    }

    suspend fun categories() = GifboxCategoryList(
        categories = get<List<Category>>("categories").map {
            GifboxCategory(
                name = it.title,
                query = it.title,
                preview = GifboxMediaSet(gifLow = GifboxMedia(it.image)).takeIf { _ -> it.image.isNotEmpty() }
                    ?: GifboxMediaSet(),
            )
        },
    )

    suspend fun featured(cursor: String?) = get<Page>("trending") { parameter("position", cursor) }.toGifbox()

    suspend fun search(query: String, cursor: String?) = get<Page>("search") {
        parameter("query", query)
        parameter("position", cursor)
    }.toGifbox()

    private suspend inline fun <reified T> get(path: String, request: HttpRequestBuilder.() -> Unit = {}): T {
        val base = ActiveInstance.current.gifs ?: throw GifboxException(0, null, null)
        val response = StoatHttp.get("$base/$path") {
            // Without a key it fails every time, and retrying takes half a minute
            retry { noRetry() }
            parameter("locale", "en_US")
            request()
        }
        if (!response.status.isSuccess()) throw GifboxException(response.status.value, null, null)
        return StoatJson.decodeFromString(response.bodyAsText())
    }

    @Serializable
    private data class Category(val title: String, val image: String = "")

    @Serializable
    private data class Page(val results: List<Gif> = emptyList(), val next: String? = null) {
        fun toGifbox() = GifboxPage(results.map { it.toGifbox() }, next)
    }

    @Serializable
    private data class Gif(
        val id: String,
        val url: String,
        @SerialName("media_formats") val formats: Map<String, Media> = emptyMap(),
    ) {
        fun toGifbox(): GifboxGif {
            val gifboxId = GifboxLinks.idFromUrl(url)
            val video = (formats["tinywebm"] ?: formats["webm"])?.toGifbox()
            return GifboxGif(
                id = gifboxId ?: id,
                url = url,
                // The app has to recognise the video to find the pictures that go with it
                media = GifboxMediaSet(
                    webm = if (gifboxId == null) video else (video ?: GifboxMedia("")).copy(url = GifboxLinks.videoUrl(gifboxId)),
                ),
            )
        }
    }

    @Serializable
    private data class Media(val url: String, val dimensions: List<Int> = emptyList()) {
        fun toGifbox() = GifboxMedia(
            url = url,
            width = dimensions.getOrElse(0) { 0 },
            height = dimensions.getOrElse(1) { 0 },
        )
    }
}
