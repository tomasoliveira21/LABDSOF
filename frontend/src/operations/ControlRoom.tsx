import { useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import { Icon } from "../farol/icon";
import DetailPanel, { EmptyPanel } from "./DetailPanel";
import { RequestBadge } from "./RequestBadge";
import { eventApi, writeApi } from "./api";
import { actorOf, categories, descriptionOf, fallbackReasons, formatTime, labelOf, priorities, requestStatuses } from "./labels";
import type { ActorKind } from "./labels";
import { locationSource } from "./phoneLocation";
import type { ControlRequest, MapVersion, Team } from "./types";
import { Feedback, Loading, Options } from "./ui";
import { useAction, useApi } from "./useApi";
import { VenueMapImage } from "./VenueMap";

type HistoryItem = {
  field: "category" | "priority" | "status" | "routedTeamId" | "triage";
  oldValue: string | null;
  newValue: string | null;
  actorUserId: string;
  actorName: string | null;
  actorKind: ActorKind;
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

  return <section className="history-section">
    <h3>Histórico do pedido</h3>
    {changes.length === 0 ? <p>O pedido ainda não tem alterações.</p> : <ol className="history">
      {[...changes].reverse().map((change, index) => <li key={`${change.changedAt}/${change.field}/${index}`}>
        <span className="history-dot" />
        <div><strong>{fields[change.field]}</strong>: {value(change.field, change.oldValue)} → {value(change.field, change.newValue)}
          <small><time dateTime={change.changedAt}>{formatTime.format(new Date(change.changedAt))}</time>
            {` · ${actorOf(change)}`}</small></div>
      </li>)}
    </ol>}
  </section>;
}

function ControlDetail({ eventId, requestId, onRefresh, teams }: {
  eventId: string; requestId: string; onRefresh: () => void; teams: Team[];
}) {
  const path = `${eventApi(eventId)}/help-requests/${requestId}` as const;
  const detail = useApi<ControlRequest>(path, { period: 3_000 });
  // Read again while the panel is open: a member of the history may delete the account (US-05 D17a), which changes no
  // request. Slower than the detail, because the gateway counts every read of an account against one limit.
  const history = useApi<Items<HistoryItem>>(`${path}/history`, { period: 10_000 });
  const action = useAction();
  const [pickedTeam, setPickedTeam] = useState<string>();
  const request = detail.data;
  const heading = useRef<HTMLHeadingElement>(null);
  const failure = useRef<HTMLDivElement>(null);
  const pressed = useRef<Element>(null);

  function refresh() {
    detail.refresh();
    history.refresh();
    onRefresh();
  }

  /** The button pressed is disabled while it saves, and then often goes away: the focus goes to the top of the request. */
  async function act(work: () => Promise<unknown>, notice: string) {
    pressed.current = document.activeElement;
    if (await action.run(work, notice) && focusLeft()) heading.current?.focus();
  }

  function focusLeft() {
    return [document.body, pressed.current].includes(document.activeElement);
  }

  // When it fails, to the message, once it is there: on a phone the top of the request would leave it off the screen.
  useEffect(() => {
    if (action.error && !action.busy && focusLeft()) failure.current?.focus();
  }, [action.error, action.busy]);

  function post(suffix: "acknowledge" | "accept-suggestion" | "route" | "close", notice: string, body?: unknown) {
    void act(async () => {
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
    void act(async () => {
      await writeApi(path, "PATCH", { ...(category && { category }), ...(priority && { priority }) });
      form.reset();
      refresh();
    }, "Triagem guardada.");
  }

  const responders = teams.filter(team => team.permissions.some(permission => permission.permission === "HelpRequests.Respond"));
  const preferred = pickedTeam ?? request?.routedTeamId ?? request?.defaultTeamId;
  const selectedTeam = responders.some(team => team.teamId === preferred) ? preferred : undefined;
  return <div className="detail-content">
    {detail.loading && <Loading>A carregar pedido…</Loading>}
    <Feedback error={detail.error} retry={refresh} />
    {request && <>
      <div className="request-heading"><span className="reference">{request.id.slice(0, 8).toUpperCase()}</span>
        <h2 ref={heading} tabIndex={-1}>Detalhe do pedido</h2><RequestBadge status={request.status} /></div>
      <p className="request-description">{descriptionOf(request.description)}</p>
      <dl className="member-ops-facts">
        <div><dt>Estado</dt><dd>{requestStatuses[request.status]}</dd></div>
        <div><dt>Categoria</dt><dd>{labelOf(categories, request.category)}</dd></div>
        <div><dt>Prioridade</dt><dd>{labelOf(priorities, request.priority)}</dd></div>
        <div><dt>Equipa</dt><dd>{teams.find(team => team.teamId === request.routedTeamId)?.name
          ?? (request.routedTeamId ? "Equipa atribuída" : "Por encaminhar")}</dd></div>
        {request.location && <div><dt>Localização</dt><dd>{locationSource(request.location)}</dd></div>}
      </dl>
      <div className="triage-box"><Icon name="spark" size={18} /><div>
        <strong>Triagem</strong>
        <p>{triageLabels[request.triage.state]}
          {request.triage.notTriagedReason && ` · ${fallbackReasons[request.triage.notTriagedReason] ?? request.triage.notTriagedReason}`}
        </p>
        {request.triage.suggestedCategory && <div>
          <strong>Sugestão: {labelOf(categories, request.triage.suggestedCategory)} · {labelOf(priorities, request.triage.suggestedPriority)}</strong>
          {request.triage.suggestedReason && <p>{request.triage.suggestedReason}</p>}
        </div>}
      </div></div>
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
          <button type="submit" className="dispatch-action" disabled={action.busy || !selectedTeam}>Encaminhar pedido <Icon name="arrow-right" size={17} /></button>
        </form>}
        <button type="button" className="member-ops-danger" disabled={action.busy} onClick={() => {
          if (window.confirm("Fechar este pedido de ajuda?")) post("close", "Pedido fechado.");
        }}>Fechar pedido</button>
      </>}
      <div ref={failure} tabIndex={-1}><Feedback {...action} /></div>
      {history.loading && <Loading>A carregar histórico…</Loading>}
      <Feedback error={history.error} retry={history.refresh} />
      {history.data && <History changes={history.data.items} teams={teams} />}
    </>}
  </div>;
}

export default function ControlRoom({ eventId }: { eventId: string }) {
  const base = eventApi(eventId);
  const queue = useApi<Items<ControlRequest>>(`${base}/help-requests`, { period: 2_000 });
  const health = useApi<{ available: boolean; reason: string | null; checkedAt: string }>(queue.data ? `${base}/triage-status` : undefined, { period: 2_000 });
  const teams = useApi<Team[]>(queue.data ? `${base}/teams` : undefined);
  const currentMap = useApi<MapVersion>(queue.data ? `${base}/map-versions/current` : undefined);
  const [selected, setSelected] = useState<string>();
  const [controlView, setControlView] = useState<"queue" | "map">("queue");
  const [mapVersion, setMapVersion] = useState<number>();
  const requests = queue.data?.items ?? [];
  const versions = [...new Set(requests.flatMap(request => request.location ? [request.location.mapVersion] : []))].sort((a, b) => b - a);
  const currentVersion = mapVersion && versions.includes(mapVersion) ? mapVersion : versions[0] ?? currentMap.data?.version;

  function select(request: ControlRequest) {
    setSelected(request.id);
    if (request.location) setMapVersion(request.location.mapVersion);
  }

  return <section aria-label="Sala de controlo">
    {queue.loading && <Loading>A carregar a fila de pedidos…</Loading>}
    <Feedback error={queue.error} retry={queue.refresh} />
    {queue.data && <>
      {health.data && !health.data.available && <div className="manual-banner" role="status"><Icon name="info" size={19} /><span>
        <strong>Triagem automática indisponível.</strong> Define a categoria e a prioridade manualmente.
        {health.data.reason && ` ${fallbackReasons[health.data.reason] ?? ""}`}
      </span>
        <small>Verificado em <time dateTime={health.data.checkedAt}>{formatTime.format(new Date(health.data.checkedAt))}</time></small>
      </div>}
      <Feedback error={health.error} retry={health.refresh} />
      <Feedback error={teams.error} retry={teams.refresh} />
      <div className="control-switch" role="group" aria-label="Vista da sala de controlo">
        <button type="button" aria-pressed={controlView === "queue"} onClick={() => setControlView("queue")}><Icon name="list" /> Fila</button>
        <button type="button" aria-pressed={controlView === "map"} onClick={() => setControlView("map")}><Icon name="map" /> Mapa</button>
      </div>
      <div className={`ops-grid view-${controlView}`}>
        <section className="ops-queue">
          <div className="section-bar"><span><Icon name="list" size={18} /> Fila de pedidos</span><span className="count">{requests.length}</span></div>
          {requests.length ? <div className="request-list">
            {requests.map(request => <button key={request.id} type="button"
              className={selected === request.id ? "request-selected" : undefined} aria-pressed={selected === request.id}
              onClick={() => select(request)}>
              <div className="row-ref"><span className="reference">{request.id.slice(0, 8).toUpperCase()}</span><RequestBadge status={request.status} /></div>
              <strong>{descriptionOf(request.description)}</strong>
              <span className="row-ref"><span className="count">{labelOf(priorities, request.priority)}</span>
                <small>Atualizado em <time dateTime={request.updatedAt}>{formatTime.format(new Date(request.updatedAt))}</time></small>
              </span>
            </button>)}
          </div> : <EmptyPanel icon="check" title="Sem pedidos ativos" />}
        </section>
        <section className="ops-map">
          <div className="section-bar"><span><Icon name="map" size={18} /> Planta do recinto</span></div>
          {versions.length > 1 && <label className="form-field live-map-versions">Versão do mapa<select value={currentVersion}
            onChange={event => setMapVersion(Number(event.target.value))}>
            {versions.map(version => <option key={version} value={version}>{version}</option>)}
          </select></label>}
          {currentVersion !== undefined
            ? <VenueMapImage key={currentVersion} eventId={eventId} version={currentVersion} pins={requests
                .flatMap(request => request.location?.mapVersion === currentVersion ? [{ ...request.location,
                  id: request.id, label: descriptionOf(request.description), icon: "alert",
                  highlighted: selected === request.id }] : [])}
                onSelect={id => setSelected(id)} />
            : <Feedback error={currentMap.error} retry={currentMap.refresh} />}
        </section>
        <DetailPanel label="Painel do pedido" open={Boolean(selected)} onClose={() => setSelected(undefined)}>
          {selected ? <ControlDetail key={selected} eventId={eventId} requestId={selected}
            teams={teams.data ?? []} onRefresh={queue.refresh} />
            : <EmptyPanel icon="pin" title="Seleciona um pedido">Abre um item da fila ou um marcador no mapa.</EmptyPanel>}
        </DetailPanel>
      </div>
    </>}
  </section>;
}
