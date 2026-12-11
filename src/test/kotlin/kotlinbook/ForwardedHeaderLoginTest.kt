package kotlinbook

import com.google.gson.Gson
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinbook.util.testAppConfig
import kotlinbook.util.testDataSource
import kotliquery.queryOf
import kotliquery.sessionOf
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val EMAIL = "forwarded-header@example.com"

class ForwardedHeaderLoginTest {
    @BeforeTest
    fun seedUser() {
        sessionOf(testDataSource, returnGeneratedKey = true).use { dbSess ->
            dbSess.update(
                queryOf("DELETE FROM user_t WHERE email = ?", EMAIL)
            )
            createUser(
                dbSess,
                EMAIL,
                "Forwarded Header User",
                "password",
                emailVerifiedAt = ZonedDateTime.now(ZoneOffset.UTC)
            )
        }
    }

    @Test
    fun loginBehindHttpsProxySetsSecureSessionCookie() = testApplication {
        application {
            configureWebapp(
                testAppConfig.copy(useSecureCookie = true),
                testDataSource
            )
        }

        val response = client.post("/api/login") {
            header(HttpHeaders.XForwardedProto, "https")
            contentType(ContentType.Application.Json)
            setBody(
                Gson().toJson(mapOf("email" to EMAIL, "password" to "password"))
            )
        }

        assertEquals(HttpStatusCode.OK, response.status)
        val setCookie = response.headers[HttpHeaders.SetCookie]
        assertNotNull(setCookie)
        assertTrue(setCookie.contains("user-session"))
        assertTrue(setCookie.contains("Secure", ignoreCase = true))
    }
}
