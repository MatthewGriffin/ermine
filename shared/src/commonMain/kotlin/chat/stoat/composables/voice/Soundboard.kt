package chat.stoat.composables.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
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
import chat.stoat.composables.generic.ScrollingColumn
import chat.stoat.settings.providers.FoldedStickersProvider
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.sticker_picker_everyone
import chat.stoat.shared.resources.sticker_picker_only_you
import chat.stoat.shared.resources.voice_soundboard_muted
import chat.stoat.shared.resources.voice_soundboard_none
import chat.stoat.shared.resources.voice_soundboard_search
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** This person's own sounds and the server's, in their groups. [playing] is the file of the sound that others hear now. */
@Composable
fun Soundboard(
    sounds: List<ServerSound>,
    playing: String?,
    canPlay: Boolean,
    onToggle: (ServerSound) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        if (!canPlay) {
            Text(
                text = stringResource(Res.string.voice_soundboard_muted),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
        }
        var search by rememberSaveable { mutableStateOf("") }
        if (sounds.size > MANY_SOUNDS) {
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

        val wanted = search.trim()
        val parts = remember(sounds, wanted) { findSounds(sounds, wanted) }
        val hasOwn = sounds.any { it.own }
        val scope = rememberCoroutineScope()
        LaunchedEffect(Unit) { FoldedStickersProvider.load() }

        ScrollingColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            parts.forEach { (own, packs) ->
                // With a space, so that it's never the same as a group's
                val whose = if (own) "sounds/only you" else "sounds/for everyone"
                // Searching looks in the folded ones too
                fun isFolded(part: String) = wanted.isEmpty() && part in FoldedStickersProvider.folded
                if (hasOwn) {
                    item(key = whose) {
                        FoldHeading(
                            text = stringResource(if (own) Res.string.sticker_picker_only_you else Res.string.sticker_picker_everyone),
                            count = packs.sumOf { it.second.size },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            folded = isFolded(whose),
                            onToggle = { scope.launch { FoldedStickersProvider.toggle(whose) } },
                            modifier = Modifier.animateItem(),
                        )
                    }
                    if (isFolded(whose)) return@forEach
                }
                packs.forEach { (pack, inPack) ->
                    val part = if (own) "$whose/$pack" else "sounds/$pack"
                    if (pack != null) {
                        item(key = "pack/$own/$pack") {
                            FoldHeading(
                                text = pack,
                                count = inPack.size,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                folded = isFolded(part),
                                onToggle = { scope.launch { FoldedStickersProvider.toggle(part) } },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                    if (pack == null || !isFolded(part)) {
                        item(key = "sounds/$own/$pack") {
                            SoundChips(inPack, playing, canPlay, onToggle, Modifier.animateItem())
                        }
                    }
                }
            }
            if (parts.isEmpty()) {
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
const val MANY_SOUNDS = 12

/** The sounds with [wanted] in their name or group: this person's own first, and in both parts by group, with the ones without a group first. */
internal fun findSounds(sounds: List<ServerSound>, wanted: String) = sounds
    .filter { "${it.pack.orEmpty()}\n${it.name}".contains(wanted, ignoreCase = true) }
    .groupBy { it.own }
    .toList()
    .sortedByDescending { it.first }
    .map { (own, all) -> own to all.groupBy { it.pack }.toList().sortedBy { it.first.orEmpty() } }

@Composable
private fun SoundChips(
    sounds: List<ServerSound>,
    playing: String?,
    canPlay: Boolean,
    onToggle: (ServerSound) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp),
    ) {
        sounds.forEach { sound ->
            FilterChip(
                selected = playing == sound.file,
                enabled = canPlay,
                onClick = { onToggle(sound) },
                label = { Text(sound.name) },
            )
        }
    }
}
