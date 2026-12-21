import assert from "node:assert/strict";
import test from "node:test";
import { accessDenied, announcementBody, bannerItems, feedPath, mergeFeed } from "../src/session/announcementFeed.ts";

const first = { announcementId: "a", message: "Entrada 3 fechada", publishedAt: "2026-12-21T18:00:00Z" };
const second = { ...first, announcementId: "b", message: "Usa a entrada 1", publishedAt: "2026-12-21T18:00:15Z" };
const serverTime = "2026-12-21T18:00:17.345678Z";

test("US-44 a poll prepends new announcements and repeated deliveries do not duplicate them", () => {
  const update = { serverTime, items: [second] };
  const items = mergeFeed([first], update);
  assert.deepEqual(items, [second, first]);
  assert.deepEqual(mergeFeed(items, update), items);
});

test("US-44 an empty delta still drops expired items using server time", () => {
  const update = { serverTime, items: [] };
  assert.deepEqual(mergeFeed([{ ...first, expiresAt: serverTime }, second], update), [second]);
  const active = { ...first, expiresAt: "2026-12-21T18:00:18Z" };
  assert.deepEqual(mergeFeed([active], update), [active]);
});

test("US-44 send plain text and optional expiry without client-assigned author or publication time", () => {
  assert.equal(JSON.stringify(announcementBody("  <b>Olá</b>  ", "")), '{"message":"<b>Olá</b>"}');
  const local = "2027-05-01T22:30";
  assert.deepEqual(announcementBody("Olá", local), { message: "Olá", expiresAt: new Date(local).toISOString() });
});

test("US-44 participants on the map see all notices published between two polls", () => {
  const items = [second, first];
  assert.deepEqual(bannerItems(items, 2, true), [second]);
  assert.deepEqual(bannerItems(items, 2, false), items);
  assert.deepEqual(bannerItems(items, 0, false), [second]);
  assert.deepEqual(bannerItems([], 0, false), []);
});

test("US-44 only access refusals stop polling until an explicit retry", () => {
  for (const status of [401, 403, 404]) assert.equal(accessDenied(status), true);
  for (const status of [429, 500, 503]) assert.equal(accessDenied(status), false);
});

test("US-44 a cursor survives an empty feed and full 64-bit precision", () => {
  const path = "/api/v1/events/e1/announcements";
  assert.equal(feedPath(path), path);
  assert.equal(feedPath(path, "0"), path + "?after=0");
  assert.equal(feedPath(path, "9007199254740993"), path + "?after=9007199254740993");
});
