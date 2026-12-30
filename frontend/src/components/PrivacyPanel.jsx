import { useState } from "react";
import { fmtDateTime } from "../api";

const STATUS = { VALID: ["Valid", "cleared"], EXPIRED: ["Expired", "pending"], WITHDRAWN: ["Withdrawn", "failed"] };
const ITEM = { FILE: "Opened the application", CUSTOMER_360: "Opened Customer 360°", DOCUMENT: "Opened a document" };

/** What the customer agreed to, and who has looked at their data. */
export default function PrivacyPanel({ consents, views, busy, active, onWithdraw }) {
  const [confirming, setConfirming] = useState(null);
  return (
    <div className="card privacy">
      <h3>Customer consent</h3>
      {consents.length === 0 ? <p className="muted">No consent recorded on this file.</p> : (
        <div className="scroll">
          <table>
            <thead><tr><th>For</th><th>Given</th><th>Valid until</th><th>Recorded by</th><th>Status</th><th></th></tr></thead>
            <tbody>
              {consents.map((c) => (
                <tr key={c.id}>
                  <td><b>{c.title}</b>{c.person && <> · {c.person} (co-applicant)</>}<br /><small className="muted">“{c.wording}”</small></td>
                  <td>{fmtDateTime(c.givenAt)}</td>
                  <td>{fmtDateTime(c.validUntil)}</td>
                  <td>{c.recordedBy}</td>
                  <td>
                    <span className={`badge ${STATUS[c.status][1]}`}>{STATUS[c.status][0]}</span>
                    {c.withdrawnAt && <><br /><small className="muted">{fmtDateTime(c.withdrawnAt)} · {c.withdrawnBy}</small></>}
                  </td>
                  <td className="nowrap">
                    {active && c.status === "VALID" && (confirming === c.id ? (
                      <>
                        <button type="button" className="small" disabled={busy}
                                onClick={() => { setConfirming(null); onWithdraw(c.id); }}>Confirm</button>{" "}
                        <button type="button" className="link small" onClick={() => setConfirming(null)}>Cancel</button>
                      </>
                    ) : (
                      <button type="button" className="link small" onClick={() => setConfirming(c.id)}>Withdrawn by {c.person ? "co-applicant" : "customer"}</button>
                    ))}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      <p className="muted small">Withdrawing stops new fetches. Results already fetched stay on the file.</p>

      {views && (
        <details>
          <summary><b>Who has viewed this customer's data</b> <span className="muted small">{views.length} view(s)</span></summary>
          <ul className="history">
            {views.map((v) => (
              <li key={v.id}>
                <span className="muted">{fmtDateTime(v.viewedAt)}</span> <b>{v.viewedBy}</b> {ITEM[v.item]}
                {v.detail && <em> · {v.detail}</em>}
              </li>
            ))}
          </ul>
          <p className="muted small">One entry per person and item every 15 minutes. The latest 100 are shown.</p>
        </details>
      )}
    </div>
  );
}
