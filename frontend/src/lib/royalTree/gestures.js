function position(pointer) {
  return { x: pointer.clientX, y: pointer.clientY }
}

function midpoint(first, second) {
  return { x: (first.x + second.x) / 2, y: (first.y + second.y) / 2 }
}

function distance(first, second) {
  return Math.hypot(first.x - second.x, first.y - second.y)
}

export function addPointer(pointers, pointer) {
  const next = new Map(pointers)
  next.set(pointer.pointerId, position(pointer))
  return next
}

export function movePointer(pointers, pointer) {
  if (!pointers.has(pointer.pointerId)) return pointers
  const next = new Map(pointers)
  next.set(pointer.pointerId, position(pointer))
  return next
}

export function removePointer(pointers, pointerId) {
  if (!pointers.has(pointerId)) return pointers
  const next = new Map(pointers)
  next.delete(pointerId)
  return next
}

export function gestureBetween(previous, current) {
  if (previous.size !== current.size) return null

  if (current.size === 1) {
    const [id] = current.keys()
    const before = previous.get(id)
    if (before == null) return null
    const after = current.get(id)
    return { kind: "pan", dx: after.x - before.x, dy: after.y - before.y }
  }

  if (current.size === 2) {
    const ids = [...current.keys()]
    const before = ids.map((id) => previous.get(id) ?? null)
    if (before.some((point) => point == null)) return null
    const after = ids.map((id) => current.get(id))
    const beforeMid = midpoint(before[0], before[1])
    const afterMid = midpoint(after[0], after[1])
    const beforeDistance = distance(before[0], before[1])
    const afterDistance = distance(after[0], after[1])
    const factor = beforeDistance > 0 && afterDistance > 0 ? afterDistance / beforeDistance : 1
    return {
      kind: "pinch",
      dx: afterMid.x - beforeMid.x,
      dy: afterMid.y - beforeMid.y,
      centroid: afterMid,
      factor
    }
  }

  return null
}
