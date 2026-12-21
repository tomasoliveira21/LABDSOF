import { useEffect, useState } from "react";
import { Icon } from "../farol/icon";
import { ApiError, errorMessage, eventApi, jsonApi, writeApi } from "../operations/api";
import type { ApiPath } from "../operations/api";
import { formatTime } from "../operations/labels";
import { Feedback, Loading } from "../operations/ui";
import { useAction } from "../operations/useApi";
import { accessDenied, announcementBody, bannerItems, feedPath, mergeFeed } from "./announcementFeed";
import type { Announcement, AnnouncementFeed } from "./announcementFeed";
import { startVisiblePolling } from "./polling";

function useAnnouncements(path: ApiPath) {
  const [feed, setFeed] = useState<AnnouncementFeed & { banners: Announcement[]; received: number }>();
  const [error, setError] = useState("");
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    let cursor: string | undefined;
    let items: Announcement[] = [];
    const stop = startVisiblePolling(async signal => {
      try {
        const update = await jsonApi<AnnouncementFeed>(feedPath(path, cursor), { signal, cache: "no-store" });
        if (signal.aborted) return;
        items = mergeFeed(items, update);
        const banners = bannerItems(items, update.items.length, cursor === undefined);
        cursor = update.cursor;
        setFeed({ ...update, items, banners, received: performance.now() });
        setError("");
      } catch (failure) {
        if (signal.aborted) return;
        const response = failure instanceof ApiError ? failure.response : undefined;
        if (response && accessDenied(response.status)) {
          stop();
          setFeed(undefined);
        }
        setError(errorMessage(failure));
        return response;
      }
    });
    return stop;
  }, [path, revision]);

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

  return { feed, error, refresh: () => setRevision(n => n + 1) };
}

function PublishAnnouncement({ path, refresh, canPublish }: {
  path: ApiPath; refresh: () => void; canPublish: boolean;
}) {
  const [message, setMessage] = useState("");
  const [expiry, setExpiry] = useState("");
  const action = useAction();

  // A background poll can revoke the grant while a request is in flight. Preserve the
  // local draft and result until the user can tell what happened to the publication.
  if (!canPublish && !message && !action.error && !action.notice) return null;

  async function publish() {
    if (!canPublish) return;
    const sent = await action.run(async () => {
      try {
        await writeApi(path, "POST", announcementBody(message, expiry));
      } catch (failure) {
        if (failure instanceof ApiError && failure.response.status === 400) {
          throw new ApiError(failure.response, "Verifica a mensagem e usa uma data futura para o fim do aviso.");
        }
        if (failure instanceof ApiError && failure.response.status === 409) {
          throw new ApiError(failure.response, "O evento já não aceita novos avisos.");
        }
        throw failure;
      }
    }, "Aviso publicado.");
    if (sent) {
      setMessage("");
      setExpiry("");
      refresh();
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
    <Feedback error={action.error ? `Aviso não publicado. ${action.error}` : undefined} notice={action.notice} />
  </section>;
}

function NoticeTime({ item }: { item: Announcement }) {
  return <small>Publicado em <time dateTime={item.publishedAt}>{formatTime.format(new Date(item.publishedAt))}</time>
    {item.expiresAt && <> · Até <time dateTime={item.expiresAt}>{formatTime.format(new Date(item.expiresAt))}</time></>}
  </small>;
}

export default function Announcements({ eventId, expanded, open }: {
  eventId: string; expanded: boolean; open: () => void;
}) {
  const path = `${eventApi(eventId)}/announcements` as const;
  const { feed, error, refresh } = useAnnouncements(path);
  const latest = feed?.items[0];

  if (!expanded) return <div aria-live="polite">
    {feed?.banners.map(item => <button key={item.announcementId} type="button" className="announcement-banner" onClick={open}>
      <Icon name="bell" size={20} />
      <span className="member-ops-description"><NoticeTime item={item} />{item.message}</span>
      <span>Ver avisos</span>
    </button>)}
    {error && <p className="live-map-empty">Não foi possível atualizar os avisos.</p>}
  </div>;

  return <div className="announcements">
    <PublishAnnouncement path={path} refresh={refresh} canPublish={Boolean(feed?.canPublish)} />
    {!feed && !error && <Loading>A carregar avisos…</Loading>}
    <Feedback error={error} retry={refresh} />
    <div aria-live="polite" className="information-list">
      {feed && !latest && <article><span className="information-icon"><Icon name="bell" /></span>
        <div><h2>Sem avisos ativos</h2><p>Os novos avisos aparecem aqui automaticamente.</p></div>
      </article>}
      {feed?.items.map(item => <article key={item.announcementId}>
        <span className="information-icon"><Icon name="bell" /></span>
        <div className="member-ops-description"><NoticeTime item={item} /><p>{item.message}</p></div>
      </article>)}
    </div>
  </div>;
}
