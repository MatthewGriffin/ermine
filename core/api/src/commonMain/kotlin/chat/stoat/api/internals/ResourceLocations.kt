package chat.stoat.api.internals

import chat.stoat.api.api
import chat.stoat.core.model.data.STOAT_FILES
import chat.stoat.core.model.schemas.AutumnResource
import chat.stoat.core.model.schemas.User
import io.ktor.http.encodeURLPathPart

object ResourceLocations {
    fun userAvatarUrl(user: User?): String {
        if (user?.avatar != null) {
            return "$STOAT_FILES/avatars/${user.avatar!!.id}"
        }
        return "/users/${(user?.id ?: "").ifBlank { "0".repeat(26) }}/default_avatar".api()
    }
}

/** Where the original of an upload is. Names can have anything in them, such as spaces, and aren't valid in links as they are. */
fun AutumnResource.originalUrl(defaultTag: String = "attachments"): String =
    "$STOAT_FILES/${tag ?: defaultTag}/$id/${(filename ?: "original").encodeURLPathPart()}"
