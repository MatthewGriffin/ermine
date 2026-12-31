package chat.stoat.api.routes.auth

import chat.stoat.api.StoatHttp
import chat.stoat.api.StoatJson
import chat.stoat.api.api
import chat.stoat.api.routes.account.MFA_TICKET_HEADER_NAME
import chat.stoat.api.routes.account.ensureSuccess
import chat.stoat.core.model.schemas.Session
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.builtins.ListSerializer

suspend fun fetchAllSessions(): List<Session> {
    val response = StoatHttp.get("/auth/session/all".api())
        .bodyAsText()

    return StoatJson.decodeFromString(
        ListSerializer(Session.serializer()),
        response
    )
}

suspend fun logoutSessionById(id: String, mfaTicketToken: String) {
    StoatHttp.delete("/auth/session/$id".api()) {
        header(MFA_TICKET_HEADER_NAME, mfaTicketToken)
    }.ensureSuccess("log out session")
}

suspend fun logoutAllSessions(mfaTicketToken: String, includingSelf: Boolean = false) {
    StoatHttp.delete("/auth/session/all".api()) {
        header(MFA_TICKET_HEADER_NAME, mfaTicketToken)
        parameter("revoke_self", includingSelf)
    }.ensureSuccess("log out sessions")
}
