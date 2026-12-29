import { useState } from "react";
import { Icon } from "../farol/icon";
import { eventApi, writeApi } from "./api";
import DetailPanel, { EmptyPanel } from "./DetailPanel";
import { categories, descriptionOf, formatTime, labelOf, taskStatuses } from "./labels";
import { locationSource } from "./phoneLocation";
import type { FieldTask } from "./types";
import { Feedback, Loading } from "./ui";
import { useAction, useApi } from "./useApi";
import { VenueMapImage } from "./VenueMap";

export default function FieldTeam({ eventId, userId }: { eventId: string; userId: string }) {
  const path = `${eventApi(eventId)}/field-tasks` as const;
  const tasks = useApi<{ items: FieldTask[] }>(path, { period: 2_000 });
  const action = useAction();
  const [selected, setSelected] = useState("");
  // The reports to check on site (Verify, US-52) have no page yet: shown here they would read as deleted requests
  const requests = tasks.data?.items.filter(task => task.purpose === "Assist") ?? [];
  const detail = requests.find(task => task.id === selected);
  const canResolve = detail?.status === "Accepted" && detail.acceptedBy === userId;
  const taken = (task: FieldTask) => task.status === "Accepted"
    ? task.acceptedBy === userId ? "Aceite por ti" : "Aceite por outro membro" : taskStatuses[task.status];

  return <section aria-label="Equipa no terreno">
    {tasks.loading && <Loading>A carregar os pedidos atribuídos…</Loading>}
    <Feedback error={tasks.error} retry={tasks.refresh} />
    {!detail && <Feedback {...action} />}
    {tasks.data && <div className="field-grid">
      <section className="ops-queue">
        <div className="section-bar"><span><Icon name="shield" size={18} /> Pedidos atribuídos</span>
          <span className="count">{requests.length}</span></div>
        {requests.length ? <div className="request-list">{requests.map(task =>
          <button key={task.id} type="button" className={selected === task.id ? "request-selected" : undefined}
            aria-pressed={selected === task.id} onClick={() => setSelected(task.id)}>
            <div className="row-ref"><span className="reference">{task.target.id.slice(0, 8).toUpperCase()}</span>
              <span className="status">{taken(task)}</span></div>
            <strong>{descriptionOf(task.target.description)}</strong>
          </button>)}</div> : <EmptyPanel icon="check" title="Sem pedidos atribuídos">Os pedidos encaminhados aparecem aqui.</EmptyPanel>}
      </section>
      <DetailPanel label="Painel da equipa" open={Boolean(detail)} onClose={() => setSelected("")}>
        {detail ? <div className="detail-content field-detail">
          <div className="request-heading"><span className="reference">{detail.target.id.slice(0, 8).toUpperCase()}</span>
            <h2>Pedido atribuído</h2><span className="status">{taken(detail)}</span></div>
          <p className="request-description">{descriptionOf(detail.target.description)}</p>
          <div className="field-instructions">
            <h3>{labelOf(categories, detail.target.category)}</h3>
            <p>Última alteração <time dateTime={detail.updatedAt}>{formatTime.format(new Date(detail.updatedAt))}</time></p>
            {detail.target.location && <p>Localização: {locationSource(detail.target.location)}</p>}
          </div>
          {detail.target.location && <VenueMapImage key={detail.target.location.mapVersion} eventId={eventId}
            version={detail.target.location.mapVersion} compact
            pins={[{ ...detail.target.location, id: detail.target.id, label: "Local do pedido", icon: "alert" }]} />}
          {(detail.status === "Open" || canResolve) && <button type="button" className="accept-action" disabled={action.busy}
            onClick={() => void action.run(async () => {
              try {
                await writeApi<FieldTask>(`${path}/${detail.id}/${canResolve ? "resolve" : "accept"}`, "POST");
              } finally {
                tasks.refresh();
              }
            }, canResolve ? "Pedido marcado como resolvido." : "Pedido aceite. O participante já pode ver que estás a caminho.")}>
            <Icon name={canResolve ? "check" : "route"} size={18} /> {canResolve ? "Marcar como resolvido" : "Aceitar pedido"}
          </button>}
          <Feedback {...action} />
        </div> : <EmptyPanel icon="map" title="Seleciona um pedido">Vê onde a pessoa precisa de ajuda.</EmptyPanel>}
      </DetailPanel>
    </div>}
  </section>;
}
