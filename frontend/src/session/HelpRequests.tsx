import { useEffect, useRef, useState } from "react";
import type { FormEvent, MouseEvent } from "react";
import { apiFetch } from "./client";
import { startVisiblePolling } from "./polling";

import { Icon } from "../farol/icon";
import { formatTime, requestStatuses as statuses } from "../operations/labels";
import type { MapVersion, ParticipantRequest as SavedRequest, Point, PointOfInterest } from "../operations/types";
import { Feedback, Loading } from "../operations/ui";
import { useApi } from "../operations/useApi";

type VenueMap = { version: number; url: string; firstAid: PointOfInterest[] };
type Pending = { fingerprint: string; id: string };
type MapState = { state: "loading" | "unavailable" | "error" } | { state: "ready"; map: VenueMap };

function coordinate(value: number) {
  return Math.round(Math.max(0, Math.min(1, value)) * 10_000) / 10_000;
}

export default function HelpRequests({ eventId, canSubmit }: { eventId: string; canSubmit: boolean }) {
  const path = `/api/v1/events/${eventId}` as const;
  const [map, setMap] = useState<MapState>({ state: "loading" });
  const [mapRetry, setMapRetry] = useState(0);
  const [point, setPoint] = useState<Point>();
  const [description, setDescription] = useState("");
  const [items, setItems] = useState<SavedRequest[]>();
  const [fetchError, setFetchError] = useState(false);
  const [denied, setDenied] = useState(false);
  const [busy, setBusy] = useState(false);
  const [submitError, setSubmitError] = useState("");
  const [confirmed, setConfirmed] = useState("");
  const [selected, setSelected] = useState<string>();
  const detail = useApi<SavedRequest>(selected && !denied ? `${path}/help-requests/${selected}` : undefined);
  const recent = items?.find(item => item.id === detail.data?.id);
  const request = recent && detail.data && recent.updatedAt > detail.data.updatedAt ? recent : detail.data;
  const pending = useRef<Pending>(undefined);
  const submission = useRef<AbortController>(undefined);
  const revision = useRef(0);

  useEffect(() => {
    if (!canSubmit || denied) return;
    const controller = new AbortController();
    const { signal } = controller;
    let url: string | undefined;
    async function readMap() {
      try {
        const response = await apiFetch(`${path}/map-versions/current`, { signal });
        if (response.status === 404) {
          if (!signal.aborted) setMap({ state: "unavailable" });
          return;
        }
        if (!response.ok) throw new Error("Map request failed");
        const { version, pointsOfInterest }: MapVersion = await response.json();
        const image = await apiFetch(`${path}/map-versions/${version}/image`, {
          signal, headers: { Accept: "image/png, application/problem+json" },
        });
        if (!image.ok) throw new Error("Map image request failed");
        const png = await image.blob();
        if (signal.aborted) return;
        url = URL.createObjectURL(png);
        setMap({ state: "ready", map: { version, url, firstAid: pointsOfInterest.filter(poi => poi.type === "FirstAid") } });
      } catch {
        if (!signal.aborted) setMap({ state: "error" });
      }
    }
    void readMap();
    return () => {
      controller.abort();
      if (url) URL.revokeObjectURL(url);
    };
  }, [canSubmit, denied, mapRetry, path]);

  useEffect(() => {
    if (denied) return;
    return startVisiblePolling(async signal => {
      const currentRevision = revision.current;
      try {
        const response = await apiFetch(`${path}/help-requests?mine=true`, { signal, cache: "no-store" });
        if (signal.aborted) return response;
        if ([401, 403, 404].includes(response.status)) {
          submission.current?.abort();
          setItems(undefined);
          setConfirmed("");
          setDenied(true);
          return response;
        }
        if (!response.ok) throw response;
        const data: { items: SavedRequest[] } = await response.json();
        if (!signal.aborted && currentRevision === revision.current) {
          setItems(data.items);
          setFetchError(false);
        }
        return response;
      } catch (error) {
        if (!signal.aborted) setFetchError(true);
        return error instanceof Response ? error : undefined;
      }
    }, 3_000);
  }, [denied, path]);

  useEffect(() => () => submission.current?.abort(), []);

  function reloadMap() {
    setMap({ state: "loading" });
    setPoint(undefined);
    setMapRetry(attempt => attempt + 1);
  }

  function placePin(event: MouseEvent<HTMLButtonElement>) {
    if (event.detail === 0) {
      setPoint({ x: 0.5, y: 0.5 });
      return;
    }
    const bounds = event.currentTarget.getBoundingClientRect();
    setPoint({
      x: coordinate((event.clientX - bounds.left) / bounds.width),
      y: coordinate((event.clientY - bounds.top) / bounds.height),
    });
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const text = description.trim();
    if (denied || !canSubmit || map.state !== "ready" || !point || !text || text.length > 500 || submission.current) return;

    const fields = { description: text, location: { mapVersion: map.map.version, ...point } };
    const fingerprint = JSON.stringify(fields);
    if (pending.current?.fingerprint !== fingerprint) pending.current = { fingerprint, id: crypto.randomUUID() };
    const controller = new AbortController();
    submission.current = controller;
    setBusy(true);
    setConfirmed("");
    setSubmitError("");
    try {
      const response = await apiFetch(`${path}/help-requests`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ ...fields, clientRequestId: pending.current.id }),
        signal: controller.signal,
      });
      if (controller.signal.aborted) return;
      if (response.status === 403 || response.status === 404) {
        setItems(undefined);
        setDenied(true);
        return;
      }
      if (!response.ok) {
        if (response.status === 422) reloadMap();
        const retryAfter = response.headers.get("Retry-After");
        const retryDelay = retryAfter && /^\d+$/.test(retryAfter) ? Number(retryAfter) : undefined;
        setSubmitError(response.status === 429
          ? retryDelay === undefined ? "Atingiste o limite de pedidos. Aguarda antes de tentar novamente."
            : `Atingiste o limite de pedidos. Tenta novamente dentro de ${retryDelay} s.`
          : response.status === 422
            ? "O mapa ou o evento mudou. Confirma o local no mapa atualizado."
            : "O pedido não foi confirmado. Tenta novamente.");
        return;
      }
      const saved: SavedRequest = await response.json();
      if (controller.signal.aborted) return;
      revision.current += 1;
      pending.current = undefined;
      setConfirmed(saved.id);
      setItems(previous => [...(previous ?? []).filter(item => item.id !== saved.id), saved]);
      setDescription("");
      setPoint(undefined);
    } catch {
      if (!controller.signal.aborted) setSubmitError("O pedido não foi confirmado. Tenta novamente.");
    } finally {
      submission.current = undefined;
      if (!controller.signal.aborted) setBusy(false);
    }
  }

  return <section className="help-requests" aria-labelledby="help-title">
    <h2 id="help-title">Pedidos de ajuda</h2>
    {denied ? <p role="alert">Os pedidos deste evento não estão disponíveis.</p> : <>
      {canSubmit && <form onSubmit={event => void submit(event)}>
        <h3>Pedir ajuda</h3>
        <fieldset disabled={busy}>
          <label htmlFor="help-description">O que aconteceu?</label>
          <textarea id="help-description" value={description} required maxLength={500}
            onChange={event => setDescription(event.currentTarget.value)} />
          {map.state === "loading" && <p role="status">A carregar o mapa…</p>}
          {(map.state === "unavailable" || map.state === "error") && <>
            <p>{map.state === "unavailable" ? "Ainda não há um mapa disponível." : "Não foi possível carregar o mapa."}</p>
            <button type="button" onClick={reloadMap}>Atualizar mapa</button>
          </>}
          {map.state === "ready" && <>
            <p id="help-map-instructions">Marca o local no mapa ou ajusta a posição nos controlos.</p>
            <button type="button" className="help-map" aria-label="Marcar local no mapa do recinto"
              aria-describedby="help-map-instructions" onClick={placePin}>
              <img src={map.map.url} alt="Mapa do recinto" />
              {point && <span className="help-pin" aria-hidden="true"
                style={{ left: `${point.x * 100}%`, top: `${point.y * 100}%` }} />}
              {submitError && map.map.firstAid.map(poi => <span className="help-pin help-first-aid" key={poi.poiId}
                title={poi.name} style={{ left: `${poi.position.x * 100}%`, top: `${poi.position.y * 100}%` }}>
                <Icon name="cross" size={14} />
              </span>)}
            </button>
            <div className="help-coordinates">
              <label>Posição horizontal
                <input type="range" min="0" max="1" step="0.01" value={point?.x ?? 0.5}
                  onChange={event => setPoint({ x: Number(event.currentTarget.value), y: point?.y ?? 0.5 })} />
              </label>
              <label>Posição vertical
                <input type="range" min="0" max="1" step="0.01" value={point?.y ?? 0.5}
                  onChange={event => setPoint({ x: point?.x ?? 0.5, y: Number(event.currentTarget.value) })} />
              </label>
            </div>
          </>}
          <button type="submit" className="member-primary"
            disabled={!point || map.state !== "ready" || !description.trim()}>{busy ? "A enviar…" : "Enviar pedido"}</button>
        </fieldset>
        {submitError && <p role="alert">{submitError}</p>}
        {submitError && map.state === "ready" && map.map.firstAid.length > 0 && <p>Primeiros socorros: {
          map.map.firstAid.map(poi => poi.name).join(", ")
        }</p>}
        {confirmed && <p role="status">Pedido enviado. Referência <code>{confirmed}</code>.</p>}
      </form>}
      <h3>Os meus pedidos</h3>
      {fetchError && <p role="status">Não foi possível atualizar os pedidos. Nova tentativa em breve.</p>}
      {!items && !fetchError && <p role="status">A carregar os teus pedidos…</p>}
      {items?.length === 0 && <p>Ainda não enviaste pedidos neste evento.</p>}
      {!!items?.length && <ul>
        {[...items].reverse().map(item => <li key={item.id}>
          <strong>{statuses[item.status]}</strong>
          <p>{item.description}</p>
          <small>Última alteração <time dateTime={item.updatedAt}>{formatTime.format(new Date(item.updatedAt))}</time></small>
          <div><button type="button" aria-pressed={selected === item.id} onClick={() => setSelected(item.id)}>
            Ver detalhe
          </button></div>
        </li>)}
      </ul>}
      {selected && <section className="member-ops-detail" aria-label="Detalhe do meu pedido">
        <h3>Detalhe do meu pedido</h3>
        {detail.loading && <Loading />}
        <Feedback error={detail.error} retry={detail.refresh} />
        {request && <>
          <p>{request.description}</p>
          <p><strong>{statuses[request.status]}</strong> · Última alteração {
            <time dateTime={request.updatedAt}>{formatTime.format(new Date(request.updatedAt))}</time>}</p>
          <small>Referência <code>{request.id}</code></small>
        </>}
        <div><button type="button" onClick={() => setSelected(undefined)}>Voltar à lista</button></div>
      </section>}
    </>}
  </section>;
}
