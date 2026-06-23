import { Hono } from "hono";
import type { Env } from "./env";
import { authRoutes } from "./routes/auth";
import { cadenceRoutes } from "./routes/cadences";
import { calendarRoutes } from "./routes/calendar";
import { customFieldRoutes } from "./routes/custom-fields";
import { importExportRoutes } from "./routes/import-export";
import { listRoutes } from "./routes/lists";
import { sectionRoutes } from "./routes/sections";
import { tagRoutes } from "./routes/tags";
import { taskRoutes } from "./routes/tasks";

export type AppBindings = {
  Bindings: Env;
  Variables: {
    userId: string;
  };
};

export function createApp() {
  const app = new Hono<AppBindings>();

  app.get("/api/health", (context) => {
    return context.json({ ok: true });
  });

  app.route("/api/auth", authRoutes());
  app.route("/api/lists", listRoutes());
  app.route("/api/sections", sectionRoutes());
  app.route("/api/tags", tagRoutes());
  app.route("/api/custom-fields", customFieldRoutes());
  app.route("/api/tasks", taskRoutes());
  app.route("/api/cadences", cadenceRoutes());
  app.route("/api/calendar", calendarRoutes());
  app.route("/api", importExportRoutes());

  return app;
}
