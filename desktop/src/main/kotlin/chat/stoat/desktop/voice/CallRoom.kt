package chat.stoat.desktop.voice

import com.sun.jna.Memory
import com.sun.jna.Pointer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** One picture of a shared screen or camera. [pixels] are BGRA. */
class Picture(
    val width: Int,
    val height: Int,
    val pixels: ByteArray,
    val rotation: Int,
    /** How much wider than high each pixel is meant to be. */
    val stretch: Float = 1f,
)

/** What the room looks like now. */
data class RoomState(
    val people: Map<String, Person> = emptyMap(),
    val speaking: Set<String> = emptySet(),
    val isConnected: Boolean = false,
    val isReconnecting: Boolean = false,
    /** A LiveKit reason, once the call is over without [CallRoom.leave]. */
    val endedBecause: Int? = null,
) {
    data class Person(val identity: String, val tracks: Map<String, Track> = emptyMap()) {
        val isMuted get() = tracks.values.none { it.source == Publication.MICROPHONE && !it.isMuted }
    }

    data class Track(val sid: String, val source: Int, val isMuted: Boolean)
}

/** The connection to a call. [onChange] and [onPicture] run on the engine's threads. */
class CallRoom(
    private val onChange: (RoomState) -> Unit,
    private val onPicture: (sid: String, Picture) -> Unit,
) {
    private val sent = ConcurrentHashMap<Long, CompletableFuture<Unit>>()
    private val answers = ConcurrentHashMap<Long, CompletableFuture<EngineEvent>>()
    private val streams = ConcurrentHashMap<Long, String>()
    private val owned = ConcurrentHashMap<String, List<Long>>()
    private val handles = ConcurrentHashMap.newKeySet<Long>()
    private val listener: (EngineEvent) -> Unit = ::onEvent
    private var room = 0L
    private var participant = 0L
    private var source = 0L
    private var microphone = 0L

    @Volatile
    private var volumeOf: (identity: String, source: Int) -> Float = { _, _ -> 1f }

    @Volatile
    var state = RoomState()
        private set

    var self: String = ""
        private set

    val sound = CallSound(::send)

    /** Blocks until connected. Throws if that fails. */
    fun join(url: String, token: String) {
        CallEngine.listen(listener)
        val id = CallEngine.nextId()
        val answer = CompletableFuture<EngineEvent>().also { answers[id] = it }
        CallEngine.request(
            EngineRequest(connect = EngineRequest.Connect(url, token, EngineRequest.RoomOptions(true, false), id))
        )
        val connected = answer.get(CONNECT_SECONDS, TimeUnit.SECONDS).connected
        val result = connected?.result ?: error("Could not join: ${connected?.error}")
        room = result.room.handle.id
        self = result.self.info.identity
        handles += listOf(room, result.self.handle.id)
        update { state ->
            val people = result.others.associate { (participant, tracks) ->
                handles += participant.handle.id
                participant.info.identity to RoomState.Person(
                    participant.info.identity,
                    tracks.associate { it.also { track -> handles += track.handle.id }.info.sid to it.toTrack() },
                )
            }
            state.copy(isConnected = true, people = people + (self to RoomState.Person(self)))
        }
        // Events are kept back until now, so that none is missed
        CallEngine.request(EngineRequest(readyForRoomEvent = EngineRequest.RoomReady(room)))
        sound.start()
        participant = result.self.handle.id
        publishMicrophone()
    }

    private fun publish(track: Long, options: EngineRequest.PublishOptions): Publication {
        val id = CallEngine.nextId()
        val answer = CompletableFuture<EngineEvent>().also { answers[id] = it }
        CallEngine.request(EngineRequest(publishTrack = EngineRequest.PublishTrack(participant, track, options, id)))
        val published = answer.get(CONNECT_SECONDS, TimeUnit.SECONDS).published
        return published?.publication?.also { handles += it.handle.id } ?: error("Could not send: ${published?.error}")
    }

    /**
     * Shows [capture] to the others as a [kind] of [Publication], until it ends or [Capture.stop] is called.
     * Blocks all that time. Others see nothing until there's a first picture.
     */
    internal fun show(kind: Int, capture: Capture) {
        val isScreen = kind == Publication.SCREEN
        val owned = ArrayList<Long>()
        var videoSource = 0L
        var sid: String? = null
        var previewed = 0L
        try {
            capture.run { address, width, height ->
                if (sid == null) {
                    videoSource = CallEngine.request(
                        EngineRequest(newVideoSource = EngineRequest.NewVideoSource(0, EngineRequest.Size(width, height), isScreen))
                    ).newVideoSource!!.item.handle.id
                    owned += videoSource
                    val track = CallEngine.request(
                        EngineRequest(createVideoTrack = EngineRequest.CreateTrack(if (isScreen) "screen" else "camera", videoSource))
                    ).createVideoTrack!!.track.handle.id
                    owned += track
                    val encoding = EngineRequest.VideoEncoding(if (isScreen) SCREEN_BITS else CAMERA_BITS, FRAMES_PER_SECOND.toDouble())
                    val publication = publish(track, EngineRequest.PublishOptions(encoding, simulcast = false, source = kind))
                    sid = publication.info.sid
                    change(self) { it.copy(tracks = it.tracks + (publication.info.sid to RoomState.Track(publication.info.sid, kind, false))) }
                }
                val now = System.nanoTime()
                val buffer = EngineRequest.VideoBuffer(BGRA, width, height, address, width * 4)
                CallEngine.request(EngineRequest(captureVideoFrame = EngineRequest.CaptureVideoFrame(videoSource, buffer, now / 1000, 0)))
                // People know what's on their own screen, so a few pictures are enough
                if (now - previewed >= if (isScreen) SCREEN_PREVIEW_NANOS else 0) {
                    previewed = now
                    onPicture(sid, Picture(width, height, Pointer(address).getByteArray(0, width * height * 4), 0))
                }
            }
        } finally {
            sid?.let { published ->
                change(self) { it.copy(tracks = it.tracks - published) }
                runCatching {
                    val id = CallEngine.nextId()
                    val answer = CompletableFuture<EngineEvent>().also { answers[id] = it }
                    CallEngine.request(EngineRequest(unpublishTrack = EngineRequest.UnpublishTrack(participant, published, true, id)))
                    answer.get(3, TimeUnit.SECONDS)
                }
            }
            owned.asReversed().forEach(CallEngine::release)
        }
    }

    private fun publishMicrophone() {
        val none = EngineRequest.AudioSourceOptions(false, false, false)
        source = CallEngine.request(
            EngineRequest(newAudioSource = EngineRequest.NewAudioSource(0, none, SAMPLE_RATE, 1, 100))
        ).newAudioSource!!.item.handle.id
        microphone = CallEngine.request(
            EngineRequest(createAudioTrack = EngineRequest.CreateTrack("microphone", source))
        ).createAudioTrack!!.track.handle.id
        handles += listOf(source, microphone)
        val publication = publish(microphone, EngineRequest.PublishOptions(dtx = true, red = true, source = Publication.MICROPHONE))
        change(self) { it.copy(tracks = it.tracks + (publication.info.sid to publication.toTrack().copy(isMuted = sound.isMuted))) }
    }

    fun setMuted(muted: Boolean) {
        sound.isMuted = muted
        if (microphone != 0L) {
            CallEngine.request(EngineRequest(localTrackMute = EngineRequest.LocalTrackMute(microphone, muted)))
        }
        change(self) { person ->
            person.copy(tracks = person.tracks.mapValues { (_, track) ->
                if (track.source == Publication.MICROPHONE) track.copy(isMuted = muted) else track
            })
        }
    }

    /** Sets how loud each person and each shared screen is. Call again when that changes. */
    fun setVolumes(volume: (identity: String, source: Int) -> Float) {
        volumeOf = volume
        applyVolumes()
    }

    private fun applyVolumes() {
        for (person in state.people.values) for (track in person.tracks.values) {
            sound.tracks[track.sid]?.volume = volumeOf(person.identity, track.source)
        }
    }

    /** Blocks for a moment. */
    fun leave() {
        sound.stop()
        if (room != 0L) runCatching {
            val id = CallEngine.nextId()
            val answer = CompletableFuture<EngineEvent>().also { answers[id] = it }
            CallEngine.request(EngineRequest(disconnect = EngineRequest.Disconnect(room, id)))
            answer.get(3, TimeUnit.SECONDS)
        }
        CallEngine.stopListening(listener)
        streams.clear()
        owned.keys.toList().forEach(::releaseTrack)
        handles.toList().forEach { if (handles.remove(it)) CallEngine.release(it) }
    }

    private fun send(frame: Memory) {
        val source = source
        if (source == 0L) return
        val id = CallEngine.nextId()
        val done = CompletableFuture<Unit>().also { sent[id] = it }
        val buffer = AudioBuffer(address(frame), 1, SAMPLE_RATE, FRAME)
        CallEngine.request(EngineRequest(captureAudioFrame = EngineRequest.CaptureAudioFrame(source, buffer, id)))
        // Waits only when the engine has more than it can send
        runCatching { done.get(500, TimeUnit.MILLISECONDS) }
        sent.remove(id)
    }

    private fun onEvent(event: EngineEvent) {
        event.captured?.let { sent[it.asyncId]?.complete(Unit) }
        event.audio?.let(::onSound)
        event.video?.let(::onVideo)
        (event.connected?.asyncId ?: event.published?.asyncId ?: event.unpublished?.asyncId ?: event.disconnected?.asyncId)
            ?.let { answers.remove(it)?.complete(event) }
        event.room?.takeIf { it.room == room }?.let(::onRoom)
    }

    private fun onSound(event: EngineEvent.AudioStreamEvent) {
        val frame = event.received?.frame ?: return
        try {
            val track = streams[event.stream]?.let { sound.tracks[it] } ?: return
            val info = frame.info
            track.add(Pointer(info.data).getShortArray(0, info.samplesPerChannel * info.channels))
        } finally {
            CallEngine.release(frame.handle.id)
        }
    }

    private fun onVideo(event: EngineEvent.VideoStreamEvent) {
        val received = event.received ?: return
        try {
            val sid = streams[event.stream] ?: return
            val info = received.frame.info
            val pixels = Pointer(info.data).getByteArray(0, info.width * info.height * 4)
            onPicture(sid, Picture(info.width, info.height, pixels, received.rotation * 90))
        } finally {
            CallEngine.release(received.frame.handle.id)
        }
    }

    private fun onRoom(event: RoomEvent) {
        event.joined?.participant?.let { joined ->
            handles += joined.handle.id
            update { it.copy(people = it.people + (joined.info.identity to RoomState.Person(joined.info.identity))) }
        }
        event.left?.let { left -> update { it.copy(people = it.people - left.identity, speaking = it.speaking - left.identity) } }
        event.trackPublished?.let { (identity, publication) ->
            handles += publication.handle.id
            change(identity) { it.copy(tracks = it.tracks + (publication.info.sid to publication.toTrack())) }
        }
        event.trackUnpublished?.let { (identity, sid) -> change(identity) { it.copy(tracks = it.tracks - sid) } }
        event.trackSubscribed?.let { listenTo(it.identity, it.track) }
        event.trackUnsubscribed?.let { releaseTrack(it.sid) }
        event.trackMuted?.let { mute(it, true) }
        event.trackUnmuted?.let { mute(it, false) }
        event.speakers?.let { speakers -> update { it.copy(speaking = speakers.identities.toSet()) } }
        event.connection?.let { connection ->
            update { it.copy(isReconnecting = connection.state == RoomEvent.Connection.RECONNECTING) }
        }
        event.disconnected?.let { ended -> update { it.copy(isConnected = false, endedBecause = ended.reason) } }
    }

    private fun mute(track: RoomEvent.TrackGone, muted: Boolean) = change(track.identity) { person ->
        val known = person.tracks[track.sid] ?: return@change person
        person.copy(tracks = person.tracks + (track.sid to known.copy(isMuted = muted)))
    }

    private fun listenTo(identity: String, track: Track) {
        val sid = track.info.sid
        // Requests from inside an event could wait for themselves
        CompletableFuture.runAsync {
            val stream = if (track.info.kind == Track.AUDIO) {
                sound.tracks[sid] = Incoming().apply {
                    volume = volumeOf(identity, state.people[identity]?.tracks?.get(sid)?.source ?: Publication.MICROPHONE)
                }
                CallEngine.request(
                    EngineRequest(newAudioStream = EngineRequest.NewAudioStream(track.handle.id, 0, SAMPLE_RATE, 2, 10, 20))
                ).newAudioStream
            } else {
                CallEngine.request(
                    EngineRequest(newVideoStream = EngineRequest.NewVideoStream(track.handle.id, 0, BGRA, true, 1))
                ).newVideoStream
            }
            val id = stream!!.item.handle.id
            streams[id] = sid
            owned[sid] = listOf(id, track.handle.id)
        }
    }

    private fun releaseTrack(sid: String) {
        sound.tracks.remove(sid)
        val ids = owned.remove(sid) ?: return
        CompletableFuture.runAsync {
            ids.forEach {
                streams.remove(it)
                CallEngine.release(it)
            }
        }
    }

    private fun change(identity: String, transform: (RoomState.Person) -> RoomState.Person) = update { state ->
        val person = state.people[identity] ?: RoomState.Person(identity)
        state.copy(people = state.people + (identity to transform(person)))
    }

    private fun update(transform: (RoomState) -> RoomState) {
        val now = synchronized(this) { transform(state).also { state = it } }
        onChange(now)
    }

    private fun Publication.toTrack() = RoomState.Track(info.sid, info.source, info.muted)

    private companion object {
        const val CONNECT_SECONDS = 20L
        const val BGRA = 3
        const val SCREEN_BITS = 5_000_000L
        const val CAMERA_BITS = 2_000_000L
        const val SCREEN_PREVIEW_NANOS = 500_000_000L
    }
}
