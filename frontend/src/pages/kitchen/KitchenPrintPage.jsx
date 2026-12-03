import { useEffect, useState } from "react"
import { Link, useParams } from "react-router-dom"
import { useKitchen } from "../../context/KitchenContext"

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

function PrintRow({ entry }) {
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

function PrintGroup({ title, entries }) {
  if (entries.length === 0) {
    return null
  }

  return (
    <section
      className="kitchen-print-group"
      aria-label={`${title} items`}
    >
      <h3>{title}</h3>
      <ul className="kitchen-checklist">
        {entries.map((entry) => (
          <PrintRow entry={entry} key={entry.id} />
        ))}
      </ul>
    </section>
  )
}

function KitchenPrintPage() {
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
  const essential = entries.filter((entry) => entry.essential)
  const other = entries.filter((entry) => !entry.essential)

  return (
    <section className="kitchen-print">
      <div className="kitchen-print-toolbar kitchen-no-print">
        <button
          className="export-action"
          type="button"
          onClick={() => window.print()}
        >
          Print this list
        </button>
        <Link className="stock-cancel" to={`/kitchen/history/${listId}`}>
          Back to list
        </Link>
      </div>

      <header className="kitchen-print-header">
        <h2>Shopping list</h2>
        {list != null && (
          <p className="kitchen-print-meta">
            {list.current
              ? `Created ${formatDate(list.createdAt)}`
              : `Completed ${formatDate(
                  list.completedAt ?? list.createdAt
                )}`}
          </p>
        )}
      </header>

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
        <>
          <PrintGroup title="Essential" entries={essential} />
          <PrintGroup title="Other" entries={other} />
        </>
      )}
    </section>
  )
}

export default KitchenPrintPage
