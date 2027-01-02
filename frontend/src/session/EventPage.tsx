import { useEffect, useEffectEvent, useRef, useState } from "react";
import { useOnline } from "./useOnline";
import { Icon } from "../farol/icon";
import { VenuePresentation } from "../farol/presentation";
import BusSection from "../transport/BusSection";
import ShuttleSection from "../transport/ShuttleSection";
import TransportSourceWarning from "../transport/TransportSourceWarning";
import ControlRoom from "../operations/ControlRoom";
import Entrances from "../operations/Entrances";
import EventSetup from "../operations/EventSetup";
import FieldTeam from "../operations/FieldTeam";
import TeamAdmin from "../operations/TeamAdmin";
import VenueMap from "../operations/VenueMap";
import { eventApi } from "../operations/api";
import type { EventInfo } from "../operations/types";
import { Feedback, Loading } from "../operations/ui";
import { useApi } from "../operations/useApi";
import { useVenue, type VenuePreload } from "./useVenue";
import OfflineEvent from "./OfflineEvent";
import { forgetEvent, offlineEvent, rememberEvent } from "./weakNetwork";
import Announcements, { useAnnouncements } from "./Announcements";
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

export default function EventPage({ membership, preload, home, view, userId, onView, onEventChange }: {
  preload?: VenuePreload;
  membership: Membership; home: boolean; view: EventView; userId: string; onView: (view: EventView) => void; onEventChange: () => void;
}) {
  const { eventId } = membership;
  const event = useApi<EventInfo>(eventApi(eventId), { waitForProjection: true });
  const [helpOpen, setHelpOpen] = useState(false);
  const [sent, setSent] = useState<string>();
  const heading = headings[view];
  const online = useOnline();
  const participant = Object.hasOwn(participantViews, view);
  const [initial] = useState(() => participant ? offlineEvent(`/events/${eventId}`) : undefined);
  const announcements = useAnnouncements(eventId, Boolean(event.data), online, initial?.notices);
  const { feed, denied } = announcements;
  const venue = useVenue(eventId, event.loading ? undefined : Boolean(event.data) && participant && !denied, online, initial?.venue, preload);
  const refused = participant && (denied || venue.denied);

  // Back on the map: an entrance may have another status by now (US-60 D4). A read still running is left alone, and
  // the full image is waited for, because a new read would start its download again.
  const lastView = useRef(view);
  const rereadDue = useRef(false);
  const rereadMap = useEffectEvent(() => { if (!venue.loading) venue.refresh?.(); });
  useEffect(() => {
    const previous = lastView.current;
    lastView.current = view;
    // From a staff view useVenue reads the map by itself: it was off.
    if (view !== previous) rereadDue.current = view === "map" && Object.hasOwn(participantViews, previous);
    if (!rereadDue.current || venue.upgrading) return;
    rereadDue.current = false;
    rereadMap();
  }, [view, venue.upgrading]);

  useEffect(() => {
    if (!event.data && !event.forbidden) return;
    if (!event.data || !participant || !["Published", "Closed"].includes(event.data.status) || refused) {
      forgetEvent();
      return;
    }
    rememberEvent({ userId, eventId, name: event.data.name, home, venue: venue.data, notices: feed });
  }, [userId, eventId, home, event.data, event.forbidden, participant, refused, venue.data, feed]);

  function refresh() {
    onEventChange();
    event.refresh();
  }

  if (!event.data && event.error && !event.forbidden && initial) return <OfflineEvent copy={initial} />;
  if (event.loading && view === "map" && initial?.venue?.image) {
    return <VenueMap eventId={eventId} current={{ data: initial.venue, loading: true }} />;
  }
  if (!event.data) return <section className="member-card">
    {event.loading && <Loading>A carregar o evento…</Loading>}
    {!online && <p role="status">Sem ligação. Procura a equipa ou um posto de primeiros socorros.</p>}
    <Feedback error={event.error} retry={refresh} />
  </section>;

  const canSubmit = event.data.status === "Published" && participant && !refused;
  const isAdmin = membership.role === "EventAdmin";
  return <>
    <div className="page-header">
      <div>
        <div className="breadcrumb"><Icon name="pin" size={14} /> {event.data.name}</div>
        <h1>{heading.name}</h1>
        {heading.instruction && (online || view !== "notices") && <p>{heading.instruction}</p>}
      </div>
      {canSubmit && <button className="help-cta" type="button"
        onClick={() => {setSent(undefined); venue.refresh?.(); setHelpOpen(true);}}><Icon name="cross" size={21} /> Pedir ajuda</button>}
    </div>
    {!online && participant && <p className="network-warning" role="status">Sem ligação. Os dados podem estar desatualizados.
      {!venue.data?.image && " Sem mapa guardado. Procura a equipa ou um posto de primeiros socorros."}</p>}
    {Object.hasOwn(staffViews, view) && <TransportSourceWarning eventId={eventId} />}
    {sent && view === "requests" && <div className="notification" role="status"><Icon name="check" size={19} />
      <span>Pedido enviado. Referência <code>{sent}</code>.</span>
      <button type="button" aria-label="Fechar confirmação" onClick={() => setSent(undefined)}><Icon name="x" size={18} /></button>
    </div>}
    {refused && <Feedback error="O acesso ao evento não está disponível." retry={() => {
      refresh();
      announcements.refresh();
      venue.refresh?.();
    }} />}
    <Announcements key={`${userId}/${eventId}`} announcements={refused ? { ...announcements, feed: undefined } : announcements}
      online={online && !refused} expanded={view === "notices" || view === "broadcast"}
      open={() => onView(Object.hasOwn(staffViews, view) ? "broadcast" : "notices")} />
    {!refused && <>
      {view === "map" && <VenueMap current={venue} eventId={eventId} onVenue={online ? () => onView("venue") : undefined} />}
      {view === "transports" && <><ShuttleSection eventId={eventId} /><BusSection eventId={eventId} /></>}
      {view === "venue" && <section className="venue-page"><VenuePresentation /></section>}
      {view === "control" && <ControlRoom eventId={eventId} />}
      {view === "field" && <FieldTeam eventId={eventId} userId={userId} />}
      {(view === "control" || view === "field") && <Entrances eventId={eventId} />}
      {view === "teams" && <TeamAdmin eventId={eventId} editable={isAdmin && ["Draft", "Published"].includes(event.data.status)} />}
      {view === "setup" && <div className="member-card">
        <small>{eventStatuses[event.data.status]} · {event.data.organiserName}</small>
        <EventSetup event={event.data} isAdmin={isAdmin} onRefresh={refresh} />
      </div>}
      <HelpRequests map={venue} eventId={eventId} canSubmit={canSubmit} open={helpOpen} showList={view === "requests"}
        onClose={() => setHelpOpen(false)} onSent={id => {
          setSent(id);
          setHelpOpen(false);
          onView("requests");
        }} />
    </>}
  </>;
}
