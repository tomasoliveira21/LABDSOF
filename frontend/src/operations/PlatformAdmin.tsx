import { useState } from "react";
import type { FormEvent } from "react";
import { eventStatuses } from "../session/MembershipList";
import { awaitProjection, eventApi, jsonApi, writeApi } from "./api";
import type { EventInfo, EventSummary, Member } from "./types";
import { Feedback, Loading } from "./ui";
import { useAction, useApi } from "./useApi";

type AccountMatch = Pick<Member, "userId" | "displayName">;

export default function PlatformAdmin() {
  const events = useApi<EventSummary[]>("/api/v1/events");
  const create = useAction();
  const lookup = useAction();
  const appoint = useAction();
  const organiser = useAction();
  const [eventId, setEventId] = useState("");
  const [email, setEmail] = useState("");
  const [account, setAccount] = useState<AccountMatch>();

  function createEvent(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const values = new FormData(form);
    void create.run(async () => {
      const created = await writeApi<EventInfo>("/api/v1/events", "POST", {
        name: values.get("name"),
        organiserName: values.get("organisation"),
        dates: { start: values.get("start"), end: values.get("end") },
        description: values.get("description"),
      });
      setEventId(created.eventId);
      form.reset();
      events.refresh();
    }, "Evento criado em rascunho.");
  }

  function lookUp(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setAccount(undefined);
    void lookup.run(async () => {
      setAccount(await jsonApi<AccountMatch>(`/api/v1/accounts?${new URLSearchParams({ email: email.trim() })}`));
    });
  }

  function nameAdmin(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!account || !eventId) return;
    void appoint.run(async () => {
      await awaitProjection(() => writeApi(`${eventApi(eventId)}/members`, "POST", { userId: account.userId, role: "EventAdmin" }));
      events.refresh();
    }, `${account.displayName} foi nomeado EventAdmin.`);
  }

  function correctOrganiser(event: FormEvent<HTMLFormElement>, target: EventSummary) {
    event.preventDefault();
    const organiserName = new FormData(event.currentTarget).get("organisation");
    void organiser.run(async () => {
      await writeApi(`${eventApi(target.eventId)}/organiser`, "PUT", { organiserName });
      events.refresh();
    }, `Organização de ${target.name} corrigida.`);
  }

  return <section className="member-card">
    <h1>Administração da plataforma</h1>
    <div className="member-ops-grid">
      <section>
        <h2>Criar evento</h2>
        <form className="member-ops-form" onSubmit={createEvent}>
          <label>Nome do evento<input name="name" required maxLength={100} /></label>
          <label>Organização<input name="organisation" required maxLength={100} /></label>
          <div className="member-ops-fields">
            <label>Data de início<input type="date" name="start" required /></label>
            <label>Data de fim<input type="date" name="end" required /></label>
          </div>
          <label>Descrição<textarea name="description" rows={3} maxLength={2000} /></label>
          <button type="submit" className="member-primary" disabled={create.busy}>Criar evento</button>
        </form>
        <Feedback {...create} />
      </section>
      <section>
        <h2>Nomear EventAdmin</h2>
        <form className="member-ops-form" onSubmit={lookUp}>
          <label>Email da conta<input type="email" required value={email} onChange={event => {
            setEmail(event.target.value);
            setAccount(undefined);
          }} /></label>
          <button type="submit" disabled={lookup.busy}>Procurar conta</button>
        </form>
        <Feedback {...lookup} />
        {account && <form className="member-ops-form" onSubmit={nameAdmin}>
          <p>Conta encontrada: <strong>{account.displayName}</strong></p>
          <label>Evento<select required value={eventId} onChange={event => setEventId(event.target.value)}>
            <option value="">Selecionar evento</option>
            {events.data?.map(item => <option key={item.eventId} value={item.eventId}>{item.name}</option>)}
          </select></label>
          <button type="submit" className="member-primary" disabled={appoint.busy}>Nomear EventAdmin</button>
        </form>}
        <Feedback {...appoint} />
      </section>
    </div>
    <section className="member-ops-section">
      <h2>Eventos da plataforma</h2>
      {events.loading && <Loading />}
      <Feedback error={events.error} retry={events.refresh} />
      <Feedback {...organiser} />
      {events.data?.length === 0 && <p>Ainda não há eventos.</p>}
      <ul className="member-ops-list">
        {events.data?.map(event => <li key={event.eventId}>
          <strong>{event.name}</strong>
          <div>{event.organiserName} · {eventStatuses[event.status]}</div>
          <div>{event.dates.start} – {event.dates.end}</div>
          {event.eventAdmins.length > 0 && <small>EventAdmins: {event.eventAdmins.join(", ")}</small>}
          <button type="button" onClick={() => setEventId(event.eventId)}>Selecionar para nomeação</button>
          <details>
            <summary>Corrigir organização</summary>
            <form className="member-ops-form" onSubmit={submitted => correctOrganiser(submitted, event)}>
              <label>Organização<input name="organisation" required maxLength={100} defaultValue={event.organiserName} /></label>
              <button type="submit" disabled={organiser.busy}>Guardar organização</button>
            </form>
          </details>
        </li>)}
      </ul>
    </section>
  </section>;
}
