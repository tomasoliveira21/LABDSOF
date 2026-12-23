import assert from "node:assert/strict";
import { test } from "node:test";
import { copyLink, friendCode, friendLink, isDeadLink, isGone, isReplaced, relationView, removal } from "../src/friends/friendsView.ts";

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

test("US-61 D14 a link that cannot be copied can still be selected by hand", async () => {
  const link = friendLink(code, "http://192.168.1.10:3000");
  const failed = { error: "Não foi possível copiar. Seleciona o endereço e copia-o." };
  const written = [];
  const works = { writeText: async text => { written.push(text); } };
  const refuses = { writeText: async () => { throw new Error("NotAllowedError"); } };
  assert.deepEqual(await copyLink(link, works), { notice: "Link copiado." });
  assert.deepEqual(written, [link]);
  assert.deepEqual(await copyLink(link, undefined), failed);
  assert.deepEqual(await copyLink(link, refuses), failed);
});

test("US-61 D15 only 400 and 404 say the link stopped working", () => {
  assert.deepEqual([400, 404].map(isDeadLink), [true, true]);
  assert.deepEqual([0, 401, 403, 422, 429, 500, 503].filter(isDeadLink), []);
});

test("US-61 D7, US-62 D7 only 404 says the request or the friendship is gone", () => {
  assert.equal(isGone(404), true);
  assert.deepEqual([0, 400, 401, 403, 422, 429, 500, 503].filter(isGone), []);
});

test("US-62 D1 the id goes in the query string, never in the path the services log", () => {
  const friendshipId = "0b9f7c1e-3a52-4d7e-9c55-2f1f0f6f2a11";
  const url = new URL(removal({ friendshipId, displayName: "Bruno" }), "http://localhost:8080");
  assert.equal(url.pathname, "/api/v1/me/friends");
  assert.deepEqual([...url.searchParams], [["friendshipId", friendshipId]]);
});

test("US-61 D14 what a write replaced is not offered until a newer read", () => {
  // useApi keeps the same object when a read fails, and gives a new one when it works
  const read = { linkCode: code };
  const replaced = [{ what: "link", read }];
  assert.equal(isReplaced(replaced, "link", read), true);
  assert.equal(isReplaced(replaced, "link", { linkCode: code }), false);
  assert.equal(isReplaced(replaced, "another", read), false);
  assert.equal(isReplaced([], "link", read), false);
  const newer = {};
  assert.equal(isReplaced([...replaced, { what: "link", read: newer }], "link", newer), true);
});
