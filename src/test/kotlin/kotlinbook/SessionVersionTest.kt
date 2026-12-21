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
import kotlinbook.db.getUser
import kotlinbook.db.updatePasswordAndIncrementSessionVersion
import kotlinbook.util.testAppConfig
import kotlinbook.util.testDataSource
import kotlinbook.util.testTx
import kotliquery.Session
import kotliquery.queryOf
import kotliquery.sessionOf
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val SESSION_KITCHEN_EMAIL = "session-kitchen@example.com"
private const val SESSION_PASSWORD = "password"
private const val SESSION_STOCK_NAME = "Session Version Milk"
private val SESSION_VERIFIED_AT = ZonedDateTime.now(ZoneOffset.UTC)
private val sessionTestConfig = testAppConfig.copy(
    kitchenWhitelist = testAppConfig.kitchenWhitelist + SESSION_KITCHEN_EMAIL
)

class SessionVersionTest {
    @BeforeTest
    fun seedSessionKitchenUser() {
        sessionOf(testDataSource, returnGeneratedKey = true).use { dbSess ->
            deleteSessionFixtures(dbSess)
            createUser(
                dbSess,
                SESSION_KITCHEN_EMAIL,
                "Session Kitchen User",
                SESSION_PASSWORD,
                emailVerifiedAt = SESSION_VERIFIED_AT
            )
        }
    }

    @AfterTest
    fun cleanUpSessionKitchenUser() {
        sessionOf(testDataSource).use { dbSess ->
            deleteSessionFixtures(dbSess)
        }
    }

    @Test
    fun sessionVersionMismatchRejectsMeAndClearsCookie() = testApplication {
        val client = startApp()
        assertEquals(HttpStatusCode.OK, client.login().status)
        assertEquals(HttpStatusCode.OK, client.get("/api/me").status)

        bumpSessionVersion(SESSION_KITCHEN_EMAIL)

        val response = client.get("/api/me")
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertTrue(response.hasUserSessionCookie())
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/me").status)
    }

    @Test
    fun sessionVersionMismatchRejectsKitchenReadAndWriteRoutes() =
        testApplication {
            val client = startApp()
            assertEquals(HttpStatusCode.OK, client.login().status)
            bumpSessionVersion(SESSION_KITCHEN_EMAIL)

            val readResponse = client.get("/api/kitchen/inventory")
            assertEquals(HttpStatusCode.Unauthorized, readResponse.status)
            assertTrue(readResponse.hasUserSessionCookie())

            assertEquals(HttpStatusCode.OK, client.login().status)
            bumpSessionVersion(SESSION_KITCHEN_EMAIL)

            val writeResponse = client.post("/api/kitchen/inventory") {
                contentType(ContentType.Application.Json)
                setBody(Gson().toJson(mapOf("name" to SESSION_STOCK_NAME)))
            }
            assertEquals(HttpStatusCode.Unauthorized, writeResponse.status)
            assertTrue(writeResponse.hasUserSessionCookie())
        }

    @Test
    fun sessionVersionMismatchRejectsLegacySecret() = testApplication {
        val client = startApp(followRedirects = false)
        val loginResponse = client.legacyLogin()
        assertEquals(HttpStatusCode.Found, loginResponse.status)
        assertEquals("/secret", loginResponse.headers[HttpHeaders.Location])
        assertEquals(HttpStatusCode.OK, client.get("/secret").status)

        bumpSessionVersion(SESSION_KITCHEN_EMAIL)

        val response = client.get("/secret")
        assertEquals(HttpStatusCode.Found, response.status)
        assertEquals(
            "/legacy-login",
            response.headers[HttpHeaders.Location]
        )
        assertFalse(response.bodyAsText().contains("You're logged in."))
        assertTrue(response.hasUserSessionCookie())
    }

    @Test
    fun matchingSessionVersionRemainsAuthenticated() = testApplication {
        setSessionVersion(SESSION_KITCHEN_EMAIL, 2)
        val client = startApp()

        assertEquals(HttpStatusCode.OK, client.login().status)
        assertEquals(HttpStatusCode.OK, client.get("/api/me").status)
        assertEquals(
            HttpStatusCode.OK,
            client.get("/api/kitchen/inventory").status
        )

        client.post("/api/logout")
        val legacyLogin = client.legacyLogin()
        assertEquals(HttpStatusCode.Found, legacyLogin.status)
        assertEquals("/secret", legacyLogin.headers[HttpHeaders.Location])
        val secret = client.get("/secret")
        assertEquals(HttpStatusCode.OK, secret.status)
        assertTrue(secret.bodyAsText().contains("You're logged in."))
        assertEquals(HttpStatusCode.OK, client.get("/api/me").status)
    }

    @Test
    fun rememberMeValidationPasswordChangesWhenAccountPasswordChanges() =
        testTx { dbSess ->
            val userId = createUser(
                dbSess,
                email = "remember-me@session-version.test",
                name = "Remember Me",
                passwordText = "original-password",
                emailVerifiedAt = SESSION_VERIFIED_AT
            )
            val before = rememberMeValidationPassword(
                assertNotNull(getUser(dbSess, userId))
            )
            assertFalse(before == "{noop}")

            updatePasswordAndIncrementSessionVersion(
                dbSess,
                userId,
                bcryptHasher.hash(
                    10,
                    "new-password".toByteArray(Charsets.UTF_8)
                ),
                ZonedDateTime.now(ZoneOffset.UTC)
            )

            val after = rememberMeValidationPassword(
                assertNotNull(getUser(dbSess, userId))
            )
            assertNotEquals(before, after)
        }

    private fun ApplicationTestBuilder.startApp(
        followRedirects: Boolean = true
    ): HttpClient {
        application {
            setUpKtorCookieSecurity(sessionTestConfig, testDataSource)
            createKtorApplication(sessionTestConfig, testDataSource)
        }

        return createClient {
            install(HttpCookies)
            this.followRedirects = followRedirects
        }
    }

    private suspend fun HttpClient.login(): HttpResponse =
        post("/api/login") {
            contentType(ContentType.Application.Json)
            setBody(
                Gson().toJson(
                    mapOf(
                        "email" to SESSION_KITCHEN_EMAIL,
                        "password" to SESSION_PASSWORD
                    )
                )
            )
        }

    private suspend fun HttpClient.legacyLogin(): HttpResponse =
        post("/login") {
            contentType(ContentType.Application.FormUrlEncoded)
            setBody(
                "username=$SESSION_KITCHEN_EMAIL&password=$SESSION_PASSWORD"
            )
        }

    private fun HttpResponse.hasUserSessionCookie(): Boolean =
        headers.getAll(HttpHeaders.SetCookie).orEmpty()
            .any { it.contains("user-session") }

    private fun setSessionVersion(email: String, version: Long) {
        sessionOf(testDataSource).use { dbSess ->
            dbSess.update(
                queryOf(
                    "UPDATE user_t SET session_version = ? WHERE email = ?",
                    version,
                    email
                )
            )
        }
    }

    private fun bumpSessionVersion(email: String) {
        sessionOf(testDataSource).use { dbSess ->
            dbSess.update(
                queryOf(
                    "UPDATE user_t " +
                            "SET session_version = session_version + 1 " +
                            "WHERE email = ?",
                    email
                )
            )
        }
    }

    private fun deleteSessionFixtures(dbSess: Session) {
        dbSess.update(
            queryOf(
                "DELETE FROM kitchen_shopping_entry WHERE name = ?",
                SESSION_STOCK_NAME
            )
        )
        dbSess.update(
            queryOf(
                "DELETE FROM kitchen_stock_item WHERE name = ?",
                SESSION_STOCK_NAME
            )
        )
        dbSess.update(
            queryOf(
                "DELETE FROM user_t WHERE email = ?",
                SESSION_KITCHEN_EMAIL
            )
        )
    }
}
