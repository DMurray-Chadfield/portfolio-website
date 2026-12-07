import { afterEach, describe, expect, it, vi } from "vitest"
import { render, screen } from "@testing-library/react"
import { renderToStaticMarkup } from "react-dom/server"
import { MemoryRouter } from "react-router-dom"
import App from "../App.jsx"
import { AuthProvider } from "../context/AuthContext.jsx"
import PrivacyPage from "./PrivacyPage.jsx"
import TermsPage from "./TermsPage.jsx"
import { termsVersion } from "../content/legal.js"

function renderLegal(element) {
  return render(<MemoryRouter>{element}</MemoryRouter>)
}

function renderAppAt(path) {
  return renderToStaticMarkup(
    <MemoryRouter initialEntries={[path]}>
      <AuthProvider>
        <App />
      </AuthProvider>
    </MemoryRouter>
  )
}

function pageText() {
  return document.body.textContent
}

afterEach(() => {
  vi.unstubAllEnvs()
})

describe("PrivacyPage data handling copy", () => {
  it("lists the account data it stores", () => {
    renderLegal(<PrivacyPage />)
    const text = pageText()
    expect(text).toMatch(/email address/i)
    expect(text).toMatch(/optional name/i)
    expect(text).toMatch(/bcrypt/i)
    expect(text).toMatch(/never[^.]*plaintext/i)
    expect(text).toMatch(/account creation and update timestamps/i)
    expect(text).toMatch(/terms of service version/i)
    expect(text).toMatch(/time of acceptance/i)
    expect(text).toMatch(/verification token/i)
    expect(text).toMatch(/sha-?256 hash/i)
    expect(text).toMatch(/24 hours/i)
  })

  it("describes the essential encrypted session cookie", () => {
    renderLegal(<PrivacyPage />)
    const text = pageText()
    expect(text).toMatch(/essential session cookie/i)
    expect(text).toMatch(/encrypted/i)
  })

  it("describes the hosting and email providers and their standard logs", () => {
    renderLegal(<PrivacyPage />)
    const text = pageText()
    expect(text).toMatch(/hosting provider/i)
    expect(text).toMatch(/smtp/i)
    expect(text).toMatch(/standard technical logs/i)
  })

  it("describes retention and deletion", () => {
    renderLegal(<PrivacyPage />)
    const text = pageText()
    expect(text).toMatch(/retention and deletion/i)
    expect(text).toMatch(/kept until the account is deleted/i)
    expect(text).toMatch(/delete/i)
  })

  it("shows the privacy contact", () => {
    renderLegal(<PrivacyPage />)
    expect(screen.getByText(/privacy contact/i)).toBeInTheDocument()
  })

  it("discloses the Google Fonts stylesheet request", () => {
    renderLegal(<PrivacyPage />)
    expect(pageText()).toMatch(/google fonts/i)
  })

  it("states that operator approval and final legal review are required", () => {
    renderLegal(<PrivacyPage />)
    const text = pageText()
    expect(text).toMatch(/final legal review/i)
    expect(text).toMatch(/before public launch/i)
  })
})

describe("legal configuration values", () => {
  it("renders Not configured when contact and provider values are missing", () => {
    vi.stubEnv("VITE_PRIVACY_CONTACT_EMAIL", "")
    vi.stubEnv("VITE_PRIVACY_HOSTING_PROVIDER", "")
    vi.stubEnv("VITE_PRIVACY_EMAIL_PROVIDER", "")
    renderLegal(<PrivacyPage />)
    expect(screen.getAllByText("Not configured")).toHaveLength(3)
  })

  it("renders the configured contact and provider values", () => {
    vi.stubEnv("VITE_PRIVACY_CONTACT_EMAIL", "privacy@operator.test")
    vi.stubEnv("VITE_PRIVACY_HOSTING_PROVIDER", "Test Hosting Co")
    vi.stubEnv("VITE_PRIVACY_EMAIL_PROVIDER", "Test Mail Co")
    renderLegal(<PrivacyPage />)
    expect(screen.getByText("privacy@operator.test")).toBeInTheDocument()
    expect(screen.getByText("Test Hosting Co")).toBeInTheDocument()
    expect(screen.getByText("Test Mail Co")).toBeInTheDocument()
    expect(screen.queryByText("Not configured")).not.toBeInTheDocument()
  })
})

describe("TermsPage", () => {
  it("shows version and effective date 2026-12-03", () => {
    renderLegal(<TermsPage />)
    const text = pageText()
    expect(termsVersion).toBe("2026-12-03")
    expect(text).toMatch(/version:?\s*2026-12-03/i)
    expect(text).toMatch(/effective date:?\s*2026-12-03/i)
  })

  it("does not treat the privacy policy as marketing or bundled consent", () => {
    renderLegal(<TermsPage />)
    const text = pageText()
    expect(text).toMatch(/not consent to marketing/i)
    expect(text).toMatch(/not bundled/i)
    expect(text).not.toMatch(/privacy policy (is|constitutes|counts as)[^.]*consent/i)
    expect(text).not.toMatch(/by (accepting|agreeing)[^.]*(consent to|marketing)/i)
    expect(text).not.toMatch(
      /marketing consent (is|was|has been) (granted|given|accepted)/i
    )
  })

  it("states that operator approval and final legal review are required", () => {
    renderLegal(<TermsPage />)
    const text = pageText()
    expect(text).toMatch(/final legal review/i)
    expect(text).toMatch(/before public launch/i)
  })
})

describe("legal routes", () => {
  it("renders the privacy policy route before the catch-all", () => {
    const html = renderAppAt("/privacy")
    expect(html).toContain("<h1>Privacy Policy</h1>")
    expect(html).toContain("Google Fonts")
  })

  it("renders the terms route before the catch-all", () => {
    const html = renderAppAt("/terms")
    expect(html).toContain("<h1>Terms of Service</h1>")
    expect(html).toContain("2026-12-03")
  })
})
