import { Hono } from "hono";
import type { AppBindings } from "../app";
import { requireAuth } from "../middleware/auth";

export function calendarRoutes() {
  const app = new Hono<AppBindings>();

  app.use("*", requireAuth);

  app.get("/month", (context) => {
    const month = context.req.query("month");
    if (!isValidMonth(month)) {
      return context.json({ error: "Invalid month" }, 400);
    }

    return context.json({ month, days: [] });
  });

  return app;
}

function isValidMonth(month: string | undefined): month is string {
  if (!month) {
    return false;
  }

  const match = /^(\d{4})-(\d{2})$/.exec(month);
  if (!match) {
    return false;
  }

  const monthNumber = Number(match[2]);
  return monthNumber >= 1 && monthNumber <= 12;
}
