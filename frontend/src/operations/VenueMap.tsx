import { useEffect, useRef, useState } from "react";
import type { KeyboardEvent, MouseEvent } from "react";
import { Icon } from "../farol/icon";
import { apiFetch } from "../session/client";
import { Sheet, useCompact } from "./DetailPanel";
import { assertOk, errorMessage, eventApi } from "./api";
import { entranceNotice } from "./entranceView";
import { poiTypes } from "./labels";
import { emptyFilterMessage, filterPoints, mapFilters } from "./mapFilter";
import type { MapFilter } from "./mapFilter";
import { accuracyMatrix } from "./phoneLocation";
import type { MapVersion, Point, ReferencePoint } from "./types";
import { Feedback, Loading } from "./ui";
import { useApi } from "./useApi";
import type { VenueState } from "../session/useVenue";
import { dataTime } from "../transport/busView";

const poiIcons = { Entrance: "enter", Stage: "music", Wc: "wc", FirstAid: "cross",
  Information: "info", TransportStop: "bus", Other: "pin" };
/** The accuracy of a phone's position, drawn as a circle on the map's scale (US-23 AC-2). */
type Located = Point & { accuracyMetres?: number | null; letter?: string };
type Pin = Located & { id: string; label: string; icon?: string; highlighted?: boolean; tag?: { text: string; className: string } };
type ImageResult = { key: string; url?: string; error?: string };

/** Entrances are mostly at the edge of the map: there the tag turns inwards, so that it is not cut. */
const tagSide = ({ x, y }: Point) => (x < .25 ? " tag-right" : x > .75 ? " tag-left" : "") + (y > .8 ? " tag-above" : "");
const center = { x: 0.5, y: 0.5 };
const coordinate = (value: number) => Math.round(Math.min(1, Math.max(0, value)) * 10_000) / 10_000;

export function VenueMapImage({ eventId, version, pins = [], onSelect, onPick, point, references: given, compact = false, source, requestFull }: {
  eventId: string; version: number; pins?: Pin[]; onSelect?: (id: string) => void; onPick?: (position: Point) => void;
  point?: Located; compact?: boolean; source?: string; requestFull?: (version: number) => void;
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

  // Participant images belong to useVenue. Staff views fetch their version directly.
  useEffect(() => {
    if (source) return;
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
  }, [path, attempt, source]);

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

  const shown: ImageResult | undefined = source ? { key: path, url: source } : image?.key === path ? image : undefined;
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
                {pin.tag && <span className={`live-map-tag${tagSide(pin)} ${pin.tag.className}`}>{pin.tag.text}</span>}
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
        {/* aria-disabled and not disabled: a button that turns disabled under the keyboard loses the focus */}
        <button type="button" aria-label="Ampliar mapa" aria-disabled={zoom >= 3}
          onClick={() => {
            if (zoom >= 3) return;
            requestFull?.(version);
            setZoom(value => Math.min(3, value + .25));
          }}><Icon name="plus" size={17} /></button>
        <button type="button" aria-label="Reduzir mapa" aria-disabled={zoom <= 1}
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
  const [filter, setFilter] = useState<MapFilter>("All");
  const [selected, setSelected] = useState<string>();
  const [detailsOpen, setDetailsOpen] = useState(false);
  const [returnTo, setReturnTo] = useState<string>();
  const heading = useRef<HTMLHeadingElement>(null);
  const phone = useCompact();
  const pois = filterPoints(current.data?.pointsOfInterest ?? [], filter);
  const empty = current.data && pois.length === 0;
  const place = pois.find(poi => poi.poiId === selected);
  // Each minute, so that a status turns old on a page left open (US-60 D2)
  const [now, setNow] = useState(() => new Date());
  useEffect(() => {
    setNow(new Date());
    const timer = window.setInterval(() => setNow(new Date()), 60_000);
    return () => window.clearInterval(timer);
  }, [current.data]);
  const notice = place && entranceNotice(place, now);

  // The point chosen in the list takes the place of the list: without this the keyboard starts again at the top.
  useEffect(() => {
    if (selected && document.activeElement === document.body) heading.current?.focus();
  }, [selected]);

  /** Opened from the list, the sheet has nothing to give the focus back to: the list is gone by then. */
  function closeSheet() {
    setDetailsOpen(false);
    if (document.activeElement === document.body) heading.current?.focus();
  }

  function choose(id: string) {
    setReturnTo(undefined);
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
          {(Object.keys(mapFilters) as MapFilter[]).map(item => <button key={item} type="button" aria-pressed={filter === item}
            onClick={() => {setSelected(undefined); setReturnTo(undefined); setFilter(item);}}>{mapFilters[item]}</button>)}
        </div>
        <p className="live-map-empty" role="status">{empty && emptyFilterMessage(filter)}</p>
        {current.data.image && <VenueMapImage key={current.data.version} eventId={eventId} version={current.data.version} source={current.data.image} requestFull={current.requestFull}
          pins={pois.map(poi => {
            const status = entranceNotice(poi, now);
            return { id: poi.poiId, label: status ? `${poi.name} · ${status.line}` : poi.name, icon: poiIcons[poi.type],
              tag: status && { text: status.tag, className: `entrance-${status.state}${status.old ? " entrance-old" : ""}` },
              highlighted: selected === poi.poiId, ...poi.position };
          })} onSelect={choose} />}
      </>}
    </section>
    <div className="context-stack">
      {!empty && <section className="nearby">
        <div className="section-bar"><span><Icon name="pin" size={19} /> {place ? "Ponto selecionado" : "Pontos de referência"}</span></div>
        {place ? <div className="poi-details">
          <div className="poi-heading"><span><Icon name={poiIcons[place.type]} size={22} /></span><h2 ref={heading} tabIndex={-1}>{place.name}</h2></div>
          <p>{poiTypes[place.type]}</p>
          {notice && <p>{notice.line}</p>}
          <button type="button" className="text-action" onClick={() => {setReturnTo(selected); setSelected(undefined); setDetailsOpen(false);}}>
            Ver pontos <Icon name="chevronRight" size={16} />
          </button>
        </div> : <div className="point-list">
          {pois.map(poi => <button key={poi.poiId} type="button" autoFocus={poi.poiId === returnTo} onClick={() => choose(poi.poiId)}>
            <Icon name={poiIcons[poi.type]} size={18} /><span>{poi.name}
              {poi.entranceStatus && <small>{entranceNotice(poi, now)?.line}</small>}</span><Icon name="chevronRight" size={16} />
          </button>)}
        </div>}
      </section>}
      {onVenue && <button type="button" className="scene-link" onClick={onVenue}>
        <img src="/assets/recinto.svg" alt="" />
        <span><Icon name="cube" size={19} /> Explorar em 3D</span><Icon name="arrow-right" size={18} />
      </button>}
    </div>
    {phone && place && detailsOpen && <Sheet label="Ponto de referência" closeOutside onClose={closeSheet}>
      <div className="sheet-head"><div className="poi-heading"><span><Icon name={poiIcons[place.type]} /></span><h2>{place.name}</h2></div></div>
      <p>{poiTypes[place.type]}</p>
      {notice && <p>{notice.line}</p>}
    </Sheet>}
  </div>;
}
