export type Announcement = { announcementId: string; message: string; publishedAt: string; expiresAt?: string };
export type AnnouncementFeed = { serverTime: string; cursor: string; canPublish: boolean; items: Announcement[] };

export function mergeFeed(previous: Announcement[], update: AnnouncementFeed): Announcement[] {
  // The server orders by publication position even if the wall clock moved backwards.
  const incoming = new Set(update.items.map(item => item.announcementId));
  const now = Date.parse(update.serverTime);
  return [...update.items, ...previous.filter(item => !incoming.has(item.announcementId)
    && (!item.expiresAt || Date.parse(item.expiresAt) > now))];
}

// On initial load show the latest notice. On a delta show every new notice together.
export function bannerItems(items: Announcement[], incoming: number, initial: boolean) {
  return items.slice(0, initial ? 1 : Math.max(1, incoming));
}

export function announcementBody(message: string, localExpiry: string) {
  return { message: message.trim(), expiresAt: localExpiry ? new Date(localExpiry).toISOString() : undefined };
}

export function feedPath(path: `/api/v1/${string}`, cursor?: string): `/api/v1/${string}` {
  return cursor === undefined ? path : `${path}?after=${encodeURIComponent(cursor)}`;
}

export function accessDenied(status: number) {
  return status === 401 || status === 403 || status === 404;
}
