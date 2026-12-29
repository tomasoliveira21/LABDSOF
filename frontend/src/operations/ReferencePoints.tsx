import { useState } from "react";
import { ApiError, eventApi, writeApi } from "./api";
import { parseCoordinates } from "./phoneLocation";
import type { MapVersion, Point, ReferencePoint } from "./types";
import { Feedback, Loading } from "./ui";
import { useAction, useApi } from "./useApi";
import { VenueMapImage } from "./VenueMap";

const letters = ["A", "B", "C"] as const;
type Draft = { position?: Point; text: string };
const empty = (): Draft[] => letters.map(() => ({ text: "" }));

function PointsForm({ eventId, map, busy, onSave }: {
  eventId: string; map: MapVersion; busy: boolean; onSave: (points: ReferencePoint[]) => void;
}) {
  const saved = map.referencePoints.length === letters.length;
  const [drafts, setDrafts] = useState<Draft[]>(() => saved
    ? map.referencePoints.map(point => ({ position: point.position, text: `${point.latitude}, ${point.longitude}` })) : empty());
  const [active, setActive] = useState(0);
  const [missing, setMissing] = useState<string>();
  const points = drafts.flatMap(({ position, text }) => {
    const coordinates = parseCoordinates(text);
    return position && coordinates ? [{ position, ...coordinates }] : [];
  });
  const place = drafts[active]?.position;
  const change = (index: number, values: Partial<Draft>) =>
    setDrafts(previous => previous.map((draft, at) => at === index ? { ...draft, ...values } : draft));

  return <form className="member-ops-form" onSubmit={event => {
    event.preventDefault();
    // The browser has already refused coordinates it cannot read; a point may still have no place on the map.
    const unplaced = drafts.findIndex(({ position }) => !position);
    setMissing(unplaced < 0 ? undefined : `Falta marcar o ponto ${letters[unplaced]} no mapa.`);
    if (unplaced >= 0) setActive(unplaced);
    else if (points.length === letters.length) onSave(points);
  }}>
    <p role="status">{saved ? "A localização do telemóvel está ativa neste mapa."
      : "Sem os três pontos, os participantes marcam o local à mão."}</p>
    <div className="member-ops-fields">
      {letters.map((letter, index) => <label key={letter}>Ponto {letter}: latitude, longitude
        <input value={drafts[index]?.text} required placeholder="41.1479, -8.6110" autoComplete="off" disabled={busy}
          onChange={event => {
            const { value } = event.currentTarget;
            event.currentTarget.setCustomValidity(parseCoordinates(value) ? "" : "Escreve a latitude e a longitude, por exemplo 41.1479, -8.6110.");
            setActive(index);
            change(index, { text: value });
          }} />
      </label>)}
    </div>
    <fieldset className="member-ops-choice" disabled={busy}>
      <legend>Ponto a marcar no mapa</legend>
      {letters.map((letter, index) => <label key={letter}>
        <input type="radio" name="reference-point" checked={active === index} onChange={() => setActive(index)} />
        Ponto {letter}{drafts[index]?.position ? " · marcado" : ""}
      </label>)}
    </fieldset>
    <p>{points.length} de 3 completos. Toca no mapa, ou usa as setas e Enter: o ponto {letters[active]} fica onde marcares.</p>
    <VenueMapImage eventId={eventId} version={map.version} point={place && { ...place, letter: letters[active] }}
      onPick={busy ? undefined : position => { setMissing(undefined); change(active, { position }); }}
      pins={drafts.flatMap(({ position }, index) => position && index !== active
        ? [{ ...position, id: String(index), label: `Ponto ${letters[index]}`, letter: letters[index] }] : [])} />
    <div className="account-actions">
      <button type="submit" className="member-primary" disabled={busy}>Guardar pontos</button>
      <button type="button" disabled={busy} onClick={() => { setDrafts(empty()); setActive(0); setMissing(undefined); }}>Limpar</button>
    </div>
    <Feedback error={missing} />
  </form>;
}

/** The three places that put a phone's position on the current map (US-23 AC-2, ADR-007 decision 6). */
export default function ReferencePoints({ eventId }: { eventId: string }) {
  const versions = `${eventApi(eventId)}/map-versions` as const;
  const current = useApi<MapVersion>(`${versions}/current`);
  const action = useAction();
  const map = current.data;

  function save(points: ReferencePoint[]) {
    void action.run(async () => {
      try {
        await writeApi<MapVersion>(`${versions}/${map?.version}/reference-points`, "PUT", { referencePoints: points });
      } catch (error) {
        if (error instanceof ApiError && error.response.status === 400) {
          throw new ApiError(error.response, "Os três pontos têm de estar afastados, fora de uma linha reta e cada um com as suas coordenadas. Confirma se não trocaste dois.");
        }
        throw error;
      }
      current.refresh();
    }, "Pontos de referência guardados.");
  }

  return <section>
    <h3>Localização do telemóvel{map && ` · mapa versão ${map.version}`}</h3>
    {current.loading && <Loading>A carregar o mapa do recinto…</Loading>}
    {current.forbidden ? <p>Carrega primeiro o mapa do recinto.</p> : <Feedback error={current.error} retry={current.refresh} />}
    {map && <PointsForm key={JSON.stringify([map.version, map.referencePoints])} eventId={eventId} map={map}
      busy={action.busy} onSave={save} />}
    <Feedback {...action} />
  </section>;
}
