import assert from "node:assert/strict";
import { test } from "node:test";
import { friendCode, friendLink, relationView } from "../src/friends/friendsView.ts";

const code = "k3VbQ9xT2mLpR7a_-wNc1A";

test("US-61 D9 the code is read only from a whole fragment", () => {
  assert.equal(friendCode(`#${code}`), code);
  for (const hash of ["", "#", `#${code.slice(1)}`, `#${code}A`, "#conteudo", `#${code}%20`, code]) {
    assert.equal(friendCode(hash), undefined, hash);
  }
});

test("US-61 D9 the link carries the code after the #", () => {
  const origin = "http://localhost:3000";
  const link = friendLink(code, origin);
  assert.equal(link, `${origin}/amigos/convite#${code}`);
  assert.equal(friendCode(new URL(link).hash), code);
});

test("US-61 D15 each relation has its text and its action", () => {
  assert.deepEqual(relationView("None"), { text: "Esta pessoa vai ver o teu nome.", action: "Enviar pedido" });
  assert.deepEqual(relationView("RequestReceived"), { text: "Já te enviou um pedido.", action: "Aceitar" });
  assert.deepEqual(relationView("RequestSent"), { text: "Já enviaste um pedido. Está à espera de resposta." });
  assert.deepEqual(relationView("Friends"), { text: "Já são amigos." });
  assert.deepEqual(relationView("Own"), { text: "Este é o teu link. Partilha-o com quem conheces." });
});
