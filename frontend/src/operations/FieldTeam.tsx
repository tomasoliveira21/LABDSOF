import { useState } from "react";
import { eventApi, writeApi } from "./api";
import { categories, formatTime, labelOf, taskStatuses } from "./labels";
import type { FieldTask } from "./types";
import { Feedback, Loading } from "./ui";
import { useAction, useApi } from "./useApi";
import { VenueMapImage } from "./VenueMap";

export default function FieldTeam({ eventId, userId }: { eventId: string; userId: string }) {
  const path = `${eventApi(eventId)}/field-tasks` as const;
  const tasks = useApi<{ items: FieldTask[] }>(path, { period: 2_000 });
  const action = useAction();
  const [selected, setSelected] = useState("");
  const detail = tasks.data?.items.find(task => task.id === selected);
  const taken = (task: FieldTask) => task.status === "Accepted"
    ? task.acceptedBy === userId ? "Aceite por ti" : "Aceite por outro membro" : taskStatuses[task.status];

  return <section className="member-ops-section">
    <h2>Equipa no terreno</h2>
    {tasks.loading && <Loading>A carregar os pedidos atribuídos…</Loading>}
    <Feedback error={tasks.error} retry={tasks.refresh} />
    <Feedback {...action} />
    {tasks.data?.items.length === 0 && <p>As tuas equipas não têm pedidos ativos.</p>}
    <div className="member-ops-workspace">
      <ul className="member-ops-list member-ops-queue">
        {tasks.data?.items.map(task => <li key={task.id}>
          <button type="button" aria-pressed={selected === task.id} onClick={() => setSelected(task.id)}>
            <strong>{task.target.description}</strong>
            <span>{labelOf(categories, task.target.category)} · {taken(task)}</span>
          </button>
        </li>)}
      </ul>
      {detail && <div className="member-ops-detail">
        <h3>Pedido atribuído</h3>
        <p className="member-ops-description">{detail.target.description}</p>
        <p>{labelOf(categories, detail.target.category)} · {taken(detail)}</p>
        <p>Última alteração <time dateTime={detail.updatedAt}>{formatTime.format(new Date(detail.updatedAt))}</time></p>
        <VenueMapImage eventId={eventId} version={detail.target.location.mapVersion}
          pins={[{ ...detail.target.location, id: detail.target.id, label: "Local do pedido" }]} />
        {detail.status === "Open" && <button type="button" className="member-primary" disabled={action.busy}
          onClick={() => void action.run(async () => {
            try {
              await writeApi(`${path}/${detail.id}/accept`, "POST");
            } finally {
              tasks.refresh();
            }
          }, "Pedido aceite. O participante já pode ver que estás a caminho.")}>Aceitar pedido</button>}
      </div>}
    </div>
  </section>;
}
