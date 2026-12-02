import { readFileSync } from "node:fs"
import path from "node:path"
import { fileURLToPath } from "node:url"
import { describe, expect, it } from "vitest"

const cssPath = path.join(
  path.dirname(fileURLToPath(import.meta.url)),
  "kitchen.css"
)
const css = readFileSync(cssPath, "utf8")

function mediaBlock(marker) {
  const start = css.indexOf(marker)
  expect(start, `missing ${marker}`).toBeGreaterThanOrEqual(0)
  const open = css.indexOf("{", start)
  let depth = 0
  for (let index = open; index < css.length; index += 1) {
    if (css[index] === "{") {
      depth += 1
    } else if (css[index] === "}") {
      depth -= 1
      if (depth === 0) {
        return css.slice(start, index + 1)
      }
    }
  }
  throw new Error(`unterminated block for ${marker}`)
}

function rulesOf(block) {
  const rules = []
  const pattern = /([^{}]+)\{([^{}]*)\}/g
  let match
  while ((match = pattern.exec(block)) !== null) {
    rules.push({
      selectors: match[1].split(",").map((part) => part.trim()),
      declarations: match[2]
    })
  }
  return rules
}

function hidesSomethingIn(block, selectorFragment) {
  return rulesOf(block).some(
    (rule) =>
      rule.declarations.includes("display: none") &&
      rule.selectors.some((selector) => selector.includes(selectorFragment))
  )
}

describe("kitchen.css print styles", () => {
  const printBlock = mediaBlock("@media print")

  it("hides shopping actions, entry checkboxes and the complete panel", () => {
    expect(hidesSomethingIn(printBlock, "shopping-action")).toBe(true)
    expect(hidesSomethingIn(printBlock, "shopping-entry-check input")).toBe(
      true
    )
    expect(hidesSomethingIn(printBlock, "shopping-complete-panel")).toBe(true)
  })

  it("keeps the checklist itself printable", () => {
    expect(hidesSomethingIn(printBlock, ".shopping-entry-list")).toBe(false)
    expect(hidesSomethingIn(printBlock, ".shopping-entry ")).toBe(false)
    expect(hidesSomethingIn(printBlock, ".kitchen-checklist")).toBe(false)
    expect(hidesSomethingIn(printBlock, ".kitchen-shopping-header")).toBe(false)
  })
})

describe("kitchen.css mobile overrides", () => {
  const mobileBlock = mediaBlock("@media (max-width: 900px)")

  it("comes after the base rules it overrides", () => {
    const mediaIndex = css.indexOf("@media (max-width: 900px)")

    expect(mediaIndex).toBeGreaterThan(css.indexOf(".shopping-entry,"))
    expect(mediaIndex).toBeGreaterThan(css.indexOf(".kitchen-history-item {"))
    expect(mediaIndex).toBeGreaterThan(css.indexOf(".export-action {"))
  })

  it("keeps the stretch and export flex rules", () => {
    expect(mobileBlock).toMatch(
      /\.shopping-entry\s*\{[^}]*align-items: stretch/
    )
    expect(mobileBlock).toMatch(
      /\.kitchen-history-item\s*\{[^}]*align-items: stretch/
    )
    expect(mobileBlock).toMatch(/\.export-action\s*\{[^}]*flex: 1 1 auto/)
  })
})
