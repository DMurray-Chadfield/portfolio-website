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
import kotlinbook.db.createKitchenShoppingEntry
import kotlinbook.db.getCurrentKitchenShoppingList
import kotlinbook.db.getKitchenStockItem
import kotlinbook.db.listKitchenStockItems
import kotlinbook.db.updateKitchenShoppingEntryBought
import kotlinbook.domain.KitchenShoppingEntry
import kotlinbook.domain.KitchenStockItem
import kotlinbook.domain.ShoppingEntrySource
import kotlinbook.domain.normaliseKitchenName
import kotlinbook.util.testAppConfig
import kotlinbook.util.testDataSource
import kotliquery.queryOf
import kotliquery.sessionOf
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val INVENTORY_PATH = "/api/kitchen/inventory"
private const val SHOPPING_LISTS_PATH = "/api/kitchen/shopping-lists"
private const val SHOPPING_ENTRIES_PATH = "/api/kitchen/shopping-entries"
private const val KITCHEN_EMAIL = "kitchen@example.com"
private const val OTHER_EMAIL = "other@example.com"
private const val PASSWORD = "password"
private val VERIFIED_AT = ZonedDateTime.now(ZoneOffset.UTC)

class KitchenApiTest {
    @BeforeTest
    fun resetKitchenState() {
        sessionOf(
            testDataSource,
            returnGeneratedKey = true
        ).use { dbSess ->
            dbSess.update(queryOf("DELETE FROM kitchen_shopping_entry"))
            dbSess.update(
                queryOf(
                    "DELETE FROM kitchen_shopping_list WHERE current_slot IS NULL"
                )
            )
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
                PASSWORD,
                emailVerifiedAt = VERIFIED_AT
            )
            createUser(
                dbSess,
                OTHER_EMAIL,
                "Other User",
                PASSWORD,
                emailVerifiedAt = VERIFIED_AT
            )
        }
    }

    @AfterTest
    fun clearKitchenState() {
        sessionOf(testDataSource).use { dbSess ->
            dbSess.update(queryOf("DELETE FROM kitchen_shopping_entry"))
            dbSess.update(
                queryOf(
                    "DELETE FROM kitchen_shopping_list WHERE current_slot IS NULL"
                )
            )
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

    @Test
    fun shoppingListEndpointsRequireKitchenAccess() = testApplication {
        val client = startApp()

        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("$SHOPPING_LISTS_PATH/current").status
        )
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("$SHOPPING_LISTS_PATH/completed").status
        )
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.postEntry(mapOf("name" to "Bread")).status
        )
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.patchEntry(1, mapOf("bought" to true)).status
        )
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.deleteEntry(1).status
        )

        client.login(OTHER_EMAIL)

        assertEquals(
            HttpStatusCode.Forbidden,
            client.get("$SHOPPING_LISTS_PATH/current").status
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.get("$SHOPPING_LISTS_PATH/completed").status
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.postEntry(mapOf("name" to "Bread")).status
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.patchEntry(1, mapOf("bought" to true)).status
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.deleteEntry(1).status
        )
    }

    @Test
    fun currentListReturnsEntriesAndSuggestions() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)
        client.createStock(
            mapOf(
                "name" to "Milk",
                "category" to "Dairy",
                "essential" to true,
                "lowOrOut" to true
            )
        )
        client.createStock(
            mapOf(
                "name" to "Biscuits",
                "category" to "Snacks",
                "essential" to false,
                "lowOrOut" to true
            )
        )

        val response = client.get("$SHOPPING_LISTS_PATH/current")

        assertEquals(HttpStatusCode.OK, response.status)
        val payload = response.json()
        assertEquals(true, payload["success"])
        val list = payload["list"] as Map<*, *>
        assertEquals(true, list["current"])
        assertTrue((list["id"] as Number).toLong() > 0)
        val entries = list["entries"] as List<*>
        assertEquals(1, entries.size)
        assertEquals(
            "Milk",
            (entries.single() as Map<*, *>)["name"]
        )
        val suggestions = payload["suggestions"] as List<*>
        assertEquals(
            listOf("Biscuits"),
            suggestions.map { (it as Map<*, *>)["name"] }
        )
    }

    @Test
    fun postEntryAddsManualEntryWithoutCreatingStock() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)

        val response = client.postEntry(
            mapOf("name" to "  Birthday   Cake ", "category" to " ")
        )

        assertEquals(HttpStatusCode.OK, response.status)
        val entry = response.json()["entry"] as Map<*, *>
        assertEquals("Birthday Cake", entry["name"])
        assertEquals("birthday cake", entry["nameKey"])
        assertEquals("Other", entry["category"])
        assertNull(entry["stockItemId"])
        assertEquals(false, entry["essential"])
        assertEquals(false, entry["bought"])
        assertEquals("MANUAL", entry["source"])
        assertTrue(inventory().isEmpty())

        val list = client.get("$SHOPPING_LISTS_PATH/current")
            .json()["list"] as Map<*, *>
        assertEquals(1, (list["entries"] as List<*>).size)
    }

    @Test
    fun acceptingSuggestionAndRemovingRestoresIt() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)
        val stock = client.createStock(
            mapOf(
                "name" to "Biscuits",
                "category" to "Snacks",
                "essential" to false,
                "lowOrOut" to true
            )
        )
        val stockId = (stock["id"] as Number).toLong()

        val created = client.postEntry(mapOf("stockItemId" to stockId))
            .json()["entry"] as Map<*, *>

        assertEquals(stockId, (created["stockItemId"] as Number).toLong())
        assertEquals("Biscuits", created["name"])
        assertEquals("Snacks", created["category"])
        assertEquals(false, created["essential"])
        assertEquals(false, created["bought"])
        val entryId = (created["id"] as Number).toLong()
        assertTrue(
            (client.get("$SHOPPING_LISTS_PATH/current")
                .json()["suggestions"] as List<*>).isEmpty()
        )

        val response = client.deleteEntry(entryId)

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(true, response.json()["success"])
        assertNull(currentEntry(entryId))
        assertEquals(
            listOf(stockId),
            (client.get("$SHOPPING_LISTS_PATH/current")
                .json()["suggestions"] as List<*>)
                .map { ((it as Map<*, *>)["id"] as Number).toLong() }
        )
    }

    @Test
    fun boughtStatePersistsAndTickedNonEssentialCanBeRemoved() =
        testApplication {
            val client = startApp()
            client.login(KITCHEN_EMAIL)
            val stock = client.createStock(
                mapOf(
                    "name" to "Biscuits",
                    "essential" to false,
                    "lowOrOut" to true
                )
            )
            val stockId = (stock["id"] as Number).toLong()
            val entry = client.postEntry(mapOf("stockItemId" to stockId))
                .json()["entry"] as Map<*, *>
            val entryId = (entry["id"] as Number).toLong()

            val patched = client.patchEntry(
                entryId,
                mapOf("bought" to true)
            )

            assertEquals(HttpStatusCode.OK, patched.status)
            val updated = patched.json()["entry"] as Map<*, *>
            assertEquals(true, updated["bought"])
            val unchanged = stockItem(stockId)!!
            assertTrue(unchanged.lowOrOut)
            assertFalse(unchanged.essential)
            val listed = client.get("$SHOPPING_LISTS_PATH/current")
                .json()["list"] as Map<*, *>
            assertEquals(
                true,
                ((listed["entries"] as List<*>).single() as Map<*, *>)["bought"]
            )

            val removed = client.deleteEntry(entryId)

            assertEquals(HttpStatusCode.OK, removed.status)
            assertNull(currentEntry(entryId))
            assertTrue(currentEntries().isEmpty())
            assertTrue(stockItem(stockId)!!.lowOrOut)
        }

    @Test
    fun essentialEntryRemovalReturnsForbidden() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)
        client.createStock(
            mapOf(
                "name" to "Milk",
                "essential" to true,
                "lowOrOut" to true
            )
        )
        val entry = currentEntries().single()

        val response = client.deleteEntry(entry.id)

        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals(false, response.json()["success"])
        assertNotNull(currentEntry(entry.id))
        assertFalse(currentEntries().single().bought)
    }

    @Test
    fun archivedListsAreReadableButImmutable() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)
        val archived = insertArchivedList("Archived Bread")

        val response = client.get(
            "$SHOPPING_LISTS_PATH/${archived.listId}"
        )

        assertEquals(HttpStatusCode.OK, response.status)
        val list = response.json()["list"] as Map<*, *>
        assertEquals(false, list["current"])
        assertEquals(
            "Archived Bread",
            ((list["entries"] as List<*>).single() as Map<*, *>)["name"]
        )

        assertEquals(
            HttpStatusCode.Conflict,
            client.patchEntry(
                archived.entryId,
                mapOf("bought" to true)
            ).status
        )
        assertEquals(
            HttpStatusCode.Conflict,
            client.deleteEntry(archived.entryId).status
        )
        assertEquals(
            HttpStatusCode.NotFound,
            client.get("$SHOPPING_LISTS_PATH/999999").status
        )
    }

    @Test
    fun completedHistoryExcludesCurrentAndIsNewestFirst() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)
        val first = insertArchivedList("First")
        val second = insertArchivedList("Second")
        val currentId = currentListId()

        val response = client.get("$SHOPPING_LISTS_PATH/completed")

        assertEquals(HttpStatusCode.OK, response.status)
        val lists = response.json()["lists"] as List<*>
        assertEquals(
            listOf(second.listId, first.listId),
            lists.map { ((it as Map<*, *>)["id"] as Number).toLong() }
        )
        assertTrue(
            lists.none {
                ((it as Map<*, *>)["id"] as Number).toLong() == currentId
            }
        )
    }

    @Test
    fun shoppingListPayloadsIncludeIsoTimestamps() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)

        val current = client.get("$SHOPPING_LISTS_PATH/current")
            .json()["list"] as Map<*, *>
        val currentCreatedAt = current["createdAt"] as String
        assertEquals(
            currentCreatedAt,
            Instant.parse(currentCreatedAt).toString()
        )
        assertNull(current["completedAt"])

        val archived = insertArchivedList("Archived Bread")
        val single = client.get("$SHOPPING_LISTS_PATH/${archived.listId}")
            .json()["list"] as Map<*, *>
        val singleCreatedAt = single["createdAt"] as String
        val singleCompletedAt = single["completedAt"] as String
        assertEquals(
            singleCreatedAt,
            Instant.parse(singleCreatedAt).toString()
        )
        assertEquals(
            singleCompletedAt,
            Instant.parse(singleCompletedAt).toString()
        )

        val completed = client.get("$SHOPPING_LISTS_PATH/completed")
            .json()["lists"] as List<*>
        val archivedPayload = completed.single() as Map<*, *>
        assertNotNull(archivedPayload["createdAt"])
        assertNotNull(archivedPayload["completedAt"])
    }

    @Test
    fun shoppingListMutationsRejectMalformedPayloads() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)

        assertEquals(
            HttpStatusCode.BadRequest,
            client.post(SHOPPING_LISTS_PATH + "/current/entries") {
                contentType(ContentType.Application.Json)
                setBody("{")
            }.status
        )
        val entry = client.postEntry(mapOf("name" to "Bread"))
            .json()["entry"] as Map<*, *>
        val entryId = (entry["id"] as Number).toLong()

        assertEquals(
            HttpStatusCode.BadRequest,
            client.patch("$SHOPPING_ENTRIES_PATH/$entryId") {
                contentType(ContentType.Application.Json)
                setBody("{}")
            }.status
        )
        assertEquals(
            HttpStatusCode.BadRequest,
            client.patch("$SHOPPING_ENTRIES_PATH/$entryId") {
                contentType(ContentType.Application.Json)
                setBody("{")
            }.status
        )
        assertEquals(
            HttpStatusCode.BadRequest,
            client.patch("$SHOPPING_ENTRIES_PATH/not-a-number") {
                contentType(ContentType.Application.Json)
                setBody(Gson().toJson(mapOf("bought" to true)))
            }.status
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

    private suspend fun HttpClient.postEntry(
        body: Map<String, Any?>
    ): HttpResponse =
        post("$SHOPPING_LISTS_PATH/current/entries") {
            contentType(ContentType.Application.Json)
            setBody(Gson().toJson(body))
        }

    private suspend fun HttpClient.patchEntry(
        entryId: Long,
        body: Map<String, Any?>
    ): HttpResponse =
        patch("$SHOPPING_ENTRIES_PATH/$entryId") {
            contentType(ContentType.Application.Json)
            setBody(Gson().toJson(body))
        }

    private suspend fun HttpClient.deleteEntry(
        entryId: Long
    ): HttpResponse =
        delete("$SHOPPING_ENTRIES_PATH/$entryId")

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

    private fun currentEntry(id: Long): KitchenShoppingEntry? =
        sessionOf(testDataSource).use { dbSess ->
            getCurrentKitchenShoppingList(dbSess)!!
                .entries
                .singleOrNull { it.id == id }
        }

    private fun currentListId(): Long =
        sessionOf(testDataSource).use { dbSess ->
            getCurrentKitchenShoppingList(dbSess)!!.id
        }

    private fun insertArchivedList(name: String): ArchivedList =
        sessionOf(
            testDataSource,
            returnGeneratedKey = true
        ).use { dbSess ->
            val listId = dbSess.updateAndReturnGeneratedKey(
                queryOf(
                    """
                        INSERT INTO kitchen_shopping_list (
                          current_slot,
                          completed_at
                        )
                        VALUES (NULL, now())
                    """.trimIndent()
                )
            )!!
            val entry = createKitchenShoppingEntry(
                dbSess = dbSess,
                actorId = 1,
                listId = listId,
                stockItemId = null,
                name = name,
                nameKey = normaliseKitchenName(name),
                category = "Other",
                essential = false,
                source = ShoppingEntrySource.MANUAL
            )
            ArchivedList(listId, entry.id)
        }

    private fun tickEntry(entry: KitchenShoppingEntry) {
        sessionOf(testDataSource).use { dbSess ->
            updateKitchenShoppingEntryBought(dbSess, 1, entry.id, true)
        }
    }
}

private data class ArchivedList(
    val listId: Long,
    val entryId: Long
)
