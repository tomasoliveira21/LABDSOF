import { useEffect, useEffectEvent, useRef, useState } from "react";
import { ApiError, assertOk, errorMessage, eventApi, jsonApi } from "../operations/api";
import type { MapVersion } from "../operations/types";
import { apiFetch } from "./client";
import { accessDenied } from "./announcementFeed";
import type { Venue } from "./weakNetwork";

export type VenueState = { data?: Venue; loading?: boolean; verified?: boolean; error?: string; denied?: boolean; refresh?: () => void;
  /** The full image is being downloaded. */
  upgrading?: boolean;
  requestFull?: (version: number) => void };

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
  onPoints: (data: Venue) => void): Promise<VenueState> {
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
    const preview = image ? previous?.preview : true;
    if (!image) {
      const pngSignal = AbortSignal.any([signal, AbortSignal.timeout(180_000)]);
      image = await readImage(eventId, map.version, pngSignal, true);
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
  const controller = new AbortController();
  const combined = AbortSignal.any([signal, controller.signal]);
  const result = readVenue(eventId, undefined, combined, publish).finally(() => publish());
  return { eventId, points, result, cancel: () => controller.abort() };
}
export type VenuePreload = ReturnType<typeof preloadVenue>;

// EventPage owns the last complete pair across tabs of the participant UI.
// A failed or superseded PNG download must never move new pins onto the old image.
export function useVenue(eventId: string, enabled: boolean | undefined, online: boolean, initial?: Venue,
  preload?: VenuePreload): VenueState {
  const pending = useRef(preload);
  const [state, setState] = useState<VenueState>({ data: initial });
  const [revision, setRevision] = useState(0);
  const [detail, requestFull] = useState<number>();
  const lastVenue = useEffectEvent(() => state.data);
  useEffect(() => () => pending.current?.cancel(), []);
  useEffect(() => {
    // Keep the saved copy until the event lookup has answered.
    if (enabled === undefined) return;
    const preload = pending.current;
    pending.current = undefined;
    if (!enabled || !online) preload?.cancel();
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
    function showPoints(data?: Venue) {
      if (data && !controller.signal.aborted) setState({ data, loading: true });
    }
    void preload?.points.then(showPoints);
    async function read() {
      const first = await preload?.result;
      if (controller.signal.aborted) return;
      // A speculative 404 can predate the membership projection. Once the event
      // is authorised, retry a failed preload exactly once through the normal path.
      const next = first?.verified ? first : await readVenue(eventId, previous, controller.signal, showPoints);
      if (!controller.signal.aborted) setState(next);
    }
    void read();
    return () => {
      controller.abort();
      preload?.cancel();
    };
  }, [eventId, enabled, online, revision]);

  // Both the help dialog and the main map upgrade the same version. The full
  // image then follows the normal refresh, tab storage and offline paths.
  const previewVersion = state.data?.preview ? state.data.version : undefined;
  const upgrading = Boolean(enabled && online && state.verified && detail !== undefined && detail === previewVersion);
  useEffect(() => {
    if (!upgrading || detail === undefined) return;
    const controller = new AbortController();
    const signal = AbortSignal.any([controller.signal, AbortSignal.timeout(180_000)]);
    void readImage(eventId, detail, signal, false).then(image => {
      if (signal.aborted) return;
      setState(current => current.data?.version === detail
        ? { ...current, data: { ...current.data, image, preview: false } } : current);
    }).catch(error => {
      // A failed download leaves the preview usable unless access was refused.
      if (controller.signal.aborted || !(error instanceof ApiError) || !accessDenied(error.response.status)) return;
      setState(current => current.data?.version === detail
        ? { error: errorMessage(error), denied: error.response.status !== 404 } : current);
    }).finally(() => {
      if (!controller.signal.aborted) requestFull(undefined);
    });
    return () => controller.abort();
  }, [eventId, detail, upgrading]);

  function refresh() {
    setState(current => ({ ...current, verified: false, loading: true }));
    setRevision(n => n + 1);
  }
  return { ...state, upgrading, requestFull: state.data?.preview ? requestFull : undefined, refresh: online ? refresh : undefined };
}
