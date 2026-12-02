import { beforeEach, describe, expect, it, vi } from "vitest"
import { fireEvent, render, screen } from "@testing-library/react"
import { MemoryRouter, Route, Routes } from "react-router-dom"
import { useKitchen } from "../../context/KitchenContext"
import KitchenPrintPage from "./KitchenPrintPage"

vi.mock("../../context/KitchenContext", () => ({
  useKitchen: vi.fn()
}))

const printList = {
  id: 42,
  current: false,
  createdAt: "2026-12-01T10:00:00Z",
  completedAt: "2026-12-01T17:30:00Z",
  entries: [
    {
      id: 11,
      listId: 42,
      stockItemId: 1,
      name: "Milk",
      nameKey: "milk",
      category: "Dairy",
      essential: true,
      source: "ESSENTIAL",
      bought: true
    },
    {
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
  ]
}

function stubPrint() {
  const print = vi.fn()
  Object.defineProperty(window, "print", {
    configurable: true,
    value: print
  })
  return print
}

function renderPrint({
  listId = "42",
  list = printList,
  rejectWith = null
} = {}) {
  const getShoppingList = vi.fn(() =>
    rejectWith != null
      ? Promise.reject(rejectWith)
      : Promise.resolve(list)
  )
  useKitchen.mockReturnValue({ getShoppingList })

  const result = render(
    <MemoryRouter initialEntries={[`/kitchen/print/${listId}`]}>
      <Routes>
        <Route path="/kitchen/print/:listId" element={<KitchenPrintPage />} />
      </Routes>
    </MemoryRouter>
  )

  return { getShoppingList, ...result }
}

describe("KitchenPrintPage", () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it("renders the checklist with bought states and no suggestions, forms, or navigation", async () => {
    const { container } = renderPrint()

    expect(
      await screen.findByRole("heading", { name: "Shopping list" })
    ).toBeInTheDocument()

    expect(screen.getByRole("heading", { name: "Essential" })).toBeInTheDocument()
    expect(screen.getByRole("heading", { name: "Other" })).toBeInTheDocument()

    expect(screen.getByText("Milk")).toBeInTheDocument()
    expect(screen.getByText("Bread")).toBeInTheDocument()
    expect(screen.getByText("Bought")).toBeInTheDocument()
    expect(screen.getByText("Not bought")).toBeInTheDocument()

    expect(screen.queryByText(/suggestion/i)).not.toBeInTheDocument()
    expect(container.querySelector("form")).toBeNull()
    expect(screen.queryByRole("checkbox")).not.toBeInTheDocument()
    expect(screen.queryByRole("textbox")).not.toBeInTheDocument()
    expect(screen.queryByRole("navigation")).not.toBeInTheDocument()
  })

  it("prints through window.print and links back to the list", async () => {
    renderPrint()

    const print = stubPrint()
    fireEvent.click(
      await screen.findByRole("button", { name: "Print this list" })
    )

    expect(print).toHaveBeenCalledTimes(1)
    expect(screen.getByRole("link", { name: "Back to list" })).toHaveAttribute(
      "href",
      "/kitchen/history/42"
    )
  })

  it("shows an error when the list cannot be loaded", async () => {
    renderPrint({ rejectWith: new Error("Shopping list not found") })

    expect(await screen.findByRole("alert")).toHaveTextContent(
      /shopping list not found/i
    )
  })
})
