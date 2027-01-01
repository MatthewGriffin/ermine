package chat.stoat.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import chat.stoat.composables.markdown.prose.ProseMarkdown
import chat.stoat.core.designsystem.theme.FragmentMono
import chat.stoat.platform.AppUpdates
import chat.stoat.platform.LocalToaster
import chat.stoat.platform.UpdateState
import chat.stoat.platform.show
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.changelog_header
import chat.stoat.shared.resources.update_available
import chat.stoat.shared.resources.update_available_body
import chat.stoat.shared.resources.update_cancel
import chat.stoat.shared.resources.update_command_body
import chat.stoat.shared.resources.update_download
import chat.stoat.shared.resources.update_downloading
import chat.stoat.shared.resources.update_failed
import chat.stoat.shared.resources.update_install
import chat.stoat.shared.resources.update_later
import chat.stoat.shared.resources.update_manual_body
import chat.stoat.shared.resources.update_none
import chat.stoat.shared.resources.update_whats_new
import org.jetbrains.compose.resources.stringResource

/** Shows whatever [updates] is doing, over any screen. */
@Composable
fun UpdateDialog(updates: AppUpdates) {
    val state by updates.state.collectAsState()
    val toaster = LocalToaster.current
    val uriHandler = LocalUriHandler.current
    val upToDate = stringResource(Res.string.update_none)
    val failed = stringResource(Res.string.update_failed)

    LifecycleResumeEffect(updates) {
        updates.checkQuietly()
        onPauseOrDispose {}
    }

    LaunchedEffect(state) {
        val message = when (state) {
            UpdateState.UpToDate -> upToDate
            UpdateState.Failed -> failed
            else -> return@LaunchedEffect
        }
        if (updates.acknowledge(state)) toaster.show(message)
    }

    when (val current = state) {
        is UpdateState.Available -> AlertDialog(
            onDismissRequest = updates::later,
            title = { Text(stringResource(Res.string.update_available, current.version)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val manual = current.manual
                    Text(
                        stringResource(
                            when {
                                manual == null -> Res.string.update_available_body
                                manual.command == null -> Res.string.update_manual_body
                                else -> Res.string.update_command_body
                            }
                        )
                    )
                    manual?.command?.let {
                        SelectionContainer {
                            Text(
                                it,
                                fontFamily = FragmentMono,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        }
                    }
                    if (current.notes.isEmpty()) {
                        TextButton(onClick = { uriHandler.openUri(current.notesUrl) }) {
                            Text(stringResource(Res.string.update_whats_new))
                        }
                    } else {
                        Text(
                            stringResource(Res.string.changelog_header),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                        ProseMarkdown(
                            current.notes,
                            Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()),
                        )
                    }
                }
            },
            confirmButton = {
                val manual = current.manual
                if (manual == null) {
                    TextButton(onClick = updates::install) { Text(stringResource(Res.string.update_install)) }
                } else {
                    // Stays open, as the steps are in it
                    TextButton(onClick = { uriHandler.openUri(manual.url) }) {
                        Text(stringResource(Res.string.update_download))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = updates::later) { Text(stringResource(Res.string.update_later)) }
            },
        )

        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(Res.string.update_downloading, current.version)) },
            text = {
                LinearProgressIndicator(
                    progress = { current.percent / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = updates::dismiss) { Text(stringResource(Res.string.update_cancel)) }
            },
        )

        else -> {}
    }
}
