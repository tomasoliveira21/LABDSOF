import assert from "node:assert/strict";
import test from "node:test";
import { EARLY_NOT_FOUND_LIMIT, busLines, busNotice, formatDistance, formatTime, initialSection, keepPolling,
  listedView, nextSection, sectionState }
  from "../src/transport/busView.ts";

const venue = { longitude: -8.6841, latitude: 41.1724 };
const at = "2026-11-26T22:14:00Z";

function bus(vehicleId, routeId, distanceMetres, fleetVehicleId) {
  return { vehicleId, routeId, distanceMetres, fleetVehicleId, position: venue, observedAt: at };
}

function view(routes, buses, dataAsOf = at) {
  return { venue, routes, buses, dataAsOf, stale: false };
}

test("US-41 D11 distances under 1 km in metres rounded to 10 m, otherwise in km with one decimal", () => {
  assert.equal(formatDistance(0), "0 m");
  assert.equal(formatDistance(994), "990 m");
  assert.equal(formatDistance(995), "1,0 km");
  assert.equal(formatDistance(999), "1,0 km");
  assert.equal(formatDistance(1000), "1,0 km");
  assert.equal(formatDistance(1649), "1,6 km");
});

test("US-41 D11 times are Lisbon's HH:MM, in summer and in winter", () => {
  assert.equal(formatTime("2026-07-01T23:59:00Z"), "00:59");
  assert.equal(formatTime("2026-12-01T23:59:00Z"), "23:59");
});

test("US-41 AC-1 one line per bus, nearest first, then one per route without a bus", () => {
  const lines = busLines(view(
    [{ externalRoute: "500", busCount: 2 }, { externalRoute: "502", busCount: 0 },
      { externalRoute: "200", name: "Hospital S. João", busCount: 1 }],
    [bus("a", "500", 350, "3412"), bus("b", "200", 640), bus("c", "500", 1649, "3398")]));

  assert.deepEqual(lines, [
    "Linha 500 · autocarro 3412 · a 350 m · posição às 22:14",
    "Linha 200 (Hospital S. João) · a 640 m · posição às 22:14",
    "Linha 500 · autocarro 3398 · a 1,6 km · posição às 22:14",
    "Linha 502 · nenhum autocarro perto agora",
  ]);
});

test("US-41 D11 a route name with HTML stays text", () => {
  const name = "<img src=x onerror=alert(1)>";

  assert.deepEqual(busLines(view([{ externalRoute: "500", name, busCount: 0 }], [])),
    [`Linha 500 (${name}) · nenhum autocarro perto agora`]);
});

test("US-41 D11 the section shows a list, or says why it cannot", () => {
  assert.equal(sectionState(200, view([{ externalRoute: "500", busCount: 0 }], [])), "list");
  assert.equal(sectionState(200, view([], [])), "noRoutes");
  const noImportYet = view([{ externalRoute: "500", busCount: 0 }], []);
  delete noImportYet.dataAsOf;
  assert.equal(sectionState(200, noImportYet), "noData");
  assert.equal(sectionState(404), "gone");
  assert.equal(sectionState(500), "error");
  assert.equal(sectionState(429), "error");
  assert.equal(sectionState("error"), "error");
  assert.equal(sectionState(200), "error");
});

test("US-41 D12 a 404 before any answer says it is preparing and keeps polling, then gives up after 6", () => {
  assert.equal(EARLY_NOT_FOUND_LIMIT, 6);
  let section = initialSection();
  for (let attempt = 1; attempt < EARLY_NOT_FOUND_LIMIT; attempt++) {
    section = nextSection(section, 404);
    assert.equal(section.status, "preparing", `attempt ${attempt}`);
    assert.equal(keepPolling(section), true, `attempt ${attempt}`);
  }
  section = nextSection(section, 404);
  assert.equal(section.status, "gone");
  assert.equal(keepPolling(section), false);
});

test("US-41 D12 an answer after 'preparing' shows it; a 404 after an answer stops at once", () => {
  const ready = nextSection(nextSection(initialSection(), 404), 200, view([{ externalRoute: "500", busCount: 0 }], []));
  assert.equal(ready.status, "list");
  const gone = nextSection(ready, 404);
  assert.equal(gone.status, "gone");
  assert.equal(keepPolling(gone), false);
  for (const status of [500, 429, "error"]) {
    assert.equal(keepPolling(nextSection(ready, status)), true, String(status));
  }
});

const listed = view([{ externalRoute: "500", busCount: 1 }], [bus("a", "500", 350, "3412")]);
const loading = initialSection();

test("US-41 D11 a failed poll keeps the last list on screen, never a 'no routes' or 'no data' answer", () => {
  const afterList = nextSection(nextSection(loading, 200, listed), 500);
  assert.equal(afterList.status, "error");
  assert.equal(afterList.view, listed);
  assert.equal(nextSection(afterList, "error").view, listed);

  const noRoutes = nextSection(loading, 200, view([], []));
  assert.equal(noRoutes.status, "noRoutes");
  assert.equal(nextSection(noRoutes, 500).view, undefined);
  assert.equal(nextSection(loading, "error").view, undefined);
});

test("US-41 D12 no 'Tentar novamente' while the gateway asks to wait (429, 503)", () => {
  const shown = nextSection(loading, 200, listed);
  assert.equal(nextSection(shown, 429).retryNow, false);
  assert.equal(nextSection(shown, 503).retryNow, false);
  assert.equal(nextSection(shown, 500).retryNow, true);
  assert.equal(nextSection(shown, "error").retryNow, true);
  assert.equal(nextSection(nextSection(shown, 429), 200, listed).retryNow, true);
});

const evening = new Date("2026-11-26T22:30:00Z");
const oneRoute = [{ externalRoute: "500", busCount: 1 }];
const title = "Informação em tempo real indisponível.";

test("US-42 AC-1 out of date: the warning, and the time of the last valid data", () => {
  const stale = { ...view(oneRoute, [bus("a", "500", 350)]), stale: true };

  assert.deepEqual(busNotice(stale, evening),
    { time: "Dados das 22:14", warning: { title, detail: "As posições podem estar desatualizadas." } });
});

test("US-42 AC-1 no valid data yet: the warning says so, with no time", () => {
  const never = { ...view(oneRoute, []), stale: true };
  delete never.dataAsOf;

  assert.deepEqual(busNotice(never, evening), { warning: { title, detail: "Ainda não há dados dos autocarros." } });
});

test("US-42 AC-2 up to date: the time and no warning", () => {
  assert.deepEqual(busNotice(view(oneRoute, []), evening), { time: "Dados das 22:14" });
});

test("US-42 D4 the day is given when the data is from another Lisbon day, at the time of the render", () => {
  const stale = { ...view(oneRoute, [], "2026-12-18T22:14:00Z"), stale: true };

  assert.equal(busNotice(stale, new Date("2026-12-18T23:59:00Z")).time, "Dados das 22:14");
  assert.equal(busNotice(stale, new Date("2026-12-19T00:01:00Z")).time, "Dados de 18/12 às 22:14");
  // 23:30 UTC in summer is 00:30 in Lisbon, the same day as 00:40
  assert.equal(busNotice(view(oneRoute, [], "2026-07-01T23:30:00Z"), new Date("2026-07-01T23:40:00Z")).time,
    "Dados das 00:30");
  // 22:50 and 23:10 UTC are one UTC day, but 23:50 and 00:10 in Lisbon are two
  assert.equal(busNotice(view(oneRoute, [], "2026-07-01T22:50:00Z"), new Date("2026-07-01T23:10:00Z")).time,
    "Dados de 01/07 às 23:50");
});

test("US-42 D4 an unreadable time is left out, and the warning stays", () => {
  assert.deepEqual(busNotice({ ...view(oneRoute, [], "ontem"), stale: true }, evening),
    { warning: { title, detail: "As posições podem estar desatualizadas." } });
});

test("US-42 D5 an event with no bus route has no warning and no time", () => {
  assert.deepEqual(busNotice({ ...view([], []), stale: true }, evening), {});
});

test("US-42 D6 a route with no bus speaks of the last data while it is out of date, and of now when it is not", () => {
  const routes = [{ externalRoute: "500", busCount: 1 }, { externalRoute: "502", busCount: 0 }];
  const fresh = view(routes, [bus("a", "500", 350)]);

  assert.deepEqual(busLines(fresh),
    ["Linha 500 · a 350 m · posição às 22:14", "Linha 502 · nenhum autocarro perto agora"]);
  assert.deepEqual(busLines({ ...fresh, stale: true }),
    ["Linha 500 · a 350 m · posição às 22:14", "Linha 502 · nenhum autocarro perto nos últimos dados"]);
});

test("US-42 D7 a failed poll keeps the list with its time, and its warning if it had one", () => {
  const fresh = view(oneRoute, [bus("a", "500", 350)]);

  for (const answer of [fresh, { ...fresh, stale: true }]) {
    for (const status of [500, 429, 503, "error"]) {
      const failed = nextSection(nextSection(initialSection(), 200, answer), status);
      assert.equal(failed.status, "error");
      assert.deepEqual(busNotice(failed.view, evening), busNotice(answer, evening));
      assert.equal(listedView(failed), answer);
    }
  }
});

test("US-42 D7 a failed poll with no valid data yet keeps the warning, and draws no empty map or list", () => {
  const never = { ...view(oneRoute, []), stale: true };
  delete never.dataAsOf;
  const noData = nextSection(initialSection(), 200, never);
  assert.equal(noData.status, "noData");
  assert.equal(listedView(noData), undefined);

  for (const status of [500, 429, 503, "error"]) {
    const failed = nextSection(noData, status);
    assert.equal(failed.status, "error");
    assert.deepEqual(busNotice(failed.view, evening), busNotice(never, evening));
    assert.equal(listedView(failed), undefined);
    assert.deepEqual(busNotice(nextSection(failed, status).view, evening), busNotice(never, evening));
  }
});

test("US-42 D7 an event with no bus route has no list, before or after a failed poll", () => {
  const noRoutes = nextSection(initialSection(), 200, { ...view([], []), stale: true });

  assert.equal(listedView(noRoutes), undefined);
  assert.equal(listedView(nextSection(noRoutes, 500)), undefined);
});
