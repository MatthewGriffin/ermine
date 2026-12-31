package chat.stoat.api.instance

import chat.stoat.api.StoatAPI
import chat.stoat.api.StoatJson
import chat.stoat.api.settings.LoadedSettings
import chat.stoat.core.model.data.ActiveInstance
import chat.stoat.core.model.data.Instance
import chat.stoat.persistence.KVStorage
import co.touchlab.kermit.Logger

/** Remembers which instance the app uses. */
object InstanceStore {
    private const val KEY = "instance"
    private val sessionKeys =
        listOf("sessionToken", "sessionId", "selfId", "selfName", "selfAvatarUrl", "pushEndpoint", "currentDestination")

    /** Must finish before anything talks to the network, whichever component started the process. */
    suspend fun restore(storage: KVStorage) {
        val saved = storage.get(KEY) ?: return
        runCatching { StoatJson.decodeFromString<Instance>(saved) }
            .onSuccess { ActiveInstance.current = it }
            .onFailure {
                // Without its server the saved session is useless, and must not reach another one.
                Logger.e(it) { "Saved instance is unreadable, signing out" }
                sessionKeys.forEach { key -> storage.remove(key) }
                storage.remove(KEY)
            }
    }

    /** Switches instance. Anything belonging to the previous one is dropped first. */
    suspend fun select(storage: KVStorage, instance: Instance) {
        if (instance.api != ActiveInstance.current.api) {
            sessionKeys.forEach { storage.remove(it) }
            LoadedSettings.reset()
            StoatAPI.logout()
        }
        storage.set(KEY, StoatJson.encodeToString(Instance.serializer(), instance))
        ActiveInstance.current = instance
    }
}
