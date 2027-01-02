import { defineConfig, devices } from "@playwright/test";

export default defineConfig({
  testDir: "./e2e",
  workers: 1,
  retries: 0,
  timeout: 120_000,
  expect: { timeout: 15_000 },
  reporter: "line",
  use: { actionTimeout: 15_000, navigationTimeout: 30_000 },
  projects: [
    { name: "chromium", testMatch: ["desktop.spec.mjs", "keyboard.spec.mjs"], use: { browserName: "chromium" } },
    { name: "webkit", testMatch: "phone.spec.mjs", use: { ...devices["iPhone 13"], browserName: "webkit" } },
  ],
});
