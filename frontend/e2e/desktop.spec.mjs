import { expect } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { test, button, join, openMap, wiremock } from "./stack.mjs";

const clock = /\b\d{2}:\d{2}\b/;

async function visibleMap(page) {
  await page.waitForFunction(() => {
    const image = document.querySelector(".live-map-image img");
    return image?.naturalWidth && image.getClientRects().length && document.querySelector(".live-map-pin");
  });
  await page.locator(".live-map-image img").evaluate(image => image.decode());
}

test("NFR-01 · scanned venue URL on slow 3G, cold and cached", async ({ participant: page, event }) => {
  // A signed-in participant has the app shell, but has never opened this event.
  await page.waitForFunction(() => Boolean(navigator.serviceWorker.controller));
  const cdp = await page.context().newCDPSession(page);
  await cdp.send("Network.enable");
  await cdp.send("Network.clearBrowserCache");
  await cdp.send("Network.emulateNetworkConditions", {
    offline: false, latency: 400, downloadThroughput: 400_000 / 8, uploadThroughput: 400_000 / 8,
    connectionType: "cellular3g",
  });
  let downloads = 0;
  page.on("response", response => {
    if (new URL(response.url()).pathname.endsWith("/image") && response.status() === 200) downloads++;
  });
  async function scan() {
    const start = performance.now();
    await page.goto(event.qr, { waitUntil: "commit" });
    await visibleMap(page);
    return performance.now() - start;
  }
  const cold = await scan();
  expect(downloads).toBe(1);
  await expect(page.getByText(/Presença registada/)).toBeVisible();
  await button(page, "Avisos").click();
  await expect(page.locator(".live-map-image")).toHaveCount(0);
  const cached = await scan();
  console.log(`NFR-01 cold ${cold.toFixed(0)} ms, cached ${cached.toFixed(0)} ms`);
  await expect(page.getByText(/Presença registada/)).toBeVisible();
  await expect(button(page, "Pedir ajuda")).toBeVisible();
  const map = page.locator(".live-map-image img");
  await expect(map).toHaveJSProperty("naturalWidth", 400);
  expect(downloads).toBe(1);
  await button(page, "Ampliar mapa").click();
  await expect(map).toHaveJSProperty("naturalWidth", 800);
  await button(page, "Repor mapa").click();
  await button(page, "Ampliar mapa").click();
  const refresh = page.waitForResponse(response => response.url().endsWith("/map-versions/current"));
  await button(page, "Atualizar mapa").click();
  await refresh;
  await expect(map).toHaveJSProperty("naturalWidth", 800);
  await page.context().setOffline(true);
  await expect(page.locator(".network-warning")).toBeVisible();
  await expect(map).toHaveJSProperty("naturalWidth", 800);
  await page.reload({ waitUntil: "domcontentloaded" });
  await expect(map).toHaveJSProperty("naturalWidth", 800);
  expect(downloads).toBe(2);
  expect.soft(cold).toBeLessThanOrEqual(5000);
  expect(cached).toBeLessThanOrEqual(1000);
});

async function accessible(page, view) {
  const { violations } = await new AxeBuilder({ page })
    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze();
  const issues = violations.flatMap(rule => rule.nodes.map(node => ({
    rule: rule.id, selector: node.target, reason: node.failureSummary,
  })));
  expect.soft(issues, view).toEqual([]);
}

async function control(event) {
  const page = event.admin.page;
  await page.goto(event.url + "?view=control", { waitUntil: "domcontentloaded" });
  await expect(page.getByText("Fila de pedidos")).toBeVisible();
  return page;
}

test("NFR-02 · submit to live control queue p95, NFR-25 · WCAG 2.1 AA, NFR-24 · D1 and requests",
  async ({ browser, event }) => {
    test.setTimeout(210_000);
    const queue = await control(event);
    const opened = await queue.evaluate(() => performance.timeOrigin);
    const times = [];
    // Four members, five submissions each. Keep the real ten-minute limit.
    for (const name of ["rita", "ines", "nuno", "sofia"]) {
      const context = await browser.newContext();
      const page = await context.newPage();
      await join(page, event, name);
      await openMap(page, event.url);
      if (!times.length) {
        await expect(page.locator(".map-panel .data-time")).toHaveText(clock);
        await accessible(page, "Venue map");
      }
      for (let i = 0; i < 5; i++) {
        const description = `NFR ${name} ${i}`;
        await button(page, "Pedir ajuda").click();
        const dialog = page.getByRole("dialog");
        await dialog.getByRole("textbox").fill(description);
        await dialog.locator(".live-map-pick").click();
        const submit = button(dialog, "Enviar pedido");
        await expect(submit).toBeEnabled();
        if (!times.length) await accessible(page, "Ask for help");
        const start = performance.now();
        await submit.click();
        await queue.locator(".request-list").getByText(description, { exact: true }).waitFor();
        times.push(performance.now() - start);
        await expect(dialog).toBeHidden();
        await expect(page.locator(".follow-card").filter({ hasText: description }).locator("time")).toHaveText(clock);
        if (times.length === 1) {
          await expect(queue.locator(".manual-banner")).toContainText("Triagem automática indisponível");
          await expect(queue.locator(".manual-banner time")).toHaveText(clock);
          await accessible(queue, "Control queue");
        }
      }
      await context.close();
    }
    expect(await queue.evaluate(() => performance.timeOrigin)).toBe(opened);
    expect(times).toHaveLength(20);
    const p95 = times.sort((a, b) => a - b)[Math.ceil(0.95 * times.length) - 1];
    console.log(`NFR-02 submit to queue (ms) ${times.map(Math.round)}, p95 ${Math.round(p95)}`);
    expect(p95).toBeLessThanOrEqual(5000);
    const timestamps = queue.locator(".request-list button time");
    await expect(timestamps).toHaveCount(times.length);
    await expect(timestamps).toHaveText(times.map(() => clock));
  });

test("NFR-04 · published notice reaches an open participant page, NFR-24 · notice timestamps",
  async ({ participant: page, event }) => {
    const editor = event.admin.page;
    await editor.goto(event.url + "?view=broadcast", { waitUntil: "domcontentloaded" });
    await openMap(page, event.url);
    const opened = await page.evaluate(() => performance.timeOrigin);
    const messages = ["Entrada norte aberta", "Usa a saída sul"];
    for (const message of messages) {
      await editor.getByRole("textbox", { name: "Mensagem para os participantes" }).fill(message);
      const start = performance.now();
      await button(editor, "Publicar aviso").click();
      const banner = page.locator(".announcement-banner").filter({ hasText: message });
      await banner.waitFor({ timeout: 20_000 });
      const elapsed = performance.now() - start;
      console.log(`NFR-04 publish to banner ${Math.round(elapsed)} ms`);
      expect(elapsed).toBeLessThanOrEqual(15_000);
      await expect(banner.locator("time")).toHaveText(clock);
    }
    expect(await page.evaluate(() => performance.timeOrigin)).toBe(opened);
    await button(page, "Avisos").click();
    const items = page.locator(".information-list article");
    await expect(items).toHaveCount(messages.length);
    for (const item of await items.all()) await expect(item.locator("time")).toHaveText(clock);
  });

test("NFR-24 · timestamps and D2 on both sides of a failed Porto Digital import",
  async ({ participant: page, event, request }) => {
    const staff = await control(event);
    await openMap(page, event.url);
    await button(page, "Transportes").click();
    await expect(page.locator(".shuttle-status")).toHaveText(/Atualizado .*\d\d:\d\d/);
    await expect(page.locator(".bus-time")).toHaveText(clock, { timeout: 65_000 });
    await expect(page.locator(".bus-warning")).toHaveCount(0);
    for (const bus of await page.locator(".bus-list li").all()) {
      await expect(bus).toHaveText(/posição às \d\d:\d\d|nenhum autocarro perto/);
    }
    const stub = await request.post(wiremock, { data: {
      priority: 1, request: { method: "GET", urlPath: "/v2/entities" }, response: { status: 503 },
    } });
    expect(stub.ok()).toBe(true);
    const { id } = await stub.json();
    try {
      await expect(page.locator(".bus-warning")).toContainText("Informação em tempo real indisponível", { timeout: 75_000 });
      await expect(page.locator(".bus-time")).toHaveText(clock);
      await expect(staff.getByText("Fonte de transportes indisponível.")).toBeVisible({ timeout: 40_000 });
      await expect(staff.getByText(/Últimos dados válidos/)).toHaveText(clock);
    } finally {
      expect((await request.delete(wiremock + "/" + id)).ok()).toBe(true);
    }
  });

// Last: openMap expects the one pin the event starts with.
test("US-59 AC-1 · set an entrance to long queue, US-60 AC-1 · and the participant sees it on the map", async ({ participant, event }) => {
  const { page, setup } = event.admin;
  await setup(event.path + "/map-versions/1/points-of-interest", { method: "POST", data: {
    type: "Entrance", name: "Porta 2", position: { x: 0.7, y: 0.6 },
  } });
  await page.goto(event.url + "?view=field", { waitUntil: "domcontentloaded" });
  const gate = page.getByRole("region", { name: "Estado das entradas" }).locator("li").filter({ hasText: "Porta 2" });
  await expect(gate).toContainText("Sem estado definido");
  await button(gate, "Fila longa").click();
  await expect(gate).toContainText(/Fila longa · atualizado às \d\d:\d\d/);
  await page.reload({ waitUntil: "domcontentloaded" });
  await expect(button(gate, "Fila longa")).toHaveAttribute("aria-pressed", "true");
  await participant.goto(event.url, { waitUntil: "domcontentloaded" });
  const pin = participant.getByRole("button", { name: /^Porta 2 · Fila longa · atualizado às \d\d:\d\d$/ });
  await expect(pin).toHaveText(/Fila longa · \d\d:\d\d/);

  // US-60 D4: read again on the way back to the map, with no reload
  await button(participant, "Avisos").click();
  await button(gate, "Fechada").click();
  await expect(gate).toContainText(/Fechada · atualizado às \d\d:\d\d/);
  await button(participant, "Mapa").click();
  await expect(participant.getByRole("button", { name: /^Porta 2 · Fechada · atualizado às \d\d:\d\d$/ })).toBeVisible();
});

test("US-60 D4 · back on the map: one read from a staff view, and the full image is not downloaded twice",
  async ({ participant: page, event }) => {
    const maps = [];
    const images = [];
    for (const view of [page, event.admin.page]) view.on("request", request => {
      const { pathname, search } = new URL(request.url());
      if (request.method() !== "GET") return;
      if (pathname.endsWith("/map-versions/current")) maps.push(view);
      if (pathname.endsWith("/image") && !search) images.push(view);
    });
    let release;
    const held = new Promise(resolve => { release = resolve; });
    await page.route(url => url.pathname.endsWith("/image") && !url.search, async route => {
      await held;
      await route.continue();
    });
    await page.goto(event.url, { waitUntil: "domcontentloaded" });
    await visibleMap(page);
    await button(page, "Ampliar mapa").click();
    await expect.poll(() => images.length).toBe(1);
    const before = maps.length;
    await button(page, "Avisos").click();
    await button(page, "Mapa").click();
    await visibleMap(page);
    await page.waitForTimeout(1_000); // nothing else may start while the image downloads
    expect(maps.length).toBe(before);
    release();
    await expect(page.locator(".live-map-image img")).toHaveJSProperty("naturalWidth", 800);
    await expect.poll(() => maps.length).toBe(before + 1); // the status is read after it
    expect(images.length).toBe(1);

    const staff = event.admin.page;
    await staff.goto(event.url + "?view=broadcast", { waitUntil: "domcontentloaded" });
    await expect(staff.getByRole("heading", { name: "Avisos", level: 1 })).toBeVisible();
    maps.length = 0;
    await staff.getByLabel("Área do evento").selectOption("map");
    await visibleMap(staff);
    await staff.waitForTimeout(1_000);
    expect(maps.length).toBe(1);
  });

test("US-59 · the entrances tell a refusal from a map that is not there yet, and wait for the map", async ({ event }) => {
  const { page } = event.admin;
  const entrances = page.getByRole("region", { name: "Estado das entradas" });
  const noMap = entrances.getByText("Este evento ainda não tem mapa.");
  let status = 403;
  const current = "**/map-versions/current";
  await page.route(current, route => route.fulfill({ status, headers: { "access-control-allow-origin": "*" } }));
  await page.goto(event.url + "?view=field", { waitUntil: "domcontentloaded" });
  await expect(entrances.getByRole("alert")).toHaveText("Não tens permissão para esta operação.");
  await expect(noMap).toBeHidden();
  status = 404;
  await button(entrances, "Tentar novamente").click();
  await expect(noMap).toBeVisible();
  await page.unroute(current);
  await expect(noMap).toBeHidden({ timeout: 20_000 });
  await expect(entrances.getByRole("alert")).toHaveCount(0);
});
