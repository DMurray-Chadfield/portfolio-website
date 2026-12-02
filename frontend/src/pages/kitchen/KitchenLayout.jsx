import { NavLink, Outlet } from "react-router-dom"
import "./kitchen.css"

function KitchenLayout() {
  return (
    <section className="kitchen-shell">
      <header className="kitchen-shell-header">
        <p className="eyebrow">Shared Workspace</p>
        <h1>Kitchen</h1>
        <nav className="kitchen-shell-nav" aria-label="Kitchen">
          <NavLink to="/kitchen/inventory">Inventory</NavLink>
          <NavLink to="/kitchen/shopping">Shopping list</NavLink>
          <NavLink to="/kitchen/history">History</NavLink>
        </nav>
      </header>
      <div className="kitchen-shell-content">
        <Outlet />
      </div>
    </section>
  )
}

export default KitchenLayout
