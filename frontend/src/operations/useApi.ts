import { useEffect, useRef, useState } from "react";
import { startVisiblePolling } from "../session/polling";
import { ApiError, awaitProjection, errorMessage, jsonApi } from "./api";
import type { ApiPath } from "./api";

type Result<T> = { path: ApiPath; data?: T; error?: string; forbidden?: boolean };

export function useApi<T>(path?: ApiPath, { period, waitForProjection = false }: {
  period?: number; waitForProjection?: boolean;
} = {}) {
  const [result, setResult] = useState<Result<T>>();
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    if (!path) return;
    const url = path;
    let denied = false;
    async function read(signal: AbortSignal) {
      if (denied) return;
      try {
        const load = () => jsonApi<T>(url, { signal, cache: "no-store" });
        const data = await (waitForProjection ? awaitProjection(load, signal) : load());
        if (!signal.aborted) setResult({ path: url, data });
      } catch (error) {
        if (signal.aborted) return;
        denied = error instanceof ApiError && [401, 403, 404].includes(error.response.status);
        setResult(previous => ({
          path: url,
          data: !denied && previous?.path === url ? previous.data : undefined,
          error: errorMessage(error),
          forbidden: denied,
        }));
        return error instanceof ApiError ? error.response : undefined;
      }
    }
    if (period) return startVisiblePolling(read, period);
    const controller = new AbortController();
    void read(controller.signal);
    return () => controller.abort();
  }, [path, period, revision, waitForProjection]);

  const current = result?.path === path ? result : undefined;
  return { ...current, loading: Boolean(path && !current), refresh: () => setRevision(value => value + 1) };
}

export function useAction() {
  const running = useRef(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  async function run(action: () => Promise<unknown>, success = "") {
    if (running.current) return false;
    running.current = true;
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await action();
      setNotice(success);
      return true;
    } catch (failure) {
      setError(errorMessage(failure));
      return false;
    } finally {
      running.current = false;
      setBusy(false);
    }
  }

  return { run, busy, error, notice };
}
