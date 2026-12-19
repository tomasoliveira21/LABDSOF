import { test } from "node:test";
import assert from "node:assert/strict";
import { actionMessage } from "../src/session/accountActions.ts";

test("US-04 D7 a saved profile says the name was updated", () => {
  assert.deepEqual(actionMessage("success", "UPDATE_PROFILE"), { text: "O teu nome foi atualizado.", error: false });
});

test("US-04 D7 a changed password says so", () => {
  assert.deepEqual(actionMessage("success", "UPDATE_PASSWORD"), { text: "A palavra-passe foi alterada.", error: false });
});

test("US-04 D7 a cancelled action shows nothing", () => {
  assert.equal(actionMessage("cancelled", "UPDATE_PROFILE"), undefined);
  assert.equal(actionMessage("cancelled", "UPDATE_PASSWORD"), undefined);
});

test("US-04 D7 an error shows the error line", () => {
  assert.deepEqual(actionMessage("error", "UPDATE_PROFILE"),
    { text: "Não foi possível concluir a alteração. Tenta novamente.", error: true });
});

test("US-04 D7 any other action shows nothing", () => {
  assert.equal(actionMessage("success", "UPDATE_EMAIL"), undefined);
  assert.equal(actionMessage("success"), undefined);
});
