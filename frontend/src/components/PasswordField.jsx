import { useState } from "react"

function PasswordField({
  id = "password",
  label = "Password",
  value,
  onChange,
  autoComplete,
  required = true
}) {
  const [isVisible, setIsVisible] = useState(false)

  return (
    <>
      <label htmlFor={id}>{label}</label>
      <div className="password-field">
        <input
          id={id}
          type={isVisible ? "text" : "password"}
          autoComplete={autoComplete}
          value={value}
          onChange={onChange}
          required={required}
        />
        <button
          type="button"
          className="password-toggle"
          aria-controls={id}
          aria-pressed={isVisible}
          onClick={() => setIsVisible((visible) => !visible)}
        >
          {isVisible ? "Hide password" : "Show password"}
        </button>
      </div>
    </>
  )
}

export default PasswordField
