import { afterAll, beforeAll, describe, it, expect, vi } from "vitest"
import { renderToStaticMarkup } from "react-dom/server"
import { MemoryRouter } from "react-router-dom"
import App from "./App.jsx"
import { AuthProvider } from "./context/AuthContext.jsx"

let consoleError

beforeAll(() => {
  const original = console.error
  consoleError = vi.spyOn(console, "error").mockImplementation((message, ...args) => {
    if (typeof message === "string" && message.includes("useLayoutEffect does nothing on the server")) return
    original.call(console, message, ...args)
  })
})

afterAll(() => {
  consoleError.mockRestore()
})

function renderAt(path) {
  return renderToStaticMarkup(
    <MemoryRouter initialEntries={[path]}>
      <AuthProvider>
        <App />
      </AuthProvider>
    </MemoryRouter>
  )
}

describe("App family-tree layout", () => {
  it("uses the viewport-filling main class on the family tree route", () => {
    const html = renderAt("/family-tree")
    expect(html).toContain('class="app-main app-main-family-tree"')
    expect(html).toContain("Royal Family Tree")
    expect(html).toContain("royal-tree-canvas")
  })

  it("keeps the regular main layout on other routes", () => {
    const html = renderAt("/")
    expect(html).toContain('class="app-main"')
    expect(html).not.toContain("app-main-family-tree")
  })
})

describe("App footer", () => {
  it.each(["/", "/login", "/signup", "/family-tree"])(
    "renders legal links at %s",
    (path) => {
      const html = renderAt(path)
      expect(html).toContain("<footer")
      expect(html).toContain('href="/privacy"')
      expect(html).toContain('href="/terms"')
    }
  )
})

describe("App account routes", () => {
  it("renders the signup route before the catch-all", () => {
    const html = renderAt("/signup")
    expect(html).toContain("Create account")
  })

  it("renders the resend verification route before the catch-all", () => {
    const html = renderAt("/resend-verification")
    expect(html).toContain("Resend verification")
  })

  it("renders the verification route before the catch-all", () => {
    const html = renderAt("/verify-email")
    expect(html).toContain("Verifying your email")
  })

  it("renders the forgot password route before the catch-all", () => {
    const html = renderAt("/forgot-password")
    expect(html).toContain("Forgot password")
  })

  it("renders the reset password route before the catch-all", () => {
    const html = renderAt("/reset-password")
    expect(html).toContain("Reset password")
  })
})
