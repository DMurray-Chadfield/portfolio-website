package kotlinbook.web

import com.google.gson.Gson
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
import kotlinbook.domain.KitchenStockItem
import kotlinbook.kitchen.KitchenError
import kotlinbook.kitchen.KitchenStockInput
import kotlinbook.kitchen.createStockItem
import kotlinbook.kitchen.deleteStockItem
import kotlinbook.kitchen.updateStockItem
import kotlinbook.web.response.JsonWebResponse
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
}

private fun stockItemResponse(item: KitchenStockItem): WebResponse =
    JsonWebResponse(
        mapOf(
            "success" to true,
            "item" to stockItemJson(item)
        )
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

private suspend fun PipelineContext<Unit, ApplicationCall>.receiveStockInput(): KitchenStockInput? =
    runCatching {
        Gson().fromJson(
            call.receiveText(),
            KitchenStockInput::class.java
        )
    }.getOrNull()

private fun PipelineContext<Unit, ApplicationCall>.inventoryId(): Long? =
    call.parameters["id"]?.toLongOrNull()
