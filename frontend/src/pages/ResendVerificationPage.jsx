import { useEffect, useState } from "react"
import { Link, useLocation, useNavigate } from "react-router-dom"
import { useAuth } from "../context/AuthContext"
import { resendVerification } from "../lib/account/api"

const AcceptedMessage =
  "If the email is eligible, verification instructions will be sent."

function ResendVerificationPage() {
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

    const result = await resendVerification(email.trim())
    setIsSubmitting(false)

    if (!result.success) {
      setError(result.error ?? "Unable to resend verification email")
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
            <Link to="/signup">Create account</Link>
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
        <h1>Resend verification</h1>
        <p>Request another verification link for your account email.</p>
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
            {isSubmitting ? "Sending..." : "Resend verification email"}
          </button>
          <p className="form-note">
            Need an account? <Link to="/signup">Create account</Link>
          </p>
          <p className="form-note">
            <Link to="/login">Back to login</Link>
          </p>
        </form>
      </div>
    </section>
  )
}

export default ResendVerificationPage
