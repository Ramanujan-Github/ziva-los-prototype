import { useEffect, useState } from "react";
import { Link, useParams } from "react-router";
import { api, errMsg, inr, label, pct } from "../api";
import FixOptions from "../components/FixOptions";
import RiskCard from "../components/RiskCard";

const SUGGESTION = {
  INCOMPLETE: ["Not enough information yet", "review", "Run the PAN, credit bureau and bank statement checks first."],
  ASK_CUSTOMER: ["Ask the customer first", "review", "Something doesn't add up. Get an explanation before deciding."],
  REFER: ["Refer to a senior credit officer", "not", "The information is complete, but it is outside the usual limits."],
  PROCEED: ["Go ahead with the CAM", "likely", "The sources agree and the figures are within limits."],
};

// words that read better spelled out
const NAMES = { CKYC: "CKYC", DIGILOCKER: "DigiLocker", AADHAAR_QR: "Aadhaar QR", MANUAL: "Typed by hand" };

const show = ({ value, format }) => {
  if (value === null || value === undefined || value === "") return "Not available";
  if (format === "MONEY") return inr(value);
  if (format === "PERCENT") return pct(value);
  return typeof value === "string" && /^[A-Z_]+$/.test(value) ? label(value) : String(value);
};

/** Everything known about the customer on one page, for credit. */
export default function Customer360() {
  const { id } = useParams();
  const [view, setView] = useState(null);
  const [err, setErr] = useState("");

  useEffect(() => {
    let live = true;
    api.customer360(id).then((v) => live && setView(v)).catch((e) => live && setErr(errMsg(e)));
    return () => { live = false; };
  }, [id]);

  const back = <Link to={`/applications/${id}`} className="button ghost">← Application #{id}</Link>;
  if (err) return <section><div className="bar">{back}</div><p className="error" role="alert">{err}</p></section>;
  if (!view) return <p>Loading…</p>;

  const [title, tone, meaning] = SUGGESTION[view.suggestion];
  const name = view.sections[0].facts.find((f) => f.label === "Name")?.value;

  return (
    <section className="c360">
      <div className="bar">{back}<h2>{name}</h2></div>

      <div className={`eligibility ${tone}`} role="status">
        <b>Suggested next step: {title}</b>
        <p>{meaning}{view.suggestion === "PROCEED" && view.risk?.category === "MEDIUM" && " Medium risk: cover the reasons below in the CAM."}</p>
        {view.toResolve.length > 0 && <><span>To ask or check</span><ul>{view.toResolve.map((r) => <li key={r}>{r}</li>)}</ul></>}
        {view.toRefer.length > 0 && <><span>Outside the usual limits</span><ul>{view.toRefer.map((r) => <li key={r}>{r}</li>)}</ul></>}
        <small>A suggestion from the figures below. The credit officer decides.</small>
      </div>

      <FixOptions options={view.fixes} outside={view.outsideLimits} highRisk={view.risk?.category === "HIGH"}
                  openQuestions={view.sections.some((s) => s.facts.some((f) => f.label === "Payments to explain" && f.value > 0))} />

      {view.risk && <RiskCard risk={view.risk} />}

      {view.coApplicants.map((p, i) => {
        const title = `Co-applicant: ${p.name}`;
        const who = p.relationship ? label(p.relationship) : null;
        if (!p.checked)
          return (
            <div key={i} className="card risk">
              <h3>{title} <small>{who}</small></h3>
              <p className="hint">Not checked yet. Run the co-applicant check on the application page.</p>
            </div>
          );
        const figures = (
          <>
            <p>{who && <>{who} · </>}Average monthly credits {inr(p.income)} · Existing EMIs {inr(p.emis)}</p>
            {p.unexplained.length > 0 && <p className="hint">Not on their credit report: {p.unexplained.join(", ")}</p>}
          </>
        );
        return p.risk ? <RiskCard key={i} risk={p.risk} title={title}>{figures}</RiskCard>
          : <div key={i} className="card risk"><h3>{title}</h3>{figures}</div>;
      })}

      <div className="tiles">
        {view.sections.map((s) => (
          <div key={s.title} className="card">
            <h3>{s.title}</h3>
            <dl>
              {s.facts.map((f) => (
                <div key={f.label} className={`fact ${f.flagged ? "flag" : ""}`}>
                  <dt>{f.label}</dt>
                  <dd>
                    {f.flagged && <span className="mark" aria-label="Needs attention">!</span>}
                    {show(f)}
                    {f.source && f.value != null && <small className="muted">{NAMES[f.source] ?? f.source}</small>}
                  </dd>
                </div>
              ))}
            </dl>
          </div>
        ))}
      </div>
    </section>
  );
}
