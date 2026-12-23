import { useState } from "react";
import { eventApi } from "../operations/api";
import { useApi } from "../operations/useApi";
import { failedRead, shuttleCards } from "./shuttleView";
import type { ShuttleCard, TransportOptionList } from "./shuttleView";
import "./transport.css";

/**
 * US-39 D9, D10: the event's shuttles, above the buses and with a request of their own, so a bus source that is down
 * does not hide them. Read every 30 s while the page is visible; a failed poll keeps the last list under the message,
 * and a 404 after an answer takes it away and ends the reading (rules in failedRead).
 * Each poll renders again with the time of that moment, so the departures that have passed leave the list.
 */
export default function ShuttleSection({ eventId }: { eventId: string }) {
  const { data, error, forbidden, loading, refresh } = useApi<TransportOptionList>(
    `${eventApi(eventId)}/transport-options`, { period: 30_000, waitForProjection: true });
  // useApi drops the list when a read is refused, so whether one ever came is kept here
  const [answered, setAnswered] = useState(false);
  if (data && !answered) setAnswered(true);
  const cards = data && shuttleCards(data, new Date());
  const failure = error && failedRead({ refused: Boolean(forbidden), answered });

  return <section className="shuttle-section" aria-labelledby="shuttles-title">
    <h2 id="shuttles-title">Shuttles do evento</h2>
    {loading && <p role="status">A carregar os shuttles…</p>}
    {failure && <div role="alert" className="shuttle-error">
      <p>{failure.text}</p>
      {failure.retry &&
        <button type="button" className="member-primary" onClick={refresh}>Tentar novamente</button>}
    </div>}
    {cards?.length === 0 && <p role="status">A organização ainda não indicou shuttles para este evento.</p>}
    {cards && cards.length > 0 &&
      <ul className="shuttle-list">{cards.map(card => <Shuttle key={card.id} card={card} />)}</ul>}
  </section>;
}

function Shuttle({ card }: { card: ShuttleCard }) {
  return <li>
    <h3>{card.name}</h3>
    <p className={`shuttle-status shuttle-${card.status.toLowerCase()}`}>{card.statusLine}</p>
    <p>{card.stopsLine}</p>
    {card.departures.length > 0 &&
      <ul className="shuttle-departures">{card.departures.map((line, index) => <li key={index}>{line}</li>)}</ul>}
    {card.departuresNote && <p>{card.departuresNote}</p>}
  </li>;
}
