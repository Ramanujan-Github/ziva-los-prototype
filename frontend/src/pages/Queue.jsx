import { useEffect, useState } from "react";
import { Link, useNavigate } from "react-router";
import { useAuth } from "../auth/AuthContext";
import { api, errMsg, inr, label } from "../api";

const VIEWS = [
  { key: "mine", title: "My turn" },
  { key: "overdue", title: "Overdue" },
  { key: "all", title: "All" },
];

export default function Queue() {
  const { session } = useAuth();
  const navigate = useNavigate();
  const [items, setItems] = useState(null);
  const [view, setView] = useState("mine");
  const [err, setErr] = useState("");

  useEffect(() => {
    api.queue().then(setItems).catch((e) => setErr(errMsg(e)));
  }, []);

  if (err) return <p className="error">{err}</p>;
  if (!items) return <p>Loading…</p>;

  const counts = {
    mine: items.filter((i) => i.myTurn).length,
    overdue: items.filter((i) => i.overdueTracks > 0).length,
    all: items.length,
  };
  const rows = items
    .filter((i) => (view === "mine" ? i.myTurn : view === "overdue" ? i.overdueTracks > 0 : true))
    // most overdue first, then oldest file first
    .sort((a, b) => b.maxDaysOverdue - a.maxDaysOverdue || a.application.id - b.application.id);
  const status = (st) => items.filter((i) => i.application.status === st).length;

  return (
    <section>
      <div className="bar">
        <h2>Work queue</h2>
        <div className="stats">
          <span className="badge">{status("ACTIVE")} active</span>
          <span className="badge cleared">{status("COMPLETED")} disbursed</span>
          <span className="badge failed">{status("REJECTED")} rejected</span>
        </div>
        {session.role === "SALES" && <Link className="button" to="/applications/new">+ New application</Link>}
      </div>

      <div className="tabs">
        {VIEWS.map((v) => (
          <button key={v.key} className={view === v.key ? "tab active" : "tab"} onClick={() => setView(v.key)}>
            {v.title} <span className={v.key === "overdue" && counts.overdue ? "count bad" : "count"}>{counts[v.key]}</span>
          </button>
        ))}
      </div>

      <table>
        <thead>
          <tr><th>ID</th><th>Applicant</th><th>Loan</th><th>Stage</th><th>Waiting on</th><th>Tracks</th><th>Status</th></tr>
        </thead>
        <tbody>
          {rows.map(({ application: a, ...q }) => (
            <tr key={a.id} className="clickable" onClick={() => navigate(`/applications/${a.id}`)}>
              <td>{a.id}</td>
              <td>{a.applicantName}</td>
              <td>{inr(a.loanAmount)}</td>
              <td><span className="badge">{label(a.currentStage)}</span></td>
              <td>
                {q.stageOwner ?? "-"}
                {q.trackOwners.filter((r) => r !== q.stageOwner).length > 0 && (
                  <small className="muted"> · tracks: {q.trackOwners.filter((r) => r !== q.stageOwner).join(", ")}</small>
                )}
              </td>
              <td>
                {q.openTracks === 0 ? <span className="muted">-</span> : <>{q.openTracks} open</>}
                {q.overdueTracks > 0 && (
                  <span className="badge failed"> {q.overdueTracks} overdue · +{q.maxDaysOverdue}d</span>
                )}
              </td>
              <td><span className={`badge ${a.status.toLowerCase()}`}>{a.status}</span></td>
            </tr>
          ))}
          {rows.length === 0 && (
            <tr><td colSpan="7" className="muted">
              {view === "mine" ? "Nothing waiting on you right now" : view === "overdue" ? "Nothing overdue" : "No files yet"}
            </td></tr>
          )}
        </tbody>
      </table>
    </section>
  );
}
