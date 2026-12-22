import { useEffect, useRef, useState } from "react"
import { Link, useNavigate } from "react-router-dom"
import PasswordField from "../components/PasswordField"
import { useAuth } from "../context/AuthContext"
import { resetPassword } from "../lib/account/api"
import {
  clearFragment,
  readFragmentToken,
  TokenPattern
} from "../lib/account/token"

const InvalidMessage = "Reset link is invalid or expired"

function ResetPasswordPage() {
  const [status, setStatus] = useState("preparing")
  const [password, setPassword] = useState("")
  const [error, setError] = useState("")
  const [isSubmitting, setIsSubmitting] = useState(false)
  const tokenRef = useRef("")
  const startedRef = useRef(false)
  const { refreshSession } = useAuth()
  const navigate = useNavigate()

  useEffect(() => {
    if (startedRef.current) return
    startedRef.current = true

    tokenRef.current = readFragmentToken()
    clearFragment()

    setStatus(TokenPattern.test(tokenRef.current) ? "ready" : "recovery")
  }, [])

  const handleSubmit = async (event) => {
    event.preventDefault()
    setError("")
    setIsSubmitting(true)

    try {
      const result = await resetPassword({
        token: tokenRef.current,
        password
      })

      if (result.success) {
        await refreshSession().catch(() => {})
        navigate("/login", { replace: true, state: { passwordReset: true } })
        return
      }

      setError(result.error ?? "Unable to reset password")
      if (result.error === InvalidMessage) {
        setStatus("invalid")
      }
    } catch {
      setError("Network error")
    } finally {
      setIsSubmitting(false)
    }
  }

  if (status === "preparing") {
    return (
      <section className="login-page">
        <div className="login-panel">
          <h1>Reset password</h1>
          <p className="form-status" role="status">
            Preparing password reset...
          </p>
        </div>
      </section>
    )
  }

  if (status === "recovery" || status === "invalid") {
    return (
      <section className="login-page">
        <div className="login-panel">
          <h1>Reset password</h1>
          <p className="form-error" role="alert">
            {InvalidMessage}
          </p>
          <p className="form-note">
            <Link to="/forgot-password">Request a new reset link</Link>
          </p>
          <p className="form-note">
            <Link to="/login">Back to login</Link>
          </p>
        </div>
      </section>
    )
  }

  return (
    <section className="login-page">
      <div className="login-panel">
        <h1>Reset password</h1>
        <p>Choose a new password for your account.</p>
        <form onSubmit={handleSubmit} className="login-form">
          <PasswordField
            id="new-password"
            label="New password"
            value={password}
            onChange={(event) => setPassword(event.target.value)}
            autoComplete="new-password"
          />
          {error !== "" && (
            <p className="form-error" role="alert">
              {error}
            </p>
          )}
          <button type="submit" disabled={isSubmitting}>
            {isSubmitting ? "Resetting..." : "Reset password"}
          </button>
          <p className="form-note">
            <Link to="/forgot-password">Request a new reset link</Link>
          </p>
          <p className="form-note">
            <Link to="/login">Back to login</Link>
          </p>
        </form>
      </div>
    </section>
  )
}

export default ResetPasswordPage
