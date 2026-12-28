import assert from "node:assert/strict";
import test from "node:test";
import { firstAidPins, isUnconfirmedPlace, sendHelpRequest } from "../src/session/helpSubmission.ts";

const fields = { description: "Junto ao palco", location: { mapVersion: 4, x: 0.1, y: 0.7 } };
const saved = { id: "4af4ee32-c3bf-46bf-8cf0-af970477adaa", description: fields.description,
  status: "Submitted", updatedAt: "2026-12-19T13:42:00Z" };

const send = (post, options) => sendHelpRequest({
  fields, online: true, signal: new AbortController().signal, post, ...options,
});
const rejected = (status, previous, headers) =>
  send(async () => new Response(null, { status, headers }), { previous });
const lostReply = async () => { throw new TypeError("Failed to fetch"); };

test("US-25 AC-1 offline submission does not post or confirm, then a manual retry succeeds", async () => {
  let calls = 0;
  const post = async () => {
    calls++;
    return Response.json(saved, { status: 201 });
  };
  const failed = await send(post, { online: false });
  assert.match(failed.error, /Pedido não enviado.*ligação/);
  assert.ok(!("saved" in failed));
  assert.equal(calls, 0);
  assert.deepEqual(await send(post, { previous: failed.pending }), { saved });
  assert.equal(calls, 1);
});

test("US-25 AC-1 lost response keeps the retry id and accepts the saved request on replay", async () => {
  const bodies = [];
  const replay = { ...saved, status: "Seen" };
  const post = async init => {
    bodies.push(JSON.parse(init.body));
    return bodies.length === 1 ? lostReply() : Response.json(replay);
  };
  const failed = await send(post);
  assert.match(failed.error, /Não foi possível confirmar/);
  assert.ok(!("saved" in failed));
  assert.deepEqual(await send(post, { fields: structuredClone(fields), previous: failed.pending }), { saved: replay });
  assert.ok(bodies[0].clientRequestId);
  assert.deepEqual(bodies[0], bodies[1]);
});

test("US-25 AC-1 a changed description, location, map or new request gets a fresh id", async () => {
  const { pending } = await send(lostReply);
  for (const changed of [
    { ...fields, description: "À entrada" },
    { ...fields, location: { ...fields.location, x: 0.5 } },
    { ...fields, location: { ...fields.location, mapVersion: 5 } },
  ]) {
    const next = await send(lostReply, { previous: pending, fields: changed });
    assert.notEqual(next.pending.id, pending.id);
  }
  assert.notEqual((await send(lostReply)).pending.id, pending.id);
});

test("US-23 AC-2 the place of an unconfirmed request stays while only its description changes", async () => {
  const phone = { ...fields.location, source: "Gps", accuracyMetres: 12 };
  const { pending } = await send(lostReply, { fields: { ...fields, location: phone } });
  assert.equal(isUnconfirmedPlace(pending, { ...phone }), true);
  // One letter typed and undone is the same request again, not a second one for the same incident.
  const again = await send(lostReply, { fields: { ...fields, location: phone }, previous: pending });
  assert.equal(again.pending.id, pending.id);
  // The changed request is sent from the same place, and its lost reply keeps that place too.
  const changed = await send(lostReply, { fields: { description: "À entrada", location: phone }, previous: pending });
  assert.notEqual(changed.pending.id, pending.id);
  assert.equal(isUnconfirmedPlace(changed.pending, phone), true);
});

test("US-23 AC-2 a new position is asked for when no unconfirmed request has this place", async () => {
  const { pending } = await send(lostReply);
  assert.equal(isUnconfirmedPlace(undefined, fields.location), false);
  assert.equal(isUnconfirmedPlace(pending, undefined), false);
  assert.equal(isUnconfirmedPlace(pending, { ...fields.location, x: 0.5 }), false);
  assert.equal(isUnconfirmedPlace(pending, { ...fields.location, mapVersion: 5 }), false);
  // A definite refusal: the request did not arrive, so nothing can be sent twice.
  assert.equal(isUnconfirmedPlace((await rejected(400)).pending, fields.location), false);
});

test("US-25 AC-1 a stalled POST aborts at 15 seconds without AbortSignal.any or timeout", async t => {
  t.mock.timers.enable({ apis: ["setTimeout"] });
  t.mock.method(AbortSignal, "any", () => { throw new TypeError("unsupported"); });
  t.mock.method(AbortSignal, "timeout", () => { throw new TypeError("unsupported"); });
  let active;
  const result = send(({ signal }) => new Promise((resolve, reject) => {
    active = signal;
    signal.addEventListener("abort", () => reject(signal.reason), { once: true });
  }));
  t.mock.timers.tick(14_999);
  assert.equal(active.aborted, false);
  t.mock.timers.tick(1);
  assert.equal(active.aborted, true);
  assert.match((await result).error, /Não foi possível confirmar/);
});

test("US-25 AC-1 the deadline includes reading the confirmation body", async t => {
  t.mock.timers.enable({ apis: ["setTimeout"] });
  let active;
  const result = await send(async ({ signal }) => ({
    status: 201,
    async json() {
      t.mock.timers.tick(15_000);
      active = signal;
      return saved;
    },
  }));
  assert.equal(active.aborted, true);
  assert.match(result.error, /Não foi possível confirmar/);
});

test("US-25 AC-1 unmount cancels the active POST and a finished POST detaches both abort sources", async t => {
  t.mock.timers.enable({ apis: ["setTimeout"] });
  const owner = new AbortController();
  const options = { signal: owner.signal };
  let finished;
  await send(async ({ signal }) => {
    finished = signal;
    return Response.json(saved);
  }, options);
  let active;
  const result = send(async ({ signal }) => {
    active = signal;
    return Response.json(saved);
  }, options);
  owner.abort();
  assert.equal(active.aborted, true);
  assert.ok(!("saved" in await result));
  t.mock.timers.tick(15_000);
  assert.equal(finished.aborted, false);
});

test("US-25 AC-1 a 400 asks for corrections and a 409 retires the conflicting id", async () => {
  const invalid = await rejected(400);
  assert.match(invalid.error, /Pedido não enviado.*descrição.*local/);
  const conflict = await rejected(409, invalid.pending);
  assert.match(conflict.error, /Pedido não enviado.*referência/);
  assert.equal(conflict.pending, undefined);
  const next = await send(lostReply, { previous: conflict.pending });
  assert.notEqual(next.pending.id, invalid.pending.id);
});

test("US-25 AC-1 a refused retry never rules out an earlier save after a lost reply", async () => {
  const first = await send(lostReply);
  let previous = first.pending;
  for (const status of [429, 401, 403, 404]) {
    const retry = await rejected(status, previous, { "Retry-After": "42" });
    assert.doesNotMatch(retry.error, /Pedido não enviado/);
    assert.match(retry.error, /pode não ter recebido.*Os meus pedidos/);
    if (status === 429) assert.match(retry.error, /42 s/);
    assert.equal(retry.pending.id, first.pending.id);
    previous = retry.pending;
  }
  const offline = await send(lostReply, { online: false, previous });
  assert.match(offline.error, /Os meus pedidos.*Sem ligação/);
  const edited = await send(lostReply, { online: false, previous, fields: { ...fields, description: "Entrada" } });
  assert.match(edited.error, /Pedido não enviado/);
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
    const result = await send(post);
    assert.ok(!("saved" in result));
    assert.match(result.error, /Não foi possível confirmar/);
  }
});

test("US-25 preserves US-23 rate limit, access refusal and stale map guidance", async () => {
  assert.match((await rejected(429, undefined, { "Retry-After": "42" })).error, /42 s/);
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
