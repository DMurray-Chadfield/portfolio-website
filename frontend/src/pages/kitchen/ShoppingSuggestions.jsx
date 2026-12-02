function categoryFor(item) {
  return item.category?.trim() || "Other"
}

function ShoppingSuggestions({ suggestions, acceptingId, onAccept }) {
  return (
    <section
      className="stock-group shopping-suggestions"
      aria-label="Suggestions"
    >
      <h3 className="stock-group-title">Suggestions</h3>
      <p className="shopping-section-note">
        Low or out optional stock that is not on the list yet.
      </p>

      {suggestions.length === 0 ? (
        <p className="kitchen-empty">No suggestions right now.</p>
      ) : (
        <ul className="shopping-suggestion-list">
          {suggestions.map((item) => (
            <li className="shopping-suggestion" key={item.id}>
              <span className="shopping-suggestion-info">
                <span className="shopping-suggestion-name">{item.name}</span>
                <span className="shopping-entry-meta">
                  <span className="stock-badge stock-badge-optional">
                    Optional
                  </span>
                  <span className="shopping-entry-category">
                    {categoryFor(item)}
                  </span>
                  <span className="shopping-bought-state">Low or out</span>
                </span>
              </span>
              <button
                className="shopping-action"
                type="button"
                aria-label={`Add ${item.name} to the list`}
                disabled={acceptingId === item.id}
                onClick={() => onAccept(item)}
              >
                Add
              </button>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}

export default ShoppingSuggestions
