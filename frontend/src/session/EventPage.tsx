import { useState } from "react";
import { Icon } from "../farol/icon";
import { VenuePresentation } from "../farol/presentation";
import BusSection from "../transport/BusSection";
import ShuttleSection from "../transport/ShuttleSection";
import TransportSourceWarning from "../transport/TransportSourceWarning";
import ControlRoom from "../operations/ControlRoom";
import EventSetup from "../operations/EventSetup";
import FieldTeam from "../operations/FieldTeam";
import TeamAdmin from "../operations/TeamAdmin";
import VenueMap from "../operations/VenueMap";
import { eventApi } from "../operations/api";
import type { EventInfo } from "../operations/types";
import { Feedback, Loading } from "../operations/ui";
import { useApi } from "../operations/useApi";
import Announcements from "./Announcements";
import HelpRequests from "./HelpRequests";
import { eventStatuses } from "./MembershipList";
import type { Membership } from "./MembershipList";
import type { EventView } from "./eventViews";
import { participantViews, staffViews } from "./eventViews";

const headings: Record<EventView, { name: string; instruction: string }> = {
  map: { name: "Mapa do recinto", instruction: "Localiza entradas, serviços e pontos de apoio." },
  notices: { name: "Avisos", instruction: "Consulta as informações da organização em tempo real." },
  broadcast: { name: "Avisos", instruction: "Os avisos ficam visíveis para todos os participantes deste evento." },
  transports: {
    name: "Transportes",
    instruction: "Consulta os shuttles do evento e os autocarros que passam junto ao recinto.",
  },
  requests: { name: "Os meus pedidos", instruction: "Acompanha os pedidos enviados à equipa do evento." },
  venue: { name: "Recinto em 3D", instruction: "Explora a miniatura ilustrativa do recinto." },
  control: { name: "Sala de controlo", instruction: "Acompanha a fila e encaminha os pedidos do evento." },
  field: { name: "Equipa no terreno", instruction: "Consulta os pedidos atribuídos e atualiza o seu estado." },
  teams: { name: "Equipas e membros", instruction: "" },
  setup: { name: "Configuração", instruction: "" },
};

export default function EventPage({ membership, view, userId, onView, onEventChange }: {
  membership: Membership; view: EventView; userId: string; onView: (view: EventView) => void; onEventChange: () => void;
}) {
  const { eventId } = membership;
  const event = useApi<EventInfo>(eventApi(eventId), { waitForProjection: true });
  const [helpOpen, setHelpOpen] = useState(false);
  const [sent, setSent] = useState<string>();
  const heading = headings[view];

  function refresh() {
    onEventChange();
    event.refresh();
  }

  if (!event.data) return <section className="member-card">
    {event.loading && <Loading>A carregar o evento…</Loading>}
    <Feedback error={event.error} retry={refresh} />
  </section>;

  const canSubmit = event.data.status === "Published";
  const isAdmin = membership.role === "EventAdmin";
  return <>
    <div className="page-header">
      <div>
        <div className="breadcrumb"><Icon name="pin" size={14} /> {event.data.name}</div>
        <h1>{heading.name}</h1>
        {heading.instruction && <p>{heading.instruction}</p>}
      </div>
      {canSubmit && Object.hasOwn(participantViews, view) && <button className="help-cta" type="button"
        onClick={() => {setSent(undefined); setHelpOpen(true);}}><Icon name="cross" size={21} /> Pedir ajuda</button>}
    </div>
    {Object.hasOwn(staffViews, view) && <TransportSourceWarning eventId={eventId} />}
    {sent && view === "requests" && <div className="notification" role="status"><Icon name="check" size={19} />
      <span>Pedido enviado. Referência <code>{sent}</code>.</span>
      <button type="button" aria-label="Fechar confirmação" onClick={() => setSent(undefined)}><Icon name="x" size={18} /></button>
    </div>}
    <Announcements key={`${userId}/${eventId}`} eventId={eventId} expanded={view === "notices" || view === "broadcast"}
      open={() => onView(Object.hasOwn(staffViews, view) ? "broadcast" : "notices")} />
    {view === "map" && <VenueMap eventId={eventId} onVenue={() => onView("venue")} />}
    {view === "transports" && <><ShuttleSection eventId={eventId} /><BusSection eventId={eventId} /></>}
    {view === "venue" && <section className="venue-page"><VenuePresentation /></section>}
    {view === "control" && <ControlRoom eventId={eventId} />}
    {view === "field" && <FieldTeam eventId={eventId} userId={userId} />}
    {view === "teams" && <TeamAdmin eventId={eventId} editable={isAdmin && ["Draft", "Published"].includes(event.data.status)} />}
    {view === "setup" && <div className="member-card">
      <small>{eventStatuses[event.data.status]} · {event.data.organiserName}</small>
      <EventSetup event={event.data} isAdmin={isAdmin} onRefresh={refresh} />
    </div>}
    <HelpRequests eventId={eventId} canSubmit={canSubmit} open={helpOpen} showList={view === "requests"}
      onClose={() => setHelpOpen(false)} onSent={id => {
        setSent(id);
        setHelpOpen(false);
        onView("requests");
      }} />
  </>;
}
