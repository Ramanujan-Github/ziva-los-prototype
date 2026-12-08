import { useState } from "react";
import { Navigate, useNavigate } from "react-router";
import { useAuth } from "../auth/AuthContext";
import { errMsg } from "../api";

const DEMO_USERS = [
  "nivara.sales", "nivara.credit", "nivara.approver", "nivara.ops",
  "varth.sales", "varth.credit", "varth.ops",
];
const SHOW_DEMO = import.meta.env.VITE_SHOW_DEMO_USERS !== "false";

export default function Login() {
  const { session, login } = useAuth();
  const navigate = useNavigate();
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [err, setErr] = useState("");
  const [busy, setBusy] = useState(false);

  if (session) return <Navigate to="/" replace />;

  const submit = async (e) => {
    e.preventDefault();
    setBusy(true);
    setErr("");
    try {
      await login(username.trim(), password);
      navigate("/", { replace: true });
    } catch (e) {
      setErr(errMsg(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="login-page">
      <form className="card login" onSubmit={submit}>
        <h1>ZIVA LOS</h1>
        <p className="muted">Loan origination prototype</p>
        <label>Username
          <input value={username} onChange={(e) => setUsername(e.target.value)} autoFocus required />
        </label>
        <label>Password
          <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} required />
        </label>
        {err && <p className="error">{err}</p>}
        <button type="submit" disabled={busy}>{busy ? "Signing in…" : "Sign in"}</button>

        {SHOW_DEMO && (
          <div className="demo">
            <p className="muted">Demo accounts (password <code>Demo@123</code>)</p>
            <div className="chips">
              {DEMO_USERS.map((u) => (
                <button type="button" key={u} className="chip"
                        onClick={() => { setUsername(u); setPassword("Demo@123"); }}>
                  {u}
                </button>
              ))}
            </div>
          </div>
        )}
      </form>
    </div>
  );
}