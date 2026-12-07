import { useEffect, useState } from "react"
import { Link, useNavigate } from "react-router-dom"
import { useAuth } from "../context/AuthContext"
import { signup } from "../lib/account/api"

const AcceptedMessage =
  "If the email is eligible, verification instructions will be sent."

function SignupPage() {
  const [name, setName] = useState("")
  const [email, setEmail] = useState("")
  const [password, setPassword] = useState("")
  const [tosAccepted, setTosAccepted] = useState(false)
  const [error, setError] = useState("")
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [acceptedEmail, setAcceptedEmail] = useState(null)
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

    const submittedEmail = email.trim()
    const result = await signup({
      email: submittedEmail,
      password,
      name: name.trim() === "" ? null : name,
      tosAccepted
    })
    setIsSubmitting(false)

    if (!result.success) {
      setError(result.error ?? "Unable to create account")
      return
    }

    setPassword("")
    setAcceptedMessage(result.message ?? AcceptedMessage)
    setAcceptedEmail(submittedEmail)
  }

  if (acceptedEmail !== null) {
    return (
      <section className="login-page">
        <div className="login-panel">
          <h1>Check your inbox</h1>
          <p>{acceptedMessage}</p>
          <p className="form-note">
            Didn&apos;t receive it?{" "}
            <Link
              to="/resend-verification"
              state={{ email: acceptedEmail }}
            >
              Resend verification email
            </Link>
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
        <h1>Create account</h1>
        <p>Register with your email address and verify it to sign in.</p>
        <form onSubmit={handleSubmit} className="login-form">
          <label htmlFor="name">Name (optional)</label>
          <input
            id="name"
            type="text"
            autoComplete="name"
            value={name}
            onChange={(event) => setName(event.target.value)}
          />
          <label htmlFor="email">Email</label>
          <input
            id="email"
            type="email"
            autoComplete="email"
            value={email}
            onChange={(event) => setEmail(event.target.value)}
            required
          />
          <label htmlFor="password">Password</label>
          <input
            id="password"
            type="password"
            autoComplete="new-password"
            value={password}
            onChange={(event) => setPassword(event.target.value)}
            required
          />
          <div className="form-check">
            <input
              id="terms"
              type="checkbox"
              checked={tosAccepted}
              onChange={(event) => setTosAccepted(event.target.checked)}
              required
            />
            <label htmlFor="terms">
              I agree to the <Link to="/terms">Terms of Service</Link>.
            </label>
          </div>
          <p className="form-note">
            Read the <Link to="/privacy">Privacy Policy</Link> to understand how
            account data is handled.
          </p>
          <p className="form-note">
            Your email address is used only for account verification and
            essential account messages.
          </p>
          {error !== "" && (
            <p className="form-error" role="alert">
              {error}
            </p>
          )}
          <button type="submit" disabled={isSubmitting}>
            {isSubmitting ? "Creating account..." : "Create account"}
          </button>
          <p className="form-note">
            Already have an account? <Link to="/login">Sign in</Link>
          </p>
        </form>
      </div>
    </section>
  )
}

export default SignupPage
