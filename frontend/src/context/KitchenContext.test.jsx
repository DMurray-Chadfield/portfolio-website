import { act, render, waitFor } from "@testing-library/react"
import { beforeEach, describe, expect, it, vi } from "vitest"
import {
  addShoppingEntry,
  completeShoppingList,
  createStockItem,
  deleteStockItem,
  getCurrentShoppingList,
  getInventory,
  getShoppingHistory,
  getShoppingList,
  removeShoppingEntry,
  setShoppingEntryBought,
  updateStockItem
} from "../lib/kitchen/api"
import { KitchenProvider, useKitchen } from "./KitchenContext"

vi.mock("../lib/kitchen/api", () => ({
  getInventory: vi.fn(),
  createStockItem: vi.fn(),
  updateStockItem: vi.fn(),
  deleteStockItem: vi.fn(),
  getCurrentShoppingList: vi.fn(),
  addShoppingEntry: vi.fn(),
  setShoppingEntryBought: vi.fn(),
  removeShoppingEntry: vi.fn(),
  completeShoppingList: vi.fn(),
  getShoppingHistory: vi.fn(),
  getShoppingList: vi.fn()
}))

const milk = {
  id: 1,
  name: "Milk",
  nameKey: "milk",
  category: "Dairy",
  essential: true,
  lowOrOut: true
}

const bread = {
  id: 2,
  name: "Bread",
  nameKey: "bread",
  category: "Bakery",
  essential: false,
  lowOrOut: true
}

function currentListWith(entries, id = 10) {
  return {
    success: true,
    list: { id, current: true, entries },
    suggestions: [bread]
  }
}

function renderKitchen() {
  let kitchen

  function Probe() {
    kitchen = useKitchen()
    return null
  }

  render(
    <KitchenProvider>
      <Probe />
    </KitchenProvider>
  )

  return {
    get value() {
      return kitchen
    }
  }
}

async function readyKitchen() {
  const kitchen = renderKitchen()
  await waitFor(() => expect(kitchen.value.loading).toBe(false))
  return kitchen
}

describe("KitchenContext", () => {
  beforeEach(() => {
    vi.mocked(getInventory).mockResolvedValue({
      success: true,
      inventory: [milk]
    })
    vi.mocked(getCurrentShoppingList).mockResolvedValue(currentListWith([]))
    vi.mocked(getShoppingHistory).mockResolvedValue({
      success: true,
      lists: [{ id: 9, completedAt: "2026-12-01T10:00:00Z" }]
    })
  })

  it("loads inventory, the current list, suggestions and history", async () => {
    const kitchen = await readyKitchen()

    expect(kitchen.value.inventory).toEqual([milk])
    expect(kitchen.value.currentList.id).toBe(10)
    expect(kitchen.value.suggestions).toEqual([bread])
    expect(kitchen.value.history).toHaveLength(1)
    expect(kitchen.value.error).toBeNull()
  })

  it("refreshes inventory and the current list after creating stock", async () => {
    vi.mocked(createStockItem).mockResolvedValue({
      success: true,
      item: { ...milk, id: 3, name: "Eggs", nameKey: "eggs" }
    })
    const kitchen = await readyKitchen()

    vi.mocked(getInventory).mockResolvedValue({
      success: true,
      inventory: [
        milk,
        { ...milk, id: 3, name: "Eggs", nameKey: "eggs" }
      ]
    })
    vi.mocked(getCurrentShoppingList).mockResolvedValue(
      currentListWith([
        {
          id: 11,
          listId: 10,
          stockItemId: 3,
          name: "Eggs",
          essential: true,
          source: "ESSENTIAL_AUTO",
          bought: false
        }
      ])
    )

    await act(async () => {
      await kitchen.value.saveStockItem({
        name: "Eggs",
        category: "Dairy",
        essential: true,
        lowOrOut: true
      })
    })

    expect(createStockItem).toHaveBeenCalledWith({
      name: "Eggs",
      category: "Dairy",
      essential: true,
      lowOrOut: true
    })
    expect(getInventory).toHaveBeenCalledTimes(2)
    expect(getCurrentShoppingList).toHaveBeenCalledTimes(2)
    expect(kitchen.value.inventory.map((item) => item.name)).toEqual([
      "Milk",
      "Eggs"
    ])
    expect(kitchen.value.currentList.entries).toEqual([
      expect.objectContaining({ name: "Eggs", source: "ESSENTIAL_AUTO" })
    ])
  })

  it("updates and deletes stock through the shared data layer", async () => {
    vi.mocked(updateStockItem).mockResolvedValue({
      success: true,
      item: { ...milk, lowOrOut: false }
    })
    vi.mocked(deleteStockItem).mockResolvedValue({ success: true })
    const kitchen = await readyKitchen()

    await act(async () => {
      await kitchen.value.saveStockItem({ ...milk, lowOrOut: false })
    })
    expect(updateStockItem).toHaveBeenCalledWith(1, { ...milk, lowOrOut: false })
    expect(createStockItem).not.toHaveBeenCalled()
    expect(getInventory).toHaveBeenCalledTimes(2)
    expect(getCurrentShoppingList).toHaveBeenCalledTimes(2)

    await act(async () => {
      await kitchen.value.deleteStockItem(1)
    })
    expect(deleteStockItem).toHaveBeenCalledWith(1)
    expect(getInventory).toHaveBeenCalledTimes(3)
    expect(getCurrentShoppingList).toHaveBeenCalledTimes(3)
  })

  it("refreshes the current list after entry mutations", async () => {
    vi.mocked(addShoppingEntry).mockResolvedValue({
      success: true,
      entry: { id: 12, name: "Butter" }
    })
    vi.mocked(setShoppingEntryBought).mockResolvedValue({
      success: true,
      entry: { id: 12, bought: true }
    })
    vi.mocked(removeShoppingEntry).mockResolvedValue({ success: true })
    const kitchen = await readyKitchen()

    await act(async () => {
      await kitchen.value.addShoppingEntry({ name: "Butter" })
    })
    expect(addShoppingEntry).toHaveBeenCalledWith({ name: "Butter" })
    expect(getCurrentShoppingList).toHaveBeenCalledTimes(2)

    await act(async () => {
      await kitchen.value.setEntryBought(12, true)
    })
    expect(setShoppingEntryBought).toHaveBeenCalledWith(12, true)
    expect(getCurrentShoppingList).toHaveBeenCalledTimes(3)

    await act(async () => {
      await kitchen.value.removeEntry(12)
    })
    expect(removeShoppingEntry).toHaveBeenCalledWith(12)
    expect(getCurrentShoppingList).toHaveBeenCalledTimes(4)
  })

  it("refreshes inventory, current list and history after completion", async () => {
    vi.mocked(completeShoppingList).mockResolvedValue({
      success: true,
      list: { id: 20, current: true, entries: [] },
      suggestions: []
    })
    const kitchen = await readyKitchen()

    await act(async () => {
      await kitchen.value.completeList(10)
    })

    expect(completeShoppingList).toHaveBeenCalledWith(10)
    expect(getInventory).toHaveBeenCalledTimes(2)
    expect(getCurrentShoppingList).toHaveBeenCalledTimes(2)
    expect(getShoppingHistory).toHaveBeenCalledTimes(2)
  })

  it("loads an archived list without replacing current state", async () => {
    vi.mocked(getShoppingList).mockResolvedValue({
      success: true,
      list: { id: 9, current: false, entries: [] }
    })
    const kitchen = await readyKitchen()

    let detail
    await act(async () => {
      detail = await kitchen.value.getShoppingList(9)
    })

    expect(getShoppingList).toHaveBeenCalledWith(9)
    expect(detail.id).toBe(9)
    expect(kitchen.value.currentList.id).toBe(10)
  })

  it("keeps local state and exposes API errors", async () => {
    const kitchen = await readyKitchen()
    vi.mocked(getCurrentShoppingList).mockRejectedValue(
      Object.assign(new Error("Kitchen access required"), { status: 403 })
    )

    await act(async () => {
      await expect(kitchen.value.refreshCurrentList()).rejects.toThrow(
        "Kitchen access required"
      )
    })

    expect(kitchen.value.error).toBe("Kitchen access required")
    expect(kitchen.value.currentList.id).toBe(10)
    expect(kitchen.value.loading).toBe(false)
  })
})
