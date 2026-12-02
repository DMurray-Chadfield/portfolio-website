package kotlinbook

import com.google.gson.Gson
import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinbook.db.getCurrentKitchenShoppingList
import kotlinbook.db.getKitchenStockItem
import kotlinbook.db.listKitchenStockItems
import kotlinbook.db.updateKitchenShoppingEntryBought
import kotlinbook.domain.KitchenShoppingEntry
import kotlinbook.domain.KitchenStockItem
import kotlinbook.domain.ShoppingEntrySource
import kotlinbook.util.testAppConfig
import kotlinbook.util.testDataSource
import kotliquery.queryOf
import kotliquery.sessionOf
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val INVENTORY_PATH = "/api/kitchen/inventory"
private const val KITCHEN_EMAIL = "kitchen@example.com"
private const val OTHER_EMAIL = "other@example.com"
private const val PASSWORD = "password"

class KitchenApiTest {
    @BeforeTest
    fun resetKitchenState() {
        sessionOf(
            testDataSource,
            returnGeneratedKey = true
        ).use { dbSess ->
            dbSess.update(queryOf("DELETE FROM kitchen_shopping_entry"))
            dbSess.update(queryOf("DELETE FROM kitchen_stock_item"))
            dbSess.update(
                queryOf(
                    "DELETE FROM user_t WHERE email IN (?, ?)",
                    KITCHEN_EMAIL,
                    OTHER_EMAIL
                )
            )
            createUser(
                dbSess,
                KITCHEN_EMAIL,
                "Kitchen User",
                PASSWORD
            )
            createUser(
                dbSess,
                OTHER_EMAIL,
                "Other User",
                PASSWORD
            )
        }
    }

    @AfterTest
    fun clearKitchenState() {
        sessionOf(testDataSource).use { dbSess ->
            dbSess.update(queryOf("DELETE FROM kitchen_shopping_entry"))
            dbSess.update(queryOf("DELETE FROM kitchen_stock_item"))
        }
    }

    @Test
    fun inventoryGetReturnsUnauthorizedWhenAnonymous() = testApplication {
        val client = startApp()

        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get(INVENTORY_PATH).status
        )
    }

    @Test
    fun inventoryGetReturnsForbiddenForNonWhitelistedUser() =
        testApplication {
            val client = startApp()
            client.login(OTHER_EMAIL)

            assertEquals(
                HttpStatusCode.Forbidden,
                client.get(INVENTORY_PATH).status
            )
        }

    @Test
    fun inventoryGetReturnsOkForWhitelistedUser() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)

        val response = client.get(INVENTORY_PATH)

        assertEquals(HttpStatusCode.OK, response.status)
        val payload = response.json()
        assertEquals(true, payload["success"])
        assertTrue((payload["inventory"] as List<*>).isEmpty())
    }

    @Test
    fun inventoryMutationsRequireKitchenAccess() = testApplication {
        val client = startApp()

        assertEquals(
            HttpStatusCode.Unauthorized,
            client.postStock(mapOf("name" to "Milk")).status
        )

        client.login(OTHER_EMAIL)

        assertEquals(
            HttpStatusCode.Forbidden,
            client.postStock(mapOf("name" to "Milk")).status
        )
    }

    @Test
    fun postCreatesStockAndAutomaticEssentialEntry() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)

        val response = client.postStock(
            mapOf(
                "name" to "  Whole   Milk ",
                "category" to "Dairy",
                "essential" to true,
                "lowOrOut" to true
            )
        )

        assertEquals(HttpStatusCode.OK, response.status)
        val payload = response.json()
        assertEquals(true, payload["success"])
        val item = payload["item"] as Map<*, *>
        assertEquals("Whole Milk", item["name"])
        assertEquals("whole milk", item["nameKey"])
        assertEquals("Dairy", item["category"])
        assertEquals(true, item["essential"])
        assertEquals(true, item["lowOrOut"])

        val entries = currentEntries()
        assertEquals(1, entries.size)
        val entry = entries.single()
        assertEquals((item["id"] as Number).toLong(), entry.stockItemId)
        assertEquals(ShoppingEntrySource.ESSENTIAL_AUTO, entry.source)
        assertEquals("whole milk", entry.nameKey)
    }

    @Test
    fun postRejectsDuplicateNamesWithConflict() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)

        assertEquals(
            HttpStatusCode.OK,
            client.postStock(mapOf("name" to "Bread")).status
        )

        val duplicate = client.postStock(mapOf("name" to "  bread "))

        assertEquals(HttpStatusCode.Conflict, duplicate.status)
        val payload = duplicate.json()
        assertEquals(false, payload["success"])
        assertNotNull(payload["error"])
        assertEquals(1, inventory().size)
    }

    @Test
    fun postRejectsInvalidInputWithValidationError() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)

        assertEquals(
            HttpStatusCode.UnprocessableEntity,
            client.postStock(mapOf("name" to "   ")).status
        )
        assertEquals(
            HttpStatusCode.UnprocessableEntity,
            client.postStock(
                mapOf(
                    "name" to "Milk",
                    "category" to "a".repeat(81)
                )
            ).status
        )
        assertEquals(
            HttpStatusCode.UnprocessableEntity,
            client.postStock(mapOf("name" to "Milk\nBread")).status
        )
    }

    @Test
    fun postRejectsMalformedJsonWithBadRequest() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)

        val response = client.post(INVENTORY_PATH) {
            contentType(ContentType.Application.Json)
            setBody("{")
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun patchMirrorsStockEditsOntoCurrentEntryAndKeepsBoughtState() =
        testApplication {
            val client = startApp()
            client.login(KITCHEN_EMAIL)
            val item = client.createStock(
                mapOf(
                    "name" to "Milk",
                    "category" to "Dairy",
                    "essential" to true,
                    "lowOrOut" to true
                )
            )
            val itemId = (item["id"] as Number).toLong()
            val entry = currentEntries().single()
            tickEntry(entry)

            val response = client.patchStock(
                itemId,
                mapOf(
                    "name" to "Whole Milk",
                    "category" to "Chilled"
                )
            )

            assertEquals(HttpStatusCode.OK, response.status)
            val payload = response.json()
            val updated = payload["item"] as Map<*, *>
            assertEquals("Whole Milk", updated["name"])
            assertEquals("whole milk", updated["nameKey"])
            assertEquals("Chilled", updated["category"])
            assertEquals(true, updated["lowOrOut"])

            val mirrored = currentEntries().single()
            assertEquals(entry.id, mirrored.id)
            assertEquals("Whole Milk", mirrored.name)
            assertEquals("whole milk", mirrored.nameKey)
            assertEquals("Chilled", mirrored.category)
            assertTrue(mirrored.bought)
        }

    @Test
    fun patchToInStockRemovesTickedCurrentEntry() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)
        val item = client.createStock(
            mapOf(
                "name" to "Eggs",
                "essential" to true,
                "lowOrOut" to true
            )
        )
        val itemId = (item["id"] as Number).toLong()
        val entry = currentEntries().single()
        tickEntry(entry)

        val response = client.patchStock(
            itemId,
            mapOf("lowOrOut" to false)
        )

        assertEquals(HttpStatusCode.OK, response.status)
        assertTrue(currentEntries().isEmpty())
        assertNotNull(stockItem(itemId))
    }

    @Test
    fun patchRenameCollisionReturnsConflict() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)
        val first = client.createStock(
            mapOf(
                "name" to "Milk",
                "essential" to true,
                "lowOrOut" to true
            )
        )
        client.createStock(
            mapOf(
                "name" to "Bread",
                "essential" to true,
                "lowOrOut" to true
            )
        )
        val firstId = (first["id"] as Number).toLong()

        val response = client.patchStock(
            firstId,
            mapOf("name" to "Bread")
        )

        assertEquals(HttpStatusCode.Conflict, response.status)
        assertEquals(false, response.json()["success"])
        assertEquals("Milk", stockItem(firstId)!!.name)
    }

    @Test
    fun deleteRemovesStockAndItsCurrentEntries() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)
        val item = client.createStock(
            mapOf(
                "name" to "Eggs",
                "essential" to true,
                "lowOrOut" to true
            )
        )
        val itemId = (item["id"] as Number).toLong()
        tickEntry(currentEntries().single())

        val response = client.delete("$INVENTORY_PATH/$itemId")

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(true, response.json()["success"])
        assertNull(stockItem(itemId))
        assertTrue(currentEntries().isEmpty())
    }

    @Test
    fun patchAndDeleteReturnNotFoundForMissingStock() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)

        assertEquals(
            HttpStatusCode.NotFound,
            client.patchStock(999_999, mapOf("name" to "Milk")).status
        )
        assertEquals(
            HttpStatusCode.NotFound,
            client.delete("$INVENTORY_PATH/999999").status
        )
    }

    private fun ApplicationTestBuilder.startApp(): HttpClient {
        application {
            setUpKtorCookieSecurity(testAppConfig, testDataSource)
            createKtorApplication(testAppConfig, testDataSource)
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
                    mapOf("email" to email, "password" to PASSWORD)
                )
            )
        }

    private suspend fun HttpClient.postStock(
        body: Map<String, Any?>
    ): HttpResponse =
        post(INVENTORY_PATH) {
            contentType(ContentType.Application.Json)
            setBody(Gson().toJson(body))
        }

    private suspend fun HttpClient.createStock(
        body: Map<String, Any?>
    ): Map<*, *> {
        val response = postStock(body)
        assertEquals(HttpStatusCode.OK, response.status)
        return response.json()["item"] as Map<*, *>
    }

    private suspend fun HttpClient.patchStock(
        itemId: Long,
        body: Map<String, Any?>
    ): HttpResponse =
        patch("$INVENTORY_PATH/$itemId") {
            contentType(ContentType.Application.Json)
            setBody(Gson().toJson(body))
        }

    private suspend fun HttpResponse.json(): Map<*, *> =
        Gson().fromJson(bodyAsText(), Map::class.java)

    private fun inventory(): List<KitchenStockItem> =
        sessionOf(testDataSource).use { dbSess ->
            listKitchenStockItems(dbSess)
        }

    private fun currentEntries(): List<KitchenShoppingEntry> =
        sessionOf(testDataSource).use { dbSess ->
            getCurrentKitchenShoppingList(dbSess)!!.entries
        }

    private fun stockItem(id: Long) =
        sessionOf(testDataSource).use { dbSess ->
            getKitchenStockItem(dbSess, id)
        }

    private fun tickEntry(entry: KitchenShoppingEntry) {
        sessionOf(testDataSource).use { dbSess ->
            updateKitchenShoppingEntryBought(dbSess, 1, entry.id, true)
        }
    }
}
