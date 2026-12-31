package chat.stoat.voice

import kotlinx.serialization.Serializable

enum class VoiceAudioTarget {
    USER,
    STREAM,
}

/** How loud someone, or their shared screen, is for the person using this app. */
@Serializable
data class VoiceAudioSettings(
    val volume: Float = DEFAULT_VOLUME,
    val muted: Boolean = false,
) {
    val isDefault: Boolean
        get() = volume == DEFAULT_VOLUME && !muted

    companion object {
        const val DEFAULT_VOLUME = 1f
    }
}
