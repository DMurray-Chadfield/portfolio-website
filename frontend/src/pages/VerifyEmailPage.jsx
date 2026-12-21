import { useEffect, useRef, useState } from "react"
import { Link } from "react-router-dom"
import { verifyEmail } from "../lib/account/api"
import {
  clearFragment,
  readFragmentToken,
  TokenPattern
} from "../lib/account/token"

const InvalidMessage = "Verification link is invalid or expired"

function VerifyEmailPage() {
  const [status, setStatus] = useState("verifying")
  const tokenRef = useRef("")
  const startedRef = useRef(false)

  useEffect(() => {
    if (startedRef.current) return
    startedRef.current = true

    tokenRef.current = readFragmentToken()
    clearFragment()

    if (!TokenPattern.test(tokenRef.current)) {
      setStatus("invalid")
      return
    }

    verifyEmail(tokenRef.current)
      .then((result) => {
        setStatus(result.success ? "success" : "invalid")
      })
      .catch(() => {
        setStatus("invalid")
      })
  }, [])

  if (status === "success") {
    return (
      <section className="login-page">
        <div className="login-panel">
          <h1>Email verified</h1>
          <p className="form-status" role="status">
            Your email has been verified.
          </p>
          <p className="form-note">
            <Link to="/login" state={{ verified: true }}>
              Continue to login
            </Link>
          </p>
        </div>
      </section>
    )
  }

  return (
    <section className="login-page">
      <div className="login-panel">
        <h1>{status === "verifying" ? "Verify your email" : "Verification failed"}</h1>
        {status === "verifying" ? (
          <p className="form-status" role="status">
            Verifying your email...
          </p>
        ) : (
          <>
            <p className="form-error" role="alert">
              {InvalidMessage}
            </p>
            <p className="form-note">
              <Link to="/resend-verification">Resend verification email</Link>
            </p>
          </>
        )}
      </div>
    </section>
  )
}

export default VerifyEmailPage
