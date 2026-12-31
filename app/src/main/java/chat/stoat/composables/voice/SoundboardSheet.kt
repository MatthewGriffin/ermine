package chat.stoat.composables.voice

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import chat.stoat.api.routes.custom.ServerSound
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.voice_soundboard
import chat.stoat.voice.VoiceCallManager
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundboardSheet(sounds: List<ServerSound>, canPlay: Boolean, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            text = stringResource(Res.string.voice_soundboard),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        Soundboard(sounds, VoiceCallManager.soundPlaying, canPlay, VoiceCallManager::toggleSound)
    }
}
