import { Hono } from "hono";
import type { AppBindings } from "../app";
import { requireAuth } from "../middleware/auth";
import { exportUserData, importUserData, validateImportPayload } from "../services/import-export-service";

export function importExportRoutes() {
  const app = new Hono<AppBindings>();

  app.use("*", requireAuth);

  app.get("/export", async (context) => {
    return context.json(await exportUserData(context.env, context.get("userId")));
  });

  app.post("/import", async (context) => {
    let body: unknown;
    try {
      body = await context.req.json();
    } catch {
      return context.json({ error: "Invalid import payload" }, 400);
    }

    if (!isImportRequest(body)) {
      return context.json({ error: "Import overwrite confirmation is required" }, 400);
    }
    if (!validateImportPayload(body.payload)) {
      return context.json({ error: "Invalid import payload" }, 400);
    }

    const result = await importUserData(context.env, context.get("userId"), body.payload);
    return context.json({ ok: true, summary: result.summary });
  });

  return app;
}

function isImportRequest(value: unknown): value is { overwrite: true; payload: unknown } {
  return value !== null && typeof value === "object" && !Array.isArray(value) && (value as { overwrite?: unknown }).overwrite === true;
}
