package chat.stoat.composables.chat

import androidx.compose.runtime.Composable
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

/**
 * Accepts files dragged here from other apps, where there's a mouse. [onFiles] gets none if they
 * can't be read, as with folders. [hint] shows while they're held over it.
 */
@Composable
expect fun Modifier.receiveDroppedFiles(enabled: Boolean, hint: String, onFiles: (List<PlatformFile>) -> Unit): Modifier
