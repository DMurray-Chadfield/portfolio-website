package kotlinbook.domain

enum class ShoppingEntrySource { ESSENTIAL_AUTO, MANUAL }

data class KitchenStockItem(
    val id: Long,
    val name: String,
    val nameKey: String,
    val category: String,
    val essential: Boolean,
    val lowOrOut: Boolean
) {
    companion object {
        fun fromRow(row: Map<String, Any?>) = KitchenStockItem(
            id = row["id"] as Long,
            name = row["name"] as String,
            nameKey = row["name_key"] as String,
            category = row["category"] as String,
            essential = row["essential"] as Boolean,
            lowOrOut = row["low_or_out"] as Boolean
        )
    }
}

data class KitchenShoppingEntry(
    val id: Long,
    val listId: Long,
    val stockItemId: Long?,
    val name: String,
    val nameKey: String,
    val category: String,
    val essential: Boolean,
    val source: ShoppingEntrySource,
    val bought: Boolean
) {
    companion object {
        fun fromRow(row: Map<String, Any?>) = KitchenShoppingEntry(
            id = row["id"] as Long,
            listId = row["list_id"] as Long,
            stockItemId = (row["stock_item_id"] as Number?)?.toLong(),
            name = row["name"] as String,
            nameKey = row["name_key"] as String,
            category = row["category"] as String,
            essential = row["essential"] as Boolean,
            source = ShoppingEntrySource.valueOf(row["source"] as String),
            bought = row["bought"] as Boolean
        )
    }
}

data class KitchenShoppingList(
    val id: Long,
    val current: Boolean,
    val entries: List<KitchenShoppingEntry>
) {
    companion object {
        fun fromRow(
            row: Map<String, Any?>,
            entries: List<KitchenShoppingEntry>
        ) = KitchenShoppingList(
            id = row["id"] as Long,
            current = (row["current_slot"] as Number?)?.toInt() == 1,
            entries = entries
        )
    }
}

data class ShoppingListView(
    val list: KitchenShoppingList,
    val suggestions: List<KitchenStockItem>
)

fun normaliseKitchenName(value: String): String =
    value.trim().replace(Regex("""\s+"""), " ").lowercase()
