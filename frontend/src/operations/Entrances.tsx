import { eventApi, writeApi } from "./api";
import { entranceLine, entrancesOf } from "./entranceView";
import { entranceStates } from "./labels";
import type { EntranceStatus, MapVersion, PointOfInterest } from "./types";
import { Feedback, Loading } from "./ui";
import { useAction, useApi } from "./useApi";

/** The status of each entrance, set by whoever has Entrances.Update (US-59). */
export default function Entrances({ eventId }: { eventId: string }) {
  const versions = `${eventApi(eventId)}/map-versions` as const;
  // Another member may be setting them too, or uploading the first map
  const current = useApi<MapVersion>(`${versions}/current`, { period: 10_000, mayAppear: true });
  const action = useAction();
  const map = current.data;
  const entrances = entrancesOf(map?.pointsOfInterest ?? []);

  function set(entrance: PointOfInterest, state: EntranceStatus["state"]) {
    void action.run(async () => {
      try {
        await writeApi(`${versions}/${map?.version}/points-of-interest/${entrance.poiId}/entrance-status`, "PUT", { state });
      } finally {
        // Also when it is refused: a new map may have replaced this one
        current.refresh();
      }
    }, `${entrance.name}: ${entranceStates[state]}.`);
  }

  return <section className="member-ops-section" aria-label="Estado das entradas">
    <h2>Estado das entradas</h2>
    <p>Os participantes veem o estado de cada entrada, com a hora em que foi atualizado.</p>
    {current.loading && <Loading>A carregar as entradas…</Loading>}
    {current.missing ? <p>Este evento ainda não tem mapa.</p> : <Feedback error={current.error} retry={current.refresh} />}
    <Feedback {...action} />
    {map && !entrances.length && <p>O mapa ainda não tem entradas.</p>}
    <ul className="member-ops-list">
      {entrances.map(entrance => <li key={entrance.poiId}>
        <strong>{entrance.name}</strong>
        <p>{entranceLine(entrance.entranceStatus, new Date())}</p>
        <div className="member-ops-actions entrance-states" role="group" aria-label={`Estado de ${entrance.name}`}>
          {(Object.keys(entranceStates) as EntranceStatus["state"][]).map(state => <button key={state} type="button"
            aria-pressed={entrance.entranceStatus?.state === state} disabled={action.busy}
            onClick={() => set(entrance, state)}>{entranceStates[state]}</button>)}
        </div>
      </li>)}
    </ul>
  </section>;
}
