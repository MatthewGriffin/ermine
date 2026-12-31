package chat.stoat.desktop

import app.cash.sqldelight.db.SqlDriver
import chat.stoat.api.StoatAPIConfig
import chat.stoat.api.StoatAPIHost
import chat.stoat.api.StoatAPIStorage
import chat.stoat.api.routes.auth.logoutAllSessions
import chat.stoat.api.routes.auth.logoutSessionById
import chat.stoat.core.model.data.ActiveInstance
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Like the real server, this one refuses to log devices out without proof that it's really the user. */
class LogoutTest {
    private val loggedOut = CopyOnWriteArrayList<String>()
    private val before = ActiveInstance.current
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { call ->
            val allowed = call.requestHeaders.getFirst("x-mfa-ticket") == "ticket"
            if (allowed) loggedOut += "${call.requestMethod} ${call.requestURI}"
            call.sendResponseHeaders(if (allowed) 204 else 401, -1)
            call.close()
        }
    }

    @Before
    fun start() {
        server.start()
        StoatAPIHost.install(
            StoatAPIConfig("test", "test", isDebug = true, flavourId = "desktop", allowHttp = true),
            object : StoatAPIStorage {
                override val sqlDriver: SqlDriver get() = error("Not needed")
                override val kvStorage get() = error("Not needed")
            },
            StoatAPIHost.platform,
        )
        ActiveInstance.current = before.copy(api = "http://127.0.0.1:${server.address.port}")
    }

    @After
    fun stop() {
        ActiveInstance.current = before
        server.stop(0)
    }

    @Test
    fun `logging out sends the proof`() = runBlocking {
        logoutSessionById("web", "ticket")
        logoutAllSessions("ticket")
        assertEquals(
            listOf("DELETE /auth/session/web", "DELETE /auth/session/all?revoke_self=false"),
            loggedOut.toList(),
        )
    }

    @Test
    fun `a refusal is not taken for success`() = runBlocking {
        assertTrue(runCatching { logoutSessionById("web", "expired") }.isFailure)
        assertTrue(runCatching { logoutAllSessions("expired") }.isFailure)
        assertTrue(loggedOut.isEmpty())
    }
}
