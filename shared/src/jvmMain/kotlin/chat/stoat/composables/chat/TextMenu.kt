package chat.stoat.composables.chat

import androidx.compose.foundation.ContextMenuState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.contextMenuOpenDetector
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.LocalTextContextMenu
import androidx.compose.foundation.text.TextContextMenu
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import chat.stoat.core.designsystem.icons.StoatIcon
import chat.stoat.core.designsystem.icons.StoatIcons
import chat.stoat.core.designsystem.icons.painter
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.copy
import chat.stoat.shared.resources.cut
import chat.stoat.shared.resources.paste
import chat.stoat.shared.resources.select_all
import io.github.vinceglb.filekit.PlatformFile
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Gives all text in [content] a right-click menu that looks like the app's others. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProvideTextMenu(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalTextContextMenu provides TextMenu, content = content)

private class MenuEntry(
    val text: StringResource,
    val icon: StoatIcon,
    val isEnabled: Boolean,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalFoundationApi::class)
private object TextMenu : TextContextMenu {
    @Composable
    override fun Area(
        textManager: TextContextMenu.TextManager,
        state: ContextMenuState,
        content: @Composable () -> Unit,
    ) {
        val onFile = LocalPastedFiles.current
        var openAt by remember { mutableStateOf(Offset.Zero) }
        var entries by remember { mutableStateOf(emptyList<MenuEntry>()) }
        var isOpen by remember { mutableStateOf(false) }

        Box(
            Modifier.contextMenuOpenDetector(key = textManager to onFile) { position ->
                openAt = position
                entries = entriesFor(textManager, onFile)
                isOpen = true
            },
            propagateMinConstraints = true,
        ) {
            content()

            Box(Modifier.matchParentSize()) {
                // The menu opens next to this, so it goes where the mouse is
                Box(Modifier.offset { openAt.round() }.size(0.dp)) {
                    DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
                        entries.forEach { entry ->
                            DropdownMenuItem(
                                text = { Text(stringResource(entry.text)) },
                                leadingIcon = { Icon(entry.icon.painter(), contentDescription = null) },
                                enabled = entry.isEnabled,
                                onClick = {
                                    isOpen = false
                                    entry.onClick()
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    /** What can be done with the text now. Text that can't be changed has no entries to cut or paste. */
    private fun entriesFor(
        textManager: TextContextMenu.TextManager,
        onFile: ((PlatformFile) -> Unit)?,
    ): List<MenuEntry> {
        fun entry(text: StringResource, icon: StoatIcon, action: TextContextMenu.Action?) =
            action?.let { MenuEntry(text, icon, it.enabled, it.execute) }

        // As with Ctrl+V, pictures and files come before text
        val paste = if (onFile != null && canPasteFiles()) {
            MenuEntry(Res.string.paste, StoatIcons.Paste, isEnabled = true) {
                pastedFiles().forEach { onFile(PlatformFile(it)) }
            }
        } else {
            entry(Res.string.paste, StoatIcons.Paste, textManager.paste)
        }
        return listOfNotNull(
            entry(Res.string.cut, StoatIcons.Cut, textManager.cut),
            entry(Res.string.copy, StoatIcons.Copy, textManager.copy),
            paste,
            entry(Res.string.select_all, StoatIcons.SelectAll, textManager.selectAll),
        )
    }
}
