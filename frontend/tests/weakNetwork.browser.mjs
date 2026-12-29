import assert from "node:assert/strict";
import { createServer } from "node:http";
import test from "node:test";
import { chromium } from "playwright-core";
import { build } from "vite";

const id = "493a3cc9-7ab4-45e8-824e-690da1fd3ac7";
const path = `/events/${id}`;
const event = { eventId: id, name: "Festival", status: "Published" };
const publishedAt = new Date().toISOString();
// Points A, B and C of a venue of about 110 m by 84 m (US-23 AC-2)
const references = [[0, 0], [1, 0], [0, 1]].map(([x, y]) =>
  ({ position: { x, y }, latitude: 41.18 - y * 0.001, longitude: -8.61 + x * 0.001 }));
// Produce noisy, incompressible pixel data at venue-plan dimensions.
async function mapPng(page, width, height) {
  const url = await page.evaluate(([width, height]) => {
    const canvas = document.createElement("canvas");
    canvas.width = width;
    canvas.height = height;
    const context = canvas.getContext("2d");
    const pixels = context.createImageData(width, height);
    for (let i = 0; i < pixels.data.length; i++) {
      pixels.data[i] = i % 4 === 3 ? 255 : Math.floor(Math.random() * 256);
    }
    context.putImageData(pixels, 0, 0);
    return canvas.toDataURL();
  }, [width, height]);
  return Buffer.from(url.split(",")[1], "base64");
}

// Build the production shell in memory with a local identity provider. No route
// interception: Chromium really loses the HTTP server, including on reload.
test("US-46 AC-1 · the participant can read the map and notices after losing the network", async t => {
  let version = 1, imageStatus = 200, feedStatus = 200, writes = 0;
  let image, imageDelay = 0, downloads = 0, meStatus = 200;
  let failPreload = false, holdPreview = false;
  const cancelled = Promise.withResolvers();
  const sent = [];
  const files = new Map();
  const server = createServer((request, response) => {
    const url = new URL(request.url, "http://localhost").pathname;
    if (request.method !== "GET") writes++;
    function send(body, type = "application/json", status = 200) {
      response.writeHead(status, { "Content-Type": type, "Cache-Control": "no-store" });
      response.end(type === "application/json" ? JSON.stringify(body) : body);
    }
    if (url === "/api/v1/me") return send({ userId: "rita", displayName: "Rita", globalRoles: [] }, undefined, meStatus);
    if (url === "/api/v1/me/memberships") return send([{ eventId: id, eventStatus: "Published", role: "RegularUser", teamIds: [] }]);
    if (url === "/api/v1" + path) return send(event);
    if (url.endsWith("/announcements")) return send({ cursor: "1", serverTime: publishedAt, canPublish: true,
      items: [{ announcementId: "a", message: "Entrada norte aberta", version: 1, publishedAt }] }, undefined, feedStatus);
    if (url.endsWith("/check-ins/me")) return send({}, undefined, 204);
    if (url.endsWith("/map-versions/current") && failPreload) {
      failPreload = false;
      return send({}, undefined, 404);
    }
    if (url.endsWith("/map-versions/current")) return send({ version, pointsOfInterest: [
      { poiId: "p", name: `Posto ${version}`, type: "FirstAid", position: { x: 0.3, y: 0.5 } },
    ], referencePoints: version < 3 ? [] : references });
    if (url.endsWith("/help-requests") && request.method === "POST") {
      let body = "";
      request.on("data", chunk => { body += chunk; }).on("end", () => { sent.push(body); send({}, undefined, 503); });
      return;
    }
    if (url.endsWith("/image")) {
      downloads++;
      response.writeHead(imageStatus, { "Content-Type": "image/png", "Cache-Control": "no-store" });
      response.write(image.subarray(0, 1024));
      if (holdPreview) {
        holdPreview = false;
        response.on("close", () => cancelled.resolve(!response.writableEnded));
        return;
      }
      return setTimeout(() => response.end(image.subarray(1024)), imageDelay);
    }
    if (url === path || url === "/") return send(files.get("/index.html"), "text/html");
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
        authenticated = true; token = "test-only"; subject = "rita"; clears = 0;
        init() { window.identity = this; return true }
        async updateToken() {
          if (this.status) throw Object.assign(new Error("refresh"), { response: new Response(null, {status: this.status}) });
          if (!navigator.onLine) throw new TypeError("offline");
        }
        async clearToken() {
          this.clears++;
          await new Promise(resolve => setTimeout(resolve, 20));
          this.onAuthLogout();
        }
      }` : null,
    }],
  });
  for (const file of result.output) files.set("/" + file.fileName, file.code ?? file.source);

  const browser = await chromium.launch({ channel: "chrome" });
  t.after(() => browser.close());
  for (const scenario of ["membership projection", "superseded preview"]) {
    await t.test("QR · " + scenario, { timeout: 30_000 }, async () => {
      const context = await browser.newContext();
      const page = await context.newPage();
      page.setDefaultTimeout(10_000);
      try {
        image = await mapPng(page, 400, 235);
        failPreload = scenario === "membership projection";
        holdPreview = !failPreload;
        const reads = [];
        page.on("request", request => {
          if (request.url().includes("/map-versions/")) reads.push(request.url().split("/map-versions/")[1]);
        });
        const started = page.waitForResponse(response => response.url().endsWith("/image?preview=true"));
        await page.goto(origin + path + "#check-in=" + id, { waitUntil: "domcontentloaded" });
        await started;
        if (scenario === "superseded preview") {
          await page.getByRole("button", { name: "Pedir ajuda", exact: true }).click();
          await page.locator("dialog .live-map-pick").waitFor();
          assert.equal(await cancelled.promise, true);
        }
        await page.locator(".map-panel .live-map-pin").waitFor();
        assert.deepEqual(reads, scenario === "membership projection"
          ? ["current", "current", "1/image?preview=true"]
          : ["current", "1/image?preview=true", "current", "1/image?preview=true"]);
      } finally {
        await context.close();
      }
    });
  }
  for (const width of [375, 1280]) {
    version = 1;
    feedStatus = 200;
    writes = 0;
    const context = await browser.newContext({ viewport: { width, height: 900 } });
    const page = await context.newPage();
    const errors = [];
    page.on("pageerror", error => errors.push(error.message));
    page.setDefaultTimeout(15000);
    const button = name => page.getByRole("button", { name, exact: true });
    const pin = name => page.locator(".live-map-pin").and(button(name));
    image = await mapPng(page, 1024, 768);
    assert(image.length > 1_000_000);
    imageDelay = width === 375 ? 21_000 : 1_000;
    downloads = 0;
    const started = page.waitForResponse(response => response.url().endsWith("/image?preview=true"));
    await page.goto(origin + path, { waitUntil: "domcontentloaded" });
    await started;
    await button("Avisos").click();
    await button("Mapa").click();
    await pin("Posto 1").waitFor({ timeout: 45_000 });
    assert.equal(downloads, 1);
    imageDelay = 0;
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
    await page.evaluate(() => {
      window.identity.onTokenExpired();
      window.identity.onTokenExpired();
    });
    await button("Voltar a ligar").waitFor();
    assert(await button("Voltar a ligar").isDisabled());
    assert.equal(await page.evaluate(() => window.identity.clears), 1);
    await pin("Posto 2").waitFor();
    await page.reload({ waitUntil: "domcontentloaded" });
    await pin("Posto 2").waitFor();
    await page.getByText("Entrada norte aberta").waitFor();
    assert.match(await page.locator(".data-time").innerText(), /Dados das \d\d:\d\d/);
    assert(await page.locator(".live-map-image img").evaluate(img => img.naturalWidth > 0));
    assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
    assert.equal(await button("Pedir ajuda").count(), 0);
    await context.setOffline(false);
    await page.getByText(/Ligação disponível/).waitFor();
    meStatus = 503;
    await button("Voltar a ligar").click();
    await pin("Posto 2").waitFor();
    await button("Voltar a ligar").waitFor();
    meStatus = 200;
    await context.setOffline(true);
    await page.goto(origin + path.replace("493a", "593a"), { waitUntil: "domcontentloaded" });
    await page.getByText(/Sem mapa guardado/).waitFor();
    assert.equal(await page.getByText("Entrada norte aberta").count(), 0);
    await context.setOffline(false);
    await page.goto(origin + path, { waitUntil: "domcontentloaded" });
    await pin("Posto 2").waitFor();
    await button("Avisos").click();
    const draft = page.getByRole("textbox", { name: "Mensagem para os participantes" });
    await draft.fill("Rascunho local");
    feedStatus = 403;
    await context.setOffline(true);
    await page.getByText(/Sem ligação/).waitFor();
    await context.setOffline(false);
    await page.getByText(/acesso ao evento não está disponível/).waitFor();
    assert.equal(await draft.inputValue(), "Rascunho local");
    assert(await button("Publicar aviso").isDisabled());
    await page.waitForFunction(() => !sessionStorage.getItem("farol-event-v1"));
    assert.equal(await page.locator(".live-map-pin").count(), 0);
    feedStatus = 200;
    imageStatus = 503;
    await page.goto(origin + path, { waitUntil: "domcontentloaded" });
    await page.getByText(/serviço está indisponível/).waitFor();
    await button("Posto 2").waitFor();
    assert.equal(await page.locator(".live-map-image").count(), 0);
    imageStatus = 200;
    await button("Atualizar mapa").click();
    await pin("Posto 2").waitFor();
    version = 3;
    await context.grantPermissions(["geolocation"], { origin });
    await context.setGeolocation({ latitude: 41.1795, longitude: -8.6095, accuracy: 12 });
    await button("Pedir ajuda").click();
    await page.locator('.live-map-pin[aria-label="Posto 3"]').waitFor();
    // The phone's place on the saved image, and the same request again when its reply is lost (US-23 AC-2, US-25)
    await page.getByText(/Estás aqui · precisão ± 12 m/).waitFor();
    await page.locator("dialog textarea").fill("Ajuda");
    sent.length = 0;
    await button("Enviar pedido").click();
    await button("Reenviar").waitFor();
    await button("Fechar pedido de ajuda").click();
    await context.setGeolocation({ latitude: 41.1792, longitude: -8.6092, accuracy: 12 });
    await button("Pedir ajuda").click();
    await page.getByText(/Localização do pedido que não foi confirmado/).waitFor();
    await button("Reenviar").click();
    while (sent.length < 2) await page.waitForTimeout(50);
    assert.equal(sent[1], sent[0]);
    assert.deepEqual(JSON.parse(sent[0]).location, { mapVersion: 3, x: 0.5, y: 0.5, source: "Gps", accuracyMetres: 12 });
    await button("Reenviar").waitFor();
    await button("Fechar pedido de ajuda").click();
    await context.setOffline(true);
    await page.getByRole("link", { name: "Farol, início" }).click();
    await page.waitForFunction(() => JSON.parse(sessionStorage.getItem("farol-event-v1"))?.home);
    await page.reload({ waitUntil: "domcontentloaded" });
    await pin("Posto 3").waitFor();
    await context.setOffline(false);
    await page.goto(origin + path, { waitUntil: "domcontentloaded" });
    await button("Pedir ajuda").waitFor();
    await page.evaluate(() => window.identity.clearToken());
    await button("Iniciar sessão").waitFor();
    assert.equal(await page.evaluate(() => sessionStorage.getItem("farol-event-png-v1")), null);
    if (width === 1280) {
      image = await mapPng(page, 1600, 1100);
      assert(image.length > 4_600_000);
      await page.goto(origin + path, { waitUntil: "domcontentloaded" });
      await pin("Posto 3").waitFor();
      await page.evaluate(path => {
        history.pushState(null, "", "/eventos");
        history.pushState(null, "", path);
        window.identity.status = 503;
        window.identity.onTokenExpired();
      }, path);
      await button("Voltar a ligar").waitFor();
      await context.setOffline(true);
      await page.goBack();
      await page.evaluate(() => document.dispatchEvent(new Event("visibilitychange")));
      assert(await button("Voltar a ligar").isDisabled());
      await pin("Posto 3").waitFor();
    }
    assert.deepEqual(errors, []);
    await context.close();
  }
});
