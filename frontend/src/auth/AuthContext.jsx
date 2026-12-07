import { createContext, useCallback, useContext, useEffect, useState } from "react";
import { api, onUnauthorized, setAuthToken } from "../api";

const AuthContext = createContext(null);
const KEY = "los.session";

function loadSession() {
  try {
    const s = JSON.parse(sessionStorage.getItem(KEY));
    if (!s || new Date(s.expiresAt) <= new Date()) return null;   // expired
    return s;
  } catch {
    return null;
  }
}

function saveSession(s) {
  try {
    if (s) sessionStorage.setItem(KEY, JSON.stringify(s));
    else sessionStorage.removeItem(KEY);
  } catch {
    /* storage unavailable: session lives in memory only */
  }
}

export function AuthProvider({ children }) {
  const [session, setSession] = useState(() => {
    const s = loadSession();
    setAuthToken(s?.token);          // set synchronously so the first requests carry it
    return s;
  });
  const [config, setConfig] = useState(null);

  const logout = useCallback(() => {
    setAuthToken(null);
    saveSession(null);
    setSession(null);
    setConfig(null);
  }, []);

  useEffect(() => onUnauthorized(logout), [logout]);

  useEffect(() => {
    if (session) api.myClient().then(setConfig).catch(() => {});
  }, [session]);

  const login = async (username, password) => {
    const s = await api.login(username, password);
    setAuthToken(s.token);
    saveSession(s);
    setSession(s);
  };

  return (
    <AuthContext.Provider value={{ session, config, login, logout }}>
      {children}
    </AuthContext.Provider>
  );
}

export const useAuth = () => useContext(AuthContext);