import { Hono } from "hono";
import type { AppBindings } from "../app";
import { requireAuth } from "../middleware/auth";

export function cadenceRoutes() {
  const app = new Hono<AppBindings>();

  app.use("*", requireAuth);

  app.get("/:date", (context) => {
    const date = context.req.param("date");

    return context.json({ cadence: null, date });
  });

  app.put("/:date", async (context) => {
    const body = await context.req.json().catch(() => undefined);
    if (body === undefined) {
      return context.json({ error: "Invalid cadence payload" }, 400);
    }

    const payload = isRecord(body) ? body : {};
    return context.json({
      cadence: {
        date: context.req.param("date"),
        ...payload
      }
    });
  });

  return app;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}
