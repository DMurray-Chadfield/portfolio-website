import { afterEach, beforeEach, describe, expect, it, vi } from "vitest"
import { act, fireEvent, render, screen } from "@testing-library/react"
import { MemoryRouter, Route, Routes } from "react-router-dom"
import ForgotPasswordPage from "./ForgotPasswordPage"
import { useAuth } from "../context/AuthContext"
import { requestPasswordReset } from "../lib/account/api"

vi.mock("../context/AuthContext", () => ({
  useAuth: vi.fn()
}))

vi.mock("../lib/account/api", () => ({
  requestPasswordReset: vi.fn()
}))

const genericMessage =
  "If the email is eligible, account instructions will be sent."
const originalFetch = globalThis.fetch

function renderPage({ user = null, login = vi.fn(), state } = {}) {
  useAuth.mockReturnValue({ user, login })
  const entries =
    state === undefined
      ? ["/forgot-password"]
      : [{ pathname: "/forgot-password", state }]

  return render(
    <MemoryRouter initialEntries={entries}>
      <Routes>
        <Route path="/forgot-password" element={<ForgotPasswordPage />} />
        <Route path="/profile" element={<p>Profile page</p>} />
      </Routes>
    </MemoryRouter>
  )
}

function submit() {
  fireEvent.click(
    screen.getByRole("button", { name: "Send reset instructions" })
  )
}

describe("ForgotPasswordPage", () => {
  beforeEach(() => {
    vi.clearAllMocks()
    requestPasswordReset.mockReset()
    useAuth.mockReset()
  })

  afterEach(() => {
    globalThis.fetch = originalFetch
  })

  it("prefills the email from router state", () => {
    renderPage({ state: { email: "ada@example.com" } })

    expect(screen.getByLabelText("Email")).toHaveValue("ada@example.com")
  })

  it("renders the email field with login and resend verification links", () => {
    renderPage()

    expect(
      screen.getByRole("heading", { name: "Forgot password" })
    ).toBeInTheDocument()
    const email = screen.getByLabelText("Email")
    expect(email).toBeRequired()
    expect(email).toHaveAttribute("type", "email")
    expect(email).toHaveAttribute("autocomplete", "email")
    expect(screen.getByRole("link", { name: /back to login/i })).toHaveAttribute(
      "href",
      "/login"
    )
    expect(
      screen.getByRole("link", { name: /resend verification email/i })
    ).toHaveAttribute("href", "/resend-verification")
  })

  it("shows the generic account-instructions message for every accepted response", async () => {
    requestPasswordReset.mockResolvedValue({
      success: true,
      error: null,
      code: null,
      message: null
    })
    renderPage({ state: { email: "ada@example.com" } })

    submit()

    expect(
      await screen.findByRole("heading", { name: "Check your inbox" })
    ).toBeInTheDocument()
    expect(screen.getByText(genericMessage)).toBeInTheDocument()
    expect(requestPasswordReset).toHaveBeenCalledWith("ada@example.com")
  })

  it("shows the server message when the accepted response provides one", async () => {
    requestPasswordReset.mockResolvedValue({
      success: true,
      error: null,
      code: null,
      message: genericMessage
    })
    renderPage({ state: { email: "ada@example.com" } })

    submit()

    expect(
      await screen.findByRole("heading", { name: "Check your inbox" })
    ).toBeInTheDocument()
    expect(screen.getByText(genericMessage)).toBeInTheDocument()
  })

  it("shows an error in an alert", async () => {
    requestPasswordReset.mockResolvedValue({
      success: false,
      error: "Network error",
      code: null,
      message: null
    })
    renderPage({ state: { email: "ada@example.com" } })

    submit()

    expect(await screen.findByRole("alert")).toHaveTextContent("Network error")
  })

  it("disables the submit control while the request is pending", async () => {
    let resolveRequest
    requestPasswordReset.mockReturnValue(
      new Promise((resolve) => {
        resolveRequest = resolve
      })
    )
    renderPage({ state: { email: "ada@example.com" } })

    submit()

    expect(screen.getByRole("button", { name: "Sending..." })).toBeDisabled()

    await act(async () => {
      resolveRequest({ success: true, message: genericMessage })
    })

    expect(
      await screen.findByRole("heading", { name: "Check your inbox" })
    ).toBeInTheDocument()
  })

  it("redirects authenticated visitors to the profile", async () => {
    renderPage({ user: { email: "ada@example.com" } })

    expect(await screen.findByText("Profile page")).toBeInTheDocument()
  })
})
