import { useState } from "react";
import { Link, useNavigate } from "react-router";
import { useAuth } from "../auth/AuthContext";
import { api, errMsg, fieldErrors } from "../api";
import CkycFetch from "../components/CkycFetch";
import QuickStart from "../components/QuickStart";

const FIELDS = [
  ["applicantName", "Applicant name", "text"],
  ["income", "Monthly income (₹)", "number"],
  ["existingEmi", "Existing EMIs (₹ / month)", "number"],
  ["propertyValue", "Property / asset value (₹)", "number"],
  ["loanAmount", "Loan amount (₹)", "number"],
  ["tenureMonths", "Tenure (months)", "number"],
  ["cibilScore", "CIBIL score", "number"],
];

export default function NewApplication() {
  const { session, config } = useAuth();
  const navigate = useNavigate();
  const [form, setForm] = useState({ employmentType: "SALARIED" });
  const [err, setErr] = useState("");
  const [fieldErrs, setFieldErrs] = useState({});
  const [busy, setBusy] = useState(false);
  const [mode, setMode] = useState(null);      // null (not chosen), "CKYC" or "MANUAL"
  const [ckyc, setCkyc] = useState(null);
  const [fullForm, setFullForm] = useState(false);

  if (session.role !== "SALES")
    return <p className="error">Only SALES can create applications. <Link to="/">Back</Link></p>;

  if (!config) return <p>Loading…</p>;

  if (config.quickStart && !fullForm)
    return (
      <section>
        <div className="bar"><h2>New application</h2></div>
        <QuickStart onFullForm={() => setFullForm(true)} />
      </section>
    );

  const offersCkyc = Boolean(config.ckyc);
  const fetched = ckyc?.status === "FETCHED";
  const showForm = !offersCkyc || mode === "MANUAL" || fetched;

  // the last CKYC attempt is kept when switching to manual, so the audit trail says why
  const enterManually = () => setMode("MANUAL");
  const onCkyc = (next) => {
    setCkyc(next);
    if (next?.status === "FETCHED") setForm((f) => ({ ...f, applicantName: next.record.fullName }));
    else if (fetched) setForm((f) => ({ ...f, applicantName: "" }));
  };

  const set = (k, v) => setForm({ ...form, [k]: v });

  const submit = async (e) => {
    e.preventDefault();
    setBusy(true);
    setErr("");
    setFieldErrs({});
    const body = { employmentType: form.employmentType, ckycId: ckyc?.id ?? null };
    FIELDS.forEach(([k, , type]) => {
      body[k] = type === "number" ? (form[k] === "" || form[k] == null ? null : Number(form[k])) : form[k];
    });
    try {
      const created = await api.create(body);
      navigate(`/applications/${created.id}`);
    } catch (e) {
      setErr(errMsg(e));
      setFieldErrs(fieldErrors(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <section>
      <div className="bar"><h2>New application</h2></div>

      {offersCkyc && mode === null && (
        <div className="card">
          <h3>Does the customer have CKYC?</h3>
          <div className="choices">
            <button type="button" className="choice" onClick={() => setMode("CKYC")}>
              <b>Yes, or not sure</b>
              <span>Search by PAN or CKYC number and fetch their details with an OTP</span>
            </button>
            <button type="button" className="choice" onClick={enterManually}>
              <b>No, enter manually</b>
              <span>Type the customer's details</span>
            </button>
          </div>
        </div>
      )}

      {mode === "CKYC" && <CkycFetch ckyc={ckyc} onChange={onCkyc} onManual={enterManually} />}

      {offersCkyc && mode === "MANUAL" && (
        <p className="muted">
          Entering details manually. <button type="button" className="link"
            onClick={() => { setCkyc(null); setMode("CKYC"); }}>Fetch from CKYC instead</button>
        </p>
      )}

      {showForm && <form className="card form" onSubmit={submit} noValidate>
        {FIELDS.map(([k, text, type]) => (
          <label key={k}>{text}
            <input type={type} value={form[k] ?? ""} onChange={(e) => set(k, e.target.value)}
                   disabled={fetched && k === "applicantName"}
                   className={fieldErrs[k] ? "invalid" : ""} />
            {fetched && k === "applicantName" && <small className="muted">From CKYC, can't be edited</small>}
            {fieldErrs[k] && <small className="field-error">{fieldErrs[k]}</small>}
          </label>
        ))}
        <label>Employment type
          <select value={form.employmentType} onChange={(e) => set("employmentType", e.target.value)}>
            <option value="SALARIED">Salaried</option>
            <option value="SELF_EMP">Self-employed</option>
          </select>
        </label>
        {err && <p className="error">{err}</p>}
        <div className="actions">
          <button type="submit" disabled={busy}>{busy ? "Creating…" : "Create application"}</button>
          <Link className="button ghost" to="/">Cancel</Link>
        </div>
      </form>}
    </section>
  );
}