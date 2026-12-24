import { useEffect, useState } from "react";
import { ApiError, awaitProjection, eventApi, jsonApi } from "../operations/api";
import { Feedback, Loading } from "../operations/ui";
import { checkInFeedback } from "./checkIn";

export default function VenueCheckIn({ eventId, venueCode }: { eventId: string; venueCode?: string }) {
  const [status, setStatus] = useState<number>();
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    if (!venueCode) {
      setStatus(400);
      return;
    }
    const request = new AbortController();
    const { signal } = request;
    void awaitProjection(() => jsonApi<void>(`${eventApi(eventId)}/check-ins/me`, {
      method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ venueCode }), signal,
    }), signal).then(() => {
      if (!signal.aborted) setStatus(204);
    }).catch(failure => {
      if (!signal.aborted) setStatus(failure instanceof ApiError ? failure.response.status : 0);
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
