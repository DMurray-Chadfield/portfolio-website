import { useEffect, useState } from "react"
import { Link, useParams } from "react-router-dom"
import { useKitchen } from "../../context/KitchenContext"
import ExportButtons from "./ExportButtons"

function messageFor(error, fallback) {
  return error instanceof Error && error.message ? error.message : fallback
}

function formatDate(iso) {
  if (!iso) {
    return ""
  }

  const parsed = new Date(iso)
  if (Number.isNaN(parsed.getTime())) {
    return ""
  }

  return parsed.toLocaleDateString(undefined, {
    year: "numeric",
    month: "short",
    day: "numeric"
  })
}

function ChecklistRow({ entry }) {
  return (
    <li
      className={`kitchen-checklist-row${
        entry.bought ? " kitchen-checklist-row-bought" : ""
      }`}
    >
      <span className="kitchen-checklist-mark" aria-hidden="true">
        {entry.bought ? "✓" : "☐"}
      </span>
      <span className="kitchen-checklist-info">
        <span className="kitchen-checklist-name">{entry.name}</span>
        <span className="shopping-entry-meta">
          <span
            className={`stock-badge ${
              entry.essential
                ? "stock-badge-essential"
                : "stock-badge-optional"
            }`}
          >
            {entry.essential ? "Essential" : "Optional"}
          </span>
          <span className="shopping-entry-category">
            {entry.category?.trim() || "Other"}
          </span>
          <span className="shopping-bought-state">
            {entry.bought ? "Bought" : "Not bought"}
          </span>
        </span>
      </span>
    </li>
  )
}

function ShoppingListDetailPage() {
  const { getShoppingList } = useKitchen()
  const { listId } = useParams()
  const [list, setList] = useState(null)
  const [pageError, setPageError] = useState(null)

  useEffect(() => {
    let active = true
    setList(null)
    setPageError(null)

    getShoppingList(listId)
      .then((nextList) => {
        if (!active) {
          return
        }
        if (nextList == null) {
          setPageError("Shopping list not found.")
        } else {
          setList(nextList)
        }
      })
      .catch((loadError) => {
        if (active) {
          setPageError(
            messageFor(loadError, "Could not load the shopping list")
          )
        }
      })

    return () => {
      active = false
    }
  }, [getShoppingList, listId])

  const entries = list?.entries ?? []

  return (
    <section className="kitchen-detail">
      <header className="kitchen-detail-header">
        <p className="eyebrow">Shared shopping</p>
        <h2>
          {list == null
            ? "Shopping list"
            : list.current
              ? "Current shopping list"
              : "Completed shopping list"}
        </h2>
        {list != null && (
          <p className="kitchen-inventory-subtitle">
            {list.current
              ? `Created ${formatDate(list.createdAt)}`
              : `Completed ${formatDate(
                  list.completedAt ?? list.createdAt
                )}`}
          </p>
        )}
        <p className="shopping-section-note">
          Read-only view. Nothing can be changed here.
        </p>
      </header>

      <section className="stock-group" aria-label="Checklist">
        <div className="shopping-section-head">
          <h3 className="stock-group-title">Checklist</h3>
          <span className="shopping-count">{itemCountText(entries)}</span>
        </div>

        {pageError ? (
          <p className="form-error" role="alert">
            {pageError}
          </p>
        ) : list == null ? (
          <p className="kitchen-empty" role="status">
            Loading shopping list...
          </p>
        ) : entries.length === 0 ? (
          <p className="kitchen-empty">Nothing on this list.</p>
        ) : (
          <ul className="kitchen-checklist">
            {entries.map((entry) => (
              <ChecklistRow entry={entry} key={entry.id} />
            ))}
          </ul>
        )}
      </section>

      {list != null && <ExportButtons listId={list.id} />}

      <div className="kitchen-detail-links kitchen-no-print">
        {list?.current && (
          <Link className="shopping-action" to="/kitchen/shopping">
            Open shopping list
          </Link>
        )}
        <Link className="shopping-action" to={`/kitchen/print/${listId}`}>
          Open print view
        </Link>
        <Link className="shopping-action" to="/kitchen/history">
          Back to history
        </Link>
      </div>
    </section>
  )
}

function itemCountText(entries) {
  return `${entries.length} ${entries.length === 1 ? "item" : "items"}`
}

export default ShoppingListDetailPage
