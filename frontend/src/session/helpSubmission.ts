import { requestStatuses } from "../operations/labels.ts";
import type { PhonePoint } from "../operations/phoneLocation";
import type { MapVersion, ParticipantRequest, Position } from "../operations/types";

type Fields = { description: string; location: Position | (Position & PhonePoint) };
export type Pending = { fingerprint: string; id: string; uncertain: boolean };
type Result = { saved: ParticipantRequest } | { error: string; pending?: Pending; refreshMap?: boolean };
type Submission = {
  fields: Fields;
  previous?: Pending;
  online: boolean;
  signal: AbortSignal;
  post: (init: RequestInit) => Promise<Response>;
};

/**
 * Whether this is still the place of a request whose reply was lost (US-23 AC-2 D2). The form keeps such a place until
 * the participant changes it, whatever happens to the description: a new position would send the request twice (US-25).
 */
export function isUnconfirmedPlace(pending: Pending | undefined, location: Fields["location"] | undefined) {
  if (!pending?.uncertain || !location) return false;
  const { location: sent } = JSON.parse(pending.fingerprint) as Fields;
  return JSON.stringify(sent) === JSON.stringify(location);
}

export function firstAidPins(map?: Pick<MapVersion, "pointsOfInterest">) {
  return map?.pointsOfInterest.filter(poi => poi.type === "FirstAid")
    .map(poi => ({ id: poi.poiId, label: poi.name, icon: "cross", ...poi.position })) ?? [];
}

const requestId = /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i;
const unconfirmed = "Não foi possível confirmar o envio. A equipa pode não ter recebido o pedido. Consulta «Os meus pedidos» antes de o alterar.";

function isConfirmation(value: unknown): value is ParticipantRequest {
  if (!value || typeof value !== "object") return false;
  const item = value as Partial<ParticipantRequest>;
  return typeof item.id === "string" && requestId.test(item.id) && typeof item.description === "string"
    && typeof item.status === "string" && Object.hasOwn(requestStatuses, item.status)
    && typeof item.updatedAt === "string" && Number.isFinite(Date.parse(item.updatedAt));
}

function lostConfirmation(pending: Pending) {
  return { error: unconfirmed, pending: { ...pending, uncertain: true } };
}

function rejection(pending: Pending, reason: string) {
  // A gateway refusal says nothing about an earlier POST whose reply was lost.
  const prefix = pending.uncertain ? unconfirmed : "Pedido não enviado.";
  return { error: `${prefix} ${reason}`, pending };
}

function handleFailure(response: Response, pending: Pending): Result {
  switch (response.status) {
    case 400:
      return rejection(pending, "Verifica a descrição e o local assinalado.");
    case 409:
      // Reports already used this ID for different content. Retire it.
      return { error: "Pedido não enviado. A referência já foi usada noutro pedido. Reenvia para obter uma nova referência." };
    case 401:
    case 403:
    case 404:
      return rejection(pending, "O envio de pedidos para este evento não está disponível.");
    case 422:
      return { ...rejection(pending, "O mapa ou o evento mudou. Confirma o local no mapa atualizado."), refreshMap: true };
    case 429: {
      const seconds = response.headers.get("Retry-After");
      return rejection(pending, seconds && /^\d+$/.test(seconds)
        ? `Atingiste o limite de pedidos. Tenta novamente dentro de ${seconds} s.`
        : "Atingiste o limite de pedidos. Aguarda antes de tentar novamente.");
    }
    default:
      return lostConfirmation(pending);
  }
}

export async function sendHelpRequest({ fields, previous, online, signal, post }: Submission): Promise<Result> {
  const fingerprint = JSON.stringify(fields);
  const pending = previous?.fingerprint === fingerprint ? previous : { fingerprint, id: crypto.randomUUID(), uncertain: false };
  if (!online) return rejection(pending, "Sem ligação à rede. Tenta novamente quando tiveres ligação.");

  // Forward unmount and timeout through one signal, including while reading the response body.
  const controller = new AbortController();
  const stop = () => controller.abort();
  if (signal.aborted) return { error: "Envio cancelado.", pending };
  signal.addEventListener("abort", stop, { once: true });
  const timer = setTimeout(stop, 15_000);
  try {
    const response = await post({
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ ...fields, clientRequestId: pending.id }),
      signal: controller.signal,
    }).catch(() => undefined);
    if (response && !controller.signal.aborted) {
      if (response.status !== 201 && response.status !== 200) return handleFailure(response, pending);
      const saved: unknown = await response.json().catch(() => undefined);
      if (!controller.signal.aborted && isConfirmation(saved)) return { saved };
    }
    return lostConfirmation(pending);
  } finally {
    clearTimeout(timer);
    signal.removeEventListener("abort", stop);
  }
}
