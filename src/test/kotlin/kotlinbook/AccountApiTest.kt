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
import kotlinbook.db.findUserByEmail
import kotlinbook.util.FakeEmailSender
import kotlinbook.util.testAppConfig
import kotlinbook.util.testDataSource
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val GenericAcceptedBody =
    """{"success":true,"message":"If the email is eligible, verification instructions will be sent."}"""
private const val InvalidTokenBody =
    """{"success":false,"error":"Verification link is invalid or expired"}"""
private const val InvalidPayloadBody =
    """{"success":false,"error":"Invalid request payload"}"""
private const val FixedInstant = "2026-12-03T12:00:00Z"
private val FixedZoned = Instant.parse(FixedInstant).atZone(ZoneOffset.UTC)

class AccountApiTest {
    private val emailSender = FakeEmailSender()
    private val clock = ApiTestClock(FixedZoned.toInstant())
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
                kotliquery.queryOf(
                    "DELETE FROM user_t WHERE email LIKE ?",
                    "%@api-signup.test"
                )
            )
        }
    }

    @Test
    fun malformedAndWrongTypedJsonReturns400Or422() = testApplication {
        val client = startApp()
        val email = uniqueEmail("malformed")

        assertEquals(
            HttpStatusCode.BadRequest,
            client.postJson("/api/signup", "not json").status
        )
        assertEquals(
            HttpStatusCode.BadRequest,
            client.postJson("/api/resend-verification", "{").status
        )
        assertEquals(
            HttpStatusCode.BadRequest,
            client.postJson("/api/verify-email", "[]").status
        )

        val signupBodies = listOf(
            """{}""",
            """{"email":null,"password":null,"name":null,"tosAccepted":null}""",
            """{"email":123,"password":"correct horse battery","tosAccepted":true}""",
            """{"email":"$email","password":{},"tosAccepted":true}""",
            """{"email":"$email","password":"correct horse battery","tosAccepted":"yes"}""",
            """{"email":["$email"],"password":"correct horse battery","tosAccepted":true}"""
        )
        signupBodies.forEach { body ->
            val response = client.postJson("/api/signup", body)
            assertTrue(
                response.status == HttpStatusCode.BadRequest ||
                    response.status == HttpStatusCode.UnprocessableEntity,
                "body '$body' returned ${response.status}"
            )
            assertNull(findUser(email))
        }

        assertEquals(
            HttpStatusCode.UnprocessableEntity,
            client.postJson("/api/resend-verification", "{}").status
        )
        assertEquals(
            HttpStatusCode.UnprocessableEntity,
            client.postJson(
                "/api/resend-verification",
                """{"email":""}"""
            ).status
        )
        assertEquals(
            HttpStatusCode.UnprocessableEntity,
            client.postJson(
                "/api/resend-verification",
                """{"email":"   "}"""
            ).status
        )
        assertEquals(
            HttpStatusCode.BadRequest,
            client.postJson(
                "/api/resend-verification",
                """{"email":{}}"""
            ).status
        )

        assertEquals(
            HttpStatusCode.UnprocessableEntity,
            client.postJson("/api/verify-email", "{}").status
        )
        assertEquals(
            HttpStatusCode.UnprocessableEntity,
            client.postJson(
                "/api/verify-email",
                """{"token":""}"""
            ).status
        )
        assertEquals(
            HttpStatusCode.BadRequest,
            client.postJson(
                "/api/verify-email",
                """{"token":{}}"""
            ).status
        )
    }

    @Test
    fun wrongTypedJsonScalarsReturn400WithoutInsert() = testApplication {
        val client = startApp()
        val coercedTosEmail = "valid@example.test"

        val coercedTos = client.postJson(
            "/api/signup",
            """{"email":"$coercedTosEmail","password":"correct horse battery","tosAccepted":"true"}"""
        )
        assertEquals(HttpStatusCode.BadRequest, coercedTos.status)
        assertEquals(InvalidPayloadBody, coercedTos.bodyAsText())
        assertNull(findUser(coercedTosEmail))

        val numericNameEmail = uniqueEmail("wrongtype-name")
        val numericName = client.postJson(
            "/api/signup",
            """{"email":"$numericNameEmail","password":"correct horse battery","name":42,"tosAccepted":true}"""
        )
        assertEquals(HttpStatusCode.BadRequest, numericName.status)
        assertEquals(InvalidPayloadBody, numericName.bodyAsText())
        assertNull(findUser(numericNameEmail))

        val booleanPasswordEmail = uniqueEmail("wrongtype-password")
        val booleanPassword = client.postJson(
            "/api/signup",
            """{"email":"$booleanPasswordEmail","password":true,"tosAccepted":true}"""
        )
        assertEquals(HttpStatusCode.BadRequest, booleanPassword.status)
        assertEquals(InvalidPayloadBody, booleanPassword.bodyAsText())
        assertNull(findUser(booleanPasswordEmail))

        val numericTosEmail = uniqueEmail("wrongtype-tos")
        val numericTos = client.postJson(
            "/api/signup",
            """{"email":"$numericTosEmail","password":"correct horse battery","tosAccepted":1}"""
        )
        assertEquals(HttpStatusCode.BadRequest, numericTos.status)
        assertEquals(InvalidPayloadBody, numericTos.bodyAsText())
        assertNull(findUser(numericTosEmail))

        val numericResend = client.postJson(
            "/api/resend-verification",
            """{"email":123}"""
        )
        assertEquals(HttpStatusCode.BadRequest, numericResend.status)
        assertEquals(InvalidPayloadBody, numericResend.bodyAsText())

        val numericToken = client.postJson(
            "/api/verify-email",
            """{"token":123}"""
        )
        assertEquals(HttpStatusCode.BadRequest, numericToken.status)
        assertEquals(InvalidPayloadBody, numericToken.bodyAsText())

        assertTrue(emailSender.messages.isEmpty())
    }

    @Test
    fun signupValidationFailureReturns422() = testApplication {
        val client = startApp()
        val missingTos = uniqueEmail("missing-tos")
        val badEmail = uniqueEmail("bad-email")
        val shortPassword = uniqueEmail("short-password")
        val longPassword = uniqueEmail("long-password")

        val missingTosResponse = client.postJson(
            "/api/signup",
            """{"email":"$missingTos","password":"correct horse battery"}"""
        )
        assertError(missingTosResponse, 422, "Terms of service must be accepted")
        assertNull(findUser(missingTos))

        val badEmailResponse = client.postJson(
            "/api/signup",
            """{"email":"not-an-email","password":"correct horse battery","tosAccepted":true}"""
        )
        assertError(badEmailResponse, 422, "Invalid e-mail")
        assertNull(findUser("not-an-email"))

        val shortResponse = client.postJson(
            "/api/signup",
            signupBody(shortPassword, "a".repeat(7))
        )
        assertError(
            shortResponse,
            422,
            "Password must be 8 to 72 bytes"
        )
        assertNull(findUser(shortPassword))

        val longResponse = client.postJson(
            "/api/signup",
            signupBody(longPassword, "a".repeat(73))
        )
        assertError(
            longResponse,
            422,
            "Password must be 8 to 72 bytes"
        )
        assertNull(findUser(longPassword))

        assertTrue(emailSender.messages.isEmpty())
        assertEquals("Invalid e-mail", errorOf(badEmailResponse))
    }

    @Test
    fun signupResponsesDoNotRevealAccountState() = testApplication {
        val client = startApp()
        val absent = uniqueEmail("signup-absent")
        val verified = uniqueEmail("signup-verified")
        val unverified = uniqueEmail("signup-unverified")
        seedUser(verified, verifiedAt = FixedZoned)
        seedUser(unverified, verifiedAt = null)

        val responses = listOf(absent, verified, unverified).map { email ->
            client.postJson("/api/signup", signupBody(email))
        }

        responses.forEach {
            assertEquals(HttpStatusCode.Accepted, it.status)
            assertEquals(GenericAcceptedBody, it.bodyAsText())
        }
        assertEquals(1, responses.map { it.bodyAsText() }.distinct().size)

        val messages = emailSender.messages
        assertEquals(3, messages.size)
        assertEquals(
            setOf(absent, verified, unverified),
            messages.map { it.to }.toSet()
        )
        assertEquals(
            1,
            messages.count { it.subject == "Account already registered" }
        )
        assertEquals(
            2,
            messages.count { it.subject == "Verify your account" }
        )
    }

    @Test
    fun resendResponsesDoNotRevealAccountState() = testApplication {
        val client = startApp()
        val absent = uniqueEmail("resend-absent")
        val verified = uniqueEmail("resend-verified")
        val unverified = uniqueEmail("resend-unverified")
        seedUser(verified, verifiedAt = FixedZoned)
        seedUser(unverified, verifiedAt = null)

        val responses = listOf(absent, verified, unverified).map { email ->
            client.postJson(
                "/api/resend-verification",
                Gson().toJson(mapOf("email" to email))
            )
        }

        responses.forEach {
            assertEquals(HttpStatusCode.Accepted, it.status)
            assertEquals(GenericAcceptedBody, it.bodyAsText())
        }
        assertEquals(1, responses.map { it.bodyAsText() }.distinct().size)

        val messages = emailSender.messages
        assertEquals(1, messages.size)
        assertEquals(unverified, messages.single().to)
        assertEquals("Verify your account", messages.single().subject)
        assertEquals(
            0,
            messages.count { it.subject == "Account already registered" }
        )
    }

    @Test
    fun verifyRejectsBlankInvalidExpiredAndReusedTokens() = testApplication {
        val client = startApp()

        assertEquals(
            HttpStatusCode.UnprocessableEntity,
            client.postJson("/api/verify-email", "{}").status
        )
        assertEquals(
            HttpStatusCode.UnprocessableEntity,
            client.postJson(
                "/api/verify-email",
                """{"token":""}"""
            ).status
        )
        assertEquals(
            HttpStatusCode.UnprocessableEntity,
            client.postJson(
                "/api/verify-email",
                """{"token":"   "}"""
            ).status
        )

        listOf(
            "not-a-token",
            "0".repeat(64),
            "f".repeat(64),
            "A".repeat(64)
        ).forEach { token ->
            val response = client.postJson(
                "/api/verify-email",
                Gson().toJson(mapOf("token" to token))
            )
            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertEquals(InvalidTokenBody, response.bodyAsText())
        }

        val expired = uniqueEmail("verify-expired")
        assertEquals(
            HttpStatusCode.Accepted,
            client.postJson("/api/signup", signupBody(expired)).status
        )
        val expiredToken = assertNotNull(emailSender.rawTokens().lastOrNull())
        clock.advanceBy(Duration.ofHours(24).plusSeconds(1))
        val expiredResponse = client.postJson(
            "/api/verify-email",
            Gson().toJson(mapOf("token" to expiredToken))
        )
        assertEquals(HttpStatusCode.BadRequest, expiredResponse.status)
        assertEquals(InvalidTokenBody, expiredResponse.bodyAsText())
        assertNull(assertNotNull(findUser(expired)).emailVerifiedAt)

        val reused = uniqueEmail("verify-reused")
        assertEquals(
            HttpStatusCode.Accepted,
            client.postJson("/api/signup", signupBody(reused)).status
        )
        val reusedToken = assertNotNull(emailSender.rawTokens().lastOrNull())
        val firstVerification = client.postJson(
            "/api/verify-email",
            Gson().toJson(mapOf("token" to reusedToken))
        )
        assertEquals(HttpStatusCode.OK, firstVerification.status)
        assertEquals("""{"success":true}""", firstVerification.bodyAsText())

        val reusedResponse = client.postJson(
            "/api/verify-email",
            Gson().toJson(mapOf("token" to reusedToken))
        )
        assertEquals(HttpStatusCode.BadRequest, reusedResponse.status)
        assertEquals(InvalidTokenBody, reusedResponse.bodyAsText())
        assertNotNull(assertNotNull(findUser(reused)).emailVerifiedAt)
    }

    @Test
    fun accountEndpointsDoNotIssueSessionCookies() = testApplication {
        val client = startApp()
        val email = uniqueEmail("session-cookie")

        val signupResponse = client.postJson(
            "/api/signup",
            signupBody(email)
        )
        assertEquals(HttpStatusCode.Accepted, signupResponse.status)
        assertNoSessionCookie(signupResponse)

        val resendResponse = client.postJson(
            "/api/resend-verification",
            Gson().toJson(mapOf("email" to email))
        )
        assertEquals(HttpStatusCode.Accepted, resendResponse.status)
        assertNoSessionCookie(resendResponse)

        val token = assertNotNull(emailSender.rawTokens().singleOrNull())
        val verifyResponse = client.postJson(
            "/api/verify-email",
            Gson().toJson(mapOf("token" to token))
        )
        assertEquals(HttpStatusCode.OK, verifyResponse.status)
        assertNoSessionCookie(verifyResponse)

        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("/api/me").status
        )
    }

    @Test
    fun completeSignupVerifyLoginFlow() = testApplication {
        val client = startApp()
        val email = uniqueEmail("complete-flow")
        val password = "correct horse battery"

        val signupResponse = client.postJson(
            "/api/signup",
            signupBody(email, password)
        )
        assertEquals(HttpStatusCode.Accepted, signupResponse.status)
        assertEquals(GenericAcceptedBody, signupResponse.bodyAsText())

        val token = assertNotNull(emailSender.rawTokens().singleOrNull())
        val verifyResponse = client.postJson(
            "/api/verify-email",
            Gson().toJson(mapOf("token" to token))
        )
        assertEquals(HttpStatusCode.OK, verifyResponse.status)
        assertEquals("""{"success":true}""", verifyResponse.bodyAsText())

        val loginResponse = client.postJson(
            "/api/login",
            Gson().toJson(mapOf("email" to email, "password" to password))
        )
        assertEquals(HttpStatusCode.OK, loginResponse.status)

        val meResponse = client.get("/api/me")
        assertEquals(HttpStatusCode.OK, meResponse.status)
        val payload = Gson().fromJson(
            meResponse.bodyAsText(),
            Map::class.java
        )
        assertEquals(true, payload["success"])
        val user = payload["user"] as Map<*, *>
        assertEquals(email, user["email"])
        assertEquals(false, user["canAccessKitchen"])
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

    private fun signupBody(
        email: String,
        password: String = "correct horse battery",
        tosAccepted: Boolean = true
    ): String = Gson().toJson(
        mapOf(
            "email" to email,
            "password" to password,
            "tosAccepted" to tosAccepted
        )
    )

    private fun assertNoSessionCookie(response: HttpResponse) {
        val cookies =
            response.headers.getAll(HttpHeaders.SetCookie).orEmpty()
        assertTrue(
            cookies.none { it.contains("user-session") },
            "unexpected session cookie: $cookies"
        )
    }

    private suspend fun assertError(
        response: HttpResponse,
        status: Int,
        error: String
    ) {
        assertEquals(HttpStatusCode.fromValue(status), response.status)
        assertEquals(error, errorOf(response))
    }

    private suspend fun errorOf(response: HttpResponse): String {
        val payload = Gson().fromJson(
            response.bodyAsText(),
            Map::class.java
        )
        assertEquals(false, payload["success"])
        return payload["error"] as String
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
                tosAcceptedAt = FixedZoned
            )
        }
    }

    private fun findUser(email: String) =
        sessionOf(testDataSource).use { findUserByEmail(it, email) }

    private fun uniqueEmail(label: String) =
        "$label-${UUID.randomUUID()}@api-signup.test"
}

private class ApiTestClock(private var currentInstant: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this

    override fun instant(): Instant = currentInstant

    fun advanceBy(duration: Duration) {
        currentInstant = currentInstant.plus(duration)
    }
}
