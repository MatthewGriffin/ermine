package chat.stoat.composables.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput

/** The picture the menu of a message was opened on, if any. */
internal class MenuPicture {
    var url by mutableStateOf<String?>(null)
}

/** Null where messages have no such menu, as on phones. */
internal val LocalMenuPicture = staticCompositionLocalOf<MenuPicture?> { null }

/** Lets the menu of the message copy the picture at [url] when it's opened here. */
@Composable
internal fun Modifier.offersPicture(url: String?): Modifier {
    val menu = LocalMenuPicture.current ?: return this
    if (url == null) return this
    return pointerInput(menu, url) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                // The menu's area gets this first, and forgets the last picture
                if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) menu.url = url
            }
        }
    }
}
