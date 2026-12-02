package kotlinbook.web

import com.google.gson.Gson
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.withCharset
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.request.receiveText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.util.pipeline.PipelineContext
import kotlinbook.WebappConfig
import kotlinbook.db.listKitchenStockItems
import kotlinbook.domain.KitchenShoppingEntry
import kotlinbook.domain.KitchenShoppingList
import kotlinbook.domain.KitchenStockItem
import kotlinbook.domain.ShoppingListView
import kotlinbook.kitchen.KitchenEntryInput
import kotlinbook.kitchen.KitchenError
import kotlinbook.kitchen.KitchenStockInput
import kotlinbook.kitchen.addShoppingEntry
import kotlinbook.kitchen.completeShoppingList
import kotlinbook.kitchen.createStockItem
import kotlinbook.kitchen.currentShoppingListView
import kotlinbook.kitchen.deleteStockItem
import kotlinbook.kitchen.getShoppingList
import kotlinbook.kitchen.removeShoppingEntry
import kotlinbook.kitchen.setShoppingEntryBought
import kotlinbook.kitchen.shoppingListCsv
import kotlinbook.kitchen.shoppingListHistory
import kotlinbook.kitchen.shoppingListMarkdown
import kotlinbook.kitchen.updateStockItem
import kotlinbook.web.response.JsonWebResponse
import kotlinbook.web.response.TextWebResponse
import kotlinbook.web.response.WebResponse
import javax.sql.DataSource

fun Route.kitchenRoutes(
    config: WebappConfig,
    dataSource: DataSource
) {
    route("/api/kitchen/inventory") {
        get(kitchenWebResponseDb(
            config,
            dataSource
        ) { dbSess, _ ->
            JsonWebResponse(
                mapOf(
                    "success" to true,
                    "inventory" to listKitchenStockItems(dbSess)
                        .map(::stockItemJson)
                )
            )
        })

        post(kitchenWebResponseTx(
            config,
            dataSource
        ) { txSess, user ->
            val input = receiveStockInput()
            if (input == null) {
                invalidPayloadResponse()
            } else {
                createStockItem(txSess, user.id!!, input).fold(
                    { it.toWebResponse() },
                    { stockItemResponse(it) }
                )
            }
        })

        patch("/{id}", kitchenWebResponseTx(
            config,
            dataSource
        ) { txSess, user ->
            val id = inventoryId()
            val input = receiveStockInput()
            if (id == null || input == null) {
                invalidPayloadResponse()
            } else {
                updateStockItem(txSess, user.id!!, id, input).fold(
                    { it.toWebResponse() },
                    { stockItemResponse(it) }
                )
            }
        })

        delete("/{id}", kitchenWebResponseTx(
            config,
            dataSource
        ) { txSess, _ ->
            val id = inventoryId()
            if (id == null) {
                invalidPayloadResponse()
            } else {
                deleteStockItem(txSess, id).fold(
                    { it.toWebResponse() },
                    { JsonWebResponse(mapOf("success" to true)) }
                )
            }
        })
    }

    route("/api/kitchen/shopping-lists") {
        get("/current", kitchenWebResponseTx(
            config,
            dataSource
        ) { txSess, user ->
            val view = currentShoppingListView(txSess, user.id!!)
            JsonWebResponse(
                mapOf(
                    "success" to true,
                    "list" to shoppingListJson(view.list),
                    "suggestions" to view.suggestions.map(::stockItemJson)
                )
            )
        })

        post("/current/entries", kitchenWebResponseTx(
            config,
            dataSource
        ) { txSess, user ->
            val input = receiveEntryInput()
            if (input == null) {
                invalidPayloadResponse()
            } else {
                addShoppingEntry(txSess, user.id!!, input).fold(
                    { it.toWebResponse() },
                    { shoppingEntryResponse(it) }
                )
            }
        })

        get("/completed", kitchenWebResponseDb(
            config,
            dataSource
        ) { dbSess, _ ->
            JsonWebResponse(
                mapOf(
                    "success" to true,
                    "lists" to shoppingListHistory(dbSess)
                        .map(::shoppingListJson)
                )
            )
        })

        get("/{id}", kitchenWebResponseDb(
            config,
            dataSource
        ) { dbSess, _ ->
            val id = shoppingListId()
            if (id == null) {
                invalidPayloadResponse()
            } else {
                getShoppingList(dbSess, id).fold(
                    { it.toWebResponse() },
                    { shoppingListResponse(it) }
                )
            }
        })

        get("/{id}/export", kitchenWebResponseDb(
            config,
            dataSource
        ) { dbSess, _ ->
            val id = shoppingListId()
            val format = call.request.queryParameters["format"]?.lowercase()
            if (id == null) {
                invalidPayloadResponse()
            } else {
                getShoppingList(dbSess, id).fold(
                    { it.toWebResponse() },
                    { list ->
                        when (format) {
                            "markdown" -> exportResponse(
                                list,
                                "text/markdown",
                                "md",
                                shoppingListMarkdown(list)
                            )
                            "csv" -> exportResponse(
                                list,
                                "text/csv",
                                "csv",
                                shoppingListCsv(list)
                            )
                            else -> invalidExportFormatResponse()
                        }
                    }
                )
            }
        })

        post("/{id}/complete", kitchenWebResponseTx(
            config,
            dataSource
        ) { txSess, user ->
            val id = shoppingListId()
            if (id == null) {
                invalidPayloadResponse()
            } else {
                completeShoppingList(txSess, user.id!!, id).fold(
                    { it.toWebResponse() },
                    { shoppingListViewResponse(it) }
                )
            }
        })
    }

    route("/api/kitchen/shopping-entries") {
        patch("/{entryId}", kitchenWebResponseTx(
            config,
            dataSource
        ) { txSess, user ->
            val id = shoppingEntryId()
            val bought = receiveBoughtInput()?.bought
            if (id == null || bought == null) {
                invalidPayloadResponse()
            } else {
                setShoppingEntryBought(
                    txSess,
                    user.id!!,
                    id,
                    bought
                ).fold(
                    { it.toWebResponse() },
                    { shoppingEntryResponse(it) }
                )
            }
        })

        delete("/{entryId}", kitchenWebResponseTx(
            config,
            dataSource
        ) { txSess, _ ->
            val id = shoppingEntryId()
            if (id == null) {
                invalidPayloadResponse()
            } else {
                removeShoppingEntry(txSess, id).fold(
                    { it.toWebResponse() },
                    { JsonWebResponse(mapOf("success" to true)) }
                )
            }
        })
    }
}

private fun stockItemResponse(item: KitchenStockItem): WebResponse =
    JsonWebResponse(
        mapOf(
            "success" to true,
            "item" to stockItemJson(item)
        )
    )

private fun shoppingEntryResponse(
    entry: KitchenShoppingEntry
): WebResponse =
    JsonWebResponse(
        mapOf(
            "success" to true,
            "entry" to shoppingEntryJson(entry)
        )
    )

private fun shoppingListResponse(
    list: KitchenShoppingList
): WebResponse =
    JsonWebResponse(
        mapOf(
            "success" to true,
            "list" to shoppingListJson(list)
        )
    )

private fun shoppingListViewResponse(
    view: ShoppingListView
): WebResponse =
    JsonWebResponse(
        mapOf(
            "success" to true,
            "list" to shoppingListJson(view.list),
            "suggestions" to view.suggestions.map(::stockItemJson)
        )
    )

private fun shoppingListJson(
    list: KitchenShoppingList
): Map<String, Any?> =
    mapOf(
        "id" to list.id,
        "current" to list.current,
        "entries" to list.entries.map(::shoppingEntryJson),
        "createdAt" to list.createdAt?.toInstant()?.toString(),
        "completedAt" to list.completedAt?.toInstant()?.toString()
    )

private fun shoppingEntryJson(
    entry: KitchenShoppingEntry
): Map<String, Any?> =
    mapOf(
        "id" to entry.id,
        "listId" to entry.listId,
        "stockItemId" to entry.stockItemId,
        "name" to entry.name,
        "nameKey" to entry.nameKey,
        "category" to entry.category,
        "essential" to entry.essential,
        "source" to entry.source.name,
        "bought" to entry.bought
    )

private fun stockItemJson(item: KitchenStockItem): Map<String, Any?> =
    mapOf(
        "id" to item.id,
        "name" to item.name,
        "nameKey" to item.nameKey,
        "category" to item.category,
        "essential" to item.essential,
        "lowOrOut" to item.lowOrOut
    )

private fun KitchenError.toWebResponse(): WebResponse =
    JsonWebResponse(
        mapOf(
            "success" to false,
            "error" to message
        ),
        statusCode = statusCode
    )

private fun invalidPayloadResponse(): WebResponse =
    JsonWebResponse(
        mapOf(
            "success" to false,
            "error" to "Invalid request payload"
        ),
        statusCode = 400
    )

private fun invalidExportFormatResponse(): WebResponse =
    JsonWebResponse(
        mapOf(
            "success" to false,
            "error" to "Unsupported export format"
        ),
        statusCode = 400
    )

private fun exportResponse(
    list: KitchenShoppingList,
    contentType: String,
    extension: String,
    body: String
): WebResponse =
    TextWebResponse(
        body = body,
        contentType = ContentType.parse(contentType)
            .withCharset(Charsets.UTF_8),
        headers = mapOf(
            HttpHeaders.ContentDisposition to listOf(
                "attachment; filename=\"shopping-list-${list.id}.$extension\""
            )
        )
    )

private suspend fun PipelineContext<Unit, ApplicationCall>.receiveStockInput(): KitchenStockInput? =
    runCatching {
        Gson().fromJson(
            call.receiveText(),
            KitchenStockInput::class.java
        )
    }.getOrNull()

private suspend fun PipelineContext<Unit, ApplicationCall>.receiveEntryInput(): KitchenEntryInput? =
    runCatching {
        Gson().fromJson(
            call.receiveText(),
            KitchenEntryInput::class.java
        )
    }.getOrNull()

private suspend fun PipelineContext<Unit, ApplicationCall>.receiveBoughtInput(): KitchenBoughtInput? =
    runCatching {
        Gson().fromJson(
            call.receiveText(),
            KitchenBoughtInput::class.java
        )
    }.getOrNull()

private fun PipelineContext<Unit, ApplicationCall>.inventoryId(): Long? =
    call.parameters["id"]?.toLongOrNull()

private fun PipelineContext<Unit, ApplicationCall>.shoppingListId(): Long? =
    call.parameters["id"]?.toLongOrNull()

private fun PipelineContext<Unit, ApplicationCall>.shoppingEntryId(): Long? =
    call.parameters["entryId"]?.toLongOrNull()

private data class KitchenBoughtInput(
    val bought: Boolean? = null
)
