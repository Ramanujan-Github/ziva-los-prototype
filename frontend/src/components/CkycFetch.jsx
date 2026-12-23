import { useState } from "react";
import { api, errMsg, fieldErrors, label } from "../api";

const ID_TYPES = {
  PAN: { text: "PAN", example: "ABCPK1234F", max: 10 },
  CKYC_NUMBER: { text: "CKYC number", example: "14 digits", max: 14 },
};

const SHOWN = [
  ["fullName", "Full name"],
  ["dateOfBirth", "Date of birth"],
  ["gender", "Gender"],
  ["pan", "PAN"],
  ["fatherName", "Father's name"],
  ["currentAddress", "Address"],
  ["kycDate", "KYC last updated"],
];

/**
 * Fetch from CKYC: search -> customer's consent and OTP -> record.
 * 'onChange' gets every new state, so the lead can record why CKYC wasn't used;
 * 'onManual' switches to manual entry.
 */
export default function CkycFetch({ ckyc, onChange, onManual }) {
  const [idType, setIdType] = useState("PAN");
  const [idNumber, setIdNumber] = useState("");
  const [mobile, setMobile] = useState("");
  const [consent, setConsent] = useState(false);
  const [otp, setOtp] = useState("");
  const [err, setErr] = useState("");
  const [errs, setErrs] = useState({});
  const [busy, setBusy] = useState(false);

  const run = async (call) => {
    setBusy(true);
    setErr("");
    setErrs({});
    try {
      onChange(await call());
      setOtp("");
    } catch (e) {
      const fields = fieldErrors(e);
      setErrs(fields);
      if (Object.keys(fields).length === 0) setErr(errMsg(e));
    } finally {
      setBusy(false);
    }
  };

  const search = (e) => {
    e.preventDefault();
    run(() => api.ckycSearch({ idType, idNumber: idNumber.trim().toUpperCase(), mobile: mobile.trim() }));
  };
  const restart = () => {
    setConsent(false);
    setOtp("");
    setErr("");
    onChange(null);
  };

  const status = ckyc?.status;
  const manual = <button type="button" className="ghost" onClick={onManual}>Enter manually instead</button>;

  if (status === "FETCHED")
    return (
      <div className="card ckyc">
        <h3>Fetched from CKYC <small>{ckyc.maskedNumber}</small></h3>
        <dl>
          {SHOWN.map(([k, text]) => (
            <div key={k} className="pair">
              <dt>{text}</dt>
              <dd>{ckyc.record[k] ? (k === "gender" ? label(ckyc.record[k]) : ckyc.record[k]) : "Not in the record"}</dd>
            </div>
          ))}
        </dl>
        <p className="hint">Ask the customer if this is still their address. It can be corrected in the application form.</p>
        {ckyc.existingApplications.length > 0 && (
          <p className="hint">
            This PAN is already on file {ckyc.existingApplications.map((id) => `#${id}`).join(", ")}. Check before creating another lead.
          </p>
        )}
        <div className="actions"><button type="button" className="ghost" onClick={restart}>Search again</button></div>
      </div>
    );

  if (status === "NOT_FOUND" || status === "UNAVAILABLE" || status === "FAILED")
    return (
      <div className="card ckyc">
        <h3>Fetch from CKYC</h3>
        <p role="status">{ckyc.message}. The lead can still be entered manually.</p>
        <div className="actions">
          <button type="button" onClick={onManual}>Enter manually</button>
          <button type="button" className="ghost" onClick={restart}>Search again</button>
        </div>
      </div>
    );

  if (status === "FOUND" || status === "OTP_SENT")
    return (
      <div className="card ckyc">
        <h3>Customer consent <small>{ckyc.maskedName} · {ckyc.maskedNumber}</small></h3>
        <p role="status">{ckyc.message}</p>
        {status === "FOUND" ? (
          <>
            <label className="check">
              <input type="checkbox" checked={consent} onChange={(e) => setConsent(e.target.checked)} />
              The customer agrees to their KYC details being fetched for this loan
            </label>
            {err && <p className="error" role="alert">{err}</p>}
            <div className="actions">
              <button type="button" disabled={!consent || busy} onClick={() => run(() => api.ckycOtp(ckyc.id, true))}>
                {busy ? "Sending…" : "Send OTP"}
              </button>
              <button type="button" className="ghost" onClick={restart}>Search again</button>
              {manual}
            </div>
          </>
        ) : (
          <form onSubmit={(e) => { e.preventDefault(); run(() => api.ckycDownload(ckyc.id, otp)); }} noValidate>
            <label className="field otp">
              <span>OTP from the customer</span>
              <input inputMode="numeric" autoComplete="one-time-code" maxLength={6} value={otp} autoFocus
                     className={errs.otp ? "invalid" : ""} onChange={(e) => setOtp(e.target.value.replace(/\D/g, ""))} />
              {errs.otp && <small className="field-error">{errs.otp}</small>}
            </label>
            {err && <p className="error" role="alert">{err}</p>}
            <div className="actions">
              <button type="submit" disabled={otp.length !== 6 || busy}>{busy ? "Fetching…" : "Fetch details"}</button>
              {ckyc.canResend && (
                <button type="button" className="ghost" disabled={busy} onClick={() => run(() => api.ckycOtp(ckyc.id, true))}>
                  Send OTP again
                </button>
              )}
              {manual}
            </div>
          </form>
        )}
      </div>
    );

  const id = ID_TYPES[idType];
  return (
    <form className="card form" onSubmit={search} noValidate>
      <h3 className="wide">Fetch from CKYC</h3>
      <label>Search by
        <select value={idType} onChange={(e) => { setIdType(e.target.value); setIdNumber(""); setErrs({}); }}>
          {Object.entries(ID_TYPES).map(([k, t]) => <option key={k} value={k}>{t.text}</option>)}
        </select>
      </label>
      <label>{id.text}
        <input value={idNumber} maxLength={id.max} placeholder={id.example}
               className={errs.idNumber ? "invalid" : ""} onChange={(e) => setIdNumber(e.target.value.toUpperCase())} />
        {errs.idNumber && <small className="field-error">{errs.idNumber}</small>}
      </label>
      <label>Mobile registered with CKYC
        <input type="tel" value={mobile} maxLength={10} placeholder="9876543210"
               className={errs.mobile ? "invalid" : ""} onChange={(e) => setMobile(e.target.value)} />
        {errs.mobile && <small className="field-error">{errs.mobile}</small>}
      </label>
      {err && <p className="error" role="alert">{err}</p>}
      <div className="actions">
        <button type="submit" disabled={busy || !idNumber || !mobile}>{busy ? "Searching…" : "Search"}</button>
        {manual}
      </div>
    </form>
  );
}
