package kotlinbook

import arrow.core.Either
import com.google.gson.Gson
import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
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
import kotlinbook.db.findKitchenStockItemByNameKey
import kotlinbook.db.getCurrentKitchenShoppingList
import kotlinbook.db.getKitchenShoppingList
import kotlinbook.db.getKitchenStockItem
import kotlinbook.db.listKitchenStockItems
import kotlinbook.domain.KitchenShoppingEntry
import kotlinbook.domain.ShoppingEntrySource
import kotlinbook.domain.normaliseKitchenName
import kotlinbook.kitchen.KitchenEntryInput
import kotlinbook.kitchen.KitchenError
import kotlinbook.kitchen.KitchenStockInput
import kotlinbook.kitchen.addShoppingEntry
import kotlinbook.kitchen.completeShoppingList
import kotlinbook.kitchen.createStockItem
import kotlinbook.kitchen.deleteStockItem
import kotlinbook.kitchen.removeShoppingEntry
import kotlinbook.kitchen.setShoppingEntryBought
import kotlinbook.util.testAppConfig
import kotlinbook.util.testDataSource
import kotlinbook.util.testTx
import kotliquery.TransactionalSession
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
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

private const val COMPLETION_EMAIL = "kitchen@example.com"
private const val COMPLETION_OTHER_EMAIL = "other@example.com"
private const val COMPLETION_PASSWORD = "password"
private const val SHOPPING_LISTS_PATH = "/api/kitchen/shopping-lists"
private val VERIFIED_AT = ZonedDateTime.now(ZoneOffset.UTC)

class ShoppingCompletionTest {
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
                    COMPLETION_EMAIL,
                    COMPLETION_OTHER_EMAIL
                )
            )
            createUser(
                dbSess,
                COMPLETION_EMAIL,
                "Kitchen User",
                COMPLETION_PASSWORD,
                emailVerifiedAt = VERIFIED_AT
            )
            createUser(
                dbSess,
                COMPLETION_OTHER_EMAIL,
                "Other User",
                COMPLETION_PASSWORD,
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
    fun boughtLinkedItemsReturnToStock() = testTx { tx ->
        val biscuits = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Biscuits",
                category = "Snacks",
                essential = false,
                lowOrOut = true
            )
        ).rightOrFail()
        val biscuitsEntry = addShoppingEntry(
            tx,
            1,
            KitchenEntryInput(stockItemId = biscuits.id)
        ).rightOrFail()
        setShoppingEntryBought(tx, 1, biscuitsEntry.id, true).rightOrFail()
        val milk = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Milk",
                category = "Dairy",
                essential = true,
                lowOrOut = true
            )
        ).rightOrFail()
        val milkEntry = currentEntry(tx, milk.nameKey)!!
        setShoppingEntryBought(tx, 1, milkEntry.id, true).rightOrFail()
        val oldId = currentListId(tx)

        val view = completeShoppingList(tx, 1, oldId).rightOrFail()

        assertFalse(getKitchenStockItem(tx, biscuits.id)!!.lowOrOut)
        assertFalse(getKitchenStockItem(tx, milk.id)!!.lowOrOut)
        assertTrue(view.list.entries.isEmpty())
        assertTrue(view.suggestions.isEmpty())
        val archived = getKitchenShoppingList(tx, oldId)!!
        assertEquals(
            setOf(biscuitsEntry.id, milkEntry.id),
            archived.entries.map { it.id }.toSet()
        )
        assertTrue(archived.entries.all { it.bought })
    }

    @Test
    fun boughtUnmatchedEntriesBecomeNonEssentialInStockStock() = testTx { tx ->
        val cake = addShoppingEntry(
            tx,
            1,
            KitchenEntryInput(name = "  Birthday   Cake ", category = "Bakery")
        ).rightOrFail()
        setShoppingEntryBought(tx, 1, cake.id, true).rightOrFail()
        val bread = addShoppingEntry(
            tx,
            1,
            KitchenEntryInput(name = "Bread")
        ).rightOrFail()
        val oldId = currentListId(tx)

        val view = completeShoppingList(tx, 1, oldId).rightOrFail()

        val created = findKitchenStockItemByNameKey(tx, "birthday cake")!!
        assertEquals("Birthday Cake", created.name)
        assertEquals("Bakery", created.category)
        assertFalse(created.essential)
        assertFalse(created.lowOrOut)
        assertNull(findKitchenStockItemByNameKey(tx, "bread"))
        val archivedCake = getKitchenShoppingList(tx, oldId)!!
            .entries
            .single { it.nameKey == "birthday cake" }
        assertNull(archivedCake.stockItemId)
        assertEquals(listOf(bread.nameKey), view.list.entries.map { it.nameKey })
    }

    @Test
    fun untickedManualAndEssentialEntriesCarryUnchecked() = testTx { tx ->
        val milk = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Milk",
                category = "Dairy",
                essential = true,
                lowOrOut = true
            )
        ).rightOrFail()
        val milkEntry = currentEntry(tx, milk.nameKey)!!
        val bread = addShoppingEntry(
            tx,
            1,
            KitchenEntryInput(name = "Bread", category = "Bakery")
        ).rightOrFail()
        val cake = addShoppingEntry(
            tx,
            1,
            KitchenEntryInput(name = "Cake")
        ).rightOrFail()
        setShoppingEntryBought(tx, 1, cake.id, true).rightOrFail()
        val oldId = currentListId(tx)

        val view = completeShoppingList(tx, 1, oldId).rightOrFail()

        assertNotEquals(oldId, view.list.id)
        val newIds = view.list.entries.map { it.id }
        assertTrue(newIds.none { it in setOf(milkEntry.id, bread.id, cake.id) })
        assertTrue(view.list.entries.none { it.nameKey == "cake" })
        val carriedMilk = view.list.entries.single { it.nameKey == "milk" }
        assertTrue(carriedMilk.essential)
        assertEquals(ShoppingEntrySource.ESSENTIAL_AUTO, carriedMilk.source)
        assertFalse(carriedMilk.bought)
        assertEquals(milk.id, carriedMilk.stockItemId)
        val carriedBread = view.list.entries.single { it.nameKey == "bread" }
        assertFalse(carriedBread.bought)
        assertEquals(ShoppingEntrySource.MANUAL, carriedBread.source)
        assertEquals("Bakery", carriedBread.category)
        assertNull(carriedBread.stockItemId)
        val archived = getKitchenShoppingList(tx, oldId)!!
        assertEquals(
            setOf(milkEntry.id, bread.id, cake.id),
            archived.entries.map { it.id }.toSet()
        )
    }

    @Test
    fun archivedEntriesRetainOriginalValuesAndBoughtStates() = testTx { tx ->
        val biscuits = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Biscuits",
                category = "Snacks",
                essential = false,
                lowOrOut = true
            )
        ).rightOrFail()
        val boughtLinked = addShoppingEntry(
            tx,
            1,
            KitchenEntryInput(stockItemId = biscuits.id)
        ).rightOrFail()
        setShoppingEntryBought(tx, 1, boughtLinked.id, true).rightOrFail()
        val boughtManual = addShoppingEntry(
            tx,
            1,
            KitchenEntryInput(name = "Cake", category = "Bakery")
        ).rightOrFail()
        setShoppingEntryBought(tx, 1, boughtManual.id, true).rightOrFail()
        createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Milk",
                essential = true,
                lowOrOut = true
            )
        ).rightOrFail()
        val oldId = currentListId(tx)
        val before = getKitchenShoppingList(tx, oldId)!!.entries

        completeShoppingList(tx, 1, oldId).rightOrFail()

        val archived = getKitchenShoppingList(tx, oldId)!!
        assertFalse(archived.current)
        assertEquals(before, archived.entries)
    }

    @Test
    fun lowOutEssentialsReconcileToExactlyOneAutomaticEntry() = testTx { tx ->
        val milk = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Milk",
                category = "Dairy",
                essential = true,
                lowOrOut = true
            )
        ).rightOrFail()
        val milkEntry = currentEntry(tx, milk.nameKey)!!
        tx.update(
            queryOf(
                "DELETE FROM kitchen_shopping_entry WHERE id = ?",
                milkEntry.id
            )
        )
        val eggs = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Eggs",
                category = "Dairy",
                essential = true,
                lowOrOut = true
            )
        ).rightOrFail()
        addShoppingEntry(
            tx,
            1,
            KitchenEntryInput(name = "Bread")
        ).rightOrFail()
        val oldId = currentListId(tx)

        val view = completeShoppingList(tx, 1, oldId).rightOrFail()

        val reconciledMilk = view.list.entries.filter { it.nameKey == "milk" }
        assertEquals(1, reconciledMilk.size)
        assertEquals(ShoppingEntrySource.ESSENTIAL_AUTO, reconciledMilk.single().source)
        assertEquals(milk.id, reconciledMilk.single().stockItemId)
        assertTrue(reconciledMilk.single().essential)
        assertFalse(reconciledMilk.single().bought)
        val carriedEggs = view.list.entries.filter { it.nameKey == "eggs" }
        assertEquals(1, carriedEggs.size)
        assertEquals(ShoppingEntrySource.ESSENTIAL_AUTO, carriedEggs.single().source)
        assertEquals(eggs.id, carriedEggs.single().stockItemId)
        assertEquals(1, view.list.entries.count { it.nameKey == "bread" })
    }

    @Test
    fun nonEssentialLowOutItemsRemainSuggestionsOnly() = testTx { tx ->
        val biscuits = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Biscuits",
                category = "Snacks",
                essential = false,
                lowOrOut = true
            )
        ).rightOrFail()
        addShoppingEntry(
            tx,
            1,
            KitchenEntryInput(name = "Bread")
        ).rightOrFail()
        val oldId = currentListId(tx)

        val view = completeShoppingList(tx, 1, oldId).rightOrFail()

        assertEquals(listOf(biscuits.id), view.suggestions.map { it.id })
        assertTrue(view.list.entries.none { it.nameKey == "biscuits" })
        assertEquals(listOf("bread"), view.list.entries.map { it.nameKey })
    }

    @Test
    fun emptyCompletionReturnsConflict() = testTx { tx ->
        val current = getCurrentKitchenShoppingList(tx)!!

        val error = completeShoppingList(tx, 1, current.id).leftOrFail()

        assertTrue(error is KitchenError.Conflict)
        assertEquals(409, error.statusCode)
        assertEquals(current.id, getCurrentKitchenShoppingList(tx)!!.id)
        assertTrue(currentEntries(tx).isEmpty())
    }

    @Test
    fun staleAndArchivedCompletionConflictWithoutLosingCarriedEntries() =
        testTx { tx ->
            val bread = addShoppingEntry(
                tx,
                1,
                KitchenEntryInput(name = "Bread")
            ).rightOrFail()
            val cake = addShoppingEntry(
                tx,
                1,
                KitchenEntryInput(name = "Cake")
            ).rightOrFail()
            setShoppingEntryBought(tx, 1, cake.id, true).rightOrFail()
            val oldId = currentListId(tx)

            completeShoppingList(tx, 1, oldId).rightOrFail()

            val staleError = completeShoppingList(tx, 1, oldId).leftOrFail()
            assertTrue(staleError is KitchenError.Conflict)
            assertEquals(409, staleError.statusCode)
            assertEquals(listOf(bread.nameKey), currentEntries(tx).map { it.nameKey })

            val archivedId = insertArchivedList(tx, "Old")
            val archivedError = completeShoppingList(tx, 1, archivedId).leftOrFail()
            assertTrue(archivedError is KitchenError.Conflict)
            assertEquals(409, archivedError.statusCode)
        }

    @Test
    fun archivedEntryMutationsReturnConflictAfterCompletion() = testTx { tx ->
        val bread = addShoppingEntry(
            tx,
            1,
            KitchenEntryInput(name = "Bread")
        ).rightOrFail()
        val cake = addShoppingEntry(
            tx,
            1,
            KitchenEntryInput(name = "Cake")
        ).rightOrFail()
        setShoppingEntryBought(tx, 1, cake.id, true).rightOrFail()
        val oldId = currentListId(tx)
        completeShoppingList(tx, 1, oldId).rightOrFail()
        val archived = getKitchenShoppingList(tx, oldId)!!.entries

        archived.forEach { entry ->
            val boughtError = setShoppingEntryBought(
                tx,
                1,
                entry.id,
                !entry.bought
            ).leftOrFail()
            val removeError = removeShoppingEntry(tx, entry.id).leftOrFail()
            assertTrue(boughtError is KitchenError.Conflict)
            assertEquals(409, boughtError.statusCode)
            assertTrue(removeError is KitchenError.Conflict)
        }

        assertEquals(archived, getKitchenShoppingList(tx, oldId)!!.entries)
    }

    @Test
    fun deletedTickedStockIsNotRecreated() = testTx { tx ->
        val eggs = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Eggs",
                category = "Dairy",
                essential = false,
                lowOrOut = true
            )
        ).rightOrFail()
        val eggsEntry = addShoppingEntry(
            tx,
            1,
            KitchenEntryInput(stockItemId = eggs.id)
        ).rightOrFail()
        setShoppingEntryBought(tx, 1, eggsEntry.id, true).rightOrFail()
        val flour = addShoppingEntry(
            tx,
            1,
            KitchenEntryInput(name = "Flour")
        ).rightOrFail()
        setShoppingEntryBought(tx, 1, flour.id, true).rightOrFail()
        completeShoppingList(tx, 1, currentListId(tx)).rightOrFail()
        deleteStockItem(tx, eggs.id).rightOrFail()
        addShoppingEntry(
            tx,
            1,
            KitchenEntryInput(name = "Bread")
        ).rightOrFail()

        val view = completeShoppingList(tx, 1, currentListId(tx)).rightOrFail()

        assertNull(findKitchenStockItemByNameKey(tx, "eggs"))
        assertTrue(view.list.entries.none { it.nameKey == "eggs" })
        assertTrue(view.suggestions.none { it.nameKey == "eggs" })
        assertEquals(listOf("bread"), view.list.entries.map { it.nameKey })
        assertEquals(
            listOf("flour"),
            listKitchenStockItems(tx).map { it.nameKey }.sorted()
        )
    }

    @Test
    fun completeEndpointRequiresKitchenAccess() = testApplication {
        val client = startApp()

        assertEquals(
            HttpStatusCode.Unauthorized,
            client.completeList(1).status
        )

        client.login(COMPLETION_OTHER_EMAIL)

        assertEquals(
            HttpStatusCode.Forbidden,
            client.completeList(1).status
        )
    }

    @Test
    fun completeEndpointReturnsNewViewAndRejectsStaleCompletion() =
        testApplication {
            val client = startApp()
            client.login(COMPLETION_EMAIL)
            client.postEntry(mapOf("name" to "Bread"))
            val cake = client.postEntry(mapOf("name" to "Cake"))
                .json()["entry"] as Map<*, *>
            client.patchEntry(
                (cake["id"] as Number).toLong(),
                mapOf("bought" to true)
            )
            val currentList = client.get("$SHOPPING_LISTS_PATH/current")
                .json()["list"] as Map<*, *>
            val listId = (currentList["id"] as Number).toLong()

            val response = client.completeList(listId)

            assertEquals(HttpStatusCode.OK, response.status)
            val payload = response.json()
            assertEquals(true, payload["success"])
            val list = payload["list"] as Map<*, *>
            assertEquals(true, list["current"])
            assertEquals(
                listOf("Bread"),
                (list["entries"] as List<*>).map { (it as Map<*, *>)["name"] }
            )
            assertTrue((payload["suggestions"] as List<*>).isEmpty())

            val stale = client.completeList(listId)

            assertEquals(HttpStatusCode.Conflict, stale.status)
            assertEquals(false, stale.json()["success"])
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
                    mapOf(
                        "email" to email,
                        "password" to COMPLETION_PASSWORD
                    )
                )
            )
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
    ): HttpResponse = patch(
        "/api/kitchen/shopping-entries/$entryId"
    ) {
        contentType(ContentType.Application.Json)
        setBody(Gson().toJson(body))
    }

    private suspend fun HttpClient.completeList(listId: Long): HttpResponse =
        post("$SHOPPING_LISTS_PATH/$listId/complete")

    private suspend fun HttpResponse.json(): Map<*, *> =
        Gson().fromJson(bodyAsText(), Map::class.java)
}

private fun insertArchivedList(
    tx: TransactionalSession,
    name: String
): Long {
    val listId = tx.updateAndReturnGeneratedKey(
        queryOf(
            """
                INSERT INTO kitchen_shopping_list (current_slot, completed_at)
                VALUES (NULL, now())
            """.trimIndent()
        )
    )!!
    createKitchenShoppingEntry(
        dbSess = tx,
        actorId = 1,
        listId = listId,
        stockItemId = null,
        name = name,
        nameKey = normaliseKitchenName(name),
        category = "Other",
        essential = false,
        source = ShoppingEntrySource.MANUAL
    )
    return listId
}

private fun currentEntries(
    tx: TransactionalSession
): List<KitchenShoppingEntry> =
    getCurrentKitchenShoppingList(tx)!!.entries

private fun currentEntry(
    tx: TransactionalSession,
    nameKey: String
): KitchenShoppingEntry? =
    currentEntries(tx).singleOrNull { it.nameKey == nameKey }

private fun currentListId(tx: TransactionalSession): Long =
    getCurrentKitchenShoppingList(tx)!!.id

private fun <T> Either<KitchenError, T>.leftOrFail(): KitchenError =
    when (this) {
        is Either.Left -> value
        is Either.Right -> fail("Expected an error but got $value")
    }

private fun <T> Either<KitchenError, T>.rightOrFail(): T =
    when (this) {
        is Either.Left -> fail("Expected success but got ${value.message}")
        is Either.Right -> value
    }
