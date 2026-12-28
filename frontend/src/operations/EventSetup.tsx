import { useEffect, useState } from "react";
import type { FormEvent } from "react";
import { awaitProjection, eventApi, writeApi } from "./api";
import ReferencePoints from "./ReferencePoints";
import type { EventInfo, MapVersion } from "./types";
import { Feedback } from "./ui";
import { useAction } from "./useApi";

function EventInvitation({ link }: { link: string }) {
  const [image, setImage] = useState<string>();
  const [failed, setFailed] = useState(false);
  const clipboard = useAction();
  const url = new URL(link, window.location.origin).href;
  useEffect(() => {
    let cancelled = false;
    void import("qrcode").then(qr => qr.toDataURL(url, { width: 192, margin: 2 })).then(data => {
      if (!cancelled) setImage(data);
    }).catch(() => {
      if (!cancelled) setFailed(true);
    });
    return () => { cancelled = true; };
  }, [url]);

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
