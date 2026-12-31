package chat.stoat.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import chat.stoat.api.StoatAPI
import chat.stoat.api.routes.push.subscribePush
import chat.stoat.persistence.KVStorage
import chat.stoat.platform.PushSubscription
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.INSTANCE_DEFAULT
import org.unifiedpush.android.connector.MessagingReceiver
import org.unifiedpush.android.connector.UnifiedPush
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage

private val log = Logger.withTag("Push")
private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

private fun BroadcastReceiver.runAsync(block: suspend () -> Unit) {
    val pending = goAsync()
    scope.launch {
        try {
            block()
        } catch (e: Exception) {
            log.e(e) { "Failed to handle push event" }
        } finally {
            pending.finish()
        }
    }
}

/** Events from whichever UnifiedPush distributor delivers our messages. */
class PushReceiver : MessagingReceiver() {
    override fun getKeyManager(context: Context) = PushKeys(context)

    override fun onNewEndpoint(context: Context, endpoint: PushEndpoint, instance: String) {
        val keys = endpoint.pubKeySet ?: return
        val subscription = PushSubscription(endpoint.url, keys.pubKey, keys.auth)
        if (PushRegistration.complete(subscription)) return

        // Nobody asked, so the push service moved us. Tell the server where to send from now on.
        runAsync {
            val kv = KVStorage(context)
            val session = kv.get("sessionToken") ?: return@runAsync
            if (kv.get(PushSubscription.KV_KEY) == null) return@runAsync
            StoatAPI.setSessionHeader(session)
            subscribePush(subscription.endpoint, subscription.auth, subscription.p256dh)
            kv.set(PushSubscription.KV_KEY, subscription.endpoint)
        }
    }

    override fun onRegistrationFailed(context: Context, reason: FailedReason, instance: String) {
        log.w { "Push registration failed: $reason" }
        PushRegistration.complete(null)
    }

    override fun onUnregistered(context: Context, instance: String) {
        runAsync { KVStorage(context).remove(PushSubscription.KV_KEY) }
    }

    override fun onMessage(context: Context, message: PushMessage, instance: String) {
        if (message.decrypted) {
            runAsync { PushNotifier(context).show(message.content.decodeToString()) }
        } else if (UnifiedPush.getSavedDistributor(context) != context.packageName) {
            // Other distributors do not pass on what is needed to read the older format.
            runAsync { PushNotifier(context).showUnreadable() }
        }
        // Otherwise LegacyPushReceiver is handling it.
    }
}

/**
 * Reads messages in the older `aesgcm` format. Their salt and sender key travel beside the body,
 * where the UnifiedPush library does not look, so they are taken from the Google broadcast itself.
 */
class LegacyPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "com.google.android.c2dm.intent.RECEIVE") return
        if (intent.getStringExtra("subtype")?.startsWith("wp:") != true) return
        val body = intent.getByteArrayExtra("rawData") ?: return
        val salt = parameter(intent.getStringExtra("encryption"), "salt")
        val sender = parameter(intent.getStringExtra("crypto-key"), "dh")

        runAsync {
            val keys = PushKeys(context)
            // The library delivers these to PushReceiver.
            if (keys.decrypt(INSTANCE_DEFAULT, body) != null) return@runAsync
            if (salt == null || sender == null) return@runAsync
            // Keys are replaced on every sign-in, so what they cannot open was meant for an
            // earlier session on this phone.
            val content = keys.decryptLegacy(INSTANCE_DEFAULT, body, salt, sender) ?: run {
                log.i { "Ignoring a push message for an earlier session" }
                return@runAsync
            }
            PushNotifier(context).show(content.decodeToString())
        }
    }

    companion object {
        /** Finds `name=value` in a header such as `dh=...;p256ecdsa=...`. */
        internal fun parameter(header: String?, name: String): ByteArray? = header
            ?.split(';', ',')
            ?.map { it.trim() }
            ?.firstOrNull { it.startsWith("$name=") }
            ?.substringAfter('=')
            ?.trim('"')
            ?.let { runCatching { PushKeys.decode(it.trimEnd('=')) }.getOrNull() }
    }
}
