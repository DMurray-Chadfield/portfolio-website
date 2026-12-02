import { afterEach, beforeEach, describe, expect, it, vi } from "vitest"
import {
  addShoppingEntry,
  completeShoppingList,
  createStockItem,
  deleteStockItem,
  getCurrentShoppingList,
  getInventory,
  getShoppingHistory,
  getShoppingList,
  getShoppingListExport,
  removeShoppingEntry,
  setShoppingEntryBought,
  updateStockItem
} from "./api"

const originalFetch = globalThis.fetch

function jsonResponse(body, status = 200) {
  return {
    ok: status >= 200 && status < 300,
    status,
    text: async () => JSON.stringify(body)
  }
}

describe("kitchen API", () => {
  beforeEach(() => {
    globalThis.fetch = vi.fn()
  })

  afterEach(() => {
    globalThis.fetch = originalFetch
  })

  it("loads inventory with session credentials", async () => {
    globalThis.fetch.mockResolvedValue(
      jsonResponse({ success: true, inventory: [{ id: 1, name: "Milk" }] })
    )

    const payload = await getInventory()

    expect(globalThis.fetch).toHaveBeenCalledWith(
      "/api/kitchen/inventory",
      expect.objectContaining({ credentials: "include" })
    )
    expect(payload.inventory).toEqual([{ id: 1, name: "Milk" }])
  })

  it("sends JSON bodies for stock item creation and updates", async () => {
    globalThis.fetch
      .mockResolvedValueOnce(jsonResponse({ success: true, item: { id: 1 } }))
      .mockResolvedValueOnce(jsonResponse({ success: true, item: { id: 1 } }))

    await createStockItem({
      name: "Milk",
      category: "Dairy",
      essential: true,
      lowOrOut: true
    })
    await updateStockItem(1, {
      name: "Milk",
      category: "Dairy",
      essential: true,
      lowOrOut: false
    })

    expect(globalThis.fetch).toHaveBeenNthCalledWith(
      1,
      "/api/kitchen/inventory",
      expect.objectContaining({
        method: "POST",
        credentials: "include",
        headers: expect.objectContaining({
          "Content-Type": "application/json"
        }),
        body: JSON.stringify({
          name: "Milk",
          category: "Dairy",
          essential: true,
          lowOrOut: true
        })
      })
    )
    expect(globalThis.fetch).toHaveBeenNthCalledWith(
      2,
      "/api/kitchen/inventory/1",
      expect.objectContaining({
        method: "PATCH",
        body: JSON.stringify({
          name: "Milk",
          category: "Dairy",
          essential: true,
          lowOrOut: false
        })
      })
    )
  })

  it("uses the documented shopping-list paths and payloads", async () => {
    globalThis.fetch
      .mockResolvedValueOnce(
        jsonResponse({
          success: true,
          list: { id: 3, entries: [] },
          suggestions: []
        })
      )
      .mockResolvedValueOnce(jsonResponse({ success: true, entry: { id: 4 } }))
      .mockResolvedValueOnce(jsonResponse({ success: true, entry: { id: 4 } }))
      .mockResolvedValueOnce(jsonResponse({ success: true }))
      .mockResolvedValueOnce(
        jsonResponse({ success: true, list: { id: 5, entries: [] }, suggestions: [] })
      )
      .mockResolvedValueOnce(jsonResponse({ success: true, lists: [] }))
      .mockResolvedValueOnce(jsonResponse({ success: true, list: { id: 9 } }))
      .mockResolvedValueOnce(jsonResponse({ success: true }))

    await getCurrentShoppingList()
    await addShoppingEntry({ name: "Bread" })
    await setShoppingEntryBought(4, true)
    await removeShoppingEntry(4)
    await completeShoppingList(5)
    await getShoppingHistory()
    await getShoppingList(9)
    await deleteStockItem(1)

    expect(globalThis.fetch.mock.calls.map(([path]) => path)).toEqual([
      "/api/kitchen/shopping-lists/current",
      "/api/kitchen/shopping-lists/current/entries",
      "/api/kitchen/shopping-entries/4",
      "/api/kitchen/shopping-entries/4",
      "/api/kitchen/shopping-lists/5/complete",
      "/api/kitchen/shopping-lists/completed",
      "/api/kitchen/shopping-lists/9",
      "/api/kitchen/inventory/1"
    ])

    expect(globalThis.fetch.mock.calls[1][1]).toEqual(
      expect.objectContaining({
        method: "POST",
        body: JSON.stringify({ name: "Bread" })
      })
    )
    expect(globalThis.fetch.mock.calls[2][1]).toEqual(
      expect.objectContaining({
        method: "PATCH",
        body: JSON.stringify({ bought: true })
      })
    )
    expect(globalThis.fetch.mock.calls[3][1]).toEqual(
      expect.objectContaining({ method: "DELETE" })
    )
    expect(globalThis.fetch.mock.calls[4][1]).toEqual(
      expect.objectContaining({ method: "POST" })
    )
    expect(globalThis.fetch.mock.calls[7][1]).toEqual(
      expect.objectContaining({ method: "DELETE" })
    )
  })

  it("surfaces the server status and message", async () => {
    globalThis.fetch.mockResolvedValue(
      jsonResponse({ success: false, error: "Kitchen access required" }, 403)
    )

    await expect(getInventory()).rejects.toMatchObject({
      status: 403,
      message: "Kitchen access required"
    })
  })

  it("falls back to the HTTP status when an error body has no message", async () => {
    globalThis.fetch.mockResolvedValue({
      ok: false,
      status: 500,
      text: async () => ""
    })

    await expect(getInventory()).rejects.toMatchObject({
      status: 500,
      message: "Request failed (500)"
    })
  })

  it("fetches Markdown exports as text with credentials", async () => {
    globalThis.fetch.mockResolvedValue({
      ok: true,
      status: 200,
      text: async () => "# Shopping list\n\n- Milk"
    })

    const markdown = await getShoppingListExport(5, "markdown")

    expect(globalThis.fetch).toHaveBeenCalledWith(
      "/api/kitchen/shopping-lists/5/export?format=markdown",
      expect.objectContaining({ credentials: "include" })
    )
    expect(markdown).toBe("# Shopping list\n\n- Milk")
  })
})
