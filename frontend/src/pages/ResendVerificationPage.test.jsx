import { afterEach, beforeEach, describe, expect, it, vi } from "vitest"
import { act, fireEvent, render, screen } from "@testing-library/react"
import { MemoryRouter, Route, Routes } from "react-router-dom"
import ResendVerificationPage from "./ResendVerificationPage"
import { useAuth } from "../context/AuthContext"
import { resendVerification } from "../lib/account/api"

vi.mock("../context/AuthContext", () => ({
  useAuth: vi.fn()
}))

vi.mock("../lib/account/api", () => ({
  resendVerification: vi.fn()
}))

const genericMessage = "If the email is eligible, verification instructions will be sent."
const originalFetch = globalThis.fetch

function renderPage({ user = null, login = vi.fn(), state } = {}) {
  useAuth.mockReturnValue({ user, login })
  const entries =
    state === undefined
      ? ["/resend-verification"]
      : [{ pathname: "/resend-verification", state }]

  return render(
    <MemoryRouter initialEntries={entries}>
      <Routes>
        <Route
          path="/resend-verification"
          element={<ResendVerificationPage />}
        />
        <Route path="/profile" element={<p>Profile page</p>} />
      </Routes>
    </MemoryRouter>
  )
}

function submit() {
  fireEvent.click(
    screen.getByRole("button", { name: "Resend verification email" })
  )
}

describe("ResendVerificationPage", () => {
  beforeEach(() => {
    vi.clearAllMocks()
    resendVerification.mockReset()
    useAuth.mockReset()
  })

  afterEach(() => {
    globalThis.fetch = originalFetch
  })

  it("prefills the email from router state", () => {
    renderPage({ state: { email: "ada@example.com" } })

    expect(screen.getByLabelText("Email")).toHaveValue("ada@example.com")
  })

  it("renders the email field with signup and login links", () => {
    renderPage()

    expect(
      screen.getByRole("heading", { name: "Resend verification" })
    ).toBeInTheDocument()
    const email = screen.getByLabelText("Email")
    expect(email).toBeRequired()
    expect(email).toHaveAttribute("type", "email")
    expect(email).toHaveAttribute("autocomplete", "email")
    expect(screen.getByRole("link", { name: /create account/i })).toHaveAttribute(
      "href",
      "/signup"
    )
    expect(screen.getByRole("link", { name: /back to login/i })).toHaveAttribute(
      "href",
      "/login"
    )
  })

  it("shows the generic success message for every accepted response", async () => {
    resendVerification.mockResolvedValue({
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
    expect(resendVerification).toHaveBeenCalledWith("ada@example.com")
  })

  it("shows an error in an alert", async () => {
    resendVerification.mockResolvedValue({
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
    let resolveResend
    resendVerification.mockReturnValue(
      new Promise((resolve) => {
        resolveResend = resolve
      })
    )
    renderPage({ state: { email: "ada@example.com" } })

    submit()

    expect(
      screen.getByRole("button", { name: "Sending..." })
    ).toBeDisabled()

    await act(async () => {
      resolveResend({ success: true, message: genericMessage })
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
