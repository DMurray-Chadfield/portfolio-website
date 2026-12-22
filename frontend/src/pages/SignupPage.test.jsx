import { afterEach, beforeEach, describe, expect, it, vi } from "vitest"
import { act, fireEvent, render, screen } from "@testing-library/react"
import { MemoryRouter, Route, Routes } from "react-router-dom"
import SignupPage from "./SignupPage"
import { useAuth } from "../context/AuthContext"
import { signup } from "../lib/account/api"

vi.mock("../context/AuthContext", () => ({
  useAuth: vi.fn()
}))

vi.mock("../lib/account/api", () => ({
  signup: vi.fn()
}))

const genericMessage = "If the email is eligible, verification instructions will be sent."
const originalFetch = globalThis.fetch

function renderPage({ user = null, login = vi.fn() } = {}) {
  useAuth.mockReturnValue({ user, login })

  return render(
    <MemoryRouter initialEntries={["/signup"]}>
      <Routes>
        <Route path="/signup" element={<SignupPage />} />
        <Route path="/profile" element={<p>Profile page</p>} />
      </Routes>
    </MemoryRouter>
  )
}

function fillForm({ name, email = "ada@example.com", password = "correct horse" } = {}) {
  if (name !== undefined) {
    fireEvent.change(screen.getByLabelText("Name (optional)"), {
      target: { value: name }
    })
  }
  fireEvent.change(screen.getByLabelText("Email"), { target: { value: email } })
  fireEvent.change(screen.getByLabelText("Password"), {
    target: { value: password }
  })
  fireEvent.click(screen.getByRole("checkbox", { name: /terms/i }))
}

function submit() {
  fireEvent.click(screen.getByRole("button", { name: "Create account" }))
}

describe("SignupPage", () => {
  beforeEach(() => {
    vi.clearAllMocks()
    signup.mockReset()
    useAuth.mockReset()
  })

  afterEach(() => {
    globalThis.fetch = originalFetch
  })

  it("renders the account fields, terms links, and autocomplete hints", () => {
    renderPage()

    expect(
      screen.getByRole("heading", { name: "Create account" })
    ).toBeInTheDocument()

    const name = screen.getByLabelText("Name (optional)")
    expect(name).not.toBeRequired()
    expect(name).toHaveAttribute("autocomplete", "name")

    const email = screen.getByLabelText("Email")
    expect(email).toBeRequired()
    expect(email).toHaveAttribute("type", "email")
    expect(email).toHaveAttribute("autocomplete", "email")

    const password = screen.getByLabelText("Password")
    expect(password).toBeRequired()
    expect(password).toHaveAttribute("type", "password")
    expect(password).toHaveAttribute("autocomplete", "new-password")

    const terms = screen.getByRole("checkbox", { name: /terms/i })
    expect(terms).toBeRequired()
    expect(terms).toHaveAccessibleName(/terms of service/i)
    expect(terms).not.toHaveAccessibleName(/privacy/i)
    expect(
      screen.getByRole("link", { name: "Terms of Service" })
    ).toHaveAttribute("href", "/terms")
    const privacyLink = screen.getByRole("link", { name: "Privacy Policy" })
    expect(privacyLink).toHaveAttribute("href", "/privacy")
    expect(terms.labels[0]).not.toContainElement(privacyLink)
    expect(
      screen.getByText(/email address is used only for account verification/i)
    ).toBeInTheDocument()
  })

  it("submits the same password after toggling visibility", async () => {
    signup.mockResolvedValue({ success: true, message: genericMessage })
    renderPage()

    const password = screen.getByLabelText("Password")
    expect(password).toHaveAttribute("autocomplete", "new-password")

    fillForm({ password: "toggled secret" })
    fireEvent.click(screen.getByRole("button", { name: "Show password" }))

    expect(password).toHaveAttribute("type", "text")
    expect(password).toHaveValue("toggled secret")

    submit()

    expect(
      await screen.findByRole("heading", { name: "Check your inbox" })
    ).toBeInTheDocument()
    expect(signup).toHaveBeenCalledWith({
      email: "ada@example.com",
      password: "toggled secret",
      name: null,
      tosAccepted: true
    })
  })

  it("submits a blank optional name as null", async () => {
    signup.mockResolvedValue({ success: true, message: genericMessage })
    renderPage()

    fillForm()
    submit()

    expect(
      await screen.findByRole("heading", { name: "Check your inbox" })
    ).toBeInTheDocument()
    expect(signup).toHaveBeenCalledWith({
      email: "ada@example.com",
      password: "correct horse",
      name: null,
      tosAccepted: true
    })
  })

  it("swaps to the inbox state without logging in or refreshing the session", async () => {
    const login = vi.fn()
    const fetchSpy = vi.fn()
    globalThis.fetch = fetchSpy
    signup.mockResolvedValue({ success: true, message: genericMessage })

    renderPage({ login })
    fillForm()
    submit()

    expect(
      await screen.findByRole("heading", { name: "Check your inbox" })
    ).toBeInTheDocument()
    expect(screen.getByText(genericMessage)).toBeInTheDocument()
    expect(
      screen.getByRole("link", { name: /resend verification email/i })
    ).toHaveAttribute("href", "/resend-verification")
    expect(screen.getByRole("link", { name: /back to login/i })).toHaveAttribute(
      "href",
      "/login"
    )
    expect(screen.queryByLabelText("Password")).not.toBeInTheDocument()
    expect(login).not.toHaveBeenCalled()
    expect(fetchSpy).not.toHaveBeenCalled()
    expect(screen.queryByText("Profile page")).not.toBeInTheDocument()
  })

  it("shows an API error in an alert", async () => {
    signup.mockResolvedValue({
      success: false,
      error: "Password is too short",
      code: null,
      message: null
    })
    renderPage()

    fillForm()
    submit()

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Password is too short"
    )
    expect(
      screen.getByRole("heading", { name: "Create account" })
    ).toBeInTheDocument()
  })

  it("shows a network error in an alert", async () => {
    signup.mockResolvedValue({
      success: false,
      error: "Network error",
      code: null,
      message: null
    })
    renderPage()

    fillForm()
    submit()

    expect(await screen.findByRole("alert")).toHaveTextContent("Network error")
  })

  it("disables the submit control while the request is pending", async () => {
    let resolveSignup
    signup.mockReturnValue(
      new Promise((resolve) => {
        resolveSignup = resolve
      })
    )
    renderPage()

    fillForm()
    submit()

    expect(
      screen.getByRole("button", { name: "Creating account..." })
    ).toBeDisabled()

    await act(async () => {
      resolveSignup({ success: true, message: genericMessage })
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
