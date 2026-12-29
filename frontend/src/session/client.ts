import Keycloak from "keycloak-js";
import type { AccountAction, ActionStatus } from "./accountActions";

const config = {
  url: import.meta.env.VITE_KEYCLOAK_URL || "http://localhost:8180",
  realm: "farol",
  clientId: "farol-web",
};
const gateway = import.meta.env.VITE_GATEWAY_URL || "http://localhost:8080";
const keycloak = new Keycloak(config);
const callback = () => new URL("/callback", window.location.origin).href;

let accountAction: { status: ActionStatus; action?: string } | undefined;
// Set before init() so the callback from Keycloak's account pages is not missed.
keycloak.onActionUpdate = (status, action) => { accountAction = { status, action }; };

export type Account = { userId: string; email: string; displayName: string; globalRoles: string[] };

let initialized: Promise<boolean> | undefined;
export function initializeSession() {
  initialized ??= keycloak.init({
    onLoad: "check-sso",
    checkLoginIframe: false,
    silentCheckSsoRedirectUri: new URL("/silent-check-sso.html", window.location.origin).href,
    silentCheckSsoFallback: false,
    redirectUri: callback(),
    pkceMethod: "S256",
  });
  return initialized;
}

export function login() {
  return keycloak.login({ redirectUri: callback() });
}

export function register() {
  return keycloak.register({ redirectUri: callback() });
}

export function changeAccount(action: AccountAction) {
  return keycloak.login({ action, redirectUri: callback() });
}

/** Back to the login form unless the login is at most 5 minutes old, the age DELETE /me accepts (US-05 D29). */
export function confirmIdentity() {
  return keycloak.login({ maxAge: 300, redirectUri: callback() });
}

/** Forgets the tokens here; for a session Keycloak has already ended. */
export function clearSession() {
  return keycloak.clearToken();
}

export function takeAccountAction() {
  const result = accountAction;
  accountAction = undefined;
  return result;
}

export function logout() {
  return keycloak.logout({ redirectUri: new URL("/", window.location.origin).href });
}

export function sessionSubject() {
  return keycloak.subject;
}

export function unavailable(error: unknown) {
  if (error instanceof TypeError || (error instanceof DOMException && error.name === "TimeoutError")) return true;
  const response = (error as { response?: Response } | null)?.response;
  return Boolean(response && (response.status >= 500 || response.status === 429 || response.status === 408));
}

// Keycloak rejects every waiter on the same refresh. Only the first one
// should clear the token and decide whether the read-only copy survives.
let ending: Promise<void> | undefined;
let lostConnection = false;
function endAfterRefreshFailure(error: unknown) {
  if (!ending) {
    lostConnection = unavailable(error);
    ending = keycloak.clearToken();
  }
  return ending;
}

export function onSessionEnd(callback: (offline: boolean) => void) {
  ending = undefined;
  lostConnection = false;
  let ended = false;
  keycloak.onAuthLogout = () => {
    if (ended) return;
    ended = true;
    callback(lostConnection);
  };
  keycloak.onTokenExpired = () => { void keycloak.updateToken(30).catch(endAfterRefreshFailure); };
  return () => {
    keycloak.onAuthLogout = undefined;
    keycloak.onTokenExpired = undefined;
  };
}

export async function apiFetch(path: `/api/v1/${string}`, init: RequestInit = {}) {
  const origin = new URL(gateway).origin;
  const target = new URL(path, origin);
  if (target.origin !== origin || !target.pathname.startsWith("/api/v1/")) {
    throw new Error("Invalid Farol API path");
  }
  if (!keycloak.authenticated) throw new Error("No active session");
  try {
    await keycloak.updateToken(30);
  } catch (error) {
    await endAfterRefreshFailure(error);
    throw error;
  }
  if (!keycloak.token) throw new Error("No active session");
  const headers = new Headers(init.headers);
  headers.set("Authorization", `Bearer ${keycloak.token}`);
  if (!headers.has("Accept")) headers.set("Accept", "application/json, application/problem+json");
  return fetch(target, { ...init, headers, credentials: "omit" });
}

export function diagnosticFetch(path: "/api/v1/status" | `/status/${string}`, signal: AbortSignal) {
  const target = new URL(path, gateway);
  return fetch(target, { signal, cache: "no-store", credentials: "omit" });
}
