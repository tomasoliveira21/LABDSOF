import assert from "node:assert/strict";
import test from "node:test";
import { accuracyMatrix, locatePhone, locationSource, parseCoordinates, placePhone } from "../src/operations/phoneLocation.ts";

// A map whose image is turned 30 degrees and stretched: 400 m wide by 200 m high, around Porto.
const metre = { latitude: 1 / 111_195, longitude: 1 / (111_195 * Math.cos(41.1479 * Math.PI / 180)) };
const turn = Math.PI / 6;
function ground(x, y) {
  const right = (x - .5) * 400;
  const up = (.5 - y) * 200;
  return {
    latitude: 41.1479 + (right * Math.sin(turn) + up * Math.cos(turn)) * metre.latitude,
    longitude: -8.611 + (right * Math.cos(turn) - up * Math.sin(turn)) * metre.longitude,
  };
}
const reference = (x, y) => ({ position: { x, y }, ...ground(x, y) });
const points = [reference(.1, .1), reference(.9, .2), reference(.4, .9)];
const near = (actual, expected, margin) => assert.ok(Math.abs(actual - expected) <= margin, `${actual} is not ${expected}`);

test("US-23 AC-2 the phone's position lands on its place of a turned and stretched map", () => {
  for (const [x, y] of [[.1, .1], [.9, .2], [.5, .5], [.75, .8]]) {
    const placed = placePhone(points, { ...ground(x, y), accuracy: 12 });
    near(placed.point.x, x, .0002);
    near(placed.point.y, y, .0002);
    assert.equal(placed.point.accuracyMetres, 12);
    assert.equal(placed.point.source, "Gps");
  }
});

test("US-23 AC-2 only the rounded point, its source and its accuracy leave the browser", () => {
  const { point } = placePhone(points, { ...ground(1 / 3, 1 / 7), accuracy: 3.2, altitude: 90 });
  assert.deepEqual(Object.keys(point).sort(), ["accuracyMetres", "source", "x", "y"]);
  assert.equal(point.x, Math.round(point.x * 10_000) / 10_000);
  assert.equal(point.y, Math.round(point.y * 10_000) / 10_000);
});

test("US-23 AC-2 the accuracy is rounded up before the 50 m limit", () => {
  const at = accuracy => placePhone(points, { ...ground(.5, .5), accuracy });
  assert.equal(at(0).point.accuracyMetres, 1);
  assert.equal(at(.4).point.accuracyMetres, 1);
  assert.equal(at(49.1).point.accuracyMetres, 50);
  assert.equal(at(50).point.accuracyMetres, 50);
  assert.match(at(50.2).problem, /± 51 m/);
  assert.match(at(140).problem, /± 140 m/);
});

test("US-23 AC-2 a position outside the map image asks for the place on the map", () => {
  for (const [x, y] of [[-.01, .5], [1.01, .5], [.5, -.01], [.5, 1.01]]) {
    const placed = placePhone(points, { ...ground(x, y), accuracy: 5 });
    assert.match(placed.problem, /fora do mapa/);
    assert.equal(placed.point, undefined);
  }
  // An inaccurate position says nothing about being outside.
  assert.match(placePhone(points, { ...ground(3, 3), accuracy: 300 }).problem, /± 300 m/);
});

test("US-23 AC-2 a broken position never becomes a point", () => {
  assert.equal(placePhone(points, { latitude: NaN, longitude: 0, accuracy: 5 }).point, undefined);
  assert.equal(placePhone(points, { ...ground(.5, .5), accuracy: NaN }).point, undefined);
  assert.equal(placePhone([points[0], points[0], points[0]], { ...ground(.5, .5), accuracy: 5 }).point, undefined);
});

test("US-23 AC-2 a refused, failed or missing location falls back to the map", async () => {
  const refused = { getCurrentPosition: (_, fail) => fail({ code: 1 }) };
  for (const [geolocation, version] of [[refused, points], [undefined, points]]) {
    assert.match((await locatePhone(geolocation, version)).problem, /Sem localização do telemóvel/);
  }
});

test("US-23 AC-2 a map without reference points never asks for the permission", async () => {
  const geolocation = { getCurrentPosition: () => assert.fail("asked for the location") };
  assert.match((await locatePhone(geolocation, [])).problem, /Sem localização do telemóvel/);
});

test("US-23 AC-2 an allowed location is fresh, precise and placed", async () => {
  let options;
  const geolocation = { getCurrentPosition: (done, _, asked) => {
    options = asked;
    done({ coords: { ...ground(.5, .5), accuracy: 8 } });
  } };
  assert.equal((await locatePhone(geolocation, points)).point.accuracyMetres, 8);
  assert.equal(options.enableHighAccuracy, true);
  assert.equal(options.maximumAge, 0);
  assert.ok(options.timeout > 0);
});

test("US-23 AC-2 the accuracy circle has the map's scale", () => {
  const [a, b, c, d] = accuracyMatrix(points, 20);
  // 20 m along the image's own axes is 0.05 of its 400 m width and 0.1 of its 200 m height.
  const along = angle => ({ x: a * Math.cos(angle) + c * Math.sin(angle), y: b * Math.cos(angle) + d * Math.sin(angle) });
  near(along(turn).x, .05, .0002);
  near(along(turn).y, 0, .0002);
  near(along(turn + Math.PI / 2).x, 0, .0002);
  near(along(turn + Math.PI / 2).y, -.1, .0002);
  assert.equal(accuracyMatrix([], 20), undefined);
  assert.equal(accuracyMatrix([points[0], points[0], points[0]], 20), undefined);
});

test("US-23 AC-2 the control room reads where the location came from", () => {
  assert.equal(locationSource({ source: "Gps", accuracyMetres: 12 }), "Telemóvel · ±\u00a012\u00a0m");
  assert.equal(locationSource({ source: "Map", accuracyMetres: null }), "Marcado no mapa");
  assert.equal(locationSource({ source: "Gps", accuracyMetres: null }), "Telemóvel");
});

test("US-23 AC-2 coordinates are read as maps copy them and nothing else is", () => {
  assert.deepEqual(parseCoordinates("41.1479, -8.6110"), { latitude: 41.1479, longitude: -8.611 });
  assert.deepEqual(parseCoordinates("  -90,180 "), { latitude: -90, longitude: 180 });
  for (const text of ["", "41.1479", "41,1479, -8,6110", "41.1; -8.6", "91, 0", "0, 181", "a, b", "41.1, ", "1e1, 2"]) {
    assert.equal(parseCoordinates(text), undefined, text);
  }
});
