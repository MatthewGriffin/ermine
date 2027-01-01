package chat.stoat.api.internals

import chat.stoat.api.StoatAPI
import chat.stoat.core.model.schemas.User

object FriendRequests {
    fun getIncoming(): List<User> {
        return StoatAPI.userCache.values.filter { user ->
            user.relationship == "Incoming"
        }
    }

    fun getOutgoing(): List<User> {
        return StoatAPI.userCache.values.filter { user ->
            user.relationship == "Outgoing"
        }
    }

    fun getBlocked(): List<User> {
        return StoatAPI.userCache.values.filter { user ->
            user.relationship == "Blocked"
        }
    }

    fun getOnlineFriends(): List<User> {
        return StoatAPI.userCache.values.filter { user ->
            user.relationship == "Friend" && user.online == true
        }
    }

    fun getFriends(excludeOnline: Boolean = false): List<User> {
        return StoatAPI.userCache.values.filter { user ->
            user.relationship == "Friend" && (!excludeOnline || user.online != true)
        }
    }
}

/**
 * Someone as the server describes them when our relationship with them changes: completely, other than
 * their profile. [status] is only sent by old servers.
 */
internal fun User.afterRelationshipChange(known: User?, status: String?): User =
    copy(relationship = relationship ?: status ?: "None", profile = profile ?: known?.profile)

/**
 * People who stopped being friends, or cancelled their request, while we were disconnected. The server
 * lists everyone we have a relationship with when connecting, so they're the ones not in [listed].
 */
internal fun endedRelationships(known: Map<String, User>, listed: Set<String>): Map<String, User> =
    known.filter { (id, user) -> id !in listed && user.relationship in RELATIONSHIPS }
        .mapValues { (_, user) -> user.copy(relationship = "None", online = false) }

private val RELATIONSHIPS = setOf("Friend", "Incoming", "Outgoing", "Blocked", "BlockedOther")
