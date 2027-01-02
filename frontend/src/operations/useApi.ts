import { useEffect, useRef, useState } from "react";
import { startVisiblePolling } from "../session/polling";
import { ApiError, awaitProjection, errorMessage, jsonApi } from "./api";
import type { ApiPath } from "./api";

type Result<T> = { path: ApiPath; data?: T; error?: string; forbidden?: boolean; missing?: boolean };

export function useApi<T>(path?: ApiPath, { period, waitForProjection = false, mayAppear = false }: {
  period?: number; waitForProjection?: boolean;
  /** A 404 may turn into an answer: keep asking. Without it, a 404 ends the polling, as a 401 and a 403 do. */
  mayAppear?: boolean;
} = {}) {
  const [result, setResult] = useState<Result<T>>();
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    if (!path) return;
    const url = path;
    let stopped = false;
    async function read(signal: AbortSignal) {
      if (stopped) return;
      try {
        const load = () => jsonApi<T>(url, { signal, cache: "no-store" });
        const data = await (waitForProjection ? awaitProjection(load, signal) : load());
        if (!signal.aborted) setResult({ path: url, data });
      } catch (error) {
        if (signal.aborted) return;
        const status = error instanceof ApiError ? error.response.status : 0;
        const denied = [401, 403, 404].includes(status);
        stopped = denied && !(mayAppear && status === 404);
        setResult(previous => ({
          path: url,
          data: !denied && previous?.path === url ? previous.data : undefined,
          error: errorMessage(error),
          forbidden: denied,
          missing: status === 404,
        }));
        return error instanceof ApiError ? error.response : undefined;
      }
    }
    if (period) return startVisiblePolling(read, period);
    const controller = new AbortController();
    void read(controller.signal);
    return () => controller.abort();
  }, [path, period, revision, waitForProjection, mayAppear]);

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
