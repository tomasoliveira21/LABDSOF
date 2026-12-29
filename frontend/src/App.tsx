import { useEffect, useLayoutEffect, useRef, useState } from "react";
import type { MouseEvent } from "react";
import { Icon } from "./farol/icon";
import { VenuePresentation } from "./farol/presentation";
import FriendLinkPage from "./friends/FriendLinkPage";
import Friends from "./friends/Friends";
import { friendCode } from "./friends/friendsView";
import Badges from "./operations/Badges";
import Invitation, { InvitationEntry } from "./operations/Invitation";
import PlatformAdmin from "./operations/PlatformAdmin";
import SystemStatus from "./operations/SystemStatus";
import { ApiError } from "./operations/api";
import { Feedback, Loading } from "./operations/ui";
import { useApi } from "./operations/useApi";
import OfflineEvent from "./session/OfflineEvent";
import { checkOwner, forgetEvent, offlineEvent } from "./session/weakNetwork";
import EventPage from "./session/EventPage";
import VenueMap from "./operations/VenueMap";
import VenueCheckIn from "./session/VenueCheckIn";
import { preloadVenue, type VenuePreload } from "./session/useVenue";
import { type ActiveScan, venueScan, visitEvent } from "./session/checkIn";
import MembershipList, { eventStatuses } from "./session/MembershipList";
import type { Membership } from "./session/MembershipList";
import DeleteAccount from "./session/DeleteAccount";
import { accountRefusal, deletedMessage } from "./session/accountDeletion";
import type { DeletionStep } from "./session/accountDeletion";
import { apiFetch, changeAccount, clearSession, confirmIdentity, initializeSession, login, logout, register, onSessionEnd, sessionSubject, unavailable, takeAccountAction } from "./session/client";
import { actionMessage } from "./session/accountActions";
import type { AccountAction } from "./session/accountActions";
import type { Account } from "./session/client";
import { canOpen, eventIdFromPath, isEventPath } from "./session/eventPath";
import { adminLink, canReturnTo, invitationEventId, isFriendLinkPath, navigation, postLoginPath, returnPath } from "./session/routes";
import { participantViews, staffViews, viewFromSearch } from "./session/eventViews";
import type { EventView } from "./session/eventViews";
import "./session/session.css";
import "./operations/operations.css";

const redirectKey = "farol-post-login-path";
// The account whose deletion waits for a fresh login (its user id), and a deletion whose message waits for the logout
const confirmDeletionKey = "farol-confirm-deletion";
const deletedKey = "farol-account-deleted";
const registerError = "Não foi possível abrir o registo. Tenta novamente.";
const accountError = "Não foi possível concluir a alteração. Tenta novamente.";
const loginError = "Não foi possível iniciar sessão. Tenta novamente.";

function takeStored(key: string) {
  const value = sessionStorage.getItem(key);
  sessionStorage.removeItem(key);
  return value;
}

export default function App() {
  const [offline, setOffline] = useState<ReturnType<typeof offlineEvent>>();
  const [account, setAccount] = useState<Account>();
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [leaving, setLeaving] = useState(false);
  // Keycloak still has a session, but its account is being deleted (US-05 D30)
  const [pendingDeletion, setPendingDeletion] = useState(false);
  const [deleting, setDeleting] = useState<"asked" | "again">();
  const deleteButton = useRef<HTMLButtonElement>(null);
  const [location, setLocation] = useState(() => new URL(window.location.href));
  const { pathname, search } = location;
  const view = viewFromSearch(search);
  const invitation = invitationEventId(pathname);
  const explicitEvent = eventIdFromPath(pathname);
  const [preload, setPreload] = useState<VenuePreload>();
  const [scan, setScan] = useState<ActiveScan>();
  const home = pathname === "/";
  const platformAdmin = account?.globalRoles.includes("FarolAdmin");
  const memberships = useApi<Membership[]>(account ? "/api/v1/me/memberships" : undefined);
  const openEvents = (memberships.data ?? []).filter(canOpen);
  const membership = explicitEvent ? memberships.data?.find(event => event.eventId === explicitEvent)
    : home && openEvents.length === 1 ? openEvents[0] : undefined;
  const teamMember = membership?.role === "EventAdmin" || Boolean(membership?.teamIds.length);
  const operationalView = Object.hasOwn(staffViews, view);
  const links = platformAdmin ? [...navigation, adminLink] : navigation;

  useLayoutEffect(() => {
    const visit = visitEvent(location, account?.userId, scan);
    if (visit.location !== location) {
      // Consume the fragment before a profile edit or a new login can save it as a return address.
      window.history.replaceState(window.history.state, "", visit.location.href);
      setLocation(visit.location);
    }
    if (visit.scan !== scan) setScan(visit.scan);
  }, [location, account?.userId, scan]);

  useEffect(() => {
    const request = new AbortController();
    const unsubscribe = onSessionEnd(lostConnection => {
      if (lostConnection) setOffline(offlineEvent(window.location.pathname));
      else forgetEvent();
      request.abort();
      setAccount(undefined);
      setPendingDeletion(false);
      setLoading(false);
    });
    async function restore() {
      const deleted = takeStored(deletedKey);
      const confirming = takeStored(confirmDeletionKey);
      try {
        if (await initializeSession()) {
          checkOwner(sessionSubject());
          // The gateway authorises each map read. Start it alongside /me on a
          // venue scan, then hand it to the matching participant page once.
          const qr = venueScan(new URL(window.location.href));
          if (qr?.venueCode && !request.signal.aborted && !offlineEvent(window.location.pathname)?.venue?.image) {
            setPreload(preloadVenue(qr.eventId, request.signal));
          }
          const response = await apiFetch("/api/v1/me", {
            signal: AbortSignal.any([request.signal, AbortSignal.timeout(15_000)]),
          });
          if (!response.ok) {
            if (unavailable({ response })) throw new ApiError(response);
            forgetEvent();
            const refusal = accountRefusal(response.status, await response.json().catch(() => undefined));
            if (!refusal) throw new Error("Account request failed");
            if (!request.signal.aborted) {
              setNotice(refusal);
              setPendingDeletion(true);
            }
            return;
          }
          const current: Account = await response.json();
          if (!request.signal.aborted) {
            checkOwner(current.userId);
            setAccount(current);
            // Another account may have logged in instead: the confirmation is only for the one that asked
            if (confirming === current.userId) setDeleting("again");
          }
        } else {
          forgetEvent();
          if (deleted && !request.signal.aborted) setNotice(deletedMessage);
        }
        const result = takeAccountAction();
        const message = result && actionMessage(result.status, result.action);
        if (message && !request.signal.aborted) {
          if (message.error) setError(message.text); else setNotice(message.text);
        }
      } catch (failure) {
        if (!request.signal.aborted) {
          if (unavailable(failure)) setOffline(offlineEvent(window.location.pathname));
          else forgetEvent();
          setError(loginError);
        }
      } finally {
        if (!request.signal.aborted) {
          if (window.location.pathname === "/callback") {
            const target = sessionStorage.getItem(redirectKey);
            sessionStorage.removeItem(redirectKey);
            window.history.replaceState(null, "", postLoginPath(target));
            setLocation(new URL(window.location.href));
          }
          setLoading(false);
        }
      }
    }
    void restore();
    function restoreLocation() {
      setDeleting(undefined);
      setLocation(new URL(window.location.href));
    }
    window.addEventListener("popstate", restoreLocation);
    window.addEventListener("hashchange", restoreLocation);
    return () => {
      request.abort();
      unsubscribe();
      window.removeEventListener("popstate", restoreLocation);
      window.removeEventListener("hashchange", restoreLocation);
    };
  }, []);

  function followInternalLink(event: MouseEvent<HTMLDivElement>) {
    if (event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
    if (!(event.target instanceof Element)) return;
    const link = event.target.closest("a[href]");
    if (!(link instanceof HTMLAnchorElement) || link.hasAttribute("download")
        || (link.target && link.target !== "_self")) return;

    const destination = new URL(link.href);
    if (destination.origin !== location.origin || destination.hash || !canReturnTo(destination.pathname)) return;

    event.preventDefault();
    if (destination.href === window.location.href) return;
    window.history.pushState(null, "", destination);
    // The line after a return from Keycloak belongs to the page it came back to
    setNotice("");
    setDeleting(undefined);
    setLocation(destination);
    window.scrollTo(0, 0);
  }

  /** Following the link would replace the fragment, where a friend's link keeps its code (US-61 D9). */
  function skipToContent(event: MouseEvent<HTMLAnchorElement>) {
    event.preventDefault();
    document.getElementById("conteudo")?.focus();
  }

  /** What the login comes back to, when it can. */
  function rememberPage() {
    const target = returnPath(location);
    if (target) sessionStorage.setItem(redirectKey, target);
  }

  function changeView(next: EventView) {
    if (next === view) return;
    const url = new URL(window.location.href);
    url.searchParams.delete("area");
    url.searchParams.set("view", next);
    window.history.pushState(null, "", url);
    setNotice("");
    setLocation(url);
  }

  async function signIn() {
    setError("");
    try {
      rememberPage();
      await login();
    } catch { setError(loginError); }
  }

  async function signUp() {
    setError("");
    try {
      rememberPage();
      await register();
    } catch { setError(registerError); }
  }

  async function changeAccountPage(action: AccountAction) {
    setError("");
    setNotice("");
    try {
      rememberPage();
      await changeAccount(action);
    } catch { setError(accountError); }
  }

  async function signOut() {
    forgetEvent();
    setLeaving(true);
    try {
      await logout();
    } catch {
      setLeaving(false);
      setError("Não foi possível terminar a sessão. Tenta novamente.");
    }
  }

  async function confirmDeletion() {
    if (!account) return;
    sessionStorage.setItem(redirectKey, pathname + search);
    sessionStorage.setItem(confirmDeletionKey, account.userId);
    try {
      await confirmIdentity();
    } catch (failure) {
      sessionStorage.removeItem(confirmDeletionKey);
      throw failure;
    }
  }

  /** The account is gone whatever happens here, so a failed logout still ends the session in this tab. */
  async function leaveDeletedAccount({ endKeycloakSession }: DeletionStep & { kind: "deleted" }) {
    forgetEvent();
    if (endKeycloakSession) {
      sessionStorage.setItem(deletedKey, "1");
      try {
        await logout();
        return;
      } catch {
        sessionStorage.removeItem(deletedKey);
      }
    }
    await clearSession();
    setDeleting(undefined);
    setError("");
    setNotice(deletedMessage);
    window.history.replaceState(null, "", "/");
    setLocation(new URL(window.location.href));
  }

  useEffect(() => {
    if (loading || offline || !account || memberships.loading || membership) return;
    if (memberships.error && !memberships.forbidden) setOffline(offlineEvent(pathname));
    else forgetEvent();
  }, [loading, offline, account, memberships.loading, memberships.error, memberships.forbidden, membership, pathname]);

  useEffect(() => {
    if (!preload || loading || memberships.loading) return;
    if (membership?.eventId !== preload.eventId || offline || leaving) preload.cancel();
    setPreload(undefined);
  }, [preload, loading, memberships.loading, membership?.eventId, offline, leaving]);

  if (offline) return <OfflineEvent copy={offline} />;
  if ((loading || memberships.loading) && (venueScan(location)?.venueCode || scan?.venueCode)) {
    const saved = offlineEvent(pathname);
    if (saved?.venue?.image) return <main className="app workspace offline-event">
      <p role="status">Mapa guardado. A verificar a sessão…</p>
      <VenueMap eventId={saved.eventId} current={{ data: saved.venue }} />
    </main>;
    return <main className="app workspace"><Loading>A abrir o mapa do recinto…</Loading></main>;
  }

  const eventNavigation = Object.entries(operationalView ? staffViews : participantViews);
  const eventName = membership?.eventName;

  return <div className={`app${account ? " app-signed" : ""}`} onClick={followInternalLink}>
    <a className="skip" href="#conteudo" onClick={skipToContent}>Saltar para o conteúdo</a>
    <header className="topbar">
      <a className="wordmark" href="/" aria-label="Farol, início">
        <span className="brand-symbol"><Icon name="mark" size={24} /></span><span>Farol</span>
      </a>
      {eventName && <div className="header-event"><span className="top-divider" /><Icon name="pin" size={17} /><span>{eventName}</span></div>}
      <div className="session-control">
        {account && <div className="live-session">
          {membership && (teamMember || operationalView) && <label className="role-picker">
            <Icon name={view === "field" ? "shield" : operationalView ? "monitor" : "user"} size={18} />
            <select aria-label="Área do evento" value={operationalView ? view : "map"}
              onChange={event => changeView(event.target.value as EventView)}>
              <option value="map">Participante</option>
              {Object.entries(staffViews).map(([id, item]) => <option value={id} key={id}>{item.title}</option>)}
            </select>
            <Icon name="chevron" size={16} />
          </label>}
          <button type="button" className="live-mobile-sign-out" aria-label="Terminar sessão" disabled={leaving}
            onClick={() => void signOut()}><Icon name="logout" size={19} /></button>
        </div>}
      </div>
    </header>

    {!account ? <main className="welcome" id="conteudo" tabIndex={-1}>
      <div className="welcome-copy">
        <div className="welcome-context"><Icon name="pin" size={17} /> Farol</div>
        <h1>Encontra o teu<br /> rumo no recinto.</h1>
        <p>Vê o mapa, consulta os transportes e pede ajuda à equipa do evento.</p>
        {loading ? <Loading>A verificar a sessão…</Loading> : <>
          <Feedback error={error} notice={notice} />
          <div className="welcome-actions">
            {/* Another login would come back to the same account while Keycloak has its session */}
            {pendingDeletion ? <button className="sign-in" type="button" disabled={leaving} onClick={() => void signOut()}>
              {leaving ? "A terminar sessão…" : "Terminar sessão"} <Icon name="logout" />
            </button> : <>
              <button className="sign-in" type="button" onClick={() => void signIn()}>Iniciar sessão <Icon name="arrow-right" /></button>
              <button className="sign-up" type="button" onClick={() => void signUp()}>Criar conta</button>
            </>}
          </div>
        </>}
      </div>
      <VenuePresentation welcome />
    </main> : <div className="shell">
      <aside className="rail">
        <div className="rail-main">
          {membership && <div className="event-box">
            <span className="event-icon"><Icon name="music" size={21} /></span>
            <div><strong>{eventName ?? "Evento"}</strong><small>{membership.eventStatus ? eventStatuses[membership.eventStatus] : "A carregar…"}</small></div>
          </div>}
          {membership && <nav className="rail-nav" aria-label="Navegação do evento">
            {eventNavigation.map(([id, item]) => <button key={id} type="button" aria-current={id === view ? "page" : undefined}
              onClick={() => changeView(id as EventView)}><Icon name={item.icon} size={19} /><span>{item.title}</span></button>)}
          </nav>}
          <nav className="rail-nav live-general-nav" aria-label="Navegação principal">
            {links.map(link => <a href={link.path} key={link.path} aria-current={pathname === link.path ? "page" : undefined}>
              <Icon name={link.icon} size={19} /><span>{link.title}</span>
            </a>)}
          </nav>
        </div>
        <div className="rail-foot">
          <div><Icon name="user" size={16} /><span>{account.displayName}</span></div>
          <button type="button" onClick={() => void changeAccountPage("UPDATE_PROFILE")}>
            Editar perfil
          </button>
          <button type="button" onClick={() => void changeAccountPage("UPDATE_PASSWORD")}>
            Alterar palavra-passe
          </button>
          <button type="button" disabled={leaving} onClick={() => void signOut()}>
            <Icon name="logout" size={17} /> {leaving ? "A terminar sessão…" : "Terminar sessão"}
          </button>
        </div>
      </aside>

      <main id="conteudo" tabIndex={-1} className={`workspace role-${operationalView ? view : "participant"}`}>
        <nav className="live-mobile-links" aria-label="Acessos rápidos">
          {links.map(link => <a href={link.path} key={link.path} aria-current={pathname === link.path ? "page" : undefined}>{link.title}</a>)}
        </nav>
        <Feedback error={error} notice={notice} />
        {scan && scan.userId === account.userId && scan.eventId === explicitEvent && membership &&
          <VenueCheckIn key={scan.sequence} eventId={scan.eventId} venueCode={scan.venueCode} />}
        {invitation ? <Invitation key={invitation} eventId={invitation} />
          : leaving ? <Loading>A terminar sessão…</Loading>
          : membership ? <EventPage key={`${account.userId}/${membership.eventId}`} membership={membership} home={home} view={view} userId={account.userId}
              preload={preload?.eventId === membership.eventId ? preload : undefined}
              onView={changeView} onEventChange={memberships.refresh} />
          : pathname === adminLink.path ? platformAdmin ? <PlatformAdmin /> : <section className="member-card">
              <h1>Administração da plataforma</h1><p role="alert">Não tens acesso à administração da plataforma.</p>
            </section>
          : pathname === "/amigos" ? <Friends key={account.userId} />
          : isFriendLinkPath(pathname)
            ? <FriendLinkPage key={account.userId + location.hash} code={friendCode(location.hash)} />
          : pathname === "/distintivos" ? <Badges key={account.userId} memberships={memberships} />
          : pathname === "/sistema" ? <SystemStatus />
          : isEventPath(pathname) || pathname.startsWith("/join/") ? <section className="member-card">
              <a href="/eventos" className="event-back">← Os meus eventos</a>
              {memberships.loading ? <Loading>A carregar o evento…</Loading>
                : memberships.error ? <Feedback error={memberships.error} retry={memberships.refresh} />
                : <p role="alert">Este evento não está disponível.</p>}
            </section>
          : <section className="member-card">
              <h1>{pathname === "/staff" ? "Área da equipa" : "Área do participante"}</h1>
              <p>Sessão iniciada como <strong>{account.displayName}</strong>.</p>
              <div className="account-actions">
                <button type="button" onClick={() => void changeAccountPage("UPDATE_PROFILE")}>Editar perfil</button>
                <button type="button" onClick={() => void changeAccountPage("UPDATE_PASSWORD")}>Alterar palavra-passe</button>
                <a className="live-quiet badge-link" href="/distintivos">Preferências de distintivos</a>
                <button type="button" ref={deleteButton} aria-expanded={Boolean(deleting)} onClick={() => {
                  setNotice("");
                  setDeleting(current => current ?? "asked");
                }}>Eliminar conta</button>
              </div>
              {deleting && <DeleteAccount again={deleting === "again"} onCancel={() => {
                setDeleting(undefined);
                deleteButton.current?.focus();
              }} onDeleted={leaveDeletedAccount} onConfirmIdentity={confirmDeletion} />}
              {memberships.loading && <Loading>A carregar os teus eventos…</Loading>}
              <Feedback error={memberships.error} retry={memberships.refresh} />
              {memberships.data && <MembershipList events={memberships.data} staff={pathname === "/staff"} />}
              {pathname !== "/staff" && <InvitationEntry />}
            </section>}
      </main>
      {membership && <nav className="mobile-nav live-event-nav" aria-label="Áreas do evento">
        {eventNavigation.map(([id, item]) => <button type="button" key={id} aria-current={id === view ? "page" : undefined}
          onClick={() => changeView(id as EventView)}><Icon name={item.icon} size={20} /><span>{item.title}</span></button>)}
      </nav>}
    </div>}
  </div>;
}
