package kotlinbook.web

import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.ktor.server.application.call
import io.ktor.server.request.receiveText
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.sessions.clear
import io.ktor.server.sessions.sessions
import kotlinbook.UserSession
import kotlinbook.account.AccountService
import kotlinbook.domain.ResetPasswordResult
import kotlinbook.domain.SignupInput
import kotlinbook.domain.SignupResult
import kotlinbook.domain.VerifyEmailResult
import kotlinbook.web.response.JsonWebResponse

private data class SignupApiBody(
    val email: String? = null,
    val password: String? = null,
    val name: String? = null,
    val tosAccepted: Boolean? = null
)

private data class VerifyEmailApiBody(
    val token: String? = null
)

private data class ResendVerificationApiBody(
    val email: String? = null
)

private data class ForgotPasswordApiBody(
    val email: String? = null
)

private data class ResetPasswordApiBody(
    val token: String? = null,
    val password: String? = null
)

fun Route.accountRoutes(accountService: AccountService) {
    post("/api/signup", webResponse {
        val body = parseSignupBody(call.receiveText())
            ?: return@webResponse invalidPayload()

        when (
            val result = accountService.signup(
                SignupInput(
                    email = body.email,
                    password = body.password,
                    name = body.name,
                    tosAccepted = body.tosAccepted
                )
            )
        ) {
            is SignupResult.Invalid -> JsonWebResponse(
                mapOf(
                    "success" to false,
                    "error" to result.error
                ),
                statusCode = 422
            )
            SignupResult.Accepted -> acceptedResponse()
        }
    })

    post("/api/verify-email", webResponse {
        val body = parseVerifyEmailBody(call.receiveText())
            ?: return@webResponse invalidPayload()
        val token = body.token

        if (token.isNullOrBlank()) {
            JsonWebResponse(
                mapOf(
                    "success" to false,
                    "error" to "Verification token is required"
                ),
                statusCode = 422
            )
        } else {
            when (accountService.verifyEmail(token)) {
                VerifyEmailResult.Verified ->
                    JsonWebResponse(mapOf("success" to true))
                VerifyEmailResult.InvalidOrExpired -> JsonWebResponse(
                    mapOf(
                        "success" to false,
                        "error" to "Verification link is invalid or expired"
                    ),
                    statusCode = 400
                )
            }
        }
    })

    post("/api/resend-verification", webResponse {
        val body = parseResendVerificationBody(call.receiveText())
            ?: return@webResponse invalidPayload()
        val email = body.email

        if (email.isNullOrBlank()) {
            JsonWebResponse(
                mapOf(
                    "success" to false,
                    "error" to "Email is required"
                ),
                statusCode = 422
            )
        } else {
            accountService.resendVerification(email)
            acceptedResponse()
        }
    })

    post("/api/forgot-password", webResponse {
        val body = parseForgotPasswordBody(call.receiveText())
            ?: return@webResponse invalidPayload()
        val email = body.email

        if (email.isNullOrBlank()) {
            JsonWebResponse(
                mapOf(
                    "success" to false,
                    "error" to "Email is required"
                ),
                statusCode = 422
            )
        } else {
            accountService.requestPasswordReset(email)
            passwordResetAcceptedResponse()
        }
    })

    post("/api/reset-password", webResponse {
        val body = parseResetPasswordBody(call.receiveText())
            ?: return@webResponse invalidPayload()
        val token = body.token

        if (token.isNullOrBlank()) {
            JsonWebResponse(
                mapOf(
                    "success" to false,
                    "error" to "Reset token is required"
                ),
                statusCode = 422
            )
        } else {
            when (val result = accountService.resetPassword(token, body.password)) {
                ResetPasswordResult.Reset -> {
                    call.sessions.clear<UserSession>()
                    JsonWebResponse(mapOf("success" to true))
                }
                ResetPasswordResult.InvalidOrExpired -> JsonWebResponse(
                    mapOf(
                        "success" to false,
                        "error" to "Reset link is invalid or expired"
                    ),
                    statusCode = 400
                )
                is ResetPasswordResult.Invalid -> JsonWebResponse(
                    mapOf(
                        "success" to false,
                        "error" to result.error
                    ),
                    statusCode = 422
                )
            }
        }
    })
}

private fun parseSignupBody(raw: String): SignupApiBody? {
    val fields = JsonFields(raw)
    val body = SignupApiBody(
        email = fields.stringOrNull("email"),
        password = fields.stringOrNull("password"),
        name = fields.stringOrNull("name"),
        tosAccepted = fields.booleanOrNull("tosAccepted")
    )
    return if (fields.valid) body else null
}

private fun parseVerifyEmailBody(raw: String): VerifyEmailApiBody? {
    val fields = JsonFields(raw)
    val body = VerifyEmailApiBody(token = fields.stringOrNull("token"))
    return if (fields.valid) body else null
}

private fun parseResendVerificationBody(raw: String): ResendVerificationApiBody? {
    val fields = JsonFields(raw)
    val body = ResendVerificationApiBody(email = fields.stringOrNull("email"))
    return if (fields.valid) body else null
}

private fun parseForgotPasswordBody(raw: String): ForgotPasswordApiBody? {
    val fields = JsonFields(raw)
    val body = ForgotPasswordApiBody(email = fields.stringOrNull("email"))
    return if (fields.valid) body else null
}

private fun parseResetPasswordBody(raw: String): ResetPasswordApiBody? {
    val fields = JsonFields(raw)
    val body = ResetPasswordApiBody(
        token = fields.stringOrNull("token"),
        password = fields.stringOrNull("password")
    )
    return if (fields.valid) body else null
}

private class JsonFields(raw: String) {
    private val obj = runCatching {
        JsonParser.parseString(raw)
    }.getOrNull() as? JsonObject

    var valid = obj != null
        private set

    fun stringOrNull(key: String): String? {
        val value = obj?.get(key) ?: return null
        if (value is JsonNull) {
            return null
        }
        if (!value.isJsonPrimitive || !value.asJsonPrimitive.isString) {
            valid = false
            return null
        }
        return value.asString
    }

    fun booleanOrNull(key: String): Boolean? {
        val value = obj?.get(key) ?: return null
        if (value is JsonNull) {
            return null
        }
        if (!value.isJsonPrimitive || !value.asJsonPrimitive.isBoolean) {
            valid = false
            return null
        }
        return value.asBoolean
    }
}

private fun invalidPayload() = JsonWebResponse(
    mapOf(
        "success" to false,
        "error" to "Invalid request payload"
    ),
    statusCode = 400
)

private fun acceptedResponse() = JsonWebResponse(
    mapOf(
        "success" to true,
        "message" to
                "If the email is eligible, verification instructions will be sent."
    ),
    statusCode = 202
)

private fun passwordResetAcceptedResponse() = JsonWebResponse(
    mapOf(
        "success" to true,
        "message" to
                "If the email is eligible, account instructions will be sent."
    ),
    statusCode = 202
)
