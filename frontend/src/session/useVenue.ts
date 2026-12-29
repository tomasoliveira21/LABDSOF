import { useEffect, useEffectEvent, useState } from "react";
import { ApiError, assertOk, errorMessage, eventApi, jsonApi } from "../operations/api";
import type { MapVersion } from "../operations/types";
import { apiFetch } from "./client";
import { accessDenied } from "./announcementFeed";
import type { Venue } from "./weakNetwork";

export type VenueState = { data?: Venue; loading?: boolean; error?: string; denied?: boolean; refresh?: () => void };

async function readImage(eventId: string, version: number, signal: AbortSignal) {
  const response = await assertOk(await apiFetch(`${eventApi(eventId)}/map-versions/${version}/image`, {
    signal, cache: "no-store", headers: { Accept: "image/png, application/problem+json" },
  }));
  const blob = await response.blob();
  if (blob.type !== "image/png") throw new Error("Expected a PNG map");
  const reader = new FileReader();
  const url = await new Promise<string>((resolve, reject) => {
    reader.onload = () => resolve(String(reader.result));
    reader.onerror = () => reject(reader.error);
    reader.readAsDataURL(blob);
  });
  const image = new Image();
  image.src = url;
  await image.decode();
  return url;
}

// EventPage owns the last complete pair across tabs of the participant UI.
// A failed or superseded PNG download must never move new pins onto the old image.
export function useVenue(eventId: string, enabled: boolean, viewingMap: boolean, online: boolean): VenueState {
  const [state, setState] = useState<VenueState>({});
  const [revision, setRevision] = useState(0);
  const lastVenue = useEffectEvent(() => state.data);
  useEffect(() => {
    if (!enabled || !online) return;
    const controller = new AbortController();
    const signal = AbortSignal.any([controller.signal, AbortSignal.timeout(20_000)]);
    const previous = lastVenue();
    async function read() {
      try {
        const map = await jsonApi<MapVersion>(`${eventApi(eventId)}/map-versions/current`, { signal, cache: "no-store" });
        const checked = new Date().toISOString();
        const image = previous?.version === map.version ? previous.image : await readImage(eventId, map.version, signal);
        signal.throwIfAborted();
        setState({ data: { ...map, image, checked } });
      } catch (error) {
        if (controller.signal.aborted) return;
        const status = error instanceof ApiError ? error.response.status : undefined;
        const unavailable = status !== undefined && accessDenied(status);
        setState({ data: unavailable ? undefined : previous, error: errorMessage(error),
          denied: status === 401 || status === 403 });
      }
    }
    void read();
    return () => controller.abort();
  }, [eventId, enabled, viewingMap, online, revision]);

  return { ...state, loading: online && !state.data && !state.error, refresh: online ? () => setRevision(n => n + 1) : undefined };
}
