import { test } from "node:test";
import assert from "node:assert/strict";
import { actorOf, descriptionOf } from "../src/operations/labels.ts";

const change = { actorUserId: "0b1c", actorName: "Sofia", actorKind: "Member" };

test("US-05 D13 a request whose author is gone says its content was deleted", () => {
  assert.equal(descriptionOf(null), "Conteúdo eliminado");
  assert.equal(descriptionOf("Uma pessoa caiu"), "Uma pessoa caiu");
});

test("US-05 D17a the history names the member, or their id when the token had no name", () => {
  assert.equal(actorOf(change), "Sofia");
  assert.equal(actorOf({ ...change, actorName: null }), "0b1c");
});

test("US-05 D17a the history says when the member is gone or nobody acted", () => {
  assert.equal(actorOf({ ...change, actorName: null, actorKind: "DeletedMember" }), "Utilizador eliminado");
  assert.equal(actorOf({ actorUserId: "", actorName: null, actorKind: "System" }), "Sistema");
});
