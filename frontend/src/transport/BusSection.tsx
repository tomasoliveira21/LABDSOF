import { useEffect, useRef, useState } from "react";
import { Icon } from "../farol/icon";
import { apiFetch } from "../session/client";
import { startVisiblePolling } from "../session/polling";
import BusMap from "./BusMap";
import { busLines, busNotice, initialSection, keepPolling, listedView, nextSection } from "./busView";
import type { BusObservations, SectionView } from "./busView";
import "./transport.css";

/** US-42 D5: who runs the buses. The source has one operator (US-40 D7 reads only its routes). */
const OPERATOR_SITE = "https://stcp.pt/pt/";

const messages: Partial<Record<SectionView["status"], string>> = {
  preparing: "A preparar os autocarros…",
  noRoutes: "A organização ainda não indicou linhas de autocarro para este evento.",
  noData: "Ainda não há dados dos autocarros.",
  gone: "Este evento não está disponível.",
};

/**
 * US-41 D11, D12: the buses on the event's routes near the venue, polled while the page is visible (rules in
 * nextSection). The last list stays on screen while a poll fails; while the gateway asks to wait (429, 503) the
 * section says so and offers no retry; a 404 after an answer stops the polling, and before any answer it shows
 * "A preparar…" for up to six polls, since Transports' copy of a member who has just joined may still be arriving.
 * US-42 D4, D5, D7: the time of the data is always shown, and a warning while it may be out of date; both stay with
 * the last answer. The time is outside the warning, so a screen reader is not told of every import; the warning's
 * status region is always there, since a region that arrives with its text may not be announced.
 */
export default function BusSection({ eventId }: { eventId: string }) {
  const [state, setState] = useState<SectionView>(initialSection);
  const [attempt, setAttempt] = useState(0);
  // The page is mounted once per event, so a retry keeps the last list and whether an answer already came
  const section = useRef(initialSection());

  useEffect(() => {
    const advance = (status: number | "error", view?: BusObservations) => {
      section.current = nextSection(section.current, status, view);
      setState(section.current);
    };
    let stop = () => {};
    stop = startVisiblePolling(async signal => {
      try {
        const response = await apiFetch(`/api/v1/events/${eventId}/bus-observations`, { signal });
        const view: BusObservations | undefined = response.status === 200 ? await response.json() : undefined;
        if (signal.aborted) return response;
        advance(response.status, view);
        if (!keepPolling(section.current)) queueMicrotask(stop);
        return response;
      } catch (error) {
        if (!signal.aborted) advance("error");
        throw error;
      }
    });
    return () => stop();
  }, [eventId, attempt]);

  const listed = listedView(state);
  const notice = state.view ? busNotice(state.view, new Date()) : {};
  // The warning already says that there is no data yet
  const message = state.status === "noData" && notice.warning ? undefined : messages[state.status];
  return <section className="bus-section" aria-labelledby="buses-title">
    <h2 id="buses-title">Autocarros perto do recinto</h2>
    {state.status === "loading" && <p role="status">A carregar os autocarros…</p>}
    {message && <p role={state.status === "gone" ? "alert" : "status"}>{message}</p>}
    {state.status === "error" && (state.retryNow
      ? <div role="alert" className="bus-error">
        <p>Não foi possível carregar os autocarros.</p>
        <button type="button" className="member-primary" onClick={() => setAttempt(value => value + 1)}>
          Tentar novamente
        </button>
      </div>
      : <p role="status">Muitos pedidos neste momento; voltamos a tentar dentro de momentos.</p>)}
    <div role="status">
      {notice.warning && <div className="notification bus-warning">
        <Icon name="alert" size={19} />
        <span><strong>{notice.warning.title}</strong> {notice.warning.detail}{" "}
          <a href={OPERATOR_SITE} target="_blank" rel="noopener noreferrer">Consulta o site da STCP
            <span aria-hidden="true"> ↗</span><span className="sr-only"> (abre num novo separador)</span></a></span>
      </div>}
    </div>
    {notice.time && <p className="bus-time">{notice.time}</p>}
    {listed && <BusMap venue={listed.venue} buses={listed.buses}/>}
    {listed && <ul className="bus-list">{busLines(listed).map((line, index) => <li key={index}>{line}</li>)}</ul>}
  </section>;
}
