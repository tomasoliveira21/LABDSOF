import { requestStatuses } from "../operations/labels.ts";
import type { MapVersion, ParticipantRequest, Position } from "../operations/types";

type Fields = { description: string; location: Position };
export type Pending = { fingerprint: string; id: string };
type Result = { saved: ParticipantRequest } | { error: string; refreshMap?: boolean };

export function prepareRequest(fields: Fields, previous?: Pending): Pending {
  const fingerprint = JSON.stringify(fields);
  return previous?.fingerprint === fingerprint ? previous : { fingerprint, id: crypto.randomUUID() };
}

export function firstAidPins(map?: MapVersion) {
  return map?.pointsOfInterest.filter(poi => poi.type === "FirstAid")
    .map(poi => ({ id: poi.poiId, label: poi.name, icon: "cross", ...poi.position })) ?? [];
}

const requestId = /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i;
const unconfirmed = "Não foi possível confirmar o envio. A equipa pode não ter recebido o pedido. Tenta novamente.";

function isConfirmation(value: unknown): value is ParticipantRequest {
  if (!value || typeof value !== "object") return false;
  const item = value as Partial<ParticipantRequest>;
  return typeof item.id === "string" && requestId.test(item.id) && typeof item.description === "string"
    && typeof item.status === "string" && Object.hasOwn(requestStatuses, item.status)
    && typeof item.updatedAt === "string" && Number.isFinite(Date.parse(item.updatedAt));
}

export async function sendHelpRequest(online: boolean, post: () => Promise<Response>): Promise<Result> {
  if (!online) return { error: "Pedido não enviado. Sem ligação à rede. Tenta novamente quando tiveres ligação." };
  try {
    const response = await post();
    if (response.status === 201 || response.status === 200) {
      const saved: unknown = await response.json();
      if (isConfirmation(saved)) return { saved };
    }
    if (response.status === 429) {
      const seconds = response.headers.get("Retry-After");
      return { error: seconds && /^\d+$/.test(seconds)
        ? `Pedido não enviado. Atingiste o limite de pedidos. Tenta novamente dentro de ${seconds} s.`
        : "Pedido não enviado. Atingiste o limite de pedidos. Aguarda antes de tentar novamente." };
    }
    if (response.status === 422) {
      return { error: "Pedido não enviado. O mapa ou o evento mudou. Confirma o local no mapa atualizado.", refreshMap: true };
    }
    if ([401, 403, 404].includes(response.status)) {
      return { error: "Pedido não enviado. O envio de pedidos para este evento não está disponível." };
    }
  } catch {
    // A lost response can follow a successful write. Retry with the same clientRequestId.
  }
  return { error: unconfirmed };
}
