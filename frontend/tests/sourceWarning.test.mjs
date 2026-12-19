import assert from "node:assert/strict";
import test from "node:test";
import { sourceWarning } from "../src/transport/sourceWarning.ts";

const title = "Fonte de transportes indisponível.";
const advice = "Avisem os participantes por outro meio.";

function down(lastValidImportAt, busRouteCount = 1) {
  return { available: false, lastValidImportAt, busRouteCount };
}

test("US-43 AC-1 a valid import earlier the same day gives its time", () => {
  assert.deepEqual(sourceWarning(down("2026-12-19T09:14:00Z"), new Date("2026-12-19T10:00:00Z")), {
    title,
    detail: `Últimos dados válidos às 09:14. ${advice}`,
  });
});

test("US-43 D7 a valid import on another Lisbon day gives the day", () => {
  assert.deepEqual(sourceWarning(down("2026-12-18T22:14:00Z"), new Date("2026-12-19T10:00:00Z")), {
    title,
    detail: `Últimos dados válidos de 18/12 às 22:14. ${advice}`,
  });
});

test("US-43 D7 the Lisbon day decides, not the UTC day", () => {
  assert.equal(
    sourceWarning(down("2026-07-10T23:30:00Z"), new Date("2026-07-10T23:40:00Z")).detail,
    `Últimos dados válidos às 00:30. ${advice}`);
  assert.equal(
    sourceWarning(down("2026-07-10T22:50:00Z"), new Date("2026-07-10T23:10:00Z")).detail,
    `Últimos dados válidos de 10/07 às 23:50. ${advice}`);
});

test("US-43 D7 no valid import yet", () => {
  assert.deepEqual(sourceWarning(down(undefined), new Date("2026-12-19T10:00:00Z")), {
    title,
    detail: `Ainda não há dados válidos dos autocarros. ${advice}`,
  });
});

test("US-43 AC-2 an available source gives no warning", () => {
  const status = { available: true, lastValidImportAt: "2026-12-19T09:58:00Z", busRouteCount: 1 };
  assert.equal(sourceWarning(status, new Date("2026-12-19T10:00:00Z")), undefined);
});

test("US-43 D4 an event with no bus route gives no warning", () => {
  assert.equal(sourceWarning(down("2026-12-19T09:14:00Z", 0), new Date("2026-12-19T10:00:00Z")), undefined);
});

test("US-43 D4 no answer yet gives no warning", () => {
  assert.equal(sourceWarning(undefined, new Date("2026-12-19T10:00:00Z")), undefined);
});

test("US-43 D7 an unreadable time still warns, without a time", () => {
  assert.deepEqual(sourceWarning(down("not-a-date"), new Date("2026-12-19T10:00:00Z")), { title, detail: advice });
});
