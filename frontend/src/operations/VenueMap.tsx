import { useEffect, useRef, useState } from "react";
import type { KeyboardEvent, MouseEvent } from "react";
import { Icon } from "../farol/icon";
import { apiFetch } from "../session/client";
import { assertOk, errorMessage, eventApi } from "./api";
import { poiTypes } from "./labels";
import { accuracyMatrix } from "./phoneLocation";
import type { MapVersion, Point, ReferencePoint } from "./types";
import { Feedback, Loading } from "./ui";
import { useApi } from "./useApi";
import type { VenueState } from "../session/useVenue";
import { dataTime } from "../transport/busView";

const poiIcons = { Entrance: "enter", Stage: "music", Wc: "wc", FirstAid: "cross",
  Information: "info", TransportStop: "bus", Other: "pin" };
const filters = {
  Tudo: [], Entradas: ["Entrance"], Palcos: ["Stage"], WC: ["Wc"],
  Apoio: ["FirstAid", "Information"], Paragens: ["TransportStop"],
} as const;
type Filter = keyof typeof filters;
/** The accuracy of a phone's position, drawn as a circle on the map's scale (US-23 AC-2). */
type Located = Point & { accuracyMetres?: number | null; letter?: string };
type Pin = Located & { id: string; label: string; icon?: string; highlighted?: boolean };
type ImageResult = { key: string; url?: string; error?: string };

const center = { x: 0.5, y: 0.5 };
const coordinate = (value: number) => Math.round(Math.min(1, Math.max(0, value)) * 10_000) / 10_000;

export function VenueMapImage({ eventId, version, pins = [], onSelect, onPick, point, references: given, compact = false, source, preview }: {
  eventId: string; version: number; pins?: Pin[]; onSelect?: (id: string) => void; onPick?: (position: Point) => void;
  point?: Located; compact?: boolean; source?: string; preview?: boolean;
  /** Those of this version, when the caller has them; otherwise they are read when a circle needs them. */
  references?: ReferencePoint[];
}) {
  const path = `${eventApi(eventId)}/map-versions/${version}/image` as const;
  const [image, setImage] = useState<ImageResult>();
  const [attempt, setAttempt] = useState(0);
  const [zoom, setZoom] = useState(1);
  const scroll = useRef<HTMLDivElement>(null);
  const circles = [...pins, ...(point ? [point] : [])].filter(item => item.accuracyMetres);
  // Events does not serve an older version's reference points yet (501), so an older map has no circles.
  const current = useApi<MapVersion>(circles.length && !given ? `${eventApi(eventId)}/map-versions/current` : undefined);
  const references = given ?? (current.data?.version === version ? current.data.referencePoints : []);

  // Keep the preview visible even if the full-resolution request fails.
  const needFull = !source || (preview && zoom > 1);
  useEffect(() => {
    if (!needFull) {
      setImage(undefined);
      return;
    }
    const controller = new AbortController();
    const { signal } = controller;
    let url: string | undefined;
    async function read() {
      try {
        const response = await assertOk(await apiFetch(path, {
          signal, headers: { Accept: "image/png, application/problem+json" },
        }));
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
  }, [path, attempt, needFull]);

  function pick(event: MouseEvent<HTMLButtonElement>) {
    if (event.detail === 0) {
      const { x, y } = point ?? center;
      onPick?.({ x, y });
      return;
    }
    const bounds = event.currentTarget.getBoundingClientRect();
    onPick?.({ x: coordinate((event.clientX - bounds.left) / bounds.width),
      y: coordinate((event.clientY - bounds.top) / bounds.height) });
  }

  function pickWithArrows(event: KeyboardEvent<HTMLButtonElement>) {
    const delta: Record<string, Point> = {
      ArrowLeft: {x: -.025, y: 0}, ArrowRight: {x: .025, y: 0}, ArrowUp: {x: 0, y: -.025}, ArrowDown: {x: 0, y: .025},
    };
    const movement = delta[event.key];
    if (!movement) return;
    event.preventDefault();
    const from = point ?? center;
    onPick?.({ x: coordinate(from.x + movement.x), y: coordinate(from.y + movement.y) });
  }

  const full = needFull && image?.key === path ? image : undefined;
  const shown: ImageResult | undefined = source ? { key: path, url: full?.url ?? source } : full;
  if (!shown) return <Loading>A carregar a imagem do mapa…</Loading>;
  if (shown.error) return <Feedback error={shown.error} retry={() => setAttempt(value => value + 1)} />;

  return <figure className={`venue live-venue${compact ? " venue-compact" : ""}`}>
    <div className="plot">
      <div className="live-map-scroll" ref={scroll} tabIndex={zoom > 1 ? 0 : undefined}
        aria-label={zoom > 1 ? "Área do mapa ampliado" : undefined}>
        <div className="live-map-image" style={{ width: `${zoom * 100}%` }}>
          <img src={shown.url} alt="Mapa do recinto" draggable={false} />
          <svg className="live-map-accuracy" viewBox="0 0 1 1" preserveAspectRatio="none" aria-hidden="true">
            {circles.map((item, index) => {
              const matrix = accuracyMatrix(references, item.accuracyMetres ?? 0);
              return matrix && <circle key={index} r="1" vectorEffect="non-scaling-stroke"
                transform={`matrix(${matrix.join(" ")} ${item.x} ${item.y})`} />;
            })}
          </svg>
          {onPick && <button className="live-map-pick" type="button" aria-label="Marcar local no mapa do recinto"
            onClick={pick} onKeyDown={pickWithArrows} />}
          {pins.map(pin => onSelect && !onPick
            ? <button type="button" className={`live-map-pin${pin.highlighted ? " live-map-pin-active" : ""}`}
                key={pin.id} aria-label={pin.label} aria-pressed={Boolean(pin.highlighted)} title={pin.label}
                style={{ left: `${pin.x * 100}%`, top: `${pin.y * 100}%` }} onClick={() => onSelect(pin.id)}>
                <Icon name={pin.icon ?? "pin"} size={17} />
              </button>
            : <span className="live-map-pin" key={pin.id} title={pin.label}
                style={{ left: `${pin.x * 100}%`, top: `${pin.y * 100}%` }} aria-hidden="true">
                {pin.letter ?? <Icon name={pin.icon ?? "pin"} size={17} />}
              </span>)}
          {point && <span className="live-map-pin live-map-pin-active" aria-hidden="true"
            style={{ left: `${point.x * 100}%`, top: `${point.y * 100}%` }}>{point.letter ?? <Icon name="pin" size={17} />}</span>}
        </div>
      </div>
      <div className="zoom-tools" role="group" aria-label="Controlos do mapa">
        <button type="button" aria-label="Ampliar mapa" disabled={zoom >= 3}
          onClick={() => setZoom(value => Math.min(3, value + .25))}><Icon name="plus" size={17} /></button>
        <button type="button" aria-label="Reduzir mapa" disabled={zoom <= 1}
          onClick={() => setZoom(value => Math.max(1, value - .25))}><Icon name="minus" size={17} /></button>
        <button type="button" aria-label="Repor mapa" onClick={() => {
          setZoom(1);
          scroll.current?.scrollTo(0, 0);
        }}><Icon name="reset" size={17} /></button>
      </div>
    </div>
    {!compact && <figcaption className="map-caption"><span><Icon name="map" size={14} /> Planta do recinto</span><span>Versão {version}</span></figcaption>}
  </figure>;
}

export default function VenueMap({ eventId, current, onVenue }: {
  eventId: string; current: VenueState; onVenue?: () => void;
}) {
  const [filter, setFilter] = useState<Filter>("Tudo");
  const [selected, setSelected] = useState<string>();
  const [detailsOpen, setDetailsOpen] = useState(false);
  const types: readonly string[] = filters[filter];
  const pois = current.data?.pointsOfInterest.filter(poi => filter === "Tudo" || types.includes(poi.type)) ?? [];
  const place = pois.find(poi => poi.poiId === selected);

  function choose(id: string) {
    setSelected(id);
    setDetailsOpen(true);
  }

  return <div className="participant-grid">
    <section className="map-panel" aria-label="Mapa e filtros">
      <div className="section-bar"><span><Icon name="map" size={18} /> Planta do recinto</span>
        {current.refresh && <button className="live-quiet" type="button" onClick={current.refresh}>Atualizar mapa</button>}
      </div>
      {current.loading && <Loading>A carregar o mapa do recinto…</Loading>}
      <Feedback error={current.error} retry={current.refresh} />
      {current.data && <>
        <p className="data-time">{dataTime(current.data.checked, new Date())}</p>
        <div className="map-filters" role="group" aria-label="Filtrar pontos do mapa">
          {Object.keys(filters).map(item => <button key={item} type="button" aria-pressed={filter === item}
            onClick={() => {setSelected(undefined); setFilter(item as Filter);}}>{item}</button>)}
        </div>
        {current.data.image && <VenueMapImage key={current.data.version} eventId={eventId} version={current.data.version} source={current.data.image} preview={current.verified && current.data.preview}
          pins={pois.map(poi => ({ id: poi.poiId, label: poi.name, icon: poiIcons[poi.type],
            highlighted: selected === poi.poiId, ...poi.position }))} onSelect={choose} />}
      </>}
    </section>
    <div className="context-stack">
      <section className="nearby">
        <div className="section-bar"><span><Icon name="pin" size={19} /> {place ? "Ponto selecionado" : "Pontos de referência"}</span></div>
        {place ? <div className="poi-details">
          <div className="poi-heading"><span><Icon name={poiIcons[place.type]} size={22} /></span><h2>{place.name}</h2></div>
          <p>{poiTypes[place.type]}</p>
          <button type="button" className="text-action" onClick={() => {setSelected(undefined); setDetailsOpen(false);}}>
            Ver pontos <Icon name="chevronRight" size={16} />
          </button>
        </div> : <div className="point-list">
          {pois.map(poi => <button key={poi.poiId} type="button" onClick={() => choose(poi.poiId)}>
            <Icon name={poiIcons[poi.type]} size={18} /><span>{poi.name}</span><Icon name="chevronRight" size={16} />
          </button>)}
          {current.data && pois.length === 0 && <p className="live-map-empty">Sem pontos de referência para este filtro.</p>}
        </div>}
      </section>
      {onVenue && <button type="button" className="scene-link" onClick={onVenue}>
        <img src="/assets/recinto.svg" alt="" />
        <span><Icon name="cube" size={19} /> Explorar em 3D</span><Icon name="arrow-right" size={18} />
      </button>}
    </div>
    {place && detailsOpen && <div className="mobile-detail">
      <button className="sheet-shade" type="button" aria-label="Fechar ponto de referência" onClick={() => setDetailsOpen(false)} />
      <section className="sheet" aria-label="Ponto de referência">
        <div className="sheet-grip" />
        <div className="sheet-head"><div className="poi-heading"><span><Icon name={poiIcons[place.type]} /></span><h2>{place.name}</h2></div>
          <button type="button" aria-label="Fechar detalhes" className="close" onClick={() => setDetailsOpen(false)}><Icon name="x" /></button>
        </div>
        <p>{poiTypes[place.type]}</p>
      </section>
    </div>}
  </div>;
}
