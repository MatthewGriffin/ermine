package chat.stoat.api.internals

import chat.stoat.api.StoatCbor
import chat.stoat.core.model.data.STOAT_WEB_APP
import chat.stoat.core.model.schemas.User
import io.ktor.http.Url
import io.ktor.http.decodeURLQueryComponent
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@Serializable
data class UserQRContents(
    val format: String,
    val avatar: String,
    val displayName: String,
    val username: String,
    val discriminator: String,
    val id: String,
) {
    /** Codes always have a name and a picture, so ones that are missing have a fixed value. */
    val shownName get() = if (displayName == MISSING_DISPLAY_NAME) username else displayName
    val avatarId get() = avatar.takeIf { it != MISSING_AVATAR }
}

private const val MISSING_AVATAR = "01JDZRBY95P8AY4CFVX16FFVWS"
private const val MISSING_DISPLAY_NAME = "01JDZRDD1YZ84HA8EST2E5GVXT"

object UserQR {
    @OptIn(ExperimentalSerializationApi::class, ExperimentalEncodingApi::class)
    fun contents(user: User): String {
        return "$STOAT_WEB_APP/qr?" + Base64.encode(
            StoatCbor.encodeToByteArray(
                UserQRContents.serializer(),
                UserQRContents(
                    format = $$"rqr$user$0",
                    avatar = user.avatar?.id
                        ?: MISSING_AVATAR,
                    displayName = user.displayName
                        ?: MISSING_DISPLAY_NAME,
                    username = user.username
                        ?: "01JDZRBAG7AN9PGKKC5GSR7Z72", // Sentinel value for missing username
                    discriminator = user.discriminator ?: "0000",
                    id = user.id ?: "01JDZRDSJXH77K36XAFG1GX9JY" // Sentinel value for missing id
                )
            )
        )
    }

    @OptIn(ExperimentalEncodingApi::class, ExperimentalSerializationApi::class)
    fun fromUri(uriString: String): UserQRContents? {
        return try {
            val base64 = Url(uriString).encodedQuery.decodeURLQueryComponent()
            val decodedBytes = Base64.decode(base64)
            StoatCbor.decodeFromByteArray(UserQRContents.serializer(), decodedBytes)
        } catch (e: Exception) {
            null
        }
    }
}