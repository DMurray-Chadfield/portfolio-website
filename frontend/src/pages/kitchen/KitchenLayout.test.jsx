import { describe, expect, it } from "vitest"
import { render, screen } from "@testing-library/react"
import { MemoryRouter, Route, Routes } from "react-router-dom"
import KitchenLayout from "./KitchenLayout"

describe("KitchenLayout", () => {
  it("renders the Kitchen navigation and the nested outlet", () => {
    render(
      <MemoryRouter initialEntries={["/kitchen/inventory"]}>
        <Routes>
          <Route path="/kitchen" element={<KitchenLayout />}>
            <Route path="inventory" element={<p>Inventory page</p>} />
          </Route>
        </Routes>
      </MemoryRouter>
    )

    expect(screen.getByRole("heading", { name: "Kitchen" })).toBeInTheDocument()
    expect(screen.getByRole("navigation", { name: "Kitchen" })).toBeInTheDocument()
    expect(screen.getByRole("link", { name: "Inventory" })).toHaveAttribute(
      "href",
      "/kitchen/inventory"
    )
    expect(screen.getByRole("link", { name: "Shopping list" })).toHaveAttribute(
      "href",
      "/kitchen/shopping"
    )
    expect(screen.getByRole("link", { name: "History" })).toHaveAttribute(
      "href",
      "/kitchen/history"
    )
    expect(screen.getByText("Inventory page")).toBeInTheDocument()
  })
})
