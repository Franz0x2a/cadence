import type { Context } from "hono";

export function jsonError(context: Context, message: string, status: 400 | 401 | 403 | 404 | 500) {
  return context.json({ error: message }, status);
}
