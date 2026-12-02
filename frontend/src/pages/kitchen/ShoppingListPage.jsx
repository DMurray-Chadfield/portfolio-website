import { useState } from "react"
import { useKitchen } from "../../context/KitchenContext"
import ExportButtons from "./ExportButtons"
import ShoppingEntryList from "./ShoppingEntryList"
import ShoppingSuggestions from "./ShoppingSuggestions"

function messageFor(error, fallback) {
  return error instanceof Error && error.message ? error.message : fallback
}

function ShoppingListPage() {
  const {
    currentList,
    suggestions,
    loading,
    error,
    addShoppingEntry,
    setEntryBought,
    removeEntry,
    completeList
  } = useKitchen()
  const [name, setName] = useState("")
  const [category, setCategory] = useState("")
  const [adding, setAdding] = useState(false)
  const [completing, setCompleting] = useState(false)
  const [busyEntryIds, setBusyEntryIds] = useState(() => new Set())
  const [acceptingId, setAcceptingId] = useState(null)
  const [pageError, setPageError] = useState(null)

  const entries = currentList?.entries ?? []
  const canComplete = entries.length > 0 && !completing
  const displayedError = pageError ?? error

  function markEntryBusy(entryId, busy) {
    setBusyEntryIds((previous) => {
      const next = new Set(previous)
      if (busy) {
        next.add(entryId)
      } else {
        next.delete(entryId)
      }
      return next
    })
  }

  async function handleAdd(event) {
    event.preventDefault()
    const trimmedName = name.trim()

    if (trimmedName === "") {
      return
    }

    const input = { name: trimmedName }
    const trimmedCategory = category.trim()
    if (trimmedCategory !== "") {
      input.category = trimmedCategory
    }

    setPageError(null)
    setAdding(true)

    try {
      await addShoppingEntry(input)
      setName("")
      setCategory("")
    } catch (addError) {
      setPageError(messageFor(addError, "Could not add the entry"))
    } finally {
      setAdding(false)
    }
  }

  async function handleAccept(item) {
    setPageError(null)
    setAcceptingId(item.id)

    try {
      await addShoppingEntry({ stockItemId: item.id })
    } catch (acceptError) {
      setPageError(
        messageFor(acceptError, "Could not add the suggestion to the list")
      )
    } finally {
      setAcceptingId(null)
    }
  }

  async function handleToggleBought(entry, bought) {
    setPageError(null)
    markEntryBusy(entry.id, true)

    try {
      await setEntryBought(entry.id, bought)
    } catch (toggleError) {
      setPageError(
        messageFor(toggleError, "Could not update the bought state")
      )
    } finally {
      markEntryBusy(entry.id, false)
    }
  }

  async function handleRemove(entry) {
    setPageError(null)
    markEntryBusy(entry.id, true)

    try {
      await removeEntry(entry.id)
    } catch (removeError) {
      setPageError(messageFor(removeError, "Could not remove the entry"))
    } finally {
      markEntryBusy(entry.id, false)
    }
  }

  async function handleComplete() {
    if (currentList == null || entries.length === 0 || completing) {
      return
    }

    setPageError(null)
    setCompleting(true)

    try {
      await completeList(currentList.id)
    } catch (completeError) {
      setPageError(messageFor(completeError, "Could not complete the list"))
    } finally {
      setCompleting(false)
    }
  }

  return (
    <section className="kitchen-shopping">
      <header className="kitchen-shopping-header">
        <p className="eyebrow">Shared shopping</p>
        <h2>Shopping list</h2>
        <p className="kitchen-inventory-subtitle">
          Tick what has been bought, add anything else, then complete the list
          when the shop is done.
        </p>
      </header>

      {displayedError && (
        <p className="form-error" role="alert">
          {displayedError}
        </p>
      )}

      <div className="kitchen-shopping-layout">
        <ShoppingEntryList
          entries={entries}
          loading={loading && currentList == null}
          busyEntryIds={busyEntryIds}
          onToggleBought={handleToggleBought}
          onRemove={handleRemove}
        />

        <div className="kitchen-shopping-side">
          <form className="stock-form shopping-add-form" onSubmit={handleAdd}>
            <h3 className="stock-form-title">Add anything</h3>
            <p className="shopping-section-note">
              Add an item directly, even when it is not in the inventory.
            </p>

            <label className="stock-field-label" htmlFor="shopping-entry-name">
              Item name
            </label>
            <input
              id="shopping-entry-name"
              className="stock-input"
              type="text"
              value={name}
              onChange={(event) => setName(event.target.value)}
              placeholder="Apples, batteries, dish soap"
              required
            />

            <label
              className="stock-field-label"
              htmlFor="shopping-entry-category"
            >
              Category (optional)
            </label>
            <input
              id="shopping-entry-category"
              className="stock-input"
              type="text"
              value={category}
              onChange={(event) => setCategory(event.target.value)}
              placeholder="Produce, Pantry, Other"
            />

            <button
              className="stock-submit shopping-submit"
              type="submit"
              disabled={adding}
            >
              {adding ? "Adding..." : "Add to list"}
            </button>
          </form>

          <ShoppingSuggestions
            suggestions={suggestions}
            acceptingId={acceptingId}
            onAccept={handleAccept}
          />

          {currentList != null && <ExportButtons listId={currentList.id} />}

          <section
            className="stock-group shopping-complete-panel"
            aria-label="Complete shopping list"
          >
            <h3 className="stock-group-title">Finish</h3>
            <p className="shopping-section-note">
              Bought items are restocked. Unbought items carry over to the next
              list.
            </p>
            <button
              className="shopping-complete"
              type="button"
              disabled={!canComplete}
              onClick={handleComplete}
            >
              {completing ? "Completing..." : "Complete list"}
            </button>
          </section>
        </div>
      </div>
    </section>
  )
}

export default ShoppingListPage
