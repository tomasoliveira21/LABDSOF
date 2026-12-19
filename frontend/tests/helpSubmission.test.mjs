import assert from "node:assert/strict";
import test from "node:test";
import { firstAidPins, prepareRequest, sendHelpRequest } from "../src/session/helpSubmission.ts";

const fields = { description: "Junto ao palco", location: { mapVersion: 4, x: 0.1, y: 0.7 } };
const saved = { id: "4af4ee32-c3bf-46bf-8cf0-af970477adaa", description: fields.description,
  status: "Submitted", updatedAt: "2026-12-19T13:42:00Z" };

test("US-25 AC-1 offline submission does not post or confirm, then a manual retry succeeds", async () => {
  let calls = 0;
  const post = async () => {
    calls++;
    return Response.json(saved, { status: 201 });
  };
  const failed = await sendHelpRequest(false, post);
  assert.match(failed.error, /Pedido não enviado.*ligação/);
  assert.ok(!("saved" in failed));
  assert.equal(calls, 0);
  assert.deepEqual(await sendHelpRequest(true, post), { saved });
  assert.equal(calls, 1);
});

test("US-25 AC-1 lost response keeps the retry id and accepts the saved request on replay", async () => {
  const first = prepareRequest(fields);
  const failed = await sendHelpRequest(true, async () => { throw new TypeError("Failed to fetch"); });
  assert.match(failed.error, /Não foi possível confirmar/);
  assert.ok(!("saved" in failed));
  const retry = prepareRequest(structuredClone(fields), first);
  assert.equal(retry.id, first.id);
  const replay = { ...saved, status: "Seen" };
  assert.deepEqual(await sendHelpRequest(true, async () => Response.json(replay)), { saved: replay });
});

test("US-25 a changed description, location, map or new request gets a fresh id", () => {
  const first = prepareRequest(fields);
  assert.notEqual(prepareRequest({ ...fields, description: "À entrada" }, first).id, first.id);
  assert.notEqual(prepareRequest({ ...fields, location: { ...fields.location, x: 0.5 } }, first).id, first.id);
  assert.notEqual(prepareRequest({ ...fields, location: { ...fields.location, mapVersion: 5 } }, first).id, first.id);
  assert.notEqual(prepareRequest(fields).id, first.id);
});

test("US-25 AC-1 timeouts, server errors and invalid confirmations never count as sent", async () => {
  for (const post of [
    async () => { throw new DOMException("Timed out", "TimeoutError"); },
    async () => new Response(null, { status: 503 }),
    async () => Response.json(saved, { status: 202 }),
    async () => new Response("broken"),
    async () => Response.json(null),
    async () => Response.json({ ...saved, id: "" }),
    async () => Response.json({ ...saved, id: "invalid" }),
    async () => Response.json({ ...saved, status: "Unknown" }),
    async () => Response.json({ ...saved, updatedAt: "invalid" }),
  ]) {
    const result = await sendHelpRequest(true, post);
    assert.ok(!("saved" in result));
    assert.match(result.error, /Não foi possível confirmar/);
  }
});

test("US-25 preserves US-23 rate limit, access refusal and stale map guidance", async () => {
  const rejected = (status, headers) => sendHelpRequest(true, async () => new Response(null, { status, headers }));
  assert.match((await rejected(429, { "Retry-After": "42" })).error, /42 s/);
  assert.match((await rejected(429)).error, /Aguarda/);
  for (const status of [401, 403, 404]) assert.match((await rejected(status)).error, /não está disponível/);
  assert.equal((await rejected(422)).refreshMap, true);
});

test("US-25 AC-2 only first-aid points on the loaded map supply names and pin coordinates", () => {
  const point = (poiId, type, name, x) => ({ poiId, type, name, position: { x, y: 0.3 } });
  assert.deepEqual(firstAidPins({ pointsOfInterest: [
    point("a", "FirstAid", "Norte", 0.2), point("b", "Stage", "Palco", 0.4), point("c", "FirstAid", "Sul", 0.8),
  ] }), [
    { id: "a", icon: "cross", label: "Norte", x: 0.2, y: 0.3 },
    { id: "c", icon: "cross", label: "Sul", x: 0.8, y: 0.3 },
  ]);
  assert.deepEqual(firstAidPins({ pointsOfInterest: [] }), []);
  assert.deepEqual(firstAidPins(), []);
});
