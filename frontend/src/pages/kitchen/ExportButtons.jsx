import { useState } from "react"
import {
  getShoppingListExport,
  shoppingListExportUrl
} from "../../lib/kitchen/api"

function ExportButtons({ listId, onPrint = () => window.print() }) {
  const [copying, setCopying] = useState(false)
  const [copyStatus, setCopyStatus] = useState(null)

  async function handleCopy() {
    if (copying) {
      return
    }

    setCopying(true)
    setCopyStatus(null)

    let markdown
    try {
      markdown = await getShoppingListExport(listId, "markdown")
    } catch {
      setCopyStatus({
        ok: false,
        message: "Could not fetch the Markdown export."
      })
      setCopying(false)
      return
    }

    try {
      await navigator.clipboard.writeText(markdown)
      setCopyStatus({ ok: true, message: "Markdown copied to the clipboard." })
    } catch {
      setCopyStatus({
        ok: false,
        message: "Could not copy Markdown to the clipboard."
      })
    } finally {
      setCopying(false)
    }
  }

  return (
    <section className="export-buttons" aria-label="Export and print">
      <div className="export-buttons-row">
        <button
          className="export-action"
          type="button"
          onClick={handleCopy}
          disabled={copying}
        >
          {copying ? "Copying..." : "Copy Markdown"}
        </button>
        <a
          className="export-action"
          href={shoppingListExportUrl(listId, "markdown")}
          download
        >
          Download Markdown
        </a>
        <a
          className="export-action"
          href={shoppingListExportUrl(listId, "csv")}
          download
        >
          Download CSV
        </a>
        <button className="export-action" type="button" onClick={onPrint}>
          Print
        </button>
      </div>

      {copyStatus?.ok && (
        <p className="export-status" role="status">
          {copyStatus.message}
        </p>
      )}
      {copyStatus && !copyStatus.ok && (
        <p className="export-status form-error" role="alert">
          {copyStatus.message}
        </p>
      )}
    </section>
  )
}

export default ExportButtons
