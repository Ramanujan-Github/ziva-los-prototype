import { inr, pct } from "../api";

const years = (months) => (months % 12 === 0 ? `${months / 12} years` : `${months} months`);

const TEXT = {
  REDUCE_LOAN: (o) => [`Reduce the loan to ${inr(o.loanAmount)}`, "Same tenure. The customer pays the difference themselves."],
  EXTEND_TENURE: (o) => [`Extend the tenure to ${years(o.tenureMonths)}`, "Same loan. Lower EMI, but more interest in total. Check the customer's age at the end of the loan."],
  REDUCE_AND_EXTEND: (o) => [`Reduce the loan to ${inr(o.loanAmount)} and extend the tenure to ${years(o.tenureMonths)}`, "A longer tenure alone isn't enough. Check the customer's age at the end of the loan."],
  CLOSE_LOAN: (o) => [`Close the ${o.lender} account first`, `${inr(o.pending)} left to pay. Ask for the closure letter before sanction.`],
  ADD_INCOME: (o) => [`Count a co-applicant's income of ${inr(o.extraIncome)} a month or more`, "Same loan and tenure. Any EMIs they already pay would raise this amount."],
};

/** Changes that would each bring the file within the limits. The figures come from the credit calculation. */
export default function FixOptions({ options, outside, openQuestions, highRisk }) {
  if (!outside) return null;
  return (
    <div className="card fix">
      <h3>How to bring it within limits <small>{options.length > 1 ? "any one of these is enough" : ""}</small></h3>
      {highRisk && <p className="hint">These only fix the affordability. The high repayment risk still needs a senior review.</p>}
      {openQuestions && <p className="hint">Some payments are still unexplained. If one turns out to be a loan, these figures will change.</p>}
      {options.length === 0
        ? <p>No single change is enough. The existing EMIs already use up what this income allows, so some need to be closed first.</p>
        : (
          <div className="scroll">
            <table>
              <thead><tr><th>Option</th><th>New EMI</th><th>FOIR</th><th>LTV</th></tr></thead>
              <tbody>
                {options.map((o) => {
                  const [title, note] = TEXT[o.type](o);
                  return (
                    <tr key={o.type}>
                      <td><b>{title}</b><br /><small className="muted">{note}</small></td>
                      <td>{inr(o.emi)}</td>
                      <td>{pct(o.foir)}</td>
                      <td>{pct(o.ltv)}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
    </div>
  );
}
