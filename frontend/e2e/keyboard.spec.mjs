import { expect } from "@playwright/test";
import { test, button, join } from "./stack.mjs";

// NFR-25, the part axe cannot see: where the keyboard is after each step (#284). Every step is done with keys.
async function press(target, key = "Enter") {
  await target.focus();
  await target.press(key);
}
// Not openMap: it expects one pin, and desktop.spec.mjs adds another to the same event.
async function openMap(page, url) {
  await page.goto(url, { waitUntil: "domcontentloaded" });
  await expect(page.locator(".live-map-pin").first()).toBeVisible();
}
const phone = { width: 390, height: 844 };

test("NFR-25 · the venue map keeps the keyboard in place", async ({ participant: page, event }) => {
  await openMap(page, event.url);
  const point = page.locator(".point-list button").filter({ hasText: "Posto médico" });
  await press(point);
  await expect(page.getByRole("heading", { name: "Posto médico" })).toBeFocused();
  await press(button(page, "Ver pontos"));
  await expect(point).toBeFocused();

  const zoomIn = button(page, "Ampliar mapa");
  for (let i = 0; i < 9; i++) await press(zoomIn);
  await expect(zoomIn).toBeDisabled();
  await expect(zoomIn).toBeFocused();
});

test("NFR-25 · the sheet of a point on a phone takes the keyboard and gives it back", async ({ participant: page, event }) => {
  await page.setViewportSize(phone);
  await openMap(page, event.url);
  const pin = button(page, "Posto médico").and(page.locator(".live-map-pin"));
  const sheet = page.getByRole("dialog", { name: "Ponto de referência" });
  await press(pin);
  await expect(button(sheet, "Fechar detalhes")).toBeFocused();
  await page.keyboard.press("Escape");
  await expect(sheet).toBeHidden();
  await expect(pin).toBeFocused();
  await press(pin);
  await press(button(sheet, "Fechar detalhes"));
  await expect(pin).toBeFocused();
  await press(pin);
  await expect(sheet).toBeVisible();
  await page.mouse.click(195, 60); // outside the sheet
  await expect(sheet).toBeHidden();

  // From the list: the button that opened the sheet is gone when it closes
  const title = page.locator(".poi-details").getByRole("heading", { name: "Posto médico" });
  for (const close of [() => page.keyboard.press("Escape"), () => press(button(sheet, "Fechar detalhes"))]) {
    await press(button(page, "Ver pontos"));
    await press(page.locator(".point-list button").filter({ hasText: "Posto médico" }));
    await expect(button(sheet, "Fechar detalhes")).toBeFocused();
    await close();
    await expect(sheet).toBeHidden();
    await expect(title).toBeFocused();
  }
});

test("#284 · a long place name stays clear of the close button of the sheet", async ({ participant: page, event }) => {
  const name = "Posto de primeiros socorros da entrada norte do recinto";
  await event.admin.setup(event.path + "/map-versions/1/points-of-interest", { method: "POST", data: {
    type: "FirstAid", name, position: { x: 0.6, y: 0.6 },
  } });
  await page.setViewportSize(phone);
  await openMap(page, event.url);
  await press(page.locator(".point-list button").filter({ hasText: name }));
  const sheet = page.getByRole("dialog", { name: "Ponto de referência" });
  const title = await sheet.getByRole("heading", { name }).boundingBox();
  const close = await button(sheet, "Fechar detalhes").boundingBox();
  expect(title.x + title.width).toBeLessThanOrEqual(close.x);
});

test("NFR-25 · ask for help and follow it, and handle it in the control room, with the keyboard only",
  async ({ page, event }) => {
    // Not Rita: desktop.spec.mjs uses all five requests her account may send in ten minutes
    await join(page, event, "vera");
    await openMap(page, event.url);
    await press(button(page, "Pedir ajuda"));
    const dialog = page.getByRole("dialog");
    const text = dialog.getByRole("textbox");
    await text.focus();
    await page.keyboard.type("Pedido com o teclado");
    const map = dialog.getByRole("button", { name: "Marcar local no mapa do recinto" });
    await press(map);
    await expect(dialog.getByRole("status").filter({ hasText: "A 50 % da esquerda e 50 % do topo" })).toBeVisible();
    await press(map, "ArrowRight");
    await press(map, "ArrowRight");
    await expect(dialog.getByRole("status").filter({ hasText: "A 55 % da esquerda e 50 % do topo" })).toBeVisible();

    // A refused request: the keyboard stays in the form, next to the message
    const requests = "**/help-requests";
    await page.route(requests, route => route.request().method() === "POST" ? route.fulfill({ status: 503 }) : route.fallback());
    await press(button(dialog, "Enviar pedido"));
    await expect(dialog.getByRole("alert")).toBeVisible();
    await expect.poll(() => dialog.evaluate(form => form !== document.activeElement && form.contains(document.activeElement))).toBe(true);
    await page.unroute(requests);
    await press(button(dialog, "Reenviar"));
    await expect(dialog).toBeHidden();
    await expect(button(page, "Pedir ajuda")).toBeFocused();

    const detail = page.locator(".follow-card").filter({ hasText: "Pedido com o teclado" }).getByRole("button", { name: "Ver detalhe" });
    await press(detail);
    await press(button(page, "Fechar detalhe"));
    await expect(detail).toBeFocused();

    const staff = event.admin.page;
    await staff.goto(event.url + "?view=control", { waitUntil: "domcontentloaded" });
    const row = staff.locator(".request-list button").filter({ hasText: "Pedido com o teclado" });
    await press(row);
    await press(button(staff, "Marcar como visto"));
    await expect(staff.getByText("Pedido marcado como visto.")).toBeVisible();
    await expect(staff.getByRole("heading", { name: "Detalhe do pedido" })).toBeFocused();

    await staff.setViewportSize(phone);
    await staff.reload({ waitUntil: "domcontentloaded" });
    await press(row);
    await expect(button(staff, "Fechar detalhes")).toBeFocused();
    await staff.keyboard.press("Escape");
    await expect(row).toBeFocused();

    // A refused action on a short phone: the message is under the actions, and the keyboard and the screen go to it
    await staff.setViewportSize({ width: 390, height: 600 });
    await staff.route("**/close", route => route.request().method() === "POST"
      ? route.fulfill({ status: 409, headers: { "access-control-allow-origin": "*" } }) : route.fallback());
    staff.once("dialog", dialog => dialog.accept());
    await press(row);
    await press(button(staff, "Fechar pedido"));
    const refusal = staff.getByRole("dialog").getByRole("alert");
    await expect(refusal).toBeInViewport({ ratio: 1 });
    await expect.poll(() => refusal.evaluate(message => document.activeElement !== document.body
      && !document.activeElement.matches("dialog") && document.activeElement.contains(message))).toBe(true);
    await staff.unroute("**/close");
    await staff.setViewportSize({ width: 1280, height: 720 });
  });
