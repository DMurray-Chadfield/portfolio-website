export const TokenPattern = /^[0-9a-f]{64}$/

export function readFragmentToken() {
  if (typeof window === "undefined") return ""
  const entry = window.location.hash
    .replace(/^#/, "")
    .split("&")
    .find((part) => part.startsWith("token="))
  return entry === undefined ? "" : entry.slice("token=".length)
}

export function clearFragment() {
  if (typeof window === "undefined") return
  window.history.replaceState(
    null,
    "",
    window.location.pathname + window.location.search
  )
}
