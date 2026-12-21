package kotlinbook

import com.google.gson.Gson
import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinbook.account.AccountService
import kotlinbook.util.FakeEmailSender
import kotlinbook.util.testAppConfig
import kotlinbook.util.testDataSource
import kotliquery.queryOf
import kotliquery.sessionOf
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val PasswordResetAcceptedBody =
    """{"success":true,"message":"If the email is eligible, account instructions will be sent."}"""
private const val ResetInvalidPayloadBody =
    """{"success":false,"error":"Invalid request payload"}"""
private const val EmailRequiredBody =
    """{"success":false,"error":"Email is required"}"""
private const val ResetInvalidTokenBody =
    """{"success":false,"error":"Reset link is invalid or expired"}"""
private const val ResetTokenRequiredBody =
    """{"success":false,"error":"Reset token is required"}"""
private const val PasswordMustBeSetBody =
    """{"success":false,"error":"Password must be set"}"""
private const val PasswordBlankBody =
    """{"success":false,"error":"Password must not be blank"}"""
private const val PasswordBytesBody =
    """{"success":false,"error":"Password must be 8 to 72 bytes"}"""
private const val ResetKitchenEmail =
    "reset-kitchen@password-reset.test"
private const val ResetKitchenPassword = "correct horse battery"
private val FixedResetApiInstant = Instant.parse("2026-12-03T12:00:00Z")
private val FixedResetApiZoned =
    FixedResetApiInstant.atZone(ZoneOffset.UTC)

class PasswordResetApiTest {
    private val emailSender = FakeEmailSender()
    private val clock = ResetApiTestClock(FixedResetApiInstant)
    private val resetConfig = testAppConfig.copy(
        kitchenWhitelist =
                testAppConfig.kitchenWhitelist + ResetKitchenEmail
    )
    private val accountService = AccountService(
        testDataSource,
        emailSender,
        resetConfig,
        clock
    )

    @AfterTest
    fun deleteTestAccounts() {
        emailSender.clear()
        sessionOf(testDataSource).use { dbSess ->
            dbSess.update(
                queryOf(
                    "DELETE FROM user_t WHERE email LIKE ?",
                    "%@password-reset.test"
                )
            )
        }
    }

    @Test
    fun forgotPasswordResponsesDoNotRevealAccountState() = testApplication {
        val client = startApp()
        val absent = uniqueEmail("absent")
        val verified = uniqueEmail("verified")
        val unverified = uniqueEmail("unverified")
        seedUser(verified, verifiedAt = FixedResetApiZoned)
        seedUser(unverified, verifiedAt = null)

        val responses = listOf(absent, verified, unverified).map { email ->
            client.postJson(
                "/api/forgot-password",
                Gson().toJson(mapOf("email" to email))
            )
        }

        responses.forEach {
            assertEquals(HttpStatusCode.Accepted, it.status)
            assertEquals(PasswordResetAcceptedBody, it.bodyAsText())
        }
        assertEquals(1, responses.map { it.bodyAsText() }.distinct().size)

        val messages = emailSender.messages
        assertEquals(2, messages.size)
        val verifiedMessage = messages.single { it.to == verified }
        assertEquals("Reset your password", verifiedMessage.subject)
        val unverifiedMessage = messages.single { it.to == unverified }
        assertEquals("Verify your account", unverifiedMessage.subject)
        assertTrue(messages.none { it.to == absent })
    }

    @Test
    fun forgotPasswordRejectsMalformedWrongTypeAndBlankPayloads() = testApplication {
        val client = startApp()

        listOf(
            "not json",
            "{",
            "[]",
            """{"email":123}""",
            """{"email":{}}""",
            """{"email":["user@example.test"]}""",
            """{"email":true}"""
        ).forEach { body ->
            val response = client.postJson("/api/forgot-password", body)
            assertEquals(
                HttpStatusCode.BadRequest,
                response.status,
                "body '$body' should return 400"
            )
            assertEquals(
                ResetInvalidPayloadBody,
                response.bodyAsText(),
                "body '$body' should return invalid payload"
            )
        }

        listOf(
            "{}",
            """{"email":null}""",
            """{"email":""}""",
            """{"email":"   "}"""
        ).forEach { body ->
            val response = client.postJson("/api/forgot-password", body)
            assertEquals(
                HttpStatusCode.UnprocessableEntity,
                response.status,
                "body '$body' should return 422"
            )
            assertEquals(
                EmailRequiredBody,
                response.bodyAsText(),
                "body '$body' should require email"
            )
        }

        assertTrue(emailSender.messages.isEmpty())
    }

    @Test
    fun resetPasswordRejectsMalformedWrongTypeAndValidationErrors() =
        testApplication {
            val client = startApp()
            val validToken = "0".repeat(64)

            listOf(
                "not json",
                "{",
                "[]",
                """{"token":123,"password":"correct horse battery"}""",
                """{"token":{},"password":"correct horse battery"}""",
                """{"token":["$validToken"],"password":"correct horse battery"}""",
                """{"token":true,"password":"correct horse battery"}""",
                """{"token":"$validToken","password":123}""",
                """{"token":"$validToken","password":{}}""",
                """{"token":"$validToken","password":true}""",
                """{"token":"$validToken","password":[]}"""
            ).forEach { body ->
                val response =
                    client.postJson("/api/reset-password", body)
                assertEquals(
                    HttpStatusCode.BadRequest,
                    response.status,
                    "body '$body' should return 400"
                )
                assertEquals(
                    ResetInvalidPayloadBody,
                    response.bodyAsText(),
                    "body '$body' should return invalid payload"
                )
            }

            listOf(
                "{}",
                """{"token":null,"password":"correct horse battery"}""",
                """{"token":"","password":"correct horse battery"}""",
                """{"token":"   ","password":"correct horse battery"}""",
                """{"password":"correct horse battery"}"""
            ).forEach { body ->
                val response =
                    client.postJson("/api/reset-password", body)
                assertEquals(
                    HttpStatusCode.UnprocessableEntity,
                    response.status,
                    "body '$body' should return 422"
                )
                assertEquals(
                    ResetTokenRequiredBody,
                    response.bodyAsText(),
                    "body '$body' should require a token"
                )
            }

            listOf(
                """{"token":"$validToken"}""",
                """{"token":"$validToken","password":null}"""
            ).forEach { body ->
                val response =
                    client.postJson("/api/reset-password", body)
                assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
                assertEquals(PasswordMustBeSetBody, response.bodyAsText())
            }

            listOf(
                """{"token":"$validToken","password":""}""",
                """{"token":"$validToken","password":"   "}"""
            ).forEach { body ->
                val response =
                    client.postJson("/api/reset-password", body)
                assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
                assertEquals(PasswordBlankBody, response.bodyAsText())
            }

            listOf(
                """{"token":"$validToken","password":"short"}""",
                """{"token":"$validToken","password":"${"a".repeat(73)}"}"""
            ).forEach { body ->
                val response =
                    client.postJson("/api/reset-password", body)
                assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
                assertEquals(PasswordBytesBody, response.bodyAsText())
            }
            assertTrue(emailSender.messages.isEmpty())
        }

    @Test
    fun resetPasswordRejectsInvalidExpiredAndReusedTokens() =
        testApplication {
            val client = startApp()
            val email = uniqueEmail("reset-tokens")
            val oldPassword = ResetKitchenPassword
            val newPassword = "replacement-secret-password"
            seedUser(
                email,
                verifiedAt = FixedResetApiZoned,
                password = oldPassword
            )
            val token = client.requestResetToken(email)

            listOf(
                "not-a-token",
                "0".repeat(64),
                "f".repeat(64),
                "A".repeat(64)
            ).forEach { invalidToken ->
                val response = client.postJson(
                    "/api/reset-password",
                    resetBody(invalidToken, newPassword)
                )
                assertEquals(HttpStatusCode.BadRequest, response.status)
                assertEquals(
                    ResetInvalidTokenBody,
                    response.bodyAsText()
                )
            }

            clock.advanceBy(Duration.ofHours(1).plusSeconds(1))
            val expiredResponse = client.postJson(
                "/api/reset-password",
                resetBody(token, newPassword)
            )
            assertEquals(HttpStatusCode.BadRequest, expiredResponse.status)
            assertEquals(
                ResetInvalidTokenBody,
                expiredResponse.bodyAsText()
            )

            val freshToken = client.requestResetToken(email)
            val successResponse = client.postJson(
                "/api/reset-password",
                resetBody(freshToken, newPassword)
            )
            assertEquals(HttpStatusCode.OK, successResponse.status)
            assertEquals(
                """{"success":true}""",
                successResponse.bodyAsText()
            )
            assertEquals(
                HttpStatusCode.Unauthorized,
                client.get("/api/me").status
            )

            val reusedResponse = client.postJson(
                "/api/reset-password",
                resetBody(freshToken, "another-valid-password")
            )
            assertEquals(HttpStatusCode.BadRequest, reusedResponse.status)
            assertEquals(
                ResetInvalidTokenBody,
                reusedResponse.bodyAsText()
            )

            assertEquals(
                HttpStatusCode.Unauthorized,
                client.login(email, oldPassword).status
            )
            assertEquals(
                HttpStatusCode.OK,
                client.login(email, newPassword).status
            )
        }

    @Test
    fun passwordResetInvalidatesExistingSessions() = testApplication {
        val email = ResetKitchenEmail
        val oldPassword = ResetKitchenPassword
        val newPassword = "replacement-secret-password"
        seedUser(
            email,
            verifiedAt = FixedResetApiZoned,
            password = oldPassword
        )
        val meClient = startApp()
        val kitchenClient = createClient {
            install(HttpCookies)
        }
        val resetClient = createClient {
            install(HttpCookies)
        }

        assertEquals(
            HttpStatusCode.OK,
            meClient.login(email, oldPassword).status
        )
        assertEquals(
            HttpStatusCode.OK,
            kitchenClient.login(email, oldPassword).status
        )
        assertEquals(
            HttpStatusCode.OK,
            resetClient.login(email, oldPassword).status
        )
        assertEquals(
            HttpStatusCode.OK,
            meClient.get("/api/me").status
        )
        assertEquals(
            HttpStatusCode.OK,
            kitchenClient.get("/api/kitchen/inventory").status
        )

        val token = resetClient.requestResetToken(email)
        val resetResponse = resetClient.postJson(
            "/api/reset-password",
            resetBody(token, newPassword)
        )
        assertEquals(HttpStatusCode.OK, resetResponse.status)
        assertEquals(
            """{"success":true}""",
            resetResponse.bodyAsText()
        )
        assertTrue(resetResponse.hasUserSessionCookie())
        assertEquals(
            HttpStatusCode.Unauthorized,
            resetClient.get("/api/me").status
        )
        assertEquals(
            HttpStatusCode.Unauthorized,
            resetClient.get("/api/kitchen/inventory").status
        )

        assertEquals(
            HttpStatusCode.Unauthorized,
            meClient.get("/api/me").status
        )
        assertEquals(
            HttpStatusCode.Unauthorized,
            kitchenClient.get("/api/kitchen/inventory").status
        )
    }

    private fun ApplicationTestBuilder.startApp(): HttpClient {
        application {
            setUpKtorCookieSecurity(resetConfig, testDataSource)
            createKtorApplication(
                resetConfig,
                testDataSource,
                accountService
            )
        }

        return createClient {
            install(HttpCookies)
        }
    }

    private suspend fun HttpClient.postJson(
        path: String,
        body: String
    ): HttpResponse =
        post(path) {
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    private suspend fun HttpClient.login(
        email: String,
        password: String
    ): HttpResponse = postJson(
        "/api/login",
        Gson().toJson(mapOf("email" to email, "password" to password))
    )

    private suspend fun HttpClient.requestResetToken(
        email: String
    ): String {
        val response = postJson(
            "/api/forgot-password",
            Gson().toJson(mapOf("email" to email))
        )
        assertEquals(HttpStatusCode.Accepted, response.status)
        return emailSender.rawTokens().last()
    }

    private fun resetBody(token: String, password: String): String =
        Gson().toJson(mapOf("token" to token, "password" to password))

    private fun HttpResponse.hasUserSessionCookie(): Boolean =
        headers.getAll(HttpHeaders.SetCookie).orEmpty()
            .any { it.contains("user-session") }

    private fun seedUser(
        email: String,
        verifiedAt: ZonedDateTime?,
        password: String = ResetKitchenPassword
    ): Long =
        sessionOf(testDataSource, returnGeneratedKey = true).use { dbSess ->
            createUser(
                dbSess,
                email = email,
                name = null,
                passwordText = password,
                tosAccepted = true,
                emailVerifiedAt = verifiedAt,
                tosVersion = resetConfig.termsVersion,
                tosAcceptedAt = FixedResetApiZoned
            )
        }

    private fun uniqueEmail(label: String) =
        "$label-${UUID.randomUUID()}@password-reset.test"
}

private class ResetApiTestClock(private var currentInstant: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this

    override fun instant(): Instant = currentInstant

    fun advanceBy(duration: Duration) {
        currentInstant = currentInstant.plus(duration)
    }
}
