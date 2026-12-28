import { eventIdFromPath } from "./eventPath.ts";

export function venueUrl(origin: string, eventId: string, code: string) {
  return new URL(`/events/${eventId}#check-in=${code}`, origin).href;
}

export function venueScan(url: URL) {
  const eventId = eventIdFromPath(url.pathname);
  if (!eventId || !url.hash.startsWith("#check-in=")) return undefined;
  const venueCode = /^#check-in=([0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})$/.exec(url.hash)?.[1];
  return { eventId, venueCode };
}

export type ActiveScan = NonNullable<ReturnType<typeof venueScan>> & { userId: string; sequence: number };

/** Keep a scan only for this account's visit to the event, independent of the selected view. */
export function visitEvent(location: URL, userId: string | undefined, previous?: ActiveScan) {
  const incoming = venueScan(location);
  if (userId && incoming) {
    const clean = new URL(location);
    clean.hash = "";
    return { location: clean, scan: { ...incoming, userId, sequence: (previous?.sequence ?? 0) + 1 } };
  }
  const sameVisit = previous && previous.userId === userId && previous.eventId === eventIdFromPath(location.pathname);
  return { location, scan: sameVisit ? previous : undefined };
}

export function checkInFeedback(status: number) {
  if (status === 204) return {
    notice: "Presença registada. Para este evento contar, a opção «Ganhar distintivos» tem de estar ativa na primeira leitura válida do QR.",
    retry: false,
  };
  if (status === 422) return { notice: "O evento não está a decorrer. A presença não foi registada.", retry: false };
  if (status === 400 || status === 403) return { error: "Código inválido. Lê o QR de presença no recinto.", retry: false };
  if (status === 404) return { error: "Ainda não foi possível confirmar o acesso ao evento.", retry: true };
  if (status === 401) return { error: "Inicia sessão e volta a ler o QR de presença.", retry: false };
  return { error: "Não foi possível confirmar a presença.", retry: true };
}
