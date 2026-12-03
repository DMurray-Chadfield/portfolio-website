import { beforeEach, describe, expect, it, vi } from "vitest"
import { render, screen } from "@testing-library/react"
import { MemoryRouter, Route, Routes } from "react-router-dom"
import ProtectedRoute from "./ProtectedRoute"
import { useAuth } from "../context/AuthContext"

vi.mock("../context/AuthContext", () => ({
  useAuth: vi.fn()
}))

function renderKitchenRoute({ user, isLoading = false }) {
  useAuth.mockReturnValue({ user, isLoading })

  return render(
    <MemoryRouter initialEntries={["/kitchen/inventory"]}>
      <Routes>
        <Route path="/login" element={<p>Login screen</p>} />
        <Route
          path="/kitchen/inventory"
          element={
            <ProtectedRoute requireKitchen={true}>
              <p>Kitchen content</p>
            </ProtectedRoute>
          }
        />
      </Routes>
    </MemoryRouter>
  )
}

describe("ProtectedRoute Kitchen access", () => {
  beforeEach(() => {
    useAuth.mockReset()
  })

  it("redirects unauthenticated visitors to login", async () => {
    renderKitchenRoute({ user: null })

    expect(await screen.findByText("Login screen")).toBeInTheDocument()
    expect(screen.queryByText("Kitchen content")).not.toBeInTheDocument()
  })

  it("shows access denied to authenticated users outside the whitelist", () => {
    renderKitchenRoute({
      user: { email: "user@example.com", canAccessKitchen: false }
    })

    expect(screen.getByRole("heading", { name: /access denied/i })).toBeInTheDocument()
    expect(screen.queryByText("Kitchen content")).not.toBeInTheDocument()
  })

  it("renders children for whitelisted users", () => {
    renderKitchenRoute({
      user: { email: "kitchen@example.com", canAccessKitchen: true }
    })

    expect(screen.getByText("Kitchen content")).toBeInTheDocument()
    expect(screen.queryByRole("heading", { name: /access denied/i })).not.toBeInTheDocument()
  })

  it("keeps ordinary protected routes open to authenticated users without Kitchen access", () => {
    useAuth.mockReturnValue({
      user: { email: "user@example.com", canAccessKitchen: false },
      isLoading: false
    })

    render(
      <MemoryRouter initialEntries={["/profile"]}>
        <Routes>
          <Route
            path="/profile"
            element={
              <ProtectedRoute>
                <p>Profile content</p>
              </ProtectedRoute>
            }
          />
        </Routes>
      </MemoryRouter>
    )

    expect(screen.getByText("Profile content")).toBeInTheDocument()
  })
})
