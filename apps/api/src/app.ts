import { Hono } from "hono";
import type { Env } from "./env";
import { authRoutes } from "./routes/auth";
import { customFieldRoutes } from "./routes/custom-fields";
import { listRoutes } from "./routes/lists";
import { sectionRoutes } from "./routes/sections";
import { tagRoutes } from "./routes/tags";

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

  return app;
}
