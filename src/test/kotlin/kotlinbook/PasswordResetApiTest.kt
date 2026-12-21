package kotlinbook

import com.google.gson.Gson
import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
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
private val FixedResetApiInstant = Instant.parse("2026-12-03T12:00:00Z")
private val FixedResetApiZoned =
    FixedResetApiInstant.atZone(ZoneOffset.UTC)

class PasswordResetApiTest {
    private val emailSender = FakeEmailSender()
    private val clock = ResetApiTestClock(FixedResetApiInstant)
    private val accountService = AccountService(
        testDataSource,
        emailSender,
        testAppConfig,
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

    private fun ApplicationTestBuilder.startApp(): HttpClient {
        application {
            setUpKtorCookieSecurity(testAppConfig, testDataSource)
            createKtorApplication(
                testAppConfig,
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

    private fun seedUser(email: String, verifiedAt: ZonedDateTime?) {
        sessionOf(testDataSource, returnGeneratedKey = true).use { dbSess ->
            createUser(
                dbSess,
                email = email,
                name = null,
                passwordText = "correct horse battery",
                tosAccepted = true,
                emailVerifiedAt = verifiedAt,
                tosVersion = testAppConfig.termsVersion,
                tosAcceptedAt = FixedResetApiZoned
            )
        }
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
