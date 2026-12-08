import { Link, Outlet } from "react-router";
import { useAuth } from "../auth/AuthContext";

export default function Layout() {
  const { session, config, logout } = useAuth();
  return (
    <div className="app">
      <header>
        <Link to="/" className="brand">ZIVA LOS <span>prototype</span></Link>
        <Link to="/reports" className="nav">Reports</Link>
        <span className="client">{session.clientId}{config ? ` · ${config.product.replaceAll("_", " ")}` : ""}</span>
        <span className="who">{session.fullName} · <b>{session.role}</b></span>
        <button className="ghost light" onClick={logout}>Log out</button>
      </header>
      <main>
        <Outlet />
      </main>
    </div>
  );
}