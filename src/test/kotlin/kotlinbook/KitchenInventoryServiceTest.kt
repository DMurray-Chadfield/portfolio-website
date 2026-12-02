package kotlinbook

import arrow.core.Either
import kotlinbook.db.createKitchenShoppingEntry
import kotlinbook.db.findKitchenShoppingEntryByNameKey
import kotlinbook.db.getCurrentKitchenShoppingList
import kotlinbook.db.getKitchenShoppingEntry
import kotlinbook.db.getKitchenStockItem
import kotlinbook.db.updateKitchenShoppingEntryBought
import kotlinbook.domain.KitchenShoppingEntry
import kotlinbook.domain.ShoppingEntrySource
import kotlinbook.kitchen.KitchenError
import kotlinbook.kitchen.KitchenStockInput
import kotlinbook.kitchen.createStockItem
import kotlinbook.kitchen.deleteStockItem
import kotlinbook.kitchen.updateStockItem
import kotlinbook.util.testTx
import kotliquery.TransactionalSession
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

class KitchenInventoryServiceTest {
    @Test
    fun rejectsBlankMultilineAndOverlongNames() = testTx { tx ->
        listOf(
            "",
            "   ",
            "Milk\nBread",
            "Milk\rBread",
            "a".repeat(121)
        ).forEach { name ->
            val error = createStockItem(
                tx,
                1,
                KitchenStockInput(name = name)
            ).leftOrFail()

            assertTrue(error is KitchenError.Validation)
        }
    }

    @Test
    fun rejectsOverlongAndMultilineCategories() = testTx { tx ->
        listOf(
            "a".repeat(81),
            "Dairy\nAisle"
        ).forEach { category ->
            val error = createStockItem(
                tx,
                1,
                KitchenStockInput(name = "Milk", category = category)
            ).leftOrFail()

            assertTrue(error is KitchenError.Validation)
        }
    }

    @Test
    fun rejectsUnicodeLineSeparatorsInNamesAndCategories() = testTx { tx ->
        listOf("\u2028", "\u2029", "\u0085").forEach { separator ->
            val nameError = createStockItem(
                tx,
                1,
                KitchenStockInput(name = "Milk${separator}Shelf")
            ).leftOrFail()

            assertTrue(nameError is KitchenError.Validation)

            val categoryError = createStockItem(
                tx,
                1,
                KitchenStockInput(
                    name = "Milk",
                    category = "Dairy${separator}Aisle"
                )
            ).leftOrFail()

            assertTrue(categoryError is KitchenError.Validation)
        }
    }

    @Test
    fun composedAndDecomposedNameVariantsConflictOnStock() = testTx { tx ->
        createStockItem(tx, 1, KitchenStockInput(name = "Caf\u00e9")).rightOrFail()

        val error = createStockItem(
            tx,
            1,
            KitchenStockInput(name = "Cafe\u0301")
        ).leftOrFail()

        assertTrue(error is KitchenError.Conflict)
    }

    @Test
    fun acceptsNamesAndCategoriesAtTheirLimits() = testTx { tx ->
        val name = "a".repeat(120)
        val category = "b".repeat(80)

        val item = createStockItem(
            tx,
            1,
            KitchenStockInput(name = name, category = category)
        ).rightOrFail()

        assertEquals(name, item.name)
        assertEquals(category, item.category)
    }

    @Test
    fun normalisesNameCategoryAndDefaultsBooleans() = testTx { tx ->
        val item = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "  Whole   Milk ",
                category = "   "
            )
        ).rightOrFail()

        assertEquals("Whole Milk", item.name)
        assertEquals("whole milk", item.nameKey)
        assertEquals("Other", item.category)
        assertFalse(item.essential)
        assertFalse(item.lowOrOut)
    }

    @Test
    fun rejectsDuplicateStockNamesCaseInsensitively() = testTx { tx ->
        createStockItem(
            tx,
            1,
            KitchenStockInput(name = "Bread")
        ).rightOrFail()

        val error = createStockItem(
            tx,
            1,
            KitchenStockInput(name = "  bread ")
        ).leftOrFail()

        assertTrue(error is KitchenError.Conflict)
        assertTrue(currentEntries(tx).isEmpty())
    }

    @Test
    fun rejectsRenamingStockToAnotherStockName() = testTx { tx ->
        val first = createStockItem(
            tx,
            1,
            KitchenStockInput(name = "Milk")
        ).rightOrFail()
        createStockItem(
            tx,
            1,
            KitchenStockInput(name = "Bread")
        ).rightOrFail()

        val error = updateStockItem(
            tx,
            1,
            first.id,
            KitchenStockInput(name = " bread ")
        ).leftOrFail()

        assertTrue(error is KitchenError.Conflict)
        assertEquals(
            "Milk",
            getKitchenStockItem(tx, first.id)!!.name
        )
    }

    @Test
    fun essentialLowOrOutCreatesOneAutomaticCurrentEntry() = testTx { tx ->
        val item = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Milk",
                category = "Dairy",
                essential = true,
                lowOrOut = true
            )
        ).rightOrFail()

        val entries = currentEntries(tx)
            .filter { it.nameKey == item.nameKey }

        assertEquals(1, entries.size)
        val entry = entries.single()
        assertEquals(item.id, entry.stockItemId)
        assertEquals("Milk", entry.name)
        assertEquals("Dairy", entry.category)
        assertTrue(entry.essential)
        assertFalse(entry.bought)
        assertEquals(ShoppingEntrySource.ESSENTIAL_AUTO, entry.source)
    }

    @Test
    fun essentialLowOrOutAdoptsExistingManualEntryWithTheSameName() =
        testTx { tx ->
            val listId = getCurrentKitchenShoppingList(tx)!!.id
            val manual = createKitchenShoppingEntry(
                dbSess = tx,
                actorId = 1,
                listId = listId,
                stockItemId = null,
                name = "Milk",
                nameKey = "milk",
                category = "Other",
                essential = false,
                source = ShoppingEntrySource.MANUAL
            )

            val item = createStockItem(
                tx,
                1,
                KitchenStockInput(
                    name = "Milk",
                    category = "Dairy",
                    essential = true,
                    lowOrOut = true
                )
            ).rightOrFail()

            val entry = currentEntry(tx, "milk")!!
            assertEquals(manual.id, entry.id)
            assertEquals(item.id, entry.stockItemId)
            assertEquals("Dairy", entry.category)
            assertTrue(entry.essential)
            assertEquals(ShoppingEntrySource.ESSENTIAL_AUTO, entry.source)
        }

    @Test
    fun nonEssentialLowOrOutCreatesNoCurrentEntry() = testTx { tx ->
        val item = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Biscuits",
                essential = false,
                lowOrOut = true
            )
        ).rightOrFail()

        assertNull(
            findKitchenShoppingEntryByNameKey(
                tx,
                getCurrentKitchenShoppingList(tx)!!.id,
                item.nameKey
            )
        )
    }

    @Test
    fun essentialInStockCreatesNoCurrentEntry() = testTx { tx ->
        val item = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Milk",
                essential = true,
                lowOrOut = false
            )
        ).rightOrFail()

        assertNull(
            findKitchenShoppingEntryByNameKey(
                tx,
                getCurrentKitchenShoppingList(tx)!!.id,
                item.nameKey
            )
        )
    }

    @Test
    fun promotingLowOrOutItemToEssentialAutoAddsEntry() = testTx { tx ->
        val item = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Rice",
                category = "Pantry",
                essential = false,
                lowOrOut = true
            )
        ).rightOrFail()
        assertNull(currentEntry(tx, item.nameKey))

        updateStockItem(
            tx,
            1,
            item.id,
            KitchenStockInput(essential = true)
        ).rightOrFail()

        val entry = currentEntry(tx, item.nameKey)!!
        assertEquals(item.id, entry.stockItemId)
        assertTrue(entry.essential)
        assertEquals(ShoppingEntrySource.ESSENTIAL_AUTO, entry.source)
    }

    @Test
    fun demotingEssentialLowOrOutRetainsRemovableManualEntry() = testTx { tx ->
        val item = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Coffee",
                category = "Pantry",
                essential = true,
                lowOrOut = true
            )
        ).rightOrFail()
        val original = currentEntry(tx, item.nameKey)!!
        updateKitchenShoppingEntryBought(tx, 1, original.id, true)

        updateStockItem(
            tx,
            1,
            item.id,
            KitchenStockInput(essential = false)
        ).rightOrFail()

        val entry = currentEntry(tx, item.nameKey)
        assertNotNull(entry)
        assertEquals(original.id, entry.id)
        assertEquals(item.id, entry.stockItemId)
        assertFalse(entry.essential)
        assertTrue(entry.bought)
        assertEquals(ShoppingEntrySource.MANUAL, entry.source)
    }

    @Test
    fun editingStockMirrorsNameCategoryAndEssentialOntoCurrentEntry() =
        testTx { tx ->
            val item = createStockItem(
                tx,
                1,
                KitchenStockInput(
                    name = "Milk",
                    category = "Dairy",
                    essential = true,
                    lowOrOut = true
                )
            ).rightOrFail()
            val original = currentEntry(tx, item.nameKey)!!
            updateKitchenShoppingEntryBought(tx, 1, original.id, true)

            updateStockItem(
                tx,
                1,
                item.id,
                KitchenStockInput(
                    name = "Whole Milk",
                    category = "Chilled"
                )
            ).rightOrFail()

            val entry = currentEntry(tx, "whole milk")
            assertNotNull(entry)
            assertEquals(original.id, entry.id)
            assertEquals(item.id, entry.stockItemId)
            assertEquals("Whole Milk", entry.name)
            assertEquals("Chilled", entry.category)
            assertTrue(entry.essential)
            assertTrue(entry.bought)
            assertNull(currentEntry(tx, "milk"))
        }

    @Test
    fun renameCollisionWithAnotherCurrentEntryReturnsConflict() =
        testTx { tx ->
            val item = createStockItem(
                tx,
                1,
                KitchenStockInput(
                    name = "Milk",
                    essential = true,
                    lowOrOut = true
                )
            ).rightOrFail()
            val listId = getCurrentKitchenShoppingList(tx)!!.id
            val manual = createKitchenShoppingEntry(
                dbSess = tx,
                actorId = 1,
                listId = listId,
                stockItemId = null,
                name = "Bread",
                nameKey = "bread",
                category = "Bakery",
                essential = false,
                source = ShoppingEntrySource.MANUAL
            )

            val error = updateStockItem(
                tx,
                1,
                item.id,
                KitchenStockInput(name = "Bread")
            ).leftOrFail()

            assertTrue(error is KitchenError.Conflict)
            assertEquals("Milk", getKitchenStockItem(tx, item.id)!!.name)
            assertNotNull(getKitchenShoppingEntry(tx, manual.id))
            assertEquals("Milk", currentEntry(tx, "milk")!!.name)
        }

    @Test
    fun renameCollisionWithAnotherStocksEntryReturnsConflict() = testTx { tx ->
        val first = createStockItem(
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
                name = "Bread",
                essential = true,
                lowOrOut = true
            )
        ).rightOrFail()

        val error = updateStockItem(
            tx,
            1,
            first.id,
            KitchenStockInput(name = "Bread")
        ).leftOrFail()

        assertTrue(error is KitchenError.Conflict)
        assertEquals("Milk", getKitchenStockItem(tx, first.id)!!.name)
    }

    @Test
    fun markingLowOrOutInStockRemovesEvenTickedCurrentEntry() = testTx { tx ->
        val item = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Eggs",
                essential = true,
                lowOrOut = true
            )
        ).rightOrFail()
        val entry = currentEntry(tx, item.nameKey)!!
        updateKitchenShoppingEntryBought(tx, 1, entry.id, true)

        updateStockItem(
            tx,
            1,
            item.id,
            KitchenStockInput(lowOrOut = false)
        ).rightOrFail()

        assertNull(getKitchenShoppingEntry(tx, entry.id))
        assertNull(currentEntry(tx, item.nameKey))
        assertNotNull(getKitchenStockItem(tx, item.id))
    }

    @Test
    fun editingInStockStockLeavesSameNameCurrentEntryUntouched() = testTx { tx ->
        val item = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Milk",
                category = "Dairy",
                essential = false,
                lowOrOut = false
            )
        ).rightOrFail()
        val listId = getCurrentKitchenShoppingList(tx)!!.id
        val manual = createKitchenShoppingEntry(
            dbSess = tx,
            actorId = 1,
            listId = listId,
            stockItemId = null,
            name = "Milk",
            nameKey = "milk",
            category = "Other",
            essential = false,
            source = ShoppingEntrySource.MANUAL
        )

        updateStockItem(
            tx,
            1,
            item.id,
            KitchenStockInput(category = "Chilled")
        ).rightOrFail()

        val entry = getKitchenShoppingEntry(tx, manual.id)
        assertNotNull(entry)
        assertEquals("Other", entry.category)
        assertFalse(entry.essential)
        assertNull(entry.stockItemId)
        assertEquals("Chilled", getKitchenStockItem(tx, item.id)!!.category)
    }

    @Test
    fun lowOrOutToInStockRemovesSameNameCurrentEntry() = testTx { tx ->
        val item = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Biscuits",
                category = "Snacks",
                essential = false,
                lowOrOut = true
            )
        ).rightOrFail()
        val listId = getCurrentKitchenShoppingList(tx)!!.id
        val manual = createKitchenShoppingEntry(
            dbSess = tx,
            actorId = 1,
            listId = listId,
            stockItemId = null,
            name = "Biscuits",
            nameKey = "biscuits",
            category = "Snacks",
            essential = false,
            source = ShoppingEntrySource.MANUAL
        )

        updateStockItem(
            tx,
            1,
            item.id,
            KitchenStockInput(lowOrOut = false)
        ).rightOrFail()

        assertNull(getKitchenShoppingEntry(tx, manual.id))
        assertNull(currentEntry(tx, "biscuits"))
    }

    @Test
    fun deletingStockRemovesEveryCurrentEntryIncludingTickedEssentials() =
        testTx { tx ->
            val essential = createStockItem(
                tx,
                1,
                KitchenStockInput(
                    name = "Eggs",
                    essential = true,
                    lowOrOut = true
                )
            ).rightOrFail()
            val essentialEntry = currentEntry(tx, essential.nameKey)!!
            updateKitchenShoppingEntryBought(tx, 1, essentialEntry.id, true)

            val linked = createStockItem(
                tx,
                1,
                KitchenStockInput(
                    name = "Olive Oil",
                    essential = false,
                    lowOrOut = true
                )
            ).rightOrFail()
            val listId = getCurrentKitchenShoppingList(tx)!!.id
            val linkedEntry = createKitchenShoppingEntry(
                dbSess = tx,
                actorId = 1,
                listId = listId,
                stockItemId = linked.id,
                name = linked.name,
                nameKey = linked.nameKey,
                category = linked.category,
                essential = linked.essential,
                source = ShoppingEntrySource.MANUAL
            )
            updateKitchenShoppingEntryBought(tx, 1, linkedEntry.id, true)

            deleteStockItem(tx, essential.id).rightOrFail()
            deleteStockItem(tx, linked.id).rightOrFail()

            assertNull(getKitchenStockItem(tx, essential.id))
            assertNull(getKitchenStockItem(tx, linked.id))
            assertNull(getKitchenShoppingEntry(tx, essentialEntry.id))
            assertNull(getKitchenShoppingEntry(tx, linkedEntry.id))
        }

    @Test
    fun updateAndDeleteReturnNotFoundForMissingStock() = testTx { tx ->
        val updateError = updateStockItem(
            tx,
            1,
            999_999,
            KitchenStockInput(name = "Milk")
        ).leftOrFail()
        val deleteError = deleteStockItem(tx, 999_999).leftOrFail()

        assertTrue(updateError is KitchenError.NotFound)
        assertTrue(deleteError is KitchenError.NotFound)
    }

    @Test
    fun partialUpdateRetainsUnspecifiedFields() = testTx { tx ->
        val item = createStockItem(
            tx,
            1,
            KitchenStockInput(
                name = "Milk",
                category = "Dairy",
                essential = false,
                lowOrOut = false
            )
        ).rightOrFail()

        val updated = updateStockItem(
            tx,
            1,
            item.id,
            KitchenStockInput(lowOrOut = true)
        ).rightOrFail()

        assertEquals("Milk", updated.name)
        assertEquals("Dairy", updated.category)
        assertFalse(updated.essential)
        assertTrue(updated.lowOrOut)
        assertNull(currentEntry(tx, item.nameKey))
    }
}

private fun currentEntries(tx: TransactionalSession): List<KitchenShoppingEntry> =
    getCurrentKitchenShoppingList(tx)!!.entries

private fun currentEntry(
    tx: TransactionalSession,
    nameKey: String
): KitchenShoppingEntry? =
    getCurrentKitchenShoppingList(tx)!!
        .entries
        .singleOrNull { it.nameKey == nameKey }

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
