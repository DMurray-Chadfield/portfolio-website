import { useState } from "react"
import { describe, expect, it, vi } from "vitest"
import { fireEvent, render, screen } from "@testing-library/react"
import PasswordField from "./PasswordField"

function ControlledPasswordField({
  initialValue = "correct horse",
  onChange,
  ...props
}) {
  const [value, setValue] = useState(initialValue)

  return (
    <PasswordField
      {...props}
      value={value}
      onChange={(event) => {
        onChange?.(event.target.value)
        setValue(event.target.value)
      }}
    />
  )
}

describe("PasswordField", () => {
  it("renders a masked password input by default", () => {
    render(<ControlledPasswordField autoComplete="new-password" />)

    const input = screen.getByLabelText("Password")
    const toggle = screen.getByRole("button", { name: "Show password" })

    expect(input).toHaveAttribute("type", "password")
    expect(input).toHaveAttribute("id", "password")
    expect(input).toBeRequired()
    expect(input).toHaveAttribute("autocomplete", "new-password")
    expect(toggle).toHaveAttribute("type", "button")
    expect(toggle).toHaveAttribute("aria-controls", "password")
    expect(toggle).toHaveAttribute("aria-pressed", "false")
  })

  it("reveals the same value when Show password is clicked", () => {
    render(<ControlledPasswordField autoComplete="new-password" />)

    const input = screen.getByLabelText("Password")
    fireEvent.click(screen.getByRole("button", { name: "Show password" }))

    expect(input).toHaveAttribute("type", "text")
    expect(input).toHaveValue("correct horse")
    const toggle = screen.getByRole("button", { name: "Hide password" })
    expect(toggle).toHaveAttribute("aria-pressed", "true")
  })

  it("restores masking when Hide password is clicked", () => {
    render(<ControlledPasswordField autoComplete="new-password" />)

    const input = screen.getByLabelText("Password")
    fireEvent.click(screen.getByRole("button", { name: "Show password" }))
    fireEvent.click(screen.getByRole("button", { name: "Hide password" }))

    expect(input).toHaveAttribute("type", "password")
    const toggle = screen.getByRole("button", { name: "Show password" })
    expect(toggle).toHaveAttribute("aria-pressed", "false")
  })

  it("calls onChange and preserves the updated value", () => {
    const onChange = vi.fn()
    render(
      <ControlledPasswordField
        initialValue=""
        autoComplete="new-password"
        onChange={onChange}
      />
    )

    const input = screen.getByLabelText("Password")
    fireEvent.change(input, { target: { value: "new secret" } })

    expect(onChange).toHaveBeenCalledTimes(1)
    expect(onChange).toHaveBeenCalledWith("new secret")
    expect(input).toHaveValue("new secret")
  })

  it("supports custom id, label, and optional input", () => {
    render(
      <ControlledPasswordField
        id="confirm-password"
        label="Confirm password"
        autoComplete="new-password"
        required={false}
      />
    )

    const input = screen.getByLabelText("Confirm password")
    const toggle = screen.getByRole("button", { name: "Show password" })

    expect(input).toHaveAttribute("id", "confirm-password")
    expect(input).not.toBeRequired()
    expect(toggle).toHaveAttribute("aria-controls", "confirm-password")
  })
})
