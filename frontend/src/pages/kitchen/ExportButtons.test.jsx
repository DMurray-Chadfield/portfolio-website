import { beforeEach, describe, expect, it, vi } from "vitest"
import { fireEvent, render, screen, waitFor } from "@testing-library/react"
import { getShoppingListExport } from "../../lib/kitchen/api"
import ExportButtons from "./ExportButtons"

vi.mock("../../lib/kitchen/api", async (importOriginal) => ({
  ...(await importOriginal()),
  getShoppingListExport: vi.fn()
}))

function stubClipboard(writeText) {
  Object.defineProperty(navigator, "clipboard", {
    configurable: true,
    value: { writeText }
  })
}

describe("ExportButtons", () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it("offers Markdown copy, Markdown and CSV downloads, and a print action", () => {
    const onPrint = vi.fn()
    render(<ExportButtons listId={42} onPrint={onPrint} />)

    const markdownLink = screen.getByRole("link", { name: "Download Markdown" })
    expect(markdownLink).toHaveAttribute(
      "href",
      "/api/kitchen/shopping-lists/42/export?format=markdown"
    )
    expect(markdownLink).toHaveAttribute("download")

    const csvLink = screen.getByRole("link", { name: "Download CSV" })
    expect(csvLink).toHaveAttribute(
      "href",
      "/api/kitchen/shopping-lists/42/export?format=csv"
    )
    expect(csvLink).toHaveAttribute("download")

    fireEvent.click(screen.getByRole("button", { name: "Print" }))
    expect(onPrint).toHaveBeenCalledTimes(1)
  })

  it("fetches the server Markdown and copies it to the clipboard", async () => {
    getShoppingListExport.mockResolvedValue("# Shopping List\n\n- [x] Milk")
    const writeText = vi.fn().mockResolvedValue(undefined)
    stubClipboard(writeText)

    render(<ExportButtons listId={42} onPrint={vi.fn()} />)
    fireEvent.click(screen.getByRole("button", { name: "Copy Markdown" }))

    await waitFor(() =>
      expect(writeText).toHaveBeenCalledWith("# Shopping List\n\n- [x] Milk")
    )
    expect(getShoppingListExport).toHaveBeenCalledWith(42, "markdown")
    expect(await screen.findByRole("status")).toHaveTextContent(/copied/i)
  })

  it("shows a visible error when the clipboard write fails", async () => {
    getShoppingListExport.mockResolvedValue("# Shopping List")
    stubClipboard(vi.fn().mockRejectedValue(new Error("Clipboard denied")))

    render(<ExportButtons listId={42} onPrint={vi.fn()} />)
    fireEvent.click(screen.getByRole("button", { name: "Copy Markdown" }))

    expect(await screen.findByRole("alert")).toHaveTextContent(/could not copy/i)
    expect(screen.queryByRole("status")).not.toBeInTheDocument()
  })

  it("shows a visible error when the Markdown export cannot be fetched", async () => {
    getShoppingListExport.mockRejectedValue(new Error("Network error"))
    stubClipboard(vi.fn())

    render(<ExportButtons listId={42} onPrint={vi.fn()} />)
    fireEvent.click(screen.getByRole("button", { name: "Copy Markdown" }))

    expect(await screen.findByRole("alert")).toHaveTextContent(/could not fetch/i)
  })

  it("triggers window.print when no print handler is provided", () => {
    const print = vi.fn()
    Object.defineProperty(window, "print", {
      configurable: true,
      value: print
    })

    render(<ExportButtons listId={42} />)
    fireEvent.click(screen.getByRole("button", { name: "Print" }))

    expect(print).toHaveBeenCalledTimes(1)
  })
})
