import { ApiError } from "./http";
import { apiFetch } from "../session/client";

export type ApiPath = `/api/v1/${string}`;

export function eventApi(eventId: string): ApiPath {
  return `/api/v1/events/${eventId}`;
}

export { ApiError, awaitProjection } from "./http";

export function errorMessage(error: unknown) {
  return error instanceof ApiError ? error.message : "Não foi possível contactar o serviço. Tenta novamente.";
}

export async function assertOk(response: Response) {
  if (response.ok) return response;
  const problem = await response.json().catch(() => undefined) as { detail?: string } | undefined;
  throw new ApiError(response, problem?.detail);
}

export async function jsonApi<T>(path: ApiPath, init: RequestInit = {}): Promise<T> {
  const response = await assertOk(await apiFetch(path, init));
  return response.status === 204 ? undefined as T : response.json();
}

export function writeApi<T = void>(path: ApiPath, method: "POST" | "PUT" | "PATCH" | "DELETE", body?: unknown) {
  if (body === undefined) return jsonApi<T>(path, { method });
  if (body instanceof FormData) return jsonApi<T>(path, { method, body });
  return jsonApi<T>(path, { method, headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
}
