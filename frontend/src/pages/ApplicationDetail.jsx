import { useCallback, useEffect, useState, useRef } from "react";
import { Link, useParams } from "react-router";
import { useAuth } from "../auth/AuthContext";
import { api, errMsg, fmtDateTime, inr, label, openDocument, pct } from "../api";
import FormPanel from "../components/FormPanel";
import TrackPanel from "../components/TrackPanel";
import IntegrationsPanel from "../components/IntegrationsPanel";
import { RiskBadge } from "../components/RiskCard";
import CoApplicantsPanel from "../components/CoApplicantsPanel";
import PrivacyPanel from "../components/PrivacyPanel";
import ObligationsPanel from "../components/ObligationsPanel";

const DOC_BADGE = { MISSING: "pending", VERIFIED: "cleared", REJECTED: "failed" };
const FORM_BADGE = { SUBMITTED: "cleared", DRAFT: "", NOT_STARTED: "pending" };
const DEFAULT_CREDIT_ROLES = ["CREDIT", "OPS"];

/** R7: suggest a send-back category from the words in the reason (same keywords the report uses). */
const suggestCategory = (text, categories) => {
  if (!text || !categories?.length) return "";
  const t = text.toLowerCase();
  let best = "", bestHits = 0;
  for (const c of categories) {
    const hits = (c.keywords || []).filter((k) => t.includes(k.toLowerCase())).length;
    if (hits > bestHits) { best = c.code; bestHits = hits; }
  }
  return best;
};

const showValue = (v) =>
  v === null || v === undefined || v === "" ? "-"
    : typeof v === "number" ? v.toLocaleString("en-IN", { maximumFractionDigits: 2 })
    : label(String(v));

export default function ApplicationDetail() {
  const { id } = useParams();
  const { session, config } = useAuth();

  const [app, setApp] = useState(null);
  const [tracks, setTracks] = useState([]);
  const [history, setHistory] = useState([]);
  const [docs, setDocs] = useState(null);
  const [forms, setForms] = useState([]);
  const [integrations, setIntegrations] = useState([]);
  const [credit, setCredit] = useState(null);
  const [nextStep, setNextStep] = useState(null);
  const [obligations, setObligations] = useState(null);
  const [risk, setRisk] = useState(null);
  const [consents, setConsents] = useState([]);
  const [coApplicants, setCoApplicants] = useState([]);
  const [views, setViews] = useState(null);
  const [err, setErr] = useState("");
  const [notFound, setNotFound] = useState(false);
  const [busy, setBusy] = useState(false);
  const [target, setTarget] = useState("");
  const [reason, setReason] = useState("");
  const [category, setCategory] = useState("");

  const role = session.role;
  const canSeeCredit = (config?.creditVisibleTo ?? DEFAULT_CREDIT_ROLES).includes(role);
  const ratesRisk = canSeeCredit && Boolean(config?.riskCheck);
  const checksObligations = canSeeCredit && Boolean(config?.obligationsCheck);

  const load = useCallback(async () => {
    try {
      const [a, t, h, d, f, i, n] = await Promise.all([
        api.get(id),
        api.tracks(id),
        api.history(id),
        api.documents(id),
        api.forms(id),
        api.integrations(id),
        api.next(id),
      ]);
      setApp(a);
      setTracks(t);
      setHistory(h);
      setDocs(d);
      setForms(f);
      setIntegrations(i);
      setNextStep(n);
      setCredit(canSeeCredit ? await api.credit(id).catch(() => null) : null);
      setRisk(ratesRisk ? await api.risk(id) : null);
      setConsents(await api.consents(id));
      setCoApplicants(await api.coApplicants(id));
      setViews(canSeeCredit ? await api.accessLog(id) : null);
      setObligations(checksObligations ? await api.obligations(id) : null);
    } catch (e) {
      if (e?.response?.status === 404) setNotFound(true);
      else setErr(errMsg(e));
    }
  }, [id, canSeeCredit, checksObligations, ratesRisk]);

  useEffect(() => {
    load();
  }, [load]);

  // when the file reaches another stage, show the top of the page, where the news is
  const shownStage = useRef(null);
  const currentStage = app?.currentStage;
  useEffect(() => {
    if (shownStage.current && currentStage && shownStage.current !== currentStage) window.scrollTo({ top: 0 });
    shownStage.current = currentStage;
  }, [currentStage]);

  const act = async (fn) => {
    setBusy(true);
    setErr("");
    try {
      await fn();
      setReason("");
      setTarget("");
      setCategory("");
      await load();
    } catch (e) {
      setErr(errMsg(e));
      await load(); // refresh so the screen matches the server after a conflict
    } finally {
      setBusy(false);
    }
  };

  if (notFound)
    return (
      <div className="card">
        <p>Application {id} not found.</p>
        <Link to="/">← Back to queue</Link>
      </div>
    );
  if (!app || !config) return <p>Loading…</p>;

  const stages = config.stages;
  const stageIndex = (name) => stages.findIndex((s) => s.name === name);
  const idx = stageIndex(app.currentStage);
  const owner = stages[idx]?.role;
  const next = stages[idx + 1];
  const active = app.status === "ACTIVE";
  const canAct = active && owner === role;
  const earlier = stages.slice(0, idx);
  const pendingTracks = tracks.filter((t) => t.status !== "CLEARED").length;

  const collectStage = docs?.collectStage ?? docs?.uploadStage;
  const uploadsOpen = docs && idx >= stageIndex(docs.uploadStage) && idx <= stageIndex(collectStage);
  const atCollectStage = docs && app.currentStage === collectStage;
  const atVerifyStage = docs && app.currentStage === docs.verifyStage;
  const docsMissing = docs ? docs.required - docs.uploaded : 0;
  const docsUnverified = docs ? docs.required - docs.verified : 0;
  const openForm = forms.find((f) => f.editable);

  // the autopilot's moves since anyone last did something
  const lastPerson = history.findLastIndex((h) => !h.actedBy?.startsWith("autopilot"));
  const autoMoves = history.slice(lastPerson + 1).filter((h) => h.action === "MOVE");
  const reasonCategories = config.sendBackReasons ?? [];
  const suggested = suggestCategory(reason, reasonCategories);
  const chosenCategory = category || suggested;
  const categoryLabel = (code) => reasonCategories.find((c) => c.code === code)?.label ?? label(code);

  return (
    <section>
      {/* Header */}
      <div className="bar">
        <Link to="/" className="button ghost">← Queue</Link>
        <h2>#{app.id} · {app.applicantName}</h2>
        <span className={`badge ${app.status.toLowerCase()}`}>{app.status}</span>
        {risk?.category && <RiskBadge category={risk.category} coApplicant={risk.coApplicant} />}
        {canSeeCredit && <Link to={`/applications/${app.id}/customer`} className="button ghost">Customer 360°</Link>}
      </div>

      {/* Stage progress */}
      <div className="stages">
        {stages.map((s, i) => (
          <div
            key={s.name}
            className={`stage ${i < idx || app.status === "COMPLETED" ? "done" : i === idx ? "current" : ""}`}
          >
            <b>{label(s.name)}</b>
            <small>{s.role}</small>
          </div>
        ))}
      </div>

      {err && <p className="error">{err}</p>}

      {active && nextStep && (
        <div className="card next" role="status">
          {autoMoves.length > 0 && (
            <p className="ok">
              Moved on automatically: {[autoMoves[0].fromStage, ...autoMoves.map((h) => h.toStage)].map(label).join(" → ")}
            </p>
          )}
          <p>
            <b>Waiting for {nextStep.waitingOn}</b>
            {nextStep.automatic ? " · moves on by itself when this is done" : " · a person decides this stage"}
          </p>
          {nextStep.blockers.length > 0 && <ul>{nextStep.blockers.map((b) => <li key={b}>{b}</li>)}</ul>}
        </div>
      )}

      <div className={`grid ${canSeeCredit ? "" : "two"}`}>
        {/* Applicant */}
        <div className="card">
          <h3>Applicant</h3>
          <dl>
            <dt>Employment</dt><dd>{label(app.employmentType)}</dd>
            <dt>Income</dt><dd>{inr(app.income)} / mo</dd>
            <dt>Existing EMIs</dt><dd>{inr(app.existingEmi)} / mo</dd>
            <dt>CIBIL</dt><dd>{app.cibilScore}</dd>
            <dt>Asset value</dt><dd>{inr(app.propertyValue)}</dd>
            <dt>Loan asked</dt><dd>{inr(app.loanAmount)} · {app.tenureMonths} mo</dd>
          </dl>
        </div>

        {/* Credit (only for roles allowed by the client's config) */}
        {canSeeCredit && (
          <div className="card">
            <h3>Credit assessment <small>ROI {config.roi}%</small></h3>
            {credit ? (
              <dl>
                <dt>EMI</dt><dd>{inr(credit.emi)}</dd>
                <dt>FOIR</dt>
                <dd className={credit.withinFoir ? "ok" : "bad"}>
                  {pct(credit.foir)} <small>(max {pct(config.maxFoir)})</small>
                </dd>
                <dt>LTV</dt>
                <dd className={credit.withinLtv ? "ok" : "bad"}>
                  {pct(credit.ltv)} <small>(max {pct(config.maxLtv)})</small>
                </dd>
                <dt>Max by FOIR</dt><dd>{inr(credit.maxByFoir)}</dd>
                <dt>Max by LTV</dt><dd>{inr(credit.maxByLtv)}</dd>
                <dt>Eligible</dt>
                <dd className={credit.requestEligible ? "ok" : "bad"}><b>{inr(credit.eligibleAmount)}</b></dd>
              </dl>
            ) : (
              <p className="muted">Not available</p>
            )}
            {credit && !credit.requestEligible && (
              <p className="hint">
                Requested amount is above eligibility by {inr(app.loanAmount - credit.eligibleAmount)}.
              </p>
            )}
          </div>
        )}

        {/* Actions */}
        <div className="card">
          <h3>Actions</h3>
          {!canAct ? (
            <p className="muted">
              {!active ? `This application is ${app.status.toLowerCase()}.` : `Waiting on ${owner}.`}
            </p>
          ) : (
            <>
              <button disabled={busy} onClick={() => act(() => api.move(app.id))}>
                Move to {label(next?.name)} →
              </button>

              {openForm && openForm.status !== "SUBMITTED" && (
                <p className="hint">Submit the {openForm.title.toLowerCase()} to move on.</p>
              )}
              {atCollectStage && docsMissing > 0 && (
                <p className="hint">{docsMissing} document(s) still to upload: moving on will be blocked.</p>
              )}
              {atVerifyStage && docsUnverified > 0 && (
                <p className="hint">{docsUnverified} document(s) still to verify: moving on will be blocked.</p>
              )}
              {next?.name === config.gateStage && pendingTracks > 0 && (
                <p className="hint">{pendingTracks} track(s) still pending: disbursement will be blocked.</p>
              )}

              <div className="sendback">
                <input
                  placeholder="Reason (required)"
                  value={reason}
                  onChange={(e) => setReason(e.target.value)}
                />
                {earlier.length > 0 && (
                  <>
                    {reasonCategories.length > 0 && (
                      <select
                        value={category}
                        onChange={(e) => setCategory(e.target.value)}
                        className={!category && suggested ? "suggested" : ""}
                      >
                        <option value="">
                          {suggested ? `Category: ${categoryLabel(suggested)} (suggested)` : "Reason category…"}
                        </option>
                        {reasonCategories.map((c) => (
                          <option key={c.code} value={c.code}>{c.label}</option>
                        ))}
                      </select>
                    )}
                    <div className="row">
                      <select value={target} onChange={(e) => setTarget(e.target.value)}>
                        <option value="">Send back to…</option>
                        {earlier.map((s) => (
                          <option key={s.name} value={s.name}>{label(s.name)}</option>
                        ))}
                      </select>
                      <button
                        className="ghost"
                        disabled={busy || !target || !reason.trim() || (reasonCategories.length > 0 && !chosenCategory)}
                        onClick={() => act(() => api.sendBack(app.id, target, reason, chosenCategory))}
                      >
                        Send back
                      </button>
                    </div>
                  </>
                )}
                <button
                  className="danger"
                  disabled={busy || !reason.trim()}
                  onClick={() =>
                    window.confirm("Reject this application? This cannot be undone.") &&
                    act(() => api.reject(app.id, reason))
                  }
                >
                  Reject
                </button>
              </div>
            </>
          )}
        </div>
      </div>

      {obligations && (
        <ObligationsPanel view={obligations} busy={busy}
                          onDecide={(body) => act(() => api.decideObligation(app.id, body))} />
      )}

      {/* Integrations: PAN, bureau, penny drop, bank statements */}
      <CoApplicantsPanel people={coApplicants} busy={busy}
                         onCheck={(pan, consent) => act(() => api.checkCoApplicant(app.id, pan, consent))} />

      <IntegrationsPanel items={integrations} busy={busy}
                         onRun={(kind, consent) => act(() => api.runIntegration(app.id, kind, consent))} />

      {/* Forms: the open one is expanded, earlier ones are read-only and collapsed */}
      {forms.map((f) => (
        <details key={f.key} className="card form-card" open={f.editable || f.changes?.length > 0}>
          <summary>
            <b>{f.title}</b>{" "}
            <small className="muted">{label(f.stage)} · {f.owner}</small>{" "}
            <span className={`badge ${FORM_BADGE[f.status] ?? ""}`}>{label(f.status)}</span>
            {f.submittedBy && <small className="muted"> · submitted by {f.submittedBy}</small>}
          </summary>
          {f.note && <p className="hint">{f.note}</p>}
          {f.changes?.length > 0 && (
            <div className="changes">
              <b>Changed since it was submitted</b>
              <table>
                <thead>
                  <tr><th>Value</th><th>Then</th><th>Now</th></tr>
                </thead>
                <tbody>
                  {f.changes.map((c) => (
                    <tr key={c.field}>
                      <td>{c.label}</td>
                      <td className="muted">{showValue(c.atSubmission)}</td>
                      <td><b>{showValue(c.now)}</b></td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
          <FormPanel appId={app.id} form={f} app={app} onSaved={load} />
        </details>
      ))}

      {/* Documents */}
      {docs && docs.items.length > 0 && (
        <div className="card">
          <h3>
            Documents{" "}
            <small>
              {docs.verified}/{docs.required} verified · upload from {label(docs.uploadStage)},
              due by {label(collectStage)}, verified at {label(docs.verifyStage)}
            </small>
          </h3>
          <table>
            <thead>
              <tr>
                <th>Document</th>
                <th>Status</th>
                <th>File</th>
                <th>Uploaded</th>
                <th></th>
              </tr>
            </thead>
            <tbody>
              {docs.items.map((d) => {
                const canUpload = active && role === "SALES" && uploadsOpen && d.status !== "VERIFIED";
                const canReview = active && role === "CREDIT" && atVerifyStage && d.status === "UPLOADED";
                return (
                  <tr key={d.type}>
                    <td>{d.label}</td>
                    <td>
                      <span className={`badge ${DOC_BADGE[d.status] || ""}`}>{d.status}</span>
                      {d.rejectionReason && <div className="field-error">{d.rejectionReason}</div>}
                    </td>
                    <td>
                      {d.documentId ? (
                        <button
                          className="link"
                          onClick={() => openDocument(d.documentId).catch((e) => setErr(errMsg(e)))}
                        >
                          {d.fileName}
                        </button>
                      ) : (
                        <span className="muted">-</span>
                      )}
                    </td>
                    <td className="muted">
                      {d.uploadedAt ? `${d.uploadedBy} · ${fmtDateTime(d.uploadedAt)}` : "-"}
                    </td>
                    <td className="nowrap">
                      {canUpload && (
                        <label className={`button small ${busy ? "disabled" : ""}`}>
                          {d.status === "MISSING" ? "Upload" : "Replace"}
                          <input
                            type="file"
                            accept=".pdf,.jpg,.jpeg,.png,application/pdf,image/jpeg,image/png"
                            hidden
                            disabled={busy}
                            onChange={(e) => {
                              const file = e.target.files[0];
                              e.target.value = "";
                              if (file) act(() => api.uploadDocument(app.id, d.type, file));
                            }}
                          />
                        </label>
                      )}
                      {canReview && (
                        <>
                          <button
                            className="small"
                            disabled={busy}
                            onClick={() => act(() => api.verifyDocument(d.documentId))}
                          >
                            Verify
                          </button>
                          <button
                            className="small ghost"
                            disabled={busy}
                            onClick={() => {
                              const r = window.prompt(`Why is "${d.label}" being rejected?`);
                              if (r && r.trim()) act(() => api.rejectDocument(d.documentId, r.trim()));
                            }}
                          >
                            Reject
                          </button>
                        </>
                      )}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}

            {/* Tracks */}
      <div className="card">
        <h3>Parallel tracks <small>all must be cleared before {label(config.gateStage)}</small></h3>
        {tracks.length === 0 ? (
          <p className="muted">Tracks start at {label(config.trackStartStage)}.</p>
        ) : (
          tracks.map((t) => (
            <TrackPanel key={t.id} track={t} app={app} role={role} active={active}
                        busy={busy} act={act} onChanged={load} />
          ))
        )}
      </div>
      <PrivacyPanel consents={consents} views={views} busy={busy} active={active}
                    onWithdraw={(consentId) => act(() => api.withdrawConsent(app.id, consentId))} />

      {/* Audit trail */}
      <div className="card">
        <h3>Audit trail</h3>
        <ul className="history">
          {history.map((h) => (
            <li key={h.id}>
              <span className="muted">{fmtDateTime(h.actedAt)}</span>{" "}
              <b>{label(h.action)}</b>{" "}
              {h.fromStage && h.fromStage !== h.toStage ? `${label(h.fromStage)} → ` : ""}
              {label(h.toStage)}{" "}
              <span className="muted">by {h.actedBy}</span>
              {h.category && <span className="badge"> {categoryLabel(h.category)}</span>}
              {h.reason && <em> · “{h.reason}”</em>}
            </li>
          ))}
        </ul>
      </div>
    </section>
  );
}