export type Announcement = { announcementId: string; message: string; publishedAt: string; expiresAt?: string; editedAt?: string };
type Change = Announcement | { announcementId: string; removed: true };
export type AnnouncementFeed = { serverTime: string; cursor: string; canPublish: boolean; items: Change[] };

export function isNotice(item: Change): item is Announcement {
  return !("removed" in item && item.removed);
}

export function mergeFeed(previous: Announcement[], update: AnnouncementFeed): Announcement[] {
  // The server orders by change position even if the wall clock moved backwards.
  const incoming = new Set(update.items.map(item => item.announcementId));
  const now = Date.parse(update.serverTime);
  const visible = update.items.filter(isNotice);
  return [...visible, ...previous.filter(item => !incoming.has(item.announcementId)
    && (!item.expiresAt || Date.parse(item.expiresAt) > now))];
}

// On initial load show the latest notice. On a delta show every new notice together.
export function bannerItems(items: Announcement[], incoming: number, initial: boolean) {
  return items.slice(0, initial ? 1 : Math.max(1, incoming));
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
