export class KitchenApiError extends Error {
  constructor(message, status) {
    super(message)
    this.name = "KitchenApiError"
    this.status = status
  }
}

async function requestJson(path, options = {}) {
  const init = {
    method: options.method ?? "GET",
    credentials: "include",
    headers: {
      Accept: "application/json"
    }
  }

  if (options.body !== undefined) {
    init.headers["Content-Type"] = "application/json"
    init.body = JSON.stringify(options.body)
  }

  let response
  try {
    response = await fetch(path, init)
  } catch {
    throw new KitchenApiError("Network error", 0)
  }

  const rawBody = await response.text()
  const payload = parsePayload(rawBody)

  if (!response.ok || payload?.success === false) {
    throw new KitchenApiError(
      payload?.error ?? `Request failed (${response.status})`,
      response.status
    )
  }

  return payload ?? {}
}

function parsePayload(rawBody) {
  if (rawBody === "") {
    return null
  }

  try {
    return JSON.parse(rawBody)
  } catch {
    return null
  }
}

export function getInventory() {
  return requestJson("/api/kitchen/inventory")
}

export function createStockItem(input) {
  return requestJson("/api/kitchen/inventory", {
    method: "POST",
    body: input
  })
}

export function updateStockItem(id, input) {
  return requestJson(`/api/kitchen/inventory/${id}`, {
    method: "PATCH",
    body: input
  })
}

export function deleteStockItem(id) {
  return requestJson(`/api/kitchen/inventory/${id}`, {
    method: "DELETE"
  })
}

export function getCurrentShoppingList() {
  return requestJson("/api/kitchen/shopping-lists/current")
}

export function addShoppingEntry(input) {
  return requestJson("/api/kitchen/shopping-lists/current/entries", {
    method: "POST",
    body: input
  })
}

export function setShoppingEntryBought(entryId, bought) {
  return requestJson(`/api/kitchen/shopping-entries/${entryId}`, {
    method: "PATCH",
    body: { bought }
  })
}

export function removeShoppingEntry(entryId) {
  return requestJson(`/api/kitchen/shopping-entries/${entryId}`, {
    method: "DELETE"
  })
}

export function completeShoppingList(listId) {
  return requestJson(`/api/kitchen/shopping-lists/${listId}/complete`, {
    method: "POST"
  })
}

export function getShoppingHistory() {
  return requestJson("/api/kitchen/shopping-lists/completed")
}

export function getShoppingList(listId) {
  return requestJson(`/api/kitchen/shopping-lists/${listId}`)
}

export function shoppingListExportUrl(listId, format) {
  const query = new URLSearchParams({ format })
  return `/api/kitchen/shopping-lists/${listId}/export?${query.toString()}`
}

export async function getShoppingListExport(listId, format) {
  const path = shoppingListExportUrl(listId, format)

  let response
  try {
    response = await fetch(path, {
      credentials: "include",
      headers: {
        Accept: "text/plain"
      }
    })
  } catch {
    throw new KitchenApiError("Network error", 0)
  }

  const rawBody = await response.text()

  if (!response.ok) {
    const payload = parsePayload(rawBody)
    throw new KitchenApiError(
      payload?.error ?? `Request failed (${response.status})`,
      response.status
    )
  }

  return rawBody
}
