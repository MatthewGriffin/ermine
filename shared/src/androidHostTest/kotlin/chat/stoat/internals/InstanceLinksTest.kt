package chat.stoat.internals

import chat.stoat.core.model.data.ActiveInstance
import chat.stoat.core.model.data.Instance
import chat.stoat.internals.extensions.inviteCodeOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InstanceLinksTest {
    private val channel = "01ARZ3NDEKTSV4RRFFQ69G5FAV"

    @After
    fun restore() {
        ActiveInstance.current = Instance.Official
    }

    private fun useSelfHosted() {
        val host = "https://chat.example.com"
        ActiveInstance.current = Instance(
            api = "$host/api", webApp = host, websocket = "wss://chat.example.com/ws",
            files = "$host/autumn", proxy = "$host/january", invites = "$host/invite",
        )
    }

    @Test
    fun recognisesOfficialInvites() {
        assertEquals("abc", "https://stt.gg/abc".inviteCodeOrNull())
        assertEquals("abc", "https://stoat.chat/invite/abc".inviteCodeOrNull())
        assertNull("https://stoat.chat/abc".inviteCodeOrNull())
    }

    @Test
    fun recognisesSelfHostedInvitesWithoutCatchingOtherPaths() {
        useSelfHosted()
        assertEquals("abc", "https://chat.example.com/invite/abc".inviteCodeOrNull())
        listOf(
            "https://chat.example.com/autumn/attachments/abc",
            "https://chat.example.com/abc",
            "https://chat.example.com/invite",
            "https://stt.gg/abc",
        ).forEach { assertNull(it, it.inviteCodeOrNull()) }
    }

    @Test
    fun opensChannelLinksOnlyFromTheCurrentInstance() {
        useSelfHosted()
        assertEquals(
            StoatWebLink.Channel(channel),
            "https://chat.example.com/channel/$channel".toStoatWebLinkOrNull(),
        )
        assertNull("https://stoat.chat/channel/$channel".toStoatWebLinkOrNull())
        assertNull("https://chat.example.com/autumn/$channel".toStoatWebLinkOrNull())
    }
}
