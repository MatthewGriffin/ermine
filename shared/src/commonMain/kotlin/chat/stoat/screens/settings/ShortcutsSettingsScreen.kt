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
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import chat.stoat.composables.generic.ScrollingColumn
import chat.stoat.core.designsystem.components.ListHeader
import chat.stoat.core.designsystem.icons.StoatIcons
import chat.stoat.core.designsystem.icons.painter
import chat.stoat.internals.Platform
import chat.stoat.navigation.LocalDetailBesideList
import chat.stoat.navigation.Navigator
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.back
import chat.stoat.shared.resources.keyboard_shortcut_messaging
import chat.stoat.shared.resources.keyboard_shortcut_messaging_new_line
import chat.stoat.shared.resources.keyboard_shortcut_messaging_send_message
import chat.stoat.shared.resources.settings_shortcuts
import chat.stoat.shared.resources.shortcuts_close
import chat.stoat.shared.resources.shortcuts_copy
import chat.stoat.shared.resources.shortcuts_copy_menu
import chat.stoat.shared.resources.shortcuts_elsewhere
import chat.stoat.shared.resources.shortcuts_leave_full_screen
import chat.stoat.shared.resources.shortcuts_paste
import chat.stoat.shared.resources.shortcuts_stop_editing
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private class Shortcut(val does: StringResource, vararg val keys: String)

// Keep these true to what MessageField and the desktop app do
private val desktopMessaging = listOf(
    Shortcut(Res.string.keyboard_shortcut_messaging_send_message, "Enter"),
    Shortcut(Res.string.keyboard_shortcut_messaging_new_line, "Shift", "Enter"),
    Shortcut(Res.string.shortcuts_paste, "Ctrl", "V"),
    Shortcut(Res.string.shortcuts_stop_editing, "Esc"),
)
private val desktopElsewhere = listOf(
    Shortcut(Res.string.shortcuts_copy, "Ctrl", "C"),
    Shortcut(Res.string.shortcuts_copy_menu, "Shift", "Right click"),
    Shortcut(Res.string.shortcuts_leave_full_screen, "Esc"),
    Shortcut(Res.string.shortcuts_close, "Esc"),
)

/** For a phone or tablet with a keyboard. */
private val mobileMessaging = listOf(
    Shortcut(Res.string.keyboard_shortcut_messaging_send_message, "Ctrl", "Enter"),
    Shortcut(Res.string.keyboard_shortcut_messaging_new_line, "Enter"),
    Shortcut(Res.string.shortcuts_stop_editing, "Esc"),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShortcutsSettingsScreen(navigator: Navigator) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val onDesktop = Platform.usesMouseAndKeyboard()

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
            item { ListHeader { Text(stringResource(Res.string.keyboard_shortcut_messaging)) } }
            items(if (onDesktop) desktopMessaging else mobileMessaging) { ShortcutItem(it) }
            if (onDesktop) {
                item { ListHeader { Text(stringResource(Res.string.shortcuts_elsewhere)) } }
                items(desktopElsewhere) { ShortcutItem(it) }
            }
        }
    }
}

@Composable
private fun ShortcutItem(shortcut: Shortcut) {
    ListItem(
        headlineContent = { Text(stringResource(shortcut.does)) },
        trailingContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                shortcut.keys.forEach { key ->
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) {
                        Text(
                            key,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        },
    )
}
