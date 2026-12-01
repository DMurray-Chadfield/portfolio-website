# Shared Kitchen Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a whitelist-protected shared kitchen inventory and shopping-list workspace with automatic essentials, optional suggestions, completion/carry-forward, history, and exports.

**Architecture:** Extend the existing React SPA and Ktor API with a PostgreSQL/H2-backed Kitchen domain. A transactional service owns stock/list invariants; React calls JSON endpoints and server-generated Markdown/CSV exports. Configuration controls access, with every API independently authorised.

**Tech Stack:** Kotlin, Ktor 2.1.2, Arrow, Kotliquery, Flyway, PostgreSQL/H2, React 18, React Router 6, Vitest, Testing Library.

**Spec:** `docs/superpowers/specs/2026-12-01-shared-kitchen-design.md`

## Global Constraints

- One shared workspace; never partition Kitchen records by user.
- Stock uses only `essential` and binary `lowOrOut`; no quantities or thresholds.
- Exactly one current shopping list; archived lists are immutable.
- Production whitelist comes from `KOTLINBOOK_KITCHEN_WHITELIST`.
- Anonymous API requests return 401; authenticated non-whitelisted requests return 403.
- Current linked entries mirror stock edits; archived entries retain frozen snapshots.
- Unticked entries survive completion; bought entries update or create stock atomically.
- No recipes, real-time sync, generated PDFs, whitelist UI, or category-management UI.
- Follow existing Kotlin/WebResponse conventions and the repository’s no-comments style.
- Each task follows a failing-test -> implementation -> passing-test -> commit cycle.

## Review Focus

1. **Duplicate/stale completion:** a second completion of the same list returns 409 without losing carried entries — Task 5.
2. **Current-name collisions:** renaming stock to match another current entry is rejected cleanly — Task 3.
3. **Deleting ticked essentials:** deletion removes current entries and completion cannot recreate the stock — Tasks 3 and 5.
4. **Normalisation/export input:** whitespace, case, commas, quotes, and Markdown characters cannot create duplicates or malformed exports — Tasks 3 and 6.
5. **Tampered IDs:** archived entries and unauthorised Kitchen IDs cannot be read or mutated — Tasks 3–5.

---

### Task 1: Configuration and Access Enforcement

**Files:**
- Modify: `src/main/kotlin/kotlinbook/WebappConfig.kt`
- Modify: `src/main/kotlin/kotlinbook/Ktor.kt`
- Modify: `src/main/kotlin/kotlinbook/Main.kt`
- Modify: `src/main/resources/app.conf`
- Modify: `src/main/resources/app-local.conf`
- Modify: `src/main/resources/app-test.conf`
- Modify: `src/main/resources/app-production.conf`
- Modify: `build.gradle.kts`
- Create: `src/main/kotlin/kotlinbook/web/KitchenAccess.kt`
- Test: `src/test/kotlin/kotlinbook/KitchenAccessTest.kt`
- Test: `src/test/kotlin/kotlinbook/AuthApiTest.kt`

**Interfaces:**
```kotlin
data class WebappConfig(
    // Existing fields...
    val kitchenWhitelist: Set<String>
)

fun WebappConfig.canAccessKitchen(email: String): Boolean

fun kitchenWebResponseDb(
    config: WebappConfig,
    dataSource: DataSource,
    handler: suspend PipelineContext<Unit, ApplicationCall>.(
        dbSess: Session,
        user: User
    ) -> WebResponse
): PipelineInterceptor<Unit, ApplicationCall>

fun kitchenWebResponseTx(
    config: WebappConfig,
    dataSource: DataSource,
    handler: suspend PipelineContext<Unit, ApplicationCall>.(
        txSess: TransactionalSession,
        user: User
    ) -> WebResponse
): PipelineInterceptor<Unit, ApplicationCall>
```

- [ ] **Step 1: Write failing tests**
  - `parsesWhitelistCaseInsensitively`: `" Kitchen@Example.com , SECOND@example.com "` produces two normalised entries.
  - `emptyWhitelistDeniesEveryone`: `kitchen@example.com` is denied.
  - `/api/me` returns `canAccessKitchen=true` for `kitchen@example.com`, false for another authenticated user, and 401 anonymously.
- [ ] **Step 2: Verify failure**

  Run:
  ```bash
  JAVA_HOME=/tmp/opencode/jdk17 PATH=/tmp/opencode/jdk17/bin:$PATH ./gradlew test --tests "kotlinbook.KitchenAccessTest" --tests "kotlinbook.AuthApiTest"
  ```
  Expected: compilation/test failure because the setting and access functions do not exist.

- [ ] **Step 3: Implement configuration and guards**
  - Parse the comma-separated setting with trim/lowercase/filter-empty semantics.
  - Default it to empty; use the seeded local user in `app-local.conf` and test accounts in `app-test.conf`.
  - Add production substitution `${KOTLINBOOK_KITCHEN_WHITELIST}`.
  - Redact whitelist values from `Main.kt` configuration logging.
  - Add Ktor test-host/client-cookie test dependencies.
  - Implement the two guarded wrappers and add `canAccessKitchen` to `/api/me`.
- [ ] **Step 4: Verify pass**

  Run the Step 2 command plus `WebResponseTest`; expected: PASS.

- [ ] **Step 5: Commit**
  ```bash
  git add build.gradle.kts src/main src/test
  git commit -m "feat: add kitchen access configuration"
  ```

### Task 2: Database Schema, Models, and Repositories

**Files:**
- Create: `src/main/resources/db/migration/common/V5__create_kitchen_tables.sql`
- Create: `src/main/kotlin/kotlinbook/domain/Kitchen.kt`
- Create: `src/main/kotlin/kotlinbook/db/KitchenRepository.kt`
- Test: `src/test/kotlin/kotlinbook/KitchenRepositoryTest.kt`

**Interfaces:**
```kotlin
enum class ShoppingEntrySource { ESSENTIAL_AUTO, MANUAL }

data class KitchenStockItem(
    val id: Long,
    val name: String,
    val nameKey: String,
    val category: String,
    val essential: Boolean,
    val lowOrOut: Boolean
)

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
)

data class KitchenShoppingList(
    val id: Long,
    val current: Boolean,
    val entries: List<KitchenShoppingEntry>
)

data class ShoppingListView(
    val list: KitchenShoppingList,
    val suggestions: List<KitchenStockItem>
)

fun normaliseKitchenName(value: String): String
```

- [ ] **Step 1: Write failing repository tests**
  - Migration creates exactly one current list.
  - Stock round-trip preserves all fields.
  - Duplicate `nameKey` is rejected.
  - Two archived lists are permitted, but a second `current_slot=1` is rejected.
  - Entry uniqueness is `(list_id, name_key)`.
  - Deleting stock nulls archived entry links while retaining entry names.
- [ ] **Step 2: Verify failure**

  Run:
  ```bash
  JAVA_HOME=/tmp/opencode/jdk17 PATH=/tmp/opencode/jdk17/bin:$PATH ./gradlew test --tests "kotlinbook.KitchenRepositoryTest"
  ```
  Expected: FAIL because tables/models do not exist.

- [ ] **Step 3: Implement schema and repository**
  - Add stock, list, and entry tables with bounded names/categories, audit fields, foreign keys, and checks.
  - Use nullable unique `current_slot`, where current is `1` and archived is `NULL`.
  - Seed one current list.
  - Use `ON DELETE SET NULL` for entry stock links.
  - Implement row mapping and read/write helpers required by Tasks 3–5.
- [ ] **Step 4: Verify pass**

  Run Step 2’s command; expected: PASS on H2.

- [ ] **Step 5: Commit**
  ```bash
  git add src/main/resources/db/migration src/main/kotlin/kotlinbook/domain/Kitchen.kt src/main/kotlin/kotlinbook/db/KitchenRepository.kt src/test/kotlin/kotlinbook/KitchenRepositoryTest.kt
  git commit -m "feat: add kitchen persistence"
  ```

### Task 3: Inventory Service and API

**Files:**
- Create: `src/main/kotlin/kotlinbook/kitchen/KitchenService.kt`
- Create: `src/main/kotlin/kotlinbook/web/KitchenRoutes.kt`
- Modify: `src/main/kotlin/kotlinbook/Ktor.kt`
- Test: `src/test/kotlin/kotlinbook/KitchenInventoryServiceTest.kt`
- Test: `src/test/kotlin/kotlinbook/KitchenApiTest.kt`

**Interfaces:**
```kotlin
data class KitchenStockInput(
    val name: String? = null,
    val category: String? = null,
    val essential: Boolean? = null,
    val lowOrOut: Boolean? = null
)

fun createStockItem(
    tx: TransactionalSession,
    actorId: Long,
    input: KitchenStockInput
): Either<KitchenError, KitchenStockItem>

fun updateStockItem(
    tx: TransactionalSession,
    actorId: Long,
    stockItemId: Long,
    input: KitchenStockInput
): Either<KitchenError, KitchenStockItem>

fun deleteStockItem(
    tx: TransactionalSession,
    stockItemId: Long
): Either<KitchenError, Unit>
```

**Endpoints:**
- `GET/POST /api/kitchen/inventory`
- `PATCH/DELETE /api/kitchen/inventory/{id}`

- [ ] **Step 1: Write failing tests**
  - Validate blank, multiline, over-120-character names and over-80-character categories.
  - Normalise `"  Whole   Milk "` to key `"whole milk"` and reject duplicate stock names.
  - Essential + low/out creates one automatic current entry.
  - Non-essential + low/out creates no entry.
  - Promoting a low/out item to essential auto-adds; demoting retains a removable manual entry.
  - Editing stock mirrors name/category/essential onto its current entry.
  - Rename collision with another current entry returns `Conflict`.
  - Marking low/out -> in-stock removes even a ticked current entry.
  - Deleting stock removes every current entry, including ticked essentials.
  - Anonymous/Non-whitelisted/Whitelisted inventory GET returns 401/403/200 respectively.
- [ ] **Step 2: Verify failure**

  Run:
  ```bash
  JAVA_HOME=/tmp/opencode/jdk17 PATH=/tmp/opencode/jdk17/bin:$PATH ./gradlew test --tests "kotlinbook.KitchenInventoryServiceTest" --tests "kotlinbook.KitchenApiTest"
  ```
  Expected: FAIL because service/routes are absent.

- [ ] **Step 3: Implement inventory workflows**
  - Use Arrow `Either` with validation, not-found, conflict, and forbidden errors.
  - Synchronise linked current snapshots inside each transaction.
  - Centralise `ensureEssentialEntry` for later completion reuse.
  - Register routes through `kitchenWebResponseDb/Tx`.
- [ ] **Step 4: Verify pass**

  Run Step 2’s command and Task 2 tests; expected: PASS.

- [ ] **Step 5: Commit**
  ```bash
  git add src/main/kotlin/kotlinbook/kitchen src/main/kotlin/kotlinbook/web/KitchenRoutes.kt src/main/kotlin/kotlinbook/Ktor.kt src/test/kotlin/kotlinbook/KitchenInventoryServiceTest.kt src/test/kotlin/kotlinbook/KitchenApiTest.kt
  git commit -m "feat: add kitchen inventory API"
  ```

### Task 4: Shopping Entries, Suggestions, and History API

**Files:**
- Modify: `src/main/kotlin/kotlinbook/kitchen/KitchenService.kt`
- Modify: `src/main/kotlin/kotlinbook/web/KitchenRoutes.kt`
- Test: `src/test/kotlin/kotlinbook/ShoppingListServiceTest.kt`
- Extend: `src/test/kotlin/kotlinbook/KitchenApiTest.kt`

**Interfaces:**
```kotlin
data class KitchenEntryInput(
    val name: String? = null,
    val category: String? = null,
    val stockItemId: Long? = null
)

fun addShoppingEntry(
    tx: TransactionalSession,
    actorId: Long,
    input: KitchenEntryInput
): Either<KitchenError, KitchenShoppingEntry>

fun setShoppingEntryBought(
    tx: TransactionalSession,
    actorId: Long,
    entryId: Long,
    bought: Boolean
): Either<KitchenError, KitchenShoppingEntry>

fun removeShoppingEntry(
    tx: TransactionalSession,
    entryId: Long
): Either<KitchenError, Unit>
```

**Endpoints:**
- `GET /api/kitchen/shopping-lists/current`
- `POST /api/kitchen/shopping-lists/current/entries`
- `PATCH/DELETE /api/kitchen/shopping-entries/{entryId}`
- `GET /api/kitchen/shopping-lists/completed`
- `GET /api/kitchen/shopping-lists/{id}`

- [ ] **Step 1: Write failing tests**
  - Manual arbitrary addition creates no stock.
  - Matching stock overrides typed category/default essential values.
  - Duplicate add returns the existing entry without changing bought state.
  - Low/out non-essentials appear as suggestions only when absent from the current list.
  - Accepting a suggestion creates a linked removable entry.
  - Removing it restores the suggestion.
  - Essential removal returns 403; non-essential ticked removal succeeds.
  - Bought state persists without changing stock.
  - History returns completed lists newest first and excludes the current list.
- [ ] **Step 2: Verify failure**

  Run:
  ```bash
  JAVA_HOME=/tmp/opencode/jdk17 PATH=/tmp/opencode/jdk17/bin:$PATH ./gradlew test --tests "kotlinbook.ShoppingListServiceTest" --tests "kotlinbook.KitchenApiTest"
  ```
  Expected: FAIL on missing operations/routes.

- [ ] **Step 3: Implement entry and history workflows**
  - Require exactly one of `stockItemId` or `name`.
  - Default new manual categories to `Other`.
  - Derive remove permission from the effective essential state.
  - Restrict bought/removal mutations to entries on the current list.
- [ ] **Step 4: Verify pass**

  Run Step 2’s command; expected: PASS.

- [ ] **Step 5: Commit**
  ```bash
  git add src/main/kotlin/kotlinbook/kitchen/KitchenService.kt src/main/kotlin/kotlinbook/web/KitchenRoutes.kt src/test/kotlin/kotlinbook/ShoppingListServiceTest.kt src/test/kotlin/kotlinbook/KitchenApiTest.kt
  git commit -m "feat: add shared shopping list API"
  ```

### Task 5: Transactional Shopping Completion

**Files:**
- Modify: `src/main/kotlin/kotlinbook/kitchen/KitchenService.kt`
- Modify: `src/main/kotlin/kotlinbook/web/KitchenRoutes.kt`
- Test: `src/test/kotlin/kotlinbook/ShoppingCompletionTest.kt`
- Test: `src/test/kotlin/kotlinbook/ShoppingCompletionConcurrencyTest.kt`

**Interface:**
```kotlin
fun completeShoppingList(
    tx: TransactionalSession,
    actorId: Long,
    listId: Long
): Either<KitchenError, ShoppingListView>
```

**Endpoint:** `POST /api/kitchen/shopping-lists/{listId}/complete`

- [ ] **Step 1: Write failing tests**
  - Bought linked items return to stock.
  - Bought unmatched items become non-essential, in-stock stock records.
  - Unticked manual and essential entries carry into a new list unchecked.
  - Archived entries retain their original values and bought states.
  - New low/out essentials reconcile to exactly one automatic entry.
  - Non-essential low/out items remain suggestions.
  - Empty completion and completion of an archived/stale list return 409.
  - Archived entry mutation returns 409.
  - Deleted ticked stock is not recreated.
  - Two threads completing the same list produce one success and one conflict, with no lost entries.
- [ ] **Step 2: Verify failure**

  Run:
  ```bash
  JAVA_HOME=/tmp/opencode/jdk17 PATH=/tmp/opencode/jdk17/bin:$PATH ./gradlew test --tests "kotlinbook.ShoppingCompletionTest" --tests "kotlinbook.ShoppingCompletionConcurrencyTest"
  ```
  Expected: FAIL because completion is absent.

- [ ] **Step 3: Implement atomic completion**
  - Lock the requested list only while `current_slot=1`.
  - Process bought entries, archive old rows, create the new current list, copy unticked rows, then reconcile essentials.
  - Never move original entry rows away from the archived list.
  - Rely on normalised-name uniqueness to merge concurrent stock creation safely.
- [ ] **Step 4: Verify pass**

  Run Step 2’s command plus all Kitchen service tests; expected: PASS.

- [ ] **Step 5: Commit**
  ```bash
  git add src/main/kotlin/kotlinbook/kitchen/KitchenService.kt src/main/kotlin/kotlinbook/web/KitchenRoutes.kt src/test/kotlin/kotlinbook/ShoppingCompletionTest.kt src/test/kotlin/kotlinbook/ShoppingCompletionConcurrencyTest.kt
  git commit -m "feat: complete shopping lists transactionally"
  ```

### Task 6: Markdown and CSV Exports

**Files:**
- Create: `src/main/kotlin/kotlinbook/kitchen/KitchenExport.kt`
- Modify: `src/main/kotlin/kotlinbook/web/response/TextWebResponse.kt`
- Modify: `src/main/kotlin/kotlinbook/web/handlers.kt`
- Modify: `src/main/kotlin/kotlinbook/web/KitchenRoutes.kt`
- Test: `src/test/kotlin/kotlinbook/KitchenExportTest.kt`
- Extend: `src/test/kotlin/kotlinbook/WebResponseTest.kt`

**Interfaces:**
```kotlin
fun shoppingListMarkdown(list: KitchenShoppingList): String
fun shoppingListCsv(list: KitchenShoppingList): String
```

**Endpoint:** `GET /api/kitchen/shopping-lists/{id}/export?format=markdown|csv`

- [ ] **Step 1: Write failing tests**
  - Markdown contains dated heading, Essential/Other sections, and exact `- [ ]`/`- [x]` states.
  - CSV escapes commas, quotes, and CRLF correctly.
  - Markdown metacharacters cannot break checklist rows.
  - Suggestions are excluded.
  - Responses use `text/markdown` or `text/csv`, UTF-8, and attachment filenames.
  - Unsupported formats return 400; existing `TextWebResponse` behaviour remains unchanged.
- [ ] **Step 2: Verify failure**

  Run:
  ```bash
  JAVA_HOME=/tmp/opencode/jdk17 PATH=/tmp/opencode/jdk17/bin:$PATH ./gradlew test --tests "kotlinbook.KitchenExportTest" --tests "kotlinbook.WebResponseTest"
  ```
  Expected: FAIL because formatters/export route are absent.

- [ ] **Step 3: Implement exports**
  - Add an optional content-type property to `TextWebResponse`.
  - Generate exports from persisted list data, not frontend-only state.
  - Sort deterministically by essential section, category, then name.
- [ ] **Step 4: Verify pass**

  Run Step 2’s command; expected: PASS.

- [ ] **Step 5: Commit**
  ```bash
  git add src/main/kotlin/kotlinbook/kitchen/KitchenExport.kt src/main/kotlin/kotlinbook/web/response/TextWebResponse.kt src/main/kotlin/kotlinbook/web/handlers.kt src/main/kotlin/kotlinbook/web/KitchenRoutes.kt src/test/kotlin/kotlinbook/KitchenExportTest.kt src/test/kotlin/kotlinbook/WebResponseTest.kt
  git commit -m "feat: export kitchen shopping lists"
  ```

### Task 7: Frontend Access, Test Setup, and Kitchen Data Layer

**Files:**
- Modify: `frontend/package.json` and lockfile
- Create: `frontend/vitest.config.js`
- Create: `frontend/src/test/setup.js`
- Modify: `frontend/src/components/ProtectedRoute.jsx`
- Modify: `frontend/src/components/Navbar.jsx`
- Modify: `frontend/src/App.jsx`
- Create: `frontend/src/lib/kitchen/api.js`
- Create: `frontend/src/context/KitchenContext.jsx`
- Create: `frontend/src/pages/kitchen/KitchenLayout.jsx`
- Test corresponding `.test.js/.test.jsx` files

**Interfaces:**
```javascript
<ProtectedRoute requireKitchen={true}>...</ProtectedRoute>

const {
  inventory,
  currentList,
  suggestions,
  history,
  loading,
  error,
  refreshInventory,
  refreshCurrentList,
  refreshHistory,
  saveStockItem,
  deleteStockItem,
  addShoppingEntry,
  setEntryBought,
  removeEntry,
  completeList,
  getShoppingList
} = useKitchen()
```

- [ ] **Step 1: Write failing tests**
  - Unauthenticated Kitchen navigation redirects to login.
  - Authenticated non-whitelisted users see access denied.
  - Whitelisted users render the Kitchen outlet and navigation link.
  - API wrappers include credentials, JSON bodies, and surface status/message errors.
  - Context mutations refresh inventory and current-list state so automatic entries appear without reload.
- [ ] **Step 2: Verify failure**
  ```bash
  cd frontend
  npm test -- src/components/ProtectedRoute.test.jsx src/context/KitchenContext.test.jsx
  ```
  Expected: FAIL because test setup/Kitchen modules are absent.

- [ ] **Step 3: Implement frontend foundation**
  - Add Vitest, jsdom, Testing Library, and `npm test`.
  - Add whitelist-aware route behaviour and conditional Navbar link.
  - Register nested `/kitchen/inventory`, `/shopping`, `/history`, `/history/:listId`, and `/print/:listId` routes.
  - Implement all API wrappers and context actions against Tasks 1–6.
- [ ] **Step 4: Verify pass**

  Run Step 2’s tests plus Navbar/API tests; expected: PASS.

- [ ] **Step 5: Commit**
  ```bash
  git add frontend
  git commit -m "feat: add kitchen frontend foundation"
  ```

### Task 8: Inventory Frontend

**Files:**
- Create: `frontend/src/pages/kitchen/KitchenInventoryPage.jsx`
- Create: `frontend/src/pages/kitchen/StockItemForm.jsx`
- Create: `frontend/src/pages/kitchen/kitchen.css`
- Test: `frontend/src/pages/kitchen/KitchenInventoryPage.test.jsx`

- [ ] **Step 1: Write failing tests**
  - Items render grouped by category and blank categories appear under Other.
  - Search matches names and categories case-insensitively.
  - Essential low/out rows receive the red treatment; non-essential low/out rows receive grey treatment.
  - Add/edit submits all four stock fields.
  - Existing categories are offered without preventing new labels.
  - Delete requires confirmation and calls `deleteStockItem`.
- [ ] **Step 2: Verify failure**
  ```bash
  cd frontend
  npm test -- src/pages/kitchen/KitchenInventoryPage.test.jsx
  ```
  Expected: FAIL because the page does not exist.

- [ ] **Step 3: Implement inventory UI**
  - Consume `useKitchen`; do not introduce a second data store.
  - Provide responsive add/edit/delete controls and accessible state labels in addition to colour.
  - Refresh current-list state after stock mutations.
- [ ] **Step 4: Verify pass**

  Run Step 2’s command, frontend lint, and context tests; expected: PASS.

- [ ] **Step 5: Commit**
  ```bash
  git add frontend/src/pages/kitchen
  git commit -m "feat: add kitchen inventory interface"
  ```

### Task 9: Current Shopping-List Frontend

**Files:**
- Create: `frontend/src/pages/kitchen/ShoppingListPage.jsx`
- Create: `frontend/src/pages/kitchen/ShoppingEntryList.jsx`
- Create: `frontend/src/pages/kitchen/ShoppingSuggestions.jsx`
- Modify: `frontend/src/pages/kitchen/kitchen.css`
- Test: `frontend/src/pages/kitchen/ShoppingListPage.test.jsx`

- [ ] **Step 1: Write failing tests**
  - Actual entries and suggestions render in separate sections.
  - Arbitrary add supports name and optional category.
  - Accept suggestion calls `addShoppingEntry({stockItemId})`.
  - Checkbox changes persist through `setEntryBought`.
  - Essential entries have no remove button; non-essentials do.
  - Complete calls `completeList(currentList.id)` and disables while empty/in flight.
  - API errors are shown without losing local input.
- [ ] **Step 2: Verify failure**
  ```bash
  cd frontend
  npm test -- src/pages/kitchen/ShoppingListPage.test.jsx
  ```
  Expected: FAIL because components are absent.

- [ ] **Step 3: Implement shopping UI**
  - Clearly label essential versus optional items and bought state.
  - Keep suggestions outside the actual list.
  - Refresh inventory and current-list state after completion.
  - Make touch targets and list layout usable on mobile.
- [ ] **Step 4: Verify pass**

  Run Step 2’s command plus all frontend tests; expected: PASS.

- [ ] **Step 5: Commit**
  ```bash
  git add frontend/src/pages/kitchen
  git commit -m "feat: add shared shopping list interface"
  ```

### Task 10: History, Export/Print UI, and Full Verification

**Files:**
- Create: `frontend/src/pages/kitchen/ShoppingHistoryPage.jsx`
- Create: `frontend/src/pages/kitchen/ShoppingListDetailPage.jsx`
- Create: `frontend/src/pages/kitchen/KitchenPrintPage.jsx`
- Create: `frontend/src/pages/kitchen/ExportButtons.jsx`
- Modify: `frontend/src/pages/kitchen/kitchen.css`
- Test corresponding frontend test files

- [ ] **Step 1: Write failing tests**
  - History renders completed lists newest first.
  - Current and archived detail views expose Markdown copy/download, CSV download, and print actions.
  - Archived views render no mutation controls.
  - Clipboard export fetches server Markdown and handles clipboard failure visibly.
  - Print view excludes suggestions and displays bought states.
- [ ] **Step 2: Verify failure**
  ```bash
  cd frontend
  npm test -- src/pages/kitchen/ShoppingHistoryPage.test.jsx src/pages/kitchen/ExportButtons.test.jsx
  ```
  Expected: FAIL because components are absent.

- [ ] **Step 3: Implement history and exports**
  - Use normal same-origin links for `.md`/`.csv` downloads.
  - Use Clipboard API for Markdown copy.
  - Add print CSS hiding navigation/forms and showing only the checklist.
  - Trigger printing through `window.print`; do not add a PDF dependency.
- [ ] **Step 4: Run automated verification**
  ```bash
  JAVA_HOME=/tmp/opencode/jdk17 PATH=/tmp/opencode/jdk17/bin:$PATH ./gradlew test
  cd frontend
  npm test
  npm run lint
  npm run build
  cd ..
  JAVA_HOME=/tmp/opencode/jdk17 PATH=/tmp/opencode/jdk17/bin:$PATH ./gradlew shadowJar
  ```
  Expected: all tests pass, no lint errors, both frontend and production JAR builds succeed.

- [ ] **Step 5: Verify the running workflow**
  - Sign in locally as the whitelisted seed user.
  - Check direct anonymous/non-whitelisted API rejection.
  - Add low/out essential and non-essential items; verify automatic entry versus suggestion.
  - Add an arbitrary item, tick purchases, leave one item unticked, and complete shopping.
  - Verify stock creation/restocking, carry-forward, and immutable history.
  - Check Markdown, CSV, and print output at desktop and mobile widths.

- [ ] **Step 6: Commit**
  ```bash
  git add frontend
  git commit -m "feat: add kitchen history and print exports"
  ```
