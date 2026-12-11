import { Link } from "react-router-dom"

function Footer() {
  return (
    <footer className="site-footer">
      <nav className="site-footer-nav" aria-label="Legal">
        <Link to="/privacy">Privacy Policy</Link>
        <Link to="/terms">Terms of Service</Link>
      </nav>
    </footer>
  )
}

export default Footer
