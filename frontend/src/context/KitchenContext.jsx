import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState
} from "react"
import * as kitchenApi from "../lib/kitchen/api"

const KitchenContext = createContext(null)

function messageFor(error) {
  return error instanceof Error ? error.message : "Request failed"
}

export function KitchenProvider({ children }) {
  const [inventory, setInventory] = useState([])
  const [currentList, setCurrentList] = useState(null)
  const [suggestions, setSuggestions] = useState([])
  const [history, setHistory] = useState([])
  const [pendingRequests, setPendingRequests] = useState(0)
  const [error, setError] = useState(null)

  const run = useCallback(async (operation) => {
    setPendingRequests((count) => count + 1)
    setError(null)

    try {
      return await operation()
    } catch (requestError) {
      setError(messageFor(requestError))
      throw requestError
    } finally {
      setPendingRequests((count) => count - 1)
    }
  }, [])

  const refreshInventory = useCallback(async () => {
    const payload = await run(() => kitchenApi.getInventory())
    const nextInventory = payload.inventory ?? []
    setInventory(nextInventory)
    return nextInventory
  }, [run])

  const refreshCurrentList = useCallback(async () => {
    const payload = await run(() => kitchenApi.getCurrentShoppingList())
    setCurrentList(payload.list ?? null)
    setSuggestions(payload.suggestions ?? [])
    return payload
  }, [run])

  const refreshHistory = useCallback(async () => {
    const payload = await run(() => kitchenApi.getShoppingHistory())
    const nextHistory = payload.lists ?? []
    setHistory(nextHistory)
    return nextHistory
  }, [run])

  useEffect(() => {
    Promise.allSettled([
      refreshInventory(),
      refreshCurrentList(),
      refreshHistory()
    ])
  }, [refreshInventory, refreshCurrentList, refreshHistory])

  const saveStockItem = useCallback(async (input) => {
    const payload =
      input.id == null
        ? await run(() => kitchenApi.createStockItem(input))
        : await run(() => kitchenApi.updateStockItem(input.id, input))

    await Promise.all([refreshInventory(), refreshCurrentList()])
    return payload.item
  }, [refreshCurrentList, refreshInventory, run])

  const deleteStockItem = useCallback(async (id) => {
    await run(() => kitchenApi.deleteStockItem(id))
    await Promise.all([refreshInventory(), refreshCurrentList()])
  }, [refreshCurrentList, refreshInventory, run])

  const addShoppingEntry = useCallback(async (input) => {
    const payload = await run(() => kitchenApi.addShoppingEntry(input))
    await refreshCurrentList()
    return payload.entry
  }, [refreshCurrentList, run])

  const setEntryBought = useCallback(async (entryId, bought) => {
    const payload = await run(() =>
      kitchenApi.setShoppingEntryBought(entryId, bought)
    )
    await refreshCurrentList()
    return payload.entry
  }, [refreshCurrentList, run])

  const removeEntry = useCallback(async (entryId) => {
    await run(() => kitchenApi.removeShoppingEntry(entryId))
    await refreshCurrentList()
  }, [refreshCurrentList, run])

  const completeList = useCallback(async (listId) => {
    const payload = await run(() => kitchenApi.completeShoppingList(listId))
    await Promise.all([
      refreshInventory(),
      refreshCurrentList(),
      refreshHistory()
    ])
    return payload
  }, [refreshCurrentList, refreshHistory, refreshInventory, run])

  const getShoppingList = useCallback(async (listId) => {
    const payload = await run(() => kitchenApi.getShoppingList(listId))
    return payload.list
  }, [run])

  const value = useMemo(
    () => ({
      inventory,
      currentList,
      suggestions,
      history,
      loading: pendingRequests > 0,
      error,
      refreshInventory,
      refreshCurrentList,
      refreshHistory,
      saveStockItem,
      deleteStockItem,
      addShoppingEntry,
      setEntryBought,
      removeEntry,
      completeList,
      getShoppingList
    }),
    [
      addShoppingEntry,
      completeList,
      currentList,
      deleteStockItem,
      error,
      getShoppingList,
      history,
      inventory,
      pendingRequests,
      refreshCurrentList,
      refreshHistory,
      refreshInventory,
      removeEntry,
      saveStockItem,
      setEntryBought,
      suggestions
    ]
  )

  return (
    <KitchenContext.Provider value={value}>{children}</KitchenContext.Provider>
  )
}

export function useKitchen() {
  const context = useContext(KitchenContext)
  if (context === null) {
    throw new Error("useKitchen must be used inside KitchenProvider")
  }
  return context
}
