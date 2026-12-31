package chat.stoat.api.settings

import chat.stoat.api.StoatJson
import chat.stoat.core.model.schemas.AndroidSpecificSettings
import chat.stoat.persistence.KVStorage
import co.touchlab.kermit.Logger

/**
 * Keeps the last known look on the device. Settings otherwise arrive only once connected, so the app
 * would open in its default colours and then change.
 */
object SettingsCache {
    private const val KEY = "cachedAndroidSettings"

    suspend fun restore(storage: KVStorage) {
        val saved = storage.get(KEY) ?: return
        runCatching {
            SyncedSettings.loadAndroid(
                StoatJson.decodeFromString(AndroidSpecificSettings.serializer(), saved)
            )
            LoadedSettings.hydrateWithSettings(SyncedSettings)
        }.onFailure {
            Logger.w(it) { "Ignoring unreadable cached settings" }
            LoadedSettings.reset()
        }
    }

    suspend fun save(storage: KVStorage, settings: AndroidSpecificSettings) =
        storage.set(KEY, StoatJson.encodeToString(AndroidSpecificSettings.serializer(), settings))
}
