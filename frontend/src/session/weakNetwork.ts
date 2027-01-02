import { eventIdFromPath } from "./eventPath.ts";
import type { Announcement } from "./announcementFeed";
import type { MapVersion } from "../operations/types";

export type Venue = Omit<MapVersion, "uploadedAt"> & { image?: string; preview?: boolean; checked: string };
export type Notices = { serverTime: string; saved: number; items: Announcement[] };
type Snapshot = { userId: string; eventId: string; name: string; home: boolean; venue?: Venue; notices?: Notices };

const detailsKey = "farol-event-v1";
const imageKey = "farol-event-png-v1";
export const lifetime = 12 * 60 * 60 * 1000;
let memory: Snapshot | undefined;
let imageSaved = false;
let savedPreview = false;

export function forgetEvent() {
  memory = undefined;
  imageSaved = false;
  savedPreview = false;
  try {
    sessionStorage.removeItem(detailsKey);
    sessionStorage.removeItem(imageKey);
  } catch { /* Storage may be disabled. */ }
}

// Only the last participant page in this tab. The PNG can exceed the tab quota,
// so keep it separate and never rewrite it on a ten-second announcement poll.
export function rememberEvent(snapshot: Snapshot) {
  const sameVersion = memory?.eventId === snapshot.eventId && memory.userId === snapshot.userId
    && memory.venue?.version === snapshot.venue?.version;
  const changed = !sameVersion || memory?.venue?.image !== snapshot.venue?.image;
  const { venue, notices, userId, eventId, name, home } = snapshot;
  const feed = notices && {
    serverTime: notices.serverTime, saved: notices.saved,
    items: notices.items.map(({ announcementId, version, message, publishedAt, editedAt, expiresAt }) =>
      ({ announcementId, version, message, publishedAt, editedAt, expiresAt })),
  };
  memory = { userId, eventId, name, home, venue, notices: feed };
  try {
    if (changed && sameVersion && imageSaved && savedPreview && venue?.image && !venue.preview) {
      // setItem replaces atomically. If full detail exceeds the tab quota, keep
      // the matching preview for reload and use the full image in memory.
      try {
        sessionStorage.setItem(imageKey, venue.image);
        savedPreview = false;
      } catch { /* The saved preview still matches this version. */ }
    } else if (changed) {
      savedPreview = false;
      imageSaved = false;
      sessionStorage.removeItem(imageKey);
      sessionStorage.removeItem(detailsKey);
    }
    const metadata = venue && {
      version: venue.version, preview: savedPreview || venue.preview, checked: venue.checked,
      pointsOfInterest: venue.pointsOfInterest.map(({ poiId, name, type, position: { x, y }, entranceStatus }) =>
        ({ poiId, name, type, position: { x, y }, entranceStatus })),
      referencePoints: venue.referencePoints,
    };
    const details = JSON.stringify({ userId, eventId, name, home, venue: metadata, notices: feed });
    try {
      sessionStorage.setItem(detailsKey, details);
    } catch {
      // A longer notice may only fit without the PNG. Retry the image on
      // subsequent polls, even if its version has not changed.
      imageSaved = false;
      savedPreview = false;
      sessionStorage.removeItem(imageKey);
      sessionStorage.setItem(detailsKey, details);
    }
    if (!imageSaved && venue?.image) {
      try {
        sessionStorage.setItem(imageKey, venue.image);
        imageSaved = true;
        savedPreview = Boolean(venue.preview);
      } catch { /* Points and notices still fit. */ }
    }
  } catch {
    try { sessionStorage.removeItem(detailsKey); } catch { /* Storage disabled. */ }
  }
}

function stored(): Snapshot | undefined {
  try {
    return memory ?? JSON.parse(sessionStorage.getItem(detailsKey) ?? "null") ?? undefined;
  } catch { return undefined; }
}

export function checkOwner(userId?: string) {
  if (!userId || stored()?.userId !== userId) forgetEvent();
}

export function offlineEvent(path: string, now = Date.now()) {
  try {
    const saved = stored();
    if (!saved || typeof saved.name !== "string" || typeof saved.eventId !== "string") return;
    if (path === "/" ? !saved.home : eventIdFromPath(path) !== saved.eventId) return;
    const valid = (time: number) => time <= now && now - time < lifetime;
    const feed = saved.notices;
    const notices = feed && valid(feed.saved) && Number.isFinite(Date.parse(feed.serverTime))
      && Array.isArray(feed.items) && feed.items.every(item => typeof item.message === "string"
        && typeof item.announcementId === "string" && Number.isFinite(Date.parse(item.publishedAt))
        && (!item.editedAt || Number.isFinite(Date.parse(item.editedAt)))
        && (!item.expiresAt || Number.isFinite(Date.parse(item.expiresAt)))) ? feed : undefined;
    const image = saved.venue && (saved.venue.image ?? sessionStorage.getItem(imageKey));
    const venue = saved.venue && valid(Date.parse(saved.venue.checked)) && Array.isArray(saved.venue.pointsOfInterest)
      ? { ...saved.venue, referencePoints: saved.venue.referencePoints ?? [], image: image?.startsWith("data:image/png;base64,") ? image : undefined } : undefined;
    if (venue || notices) return { name: saved.name, eventId: saved.eventId, venue, notices };
  } catch { /* No usable snapshot. */ }
}

export function offlineNotices(feed: Notices, now: number) {
  const serverNow = Date.parse(feed.serverTime) + Math.max(0, now - feed.saved);
  return feed.items.filter(item => !item.expiresAt || Date.parse(item.expiresAt) > serverNow);
}
