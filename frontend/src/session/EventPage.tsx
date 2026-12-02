import { useState } from "react";
import BusSection from "../transport/BusSection";
import ControlRoom from "../operations/ControlRoom";
import EventSetup from "../operations/EventSetup";
import FieldTeam from "../operations/FieldTeam";
import TeamAdmin from "../operations/TeamAdmin";
import VenueMap from "../operations/VenueMap";
import { eventApi } from "../operations/api";
import type { EventInfo } from "../operations/types";
import { Feedback, Loading } from "../operations/ui";
import { useApi } from "../operations/useApi";
import HelpRequests from "./HelpRequests";
import { eventStatuses } from "./MembershipList";
import type { Membership } from "./MembershipList";

const participantTabs = { participant: "Pedidos e transportes", map: "Mapa do recinto" };
const staffTabs = { control: "Sala de controlo", field: "Equipa no terreno", teams: "Equipas e membros", setup: "Configuração" };
type Panel = keyof typeof participantTabs | keyof typeof staffTabs;

export default function EventPage({ eventId, staff, userId }: { eventId: string; staff: boolean; userId: string }) {
  const members = useApi<Membership[]>("/api/v1/me/memberships");
  const membership = members.data?.find(candidate => candidate.eventId === eventId);
  const event = useApi<EventInfo>(membership ? eventApi(eventId) : undefined, { waitForProjection: true });
  const [panel, setPanel] = useState<Panel>(staff ? "control" : "participant");
  const panels = { ...participantTabs, ...staffTabs };
  const isAdmin = membership?.role === "EventAdmin";
  function refresh() {
    members.refresh();
    event.refresh();
  }

  return <section className="member-card event-page" aria-labelledby="event-title">
    <a href={staff ? "/staff" : "/"} className="event-back">← Os meus eventos</a>
    {(members.loading || event.loading) && <Loading>A carregar o evento…</Loading>}
    <Feedback error={members.error ?? event.error} retry={refresh} />
    {members.data && !membership && <p role="alert">Este evento não está disponível.</p>}
    {event.data && <>
      <header className="member-ops-event-header">
        <h1 id="event-title">{event.data.name}</h1>
        <p className="event-status">{eventStatuses[event.data.status]} · {event.data.organiserName}</p>
        <p>{event.data.dates.start} – {event.data.dates.end}</p>
        {event.data.description && <p className="member-ops-description">{event.data.description}</p>}
      </header>
      <nav className="member-ops-tabs" aria-label="Áreas do evento">
        {Object.entries(panels).map(([id, label]) => <button key={id} type="button"
          aria-pressed={id === panel} onClick={() => setPanel(id as Panel)}>{label}</button>)}
      </nav>
      {panel === "participant" && <>
        <HelpRequests eventId={eventId} canSubmit={event.data.status === "Published"} />
        <BusSection eventId={eventId} />
      </>}
      {panel === "map" && <VenueMap eventId={eventId} />}
      {panel === "control" && <ControlRoom eventId={eventId} />}
      {panel === "field" && <FieldTeam eventId={eventId} userId={userId} />}
      {panel === "teams" && <TeamAdmin eventId={eventId} editable={Boolean(isAdmin)
        && ["Draft", "Published"].includes(event.data.status)} />}
      {panel === "setup" && <EventSetup event={event.data} isAdmin={Boolean(isAdmin)} onRefresh={refresh} />}
    </>}
  </section>;
}
