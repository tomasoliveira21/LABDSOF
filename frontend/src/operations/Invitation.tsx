import { useState } from "react";
import type { FormEvent } from "react";
import { eventApi, writeApi } from "./api";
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

  return <form className="ops-form ops-invitation" onSubmit={open}>
    <label>Link de convite<input name="invitation" type="text" required /></label>
    <button type="submit">Abrir convite</button>
    {invalid && <p role="alert">Usa um link de convite deste Farol.</p>}
  </form>;
}

export default function Invitation({ eventId }: { eventId: string }) {
  const action = useAction();
  return <section className="member-card">
    <h1>Convite para evento</h1>
    <button className="member-primary" type="button" disabled={action.busy} onClick={() => {
      void action.run(async () => {
        await writeApi(`${eventApi(eventId)}/members/me`, "POST");
        window.location.assign(`/events/${eventId}`);
      });
    }}>Aderir ao evento</button>
    <Feedback error={action.error} />
  </section>;
}
