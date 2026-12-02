import { useState } from "react";
import type { FormEvent } from "react";
import { ApiError, awaitProjection, eventApi, jsonApi, writeApi } from "./api";
import { Feedback } from "./ui";
import { useAction } from "./useApi";

const invitationPath = /^\/join\/([0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})\/?$/;

export function invitationEventId(path: string) {
  return invitationPath.exec(path)?.[1];
}

export function InvitationEntry() {
  const [invalid, setInvalid] = useState(false);
  function open(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    try {
      const value = new FormData(event.currentTarget).get("invitation");
      const url = new URL(String(value).trim(), window.location.origin);
      const eventId = invitationEventId(url.pathname);
      if (url.origin === window.location.origin && eventId) {
        window.location.assign(url.pathname + url.search);
        return;
      }
    } catch { /* Show the same message for invalid or foreign links. */ }
    setInvalid(true);
  }

  return <form className="member-ops-form member-ops-invitation" onSubmit={open}>
    <label>Link de convite<input name="invitation" type="text" required /></label>
    <button type="submit">Abrir convite</button>
    {invalid && <p role="alert">Usa um link de convite deste Farol.</p>}
  </form>;
}

export default function Invitation({ eventId }: { eventId: string }) {
  const action = useAction();
  const [joined, setJoined] = useState(false);
  return <section className="member-card">
    <h1>Convite para evento</h1>
    {joined && <p role="status">Adesão confirmada. <a href={`/events/${eventId}`}>Abrir evento</a></p>}
    {!joined && <button className="member-primary" type="button" disabled={action.busy} onClick={() => {
      void action.run(async () => {
        const path = eventApi(eventId);
        await awaitProjection(() => writeApi(`${path}/members/me`, "POST"));
        setJoined(true);
        try {
          await awaitProjection(() => jsonApi(path));
          window.location.assign(`/events/${eventId}`);
        } catch (error) {
          if (!(error instanceof ApiError) || error.response.status !== 404) throw error;
        }
      });
    }}>Aderir ao evento</button>}
    <Feedback error={action.error} />
  </section>;
}
