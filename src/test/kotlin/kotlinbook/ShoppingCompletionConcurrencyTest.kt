package kotlinbook

import arrow.core.Either
import kotlinbook.db.datasource.createAndMigrateDataSource
import kotlinbook.db.getCurrentKitchenShoppingList
import kotlinbook.db.getKitchenShoppingList
import kotlinbook.db.listKitchenStockItems
import kotlinbook.db.listKitchenSuggestions
import kotlinbook.domain.ShoppingListView
import kotlinbook.kitchen.KitchenEntryInput
import kotlinbook.kitchen.KitchenError
import kotlinbook.kitchen.KitchenStockInput
import kotlinbook.kitchen.addShoppingEntry
import kotlinbook.kitchen.completeShoppingList
import kotlinbook.kitchen.createStockItem
import kotlinbook.kitchen.setShoppingEntryBought
import kotlinbook.util.testAppConfig
import kotliquery.TransactionalSession
import kotliquery.queryOf
import kotliquery.sessionOf
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.test.fail

private const val ActorId = 1L

class ShoppingCompletionConcurrencyTest {
    private val dataSource = createAndMigrateDataSource(
        testAppConfig.copy(
            dbUrl = "jdbc:h2:mem:completion-concurrency-" +
                UUID.randomUUID() +
                ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;" +
                "LOCK_TIMEOUT=30000;DB_CLOSE_DELAY=-1;"
        )
    )

    @Test
    fun twoThreadsCompletingSameListYieldOneSuccessAndOneConflict() {
        val listId = setUpSharedList()

        val barrier = CyclicBarrier(2)
        val outcomes = ConcurrentHashMap<Int, Any>()
        val threads = (0..1).map { index ->
            thread {
                outcomes[index] = try {
                    sessionOf(dataSource, returnGeneratedKey = true).use { dbSess ->
                        dbSess.transaction { tx ->
                            raiseLockTimeout(tx)
                            barrier.await(10, TimeUnit.SECONDS)
                            completeShoppingList(tx, ActorId, listId)
                        }
                    }
                } catch (t: Throwable) {
                    t
                }
            }
        }

        threads.forEach { it.join(TimeUnit.SECONDS.toMillis(60)) }
        threads.forEach {
            assertFalse(it.isAlive, "completion thread did not finish")
        }

        val thrown = (0..1).map { outcomes[it]!! }.filterIsInstance<Throwable>()
        thrown.forEach {
            throw AssertionError("completion failed unexpectedly", it)
        }
        val results = (0..1)
            .map { outcomes[it]!! }
            .filterIsInstance<Either<KitchenError, ShoppingListView>>()
        assertEquals(2, results.size)

        val rights = results.filter { it is Either.Right }
        val lefts = results.filter { it is Either.Left }
        assertEquals(1, rights.size, "expected exactly one successful completion")
        assertEquals(1, lefts.size, "expected exactly one conflicting completion")
        val error = lefts.single().leftOrFail()
        assertTrue(error is KitchenError.Conflict)
        assertEquals(409, error.statusCode)
        val view = rights.single().rightOrFail()

        sessionOf(dataSource).use { dbSess ->
            val current = getCurrentKitchenShoppingList(dbSess)!!
            assertNotEquals(listId, current.id)
            assertEquals(view.list.id, current.id)
            assertEquals(
                listOf("bread", "milk"),
                current.entries.map { it.nameKey }.sorted()
            )
            assertTrue(current.entries.none { it.bought })
            assertTrue(current.entries.none { it.nameKey == "cake" })

            val archived = getKitchenShoppingList(dbSess, listId)!!
            assertFalse(archived.current)
            assertEquals(
                listOf("bread", "cake", "milk"),
                archived.entries.map { it.nameKey }.sorted()
            )
            assertTrue(archived.entries.single { it.nameKey == "cake" }.bought)
            assertFalse(archived.entries.single { it.nameKey == "bread" }.bought)
            assertFalse(archived.entries.single { it.nameKey == "milk" }.bought)

            val stock = listKitchenStockItems(dbSess)
            assertEquals(
                listOf("biscuits", "cake", "milk"),
                stock.map { it.nameKey }.sorted()
            )
            assertFalse(stock.single { it.nameKey == "cake" }.lowOrOut)
            assertTrue(stock.single { it.nameKey == "milk" }.lowOrOut)
            assertFalse(stock.single { it.nameKey == "cake" }.essential)
            assertTrue(stock.single { it.nameKey == "biscuits" }.lowOrOut)

            assertEquals(
                listOf("biscuits"),
                listKitchenSuggestions(dbSess).map { it.nameKey }
            )

            val currentLists = dbSess.single(
                queryOf(
                    "SELECT COUNT(*) AS cnt FROM kitchen_shopping_list" +
                        " WHERE current_slot = 1"
                )
            ) { it.int("cnt") }!!
            assertEquals(1, currentLists)
        }
    }

    private fun setUpSharedList(): Long =
        sessionOf(dataSource, returnGeneratedKey = true).use { dbSess ->
            dbSess.transaction { tx ->
                createStockItem(
                    tx,
                    ActorId,
                    KitchenStockInput(
                        name = "Milk",
                        category = "Dairy",
                        essential = true,
                        lowOrOut = true
                    )
                ).rightOrFail()
                addShoppingEntry(
                    tx,
                    ActorId,
                    KitchenEntryInput(name = "Bread", category = "Bakery")
                ).rightOrFail()
                val cake = addShoppingEntry(
                    tx,
                    ActorId,
                    KitchenEntryInput(name = "Cake")
                ).rightOrFail()
                setShoppingEntryBought(tx, ActorId, cake.id, true).rightOrFail()
                createStockItem(
                    tx,
                    ActorId,
                    KitchenStockInput(
                        name = "Biscuits",
                        category = "Snacks",
                        essential = false,
                        lowOrOut = true
                    )
                ).rightOrFail()
                getCurrentKitchenShoppingList(tx)!!.id
            }
        }

    private fun raiseLockTimeout(tx: TransactionalSession) {
        tx.connection.underlying.createStatement().use {
            it.execute("SET LOCK_TIMEOUT 30000")
        }
    }
}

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
