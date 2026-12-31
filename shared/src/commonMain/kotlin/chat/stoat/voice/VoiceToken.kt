package chat.stoat.voice

import chat.stoat.api.routes.misc.LiveKitNode
import chat.stoat.api.routes.misc.getRootRoute
import chat.stoat.api.routes.voice.JoinCallResponse
import chat.stoat.api.routes.voice.joinCall
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.voice_error_generic
import chat.stoat.shared.resources.voice_error_no_nodes
import chat.stoat.shared.resources.voice_error_not_supported
import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.StringResource
import kotlin.time.Duration.Companion.seconds

/** Why a call can't be joined, in words for the person who tried. */
class VoiceJoinException(val reason: StringResource, message: String) : Exception(message)

/** Asks for a place in the call, on the node that answers first. Throws [VoiceJoinException]. */
suspend fun fetchVoiceToken(channelId: String, probeClient: HttpClient): JoinCallResponse {
    val nodes = orExplain("Could not get root route") { getRootRoute() }.features.livekit?.nodes
        ?: throw VoiceJoinException(Res.string.voice_error_not_supported, "LiveKit is not supported by this API version")
    val node = fastestNode(nodes, probeClient)
        ?: throw VoiceJoinException(Res.string.voice_error_no_nodes, "None of ${nodes.size} LiveKit nodes answered")
    return orExplain("Could not get LiveKit token") { joinCall(channelId, node.name) }
}

private suspend fun <T> orExplain(message: String, block: suspend () -> T): T = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Logger.withTag("Voice").e(e) { message }
    throw VoiceJoinException(Res.string.voice_error_generic, message)
}

private suspend fun fastestNode(nodes: List<LiveKitNode>, client: HttpClient): LiveKitNode? =
    withTimeoutOrNull(5.seconds) {
        coroutineScope {
            val winner = CompletableDeferred<LiveKitNode?>()
            val probes = nodes.map { node ->
                launch {
                    try {
                        val url = node.publicUrl.replaceFirst("wss://", "https://").replaceFirst("ws://", "http://")
                        if (client.get(url).status.isSuccess()) winner.complete(node)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
            }
            launch {
                probes.joinAll()
                winner.complete(null)
            }
            winner.await().also { coroutineContext.cancelChildren() }
        }
    }
