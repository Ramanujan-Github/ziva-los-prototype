import { useEffect, useState } from "react";
import { Link, useNavigate } from "react-router";
import { useAuth } from "../auth/AuthContext";
import { api, errMsg, inr, label } from "../api";

export default function Queue() {
  const { session, config } = useAuth();
  const navigate = useNavigate();
  const [apps, setApps] = useState(null);
  const [mine, setMine] = useState(true);
  const [err, setErr] = useState("");

  useEffect(() => {
    api.list().then(setApps).catch((e) => setErr(errMsg(e)));
  }, []);

  if (err) return <p className="error">{err}</p>;
  if (!apps || !config) return <p>Loading…</p>;

  const owner = Object.fromEntries(config.stages.map((s) => [s.name, s.role]));
  const rows = mine
    ? apps.filter((a) => a.status === "ACTIVE" && owner[a.currentStage] === session.role)
    : apps;
  const count = (st) => apps.filter((a) => a.status === st).length;

  return (
    <section>
      <div className="bar">
        <h2>{mine ? "My queue" : "All applications"}</h2>
        <div className="stats">
          <span className="badge">{count("ACTIVE")} active</span>
          <span className="badge cleared">{count("COMPLETED")} disbursed</span>
          <span className="badge failed">{count("REJECTED")} rejected</span>
        </div>
        <label className="check">
          <input type="checkbox" checked={mine} onChange={(e) => setMine(e.target.checked)} />
          Only files waiting on {session.role}
        </label>
        {session.role === "SALES" && <Link className="button" to="/applications/new">+ New application</Link>}
      </div>

      <table>
        <thead>
          <tr><th>ID</th><th>Applicant</th><th>Loan</th><th>Stage</th><th>With</th><th>Status</th></tr>
        </thead>
        <tbody>
          {rows.map((a) => (
            <tr key={a.id} className="clickable" onClick={() => navigate(`/applications/${a.id}`)}>
              <td>{a.id}</td>
              <td>{a.applicantName}</td>
              <td>{inr(a.loanAmount)}</td>
              <td><span className="badge">{label(a.currentStage)}</span></td>
              <td>{a.status === "ACTIVE" ? owner[a.currentStage] : "-"}</td>
              <td><span className={`badge ${a.status.toLowerCase()}`}>{a.status}</span></td>
            </tr>
          ))}
          {rows.length === 0 && (
            <tr><td colSpan="6" className="muted">Nothing waiting on you right now</td></tr>
          )}
        </tbody>
      </table>
    </section>
  );
}