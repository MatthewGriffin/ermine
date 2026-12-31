package chat.stoat.api.instance

import chat.stoat.api.StoatAPIHost
import chat.stoat.api.StoatJson
import chat.stoat.api.buildUserAgent
import chat.stoat.core.model.data.Instance
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Url
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

sealed interface DiscoveryResult {
    data class Found(val instance: Instance) : DiscoveryResult
    data class Failed(val reason: DiscoveryFailure) : DiscoveryResult
}

enum class DiscoveryFailure { InvalidAddress, InsecureAddress, Unreachable, NotStoat }

// Deliberately lenient: only what is needed to connect, so older and newer servers both work.
@Serializable
internal data class InstanceRoot(
    val ws: String,
    val app: String,
    val features: Features,
    val vapid: String? = null,
) {
    @Serializable
    data class Features(
        val autumn: Service,
        val january: Service,
        @SerialName("legal_links") val legalLinks: LegalLinks? = null,
    )

    @Serializable
    data class Service(val enabled: Boolean = true, val url: String = "")

    @Serializable
    data class LegalLinks(
        @SerialName("terms_of_service") val terms: String? = null,
        @SerialName("privacy_policy") val privacy: String? = null,
        val guidelines: String? = null,
    )
}

@Serializable
internal data class WellKnown(val api: String)

/** Turns what somebody typed into a base address, or null when it cannot be one. */
internal fun normaliseAddress(input: String): String? {
    val trimmed = input.trim().trimEnd('/')
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
    val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
    val scheme = withScheme.substringBefore("://").lowercase()
    if (scheme != "https" && scheme != "http") return null

    val url = runCatching { Url(withScheme) }.getOrNull() ?: return null
    // An address with a login in it is either a mistake or an attempt to disguise the real host.
    if (url.host.isBlank() || url.user != null || url.password != null) return null
    val port = if (url.port == url.protocol.defaultPort) "" else ":${url.port}"
    val path = url.segments.joinToString("") { "/$it" }
    return "$scheme://${url.host.lowercase()}$port$path"
}

internal fun InstanceRoot.toInstance(api: String): Instance? {
    fun http(value: String) = value.trimEnd('/').takeIf { it.startsWith("https://") || it.startsWith("http://") }
    fun legal(value: String?) = value?.takeIf { it.startsWith("https://") }

    val webApp = http(app) ?: return null
    if (!ws.startsWith("wss://") && !ws.startsWith("ws://")) return null
    // Never let a secure server hand the session to an unencrypted service.
    if (api.startsWith("https://")) {
        if (!ws.startsWith("wss://")) return null
        if (listOf(features.autumn, features.january).any { it.url.startsWith("http://") }) return null
    }
    val files = http(features.autumn.url) ?: "$webApp/autumn"
    if (api.startsWith("https://") && !files.startsWith("https://")) return null
    return Instance(
        api = api,
        webApp = webApp,
        websocket = ws,
        files = files,
        proxy = http(features.january.url) ?: "$webApp/january",
        invites = "$webApp/invite",
        terms = legal(features.legalLinks?.terms),
        privacy = legal(features.legalLinks?.privacy),
        guidelines = legal(features.legalLinks?.guidelines),
        vapidKey = vapid?.takeIf { it.isNotBlank() },
    )
}

class InstanceDiscovery(
    private val allowInsecure: Boolean = StoatAPIHost.config.allowHttp,
    // Separate from StoatHttp: no session token, and no slow retries while somebody is waiting.
    private val clientFactory: () -> HttpClient = {
        HttpClient(StoatAPIHost.platform.createHttpEngine()) {
            install(HttpTimeout) {
                connectTimeoutMillis = 8_000
                requestTimeoutMillis = 10_000
            }
        }
    },
) {
    suspend fun discover(input: String): DiscoveryResult {
        val address = normaliseAddress(input)
            ?: return DiscoveryResult.Failed(DiscoveryFailure.InvalidAddress)
        if (address in officialAddresses) return DiscoveryResult.Found(Instance.Official)
        if (!allowInsecure && address.startsWith("http://")) {
            return DiscoveryResult.Failed(DiscoveryFailure.InsecureAddress)
        }

        val client = clientFactory()
        try {
            var reached = false
            suspend fun fetch(url: String): String? = try {
                val response = client.get(url) { header("User-Agent", buildUserAgent("Ktor discovery")) }
                reached = true
                if (response.status.isSuccess()) response.bodyAsText() else null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }

            val advertised = fetch("$address/.well-known/stoat")
                ?.let { runCatching { StoatJson.decodeFromString<WellKnown>(it).api }.getOrNull() }
                ?.let(::normaliseAddress)
                ?.takeIf { allowInsecure || it.startsWith("https://") }

            for (api in listOfNotNull(advertised, "$address/api", address).distinct()) {
                if (api in officialAddresses) return DiscoveryResult.Found(Instance.Official)
                val body = fetch("$api/") ?: continue
                val instance = runCatching { StoatJson.decodeFromString<InstanceRoot>(body) }
                    .getOrNull()?.toInstance(api) ?: continue
                return DiscoveryResult.Found(instance)
            }
            return DiscoveryResult.Failed(
                if (reached) DiscoveryFailure.NotStoat else DiscoveryFailure.Unreachable
            )
        } finally {
            client.close()
        }
    }

    private companion object {
        val officialAddresses = setOf(
            "https://stoat.chat",
            "https://api.stoat.chat",
            Instance.Official.api,
        )
    }
}
