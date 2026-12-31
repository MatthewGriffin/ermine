package chat.stoat.composables.emoji

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import chat.stoat.api.routes.custom.ServerSticker
import chat.stoat.core.designsystem.components.RemoteImage
import chat.stoat.core.designsystem.icons.StoatIcons
import chat.stoat.core.designsystem.icons.painter
import chat.stoat.settings.providers.FoldedStickersProvider
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.sticker_picker_everyone
import chat.stoat.shared.resources.sticker_picker_fold
import chat.stoat.shared.resources.sticker_picker_only_you
import chat.stoat.shared.resources.sticker_picker_unfold
import kotlinx.coroutines.launch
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

    val folded = FoldedStickersProvider.folded
    val scope = rememberCoroutineScope()
    val toggle = { part: String -> scope.launch { FoldedStickersProvider.toggle(part) }; Unit }
    LaunchedEffect(Unit) { FoldedStickersProvider.load() }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(88.dp),
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 8.dp + bottomInset),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        parts.forEach { (own, packs) ->
            val whose = if (own) "own" else "everyone"
            if (hasOwn) {
                item(key = "whose/$own", span = { GridItemSpan(maxLineSpan) }) {
                    FoldHeading(
                        text = stringResource(if (own) Res.string.sticker_picker_only_you else Res.string.sticker_picker_everyone),
                        count = packs.sumOf { it.second.size },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        folded = whose in folded,
                        onToggle = { toggle(whose) },
                        modifier = Modifier.animateItem(),
                    )
                }
                if (whose in folded) return@forEach
            }
            packs.forEach { (pack, inPack) ->
                if (pack != null) {
                    val part = "$whose/$pack"
                    item(key = "pack/$own/$pack", span = { GridItemSpan(maxLineSpan) }) {
                        FoldHeading(
                            text = pack,
                            count = inPack.size,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            folded = part in folded,
                            onToggle = { toggle(part) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                    if (part in folded) return@forEach
                }
                // Somebody's own sticker can have the same name as one that everyone has.
                items(inPack, key = { "$own/${it.name}/${it.file}" }) { sticker ->
                    RemoteImage(
                        url = sticker.url,
                        description = sticker.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .animateItem()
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

/** The name of a part that can be folded away, see [FoldedStickersProvider]. */
@Composable
fun FoldHeading(
    text: String,
    count: Int,
    style: TextStyle,
    color: Color,
    folded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val arrow by animateFloatAsState(if (folded) -90f else 0f)
    val label = stringResource(if (folded) Res.string.sticker_picker_unfold else Res.string.sticker_picker_fold)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onToggle)
            .semantics { heading() }
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp),
    ) {
        Icon(
            painter = StoatIcons.Expand.painter(),
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = arrow },
        )
        Text(
            text = text,
            style = style,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
