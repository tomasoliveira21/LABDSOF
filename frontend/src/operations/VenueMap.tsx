import { useEffect, useState } from "react";
import { Icon } from "../farol/icon";
import { apiFetch } from "../session/client";
import { assertOk, errorMessage, eventApi } from "./api";
import { poiTypes } from "./labels";
import type { MapVersion, Point } from "./types";
import { Feedback, Loading } from "./ui";
import { useApi } from "./useApi";

const poiIcons = { Entrance: "enter", Stage: "music", Wc: "wc", FirstAid: "cross",
  Information: "info", TransportStop: "bus", Other: "pin" };
type Pin = Point & { id: string; label: string; icon?: string };
type ImageResult = { key: string; url?: string; error?: string };

export function VenueMapImage({ eventId, version, pins = [], onSelect }: {
  eventId: string; version: number; pins?: Pin[]; onSelect?: (id: string) => void;
}) {
  const path = `${eventApi(eventId)}/map-versions/${version}/image` as const;
  const [image, setImage] = useState<ImageResult>();
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    let url: string | undefined;
    async function read() {
      try {
        const response = await assertOk(await apiFetch(path, { signal, headers: { Accept: "image/png, application/problem+json" } }));
        const blob = await response.blob();
        if (signal.aborted) return;
        url = URL.createObjectURL(blob);
        setImage({ key: path, url });
      } catch (error) {
        if (!signal.aborted) setImage({ key: path, error: errorMessage(error) });
      }
    }
    void read();
    return () => {
      controller.abort();
      if (url) URL.revokeObjectURL(url);
    };
  }, [path, attempt]);

  const current = image?.key === path ? image : undefined;
  if (!current) return <Loading>A carregar a imagem do mapa…</Loading>;
  if (current.error) return <Feedback error={current.error} retry={() => setAttempt(value => value + 1)} />;

  return <figure className="member-ops-map">
    <div className="member-ops-map-image">
      <img src={current.url} alt="Mapa do recinto" />
      {pins.map(pin => onSelect
        ? <button type="button" className="member-ops-pin" key={pin.id} aria-label={pin.label} title={pin.label}
            style={{ left: `${pin.x * 100}%`, top: `${pin.y * 100}%` }} onClick={() => onSelect(pin.id)}><Icon name={pin.icon ?? "pin"} size={14} /></button>
        : <span className="member-ops-pin" key={pin.id} title={pin.label}
            style={{ left: `${pin.x * 100}%`, top: `${pin.y * 100}%` }} aria-hidden="true"><Icon name={pin.icon ?? "pin"} size={14} /></span>)}
    </div>
    <figcaption>Mapa do recinto · versão {version}</figcaption>
  </figure>;
}

export default function VenueMap({ eventId }: { eventId: string }) {
  const current = useApi<MapVersion>(`${eventApi(eventId)}/map-versions/current`);
  if (current.loading) return <Loading>A carregar o mapa do recinto…</Loading>;
  if (!current.data) return <Feedback error={current.error} retry={current.refresh} />;
  const { version, pointsOfInterest } = current.data;
  return <section className="member-ops-section">
    <h2>Mapa do recinto</h2>
    <VenueMapImage eventId={eventId} version={version}
      pins={pointsOfInterest.map(poi => ({ id: poi.poiId, label: poi.name, icon: poiIcons[poi.type], ...poi.position }))} />
    {pointsOfInterest.length > 0 && <ul className="member-ops-map-key">
      {pointsOfInterest.map(poi => <li key={poi.poiId}><Icon name={poiIcons[poi.type]} size={15} /> <strong>{poi.name}</strong> · {poiTypes[poi.type]}</li>)}
    </ul>}
    <button type="button" onClick={current.refresh}>Atualizar mapa</button>
  </section>;
}
