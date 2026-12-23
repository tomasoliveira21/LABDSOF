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

export function checkInFeedback(status: number) {
  if (status === 204) return { notice: "Presença registada.", retry: false };
  if (status === 422) return { notice: "O evento não está a decorrer. A presença não foi registada.", retry: false };
  if (status === 400 || status === 403) return { error: "Código inválido. Lê o QR de presença no recinto.", retry: false };
  if (status === 404) return { error: "Não tens acesso a este evento.", retry: false };
  if (status === 401) return { error: "Inicia sessão e volta a ler o QR de presença.", retry: false };
  return { error: "Não foi possível confirmar a presença.", retry: true };
}
