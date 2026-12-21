import { afterEach, beforeEach, describe, expect, it, vi } from "vitest"
import {
  requestPasswordReset,
  resendVerification,
  resetPassword,
  signup,
  verifyEmail
} from "./api"

const originalFetch = globalThis.fetch

const genericMessage =
  "If the email is eligible, verification instructions will be sent."

const resetMessage =
  "If the email is eligible, account instructions will be sent."

function jsonResponse(body, status = 200) {
  return {
    ok: status >= 200 && status < 300,
    status,
    text: async () => JSON.stringify(body)
  }
}

function textResponse(body, status) {
  return {
    ok: false,
    status,
    text: async () => body
  }
}

describe("account API", () => {
  beforeEach(() => {
    globalThis.fetch = vi.fn()
  })

  afterEach(() => {
    globalThis.fetch = originalFetch
  })

  it("posts signup with JSON and session credentials", async () => {
    globalThis.fetch.mockResolvedValue(
      jsonResponse({ success: true, message: genericMessage }, 202)
    )

    const result = await signup({
      email: "ada@example.com",
      password: "correct horse",
      name: "Ada",
      tosAccepted: true
    })

    expect(globalThis.fetch).toHaveBeenCalledTimes(1)
    expect(globalThis.fetch).toHaveBeenCalledWith("/api/signup", {
      method: "POST",
      credentials: "include",
      headers: {
        "Content-Type": "application/json"
      },
      body: JSON.stringify({
        email: "ada@example.com",
        password: "correct horse",
        name: "Ada",
        tosAccepted: true
      })
    })
    expect(result).toEqual({
      success: true,
      error: null,
      code: null,
      message: genericMessage
    })
  })

  it("sends a blank optional name as null and Terms as a Boolean", async () => {
    globalThis.fetch.mockResolvedValue(
      jsonResponse({ success: true, message: genericMessage }, 202)
    )

    await signup({
      email: "ada@example.com",
      password: "correct horse",
      name: "   ",
      tosAccepted: true
    })

    const body = JSON.parse(globalThis.fetch.mock.calls[0][1].body)
    expect(body.name).toBeNull()
    expect(body.tosAccepted).toBe(true)
  })

  it("posts verification with only the token", async () => {
    globalThis.fetch.mockResolvedValue(jsonResponse({ success: true }))

    const result = await verifyEmail("token-123")

    expect(globalThis.fetch).toHaveBeenCalledWith("/api/verify-email", {
      method: "POST",
      credentials: "include",
      headers: {
        "Content-Type": "application/json"
      },
      body: JSON.stringify({ token: "token-123" })
    })
    expect(result).toEqual({
      success: true,
      error: null,
      code: null,
      message: null
    })
  })

  it("posts resend verification with the email", async () => {
    globalThis.fetch.mockResolvedValue(
      jsonResponse({ success: true, message: genericMessage }, 202)
    )

    const result = await resendVerification("ada@example.com")

    expect(globalThis.fetch).toHaveBeenCalledWith("/api/resend-verification", {
      method: "POST",
      credentials: "include",
      headers: {
        "Content-Type": "application/json"
      },
      body: JSON.stringify({ email: "ada@example.com" })
    })
    expect(result).toEqual({
      success: true,
      error: null,
      code: null,
      message: genericMessage
    })
  })

  it("posts a password reset request with the email", async () => {
    globalThis.fetch.mockResolvedValue(
      jsonResponse({ success: true, message: resetMessage }, 202)
    )

    const result = await requestPasswordReset("ada@example.com")

    expect(globalThis.fetch).toHaveBeenCalledWith("/api/forgot-password", {
      method: "POST",
      credentials: "include",
      headers: {
        "Content-Type": "application/json"
      },
      body: JSON.stringify({ email: "ada@example.com" })
    })
    expect(result).toEqual({
      success: true,
      error: null,
      code: null,
      message: resetMessage
    })
  })

  it("posts a password reset with the token and new password", async () => {
    globalThis.fetch.mockResolvedValue(jsonResponse({ success: true }, 200))

    const result = await resetPassword({
      token: "token-123",
      password: "new correct horse"
    })

    expect(globalThis.fetch).toHaveBeenCalledWith("/api/reset-password", {
      method: "POST",
      credentials: "include",
      headers: {
        "Content-Type": "application/json"
      },
      body: JSON.stringify({
        token: "token-123",
        password: "new correct horse"
      })
    })
    expect(result).toEqual({
      success: true,
      error: null,
      code: null,
      message: null
    })
  })

  it("exposes the reset link error for rejected reset tokens", async () => {
    globalThis.fetch.mockResolvedValue(
      jsonResponse(
        { success: false, error: "Reset link is invalid or expired" },
        400
      )
    )

    const result = await resetPassword({
      token: "token-123",
      password: "new correct horse"
    })

    expect(result).toEqual({
      success: false,
      error: "Reset link is invalid or expired",
      code: null,
      message: null
    })
  })

  it("exposes the server error and code for HTTP failures", async () => {
    globalThis.fetch.mockResolvedValue(
      jsonResponse(
        {
          success: false,
          error: "Email is already registered",
          code: "EMAIL_TAKEN"
        },
        422
      )
    )

    const result = await signup({
      email: "ada@example.com",
      password: "correct horse",
      name: "",
      tosAccepted: true
    })

    expect(result).toEqual({
      success: false,
      error: "Email is already registered",
      code: "EMAIL_TAKEN",
      message: null
    })
  })

  it("falls back to a status message for invalid JSON", async () => {
    globalThis.fetch.mockResolvedValue(textResponse("not json", 500))

    const result = await resendVerification("ada@example.com")

    expect(result).toEqual({
      success: false,
      error: "Request failed (500)",
      code: null,
      message: null
    })
  })

  it("returns a network error when the response body cannot be read", async () => {
    globalThis.fetch.mockResolvedValue({
      ok: true,
      status: 202,
      text: async () => {
        throw new TypeError("body stream failed")
      }
    })

    const result = await signup({
      email: "ada@example.com",
      password: "correct horse",
      name: "",
      tosAccepted: true
    })

    expect(result).toEqual({
      success: false,
      error: "Network error",
      code: null,
      message: null
    })
  })

  it("returns a network error when fetch rejects", async () => {
    globalThis.fetch.mockRejectedValue(new TypeError("Failed to fetch"))

    const result = await verifyEmail("token-123")

    expect(result).toEqual({
      success: false,
      error: "Network error",
      code: null,
      message: null
    })
  })
})
