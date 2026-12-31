package chat.stoat.api.settings

import chat.stoat.core.model.schemas.NotificationMute
import chat.stoat.core.model.schemas.NotificationSettings
import kotlin.time.Clock

object NotificationSettingsProvider {
    fun isChannelMuted(channelId: String, serverId: String?): Boolean =
        SyncedSettings.notifications.isMuted(channelId, serverId, Clock.System.now().toEpochMilliseconds())
}

internal fun NotificationSettings.isMuted(channelId: String, serverId: String?, now: Long): Boolean {
    fun NotificationMute?.isActive() = this != null && until.let { it == null || it > now }

    // When the server is muted, all channels are muted
    if (serverId != null && (server[serverId] == "muted" || serverMutes[serverId].isActive())) return true
    return channel[channelId] == "muted" || channelMutes[channelId].isActive()
}
