import { afterEach, beforeEach, describe, expect, it, vi } from "vitest"
import { StrictMode } from "react"
import { act, fireEvent, render, screen } from "@testing-library/react"
import { MemoryRouter, Route, Routes, useLocation } from "react-router-dom"
import ResetPasswordPage from "./ResetPasswordPage"
import { useAuth } from "../context/AuthContext"
import { resetPassword } from "../lib/account/api"

vi.mock("../context/AuthContext", () => ({
  useAuth: vi.fn()
}))

vi.mock("../lib/account/api", () => ({
  resetPassword: vi.fn()
}))

const validToken = "0123456789abcdef".repeat(4)
const invalidMessage = "Reset link is invalid or expired"
const originalHref = window.location.href
const originalFetch = globalThis.fetch

function setHash(hash) {
  window.location.hash = hash
}

function LoginStub() {
  const location = useLocation()
  return (
    <p>{`Login stub passwordReset:${String(
      location.state?.passwordReset === true
    )}`}</p>
  )
}

function pageTree() {
  return (
    <MemoryRouter initialEntries={["/reset-password"]}>
      <Routes>
        <Route path="/reset-password" element={<ResetPasswordPage />} />
        <Route path="/login" element={<LoginStub />} />
        <Route path="/forgot-password" element={<p>Forgot stub</p>} />
      </Routes>
    </MemoryRouter>
  )
}

function renderPage({
  refreshSession = vi.fn().mockResolvedValue(null),
  login = vi.fn()
} = {}) {
  useAuth.mockReturnValue({ user: null, refreshSession, login })
  return {
    refreshSession,
    login,
    ...render(<StrictMode>{pageTree()}</StrictMode>)
  }
}

function fillPassword(password = "new correct horse") {
  fireEvent.change(screen.getByLabelText("New password"), {
    target: { value: password }
  })
}

function submit() {
  fireEvent.click(screen.getByRole("button", { name: "Reset password" }))
}

describe("ResetPasswordPage", () => {
  beforeEach(() => {
    vi.clearAllMocks()
    resetPassword.mockReset()
    useAuth.mockReset()
    globalThis.fetch = vi.fn()
  })

  afterEach(() => {
    globalThis.fetch = originalFetch
    window.history.replaceState(null, "", originalHref)
  })

  it("clearsFragmentImmediatelyAndSubmitsOnceInStrictMode", async () => {
    setHash(`#token=${validToken}`)
    let resolveReset
    resetPassword.mockReturnValue(
      new Promise((resolve) => {
        resolveReset = resolve
      })
    )

    renderPage()

    expect(window.location.hash).toBe("")
    expect(resetPassword).not.toHaveBeenCalled()
    expect(screen.queryByText(validToken)).not.toBeInTheDocument()
    expect(screen.getByLabelText("New password")).toBeInTheDocument()

    fillPassword()
    submit()

    expect(resetPassword).toHaveBeenCalledTimes(1)
    expect(resetPassword).toHaveBeenCalledWith({
      token: validToken,
      password: "new correct horse"
    })
    expect(document.body.textContent).not.toContain(validToken)

    await act(async () => {
      resolveReset({ success: true, error: null, code: null, message: null })
    })

    expect(
      await screen.findByText("Login stub passwordReset:true")
    ).toBeInTheDocument()
    expect(resetPassword).toHaveBeenCalledTimes(1)
    expect(globalThis.fetch).not.toHaveBeenCalled()
  })

  it("missingAndMalformedTokensShowRecoveryWithoutSubmitting", async () => {
    const scenarios = [
      { name: "missing token", hash: "" },
      { name: "blank token", hash: "#token=" },
      {
        name: "uppercase token",
        hash: `#token=${validToken.toUpperCase()}`
      },
      {
        name: "short token",
        hash: `#token=${validToken.slice(1)}`
      }
    ]

    for (const scenario of scenarios) {
      resetPassword.mockReset()
      setHash(scenario.hash)
      const view = renderPage()

      expect(await screen.findByRole("alert"), scenario.name).toHaveTextContent(
        invalidMessage
      )
      expect(
        screen.getByRole("link", { name: "Request a new reset link" }),
        scenario.name
      ).toHaveAttribute("href", "/forgot-password")
      expect(window.location.hash, scenario.name).toBe("")
      expect(resetPassword, scenario.name).not.toHaveBeenCalled()
      expect(
        screen.queryByLabelText("New password"),
        scenario.name
      ).not.toBeInTheDocument()

      view.unmount()
    }
  })

  it("invalidOrExpiredResponseLinksBackToForgotPassword", async () => {
    setHash(`#token=${validToken}`)
    resetPassword.mockResolvedValue({
      success: false,
      error: invalidMessage,
      code: null,
      message: null
    })
    renderPage()

    fillPassword()
    submit()

    expect(await screen.findByRole("alert")).toHaveTextContent(invalidMessage)
    expect(
      screen.getByRole("link", { name: "Request a new reset link" })
    ).toHaveAttribute("href", "/forgot-password")
    expect(
      screen.queryByLabelText("New password")
    ).not.toBeInTheDocument()
  })

  it("successfulResetReturnsToLoginWithoutAuthenticating", async () => {
    setHash(`#token=${validToken}`)
    resetPassword.mockResolvedValue({
      success: true,
      error: null,
      code: null,
      message: null
    })
    const { refreshSession, login } = renderPage()

    fillPassword()
    submit()

    expect(
      await screen.findByText("Login stub passwordReset:true")
    ).toBeInTheDocument()
    expect(refreshSession).toHaveBeenCalledTimes(1)
    expect(login).not.toHaveBeenCalled()
    expect(globalThis.fetch).not.toHaveBeenCalled()
  })

  it("newPasswordUsesVisibilityToggleAndNewPasswordAutocomplete", () => {
    setHash(`#token=${validToken}`)
    renderPage()

    const field = screen.getByLabelText("New password")
    expect(field).toHaveAttribute("type", "password")
    expect(field).toHaveAttribute("autocomplete", "new-password")
    expect(field).toBeRequired()

    const toggle = screen.getByRole("button", { name: "Show password" })
    expect(toggle).toHaveAttribute("aria-pressed", "false")

    fireEvent.click(toggle)

    expect(screen.getByLabelText("New password")).toHaveAttribute("type", "text")
    expect(
      screen.getByRole("button", { name: "Hide password" })
    ).toHaveAttribute("aria-pressed", "true")
  })

  it("serverAndNetworkErrorsRemainVisibleWithoutLosingEnteredPassword", async () => {
    const scenarios = [
      {
        name: "validation error",
        prepare: () =>
          resetPassword.mockResolvedValue({
            success: false,
            error: "Password must be at least 12 characters",
            code: null,
            message: null
          }),
        expected: "Password must be at least 12 characters"
      },
      {
        name: "network result",
        prepare: () =>
          resetPassword.mockResolvedValue({
            success: false,
            error: "Network error",
            code: null,
            message: null
          }),
        expected: "Network error"
      },
      {
        name: "rejected request",
        prepare: () => resetPassword.mockRejectedValue(new Error("offline")),
        expected: "Network error"
      }
    ]

    for (const scenario of scenarios) {
      resetPassword.mockReset()
      scenario.prepare()
      setHash(`#token=${validToken}`)
      const view = renderPage()

      fillPassword("short pass")
      submit()

      expect(await screen.findByRole("alert"), scenario.name).toHaveTextContent(
        scenario.expected
      )
      expect(screen.getByLabelText("New password"), scenario.name).toHaveValue(
        "short pass"
      )
      expect(
        screen.getByRole("button", { name: "Reset password" }),
        scenario.name
      ).toBeEnabled()

      view.unmount()
    }
  })

  it("pendingSubmissionDisablesResetButton", async () => {
    setHash(`#token=${validToken}`)
    let resolveReset
    resetPassword.mockReturnValue(
      new Promise((resolve) => {
        resolveReset = resolve
      })
    )
    renderPage()

    fillPassword()
    submit()

    expect(screen.getByRole("button", { name: "Resetting..." })).toBeDisabled()

    await act(async () => {
      resolveReset({ success: true, error: null, code: null, message: null })
    })

    expect(
      await screen.findByText("Login stub passwordReset:true")
    ).toBeInTheDocument()
  })
})
