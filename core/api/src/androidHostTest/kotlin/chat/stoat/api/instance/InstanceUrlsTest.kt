package chat.stoat.api.instance

import chat.stoat.api.StoatJson
import chat.stoat.core.model.data.Instance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InstanceUrlsTest {
    private fun root(
        ws: String = "wss://chat.example.com/ws",
        files: String = "https://chat.example.com/autumn",
        app: String = "https://chat.example.com/",
    ) =
        StoatJson.decodeFromString<InstanceRoot>(
            """{"revolt":"0.16.5","ws":"$ws","app":"$app","vapid":"key","unknown":1,
            "features":{"autumn":{"enabled":true,"url":"$files"},
            "january":{"enabled":true,"url":"https://chat.example.com/january"},"legal_links":{}}}"""
        )

    private val selfHosted = assertNotNull(root().toInstance("https://chat.example.com/api"))

    @Test
    fun normalisesWhatPeopleType() {
        assertEquals("https://chat.example.com", normaliseAddress("  Chat.Example.com/ "))
        assertEquals("https://chat.example.com:8443", normaliseAddress("chat.example.com:8443"))
        assertEquals("https://chat.example.com/api", normaliseAddress("https://chat.example.com/api/"))
        assertEquals("http://10.0.2.2:8080", normaliseAddress("http://10.0.2.2:8080"))
        listOf("", "two words", "ftp://example.com", "https://stoat.chat@evil.example").forEach {
            assertNull(normaliseAddress(it), it)
        }
    }

    @Test
    fun buildsInstanceFromSingleDomainServer() {
        assertEquals("https://chat.example.com", selfHosted.webApp)
        assertEquals("wss://chat.example.com/ws", selfHosted.websocket)
        assertEquals("https://chat.example.com/invite", selfHosted.invites)
        assertEquals("chat.example.com", selfHosted.displayName)
        assertFalse(selfHosted.official)
    }

    @Test
    fun refusesDowngradeToUnencryptedServices() {
        assertNull(root(ws = "ws://chat.example.com/ws").toInstance("https://chat.example.com/api"))
        assertNull(root(files = "http://chat.example.com/autumn").toInstance("https://chat.example.com/api"))
    }

    @Test
    fun unencryptedWebAppNeverGetsTheToken() {
        val api = "https://chat.example.com/api"
        val instance = assertNotNull(root(app = "http://chat.example.com").toInstance(api))
        assertNull(instance.gifs)
        assertFalse(mayReceiveSessionToken("http://chat.example.com/gifbox/search", instance))
        assertFalse(mayReceiveSessionToken("https://chat.example.com/gifbox/search", instance))
        assertNull(root(app = "http://chat.example.com", files = "").toInstance(api))

        assertEquals("https://chat.example.com/gifbox", selfHosted.gifs)
        assertFalse(mayReceiveSessionToken("http://chat.example.com/gifbox/search", selfHosted))
    }

    @Test
    fun matchesWholePathSegments() {
        assertTrue(isUrlUnder("https://a.example/api/users", "https://a.example/api"))
        assertFalse(isUrlUnder("https://a.example/apiary", "https://a.example/api"))
        assertFalse(isUrlUnder("https://a.example/api/../x", "https://a.example/api"))
        assertFalse(isUrlUnder("http://a.example/api", "https://a.example/api"))
        assertFalse(isUrlUnder("https://a.example:444/api", "https://a.example/api"))
    }

    @Test
    fun tokenOnlyGoesToTheIssuingInstance() {
        assertTrue(mayReceiveSessionToken("https://chat.example.com/api/users/@me", selfHosted))
        assertTrue(mayReceiveSessionToken("https://chat.example.com/autumn/attachments", selfHosted))
        assertTrue(mayReceiveSessionToken("https://chat.example.com/gifbox/search?query=cat", selfHosted))
        listOf(
            "https://rpc.gifbox.me/api/stoat/v1/search",
            "https://api.stoat.chat/0.8/users/@me",
            "https://api.gifbox.me/search",
            "https://chat.example.com/gifbox-of-somebody/search",
            "https://health.revolt.chat/api/health",
            "https://chat.example.com.evil.example/api/x",
        ).forEach { assertFalse(mayReceiveSessionToken(it, selfHosted), it) }

        assertTrue(mayReceiveSessionToken("https://rpc.gifbox.me/api/stoat/v1/search", Instance.Official))
        assertFalse(mayReceiveSessionToken("https://geo.revolt.chat/?client=android", Instance.Official))
    }
}
