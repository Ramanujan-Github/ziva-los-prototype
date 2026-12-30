import axios from "axios";

const http = axios.create({
  baseURL: import.meta.env.VITE_API_URL || "http://localhost:8080",
});

// ---- auth wiring ----
let token = null;
let onUnauth = () => {};

export const setAuthToken = (t) => { token = t; };
export const onUnauthorized = (fn) => {
  onUnauth = fn;
  return () => { onUnauth = () => {}; };
};

http.interceptors.request.use((cfg) => {
  if (token) cfg.headers.Authorization = `Bearer ${token}`;
  return cfg;
});

http.interceptors.response.use(
  (res) => res,
  (err) => {
    // expired or invalid token -> back to login (but not for the login call itself)
    if (err.response?.status === 401 && !err.config?.url?.includes("/auth/login")) onUnauth();
    return Promise.reject(err);
  }
);

const data = (p) => p.then((r) => r.data);

// ---- endpoints ----
export const api = {
  login: (username, password) => data(http.post("/auth/login", { username, password })),
  myClient: () => data(http.get("/clients/me")),

  list: () => data(http.get("/applications")),
  get: (id) => data(http.get(`/applications/${id}`)),
  ckycSearch: (body) => data(http.post("/ckyc/search", body)),
  ckycOtp: (id, consent) => data(http.post(`/ckyc/${id}/otp`, { consent })),
  ckycDownload: (id, otp) => data(http.post(`/ckyc/${id}/download`, { otp })),
  next: (id) => data(http.get(`/applications/${id}/next`)),

  obligations: (id) => data(http.get(`/applications/${id}/obligations`)),
  decideObligation: (id, body) => data(http.post(`/applications/${id}/obligations/decisions`, body)),
  customer360: (id) => data(http.get(`/applications/${id}/customer-360`)),

  // quick start
  intakeStart: (body) => data(http.post("/intake", body)),
  intakeCkycOtp: (id) => data(http.post(`/intake/${id}/ckyc/otp`, { consent: true })),
  intakeCkycFetch: (id, otp) => data(http.post(`/intake/${id}/ckyc/fetch`, { otp })),
  intakeDigilockerOtp: (id) => data(http.post(`/intake/${id}/digilocker/otp`, { consent: true })),
  intakeDigilockerFetch: (id, otp) => data(http.post(`/intake/${id}/digilocker/fetch`, { otp })),
  intakeQr: (id, body) => data(http.post(`/intake/${id}/aadhaar-qr`, body)),
  intakeManual: (id, body) => data(http.post(`/intake/${id}/manual`, body)),
  intakeSkip: (id, source) => data(http.post(`/intake/${id}/skip`, { source })),
  intakeCredit: (id) => data(http.post(`/intake/${id}/credit-report`, { consent: true })),
  intakeBank: (id) => data(http.post(`/intake/${id}/bank-statements`, { consent: true })),
  intakeEligibility: (id, body) => data(http.post(`/intake/${id}/eligibility`, body)),
  intakeCreate: (id, body) => data(http.post(`/intake/${id}/application`, body)),

  create: (body) => data(http.post("/applications", body)),
  move: (id) => data(http.post(`/applications/${id}/move`)),
  sendBack: (id, toStage, reason, category) =>
    data(http.post(`/applications/${id}/send-back`, { toStage, reason, category: category || null })),
  sendBackReport: () => data(http.get("/reports/send-backs")),
  queue: () => data(http.get("/applications/queue")),
  reject: (id, reason) => data(http.post(`/applications/${id}/reject`, { reason })),

  tracks: (id) => data(http.get(`/applications/${id}/tracks`)),
  history: (id) => data(http.get(`/applications/${id}/history`)),
  credit: (id) => data(http.get(`/applications/${id}/credit`)),
  updateTrack: (trackId, status) => data(http.patch(`/tracks/${trackId}`, null, { params: { status } })),
    saveTrackStep: (trackId, stepKey, values, submit) =>
    data(http.put(`/tracks/${trackId}/steps/${stepKey}`, { data: values, submit })),
  reopenTrack: (trackId, reason) => data(http.post(`/tracks/${trackId}/reopen`, { reason })),
  integrations: (id) => data(http.get(`/applications/${id}/integrations`)),
  runIntegration: (id, kind, consent) => data(http.post(`/applications/${id}/integrations/${kind}`, { consent })),
  coApplicants: (id) => data(http.get(`/applications/${id}/co-applicants`)),
  checkCoApplicant: (id, pan, consent) => data(http.post(`/applications/${id}/co-applicants/check`, { pan, consent })),
  consents: (id) => data(http.get(`/applications/${id}/consents`)),
  withdrawConsent: (id, consentId) => data(http.post(`/applications/${id}/consents/${consentId}/withdraw`)),
  accessLog: (id) => data(http.get(`/applications/${id}/access-log`)),
  risk: (id) => data(http.get(`/applications/${id}/risk`)),

  documents: (id) => data(http.get(`/applications/${id}/documents`)),
  uploadDocument: (id, type, file) => {
    const form = new FormData();
    form.append("file", file);
    return data(http.post(`/applications/${id}/documents/${type}`, form));
  },
  verifyDocument: (docId) => data(http.post(`/documents/${docId}/verify`)),
  rejectDocument: (docId, reason) => data(http.post(`/documents/${docId}/reject`, { reason })),

  forms: (id) => data(http.get(`/applications/${id}/forms`)),
  saveForm: (id, key, values, submit) =>
    data(http.put(`/applications/${id}/forms/${key}`, { data: values, submit })),
};

/** Opens a protected file in a new tab (the request needs the auth header, so a plain link won't work). */
export async function openDocument(docId) {
  const tab = window.open("", "_blank"); // open first, synchronously, so popup blockers allow it
  try {
    const res = await http.get(`/documents/${docId}/file`, { responseType: "blob" });
    const url = URL.createObjectURL(res.data);
    if (tab) tab.location = url;
    else window.location.assign(url);
    setTimeout(() => URL.revokeObjectURL(url), 60_000);
  } catch (e) {
    tab?.close();
    throw e;
  }
}

// ---- helpers ----
export const errMsg = (e) =>
  e?.response?.data?.detail || e?.response?.data?.title || e?.message || "Something went wrong";
export const fieldErrors = (e) => e?.response?.data?.errors || {};

export const inr = (n) =>
  n == null ? "-" : "₹" + Number(n).toLocaleString("en-IN", { maximumFractionDigits: 2 });
export const pct = (x) => (x == null ? "-" : (Number(x) * 100).toFixed(1) + "%");
export const fmtDateTime = (s) =>
  s ? new Date(s).toLocaleString("en-IN", { dateStyle: "medium", timeStyle: "short" }) : "-";
export const label = (s) => (s ? s.replaceAll("_", " ") : "");