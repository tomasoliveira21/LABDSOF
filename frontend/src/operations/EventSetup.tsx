import { useEffect, useState } from "react";
import type { FormEvent } from "react";
import { awaitProjection, eventApi, jsonApi, writeApi } from "./api";
import ReferencePoints from "./ReferencePoints";
import type { EventInfo, MapVersion } from "./types";
import { venueUrl } from "../session/checkIn";
import { Feedback } from "./ui";
import { useAction } from "./useApi";

function useQrImage(url: string, width: number) {
  const [image, setImage] = useState<string>();
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    let cancelled = false;
    void import("qrcode").then(qr => qr.toDataURL(url, { width, margin: 4 })).then(data => {
      if (!cancelled) setImage(data);
    }).catch(() => {
      if (!cancelled) setFailed(true);
    });
    return () => { cancelled = true; };
  }, [url, width]);
  return { image, failed };
}

function VenueQr({ eventId, code }: { eventId: string; code: string }) {
  const { image, failed } = useQrImage(venueUrl(window.location.origin, eventId, code), 768);
  if (failed) return <p role="alert">Não foi possível gerar o QR de presença.</p>;
  if (!image) return <p role="status">A preparar o código…</p>;
  return <>
    <img src={image} alt="Código QR de presença no recinto" width={224} height={224} />
    <a href={image} download={`presenca-${eventId}.png`}>Guardar QR de presença</a>
  </>;
}

function VenueCode({ eventId }: { eventId: string }) {
  const [code, setCode] = useState<string>();
  const action = useAction();
  async function show() {
    const result = await jsonApi<{ venueCode: string }>(`${eventApi(eventId)}/check-ins/venue-code`, { cache: "no-store" });
    setCode(result.venueCode);
  }
  return <section className="member-ops-invite">
    <h3>Presença no recinto</h3>
    <p>Mostra este QR apenas à entrada. Quem já aderiu ao evento pode registar a presença durante as datas do evento.</p>
    <button type="button" aria-expanded={Boolean(code)} disabled={action.busy}
      onClick={() => code ? setCode(undefined) : void action.run(show)}>
      {code ? "Ocultar QR de presença" : "Mostrar QR de presença"}
    </button>
    <Feedback error={action.error} />
    {code && <VenueQr eventId={eventId} code={code} />}
  </section>;
}

function EventInvitation({ link }: { link: string }) {
  const clipboard = useAction();
  const url = new URL(link, window.location.origin).href;
  const { image, failed } = useQrImage(url, 192);
  return <section className="member-ops-invite">
    <h3>Convite do evento</h3>
    {image && <img src={image} alt="Código QR de convite para o evento" width={192} height={192} />}
    {failed && <p>O código QR não está disponível. O link de convite continua acessível.</p>}
    <a href={link}>Abrir convite</a>
    <button type="button" onClick={() => void clipboard.run(() => navigator.clipboard.writeText(url), "Link copiado.")}>
      Copiar link de convite
    </button>
    <Feedback {...clipboard} />
  </section>;
}

export default function EventSetup({ event, isAdmin, onRefresh }: {
  event: EventInfo; isAdmin: boolean; onRefresh: () => void;
}) {
  const action = useAction();
  const upload = useAction();
  const transport = useAction();
  const [uploads, setUploads] = useState(0);
  const base = eventApi(event.eventId);

  function uploadMap(submit: FormEvent<HTMLFormElement>) {
    submit.preventDefault();
    const form = submit.currentTarget;
    const values = new FormData(form);
    const file = values.get("file");
    if (!(file instanceof File) || file.size === 0) return;
    if (file.size > 20 * 1024 * 1024) {
      const field = form.elements.namedItem("file") as HTMLInputElement;
      field.setCustomValidity("O limite do ficheiro é 20 MB.");
      field.reportValidity();
      return;
    }
    void upload.run(async () => {
      await writeApi<MapVersion>(`${base}/map-versions`, "POST", values);
      form.reset();
      setUploads(value => value + 1);
    }, "Nova versão do mapa publicada.");
  }

  function addBus(submit: FormEvent<HTMLFormElement>) {
    submit.preventDefault();
    const form = submit.currentTarget;
    const values = new FormData(form);
    const name = String(values.get("name")).trim();
    void transport.run(async () => {
      await awaitProjection(() => writeApi(`${base}/transport-options`, "POST", {
        mode: "ExternalBus", externalRoute: values.get("route"), ...(name && { name }),
      }));
      form.reset();
    }, "Rota externa adicionada ao evento.");
  }

  return <section className="member-ops-section">
    <h2>Configuração do evento</h2>
    {isAdmin && event.status === "Draft" && <button className="member-primary" type="button" disabled={action.busy}
      onClick={() => void action.run(async () => {
        await writeApi<EventInfo>(`${base}/publish`, "POST");
        onRefresh();
      }, "Evento publicado.")}>Publicar evento</button>}
    <Feedback {...action} />
    {isAdmin && event.joinLink && <EventInvitation key={event.joinLink} link={event.joinLink} />}
    {isAdmin && event.status === "Published" && <VenueCode key={event.eventId} eventId={event.eventId} />}
    {["Draft", "Published"].includes(event.status) && <div className="member-ops-grid">
      <section>
        <h3>Carregar mapa do recinto</h3>
        <form className="member-ops-form" onSubmit={uploadMap}>
          <label>Mapa em PNG, JPEG ou PDF (até 20 MB)
            <input name="file" type="file" accept="image/png,image/jpeg,application/pdf" required
              onChange={change => change.currentTarget.setCustomValidity("")} />
          </label>
          <button type="submit" className="member-primary" disabled={upload.busy}>Carregar mapa</button>
        </form>
        <Feedback {...upload} />
      </section>
      <section>
        <h3>Adicionar rota externa</h3>
        <form className="member-ops-form" onSubmit={addBus}>
          <label>Referência da rota<input name="route" required maxLength={20} /></label>
          <label>Nome da rota (opcional)<input name="name" maxLength={100} /></label>
          <button type="submit" className="member-primary" disabled={transport.busy}>Adicionar rota de autocarro</button>
        </form>
        <Feedback {...transport} />
      </section>
    </div>}
    {["Draft", "Published"].includes(event.status) && <ReferencePoints key={uploads} eventId={event.eventId} />}
  </section>;
}
