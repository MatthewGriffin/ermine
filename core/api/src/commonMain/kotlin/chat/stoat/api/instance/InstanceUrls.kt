package chat.stoat.api.instance

import chat.stoat.core.model.data.ActiveInstance
import chat.stoat.core.model.data.GIFBOX_RPC
import chat.stoat.core.model.data.Instance
import io.ktor.http.Url

/**
 * Whether [url] is [base] itself or something below it, comparing scheme, host, port and whole
 * path segments (`/api` does not contain `/apiary`).
 */
fun isUrlUnder(url: String, base: String): Boolean {
    val target = runCatching { Url(url) }.getOrNull() ?: return false
    val root = runCatching { Url(base) }.getOrNull() ?: return false
    if (target.protocol != root.protocol || target.port != root.port) return false
    if (!target.host.equals(root.host, ignoreCase = true)) return false

    val targetPath = target.segments
    val rootPath = root.segments
    if (targetPath.any { it == ".." || it == "." }) return false
    return targetPath.size >= rootPath.size && targetPath.subList(0, rootPath.size) == rootPath
}

/** Path segments of [url] below [base], or null when it is not below it. */
fun segmentsBelow(url: String, base: String): List<String>? {
    if (!isUrlUnder(url, base)) return null
    return Url(url).segments.drop(Url(base).segments.size)
}

/**
 * Whether the session token may be sent to [url]. The token grants full access to the account, so
 * it only goes to the services of the instance that issued it.
 */
fun mayReceiveSessionToken(url: String, instance: Instance = ActiveInstance.current): Boolean =
    isUrlUnder(url, instance.api) ||
            isUrlUnder(url, instance.files) ||
            // Gifbox signs people in with their official Stoat session. Other servers have their own way to it.
            (if (instance.official) GIFBOX_RPC else instance.gifs)?.let { isUrlUnder(url, it) } == true
