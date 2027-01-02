package chat.stoat.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import chat.stoat.api.settings.LoadedSettings
import chat.stoat.composables.generic.ScrollingColumn
import chat.stoat.core.designsystem.components.ListHeader
import chat.stoat.core.designsystem.icons.StoatIcons
import chat.stoat.core.designsystem.icons.painter
import chat.stoat.internals.Platform
import chat.stoat.navigation.LocalDetailBesideList
import chat.stoat.navigation.Navigator
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.back
import chat.stoat.shared.resources.keyboard_shortcut_messaging_new_line
import chat.stoat.shared.resources.keyboard_shortcut_messaging_send_message
import chat.stoat.shared.resources.settings_shortcuts
import chat.stoat.shared.resources.shortcuts_attach
import chat.stoat.shared.resources.shortcuts_calls
import chat.stoat.shared.resources.shortcuts_click
import chat.stoat.shared.resources.shortcuts_close
import chat.stoat.shared.resources.shortcuts_copy
import chat.stoat.shared.resources.shortcuts_copy_menu
import chat.stoat.shared.resources.shortcuts_double_click
import chat.stoat.shared.resources.shortcuts_drag
import chat.stoat.shared.resources.shortcuts_full_screen
import chat.stoat.shared.resources.shortcuts_jump
import chat.stoat.shared.resources.shortcuts_leave_full_screen
import chat.stoat.shared.resources.shortcuts_maximise
import chat.stoat.shared.resources.shortcuts_message_menu
import chat.stoat.shared.resources.shortcuts_messages
import chat.stoat.shared.resources.shortcuts_move_picture
import chat.stoat.shared.resources.shortcuts_mute
import chat.stoat.shared.resources.shortcuts_or
import chat.stoat.shared.resources.shortcuts_paste
import chat.stoat.shared.resources.shortcuts_person_volume
import chat.stoat.shared.resources.shortcuts_pictures
import chat.stoat.shared.resources.shortcuts_play
import chat.stoat.shared.resources.shortcuts_reload
import chat.stoat.shared.resources.shortcuts_reply
import chat.stoat.shared.resources.shortcuts_reply_off
import chat.stoat.shared.resources.shortcuts_right_click
import chat.stoat.shared.resources.shortcuts_scroll
import chat.stoat.shared.resources.shortcuts_stop_editing
import chat.stoat.shared.resources.shortcuts_videos
import chat.stoat.shared.resources.shortcuts_volume
import chat.stoat.shared.resources.shortcuts_watch
import chat.stoat.shared.resources.shortcuts_window
import chat.stoat.shared.resources.shortcuts_writing
import chat.stoat.shared.resources.shortcuts_zoom
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** What's printed on a key, or what to do with the mouse. */
private class Press(val key: String? = null, val mouse: StringResource? = null)

private val doubleClick = Press(mouse = Res.string.shortcuts_double_click)
private val rightClick = Press(mouse = Res.string.shortcuts_right_click)
private val drag = Press(mouse = Res.string.shortcuts_drag)

private fun keys(vararg keys: String) = keys.map { Press(it) }

/** [ways] all do the same. The presses of one way go together. */
private class Shortcut(val does: StringResource, vararg val ways: List<Press>, val isOn: () -> Boolean = { true })

private class Group(val title: StringResource, vararg val shortcuts: Shortcut)

// Keep these true to what the app does: MessageField, Message and MessageMenuArea, and in the
// desktop app DesktopAttachmentViewer, VideoView, CallSheet and WindowFrame
private val desktopGroups = listOf(
    Group(
        Res.string.shortcuts_writing,
        Shortcut(Res.string.keyboard_shortcut_messaging_send_message, keys("Enter")),
        Shortcut(Res.string.keyboard_shortcut_messaging_new_line, keys("Shift", "Enter")),
        Shortcut(Res.string.shortcuts_paste, keys("Ctrl", "V")),
        Shortcut(Res.string.shortcuts_attach, listOf(drag)),
        Shortcut(Res.string.shortcuts_stop_editing, keys("Esc")),
    ),
    Group(
        Res.string.shortcuts_messages,
        Shortcut(Res.string.shortcuts_reply, listOf(doubleClick), isOn = { LoadedSettings.doubleClickReplies }),
        Shortcut(Res.string.shortcuts_message_menu, listOf(rightClick)),
        Shortcut(Res.string.shortcuts_copy_menu, listOf(Press("Shift"), rightClick)),
        Shortcut(Res.string.shortcuts_copy, keys("Ctrl", "C")),
    ),
    Group(
        Res.string.shortcuts_pictures,
        Shortcut(Res.string.shortcuts_zoom, listOf(Press(mouse = Res.string.shortcuts_scroll)), listOf(doubleClick)),
        Shortcut(Res.string.shortcuts_move_picture, listOf(drag)),
    ),
    Group(
        Res.string.shortcuts_videos,
        Shortcut(Res.string.shortcuts_play, keys("Space"), keys("K"), listOf(Press(mouse = Res.string.shortcuts_click))),
        Shortcut(Res.string.shortcuts_jump, keys("←"), keys("→")),
        Shortcut(Res.string.shortcuts_volume, keys("↑"), keys("↓")),
        Shortcut(Res.string.shortcuts_mute, keys("M")),
        Shortcut(Res.string.shortcuts_full_screen, keys("F"), listOf(doubleClick)),
    ),
    Group(
        Res.string.shortcuts_calls,
        Shortcut(Res.string.shortcuts_watch, listOf(Press(mouse = Res.string.shortcuts_click))),
        Shortcut(Res.string.shortcuts_person_volume, listOf(rightClick)),
        Shortcut(Res.string.shortcuts_leave_full_screen, keys("Esc"), listOf(doubleClick)),
    ),
    Group(
        Res.string.shortcuts_window,
        Shortcut(Res.string.shortcuts_reload, keys("Ctrl", "R")),
        Shortcut(Res.string.shortcuts_maximise, listOf(doubleClick)),
        Shortcut(Res.string.shortcuts_close, keys("Esc")),
    ),
)

/** For a phone or tablet with a keyboard. */
private val mobileGroups = listOf(
    Group(
        Res.string.shortcuts_writing,
        Shortcut(Res.string.keyboard_shortcut_messaging_send_message, keys("Ctrl", "Enter")),
        Shortcut(Res.string.keyboard_shortcut_messaging_new_line, keys("Enter")),
        Shortcut(Res.string.shortcuts_stop_editing, keys("Esc")),
    ),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShortcutsSettingsScreen(navigator: Navigator) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                scrollBehavior = scrollBehavior,
                title = {
                    Text(
                        stringResource(Res.string.settings_shortcuts),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    if (!LocalDetailBesideList.current) {
                        IconButton(onClick = { navigator.popBackStack() }) {
                            Icon(StoatIcons.Back.painter(), contentDescription = stringResource(Res.string.back))
                        }
                    }
                },
            )
        },
    ) { padding ->
        ScrollingColumn(contentPadding = padding) {
            (if (Platform.usesMouseAndKeyboard()) desktopGroups else mobileGroups).forEach { group ->
                item { ListHeader { Text(stringResource(group.title)) } }
                items(group.shortcuts) { ShortcutItem(it) }
            }
        }
    }
}

@Composable
private fun ShortcutItem(shortcut: Shortcut) {
    ListItem(
        headlineContent = { Text(stringResource(shortcut.does)) },
        supportingContent = if (shortcut.isOn()) null else {
            { Text(stringResource(Res.string.shortcuts_reply_off)) }
        },
        trailingContent = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                shortcut.ways.forEachIndexed { index, way ->
                    if (index > 0) Between(stringResource(Res.string.shortcuts_or))
                    way.forEachIndexed { part, press ->
                        if (part > 0) Between("+")
                        PressLabel(press)
                    }
                }
            }
        },
    )
}

@Composable
private fun Between(text: String) = Text(
    text,
    style = MaterialTheme.typography.labelMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
private fun PressLabel(press: Press) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Text(
            press.key ?: press.mouse?.let { stringResource(it) }.orEmpty(),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}
