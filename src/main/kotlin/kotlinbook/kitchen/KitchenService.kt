package kotlinbook.kitchen

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import kotlinbook.db.archiveKitchenShoppingList
import kotlinbook.db.createCurrentKitchenShoppingList
import kotlinbook.db.createKitchenShoppingEntry
import kotlinbook.db.createKitchenStockItem
import kotlinbook.db.deleteKitchenShoppingEntry
import kotlinbook.db.deleteKitchenStockItem
import kotlinbook.db.findKitchenShoppingEntryByNameKey
import kotlinbook.db.findKitchenStockItemByNameKey
import kotlinbook.db.getCurrentKitchenShoppingList
import kotlinbook.db.getKitchenShoppingEntry
import kotlinbook.db.getKitchenShoppingList
import kotlinbook.db.getKitchenStockItem
import kotlinbook.db.linkKitchenShoppingEntryToStock
import kotlinbook.db.listCompletedKitchenShoppingLists
import kotlinbook.db.listKitchenStockItems
import kotlinbook.db.listKitchenSuggestions
import kotlinbook.db.lockCurrentKitchenShoppingList
import kotlinbook.db.lockKitchenShoppingList
import kotlinbook.db.updateKitchenShoppingEntryBought
import kotlinbook.db.updateKitchenShoppingEntryDetails
import kotlinbook.db.updateKitchenShoppingEntrySource
import kotlinbook.db.updateKitchenStockItem
import kotlinbook.domain.KitchenShoppingEntry
import kotlinbook.domain.KitchenShoppingList
import kotlinbook.domain.KitchenStockItem
import kotlinbook.domain.ShoppingEntrySource
import kotlinbook.domain.ShoppingListView
import kotlinbook.domain.normaliseKitchenName
import kotliquery.Session
import kotliquery.TransactionalSession

private const val MaxNameLength = 120
private const val MaxCategoryLength = 80
private const val DefaultCategory = "Other"
private val Whitespace = Regex("""\s+""")
private val LineSeparators = setOf('\n', '\r', '\u2028', '\u2029', '\u0085')

data class KitchenStockInput(
    val name: String? = null,
    val category: String? = null,
    val essential: Boolean? = null,
    val lowOrOut: Boolean? = null
)

data class KitchenEntryInput(
    val name: String? = null,
    val category: String? = null,
    val stockItemId: Long? = null
)

sealed class KitchenError(
    val statusCode: Int,
    open val message: String
) {
    data class Validation(
        override val message: String
    ) : KitchenError(422, message)

    data class NotFound(
        override val message: String
    ) : KitchenError(404, message)

    data class Conflict(
        override val message: String
    ) : KitchenError(409, message)

    data class Forbidden(
        override val message: String
    ) : KitchenError(403, message)
}

fun createStockItem(
    tx: TransactionalSession,
    actorId: Long,
    input: KitchenStockInput
): Either<KitchenError, KitchenStockItem> {
    val name = validateName(input.name).fold(
        { return it.left() },
        { it }
    )
    val category = validateCategory(input.category).fold(
        { return it.left() },
        { it }
    )
    val nameKey = normaliseKitchenName(name)

    return withCurrentShoppingList(tx) { current ->
        if (findKitchenStockItemByNameKey(tx, nameKey) != null) {
            return@withCurrentShoppingList KitchenError.Conflict(
                "A stock item named '$name' already exists"
            ).left()
        }

        val item = createKitchenStockItem(
            dbSess = tx,
            actorId = actorId,
            name = name,
            nameKey = nameKey,
            category = category,
            essential = input.essential ?: false,
            lowOrOut = input.lowOrOut ?: false
        )

        ensureEssentialEntry(tx, actorId, item, current)

        item.right()
    }
}

fun updateStockItem(
    tx: TransactionalSession,
    actorId: Long,
    stockItemId: Long,
    input: KitchenStockInput
): Either<KitchenError, KitchenStockItem> {
    val existing = getKitchenStockItem(tx, stockItemId)
        ?: return KitchenError.NotFound("Stock item not found").left()

    val name = if (input.name == null) {
        existing.name
    } else {
        validateName(input.name).fold(
            { return it.left() },
            { it }
        )
    }
    val category = if (input.category == null) {
        existing.category
    } else {
        validateCategory(input.category).fold(
            { return it.left() },
            { it }
        )
    }
    val essential = input.essential ?: existing.essential
    val lowOrOut = input.lowOrOut ?: existing.lowOrOut
    val nameKey = normaliseKitchenName(name)

    return withCurrentShoppingList(tx) { current ->
        val entries = current?.entries.orEmpty()

        if (nameKey != existing.nameKey) {
            if (findKitchenStockItemByNameKey(tx, nameKey) != null) {
                return@withCurrentShoppingList KitchenError.Conflict(
                    "A stock item named '$name' already exists"
                ).left()
            }

            val collidingEntry = entries.firstOrNull {
                it.nameKey == nameKey && it.stockItemId != existing.id
            }
            if (collidingEntry != null) {
                return@withCurrentShoppingList KitchenError.Conflict(
                    "The current shopping list already contains '$name'"
                ).left()
            }
        }

        val updated = updateKitchenStockItem(
            dbSess = tx,
            actorId = actorId,
            id = stockItemId,
            name = name,
            nameKey = nameKey,
            category = category,
            essential = essential,
            lowOrOut = lowOrOut
        ) ?: return@withCurrentShoppingList KitchenError.NotFound(
            "Stock item not found"
        ).left()

        val wentInStock = existing.lowOrOut && !updated.lowOrOut

        if (wentInStock) {
            entries
                .filter {
                    it.stockItemId == updated.id ||
                            it.nameKey == existing.nameKey ||
                            it.nameKey == updated.nameKey
                }
                .forEach { deleteKitchenShoppingEntry(tx, it.id) }
        } else {
            entries
                .filter { it.stockItemId == updated.id }
                .forEach { syncEntry(tx, actorId, it, updated) }

            ensureEssentialEntry(tx, actorId, updated, current)
        }

        updated.right()
    }
}

fun deleteStockItem(
    tx: TransactionalSession,
    stockItemId: Long
): Either<KitchenError, Unit> {
    if (getKitchenStockItem(tx, stockItemId) == null) {
        return KitchenError.NotFound("Stock item not found").left()
    }

    return withCurrentShoppingList(tx) {
        if (!deleteKitchenStockItem(tx, stockItemId)) {
            KitchenError.NotFound("Stock item not found").left()
        } else {
            Unit.right()
        }
    }
}

fun addShoppingEntry(
    tx: TransactionalSession,
    actorId: Long,
    input: KitchenEntryInput
): Either<KitchenError, KitchenShoppingEntry> {
    if ((input.name == null) == (input.stockItemId == null)) {
        return KitchenError.Validation(
            "Provide either a name or a stock item"
        ).left()
    }

    val typedName: String? = if (input.stockItemId != null) {
        null
    } else {
        validateName(input.name).fold(
            { return it.left() },
            { it }
        )
    }

    return withCurrentShoppingList(tx) { current ->
        val stockItem: KitchenStockItem?
        if (input.stockItemId != null) {
            stockItem = getKitchenStockItem(tx, input.stockItemId)
                ?: return@withCurrentShoppingList KitchenError.NotFound(
                    "Stock item not found"
                ).left()
        } else {
            stockItem = findKitchenStockItemByNameKey(
                tx,
                normaliseKitchenName(typedName!!)
            )
        }

        val name = stockItem?.name ?: typedName!!
        val nameKey = stockItem?.nameKey ?: normaliseKitchenName(name)
        val category = stockItem?.category ?: validateCategory(input.category).fold(
            { return@withCurrentShoppingList it.left() },
            { it }
        )
        val list = current ?: createCurrentKitchenShoppingList(tx, actorId)
        val existing = findKitchenShoppingEntryByNameKey(
            tx,
            list.id,
            nameKey
        )

        if (existing != null) {
            return@withCurrentShoppingList existing.right()
        }

        createKitchenShoppingEntry(
            dbSess = tx,
            actorId = actorId,
            listId = list.id,
            stockItemId = stockItem?.id,
            name = name,
            nameKey = nameKey,
            category = category,
            essential = stockItem?.essential ?: false,
            source = ShoppingEntrySource.MANUAL
        ).right()
    }
}

fun setShoppingEntryBought(
    tx: TransactionalSession,
    actorId: Long,
    entryId: Long,
    bought: Boolean
): Either<KitchenError, KitchenShoppingEntry> =
    withCurrentShoppingList(tx) { current ->
        val entry = getKitchenShoppingEntry(tx, entryId)
            ?: return@withCurrentShoppingList KitchenError.NotFound(
                "Shopping entry not found"
            ).left()

        if (current == null || current.id != entry.listId) {
            return@withCurrentShoppingList KitchenError.Conflict(
                "Only the current shopping list can be changed"
            ).left()
        }

        updateKitchenShoppingEntryBought(
            dbSess = tx,
            actorId = actorId,
            id = entryId,
            bought = bought
        )?.right() ?: KitchenError.NotFound("Shopping entry not found").left()
    }

fun removeShoppingEntry(
    tx: TransactionalSession,
    entryId: Long
): Either<KitchenError, Unit> =
    withCurrentShoppingList(tx) { current ->
        val entry = getKitchenShoppingEntry(tx, entryId)
            ?: return@withCurrentShoppingList KitchenError.NotFound(
                "Shopping entry not found"
            ).left()

        if (current == null || current.id != entry.listId) {
            return@withCurrentShoppingList KitchenError.Conflict(
                "Only the current shopping list can be changed"
            ).left()
        }
        if (entry.essential) {
            return@withCurrentShoppingList KitchenError.Forbidden(
                "Essential items cannot be removed"
            ).left()
        }

        if (!deleteKitchenShoppingEntry(tx, entryId)) {
            return@withCurrentShoppingList KitchenError.NotFound(
                "Shopping entry not found"
            ).left()
        }

        Unit.right()
    }

fun currentShoppingListView(
    tx: TransactionalSession,
    actorId: Long
): ShoppingListView {
    val list = getCurrentKitchenShoppingList(tx)
        ?: createCurrentKitchenShoppingList(tx, actorId)

    return ShoppingListView(
        list = list,
        suggestions = listKitchenSuggestions(tx)
    )
}

fun shoppingListHistory(dbSess: Session): List<KitchenShoppingList> =
    listCompletedKitchenShoppingLists(dbSess)

fun getShoppingList(
    dbSess: Session,
    listId: Long
): Either<KitchenError, KitchenShoppingList> =
    getKitchenShoppingList(dbSess, listId)?.right()
        ?: KitchenError.NotFound("Shopping list not found").left()

fun completeShoppingList(
    tx: TransactionalSession,
    actorId: Long,
    listId: Long
): Either<KitchenError, ShoppingListView> {
    val list = lockKitchenShoppingList(tx, listId)
        ?: return KitchenError.NotFound("Shopping list not found").left()

    if (!list.current) {
        return KitchenError.Conflict(
            "Only the current shopping list can be completed"
        ).left()
    }
    if (list.entries.isEmpty()) {
        return KitchenError.Conflict(
            "An empty shopping list cannot be completed"
        ).left()
    }

    val (bought, unticked) = list.entries.partition { it.bought }
    bought.forEach { restockBoughtEntry(tx, actorId, it) }

    archiveKitchenShoppingList(tx, actorId, listId)
    val newList = createCurrentKitchenShoppingList(tx, actorId)

    unticked.forEach { entry ->
        createKitchenShoppingEntry(
            dbSess = tx,
            actorId = actorId,
            listId = newList.id,
            stockItemId = entry.stockItemId,
            name = entry.name,
            nameKey = entry.nameKey,
            category = entry.category,
            essential = entry.essential,
            source = entry.source
        )
    }

    listKitchenStockItems(tx)
        .filter { it.essential && it.lowOrOut }
        .forEach { ensureEssentialEntry(tx, actorId, it, newList) }

    return currentShoppingListView(tx, actorId).right()
}

fun ensureEssentialEntry(
    tx: TransactionalSession,
    actorId: Long,
    stockItem: KitchenStockItem,
    currentList: KitchenShoppingList?
): KitchenShoppingEntry? {
    if (!stockItem.essential || !stockItem.lowOrOut) {
        return null
    }

    val list = currentList ?: createCurrentKitchenShoppingList(tx, actorId)
    val existing = findKitchenShoppingEntryByNameKey(
        tx,
        list.id,
        stockItem.nameKey
    )

    if (existing == null) {
        return createKitchenShoppingEntry(
            dbSess = tx,
            actorId = actorId,
            listId = list.id,
            stockItemId = stockItem.id,
            name = stockItem.name,
            nameKey = stockItem.nameKey,
            category = stockItem.category,
            essential = true,
            source = ShoppingEntrySource.ESSENTIAL_AUTO
        )
    }

    updateKitchenShoppingEntryDetails(
        dbSess = tx,
        actorId = actorId,
        id = existing.id,
        name = stockItem.name,
        nameKey = stockItem.nameKey,
        category = stockItem.category,
        essential = true
    )
    if (existing.stockItemId != stockItem.id) {
        linkKitchenShoppingEntryToStock(
            tx,
            actorId,
            existing.id,
            stockItem.id
        )
    }
    if (existing.source != ShoppingEntrySource.ESSENTIAL_AUTO) {
        updateKitchenShoppingEntrySource(
            tx,
            actorId,
            existing.id,
            ShoppingEntrySource.ESSENTIAL_AUTO
        )
    }

    return getKitchenShoppingEntry(tx, existing.id)
}

private fun <T> withCurrentShoppingList(
    tx: TransactionalSession,
    block: (KitchenShoppingList?) -> Either<KitchenError, T>
): Either<KitchenError, T> {
    var attempts = 0
    while (true) {
        val locked = lockCurrentKitchenShoppingList(tx)
        if (locked != null) {
            return block(locked)
        }
        if (getCurrentKitchenShoppingList(tx) == null) {
            return block(null)
        }
        attempts += 1
        check(attempts < 200) {
            "current shopping list lock did not converge"
        }
    }
}

private fun restockBoughtEntry(
    tx: TransactionalSession,
    actorId: Long,
    entry: KitchenShoppingEntry
) {
    val stock = entry.stockItemId?.let { getKitchenStockItem(tx, it) }
        ?: findKitchenStockItemByNameKey(tx, entry.nameKey)

    when {
        stock != null -> {
            if (stock.lowOrOut) {
                updateKitchenStockItem(
                    dbSess = tx,
                    actorId = actorId,
                    id = stock.id,
                    name = stock.name,
                    nameKey = stock.nameKey,
                    category = stock.category,
                    essential = stock.essential,
                    lowOrOut = false
                )
            }
        }

        entry.stockItemId == null -> createKitchenStockItem(
            dbSess = tx,
            actorId = actorId,
            name = entry.name,
            nameKey = entry.nameKey,
            category = entry.category,
            essential = false,
            lowOrOut = false
        )
    }
}

private fun syncEntry(
    tx: TransactionalSession,
    actorId: Long,
    entry: KitchenShoppingEntry,
    stockItem: KitchenStockItem
) {
    updateKitchenShoppingEntryDetails(
        dbSess = tx,
        actorId = actorId,
        id = entry.id,
        name = stockItem.name,
        nameKey = stockItem.nameKey,
        category = stockItem.category,
        essential = stockItem.essential
    )

    val source = if (stockItem.essential && stockItem.lowOrOut) {
        ShoppingEntrySource.ESSENTIAL_AUTO
    } else {
        ShoppingEntrySource.MANUAL
    }
    if (entry.source != source) {
        updateKitchenShoppingEntrySource(tx, actorId, entry.id, source)
    }
}

private fun validateName(value: String?): Either<KitchenError, String> {
    if (value == null || value.isBlank()) {
        return KitchenError.Validation("Name is required").left()
    }
    if (value.any { it in LineSeparators }) {
        return KitchenError.Validation("Name must be a single line").left()
    }

    val name = value.trim().replace(Whitespace, " ")
    if (name.length > MaxNameLength) {
        return KitchenError.Validation(
            "Name must be at most $MaxNameLength characters"
        ).left()
    }

    return name.right()
}

private fun validateCategory(value: String?): Either<KitchenError, String> {
    if (value == null) {
        return DefaultCategory.right()
    }
    if (value.any { it in LineSeparators }) {
        return KitchenError.Validation("Category must be a single line").left()
    }

    val category = value.trim().replace(Whitespace, " ")
    if (category.isEmpty()) {
        return DefaultCategory.right()
    }
    if (category.length > MaxCategoryLength) {
        return KitchenError.Validation(
            "Category must be at most $MaxCategoryLength characters"
        ).left()
    }

    return category.right()
}
