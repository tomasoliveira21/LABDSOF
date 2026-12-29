import { useEffect, useEffectEvent, useState } from "react";
import { ApiError, assertOk, errorMessage, eventApi, jsonApi } from "../operations/api";
import type { MapVersion } from "../operations/types";
import { apiFetch } from "./client";
import { accessDenied } from "./announcementFeed";
import type { Venue } from "./weakNetwork";

export type VenueState = { data?: Venue; loading?: boolean; verified?: boolean; error?: string; denied?: boolean; refresh?: () => void };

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
export function useVenue(eventId: string, enabled: boolean | undefined, online: boolean, initial?: Venue): VenueState {
  const [state, setState] = useState<VenueState>({ data: initial });
  const [revision, setRevision] = useState(0);
  const lastVenue = useEffectEvent(() => state.data);
  useEffect(() => {
    // Keep the saved copy until the event lookup has answered.
    if (enabled === undefined) return;
    if (!enabled) {
      setState({});
      return;
    }
    if (!online) {
      setState(current => ({ ...current, loading: false, verified: false }));
      return;
    }
    const controller = new AbortController();
    const previous = lastVenue();
    async function read() {
      let fallback = previous;
      setState({ data: previous, loading: true });
      try {
        const map = await jsonApi<MapVersion>(`${eventApi(eventId)}/map-versions/current`, {
          signal: AbortSignal.any([controller.signal, AbortSignal.timeout(20_000)]), cache: "no-store",
        });
        controller.signal.throwIfAborted();
        const checked = new Date().toISOString();
        // Keep a complete older map together. On first load, show points
        // immediately, even when the PNG is slow or never arrives.
        if (!previous?.image) {
          fallback = { ...map, checked };
          setState({ data: fallback, loading: true });
        }
        let image = previous?.version === map.version ? previous.image : undefined;
        if (!image) {
          const signal = AbortSignal.any([controller.signal, AbortSignal.timeout(180_000)]);
          image = await readImage(eventId, map.version, signal);
          signal.throwIfAborted();
        }
        setState({ data: { ...map, image, checked }, verified: true });
      } catch (error) {
        if (controller.signal.aborted) return;
        const status = error instanceof ApiError ? error.response.status : undefined;
        const unavailable = status !== undefined && accessDenied(status);
        setState({ data: unavailable ? undefined : fallback, error: errorMessage(error),
          denied: status === 401 || status === 403 });
      }
    }
    void read();
    return () => controller.abort();
  }, [eventId, enabled, online, revision]);

  function refresh() {
    setState(current => ({ ...current, verified: false, loading: true }));
    setRevision(n => n + 1);
  }
  return { ...state, refresh: online ? refresh : undefined };
}
