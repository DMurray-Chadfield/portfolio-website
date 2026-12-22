import { useEffect, useState } from "react"
import { Link, useLocation, useNavigate } from "react-router-dom"
import { useAuth } from "../context/AuthContext"
import { requestPasswordReset } from "../lib/account/api"

const AcceptedMessage =
  "If the email is eligible, account instructions will be sent."

function ForgotPasswordPage() {
  const location = useLocation()
  const [email, setEmail] = useState(location.state?.email ?? "")
  const [error, setError] = useState("")
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [accepted, setAccepted] = useState(false)
  const [acceptedMessage, setAcceptedMessage] = useState(AcceptedMessage)
  const { user } = useAuth()
  const navigate = useNavigate()

  useEffect(() => {
    if (user !== null) {
      navigate("/profile", { replace: true })
    }
  }, [user, navigate])

  const handleSubmit = async (event) => {
    event.preventDefault()
    setError("")
    setIsSubmitting(true)

    const result = await requestPasswordReset(email.trim())
    setIsSubmitting(false)

    if (!result.success) {
      setError(result.error ?? "Unable to request password reset")
      return
    }

    setAcceptedMessage(result.message ?? AcceptedMessage)
    setAccepted(true)
  }

  if (accepted) {
    return (
      <section className="login-page">
        <div className="login-panel">
          <h1>Check your inbox</h1>
          <p>{acceptedMessage}</p>
          <p className="form-note">
            <Link to="/login">Back to login</Link>
          </p>
          <p className="form-note">
            <Link to="/resend-verification">Resend verification email</Link>
          </p>
        </div>
      </section>
    )
  }

  return (
    <section className="login-page">
      <div className="login-panel">
        <h1>Forgot password</h1>
        <p>Enter your account email to request password reset instructions.</p>
        <form onSubmit={handleSubmit} className="login-form">
          <label htmlFor="email">Email</label>
          <input
            id="email"
            type="email"
            autoComplete="email"
            value={email}
            onChange={(event) => setEmail(event.target.value)}
            required
          />
          {error !== "" && (
            <p className="form-error" role="alert">
              {error}
            </p>
          )}
          <button type="submit" disabled={isSubmitting}>
            {isSubmitting ? "Sending..." : "Send reset instructions"}
          </button>
          <p className="form-note">
            <Link to="/login">Back to login</Link>
          </p>
          <p className="form-note">
            <Link to="/resend-verification">Resend verification email</Link>
          </p>
        </form>
      </div>
    </section>
  )
}

export default ForgotPasswordPage
