import { afterEach, beforeEach, describe, expect, it, vi } from "vitest"
import { StrictMode } from "react"
import { act, fireEvent, render, screen } from "@testing-library/react"
import { MemoryRouter, Route, Routes, useLocation } from "react-router-dom"
import VerifyEmailPage from "./VerifyEmailPage"
import { verifyEmail } from "../lib/account/api"

vi.mock("../lib/account/api", () => ({
  verifyEmail: vi.fn()
}))

const validToken = "0123456789abcdef".repeat(4)
const invalidMessage = "Verification link is invalid or expired"
const originalHref = window.location.href
const originalFetch = globalThis.fetch

function setHash(hash) {
  window.location.hash = hash
}

function LoginStub() {
  const location = useLocation()
  return <p>Login stub verified:{String(location.state?.verified === true)}</p>
}

function pageTree() {
  return (
    <MemoryRouter initialEntries={["/verify-email"]}>
      <Routes>
        <Route path="/verify-email" element={<VerifyEmailPage />} />
        <Route path="/login" element={<LoginStub />} />
        <Route path="/resend-verification" element={<p>Resend stub</p>} />
      </Routes>
    </MemoryRouter>
  )
}

function renderPage() {
  return render(<StrictMode>{pageTree()}</StrictMode>)
}

async function expectRecovery(name, requestCount) {
  expect(await screen.findByRole("alert"), name).toHaveTextContent(
    invalidMessage
  )
  expect(
    screen.getByRole("link", { name: "Resend verification email" }),
    name
  ).toHaveAttribute("href", "/resend-verification")
  expect(verifyEmail, name).toHaveBeenCalledTimes(requestCount)
}

describe("VerifyEmailPage", () => {
  beforeEach(() => {
    vi.clearAllMocks()
    verifyEmail.mockReset()
    globalThis.fetch = vi.fn()
  })

  afterEach(() => {
    globalThis.fetch = originalFetch
    window.history.replaceState(null, "", originalHref)
  })

  it("readsFragmentAndPostsOnlyRawToken", async () => {
    setHash(`#token=${validToken}`)
    verifyEmail.mockResolvedValue({
      success: true,
      error: null,
      code: null,
      message: null
    })

    renderPage()

    expect(verifyEmail).toHaveBeenCalledTimes(1)
    expect(verifyEmail).toHaveBeenCalledWith(validToken)
    await screen.findByText("Your email has been verified.")
  })

  it("clearsFragmentImmediatelyAndSubmitsOnceInStrictMode", async () => {
    setHash(`#token=${validToken}`)
    let resolveVerify
    verifyEmail.mockReturnValue(
      new Promise((resolve) => {
        resolveVerify = resolve
      })
    )

    renderPage()

    expect(window.location.hash).toBe("")
    expect(screen.getByText("Verifying your email...")).toBeInTheDocument()
    expect(verifyEmail).toHaveBeenCalledTimes(1)

    await act(async () => {
      resolveVerify({ success: true, error: null, code: null, message: null })
    })

    expect(
      await screen.findByText("Your email has been verified.")
    ).toBeInTheDocument()
    expect(verifyEmail).toHaveBeenCalledTimes(1)
  })

  it("validVerificationLinksToLogin", async () => {
    setHash(`#token=${validToken}`)
    verifyEmail.mockResolvedValue({
      success: true,
      error: null,
      code: null,
      message: null
    })

    renderPage()

    expect(
      await screen.findByText("Your email has been verified.")
    ).toBeInTheDocument()
    expect(screen.queryByText(/Login stub/)).not.toBeInTheDocument()
    expect(globalThis.fetch).not.toHaveBeenCalled()
    const link = screen.getByRole("link", { name: "Continue to login" })
    expect(link).toHaveAttribute("href", "/login")

    fireEvent.click(link)

    expect(await screen.findByText("Login stub verified:true")).toBeInTheDocument()
  })

  it("missingMalformedRejectedAndExpiredTokensShowRecovery", async () => {
    const scenarios = [
      { name: "missing token", hash: "", result: null },
      { name: "blank token", hash: "#token=", result: null },
      {
        name: "uppercase token",
        hash: `#token=${validToken.toUpperCase()}`,
        result: null
      },
      {
        name: "short token",
        hash: `#token=${validToken.slice(1)}`,
        result: null
      },
      {
        name: "rejected token",
        hash: `#token=${validToken}`,
        result: {
          success: false,
          error: invalidMessage,
          code: null,
          message: null
        }
      }
    ]

    for (const scenario of scenarios) {
      verifyEmail.mockReset()
      if (scenario.result !== null) {
        verifyEmail.mockResolvedValue(scenario.result)
      }
      setHash(scenario.hash)
      const view = renderPage()

      await expectRecovery(scenario.name, scenario.result === null ? 0 : 1)

      view.unmount()
    }
  })

  it("networkFailureShowsErrorWithoutRetryStorm", async () => {
    const scenarios = [
      {
        name: "network error result",
        prepare: () =>
          verifyEmail.mockResolvedValue({
            success: false,
            error: "Network error",
            code: null,
            message: null
          })
      },
      {
        name: "rejected request",
        prepare: () => verifyEmail.mockRejectedValue(new Error("offline"))
      }
    ]

    for (const scenario of scenarios) {
      verifyEmail.mockReset()
      scenario.prepare()
      setHash(`#token=${validToken}`)
      const view = renderPage()

      await expectRecovery(scenario.name, 1)

      await act(async () => {})
      view.rerender(<StrictMode>{pageTree()}</StrictMode>)
      await act(async () => {})

      expect(verifyEmail, scenario.name).toHaveBeenCalledTimes(1)

      view.unmount()
    }
  })
})
