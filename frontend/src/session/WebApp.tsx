import { useEffect, useState } from "react";
import { Icon } from "../farol/icon";
import Badges from "../operations/Badges";
import Invitation, { InvitationEntry, invitationEventId } from "../operations/Invitation";
import PlatformAdmin from "../operations/PlatformAdmin";
import SystemStatus from "../operations/SystemStatus";

import EventPage from "./EventPage";
import MembershipList from "./MembershipList";
import { apiFetch, initializeSession, login, logout, onSessionEnd } from "./client";
import { eventIdFromPath, isEventPath } from "./eventPath";
import type { Account } from "./client";
import "./session.css";
import "../operations/operations.css";

const redirectKey = "farol-post-login-path";
const navigation = [
  ["/", "Participante"], ["/staff", "Equipa"], ["/distintivos", "Distintivos"], ["/sistema", "Estado dos serviços"],
] as const;

function canReturnTo(path: string) {
  return navigation.some(([url]) => url === path)
    || path === "/administracao" || Boolean(eventIdFromPath(path) || invitationEventId(path));
}

const loginError = "Não foi possível iniciar sessão. Tenta novamente.";

export default function WebApp() {
  const [account, setAccount] = useState<Account>();
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [leaving, setLeaving] = useState(false);
  const pathname = window.location.pathname;
  const eventId = eventIdFromPath(pathname);
  const invitation = invitationEventId(pathname);
  const staff = pathname === "/staff" || new URLSearchParams(window.location.search).get("area") === "staff";
  const platformAdmin = account?.globalRoles.includes("FarolAdmin");

  useEffect(() => {
    const request = new AbortController();
    const unsubscribe = onSessionEnd(() => {
      request.abort();
      setAccount(undefined);
      setLoading(false);
    });
    async function restore() {
      try {
        if (await initializeSession()) {
          const response = await apiFetch("/api/v1/me", { signal: request.signal });
          if (!response.ok) throw new Error("Account request failed");
          const current: Account = await response.json();
          if (!request.signal.aborted) setAccount(current);
        }
      } catch {
        if (!request.signal.aborted) setError(loginError);
      } finally {
        if (!request.signal.aborted) {
          if (window.location.pathname === "/callback") {
            const target = sessionStorage.getItem(redirectKey);
            sessionStorage.removeItem(redirectKey);
            const returnPath = target && canReturnTo(target.split("?")[0]) ? target : "/";
            window.history.replaceState(null, "", returnPath);
          }
          setLoading(false);
        }
      }
    }
    void restore();
    return () => { request.abort(); unsubscribe(); };
  }, []);

  async function signIn() {
    setError("");
    try {
      if (canReturnTo(pathname)) sessionStorage.setItem(redirectKey, pathname + (invitation ? "" : window.location.search));
      await login();
    } catch { setError(loginError); }
  }

  async function signOut() {
    setLeaving(true);
    try {
      await logout();
    } catch {
      setLeaving(false);
      setError("Não foi possível terminar a sessão. Tenta novamente.");
    }
  }

  return <div className="member-app">
    <a className="skip" href="#conteudo">Saltar para o conteúdo</a>
    <header className="member-header">
      <a className="wordmark" href="/" aria-label="Farol, início">
        <span className="brand-symbol"><Icon name="mark" size={24}/></span> Farol
      </a>
      {account && <button type="button" onClick={() => void signOut()} disabled={leaving}>
        {leaving ? "A terminar sessão…" : "Terminar sessão"}
      </button>}
    </header>
    <main id="conteudo" className="member-main">
      {account ? <>
        <nav aria-label="Área" className="member-nav">
          {navigation.map(([path, label]) => <a key={path} href={path}
            aria-current={pathname === path ? "page" : undefined}>{label}</a>)}
          {platformAdmin && <a href="/administracao" aria-current={pathname === "/administracao" ? "page" : undefined}>
            Administração
          </a>}
        </nav>
        {invitation ? <Invitation key={invitation} eventId={invitation} />
          : eventId ? <EventPage key={eventId} eventId={eventId} staff={staff} userId={account.userId} />
          : pathname === "/administracao" ? platformAdmin ? <PlatformAdmin /> : <section className="member-card">
              <h1>Administração da plataforma</h1><p role="alert">Não tens acesso à administração da plataforma.</p>
            </section>
          : pathname === "/distintivos" ? <Badges />
          : pathname === "/sistema" ? <SystemStatus />
          : isEventPath(pathname) || pathname.startsWith("/join/") ? <section className="member-card">
              <a href="/" className="event-back">← Os meus eventos</a>
              <p role="alert">Este evento não está disponível.</p>
            </section>
          : <section className="member-card">
              <h1>{staff ? "Área da equipa" : "Área do participante"}</h1>
              <p>Sessão iniciada como <strong>{account.displayName}</strong>.</p>
              <MembershipList key={account.userId} staff={staff} />
              {!staff && <InvitationEntry />}
              {error && <p role="alert">{error}</p>}
            </section>}
      </> : <section className="member-card">
        <h1>Entrar no Farol</h1>
        {loading ? <p role="status">A verificar a sessão…</p> : <>
          {error && <p role="alert">{error}</p>}
          <button className="member-primary" type="button" onClick={() => void signIn()}>Iniciar sessão</button>
        </>}
      </section>}
    </main>
  </div>;
}
