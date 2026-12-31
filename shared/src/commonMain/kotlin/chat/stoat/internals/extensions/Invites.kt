package chat.stoat.internals.extensions

import chat.stoat.api.instance.segmentsBelow
import chat.stoat.core.model.data.STOAT_INVITES
import chat.stoat.core.model.data.STOAT_WEB_APP

/** The invite code in a link belonging to the current instance, or null if it is not one. */
fun String.inviteCodeOrNull(): String? =
    segmentsBelow(this, STOAT_INVITES)?.singleOrNull()
        ?: segmentsBelow(this, STOAT_WEB_APP)
            ?.takeIf { it.size == 2 && it[0] == "invite" }
            ?.get(1)

fun String.isInviteUri(): Boolean = inviteCodeOrNull() != null

/** [STOAT_INVITES] without the scheme, for display. */
val inviteDisplayPrefix: String
    get() = STOAT_INVITES.substringAfter("://") + "/"
