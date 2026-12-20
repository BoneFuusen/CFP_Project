import { defineConfig } from "@playwright/test";
export default defineConfig({
  testDir: "./tests",
  timeout: 160000,
  expect: { timeout: 15000 },
  use: {
    baseURL: process.env.BASE || "http://localhost:8080",
    viewport: { width: 1440, height: 900 },
  },
  reporter: "list",
});
