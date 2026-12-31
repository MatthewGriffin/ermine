package chat.stoat.composables.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import chat.stoat.core.designsystem.icons.StoatIcons
import chat.stoat.core.designsystem.icons.painter
import chat.stoat.core.designsystem.theme.Colour
import chat.stoat.shared.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Ready-made accents. The app's own colour comes first and is stored as "not set". */
private val presets: List<Pair<StringResource, Color>> = listOf(
    Res.string.accent_blue to Color(0xFF3B82F6),
    Res.string.accent_teal to Color(0xFF14A3A8),
    Res.string.accent_green to Color(0xFF4CAF50),
    Res.string.accent_yellow to Color(0xFFE5B80B),
    Res.string.accent_orange to Color(0xFFF0822E),
    Res.string.accent_red to Color(0xFFE5484D),
    Res.string.accent_pink to Color(0xFFE05297),
    Res.string.accent_purple to Color(0xFF8E5CE6),
    Res.string.accent_grey to Color(0xFF8A8A8A),
)

@Composable
fun AccentPicker(
    selected: Int?,
    onSelect: (Int?) -> Unit,
    onCustom: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val custom = selected?.takeIf { value -> presets.none { it.second.toArgb() == value } }

    FlowRow(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Swatch(Colour.Seed, stringResource(Res.string.accent_default), selected == null) { onSelect(null) }
        presets.forEach { (name, colour) ->
            Swatch(colour, stringResource(name), selected == colour.toArgb()) { onSelect(colour.toArgb()) }
        }
        Swatch(
            colour = custom?.let { Color(it) } ?: MaterialTheme.colorScheme.surfaceContainerHighest,
            label = stringResource(Res.string.accent_custom),
            selected = custom != null,
            showEdit = true,
            onClick = onCustom,
        )
    }
}

@Composable
private fun Swatch(
    colour: Color,
    label: String,
    selected: Boolean,
    showEdit: Boolean = false,
    onClick: () -> Unit,
) {
    val ring = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .border(BorderStroke(2.dp, ring), CircleShape)
            .padding(5.dp)
            .background(colour, CircleShape)
            .semantics { contentDescription = label },
    ) {
        if (selected || showEdit) {
            Icon(
                painter = (if (showEdit) StoatIcons.Edit else StoatIcons.Confirm).painter(),
                contentDescription = null,
                tint = if (colour.luminance() > 0.4f) Color.Black else Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
