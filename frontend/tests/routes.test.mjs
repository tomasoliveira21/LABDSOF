import { test } from "node:test";
import assert from "node:assert/strict";
import { canReturnTo, invitationDestination, invitationEventId, postLoginPath } from "../src/session/routes.ts";
import { participantViews, staffViews, viewFromSearch } from "../src/session/eventViews.ts";

const id = "cf27c96d-f901-4758-8b31-321314c8afae";
const origin = "http://localhost:3000";
const invite = `/join/${id}`;

test("login allows the known pages and preserves the event view and invitation query", () => {
  for (const path of ["/", "/eventos", "/staff", "/distintivos", "/sistema", "/administracao", `/events/${id}/`, invite]) {
    assert.equal(canReturnTo(path), true, path);
    assert.equal(postLoginPath(path), path);
  }
  assert.equal(postLoginPath(`/events/${id}?view=field`), `/events/${id}?view=field`);
  assert.equal(postLoginPath(invite + "?code=abc%2F123"), invite + "?code=abc%2F123");
});

test("callback falls back to home for unknown paths, absolute URLs and host-relative URLs", () => {
  for (const path of ["/missing", "/callback", "/events/invalid", "/join/invalid", "//example.test/staff",
    "/\\example.test/staff", "https://example.test/eventos", origin + "/staff", " /staff", "/%2f%2fexample.test"]) {
    assert.equal(canReturnTo(path), false, path);
    assert.equal(postLoginPath(path), "/", path);
  }
  assert.equal(postLoginPath(null), "/");
});

test("an invitation path contains exactly one canonical event ID", () => {
  assert.equal(invitationEventId(invite), id);
  assert.equal(invitationEventId(invite + "/"), id);
  for (const path of ["/join", "/join/invalid", invite + "/extra", invite + "?code=test", `/events/${id}`]) {
    assert.equal(invitationEventId(path), undefined, path);
  }
});

test("the invitation form accepts valid links from its origin and keeps their query", () => {
  const withCode = invite + "?code=abc%2F123";
  assert.equal(invitationDestination(`  ${origin}${withCode}  `, origin), withCode);
  assert.equal(invitationDestination(withCode + "#ignored", origin), withCode);
  for (const value of ["https://example.test" + invite, "//example.test" + invite,
    "http://localhost:3001" + invite, "http://localhost:3000@example.test" + invite,
    "https://localhost:3000" + invite, "https://[", "/eventos", "/join/no-id"]) {
    assert.equal(invitationDestination(value, origin), undefined, value);
  }
});

test("valid event views take precedence over the legacy area", () => {
  for (const view of [...Object.keys(participantViews), ...Object.keys(staffViews)]) {
    assert.equal(viewFromSearch(`?area=staff&view=${view}`), view);
  }
});

test("missing and unknown event views fall back to control for staff and map for everyone else", () => {
  for (const search of ["", "?area=other", "?view=", "?view=unknown", "?view=constructor", "?view=__proto__"]) {
    assert.equal(viewFromSearch(search), "map", search);
  }
  assert.equal(viewFromSearch("?area=staff"), "control");
  assert.equal(viewFromSearch("?area=staff&view=unknown"), "control");
});
