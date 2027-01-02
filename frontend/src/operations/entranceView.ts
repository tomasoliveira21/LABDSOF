import { formatTime, otherLisbonDay } from "../transport/busView.ts";
import { entranceStates } from "./labels.ts";
import type { EntranceStatus, PointOfInterest } from "./types";

const byName = new Intl.Collator("pt-PT", { numeric: true });

/** The entrances of a map in the order people look for them: Porta 2 before Porta 10. */
export function entrancesOf(points: PointOfInterest[]) {
  return points.filter(point => point.type === "Entrance").sort((a, b) => byName.compare(a.name, b.name));
}

/** As long as a report of a queue lasts (features.md §6.1): after this, the queue may well be another. A closed gate is not a queue (US-60 D2). */
const recent = 30 * 60 * 1000;

/** What the participant reads of an entrance: nothing until the team sets a status (US-60 AC-1). */
export function entranceNotice({ entranceStatus: status }: Pick<PointOfInterest, "entranceStatus">, now: Date) {
  if (!status) return undefined;
  const old = status.state !== "Closed" && now.getTime() - Date.parse(status.updatedAt) > recent;
  const day = otherLisbonDay(new Date(status.updatedAt), now);
  return {
    old, state: status.state,
    tag: `${entranceStates[status.state]} · ${day ? `${day} ` : ""}${formatTime(status.updatedAt)}`,
    line: entranceLine(status, now) + (old ? " · pode ter mudado" : ""),
  };
}

/** The status with the time of its update, and the day when it is not today's (US-59 AC-1). */
export function entranceLine(status: EntranceStatus | undefined, now: Date) {
  if (!status) return "Sem estado definido";
  const day = otherLisbonDay(new Date(status.updatedAt), now);
  return `${entranceStates[status.state]} · atualizado ${day ? `a ${day} ` : ""}às ${formatTime(status.updatedAt)}`;
}
