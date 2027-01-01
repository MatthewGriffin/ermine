package chat.stoat.desktop.voice

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chat.stoat.api.StoatJson
import chat.stoat.api.routes.custom.ServerSound
import chat.stoat.api.routes.custom.fetchServerMediaFile
import chat.stoat.persistence.KVStorage
import chat.stoat.platform.DesktopToasts
import chat.stoat.platform.ToastDuration
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.voice_error_generic
import chat.stoat.shared.resources.voice_error_not_supported
import chat.stoat.shared.resources.voice_no_camera
import chat.stoat.shared.resources.voice_removed
import chat.stoat.shared.resources.voice_share_missing_parts
import chat.stoat.shared.resources.voice_share_not_allowed
import chat.stoat.voice.VoiceAudioSettings
import chat.stoat.voice.VoiceAudioTarget
import chat.stoat.voice.VoiceCalls
import chat.stoat.voice.VoiceJoinException
import chat.stoat.voice.fetchVoiceToken
import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

/** The desktop's calls. Everything here runs on the window's thread, unless it says otherwise. */
class DesktopVoiceCalls(private val storage: KVStorage) : VoiceCalls {
    private val log = Logger.withTag("Voice")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val http by lazy { HttpClient(OkHttp) }
    private var room: CallRoom? = null
    private var session: Job? = null
    private var mutedBeforeDeafen = false

    override val isSupported get() = CallEngine.isAvailable
    override var activeChannelId: String? by mutableStateOf(null)
        private set
    override var isSheetVisible by mutableStateOf(false)
    private var requestedChannelId: String? by mutableStateOf(null)

    var state by mutableStateOf(RoomState())
        private set
    var error: StringResource? by mutableStateOf(null)
        private set
    var isMuted by mutableStateOf(false)
        private set
    var isDeafened by mutableStateOf(false)
        private set
    var microphone: String? by mutableStateOf(null)
        private set
    var speaker: String? by mutableStateOf(null)
        private set
    val self: String? get() = room?.self
    val isWithoutMicrophone: Boolean get() = room?.sound?.microphoneFailed == true

    /** The newest picture of each shared screen and camera, by track. */
    private val pictures = ConcurrentHashMap<String, MutableStateFlow<Picture?>>()
    private val volumes = VoiceAudioTarget.entries.associateWith { mutableStateMapOf<String, VoiceAudioSettings>() }

    init {
        scope.launch {
            microphone = storage.get(MICROPHONE_KEY)
            speaker = storage.get(SPEAKER_KEY)
            for ((target, map) in volumes) runCatching {
                storage.get(target.key)?.let { map.putAll(StoatJson.decodeFromString(volumesSerializer, it)) }
            }.onFailure { log.w(it) { "Unreadable volumes" } }
        }
    }

    fun pictures(sid: String): MutableStateFlow<Picture?> = pictures.getOrPut(sid) { MutableStateFlow(null) }

    override fun openSheet(channelId: String) {
        requestedChannelId = channelId
        isSheetVisible = true
    }

    @Composable
    override fun SheetContent(onDisconnect: () -> Unit) {
        val channelId = requestedChannelId ?: return
        LaunchedEffect(channelId) { join(channelId) }
        CallSheet(this, channelId, onDisconnect)
    }

    private fun join(channelId: String) {
        if (activeChannelId == channelId && error == null) return
        end()
        activeChannelId = channelId
        session = scope.launch {
            var joining: CallRoom? = null
            try {
                val place = fetchVoiceToken(channelId, http)
                val new = CallRoom(
                    onChange = { now -> scope.launch { if (room === joining) onChange(now) } },
                    onPicture = { sid, picture -> pictures(sid).value = picture },
                ).also { joining = it }
                new.sound.microphone = microphone
                new.sound.speaker = speaker
                room = new
                new.setVolumes(::volumeOf)
                withContext(Dispatchers.IO) { new.join(place.url, place.token) }
                play("join")
            } catch (e: CancellationException) {
                throw e
            } catch (e: VoiceJoinException) {
                error = e.reason
            } catch (e: Throwable) { // A missing library is an Error
                log.e(e) { "Could not join the call" }
                error = if (e is LinkageError) Res.string.voice_error_not_supported else Res.string.voice_error_generic
                joining?.let(::close)
            }
        }
    }

    private fun onChange(now: RoomState) {
        val before = state
        state = now
        val self = room?.self
        if (before.isConnected && now.isConnected) {
            if ((now.people.keys - before.people.keys - self).isNotEmpty()) play("join")
            if ((before.people.keys - now.people.keys - self).isNotEmpty()) play("leave")
            val (sharedBefore, sharedNow) = listOf(before, now).map { state ->
                state.people.values.flatMap { it.tracks.values }.filter { it.source == Publication.SCREEN }.map { it.sid }.toSet()
            }
            if ((sharedNow - sharedBefore).isNotEmpty()) play("stream_start")
            if ((sharedBefore - sharedNow).isNotEmpty()) play("stream_end")
            (sharedBefore - sharedNow).forEach(pictures::remove)
        }
        val reason = now.endedBecause ?: return
        leave()
        if (reason in RoomEvent.Disconnected.REMOVED) scope.launch {
            DesktopToasts.show(getString(Res.string.voice_removed), ToastDuration.Long)
        }
    }

    override fun leave() {
        isSheetVisible = false
        requestedChannelId = null
        end()
    }

    private fun end() {
        session?.cancel()
        session = null
        captures.values.forEach(Capture::stop)
        captures.clear()
        screensToChoose = emptyList()
        room?.let(::close)
        room = null
        activeChannelId = null
        error = null
        state = RoomState()
        isMuted = false
        isDeafened = false
        soundPlaying = null
        pictures.clear()
    }

    private fun close(room: CallRoom) {
        scope.launch(Dispatchers.IO + NonCancellable) { room.leave() }
    }

    /** For when the app closes: waits until the others see it. */
    fun leaveNow() {
        val leaving = room ?: return
        room = null
        captures.values.forEach(Capture::stop)
        leaving.leave()
    }

    fun toggleMicrophone() {
        // Speaking to people without hearing them is rarely what someone wants
        if (isDeafened) return toggleDeafen(unmute = true)
        mute(!isMuted)
        play(if (isMuted) "mute" else "unmute")
    }

    fun toggleDeafen(unmute: Boolean = false) {
        val room = room ?: return
        isDeafened = !isDeafened
        room.sound.isDeafened = isDeafened
        if (isDeafened) {
            mutedBeforeDeafen = isMuted
            mute(true)
        } else {
            mute(mutedBeforeDeafen && !unmute)
        }
        play(if (isDeafened) "deafen" else "undeafen")
    }

    private fun mute(muted: Boolean) {
        val room = room ?: return
        isMuted = muted
        if (muted) soundPlaying = null
        scope.launch(Dispatchers.IO) { room.setMuted(muted) }
    }

    /** What's being shown to the others, or about to be, by kind of [Publication]. */
    private val captures = mutableStateMapOf<Int, Capture>()
    val isShowingScreen get() = Publication.SCREEN in captures
    val isShowingCamera get() = Publication.CAMERA in captures

    /** Screens to choose from, if the system doesn't ask that itself. Empty once it does. */
    internal var screensToChoose: List<CaptureChoice> by mutableStateOf(emptyList())

    fun toggleScreen() {
        captures[Publication.SCREEN]?.let { return stopShowing(Publication.SCREEN, it) }
        show(Publication.SCREEN) {
            Captures.askForScreen() ?: run {
                val screens = Captures.screens()
                withContext(Dispatchers.Main) { screensToChoose = screens }
                null
            }
        }
    }

    internal fun showScreen(choice: CaptureChoice) {
        screensToChoose = emptyList()
        if (!isShowingScreen) show(Publication.SCREEN) { choice.capture() }
    }

    fun toggleCamera() {
        captures[Publication.CAMERA]?.let { return stopShowing(Publication.CAMERA, it) }
        show(Publication.CAMERA) { Captures.camera(null) }
    }

    /** At once for the person, while the device takes a moment longer. */
    private fun stopShowing(kind: Int, capture: Capture) {
        capture.stop()
        captures.remove(kind, capture)
    }

    private fun show(kind: Int, find: suspend () -> Capture?) {
        val room = room ?: return
        scope.launch {
            var capture: Capture? = null
            try {
                capture = withContext(Dispatchers.IO) { find() } ?: return@launch
                if (this@DesktopVoiceCalls.room !== room || kind in captures) return@launch
                captures[kind] = capture
                // Its own thread, as GLib ties what it does to one
                val ended = CompletableDeferred<Throwable?>()
                thread(name = "capture-$kind", isDaemon = true) {
                    ended.complete(runCatching { room.show(kind, capture) }.exceptionOrNull())
                }
                ended.await()?.let { throw it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) { // A missing library is an Error
                val reason = (e as? CaptureFailed)?.reason
                if (reason == CaptureFailed.Reason.CANCELLED || this@DesktopVoiceCalls.room !== room) return@launch
                log.w(e) { "Could not show $kind" }
                val text = when (reason) {
                    CaptureFailed.Reason.MISSING_PARTS -> Res.string.voice_share_missing_parts
                    CaptureFailed.Reason.NOT_ALLOWED -> Res.string.voice_share_not_allowed
                    CaptureFailed.Reason.NO_CAMERA -> Res.string.voice_no_camera
                    else -> Res.string.voice_error_generic
                }
                DesktopToasts.show(getString(text), ToastDuration.Long)
            } finally {
                capture?.let { captures.remove(kind, it) }
            }
        }
    }

    fun chooseMicrophone(name: String?) {
        microphone = name
        room?.sound?.microphone = name
        remember(MICROPHONE_KEY, name)
    }

    fun chooseSpeaker(name: String?) {
        speaker = name
        room?.sound?.speaker = name
        remember(SPEAKER_KEY, name)
    }

    private fun remember(key: String, value: String?) {
        scope.launch { if (value == null) storage.remove(key) else storage.set(key, value) }
    }

    fun volume(userId: String, target: VoiceAudioTarget) = volumes.getValue(target)[userId] ?: VoiceAudioSettings()

    fun setVolume(userId: String, target: VoiceAudioTarget, settings: VoiceAudioSettings) {
        val map = volumes.getValue(target)
        if (settings.isDefault) map.remove(userId) else map[userId] = settings
        room?.setVolumes(::volumeOf)
        remember(target.key, map.toMap().takeIf { it.isNotEmpty() }?.let { StoatJson.encodeToString(volumesSerializer, it) })
    }

    /** Also asked by the engine's threads. */
    private fun volumeOf(userId: String, source: Int): Float {
        val target = if (source == Publication.SCREEN_AUDIO) VoiceAudioTarget.STREAM else VoiceAudioTarget.USER
        return volume(userId, target).run { if (muted) 0f else volume.coerceIn(0f, MAX_VOLUME) }
    }

    /** The file of the soundboard's sound that others hear now. */
    var soundPlaying: String? by mutableStateOf(null)
        private set
    private var soundJob: Job? = null

    fun toggleSound(sound: ServerSound) {
        val room = room ?: return
        soundJob?.cancel()
        if (soundPlaying == sound.file) {
            room.sound.shared = null
            room.sound.stopClips()
            soundPlaying = null
            return
        }
        soundPlaying = sound.file
        soundJob = scope.launch {
            try {
                val (mono, stereo) = withContext(Dispatchers.IO) {
                    val wav = fetchServerMediaFile(sound.url)
                    Clip.read(wav, 1) to Clip.read(wav, 2)
                }
                if (soundPlaying != sound.file || this@DesktopVoiceCalls.room !== room) return@launch
                room.sound.stopClips()
                room.sound.shared = Clip(mono)
                room.sound.play(Clip(stereo))
                delay(mono.size * 1000L / SAMPLE_RATE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.w(e) { "Could not play ${sound.name}" }
                DesktopToasts.show(getString(Res.string.voice_error_generic), ToastDuration.Short)
            }
            if (soundPlaying == sound.file) soundPlaying = null
        }
    }

    private fun play(name: String) {
        val samples = sounds.getOrPut(name) {
            Clip.read(DesktopVoiceCalls::class.java.getResource("/sounds/$name.wav")!!.readBytes(), 2)
        }
        room?.sound?.play(Clip(samples))
    }

    private val sounds = HashMap<String, ShortArray>()

    companion object {
        const val MAX_VOLUME = 2f
        private const val MICROPHONE_KEY = "voice_microphone"
        private const val SPEAKER_KEY = "voice_speaker"
        private val volumesSerializer = MapSerializer(String.serializer(), VoiceAudioSettings.serializer())
        private val VoiceAudioTarget.key get() = "voice_${name.lowercase()}_audio_settings"
    }
}
