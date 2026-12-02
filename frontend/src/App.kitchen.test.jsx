import { beforeEach, describe, expect, it, vi } from "vitest"
import { render, screen } from "@testing-library/react"
import { MemoryRouter } from "react-router-dom"
import App from "./App"
import { useAuth } from "./context/AuthContext"

vi.mock("./context/AuthContext", () => ({
  useAuth: vi.fn()
}))

vi.mock("./lib/kitchen/api", () => ({
  getInventory: vi.fn().mockResolvedValue({ success: true, inventory: [] }),
  createStockItem: vi.fn(),
  updateStockItem: vi.fn(),
  deleteStockItem: vi.fn(),
  getCurrentShoppingList: vi.fn().mockResolvedValue({
    success: true,
    list: { id: 1, current: true, entries: [] },
    suggestions: []
  }),
  addShoppingEntry: vi.fn(),
  setShoppingEntryBought: vi.fn(),
  removeShoppingEntry: vi.fn(),
  completeShoppingList: vi.fn(),
  getShoppingHistory: vi.fn().mockResolvedValue({ success: true, lists: [] }),
  getShoppingList: vi.fn()
}))

function renderAt(path) {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>
  )
}

describe("App Kitchen routes", () => {
  beforeEach(() => {
    useAuth.mockReturnValue({
      user: null,
      isLoading: false,
      login: vi.fn(),
      logout: vi.fn()
    })
  })

  it("redirects anonymous visitors from the Kitchen to login", async () => {
    renderAt("/kitchen")

    expect(await screen.findByRole("heading", { name: "Login" })).toBeInTheDocument()
  })

  it("shows access denied on the Kitchen route without whitelist access", () => {
    useAuth.mockReturnValue({
      user: { email: "user@example.com", canAccessKitchen: false },
      isLoading: false,
      login: vi.fn(),
      logout: vi.fn()
    })

    renderAt("/kitchen/inventory")

    expect(screen.getByRole("heading", { name: "Access denied" })).toBeInTheDocument()
  })

  it("renders the Kitchen shell and index inventory route for whitelisted users", async () => {
    useAuth.mockReturnValue({
      user: { email: "kitchen@example.com", canAccessKitchen: true },
      isLoading: false,
      login: vi.fn(),
      logout: vi.fn()
    })

    renderAt("/kitchen")

    expect(await screen.findByRole("heading", { name: "Kitchen" })).toBeInTheDocument()
    expect(screen.getByRole("link", { name: "Kitchen" })).toHaveAttribute(
      "href",
      "/kitchen/inventory"
    )
    expect(screen.getByRole("heading", { name: "Inventory" })).toBeInTheDocument()
    expect(await screen.findByText("No stock items yet.")).toBeInTheDocument()
  })

  it("renders the shopping list route for whitelisted users", async () => {
    useAuth.mockReturnValue({
      user: { email: "kitchen@example.com", canAccessKitchen: true },
      isLoading: false,
      login: vi.fn(),
      logout: vi.fn()
    })

    renderAt("/kitchen/shopping")

    expect(
      await screen.findByRole("heading", { name: "Shopping list" })
    ).toBeInTheDocument()
    expect(await screen.findByText("Nothing needed yet.")).toBeInTheDocument()
    expect(
      screen.getByRole("button", { name: "Complete list" })
    ).toBeDisabled()
  })
})
