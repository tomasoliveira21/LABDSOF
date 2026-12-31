import { poiTypes } from "./labels.ts";
import type { PointOfInterest } from "./types";

type PoiType = PointOfInterest["type"];

/** One type of place per filter, so that "Primeiros socorros" never shows anything else (US-22 AC-1). */
export const mapFilters = {
  All: "Tudo", Entrance: "Entradas", Stage: "Palcos", Wc: "WC", FirstAid: "Primeiros socorros",
  Information: "Informações", TransportStop: "Paragens",
} as const satisfies Partial<Record<PoiType | "All", string>>;
export type MapFilter = keyof typeof mapFilters;

export function filterPoints<T extends { type: PoiType }>(points: T[], filter: MapFilter) {
  return filter === "All" ? points : points.filter(point => point.type === filter);
}

/** What to say when the filter leaves no point on the map (US-22 AC-2). */
export function emptyFilterMessage(filter: MapFilter) {
  return filter === "All" ? "Este mapa ainda não tem pontos de referência."
    : `Este mapa não tem nenhum ponto do tipo «${poiTypes[filter]}».`;
}
