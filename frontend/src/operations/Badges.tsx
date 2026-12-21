import { useState } from "react";
import { useAction, useApi } from "./useApi";
import { writeApi } from "./api";
import { Feedback, Loading } from "./ui";

const badgeNames = { ReportHistory: "Histórico de ocorrências", EventReporter: "Participação em ocorrências", EventAttendance: "Presença em eventos" };
const tiers = { Wood: "Madeira", Bronze: "Bronze", Silver: "Prata", Gold: "Ouro", Platinum: "Platina", Diamond: "Diamante" };
type Badge = { track: keyof typeof badgeNames; eventId?: string; qualifyingCount: number; tier: keyof typeof tiers };

const preferencesPath = "/api/v1/me/badges/preferences";
type Preferences = { earningEnabled: boolean; visibility: "Private" | "Hidden" };

export default function Badges() {
  const preferences = useApi<Preferences>(preferencesPath);
  return <section className="member-card badge-page">
    <h1>Os meus distintivos</h1>
    <p>Os teus distintivos são privados. Só tu podes consultá-los.</p>
    {preferences.loading && <Loading>A carregar preferências…</Loading>}
    <Feedback error={preferences.error} retry={preferences.refresh} />
    {preferences.data && <BadgeSettings initial={preferences.data} />}
  </section>;
}

function BadgeSettings({ initial }: { initial: Preferences }) {
  const [saved, setSaved] = useState(initial);
  const [draft, setDraft] = useState(initial);
  const action = useAction();
  const changed = draft.earningEnabled !== saved.earningEnabled || draft.visibility !== saved.visibility;

  async function save() {
    if (!changed) return;
    await action.run(async () => {
      const result = await writeApi<Preferences>(preferencesPath, "PUT", draft);
      setSaved(result);
      setDraft(result);
    }, "Preferências guardadas.");
  }

  return <>
    <form className="member-ops-form badge-settings" onSubmit={event => {event.preventDefault(); void save();}}>
      <fieldset disabled={action.busy}>
        <legend>Preferências</legend>
        <label>
          <input type="checkbox" checked={draft.earningEnabled}
            onChange={event => setDraft({ ...draft, earningEnabled: event.target.checked })} />
          <span>Ganhar distintivos
            <small>Se ativares esta opção, as novas confirmações das tuas ocorrências contam para o teu progresso.
              Podes parar a qualquer momento. As confirmações durante a pausa ficam de fora.</small>
          </span>
        </label>
        <label>
          <input type="checkbox" checked={draft.visibility === "Hidden"}
            onChange={event => setDraft({ ...draft, visibility: event.target.checked ? "Hidden" : "Private" })} />
          <span>Ocultar os meus distintivos
            <small>Esconde a lista nesta conta. O progresso fica guardado e a opção de ganhar distintivos mantém-se.</small>
          </span>
        </label>
      </fieldset>
      <button type="submit" className="member-primary" disabled={action.busy || !changed}>
        {action.busy ? "A guardar…" : "Guardar preferências"}
      </button>
      <Feedback error={changed ? action.error : undefined} notice={changed ? undefined : action.notice} />
    </form>
    <div className="member-ops-section">
      <h2>Progresso</h2>
      {!saved.earningEnabled && <p>A atribuição de novos distintivos está desativada.</p>}
      {saved.visibility === "Hidden"
        ? <p>Os teus distintivos estão ocultos.</p>
        : <BadgeList earning={saved.earningEnabled} />}
    </div>
  </>;
}

function BadgeList({ earning }: { earning: boolean }) {
  const badges = useApi<Badge[]>("/api/v1/me/badges", { period: 10_000 });
  return <>
    {badges.loading && <Loading />}
    <Feedback error={badges.error} retry={badges.refresh} />
    {earning && badges.data?.length === 0 && <p>Ainda não ganhaste distintivos. A primeira ocorrência confirmada pela equipa vale o nível Madeira.</p>}
    <ul className="member-ops-list">{badges.data?.map(badge => <li key={`${badge.track}/${badge.eventId ?? ""}`}>
      <strong>{badgeNames[badge.track]}</strong> · {tiers[badge.tier]}
      {badge.track === "ReportHistory" ? <>
        <p>{badge.qualifyingCount === 1 ? "1 ocorrência confirmada" : `${badge.qualifyingCount} ocorrências confirmadas`}</p>
        <small>O histórico reúne as tuas ocorrências de todos os eventos. Se a equipa retirar uma confirmação, o total e o nível são recalculados.</small>
      </> : <p>{badge.qualifyingCount} ações contabilizadas</p>}
      {badge.eventId && <a href={`/events/${badge.eventId}`}>Abrir evento</a>}
    </li>)}</ul>
  </>;
}
