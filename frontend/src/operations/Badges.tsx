import { useState } from "react";
import { useAction, useApi } from "./useApi";
import { writeApi } from "./api";
import { Feedback, Loading } from "./ui";
import type { Membership } from "../session/MembershipList";
import { badgeView, type Badge } from "./badgeView";

type Events = { memberships: ReturnType<typeof useApi<Membership[]>> };

const preferencesPath = "/api/v1/me/badges/preferences";
type Preferences = { earningEnabled: boolean; visibility: "Private" | "Hidden" };

export default function Badges({ memberships }: Events) {
  const preferences = useApi<Preferences>(preferencesPath);
  return <section className="member-card badge-page">
    <h1>Os meus distintivos</h1>
    <p>Os teus distintivos são privados. Só tu podes consultá-los.</p>
    {preferences.loading && <Loading>A carregar preferências…</Loading>}
    <Feedback error={preferences.error} retry={preferences.refresh} />
    {preferences.data && <BadgeSettings initial={preferences.data} memberships={memberships} />}
  </section>;
}

function BadgeSettings({ initial, memberships }: Events & { initial: Preferences }) {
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
            <small>Ativa e guarda esta opção antes de registares presença.
              Se o primeiro registo for anterior à ativação ou ocorrer durante uma pausa,
              esse evento não conta, mesmo que voltes a ler o QR.</small>
            <small>Só contam as ocorrências confirmadas com esta opção ativa. Se fizeres uma pausa, manténs o progresso.</small>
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
        : <BadgeList earning={saved.earningEnabled} memberships={memberships} />}
    </div>
  </>;
}

function BadgeList({ earning, memberships }: Events & { earning: boolean }) {
  const badges = useApi<Badge[]>("/api/v1/me/badges", { period: 10_000 });
  const byEvent = badges.data?.filter(item => item.track === "EventReporter") ?? [];
  const totals = badges.data?.filter(item => item.track !== "EventReporter") ?? [];
  return <>
    {badges.loading && <Loading />}
    <Feedback error={badges.error} retry={badges.refresh} />
    {earning && badges.data?.length === 0 && <>
      <p>Ainda não ganhaste distintivos. Podes ganhar o nível Madeira com uma presença num novo evento
        ou com uma ocorrência confirmada pela equipa.</p>
      <p>Se registaste presença pela primeira vez antes de ativar «Ganhar distintivos» ou durante uma pausa,
        esse evento não conta. Voltar a ler o QR não altera o resultado.</p>
    </>}
    {totals.length > 0 && <BadgeRows items={badgeView(totals, [])} />}
    {byEvent.length > 0 && <>
      <h3>Ocorrências por evento</h3>
      <p>Cada evento tem o seu nível. Se a equipa retirar uma confirmação, só muda o progresso desse evento e do histórico.</p>
      {memberships.loading && <Loading>A carregar os teus eventos…</Loading>}
      <Feedback error={memberships.error} retry={memberships.refresh} />
      {memberships.data && !memberships.error && <BadgeRows items={badgeView(byEvent, memberships.data)} />}
    </>}
  </>;
}

function BadgeRows({ items }: { items: ReturnType<typeof badgeView> }) {
  return <ul className="member-ops-list badge-rows">{items.map(item => <li key={item.key}>
    <strong>{item.href ? <a href={item.href}>{item.title}</a> : item.title}</strong>
    <span>{item.tier}</span>
    <p>{item.description}</p>
    {item.track === "EventAttendance" && <small>Cada evento conta uma vez, mesmo que leias o QR várias vezes.</small>}
    {item.track === "ReportHistory" && <small>O histórico reúne as tuas ocorrências de todos os eventos.</small>}
  </li>)}</ul>;
}
