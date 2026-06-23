import { beforeEach, describe, expect, it, vi } from "vitest";
import { createApp } from "../src/app";
import { validateImportPayload } from "../src/services/import-export-service";

vi.mock("../src/services/sessions", () => ({
  findSessionUserId: vi.fn(async () => "usr_1")
}));

const env = {
  DB: {} as D1Database,
  APP_TIMEZONE: "Asia/Shanghai",
  COOKIE_NAME: "sid",
  SESSION_SECRET: "secret"
};

beforeEach(() => {
  vi.clearAllMocks();
});

async function apiRequest(path: string, init: RequestInit = {}) {
  return createApp().request(
    path,
    {
      ...init,
      headers: {
        cookie: "sid=session-token",
        ...(init.headers ?? {}),
        ...(init.body === undefined ? {} : { "content-type": "application/json" })
      }
    },
    env
  );
}

describe("validateImportPayload", () => {
  it("accepts a version 1 export payload", () => {
    expect(
      validateImportPayload({
        version: 1,
        exportedAt: "2026-06-23T10:00:00.000Z",
        userId: "usr_1",
        data: {}
      })
    ).toBe(true);
  });

  it("rejects invalid payloads", () => {
    expect(validateImportPayload(null)).toBe(false);
    expect(validateImportPayload({ version: 2, exportedAt: "2026-06-23T10:00:00.000Z", userId: "usr_1" })).toBe(false);
    expect(validateImportPayload({ version: 1, exportedAt: 123, userId: "usr_1" })).toBe(false);
    expect(validateImportPayload({ version: 1, exportedAt: "2026-06-23T10:00:00.000Z", userId: "" })).toBe(false);
  });
});

describe("import/export routes", () => {
  it("returns a version 1 export payload for the authenticated user", async () => {
    const response = await apiRequest("/api/export");
    const body = await response.json();

    expect(response.status).toBe(200);
    expect(body).toEqual({
      version: 1,
      exportedAt: expect.any(String),
      userId: "usr_1",
      data: {}
    });
  });

  it("returns 400 for invalid import payloads", async () => {
    const response = await apiRequest("/api/import", {
      method: "POST",
      body: JSON.stringify({ version: 2 })
    });

    await expect(response.json()).resolves.toEqual({ error: "Invalid import payload" });
    expect(response.status).toBe(400);
  });

  it("returns 400 for invalid JSON import bodies", async () => {
    const response = await apiRequest("/api/import", {
      method: "POST",
      body: "{"
    });

    await expect(response.json()).resolves.toEqual({ error: "Invalid import payload" });
    expect(response.status).toBe(400);
  });

  it("returns ok for valid import payloads", async () => {
    const response = await apiRequest("/api/import", {
      method: "POST",
      body: JSON.stringify({
        version: 1,
        exportedAt: "2026-06-23T10:00:00.000Z",
        userId: "usr_1",
        data: {}
      })
    });

    await expect(response.json()).resolves.toEqual({ ok: true });
    expect(response.status).toBe(200);
  });
});
