import { useEffect, useState } from "react";
import { api, errMsg, fieldErrors, inr, label } from "../api";

/** Same show-if logic as the server: current item, then the whole form, then the application. */
function conditionMet(cond, scope, root, app) {
  if (!cond) return true;
  const v = cond.field in scope ? scope[cond.field]
    : cond.field in root ? root[cond.field]
    : app?.[cond.field];
  if (v === undefined || v === null || v === "") return false;
  if (cond.op === "EQ") return String(v).toUpperCase() === String(cond.value).toUpperCase();
  const a = Number(v), b = Number(cond.value);
  return cond.op === "LT" ? a < b : a > b;
}

const toInput = (f, v) =>
  f.type === "BOOLEAN" ? Boolean(v) : v === null || v === undefined ? "" : String(v);

const fromInput = (f, v) => {
  if (f.type === "BOOLEAN") return v;
  if (v === "") return null;
  if (f.type === "NUMBER" || f.type === "MONEY") return Number(v);
  return v;
};

function Field({ f, value, onChange, error, readOnly }) {
  const disabled = readOnly || f.readonly;
  const cls = error ? "invalid" : "";
  const change = (e) => onChange(fromInput(f, f.type === "BOOLEAN" ? e.target.checked : e.target.value));

  if (f.type === "BOOLEAN")
    return (
      <label className="field wide check">
        <input type="checkbox" checked={toInput(f, value)} onChange={change} disabled={disabled} />
        <span>{f.label}{f.required && <span className="req"> *</span>}</span>
        {error && <small className="field-error">{error}</small>}
      </label>
    );

      // calculated / carried-over values: shown as text, never edited
  if (f.readonly) {
    const shown = value === null || value === undefined || value === "" ? "-"
      : f.type === "MONEY" ? inr(value) : f.type === "SELECT" ? label(value) : String(value);
    return (
      <label className="field">
        <span>{f.label}</span>
        <div className="readonly-value">{shown}</div>
        {f.help && <small className="muted">{f.help}</small>}
        {error && <small className="field-error">{error}</small>}
      </label>
    );
  }
  let input;
  switch (f.type) {
    case "TEXTAREA":
      input = <textarea rows={2} value={toInput(f, value)} onChange={change} disabled={disabled}
                        className={cls} placeholder={f.example || ""} />;
      break;
    case "SELECT":
      input = (
        <select value={toInput(f, value)} onChange={change} disabled={disabled} className={cls}>
          <option value="">Select…</option>
          {f.options.map((o) => <option key={o} value={o}>{label(o)}</option>)}
        </select>
      );
      break;
    default: {
      const type = { NUMBER: "number", MONEY: "number", DATE: "date", EMAIL: "email", PHONE: "tel" }[f.type] || "text";
      input = (
        <input type={type} step={f.type === "MONEY" ? "0.01" : undefined}
               value={toInput(f, value)} onChange={change} disabled={disabled}
               className={cls} placeholder={f.example || ""} />
      );
    }
  }

  return (
    <label className={`field ${f.type === "TEXTAREA" ? "wide" : ""}`}>
      <span>{f.label}{f.required && <span className="req"> *</span>}</span>
      {input}
      {f.help && <small className="muted">{f.help}</small>}
      {error && <small className="field-error">{error}</small>}
    </label>
  );
}

export default function FormPanel({ appId, form, app, onSaved, onSave }) {
  const [values, setValues] = useState(form.data || {});
  const [errors, setErrors] = useState({});
  const [msg, setMsg] = useState(null);
  const [busy, setBusy] = useState(false);
  const editable = form.editable;

  useEffect(() => {
    setValues(form.data || {});
    setErrors({});
  }, [form]);

  const setTop = (key, v) => setValues((d) => ({ ...d, [key]: v }));
  const setItem = (sKey, i, key, v) =>
    setValues((d) => {
      const list = [...(d[sKey] || [])];
      list[i] = { ...list[i], [key]: v };
      return { ...d, [sKey]: list };
    });
  const addItem = (sKey) => setValues((d) => ({ ...d, [sKey]: [...(d[sKey] || []), {}] }));
  const removeItem = (sKey, i) =>
    setValues((d) => ({ ...d, [sKey]: (d[sKey] || []).filter((_, j) => j !== i) }));

  const save = async (submit) => {
    setBusy(true);
    setMsg(null);
    setErrors({});
    try {
      if (onSave) await onSave(values, submit);
      else await api.saveForm(appId, form.key, values, submit);
      setMsg({ ok: true, text: submit ? "Submitted" : "Draft saved" });
      onSaved?.();
    } catch (e) {
      setErrors(fieldErrors(e));
      setMsg({ ok: false, text: errMsg(e) });
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="form-panel">
      {form.definition.sections.map((s, si) => {
        if (!conditionMet(s.showIf, values, values, app)) return null;

        if (s.repeat) {
          const items = values[s.key] || [];
          return (
            <fieldset key={si} className="form-section">
              <legend>{s.title} {s.minItems ? <small>(at least {s.minItems})</small> : null}</legend>
              {errors[s.key] && <p className="field-error">{errors[s.key]}</p>}
              {items.length === 0 && <p className="muted">None added yet.</p>}
              {items.map((item, i) => (
                <div key={i} className="repeat-item">
                  <div className="form-grid">
                    {s.fields.filter((f) => conditionMet(f.showIf, item, values, app)).map((f) => (
                      <Field key={f.key} f={f} value={item[f.key]} readOnly={!editable}
                             error={errors[`${s.key}[${i}].${f.key}`]}
                             onChange={(v) => setItem(s.key, i, f.key, v)} />
                    ))}
                  </div>
                  {editable && (
                    <button type="button" className="small ghost" onClick={() => removeItem(s.key, i)}>Remove</button>
                  )}
                </div>
              ))}
              {editable && (!s.maxItems || items.length < s.maxItems) && (
                <button type="button" className="small" onClick={() => addItem(s.key)}>+ Add</button>
              )}
            </fieldset>
          );
        }

        return (
          <fieldset key={si} className="form-section">
            <legend>{s.title}</legend>
            <div className="form-grid">
              {s.fields.filter((f) => conditionMet(f.showIf, values, values, app)).map((f) => (
                <Field key={f.key} f={f} value={values[f.key]} readOnly={!editable}
                       error={errors[f.key]} onChange={(v) => setTop(f.key, v)} />
              ))}
            </div>
          </fieldset>
        );
      })}

      {editable && (
        <div className="form-actions">
          <button className="ghost" disabled={busy} onClick={() => save(false)}>Save draft</button>
          <button disabled={busy} onClick={() => save(true)}>Submit</button>
          {msg && <span className={msg.ok ? "ok" : "field-error"}>{msg.text}</span>}
        </div>
      )}
    </div>
  );
}