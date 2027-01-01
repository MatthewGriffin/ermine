package chat.stoat.composables.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import chat.stoat.api.StoatAPI
import chat.stoat.api.routes.custom.OwnCharacter
import chat.stoat.composables.generic.UserAvatar
import chat.stoat.core.model.schemas.User
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.speak_as
import org.jetbrains.compose.resources.stringResource

/** Chooses who a message comes from: one of this person's [characters], or themselves. */
@Composable
fun SpeakerButton(
    characters: List<OwnCharacter>,
    speaker: OwnCharacter?,
    onOpen: () -> Unit,
    onPick: (OwnCharacter?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var isOpen by remember { mutableStateOf(false) }
    val self = StoatAPI.userCache[StoatAPI.selfId]
    Box(
        modifier
            .padding(start = 4.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = stringResource(Res.string.speak_as), role = Role.DropdownList) {
                onOpen()
                isOpen = true
            }
            .padding(4.dp)
            .testTag("speaker")
    ) {
        Face(speaker, self)
        DropdownMenu(isOpen, onDismissRequest = { isOpen = false }) {
            (listOf(null) + characters).forEach { character ->
                DropdownMenuItem(
                    text = {
                        Text(
                            character?.name ?: self?.let(User::resolveDefaultName).orEmpty(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingIcon = { Face(character, self) },
                    trailingIcon = {
                        character?.let { Text(listOf(it.before, it.after).filter(String::isNotEmpty).joinToString(" … ")) }
                    },
                    onClick = {
                        onPick(character)
                        isOpen = false
                    },
                )
            }
        }
    }
}

@Composable
private fun Face(character: OwnCharacter?, self: User?) = UserAvatar(
    username = character?.name ?: self?.let(User::resolveDefaultName).orEmpty(),
    userId = self?.id.orEmpty(),
    avatar = if (character == null) self?.avatar else null,
    rawUrl = character?.avatar,
    size = 24.dp,
)
