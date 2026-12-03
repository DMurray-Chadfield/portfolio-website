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
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val DB_PROBE_PATH = "/api/kitchen-db-probe"
private const val TX_PROBE_PATH = "/api/kitchen-tx-probe"

class AuthApiTest {
    @BeforeTest
    fun seedUsers() {
        sessionOf(testDataSource, returnGeneratedKey = true).use { dbSess ->
            dbSess.update(
                queryOf(
                    "DELETE FROM user_t WHERE email IN (?, ?)",
                    "kitchen@example.com",
                    "other@example.com"
                )
            )
            createUser(
                dbSess,
                "kitchen@example.com",
                "Kitchen User",
                "password"
            )
            createUser(
                dbSess,
                "other@example.com",
                "Other User",
                "password"
            )
        }
    }

    @Test
    fun meReportsKitchenAccessForWhitelistedUser() = testApplication {
        val client = startApp()

        client.login("kitchen@example.com").also {
            assertEquals(HttpStatusCode.OK, it.status)
        }

        val payload = client.me()
        assertEquals(true, payload["canAccessKitchen"])
    }

    @Test
    fun meDeniesKitchenAccessForNonWhitelistedUser() = testApplication {
        val client = startApp()

        client.login("other@example.com").also {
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
        client.login("other@example.com")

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
        client.login("kitchen@example.com")

        assertEquals(
            HttpStatusCode.OK,
            client.get(DB_PROBE_PATH).status
        )
        assertEquals(
            HttpStatusCode.OK,
            client.get(TX_PROBE_PATH).status
        )
    }

    private fun ApplicationTestBuilder.startApp(): HttpClient {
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
