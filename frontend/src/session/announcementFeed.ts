export type Announcement = {
  announcementId: string; message: string; publishedAt: string; expiresAt?: string; editedAt?: string; version: number;
};
export type AnnouncementFeed = {
  serverTime: string; cursor: string; canPublish: boolean; items: Announcement[]; removedIds?: string[];
};

export function mergeFeed(previous: Announcement[], update: AnnouncementFeed): Announcement[] {
  // Replace edits in place. Only new publications go ahead of the existing list.
  const incoming = new Map(update.items.map(item => [item.announcementId, item]));
  const existing = previous.map(item => {
    const replacement = incoming.get(item.announcementId);
    incoming.delete(item.announcementId);
    return replacement ?? item;
  });
  const removed = new Set(update.removedIds);
  const now = Date.parse(update.serverTime);
  return [...incoming.values(), ...existing].filter(item => !removed.has(item.announcementId)
    && (!item.expiresAt || Date.parse(item.expiresAt) > now));
}

// Keep the newest publication visible alongside any corrections for this poll.
export function bannerItems(items: Announcement[], incoming: Announcement[], initial: boolean) {
  if (initial || !incoming.length) return items.slice(0, 1);
  const changed = new Set(incoming.map(item => item.announcementId));
  return items.filter((item, index) => index === 0 || changed.has(item.announcementId));
}

export function announcementBody(message: string, localExpiry: string) {
  return { message: message.trim(), expiresAt: localExpiry ? new Date(localExpiry).toISOString() : undefined };
}

// A datetime-local field shows wall time. Leave the exact server instant untouched until the user edits it.
export function localExpiry(expiresAt?: string) {
  if (!expiresAt) return "";
  const time = new Date(expiresAt);
  return new Date(time.getTime() - time.getTimezoneOffset() * 60_000).toISOString().slice(0, 16);
}

export function changeWarning(canPublish: boolean, original: Announcement, current?: Announcement) {
  if (!canPublish) return "Já não podes alterar avisos neste evento.";
  if (!current) return "Este aviso já não está ativo.";
  if (current.version !== original.version) return "Este aviso foi alterado. Cancela e volta a abrir para usar a versão mais recente.";
  return "";
}

export function editBody(item: Announcement, message: string, expiry: string) {
  const text = message.trim();
  if (expiry === localExpiry(item.expiresAt)) return { message: text };
  return expiry ? announcementBody(text, expiry) : { message: text, clearExpiry: true };
}

export function feedPath(path: `/api/v1/${string}`, cursor?: string): `/api/v1/${string}` {
  return cursor === undefined ? path : `${path}?after=${encodeURIComponent(cursor)}`;
}

export function accessDenied(status: number) {
  return status === 401 || status === 403 || status === 404;
}
