import { useEffect, useState } from "react";
import { useNavigate } from "react-router";
import { api, errMsg, fieldErrors, inr, label } from "../api";

const STEP_BADGE = { DONE: "cleared", FAILED: "pending", CURRENT: "" };
const DEMO_QR = [["Good card", "DEMO-AADHAAR-QR"], ["Damaged", "DEMO-AADHAAR-QR-DAMAGED"], ["Altered", "DEMO-AADHAAR-QR-ALTERED"]];

const IDENTITY_FIELDS = [
  ["fullName", "Full name"],
  ["dateOfBirth", "Date of birth"],
  ["gender", "Gender"],
  ["fatherName", "Father's name"],
  ["motherName", "Mother's name"],
  ["email", "Email"],
  ["aadhaarLast4", "Aadhaar (last 4)"],
  ["currentAddress", "Address"],
];

function Input({ text, error, ...props }) {
  return (
    <label>{text}
      <input {...props} className={error ? "invalid" : ""} />
      {error && <small className="field-error">{error}</small>}
    </label>
  );
}

function Consent({ checked, onChange, children }) {
  return (
    <label className="check">
      <input type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)} />
      <span>{children}</span>
    </label>
  );
}

/** Runs a call, passes the result on, and keeps its errors. */
function useCall(onDone) {
  const [state, setState] = useState({ busy: false, err: "", errs: {} });
  const run = async (call) => {
    setState({ busy: true, err: "", errs: {} });
    try {
      const result = await call();
      setState({ busy: false, err: "", errs: {} });
      onDone(result);
    } catch (e) {
      const errs = fieldErrors(e);
      setState({ busy: false, errs, err: Object.keys(errs).length ? "" : errMsg(e) });
    }
  };
  return { ...state, run };
}

const Err = ({ text }) => (text ? <p className="error" role="alert">{text}</p> : null);

// ================= 1. the minimum =================

function Basics({ onDone }) {
  const [f, setF] = useState({ pan: "", mobile: "", loanAmount: "" });
  const [consent, setConsent] = useState(false);
  const { busy, err, errs, run } = useCall(onDone);
  const set = (k, v) => setF({ ...f, [k]: v });

  return (
    <form className="card form" noValidate onSubmit={(e) => {
      e.preventDefault();
      run(() => api.intakeStart({ pan: f.pan.trim(), mobile: f.mobile.trim(), loanAmount: Number(f.loanAmount) || null, consent }));
    }}>
      <h3 className="wide">Start with three details</h3>
      <Input text="PAN" value={f.pan} maxLength={10} placeholder="ABCPK1234F" error={errs.pan}
             onChange={(e) => set("pan", e.target.value.toUpperCase())} />
      <Input text="Mobile" type="tel" value={f.mobile} maxLength={10} placeholder="9876543210" error={errs.mobile}
             onChange={(e) => set("mobile", e.target.value)} />
      <Input text="Loan amount (₹)" type="number" value={f.loanAmount} placeholder="2000000" error={errs.loanAmount}
             onChange={(e) => set("loanAmount", e.target.value)} />
      <div className="wide">
        <Consent checked={consent} onChange={setConsent}>The customer agrees to a PAN check and a CKYC search</Consent>
      </div>
      <Err text={err} />
      <div className="actions">
        <button type="submit" disabled={busy || !consent || !f.pan || !f.mobile || !f.loanAmount}>
          {busy ? "Checking…" : "Continue"}
        </button>
      </div>
    </form>
  );
}

// ================= 2. identity: one source at a time =================

function OtpStep({ sent, canResend, ask, sendOtp, fetch, call }) {
  const [consent, setConsent] = useState(false);
  const [otp, setOtp] = useState("");
  const { busy, errs, run } = call;

  if (!sent)
    return (
      <>
        <Consent checked={consent} onChange={setConsent}>{ask}</Consent>
        <div className="actions">
          <button type="button" disabled={!consent || busy} onClick={() => run(sendOtp)}>{busy ? "Sending…" : "Send OTP"}</button>
        </div>
      </>
    );
  return (
    <form noValidate onSubmit={(e) => { e.preventDefault(); run(() => fetch(otp)); setOtp(""); }}>
      <label className="field otp">
        <span>OTP from the customer</span>
        <input inputMode="numeric" autoComplete="one-time-code" maxLength={6} value={otp} autoFocus
               onChange={(e) => setOtp(e.target.value.replace(/\D/g, ""))} />
        {errs.otp && <small className="field-error">{errs.otp}</small>}
      </label>
      <div className="actions">
        <button type="submit" disabled={busy || otp.length !== 6}>{busy ? "Fetching…" : "Fetch details"}</button>
        {canResend && <button type="button" className="ghost" disabled={busy} onClick={() => run(sendOtp)}>Send OTP again</button>}
      </div>
    </form>
  );
}

function QrStep({ intake, call }) {
  const [qrText, setQrText] = useState("");
  const [faceMatched, setFaceMatched] = useState(false);
  const { busy, errs, run } = call;
  return (
    <form noValidate onSubmit={(e) => { e.preventDefault(); run(() => api.intakeQr(intake.id, { qrText, faceMatched })); }}>
      <label className="field">
        <span>Scan the QR on the Aadhaar card with a QR scanner</span>
        <input value={qrText} autoFocus placeholder="The scanner fills this in" onChange={(e) => setQrText(e.target.value)} />
        {errs.qrText && <small className="field-error">{errs.qrText}</small>}
      </label>
      <div className="chips">
        <span className="muted small">Demo cards:</span>
        {DEMO_QR.map(([text, v]) => (
          <button type="button" key={v} className="chip" onClick={() => setQrText(v)}>{text}</button>
        ))}
      </div>
      <Consent checked={faceMatched} onChange={setFaceMatched}>
        The customer agreed to the scan, and matches the photo on the card
      </Consent>
      <div className="actions">
        <button type="submit" disabled={busy || !qrText || !faceMatched}>{busy ? "Checking…" : "Check card"}</button>
      </div>
    </form>
  );
}

function ManualStep({ intake, call }) {
  const [f, setF] = useState({ fullName: "", dateOfBirth: "", gender: "", currentAddress: "" });
  const [originalsSeen, setSeen] = useState(false);
  const { busy, errs, run } = call;
  const set = (k, v) => setF({ ...f, [k]: v });
  return (
    <form className="form" noValidate onSubmit={(e) => {
      e.preventDefault();
      run(() => api.intakeManual(intake.id, { ...f, dateOfBirth: f.dateOfBirth || null, gender: f.gender || null, originalsSeen }));
    }}>
      <Input text="Full name, as on the document" value={f.fullName} error={errs.fullName} onChange={(e) => set("fullName", e.target.value)} />
      <Input text="Date of birth" type="date" value={f.dateOfBirth} error={errs.dateOfBirth} onChange={(e) => set("dateOfBirth", e.target.value)} />
      <label>Gender
        <select value={f.gender} className={errs.gender ? "invalid" : ""} onChange={(e) => set("gender", e.target.value)}>
          <option value="">Select…</option>
          {["MALE", "FEMALE", "OTHER"].map((g) => <option key={g} value={g}>{label(g)}</option>)}
        </select>
        {errs.gender && <small className="field-error">{errs.gender}</small>}
      </label>
      <Input text="Current address" value={f.currentAddress} error={errs.currentAddress} onChange={(e) => set("currentAddress", e.target.value)} />
      <div className="wide">
        <Consent checked={originalsSeen} onChange={setSeen}>I have checked the customer's original documents</Consent>
      </div>
      <div className="actions"><button type="submit" disabled={busy || !originalsSeen}>{busy ? "Saving…" : "Use these details"}</button></div>
    </form>
  );
}

const STEP_TEXT = {
  CKYC: { title: "Fetch from CKYC", skip: "Customer can't give this OTP" },
  DIGILOCKER: { title: "Fetch from DigiLocker", skip: "Customer doesn't use DigiLocker" },
  AADHAAR_QR: { title: "Scan the Aadhaar card", skip: "No Aadhaar, or it won't scan" },
  MANUAL: { title: "Enter identity details" },
};

function Identity({ intake, onDone }) {
  const step = intake.currentStep;
  const call = useCall(onDone);
  const { ckyc } = intake;

  return (
    <div className="card ckyc" key={step}>
      <ol className="sources">
        {intake.steps.map((s) => (
          <li key={s.source} className={s.state.toLowerCase()}>
            {s.title} {s.note && <span className={`badge ${STEP_BADGE[s.state]}`}>{s.note}</span>}
          </li>
        ))}
        <li className="waiting" title="Planned: read details from photos of documents">Document scan <span className="muted small">planned</span></li>
      </ol>
      <h3>{STEP_TEXT[step].title} {step === "CKYC" && <small>{ckyc.maskedName} · {ckyc.maskedNumber}</small>}</h3>
      {intake.message && <p role="status">{intake.message}</p>}

      {step === "CKYC" && (
        <OtpStep call={call} sent={ckyc.status === "OTP_SENT"} canResend={ckyc.canResend}
                 ask="The customer agrees to their CKYC details being fetched for this loan"
                 sendOtp={() => api.intakeCkycOtp(intake.id)} fetch={(otp) => api.intakeCkycFetch(intake.id, otp)} />
      )}
      {step === "DIGILOCKER" && (
        <OtpStep call={call} sent={intake.digilockerOtpSent}
                 ask="The customer agrees to share their Aadhaar details from DigiLocker"
                 sendOtp={() => api.intakeDigilockerOtp(intake.id)} fetch={(otp) => api.intakeDigilockerFetch(intake.id, otp)} />
      )}
      {step === "AADHAAR_QR" && <QrStep intake={intake} call={call} />}
      {step === "MANUAL" && <ManualStep intake={intake} call={call} />}

      <Err text={call.err} />
      {STEP_TEXT[step].skip && (
        <p className="skip">
          <button type="button" className="link" disabled={call.busy}
                  onClick={() => call.run(() => api.intakeSkip(intake.id, step))}>{STEP_TEXT[step].skip}</button>
        </p>
      )}
    </div>
  );
}

// ================= 3. credit report and bank statements =================

function FetchCard({ title, ask, button, result, onRun }) {
  const [consent, setConsent] = useState(false);
  const { busy, err, run } = useCall(() => {});
  return (
    <div className="card">
      <h3>{title}</h3>
      {result ? <p className="ok">{result.summary}</p> : (
        <>
          <Consent checked={consent} onChange={setConsent}>{ask}</Consent>
          <Err text={err} />
          <div className="actions"><button type="button" disabled={!consent || busy} onClick={() => run(onRun)}>{busy ? "Fetching…" : button}</button></div>
        </>
      )}
    </div>
  );
}

function Finances({ intake, declaredEmi, onDeclared, onDone, onNext }) {
  const asked = declaredEmi !== "";
  const [answer, setAnswer] = useState("");
  if (!asked)
    return (
      <form className="card form" noValidate onSubmit={(e) => { e.preventDefault(); onDeclared(answer); }}>
        <h3 className="wide">Ask the customer first</h3>
        <Input text="Total EMIs they pay now (₹ / month, 0 if none)" type="number" min="0" value={answer} autoFocus
               onChange={(e) => setAnswer(e.target.value)} />
        <p className="wide muted small">Include every loan, card, and any loan from family. This is compared with the credit report and bank statements.</p>
        <div className="actions"><button type="submit" disabled={answer === "" || Number(answer) < 0}>Continue</button></div>
      </form>
    );

  const both = (!intake.creditReportOffered || intake.creditReport) && (!intake.bankStatementsOffered || intake.bankStatements);
  return (
    <>
      <div className="grid two ckyc">
        {intake.creditReportOffered && (
          <FetchCard title="Credit report" button="Get credit report" result={intake.creditReport}
                     ask="The customer agrees to a credit bureau check"
                     onRun={async () => onDone(await api.intakeCredit(intake.id))} />
        )}
        {intake.bankStatementsOffered && (
          <FetchCard title="Bank statements" button="Get statements" result={intake.bankStatements}
                     ask="The customer approved the request in their Account Aggregator app"
                     onRun={async () => onDone(await api.intakeBank(intake.id))} />
        )}
      </div>
      <div className="actions">
        <button type="button" className={both ? "" : "ghost"} onClick={onNext}>{both ? "Review" : "Continue, and type what's missing"}</button>
      </div>
    </>
  );
}

// ================= 4. review =================

const RESULT = {
  LIKELY: ["Likely eligible", "likely"],
  NEEDS_REVIEW: ["Needs review", "review"],
  NOT_ELIGIBLE: ["Not eligible on these figures", "not"],
};

/** Rechecks a moment after the figures stop changing. */
function Eligibility({ intakeId, figures }) {
  const [view, setView] = useState(null);
  const ready = Object.values(figures).every((v) => v !== null);
  const key = JSON.stringify(figures);

  useEffect(() => {
    if (!ready) return undefined;
    let live = true;
    const timer = setTimeout(async () => {
      const result = await api.intakeEligibility(intakeId, JSON.parse(key)).catch(() => null);
      if (live) setView({ key, result });
    }, 400);
    return () => { live = false; clearTimeout(timer); };
  }, [intakeId, key, ready]);

  const result = ready && view?.key === key ? view.result : null;
  if (ready && view?.key === key && !result) return <p className="wide muted small eligibility">Eligibility could not be checked with these figures.</p>;
  if (!result)
    return <p className="wide muted small eligibility">{ready ? "Checking eligibility…" : "Fill in the figures to see an early eligibility result."}</p>;
  const [text, tone] = RESULT[result.result];
  return (
    <div className={`wide eligibility ${tone}`} role="status">
      <b>{text}</b>
      {result.reasons.length > 0 && <ul>{result.reasons.map((r) => <li key={r}>{r}</li>)}</ul>}
      <small>An early indication from the figures above. Credit makes the decision.</small>
    </div>
  );
}

const Source = ({ text }) => <span className="badge">{text}</span>;

function Review({ intake, declaredEmi, onCreated }) {
  const credit = intake.creditReport?.response;
  const bank = intake.bankStatements?.response;
  const [f, setF] = useState({
    employmentType: "SALARIED",
    income: bank?.avgMonthlyCredit ?? "",
    existingEmi: Math.max(credit?.totalEmi ?? 0, Number(declaredEmi)),
    cibilScore: credit?.score ?? "",
    propertyValue: "",
    loanAmount: intake.loanAmount,
    tenureMonths: "",
    newAddress: "",
  });
  const manual = intake.identitySource === "MANUAL";
  const [addressIsCurrent, setCurrent] = useState(manual ? true : null);
  const { busy, err, errs, run } = useCall(onCreated);
  const set = (k, v) => setF({ ...f, [k]: v });
  const num = (v) => (v === "" || v == null ? null : Number(v));
  const identity = IDENTITY_FIELDS.filter(([k]) => intake.identity[k]);
  const sourceTitle = intake.steps.find((s) => s.source === intake.identitySource)?.title;
  const fetched = (manual ? 0 : identity.length) + (credit ? 2 : 0) + (bank ? 1 : 0);

  const field = (k, text, from) => (
    <Input key={k} type="number" value={f[k]} error={errs[k]} readOnly={k === "cibilScore" && Boolean(credit)}
           onChange={(e) => set(k, e.target.value)} text={<span>{text} {from && <Source text={from} />}</span>} />
  );

  const submit = (e) => {
    e.preventDefault();
    run(() => api.intakeCreate(intake.id, {
      employmentType: f.employmentType, income: num(f.income), existingEmi: num(f.existingEmi),
      declaredEmi: num(declaredEmi),
      cibilScore: num(f.cibilScore), propertyValue: num(f.propertyValue), loanAmount: num(f.loanAmount),
      tenureMonths: num(f.tenureMonths), addressIsCurrent, newAddress: addressIsCurrent ? null : f.newAddress,
    }));
  };

  return (
    <>
      <div className="card ckyc">
        <h3>Customer <small>{fetched > 0 && `${fetched} details fetched automatically`}</small></h3>
        <dl>
          <div className="pair"><dt>PAN</dt><dd>{intake.pan} <Source text={intake.panCheck.passed ? "Verified" : "Check"} /></dd></div>
          {identity.map(([k, text]) => (
            <div key={k} className="pair">
              <dt>{text}</dt>
              <dd>{k === "gender" ? label(intake.identity[k]) : intake.identity[k]} <Source text={sourceTitle} /></dd>
            </div>
          ))}
          <div className="pair"><dt>Mobile</dt><dd>{intake.mobile}</dd></div>
        </dl>
        {!intake.panCheck.passed && (
          <p className="hint">{intake.panCheck.summary}. The lead can be created, but it can't leave the Lead stage until this is resolved.</p>
        )}
        {manual && <p className="hint">Typed by hand. Credit will see that these details need a closer check.</p>}
      </div>
      <form className="card form" onSubmit={submit} noValidate>
        <h3 className="wide">Loan and income</h3>
        {!manual && (
          <fieldset className="wide address">
            <legend>Does the customer still live at the address above?</legend>
            <label className="check"><input type="radio" name="addr" checked={addressIsCurrent === true} onChange={() => setCurrent(true)} /> Yes</label>
            <label className="check"><input type="radio" name="addr" checked={addressIsCurrent === false} onChange={() => setCurrent(false)} /> No, they moved</label>
            {errs.addressIsCurrent && <small className="field-error">Choose one</small>}
          </fieldset>
        )}
        {addressIsCurrent === false && (
          <div className="wide form-inner">
            <Input text="Current address (proof will be needed)" value={f.newAddress} error={errs.newAddress} onChange={(e) => set("newAddress", e.target.value)} />
          </div>
        )}
        {field("income", "Monthly income (₹)", bank && num(f.income) === Number(bank.avgMonthlyCredit) && "Bank statements")}
        {field("existingEmi", "Existing EMIs (₹ / month)", credit && num(f.existingEmi) === Number(credit.totalEmi) && "Credit report")}
        {field("cibilScore", "CIBIL score", credit && "Credit report")}
        <label>Employment type
          <select value={f.employmentType} onChange={(e) => set("employmentType", e.target.value)}>
            <option value="SALARIED">Salaried</option>
            <option value="SELF_EMP">Self-employed</option>
          </select>
        </label>
        {field("propertyValue", "Property / asset value (₹)")}
        {field("loanAmount", `Loan amount (₹)`)}
        {field("tenureMonths", "Tenure (months)")}
        <Eligibility intakeId={intake.id} figures={{
          employmentType: f.employmentType, income: num(f.income), existingEmi: num(f.existingEmi),
          propertyValue: num(f.propertyValue), loanAmount: num(f.loanAmount),
          tenureMonths: num(f.tenureMonths), cibilScore: num(f.cibilScore),
        }} />
        <Err text={err} />
        <div className="actions"><button type="submit" disabled={busy || addressIsCurrent === null}>{busy ? "Creating…" : "Create application"}</button></div>
      </form>
    </>
  );
}

// ================= the flow =================

const PHASES = ["Basics", "Identity", "Income and credit", "Review"];

/** A lead from PAN, mobile and loan amount. Everything else is fetched, or asked for only if it can't be. */
export default function QuickStart({ onFullForm }) {
  const navigate = useNavigate();
  const [intake, setIntake] = useState(null);
  const [reviewing, setReviewing] = useState(false);
  const [declaredEmi, setDeclaredEmi] = useState("");

  const phase = !intake ? 0 : !intake.identitySource ? 1 : !reviewing ? 2 : 3;
  const restart = () => { setIntake(null); setReviewing(false); setDeclaredEmi(""); };

  return (
    <>
      <ol className="stages steps">
        {PHASES.map((p, i) => (
          <li key={p} className={`stage ${i < phase ? "done" : i === phase ? "current" : ""}`} aria-current={i === phase ? "step" : undefined}>{p}</li>
        ))}
      </ol>
      {intake && (
        <p className="muted">
          {intake.pan} · {intake.mobile} · {inr(intake.loanAmount)} <button type="button" className="link" onClick={restart}>Start again</button>
        </p>
      )}
      {intake?.panCheck.response?.aadhaarLinked === false && (
        <p className="hint ckyc">This PAN is not linked to Aadhaar, so it may be inoperative. Ask the customer to link it.</p>
      )}
      {intake?.existingApplications.length > 0 && (
        <p className="hint ckyc">This PAN is already on file {intake.existingApplications.map((id) => `#${id}`).join(", ")}. Check before creating another lead.</p>
      )}

      {phase === 0 && (
        <>
          <Basics onDone={setIntake} />
          <p className="muted">Can't use these? <button type="button" className="link" onClick={onFullForm}>Use the full form</button></p>
        </>
      )}
      {phase === 1 && <Identity key={intake.currentStep} intake={intake} onDone={setIntake} />}
      {phase === 2 && <Finances intake={intake} declaredEmi={declaredEmi} onDeclared={setDeclaredEmi} onNext={() => setReviewing(true)}
                                onDone={setIntake} />}
      {phase === 3 && <Review intake={intake} declaredEmi={declaredEmi} onCreated={(app) => navigate(`/applications/${app.id}`)} />}
    </>
  );
}
