package chat.stoat.composables.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import chat.stoat.api.routes.custom.ServerSound
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.voice_soundboard
import chat.stoat.shared.resources.voice_soundboard_muted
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
        if (!canPlay) {
            Text(
                text = stringResource(Res.string.voice_soundboard_muted),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
        ) {
            sounds.forEach { sound ->
                FilterChip(
                    selected = VoiceCallManager.soundPlaying == sound.file,
                    enabled = canPlay,
                    onClick = { VoiceCallManager.toggleSound(sound) },
                    label = { Text(sound.name) },
                )
            }
        }
    }
}
