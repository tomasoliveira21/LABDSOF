import { eventIdFromPath } from "./eventPath.ts";
import type { Announcement } from "./announcementFeed";
import type { MapVersion } from "../operations/types";

export type Venue = Omit<MapVersion, "uploadedAt"> & { image: string; checked: string };
export type Notices = { serverTime: string; saved: number; items: Pick<Announcement, "message" | "expiresAt">[] };
type Snapshot = { eventId: string; name: string; home: boolean; venue?: Venue; notices?: Notices };

const detailsKey = "farol-event-v1";
const imageKey = "farol-event-png-v1";
export const lifetime = 12 * 60 * 60 * 1000;
let memory: Snapshot | undefined;

export function forgetEvent() {
  memory = undefined;
  try {
    sessionStorage.removeItem(detailsKey);
    sessionStorage.removeItem(imageKey);
  } catch { /* Storage may be disabled. */ }
}

// Only the last participant page in this tab. The PNG can exceed the tab quota,
// so keep it separate and never rewrite it on a ten-second announcement poll.
export function rememberEvent(snapshot: Snapshot) {
  const changed = memory?.venue?.image !== snapshot.venue?.image || memory?.eventId !== snapshot.eventId;
  const { venue, notices, eventId, name, home } = snapshot;
  const feed = notices && {
    serverTime: notices.serverTime, saved: notices.saved,
    items: notices.items.map(({ message, expiresAt }) => ({ message, expiresAt })),
  };
  memory = { eventId, name, home, venue, notices: feed };
  try {
    if (changed) {
      sessionStorage.removeItem(imageKey);
      sessionStorage.removeItem(detailsKey);
    }
    const metadata = venue && {
      version: venue.version, checked: venue.checked,
      pointsOfInterest: venue.pointsOfInterest.map(({ poiId, name, type, position: { x, y } }) =>
        ({ poiId, name, type, position: { x, y } })),
    };
    sessionStorage.setItem(detailsKey, JSON.stringify({ eventId, name, home, venue: metadata, notices: feed }));
    if (changed && venue) sessionStorage.setItem(imageKey, venue.image);
  } catch {
    // Drop the image first. Never leave an older feed or mismatched pins behind.
    try {
      sessionStorage.removeItem(imageKey);
      if (!changed) sessionStorage.removeItem(detailsKey);
    } catch { /* The live page still has its copy. */ }
  }
}

export function offlineEvent(path: string, now = Date.now()) {
  try {
    const saved: Snapshot | null = memory ?? JSON.parse(sessionStorage.getItem(detailsKey) ?? "null");
    if (!saved || typeof saved.name !== "string" || typeof saved.eventId !== "string") return;
    if (path === "/" ? !saved.home : eventIdFromPath(path) !== saved.eventId) return;
    const valid = (time: number) => time <= now && now - time < lifetime;
    const feed = saved.notices;
    const notices = feed && valid(feed.saved) && Number.isFinite(Date.parse(feed.serverTime))
      && Array.isArray(feed.items) && feed.items.every(item => typeof item.message === "string") ? feed : undefined;
    const image = saved.venue && (saved.venue.image ?? sessionStorage.getItem(imageKey));
    const venue = saved.venue && valid(Date.parse(saved.venue.checked)) && Array.isArray(saved.venue.pointsOfInterest)
      && image?.startsWith("data:image/png;base64,")
      ? { ...saved.venue, image } : undefined;
    if (venue || notices) return { name: saved.name, eventId: saved.eventId, venue, notices };
  } catch { /* No usable snapshot. */ }
}

export function offlineNotices(feed: Notices, now: number) {
  const serverNow = Date.parse(feed.serverTime) + Math.max(0, now - feed.saved);
  return feed.items.filter(item => !item.expiresAt || Date.parse(item.expiresAt) > serverNow);
}
