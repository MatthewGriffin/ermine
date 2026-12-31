package chat.stoat.push

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import chat.stoat.api.routes.misc.getRootRoute
import chat.stoat.platform.PushNotifications
import chat.stoat.platform.PushSubscription
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.unifiedpush.android.connector.UnifiedPush
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.seconds

/** Hands the endpoint that arrives by broadcast to whoever requested it. */
internal object PushRegistration {
    private val waiting = AtomicReference<CompletableDeferred<PushSubscription?>?>(null)
    private val mutex = Mutex()

    fun complete(subscription: PushSubscription?): Boolean =
        waiting.getAndSet(null)?.complete(subscription) ?: false

    suspend fun request(register: () -> Unit): PushSubscription? = mutex.withLock {
        val result = CompletableDeferred<PushSubscription?>()
        waiting.set(result)
        register()
        withTimeoutOrNull(20.seconds) { result.await() }.also { waiting.compareAndSet(result, null) }
    }
}

/**
 * Standard Web Push, which every Stoat server supports without a Firebase project. Messages arrive
 * through Google Play services, or through an app such as ntfy on phones without them.
 */
class UnifiedPushNotifications(private val context: Context) : PushNotifications {
    override fun areNotificationsEnabled(): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled()

    override fun isPushServiceAvailable(): Boolean = UnifiedPush.getDistributors(context).isNotEmpty()

    override suspend fun fetchSubscription(): PushSubscription? = runCatching {
        val available = UnifiedPush.getDistributors(context)
        val distributor = UnifiedPush.getSavedDistributor(context)?.takeIf { it in available }
            ?: context.packageName.takeIf { it in available }
            ?: available.firstOrNull()
            ?: return null
        val vapid = getRootRoute().vapid
        UnifiedPush.saveDistributor(context, distributor)
        PushRegistration.request {
            UnifiedPush.register(context, vapid = vapid, keyManager = PushKeys(context))
        }
    }.onFailure { Logger.withTag("Push").e(it) { "Could not register for push" } }.getOrNull()

    override fun unregister() = UnifiedPush.unregister(context, keyManager = PushKeys(context))
}
