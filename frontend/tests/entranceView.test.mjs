import assert from "node:assert/strict";
import test from "node:test";
import { entranceLine, entranceNotice, entrancesOf } from "../src/operations/entranceView.ts";

const now = new Date("2027-05-02T22:20:00Z");
const point = (name, type = "Entrance") => ({ poiId: name, type, name, position: { x: 0, y: 0 } });

test("US-59 AC-1 the status is shown with the time of the update, in Lisbon", () => {
  assert.equal(entranceLine({ state: "LongQueue", updatedAt: "2027-05-02T22:15:30Z" }, now), "Fila longa · atualizado às 23:15");
  assert.equal(entranceLine({ state: "Closed", updatedAt: "2027-05-02T22:15:30Z" }, now), "Fechada · atualizado às 23:15");
});

test("US-59 AC-1 a status of another day says which day", () => {
  assert.equal(entranceLine({ state: "ShortQueue", updatedAt: "2027-05-01T21:00:00Z" }, now), "Fila curta · atualizado a 01/05 às 22:00");
});

test("US-59 AC-1 an entrance nobody updated has no status", () => {
  assert.equal(entranceLine(undefined, now), "Sem estado definido");
});

test("US-59 AC-1 only the entrances are listed, Porta 2 before Porta 10", () => {
  const points = [point("Porta 10"), point("Palco", "Stage"), point("Porta 2")];
  assert.deepEqual(entrancesOf(points).map(({ name }) => name), ["Porta 2", "Porta 10"]);
});

const gate = (state, updatedAt) => ({ ...point("Porta 2"), entranceStatus: { state, updatedAt } });

test("US-60 AC-1 Gate 2 marked as long queue is on the map with the time of the update", () => {
  assert.deepEqual(entranceNotice(gate("LongQueue", "2027-05-02T22:15:30Z"), now),
    { old: false, state: "LongQueue", tag: "Fila longa · 23:15", line: "Fila longa · atualizado às 23:15" });
});

test("US-60 D2 after 30 minutes a status says that it may have changed", () => {
  assert.equal(entranceNotice(gate("LongQueue", "2027-05-02T21:50:00Z"), now).old, false);
  const old = entranceNotice(gate("LongQueue", "2027-05-02T21:49:59Z"), now);
  assert.equal(old.old, true);
  assert.equal(old.line, "Fila longa · atualizado às 22:49 · pode ter mudado");
});

test("US-60 D2 a closed entrance does not get old, and keeps its time", () => {
  assert.deepEqual(entranceNotice(gate("Closed", "2027-05-02T19:00:00Z"), now),
    { old: false, state: "Closed", tag: "Fechada · 20:00", line: "Fechada · atualizado às 20:00" });
});

test("US-60 D2 the tag of a status of another day has the day", () => {
  assert.equal(entranceNotice(gate("ShortQueue", "2027-05-01T21:00:00Z"), now).tag, "Fila curta · 01/05 22:00");
});

test("US-60 AC-1 a place with no status shows nothing", () => {
  assert.equal(entranceNotice(point("Porta 3"), now), undefined);
});
