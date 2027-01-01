@file:OptIn(ExperimentalSerializationApi::class)

package chat.stoat.desktop.voice

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber as N

// The parts of LiveKit's livekit-ffi/protocol that a call needs, with the numbers from v0.20.0. A
// "oneof" is written as fields of which only one is set, which looks the same on the wire.

@Serializable
data class EngineRequest(
    @N(3) val connect: Connect? = null,
    @N(4) val disconnect: Disconnect? = null,
    @N(5) val publishTrack: PublishTrack? = null,
    @N(6) val unpublishTrack: UnpublishTrack? = null,
    @N(15) val createVideoTrack: CreateTrack? = null,
    @N(16) val createAudioTrack: CreateTrack? = null,
    @N(17) val localTrackMute: LocalTrackMute? = null,
    @N(20) val newVideoStream: NewVideoStream? = null,
    @N(21) val newVideoSource: NewVideoSource? = null,
    @N(22) val captureVideoFrame: CaptureVideoFrame? = null,
    @N(25) val newAudioStream: NewAudioStream? = null,
    @N(26) val newAudioSource: NewAudioSource? = null,
    @N(27) val captureAudioFrame: CaptureAudioFrame? = null,
    @N(50) val newApm: NewApm? = null,
    @N(51) val apmProcess: ApmProcess? = null,
    @N(52) val apmProcessReverse: ApmProcess? = null,
    @N(53) val apmDelay: ApmDelay? = null,
    @N(83) val readyForRoomEvent: RoomReady? = null,
) {
    @Serializable
    data class Connect(
        @N(1) val url: String,
        @N(2) val token: String,
        @N(3) val options: RoomOptions,
        @N(4) val asyncId: Long,
    )

    @Serializable
    data class RoomOptions(@N(1) val autoSubscribe: Boolean, @N(2) val adaptiveStream: Boolean)

    @Serializable
    data class Disconnect(@N(1) val room: Long, @N(2) val asyncId: Long)

    @Serializable
    data class PublishTrack(
        @N(1) val participant: Long,
        @N(2) val track: Long,
        @N(3) val options: PublishOptions,
        @N(4) val asyncId: Long,
    )

    @Serializable
    data class PublishOptions(
        @N(1) val video: VideoEncoding? = null,
        @N(4) val dtx: Boolean? = null,
        @N(5) val red: Boolean? = null,
        @N(6) val simulcast: Boolean? = null,
        @N(7) val source: Int,
    )

    @Serializable
    data class VideoEncoding(@N(1) val maxBitrate: Long, @N(2) val maxFramerate: Double)

    @Serializable
    data class UnpublishTrack(
        @N(1) val participant: Long,
        @N(2) val sid: String,
        @N(3) val stop: Boolean,
        @N(4) val asyncId: Long,
    )

    @Serializable
    data class CreateTrack(@N(1) val name: String, @N(2) val source: Long)

    @Serializable
    data class LocalTrackMute(@N(1) val track: Long, @N(2) val mute: Boolean)

    @Serializable
    data class NewVideoStream(
        @N(1) val track: Long,
        @N(2) val type: Int,
        @N(3) val format: Int,
        @N(4) val normalizeStride: Boolean,
        @N(5) val queueSize: Int,
    )

    @Serializable
    data class NewVideoSource(@N(1) val type: Int, @N(2) val size: Size, @N(3) val isScreen: Boolean)

    @Serializable
    data class Size(@N(1) val width: Int, @N(2) val height: Int)

    @Serializable
    data class CaptureVideoFrame(
        @N(1) val source: Long,
        @N(2) val buffer: VideoBuffer,
        @N(3) val micros: Long,
        @N(4) val rotation: Int,
    )

    @Serializable
    data class VideoBuffer(
        @N(1) val format: Int,
        @N(2) val width: Int,
        @N(3) val height: Int,
        @N(4) val data: Long,
        @N(6) val stride: Int,
    )

    @Serializable
    data class NewAudioStream(
        @N(1) val track: Long,
        @N(2) val type: Int,
        @N(3) val sampleRate: Int,
        @N(4) val channels: Int,
        @N(7) val frameMs: Int,
        @N(8) val queueSize: Int,
    )

    @Serializable
    data class NewAudioSource(
        @N(1) val type: Int,
        @N(2) val options: AudioSourceOptions,
        @N(3) val sampleRate: Int,
        @N(4) val channels: Int,
        @N(5) val queueMs: Int,
    )

    @Serializable
    data class AudioSourceOptions(
        @N(1) val echoCancellation: Boolean,
        @N(2) val noiseSuppression: Boolean,
        @N(3) val autoGainControl: Boolean,
    )

    @Serializable
    data class CaptureAudioFrame(
        @N(1) val source: Long,
        @N(2) val buffer: AudioBuffer,
        @N(3) val asyncId: Long,
    )

    @Serializable
    data class NewApm(
        @N(1) val echoCanceller: Boolean,
        @N(2) val gainController: Boolean,
        @N(3) val highPassFilter: Boolean,
        @N(4) val noiseSuppression: Boolean,
    )

    @Serializable
    data class ApmProcess(
        @N(1) val apm: Long,
        @N(2) val data: Long,
        @N(3) val bytes: Int,
        @N(4) val sampleRate: Int,
        @N(5) val channels: Int,
    )

    @Serializable
    data class ApmDelay(@N(1) val apm: Long, @N(2) val delayMs: Int)

    @Serializable
    data class RoomReady(@N(1) val room: Long)
}

@Serializable
data class Handle(@N(1) val id: Long)

/** Anything the engine hands over that only needs to be named and released. */
@Serializable
data class Owned(@N(1) val handle: Handle)

@Serializable
data class AudioBuffer(
    @N(1) val data: Long,
    @N(2) val channels: Int,
    @N(3) val sampleRate: Int,
    @N(4) val samplesPerChannel: Int,
)

@Serializable
data class EngineResponse(
    @N(15) val createVideoTrack: CreatedTrack? = null,
    @N(16) val createAudioTrack: CreatedTrack? = null,
    @N(20) val newVideoStream: Created? = null,
    @N(21) val newVideoSource: Created? = null,
    @N(25) val newAudioStream: Created? = null,
    @N(26) val newAudioSource: Created? = null,
    @N(49) val newApm: Created? = null,
    @N(50) val apmProcess: Result? = null,
    @N(51) val apmProcessReverse: Result? = null,
) {
    @Serializable
    data class Created(@N(1) val item: Owned)

    @Serializable
    data class CreatedTrack(@N(1) val track: Track)

    @Serializable
    data class Result(@N(1) val error: String? = null)
}

@Serializable
data class Track(@N(1) val handle: Handle, @N(2) val info: Info) {
    @Serializable
    data class Info(@N(1) val sid: String, @N(3) val kind: Int = 0, @N(5) val muted: Boolean = false)

    companion object {
        const val AUDIO = 1
        const val VIDEO = 2
    }
}

@Serializable
data class Publication(@N(1) val handle: Handle, @N(2) val info: Info) {
    @Serializable
    data class Info(
        @N(1) val sid: String,
        @N(4) val source: Int = 0,
        @N(9) val muted: Boolean = false,
    )

    companion object {
        const val CAMERA = 1
        const val MICROPHONE = 2
        const val SCREEN = 3
        const val SCREEN_AUDIO = 4
    }
}

@Serializable
data class Participant(@N(1) val handle: Handle, @N(2) val info: Info) {
    @Serializable
    data class Info(@N(1) val sid: String, @N(2) val name: String = "", @N(3) val identity: String = "")
}

@Serializable
data class EngineEvent(
    @N(1) val room: RoomEvent? = null,
    @N(3) val video: VideoStreamEvent? = null,
    @N(4) val audio: AudioStreamEvent? = null,
    @N(5) val connected: Connected? = null,
    @N(7) val disconnected: Done? = null,
    @N(9) val published: Published? = null,
    @N(10) val unpublished: Done? = null,
    @N(13) val captured: Done? = null,
) {
    @Serializable
    data class Done(@N(1) val asyncId: Long)

    @Serializable
    data class Published(
        @N(1) val asyncId: Long,
        @N(2) val error: String? = null,
        @N(3) val publication: Publication? = null,
    )

    @Serializable
    data class Connected(@N(1) val asyncId: Long, @N(2) val error: String? = null, @N(3) val result: Result? = null) {
        @Serializable
        data class Result(
            @N(1) val room: Owned,
            @N(2) val self: Participant,
            @N(3) val others: List<WithTracks> = emptyList(),
        )

        @Serializable
        data class WithTracks(@N(1) val participant: Participant, @N(2) val tracks: List<Publication> = emptyList())
    }

    @Serializable
    data class AudioStreamEvent(@N(1) val stream: Long, @N(2) val received: Received? = null) {
        @Serializable
        data class Received(@N(1) val frame: Frame)

        @Serializable
        data class Frame(@N(1) val handle: Handle, @N(2) val info: AudioBuffer)
    }

    @Serializable
    data class VideoStreamEvent(@N(1) val stream: Long, @N(2) val received: Received? = null) {
        @Serializable
        data class Received(@N(1) val frame: Frame, @N(3) val rotation: Int = 0)

        @Serializable
        data class Frame(@N(1) val handle: Handle, @N(2) val info: Info)

        @Serializable
        data class Info(
            @N(2) val width: Int,
            @N(3) val height: Int,
            @N(4) val data: Long,
            @N(6) val stride: Int? = null,
        )
    }
}

@Serializable
data class RoomEvent(
    @N(1) val room: Long,
    @N(2) val joined: Joined? = null,
    @N(3) val left: Left? = null,
    @N(7) val trackPublished: TrackPublished? = null,
    @N(8) val trackUnpublished: TrackGone? = null,
    @N(9) val trackSubscribed: TrackSubscribed? = null,
    @N(10) val trackUnsubscribed: TrackGone? = null,
    @N(12) val trackMuted: TrackGone? = null,
    @N(13) val trackUnmuted: TrackGone? = null,
    @N(14) val speakers: Speakers? = null,
    @N(21) val connection: Connection? = null,
    @N(22) val disconnected: Disconnected? = null,
) {
    @Serializable
    data class Joined(@N(1) val participant: Participant)

    @Serializable
    data class Left(@N(1) val identity: String)

    @Serializable
    data class TrackPublished(@N(1) val identity: String, @N(2) val publication: Publication)

    @Serializable
    data class TrackSubscribed(@N(1) val identity: String, @N(2) val track: Track)

    /** Someone's track, by its ID. Also used for muting. */
    @Serializable
    data class TrackGone(@N(1) val identity: String, @N(2) val sid: String)

    @Serializable
    data class Speakers(@N(1) val identities: List<String> = emptyList())

    @Serializable
    data class Connection(@N(1) val state: Int = 0) {
        companion object {
            const val RECONNECTING = 2
        }
    }

    @Serializable
    data class Disconnected(@N(1) val reason: Int = 0) {
        companion object {
            /** Joined on another device, or taken out of the call. Stoat uses the second for both. */
            val REMOVED = setOf(2, 4)
        }
    }
}
