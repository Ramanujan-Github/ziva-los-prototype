import { useState } from "react";
import { inr, label } from "../api";

const BASIS = {
  BANK_PAYMENT: "from the bank payment",
  ESTIMATED: "estimated from the balance",
};

function Decide({ item, busy, onDecide, onCancel }) {
  const [explanation, setExplanation] = useState("");
  const send = (counted) => onDecide({ key: item.key, counted, explanation: explanation.trim() });
  return (
    <div className="decide">
      <input value={explanation} maxLength={300} autoFocus={Boolean(onCancel)}
             placeholder={item.seen === "BANK_ONLY" ? "What did the customer say this is?" : "Why?"}
             aria-label={`Explanation for ${item.name}`}
             onChange={(e) => setExplanation(e.target.value)} />
      <button type="button" className="small" disabled={busy || !explanation.trim()} onClick={() => send(true)}>It's a loan: count it</button>
      <button type="button" className="small ghost" disabled={busy || !explanation.trim()} onClick={() => send(false)}>Don't count it</button>
      {onCancel && <button type="button" className="link" onClick={onCancel}>Cancel</button>}
    </div>
  );
}

/** Declared, reported and paid obligations side by side. Payments nobody mentioned become questions. */
export default function ObligationsPanel({ view, busy, onDecide }) {
  const [editing, setEditing] = useState(null);
  const understated = view.declared != null && view.reportFetched && view.declared < view.counted;

  const totals = [
    ["Customer declared", view.declared == null ? "Not asked" : inr(view.declared), understated],
    ["Credit report", view.reportFetched ? inr(view.onReport) : "Not fetched", false],
    ["Bank statements", view.bankFetched ? inr(view.inBank) : "Not fetched", view.openQuestions > 0],
    ["Counted for FOIR", view.reportFetched ? inr(view.counted) : "-", false],
  ];

  return (
    <div className="card obligations">
      <h3>Obligations check <small>per month, from three sources</small></h3>
      <div className="totals">
        {totals.map(([text, value, flag]) => (
          <div key={text} className={flag ? "flag" : ""}><span>{text}</span><b>{value}</b></div>
        ))}
      </div>
      {understated && <p className="hint">The customer declared {inr(view.counted - view.declared)} a month less than the records support.</p>}
      {view.openQuestions > 0 && (
        <p className="hint">
          {view.openQuestions} regular payment(s) are not on the credit report. Ask the customer: it may be a loan, or something else such as rent.
        </p>
      )}
      {!view.bankFetched && <p className="muted small">Run the bank statements check to compare what actually leaves the account.</p>}

      {view.items.length === 0 ? <p className="muted">No loans or regular payments found.</p> : (
        <div className="scroll">
          <table>
            <thead><tr><th>Lender or payee</th><th>Pending</th><th>Per month</th><th>Overdue</th><th>Credit report</th><th>Bank</th><th>Counted</th></tr></thead>
            <tbody>
              {view.items.map((i) => {
                const open = i.counted === null;
                return [
                  <tr key={i.key} className={open ? "question" : ""}>
                    <td><b>{i.name}</b><br /><small className="muted">{label(i.type)}</small></td>
                    <td>{i.pending == null ? <span className="muted">Not known</span> : inr(i.pending)}</td>
                    <td>{inr(i.monthly)}{BASIS[i.basis] && i.seen !== "BANK_ONLY" && <><br /><small className="muted">{BASIS[i.basis]}</small></>}</td>
                    <td className={i.daysOverdue > 0 ? "bad" : ""}>{i.seen === "BANK_ONLY" ? "-" : i.daysOverdue > 0 ? `${i.daysOverdue} days` : "None"}</td>
                    <td>{i.seen === "BANK_ONLY" ? <span className="badge failed">Not on it</span> : <span className="badge cleared">Listed</span>}</td>
                    <td>{!view.bankFetched ? "-" : i.seen === "REPORT_ONLY" ? <span className="badge pending">Not seen</span> : <span className="badge cleared">Paid</span>}</td>
                    <td>
                      {open ? <span className="badge pending">To explain</span> : i.counted ? "Yes" : "No"}
                      {view.canDecide && !open && editing !== i.key && (
                        <> <button type="button" className="link small" onClick={() => setEditing(i.key)}>Change</button></>
                      )}
                    </td>
                  </tr>,
                  (i.explanation || (view.canDecide && (open || editing === i.key))) && (
                    <tr key={`${i.key}-note`} className={`note ${open ? "question" : ""}`}>
                      <td colSpan={7}>
                        {i.explanation && <small className="muted">“{i.explanation}” · {i.decidedBy}</small>}
                        {view.canDecide && (open || editing === i.key) && (
                          <Decide item={i} busy={busy} onCancel={open ? null : () => setEditing(null)}
                                  onDecide={(body) => { setEditing(null); onDecide(body); }} />
                        )}
                      </td>
                    </tr>
                  ),
                ];
              })}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
