import { createId, isValidDateOnly } from "@cadence/shared";
import { and, eq } from "drizzle-orm";
import { Hono } from "hono";
import type { AppBindings } from "../app";
import { createDb } from "../db/client";
import { dailyCadences } from "../db/schema";
import { requireAuth } from "../middleware/auth";

type CadencePayload = {
  focusText?: string | null;
  energyLevel?: number | null;
  mood?: string | null;
  reviewText?: string | null;
};

const cadencePayloadFields = new Set(["focusText", "energyLevel", "mood", "reviewText"]);

export function cadenceRoutes() {
  const app = new Hono<AppBindings>();

  app.use("*", requireAuth);

  app.get("/:date", async (context) => {
    const date = context.req.param("date");
    if (!isValidDateOnly(date)) {
      return context.json({ error: "Invalid cadence date" }, 400);
    }

    const db = createDb(context.env.DB);
    const rows = await db
      .select()
      .from(dailyCadences)
      .where(and(eq(dailyCadences.userId, context.get("userId")), eq(dailyCadences.date, date)))
      .limit(1);

    return context.json({ cadence: rows[0] ?? null, date });
  });

  app.put("/:date", async (context) => {
    const date = context.req.param("date");
    if (!isValidDateOnly(date)) {
      return context.json({ error: "Invalid cadence date" }, 400);
    }

    const body = await context.req.json().catch(() => undefined);
    const payload = parseCadencePayload(body);
    if (!payload) {
      return context.json({ error: "Invalid cadence payload" }, 400);
    }

    const userId = context.get("userId");
    const now = new Date().toISOString();
    const db = createDb(context.env.DB);
    const rows = await db
      .select()
      .from(dailyCadences)
      .where(and(eq(dailyCadences.userId, userId), eq(dailyCadences.date, date)))
      .limit(1);
    const existing = rows[0] ?? null;

    if (existing) {
      const updateValues = { ...payload, updatedAt: now };
      await db
        .update(dailyCadences)
        .set(updateValues)
        .where(and(eq(dailyCadences.userId, userId), eq(dailyCadences.date, date)));

      return context.json({
        cadence: {
          ...existing,
          ...payload,
          updatedAt: now
        }
      });
    }

    const cadence = {
      id: createId("cad"),
      userId,
      date,
      focusText: payload.focusText ?? null,
      energyLevel: payload.energyLevel ?? null,
      mood: payload.mood ?? null,
      reviewText: payload.reviewText ?? null,
      createdAt: now,
      updatedAt: now
    };

    await db.insert(dailyCadences).values(cadence);

    return context.json({ cadence });
  });

  return app;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}

function parseCadencePayload(value: unknown): CadencePayload | null {
  if (!isRecord(value)) {
    return null;
  }

  for (const key of Object.keys(value)) {
    if (!cadencePayloadFields.has(key)) {
      return null;
    }
  }

  const payload: CadencePayload = {};
  for (const [key, fieldValue] of Object.entries(value)) {
    if (!isValidCadenceField(key, fieldValue)) {
      return null;
    }
    payload[key as keyof CadencePayload] = fieldValue as never;
  }

  return payload;
}

function isValidCadenceField(key: string, value: unknown): boolean {
  if (value === null) {
    return true;
  }

  if (key === "energyLevel") {
    return typeof value === "number" && Number.isInteger(value) && value >= 1 && value <= 5;
  }

  if (typeof value !== "string") {
    return false;
  }

  if (key === "focusText") {
    return value.length <= 2000;
  }
  if (key === "mood") {
    return value.length <= 100;
  }
  if (key === "reviewText") {
    return value.length <= 10000;
  }

  return false;
}
