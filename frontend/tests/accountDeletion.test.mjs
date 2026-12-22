import { test } from "node:test";
import assert from "node:assert/strict";
import { accountRefusal, deletionStep } from "../src/session/accountDeletion.ts";

const problem = name => ({ type: `https://farol.test/problems/${name}` });
const failed = { kind: "refused", text: "Não foi possível eliminar a conta. Tenta de novo." };

test("US-05 D30 a finished deletion ends only the web app's session", () => {
  assert.deepEqual(deletionStep(204), { kind: "deleted", endKeycloakSession: false });
});

test("US-05 AC-7 a deletion Keycloak has not seen yet ends its session too", () => {
  assert.deepEqual(deletionStep(202), { kind: "deleted", endKeycloakSession: true });
});

test("US-05 AC-6 an old login has to be confirmed first", () => {
  assert.deepEqual(deletionStep(401, problem("reauthentication-required")), { kind: "confirm-identity" });
});

test("US-05 AC-3 the last EventAdmin reads which events need another one", () => {
  const events = [{ eventId: "1", name: "Queima das Fitas 2027" }, { eventId: "2", name: "Semana Académica" }];
  assert.deepEqual(deletionStep(422, { ...problem("last-event-admin"), events }), {
    kind: "refused",
    text: "Ainda és o último EventAdmin de: Queima das Fitas 2027, Semana Académica. "
      + "Nomeia outro EventAdmin antes de eliminar a conta.",
  });
});

test("US-05 AC-3 an event whose name has not arrived is still counted", () => {
  const events = [{ eventId: "1", name: null }];
  assert.deepEqual(deletionStep(422, { ...problem("last-event-admin"), events }), {
    kind: "refused",
    text: "Ainda és o último EventAdmin de: Evento sem detalhes disponíveis. "
      + "Nomeia outro EventAdmin antes de eliminar a conta.",
  });
});

test("US-05 AC-4 the last FarolAdmin reads why the account stays", () => {
  assert.deepEqual(deletionStep(422, problem("last-farol-admin")), {
    kind: "refused", text: "És o único FarolAdmin da plataforma, por isso a conta não pode ser eliminada.",
  });
});

test("US-05 D30 any other answer is a failure to try again", () => {
  assert.deepEqual(deletionStep(503), failed);
  assert.deepEqual(deletionStep(200), failed);
  assert.deepEqual(deletionStep(401), failed);
  assert.deepEqual(deletionStep(401, { type: "about:blank" }), failed);
  assert.deepEqual(deletionStep(403, problem("reauthentication-required")), failed);
  assert.deepEqual(deletionStep(422, { type: 7 }), failed);
  assert.deepEqual(deletionStep(422, problem("last-event-admin")), failed);
});

test("US-05 D30 only an account being deleted has its own line at sign-in", () => {
  assert.equal(accountRefusal(401, problem("account-deletion-pending")),
    "A eliminação da tua conta ainda está a terminar.");
  assert.equal(accountRefusal(401, { type: "about:blank" }), undefined);
  assert.equal(accountRefusal(401), undefined);
  assert.equal(accountRefusal(500, problem("account-deletion-pending")), undefined);
});
