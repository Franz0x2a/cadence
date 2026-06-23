import { Hono } from "hono";
import { deleteCookie, getCookie, setCookie } from "hono/cookie";
import { z } from "zod";
import type { AppBindings } from "../app";
import { requireAuth } from "../middleware/auth";
import { getUserDtoById, loginWithPassword } from "../services/auth-service";
import { deleteSession } from "../services/sessions";

const loginSchema = z.object({
  email: z.string().email(),
  password: z.string().min(1)
});

export function authRoutes() {
  const app = new Hono<AppBindings>();

  app.post("/login", async (context) => {
    const payload = loginSchema.safeParse(await context.req.json().catch(() => null));

    if (!payload.success) {
      return context.json({ error: "Invalid login payload" }, 400);
    }

    const result = await loginWithPassword(context.env, payload.data.email, payload.data.password);
    if (!result) {
      return context.json({ error: "Invalid email or password" }, 401);
    }

    setCookie(context, context.env.COOKIE_NAME, result.session.token, {
      httpOnly: true,
      secure: shouldUseSecureCookie(context.req.url),
      sameSite: "Lax",
      path: "/",
      expires: new Date(result.session.expiresAt)
    });

    return context.json({ user: result.user });
  });

  app.post("/logout", async (context) => {
    const token = getCookie(context, context.env.COOKIE_NAME);
    if (token) {
      await deleteSession(context.env, token);
    }

    deleteCookie(context, context.env.COOKIE_NAME, {
      path: "/",
      secure: shouldUseSecureCookie(context.req.url),
      sameSite: "Lax"
    });
    return context.json({ ok: true });
  });

  app.get("/me", requireAuth, async (context) => {
    const user = await getUserDtoById(context.env, context.get("userId"));
    if (!user) {
      return context.json({ error: "Unauthorized" }, 401);
    }

    return context.json({ user });
  });

  return app;
}

export function shouldUseSecureCookie(requestUrl: string): boolean {
  const url = new URL(requestUrl);
  const isLocalHttp = url.protocol === "http:" && (url.hostname === "localhost" || url.hostname === "127.0.0.1");

  return !isLocalHttp;
}
