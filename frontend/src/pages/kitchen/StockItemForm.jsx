import { useState } from "react"

function StockItemForm({
  item,
  categories,
  onSubmit,
  onBackToAdd,
  saving,
  formRef
}) {
  const [name, setName] = useState(item?.name ?? "")
  const [category, setCategory] = useState(item?.category ?? "")
  const [essential, setEssential] = useState(item?.essential ?? false)
  const [lowOrOut, setLowOrOut] = useState(item?.lowOrOut ?? false)
  const editing = item != null

  function handleSubmit(event) {
    event.preventDefault()
    onSubmit({
      name: name.trim(),
      category: category.trim(),
      essential,
      lowOrOut
    })
  }

  return (
    <form className="stock-form" onSubmit={handleSubmit} ref={formRef}>
      <div className="stock-form-header">
        <h3 className="stock-form-title">
          {editing ? "Edit stock item" : "Add stock item"}
        </h3>
        {editing && (
          <button
            className="stock-back"
            type="button"
            onClick={onBackToAdd}
            disabled={saving}
          >
            Back to add item
          </button>
        )}
      </div>

      <label className="stock-field-label" htmlFor="stock-name">
        Name
      </label>
      <input
        id="stock-name"
        className="stock-input"
        type="text"
        value={name}
        onChange={(event) => setName(event.target.value)}
        required
      />

      <label className="stock-field-label" htmlFor="stock-category">
        Category
      </label>
      <input
        id="stock-category"
        className="stock-input"
        type="text"
        list="stock-category-options"
        value={category}
        onChange={(event) => setCategory(event.target.value)}
        placeholder="Dairy, Pantry, Other"
      />
      <datalist id="stock-category-options">
        {categories.map((option) => (
          <option key={option} value={option} />
        ))}
      </datalist>

      <label className="stock-check">
        <input
          type="checkbox"
          checked={essential}
          onChange={(event) => setEssential(event.target.checked)}
        />
        Essential
      </label>

      <label className="stock-check">
        <input
          type="checkbox"
          checked={lowOrOut}
          onChange={(event) => setLowOrOut(event.target.checked)}
        />
        Low or out
      </label>

      <div className="stock-form-actions">
        <button className="stock-submit" type="submit" disabled={saving}>
          {editing ? "Save item" : "Add item"}
        </button>
      </div>
    </form>
  )
}

export default StockItemForm
