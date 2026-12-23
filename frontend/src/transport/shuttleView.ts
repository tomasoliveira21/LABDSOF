import { formatTime, otherLisbonDay } from "./busView.ts";

/** The answer of GET /api/v1/events/{eventId}/transport-options (Transports contract, US-39). */
export type ShuttleStatus = "Scheduled" | "Delayed" | "Cancelled";
export type TransportDeparture = { destination: string; scheduledAt: string; expectedAt?: string };
export type TransportOption = {
  optionId: string;
  mode: "Shuttle" | "ExternalBus";
  version: number;
  name?: string;
  externalRoute?: string;
  status: ShuttleStatus;
  delayMinutes?: number;
  note?: string;
  statusChangedAt?: string;
  lastUpdatedAt: string;
  stopPoiIds: string[];
  departures: TransportDeparture[];
};
export type TransportOptionList = { items: TransportOption[]; stops: { poiId: string; name: string }[] };

export type ShuttleCard = {
  id: string;
  name: string;
  status: ShuttleStatus;
  statusLine: string;
  stopsLine: string;
  departures: string[];
  departuresNote?: string;
};

/**
 * D10: one card per shuttle, in the order the API sends them; bus routes have their own section. `now` is the time of
 * the render, so a departure leaves the page once its time has passed.
 */
export function shuttleCards(list: TransportOptionList, now: Date): ShuttleCard[] {
  const names = new Map(list.stops.map(stop => [stop.poiId, stop.name]));
  return list.items.filter(option => option.mode === "Shuttle").map(option => ({
    id: option.optionId,
    name: option.name ?? "Shuttle",
    status: option.status,
    statusLine: statusLine(option, now),
    stopsLine: stopsLine(option, names),
    // Times on a cancelled shuttle would read as departures that still run
    ...(option.status === "Cancelled" ? { departures: [] } : nextDepartures(option, now)),
  }));
}

/** Always with a time: when the status was decided, or the last update of a shuttle that runs as planned (D7). */
function statusLine(option: TransportOption, now: Date): string {
  if (option.status === "Scheduled") return `Atualizado ${updatedAt(option.lastUpdatedAt, now)}`;
  const status = option.status === "Cancelled" ? "Cancelado" : `Atrasado ${option.delayMinutes} min`;
  return `${status} · atualizado ${updatedAt(option.statusChangedAt ?? option.lastUpdatedAt, now)}`;
}

function updatedAt(iso: string, now: Date): string {
  const day = otherLisbonDay(new Date(iso), now);
  return day ? `a ${day} às ${formatTime(iso)}` : `às ${formatTime(iso)}`;
}

/** D6: a stop with no name in the answer was removed, so it is left out. */
function stopsLine(option: TransportOption, names: Map<string, string>): string {
  const known = option.stopPoiIds.map(id => names.get(id)).filter(name => name !== undefined);
  return known.length > 0 ? `Paragens: ${known.join(", ")}` : "Paragens por indicar.";
}

/** The departures not past yet, by the time that counts: the expected one, or the scheduled one without it. */
function nextDepartures(option: TransportOption, now: Date): Pick<ShuttleCard, "departures" | "departuresNote"> {
  if (option.departures.length === 0) return { departures: [], departuresNote: "Horário por anunciar." };
  const next = option.departures
    .map(departure => ({ departure, time: new Date(departure.expectedAt ?? departure.scheduledAt).getTime() }))
    .filter(({ time }) => time >= now.getTime())
    .sort((one, other) => one.time - other.time)
    .map(({ departure }) => departureLine(departure, now));
  return next.length > 0 ? { departures: next } : { departures: [], departuresNote: "Sem mais partidas." };
}

function departureLine({ destination, scheduledAt, expectedAt }: TransportDeparture, now: Date): string {
  const counts = expectedAt ?? scheduledAt;
  const day = otherLisbonDay(new Date(counts), now);
  const line = `${destination} · ${day ? `${day} ` : ""}às ${formatTime(counts)}`;
  if (!expectedAt) return line;
  // The original time says its day when it is not the new one's, or a delay past midnight would read as a mistake
  const before = otherLisbonDay(new Date(scheduledAt), new Date(expectedAt));
  return `${line} (em vez ${before ? `de ${before} às` : "das"} ${formatTime(scheduledAt)})`;
}

/**
 * D9: what the section says when a read fails, and whether it offers another try. A refusal (a 404) after an answer
 * means the event is no longer there for this user, removed or suspended, so another try would only be refused again.
 * Before any answer it may be a member who has just joined, whose copy has not reached Transports yet.
 */
export function failedRead({ refused, answered }: { refused: boolean; answered: boolean }) {
  return refused && answered
    ? { text: "Este evento não está disponível.", retry: false }
    : { text: "Não foi possível carregar os shuttles.", retry: true };
}
