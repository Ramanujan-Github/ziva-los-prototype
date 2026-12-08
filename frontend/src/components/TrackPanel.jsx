import { useState } from "react";
import { api, fmtDateTime, label } from "../api";
import FormPanel from "./FormPanel";

const STEP_BADGE = { SUBMITTED: "cleared", DRAFT: "", NOT_STARTED: "pending" };

/**
 * One verification track. Tracks with a flow show their steps (Trigger -> Report -> Approval),
 * each a form for its role; tracks without one get Clear / Fail buttons.
 */
export default function TrackPanel({ track: t, app, role, active, busy, act, onChanged }) {
  const [reason, setReason] = useState("");

  const steps = t.steps || [];
  const currentIdx = steps.findIndex((s) => s.key === t.currentStep);
  const current = steps[currentIdx];
  const myTurn = t.status === "PENDING" && current?.editable;
  const canClearByHand = active && !t.hasFlow && role !== "SALES" && t.status !== "CLEARED";
  const canReopen = active && t.hasFlow && t.status === "FAILED" && role === "CREDIT";

  const stepState = (i) =>
    t.status !== "PENDING" || i < currentIdx ? "done" : i === currentIdx ? "current" : "";

  return (
    <details className="track" open={myTurn}>
      <summary>
        <b>{t.hasFlow ? t.title : label(t.trackType)}</b>{" "}
        <span className={`badge ${t.status.toLowerCase()}`}>{t.status}</span>
        {t.status === "PENDING" && current && (
          <small className={myTurn ? "your-turn" : "muted"}>
            {" "}· {myTurn ? "your turn: " : "waiting: "}{current.title} ({current.owner})
          </small>
        )}
        <small className="muted">
          {" "}· {t.triggeredBy} · {t.daysOpen} day(s){t.slaDays ? ` of ${t.slaDays}` : ""}
        </small>
        {t.overdue && (
          <span className="badge failed">
            {" "}overdue · escalated to {t.escalation === "MANAGER" ? "credit manager" : "the assigned team"}
          </span>
        )}
      </summary>

      {!t.hasFlow && (
        <div className="track-body">
          {canClearByHand ? (
            <div className="row">
              <button className="small" disabled={busy} onClick={() => act(() => api.updateTrack(t.id, "CLEARED"))}>
                Clear
              </button>
              {t.status !== "FAILED" && (
                <button className="small ghost" disabled={busy}
                        onClick={() => act(() => api.updateTrack(t.id, "FAILED"))}>
                  Fail
                </button>
              )}
            </div>
          ) : (
            <p className="muted">
              {t.status === "CLEARED" ? `Cleared ${fmtDateTime(t.clearedAt)}` : "Cleared by CREDIT or OPS."}
            </p>
          )}
        </div>
      )}

      {t.hasFlow && (
        <div className="track-body">
          {/* step progress */}
          <div className="stages steps">
            {steps.map((s, i) => (
              <div key={s.key} className={`stage ${stepState(i)}`}>
                <b>{s.title}</b>
                <small>{s.owner}</small>
              </div>
            ))}
          </div>

          {/* the steps reached so far; the open one is expanded */}
          {steps.map((s, i) => {
            if (i > currentIdx && t.status === "PENDING") return null;
            if (s.status === "NOT_STARTED" && i !== currentIdx) return null;
            return (
              <details key={s.key} className="track-step" open={t.status === "PENDING" && i === currentIdx}>
                <summary>
                  <b>{s.title}</b>{" "}
                  <span className={`badge ${STEP_BADGE[s.status] ?? ""}`}>{label(s.status)}</span>
                  {s.submittedBy && (
                    <small className="muted"> · {s.submittedBy} · {fmtDateTime(s.submittedAt)}</small>
                  )}
                </summary>
                <FormPanel
                  appId={app.id}
                  form={s}
                  app={app}
                  onSave={(values, submit) => api.saveTrackStep(t.id, s.key, values, submit)}
                  onSaved={onChanged}
                />
              </details>
            );
          })}

          {canReopen && (
            <div className="row reopen">
              <input placeholder="Why reopen? (required)" value={reason} onChange={(e) => setReason(e.target.value)} />
              <button
                className="small"
                disabled={busy || !reason.trim()}
                onClick={() => act(() => api.reopenTrack(t.id, reason.trim())).then(() => setReason(""))}
              >
                Reopen track
              </button>
            </div>
          )}
        </div>
      )}
    </details>
  );
}