import { expect } from "@playwright/test";
import { test, button, openMap } from "./stack.mjs";

test("NFR-32 · participant pages on phone-width WebKit", async ({ participant: page, event }) => {
  await openMap(page, event.url);
  const fits = async () => {
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  };
  await fits();
  const map = page.locator(".map-panel .live-map-image img");
  await expect(map).toHaveJSProperty("naturalWidth", 400);
  await button(page, "Ampliar mapa").tap();
  await expect(map).toHaveJSProperty("naturalWidth", 800);
  await expect(button(page, "Reduzir mapa")).toBeEnabled();
  await button(page, "Pedir ajuda").tap();
  await expect(page.locator("dialog .live-map-image img")).toHaveJSProperty("naturalWidth", 800);
  await page.locator("dialog .live-map-pick").tap();
  await expect(page.getByText("Localização assinalada.")).toBeVisible();
  await fits();
  await button(page, "Fechar pedido de ajuda").tap();
  for (const [tab, heading] of [["Avisos", "Avisos"], ["Transportes", "Transportes"], ["Pedidos", "Os meus pedidos"]]) {
    await button(page, tab).tap();
    await expect(page.getByRole("heading", { name: heading, exact: true })).toBeVisible();
    if (tab === "Avisos") await expect(page.getByText("Sem avisos ativos")).toBeVisible();
    if (tab === "Transportes") await expect(page.locator(".shuttle-status")).toBeVisible();
    if (tab === "Pedidos") await expect(page.getByText("Ainda não enviaste pedidos")).toBeVisible();
    await fits();
  }
});

test("US-22 AC-1 AC-2 · filter the map by type of place", async ({ participant: page, event }) => {
  await openMap(page, event.url);
  const pins = page.locator(".live-map-pin");
  const message = page.getByText("Este mapa não tem nenhum ponto do tipo «WC».");
  await button(page, "WC").tap();
  await expect(message).toBeVisible();
  await expect(pins).toHaveCount(0);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  await button(page, "Primeiros socorros").tap();
  await expect(message).toBeHidden();
  await expect(pins).toHaveCount(1);
  await expect(pins).toHaveAccessibleName("Posto médico");
});
