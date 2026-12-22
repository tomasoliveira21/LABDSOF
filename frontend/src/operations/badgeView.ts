import { canOpen } from "../session/eventPath.ts";
import type { Membership } from "../session/MembershipList";

const tiers = { Wood: "Madeira", Bronze: "Bronze", Silver: "Prata", Gold: "Ouro", Platinum: "Platina", Diamond: "Diamante" };

export type Badge = {
  track: "ReportHistory" | "EventReporter" | "EventAttendance";
  eventId?: string | null;
  qualifyingCount: number;
  tier: keyof typeof tiers;
};

export function badgeView(badges: Badge[], memberships: Membership[]) {
  const events = new Map(memberships.map(event => [event.eventId, event]));
  return badges.map(({ track, eventId, qualifyingCount: count, tier }) => {
    const event = track === "EventReporter" && eventId ? events.get(eventId) : undefined;
    const titles = {
      ReportHistory: "Histórico de ocorrências",
      EventReporter: event?.eventName ?? (eventId ? `Evento ${eventId.slice(0, 8)}` : "Evento indisponível"),
      EventAttendance: "Presença em eventos",
    };
    const reports = count === 1 ? "1 ocorrência confirmada" : `${count} ocorrências confirmadas`;
    const attendance = count === 1 ? "1 evento" : `${count} eventos`;
    return {
      track, key: `${track}/${eventId ?? ""}`, title: titles[track], tier: tiers[tier],
      description: track === "EventAttendance" ? attendance : reports,
      href: event && canOpen(event) ? `/events/${event.eventId}` : undefined,
    };
  });
}
