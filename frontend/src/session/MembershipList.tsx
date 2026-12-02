import { canOpen } from "./eventPath";

export const eventStatuses = {
  Draft: "Rascunho",
  Published: "Publicado",
  Suspended: "Suspenso",
  Closed: "Encerrado",
};

export type Membership = {
  eventId: string;
  eventName?: string;
  eventStatus?: keyof typeof eventStatuses;
  role: "EventAdmin" | "RegularUser";
  teamIds: string[];
};

export default function MembershipList({ events, staff = false }: { events: Membership[]; staff?: boolean }) {
  return <section aria-labelledby="member-events" className="member-events">
    <h2 id="member-events">Os meus eventos</h2>
    {events.length === 0 ? <p>Ainda não pertences a nenhum evento.</p> :
      <ul className="member-event-list">{events.map(event => <li key={event.eventId}>
        {canOpen(event)
          ? <a href={`/events/${event.eventId}${staff ? "?area=staff" : ""}`}>
              <strong>{event.eventName ?? "Evento sem detalhes disponíveis"}</strong>
            </a>
          : <strong>{event.eventName ?? "Evento sem detalhes disponíveis"}</strong>}
        <span>{(event.eventStatus && eventStatuses[event.eventStatus]) ?? "Estado indisponível"} · {
          event.role === "EventAdmin" ? "Administração" : "Participação"
        }</span>
      </li>)}</ul>}
  </section>;
}
