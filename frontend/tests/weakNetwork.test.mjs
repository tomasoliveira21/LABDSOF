import assert from "node:assert/strict";
import test, { beforeEach } from "node:test";
import { checkOwner, forgetEvent, offlineEvent, offlineNotices, rememberEvent } from "../src/session/weakNetwork.ts";
import { dataTime } from "../src/transport/busView.ts";

const eventId = "493a3cc9-7ab4-45e8-824e-690da1fd3ac7";
const path = `/events/${eventId}`;
const checked = "2026-07-14T21:14:00Z";
const now = Date.parse(checked);
const venue = { version: 3, checked, image: "data:image/png;base64,QQ==", pointsOfInterest: [],
  referencePoints: [{ position: { x: 0, y: 0 }, latitude: 41.18, longitude: -8.61 }] };
const notices = { saved: now, serverTime: "2026-07-14T21:05:00Z", canPublish: true, cursor: "23",
  items: [{ announcementId: "a", version: 1, publishedAt: checked, message: "Entrada norte aberta", expiresAt: "2026-07-14T21:05:10Z", author: "Private" }] };
const snapshot = { userId: "rita", eventId, home: false, name: "Festival", venue, notices };

const values = new Map();
beforeEach(() => {
  Object.defineProperty(globalThis, "sessionStorage", { configurable: true, value: {
    setItem: (key, value) => values.set(key, value),
    getItem: key => values.get(key) ?? null,
    removeItem: key => values.delete(key),
  } });
  forgetEvent();
});

test("US-46 AC-1 · the tab restores only participant data for the exact event", async () => {
  rememberEvent({ ...snapshot, joinLink: "Secret" });
  const reload = await import("../src/session/weakNetwork.ts?reload");
  const saved = reload.offlineEvent(path, now);
  assert.deepEqual(saved.venue, venue);
  assert.equal(saved.notices.items[0].message, "Entrada norte aberta");
  assert.doesNotMatch(JSON.stringify([...values.values()]), /canPublish|cursor|Private|Secret/);
  assert.equal(reload.offlineEvent(path.replace("493a", "593a"), now), undefined);
  assert.equal(reload.offlineEvent("/", now), undefined);
  assert.equal(reload.offlineEvent("/staff", now), undefined);
  rememberEvent({ ...snapshot, home: true });
  assert.equal(reload.offlineEvent("/", now).eventId, eventId);
  forgetEvent();
  assert.equal(reload.offlineEvent(path, now), undefined);
  assert.equal(values.size, 0);
});

test("US-46 AC-1 · cut-off time is the last successful read in Lisbon, including across midnight", () => {
  assert.equal(dataTime(checked, new Date(now)), "Dados das 22:14");
  assert.equal(dataTime(checked, new Date(now + 7_200_000)), "Dados de 14/07 às 22:14");
});

test("US-46 · notice deadlines use elapsed time from the server clock, even after reload", () => {
  assert.equal(offlineNotices(notices, now + 9999).length, 1);
  assert.deepEqual(offlineNotices(notices, now + 10000), []);
});

test("US-46 · snapshots expire independently and a rollback of the clock fails closed", () => {
  rememberEvent({ ...snapshot, notices: { ...notices, saved: now + 10000 } });
  assert.equal(offlineEvent(path, now - 1), undefined);
  const later = now + 12 * 3600000;
  assert.equal(offlineEvent(path, later).venue, undefined);
  assert.equal(offlineEvent(path, later).notices.items.length, 1);
  assert.equal(offlineEvent(path, later + 10000), undefined);
});

test("US-46 · storage quota cannot pair an old PNG with new points or break the live tab", async () => {
  rememberEvent(snapshot);
  const set = sessionStorage.setItem;
  sessionStorage.setItem = (key, value) => {
    if (value.startsWith("data:image/")) throw new Error("Quota exceeded");
    set(key, value);
  };
  rememberEvent({ ...snapshot, venue: { ...venue, image: "data:image/png;base64,Qg==", version: 4 } });
  assert.equal(offlineEvent(path, now).venue.version, 4);
  const reload = await import("../src/session/weakNetwork.ts?quota");
  assert.equal(reload.offlineEvent(path, now).venue.image, undefined);
  assert.equal(reload.offlineEvent(path, now).notices.items.length, 1);
});

test("US-46 · a missing map and a removed announcement stay gone", () => {
  rememberEvent(snapshot);
  rememberEvent({ ...snapshot, venue: undefined, notices: { ...notices, items: [] } });
  assert.equal(offlineEvent(path, now).venue, undefined);
  assert.deepEqual(offlineEvent(path, now).notices.items, []);
  assert.doesNotMatch(JSON.stringify([...values.values()]), /image\/png|Entrada norte/);
});

test("US-46 · a reconnect preserves the same owner's copy but cannot transfer it to another account", () => {
  rememberEvent(snapshot);
  checkOwner("rita");
  assert.equal(offlineEvent(path, now).venue.version, 3);
  checkOwner("ana");
  assert.equal(offlineEvent(path, now), undefined);
  assert.equal(values.size, 0);
});

test("US-46 · a PNG evicted for a long notice returns when there is space again", async () => {
  const set = sessionStorage.setItem;
  const png = venue.image + "a".repeat(800);
  const original = { ...snapshot, venue: { ...venue, image: png } };
  rememberEvent(original);
  const limit = [...values.values()].join("").length;
  sessionStorage.setItem = (key, value) => {
    const next = new Map(values).set(key, value);
    if ([...next.values()].join("").length > limit) throw new Error("Quota exceeded");
    set(key, value);
  };
  const reload = await import("../src/session/weakNetwork.ts?recover");
  rememberEvent({ ...original, notices: { ...notices, items: [{ ...notices.items[0], message: "x".repeat(500) }] } });
  assert.equal(reload.offlineEvent(path, now).venue.image, undefined);
  assert.equal(reload.offlineEvent(path, now).notices.items[0].message.length, 500);
  rememberEvent(original);
  assert.equal(reload.offlineEvent(path, now).venue.image, png);
});

test("US-46 · a full image that exceeds quota leaves the same version's preview available on reload", async () => {
  const preview = { ...venue, preview: true };
  rememberEvent({ ...snapshot, venue: preview });
  const full = { ...venue, preview: false, image: venue.image + "a".repeat(800) };
  const set = sessionStorage.setItem;
  sessionStorage.setItem = (key, value) => {
    if (value === full.image) throw new Error("Quota exceeded");
    set(key, value);
  };
  rememberEvent({ ...snapshot, venue: full });
  rememberEvent({ ...snapshot, venue: full, notices: undefined });
  assert.deepEqual(offlineEvent(path, now).venue, full);
  const reload = await import("../src/session/weakNetwork.ts?preview");
  assert.deepEqual(reload.offlineEvent(path, now).venue, preview);
});

test("US-60 D5 the saved map keeps the status of an entrance, with its time", async () => {
  const gate = { poiId: "g", type: "Entrance", name: "Porta 2", position: { x: 0.1, y: 0.2 },
    entranceStatus: { state: "LongQueue", updatedAt: checked } };
  rememberEvent({ ...snapshot, venue: { ...venue, pointsOfInterest: [gate] } });
  const reload = await import("../src/session/weakNetwork.ts?entrances");
  assert.deepEqual(reload.offlineEvent(path, now).venue.pointsOfInterest, [gate]);
});
