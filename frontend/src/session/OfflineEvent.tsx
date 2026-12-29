import { useEffect, useState } from "react";
import { useOnline } from "./useOnline";
import VenueMap from "../operations/VenueMap";
import { dataTime } from "../transport/busView";
import { forgetEvent, lifetime, offlineEvent, offlineNotices } from "./weakNetwork";

type Copy = ReturnType<typeof offlineEvent>;

// This view cannot restore a session, issue a request or navigate into a staff page.
export default function OfflineEvent({ copy }: { copy: Copy }) {
  const [now, setNow] = useState(Date.now);
  const [event, setEvent] = useState(copy);
  const online = useOnline();
  const feed = event?.notices;
  const items = feed && offlineNotices(feed, now);
  useEffect(() => {
    if (!event) return;
    const path = `/events/${event.eventId}`;
    let next = event.venue ? Date.parse(event.venue.checked) + lifetime : Infinity;
    if (feed) {
      next = Math.min(next, feed.saved + lifetime);
      for (const item of offlineNotices(feed, now)) {
        if (item.expiresAt) next = Math.min(next, feed.saved + Date.parse(item.expiresAt) - Date.parse(feed.serverTime));
      }
    }
    function refresh() {
      const time = Date.now();
      setNow(time);
      setEvent(offlineEvent(path, time));
    }
    const timer = window.setTimeout(refresh, Math.max(0, next - Date.now()));
    document.addEventListener("visibilitychange", refresh);
    return () => {
      window.clearTimeout(timer);
      document.removeEventListener("visibilitychange", refresh);
    };
  }, [event, feed, now]);
  return <main className="app workspace offline-event">
    <h1>{event?.name ?? "Farol"}</h1>
    <p role="status" className="network-warning">
      {online ? "Ligação disponível. Volta a ligar para atualizar os dados." : "Sem ligação. Os dados podem estar desatualizados."}
      {!event?.venue?.image && " Sem mapa guardado. Procura a equipa ou um posto de primeiros socorros."}</p>
    <button className="live-quiet" disabled={!online} onClick={() => {
      if (!navigator.onLine) return;
      if (event && !offlineEvent(window.location.pathname)) {
        window.location.replace(`/events/${event.eventId}`);
      } else {
        window.location.reload();
      }
    }}>Voltar a ligar</button>
    {event && <button className="live-quiet" onClick={() => { forgetEvent(); setEvent(undefined); }}>Apagar dados locais</button>}
    {feed && items ? <section className="member-card">
      <h2>Avisos · {dataTime(feed.serverTime, new Date(now))}</h2>
      {!items.length && <p>Sem avisos ativos.</p>}
      {items.map((item, index) => <p key={index}>{item.message}</p>)}
    </section> : <p>Sem avisos guardados.</p>}
    {event?.venue && <VenueMap eventId={event.eventId} current={{ data: event.venue }} />}
  </main>;
}
