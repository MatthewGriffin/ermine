package chat.stoat.composables.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import chat.stoat.media.VoiceRecorder
import io.github.vinceglb.filekit.PlatformFile

@Composable
expect fun rememberVoiceRecorder(): VoiceRecorder

interface MicrophonePermission {
    fun isGranted(): Boolean

    /** Asks for access, calling back with whether it was granted. */
    fun request()
}

@Composable
expect fun rememberMicrophonePermission(onDenied: () -> Unit): MicrophonePermission

/** Accepts files committed into a text field, such as images from the keyboard. */
expect fun Modifier.receiveCommittedFiles(onFile: (PlatformFile) -> Unit): Modifier

/** Puts the cursor into the open chat's message box, as after a click on a notification. */
object MessageBoxFocus {
    internal var requests by mutableIntStateOf(0)
        private set

    fun request() {
        requests++
    }
}

/** Takes pasted files where a text field does, for menus with an entry to paste. */
internal val LocalPastedFiles = staticCompositionLocalOf<((PlatformFile) -> Unit)?> { null }

/** Where files go that are dropped onto the window. The window itself is set up by each system's app. */
object DroppedFiles {
    /** The open chat's, or null if it can't take any. Gets an empty list if they can't be read, as with folders. */
    var receiver by mutableStateOf<((List<PlatformFile>) -> Unit)?>(null)
        internal set
}

/** Makes this the place for files that are dropped onto the window, for as long as it's shown. */
@Composable
fun ReceiveDroppedFiles(enabled: Boolean, onFiles: (List<PlatformFile>) -> Unit) {
    if (!enabled) return
    val current by rememberUpdatedState(onFiles)
    DisposableEffect(Unit) {
        val receiver = { files: List<PlatformFile> -> current(files) }
        DroppedFiles.receiver = receiver
        onDispose { if (DroppedFiles.receiver === receiver) DroppedFiles.receiver = null }
    }
}
