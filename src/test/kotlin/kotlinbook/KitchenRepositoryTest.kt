package kotlinbook

import kotlinbook.db.createKitchenShoppingEntry
import kotlinbook.db.createKitchenStockItem
import kotlinbook.db.deleteKitchenStockItem
import kotlinbook.db.getCurrentKitchenShoppingList
import kotlinbook.db.getKitchenShoppingEntry
import kotlinbook.db.getKitchenShoppingList
import kotlinbook.db.getKitchenStockItem
import kotlinbook.db.listCompletedKitchenShoppingLists
import kotlinbook.db.mapFromRow
import kotlinbook.domain.ShoppingEntrySource
import kotlinbook.domain.normaliseKitchenName
import kotlinbook.util.testTx
import kotliquery.Session
import kotliquery.queryOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KitchenRepositoryTest {
    @Test
    fun migrationSeedsExactlyOneCurrentList() = testTx { dbSess ->
        val current = getCurrentKitchenShoppingList(dbSess)

        assertNotNull(current)
        assertTrue(current.current)
        assertTrue(current.entries.isEmpty())
        assertEquals(1L, countCurrentLists(dbSess))
    }

    @Test
    fun stockRoundTripPreservesAllFields() = testTx { dbSess ->
        val created = createKitchenStockItem(
            dbSess = dbSess,
            actorId = null,
            name = "Whole Milk",
            nameKey = normaliseKitchenName("  Whole   Milk "),
            category = "Dairy",
            essential = true,
            lowOrOut = false
        )

        val loaded = getKitchenStockItem(dbSess, created.id)

        assertNotNull(loaded)
        assertEquals(created.id, loaded.id)
        assertEquals("Whole Milk", loaded.name)
        assertEquals("whole milk", loaded.nameKey)
        assertEquals("Dairy", loaded.category)
        assertTrue(loaded.essential)
        assertFalse(loaded.lowOrOut)
    }

    @Test
    fun duplicateStockNameKeyIsRejected() = testTx { dbSess ->
        createKitchenStockItem(
            dbSess = dbSess,
            actorId = null,
            name = "Bread",
            nameKey = "bread",
            category = "Bakery",
            essential = false,
            lowOrOut = false
        )

        assertFails {
            createKitchenStockItem(
                dbSess = dbSess,
                actorId = null,
                name = "Bread Wholemeal",
                nameKey = "bread",
                category = "Bakery",
                essential = false,
                lowOrOut = false
            )
        }
    }

    @Test
    fun twoArchivedListsPermittedButSecondCurrentListRejected() = testTx { dbSess ->
        val first = insertArchivedList(dbSess)
        val second = insertArchivedList(dbSess)

        assertEquals(
            listOf(second, first),
            listCompletedKitchenShoppingLists(dbSess).map { it.id }
        )

        assertFails {
            dbSess.update(
                queryOf("INSERT INTO kitchen_shopping_list (current_slot) VALUES (1)")
            )
        }
    }

    @Test
    fun entryUniquenessIsListAndNameKey() = testTx { dbSess ->
        val current = getCurrentKitchenShoppingList(dbSess)!!
        val archivedId = insertArchivedList(dbSess)

        val archivedEntry = createKitchenShoppingEntry(
            dbSess = dbSess,
            actorId = null,
            listId = archivedId,
            stockItemId = null,
            name = "Bread",
            nameKey = "bread",
            category = "Bakery",
            essential = false,
            source = ShoppingEntrySource.MANUAL
        )
        val currentEntry = createKitchenShoppingEntry(
            dbSess = dbSess,
            actorId = null,
            listId = current.id,
            stockItemId = null,
            name = "Bread",
            nameKey = "bread",
            category = "Bakery",
            essential = false,
            source = ShoppingEntrySource.MANUAL
        )

        assertNotNull(getKitchenShoppingEntry(dbSess, archivedEntry.id))
        assertNotNull(getKitchenShoppingEntry(dbSess, currentEntry.id))

        assertFails {
            createKitchenShoppingEntry(
                dbSess = dbSess,
                actorId = null,
                listId = current.id,
                stockItemId = null,
                name = "Bread",
                nameKey = "bread",
                category = "Other",
                essential = false,
                source = ShoppingEntrySource.MANUAL
            )
        }
    }

    @Test
    fun deletingStockNullsArchivedEntryLinksButRetainsEntryNames() = testTx { dbSess ->
        val stock = createKitchenStockItem(
            dbSess = dbSess,
            actorId = null,
            name = "Olive Oil",
            nameKey = "olive oil",
            category = "Pantry",
            essential = false,
            lowOrOut = false
        )
        val archivedId = insertArchivedList(dbSess)
        val entry = createKitchenShoppingEntry(
            dbSess = dbSess,
            actorId = null,
            listId = archivedId,
            stockItemId = stock.id,
            name = stock.name,
            nameKey = stock.nameKey,
            category = stock.category,
            essential = stock.essential,
            source = ShoppingEntrySource.MANUAL
        )

        assertTrue(deleteKitchenStockItem(dbSess, stock.id))
        assertNull(getKitchenStockItem(dbSess, stock.id))

        val archivedEntry = getKitchenShoppingEntry(dbSess, entry.id)
        assertNotNull(archivedEntry)
        assertNull(archivedEntry.stockItemId)
        assertEquals("Olive Oil", archivedEntry.name)
        assertEquals("olive oil", archivedEntry.nameKey)
        assertFalse(archivedEntry.bought)
    }

    @Test
    fun deletingStockRemovesLinkedAndMatchingCurrentEntries() = testTx { dbSess ->
        val current = getCurrentKitchenShoppingList(dbSess)!!
        val linkedStock = createKitchenStockItem(
            dbSess = dbSess,
            actorId = null,
            name = "Whole Milk",
            nameKey = "whole milk",
            category = "Dairy",
            essential = true,
            lowOrOut = true
        )
        val linkedEntry = createKitchenShoppingEntry(
            dbSess = dbSess,
            actorId = null,
            listId = current.id,
            stockItemId = linkedStock.id,
            name = linkedStock.name,
            nameKey = linkedStock.nameKey,
            category = linkedStock.category,
            essential = linkedStock.essential,
            source = ShoppingEntrySource.ESSENTIAL_AUTO
        )
        val nameOnlyStock = createKitchenStockItem(
            dbSess = dbSess,
            actorId = null,
            name = "Bread",
            nameKey = "bread",
            category = "Bakery",
            essential = false,
            lowOrOut = false
        )
        val nameOnlyEntry = createKitchenShoppingEntry(
            dbSess = dbSess,
            actorId = null,
            listId = current.id,
            stockItemId = null,
            name = nameOnlyStock.name,
            nameKey = nameOnlyStock.nameKey,
            category = nameOnlyStock.category,
            essential = nameOnlyStock.essential,
            source = ShoppingEntrySource.MANUAL
        )

        assertTrue(deleteKitchenStockItem(dbSess, linkedStock.id))
        assertTrue(deleteKitchenStockItem(dbSess, nameOnlyStock.id))

        assertNull(getKitchenShoppingEntry(dbSess, linkedEntry.id))
        assertNull(getKitchenShoppingEntry(dbSess, nameOnlyEntry.id))
    }

    @Test
    fun shoppingListsExposeCreationAndCompletionTimestamps() = testTx { dbSess ->
        val current = getCurrentKitchenShoppingList(dbSess)!!
        assertNotNull(current.createdAt)
        assertNull(current.completedAt)

        val archivedId = dbSess.updateAndReturnGeneratedKey(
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

        val archived = getKitchenShoppingList(dbSess, archivedId)

        assertNotNull(archived)
        assertNotNull(archived.createdAt)
        assertNotNull(archived.completedAt)
        assertTrue(
            !archived.completedAt!!.isBefore(archived.createdAt)
        )

        val history = listCompletedKitchenShoppingLists(dbSess)

        assertEquals(listOf(archivedId), history.map { it.id })
        assertTrue(history.all { it.createdAt != null })
        assertTrue(history.all { it.completedAt != null })
    }

    @Test
    fun normaliseKitchenNameTrimsCasesAndCollapsesWhitespace() {
        assertEquals("whole milk", normaliseKitchenName("  Whole   Milk "))
        assertEquals("olive oil", normaliseKitchenName("olive\toil"))
    }

    @Test
    fun normaliseKitchenNameFoldsUnicodeComposition() {
        assertEquals(
            normaliseKitchenName("Caf\u00e9"),
            normaliseKitchenName("Cafe\u0301")
        )
        assertEquals(
            normaliseKitchenName("Cr\u00e8me Br\u00fbl\u00e9e"),
            normaliseKitchenName("Cre\u0300me Bru\u0302le\u0301e")
        )
    }
}

private fun countCurrentLists(dbSess: Session): Long =
    (
        dbSess.single(
            queryOf(
                "SELECT count(*) AS list_count FROM kitchen_shopping_list WHERE current_slot = 1"
            ),
            ::mapFromRow
        )!!["list_count"] as Number
    ).toLong()

private fun insertArchivedList(dbSess: Session): Long =
    dbSess.updateAndReturnGeneratedKey(
        queryOf(
            "INSERT INTO kitchen_shopping_list (current_slot, completed_at) VALUES (NULL, now())"
        )
    )!!
