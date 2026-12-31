package chat.stoat.composables.settings.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import chat.stoat.composables.generic.Presence
import chat.stoat.composables.generic.PresenceBadge
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.status
import chat.stoat.shared.resources.status_dnd
import chat.stoat.shared.resources.status_dnd_explainer
import chat.stoat.shared.resources.status_focus
import chat.stoat.shared.resources.status_focus_explainer
import chat.stoat.shared.resources.status_idle
import chat.stoat.shared.resources.status_invisible
import chat.stoat.shared.resources.status_invisible_explainer
import chat.stoat.shared.resources.status_online
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

fun Presence.stringResource(): StringResource {
    return when (this) {
        Presence.Online -> Res.string.status_online
        Presence.Idle -> Res.string.status_idle
        Presence.Dnd -> Res.string.status_dnd
        Presence.Focus -> Res.string.status_focus
        Presence.Offline -> Res.string.status_invisible
    }
}

fun Presence.explainerResource(): StringResource? {
    return when (this) {
        Presence.Online -> null
        Presence.Idle -> null
        Presence.Dnd -> Res.string.status_dnd_explainer
        Presence.Focus -> Res.string.status_focus_explainer
        Presence.Offline -> Res.string.status_invisible_explainer
    }
}

/** Every status by name, with the current one selected. */
@Composable
fun StatusPicker(
    currentStatus: Presence,
    onStatusChange: (Presence) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).selectableGroup()) {
        Presence.entries.forEach { presence ->
            val selected = presence == currentStatus
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(selected, role = Role.RadioButton) { onStatusChange(presence) }
                    .background(if (selected) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                PresenceBadge(presence, size = 16.dp)
                Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                    Text(stringResource(presence.stringResource()), style = MaterialTheme.typography.bodyLarge)
                    presence.explainerResource()?.let {
                        Text(
                            stringResource(it),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                RadioButton(selected, onClick = null)
            }
        }
    }
}
