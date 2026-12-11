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
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinbook.db.mapFromRow
import kotlinbook.util.testAppConfig
import kotlinbook.util.testDataSource
import kotlinbook.web.kitchenWebResponseDb
import kotlinbook.web.kitchenWebResponseTx
import kotlinbook.web.response.JsonWebResponse
import kotliquery.queryOf
import kotliquery.sessionOf
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val DB_PROBE_PATH = "/api/kitchen-db-probe"
private const val TX_PROBE_PATH = "/api/kitchen-tx-probe"
private const val KITCHEN_EMAIL = "kitchen@example.com"
private const val OTHER_EMAIL = "other@example.com"
private const val UNVERIFIED_EMAIL = "unverified@example.com"
private val VERIFIED_AT = ZonedDateTime.now(ZoneOffset.UTC)

class AuthApiTest {
    @BeforeTest
    fun seedUsers() {
        sessionOf(testDataSource, returnGeneratedKey = true).use { dbSess ->
            dbSess.update(
                queryOf(
                    "DELETE FROM user_t WHERE email IN (?, ?, ?)",
                    KITCHEN_EMAIL,
                    OTHER_EMAIL,
                    UNVERIFIED_EMAIL
                )
            )
            createUser(
                dbSess,
                KITCHEN_EMAIL,
                "Kitchen User",
                "password",
                emailVerifiedAt = VERIFIED_AT
            )
            createUser(
                dbSess,
                OTHER_EMAIL,
                "Other User",
                "password",
                emailVerifiedAt = VERIFIED_AT
            )
            createUser(
                dbSess,
                UNVERIFIED_EMAIL,
                "Unverified User",
                "password"
            )
        }
    }

    @Test
    fun meReportsKitchenAccessForWhitelistedUser() = testApplication {
        val client = startApp()

        client.login(KITCHEN_EMAIL).also {
            assertEquals(HttpStatusCode.OK, it.status)
        }

        val payload = client.me()
        assertEquals(true, payload["canAccessKitchen"])
    }

    @Test
    fun meDeniesKitchenAccessForNonWhitelistedUser() = testApplication {
        val client = startApp()

        client.login(OTHER_EMAIL).also {
            assertEquals(HttpStatusCode.OK, it.status)
        }

        val payload = client.me()
        assertEquals(false, payload["canAccessKitchen"])
    }

    @Test
    fun meReturnsUnauthorizedWhenAnonymous() = testApplication {
        val client = startApp()

        val response = client.get("/api/me")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun kitchenGuardReturnsUnauthorizedWhenAnonymous() = testApplication {
        val client = startApp()

        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get(DB_PROBE_PATH).status
        )
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get(TX_PROBE_PATH).status
        )
    }

    @Test
    fun kitchenGuardForbidsNonWhitelistedUser() = testApplication {
        val client = startApp()
        client.login(OTHER_EMAIL)

        assertEquals(
            HttpStatusCode.Forbidden,
            client.get(DB_PROBE_PATH).status
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.get(TX_PROBE_PATH).status
        )
    }

    @Test
    fun kitchenGuardAllowsWhitelistedUser() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)

        assertEquals(
            HttpStatusCode.OK,
            client.get(DB_PROBE_PATH).status
        )
        assertEquals(
            HttpStatusCode.OK,
            client.get(TX_PROBE_PATH).status
        )
    }

    @Test
    fun loginReturns403CodeForUnverifiedUser() = testApplication {
        val client = startApp()

        val response = client.login(UNVERIFIED_EMAIL)

        assertEquals(HttpStatusCode.Forbidden, response.status)
        val payload = Gson().fromJson(
            response.bodyAsText(),
            Map::class.java
        )
        assertEquals(false, payload["success"])
        assertEquals("Email is not verified", payload["error"])
        assertEquals("EMAIL_NOT_VERIFIED", payload["code"])
        val setCookie = response.headers[HttpHeaders.SetCookie]
        assertTrue(
            setCookie == null || !setCookie.contains("user-session")
        )
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("/api/me").status
        )
    }

    @Test
    fun loginVerifiedUserStillReturnsSession() = testApplication {
        val client = startApp()

        val response = client.login(KITCHEN_EMAIL)

        assertEquals(HttpStatusCode.OK, response.status)
        val payload = Gson().fromJson(
            response.bodyAsText(),
            Map::class.java
        )
        assertEquals(true, payload["success"])
        assertEquals(HttpStatusCode.OK, client.get("/api/me").status)
    }

    @Test
    fun meRejectsSessionWhoseUserBecameUnverified() = testApplication {
        val client = startApp()

        assertEquals(
            HttpStatusCode.OK,
            client.login(KITCHEN_EMAIL).status
        )
        markEmailUnverified(KITCHEN_EMAIL)

        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("/api/me").status
        )
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("/api/me").status
        )
    }

    @Test
    fun kitchenGuardRejectsSessionWhoseUserBecameUnverified() =
        testApplication {
            val client = startApp()

            assertEquals(
                HttpStatusCode.OK,
                client.login(KITCHEN_EMAIL).status
            )
            markEmailUnverified(KITCHEN_EMAIL)

            assertEquals(
                HttpStatusCode.Unauthorized,
                client.get(DB_PROBE_PATH).status
            )
            assertEquals(
                HttpStatusCode.Unauthorized,
                client.get(TX_PROBE_PATH).status
            )
        }

    @Test
    fun legacySecretRejectsSessionWhoseUserBecameUnverified() =
        testApplication {
            val client = startApp(followRedirects = false)

            assertEquals(
                HttpStatusCode.OK,
                client.login(KITCHEN_EMAIL).status
            )
            markEmailUnverified(KITCHEN_EMAIL)

            val response = client.get("/secret")

            assertEquals(HttpStatusCode.Found, response.status)
            assertEquals(
                "/legacy-login",
                response.headers[HttpHeaders.Location]
            )
            assertFalse(
                response.bodyAsText().contains("You're logged in.")
            )
            val setCookie = response.headers.getAll(HttpHeaders.SetCookie)
            assertTrue(
                setCookie.orEmpty().any { it.contains("user-session") }
            )
        }

    private fun markEmailUnverified(email: String) {
        sessionOf(testDataSource).use { dbSess ->
            dbSess.update(
                queryOf(
                    "UPDATE user_t SET email_verified_at = NULL " +
                            "WHERE email = ?",
                    email
                )
            )
        }
    }

    private fun ApplicationTestBuilder.startApp(
        followRedirects: Boolean = true
    ): HttpClient {
        application {
            setUpKtorCookieSecurity(testAppConfig, testDataSource)
            createKtorApplication(testAppConfig, testDataSource)
            routing {
                get(
                    DB_PROBE_PATH,
                    kitchenWebResponseDb(
                        testAppConfig,
                        testDataSource
                    ) { dbSess, user ->
                        dbSess.single(queryOf("SELECT 1"), ::mapFromRow)
                        JsonWebResponse(mapOf("email" to user.email))
                    }
                )
                get(
                    TX_PROBE_PATH,
                    kitchenWebResponseTx(
                        testAppConfig,
                        testDataSource
                    ) { txSess, user ->
                        txSess.single(queryOf("SELECT 1"), ::mapFromRow)
                        JsonWebResponse(mapOf("email" to user.email))
                    }
                )
            }
        }

        return createClient {
            install(HttpCookies)
            this.followRedirects = followRedirects
        }
    }

    private suspend fun HttpClient.login(email: String): HttpResponse =
        post("/api/login") {
            contentType(ContentType.Application.Json)
            setBody(
                Gson().toJson(
                    mapOf("email" to email, "password" to "password")
                )
            )
        }

    private suspend fun HttpClient.me(): Map<*, *> {
        val response = get("/api/me")
        assertEquals(HttpStatusCode.OK, response.status)

        val payload = Gson().fromJson(
            response.bodyAsText(),
            Map::class.java
        )
        return payload["user"] as Map<*, *>
    }
}
