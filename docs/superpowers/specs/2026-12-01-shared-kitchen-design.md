# Shared Kitchen Inventory and Shopping Lists

## Intent

Add a private Kitchen section for the site owner and their wife to manage one shared household inventory and shopping list together. Stock is deliberately low effort: no quantities, units, or thresholds, only category, an essential flag, and a binary low/out flag. Essentials running low automatically reach the shopping list; non-essentials are only suggested. Stable stock IDs and normalised names must leave room for recipe suggestions later.

## Goals

- One shared inventory and shopping-list workspace for all authorised users.
- Existing encrypted-cookie login plus a server-configured email whitelist.
- Backend enforcement on every Kitchen API, not merely hidden frontend links.
- Grouped, searchable inventory with editable category labels.
- One current shared shopping list plus immutable completed-list history.
- Low/out essentials automatically added once to the current list.
- Low/out non-essentials greyed in inventory and offered as optional suggestions.
- Arbitrary manual shopping entries that become non-essential stock when bought.
- Unticked entries carry into the next current list on completion.
- Markdown, CSV, and print-friendly exports, with browser print/save-as-PDF.

## Non-goals

Quantities, units, thresholds, expiry, barcodes, notifications, live sync, multiple current lists, recipe suggestions, recipe schema, whitelist admin UI, category-management UI, generated PDFs, public sharing, per-user ownership, or websocket updates.

## Anti-goals

- Stock tracking must not become burdensome.
- Hiding the page without protecting APIs is unacceptable.
- Duplicate stock items or current-list entries must not accumulate.
- Completion must never lose unticked items or rewrite archived history.
- Suggestions must never silently become mandatory entries.

## Approach

Use the existing React 18/React Router SPA, Ktor 2.1.2 API, Gson, Kotliquery, Flyway common migrations, H2 locally and in tests, and PostgreSQL in production. Browser-only storage cannot synchronise two users; a separate service is unnecessary.

The selected whitelist approach is configuration rather than a database role. Production reads `KOTLINBOOK_KITCHEN_WHITELIST`, trims and case-folds entries, and denies everyone when empty. Changes require restart/redeployment. `/api/me` gains `canAccessKitchen`; React hides the Kitchen navigation and protects `/kitchen`; every Kitchen API returns 401 without a session and 403 for a logged-in non-whitelisted user.

## Inventory

Stock items have a stable ID, display name, normalised unique name key, editable category, `essential`, and `lowOrOut`, plus timestamps and optional actor IDs. Blank categories become `Other`. Existing category labels are suggestions; there is no category-management screen.

- Essential and low/out: red/highlighted and automatically in the current list.
- Non-essential and low/out: greyed and shown as a suggestion.
- In stock: normal, with no automatic entry or suggestion.

Users can add, edit, and delete stock. Editing a linked stock item mirrors name/category/essential into its current entry; a name collision is rejected. Moving low/out back to in-stock removes its current entry. Deleting stock removes all its current entries, including ticked ones, after confirmation; archived entries keep snapshots and a null stock link. Deleting is the explicit exception to essential entries being non-removable.

## Current list and completion

There is always one logical current list, enforced by the database. Lists are identified by timestamps. Entries contain a list ID, nullable stock link, name/category/essential snapshots, source, bought state, and audit fields. One normalised name is allowed per list.

Manual addition takes a name and optional category. A matching stock item supplies its category and essential flag. Suggestions remain derived, not persisted, and are hidden when the stock item already has a current entry. Accepting a suggestion creates a linked removable entry; removing it restores the suggestion. Essential entries cannot be removed. Non-essentials can be removed even when ticked, and then will not be bought into stock.

Bought checkboxes persist immediately but do not alter stock until completion. Completion is one transaction that:

1. Marks bought linked stock back in stock.
2. Creates non-essential in-stock records for bought unmatched entries.
3. Archives the list and its entries unchanged.
4. Copies unticked entries into a new current list, unchecked.
5. Reconciles every still-low/out essential to exactly one automatic entry.
6. Keeps low/out non-essentials as suggestions only.

The endpoint includes the list ID so a stale or concurrent second completion returns 409. Empty lists cannot be completed.

## UI and exports

Protected `/kitchen` routes provide Inventory, Current list, and History. Current-list UI separates entries from suggestions, supports adding, ticking, removing, completion, and exports. History is read-only. Styling matches the existing site and works on phones and in print.

Exports cover current and archived lists and exclude suggestions:

- Markdown: dated heading, Essential and Other sections, `- [ ]`/`- [x]`, clipboard copy and `.md` download.
- CSV: escaped name, category, essential, and bought values.
- Print view: checklist only, using the browser's print/save-as-PDF.

## Future recipes

Stable stock IDs and normalised names suffice for this release. Do not build recipe tables, ingredient taxonomies, units, or matching APIs. Future suggestions should treat only in-stock items as available.

## Verification

Cover whitelist parsing and API access, stock transitions, automatic essentials, suggestion-only non-essentials, duplicate handling, deletion, completion/carry-forward, archived immutability, concurrency, and export escaping. Add focused frontend tests for access and key list interactions. Finish with Gradle tests, frontend tests/lint/build, shadow JAR, and a running-app workflow check.
