import { Navigate, useLocation } from "react-router-dom"
import { useAuth } from "../context/AuthContext"

function ProtectedRoute({ children, requireKitchen = false }) {
  const { user, isLoading } = useAuth()
  const location = useLocation()

  if (isLoading) {
    return (
      <section className="status-page">
        <p>Checking your session...</p>
      </section>
    )
  }

  if (user === null) {
    return (
      <Navigate
        to="/login"
        replace
        state={{ from: location.pathname }}
      />
    )
  }

  if (requireKitchen && user.canAccessKitchen !== true) {
    return (
      <section className="status-page">
        <p className="eyebrow">Restricted Area</p>
        <h1>Access denied</h1>
        <p>Your account does not have access to the Kitchen.</p>
      </section>
    )
  }

  return children
}

export default ProtectedRoute
