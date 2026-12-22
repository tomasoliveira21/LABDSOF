import { eventLabel, type NamedEvent } from "./eventLabel.ts";

/** What a refused DELETE /me says besides its status (US-05 D28). */
export type DeletionProblem = { type?: unknown; events?: NamedEvent[] };

/** What the web app does with an answer of DELETE /me (US-05 D30). */
export type DeletionStep =
  | { kind: "deleted"; endKeycloakSession: boolean }
  | { kind: "confirm-identity" }
  | { kind: "refused"; text: string };

export const deletedMessage = "A tua conta foi eliminada.";
export const confirmAgainMessage = "Confirma de novo para eliminar a conta.";
const pendingMessage = "A eliminação da tua conta ainda está a terminar. Para usares outra conta, termina a sessão.";
export const failedMessage = "Não foi possível eliminar a conta. Tenta de novo.";

/** The type of a problem without the base of its URI, which is not the web app's concern. */
function problemName(problem: DeletionProblem | undefined) {
  return typeof problem?.type === "string" ? /\/problems\/([a-z-]+)$/.exec(problem.type)?.[1] : undefined;
}

export function deletionStep(status: number, problem?: DeletionProblem): DeletionStep {
  // On 202 Keycloak still has the user and the session, so the browser ends it there; on 204 both are gone
  if (status === 204 || status === 202) return { kind: "deleted", endKeycloakSession: status === 202 };
  const name = problemName(problem);
  if (status === 401 && name === "reauthentication-required") return { kind: "confirm-identity" };
  if (status === 422 && name === "last-farol-admin") {
    return { kind: "refused", text: "És o único FarolAdmin da plataforma, por isso a conta não pode ser eliminada." };
  }
  if (status === 422 && name === "last-event-admin" && problem?.events?.length) {
    const events = problem.events.map((event, _, all) => eventLabel(event, all)).join(", ");
    return { kind: "refused",
      text: `Ainda és o último EventAdmin de: ${events}. Nomeia outro EventAdmin antes de eliminar a conta.` };
  }
  return { kind: "refused", text: failedMessage };
}

/** What GET /me says of an account whose deletion has not finished; nothing for any other refusal. */
export function accountRefusal(status: number, problem?: DeletionProblem) {
  return status === 401 && problemName(problem) === "account-deletion-pending" ? pendingMessage : undefined;
}
