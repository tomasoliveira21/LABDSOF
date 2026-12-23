import assert from "node:assert/strict";
import test from "node:test";
import { checkInFeedback, venueScan, venueUrl } from "../src/session/checkIn.ts";
import { postLoginPath, returnPath } from "../src/session/routes.ts";

const origin = "https://farol.test";
const eventId = "2eb9cece-cfb8-462a-9b03-76f3adbb3f4c";
const code = "cbd26954-98bb-4445-9d17-d32f3ab43afc";
const eventPath = "/events/" + eventId;

test("US-58 AC-1 the venue QR opens the event and keeps its code in the fragment through login", () => {
  const url = new URL(venueUrl(origin, eventId, code));
  assert.equal(url.pathname, eventPath);
  assert.equal(url.search, "");
  const target = new URL(postLoginPath(returnPath(url)), origin);
  assert.deepEqual(venueScan(target), { eventId, venueCode: code });
  assert.equal(checkInFeedback(204).notice, "Presença registada.");
});

test("US-58 opening the event, joining or following a friend link cannot check in", () => {
  for (const path of [eventPath, eventPath + "?check-in=" + code, "/join/" + eventId,
    "/join/" + eventId + "#check-in=" + code, "/amigos/convite#check-in=" + code, "/#check-in=" + code]) {
    assert.equal(venueScan(new URL(path, origin)), undefined);
  }
  for (const suffix of ["", "invalid", code + "&other=1", code + "/"]) {
    assert.deepEqual(venueScan(new URL(eventPath + "#check-in=" + suffix, origin)), { eventId, venueCode: undefined });
  }
});

test("US-58 AC-3 outside the event dates the event stays open with no success claim", () => {
  assert.match(checkInFeedback(422).notice, /não foi registada/);
  assert.equal(checkInFeedback(422).retry, false);
});

test("US-58 only transient errors offer a retry and none claim attendance", () => {
  for (const status of [0, 400, 401, 403, 404, 429, 503]) {
    const result = checkInFeedback(status);
    assert.ok(result.error);
    assert.equal(result.notice, undefined);
    assert.equal(result.retry, [0, 429, 503].includes(status));
  }
});
