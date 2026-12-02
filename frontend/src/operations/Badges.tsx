import { useApi } from "./useApi";
import { Feedback, Loading } from "./ui";

const badgeNames = { ReportHistory: "Histórico de ocorrências", EventReporter: "Participação em ocorrências", EventAttendance: "Presença em eventos" };
const tiers = { Wood: "Madeira", Bronze: "Bronze", Silver: "Prata", Gold: "Ouro", Platinum: "Platina", Diamond: "Diamante" };
type Badge = { track: keyof typeof badgeNames; eventId?: string; qualifyingCount: number; tier: keyof typeof tiers };

export default function Badges() {
  const badges = useApi<Badge[]>("/api/v1/me/badges");
  return <section className="member-card">
    <h1>Os meus distintivos</h1>
    {badges.loading && <Loading />}
    <Feedback error={badges.error} retry={badges.refresh} />
    {badges.data?.length === 0 && <p>Ainda não ganhaste distintivos.</p>}
    <ul className="member-ops-list">{badges.data?.map(badge => <li key={`${badge.track}/${badge.eventId ?? ""}`}>
      <strong>{badgeNames[badge.track]}</strong> · {tiers[badge.tier]}
      <p>{badge.qualifyingCount} ações contabilizadas</p>
      {badge.eventId && <a href={`/events/${badge.eventId}`}>Abrir evento</a>}
    </li>)}</ul>
  </section>;
}
