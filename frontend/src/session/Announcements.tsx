import { Activity, useEffect, useState } from "react";
import { Icon } from "../farol/icon";
import { ApiError, errorMessage, eventApi, jsonApi, writeApi } from "../operations/api";
import type { ApiPath } from "../operations/api";
import { formatTime } from "../operations/labels";
import { dataTime } from "../transport/busView";
import { Feedback, Loading } from "../operations/ui";
import { useAction } from "../operations/useApi";
import { accessDenied, announcementBody, bannerItems, changeWarning, editBody, feedPath, localExpiry, mergeFeed } from "./announcementFeed";
import type { Announcement, AnnouncementFeed } from "./announcementFeed";
import { offlineNotices, type Notices } from "./weakNetwork";
import { startVisiblePolling } from "./polling";

export function useAnnouncements(eventId: string, enabled: boolean, online: boolean, initial?: Notices) {
  const path = `${eventApi(eventId)}/announcements` as const;
  const [denied, setDenied] = useState(false);
  const [feed, setFeed] = useState<AnnouncementFeed & {
    banners: Announcement[]; received: number; saved: number;
  } | undefined>(() => {
    if (!initial) return;
    const items = offlineNotices(initial, Date.now());
    return { ...initial, items, banners: items.slice(0, 1), canPublish: false, cursor: "",
      received: performance.now() - Math.max(0, Date.now() - initial.saved) };
  });
  const [error, setError] = useState("");
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    if (!enabled || !online) return;
    let cursor: string | undefined;
    let items: Announcement[] = [];
    const stop = startVisiblePolling(async signal => {
      try {
        const update = await jsonApi<AnnouncementFeed>(feedPath(path, cursor), {
          signal: AbortSignal.any([signal, AbortSignal.timeout(15_000)]), cache: "no-store",
        });
        if (signal.aborted) return;
        items = mergeFeed(items, update);
        const banners = bannerItems(items, update.items, cursor === undefined);
        cursor = update.cursor;
        setFeed({ ...update, items, banners, received: performance.now(), saved: Date.now() });
        setDenied(false);
        setError("");
      } catch (failure) {
        if (signal.aborted) return;
        const response = failure instanceof ApiError ? failure.response : undefined;
        if (response && accessDenied(response.status)) {
          stop();
          setDenied(true);
          setFeed(undefined);
        }
        setError(errorMessage(failure));
        return response;
      }
    });
    return stop;
  }, [path, revision, enabled, online]);

  // Hide a notice at its deadline even if the next poll is delayed. Use elapsed time so a
  // participant's incorrectly set clock cannot extend a notice beyond its server expiry.
  useEffect(() => {
    if (!feed) return;
    const deadline = feed.items.reduce((time, item) =>
      item.expiresAt ? Math.min(time, Date.parse(item.expiresAt)) : time, Infinity);
    if (!Number.isFinite(deadline)) return;
    const remaining = deadline - Date.parse(feed.serverTime) - (performance.now() - feed.received);
    if (remaining > 2_147_483_647) return;
    const timer = window.setTimeout(() => {
      const active = (item: Announcement) => !item.expiresAt || Date.parse(item.expiresAt) > deadline;
      const items = feed.items.filter(active);
      const banners = feed.banners.filter(active);
      setFeed(current => current === feed
        ? { ...feed, items, banners: banners.length ? banners : items.slice(0, 1) }
        : current);
    }, Math.max(0, Math.ceil(remaining)));
    return () => window.clearTimeout(timer);
  }, [feed]);

  return { path, feed, error, denied, refresh: () => setRevision(n => n + 1) };
}

async function writeNotice(path: ApiPath, method: "POST" | "PATCH" | "DELETE", body?: unknown) {
  try {
    await writeApi(path, method, body);
    return "saved";
  } catch (failure) {
    if (method !== "POST" && failure instanceof ApiError && failure.response.status === 404) {
      return "inactive";
    }
    if (failure instanceof ApiError && failure.response.status === 400) {
      throw new ApiError(failure.response, "Verifica a mensagem e usa uma data futura para o fim do aviso.");
    }
    if (failure instanceof ApiError && failure.response.status === 409) {
      throw new ApiError(failure.response, method === "POST" ? "O evento já não aceita alterações."
        : "O aviso mudou ou o evento já não aceita alterações. Verifica a lista antes de continuar.");
    }
    throw failure;
  }
}

type NoticeActions = { path: ApiPath; canPublish: boolean; done: (notice: string) => void };

function PublishAnnouncement({ path, done, canPublish }: NoticeActions) {
  const [message, setMessage] = useState("");
  const [expiry, setExpiry] = useState("");
  const action = useAction();

  // A background poll can revoke the grant while a request is in flight. Preserve the
  // local draft and result until the user can tell what happened to the publication.
  if (!canPublish && !message && !action.error) return null;

  async function publish() {
    if (!canPublish) return;
    const sent = await action.run(() => writeNotice(path, "POST", announcementBody(message, expiry)));
    if (sent) {
      setMessage("");
      setExpiry("");
      done("Aviso publicado.");
    }
  }

  return <section className="member-card">
    <h2>Novo aviso</h2>
    {!canPublish && message && !action.error && !action.busy &&
      <p role="status">Já não podes publicar neste evento. Podes copiar a mensagem abaixo.</p>}
    <form className="member-ops-form" onSubmit={event => { event.preventDefault(); void publish(); }}>
      <label>Mensagem para os participantes
        <textarea required maxLength={500} rows={3} value={message} disabled={action.busy}
          placeholder="Ex. A entrada 3 está fechada. Usa a entrada 1."
          onChange={event => setMessage(event.target.value)} />
      </label>
      <label>Mostrar até (opcional)
        <input type="datetime-local" value={expiry} disabled={action.busy}
          onChange={event => setExpiry(event.target.value)} />
      </label>
      <button className="member-primary" type="submit" disabled={!canPublish || action.busy || !message.trim()}>
        {action.busy ? "A publicar…" : "Publicar aviso"}
      </button>
    </form>
    <Feedback error={action.error ? `Aviso não publicado. ${action.error}` : undefined} />
  </section>;
}

function NoticeTime({ item }: { item: Announcement }) {
  return <small>Publicado em <time dateTime={item.publishedAt}>{formatTime.format(new Date(item.publishedAt))}</time>
    {item.editedAt && <> · Editado em <time dateTime={item.editedAt}>{formatTime.format(new Date(item.editedAt))}</time></>}
    {item.expiresAt && <> · Até <time dateTime={item.expiresAt}>{formatTime.format(new Date(item.expiresAt))}</time></>}
  </small>;
}

type PendingChange = { item: Announcement; mode: "edit" | "remove" };

function ChangeForm({ path, item, current, canPublish, done, mode, close, refresh }: NoticeActions & PendingChange & {
  current?: Announcement; close: () => void; refresh: () => void;
}) {
  const [message, setMessage] = useState(item.message);
  const [expiry, setExpiry] = useState(localExpiry(item.expiresAt));
  const action = useAction();
  const [inactive, setInactive] = useState(false);
  const editing = mode === "edit";
  const warning = changeWarning(canPublish, item, current);
  const disabled = action.busy || Boolean(warning) || (editing && !message.trim());

  async function submit() {
    if (disabled) return;
    const target = `${path}/${item.announcementId}?version=${item.version}` as const;
    const success = await action.run(async () => {
      const result = editing
        ? await writeNotice(target, "PATCH", editBody(item, message, expiry))
        : await writeNotice(target, "DELETE");
      if (result === "inactive" && editing) {
        setInactive(true);
        refresh();
        return;
      }
      close();
      if (result === "inactive") done("Este aviso já não está ativo.");
      else done(editing ? "Aviso atualizado." : "Aviso removido.");
    });
    if (!success) refresh();
  }

  if (inactive) return <section className="member-card member-ops-form">
    <p role="alert">Este aviso já não está ativo. Podes copiar a mensagem antes de fechar.</p>
    <label>Mensagem não guardada
      <textarea readOnly rows={3} value={message} />
    </label>
    <button type="button" className="live-quiet" onClick={close}>Fechar</button>
  </section>;

  return <form className="member-card member-ops-form" onSubmit={event => { event.preventDefault(); void submit(); }}>
    {editing ? <>
      <label>Editar mensagem
        <textarea autoFocus required maxLength={500} rows={3} value={message} disabled={action.busy}
          onChange={event => setMessage(event.target.value)} />
      </label>
      <label>Alterar fim do aviso (opcional)
        <input type="datetime-local" value={expiry} disabled={action.busy} onChange={event => setExpiry(event.target.value)} />
      </label>
    </> : <p className="member-ops-description">Remover este aviso para todos os participantes? «{item.message}»</p>}
    {warning && <p role="alert">{warning}{editing && " Podes copiar a mensagem antes de cancelar."}</p>}
    <div className="notice-actions">
      <button type="submit" className={editing ? "member-primary" : "member-ops-danger"} disabled={disabled}>
        {editing ? "Guardar alterações" : "Confirmar remoção"}
      </button>
      <button type="button" className="live-quiet" autoFocus={!editing} disabled={action.busy} onClick={close}>Cancelar</button>
    </div>
    <Feedback error={warning ? undefined : action.error} />
  </form>;
}

export default function Announcements({ announcements, expanded, open, online }: {
  announcements: ReturnType<typeof useAnnouncements>; expanded: boolean; open: () => void; online: boolean;
}) {
  const { path, feed, error, refresh } = announcements;
  const latest = feed?.items[0];
  const [pending, setPending] = useState<PendingChange>();
  const [notice, setNotice] = useState("");

  useEffect(() => {
    if (!notice) return;
    const timeout = window.setTimeout(() => setNotice(""), 5000);
    return () => window.clearTimeout(timeout);
  }, [notice]);

  function changed(result: string) {
    setNotice(result);
    refresh();
  }

  const banners = !expanded && <div aria-live="polite">
    {feed?.banners.map(item => <button key={item.announcementId} type="button" className="announcement-banner" onClick={open}>
      <Icon name="bell" size={20} />
      <span className="member-ops-description"><NoticeTime item={item} />{item.message}</span>
      <span>Ver avisos</span>
    </button>)}
    {error && <p className="live-map-empty">Não foi possível atualizar os avisos.</p>}
  </div>;

  const notices = <div className="announcements">
    <PublishAnnouncement path={path} done={changed} canPublish={Boolean(feed?.canPublish)} />
    {online && !feed && !error && <Loading>A carregar avisos…</Loading>}
    <Feedback error={error} notice={notice} retry={refresh} />
    {pending && <ChangeForm {...pending} path={path} canPublish={Boolean(feed?.canPublish)}
      current={feed?.items.find(item => item.announcementId === pending.item.announcementId)}
      done={changed} refresh={refresh} close={() => setPending(undefined)} />}
    <div aria-live="polite" className="information-list">
      {feed && !latest && <article><span className="information-icon"><Icon name="bell" /></span>
        <div><h2>Sem avisos ativos</h2><p>Os novos avisos aparecem aqui automaticamente.</p></div>
      </article>}
      {feed?.items.map(item => <article key={item.announcementId}>
        <span className="information-icon"><Icon name="bell" /></span>
        <div className="member-ops-description">
          <NoticeTime item={item} /><p>{item.message}</p>
          {feed.canPublish && !pending && <div className="notice-actions">
            <button type="button" className="live-quiet" onClick={() => setPending({ item, mode: "edit" })}>Editar</button>
            <button type="button" className="live-quiet" onClick={() => setPending({ item, mode: "remove" })}>Remover</button>
          </div>}
        </div>
      </article>)}
    </div>
  </div>;

  // Keep the draft mounted when the editor switches to the map to check a location.
  return <>
    {feed && (expanded || !online || error) && <p className="data-time" role="status">
      Avisos · {dataTime(feed.serverTime, new Date())}
    </p>}
    {!online && !feed && <p className="data-time">Sem avisos guardados.</p>}
    {banners}
    {(expanded || pending) && <Activity mode={expanded ? "visible" : "hidden"}>{notices}</Activity>}
  </>;
}
