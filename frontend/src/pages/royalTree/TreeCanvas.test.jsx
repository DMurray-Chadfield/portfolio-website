import { describe, it, expect, vi } from "vitest"
import { fireEvent, render } from "@testing-library/react"
import { renderToStaticMarkup } from "react-dom/server"
import TreeCanvas from "./TreeCanvas.jsx"
import data from "../../data/royalFamilyTree.json"

if (window.PointerEvent == null) {
  window.PointerEvent = class PointerEvent extends MouseEvent {
    constructor(type, init = {}) {
      super(type, init)
      this.pointerId = init.pointerId ?? 0
      this.pointerType = init.pointerType ?? ""
      this.isPrimary = init.isPrimary ?? false
    }
  }
}

function touch(pointerId, clientX, clientY) {
  return { pointerId, clientX, clientY, button: 0, buttons: 1, pointerType: "touch" }
}

function layerView(container) {
  const transform = container.querySelector(".royal-tree-layer").style.transform
  const match = /translate\(([^p]+)px, ([^p]+)px\) scale\(([^)]+)\)/.exec(transform)
  return { x: Number(match[1]), y: Number(match[2]), k: Number(match[3]) }
}

function pinch(container, from, to) {
  const canvas = container.querySelector(".royal-tree-canvas")
  fireEvent.pointerDown(canvas, touch(1, ...from[0]))
  fireEvent.pointerDown(canvas, touch(2, ...from[1]))
  fireEvent.pointerMove(window, touch(1, ...to[0]))
  fireEvent.pointerMove(window, touch(2, ...to[1]))
  fireEvent.pointerUp(window, touch(1, ...to[0]))
  fireEvent.pointerUp(window, touch(2, ...to[1]))
}

describe("TreeCanvas", () => {
  it("renders a chip for every person and an edge path per family", () => {
    const html = renderToStaticMarkup(<TreeCanvas data={data} expandedId={null} onSelect={() => {}} />)
    expect(html).toContain("Aethelwulf")
    expect(html).toContain("Emma of Normandy")
    expect(html).toContain("<path")
    expect(html).toContain("royal-tree-dot")
    expect(html).toContain("<circle")
  })

  it("renders the expanded node's card", () => {
    const html = renderToStaticMarkup(<TreeCanvas data={data} expandedId="alfred" onSelect={() => {}} />)
    expect(html).toContain("royal-tree-card")
  })

  it("renders zoom controls", () => {
    const html = renderToStaticMarkup(<TreeCanvas data={data} expandedId={null} onSelect={() => {}} />)
    expect(html).toContain("royal-tree-controls")
  })

  it("renders a tinted region and label for each house", () => {
    const html = renderToStaticMarkup(<TreeCanvas data={data} expandedId={null} onSelect={() => {}} />)
    expect(html).toContain("royal-tree-house-regions")
    expect(html).toContain("royal-tree-house-region")
    expect(html).toContain("royal-tree-house-label-prefix")
    expect(html).toContain("royal-tree-house-label-name")
    expect(html).toContain(">House of<")
    expect(html).toContain(">Wessex<")
    expect(html).toContain(">Saxe-Coburg and Gotha<")
    expect(html).toContain('title="House of Windsor"')
    expect(html).toContain('aria-label="House of Windsor"')
  })
})

describe("TreeCanvas touch gestures", () => {
  it("zooms around the midpoint between two touching fingers", () => {
    const { container } = render(<TreeCanvas data={data} expandedId={null} onSelect={() => {}} />)
    pinch(container, [[100, 100], [200, 100]], [[50, 100], [250, 100]])

    const view = layerView(container)
    expect(view.k).toBeCloseTo(2)
    expect(view.x).toBeCloseTo(-150)
    expect(view.y).toBeCloseTo(-100)
  })

  it("keeps panning with the remaining finger after one lifts", () => {
    const { container } = render(<TreeCanvas data={data} expandedId={null} onSelect={() => {}} />)
    const canvas = container.querySelector(".royal-tree-canvas")
    fireEvent.pointerDown(canvas, touch(1, 100, 100))
    fireEvent.pointerDown(canvas, touch(2, 200, 100))
    fireEvent.pointerMove(window, touch(1, 50, 100))
    fireEvent.pointerMove(window, touch(2, 250, 100))
    fireEvent.pointerUp(window, touch(2, 250, 100))
    fireEvent.pointerMove(window, touch(1, 60, 110))

    const view = layerView(container)
    expect(view.k).toBeCloseTo(2)
    expect(view.x).toBeCloseTo(-140)
    expect(view.y).toBeCloseTo(-90)
  })

  it("does not select a person when a pinch ends on their chip", () => {
    const onSelect = vi.fn()
    const { container } = render(<TreeCanvas data={data} expandedId={null} onSelect={onSelect} />)
    const chip = container.querySelector(".royal-tree-chip-monarch")
    const canvas = container.querySelector(".royal-tree-canvas")

    fireEvent.pointerDown(chip, touch(1, 100, 100))
    fireEvent.pointerDown(canvas, touch(2, 200, 100))
    fireEvent.pointerMove(window, touch(1, 50, 100))
    fireEvent.pointerMove(window, touch(2, 250, 100))
    fireEvent.pointerUp(window, touch(1, 50, 100))
    fireEvent.pointerUp(window, touch(2, 250, 100))
    fireEvent.click(chip, { detail: 1 })

    expect(onSelect).not.toHaveBeenCalled()
  })

  it("still selects a person on an ordinary tap after a pinch", () => {
    const onSelect = vi.fn()
    const { container } = render(<TreeCanvas data={data} expandedId={null} onSelect={onSelect} />)
    const chip = container.querySelector(".royal-tree-chip-monarch")

    pinch(container, [[100, 100], [200, 100]], [[50, 100], [250, 100]])
    fireEvent.pointerDown(chip, touch(3, 100, 100))
    fireEvent.pointerUp(window, touch(3, 100, 100))
    fireEvent.click(chip, { detail: 1 })

    expect(onSelect).toHaveBeenCalledTimes(1)
    expect(onSelect.mock.calls[0][0]).toEqual(expect.any(String))
  })

  it("still activates a person from the keyboard after a pinch", () => {
    const onSelect = vi.fn()
    const { container } = render(<TreeCanvas data={data} expandedId={null} onSelect={onSelect} />)
    const chip = container.querySelector(".royal-tree-chip-monarch")

    pinch(container, [[100, 100], [200, 100]], [[50, 100], [250, 100]])
    fireEvent.click(chip, { detail: 0 })

    expect(onSelect).toHaveBeenCalledTimes(1)
  })

  it("still zooms with the controls after a pinch", () => {
    const { container, getByLabelText } = render(
      <TreeCanvas data={data} expandedId={null} onSelect={() => {}} />
    )

    pinch(container, [[100, 100], [200, 100]], [[50, 100], [250, 100]])
    fireEvent.click(getByLabelText("Zoom in"), { detail: 1 })

    expect(layerView(container).k).toBeCloseTo(2.2)
  })
})
