import assert from "node:assert/strict";
import test from "node:test";
import { nextPollDelay } from "../src/session/polling.ts";
import { accessDenied, announcementBody, bannerItems, changeWarning, editBody, feedPath, localExpiry, mergeFeed } from "../src/session/announcementFeed.ts";

const first = { announcementId: "a", version: 1, message: "Entrada 3 fechada", publishedAt: "2026-12-21T18:00:00Z" };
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
  assert.deepEqual(bannerItems(items, items, true), [second]);
  assert.deepEqual(bannerItems(items, items, false), items);
  assert.deepEqual(bannerItems(items, [], false), [second]);
  assert.deepEqual(bannerItems([], [], false), []);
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

test("US-45 AC-1 edits replace the original in place by ID and removals drop only that notice", () => {
  // The maximum normal delay leaves four seconds of the 15 s target for the request and rendering.
  assert.ok(nextPollDelay(undefined, 0, 1) <= 11_000);
  const edited = { ...first, version: 2, message: "Entrada reaberta", editedAt: serverTime };
  const removedIds = [first.announcementId];
  const items = mergeFeed([second, first], { serverTime, items: [edited] });
  assert.deepEqual(items, [second, edited]);
  assert.deepEqual(bannerItems(items, [edited], false), [second, edited]);
  assert.deepEqual(bannerItems(items, [], false), [second]);
  assert.deepEqual(bannerItems(items, items, true), [second]);
  assert.deepEqual(mergeFeed(items, { serverTime, items: [], removedIds }), [second]);
  assert.deepEqual(mergeFeed([], { serverTime, items: [], removedIds }), []);
  assert.deepEqual(mergeFeed([first], { serverTime, items: [second], removedIds }), [second]);
});

test("US-45 a mixed delta preserves publication order even after a clock rollback", () => {
  const newest = { ...first, announcementId: "c", publishedAt: "2026-12-20T12:00:00Z" };
  const edited = { ...first, version: 2, message: "Corrigido" };
  const update = { serverTime, items: [newest, edited] };
  const items = mergeFeed([second, first], update);
  assert.deepEqual(items, [newest, second, edited]);
  assert.deepEqual(bannerItems(items, update.items, false), [newest, edited]);
  assert.deepEqual(mergeFeed(items, update), items);
});

test("US-45 only the original active version can be saved while editing", () => {
  assert.equal(changeWarning(true, first, { ...first }), "");
  assert.match(changeWarning(true, first, { ...first, version: 2 }), /alterado/);
  assert.match(changeWarning(true, first, undefined), /já não está ativo/);
  assert.match(changeWarning(false, first, first), /Já não podes/);
  assert.match(changeWarning(false, first, undefined), /Já não podes/);
});

test("US-45 editing preserves a precise expiry unless it was explicitly cleared or changed", () => {
  const item = { ...first, expiresAt: "2027-05-01T22:30:17.345678Z" };
  assert.deepEqual(editBody(item, "  Abriu  ", localExpiry(item.expiresAt)), { message: "Abriu" });
  assert.deepEqual(editBody(item, "Abriu", ""), { message: "Abriu", clearExpiry: true });
  const local = "2027-05-02T10:15";
  assert.deepEqual(editBody(first, "Abriu", local), { message: "Abriu", expiresAt: new Date(local).toISOString() });
  assert.equal(localExpiry(new Date(local).toISOString()), local);
});
