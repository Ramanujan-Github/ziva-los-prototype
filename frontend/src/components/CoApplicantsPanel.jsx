import { useState } from "react";
import { fmtDateTime, label } from "../api";

const STATUS = { NOT_CHECKED: ["Not checked", "pending"], CHECKED: ["Checked", "cleared"], FAILED: ["Did not pass", "failed"] };

/** Co-applicants go through the same checks as the applicant, on their own consent. */
export default function CoApplicantsPanel({ people, busy, onCheck }) {
  const [agreed, setAgreed] = useState({});
  if (people.length === 0) return null;
  return (
    <div className="card co-applicants">
      <h3>Co-applicants <small>PAN, credit report, bank statements and own loan records</small></h3>
      <table>
        <thead><tr><th>Name</th><th>PAN</th><th>Status</th><th></th></tr></thead>
        <tbody>
          {people.map((p) => (
            <tr key={p.pan}>
              <td><b>{p.name}</b>{p.relationship && <><br /><small className="muted">{label(p.relationship)}</small></>}</td>
              <td>{p.pan}</td>
              <td>
                <span className={`badge ${STATUS[p.status][1]}`}>{STATUS[p.status][0]}</span>
                {p.note && <div>{p.note}</div>}
                {p.checkedAt && <div className="muted small">{p.checkedBy} · {fmtDateTime(p.checkedAt)}</div>}
              </td>
              <td className="nowrap">
                {p.canRun && p.askConsent && (
                  <label className="check small agree">
                    <input type="checkbox" checked={Boolean(agreed[p.pan])}
                           onChange={(e) => setAgreed({ ...agreed, [p.pan]: e.target.checked })} />
                    {p.name} agrees
                  </label>
                )}
                {p.canRun && (
                  <button type="button" className="small" disabled={busy || (p.askConsent && !agreed[p.pan])}
                          onClick={() => { onCheck(p.pan, Boolean(agreed[p.pan])); setAgreed({ ...agreed, [p.pan]: false }); }}>
                    {p.status === "NOT_CHECKED" ? "Run checks" : "Run again"}
                  </button>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      <p className="muted small">Every co-applicant must be checked before the CAM is submitted. The findings are on the Customer 360° page, for credit.</p>
    </div>
  );
}
