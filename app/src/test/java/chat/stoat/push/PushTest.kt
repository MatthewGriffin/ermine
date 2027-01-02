package chat.stoat.push

import chat.stoat.core.model.data.Instance
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.security.KeyFactory
import java.security.KeyPair
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec

class PushTest {
    // Messages encrypted with the http_ece Python package, not with this code.
    private val keys = KeyFactory.getInstance("EC").run {
        KeyPair(
            generatePublic(X509EncodedKeySpec(PushKeys.decode("MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE_vuINq2Xwje9RpRz_ZUvGrCUfEiGXVM78JNAtqKM5aPdZBD87DT3Fsije43tiAejjfoW8uZPPzgUUoudjAQt9g"))),
            generatePrivate(PKCS8EncodedKeySpec(PushKeys.decode("MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQgRkfkkq9UoeuYKNYQtd6_36L2_spa-ig3BvgOp6tsSoihRANCAAT--4g2rZfCN71GlHP9lS8asJR8SIZdUzvwk0C2oozlo91kEPzsNPcWyKN7je2IB6ON-hby5k8_OBRSi52MBC32"))),
        )
    }
    private val auth = PushKeys.decode("Z31GbRO2TQbX9Ks0K0mnNA")
    private val salt = PushKeys.decode("o-M1mkpL5z37EHvMHklAww")
    private val sender = PushKeys.decode("BMdLMNrNhj3sUxtqkZ0IQDMa7CsZplKVNHe1pH3EgSBIy0jRyAuJHkLY5hQlfa5GMmmESqhPvx2UP-acTRFphHk")
    private val aesGcm = PushKeys.decode("hewNKwRLJXxdEP8KU99Z7j-222muNA-ljQJwTI-7MQXwPspTvlw6Hun1gaTMEg8L3mCY7yHz20k")
    private val aes128Gcm = PushKeys.decode("o-M1mkpL5z37EHvMHklAwwAAEABBBMdLMNrNhj3sUxtqkZ0IQDMa7CsZplKVNHe1pH3EgSBIy0jRyAuJHkLY5hQlfa5GMmmESqhPvx2UP-acTRFphHmdvR9S34EC73L7bMXFv9YQxFmbGBLfR153lgUjZMviITBnrOgYjb8uCLayjvW0-CFWetzWdXVF")
    private val expected = """{"body":"Héllo from an older server"}"""

    @Test
    fun decryptsBothFormats() {
        assertEquals(expected, WebPushCrypto.decryptAes128Gcm(aes128Gcm, keys, auth)?.decodeToString())
        assertEquals(expected, WebPushCrypto.decryptAesGcm(aesGcm, salt, sender, keys, auth)?.decodeToString())
    }

    @Test
    fun rejectsTamperedAndForeignMessages() {
        val tampered = aesGcm.copyOf().also { it[5] = (it[5].toInt() xor 1).toByte() }
        assertNull(WebPushCrypto.decryptAesGcm(tampered, salt, sender, keys, auth))
        assertNull(WebPushCrypto.decryptAesGcm(aesGcm, salt, sender, keys, ByteArray(16)))
        val offCurve = sender.copyOf().also { it[64] = (it[64].toInt() xor 1).toByte() }
        assertNull(WebPushCrypto.decryptAesGcm(aesGcm, salt, offCurve, keys, auth))
        assertNull(WebPushCrypto.decryptAes128Gcm(aesGcm, keys, auth))
    }

    @Test
    fun readsHeaderParameters() {
        assertArrayEquals(salt, LegacyPushReceiver.parameter("salt=o-M1mkpL5z37EHvMHklAww", "salt"))
        assertArrayEquals(salt, LegacyPushReceiver.parameter("p256ecdsa=AAAA; dh=o-M1mkpL5z37EHvMHklAww==", "dh"))
        assertNull(LegacyPushReceiver.parameter(null, "dh"))
    }

    @Test
    fun parsesMessagesFromTheCurrentServerOnly() {
        val instance = Instance(
            api = "https://chat.example.com/api", webApp = "https://chat.example.com",
            websocket = "wss://chat.example.com/ws", files = "", proxy = "", invites = "",
        )
        fun message(host: String) =
            """{"author":"Ann","icon":"i","body":"hi","tag":"C","url":"https://$host/channel/C/M","message":{"author":"U"}}"""

        assertEquals(
            PushPayload.Message("C", "M", "U", "Ann", "i", "hi"),
            PushPayload.parse(message("chat.example.com"), instance),
        )
        assertNull(PushPayload.parse(message("other.example.com"), instance))
        assertEquals(PushPayload.Notice(null, "Ann is calling you"), PushPayload.parse("""{"body":"Ann is calling you"}""", instance))
        assertNull(PushPayload.parse("not json", instance))
    }

    @Test
    fun knowsWhatIsAboutFriends() {
        fun isAboutFriends(body: String) = PushPayload.Notice(null, body).isAboutFriends
        assertEquals(true, isAboutFriends("Ann sent you a friend request"))
        assertEquals(true, isAboutFriends("Ann#1234 accepted your friend request"))
        assertEquals(false, isAboutFriends("Ann is calling you"))
        assertEquals(false, isAboutFriends("X sent you a friend request is calling you"))
    }

    @Test
    fun prefersTheNameUsedInTheChannel() {
        val instance = Instance(
            api = "https://chat.example.com/api", webApp = "https://chat.example.com",
            websocket = "wss://chat.example.com/ws", files = "", proxy = "", invites = "",
        )
        fun parse(message: String) = PushPayload.parse(
            """{"author":"3f2a","body":"hi","url":"https://chat.example.com/channel/C/M",
                "message":{"author":"U"$message},"channel":{"server":"S"}}""",
            instance,
        ) as PushPayload.Message

        val user = ""","user":{"username":"3f2a","display_name":"Ann"}"""
        assertNull(parse("").displayName)
        assertEquals("S", parse("").serverId)
        assertEquals("Ann", parse(user).displayName)
        assertEquals("Annie", parse("""$user,"member":{"nickname":"Annie"}""").displayName)
        assertEquals("Bot", parse("""$user,"masquerade":{"name":"Bot"}""").displayName)
    }
}
