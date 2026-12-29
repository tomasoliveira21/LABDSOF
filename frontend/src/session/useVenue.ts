import { useEffect, useEffectEvent, useRef, useState } from "react";
import { ApiError, assertOk, errorMessage, eventApi, jsonApi } from "../operations/api";
import type { MapVersion } from "../operations/types";
import { apiFetch } from "./client";
import { accessDenied } from "./announcementFeed";
import type { Venue } from "./weakNetwork";

export type VenueState = { data?: Venue; loading?: boolean; verified?: boolean; error?: string; denied?: boolean; refresh?: () => void };

async function readImage(eventId: string, version: number, signal: AbortSignal, preview: boolean) {
  const response = await assertOk(await apiFetch(`${eventApi(eventId)}/map-versions/${version}/image${preview ? "?preview=true" : ""}`, {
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

async function readVenue(eventId: string, previous: Venue | undefined, signal: AbortSignal,
  onPoints: (data: Venue) => void, preview = false): Promise<VenueState> {
  let fallback = previous;
  try {
    const map = await jsonApi<MapVersion>(`${eventApi(eventId)}/map-versions/current`, {
      signal: AbortSignal.any([signal, AbortSignal.timeout(20_000)]), cache: "no-store",
    });
    signal.throwIfAborted();
    const checked = new Date().toISOString();
    // Keep a complete older map together. On first load, show points
    // immediately, even when the PNG is slow or never arrives.
    if (!previous?.image) {
      fallback = { ...map, checked };
      onPoints(fallback);
    }
    let image = previous?.version === map.version ? previous.image : undefined;
    if (image) preview = Boolean(previous?.preview);
    else {
      const pngSignal = AbortSignal.any([signal, AbortSignal.timeout(180_000)]);
      image = await readImage(eventId, map.version, pngSignal, preview);
      pngSignal.throwIfAborted();
    }
    return { data: { ...map, image, preview, checked }, verified: true };
  } catch (error) {
    if (signal.aborted) return {};
    const status = error instanceof ApiError ? error.response.status : undefined;
    const unavailable = status !== undefined && accessDenied(status);
    return { data: unavailable ? undefined : fallback, error: errorMessage(error),
      denied: status === 401 || status === 403 };
  }
}

// Begin the two authenticated reads while the account and memberships load.
// The page can render the points as soon as it has access, even on a slow PNG.
export function preloadVenue(eventId: string, signal: AbortSignal) {
  let publish!: (data?: Venue) => void;
  const points = new Promise<Venue | undefined>(resolve => { publish = resolve; });
  const result = readVenue(eventId, undefined, signal, publish, true).finally(() => publish());
  return { eventId, points, result };
}
export type VenuePreload = ReturnType<typeof preloadVenue>;

// EventPage owns the last complete pair across tabs of the participant UI.
// A failed or superseded PNG download must never move new pins onto the old image.
export function useVenue(eventId: string, enabled: boolean | undefined, online: boolean, initial?: Venue,
  preload?: VenuePreload): VenueState {
  const pending = useRef(preload);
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
    setState({ data: previous, loading: true });
    const preload = pending.current;
    pending.current = undefined;
    function showPoints(data?: Venue) {
      if (data && !controller.signal.aborted) setState({ data, loading: true });
    }
    void preload?.points.then(showPoints);
    const read = preload?.result ?? readVenue(eventId, previous, controller.signal, showPoints);
    void read.then(next => {
      if (!controller.signal.aborted) setState(next);
    });
    return () => controller.abort();
  }, [eventId, enabled, online, revision]);

  function refresh() {
    setState(current => ({ ...current, verified: false, loading: true }));
    setRevision(n => n + 1);
  }
  return { ...state, refresh: online ? refresh : undefined };
}
