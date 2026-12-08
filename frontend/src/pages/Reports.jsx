import { useEffect, useState } from "react";
import { Link } from "react-router";
import { api, errMsg, fmtDateTime, label } from "../api";

/** R7: where files are sent back from, and why. */
export default function Reports() {
  const [r, setR] = useState(null);
  const [err, setErr] = useState("");

  useEffect(() => {
    api.sendBackReport().then(setR).catch((e) => setErr(errMsg(e)));
  }, []);

  if (err) return <p className="error">{err}</p>;
  if (!r) return <p>Loading…</p>;

  const categories = Object.keys(r.byCategory);
  const stages = Object.keys(r.matrix);
  const name = (code) => r.labels[code] ?? label(code);

  return (
    <section>
      <div className="bar">
        <Link to="/" className="button ghost">← Queue</Link>
        <h2>Send-back report</h2>
      </div>

      <div className="grid">
        <div className="card stat"><small>Send-backs</small><b>{r.total}</b></div>
        <div className="card stat">
          <small>Top reason</small>
          <b>{categories.length ? name(categories.reduce((a, b) => (r.byCategory[a] >= r.byCategory[b] ? a : b))) : "-"}</b>
        </div>
        <div className="card stat">
          <small>Sorted from old remarks</small>
          <b>{r.inferred}</b>
        </div>
      </div>

      {r.total === 0 ? (
        <div className="card"><p className="muted">No send-backs yet.</p></div>
      ) : (
        <>
          <div className="card">
            <h3>By stage and reason <small>which stage sent the file back, and why</small></h3>
            <table>
              <thead>
                <tr>
                  <th>Sent back from</th>
                  {categories.map((c) => <th key={c}>{name(c)}</th>)}
                  <th>Total</th>
                </tr>
              </thead>
              <tbody>
                {stages.map((s) => (
                  <tr key={s}>
                    <td><b>{label(s)}</b></td>
                    {categories.map((c) => (
                      <td key={c} className={r.matrix[s][c] ? "" : "muted"}>{r.matrix[s][c] ?? "·"}</td>
                    ))}
                    <td><b>{r.byStage[s]}</b></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          <div className="card">
            <h3>Latest send-backs</h3>
            <table>
              <thead>
                <tr><th>File</th><th>From → to</th><th>Reason</th><th>By</th></tr>
              </thead>
              <tbody>
                {r.recent.map((i, n) => (
                  <tr key={n}>
                    <td><Link to={`/applications/${i.applicationId}`}>#{i.applicationId}</Link></td>
                    <td>{label(i.fromStage)} → {label(i.toStage)}</td>
                    <td>
                      <span className="badge">{name(i.category)}</span>
                      {i.inferred && <small className="muted"> sorted from the remark</small>}
                      <div className="muted">{i.reason}</div>
                    </td>
                    <td className="muted">{i.actedBy}<br />{fmtDateTime(i.actedAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
    </section>
  );
}
