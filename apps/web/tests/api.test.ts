import { afterEach, describe, expect, it, vi } from "vitest";
import { apiFetch } from "../src/lib/api";
import type { ApiError } from "../src/lib/api";
import { fetchTasks } from "../src/lib/tasks";

describe("apiFetch", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("serializes JSON object bodies and includes credentials", async () => {
    const fetchMock = vi.spyOn(window, "fetch").mockResolvedValue(
      new Response(JSON.stringify({ ok: true }), {
        status: 200,
        headers: { "Content-Type": "application/json" }
      })
    );

    await apiFetch("/api/messages", {
      method: "POST",
      body: { subject: "Hello" }
    });

    const call = fetchMock.mock.calls[0];
    expect(call).toBeDefined();
    const init = call?.[1];
    const headers = new Headers(init?.headers);

    expect(init?.body).toBe(JSON.stringify({ subject: "Hello" }));
    expect(headers.get("Content-Type")).toBe("application/json");
    expect(init?.credentials).toBe("include");
  });

  it("passes ArrayBuffer bodies through without setting JSON content type", async () => {
    const body = new ArrayBuffer(8);
    const fetchMock = vi.spyOn(window, "fetch").mockResolvedValue(new Response(null, { status: 204 }));

    await apiFetch("/api/uploads", {
      method: "POST",
      body
    });

    const call = fetchMock.mock.calls[0];
    expect(call).toBeDefined();
    const init = call?.[1];
    const headers = new Headers(init?.headers);

    expect(init?.body).toBe(body);
    expect(headers.has("Content-Type")).toBe(false);
  });

  it("throws ApiError with API error message and status", async () => {
    vi.spyOn(window, "fetch").mockResolvedValue(
      new Response(JSON.stringify({ error: "Invalid token" }), {
        status: 401,
        headers: { "Content-Type": "application/json" }
      })
    );

    await expect(apiFetch("/api/session")).rejects.toMatchObject({
      name: "ApiError",
      message: "Invalid token",
      status: 401
    } satisfies Partial<ApiError>);
  });

  it("returns null for 204 responses", async () => {
    vi.spyOn(window, "fetch").mockResolvedValue(new Response(null, { status: 204 }));

    await expect(apiFetch("/api/messages")).resolves.toBeNull();
  });

  it("passes FormData bodies through without setting JSON content type", async () => {
    const body = new FormData();
    body.set("attachment", new Blob(["file"]));
    const fetchMock = vi.spyOn(window, "fetch").mockResolvedValue(new Response(null, { status: 204 }));

    await apiFetch("/api/uploads", {
      method: "POST",
      body
    });

    const call = fetchMock.mock.calls[0];
    expect(call).toBeDefined();
    const init = call?.[1];
    const headers = new Headers(init?.headers);

    expect(init?.body).toBe(body);
    expect(headers.has("Content-Type")).toBe(false);
  });
});

describe("fetchTasks", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("rejects task responses that do not contain a tasks array", async () => {
    vi.spyOn(window, "fetch").mockResolvedValue(
      new Response("<!doctype html>", {
        status: 200,
        headers: { "Content-Type": "text/html" }
      })
    );

    await expect(fetchTasks({ view: "inbox" })).rejects.toThrow("任务响应格式无效");
  });
});
