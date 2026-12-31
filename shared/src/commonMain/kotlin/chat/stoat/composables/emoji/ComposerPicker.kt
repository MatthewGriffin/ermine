package chat.stoat.composables.emoji

import chat.stoat.api.routes.custom.ServerSticker
import chat.stoat.api.routes.custom.fetchOwnStickers
import chat.stoat.api.routes.custom.fetchServerMedia
import chat.stoat.core.model.data.ActiveInstance
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LeadingIconTab
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import chat.stoat.api.routes.microservices.gifbox.GifboxGif
import chat.stoat.composables.gifbox.GifPicker
import chat.stoat.composables.gifbox.rememberGifPickerState
import chat.stoat.core.designsystem.icons.StoatIcon
import chat.stoat.core.designsystem.icons.StoatIcons
import chat.stoat.core.designsystem.icons.painter
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.composer_picker_tab_emoji
import chat.stoat.shared.resources.composer_picker_tab_gifs
import chat.stoat.shared.resources.composer_picker_tab_stickers
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

@Composable
fun ComposerPicker(
    onEmojiSelected: (String) -> Unit,
    onGifSelected: ((GifboxGif) -> Unit)?,
    onGifLongPress: (GifboxGif) -> Unit,
    onStickerSelected: ((ServerSticker) -> Unit)?,
    showGifs: Boolean,
    onShowGifsChange: (Boolean) -> Unit,
    onSearchFocus: (Boolean) -> Unit,
    bottomInset: Dp,
    restrictToServer: String? = null,
    currentServer: String? = null,
) {
    // Gifbox accounts are tied to the official deployment, and only other servers have stickers,
    // so there are never both.
    val official = ActiveInstance.current.official
    val stickers by produceState(emptyList<ServerSticker>()) {
        value = coroutineScope {
            val own = async { fetchOwnStickers() }
            val shared = async { fetchServerMedia().stickers }
            own.await() + shared.await()
        }
    }
    val gifs = onGifSelected.takeIf { official }
    val sendSticker = onStickerSelected.takeIf { stickers.isNotEmpty() }
    if (gifs == null && sendSticker == null) {
        EmojiPicker(
            onEmojiSelected = onEmojiSelected,
            bottomInset = bottomInset,
            onSearchFocus = onSearchFocus,
            restrictToServer = restrictToServer,
            currentServer = currentServer,
        )
        return
    }

    val gifPickerState = rememberGifPickerState()

    Column(Modifier.fillMaxSize()) {
        ComposerPickerTabs(
            showGifs = showGifs,
            stickers = sendSticker != null,
            onShowGifsChange = {
                onSearchFocus(false)
                onShowGifsChange(it)
            },
        )
        Spacer(Modifier.height(8.dp))
        if (showGifs && sendSticker != null) {
            StickerPicker(
                stickers = stickers,
                onStickerSelected = sendSticker,
                bottomInset = bottomInset,
            )
        } else if (showGifs && gifs != null) {
            GifPicker(
                state = gifPickerState,
                onGifSelected = gifs,
                onGifLongPress = onGifLongPress,
                onSearchFocus = onSearchFocus,
                bottomInset = bottomInset,
            )
        } else {
            EmojiPicker(
                onEmojiSelected = onEmojiSelected,
                bottomInset = bottomInset,
                onSearchFocus = onSearchFocus,
                restrictToServer = restrictToServer,
                currentServer = currentServer,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ComposerPickerTabs(
    showGifs: Boolean,
    stickers: Boolean,
    onShowGifsChange: (Boolean) -> Unit,
) {
    val haptics = LocalHapticFeedback.current

    // The pane already sits on the background colour; a tinted container would add a second surface
    SecondaryTabRow(
        selectedTabIndex = if (showGifs) 1 else 0,
        containerColor = Color.Transparent,
    ) {
        listOf(false, true).forEach { gifs ->
            PickerTab(
                selected = showGifs == gifs,
                label = when {
                    !gifs -> Res.string.composer_picker_tab_emoji
                    stickers -> Res.string.composer_picker_tab_stickers
                    else -> Res.string.composer_picker_tab_gifs
                },
                icon = when {
                    !gifs -> StoatIcons.Emojis
                    stickers -> StoatIcons.Stickers
                    else -> StoatIcons.Gif
                },
                onClick = {
                    if (showGifs != gifs) {
                        haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                        onShowGifsChange(gifs)
                    }
                },
            )
        }
    }
}

@Composable
private fun PickerTab(
    selected: Boolean,
    label: StringResource,
    icon: StoatIcon,
    onClick: () -> Unit,
) {
    LeadingIconTab(
        selected = selected,
        onClick = onClick,
        text = { Text(stringResource(label), style = MaterialTheme.typography.titleSmall) },
        icon = { Icon(painter = icon.painter(), contentDescription = null) },
        selectedContentColor = MaterialTheme.colorScheme.primary,
        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
