import { createId, customFieldTypeSchema } from "@cadence/shared";
import { and, asc, eq, isNull } from "drizzle-orm";
import { Hono } from "hono";
import { z } from "zod";
import type { AppBindings } from "../app";
import { createDb } from "../db/client";
import { customFieldDefinitions, customFieldValues, lists } from "../db/schema";
import { requireAuth } from "../middleware/auth";

const createCustomFieldSchema = z.object({
  listId: z.string().min(1),
  name: z.string().trim().min(1).max(80),
  type: customFieldTypeSchema,
  options: z.array(z.string().trim().min(1).max(80)).optional()
});

const updateCustomFieldSchema = createCustomFieldSchema.omit({ listId: true });

type CustomFieldType = z.infer<typeof customFieldTypeSchema>;

export function normalizeCustomFieldOptions(input: { type: CustomFieldType; options?: string[] | undefined }):
  | { success: true; optionsJson: string | null }
  | { success: false; error: string } {
  if (input.type !== "single_select") {
    if (input.options !== undefined && input.options.length > 0) {
      return { success: false, error: "Only single_select custom fields can define options" };
    }

    return { success: true, optionsJson: null };
  }

  if (!input.options || input.options.length === 0) {
    return { success: false, error: "single_select custom fields require at least one option" };
  }

  return { success: true, optionsJson: JSON.stringify(input.options) };
}

export function canChangeCustomFieldType(input: { currentType: CustomFieldType; nextType: CustomFieldType; hasValues: boolean }):
  | { success: true }
  | { success: false; error: string } {
  if (input.hasValues && input.currentType !== input.nextType) {
    return { success: false, error: "Custom field type cannot be changed while values exist" };
  }

  return { success: true };
}

export function customFieldRoutes() {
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
      .from(customFieldDefinitions)
      .where(and(eq(customFieldDefinitions.userId, userId), eq(customFieldDefinitions.listId, listId)))
      .orderBy(asc(customFieldDefinitions.sortOrder));

    return context.json({ customFields: rows });
  });

  app.post("/", async (context) => {
    const parsed = createCustomFieldSchema.safeParse(await context.req.json().catch(() => null));
    if (!parsed.success) {
      return context.json({ error: "Invalid custom field payload" }, 400);
    }

    const db = createDb(context.env.DB);
    const userId = context.get("userId");
    const list = await findUserList(db, userId, parsed.data.listId);
    if (!list) {
      return context.json({ error: "List not found" }, 404);
    }
    const options = normalizeCustomFieldOptions({ type: parsed.data.type, options: parsed.data.options });
    if (!options.success) {
      return context.json({ error: options.error }, 400);
    }

    const now = new Date().toISOString();
    const id = createId("field");
    await db.insert(customFieldDefinitions).values({
      id,
      userId,
      listId: parsed.data.listId,
      name: parsed.data.name,
      type: parsed.data.type,
      optionsJson: options.optionsJson,
      sortOrder: Date.now(),
      createdAt: now,
      updatedAt: now
    });

    return context.json({ id }, 201);
  });

  app.patch("/:id", async (context) => {
    const parsed = updateCustomFieldSchema.safeParse(await context.req.json().catch(() => null));
    if (!parsed.success) {
      return context.json({ error: "Invalid custom field payload" }, 400);
    }

    const db = createDb(context.env.DB);
    const field = await findUserCustomField(db, context.get("userId"), context.req.param("id"));
    if (!field) {
      return context.json({ error: "Custom field not found" }, 404);
    }
    const options = normalizeCustomFieldOptions({ type: parsed.data.type, options: parsed.data.options });
    if (!options.success) {
      return context.json({ error: options.error }, 400);
    }
    const hasValues = await hasCustomFieldValues(db, field.id);
    const typeChange = canChangeCustomFieldType({ currentType: field.type as CustomFieldType, nextType: parsed.data.type, hasValues });
    if (!typeChange.success) {
      return context.json({ error: typeChange.error }, 409);
    }

    await db
      .update(customFieldDefinitions)
      .set({
        name: parsed.data.name,
        type: parsed.data.type,
        optionsJson: options.optionsJson,
        updatedAt: new Date().toISOString()
      })
      .where(and(eq(customFieldDefinitions.id, context.req.param("id")), eq(customFieldDefinitions.userId, context.get("userId"))));

    return context.json({ ok: true });
  });

  app.delete("/:id", async (context) => {
    const db = createDb(context.env.DB);
    const field = await findUserCustomField(db, context.get("userId"), context.req.param("id"));
    if (!field) {
      return context.json({ error: "Custom field not found" }, 404);
    }

    const references = await db
      .select({ fieldId: customFieldValues.fieldId })
      .from(customFieldValues)
      .where(eq(customFieldValues.fieldId, field.id))
      .limit(1);
    if (references.length > 0) {
      return context.json({ error: "Custom field is in use" }, 409);
    }

    await db
      .delete(customFieldDefinitions)
      .where(and(eq(customFieldDefinitions.id, field.id), eq(customFieldDefinitions.userId, context.get("userId"))));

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

async function findUserCustomField(db: ReturnType<typeof createDb>, userId: string, fieldId: string) {
  const rows = await db
    .select({ id: customFieldDefinitions.id, type: customFieldDefinitions.type, listId: customFieldDefinitions.listId })
    .from(customFieldDefinitions)
    .innerJoin(lists, eq(lists.id, customFieldDefinitions.listId))
    .where(
      and(
        eq(customFieldDefinitions.id, fieldId),
        eq(customFieldDefinitions.userId, userId),
        eq(lists.userId, userId),
        isNull(lists.archivedAt)
      )
    )
    .limit(1);

  return rows[0] ?? null;
}

async function hasCustomFieldValues(db: ReturnType<typeof createDb>, fieldId: string): Promise<boolean> {
  const rows = await db.select({ fieldId: customFieldValues.fieldId }).from(customFieldValues).where(eq(customFieldValues.fieldId, fieldId)).limit(1);
  return rows.length > 0;
}
