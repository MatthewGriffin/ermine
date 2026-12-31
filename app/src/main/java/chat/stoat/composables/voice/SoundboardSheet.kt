package chat.stoat.composables.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import chat.stoat.api.routes.custom.ServerSound
import chat.stoat.composables.emoji.FoldHeading
import chat.stoat.settings.providers.FoldedStickersProvider
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.voice_soundboard
import chat.stoat.shared.resources.voice_soundboard_muted
import chat.stoat.shared.resources.voice_soundboard_none
import chat.stoat.shared.resources.voice_soundboard_search
import chat.stoat.voice.VoiceCallManager
import kotlinx.coroutines.launch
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
        var search by rememberSaveable { mutableStateOf("") }
        if (sounds.size > MANY) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text(stringResource(Res.string.voice_soundboard_search)) },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }

        // The ones without a pack come first
        val wanted = search.trim().lowercase()
        val packs = remember(sounds, wanted) {
            sounds
                .filter { wanted in "${it.pack.orEmpty()}\n${it.name}" }
                .groupBy { it.pack }
                .toList()
                .sortedBy { it.first.orEmpty() }
        }
        val scope = rememberCoroutineScope()
        LaunchedEffect(Unit) { FoldedStickersProvider.load() }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            packs.forEach { (pack, inPack) ->
                val part = "sounds/$pack"
                // Searching looks in the folded ones too
                val folded = wanted.isEmpty() && part in FoldedStickersProvider.folded
                if (pack != null) {
                    item(key = "pack/$pack") {
                        FoldHeading(
                            text = pack,
                            count = inPack.size,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            folded = folded,
                            onToggle = { scope.launch { FoldedStickersProvider.toggle(part) } },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
                if (pack == null || !folded) {
                    item(key = "sounds/$pack") {
                        SoundChips(inPack, canPlay, Modifier.animateItem())
                    }
                }
            }
            if (packs.isEmpty()) {
                item {
                    Text(
                        text = stringResource(Res.string.voice_soundboard_none),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }
        }
    }
}

/** With fewer sounds than this, they can all be seen without searching. */
private const val MANY = 12

@Composable
private fun SoundChips(sounds: List<ServerSound>, canPlay: Boolean, modifier: Modifier = Modifier) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp),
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
