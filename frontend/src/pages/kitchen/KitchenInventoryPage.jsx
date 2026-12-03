import { useRef, useState } from "react"
import { useKitchen } from "../../context/KitchenContext"
import StockItemForm from "./StockItemForm"

const OTHER_CATEGORY = "Other"

function categoryFor(item) {
  return item.category?.trim() || OTHER_CATEGORY
}

function groupInventory(items) {
  const groups = new Map()

  items.forEach((item) => {
    const category = categoryFor(item)
    const group = groups.get(category) ?? []
    group.push(item)
    groups.set(category, group)
  })

  return Array.from(groups, ([category, groupItems]) => ({
    category,
    items: [...groupItems].sort((left, right) =>
      left.name.localeCompare(right.name)
    )
  })).sort((left, right) => left.category.localeCompare(right.category))
}

function KitchenInventoryPage() {
  const {
    inventory,
    loading,
    error,
    saveStockItem,
    deleteStockItem
  } = useKitchen()
  const [query, setQuery] = useState("")
  const [editingItem, setEditingItem] = useState(null)
  const [confirmingId, setConfirmingId] = useState(null)
  const [formVersion, setFormVersion] = useState(0)
  const [saving, setSaving] = useState(false)
  const [togglingIds, setTogglingIds] = useState([])
  const [pageError, setPageError] = useState(null)
  const formRef = useRef(null)
  const togglingIdsRef = useRef(new Set())

  const needle = query.trim().toLocaleLowerCase()
  const visibleInventory = inventory.filter(
    (item) =>
      needle === "" ||
      item.name.toLocaleLowerCase().includes(needle) ||
      categoryFor(item).toLocaleLowerCase().includes(needle)
  )
  const groups = groupInventory(visibleInventory)
  const categories = Array.from(
    new Set(
      inventory
        .map((item) => item.category?.trim())
        .filter((category) => Boolean(category))
    )
  ).sort((left, right) => left.localeCompare(right))

  async function handleSubmit(fields) {
    setPageError(null)
    setSaving(true)

    try {
      await saveStockItem(
        editingItem == null ? fields : { ...fields, id: editingItem.id }
      )
      setEditingItem(null)
      setFormVersion((version) => version + 1)
    } catch (saveError) {
      setPageError(
        saveError instanceof Error
          ? saveError.message
          : "Could not save the stock item"
      )
    } finally {
      setSaving(false)
    }
  }

  async function toggleLow(item) {
    if (togglingIdsRef.current.has(item.id)) {
      return
    }

    togglingIdsRef.current.add(item.id)
    setPageError(null)
    setTogglingIds((ids) => [...ids, item.id])

    try {
      await saveStockItem({
        id: item.id,
        name: item.name,
        category: item.category ?? "",
        essential: item.essential,
        lowOrOut: !item.lowOrOut
      })
    } catch (toggleError) {
      setPageError(
        toggleError instanceof Error
          ? toggleError.message
          : "Could not update the stock item"
      )
    } finally {
      togglingIdsRef.current.delete(item.id)
      setTogglingIds((ids) => ids.filter((id) => id !== item.id))
    }
  }

  function startEditing(item) {
    setEditingItem(item)
    setConfirmingId(null)
    formRef.current?.scrollIntoView?.({
      behavior: "smooth",
      block: "start"
    })
  }

  function backToAdd() {
    setEditingItem(null)
    setFormVersion((version) => version + 1)
  }

  async function handleDelete(item) {
    setPageError(null)

    try {
      await deleteStockItem(item.id)
      setConfirmingId(null)
      if (editingItem?.id === item.id) {
        setEditingItem(null)
        setFormVersion((version) => version + 1)
      }
    } catch (deleteError) {
      setPageError(
        deleteError instanceof Error
          ? deleteError.message
          : "Could not delete the stock item"
      )
    }
  }

  return (
    <section className="kitchen-inventory">
      <header className="kitchen-inventory-header">
        <p className="eyebrow">Shared stock</p>
        <h2>Inventory</h2>
        <p className="kitchen-inventory-subtitle">
          Track what the kitchen has and what needs restocking.
        </p>
      </header>

      {error && (
        <p className="form-error" role="alert">
          {error}
        </p>
      )}
      {pageError && (
        <p className="form-error" role="alert">
          {pageError}
        </p>
      )}

      <div className="kitchen-inventory-layout">
        <div className="kitchen-inventory-main">
          <div className="stock-search">
            <label htmlFor="inventory-search">Search inventory</label>
            <input
              id="inventory-search"
              type="search"
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="Name or category"
            />
          </div>

          {loading && inventory.length === 0 ? (
            <p className="kitchen-empty" role="status">
              Loading inventory...
            </p>
          ) : groups.length === 0 ? (
            <p className="kitchen-empty">
              {inventory.length === 0
                ? "No stock items yet."
                : "No stock items match your search."}
            </p>
          ) : (
            groups.map((group) => (
              <section
                className="stock-group"
                aria-label={group.category}
                key={group.category}
              >
                <h3 className="stock-group-title">{group.category}</h3>
                <ul className="stock-list">
                  {group.items.map((item) => (
                    <li
                      className={`stock-row${
                        item.lowOrOut
                          ? item.essential
                            ? " stock-row-low-essential"
                            : " stock-row-low-optional"
                          : ""
                      }`}
                      key={item.id}
                    >
                      <div className="stock-row-info">
                        <span className="stock-row-name">{item.name}</span>
                        <span className="stock-row-meta">
                          <span
                            className={`stock-badge ${
                              item.essential
                                ? "stock-badge-essential"
                                : "stock-badge-optional"
                            }`}
                          >
                            {item.essential ? "Essential" : "Optional"}
                          </span>
                          <span
                            className={`stock-badge ${
                              item.lowOrOut
                                ? "stock-badge-low"
                                : "stock-badge-stocked"
                            }`}
                          >
                            {item.lowOrOut ? "Low or out" : "In stock"}
                          </span>
                        </span>
                      </div>
                      <div className="stock-row-actions">
                        <label className="stock-low-toggle">
                          <input
                            type="checkbox"
                            checked={item.lowOrOut}
                            aria-label={`Mark ${item.name} as low or out`}
                            disabled={togglingIds.includes(item.id)}
                            onChange={() => toggleLow(item)}
                          />
                          <span>Low</span>
                        </label>
                        <button
                          className="stock-action"
                          type="button"
                          aria-label={`Edit ${item.name}`}
                          onClick={() => startEditing(item)}
                        >
                          Edit
                        </button>
                        {confirmingId === item.id ? (
                          <span
                            className="stock-confirm"
                            role="group"
                            aria-label={`Confirm delete ${item.name}`}
                          >
                            <span className="stock-confirm-text">
                              Delete {item.name}?
                            </span>
                            <button
                              className="stock-action stock-action-danger"
                              type="button"
                              onClick={() => handleDelete(item)}
                            >
                              Confirm delete
                            </button>
                            <button
                              className="stock-action"
                              type="button"
                              onClick={() => setConfirmingId(null)}
                            >
                              Cancel
                            </button>
                          </span>
                        ) : (
                          <button
                            className="stock-action stock-action-danger"
                            type="button"
                            aria-label={`Delete ${item.name}`}
                            onClick={() => setConfirmingId(item.id)}
                          >
                            Delete
                          </button>
                        )}
                      </div>
                    </li>
                  ))}
                </ul>
              </section>
            ))
          )}
        </div>

        <StockItemForm
          key={`${editingItem?.id ?? "new"}-${formVersion}`}
          formRef={formRef}
          item={editingItem}
          categories={categories}
          onSubmit={handleSubmit}
          onBackToAdd={backToAdd}
          saving={saving}
        />
      </div>
    </section>
  )
}

export default KitchenInventoryPage
