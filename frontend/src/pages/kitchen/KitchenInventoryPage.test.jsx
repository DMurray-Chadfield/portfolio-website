import { beforeEach, describe, expect, it, vi } from "vitest"
import {
  fireEvent,
  render,
  screen,
  waitFor,
  within
} from "@testing-library/react"
import { useKitchen } from "../../context/KitchenContext"
import KitchenInventoryPage from "./KitchenInventoryPage"

vi.mock("../../context/KitchenContext", () => ({
  useKitchen: vi.fn()
}))

const milk = {
  id: 1,
  name: "Milk",
  nameKey: "milk",
  category: "Dairy",
  essential: true,
  lowOrOut: true
}

const bread = {
  id: 2,
  name: "Bread",
  nameKey: "bread",
  category: "Bakery",
  essential: false,
  lowOrOut: true
}

const salt = {
  id: 3,
  name: "Salt",
  nameKey: "salt",
  category: "",
  essential: false,
  lowOrOut: false
}

const rice = {
  id: 4,
  name: "Rice",
  nameKey: "rice",
  category: "Pantry",
  essential: true,
  lowOrOut: false
}

const defaultInventory = [milk, bread, salt, rice]

function renderPage({
  inventory = defaultInventory,
  loading = false,
  error = null
} = {}) {
  const saveStockItem = vi.fn().mockResolvedValue({})
  const deleteStockItem = vi.fn().mockResolvedValue(undefined)

  useKitchen.mockReturnValue({
    inventory,
    loading,
    error,
    saveStockItem,
    deleteStockItem
  })

  render(<KitchenInventoryPage />)

  return { saveStockItem, deleteStockItem }
}

describe("KitchenInventoryPage", () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it("groups stock by category and shows blank categories under Other", () => {
    renderPage()

    expect(
      within(screen.getByRole("region", { name: "Dairy" })).getByText("Milk")
    ).toBeInTheDocument()
    expect(
      within(screen.getByRole("region", { name: "Bakery" })).getByText("Bread")
    ).toBeInTheDocument()
    expect(
      within(screen.getByRole("region", { name: "Other" })).getByText("Salt")
    ).toBeInTheDocument()
  })

  it("searches item names and categories case-insensitively", () => {
    renderPage()
    const search = screen.getByLabelText("Search inventory")

    fireEvent.change(search, { target: { value: "MILK" } })

    expect(screen.getByText("Milk")).toBeInTheDocument()
    expect(screen.queryByText("Bread")).not.toBeInTheDocument()

    fireEvent.change(search, { target: { value: "bakery" } })

    expect(screen.getByText("Bread")).toBeInTheDocument()
    expect(screen.queryByText("Milk")).not.toBeInTheDocument()

    fireEvent.change(search, { target: { value: "OTHER" } })

    expect(screen.getByText("Salt")).toBeInTheDocument()
    expect(screen.queryByText("Bread")).not.toBeInTheDocument()

    fireEvent.change(search, { target: { value: "missing" } })

    expect(
      screen.getByText("No stock items match your search.")
    ).toBeInTheDocument()
  })

  it("marks essential and optional low or out rows with colour and text", () => {
    renderPage()

    const milkRow = screen.getByText("Milk").closest("li")
    const breadRow = screen.getByText("Bread").closest("li")

    expect(milkRow).toHaveClass("stock-row-low-essential")
    expect(within(milkRow).getByText("Essential")).toBeInTheDocument()
    expect(within(milkRow).getByText("Low or out")).toBeInTheDocument()

    expect(breadRow).toHaveClass("stock-row-low-optional")
    expect(within(breadRow).getByText("Optional")).toBeInTheDocument()
    expect(within(breadRow).getByText("Low or out")).toBeInTheDocument()
  })

  it("submits all stock fields when adding and editing", async () => {
    const { saveStockItem } = renderPage()

    fireEvent.change(screen.getByLabelText("Name"), {
      target: { value: "Eggs" }
    })
    fireEvent.change(screen.getByLabelText("Category"), {
      target: { value: "Dairy" }
    })
    fireEvent.click(screen.getByLabelText("Essential"))
    fireEvent.click(screen.getByLabelText("Low or out"))
    fireEvent.click(screen.getByRole("button", { name: "Add item" }))

    await waitFor(() =>
      expect(saveStockItem).toHaveBeenCalledWith({
        name: "Eggs",
        category: "Dairy",
        essential: true,
        lowOrOut: true
      })
    )

    fireEvent.click(screen.getByRole("button", { name: "Edit Milk" }))
    expect(screen.getByLabelText("Name")).toHaveValue("Milk")

    fireEvent.change(screen.getByLabelText("Name"), {
      target: { value: "Whole milk" }
    })
    fireEvent.change(screen.getByLabelText("Category"), {
      target: { value: "Dairy & eggs" }
    })
    fireEvent.click(screen.getByLabelText("Essential"))
    fireEvent.click(screen.getByRole("button", { name: "Save item" }))

    await waitFor(() =>
      expect(saveStockItem).toHaveBeenLastCalledWith({
        id: 1,
        name: "Whole milk",
        category: "Dairy & eggs",
        essential: false,
        lowOrOut: true
      })
    )
  })

  it("offers existing categories without preventing new labels", async () => {
    const { saveStockItem } = renderPage()
    const category = screen.getByLabelText("Category")
    const listId = category.getAttribute("list")
    const options = Array.from(
      document.querySelectorAll(`#${listId} option`)
    ).map((option) => option.value)

    expect(options).toEqual(["Bakery", "Dairy", "Pantry"])

    fireEvent.change(screen.getByLabelText("Name"), {
      target: { value: "Frozen peas" }
    })
    fireEvent.change(category, { target: { value: "Frozen" } })
    fireEvent.click(screen.getByRole("button", { name: "Add item" }))

    await waitFor(() =>
      expect(saveStockItem).toHaveBeenCalledWith({
        name: "Frozen peas",
        category: "Frozen",
        essential: false,
        lowOrOut: false
      })
    )
  })

  it("requires confirmation before deleting a stock item", async () => {
    const { deleteStockItem } = renderPage()

    fireEvent.click(screen.getByRole("button", { name: "Delete Milk" }))

    expect(deleteStockItem).not.toHaveBeenCalled()
    expect(screen.getByText("Delete Milk?")).toBeInTheDocument()

    fireEvent.click(screen.getByRole("button", { name: "Cancel" }))

    expect(deleteStockItem).not.toHaveBeenCalled()
    expect(screen.queryByText("Delete Milk?")).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole("button", { name: "Delete Milk" }))
    fireEvent.click(screen.getByRole("button", { name: "Confirm delete" }))

    await waitFor(() =>
      expect(deleteStockItem).toHaveBeenCalledWith(milk.id)
    )
  })

  it("toggles low or out from the inventory row with the full stock payload", async () => {
    const { saveStockItem } = renderPage()
    const toggle = screen.getByRole("checkbox", {
      name: "Mark Rice as low or out"
    })

    expect(toggle).not.toBeChecked()
    fireEvent.click(toggle)

    await waitFor(() =>
      expect(saveStockItem).toHaveBeenCalledWith({
        id: rice.id,
        name: "Rice",
        category: "Pantry",
        essential: true,
        lowOrOut: true
      })
    )
  })

  it("guards a row toggle against double submission", async () => {
    const { saveStockItem } = renderPage()
    let resolveSave
    saveStockItem.mockReturnValue(
      new Promise((resolve) => {
        resolveSave = resolve
      })
    )

    fireEvent.click(
      screen.getByRole("checkbox", { name: "Mark Rice as low or out" })
    )

    const toggle = screen.getByRole("checkbox", {
      name: "Mark Rice as low or out"
    })
    expect(toggle).toBeDisabled()

    fireEvent.click(toggle)
    expect(saveStockItem).toHaveBeenCalledTimes(1)

    resolveSave({})
    await waitFor(() => expect(toggle).not.toBeDisabled())
  })

  it("keeps the list visible and reports row toggle errors", async () => {
    const { saveStockItem } = renderPage()
    saveStockItem.mockRejectedValueOnce(new Error("Could not update stock"))

    fireEvent.click(
      screen.getByRole("checkbox", { name: "Mark Rice as low or out" })
    )

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Could not update stock"
    )
    expect(screen.getByText("Rice")).toBeInTheDocument()
  })

  it("returns from edit to an empty add form", () => {
    renderPage()

    fireEvent.click(screen.getByRole("button", { name: "Edit Milk" }))

    const editForm = screen
      .getByRole("heading", { name: "Edit stock item" })
      .closest("form")
    fireEvent.change(within(editForm).getByLabelText("Name"), {
      target: { value: "Changed milk" }
    })

    fireEvent.click(
      screen.getByRole("button", { name: "Back to add item" })
    )

    const addForm = screen
      .getByRole("heading", { name: "Add stock item" })
      .closest("form")
    expect(within(addForm).getByLabelText("Name")).toHaveValue("")
    expect(within(addForm).getByLabelText("Category")).toHaveValue("")
    expect(within(addForm).getByLabelText("Essential")).not.toBeChecked()
    expect(within(addForm).getByLabelText("Low or out")).not.toBeChecked()
    expect(
      screen.queryByRole("button", { name: "Back to add item" })
    ).not.toBeInTheDocument()
  })

  it("scrolls the form into view when editing starts", () => {
    const scrollIntoView = vi.fn()
    const original = HTMLElement.prototype.scrollIntoView
    HTMLElement.prototype.scrollIntoView = scrollIntoView

    try {
      renderPage()
      fireEvent.click(screen.getByRole("button", { name: "Edit Milk" }))

      expect(scrollIntoView).toHaveBeenCalledWith({
        behavior: "smooth",
        block: "start"
      })
    } finally {
      if (original) {
        HTMLElement.prototype.scrollIntoView = original
      } else {
        delete HTMLElement.prototype.scrollIntoView
      }
    }
  })

  it("shows an empty inventory message", () => {
    renderPage({ inventory: [] })

    expect(screen.getByText("No stock items yet.")).toBeInTheDocument()
  })
})
