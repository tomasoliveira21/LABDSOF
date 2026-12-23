import { useEffect, useState } from "react";
import { eventApi } from "../operations/api";
import { Feedback, Loading } from "../operations/ui";
import { apiFetch } from "./client";
import { checkInFeedback } from "./checkIn";

export default function VenueCheckIn({ eventId, venueCode }: { eventId: string; venueCode?: string }) {
  const [status, setStatus] = useState<number>();
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    // Keep the scan in this visit only. Reloading or sharing the event page must not replay it.
    window.history.replaceState(window.history.state, "", window.location.pathname + window.location.search);
    if (!venueCode) {
      setStatus(400);
      return;
    }
    const request = new AbortController();
    const { signal } = request;
    void apiFetch(`${eventApi(eventId)}/check-ins/me`, {
      method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ venueCode }), signal,
    }).then(response => {
      if (!signal.aborted) setStatus(response.status);
    }).catch(() => {
      if (!signal.aborted) setStatus(0);
    });
    return () => request.abort();
  }, [eventId, venueCode, attempt]);

  if (status === undefined) return <Loading>A confirmar presença…</Loading>;
  const result = checkInFeedback(status);
  return <Feedback notice={result.notice} error={result.error} retry={result.retry ? () => {
    setStatus(undefined);
    setAttempt(value => value + 1);
  } : undefined} />;
}
