package chat.stoat.composables.screens.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import chat.stoat.api.StoatAPI
import chat.stoat.core.designsystem.components.AnimatedPingBadge
import chat.stoat.core.designsystem.components.PingBadgePill
import chat.stoat.core.designsystem.components.formatBadgeCount
import chat.stoat.core.designsystem.icons.StoatIcons
import chat.stoat.core.designsystem.icons.painter
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.back_to_chats
import chat.stoat.shared.resources.menu
import org.jetbrains.compose.resources.stringResource

@Composable
fun DrawerMenuButton(
    onClick: () -> Unit,
    excludingChannelId: String? = null,
    modifier: Modifier = Modifier,
) {
    val mentionCount by remember(excludingChannelId) {
        derivedStateOf {
            StoatAPI.unreads.totalMentionCount(excludingChannelId = excludingChannelId)
        }
    }

    Box(modifier = modifier) {
        IconButton(onClick = onClick) {
            Icon(
                painter = StoatIcons.OpenDrawer.painter(),
                contentDescription = stringResource(Res.string.menu),
            )
        }
        AnimatedPingBadge(
            count = mentionCount,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 4.dp, end = 4.dp),
        )
    }
}

/**
 * Goes from a chat back to the list of chats. Beside the arrow is how many mentions and direct
 * messages wait in the other chats, and no number if there are none.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackToChatsButton(
    onClick: () -> Unit,
    currentChannelId: String?,
    modifier: Modifier = Modifier,
) {
    val waiting by remember(currentChannelId) {
        derivedStateOf { StoatAPI.unreads.totalMentionCount(excludingChannelId = currentChannelId) }
    }
    // Keeps the last number while it disappears
    var shown by remember { mutableIntStateOf(waiting) }
    if (waiting > 0) shown = waiting
    val motion = MaterialTheme.motionScheme

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp),
    ) {
        Icon(
            painter = StoatIcons.Back.painter(),
            contentDescription = stringResource(Res.string.back_to_chats),
        )
        AnimatedVisibility(
            visible = waiting > 0,
            enter = expandHorizontally(motion.fastSpatialSpec(), Alignment.Start) + fadeIn(motion.fastEffectsSpec()),
            exit = shrinkHorizontally(motion.fastEffectsSpec(), Alignment.Start) + fadeOut(motion.fastEffectsSpec()),
        ) {
            Text(
                text = formatBadgeCount(shown),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onError,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .padding(start = 6.dp)
                    .background(MaterialTheme.colorScheme.error, CircleShape)
                    .widthIn(min = 24.dp)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }
}

private enum class ChannelIndicatorKind {
    Unread,
    Ping,
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChannelUnreadOrPingIndicator(
    hasUnread: Boolean,
    mentionCount: Int,
    isCurrent: Boolean = false,
    unreadDotSize: Dp = 8.dp,
    expandHorizontally: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(),
    modifier: Modifier = Modifier,
) {
    val motion = MaterialTheme.motionScheme
    val targetKind = when {
        isCurrent -> null
        mentionCount > 0 -> ChannelIndicatorKind.Ping
        hasUnread -> ChannelIndicatorKind.Unread
        else -> null
    }
    var displayedKind by remember {
        mutableStateOf(targetKind ?: ChannelIndicatorKind.Unread)
    }
    if (targetKind != null) {
        displayedKind = targetKind
    }
    var displayedCount by remember { mutableIntStateOf(mentionCount.coerceAtLeast(1)) }
    if (mentionCount > 0) {
        displayedCount = mentionCount
    }

    val enterTransition = if (expandHorizontally) {
        expandHorizontally(
            animationSpec = motion.fastSpatialSpec(),
            expandFrom = Alignment.End,
        ) + scaleIn(
            animationSpec = motion.fastSpatialSpec(),
            initialScale = 0.4f,
        ) + fadeIn(animationSpec = motion.fastEffectsSpec())
    } else {
        expandVertically(
            animationSpec = motion.fastSpatialSpec(),
            expandFrom = Alignment.Top,
        ) + scaleIn(
            animationSpec = motion.fastSpatialSpec(),
            initialScale = 0.4f,
        ) + fadeIn(animationSpec = motion.fastEffectsSpec())
    }

    val exitTransition = if (expandHorizontally) {
        shrinkHorizontally(
            animationSpec = motion.fastEffectsSpec(),
            shrinkTowards = Alignment.End,
        ) + scaleOut(
            animationSpec = motion.fastEffectsSpec(),
            targetScale = 0.4f,
        ) + fadeOut(animationSpec = motion.fastEffectsSpec())
    } else {
        shrinkVertically(
            animationSpec = motion.fastEffectsSpec(),
            shrinkTowards = Alignment.Top,
        ) + scaleOut(
            animationSpec = motion.fastEffectsSpec(),
            targetScale = 0.4f,
        ) + fadeOut(animationSpec = motion.fastEffectsSpec())
    }

    AnimatedVisibility(
        visible = targetKind != null,
        enter = enterTransition,
        exit = exitTransition,
        modifier = modifier,
    ) {
        AnimatedContent(
            targetState = displayedKind,
            contentAlignment = Alignment.CenterEnd,
            modifier = Modifier.padding(contentPadding),
            transitionSpec = {
                (scaleIn(
                    animationSpec = motion.fastSpatialSpec(),
                    initialScale = 0.4f,
                ) + fadeIn(animationSpec = motion.fastEffectsSpec())) togetherWith
                        (scaleOut(
                            animationSpec = motion.fastEffectsSpec(),
                            targetScale = 0.4f,
                        ) + fadeOut(animationSpec = motion.fastEffectsSpec()))
            },
            label = "ChannelUnreadOrPingIndicator",
        ) { kind ->
            when (kind) {
                ChannelIndicatorKind.Ping -> PingBadgePill(count = displayedCount)
                ChannelIndicatorKind.Unread -> Box(
                    Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .requiredSize(unreadDotSize)
                )
            }
        }
    }
}
