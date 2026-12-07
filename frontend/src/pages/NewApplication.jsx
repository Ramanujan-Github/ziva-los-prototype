import { useState } from "react";
import { Link, useNavigate } from "react-router";
import { useAuth } from "../auth/AuthContext";
import { api, errMsg, fieldErrors } from "../api";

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
  const { session } = useAuth();
  const navigate = useNavigate();
  const [form, setForm] = useState({ employmentType: "SALARIED" });
  const [err, setErr] = useState("");
  const [fieldErrs, setFieldErrs] = useState({});
  const [busy, setBusy] = useState(false);

  if (session.role !== "SALES")
    return <p className="error">Only SALES can create applications. <Link to="/">Back</Link></p>;

  const set = (k, v) => setForm({ ...form, [k]: v });

  const submit = async (e) => {
    e.preventDefault();
    setBusy(true);
    setErr("");
    setFieldErrs({});
    const body = { employmentType: form.employmentType };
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
      <form className="card form" onSubmit={submit} noValidate>
        {FIELDS.map(([k, text, type]) => (
          <label key={k}>{text}
            <input type={type} value={form[k] ?? ""} onChange={(e) => set(k, e.target.value)}
                   className={fieldErrs[k] ? "invalid" : ""} />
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
      </form>
    </section>
  );
}