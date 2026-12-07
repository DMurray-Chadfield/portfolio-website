package kotlinbook.web

import com.google.gson.Gson
import io.ktor.server.application.call
import io.ktor.server.request.receiveText
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinbook.account.AccountService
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

fun Route.accountRoutes(accountService: AccountService) {
    post("/api/signup", webResponse {
        val body = parseBody<SignupApiBody>(call.receiveText())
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
        val body = parseBody<VerifyEmailApiBody>(call.receiveText())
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
        val body = parseBody<ResendVerificationApiBody>(call.receiveText())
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
}

private inline fun <reified T> parseBody(raw: String): T? =
    runCatching { Gson().fromJson(raw, T::class.java) }.getOrNull()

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
