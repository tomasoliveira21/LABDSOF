import assert from "node:assert/strict";
import test from "node:test";
import { entranceLine, entrancesOf } from "../src/operations/entranceView.ts";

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
