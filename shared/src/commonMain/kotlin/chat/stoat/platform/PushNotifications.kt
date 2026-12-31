package chat.stoat.platform

import androidx.compose.runtime.Composable

/** Push notification access for this device. */
interface PushNotifications {
    /** Whether this app can show notifications at all, and so whether to ask for permission. */
    val isSupported: Boolean get() = true

    /** Whether the app shows notifications itself while it runs, so there's no push service to register with. */
    val showsLocally: Boolean get() = false

    fun areNotificationsEnabled(): Boolean

    /** Whether the push service this platform relies on is available, e.g. Google Play Services. */
    fun isPushServiceAvailable(): Boolean

    /** Registers this device for push, or returns null if that failed. */
    suspend fun fetchSubscription(): PushSubscription?

    /** Stops push messages from reaching this device. */
    fun unregister() {}
}

/** A Web Push subscription in the form the server wants it. */
data class PushSubscription(val endpoint: String, val p256dh: String, val auth: String) {
    companion object {
        /** Holds the endpoint the current session is subscribed with. */
        const val KV_KEY = "pushEndpoint"
    }
}

/** Whether notifications that the app shows itself are on. They are unless someone turned them off. */
const val LOCAL_NOTIFICATIONS_KEY = "localNotifications"

/** Asks for permission to show notifications where the platform requires it. */
@Composable
expect fun rememberNotificationPermissionRequest(onResult: (granted: Boolean) -> Unit): () -> Unit

/** Whether a screen reader is exploring the screen by touch, such as TalkBack. */
@Composable
expect fun isTouchExplorationEnabled(): Boolean

/** Opens the system's notification settings for this app. */
@Composable
expect fun rememberNotificationSettingsOpener(): () -> Unit
