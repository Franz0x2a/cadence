import { createId } from "@cadence/shared";
import { and, asc, eq } from "drizzle-orm";
import { Hono } from "hono";
import { z } from "zod";
import type { AppBindings } from "../app";
import { createDb } from "../db/client";
import { tags, taskTags } from "../db/schema";
import { requireAuth } from "../middleware/auth";

const tagSchema = z.object({
  name: z.string().trim().min(1).max(80),
  color: z.string().max(40).nullable().optional()
});

export function tagRoutes() {
  const app = new Hono<AppBindings>();

  app.use("*", requireAuth);

  app.get("/", async (context) => {
    const rows = await createDb(context.env.DB)
      .select()
      .from(tags)
      .where(eq(tags.userId, context.get("userId")))
      .orderBy(asc(tags.name));

    return context.json({ tags: rows });
  });

  app.post("/", async (context) => {
    const parsed = tagSchema.safeParse(await context.req.json().catch(() => null));
    if (!parsed.success) {
      return context.json({ error: "Invalid tag payload" }, 400);
    }

    const id = createId("tag");
    await createDb(context.env.DB).insert(tags).values({
      id,
      userId: context.get("userId"),
      name: parsed.data.name,
      color: parsed.data.color ?? null
    });

    return context.json({ id }, 201);
  });

  app.patch("/:id", async (context) => {
    const parsed = tagSchema.safeParse(await context.req.json().catch(() => null));
    if (!parsed.success) {
      return context.json({ error: "Invalid tag payload" }, 400);
    }

    const db = createDb(context.env.DB);
    const tag = await findUserTag(db, context.get("userId"), context.req.param("id"));
    if (!tag) {
      return context.json({ error: "Tag not found" }, 404);
    }

    await db
      .update(tags)
      .set({ name: parsed.data.name, color: parsed.data.color ?? null })
      .where(and(eq(tags.id, tag.id), eq(tags.userId, context.get("userId"))));

    return context.json({ ok: true });
  });

  app.delete("/:id", async (context) => {
    const db = createDb(context.env.DB);
    const tag = await findUserTag(db, context.get("userId"), context.req.param("id"));
    if (!tag) {
      return context.json({ error: "Tag not found" }, 404);
    }

    const references = await db
      .select({ tagId: taskTags.tagId })
      .from(taskTags)
      .where(eq(taskTags.tagId, tag.id))
      .limit(1);
    if (references.length > 0) {
      return context.json({ error: "Tag is in use" }, 409);
    }

    await db.delete(tags).where(and(eq(tags.id, tag.id), eq(tags.userId, context.get("userId"))));

    return context.json({ ok: true });
  });

  return app;
}

async function findUserTag(db: ReturnType<typeof createDb>, userId: string, tagId: string) {
  const rows = await db.select({ id: tags.id }).from(tags).where(and(eq(tags.id, tagId), eq(tags.userId, userId))).limit(1);
  return rows[0] ?? null;
}
