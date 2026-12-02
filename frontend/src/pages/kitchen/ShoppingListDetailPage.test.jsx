import { beforeEach, describe, expect, it, vi } from "vitest"
import { fireEvent, render, screen } from "@testing-library/react"
import { MemoryRouter, Route, Routes } from "react-router-dom"
import { useKitchen } from "../../context/KitchenContext"
import ShoppingListDetailPage from "./ShoppingListDetailPage"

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
  bought: true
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
  bought: false
}

const archivedList = {
  id: 42,
  current: false,
  createdAt: "2026-12-01T10:00:00Z",
  completedAt: "2026-12-01T17:30:00Z",
  entries: [milkEntry, breadEntry]
}

const currentList = {
  id: 42,
  current: true,
  createdAt: "2026-12-02T08:00:00Z",
  completedAt: null,
  entries: [milkEntry, breadEntry]
}

function stubPrint() {
  const print = vi.fn()
  Object.defineProperty(window, "print", {
    configurable: true,
    value: print
  })
  return print
}

function renderDetail({
  listId = "42",
  list = archivedList,
  rejectWith = null
} = {}) {
  const getShoppingList = vi.fn(() =>
    rejectWith != null
      ? Promise.reject(rejectWith)
      : Promise.resolve(list)
  )
  useKitchen.mockReturnValue({ getShoppingList })

  render(
    <MemoryRouter initialEntries={[`/kitchen/history/${listId}`]}>
      <Routes>
        <Route
          path="/kitchen/history/:listId"
          element={<ShoppingListDetailPage />}
        />
      </Routes>
    </MemoryRouter>
  )

  return { getShoppingList }
}

describe("ShoppingListDetailPage", () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it("renders the archived checklist read-only with export and print actions", async () => {
    const { getShoppingList } = renderDetail({ list: archivedList })

    expect(
      await screen.findByRole("heading", { name: "Completed shopping list" })
    ).toBeInTheDocument()
    expect(getShoppingList).toHaveBeenCalledWith("42")

    expect(screen.getByText("Milk")).toBeInTheDocument()
    expect(screen.getByText("Bread")).toBeInTheDocument()
    expect(screen.getByText("Bought")).toBeInTheDocument()
    expect(screen.getByText("Not bought")).toBeInTheDocument()

    expect(
      screen.getByRole("link", { name: "Download Markdown" })
    ).toHaveAttribute(
      "href",
      "/api/kitchen/shopping-lists/42/export?format=markdown"
    )
    expect(screen.getByRole("link", { name: "Download CSV" })).toHaveAttribute(
      "href",
      "/api/kitchen/shopping-lists/42/export?format=csv"
    )

    const print = stubPrint()
    fireEvent.click(screen.getByRole("button", { name: "Print" }))
    expect(print).toHaveBeenCalledTimes(1)
  })

  it("renders no mutation controls for archived lists", async () => {
    renderDetail({ list: archivedList })

    await screen.findByRole("heading", { name: "Completed shopping list" })

    expect(screen.queryByRole("checkbox")).not.toBeInTheDocument()
    expect(screen.queryByRole("textbox")).not.toBeInTheDocument()
    expect(document.querySelector("form")).toBeNull()
    expect(
      screen.queryByRole("region", { name: "Suggestions" })
    ).not.toBeInTheDocument()
    expect(screen.queryByText("Suggestions")).not.toBeInTheDocument()

    const buttons = screen.getAllByRole("button")
    expect(buttons.map((button) => button.textContent).sort()).toEqual([
      "Copy Markdown",
      "Print"
    ])
  })

  it("supports the current list with the same read-only export and print actions", async () => {
    renderDetail({ list: currentList })

    expect(
      await screen.findByRole("heading", { name: "Current shopping list" })
    ).toBeInTheDocument()

    expect(
      screen.getByRole("link", { name: "Download Markdown" })
    ).toBeInTheDocument()
    expect(screen.getByRole("link", { name: "Download CSV" })).toBeInTheDocument()
    expect(screen.getByRole("button", { name: "Copy Markdown" })).toBeInTheDocument()
    expect(screen.getByRole("button", { name: "Print" })).toBeInTheDocument()
    expect(
      screen.getByRole("link", { name: "Open shopping list" })
    ).toHaveAttribute("href", "/kitchen/shopping")
    expect(screen.queryByRole("checkbox")).not.toBeInTheDocument()
    expect(document.querySelector("form")).toBeNull()
  })

  it("links to the dedicated print view and back to history", async () => {
    renderDetail({ list: archivedList })

    await screen.findByRole("heading", { name: "Completed shopping list" })

    expect(
      screen.getByRole("link", { name: "Open print view" })
    ).toHaveAttribute("href", "/kitchen/print/42")
    expect(screen.getByRole("link", { name: "Back to history" })).toHaveAttribute(
      "href",
      "/kitchen/history"
    )
  })

  it("shows an error when the list cannot be loaded", async () => {
    renderDetail({
      rejectWith: new Error("Shopping list not found")
    })

    expect(await screen.findByRole("alert")).toHaveTextContent(
      /shopping list not found/i
    )
  })
})
