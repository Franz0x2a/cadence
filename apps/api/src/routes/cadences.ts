import { Hono } from "hono";
import { isValidDateOnly } from "@cadence/shared";
import type { AppBindings } from "../app";
import { requireAuth } from "../middleware/auth";

export function cadenceRoutes() {
  const app = new Hono<AppBindings>();

  app.use("*", requireAuth);

  app.get("/:date", (context) => {
    const date = context.req.param("date");
    if (!isValidDateOnly(date)) {
      return context.json({ error: "Invalid cadence date" }, 400);
    }

    return context.json({ cadence: null, date });
  });

  app.put("/:date", async (context) => {
    const date = context.req.param("date");
    if (!isValidDateOnly(date)) {
      return context.json({ error: "Invalid cadence date" }, 400);
    }

    const body = await context.req.json().catch(() => undefined);
    if (!isRecord(body)) {
      return context.json({ error: "Invalid cadence payload" }, 400);
    }

    return context.json({
      cadence: {
        ...body,
        date
      }
    });
  });

  return app;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}
