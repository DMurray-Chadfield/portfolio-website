package kotlinbook.kitchen

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import kotlinbook.db.createCurrentKitchenShoppingList
import kotlinbook.db.createKitchenShoppingEntry
import kotlinbook.db.createKitchenStockItem
import kotlinbook.db.deleteKitchenShoppingEntry
import kotlinbook.db.deleteKitchenStockItem
import kotlinbook.db.findKitchenShoppingEntryByNameKey
import kotlinbook.db.findKitchenStockItemByNameKey
import kotlinbook.db.getCurrentKitchenShoppingList
import kotlinbook.db.getKitchenShoppingEntry
import kotlinbook.db.getKitchenStockItem
import kotlinbook.db.linkKitchenShoppingEntryToStock
import kotlinbook.db.updateKitchenShoppingEntryDetails
import kotlinbook.db.updateKitchenShoppingEntrySource
import kotlinbook.db.updateKitchenStockItem
import kotlinbook.domain.KitchenShoppingEntry
import kotlinbook.domain.KitchenStockItem
import kotlinbook.domain.ShoppingEntrySource
import kotlinbook.domain.normaliseKitchenName
import kotliquery.TransactionalSession

private const val MaxNameLength = 120
private const val MaxCategoryLength = 80
private const val DefaultCategory = "Other"
private val Whitespace = Regex("""\s+""")

data class KitchenStockInput(
    val name: String? = null,
    val category: String? = null,
    val essential: Boolean? = null,
    val lowOrOut: Boolean? = null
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

    if (findKitchenStockItemByNameKey(tx, nameKey) != null) {
        return KitchenError.Conflict(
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

    ensureEssentialEntry(tx, actorId, item)

    return item.right()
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

    if (nameKey != existing.nameKey) {
        if (findKitchenStockItemByNameKey(tx, nameKey) != null) {
            return KitchenError.Conflict(
                "A stock item named '$name' already exists"
            ).left()
        }

        val current = getCurrentKitchenShoppingList(tx)
        val collidingEntry = current?.entries?.firstOrNull {
            it.nameKey == nameKey && it.stockItemId != existing.id
        }
        if (collidingEntry != null) {
            return KitchenError.Conflict(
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
    ) ?: return KitchenError.NotFound("Stock item not found").left()

    val entries = getCurrentKitchenShoppingList(tx)?.entries.orEmpty()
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

        ensureEssentialEntry(tx, actorId, updated)
    }

    return updated.right()
}

fun deleteStockItem(
    tx: TransactionalSession,
    stockItemId: Long
): Either<KitchenError, Unit> {
    if (getKitchenStockItem(tx, stockItemId) == null) {
        return KitchenError.NotFound("Stock item not found").left()
    }

    if (!deleteKitchenStockItem(tx, stockItemId)) {
        return KitchenError.NotFound("Stock item not found").left()
    }

    return Unit.right()
}

fun ensureEssentialEntry(
    tx: TransactionalSession,
    actorId: Long,
    stockItem: KitchenStockItem
): KitchenShoppingEntry? {
    if (!stockItem.essential || !stockItem.lowOrOut) {
        return null
    }

    val list = getCurrentKitchenShoppingList(tx)
        ?: createCurrentKitchenShoppingList(tx, actorId)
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
    if (value.contains('\n') || value.contains('\r')) {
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
    if (value.contains('\n') || value.contains('\r')) {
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
