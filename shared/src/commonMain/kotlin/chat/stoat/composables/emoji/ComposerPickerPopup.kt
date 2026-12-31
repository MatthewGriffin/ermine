package chat.stoat.composables.emoji

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import chat.stoat.core.designsystem.icons.StoatIcons
import chat.stoat.core.designsystem.icons.painter
import org.jetbrains.compose.resources.stringResource

/**
 * A button for each tab of the [ComposerPicker], which opens in a small window above them. For wide
 * screens, where a pane under the whole chat would be stretched.
 *
 * @param openTab The tab to show, or null while it's closed.
 * @param onClosed After it has gone, however that happened.
 */
@Composable
fun ComposerPickerButtons(
    tabs: List<ComposerPickerTab>,
    openTab: ComposerPickerTab?,
    onOpen: (ComposerPickerTab) -> Unit,
    onClose: () -> Unit,
    onClosed: () -> Unit,
    enabled: Boolean,
    tint: Color,
    picker: @Composable () -> Unit,
) {
    Box {
        Row {
            // Emoji stays at the end, where it is without the others
            tabs.sortedByDescending { it.ordinal }.forEach { tab ->
                Icon(
                    painter = (if (tab == ComposerPickerTab.Emoji) StoatIcons.Emoji else tab.icon).painter(),
                    tint = if (tab == openTab) MaterialTheme.colorScheme.primary else tint,
                    contentDescription = stringResource(tab.label),
                    modifier = Modifier
                        .clip(CircleShape)
                        .size(32.dp)
                        .clickable(enabled = enabled, role = Role.Button) { onOpen(tab) }
                        .padding(4.dp)
                        .testTag("pick_${tab.name.lowercase()}"),
                )
            }
        }

        val currentOnClosed by rememberUpdatedState(onClosed)
        val shown = remember { MutableTransitionState(false) }
        shown.targetState = openTab != null
        if (shown.currentState || shown.targetState) {
            val density = LocalDensity.current
            val window = LocalWindowInfo.current.containerSize
            val height = with(density) { minOf(PopupHeight, window.height.toDp() - RoomAroundPopup) }
            DisposableEffect(Unit) { onDispose { currentOnClosed() } }
            Popup(
                popupPositionProvider = remember(density) {
                    AboveAtTheEnd(gap = with(density) { 12.dp.roundToPx() })
                },
                onDismissRequest = onClose,
                properties = PopupProperties(focusable = true),
            ) {
                AnimatedVisibility(
                    visibleState = shown,
                    enter = fadeIn(tween(140)) + slideInVertically(tween(180)) { it / 24 },
                    exit = fadeOut(tween(100)),
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.background,
                        // The shadow can't be seen in dark themes
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        shadowElevation = 6.dp,
                        modifier = Modifier.padding(ShadowRoom).size(PopupWidth, height),
                    ) {
                        Box(Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp)) { picker() }
                    }
                }
            }
        }
    }
}

/** Has room for all categories of emoji. */
private val PopupWidth = 472.dp
private val PopupHeight = 440.dp
private val RoomAroundPopup = 140.dp

/** The shadow is cut off at the edges of the popup. */
private val ShadowRoom = 8.dp

private class AboveAtTheEnd(private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = if (layoutDirection == LayoutDirection.Ltr) {
            anchorBounds.right - popupContentSize.width + gap
        } else {
            anchorBounds.left - gap
        }
        return IntOffset(
            x = x.coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width)),
            y = (anchorBounds.top - popupContentSize.height - gap / 2).coerceAtLeast(0),
        )
    }
}
