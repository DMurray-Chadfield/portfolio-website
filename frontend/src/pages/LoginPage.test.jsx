import { beforeEach, describe, expect, it, vi } from "vitest"
import { fireEvent, render, screen } from "@testing-library/react"
import { MemoryRouter, Route, Routes, useLocation } from "react-router-dom"
import LoginPage from "./LoginPage"
import { useAuth } from "../context/AuthContext"

vi.mock("../context/AuthContext", () => ({
  useAuth: vi.fn()
}))

function ResendStub() {
  const location = useLocation()
  return <p>{`Resend for ${location.state?.email ?? "none"}`}</p>
}

function ForgotPasswordStub() {
  const location = useLocation()
  return <p>{`Forgot for ${location.state?.email ?? "none"}`}</p>
}

function renderLogin({ user = null, login = vi.fn(), state } = {}) {
  useAuth.mockReturnValue({ user, login })
  const entries =
    state === undefined ? ["/login"] : [{ pathname: "/login", state }]

  return render(
    <MemoryRouter initialEntries={entries}>
      <Routes>
        <Route path="/login" element={<LoginPage />} />
        <Route path="/signup" element={<p>Signup page</p>} />
        <Route path="/resend-verification" element={<ResendStub />} />
        <Route path="/forgot-password" element={<ForgotPasswordStub />} />
        <Route path="/profile" element={<p>Profile page</p>} />
        <Route path="/gurps" element={<p>Gurps page</p>} />
      </Routes>
    </MemoryRouter>
  )
}

function fillAndSubmit(email = "ada@example.com", password = "correct horse") {
  fireEvent.change(screen.getByLabelText("Email"), { target: { value: email } })
  fireEvent.change(screen.getByLabelText("Password"), {
    target: { value: password }
  })
  fireEvent.click(screen.getByRole("button", { name: "Sign in" }))
}

describe("LoginPage account navigation", () => {
  beforeEach(() => {
    vi.clearAllMocks()
    useAuth.mockReset()
  })

  it("links to account creation", () => {
    renderLogin()

    expect(screen.getByRole("link", { name: /create account/i })).toHaveAttribute(
      "href",
      "/signup"
    )
  })

  it("shows a forgot password link carrying the entered email", async () => {
    renderLogin()

    fireEvent.change(screen.getByLabelText("Email"), {
      target: { value: "ada@example.com" }
    })
    fireEvent.click(screen.getByRole("link", { name: /forgot password/i }))

    expect(
      await screen.findByText("Forgot for ada@example.com")
    ).toBeInTheDocument()
  })

  it("shows a resend link carrying the entered email for unverified accounts", async () => {
    const login = vi.fn().mockResolvedValue({
      success: false,
      error: "Email is not verified",
      code: "EMAIL_NOT_VERIFIED"
    })
    renderLogin({ login })

    fillAndSubmit("ada@example.com", "correct horse")

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Email is not verified"
    )
    fireEvent.click(
      screen.getByRole("link", { name: /resend verification email/i })
    )

    expect(
      await screen.findByText("Resend for ada@example.com")
    ).toBeInTheDocument()
  })

  it("does not show the resend link for other login failures", async () => {
    const login = vi.fn().mockResolvedValue({
      success: false,
      error: "Invalid email or password",
      code: null
    })
    renderLogin({ login })

    fillAndSubmit()

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Invalid email or password"
    )
    expect(
      screen.queryByRole("link", { name: /resend verification email/i })
    ).not.toBeInTheDocument()
  })

  it("shows the verified notice from router state", () => {
    renderLogin({ state: { verified: true } })

    expect(
      screen.getByText("Email verified. You can now log in.")
    ).toBeInTheDocument()
  })

  it("shows the password reset notice from router state", () => {
    renderLogin({ state: { passwordReset: true } })

    expect(
      screen.getByText(
        "Password reset. You can now log in with your new password."
      )
    ).toBeInTheDocument()
  })

  it("does not show account notices without router state", () => {
    renderLogin()

    expect(
      screen.queryByText(
        "Password reset. You can now log in with your new password."
      )
    ).not.toBeInTheDocument()
  })

  it("honors nextPath after a successful login", async () => {
    const login = vi.fn().mockResolvedValue({ success: true })
    renderLogin({ login, state: { from: "/gurps" } })

    fillAndSubmit(" ada@example.com ", "correct horse")

    expect(await screen.findByText("Gurps page")).toBeInTheDocument()
    expect(login).toHaveBeenCalledWith("ada@example.com", "correct horse")
  })
})
