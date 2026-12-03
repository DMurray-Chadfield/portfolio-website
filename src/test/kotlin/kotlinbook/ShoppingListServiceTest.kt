package kotlinbook

import arrow.core.Either
import kotlinbook.db.createKitchenShoppingEntry
import kotlinbook.db.getCurrentKitchenShoppingList
import kotlinbook.db.getKitchenShoppingEntry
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
import kotlinbook.kitchen.createStockItem
import kotlinbook.kitchen.currentShoppingListView
import kotlinbook.kitchen.getShoppingList
import kotlinbook.kitchen.removeShoppingEntry
import kotlinbook.kitchen.setShoppingEntryBought
import kotlinbook.kitchen.shoppingListHistory
import kotlinbook.util.testTx
import kotliquery.TransactionalSession
import kotliquery.queryOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

class ShoppingListServiceTest {
    @Test
    fun manualAdditionCreatesNoStockAndDefaultsCategory() = testTx { tx ->
        val entry = addShoppingEntry(
            tx,
            1,
            KitchenEntryInput(
                name = "  Birthday   Cake ",
                category = "   "
            )
        ).rightOrFail()

        assertEquals("Birthday Cake", entry.name)
        assertEquals("birthday cake", entry.nameKey)
        assertEquals("Other", entry.category)
        assertNull(entry.stockItemId)
        assertFalse(entry.essential)
        assertFalse(entry.bought)
        assertEquals(ShoppingEntrySource.MANUAL, entry.source)
        assertTrue(listKitchenStockItems(tx).isEmpty())
        assertEquals(listOf(entry.id), currentEntries(tx).map { it.id })
    }

    @Test
    fun matchingStockOverridesTypedCategoryAndEssential() = testTx { tx ->
        val stock = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Olive Oil",
                category = "Pantry",
                essential = true,
                lowOrOut = false
            )
        ).rightOrFail()

        val entry = addShoppingEntry(
            tx,
            1,
            KitchenEntryInput(
                name = " olive   oil ",
                category = "Misc"
            )
        ).rightOrFail()

        assertEquals(stock.id, entry.stockItemId)
        assertEquals("Olive Oil", entry.name)
        assertEquals("olive oil", entry.nameKey)
        assertEquals("Pantry", entry.category)
        assertTrue(entry.essential)
        assertEquals(ShoppingEntrySource.MANUAL, entry.source)
        assertEquals(listOf(entry.id), currentEntries(tx).map { it.id })
    }

    @Test
    fun duplicateAddReturnsExistingEntryWithoutChangingBoughtState() =
        testTx { tx ->
            val first = addShoppingEntry(
                tx,
                1,
                KitchenEntryInput(name = "Bread", category = "Bakery")
            ).rightOrFail()
            setShoppingEntryBought(tx, 1, first.id, true).rightOrFail()

            val duplicate = addShoppingEntry(
                tx,
                1,
                KitchenEntryInput(name = "  bread ", category = "Other")
            ).rightOrFail()

            assertEquals(first.id, duplicate.id)
            assertTrue(duplicate.bought)
            assertEquals("Bakery", duplicate.category)
            assertEquals(1, currentEntries(tx).size)
        }

    @Test
    fun suggestionsAreLowOrOutNonEssentialsAbsentFromCurrentList() =
        testTx { tx ->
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
            createStockItem(
                tx,
                1,
                KitchenStockInput(
                    name = "Milk",
                    essential = true,
                    lowOrOut = true
                )
            ).rightOrFail()
            createStockItem(
                tx,
                1,
                KitchenStockInput(
                    name = "Rice",
                    essential = false,
                    lowOrOut = false
                )
            ).rightOrFail()

            assertEquals(
                listOf(biscuits.nameKey),
                currentShoppingListView(tx, 1).suggestions.map { it.nameKey }
            )

            addShoppingEntry(
                tx,
                1,
                KitchenEntryInput(name = "Biscuits")
            ).rightOrFail()

            assertTrue(currentShoppingListView(tx, 1).suggestions.isEmpty())
        }

    @Test
    fun acceptingSuggestionLinksEntryAndRemovingRestoresSuggestion() =
        testTx { tx ->
            val stock = createStockItem(
                tx,
                1,
                KitchenStockInput(
                    name = "Biscuits",
                    category = "Snacks",
                    essential = false,
                    lowOrOut = true
                )
            ).rightOrFail()
            assertEquals(
                listOf(stock.id),
                currentShoppingListView(tx, 1).suggestions.map { it.id }
            )

            val entry = addShoppingEntry(
                tx,
                1,
                KitchenEntryInput(stockItemId = stock.id)
            ).rightOrFail()

            assertEquals(stock.id, entry.stockItemId)
            assertEquals("Biscuits", entry.name)
            assertEquals("Snacks", entry.category)
            assertFalse(entry.essential)
            assertEquals(ShoppingEntrySource.MANUAL, entry.source)
            assertTrue(currentShoppingListView(tx, 1).suggestions.isEmpty())

            removeShoppingEntry(tx, entry.id).rightOrFail()

            assertNull(getKitchenShoppingEntry(tx, entry.id))
            assertEquals(
                listOf(stock.id),
                currentShoppingListView(tx, 1).suggestions.map { it.id }
            )
        }

    @Test
    fun essentialRemovalIsForbiddenEvenWhenTicked() = testTx { tx ->
        val stock = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Milk",
                essential = true,
                lowOrOut = true
            )
        ).rightOrFail()
        val entry = currentEntry(tx, stock.nameKey)!!
        setShoppingEntryBought(tx, 1, entry.id, true).rightOrFail()

        val error = removeShoppingEntry(tx, entry.id).leftOrFail()

        assertTrue(error is KitchenError.Forbidden)
        assertTrue(getKitchenShoppingEntry(tx, entry.id)!!.bought)
        assertTrue(getKitchenStockItem(tx, stock.id)!!.lowOrOut)
    }

    @Test
    fun nonEssentialTickedRemovalSucceeds() = testTx { tx ->
        val entry = addShoppingEntry(
            tx,
            1,
            KitchenEntryInput(name = "Bread")
        ).rightOrFail()
        setShoppingEntryBought(tx, 1, entry.id, true).rightOrFail()

        removeShoppingEntry(tx, entry.id).rightOrFail()

        assertNull(getKitchenShoppingEntry(tx, entry.id))
        assertTrue(currentEntries(tx).isEmpty())
    }

    @Test
    fun boughtStatePersistsWithoutChangingStock() = testTx { tx ->
        val stock = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Biscuits",
                essential = false,
                lowOrOut = true
            )
        ).rightOrFail()
        val entry = addShoppingEntry(
            tx,
            1,
            KitchenEntryInput(stockItemId = stock.id)
        ).rightOrFail()

        val bought = setShoppingEntryBought(
            tx,
            1,
            entry.id,
            true
        ).rightOrFail()

        assertTrue(bought.bought)
        val unchanged = getKitchenStockItem(tx, stock.id)!!
        assertTrue(unchanged.lowOrOut)
        assertFalse(unchanged.essential)

        val unbought = setShoppingEntryBought(
            tx,
            1,
            entry.id,
            false
        ).rightOrFail()

        assertFalse(unbought.bought)
        assertTrue(getKitchenStockItem(tx, stock.id)!!.lowOrOut)
    }

    @Test
    fun historyReturnsCompletedListsNewestFirstAndExcludesCurrent() =
        testTx { tx ->
            val first = insertArchivedList(tx, "First")
            val second = insertArchivedList(tx, "Second")
            val current = getCurrentKitchenShoppingList(tx)!!

            val history = shoppingListHistory(tx)

            assertEquals(listOf(second, first), history.map { it.id })
            assertTrue(history.none { it.id == current.id })
            assertEquals("Second", history.first().entries.single().name)
            assertEquals("First", history.last().entries.single().name)
        }

    @Test
    fun archivedEntryMutationsReturnConflict() = testTx { tx ->
        val listId = insertArchivedList(tx, "Bread")
        val entry = getKitchenShoppingList(tx, listId)!!.entries.single()

        val boughtError = setShoppingEntryBought(
            tx,
            1,
            entry.id,
            true
        ).leftOrFail()
        val removeError = removeShoppingEntry(tx, entry.id).leftOrFail()

        assertTrue(boughtError is KitchenError.Conflict)
        assertTrue(removeError is KitchenError.Conflict)
        assertFalse(getKitchenShoppingEntry(tx, entry.id)!!.bought)
    }

    @Test
    fun addRejectsUnicodeLineSeparatorsInNameAndCategory() = testTx { tx ->
        listOf("\u2028", "\u2029", "\u0085").forEach { separator ->
            val nameError = addShoppingEntry(
                tx,
                1,
                KitchenEntryInput(name = "Milk${separator}Shelf")
            ).leftOrFail()

            assertTrue(nameError is KitchenError.Validation)

            val categoryError = addShoppingEntry(
                tx,
                1,
                KitchenEntryInput(
                    name = "Milk",
                    category = "Dairy${separator}Aisle"
                )
            ).leftOrFail()

            assertTrue(categoryError is KitchenError.Validation)
        }
    }

    @Test
    fun addRequiresExactlyOneOfNameOrStockItem() = testTx { tx ->
        val stock = createStockItem(
            tx,
            1,
            KitchenStockInput(name = "Milk")
        ).rightOrFail()

        listOf(
            KitchenEntryInput(),
            KitchenEntryInput(name = "Bread", stockItemId = stock.id),
            KitchenEntryInput(name = "   "),
            KitchenEntryInput(name = "a".repeat(121))
        ).forEach { input ->
            val error = addShoppingEntry(tx, 1, input).leftOrFail()

            assertTrue(error is KitchenError.Validation)
        }

        val missing = addShoppingEntry(
            tx,
            1,
            KitchenEntryInput(stockItemId = 999_999)
        ).leftOrFail()

        assertTrue(missing is KitchenError.NotFound)
        assertTrue(currentEntries(tx).isEmpty())
    }

    @Test
    fun boughtAndRemovalReturnNotFoundForMissingEntries() = testTx { tx ->
        val boughtError = setShoppingEntryBought(
            tx,
            1,
            999_999,
            true
        ).leftOrFail()
        val removeError = removeShoppingEntry(tx, 999_999).leftOrFail()

        assertTrue(boughtError is KitchenError.NotFound)
        assertTrue(removeError is KitchenError.NotFound)
    }

    @Test
    fun getShoppingListReturnsCurrentAndRejectsMissingLists() = testTx { tx ->
        val current = getCurrentKitchenShoppingList(tx)!!

        assertEquals(
            current.id,
            getShoppingList(tx, current.id).rightOrFail().id
        )
        assertTrue(
            getShoppingList(tx, 999_999).leftOrFail()
                is KitchenError.NotFound
        )
    }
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
