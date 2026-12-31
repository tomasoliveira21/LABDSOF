import assert from "node:assert/strict";
import test from "node:test";
import { poiTypes } from "../src/operations/labels.ts";
import { emptyFilterMessage, filterPoints, mapFilters } from "../src/operations/mapFilter.ts";

const points = Object.keys(poiTypes).flatMap(type => [{ poiId: type + 1, type }, { poiId: type + 2, type }]);

test("US-22 AC-1 the first-aid filter leaves only the first-aid points", () => {
  assert.deepEqual(filterPoints(points, "FirstAid").map(point => point.poiId), ["FirstAid1", "FirstAid2"]);
});

test("US-22 AC-1 every filter but the first shows its own type and no other", () => {
  const types = Object.keys(mapFilters).filter(filter => filter !== "All");
  assert.deepEqual(types, ["Entrance", "Stage", "Wc", "FirstAid", "Information", "TransportStop"]);
  for (const type of types) {
    assert.deepEqual([...new Set(filterPoints(points, type).map(point => point.type))], [type]);
  }
});

test("US-22 D2 without a filter every point is there, those of type Other included", () => {
  assert.equal(filterPoints(points, "All").length, points.length);
});

test("US-22 AC-2 a type the map does not have leaves nothing and is named in the message", () => {
  assert.deepEqual(filterPoints([{ poiId: "1", type: "Stage" }], "Wc"), []);
  assert.equal(emptyFilterMessage("Wc"), "Este mapa não tem nenhum ponto do tipo «WC».");
  assert.equal(emptyFilterMessage("FirstAid"), "Este mapa não tem nenhum ponto do tipo «Primeiros socorros».");
});

test("US-22 AC-2 a map with no points at all does not blame the filter", () => {
  assert.equal(emptyFilterMessage("All"), "Este mapa ainda não tem pontos de referência.");
});
