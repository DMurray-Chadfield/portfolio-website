package kotlinbook

import arrow.core.Either
import kotlinbook.db.datasource.createAndMigrateDataSource
import kotlinbook.db.findKitchenStockItemByNameKey
import kotlinbook.db.getCurrentKitchenShoppingList
import kotlinbook.db.getKitchenShoppingList
import kotlinbook.domain.KitchenShoppingEntry
import kotlinbook.domain.KitchenShoppingList
import kotlinbook.domain.ShoppingListView
import kotlinbook.domain.normaliseKitchenName
import kotlinbook.kitchen.KitchenEntryInput
import kotlinbook.kitchen.KitchenError
import kotlinbook.kitchen.KitchenStockInput
import kotlinbook.kitchen.addShoppingEntry
import kotlinbook.kitchen.completeShoppingList
import kotlinbook.kitchen.createStockItem
import kotlinbook.kitchen.removeShoppingEntry
import kotlinbook.kitchen.setShoppingEntryBought
import kotlinbook.util.testAppConfig
import kotliquery.Session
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

private const val MutationActorId = 1L
private const val RaceIterations = 25

class ShoppingMutationConcurrencyTest {
    private val dataSource = createAndMigrateDataSource(
        testAppConfig.copy(
            dbUrl = "jdbc:h2:mem:mutation-concurrency-" +
                UUID.randomUUID() +
                ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;" +
                "LOCK_TIMEOUT=30000;DB_CLOSE_DELAY=-1;"
        )
    )

    @Test
    fun addVsCompleteLandsTheEntryExactlyOnceOnTheCurrentList() {
        repeat(RaceIterations) { iteration ->
            val seed = seedSharedList(iteration)
            val eggsKey = normaliseKitchenName("Eggs $iteration")

            val outcomes = race(
                RaceAction(delayMs = jitterFor(iteration)) { tx ->
                    addShoppingEntry(
                        tx,
                        MutationActorId,
                        KitchenEntryInput(name = "Eggs $iteration")
                    )
                },
                RaceAction { tx ->
                    completeShoppingList(tx, MutationActorId, seed.listId)
                }
            )
            val added: KitchenShoppingEntry = outcomes[0].outcomeRight()
            val view: ShoppingListView = outcomes[1].outcomeRight()

            sessionOf(dataSource).use { dbSess ->
                val current = getCurrentKitchenShoppingList(dbSess)!!
                val archived = getKitchenShoppingList(dbSess, seed.listId)!!

                assertSingleCurrentList(dbSess, current, archived, seed.listId)
                assertEquals(view.list.id, current.id)

                assertEquals(
                    1,
                    current.entries.count { it.nameKey == eggsKey },
                    "added entry must be on the current list exactly once"
                )
                assertTrue(
                    archived.entries.count { it.nameKey == eggsKey } <= 1,
                    "added entry must not be duplicated on the archived list"
                )
                assertArchivedHistoryNotRewritten(archived, current)

                if (added.listId == seed.listId) {
                    assertEquals(
                        1,
                        archived.entries.count { it.nameKey == eggsKey },
                        "an entry read into the completed list must be archived"
                    )
                } else {
                    assertEquals(current.id, added.listId)
                    assertEquals(
                        0,
                        archived.entries.count { it.nameKey == eggsKey },
                        "an entry added after completion must not touch history"
                    )
                }

                assertEqualsCarriedOnce(current, normaliseKitchenName("Milk $iteration"))
                assertEqualsCarriedOnce(current, normaliseKitchenName("Bread $iteration"))
            }
        }
    }

    @Test
    fun essentialStockAutoAddVsCompleteLandsTheEntryExactlyOnce() {
        repeat(RaceIterations) { iteration ->
            val seed = seedSharedList(iteration)
            val butterKey = normaliseKitchenName("Butter $iteration")

            val outcomes = race(
                RaceAction(delayMs = jitterFor(iteration)) { tx ->
                    createStockItem(
                        tx,
                        MutationActorId,
                        KitchenStockInput(
                            name = "Butter $iteration",
                            category = "Dairy",
                            essential = true,
                            lowOrOut = true
                        )
                    )
                },
                RaceAction { tx ->
                    completeShoppingList(tx, MutationActorId, seed.listId)
                }
            )
            outcomes[0].outcomeRight<Any>()
            val view: ShoppingListView = outcomes[1].outcomeRight()

            sessionOf(dataSource).use { dbSess ->
                val current = getCurrentKitchenShoppingList(dbSess)!!
                val archived = getKitchenShoppingList(dbSess, seed.listId)!!

                assertSingleCurrentList(dbSess, current, archived, seed.listId)
                assertEquals(view.list.id, current.id)

                val butterEntries = current.entries.filter { it.nameKey == butterKey }
                assertEquals(
                    1,
                    butterEntries.size,
                    "essential auto entry must be on the current list exactly once"
                )
                assertTrue(butterEntries.single().essential)
                assertEquals("ESSENTIAL_AUTO", butterEntries.single().source.name)
                assertTrue(
                    archived.entries.count { it.nameKey == butterKey } <= 1,
                    "essential auto entry must not be duplicated on history"
                )
                assertArchivedHistoryNotRewritten(archived, current)

                val stock = findKitchenStockItemByNameKey(dbSess, butterKey)
                assertTrue(stock != null && stock.lowOrOut)

                assertEqualsCarriedOnce(current, normaliseKitchenName("Milk $iteration"))
                assertEqualsCarriedOnce(current, normaliseKitchenName("Bread $iteration"))
            }
        }
    }

    @Test
    fun toggleVsCompleteNeverRewritesHistory() {
        repeat(RaceIterations) { iteration ->
            val seed = seedSharedList(iteration)
            val milkKey = normaliseKitchenName("Milk $iteration")

            val outcomes = race(
                RaceAction(delayMs = jitterFor(iteration)) { tx ->
                    setShoppingEntryBought(
                        tx,
                        MutationActorId,
                        seed.essentialEntryId,
                        true
                    )
                },
                RaceAction { tx ->
                    completeShoppingList(tx, MutationActorId, seed.listId)
                }
            )
            val toggle = outcomes[0]
            val view: ShoppingListView = outcomes[1].outcomeRight()

            sessionOf(dataSource).use { dbSess ->
                val current = getCurrentKitchenShoppingList(dbSess)!!
                val archived = getKitchenShoppingList(dbSess, seed.listId)!!

                assertSingleCurrentList(dbSess, current, archived, seed.listId)
                assertEquals(view.list.id, current.id)
                assertArchivedHistoryNotRewritten(archived, current)

                val stock = findKitchenStockItemByNameKey(dbSess, milkKey)!!
                if (toggle is Either.Left<*>) {
                    val error = toggle.value as KitchenError
                    assertEquals(409, error.statusCode)
                    assertTrue(error is KitchenError.Conflict)
                    val archivedMilk = archived.entries.single { it.nameKey == milkKey }
                    assertFalse(archivedMilk.bought)
                    val currentMilk = current.entries.single { it.nameKey == milkKey }
                    assertFalse(currentMilk.bought)
                    assertTrue(stock.lowOrOut)
                } else {
                    val toggled: KitchenShoppingEntry = toggle.outcomeRight()
                    assertTrue(toggled.bought)
                    val archivedMilk = archived.entries.single { it.nameKey == milkKey }
                    assertTrue(archivedMilk.bought)
                    assertEquals(
                        0,
                        current.entries.count { it.nameKey == milkKey },
                        "a bought entry must not be carried over"
                    )
                    assertFalse(stock.lowOrOut)
                }

                assertEqualsCarriedOnce(current, normaliseKitchenName("Bread $iteration"))
            }
        }
    }

    @Test
    fun removeVsCompleteNeverRewritesHistory() {
        repeat(RaceIterations) { iteration ->
            val seed = seedSharedList(iteration)
            val breadKey = normaliseKitchenName("Bread $iteration")

            val outcomes = race(
                RaceAction(delayMs = jitterFor(iteration)) { tx ->
                    removeShoppingEntry(tx, seed.manualEntryId)
                },
                RaceAction { tx ->
                    completeShoppingList(tx, MutationActorId, seed.listId)
                }
            )
            val removal = outcomes[0]
            outcomes[1].outcomeRight<Any>()

            sessionOf(dataSource).use { dbSess ->
                val current = getCurrentKitchenShoppingList(dbSess)!!
                val archived = getKitchenShoppingList(dbSess, seed.listId)!!

                assertSingleCurrentList(dbSess, current, archived, seed.listId)
                assertArchivedHistoryNotRewritten(archived, current)

                if (removal is Either.Left<*>) {
                    val error = removal.value as KitchenError
                    assertEquals(409, error.statusCode)
                    assertTrue(error is KitchenError.Conflict)
                    val archivedBread = archived.entries.single { it.nameKey == breadKey }
                    assertFalse(archivedBread.bought)
                    assertEqualsCarriedOnce(current, breadKey)
                } else {
                    removal.outcomeRight<Any>()
                    assertEquals(
                        0,
                        current.entries.count { it.nameKey == breadKey },
                        "a removed entry must not reappear on the current list"
                    )
                    assertEquals(
                        0,
                        archived.entries.count { it.nameKey == breadKey },
                        "a removed entry must not linger on the archived list"
                    )
                }

                assertEqualsCarriedOnce(current, normaliseKitchenName("Milk $iteration"))
            }
        }
    }

    private fun seedSharedList(iteration: Int): Seed =
        sessionOf(dataSource, returnGeneratedKey = true).use { dbSess ->
            dbSess.transaction { tx ->
                createStockItem(
                    tx,
                    MutationActorId,
                    KitchenStockInput(
                        name = "Milk $iteration",
                        category = "Dairy",
                        essential = true,
                        lowOrOut = true
                    )
                ).rightOrFail()
                val manual: KitchenShoppingEntry = addShoppingEntry(
                    tx,
                    MutationActorId,
                    KitchenEntryInput(name = "Bread $iteration", category = "Bakery")
                ).rightOrFail()
                val list = getCurrentKitchenShoppingList(tx)!!
                Seed(
                    listId = list.id,
                    essentialEntryId = list.entries
                        .single { it.nameKey == normaliseKitchenName("Milk $iteration") }
                        .id,
                    manualEntryId = manual.id
                )
            }
        }

    private fun race(vararg actions: RaceAction): List<Any> {
        val barrier = CyclicBarrier(actions.size)
        val outcomes = ConcurrentHashMap<Int, Any>()
        val threads = actions.mapIndexed { index, action ->
            thread {
                outcomes[index] = try {
                    sessionOf(dataSource, returnGeneratedKey = true).use { dbSess ->
                        dbSess.transaction { tx ->
                            raiseLockTimeout(tx)
                            barrier.await(10, TimeUnit.SECONDS)
                            if (action.delayMs > 0) {
                                Thread.sleep(action.delayMs)
                            }
                            action.body(tx)
                        }
                    }
                } catch (t: Throwable) {
                    t
                }
            }
        }

        threads.forEach { it.join(TimeUnit.SECONDS.toMillis(60)) }
        val stuck = threads.filter { it.isAlive }
        if (stuck.isNotEmpty()) {
            val samples = (1..3).joinToString("\n---- sample ----\n") { sample ->
                if (sample > 1) {
                    Thread.sleep(2000)
                }
                stuck.joinToString("\n") { thread ->
                    "${thread.name} state=${thread.state}\n" +
                        thread.stackTrace.joinToString("\n") { "    at $it" }
                }
            }
            fail("concurrent threads did not finish:\n$samples")
        }

        val results = actions.indices.map { outcomes[it]!! }
        results.filterIsInstance<Throwable>().forEach {
            throw AssertionError("mutation failed unexpectedly", it)
        }
        return results
    }

    private fun assertSingleCurrentList(
        dbSess: Session,
        current: KitchenShoppingList,
        archived: KitchenShoppingList,
        seedListId: Long
    ) {
        assertNotEquals(seedListId, current.id)
        assertFalse(archived.current)
        val currentLists = dbSess.single(
            queryOf(
                "SELECT COUNT(*) AS cnt FROM kitchen_shopping_list" +
                    " WHERE current_slot = 1"
            )
        ) { it.int("cnt") }!!
        assertEquals(1, currentLists)
    }

    private fun assertArchivedHistoryNotRewritten(
        archived: KitchenShoppingList,
        current: KitchenShoppingList
    ) {
        if (archived.entries.isEmpty() || current.entries.isEmpty()) {
            return
        }
        val maxArchivedId = archived.entries.maxOf { it.id }
        val minCurrentId = current.entries.minOf { it.id }
        assertTrue(
            maxArchivedId < minCurrentId,
            "an entry was written to the archived list after completion " +
                "(archived max id $maxArchivedId, current min id $minCurrentId)"
        )
    }

    private fun assertEqualsCarriedOnce(
        current: KitchenShoppingList,
        nameKey: String
    ) {
        assertEquals(
            1,
            current.entries.count { it.nameKey == nameKey },
            "unticked entry '$nameKey' must carry over exactly once"
        )
    }

    private fun raiseLockTimeout(tx: TransactionalSession) {
        tx.connection.underlying.createStatement().use {
            it.execute("SET LOCK_TIMEOUT 30000")
        }
    }

    private fun jitterFor(iteration: Int): Long = (iteration % 7).toLong()

    private data class Seed(
        val listId: Long,
        val essentialEntryId: Long,
        val manualEntryId: Long
    )

    private data class RaceAction(
        val delayMs: Long = 0,
        val body: (TransactionalSession) -> Any
    )
}

private fun <T> Either<KitchenError, T>.rightOrFail(): T =
    when (this) {
        is Either.Left -> fail("Expected success but got ${value.message}")
        is Either.Right -> value
    }

@Suppress("UNCHECKED_CAST")
private fun <T> Any.outcomeRight(): T =
    when (this) {
        is Either.Right<*> -> value as T
        is Either.Left<*> -> fail(
            "Expected success but got ${(value as KitchenError).message}"
        )
        else -> fail("Unexpected outcome: $this")
    }
