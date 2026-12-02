import { beforeEach, describe, expect, it, vi } from "vitest"
import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
  within
} from "@testing-library/react"
import { useKitchen } from "../../context/KitchenContext"
import ShoppingListPage from "./ShoppingListPage"

vi.mock("../../context/KitchenContext", () => ({
  useKitchen: vi.fn()
}))

const milkEntry = {
  id: 11,
  listId: 42,
  stockItemId: 1,
  name: "Milk",
  nameKey: "milk",
  category: "Dairy",
  essential: true,
  source: "ESSENTIAL",
  bought: false
}

const breadEntry = {
  id: 12,
  listId: 42,
  stockItemId: null,
  name: "Bread",
  nameKey: "bread",
  category: "Bakery",
  essential: false,
  source: "MANUAL",
  bought: true
}

const currentList = {
  id: 42,
  current: true,
  createdAt: "2026-12-01T10:00:00Z",
  completedAt: null,
  entries: [milkEntry, breadEntry]
}

const cheeseSuggestion = {
  id: 5,
  name: "Cheese",
  nameKey: "cheese",
  category: "Dairy",
  essential: false,
  lowOrOut: true
}

const defaultSuggestions = [cheeseSuggestion]

function renderPage({
  list = currentList,
  suggestions = defaultSuggestions,
  loading = false,
  error = null,
  addShoppingEntry = vi.fn().mockResolvedValue({}),
  setEntryBought = vi.fn().mockResolvedValue({}),
  removeEntry = vi.fn().mockResolvedValue(undefined),
  completeList = vi.fn().mockResolvedValue({})
} = {}) {
  useKitchen.mockReturnValue({
    currentList: list,
    suggestions,
    loading,
    error,
    addShoppingEntry,
    setEntryBought,
    removeEntry,
    completeList
  })

  render(<ShoppingListPage />)

  return {
    addShoppingEntry,
    setEntryBought,
    removeEntry,
    completeList
  }
}

describe("ShoppingListPage", () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it("renders actual entries and suggestions in separate sections", () => {
    renderPage()

    const entries = screen.getByRole("region", { name: "Shopping entries" })
    const suggestions = screen.getByRole("region", { name: "Suggestions" })

    expect(within(entries).getByText("Milk")).toBeInTheDocument()
    expect(within(entries).getByText("Bread")).toBeInTheDocument()
    expect(within(entries).queryByText("Cheese")).not.toBeInTheDocument()

    expect(within(suggestions).getByText("Cheese")).toBeInTheDocument()
    expect(within(suggestions).queryByText("Milk")).not.toBeInTheDocument()
    expect(
      within(suggestions).queryByRole("checkbox")
    ).not.toBeInTheDocument()
    expect(
      within(suggestions).queryByRole("button", { name: /Remove/ })
    ).not.toBeInTheDocument()
  })

  it("labels essential and optional entries and shows bought state", () => {
    renderPage()

    const milkRow = screen.getByText("Milk").closest("li")
    const breadRow = screen.getByText("Bread").closest("li")

    expect(within(milkRow).getByText("Essential")).toBeInTheDocument()
    expect(within(milkRow).getByText("Not bought")).toBeInTheDocument()
    expect(within(milkRow).getByText("Dairy")).toBeInTheDocument()

    expect(within(breadRow).getByText("Optional")).toBeInTheDocument()
    expect(within(breadRow).getByText("Bought")).toBeInTheDocument()
    expect(within(breadRow).getByText("Bakery")).toBeInTheDocument()
    expect(breadRow).toHaveClass("shopping-entry-bought")
  })

  it("adds arbitrary entries with an optional category", async () => {
    const { addShoppingEntry } = renderPage()

    const name = screen.getByLabelText("Item name")
    const category = screen.getByLabelText("Category (optional)")

    fireEvent.change(name, { target: { value: "  Apples " } })
    fireEvent.change(category, { target: { value: " Produce " } })
    fireEvent.click(screen.getByRole("button", { name: "Add to list" }))

    await waitFor(() =>
      expect(addShoppingEntry).toHaveBeenCalledWith({
        name: "Apples",
        category: "Produce"
      })
    )
    await waitFor(() => expect(name).toHaveValue(""))
    expect(category).toHaveValue("")

    fireEvent.change(name, { target: { value: "Batteries" } })
    fireEvent.click(screen.getByRole("button", { name: "Add to list" }))

    await waitFor(() =>
      expect(addShoppingEntry).toHaveBeenLastCalledWith({ name: "Batteries" })
    )
  })

  it("accepts a suggestion by stock item id", async () => {
    const { addShoppingEntry } = renderPage()

    fireEvent.click(
      screen.getByRole("button", { name: "Add Cheese to the list" })
    )

    await waitFor(() =>
      expect(addShoppingEntry).toHaveBeenCalledWith({
        stockItemId: cheeseSuggestion.id
      })
    )
  })

  it("persists bought state through setEntryBought", async () => {
    const { setEntryBought } = renderPage()

    const milkCheckbox = screen.getByRole("checkbox", {
      name: "Mark Milk as bought"
    })
    const breadCheckbox = screen.getByRole("checkbox", {
      name: "Mark Bread as bought"
    })

    expect(milkCheckbox).not.toBeChecked()
    expect(breadCheckbox).toBeChecked()

    fireEvent.click(milkCheckbox)
    await waitFor(() =>
      expect(setEntryBought).toHaveBeenCalledWith(milkEntry.id, true)
    )

    fireEvent.click(breadCheckbox)
    await waitFor(() =>
      expect(setEntryBought).toHaveBeenLastCalledWith(breadEntry.id, false)
    )
  })

  it("only offers removal for non-essential entries", async () => {
    const { removeEntry } = renderPage()

    expect(
      screen.queryByRole("button", { name: "Remove Milk" })
    ).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole("button", { name: "Remove Bread" }))

    await waitFor(() =>
      expect(removeEntry).toHaveBeenCalledWith(breadEntry.id)
    )
  })

  it("offers Markdown, CSV and print actions for the current list", () => {
    renderPage()

    const exports = screen.getByRole("region", { name: "Export and print" })

    expect(
      within(exports).getByRole("button", { name: "Copy Markdown" })
    ).toBeInTheDocument()
    expect(
      within(exports).getByRole("link", { name: "Download Markdown" })
    ).toHaveAttribute(
      "href",
      `/api/kitchen/shopping-lists/${currentList.id}/export?format=markdown`
    )
    expect(
      within(exports).getByRole("link", { name: "Download CSV" })
    ).toHaveAttribute(
      "href",
      `/api/kitchen/shopping-lists/${currentList.id}/export?format=csv`
    )
    expect(
      within(exports).getByRole("button", { name: "Print" })
    ).toBeInTheDocument()
  })

  it("keeps completion disabled while the list is empty", () => {
    renderPage({
      list: { ...currentList, entries: [] },
      suggestions: []
    })

    expect(screen.getByText("Nothing needed yet.")).toBeInTheDocument()
    expect(
      screen.getByRole("button", { name: "Complete list" })
    ).toBeDisabled()
  })

  it("completes the current list and disables while in flight", async () => {
    let finish
    const completeList = vi.fn(
      () =>
        new Promise((resolve) => {
          finish = resolve
        })
    )
    renderPage({ completeList })

    const button = screen.getByRole("button", { name: "Complete list" })
    expect(button).toBeEnabled()

    fireEvent.click(button)

    await waitFor(() =>
      expect(completeList).toHaveBeenCalledWith(currentList.id)
    )
    expect(
      screen.getByRole("button", { name: "Completing..." })
    ).toBeDisabled()

    await act(async () => {
      finish({})
    })

    await waitFor(() =>
      expect(screen.getByRole("button", { name: "Complete list" })).toBeEnabled()
    )
  })

  it("shows add errors without losing local input", async () => {
    const addShoppingEntry = vi
      .fn()
      .mockRejectedValue(new Error("Could not add the entry"))
    renderPage({ addShoppingEntry, suggestions: [] })

    const name = screen.getByLabelText("Item name")
    const category = screen.getByLabelText("Category (optional)")

    fireEvent.change(name, { target: { value: "Apples" } })
    fireEvent.change(category, { target: { value: "Produce" } })
    fireEvent.click(screen.getByRole("button", { name: "Add to list" }))

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Could not add the entry"
    )
    expect(name).toHaveValue("Apples")
    expect(category).toHaveValue("Produce")
    expect(
      screen.getByRole("button", { name: "Add to list" })
    ).toBeEnabled()
  })

  it("shows context errors and keeps completion available after a failure", async () => {
    const completeList = vi
      .fn()
      .mockRejectedValue(new Error("Could not complete the list"))
    renderPage({ completeList, error: "Could not load the list" })

    expect(screen.getByRole("alert")).toHaveTextContent(
      "Could not load the list"
    )

    fireEvent.click(screen.getByRole("button", { name: "Complete list" }))

    await waitFor(() =>
      expect(screen.getByRole("alert")).toHaveTextContent(
        "Could not complete the list"
      )
    )
    expect(
      screen.getByRole("button", { name: "Complete list" })
    ).toBeEnabled()
  })
})
