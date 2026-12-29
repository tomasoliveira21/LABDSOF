import { test as base, expect } from "@playwright/test";
import { readFileSync } from "node:fs";
import { parseEnv } from "node:util";
import { randomUUID } from "node:crypto";

// Only the disposable Compose test stack. Never send demo credentials to a configurable origin.
const env = parseEnv(readFileSync(new URL("../../infra/.env.example", import.meta.url), "utf8"));
export const web = `http://localhost:${env.WEB_PORT}`;
const api = `http://localhost:${env.GATEWAY_PORT}/api/v1`;
export const wiremock = `http://127.0.0.1:${env.WIREMOCK_PORT}/__admin/mappings`;

export async function signIn(page, email) {
  await page.goto(web + "/eventos", { waitUntil: "domcontentloaded" });
  await page.getByRole("button", { name: "Iniciar sessão" }).click();
  await page.waitForURL(guide => guide.origin === `http://localhost:${env.KEYCLOAK_PORT}`);
  await page.locator('[name="username"]').fill(email);
  await page.locator('[name="password"]').fill(env.FAROL_DEMO_PASSWORD);
  const me = page.waitForResponse(response => response.url() === api + "/me" && response.request().method() === "GET" && response.status() === 200);
  await page.locator('#kc-form-login [type="submit"]').click();
  const response = await me;
  const { userId } = await response.json();
  const authorization = await response.request().headerValue("authorization");

  // Mutate only through the public gateway. A 404/403 can precede a projection
  // on a second service, so only retry those explicit refusals during setup.
  async function setup(path, options = {}) {
    let result;
    await expect.poll(async () => {
      result = await page.request.fetch(api + path, { ...options, headers: { authorization } });
      return [403, 404].includes(result.status());
    }, { timeout: 45_000, message: `Waiting for projection: ${path}` }).toBe(false);
    expect(result.ok(), `${path} returned ${result.status()}`).toBe(true);
    return result;
  }
  return { page, setup, userId };
}

async function makeEvent(browser) {
  const platform = await signIn(await (await browser.newContext()).newPage(), env.FAROL_BOOTSTRAP_FAROL_ADMIN_EMAIL);
  const admin = await signIn(await (await browser.newContext()).newPage(), "miguel@farol.test");
  const date = offset => new Date(Date.now() + offset * 86400000).toISOString().slice(0, 10);
  const created = await platform.setup("/events", { method: "POST", data: {
    name: `NFR ${randomUUID().slice(0, 8)}`, organiserName: "Farol CI", dates: { start: date(0), end: date(1) },
  } });
  const { eventId } = await created.json();
  const path = `/events/${eventId}`;
  await platform.setup(path + "/members", { method: "POST", data: { userId: admin.userId, role: "EventAdmin" } });
  await platform.page.context().close();

  // Render the repository's venue illustration at its native size and upload it
  // through Events, including its PNG conversion and versioned image endpoint.
  const png = await admin.page.evaluate(async () => {
    const image = new Image();
    image.src = "/assets/recinto.svg";
    await image.decode();
    const canvas = document.createElement("canvas");
    canvas.width = 800;
    canvas.height = 470;
    canvas.getContext("2d").drawImage(image, 0, 0, 800, 470);
    return canvas.toDataURL().split(",")[1];
  });
  await admin.setup(path + "/map-versions", { method: "POST", multipart: {
    file: { name: "recinto.png", mimeType: "image/png", buffer: Buffer.from(png, "base64") },
  } });
  await admin.setup(path + "/map-versions/1/points-of-interest", { method: "POST", data: {
    type: "FirstAid", name: "Posto médico", position: { x: 0.25, y: 0.5 },
  } });
  await admin.setup(path + "/publish", { method: "POST" });
  const { venueCode } = await (await admin.setup(path + "/check-ins/venue-code")).json();
  await admin.setup(path + "/transport-options", { method: "POST", data: { mode: "ExternalBus", externalRoute: "500" } });
  await admin.setup(path + "/transport-options", { method: "POST", data: { mode: "Shuttle", name: "Trindade" } });
  return { admin, path, url: web + path, qr: web + path + "#check-in=" + venueCode };
}

export async function join(page, event, name = "rita") {
  const participant = await signIn(page, name + "@farol.test");
  await participant.setup(event.path + "/members/me", { method: "POST" });
  await participant.setup(event.path);
  await participant.setup(event.path + "/help-requests?mine=true");
}

export const test = base.extend({
  event: [async ({ browser }, use) => {
    const event = await makeEvent(browser);
    try { await use(event); } finally { await event.admin.page.context().close(); }
  }, { scope: "worker", timeout: 120_000 }],
  participant: async ({ page, event }, use) => {
    await join(page, event);
    await use(page);
  },
});

export const button = (page, name) => page.getByRole("button", { name, exact: true });

export async function openMap(page, url) {
  await page.goto(url, { waitUntil: "domcontentloaded" });
  await expect(page.getByAltText("Mapa do recinto")).toBeVisible();
  await expect(page.locator(".live-map-pin")).toHaveAccessibleName("Posto médico");
}
