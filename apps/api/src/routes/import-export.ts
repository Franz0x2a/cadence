import { Hono } from "hono";
import type { AppBindings } from "../app";
import { requireAuth } from "../middleware/auth";
import { exportUserData, validateImportPayload } from "../services/import-export-service";

export function importExportRoutes() {
  const app = new Hono<AppBindings>();

  app.use("*", requireAuth);

  app.get("/export", (context) => {
    return context.json(exportUserData(context.env, context.get("userId")));
  });

  app.post("/import", async (context) => {
    const payload = await context.req.json().catch(() => null);
    if (!validateImportPayload(payload)) {
      return context.json({ error: "Invalid import payload" }, 400);
    }

    return context.json({ ok: true });
  });

  return app;
}
