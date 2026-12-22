import { useEffect, useState } from "react"
import { Link, useLocation, useNavigate } from "react-router-dom"
import { useAuth } from "../context/AuthContext"

function LoginPage() {
  const [email, setEmail] = useState("")
  const [password, setPassword] = useState("")
  const [error, setError] = useState("")
  const [errorCode, setErrorCode] = useState(null)
  const [isSubmitting, setIsSubmitting] = useState(false)
  const { user, login } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const nextPath = location.state?.from ?? "/profile"

  useEffect(() => {
    if (user !== null) {
      navigate("/profile", { replace: true })
    }
  }, [user, navigate])

  const handleSubmit = async (event) => {
    event.preventDefault()
    setError("")
    setErrorCode(null)
    setIsSubmitting(true)
    const result = await login(email.trim(), password)
    setIsSubmitting(false)

    if (result.success) {
      navigate(nextPath, { replace: true })
      return
    }

    setError(result.error)
    setErrorCode(result.code ?? null)
  }

  return (
    <section className="login-page">
      <div className="login-panel">
        <h1>Login</h1>
        <p>Use your account credentials to access your profile.</p>
        {location.state?.verified === true && (
          <p className="form-status" role="status">
            Email verified. You can now log in.
          </p>
        )}
        {location.state?.passwordReset === true && (
          <p className="form-status" role="status">
            Password reset. You can now log in with your new password.
          </p>
        )}
        <form onSubmit={handleSubmit} className="login-form">
          <label htmlFor="email">Email</label>
          <input
            id="email"
            type="email"
            autoComplete="username"
            value={email}
            onChange={(event) => setEmail(event.target.value)}
            required
          />
          <label htmlFor="password">Password</label>
          <input
            id="password"
            type="password"
            autoComplete="current-password"
            value={password}
            onChange={(event) => setPassword(event.target.value)}
            required
          />
          {error !== "" && (
            <p className="form-error" role="alert">
              {error}
              {errorCode === "EMAIL_NOT_VERIFIED" && (
                <>
                  {" "}
                  <Link
                    to="/resend-verification"
                    state={{ email: email.trim() }}
                  >
                    Resend verification email
                  </Link>
                </>
              )}
            </p>
          )}
          <button type="submit" disabled={isSubmitting}>
            {isSubmitting ? "Signing in..." : "Sign in"}
          </button>
          <p className="form-note">
            <Link to="/forgot-password" state={{ email: email.trim() }}>
              Forgot password?
            </Link>
          </p>
          <p className="form-note">
            Need an account? <Link to="/signup">Create account</Link>
          </p>
        </form>
      </div>
    </section>
  )
}

export default LoginPage
