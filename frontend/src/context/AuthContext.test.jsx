import { act, render, waitFor } from "@testing-library/react"
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest"
import { AuthProvider, useAuth } from "./AuthContext"

const originalFetch = globalThis.fetch

function jsonResponse(body, status = 200) {
  return {
    ok: status >= 200 && status < 300,
    status,
    json: async () => body,
    text: async () => JSON.stringify(body)
  }
}

describe("AuthContext login", () => {
  beforeEach(() => {
    globalThis.fetch = vi.fn()
  })

  afterEach(() => {
    globalThis.fetch = originalFetch
  })

  function renderProvider() {
    let auth
    function Consumer() {
      auth = useAuth()
      return null
    }
    render(
      <AuthProvider>
        <Consumer />
      </AuthProvider>
    )
    return () => auth
  }

  it("returns EMAIL_NOT_VERIFIED without loading a user", async () => {
    const paths = []
    globalThis.fetch.mockImplementation((path) => {
      paths.push(path)
      if (path === "/api/me") {
        return Promise.resolve(jsonResponse({ success: false }, 401))
      }
      if (path === "/api/login") {
        return Promise.resolve(
          jsonResponse(
            {
              success: false,
              error: "Email is not verified",
              code: "EMAIL_NOT_VERIFIED"
            },
            403
          )
        )
      }
      return Promise.reject(new Error(`Unexpected path: ${path}`))
    })

    const getAuth = renderProvider()
    await waitFor(() => expect(getAuth().isLoading).toBe(false))

    let result
    await act(async () => {
      result = await getAuth().login("ada@example.com", "correct horse")
    })

    expect(result).toEqual({
      success: false,
      error: "Email is not verified",
      code: "EMAIL_NOT_VERIFIED"
    })
    expect(getAuth().user).toBeNull()
    expect(paths).toEqual(["/api/me", "/api/login"])
  })

  it("loads the user after a successful login", async () => {
    let meCalls = 0
    globalThis.fetch.mockImplementation((path) => {
      if (path === "/api/login") {
        return Promise.resolve(jsonResponse({ success: true }))
      }
      if (path === "/api/me") {
        meCalls += 1
        if (meCalls === 1) {
          return Promise.resolve(jsonResponse({ success: false }, 401))
        }
        return Promise.resolve(
          jsonResponse({ user: { id: 1, email: "ada@example.com" } })
        )
      }
      return Promise.reject(new Error(`Unexpected path: ${path}`))
    })

    const getAuth = renderProvider()
    await waitFor(() => expect(getAuth().isLoading).toBe(false))

    let result
    await act(async () => {
      result = await getAuth().login("ada@example.com", "correct horse")
    })

    expect(result).toEqual({ success: true })
    expect(getAuth().user).toEqual({ id: 1, email: "ada@example.com" })
  })
})
