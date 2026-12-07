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
  create: (body) => data(http.post("/applications", body)),
  move: (id) => data(http.post(`/applications/${id}/move`)),
  sendBack: (id, toStage, reason) => data(http.post(`/applications/${id}/send-back`, { toStage, reason })),
  reject: (id, reason) => data(http.post(`/applications/${id}/reject`, { reason })),

  tracks: (id) => data(http.get(`/applications/${id}/tracks`)),
  history: (id) => data(http.get(`/applications/${id}/history`)),
  credit: (id) => data(http.get(`/applications/${id}/credit`)),
  updateTrack: (trackId, status) => data(http.patch(`/tracks/${trackId}`, null, { params: { status } })),
};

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