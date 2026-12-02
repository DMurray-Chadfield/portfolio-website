import { Link } from "react-router-dom"
import { useKitchen } from "../../context/KitchenContext"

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

function completedMoment(list) {
  const stamp = list.completedAt ?? list.createdAt
  const parsed = stamp ? Date.parse(stamp) : NaN
  return Number.isNaN(parsed) ? 0 : parsed
}

function newestFirst(lists) {
  return [...lists].sort((a, b) => {
    const byDate = completedMoment(b) - completedMoment(a)
    return byDate !== 0 ? byDate : (b.id ?? 0) - (a.id ?? 0)
  })
}

function boughtCount(list) {
  return (list.entries ?? []).filter((entry) => entry.bought).length
}

function itemCountText(count) {
  return `${count} ${count === 1 ? "item" : "items"}`
}

function HistoryRow({ list }) {
  const entries = list.entries ?? []
  const completedAt = list.completedAt ?? list.createdAt

  return (
    <li className="kitchen-history-item">
      <div className="kitchen-history-info">
        <time className="kitchen-history-date" dateTime={completedAt ?? ""}>
          {formatDate(completedAt)}
        </time>
        <div className="kitchen-history-meta">
          <span>{itemCountText(entries.length)}</span>
          <span>{boughtCount(list)} bought</span>
        </div>
      </div>
      <Link className="shopping-action" to={`/kitchen/history/${list.id}`}>
        View list
      </Link>
    </li>
  )
}

function ShoppingHistoryPage() {
  const { history, currentList, error } = useKitchen()
  const completed = newestFirst(history ?? [])
  const currentEntries = currentList?.entries ?? []

  return (
    <section className="kitchen-history">
      <header className="kitchen-history-header">
        <p className="eyebrow">Shared shopping</p>
        <h2>Shopping history</h2>
        <p className="kitchen-inventory-subtitle">
          Completed shopping runs, newest first. Open a list to review, export,
          or print it.
        </p>
      </header>

      {error && (
        <p className="form-error" role="alert">
          {error}
        </p>
      )}

      {currentList != null && (
        <section
          className="stock-group kitchen-history-current"
          aria-label="Current list"
        >
          <div className="shopping-section-head">
            <h3 className="stock-group-title">Current list</h3>
            <span className="stock-badge stock-badge-stocked">In progress</span>
          </div>
          <p className="shopping-section-note">
            Created {formatDate(currentList.createdAt)} ·{" "}
            {itemCountText(currentEntries.length)} on the list
          </p>
          <Link
            className="shopping-action"
            to={`/kitchen/history/${currentList.id}`}
          >
            View current list
          </Link>
        </section>
      )}

      <section className="stock-group" aria-label="Completed lists">
        <div className="shopping-section-head">
          <h3 className="stock-group-title">Completed lists</h3>
          <span className="shopping-count">
            {completed.length} completed
          </span>
        </div>

        {completed.length === 0 ? (
          <p className="kitchen-empty">No completed lists yet.</p>
        ) : (
          <ul className="kitchen-history-list">
            {completed.map((list) => (
              <HistoryRow list={list} key={list.id} />
            ))}
          </ul>
        )}
      </section>
    </section>
  )
}

export default ShoppingHistoryPage
