import { getCookie } from "hono/cookie";
import type { MiddlewareHandler } from "hono";
import type { AppBindings } from "../app";
import { findSessionUserId } from "../services/sessions";

export const requireAuth: MiddlewareHandler<AppBindings> = async (context, next) => {
  const token = getCookie(context, context.env.COOKIE_NAME);

  if (!token) {
    return context.json({ error: "Unauthorized" }, 401);
  }

  const userId = await findSessionUserId(context.env, token);
  if (!userId) {
    return context.json({ error: "Unauthorized" }, 401);
  }

  context.set("userId", userId);
  await next();
};
