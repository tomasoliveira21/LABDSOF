import { useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import { Icon } from "../farol/icon";
import { eventApi } from "../operations/api";
import { formatTime } from "../operations/labels";
import { RequestBadge } from "../operations/RequestBadge";
import type { MapVersion, ParticipantRequest, Point } from "../operations/types";
import { Feedback, Loading } from "../operations/ui";
import { useApi } from "../operations/useApi";
import { VenueMapImage } from "../operations/VenueMap";
import { apiFetch } from "./client";
import { startVisiblePolling } from "./polling";

type Pending = { fingerprint: string; id: string };

export default function HelpRequests({ eventId, canSubmit, open, showList, onClose, onSent }: {
  eventId: string; canSubmit: boolean; open: boolean; showList: boolean;
  onClose: () => void; onSent: (id: string) => void;
}) {
  const path = eventApi(eventId);
  const map = useApi<MapVersion>(open && canSubmit ? `${path}/map-versions/current` : undefined);
  const [picked, setPicked] = useState<{ point: Point; version: number }>();
  const mapVersion = map.data?.version;
  const point = picked?.version === mapVersion ? picked?.point : undefined;
  const [description, setDescription] = useState("");
  const [items, setItems] = useState<ParticipantRequest[]>();
  const [fetchError, setFetchError] = useState(false);
  const [denied, setDenied] = useState(false);
  const [busy, setBusy] = useState(false);
  const [submitError, setSubmitError] = useState("");
  const [selected, setSelected] = useState<string>();
  const detail = useApi<ParticipantRequest>(selected && showList && !denied ? `${path}/help-requests/${selected}` : undefined);
  const recent = items?.find(item => item.id === detail.data?.id);
  const request = recent && detail.data && recent.updatedAt > detail.data.updatedAt ? recent : detail.data;
  const pending = useRef<Pending>(undefined);
  const submission = useRef<AbortController>(undefined);
  const revision = useRef(0);
  const dialog = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const modal = dialog.current;
    if (!modal) return;
    if (open && canSubmit && !modal.open) modal.showModal();
    if ((!open || !canSubmit) && modal.open) modal.close();
  }, [open, canSubmit]);

  useEffect(() => {
    if (!showList || denied) return;
    return startVisiblePolling(async signal => {
      const currentRevision = revision.current;
      try {
        const response = await apiFetch(`${path}/help-requests?mine=true`, { signal, cache: "no-store" });
        if (signal.aborted) return response;
        if ([401, 403, 404].includes(response.status)) {
          setItems(undefined);
          setDenied(true);
          return response;
        }
        if (!response.ok) throw response;
        const data: { items: ParticipantRequest[] } = await response.json();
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
  }, [denied, path, showList]);

  useEffect(() => () => submission.current?.abort(), []);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const text = description.trim();
    if (!canSubmit || !map.data || !point || !text || text.length > 500 || submission.current) return;

    const fields = { description: text, location: { mapVersion: map.data.version, ...point } };
    const fingerprint = JSON.stringify(fields);
    if (pending.current?.fingerprint !== fingerprint) pending.current = { fingerprint, id: crypto.randomUUID() };
    const controller = new AbortController();
    submission.current = controller;
    setBusy(true);
    setSubmitError("");
    try {
      const response = await apiFetch(`${path}/help-requests`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ ...fields, clientRequestId: pending.current.id }),
        signal: controller.signal,
      });
      if (controller.signal.aborted) return;
      if (!response.ok) {
        if (response.status === 422) {
          setPicked(undefined);
          map.refresh();
        }
        const retryAfter = response.headers.get("Retry-After");
        if (response.status === 429) {
          setSubmitError(retryAfter && /^\d+$/.test(retryAfter)
            ? `Atingiste o limite de pedidos. Tenta novamente dentro de ${retryAfter} s.`
            : "Atingiste o limite de pedidos. Aguarda antes de tentar novamente.");
        } else if (response.status === 422) {
          setSubmitError("O mapa ou o evento mudou. Confirma o local no mapa atualizado.");
        } else if ([401, 403, 404].includes(response.status)) {
          setSubmitError("O envio de pedidos para este evento não está disponível.");
        } else {
          setSubmitError("O pedido não foi confirmado. Tenta novamente.");
        }
        return;
      }
      const saved: ParticipantRequest = await response.json();
      if (controller.signal.aborted) return;
      revision.current += 1;
      pending.current = undefined;
      setItems(previous => [...(previous ?? []).filter(item => item.id !== saved.id), saved]);
      setDescription("");
      setPicked(undefined);
      setSelected(undefined);
      onSent(saved.id);
    } catch {
      if (!controller.signal.aborted) setSubmitError("O pedido não foi confirmado. Tenta novamente.");
    } finally {
      submission.current = undefined;
      if (!controller.signal.aborted) setBusy(false);
    }
  }

  const firstAid = submitError ? map.data?.pointsOfInterest.filter(poi => poi.type === "FirstAid") ?? [] : [];
  return <>
    <dialog className="help-dialog" aria-labelledby="help-dialog-title" ref={dialog} onCancel={event => {
      event.preventDefault();
      if (!busy) onClose();
    }}>
      {open && <form onSubmit={event => void submit(event)}>
        <div className="dialog-header">
          <span className="dialog-icon"><Icon name="cross" size={23} /></span>
          <div><h2 id="help-dialog-title">Pedir ajuda</h2><p>Marca o local e descreve o que aconteceu.</p></div>
          <button type="button" className="close" aria-label="Fechar pedido de ajuda" disabled={busy} onClick={onClose}><Icon name="x" /></button>
        </div>
        <label className="form-field">O que aconteceu?
          <textarea value={description} required maxLength={500} rows={2} disabled={busy}
            onChange={event => setDescription(event.currentTarget.value)} />
        </label>
        {map.loading && <Loading>A carregar a planta do recinto…</Loading>}
        <Feedback error={map.error} retry={map.refresh} />
        {mapVersion !== undefined && <>
          <VenueMapImage key={mapVersion} eventId={eventId} version={mapVersion} point={point} compact
            onPick={busy ? undefined : position => setPicked({ point: position, version: mapVersion })}
            pins={firstAid.map(poi => ({ id: poi.poiId, label: poi.name, icon: "cross", ...poi.position }))} />
          <small role="status">{point ? "Localização assinalada." : "Toca no mapa ou usa as setas e Enter para marcar o local."}</small>
        </>}
        {firstAid.length > 0 && <p>Primeiros socorros: {firstAid.map(poi => poi.name).join(", ")}</p>}
        <Feedback error={submitError} />
        <div className="dialog-actions">
          <button type="button" className="secondary-action" disabled={busy} onClick={onClose}>Cancelar</button>
          <button type="submit" className="help-cta" disabled={busy || !point || !description.trim()}>
            {busy ? "A enviar…" : "Enviar pedido"} <Icon name="arrow-right" size={17} />
          </button>
        </div>
      </form>}
    </dialog>
    {showList && <section className="follow-list" aria-label="Os meus pedidos">
      {denied ? <Feedback error="Os pedidos deste evento não estão disponíveis." retry={() => setDenied(false)} /> : <>
        {fetchError && <p role="status">Não foi possível atualizar os pedidos. Nova tentativa em breve.</p>}
        {!items && !fetchError && <Loading>A carregar os teus pedidos…</Loading>}
        {items?.length === 0 && <div className="empty"><Icon name="list" /><h2>Ainda não enviaste pedidos</h2>
          <p>Quando pedires ajuda, podes acompanhar o estado aqui.</p></div>}
        {[...(items ?? [])].reverse().map(item => <article key={item.id} className="follow-card">
          <div className="follow-title"><span className="reference">{item.id.slice(0, 8).toUpperCase()}</span>
            <RequestBadge status={item.status} /></div>
          <p className="request-description">{item.description}</p>
          <small>Última alteração <time dateTime={item.updatedAt}>{formatTime.format(new Date(item.updatedAt))}</time></small>
          <button type="button" className="text-action" aria-pressed={selected === item.id} onClick={() => setSelected(item.id)}>
            Ver detalhe <Icon name="chevronRight" size={16} />
          </button>
        </article>)}
        {selected && <section className="follow-card live-own-detail" aria-label="Detalhe do meu pedido">
          <div className="follow-title"><h2>Detalhe do meu pedido</h2>
            <button type="button" className="close" aria-label="Fechar detalhe" onClick={() => setSelected(undefined)}><Icon name="x" /></button>
          </div>
          {detail.loading && <Loading />}
          <Feedback error={detail.error} retry={detail.refresh} />
          {request && <>
            <RequestBadge status={request.status} />
            <p className="request-description">{request.description}</p>
            <small>Última alteração <time dateTime={request.updatedAt}>{formatTime.format(new Date(request.updatedAt))}</time></small>
            <p className="reference">Referência {request.id}</p>
          </>}
        </section>}
      </>}
    </section>}
  </>;
}
