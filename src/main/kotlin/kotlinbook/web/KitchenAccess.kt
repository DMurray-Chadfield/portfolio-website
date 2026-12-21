package kotlinbook.web

import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.sessions.clear
import io.ktor.server.sessions.get
import io.ktor.server.sessions.sessions
import io.ktor.util.pipeline.PipelineContext
import io.ktor.util.pipeline.PipelineInterceptor
import kotlinbook.UserSession
import kotlinbook.WebappConfig
import kotlinbook.db.getUser
import kotlinbook.domain.User
import kotlinbook.isValidUserSession
import kotlinbook.web.response.JsonWebResponse
import kotlinbook.web.response.WebResponse
import kotliquery.Session
import kotliquery.TransactionalSession
import javax.sql.DataSource

fun WebappConfig.canAccessKitchen(email: String): Boolean =
    email.trim().lowercase() in kitchenWhitelist

fun kitchenWebResponseDb(
    config: WebappConfig,
    dataSource: DataSource,
    handler: suspend PipelineContext<Unit, ApplicationCall>.(
        dbSess: Session,
        user: User
    ) -> WebResponse
): PipelineInterceptor<Unit, ApplicationCall> =
    webResponseDb(dataSource) { dbSess ->
        val userSession = call.sessions.get<UserSession>()
        if (userSession == null) {
            unauthorizedResponse()
        } else {
            val user = getUser(dbSess, userSession.userId)
            if (user == null || !isValidUserSession(userSession, user)) {
                call.sessions.clear<UserSession>()
                unauthorizedResponse()
            } else if (!config.canAccessKitchen(user.email)) {
                forbiddenResponse()
            } else {
                handler(dbSess, user)
            }
        }
    }

fun kitchenWebResponseTx(
    config: WebappConfig,
    dataSource: DataSource,
    handler: suspend PipelineContext<Unit, ApplicationCall>.(
        txSess: TransactionalSession,
        user: User
    ) -> WebResponse
): PipelineInterceptor<Unit, ApplicationCall> =
    webResponseTx(dataSource) { txSess ->
        val userSession = call.sessions.get<UserSession>()
        if (userSession == null) {
            unauthorizedResponse()
        } else {
            val user = getUser(txSess, userSession.userId)
            if (user == null || !isValidUserSession(userSession, user)) {
                call.sessions.clear<UserSession>()
                unauthorizedResponse()
            } else if (!config.canAccessKitchen(user.email)) {
                forbiddenResponse()
            } else {
                handler(txSess, user)
            }
        }
    }

private fun unauthorizedResponse() = JsonWebResponse(
    mapOf(
        "success" to false,
        "error" to "Unauthorized"
    ),
    statusCode = 401
)

private fun forbiddenResponse() = JsonWebResponse(
    mapOf(
        "success" to false,
        "error" to "Forbidden"
    ),
    statusCode = 403
)
