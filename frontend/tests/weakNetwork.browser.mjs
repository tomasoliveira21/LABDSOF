import assert from "node:assert/strict";
import { createServer } from "node:http";
import test from "node:test";
import { chromium } from "playwright-core";
import { build } from "vite";

const id = "493a3cc9-7ab4-45e8-824e-690da1fd3ac7";
const path = `/events/${id}`;
const event = { eventId: id, name: "Festival", status: "Published" };
const publishedAt = new Date().toISOString();
const image = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=", "base64");

// Build the production shell in memory with a local identity provider. No route
// interception: Chromium really loses the HTTP server, including on reload.
test("US-46 AC-1 · the participant can read the map and notices after losing the network", async t => {
  let version = 1, imageStatus = 200, feedStatus = 200, writes = 0;
  const files = new Map();
  const server = createServer((request, response) => {
    const url = new URL(request.url, "http://localhost").pathname;
    if (request.method !== "GET") writes++;
    function send(body, type = "application/json", status = 200) {
      response.writeHead(status, { "Content-Type": type, "Cache-Control": "no-store" });
      response.end(type === "application/json" ? JSON.stringify(body) : body);
    }
    if (url === "/api/v1/me") return send({ userId: "rita", displayName: "Rita", globalRoles: [] });
    if (url === "/api/v1/me/memberships") return send([{ eventId: id, role: "RegularUser", teamIds: [] }]);
    if (url === "/api/v1" + path) return send(event);
    if (url.endsWith("/announcements")) return send({ cursor: "1", serverTime: publishedAt, canPublish: false,
      items: [{ announcementId: "a", message: "Entrada norte aberta", version: 1, publishedAt }] }, undefined, feedStatus);
    if (url.endsWith("/map-versions/current")) return send({ version, pointsOfInterest: [
      { poiId: "p", name: `Posto ${version}`, type: "FirstAid", position: { x: 0.3, y: 0.5 } },
    ] });
    if (url.endsWith("/image")) return send(image, "image/png", imageStatus);
    if (url === path) return send(files.get("/index.html"), "text/html");
    if (files.has(url)) return send(files.get(url), url.endsWith(".css") ? "text/css" : "text/javascript");
    send({}, undefined, 404);
  });
  await new Promise(resolve => server.listen(0, "127.0.0.1", resolve));
  t.after(() => server.close());
  const origin = `http://127.0.0.1:${server.address().port}`;
  const result = await build({ logLevel: "error", build: { write: false },
    define: { "import.meta.env.VITE_GATEWAY_URL": JSON.stringify(origin) },
    plugins: [{
      name: "test-identity", enforce: "pre",
      resolveId: name => name === "keycloak-js" ? "\0test-identity" : null,
      load: name => name === "\0test-identity" ? `export default class {
        authenticated = true; token = "test-only";
        init() { window.identity = this; return true }
        async updateToken() { if (!navigator.onLine) throw new TypeError("offline"); }
        clearToken() { this.onAuthLogout() }
      }` : null,
    }],
  });
  for (const file of result.output) files.set("/" + file.fileName, file.code ?? file.source);

  const browser = await chromium.launch({ channel: "chrome" });
  t.after(() => browser.close());
  for (const width of [375, 1280]) {
    version = 1;
    feedStatus = 200;
    const context = await browser.newContext({ viewport: { width, height: 900 } });
    const page = await context.newPage();
    const errors = [];
    page.on("pageerror", error => errors.push(error.message));
    page.setDefaultTimeout(15000);
    const button = name => page.getByRole("button", { name, exact: true });
    const pin = name => page.locator(".live-map-pin").and(button(name));
    await page.goto(origin + path, { waitUntil: "domcontentloaded" });
    await pin("Posto 1").waitFor();
    await page.getByText("Entrada norte aberta", { exact: false }).waitFor();
    await page.waitForFunction(() => Boolean(navigator.serviceWorker.controller));
    const cached = await page.evaluate(async () => {
      const cache = await caches.open((await caches.keys())[0]);
      return (await cache.keys()).map(request => new URL(request.url).pathname);
    });
    assert(cached.length > 0 && cached.every(file => /^\/assets\/.+\.(css|js)$/.test(file)));
    version = 2;
    imageStatus = 503;
    await button("Atualizar mapa").click();
    await page.getByText(/serviço está indisponível/).waitFor();
    assert(await pin("Posto 1").isVisible());
    await context.setOffline(true);
    await page.getByText(/Sem ligação/).waitFor();
    await button("Avisos").click();
    await page.getByText(/Avisos · Dados das \d\d:\d\d/).waitFor();
    await page.getByText("Entrada norte aberta", { exact: true }).waitFor();
    await button("Mapa").click();
    await pin("Posto 1").waitFor();
    await button("Pedir ajuda").click();
    await page.locator(".live-map-pick").click();
    await page.locator("dialog textarea").fill("Ajuda");
    await button("Enviar pedido").click();
    await page.getByText(/Pedido não enviado/).waitFor();
    await page.getByText(/Postos de primeiros socorros no mapa: Posto 1/).waitFor();
    await button("Fechar pedido de ajuda").click();
    imageStatus = 200;
    await context.setOffline(false);
    await pin("Posto 2").waitFor();
    assert.equal(writes, 0);
    await page.waitForFunction(() => sessionStorage.getItem("farol-event-v1")?.includes("Posto 2"));
    await context.setOffline(true);
    await page.evaluate(() => window.identity.onTokenExpired());
    await button("Voltar a ligar").waitFor();
    await pin("Posto 2").waitFor();
    await page.reload({ waitUntil: "domcontentloaded" });
    await pin("Posto 2").waitFor();
    await page.getByText("Entrada norte aberta").waitFor();
    assert.match(await page.locator(".data-time").innerText(), /Dados das \d\d:\d\d/);
    assert(await page.locator(".live-map-image img").evaluate(img => img.naturalWidth > 0));
    assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
    assert.equal(await button("Pedir ajuda").count(), 0);
    await page.goto(origin + path.replace("493a", "593a"), { waitUntil: "domcontentloaded" });
    await page.getByText(/Sem mapa guardado/).waitFor();
    assert.equal(await page.getByText("Entrada norte aberta").count(), 0);
    await context.setOffline(false);
    await page.goto(origin + path, { waitUntil: "domcontentloaded" });
    await pin("Posto 2").waitFor();
    feedStatus = 403;
    await context.setOffline(true);
    await page.getByText(/Sem ligação/).waitFor();
    await context.setOffline(false);
    await page.getByText(/acesso ao evento não está disponível/).waitFor();
    await page.waitForFunction(() => !sessionStorage.getItem("farol-event-v1"));
    assert.equal(await page.locator(".live-map-pin").count(), 0);
    feedStatus = 200;
    await page.reload({ waitUntil: "domcontentloaded" });
    await pin("Posto 2").waitFor();
    await page.evaluate(() => window.identity.clearToken());
    await button("Iniciar sessão").waitFor();
    assert.equal(await page.evaluate(() => sessionStorage.getItem("farol-event-png-v1")), null);
    assert.deepEqual(errors, []);
    await context.close();
  }
});
