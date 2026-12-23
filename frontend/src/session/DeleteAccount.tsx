import { useState } from "react";
import { Feedback } from "../operations/ui";
import { confirmAgainMessage, deletionStep, failedMessage } from "./accountDeletion";
import type { DeletionStep } from "./accountDeletion";
import { apiFetch } from "./client";

/** The confirmation inside the account card (US-05 D30): only a click on its last button deletes anything. */
export default function DeleteAccount({ again, onCancel, onDeleted, onConfirmIdentity }: {
  again: boolean;
  onCancel: () => void;
  onDeleted: (step: DeletionStep & { kind: "deleted" }) => Promise<void>;
  onConfirmIdentity: () => Promise<void>;
}) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function remove() {
    setBusy(true);
    setError("");
    try {
      const response = await apiFetch("/api/v1/me", { method: "DELETE" });
      const step = deletionStep(response.status, await response.json().catch(() => undefined));
      if (step.kind === "deleted") await onDeleted(step);
      // Not awaited: it leaves for Keycloak and never ends, and coming back with Back must not find this page busy
      else if (step.kind === "confirm-identity") onConfirmIdentity().catch(() => setError(failedMessage));
      else setError(step.text);
    } catch {
      setError(failedMessage);
    } finally {
      setBusy(false);
    }
  }

  return <section id="eliminar-conta" className="delete-account" aria-labelledby="eliminar-conta-titulo">
    <h2 id="eliminar-conta-titulo">Eliminar a conta?</h2>
    {again && <p role="status">{confirmAgainMessage}</p>}
    <p>Esta ação não pode ser desfeita. São eliminados:</p>
    <ul>
      <li>o teu nome e o teu e-mail;</li>
      <li>a tua participação em eventos e em equipas;</li>
      <li>os teus distintivos;</li>
      <li>os teus amigos e pedidos de amizade;</li>
      <li>o teu nome no histórico dos pedidos de ajuda e das ocorrências.</li>
    </ul>
    <p>O conteúdo dos teus pedidos de ajuda e das tuas ocorrências fica apenas como estatística anónima.</p>
    <Feedback error={error} />
    <div className="account-actions">
      <button type="button" autoFocus disabled={busy} onClick={onCancel}>Cancelar</button>
      <button type="button" className="delete-account-confirm" disabled={busy} onClick={() => void remove()}>
        {busy ? "A eliminar…" : "Eliminar definitivamente"}
      </button>
    </div>
  </section>;
}
