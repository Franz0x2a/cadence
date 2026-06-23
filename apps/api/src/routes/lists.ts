import { createId } from "@cadence/shared";
import { and, asc, eq, inArray, isNull } from "drizzle-orm";
import { Hono } from "hono";
import { z } from "zod";
import type { AppBindings } from "../app";
import { createDb } from "../db/client";
import { lists } from "../db/schema";
import { requireAuth } from "../middleware/auth";

const createListSchema = z.object({
  name: z.string().trim().min(1).max(120),
  color: z.string().max(40).nullable().optional()
});

const updateListSchema = createListSchema.partial().refine((value) => value.name !== undefined || value.color !== undefined, {
  message: "At least one field is required"
});

const reorderSchema = z.object({
  ids: z.array(z.string().min(1)).min(1)
});

export function normalizeSortOrders(ids: string[]) {
  return ids.map((id, index) => ({ id, sortOrder: (index + 1) * 1000 }));
}

export function hasDuplicateIds(ids: string[]): boolean {
  return ids.length !== new Set(ids).size;
}

export function listRoutes() {
  const app = new Hono<AppBindings>();

  app.use("*", requireAuth);

  app.get("/", async (context) => {
    const db = createDb(context.env.DB);
    const userId = context.get("userId");
    const rows = await db
      .select()
      .from(lists)
      .where(and(eq(lists.userId, userId), isNull(lists.archivedAt)))
      .orderBy(asc(lists.sortOrder));

    return context.json({ lists: rows });
  });

  app.post("/", async (context) => {
    const parsed = createListSchema.safeParse(await context.req.json().catch(() => null));
    if (!parsed.success) {
      return context.json({ error: "Invalid list payload" }, 400);
    }

    const now = new Date().toISOString();
    const db = createDb(context.env.DB);
    const userId = context.get("userId");
    const id = createId("list");

    await db.insert(lists).values({
      id,
      userId,
      name: parsed.data.name,
      color: parsed.data.color ?? null,
      sortOrder: Date.now(),
      archivedAt: null,
      createdAt: now,
      updatedAt: now
    });

    return context.json({ id }, 201);
  });

  app.patch("/:id", async (context) => {
    const parsed = updateListSchema.safeParse(await context.req.json().catch(() => null));
    if (!parsed.success) {
      return context.json({ error: "Invalid list payload" }, 400);
    }

    const updates: Partial<typeof lists.$inferInsert> = {
      updatedAt: new Date().toISOString()
    };
    if (parsed.data.name !== undefined) {
      updates.name = parsed.data.name;
    }
    if (parsed.data.color !== undefined) {
      updates.color = parsed.data.color;
    }

    const db = createDb(context.env.DB);
    const userId = context.get("userId");
    const list = await findUserList(db, userId, context.req.param("id"));
    if (!list) {
      return context.json({ error: "List not found" }, 404);
    }

    await db
      .update(lists)
      .set(updates)
      .where(and(eq(lists.id, context.req.param("id")), eq(lists.userId, userId), isNull(lists.archivedAt)));

    return context.json({ ok: true });
  });

  app.delete("/:id", async (context) => {
    const now = new Date().toISOString();
    const db = createDb(context.env.DB);
    const userId = context.get("userId");
    const list = await findUserList(db, userId, context.req.param("id"));
    if (!list) {
      return context.json({ error: "List not found" }, 404);
    }

    await db
      .update(lists)
      .set({ archivedAt: now, updatedAt: now })
      .where(and(eq(lists.id, context.req.param("id")), eq(lists.userId, userId), isNull(lists.archivedAt)));

    return context.json({ ok: true });
  });

  app.post("/reorder", async (context) => {
    const parsed = reorderSchema.safeParse(await context.req.json().catch(() => null));
    if (!parsed.success) {
      return context.json({ error: "Invalid reorder payload" }, 400);
    }
    if (hasDuplicateIds(parsed.data.ids)) {
      return context.json({ error: "Duplicate ids are not allowed" }, 400);
    }

    const userId = context.get("userId");
    const db = createDb(context.env.DB);
    const existing = await db
      .select({ id: lists.id })
      .from(lists)
      .where(and(eq(lists.userId, userId), isNull(lists.archivedAt), inArray(lists.id, parsed.data.ids)));

    if (existing.length !== new Set(parsed.data.ids).size) {
      return context.json({ error: "One or more lists do not belong to the current user" }, 400);
    }

    const now = new Date().toISOString();
    for (const item of normalizeSortOrders(parsed.data.ids)) {
      await db
        .update(lists)
        .set({ sortOrder: item.sortOrder, updatedAt: now })
        .where(and(eq(lists.id, item.id), eq(lists.userId, userId), isNull(lists.archivedAt)));
    }

    return context.json({ ok: true });
  });

  return app;
}

async function findUserList(db: ReturnType<typeof createDb>, userId: string, listId: string) {
  const rows = await db
    .select({ id: lists.id })
    .from(lists)
    .where(and(eq(lists.id, listId), eq(lists.userId, userId), isNull(lists.archivedAt)))
    .limit(1);

  return rows[0] ?? null;
}
