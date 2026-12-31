package chat.stoat.composables.emoji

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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import chat.stoat.api.routes.custom.ServerSticker
import chat.stoat.api.routes.custom.fetchOwnStickers
import chat.stoat.api.routes.custom.fetchServerMedia
import chat.stoat.api.routes.microservices.gifbox.GifboxApi
import chat.stoat.api.routes.microservices.gifbox.GifboxGif
import chat.stoat.composables.gifbox.GifPicker
import chat.stoat.composables.gifbox.rememberGifPickerState
import chat.stoat.core.designsystem.icons.StoatIcon
import chat.stoat.core.designsystem.icons.StoatIcons
import chat.stoat.core.designsystem.icons.painter
import chat.stoat.core.model.data.ActiveInstance
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.composer_picker_tab_emoji
import chat.stoat.shared.resources.composer_picker_tab_gifs
import chat.stoat.shared.resources.composer_picker_tab_stickers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun ComposerPicker(
    onEmojiSelected: (String) -> Unit,
    onGifSelected: ((GifboxGif) -> Unit)?,
    onGifLongPress: (GifboxGif) -> Unit,
    onStickerSelected: ((ServerSticker) -> Unit)?,
    tab: ComposerPickerTab,
    onTabChange: (ComposerPickerTab) -> Unit,
    onSearchFocus: (Boolean) -> Unit,
    bottomInset: Dp,
    restrictToServer: String? = null,
    currentServer: String? = null,
    content: ComposerPickerContent = rememberComposerPickerContent(),
) {
    val gifs = onGifSelected.takeIf { content.hasGifs }
    val sendSticker = onStickerSelected.takeIf { content.stickers.isNotEmpty() }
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
    val tabs = content.tabs(gifs = gifs != null, stickers = sendSticker != null)
    // The one that was open last may be missing on this server
    val shown = tab.takeIf { it in tabs } ?: ComposerPickerTab.Emoji

    Column(Modifier.fillMaxSize()) {
        ComposerPickerTabs(
            tabs = tabs,
            shown = shown,
            onTabChange = {
                onSearchFocus(false)
                onTabChange(it)
            },
        )
        Spacer(Modifier.height(8.dp))
        if (shown == ComposerPickerTab.Stickers && sendSticker != null) {
            StickerPicker(
                stickers = content.stickers,
                onStickerSelected = sendSticker,
                bottomInset = bottomInset,
            )
        } else if (shown == ComposerPickerTab.Gifs && gifs != null) {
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

/** What the current server has to pick from besides emoji. */
@Immutable
class ComposerPickerContent(val stickers: List<ServerSticker>, val hasGifs: Boolean) {
    /** The tabs there are, given what may be sent in the channel. */
    fun tabs(gifs: Boolean, stickers: Boolean): List<ComposerPickerTab> = ComposerPickerTab.entries.filter {
        when (it) {
            ComposerPickerTab.Emoji -> true
            ComposerPickerTab.Stickers -> stickers && this.stickers.isNotEmpty()
            ComposerPickerTab.Gifs -> gifs && hasGifs
        }
    }
}

/** Looks again whenever [key] changes, and shows what was there before until then. */
@Composable
fun rememberComposerPickerContent(key: Any? = Unit): ComposerPickerContent {
    val hasGifs by produceState(ActiveInstance.current.official, key) { value = GifboxApi.isAvailable() }
    val stickers by produceState(emptyList<ServerSticker>(), key) {
        value = coroutineScope {
            val own = async { fetchOwnStickers() }
            val shared = async { fetchServerMedia().stickers }
            own.await() + shared.await()
        }
    }
    return remember(hasGifs, stickers) { ComposerPickerContent(stickers, hasGifs) }
}

enum class ComposerPickerTab(internal val label: StringResource, internal val icon: StoatIcon) {
    Emoji(Res.string.composer_picker_tab_emoji, StoatIcons.Emojis),
    Stickers(Res.string.composer_picker_tab_stickers, StoatIcons.Stickers),
    Gifs(Res.string.composer_picker_tab_gifs, StoatIcons.Gif),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ComposerPickerTabs(
    tabs: List<ComposerPickerTab>,
    shown: ComposerPickerTab,
    onTabChange: (ComposerPickerTab) -> Unit,
) {
    val haptics = LocalHapticFeedback.current

    // The pane already sits on the background colour; a tinted container would add a second surface
    SecondaryTabRow(
        selectedTabIndex = tabs.indexOf(shown),
        containerColor = Color.Transparent,
    ) {
        tabs.forEach { tab ->
            PickerTab(
                selected = tab == shown,
                label = tab.label,
                icon = tab.icon,
                onClick = {
                    if (tab != shown) {
                        haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                        onTabChange(tab)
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
