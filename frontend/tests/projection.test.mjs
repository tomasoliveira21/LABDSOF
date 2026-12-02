import { test } from "node:test";
import assert from "node:assert/strict";
import { ApiError, awaitProjection } from "../src/operations/http.ts";

const notFound = new ApiError(new Response(null, { status: 404 }));

test("retries 404 and returns the first successful result", async t => {
  t.mock.timers.enable({ apis: ["setTimeout"] });
  let calls = 0;
  const result = awaitProjection(async () => {
    if (++calls === 1) throw notFound;
    return "available";
  });
  await Promise.resolve();
  t.mock.timers.tick(499);
  assert.equal(calls, 1);
  t.mock.timers.tick(1);
  assert.equal(await result, "available");
  assert.equal(calls, 2);
});

test("stops after the three scheduled retries and returns the last failure", async t => {
  t.mock.timers.enable({ apis: ["setTimeout"] });
  const last = new ApiError(new Response(null, { status: 404 }));
  let calls = 0;
  const rejection = assert.rejects(awaitProjection(async () => {
    throw ++calls === 4 ? last : notFound;
  }), error => error === last);
  for (const delay of [500, 800, 1_200]) {
    await Promise.resolve();
    t.mock.timers.tick(delay);
    await Promise.resolve();
  }
  await rejection;
  assert.equal(calls, 4);
});

test("does not retry permission, conflict, rate-limit, server or network failures", async () => {
  const failures = [403, 409, 429, 503].map(status => new ApiError(new Response(null, { status })));
  failures.push(new TypeError("network failure"));
  for (const failure of failures) {
    let calls = 0;
    await assert.rejects(awaitProjection(async () => {
      calls++;
      throw failure;
    }), error => error === failure);
    assert.equal(calls, 1);
  }
});

test("an already aborted signal skips the operation", async () => {
  const reason = new Error("cancelled");
  await assert.rejects(awaitProjection(async () => assert.fail("operation started"), AbortSignal.abort(reason)),
    error => error === reason);
});

test("aborting during the delay rejects immediately and cancels the retry", async t => {
  t.mock.timers.enable({ apis: ["setTimeout"] });
  const controller = new AbortController();
  const reason = new Error("route changed");
  let calls = 0;
  const rejection = assert.rejects(awaitProjection(async () => {
    calls++;
    throw notFound;
  }, controller.signal), error => error === reason);
  await Promise.resolve();
  controller.abort(reason);
  await rejection;
  t.mock.timers.tick(2_500);
  assert.equal(calls, 1);
});
