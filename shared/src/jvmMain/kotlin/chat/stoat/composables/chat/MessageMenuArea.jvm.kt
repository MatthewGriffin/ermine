package chat.stoat.composables.chat

import androidx.compose.foundation.ContextMenuState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.LocalTextContextMenu
import androidx.compose.foundation.text.TextContextMenu
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import chat.stoat.api.StoatAPI
import chat.stoat.api.internals.originalUrl
import chat.stoat.composables.markdown.withoutFormatting
import chat.stoat.core.designsystem.icons.StoatIcon
import chat.stoat.core.designsystem.icons.StoatIcons
import chat.stoat.core.designsystem.icons.painter
import chat.stoat.core.model.schemas.Message
import chat.stoat.platform.plainTextClipEntry
import chat.stoat.platform.rememberPictureCopier
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.copy_file_link
import chat.stoat.shared.resources.copy_image
import chat.stoat.shared.resources.copy_message_id
import chat.stoat.shared.resources.copy_message_link
import chat.stoat.shared.resources.copy_plain_text
import chat.stoat.shared.resources.copy_text
import chat.stoat.shared.resources.copy_user_id
import chat.stoat.shared.resources.media_viewer_more
import chat.stoat.shared.resources.message_context_sheet_actions_copy
import chat.stoat.shared.resources.message_context_sheet_actions_delete
import chat.stoat.shared.resources.message_context_sheet_actions_edit
import chat.stoat.shared.resources.message_context_sheet_actions_reply
import chat.stoat.sheets.DeleteMessageQuestion
import chat.stoat.sheets.canDelete
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Keeps track of the selected text, and leaves the menu to [MessageMenuArea]. */
@OptIn(ExperimentalFoundationApi::class)
private class SelectedText : TextContextMenu {
    private val managers = mutableSetOf<TextContextMenu.TextManager>()

    fun get(): String? = managers.firstNotNullOfOrNull { it.selectedText.text.ifEmpty { null } }

    @Composable
    override fun Area(
        textManager: TextContextMenu.TextManager,
        state: ContextMenuState,
        content: @Composable () -> Unit,
    ) {
        androidx.compose.runtime.DisposableEffect(textManager) {
            managers += textManager
            onDispose { managers -= textManager }
        }
        content()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
actual fun MessageMenuArea(
    message: Message,
    canReply: Boolean,
    onReply: () -> Unit,
    onEdit: () -> Unit,
    onMore: () -> Unit,
    content: @Composable () -> Unit,
) {
    var isCopyMenu by remember { mutableStateOf(false) }
    var openAt by remember { mutableStateOf<Offset?>(null) }
    val selected = remember { SelectedText() }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val picture = remember { MenuPicture() }
    val copyPicture = rememberPictureCopier()
    var asksToDelete by remember { mutableStateOf(false) }
    if (asksToDelete) DeleteMessageQuestion(message, onDismiss = { asksToDelete = false })

    fun copy(text: String) {
        scope.launch { clipboard.setClipEntry(plainTextClipEntry("message", text)) }
    }

    Box(
        Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                        event.changes.forEach { it.consume() }
                        picture.url = null
                        isCopyMenu = event.keyboardModifiers.isShiftPressed
                        openAt = event.changes.first().position
                    }
                }
            }
        }
    ) {
        CompositionLocalProvider(
            LocalTextContextMenu provides selected,
            LocalMenuPicture provides picture,
            content = content,
        )

        // The menu opens next to this, so it goes where the mouse is
        Box(Modifier.offset { (openAt ?: Offset.Zero).round() }.size(0.dp)) {
            DropdownMenu(expanded = openAt != null, onDismissRequest = { openAt = null }) {
                @Composable
                fun item(text: StringResource, icon: StoatIcon, isDangerous: Boolean = false, onClick: () -> Unit) = DropdownMenuItem(
                    colors = if (isDangerous) {
                        MaterialTheme.colorScheme.error.let { MenuDefaults.itemColors(textColor = it, leadingIconColor = it) }
                    } else {
                        MenuDefaults.itemColors()
                    },
                    text = { Text(stringResource(text)) },
                    leadingIcon = { Icon(icon.painter(), contentDescription = null) },
                    onClick = {
                        openAt = null
                        onClick()
                    },
                )

                val text = selected.get() ?: textWithNames(message).ifEmpty { null }
                val pictureUrl = picture.url
                if (isCopyMenu) {
                    if (text != null) item(Res.string.copy_text, StoatIcons.Copy) { copy(text) }
                    // Only worth offering if there's a difference
                    text?.let(::withoutFormatting)?.takeIf { it.isNotEmpty() && it != text.trim() }?.let { plain ->
                        item(Res.string.copy_plain_text, StoatIcons.Copy) { copy(plain) }
                    }
                    if (pictureUrl != null) item(Res.string.copy_image, StoatIcons.Copy) { copyPicture(pictureUrl) }
                    val fileUrl = pictureUrl ?: message.attachments?.singleOrNull()?.originalUrl()
                    if (fileUrl != null) item(Res.string.copy_file_link, StoatIcons.CopyLink) { copy(fileUrl) }
                    item(Res.string.copy_message_link, StoatIcons.CopyLink) { copy(webLinkTo(message)) }
                    message.id?.let { item(Res.string.copy_message_id, StoatIcons.CopyId) { copy(it) } }
                    message.author?.let { item(Res.string.copy_user_id, StoatIcons.CopyId) { copy(it) } }
                    return@DropdownMenu
                }

                if (canReply) item(Res.string.message_context_sheet_actions_reply, StoatIcons.Reply, onClick = onReply)
                if (pictureUrl != null) item(Res.string.copy_image, StoatIcons.Copy) { copyPicture(pictureUrl) }
                if (text != null) {
                    val label = if (pictureUrl == null) Res.string.message_context_sheet_actions_copy else Res.string.copy_text
                    item(label, StoatIcons.Copy) { copy(text) }
                }
                if (message.author == StoatAPI.selfId) {
                    item(Res.string.message_context_sheet_actions_edit, StoatIcons.Edit, onClick = onEdit)
                }
                if (canDelete(message)) {
                    item(Res.string.message_context_sheet_actions_delete, StoatIcons.Delete, isDangerous = true) {
                        asksToDelete = true
                    }
                }
                item(Res.string.media_viewer_more, StoatIcons.MoreOptions, onClick = onMore)
            }
        }
    }
}
