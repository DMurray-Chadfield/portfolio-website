import { beforeEach, describe, expect, it, vi } from "vitest"
import { render, screen } from "@testing-library/react"
import { MemoryRouter } from "react-router-dom"
import LandingPage from "./LandingPage"
import { useAuth } from "../context/AuthContext"

vi.mock("../context/AuthContext", () => ({
  useAuth: vi.fn()
}))

function renderPage(user) {
  useAuth.mockReturnValue({ user })

  render(
    <MemoryRouter>
      <LandingPage />
    </MemoryRouter>
  )
}

describe("LandingPage anonymous action", () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it("offers account creation as the anonymous primary action", () => {
    renderPage(null)

    expect(screen.getByRole("link", { name: "Create account" })).toHaveAttribute(
      "href",
      "/signup"
    )
  })
})

describe("LandingPage Kitchen tool", () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it("shows the Kitchen shortcut to whitelisted users", () => {
    renderPage({ email: "kitchen@example.com", canAccessKitchen: true })

    expect(screen.getByRole("heading", { name: "Kitchen" })).toBeInTheDocument()
    expect(
      screen.getByRole("link", { name: /Kitchen.*Open tool/i })
    ).toHaveAttribute("href", "/kitchen/inventory")
  })

  it("hides the Kitchen shortcut from authenticated users outside the whitelist", () => {
    renderPage({ email: "other@example.com", canAccessKitchen: false })

    expect(
      screen.queryByRole("heading", { name: "Kitchen" })
    ).not.toBeInTheDocument()
  })

  it("hides the Kitchen shortcut from anonymous visitors", () => {
    renderPage(null)

    expect(
      screen.queryByRole("heading", { name: "Kitchen" })
    ).not.toBeInTheDocument()
  })
})
