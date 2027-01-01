package chat.stoat.desktop.voice

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.rememberWindowState
import chat.stoat.api.routes.custom.ServerSound
import chat.stoat.api.routes.custom.fetchSounds
import chat.stoat.composables.chat.displayNameInChannel
import chat.stoat.composables.voice.VoiceParticipant
import chat.stoat.core.designsystem.icons.StoatIcon
import chat.stoat.core.designsystem.icons.StoatIcons
import chat.stoat.core.designsystem.icons.painter
import chat.stoat.core.model.util.UserVoiceState
import chat.stoat.composables.voice.MANY_SOUNDS
import chat.stoat.composables.voice.Soundboard
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.media_viewer_fullscreen
import chat.stoat.shared.resources.voice_action_deafen
import chat.stoat.shared.resources.voice_action_disconnect
import chat.stoat.shared.resources.voice_action_mute
import chat.stoat.shared.resources.voice_action_screen_share
import chat.stoat.shared.resources.voice_action_screen_share_stop
import chat.stoat.shared.resources.voice_action_undeafen
import chat.stoat.shared.resources.voice_action_unmute
import chat.stoat.shared.resources.voice_action_video
import chat.stoat.shared.resources.voice_audio_input
import chat.stoat.shared.resources.voice_audio_output
import chat.stoat.shared.resources.voice_audio_settings_mute_stream
import chat.stoat.shared.resources.voice_audio_settings_mute_user
import chat.stoat.shared.resources.voice_audio_settings_reset
import chat.stoat.shared.resources.voice_audio_settings_stream_title
import chat.stoat.shared.resources.voice_audio_settings_volume_percent
import chat.stoat.shared.resources.voice_audio_system_default
import chat.stoat.shared.resources.voice_no_microphone
import chat.stoat.shared.resources.voice_screen_choice
import chat.stoat.shared.resources.voice_soundboard
import chat.stoat.shared.resources.voice_status_connecting
import chat.stoat.shared.resources.voice_status_reconnecting
import chat.stoat.voice.VoiceAudioSettings
import chat.stoat.voice.VoiceAudioTarget
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo

/** The call, either sliding up over the chat or in a column beside it, with its buttons at the bottom. */
@Composable
internal fun CallSheet(calls: DesktopVoiceCalls, channelId: String, onDisconnect: () -> Unit) {
    val state = calls.state
    var watching by remember { mutableStateOf<String?>(null) }
    val shown = state.people.values.flatMap { person ->
        person.tracks.values.filter { (it.source == Publication.SCREEN || it.source == Publication.CAMERA) && !it.isMuted }
            .map { person.identity to it }
    }

    shown.firstOrNull { it.second.sid == watching }?.let { (userId, track) ->
        WatchWindow(calls, track.sid, displayNameInChannel(userId, channelId), onClose = { watching = null })
    }

    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(state.people.values.toList(), key = { it.identity }) { person ->
                Participant(calls, person, channelId, speaking = person.identity in state.speaking)
            }
            items(shown, key = { it.second.sid }) { (userId, track) ->
                VideoTile(calls, track, userId, channelId, onWatch = { watching = track.sid })
            }
        }
        Column {
            val status = when {
                calls.error != null -> null
                state.isReconnecting -> Res.string.voice_status_reconnecting
                !state.isConnected -> Res.string.voice_status_connecting
                else -> null
            }
            calls.error?.let { Note(stringResource(it), MaterialTheme.colorScheme.error) }
            status?.let { Note(stringResource(it), MaterialTheme.colorScheme.onSurfaceVariant) }
            if (state.isConnected && !calls.isMuted && isWithoutMicrophone(calls)) {
                Note(stringResource(Res.string.voice_no_microphone), MaterialTheme.colorScheme.error)
            }
            Controls(calls, onDisconnect)
        }
    }
}

/** The microphone can be plugged in or pulled out at any time. */
@Composable
private fun isWithoutMicrophone(calls: DesktopVoiceCalls): Boolean {
    val missing by produceState(false) {
        while (true) {
            delay(1_000)
            value = calls.isWithoutMicrophone
        }
    }
    return missing
}

@Composable
private fun Note(text: String, colour: Color) {
    Text(text, color = colour, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(8.dp))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Participant(calls: DesktopVoiceCalls, person: RoomState.Person, channelId: String, speaking: Boolean) {
    var menuOpen by remember { mutableStateOf(false) }
    val isSelf = person.identity == calls.self
    val settings = calls.volume(person.identity, VoiceAudioTarget.USER)
    val percent = (settings.volume * 100).roundToInt()
    Box {
        VoiceParticipant(
            state = UserVoiceState(
                id = person.identity,
                isReceiving = !(isSelf && calls.isDeafened),
                isPublishing = !person.isMuted,
                screensharing = person.tracks.values.any { it.source == Publication.SCREEN },
                camera = person.tracks.values.any { it.source == Publication.CAMERA && !it.isMuted },
            ),
            channelId = channelId,
            speaking = speaking,
            locallyMuted = !isSelf && settings.muted,
            volumePercent = percent.takeIf { !isSelf && it != 100 },
            modifier = if (isSelf) Modifier else Modifier.opensMenu { menuOpen = true },
        )
        VolumeMenu(calls, person.identity, VoiceAudioTarget.USER, channelId, menuOpen) { menuOpen = false }
    }
}

/** Left or right click, as there's nothing else a click could do. */
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.opensMenu(open: () -> Unit) = combinedClickable(onLongClick = open, onClick = open)
    .rightClick(open)

@Composable
private fun VolumeMenu(
    calls: DesktopVoiceCalls,
    userId: String,
    target: VoiceAudioTarget,
    channelId: String,
    expanded: Boolean,
    onDismiss: () -> Unit,
) {
    val settings = calls.volume(userId, target)
    val set = { new: VoiceAudioSettings -> calls.setVolume(userId, target, new) }
    DropdownMenu(expanded, onDismiss) {
        Column(Modifier.width(280.dp).padding(horizontal = 16.dp, vertical = 4.dp)) {
            val name = displayNameInChannel(userId, channelId)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (target == VoiceAudioTarget.USER) name else stringResource(Res.string.voice_audio_settings_stream_title, name),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    stringResource(Res.string.voice_audio_settings_volume_percent, (settings.volume * 100).roundToInt()),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Slider(
                value = settings.volume,
                onValueChange = { set(settings.copy(volume = (it * 100).roundToInt() / 100f)) },
                valueRange = 0f..DesktopVoiceCalls.MAX_VOLUME,
                enabled = !settings.muted,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(
                        if (target == VoiceAudioTarget.USER) Res.string.voice_audio_settings_mute_user
                        else Res.string.voice_audio_settings_mute_stream
                    ),
                    modifier = Modifier.weight(1f),
                )
                Switch(settings.muted, onCheckedChange = { set(settings.copy(muted = it)) })
            }
            TextButton(onClick = { set(VoiceAudioSettings()) }, enabled = !settings.isDefault) {
                Text(stringResource(Res.string.voice_audio_settings_reset))
            }
        }
    }
}

@Composable
private fun VideoTile(
    calls: DesktopVoiceCalls,
    track: RoomState.Track,
    userId: String,
    channelId: String,
    onWatch: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val isScreen = track.source == Publication.SCREEN
    val target = if (isScreen) VoiceAudioTarget.STREAM else VoiceAudioTarget.USER
    Box(
        Modifier
            .fillMaxWidth()
            .wrapContentWidth()
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .aspectRatio(16f / 9f)
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .combinedClickable(onLongClick = { menuOpen = true }, onClick = onWatch)
            .rightClick { menuOpen = true }
    ) {
        Video(calls, track.sid)
        FilledIconButton(
            onClick = onWatch,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
            modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp),
        ) {
            Icon(StoatIcons.EnterFullscreen.painter(), stringResource(Res.string.media_viewer_fullscreen))
        }
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
        ) {
            Text(
                displayNameInChannel(userId, channelId),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        VolumeMenu(calls, userId, target, channelId, menuOpen) { menuOpen = false }
    }
}

@Composable
private fun Video(calls: DesktopVoiceCalls, sid: String) {
    val picture by calls.pictures(sid).collectAsState()
    val current = picture ?: return
    val bitmap = remember(current) {
        Bitmap().apply {
            installPixels(
                ImageInfo(current.width, current.height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE),
                current.pixels,
                current.width * 4,
            )
            setImmutable()
        }.asComposeImageBitmap()
    }
    Image(bitmap, null, Modifier.fillMaxSize().rotate(current.rotation.toFloat()), contentScale = ContentScale.Fit)
}

/** A shared screen in a window of its own. It starts full screen; Esc closes it and a double click shrinks it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WatchWindow(calls: DesktopVoiceCalls, sid: String, name: String, onClose: () -> Unit) {
    Window(
        onCloseRequest = onClose,
        state = rememberWindowState(placement = WindowPlacement.Fullscreen),
        title = name,
        undecorated = true,
        onPreviewKeyEvent = {
            (it.key == Key.Escape && it.type == KeyEventType.KeyDown).also { pressed -> if (pressed) onClose() }
        },
    ) {
        Box(
            Modifier.fillMaxSize().background(Color.Black).combinedClickable(
                interactionSource = null,
                indication = null,
                onDoubleClick = onClose,
                onClick = {},
            )
        ) { Video(calls, sid) }
    }
}

@Composable
private fun Controls(calls: DesktopVoiceCalls, onDisconnect: () -> Unit) {
    val connected = calls.state.isConnected
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    ) {
        CallButton(
            if (calls.isMuted) StoatIcons.MicrophoneMuted else StoatIcons.Microphone,
            stringResource(if (calls.isMuted) Res.string.voice_action_unmute else Res.string.voice_action_mute),
            isOn = !calls.isMuted,
            enabled = connected,
            onClick = calls::toggleMicrophone,
            modifier = Modifier.weight(1f),
        )
        CallButton(
            if (calls.isDeafened) StoatIcons.Deafened else StoatIcons.Deafen,
            stringResource(if (calls.isDeafened) Res.string.voice_action_undeafen else Res.string.voice_action_deafen),
            isOn = !calls.isDeafened,
            enabled = connected,
            onClick = { calls.toggleDeafen() },
            modifier = Modifier.weight(1f),
        )
        CallButton(
            if (calls.isShowingCamera) StoatIcons.CallCamera else StoatIcons.CallCameraOff,
            stringResource(Res.string.voice_action_video),
            isOn = calls.isShowingCamera,
            enabled = connected,
            onClick = calls::toggleCamera,
            modifier = Modifier.weight(1f),
        )
        Box(Modifier.weight(1f)) {
            CallButton(
                StoatIcons.StartScreenShare,
                stringResource(if (calls.isShowingScreen) Res.string.voice_action_screen_share_stop else Res.string.voice_action_screen_share),
                isOn = calls.isShowingScreen,
                enabled = connected,
                onClick = calls::toggleScreen,
                modifier = Modifier.fillMaxWidth(),
            )
            DropdownMenu(calls.screensToChoose.isNotEmpty(), onDismissRequest = { calls.screensToChoose = emptyList() }) {
                calls.screensToChoose.forEach { screen ->
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.voice_screen_choice, screen.name, screen.width, screen.height)) },
                        leadingIcon = { Icon(StoatIcons.StartScreenShare.painter(), null) },
                        onClick = { calls.showScreen(screen) },
                    )
                }
            }
        }
        var soundboardOpen by remember { mutableStateOf(false) }
        // Again when it opens, as there may be new ones since the call started
        val sounds by produceState(emptyList<ServerSound>(), soundboardOpen) {
            if (soundboardOpen || value.isEmpty()) fetchSounds().let { if (it.isNotEmpty()) value = it }
        }
        if (sounds.isNotEmpty()) Box(Modifier.weight(1f)) {
            CallButton(
                StoatIcons.Soundboard,
                stringResource(Res.string.voice_soundboard),
                isOn = false,
                enabled = connected,
                onClick = { soundboardOpen = true },
                modifier = Modifier.fillMaxWidth(),
            )
            DropdownMenu(soundboardOpen, onDismissRequest = { soundboardOpen = false }) {
                // A menu needs to know its size before its contents
                val height = if (sounds.size > MANY_SOUNDS) 440.dp else 200.dp
                Soundboard(sounds, calls.soundPlaying, !calls.isMuted, calls::toggleSound, Modifier.size(400.dp, height))
            }
        }
        Box(Modifier.weight(1f)) {
            var open by remember { mutableStateOf(false) }
            CallButton(
                StoatIcons.AudioOutput,
                stringResource(Res.string.voice_audio_output),
                isOn = false,
                enabled = true,
                onClick = { open = true },
                modifier = Modifier.fillMaxWidth(),
            )
            DropdownMenu(open, onDismissRequest = { open = false }) { Devices(calls) }
        }
        Button(
            onClick = onDisconnect,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ),
            modifier = Modifier.weight(2f).height(56.dp),
        ) { Icon(StoatIcons.HangUp.painter(), stringResource(Res.string.voice_action_disconnect)) }
    }
}

@Composable
private fun CallButton(
    icon: StoatIcon,
    description: String,
    isOn: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isOn) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
            contentColor = if (isOn) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
        ),
        // In a narrow column there would be no room left for the icon
        contentPadding = PaddingValues(0.dp),
        modifier = modifier.height(56.dp),
    ) { Icon(icon.painter(), description) }
}

/** What the menu for choosing a microphone and speaker shows. */
@Composable
private fun Devices(calls: DesktopVoiceCalls) {
    // Asking the system can take a moment
    val devices by produceState<Pair<List<String>, List<String>>?>(null) {
        value = withContext(Dispatchers.IO) { SoundDevices.microphones() to SoundDevices.speakers() }
    }
    val (microphones, speakers) = devices ?: return
    DeviceList(stringResource(Res.string.voice_audio_input), microphones, calls.microphone, calls::chooseMicrophone)
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    DeviceList(stringResource(Res.string.voice_audio_output), speakers, calls.speaker, calls::chooseSpeaker)
}

@Composable
private fun DeviceList(title: String, names: List<String>, chosen: String?, onChoose: (String?) -> Unit) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
    (listOf(null) + names).forEach { name ->
        DropdownMenuItem(
            text = {
                Text(
                    name ?: stringResource(Res.string.voice_audio_system_default),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 320.dp),
                )
            },
            trailingIcon = { if (name == chosen) Icon(StoatIcons.Selected.painter(), null, Modifier.size(18.dp)) },
            onClick = { onChoose(name) },
        )
    }
}
