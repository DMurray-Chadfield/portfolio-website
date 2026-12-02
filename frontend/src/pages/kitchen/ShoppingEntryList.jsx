function categoryFor(entry) {
  return entry.category?.trim() || "Other"
}

function ShoppingEntryList({
  entries,
  loading,
  busyEntryIds,
  onToggleBought,
  onRemove
}) {
  return (
    <section
      className="stock-group shopping-entries"
      aria-label="Shopping entries"
    >
      <div className="shopping-section-head">
        <h3 className="stock-group-title">On the list</h3>
        <span className="shopping-count">
          {entries.length} {entries.length === 1 ? "item" : "items"}
        </span>
      </div>

      {loading ? (
        <p className="kitchen-empty" role="status">
          Loading shopping list...
        </p>
      ) : entries.length === 0 ? (
        <p className="kitchen-empty">Nothing needed yet.</p>
      ) : (
        <ul className="shopping-entry-list">
          {entries.map((entry) => {
            const busy = busyEntryIds.has(entry.id)

            return (
              <li
                className={`shopping-entry${
                  entry.bought ? " shopping-entry-bought" : ""
                }`}
                key={entry.id}
              >
                <label className="shopping-entry-check">
                  <input
                    type="checkbox"
                    checked={entry.bought}
                    aria-label={`Mark ${entry.name} as bought`}
                    disabled={busy}
                    onChange={(event) =>
                      onToggleBought(entry, event.target.checked)
                    }
                  />
                  <span className="shopping-entry-info">
                    <span className="shopping-entry-name">{entry.name}</span>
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
                        {categoryFor(entry)}
                      </span>
                      <span className="shopping-bought-state">
                        {entry.bought ? "Bought" : "Not bought"}
                      </span>
                    </span>
                  </span>
                </label>

                {!entry.essential && (
                  <button
                    className="shopping-action shopping-action-danger"
                    type="button"
                    aria-label={`Remove ${entry.name}`}
                    disabled={busy}
                    onClick={() => onRemove(entry)}
                  >
                    Remove
                  </button>
                )}
              </li>
            )
          })}
        </ul>
      )}
    </section>
  )
}

export default ShoppingEntryList
