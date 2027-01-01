package chat.stoat.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import chat.stoat.api.StoatAPI
import chat.stoat.api.internals.PermissionBit
import chat.stoat.api.internals.Roles
import chat.stoat.api.internals.has
import chat.stoat.api.routes.channel.deleteMessage
import chat.stoat.api.routes.channel.pinMessage
import chat.stoat.api.routes.channel.react
import chat.stoat.api.routes.channel.unpinMessage
import chat.stoat.callbacks.UiCallbacks
import chat.stoat.composables.chat.Message
import chat.stoat.composables.chat.textWithNames
import chat.stoat.composables.chat.webLinkTo
import chat.stoat.composables.generic.verticalScrollWithBar
import chat.stoat.core.designsystem.components.SheetButton
import chat.stoat.core.designsystem.components.StoatButtonDefaults
import chat.stoat.core.designsystem.icons.StoatIcons
import chat.stoat.core.designsystem.icons.painter
import chat.stoat.core.model.schemas.ChannelType
import chat.stoat.internals.Platform
import chat.stoat.internals.extensions.rememberChannelPermissions
import chat.stoat.platform.LocalToaster
import chat.stoat.platform.show
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.copied
import chat.stoat.shared.resources.forward
import chat.stoat.shared.resources.message_context_sheet_actions_copy
import chat.stoat.shared.resources.message_context_sheet_actions_copy_failed_empty
import chat.stoat.shared.resources.message_context_sheet_actions_copy_id
import chat.stoat.shared.resources.message_context_sheet_actions_copy_id_copied
import chat.stoat.shared.resources.message_context_sheet_actions_copy_link
import chat.stoat.shared.resources.message_context_sheet_actions_copy_link_copied
import chat.stoat.shared.resources.message_context_sheet_actions_delete
import chat.stoat.shared.resources.message_context_sheet_actions_delete_confirmation_body
import chat.stoat.shared.resources.message_context_sheet_actions_delete_confirmation_no
import chat.stoat.shared.resources.message_context_sheet_actions_delete_confirmation_title
import chat.stoat.shared.resources.message_context_sheet_actions_delete_confirmation_yes
import chat.stoat.shared.resources.message_context_sheet_actions_edit
import chat.stoat.shared.resources.message_context_sheet_actions_mark_unread
import chat.stoat.shared.resources.message_context_sheet_actions_pin
import chat.stoat.shared.resources.message_context_sheet_actions_pin_failed
import chat.stoat.shared.resources.message_context_sheet_actions_react
import chat.stoat.shared.resources.message_context_sheet_actions_reply
import chat.stoat.shared.resources.message_context_sheet_actions_report
import chat.stoat.shared.resources.message_context_sheet_actions_unpin
import chat.stoat.shared.resources.message_context_sheet_actions_unpin_failed
import chat.stoat.shared.resources.share
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageContextSheet(
    messageId: String,
    onHideSheet: suspend () -> Unit,
    /** Leaves out what the menu of a right click has already offered. */
    isMoreOfMenu: Boolean = false,
    onForward: () -> Unit,
    onReportMessage: () -> Unit
) {
    val copiedText = stringResource(Res.string.copied)
    val messageContextSheetActionsCopyFailedEmptyText = stringResource(Res.string.message_context_sheet_actions_copy_failed_empty)
    val messageContextSheetActionsCopyLinkCopiedText = stringResource(Res.string.message_context_sheet_actions_copy_link_copied)
    val messageContextSheetActionsCopyIdCopiedText = stringResource(Res.string.message_context_sheet_actions_copy_id_copied)
    val message = StoatAPI.messageCache[messageId]
    if (message == null) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
        ) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
        }
        return
    }

    val toaster = LocalToaster.current
    val channelPermissions by rememberChannelPermissions(message.channel.orEmpty())
    val canPin = message.system == null && (
        channelPermissions has PermissionBit.ManageMessages ||
            StoatAPI.channelCache[message.channel]?.channelType == ChannelType.DirectMessage
        )
    val clipboardManager = LocalClipboardManager.current
    val coroutineScope = rememberCoroutineScope()

    var showShareSheet by remember { mutableStateOf(false) }
    var showReactSheet by remember { mutableStateOf(false) }
    var showDeleteMessageConfirmation by remember { mutableStateOf(false) }

    if (showShareSheet) {
        val shareSheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )

        ModalBottomSheet(
            sheetState = shareSheetState,
            onDismissRequest = {
                showShareSheet = false
            }
        ) {
            Column(
                modifier = Modifier
                    .verticalScrollWithBar()
            ) {
                if (!isMoreOfMenu) {
                    SheetButton(
                        leadingContent = {
                            Icon(
                                painter = StoatIcons.Copy.painter(),
                                contentDescription = null
                            )
                        },
                        headlineContent = {
                            Text(
                                text = stringResource(Res.string.message_context_sheet_actions_copy)
                            )
                        },
                        onClick = {
                            if (message.content.isNullOrEmpty()) {
                                coroutineScope.launch {
                                    shareSheetState.hide()
                                    onHideSheet()
                                    toaster.show(getString(
                                            Res.string.message_context_sheet_actions_copy_failed_empty
                                        ))
                                }
                                return@SheetButton
                            }

                            if (Platform.needsShowClipboardNotification()) {
                                toaster.show(copiedText)
                            }

                            coroutineScope.launch {
                                shareSheetState.hide()
                            }
                            coroutineScope.launch {
                                clipboardManager.setText(AnnotatedString(textWithNames(message)))
                                onHideSheet()
                            }
                        }
                    )
                }

                SheetButton(
                    leadingContent = {
                        Icon(
                            painter = StoatIcons.CopyLink.painter(),
                            contentDescription = null
                        )
                    },
                    headlineContent = {
                        Text(
                            text = stringResource(
                                Res.string.message_context_sheet_actions_copy_link
                            )
                        )
                    },
                    onClick = {
                        if (message.content.isNullOrEmpty()) {
                            toaster.show(messageContextSheetActionsCopyFailedEmptyText)

                            coroutineScope.launch {
                                shareSheetState.hide()
                            }
                            coroutineScope.launch {
                                onHideSheet()
                            }

                            return@SheetButton
                        }

                        clipboardManager.setText(AnnotatedString(webLinkTo(message)))
                        if (Platform.needsShowClipboardNotification()) {
                            toaster.show(messageContextSheetActionsCopyLinkCopiedText)
                        }

                        coroutineScope.launch {
                            shareSheetState.hide()
                        }
                        coroutineScope.launch {
                            onHideSheet()
                        }
                    }
                )

                SheetButton(
                    leadingContent = {
                        Icon(
                            painter = StoatIcons.CopyId.painter(),
                            contentDescription = null
                        )
                    },
                    headlineContent = {
                        Text(
                            text = stringResource(
                                Res.string.message_context_sheet_actions_copy_id
                            )
                        )
                    },
                    onClick = {
                        if (message.id == null) return@SheetButton

                        clipboardManager.setText(AnnotatedString(message.id!!))

                        if (Platform.needsShowClipboardNotification()) {
                            toaster.show(messageContextSheetActionsCopyIdCopiedText)
                        }

                        coroutineScope.launch {
                            shareSheetState.hide()
                        }
                        coroutineScope.launch {
                            onHideSheet()
                        }
                    }
                )
            }


        }
    }

    if (showReactSheet) {
        val reactSheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )

        ModalBottomSheet(
            sheetState = reactSheetState,
            onDismissRequest = {
                showReactSheet = false
            }
        ) {
            ReactSheet(messageId) {
                if (it == null) return@ReactSheet

                coroutineScope.launch {
                    message.channel?.let { channelId ->
                        react(channelId, messageId, it)
                    }

                    reactSheetState.hide()
                    onHideSheet()
                }
            }
        }
    }

    if (showDeleteMessageConfirmation) {
        DeleteMessageQuestion(
            message,
            onDismiss = { showDeleteMessageConfirmation = false },
            afterDeleting = onHideSheet,
        )
    }

    Column(
        modifier = Modifier
            .verticalScrollWithBar()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(top = 8.dp, start = 16.dp, end = 16.dp, bottom = 4.dp),
        ) {
            Message(
                message = message.copy(
                    tail = false,
                    masquerade = null
                )
            )

            HorizontalDivider()
        }

        if (!isMoreOfMenu) {
            SheetButton(
                leadingContent = {
                    Icon(
                        painter = StoatIcons.Reply.painter(),
                        contentDescription = null
                    )
                },
                headlineContent = {
                    Text(
                        text = stringResource(Res.string.message_context_sheet_actions_reply),
                    )
                },
                onClick = {
                    coroutineScope.launch {
                        UiCallbacks.replyToMessage(messageId)
                        onHideSheet()
                    }
                }
            )
        }

        SheetButton(
            leadingContent = {
                Icon(
                    painter = StoatIcons.Forward.painter(),
                    contentDescription = null
                )
            },
            headlineContent = {
                Text(
                    text = stringResource(Res.string.forward),
                )
            },
            onClick = {
                coroutineScope.launch {
                    onHideSheet()
                    onForward()
                }
            }
        )

        SheetButton(
            leadingContent = {
                Icon(
                    painter = StoatIcons.AddReaction.painter(),
                    contentDescription = null
                )
            },
            headlineContent = {
                Text(
                    text = stringResource(Res.string.message_context_sheet_actions_react),
                )
            },
            onClick = {
                showReactSheet = true
            }
        )

        if (!isMoreOfMenu && message.author == StoatAPI.selfId) {
            SheetButton(
                leadingContent = {
                    Icon(
                        painter = StoatIcons.Edit.painter(),
                        contentDescription = null
                    )
                },
                headlineContent = {
                    Text(
                        text = stringResource(Res.string.message_context_sheet_actions_edit),
                    )
                },
                onClick = {
                    coroutineScope.launch {
                        UiCallbacks.editMessage(messageId)
                        onHideSheet()
                    }
                }
            )
        }

        if (canPin) {
            val pinned = message.pinned == true
            SheetButton(
                leadingContent = {
                    Icon(
                        painter = (if (pinned) StoatIcons.Unpinned else StoatIcons.Pinned).painter(),
                        contentDescription = null
                    )
                },
                headlineContent = {
                    Text(
                        text = stringResource(
                            if (pinned) Res.string.message_context_sheet_actions_unpin
                            else Res.string.message_context_sheet_actions_pin
                        ),
                    )
                },
                onClick = {
                    val channelId = message.channel ?: return@SheetButton
                    coroutineScope.launch {
                        try {
                            if (pinned) unpinMessage(channelId, messageId)
                            else pinMessage(channelId, messageId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            toaster.show(
                                getString(
                                    if (pinned) Res.string.message_context_sheet_actions_unpin_failed
                                    else Res.string.message_context_sheet_actions_pin_failed
                                )
                            )
                        }
                        onHideSheet()
                    }
                }
            )
        }

        val canMarkUnread = message.channel != null &&
            message.id != null &&
            StoatAPI.channelCache[message.channel]?.channelType != ChannelType.SavedMessages
        if (canMarkUnread) {
            SheetButton(
                leadingContent = {
                    Icon(
                        painter = StoatIcons.MarkUnread.painter(),
                        contentDescription = null
                    )
                },
                headlineContent = {
                    Text(
                        text = stringResource(Res.string.message_context_sheet_actions_mark_unread),
                    )
                },
                onClick = {
                    val channelId = message.channel ?: return@SheetButton
                    val targetMessageId = message.id ?: return@SheetButton
                    coroutineScope.launch {
                        try {
                            StoatAPI.unreads.markAsUnread(channelId, targetMessageId, sync = true)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Logger.withTag("MessageContextSheet").e(e) {
                                "Failed to mark message $targetMessageId as unread"
                            }
                        }
                        onHideSheet()
                    }
                }
            )
        }

        SheetButton(
            leadingContent = {
                Icon(
                    painter = StoatIcons.Share.painter(),
                    contentDescription = null,
                )
            },
            headlineContent = {
                Text(
                    text = stringResource(Res.string.share),
                )
            },
            onClick = {
                showShareSheet = true
            }
        )

        if (!isMoreOfMenu && canDelete(message)) {
            SheetButton(
                leadingContent = {
                    Icon(
                        painter = StoatIcons.Delete.painter(),
                        contentDescription = null
                    )
                },
                headlineContent = {
                    Text(
                        text = stringResource(Res.string.message_context_sheet_actions_delete),
                    )
                },
                dangerous = true,
                onClick = {
                    showDeleteMessageConfirmation = true
                }
            )
        }

        if (message.author != StoatAPI.selfId) {
            SheetButton(
                leadingContent = {
                    Icon(
                        painter = StoatIcons.Report.painter(),
                        contentDescription = null
                    )
                },
                headlineContent = {
                    Text(
                        text = stringResource(Res.string.message_context_sheet_actions_report),
                    )
                },
                dangerous = true,
                onClick = {
                    coroutineScope.launch {
                        onReportMessage()
                    }
                },
            )
        }


    }
}

/** Whether the user may delete [message]. */
internal fun canDelete(message: chat.stoat.core.model.schemas.Message): Boolean {
    if (message.author == StoatAPI.selfId) return true
    val channel = StoatAPI.channelCache[message.channel] ?: return false
    return Roles.permissionFor(channel, StoatAPI.userCache[StoatAPI.selfId]) has PermissionBit.ManageMessages
}

/** Asks before deleting [message]. */
@Composable
internal fun DeleteMessageQuestion(
    message: chat.stoat.core.model.schemas.Message,
    onDismiss: () -> Unit,
    afterDeleting: suspend () -> Unit = {},
) {
    var isDeleting by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(Res.string.message_context_sheet_actions_delete_confirmation_title)
            )
        },
        text = {
            Text(
                text = stringResource(Res.string.message_context_sheet_actions_delete_confirmation_body)
            )
        },
        confirmButton = {
            Button(
                colors = StoatButtonDefaults.dangerColors(),
                enabled = !isDeleting,
                onClick = {
                    val channelId = message.channel
                    val messageId = message.id
                    isDeleting = true
                    // This goes away with the message, so nothing may come before deleting it
                    coroutineScope.launch {
                        try {
                            if (channelId != null && messageId != null) deleteMessage(channelId, messageId)
                            afterDeleting()
                            onDismiss()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Logger.withTag("DeleteMessage").e(e) { "Failed to delete a message" }
                            isDeleting = false
                        }
                    }
                }
            ) {
                Text(stringResource(Res.string.message_context_sheet_actions_delete_confirmation_yes))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss
            ) {
                Text(stringResource(Res.string.message_context_sheet_actions_delete_confirmation_no))
            }
        }
    )
}
