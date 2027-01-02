import { formatTime, otherLisbonDay } from "../transport/busView.ts";
import { entranceStates } from "./labels.ts";
import type { EntranceStatus, PointOfInterest } from "./types";

const byName = new Intl.Collator("pt-PT", { numeric: true });

/** The entrances of a map in the order people look for them: Porta 2 before Porta 10. */
export function entrancesOf(points: PointOfInterest[]) {
  return points.filter(point => point.type === "Entrance").sort((a, b) => byName.compare(a.name, b.name));
}

/** The status with the time of its update, and the day when it is not today's (US-59 AC-1). */
export function entranceLine(status: EntranceStatus | undefined, now: Date) {
  if (!status) return "Sem estado definido";
  const day = otherLisbonDay(new Date(status.updatedAt), now);
  return `${entranceStates[status.state]} · atualizado ${day ? `a ${day} ` : ""}às ${formatTime(status.updatedAt)}`;
}
