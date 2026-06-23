import { Hono } from "hono";
import type { Env } from "./env";
import { authRoutes } from "./routes/auth";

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

  return app;
}
