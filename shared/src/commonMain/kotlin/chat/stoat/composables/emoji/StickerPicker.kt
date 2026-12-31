package chat.stoat.composables.emoji

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import chat.stoat.api.routes.custom.ServerSticker
import chat.stoat.core.designsystem.components.RemoteImage
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.sticker_picker_everyone
import chat.stoat.shared.resources.sticker_picker_only_you
import org.jetbrains.compose.resources.stringResource

@Composable
fun StickerPicker(
    stickers: List<ServerSticker>,
    onStickerSelected: (ServerSticker) -> Unit,
    bottomInset: Dp,
) {
    // Their own first. In both parts, the ones without a pack come first.
    val parts = remember(stickers) {
        stickers.groupBy { it.own }.toList().sortedByDescending { it.first }.map { (own, all) ->
            own to all.groupBy { it.pack }.toList().sortedBy { it.first.orEmpty() }
        }
    }
    val hasOwn = parts.firstOrNull()?.first == true

    LazyVerticalGrid(
        columns = GridCells.Adaptive(88.dp),
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 8.dp + bottomInset),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        parts.forEach { (own, packs) ->
            if (hasOwn) {
                item(key = "whose/$own", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        text = stringResource(if (own) Res.string.sticker_picker_only_you else Res.string.sticker_picker_everyone),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier
                            .padding(start = 8.dp, top = 12.dp, end = 8.dp)
                            .semantics { heading() },
                    )
                }
            }
            packs.forEach { (pack, inPack) ->
                if (pack != null) {
                    item(key = "pack/$own/$pack", span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            text = pack,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(start = 8.dp, top = 12.dp, end = 8.dp, bottom = 4.dp)
                                .semantics { heading() },
                        )
                    }
                }
                // Somebody's own sticker can have the same name as one that everyone has.
                items(inPack, key = { "$own/${it.name}/${it.file}" }) { sticker ->
                    RemoteImage(
                        url = sticker.url,
                        description = sticker.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clip(MaterialTheme.shapes.medium)
                            .clickable { onStickerSelected(sticker) }
                            .padding(8.dp),
                    )
                }
            }
        }
    }
}
