import { createId } from "@cadence/shared";
import { and, asc, eq, inArray, isNull } from "drizzle-orm";
import { Hono } from "hono";
import { z } from "zod";
import type { AppBindings } from "../app";
import { createDb } from "../db/client";
import { lists, sections } from "../db/schema";
import { requireAuth } from "../middleware/auth";
import { hasDuplicateIds } from "./lists";

const createSectionSchema = z.object({
  listId: z.string().min(1),
  name: z.string().trim().min(1).max(120)
});

const updateSectionSchema = z.object({
  name: z.string().trim().min(1).max(120)
});

const reorderSchema = z.object({
  listId: z.string().min(1),
  ids: z.array(z.string().min(1)).min(1)
});

export function sectionRoutes() {
  const app = new Hono<AppBindings>();

  app.use("*", requireAuth);

  app.get("/", async (context) => {
    const listId = context.req.query("listId");
    if (!listId) {
      return context.json({ error: "listId is required" }, 400);
    }

    const db = createDb(context.env.DB);
    const userId = context.get("userId");
    const list = await findUserList(db, userId, listId);
    if (!list) {
      return context.json({ error: "List not found" }, 404);
    }

    const rows = await db
      .select()
      .from(sections)
      .where(and(eq(sections.userId, userId), eq(sections.listId, listId)))
      .orderBy(asc(sections.sortOrder));

    return context.json({ sections: rows });
  });

  app.post("/", async (context) => {
    const parsed = createSectionSchema.safeParse(await context.req.json().catch(() => null));
    if (!parsed.success) {
      return context.json({ error: "Invalid section payload" }, 400);
    }

    const db = createDb(context.env.DB);
    const userId = context.get("userId");
    const list = await findUserList(db, userId, parsed.data.listId);
    if (!list) {
      return context.json({ error: "List not found" }, 404);
    }

    const now = new Date().toISOString();
    const id = createId("sec");
    await db.insert(sections).values({
      id,
      userId,
      listId: parsed.data.listId,
      name: parsed.data.name,
      sortOrder: Date.now(),
      createdAt: now,
      updatedAt: now
    });

    return context.json({ id }, 201);
  });

  app.patch("/:id", async (context) => {
    const parsed = updateSectionSchema.safeParse(await context.req.json().catch(() => null));
    if (!parsed.success) {
      return context.json({ error: "Invalid section payload" }, 400);
    }

    const db = createDb(context.env.DB);
    const section = await findUserSection(db, context.get("userId"), context.req.param("id"));
    if (!section) {
      return context.json({ error: "Section not found" }, 404);
    }

    await db
      .update(sections)
      .set({ name: parsed.data.name, updatedAt: new Date().toISOString() })
      .where(and(eq(sections.id, context.req.param("id")), eq(sections.userId, context.get("userId"))));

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

    const db = createDb(context.env.DB);
    const userId = context.get("userId");
    const list = await findUserList(db, userId, parsed.data.listId);
    if (!list) {
      return context.json({ error: "List not found" }, 404);
    }

    const existing = await db
      .select({ id: sections.id })
      .from(sections)
      .where(and(eq(sections.userId, userId), eq(sections.listId, parsed.data.listId), inArray(sections.id, parsed.data.ids)));

    if (existing.length !== new Set(parsed.data.ids).size) {
      return context.json({ error: "One or more sections do not belong to the current user" }, 400);
    }

    const now = new Date().toISOString();
    for (const item of normalizeSectionSortOrders(parsed.data.ids)) {
      await db
        .update(sections)
        .set({ sortOrder: item.sortOrder, updatedAt: now })
        .where(and(eq(sections.id, item.id), eq(sections.userId, userId), eq(sections.listId, parsed.data.listId)));
    }

    return context.json({ ok: true });
  });

  return app;
}

function normalizeSectionSortOrders(ids: string[]) {
  return ids.map((id, index) => ({ id, sortOrder: (index + 1) * 1000 }));
}

async function findUserList(db: ReturnType<typeof createDb>, userId: string, listId: string) {
  const rows = await db
    .select({ id: lists.id })
    .from(lists)
    .where(and(eq(lists.id, listId), eq(lists.userId, userId), isNull(lists.archivedAt)))
    .limit(1);

  return rows[0] ?? null;
}

async function findUserSection(db: ReturnType<typeof createDb>, userId: string, sectionId: string) {
  const rows = await db
    .select({ id: sections.id, listId: sections.listId })
    .from(sections)
    .innerJoin(lists, eq(lists.id, sections.listId))
    .where(and(eq(sections.id, sectionId), eq(sections.userId, userId), eq(lists.userId, userId), isNull(lists.archivedAt)))
    .limit(1);

  return rows[0] ?? null;
}
