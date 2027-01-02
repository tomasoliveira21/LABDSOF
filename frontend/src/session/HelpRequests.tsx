import { useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import { Icon } from "../farol/icon";
import { eventApi } from "../operations/api";
import { formatTime } from "../operations/labels";
import { RequestBadge } from "../operations/RequestBadge";
import type { PhonePoint } from "../operations/phoneLocation";
import type { ParticipantRequest, Point } from "../operations/types";
import { Feedback, Loading } from "../operations/ui";
import { useApi } from "../operations/useApi";
import type { VenueState } from "./useVenue";
import { dataTime } from "../transport/busView";
import { apiFetch } from "./client";
import HelpLocation from "./HelpLocation";
import { firstAidPins, isUnconfirmedPlace, sendHelpRequest } from "./helpSubmission";
import type { Pending } from "./helpSubmission";
import { startVisiblePolling } from "./polling";

export default function HelpRequests({ map, eventId, canSubmit, open, showList, onClose, onSent }: {
  map: VenueState; eventId: string; canSubmit: boolean; open: boolean; showList: boolean;
  onClose: () => void; onSent: (id: string) => void;
}) {
  const path = eventApi(eventId);
  const [picked, setPicked] = useState<{ point: Point | PhonePoint; version: number }>();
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
  const [pending, setPending] = useState<Pending>();
  const fields = mapVersion !== undefined && point
    ? { description: description.trim(), location: { mapVersion, ...point } } : undefined;
  const submission = useRef<AbortController>(undefined);
  const revision = useRef(0);
  const dialog = useRef<HTMLDialogElement>(null);
  const failure = useRef<HTMLDivElement>(null);
  const opener = useRef<HTMLButtonElement>(undefined);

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

  // The submit button is disabled while it sends, so a failure left the keyboard outside the form.
  useEffect(() => {
    if (!busy && submitError && !dialog.current?.contains(document.activeElement)) failure.current?.focus();
  }, [busy, submitError]);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (navigator.onLine && !map.verified) return;
    if (!canSubmit || !map.data?.image || !fields?.description || fields.description.length > 500 || submission.current) return;

    const controller = new AbortController();
    submission.current = controller;
    setBusy(true);
    try {
      const result = await sendHelpRequest({
        fields, previous: pending, online: navigator.onLine !== false, signal: controller.signal,
        post: init => apiFetch(`${path}/help-requests`, init),
      });
      if (controller.signal.aborted) return;
      if ("error" in result) {
        setPending(result.pending);
        setSubmitError(result.error);
        if (result.refreshMap) {
          setPicked(undefined);
          map.refresh?.();
        }
        return;
      }
      const { saved } = result;
      setSubmitError("");
      revision.current += 1;
      setPending(undefined);
      setItems(previous => [...(previous ?? []).filter(item => item.id !== saved.id), saved]);
      setDescription("");
      setPicked(undefined);
      setSelected(undefined);
      onSent(saved.id);
    } finally {
      submission.current = undefined;
      if (!controller.signal.aborted) setBusy(false);
    }
  }

  const showAid = Boolean(submitError || (map.data && !map.data.image) || (map.error && !map.verified));
  const firstAid = showAid ? firstAidPins(map.data) : [];
  return <>
    <dialog className="help-dialog" aria-labelledby="help-dialog-title" ref={dialog} onCancel={event => {
      event.preventDefault();
      if (!busy) onClose();
    }}>
      {open && <form onSubmit={event => void submit(event)}>
        <div className="dialog-header">
          <span className="dialog-icon"><Icon name="cross" size={23} /></span>
          <div><h2 id="help-dialog-title">Pedir ajuda</h2><p>Diz onde estás e o que aconteceu.</p></div>
          <button type="button" className="close" aria-label="Fechar pedido de ajuda" disabled={busy} onClick={onClose}><Icon name="x" /></button>
        </div>
        <label className="form-field">O que aconteceu?
          <textarea value={description} required maxLength={500} rows={2} disabled={busy}
            onChange={event => setDescription(event.currentTarget.value)} />
        </label>
        {map.data && <small>{dataTime(map.data.checked, new Date())}</small>}
        {!map.data && !map.loading && !map.error && <p role="status">Sem mapa guardado. Procura a equipa ou um posto de primeiros socorros.</p>}
        {map.loading && <Loading>A carregar a planta do recinto…</Loading>}
        <Feedback error={map.error} retry={map.refresh} />
        {map.data?.image && <HelpLocation key={JSON.stringify([map.data.version, map.data.referencePoints])} eventId={eventId}
          map={map.data} requestFull={map.requestFull} point={point} busy={busy} pins={firstAid}
          unconfirmed={isUnconfirmedPlace(pending, fields?.location)}
          onChange={(place, version) => setPicked(place && { point: place, version })} />}
        <div ref={failure} tabIndex={-1}><Feedback error={busy ? undefined : submitError} /></div>
        {showAid && map.data && <p className="help-first-aid">{firstAid.length
          ? `Postos de primeiros socorros no mapa: ${firstAid.map(pin => pin.label).join(", ")}.`
          : "Não há postos de primeiros socorros assinalados neste mapa."}</p>}
        <div className="dialog-actions">
          <button type="button" className="secondary-action" disabled={busy} onClick={onClose}>Cancelar</button>
          <button type="submit" className="help-cta" disabled={busy || !point || !map.data?.image || (navigator.onLine && !map.verified) || !description.trim()}>
            {busy ? "A enviar…" : submitError ? "Reenviar" : "Enviar pedido"} <Icon name="arrow-right" size={17} />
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
          <button type="button" className="text-action" aria-pressed={selected === item.id} onClick={event => {opener.current = event.currentTarget; setSelected(item.id);}}>
            Ver detalhe <Icon name="chevronRight" size={16} />
          </button>
        </article>)}
        {selected && <section className="follow-card live-own-detail" aria-label="Detalhe do meu pedido">
          <div className="follow-title"><h2>Detalhe do meu pedido</h2>
            <button type="button" className="close" aria-label="Fechar detalhe" onClick={() => {setSelected(undefined); opener.current?.focus();}}><Icon name="x" /></button>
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
