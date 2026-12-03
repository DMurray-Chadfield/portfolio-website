package kotlinbook.db

import kotlinbook.domain.KitchenShoppingEntry
import kotlinbook.domain.KitchenShoppingList
import kotlinbook.domain.KitchenStockItem
import kotlinbook.domain.ShoppingEntrySource
import kotliquery.Session
import kotliquery.queryOf

private const val NoId = -1L

fun listKitchenStockItems(dbSess: Session): List<KitchenStockItem> =
    dbSess
        .list(
            queryOf("SELECT * FROM kitchen_stock_item ORDER BY category, name_key"),
            ::mapFromRow
        )
        .map(KitchenStockItem::fromRow)

fun getKitchenStockItem(dbSess: Session, id: Long): KitchenStockItem? =
    dbSess
        .single(
            queryOf("SELECT * FROM kitchen_stock_item WHERE id = ?", id),
            ::mapFromRow
        )
        ?.let(KitchenStockItem::fromRow)

fun findKitchenStockItemByNameKey(
    dbSess: Session,
    nameKey: String
): KitchenStockItem? =
    dbSess
        .single(
            queryOf(
                "SELECT * FROM kitchen_stock_item WHERE name_key = ?",
                nameKey
            ),
            ::mapFromRow
        )
        ?.let(KitchenStockItem::fromRow)

fun listKitchenSuggestions(dbSess: Session): List<KitchenStockItem> =
    dbSess
        .list(
            queryOf(
                """
                    SELECT s.*
                    FROM kitchen_stock_item s
                    WHERE s.low_or_out = TRUE
                      AND s.essential = FALSE
                      AND NOT EXISTS (
                        SELECT 1
                        FROM kitchen_shopping_entry e
                        JOIN kitchen_shopping_list l ON l.id = e.list_id
                        WHERE l.current_slot = 1
                          AND (e.stock_item_id = s.id OR e.name_key = s.name_key)
                      )
                    ORDER BY s.category, s.name_key
                """.trimIndent()
            ),
            ::mapFromRow
        )
        .map(KitchenStockItem::fromRow)

fun createKitchenStockItem(
    dbSess: Session,
    actorId: Long?,
    name: String,
    nameKey: String,
    category: String,
    essential: Boolean,
    lowOrOut: Boolean
): KitchenStockItem {
    val id = dbSess.updateAndReturnGeneratedKey(
        queryOf(
            """
                INSERT INTO kitchen_stock_item (
                  created_by,
                  updated_by,
                  name,
                  name_key,
                  category,
                  essential,
                  low_or_out
                )
                VALUES (
                  NULLIF(:actorId, -1),
                  NULLIF(:actorId, -1),
                  :name,
                  :nameKey,
                  :category,
                  :essential,
                  :lowOrOut
                )
            """.trimIndent(),
            mapOf(
                "actorId" to (actorId ?: NoId),
                "name" to name,
                "nameKey" to nameKey,
                "category" to category,
                "essential" to essential,
                "lowOrOut" to lowOrOut
            )
        )
    )!!

    return getKitchenStockItem(dbSess, id)!!
}

fun updateKitchenStockItem(
    dbSess: Session,
    actorId: Long?,
    id: Long,
    name: String,
    nameKey: String,
    category: String,
    essential: Boolean,
    lowOrOut: Boolean
): KitchenStockItem? {
    val updated = dbSess.update(
        queryOf(
            """
                UPDATE kitchen_stock_item
                SET updated_by = NULLIF(:actorId, -1),
                    updated_at = now(),
                    name = :name,
                    name_key = :nameKey,
                    category = :category,
                    essential = :essential,
                    low_or_out = :lowOrOut
                WHERE id = :id
            """.trimIndent(),
            mapOf(
                "actorId" to (actorId ?: NoId),
                "id" to id,
                "name" to name,
                "nameKey" to nameKey,
                "category" to category,
                "essential" to essential,
                "lowOrOut" to lowOrOut
            )
        )
    )

    return if (updated == 0) null else getKitchenStockItem(dbSess, id)
}

fun deleteKitchenStockItem(dbSess: Session, id: Long): Boolean {
    val stockItem = getKitchenStockItem(dbSess, id) ?: return false

    dbSess.update(
        queryOf(
            """
                DELETE FROM kitchen_shopping_entry
                WHERE list_id IN (
                    SELECT id
                    FROM kitchen_shopping_list
                    WHERE current_slot = 1
                )
                  AND (stock_item_id = :stockItemId OR name_key = :nameKey)
            """.trimIndent(),
            mapOf(
                "stockItemId" to id,
                "nameKey" to stockItem.nameKey
            )
        )
    )

    return dbSess.update(
        queryOf("DELETE FROM kitchen_stock_item WHERE id = ?", id)
    ) > 0
}

fun listKitchenShoppingEntries(
    dbSess: Session,
    listId: Long
): List<KitchenShoppingEntry> =
    dbSess
        .list(
            queryOf(
                """
                    SELECT *
                    FROM kitchen_shopping_entry
                    WHERE list_id = ?
                    ORDER BY essential DESC, category, name_key
                """.trimIndent(),
                listId
            ),
            ::mapFromRow
        )
        .map(KitchenShoppingEntry::fromRow)

fun getKitchenShoppingEntry(
    dbSess: Session,
    id: Long
): KitchenShoppingEntry? =
    dbSess
        .single(
            queryOf("SELECT * FROM kitchen_shopping_entry WHERE id = ?", id),
            ::mapFromRow
        )
        ?.let(KitchenShoppingEntry::fromRow)

fun findKitchenShoppingEntryByNameKey(
    dbSess: Session,
    listId: Long,
    nameKey: String
): KitchenShoppingEntry? =
    dbSess
        .single(
            queryOf(
                """
                    SELECT *
                    FROM kitchen_shopping_entry
                    WHERE list_id = ? AND name_key = ?
                """.trimIndent(),
                listId,
                nameKey
            ),
            ::mapFromRow
        )
        ?.let(KitchenShoppingEntry::fromRow)

fun getKitchenShoppingList(
    dbSess: Session,
    listId: Long
): KitchenShoppingList? =
    dbSess
        .single(
            queryOf("SELECT * FROM kitchen_shopping_list WHERE id = ?", listId),
            ::mapFromRow
        )
        ?.let { withKitchenEntries(dbSess, it) }

fun getCurrentKitchenShoppingList(dbSess: Session): KitchenShoppingList? =
    dbSess
        .single(
            queryOf(
                "SELECT * FROM kitchen_shopping_list WHERE current_slot = 1"
            ),
            ::mapFromRow
        )
        ?.let { withKitchenEntries(dbSess, it) }

fun lockKitchenShoppingList(
    dbSess: Session,
    listId: Long
): KitchenShoppingList? =
    dbSess
        .single(
            queryOf(
                "SELECT * FROM kitchen_shopping_list WHERE id = ? FOR UPDATE",
                listId
            ),
            ::mapFromRow
        )
        ?.let { withKitchenEntries(dbSess, it) }

fun lockCurrentKitchenShoppingList(dbSess: Session): KitchenShoppingList? =
    dbSess
        .single(
            queryOf(
                "SELECT * FROM kitchen_shopping_list" +
                    " WHERE current_slot = 1 FOR UPDATE"
            ),
            ::mapFromRow
        )
        ?.let { withKitchenEntries(dbSess, it) }

fun listCompletedKitchenShoppingLists(
    dbSess: Session
): List<KitchenShoppingList> =
    dbSess
        .list(
            queryOf(
                """
                    SELECT *
                    FROM kitchen_shopping_list
                    WHERE current_slot IS NULL
                    ORDER BY completed_at DESC, id DESC
                """.trimIndent()
            ),
            ::mapFromRow
        )
        .map { withKitchenEntries(dbSess, it) }

fun createCurrentKitchenShoppingList(
    dbSess: Session,
    actorId: Long?
): KitchenShoppingList {
    val id = dbSess.updateAndReturnGeneratedKey(
        queryOf(
            """
                INSERT INTO kitchen_shopping_list (
                  created_by,
                  updated_by,
                  current_slot
                )
                VALUES (
                  NULLIF(:actorId, -1),
                  NULLIF(:actorId, -1),
                  1
                )
            """.trimIndent(),
            mapOf("actorId" to (actorId ?: NoId))
        )
    )!!

    return KitchenShoppingList(
        id = id,
        current = true,
        entries = emptyList()
    )
}

fun archiveKitchenShoppingList(
    dbSess: Session,
    actorId: Long?,
    listId: Long
): Boolean =
    dbSess.update(
        queryOf(
            """
                UPDATE kitchen_shopping_list
                SET current_slot = NULL,
                    completed_at = now(),
                    updated_by = NULLIF(:actorId, -1),
                    updated_at = now()
                WHERE id = :id AND current_slot = 1
            """.trimIndent(),
            mapOf(
                "actorId" to (actorId ?: NoId),
                "id" to listId
            )
        )
    ) > 0

fun createKitchenShoppingEntry(
    dbSess: Session,
    actorId: Long?,
    listId: Long,
    stockItemId: Long?,
    name: String,
    nameKey: String,
    category: String,
    essential: Boolean,
    source: ShoppingEntrySource,
    bought: Boolean = false
): KitchenShoppingEntry {
    val id = dbSess.updateAndReturnGeneratedKey(
        queryOf(
            """
                INSERT INTO kitchen_shopping_entry (
                  list_id,
                  stock_item_id,
                  created_by,
                  updated_by,
                  name,
                  name_key,
                  category,
                  essential,
                  source,
                  bought
                )
                VALUES (
                  :listId,
                  NULLIF(:stockItemId, -1),
                  NULLIF(:actorId, -1),
                  NULLIF(:actorId, -1),
                  :name,
                  :nameKey,
                  :category,
                  :essential,
                  :source,
                  :bought
                )
            """.trimIndent(),
            mapOf(
                "listId" to listId,
                "stockItemId" to (stockItemId ?: NoId),
                "actorId" to (actorId ?: NoId),
                "name" to name,
                "nameKey" to nameKey,
                "category" to category,
                "essential" to essential,
                "source" to source.name,
                "bought" to bought
            )
        )
    )!!

    return getKitchenShoppingEntry(dbSess, id)!!
}

fun updateKitchenShoppingEntryBought(
    dbSess: Session,
    actorId: Long?,
    id: Long,
    bought: Boolean
): KitchenShoppingEntry? {
    val updated = dbSess.update(
        queryOf(
            """
                UPDATE kitchen_shopping_entry
                SET bought = :bought,
                    updated_by = NULLIF(:actorId, -1),
                    updated_at = now()
                WHERE id = :id
            """.trimIndent(),
            mapOf(
                "actorId" to (actorId ?: NoId),
                "id" to id,
                "bought" to bought
            )
        )
    )

    return if (updated == 0) null else getKitchenShoppingEntry(dbSess, id)
}

fun updateKitchenShoppingEntryDetails(
    dbSess: Session,
    actorId: Long?,
    id: Long,
    name: String,
    nameKey: String,
    category: String,
    essential: Boolean
): KitchenShoppingEntry? {
    val updated = dbSess.update(
        queryOf(
            """
                UPDATE kitchen_shopping_entry
                SET name = :name,
                    name_key = :nameKey,
                    category = :category,
                    essential = :essential,
                    updated_by = NULLIF(:actorId, -1),
                    updated_at = now()
                WHERE id = :id
            """.trimIndent(),
            mapOf(
                "actorId" to (actorId ?: NoId),
                "id" to id,
                "name" to name,
                "nameKey" to nameKey,
                "category" to category,
                "essential" to essential
            )
        )
    )

    return if (updated == 0) null else getKitchenShoppingEntry(dbSess, id)
}

fun linkKitchenShoppingEntryToStock(
    dbSess: Session,
    actorId: Long?,
    id: Long,
    stockItemId: Long
): KitchenShoppingEntry? {
    val updated = dbSess.update(
        queryOf(
            """
                UPDATE kitchen_shopping_entry
                SET stock_item_id = :stockItemId,
                    updated_by = NULLIF(:actorId, -1),
                    updated_at = now()
                WHERE id = :id
            """.trimIndent(),
            mapOf(
                "actorId" to (actorId ?: NoId),
                "id" to id,
                "stockItemId" to stockItemId
            )
        )
    )

    return if (updated == 0) null else getKitchenShoppingEntry(dbSess, id)
}

fun updateKitchenShoppingEntrySource(
    dbSess: Session,
    actorId: Long?,
    id: Long,
    source: ShoppingEntrySource
): KitchenShoppingEntry? {
    val updated = dbSess.update(
        queryOf(
            """
                UPDATE kitchen_shopping_entry
                SET source = :source,
                    updated_by = NULLIF(:actorId, -1),
                    updated_at = now()
                WHERE id = :id
            """.trimIndent(),
            mapOf(
                "actorId" to (actorId ?: NoId),
                "id" to id,
                "source" to source.name
            )
        )
    )

    return if (updated == 0) null else getKitchenShoppingEntry(dbSess, id)
}

fun deleteKitchenShoppingEntry(dbSess: Session, id: Long): Boolean =
    dbSess.update(
        queryOf("DELETE FROM kitchen_shopping_entry WHERE id = ?", id)
    ) > 0

private fun withKitchenEntries(
    dbSess: Session,
    row: Map<String, Any?>
): KitchenShoppingList =
    KitchenShoppingList.fromRow(
        row,
        listKitchenShoppingEntries(dbSess, row["id"] as Long)
    )
