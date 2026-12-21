import { useApi } from "./useApi";
import { Feedback, Loading } from "./ui";

const badgeNames = { ReportHistory: "Histórico de ocorrências", EventReporter: "Participação em ocorrências", EventAttendance: "Presença em eventos" };
const tiers = { Wood: "Madeira", Bronze: "Bronze", Silver: "Prata", Gold: "Ouro", Platinum: "Platina", Diamond: "Diamante" };
type Badge = { track: keyof typeof badgeNames; eventId?: string; qualifyingCount: number; tier: keyof typeof tiers };

export default function Badges() {
  const badges = useApi<Badge[]>("/api/v1/me/badges", { period: 10_000 });
  return <section className="member-card">
    <h1>Os meus distintivos</h1>
    {badges.loading && <Loading />}
    <Feedback error={badges.error} retry={badges.refresh} />
    {badges.data?.length === 0 && <p>Ainda não ganhaste distintivos. Quando a atribuição está ativa, a primeira ocorrência confirmada pela equipa vale o nível Madeira.</p>}
    <ul className="member-ops-list">{badges.data?.map(badge => <li key={`${badge.track}/${badge.eventId ?? ""}`}>
      <strong>{badgeNames[badge.track]}</strong> · {tiers[badge.tier]}
      {badge.track === "ReportHistory" ? <>
        <p>{badge.qualifyingCount === 1 ? "1 ocorrência confirmada" : `${badge.qualifyingCount} ocorrências confirmadas`}</p>
        <small>O histórico reúne as tuas ocorrências de todos os eventos. Se a equipa retirar uma confirmação, o total e o nível são recalculados.</small>
      </> : <p>{badge.qualifyingCount} ações contabilizadas</p>}
      {badge.eventId && <a href={`/events/${badge.eventId}`}>Abrir evento</a>}
    </li>)}</ul>
  </section>;
}
