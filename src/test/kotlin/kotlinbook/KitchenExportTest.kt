package kotlinbook

import com.google.gson.Gson
import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinbook.db.createKitchenShoppingEntry
import kotlinbook.db.createKitchenStockItem
import kotlinbook.db.getCurrentKitchenShoppingList
import kotlinbook.domain.KitchenShoppingEntry
import kotlinbook.domain.KitchenShoppingList
import kotlinbook.domain.ShoppingEntrySource
import kotlinbook.domain.normaliseKitchenName
import kotlinbook.kitchen.shoppingListCsv
import kotlinbook.kitchen.shoppingListMarkdown
import kotlinbook.util.testAppConfig
import kotlinbook.util.testDataSource
import kotliquery.queryOf
import kotliquery.sessionOf
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val SHOPPING_LISTS_PATH = "/api/kitchen/shopping-lists"
private const val KITCHEN_EMAIL = "kitchen@example.com"
private const val OTHER_EMAIL = "other@example.com"
private const val PASSWORD = "password"
private val VERIFIED_AT = ZonedDateTime.now(ZoneOffset.UTC)

class KitchenExportTest {
    @BeforeTest
    fun resetKitchenState() {
        sessionOf(
            testDataSource,
            returnGeneratedKey = true
        ).use { dbSess ->
            dbSess.update(queryOf("DELETE FROM kitchen_shopping_entry"))
            dbSess.update(
                queryOf(
                    "DELETE FROM kitchen_shopping_list WHERE current_slot IS NULL"
                )
            )
            dbSess.update(queryOf("DELETE FROM kitchen_stock_item"))
            dbSess.update(
                queryOf(
                    "DELETE FROM user_t WHERE email IN (?, ?)",
                    KITCHEN_EMAIL,
                    OTHER_EMAIL
                )
            )
            createUser(
                dbSess,
                KITCHEN_EMAIL,
                "Kitchen User",
                PASSWORD,
                emailVerifiedAt = VERIFIED_AT
            )
            createUser(
                dbSess,
                OTHER_EMAIL,
                "Other User",
                PASSWORD,
                emailVerifiedAt = VERIFIED_AT
            )
        }
    }

    @AfterTest
    fun clearKitchenState() {
        sessionOf(testDataSource).use { dbSess ->
            dbSess.update(queryOf("DELETE FROM kitchen_shopping_entry"))
            dbSess.update(
                queryOf(
                    "DELETE FROM kitchen_shopping_list WHERE current_slot IS NULL"
                )
            )
            dbSess.update(queryOf("DELETE FROM kitchen_stock_item"))
        }
    }

    @Test
    fun markdownHasDatedHeadingSectionsAndChecklistStates() {
        val list = shoppingList(
            entry(1, "Milk", "Dairy", essential = true, bought = true),
            entry(2, "Eggs", "Dairy", essential = true),
            entry(3, "Bread", "Bakery"),
            entry(4, "Apples", "Produce")
        )

        assertEquals(
            "# Shopping List - 2026-12-02\n\n" +
                    "## Essential\n\n" +
                    "- [ ] Eggs\n" +
                    "- [x] Milk\n\n" +
                    "## Other\n\n" +
                    "- [ ] Bread\n" +
                    "- [ ] Apples\n",
            shoppingListMarkdown(list, LocalDate.of(2026, 12, 2))
        )
    }

    @Test
    fun markdownEscapesMetacharactersAndCannotBreakChecklistRows() {
        val list = shoppingList(
            entry(1, "Milk *2* [x] #1 <b>\r\n- [ ] evil", "Dairy"),
            entry(2, "Back\\slash", "Dairy")
        )

        val markdown = shoppingListMarkdown(
            list,
            LocalDate.of(2026, 12, 2)
        )
        val rows = markdown.lines().filter { it.startsWith("- [") }

        assertEquals(2, rows.size)
        assertTrue(rows.contains("- [ ] Milk \\*2\\* \\[x\\] #1 \\<b\\> - \\[ \\] evil"))
        assertTrue(rows.contains("- [ ] Back\\\\slash"))
        assertFalse(markdown.contains("\r"))
        assertEquals(1, markdown.lines().count { it == "## Essential" })
        assertEquals(1, markdown.lines().count { it == "## Other" })
    }

    @Test
    fun markdownOrdersBySectionCategoryThenName() {
        val list = shoppingList(
            entry(1, "Zucchini", "Produce"),
            entry(2, "Milk", "Dairy", essential = true),
            entry(3, "Apples", "Produce"),
            entry(4, "Eggs", "Dairy", essential = true),
            entry(5, "Bread", "Bakery")
        )

        assertEquals(
            listOf(
                "- [ ] Eggs",
                "- [ ] Milk",
                "- [ ] Bread",
                "- [ ] Apples",
                "- [ ] Zucchini"
            ),
            shoppingListMarkdown(list, LocalDate.of(2026, 12, 2))
                .lines()
                .filter { it.startsWith("- [") }
        )
    }

    @Test
    fun csvEscapesCommasQuotesAndLineBreaks() {
        val list = shoppingList(
            entry(1, "Beans, baked", "Other"),
            entry(2, "Line\r\nBreak", "Other"),
            entry(3, "Say \"hi\"", "Dairy, \"fresh\"")
        )

        assertEquals(
            "name,category,essential,bought\r\n" +
                    "\"Say \"\"hi\"\"\",\"Dairy, \"\"fresh\"\"\",false,false\r\n" +
                    "\"Beans, baked\",Other,false,false\r\n" +
                    "\"Line\r\nBreak\",Other,false,false\r\n",
            shoppingListCsv(list)
        )
    }

    @Test
    fun csvOrdersBySectionCategoryThenNameWithBoughtState() {
        val list = shoppingList(
            entry(1, "Zucchini", "Produce"),
            entry(2, "Milk", "Dairy", essential = true),
            entry(3, "Apples", "Produce"),
            entry(4, "Eggs", "Dairy", essential = true, bought = true),
            entry(5, "Bread", "Bakery")
        )

        assertEquals(
            "name,category,essential,bought\r\n" +
                    "Eggs,Dairy,true,true\r\n" +
                    "Milk,Dairy,true,false\r\n" +
                    "Bread,Bakery,false,false\r\n" +
                    "Apples,Produce,false,false\r\n" +
                    "Zucchini,Produce,false,false\r\n",
            shoppingListCsv(list)
        )
    }

    @Test
    fun csvQuotesUnicodeLineSeparatorsSoRowsCannotBreak() {
        val list = shoppingList(
            entry(1, "Milk\u2028Shelf", "Dairy"),
            entry(2, "Eggs", "Dairy\u2029Aisle"),
            entry(3, "Bread", "Bakery\u0085Row")
        )

        assertEquals(
            "name,category,essential,bought\r\n" +
                    "Bread,\"Bakery\u0085Row\",false,false\r\n" +
                    "\"Milk\u2028Shelf\",Dairy,false,false\r\n" +
                    "Eggs,\"Dairy\u2029Aisle\",false,false\r\n",
            shoppingListCsv(list)
        )
    }

    @Test
    fun csvGuardsFormulaLeadingNameAndCategoryFields() {
        val list = shoppingList(
            entry(1, "=SUM(A1:A9)", "Dairy"),
            entry(2, "+plus", "Other"),
            entry(3, "minus", "-2+2"),
            entry(4, "@home", "@cat"),
            entry(5, "normal", "Other")
        )

        assertEquals(
            "name,category,essential,bought\r\n" +
                    "minus,'-2+2,false,false\r\n" +
                    "'@home,'@cat,false,false\r\n" +
                    "'=SUM(A1:A9),Dairy,false,false\r\n" +
                    "'+plus,Other,false,false\r\n" +
                    "normal,Other,false,false\r\n",
            shoppingListCsv(list)
        )
    }

    @Test
    fun csvKeepsGuardedValuesOutOfOtherColumns() {
        val list = shoppingList(
            entry(1, "-2 for 1", "=@home", essential = true, bought = true)
        )

        assertEquals(
            "name,category,essential,bought\r\n" +
                    "'-2 for 1,'=@home,true,true\r\n",
            shoppingListCsv(list)
        )
    }

    @Test
    fun markdownUsesListCreationDateInsteadOfExportDate() {
        val list = shoppingList(
            entry(1, "Milk", "Dairy"),
            createdAt = ZonedDateTime.parse("2026-11-20T23:30:00Z"),
            completedAt = ZonedDateTime.parse("2026-11-21T08:00:00Z")
        )

        val first = shoppingListMarkdown(list, LocalDate.of(2026, 12, 2))
        val second = shoppingListMarkdown(list, LocalDate.of(2027, 1, 15))

        assertTrue(first.startsWith("# Shopping List - 2026-11-20\n"))
        assertEquals(first, second)
    }

    @Test
    fun exportRequiresKitchenAccess() = testApplication {
        val client = startApp()
        val listId = currentListId()

        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get(exportPath(listId, "markdown")).status
        )

        client.login(OTHER_EMAIL)

        assertEquals(
            HttpStatusCode.Forbidden,
            client.get(exportPath(listId, "markdown")).status
        )
    }

    @Test
    fun markdownExportIsAttachmentWithMarkdownContentType() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)
        insertEntry("Milk", "Dairy", essential = true)
        val listId = currentListId()

        val response = client.get(exportPath(listId, "markdown"))

        assertEquals(HttpStatusCode.OK, response.status)
        assertContentType(response, "text/markdown")
        assertEquals(
            "attachment; filename=\"shopping-list-$listId.md\"",
            response.headers[HttpHeaders.ContentDisposition]
        )
        val body = response.bodyAsText()
        assertTrue(body.startsWith("# Shopping List - "))
        assertTrue(body.contains("## Essential"))
        assertTrue(body.contains("## Other"))
        assertTrue(body.contains("- [ ] Milk"))
    }

    @Test
    fun csvExportIsAttachmentWithCsvContentType() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)
        insertEntry("Beans, baked", "Tins")
        val listId = currentListId()

        val response = client.get(exportPath(listId, "csv"))

        assertEquals(HttpStatusCode.OK, response.status)
        assertContentType(response, "text/csv")
        assertEquals(
            "attachment; filename=\"shopping-list-$listId.csv\"",
            response.headers[HttpHeaders.ContentDisposition]
        )
        assertEquals(
            "name,category,essential,bought\r\n" +
                    "\"Beans, baked\",Tins,false,false\r\n",
            response.bodyAsText()
        )
    }

    @Test
    fun exportRejectsUnsupportedOrMissingFormat() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)
        val listId = currentListId()

        val unsupported = client.get(exportPath(listId, "pdf"))
        assertEquals(HttpStatusCode.BadRequest, unsupported.status)
        assertEquals(false, unsupported.json()["success"])

        assertEquals(
            HttpStatusCode.BadRequest,
            client.get("$SHOPPING_LISTS_PATH/$listId/export").status
        )
    }

    @Test
    fun exportReturnsNotFoundForUnknownList() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)

        assertEquals(
            HttpStatusCode.NotFound,
            client.get(exportPath(999999, "markdown")).status
        )
    }

    @Test
    fun archivedListCanBeExported() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)
        val archived = insertArchivedList("Archived Bread")

        val response = client.get(exportPath(archived, "markdown"))

        assertEquals(HttpStatusCode.OK, response.status)
        assertTrue(response.bodyAsText().contains("- [ ] Archived Bread"))
    }

    @Test
    fun exportExcludesSuggestions() = testApplication {
        val client = startApp()
        client.login(KITCHEN_EMAIL)
        insertEntry("Milk", "Dairy", essential = true)
        insertSuggestion("Luxury Cheese", "Dairy")
        val listId = currentListId()

        val response = client.get(exportPath(listId, "markdown"))

        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.bodyAsText()
        assertTrue(body.contains("- [ ] Milk"))
        assertFalse(body.contains("Luxury Cheese"))
    }

    private fun ApplicationTestBuilder.startApp(): HttpClient {
        application {
            setUpKtorCookieSecurity(testAppConfig, testDataSource)
            createKtorApplication(testAppConfig, testDataSource)
        }

        return createClient {
            install(HttpCookies)
        }
    }

    private suspend fun HttpClient.login(email: String): HttpResponse =
        post("/api/login") {
            contentType(ContentType.Application.Json)
            setBody(
                Gson().toJson(
                    mapOf("email" to email, "password" to PASSWORD)
                )
            )
        }

    private suspend fun HttpResponse.json(): Map<*, *> =
        Gson().fromJson(bodyAsText(), Map::class.java)

    private fun assertContentType(
        response: HttpResponse,
        expected: String
    ) {
        val contentType = response.headers[HttpHeaders.ContentType]
        assertTrue(
            contentType != null &&
                    contentType.startsWith(expected) &&
                    contentType.lowercase().contains("charset=utf-8"),
            "Unexpected content type: $contentType"
        )
    }

    private fun exportPath(listId: Long, format: String): String =
        "$SHOPPING_LISTS_PATH/$listId/export?format=$format"

    private fun currentListId(): Long =
        sessionOf(testDataSource).use { dbSess ->
            getCurrentKitchenShoppingList(dbSess)!!.id
        }

    private fun insertEntry(
        name: String,
        category: String,
        essential: Boolean = false
    ): Long =
        sessionOf(
            testDataSource,
            returnGeneratedKey = true
        ).use { dbSess ->
            createKitchenShoppingEntry(
                dbSess = dbSess,
                actorId = null,
                listId = getCurrentKitchenShoppingList(dbSess)!!.id,
                stockItemId = null,
                name = name,
                nameKey = normaliseKitchenName(name),
                category = category,
                essential = essential,
                source = ShoppingEntrySource.MANUAL
            ).id
        }

    private fun insertSuggestion(name: String, category: String) {
        sessionOf(
            testDataSource,
            returnGeneratedKey = true
        ).use { dbSess ->
            createKitchenStockItem(
                dbSess = dbSess,
                actorId = null,
                name = name,
                nameKey = normaliseKitchenName(name),
                category = category,
                essential = false,
                lowOrOut = true
            )
        }
    }

    private fun insertArchivedList(name: String): Long =
        sessionOf(
            testDataSource,
            returnGeneratedKey = true
        ).use { dbSess ->
            val listId = dbSess.updateAndReturnGeneratedKey(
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
            createKitchenShoppingEntry(
                dbSess = dbSess,
                actorId = null,
                listId = listId,
                stockItemId = null,
                name = name,
                nameKey = normaliseKitchenName(name),
                category = "Other",
                essential = false,
                source = ShoppingEntrySource.MANUAL
            )
            listId
        }
}

private fun entry(
    id: Long,
    name: String,
    category: String = "Other",
    essential: Boolean = false,
    bought: Boolean = false
): KitchenShoppingEntry =
    KitchenShoppingEntry(
        id = id,
        listId = 7,
        stockItemId = null,
        name = name,
        nameKey = normaliseKitchenName(name),
        category = category,
        essential = essential,
        source = ShoppingEntrySource.MANUAL,
        bought = bought
    )

private fun shoppingList(
    vararg entries: KitchenShoppingEntry,
    createdAt: ZonedDateTime? = null,
    completedAt: ZonedDateTime? = null
): KitchenShoppingList =
    KitchenShoppingList(
        id = 7,
        current = true,
        entries = entries.toList(),
        createdAt = createdAt,
        completedAt = completedAt
    )
