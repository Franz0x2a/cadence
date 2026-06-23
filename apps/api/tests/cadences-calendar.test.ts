import { beforeEach, describe, expect, it, vi } from "vitest";
import { createApp } from "../src/app";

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

describe("cadence routes", () => {
  it("returns an empty cadence shell for a date", async () => {
    const response = await apiRequest("/api/cadences/2026-06-23");

    await expect(response.json()).resolves.toEqual({
      cadence: null,
      date: "2026-06-23"
    });
    expect(response.status).toBe(200);
  });

  it("returns the submitted cadence shell for valid JSON", async () => {
    const response = await apiRequest("/api/cadences/2026-06-23", {
      method: "PUT",
      body: JSON.stringify({
        focus: "Finish MVP shell",
        energy: "medium"
      })
    });

    await expect(response.json()).resolves.toEqual({
      cadence: {
        date: "2026-06-23",
        focus: "Finish MVP shell",
        energy: "medium"
      }
    });
    expect(response.status).toBe(200);
  });

  it("returns 400 for invalid JSON cadence payloads", async () => {
    const response = await apiRequest("/api/cadences/2026-06-23", {
      method: "PUT",
      body: "{"
    });

    await expect(response.json()).resolves.toEqual({ error: "Invalid cadence payload" });
    expect(response.status).toBe(400);
  });
});

describe("calendar routes", () => {
  it("returns an empty month shell for a valid month", async () => {
    const response = await apiRequest("/api/calendar/month?month=2026-06");

    await expect(response.json()).resolves.toEqual({
      month: "2026-06",
      days: []
    });
    expect(response.status).toBe(200);
  });

  it.each(["", "?month=2026-6", "?month=2026-13", "?month=bad"])("returns 400 for invalid month query %s", async (query) => {
    const response = await apiRequest(`/api/calendar/month${query}`);

    await expect(response.json()).resolves.toEqual({ error: "Invalid month" });
    expect(response.status).toBe(400);
  });
});
