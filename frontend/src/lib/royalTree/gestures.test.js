import { describe, it, expect } from "vitest"
import { addPointer, movePointer, removePointer, gestureBetween } from "./gestures.js"

function pointer(pointerId, clientX, clientY) {
  return { pointerId, clientX, clientY }
}

function active(...points) {
  return points.reduce((pointers, point) => addPointer(pointers, pointer(...point)), new Map())
}

describe("gestures", () => {
  it("tracks, moves, and removes pointers by id", () => {
    let pointers = active([1, 10, 20], [2, 30, 40])
    pointers = movePointer(pointers, pointer(2, 35, 45))
    expect(pointers.get(1)).toEqual({ x: 10, y: 20 })
    expect(pointers.get(2)).toEqual({ x: 35, y: 45 })

    pointers = removePointer(pointers, 1)
    expect(pointers.has(1)).toBe(false)
    expect(pointers.get(2)).toEqual({ x: 35, y: 45 })
  })

  it("ignores movement for a pointer that is no longer active", () => {
    const pointers = active([1, 10, 20])
    expect(movePointer(pointers, pointer(2, 30, 40))).toBe(pointers)
    expect(removePointer(pointers, 2)).toBe(pointers)
  })

  it("reports a single-finger pan", () => {
    const before = active([1, 10, 20])
    const after = movePointer(before, pointer(1, 16, 12))
    expect(gestureBetween(before, after)).toEqual({ kind: "pan", dx: 6, dy: -8 })
  })

  it("reports a two-finger zoom anchored between the fingers", () => {
    const before = active([1, 100, 100], [2, 200, 100])
    const after = active([1, 50, 100], [2, 250, 100])
    expect(gestureBetween(before, after)).toEqual({
      kind: "pinch",
      dx: 0,
      dy: 0,
      centroid: { x: 150, y: 100 },
      factor: 2
    })
  })

  it("moves and scales when the fingers move together and apart", () => {
    const before = active([1, 0, 0], [2, 100, 0])
    const after = active([1, 20, 30], [2, 170, 30])
    expect(gestureBetween(before, after)).toEqual({
      kind: "pinch",
      dx: 45,
      dy: 30,
      centroid: { x: 95, y: 30 },
      factor: 1.5
    })
  })

  it("does not create a jump when a finger is added or lifted", () => {
    const one = active([1, 100, 100])
    const two = addPointer(one, pointer(2, 200, 100))
    expect(gestureBetween(one, two)).toBeNull()

    const lifted = removePointer(two, 2)
    expect(gestureBetween(two, lifted)).toBeNull()
  })

  it("does not zoom when the fingers coincide", () => {
    const before = active([1, 100, 100], [2, 100, 100])
    const after = active([1, 90, 100], [2, 110, 100])
    expect(gestureBetween(before, after).factor).toBe(1)
  })
})
