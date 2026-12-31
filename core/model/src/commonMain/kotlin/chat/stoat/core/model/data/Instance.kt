package chat.stoat.core.model.data

import kotlinx.serialization.Serializable
import kotlin.concurrent.Volatile

/**
 * Every address the app needs in order to talk to one Stoat deployment.
 *
 * On the official deployment each service has its own host. Self-hosted deployments usually put
 * them all on one domain under different paths, so never identify a service by host alone.
 * HTTP addresses have no trailing slash; [websocket] is kept exactly as the server reported it.
 */
@Serializable
data class Instance(
    val api: String,
    val webApp: String,
    val websocket: String,
    val files: String,
    val proxy: String,
    /** Invite codes are appended to this after a slash. */
    val invites: String,
    val terms: String? = null,
    val privacy: String? = null,
    val guidelines: String? = null,
    val vapidKey: String? = null,
    val official: Boolean = false,
) {
    /** What people recognise the server by, e.g. `chat.example.com`. */
    val displayName: String
        get() = webApp.substringAfter("://").trimEnd('/')

    /** The server's own way to Gifbox, or to something like it. It's always here, and not in what the server says about itself. */
    val gifs: String?
        get() = "${webApp.trimEnd('/')}/gifbox"
            // It gets the session, which a secure server must never send over an unencrypted connection
            .takeIf { it.startsWith("https://") || api.startsWith("http://") }

    companion object {
        val Official = Instance(
            api = "https://api.stoat.chat/0.8",
            webApp = "https://stoat.chat",
            websocket = "wss://events.stoat.chat",
            files = "https://cdn.stoatusercontent.com",
            proxy = "https://proxy.stoatusercontent.com",
            invites = "https://stt.gg",
            terms = "https://stoat.chat/terms",
            privacy = "https://stoat.chat/privacy",
            guidelines = "https://stoat.chat/aup",
            official = true,
        )
    }
}

/** The deployment the app is currently pointed at. Change it through `InstanceStore`. */
object ActiveInstance {
    @Volatile
    var current: Instance = Instance.Official
}
