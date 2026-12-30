import { useState } from "react";
import { fmtDateTime, label } from "../api";

const BADGE = { SUCCESS: "cleared", FAILED: "failed" };

/** Outside checks on the file (PAN, bureau, penny drop, bank statements) and their latest results. */
export default function IntegrationsPanel({ items, busy, onRun }) {
  const [agreed, setAgreed] = useState({});
  if (!items || items.length === 0) return null;

  return (
    <div className="card">
      <h3>Integrations <small>mock providers · a real vendor is a config change</small></h3>
      <table>
        <thead>
          <tr>
            <th>Check</th>
            <th>Result</th>
            <th>Last run</th>
            <th></th>
          </tr>
        </thead>
        <tbody>
          {items.map((i) => (
            <tr key={i.kind}>
              <td>
                <b>{i.title}</b>
                <div className="muted small">
                  {i.role} · from {label(i.fromStage)}
                  {i.requiredBy && <> · required before leaving {label(i.requiredBy)}</>}
                </div>
                {i.requiredNow && i.lastStatus !== "SUCCESS" && (
                  <div className="your-turn small">Needed to move on</div>
                )}
              </td>
              <td>
                {i.lastStatus ? (
                  <>
                    <span className={`badge ${BADGE[i.lastStatus] ?? ""}`}>{i.lastStatus}</span>
                    <div>{i.lastSummary}</div>
                    {i.lastResponse && Object.keys(i.lastResponse).length > 0 && (
                      <details className="raw">
                        <summary className="muted small">Response</summary>
                        <pre>{JSON.stringify(i.lastResponse, null, 2)}</pre>
                      </details>
                    )}
                  </>
                ) : (
                  <span className="muted">Not run yet</span>
                )}
              </td>
              <td className="muted small">
                {i.lastCalledAt
                  ? <>{i.lastCalledBy} · {fmtDateTime(i.lastCalledAt)} · {i.lastDurationMs} ms
                      {i.calls > 1 && <> · {i.calls} runs</>}</>
                  : "-"}
              </td>
              <td className="nowrap">
                {i.canRun && i.askConsent && (
                  <label className="check small agree">
                    <input type="checkbox" checked={Boolean(agreed[i.kind])}
                           onChange={(e) => setAgreed({ ...agreed, [i.kind]: e.target.checked })} />
                    The customer agrees
                  </label>
                )}
                {i.canRun && (
                  <button className="small" disabled={busy || (i.askConsent && !agreed[i.kind])}
                          onClick={() => { onRun(i.kind, Boolean(agreed[i.kind])); setAgreed({ ...agreed, [i.kind]: false }); }}>
                    {i.lastStatus ? "Run again" : "Run"}
                  </button>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
