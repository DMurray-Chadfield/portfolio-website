import { beforeEach, describe, expect, it, vi } from "vitest"
import { render, screen, within } from "@testing-library/react"
import { MemoryRouter } from "react-router-dom"
import { useKitchen } from "../../context/KitchenContext"
import ShoppingHistoryPage from "./ShoppingHistoryPage"

vi.mock("../../context/KitchenContext", () => ({
  useKitchen: vi.fn()
}))

const olderList = {
  id: 7,
  current: false,
  createdAt: "2026-11-15T09:00:00Z",
  completedAt: "2026-11-20T18:30:00Z",
  entries: [
    {
      id: 71,
      listId: 7,
      stockItemId: 1,
      name: "Milk",
      nameKey: "milk",
      category: "Dairy",
      essential: true,
      source: "ESSENTIAL",
      bought: true
    }
  ]
}

const newerList = {
  id: 9,
  current: false,
  createdAt: "2026-12-01T10:00:00Z",
  completedAt: "2026-12-01T17:30:00Z",
  entries: [
    {
      id: 91,
      listId: 9,
      stockItemId: 2,
      name: "Bread",
      nameKey: "bread",
      category: "Bakery",
      essential: false,
      source: "MANUAL",
      bought: true
    },
    {
      id: 92,
      listId: 9,
      stockItemId: null,
      name: "Batteries",
      nameKey: "batteries",
      category: "Other",
      essential: false,
      source: "MANUAL",
      bought: false
    }
  ]
}

const currentList = {
  id: 42,
  current: true,
  createdAt: "2026-12-02T08:00:00Z",
  completedAt: null,
  entries: [
    {
      id: 421,
      listId: 42,
      stockItemId: null,
      name: "Apples",
      nameKey: "apples",
      category: "Produce",
      essential: false,
      source: "MANUAL",
      bought: false
    }
  ]
}

function formatDate(iso) {
  return new Date(iso).toLocaleDateString(undefined, {
    year: "numeric",
    month: "short",
    day: "numeric"
  })
}

function renderPage({
  history = [],
  current = null,
  error = null
} = {}) {
  useKitchen.mockReturnValue({
    history,
    currentList: current,
    error
  })

  render(
    <MemoryRouter initialEntries={["/kitchen/history"]}>
      <ShoppingHistoryPage />
    </MemoryRouter>
  )
}

describe("ShoppingHistoryPage", () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it("renders completed lists newest first", () => {
    renderPage({ history: [olderList, newerList] })

    const links = screen.getAllByRole("link", { name: "View list" })
    expect(links.map((link) => link.getAttribute("href"))).toEqual([
      "/kitchen/history/9",
      "/kitchen/history/7"
    ])
  })

  it("summarises each completed list with its date and counts", () => {
    renderPage({ history: [olderList, newerList] })

    const newerRow = screen
      .getByText(formatDate(newerList.completedAt))
      .closest("li")
    expect(within(newerRow).getByText("2 items")).toBeInTheDocument()
    expect(within(newerRow).getByText("1 bought")).toBeInTheDocument()

    const olderRow = screen
      .getByText(formatDate(olderList.completedAt))
      .closest("li")
    expect(within(olderRow).getByText("1 item")).toBeInTheDocument()
    expect(within(olderRow).getByText("1 bought")).toBeInTheDocument()
  })

  it("lists the current list separately with a link to its details", () => {
    renderPage({ history: [newerList], current: currentList })

    expect(screen.getByText("In progress")).toBeInTheDocument()
    expect(
      screen.getByRole("link", { name: "View current list" })
    ).toHaveAttribute("href", "/kitchen/history/42")
    expect(
      screen.getAllByRole("link", { name: "View list" }).map((link) =>
        link.getAttribute("href")
      )
    ).toEqual(["/kitchen/history/9"])
  })

  it("shows an empty state when nothing is complete", () => {
    renderPage({ history: [], current: null })

    expect(screen.getByText("No completed lists yet.")).toBeInTheDocument()
  })

  it("shows context errors", () => {
    renderPage({ error: "Could not load the history" })

    expect(screen.getByRole("alert")).toHaveTextContent(
      "Could not load the history"
    )
  })
})
