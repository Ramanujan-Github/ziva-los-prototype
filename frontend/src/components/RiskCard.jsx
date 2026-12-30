import { label } from "../api";

const CATEGORY = {
  HIGH: ["High risk", "failed"],
  MEDIUM: ["Medium risk", "pending"],
  LOW: ["Low risk", "cleared"],
  NO_HISTORY: ["No credit history", ""],
  INCOMPLETE: ["Risk not known yet", ""],
};
const NPA = ["SUBSTANDARD", "DOUBTFUL", "LOSS"];

export const RiskBadge = ({ category, coApplicant }) => (
  <span className={`badge ${CATEGORY[category][1]}`}>{CATEGORY[category][0]}{coApplicant && " (co-applicant)"}</span>
);

const tone = (days) => (days >= 90 ? "late90" : days >= 30 ? "late30" : days > 0 ? "late1" : "");

/** 24 small squares, oldest on the left. */
function History({ months }) {
  if (months.length === 0) return <span className="muted">Not available</span>;
  const worst = Math.max(...months);
  return (
    <>
      <span className="months" role="img" aria-label={worst ? `Up to ${worst} days late in ${months.length} months` : `On time for ${months.length} months`}>
        {[...months].reverse().map((d, i) => (
          <i key={i} className={tone(d)} title={`${months.length - 1 - i} month(s) ago: ${d ? `${d} days late` : "on time"}`} />
        ))}
      </span>
      <small className="muted">{worst ? `Worst: ${worst} days late` : "Always on time"}</small>
    </>
  );
}

const problems = (a) => [
  a.legalCase && "Legal case", a.wilfulDefault && "Wilful default", a.seized && "Security seized",
].filter(Boolean).join(", ");

/** The customer's risk category, why, and the repayment record behind it. */
export default function RiskCard({ risk, title = "Repayment risk", children }) {
  return (
    <div className="card risk">
      <h3>{title} <RiskBadge category={risk.category} />
        <small>{risk.existingCustomer == null ? "" : risk.existingCustomer ? "Existing customer" : "New customer"}</small>
      </h3>
      {children}
      {risk.reasons.length > 0 && (
        <ul>{risk.reasons.map((r) => <li key={r.text} className={r.level === "HIGH" ? "bad" : ""}>{r.text}</li>)}</ul>
      )}
      {risk.category === "LOW" && <p>No late payments, NPA, write-off or legal case found.</p>}
      {risk.category === "NO_HISTORY" && <p>This customer has no loans or cards on record. That isn't high risk, but there is no repayment record to rely on.</p>}
      {risk.toCheck.map((t) => <p key={t} className="hint">{t}</p>)}

      {risk.accounts.length > 0 && (
        <div className="scroll">
          <table>
            <thead><tr><th>Lender</th><th>Account</th><th>NPA</th><th>Overdue now</th><th>Last 24 months</th><th>Other</th></tr></thead>
            <tbody>
              {risk.accounts.map((a, i) => (
                <tr key={i}>
                  <td><b>{a.lender}</b><br /><small className="muted">{a.own ? "Our own records" : "Credit report"}</small></td>
                  <td>{label(a.type)}<br /><small className="muted">{label(a.status)}</small></td>
                  <td>{NPA.includes(a.classification) ? <span className="badge failed">{label(a.classification)}</span> : "No"}</td>
                  <td className={a.daysOverdue > 0 ? "bad" : ""}>{a.daysOverdue > 0 ? `${a.daysOverdue} days` : "None"}</td>
                  <td><History months={a.history} /></td>
                  <td className={problems(a) ? "bad" : ""}>{problems(a) || "-"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      <p className="muted small">Seizures by other lenders don't reliably appear on a credit report. Ask the customer, and check during legal verification.</p>
    </div>
  );
}
