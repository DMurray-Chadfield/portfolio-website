import { beforeEach, describe, expect, it, vi } from "vitest"
import { render, screen } from "@testing-library/react"
import { MemoryRouter } from "react-router-dom"
import Navbar from "./Navbar"
import { useAuth } from "../context/AuthContext"

vi.mock("../context/AuthContext", () => ({
  useAuth: vi.fn()
}))

function renderNavbar(user) {
  useAuth.mockReturnValue({ user, logout: vi.fn() })

  return render(
    <MemoryRouter>
      <Navbar />
    </MemoryRouter>
  )
}

describe("Navbar Kitchen link", () => {
  beforeEach(() => {
    useAuth.mockReset()
  })

  it("hides the Kitchen link from anonymous visitors", () => {
    renderNavbar(null)

    expect(screen.queryByRole("link", { name: "Kitchen" })).not.toBeInTheDocument()
    expect(screen.getByRole("link", { name: "Login" })).toBeInTheDocument()
    expect(screen.getByRole("link", { name: "Sign up" })).toHaveAttribute(
      "href",
      "/signup"
    )
  })

  it("hides the Kitchen link from authenticated users without Kitchen access", () => {
    renderNavbar({ email: "user@example.com", canAccessKitchen: false })

    expect(screen.queryByRole("link", { name: "Kitchen" })).not.toBeInTheDocument()
    expect(screen.getByRole("link", { name: "Profile" })).toBeInTheDocument()
    expect(
      screen.queryByRole("link", { name: "Sign up" })
    ).not.toBeInTheDocument()
  })

  it("shows the Kitchen link to whitelisted users", () => {
    renderNavbar({ email: "kitchen@example.com", canAccessKitchen: true })

    expect(screen.getByRole("link", { name: "Kitchen" })).toHaveAttribute(
      "href",
      "/kitchen/inventory"
    )
  })
})
