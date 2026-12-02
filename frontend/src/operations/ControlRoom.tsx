import { useState } from "react";
import type { FormEvent } from "react";
import { eventApi, writeApi } from "./api";
import { categories, fallbackReasons, formatTime, labelOf, priorities, requestStatuses } from "./labels";
import type { ControlRequest, Team } from "./types";
import { Feedback, Loading, Options } from "./ui";
import { useAction, useApi } from "./useApi";
import { VenueMapImage } from "./VenueMap";

type HistoryItem = {
  field: "category" | "priority" | "status" | "routedTeamId" | "triage";
  oldValue: string | null;
  newValue: string | null;
  actorUserId: string;
  actorName: string | null;
  changedAt: string;
};
type Items<T> = { items: T[] };
const fields = { category: "Categoria", priority: "Prioridade", status: "Estado", routedTeamId: "Equipa", triage: "Triagem" };
const triageLabels = { Pending: "A aguardar triagem", Suggested: "Sugestão disponível", NotTriaged: "Sem triagem",
  Accepted: "Sugestão aceite", Changed: "Triagem manual" };

function History({ changes, teams }: { changes: HistoryItem[]; teams: Team[] }) {
  function value(field: HistoryItem["field"], code: string | null) {
    if (!code) return "—";
    if (field === "routedTeamId") return teams.find(team => team.teamId === code)?.name ?? code;
    const labels: Record<string, string> = field === "category" ? categories
      : field === "priority" ? priorities : field === "status" ? requestStatuses : triageLabels;
    return labels[code] ?? code;
  }

  return <section className="member-ops-section">
    <h3>Histórico do pedido</h3>
    {changes.length === 0 ? <p>O pedido ainda não tem alterações.</p> : <ol className="member-ops-list">
      {changes.map((change, index) => <li key={`${change.changedAt}/${change.field}/${index}`}>
        <strong>{fields[change.field]}</strong>: {value(change.field, change.oldValue)} → {value(change.field, change.newValue)}
        <div><time dateTime={change.changedAt}>{formatTime.format(new Date(change.changedAt))}</time>
          {` · ${change.actorName ?? change.actorUserId}`}</div>
      </li>)}
    </ol>}
  </section>;
}

function ControlDetail({ eventId, requestId, onRefresh, teams }: {
  eventId: string; requestId: string; onRefresh: () => void; teams: Team[];
}) {
  const path = `${eventApi(eventId)}/help-requests/${requestId}` as const;
  const detail = useApi<ControlRequest>(path, { period: 3_000 });
  const history = useApi<Items<HistoryItem>>(`${path}/history`);
  const action = useAction();
  const [pickedTeam, setPickedTeam] = useState<string>();
  const request = detail.data;

  function refresh() {
    detail.refresh();
    history.refresh();
    onRefresh();
  }

  function post(suffix: "acknowledge" | "accept-suggestion" | "route" | "close", notice: string, body?: unknown) {
    void action.run(async () => {
      await writeApi(`${path}/${suffix}`, "POST", body);
      refresh();
    }, notice);
  }

  function update(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const values = new FormData(form);
    const category = values.get("category");
    const priority = values.get("priority");
    if (!category && !priority) return;
    void action.run(async () => {
      await writeApi(path, "PATCH", { ...(category && { category }), ...(priority && { priority }) });
      form.reset();
      refresh();
    }, "Triagem guardada.");
  }

  const responders = teams.filter(team => team.permissions.some(permission => permission.permission === "HelpRequests.Respond"));
  const preferred = pickedTeam ?? request?.routedTeamId ?? request?.defaultTeamId;
  const selectedTeam = responders.some(team => team.teamId === preferred) ? preferred : undefined;
  return <div className="member-ops-detail">
    {detail.loading && <Loading>A carregar pedido…</Loading>}
    <Feedback error={detail.error} retry={refresh} />
    {request && <>
      <h3>Detalhe do pedido</h3>
      <p className="member-ops-description">{request.description}</p>
      <dl className="member-ops-facts">
        <div><dt>Estado</dt><dd>{requestStatuses[request.status]}</dd></div>
        <div><dt>Categoria</dt><dd>{labelOf(categories, request.category)}</dd></div>
        <div><dt>Prioridade</dt><dd>{labelOf(priorities, request.priority)}</dd></div>
        <div><dt>Equipa</dt><dd>{teams.find(team => team.teamId === request.routedTeamId)?.name
          ?? (request.routedTeamId ? "Equipa atribuída" : "Por encaminhar")}</dd></div>
      </dl>
      <section className="member-ops-triage">
        <h4>Triagem</h4>
        <p>{triageLabels[request.triage.state]}
          {request.triage.notTriagedReason && ` · ${fallbackReasons[request.triage.notTriagedReason] ?? request.triage.notTriagedReason}`}
        </p>
        {request.triage.suggestedCategory && <div>
          <strong>Sugestão: {labelOf(categories, request.triage.suggestedCategory)} · {labelOf(priorities, request.triage.suggestedPriority)}</strong>
          {request.triage.suggestedReason && <p>{request.triage.suggestedReason}</p>}
        </div>}
      </section>
      {request.status !== "Closed" && <>
        <div className="member-ops-actions">
          {request.status === "Submitted" && <button type="button" disabled={action.busy}
            onClick={() => post("acknowledge", "Pedido marcado como visto.")}>Marcar como visto</button>}
          {request.triage.state === "Suggested" && <button type="button" disabled={action.busy}
            onClick={() => post("accept-suggestion", "Sugestão aceite.")}>Aceitar sugestão</button>}
        </div>
        <form className="member-ops-form" onSubmit={update}>
          <div className="member-ops-fields">
            <label>Categoria<select name="category"><option value="">Manter categoria</option><Options labels={categories} /></select></label>
            <label>Prioridade<select name="priority"><option value="">Manter prioridade</option><Options labels={priorities} /></select></label>
          </div>
          <button type="submit" disabled={action.busy}>Guardar triagem manual</button>
        </form>
        {["Submitted", "Seen"].includes(request.status) && <form className="member-ops-form" onSubmit={event => {
          event.preventDefault();
          if (selectedTeam) post("route", "Pedido encaminhado.", { teamId: selectedTeam });
        }}>
          <label>Equipa de resposta<select required value={selectedTeam ?? ""} onChange={event => setPickedTeam(event.target.value)}>
            <option value="">Selecionar equipa</option>
            {responders.map(team => <option key={team.teamId} value={team.teamId}>
              {team.name}{team.teamId === request.defaultTeamId ? " (sugerida)" : ""}
            </option>)}
          </select></label>
          <button type="submit" className="member-primary" disabled={action.busy || !selectedTeam}>Encaminhar pedido</button>
        </form>}
        <button type="button" className="member-ops-danger" disabled={action.busy} onClick={() => {
          if (window.confirm("Fechar este pedido de ajuda?")) post("close", "Pedido fechado.");
        }}>Fechar pedido</button>
      </>}
      <Feedback {...action} />
      {history.loading && <Loading>A carregar histórico…</Loading>}
      <Feedback error={history.error} retry={history.refresh} />
      {history.data && <History changes={history.data.items} teams={teams} />}
    </>}
  </div>;
}

export default function ControlRoom({ eventId }: { eventId: string }) {
  const base = eventApi(eventId);
  const queue = useApi<Items<ControlRequest>>(`${base}/help-requests`, { period: 2_000 });
  const health = useApi<{ available: boolean; reason: string | null }>(queue.data ? `${base}/triage-status` : undefined, { period: 2_000 });
  const teams = useApi<Team[]>(queue.data ? `${base}/teams` : undefined);
  const [selected, setSelected] = useState<string>();
  const [mapVersion, setMapVersion] = useState<number>();
  const requests = queue.data?.items ?? [];
  const versions = [...new Set(requests.map(request => request.location.mapVersion))].sort((a, b) => b - a);
  const currentVersion = mapVersion && versions.includes(mapVersion) ? mapVersion : versions[0];

  function select(request: ControlRequest) {
    setSelected(request.id);
    setMapVersion(request.location.mapVersion);
  }

  return <section className="member-ops-section">
    <h2>Sala de controlo</h2>
    {queue.loading && <Loading>A carregar a fila de pedidos…</Loading>}
    <Feedback error={queue.error} retry={queue.refresh} />
    {queue.data && <>
      {health.data && !health.data.available && <p className="member-ops-callout" role="status">
        Triagem automática indisponível. Os pedidos continuam a chegar e podem ser triados manualmente.
        {health.data.reason && ` ${fallbackReasons[health.data.reason] ?? ""}`}
      </p>}
      <Feedback error={health.error} retry={health.refresh} />
      <Feedback error={teams.error} retry={teams.refresh} />
      {requests.length === 0 && <p>Sem pedidos ativos neste evento.</p>}
      <div className="member-ops-workspace">
        <div>
          {requests.length > 0 && <>
            <h3>Fila de pedidos</h3>
            <ul className="member-ops-list member-ops-queue">
              {requests.map(request => <li key={request.id}><button type="button" aria-pressed={selected === request.id}
                onClick={() => select(request)}>
                <strong>{request.description}</strong>
                <span>{requestStatuses[request.status]} · {labelOf(priorities, request.priority)}</span>
              </button></li>)}
            </ul>
          </>}
          {currentVersion !== undefined && <>
            {versions.length > 1 && <label>Versão do mapa<select value={currentVersion}
              onChange={event => setMapVersion(Number(event.target.value))}>
              {versions.map(version => <option key={version} value={version}>{version}</option>)}
            </select></label>}
            <VenueMapImage eventId={eventId} version={currentVersion} pins={requests
              .filter(request => request.location.mapVersion === currentVersion)
              .map(request => ({ ...request.location, id: request.id, label: request.description }))}
            onSelect={id => setSelected(id)} />
          </>}
        </div>
        {selected && <ControlDetail key={selected} eventId={eventId} requestId={selected}
          teams={teams.data ?? []} onRefresh={queue.refresh} />}
      </div>
    </>}
  </section>;
}
