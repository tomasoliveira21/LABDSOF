import type { Point, ReferencePoint } from "./types";

/** Above this the participant marks the place on the map, and Reports refuses the request (spec US-23 AC-2 D9). */
const maxAccuracy = 50;
const metresPerDegree = 111_195;
const unavailable = "Sem localização do telemóvel. Assinala onde estás na planta.";

export type PhonePoint = Point & { source: "Gps"; accuracyMetres: number };
export type PhonePlace = { point: PhonePoint; problem?: undefined } | { point?: undefined; problem: string };
type Coordinates = { latitude: number; longitude: number };

/** The affine transform the three reference points fix (ADR-007 decision 6), from metres around the first one. */
function transform(points: ReferencePoint[]) {
  if (points.length !== 3) return undefined;
  const [origin, second, third] = points as [ReferencePoint, ReferencePoint, ReferencePoint];
  // A venue is small enough for a flat ground: a degree of longitude shrinks with the latitude.
  const metres = ({ latitude, longitude }: Coordinates) => ({
    east: (longitude - origin.longitude) * metresPerDegree * Math.cos(origin.latitude * Math.PI / 180),
    north: (latitude - origin.latitude) * metresPerDegree,
  });
  const p = metres(second);
  const q = metres(third);
  const area = p.east * q.north - q.east * p.north;
  if (!area) return undefined;
  const solve = (axis: "x" | "y") => {
    const start = origin.position[axis];
    const u = second.position[axis] - start;
    const v = third.position[axis] - start;
    return { start, east: (u * q.north - v * p.north) / area, north: (v * p.east - u * q.east) / area };
  };
  return { metres, x: solve("x"), y: solve("y") };
}

/** Runs in the browser, so latitude and longitude never leave the phone (M-1). */
export function placePhone(points: ReferencePoint[], position: Coordinates & { accuracy: number }): PhonePlace {
  const map = transform(points);
  if (!map) return { problem: unavailable };
  const accuracyMetres = Math.max(1, Math.ceil(position.accuracy));
  if (accuracyMetres > maxAccuracy) {
    return { problem: `A localização tem ± ${accuracyMetres} m. Assinala o sítio na planta.` };
  }
  const { east, north } = map.metres(position);
  const x = map.x.start + map.x.east * east + map.x.north * north;
  const y = map.y.start + map.y.east * east + map.y.north * north;
  if (!Number.isFinite(x + y + accuracyMetres)) return { problem: unavailable };
  if (x < 0 || x > 1 || y < 0 || y > 1) {
    return { problem: "Pareces estar fora do mapa do recinto. Assinala o sítio na planta." };
  }
  const round = (value: number) => Math.round(value * 10_000) / 10_000;
  return { point: { x: round(x), y: round(y), source: "Gps", accuracyMetres } };
}

/** Asks for the permission only when the map can use the answer. The browser's timeout starts after the permission. */
export function locatePhone(geolocation: Geolocation | undefined, points: ReferencePoint[]): Promise<PhonePlace> {
  return new Promise(resolve => {
    if (!geolocation || points.length !== 3) {
      resolve({ problem: unavailable });
      return;
    }
    geolocation.getCurrentPosition(({ coords }) => resolve(placePhone(points, coords)),
      () => resolve({ problem: unavailable }), { enableHighAccuracy: true, maximumAge: 0, timeout: 10_000 });
  });
}

/** SVG matrix (a, b, c, d) that draws a circle of radius 1 as this many metres on a 1 by 1 map. */
export function accuracyMatrix(points: ReferencePoint[], metres: number) {
  const map = transform(points);
  return map && [map.x.east * metres, map.y.east * metres, map.x.north * metres, map.y.north * metres] as const;
}

export function locationSource({ source, accuracyMetres }: { source: "Map" | "Gps"; accuracyMetres: number | null }) {
  if (source === "Map") return "Marcado no mapa";
  return accuracyMetres === null ? "Telemóvel" : `Telemóvel · ±\u00a0${accuracyMetres}\u00a0m`;
}

/** "41.1479, -8.6110", as map sites copy it. */
export function parseCoordinates(text: string): Coordinates | undefined {
  const match = /^\s*(-?\d{1,2}(?:\.\d+)?)\s*,\s*(-?\d{1,3}(?:\.\d+)?)\s*$/.exec(text);
  if (!match) return undefined;
  const latitude = Number(match[1]);
  const longitude = Number(match[2]);
  return Math.abs(latitude) <= 90 && Math.abs(longitude) <= 180 ? { latitude, longitude } : undefined;
}
