import { formatTime } from "./busView.ts";

/** The answer of GET /api/v1/events/{eventId}/transport-source-status (Transports contract, US-43). */
export type TransportSourceStatus = { available: boolean; lastValidImportAt?: string; busRouteCount: number };
export type SourceWarning = { title: string; detail: string };

const day = new Intl.DateTimeFormat("pt-PT", { day: "2-digit", month: "2-digit", timeZone: "Europe/Lisbon" });
const lisbonDate = new Intl.DateTimeFormat("pt-PT", {
  year: "numeric", month: "2-digit", day: "2-digit", timeZone: "Europe/Lisbon",
});

const ADVICE = "Avisem os participantes por outro meio.";

/**
 * D4, D7: the warning for a source that is down, or undefined when there is nothing to say (no answer yet, the source
 * is available, or the event has no bus route). The day is added when the Lisbon calendar date of the last valid
 * import is not today's; `now` is the time of the render, so a warning left on screen across midnight shows the day.
 */
export function sourceWarning(status: TransportSourceStatus | undefined, now: Date): SourceWarning | undefined {
  if (!status || status.available || status.busRouteCount === 0) return undefined;
  const title = "Fonte de transportes indisponível.";
  if (!status.lastValidImportAt) {
    return { title, detail: `Ainda não há dados válidos dos autocarros. ${ADVICE}` };
  }
  const last = new Date(status.lastValidImportAt);
  if (Number.isNaN(last.getTime())) return { title, detail: ADVICE };
  const sameDay = lisbonDate.format(last) === lisbonDate.format(now);
  const time = `às ${formatTime(status.lastValidImportAt)}`;
  const when = sameDay ? time : `de ${day.format(last)} ${time}`;
  return { title, detail: `Últimos dados válidos ${when}. ${ADVICE}` };
}
