const NotConfigured = "Not configured"

function configuredValue(value) {
  return typeof value === "string" && value.trim() !== ""
    ? value.trim()
    : NotConfigured
}

export const termsVersion = "2026-12-03"

export const termsEffectiveDate = "2026-12-03"

export const privacyEffectiveDate = "2026-12-03"

export const notConfiguredLabel = NotConfigured

export function getLegalConfig() {
  return {
    privacyContactEmail: configuredValue(
      import.meta.env.VITE_PRIVACY_CONTACT_EMAIL
    ),
    hostingProvider: configuredValue(
      import.meta.env.VITE_PRIVACY_HOSTING_PROVIDER
    ),
    emailProvider: configuredValue(import.meta.env.VITE_PRIVACY_EMAIL_PROVIDER)
  }
}
