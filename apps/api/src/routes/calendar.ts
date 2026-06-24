import { addDays, formatDateOnly, isValidDateOnly, parseDateOnly } from "@cadence/shared";
import { and, asc, eq, gte, isNull, lte } from "drizzle-orm";
import { Hono } from "hono";
import type { AppBindings } from "../app";
import { createDb } from "../db/client";
import { dailyCadences, tasks } from "../db/schema";
import { requireAuth } from "../middleware/auth";

type CalendarDaySummary = {
  date: string;
  taskCount: number;
  completedTaskCount: number;
  openTaskCount: number;
  hasCadence: boolean;
};

export function calendarRoutes() {
  const app = new Hono<AppBindings>();

  app.use("*", requireAuth);

  app.get("/month", async (context) => {
    const month = context.req.query("month");
    if (!isValidMonth(month)) {
      return context.json({ error: "Invalid month" }, 400);
    }

    const monthStart = `${month}-01`;
    const monthEnd = getMonthEnd(month);
    const days = buildMonthDays(monthStart, monthEnd);
    const summaries = new Map(days.map((date) => [date, createEmptyDaySummary(date)]));
    const userId = context.get("userId");
    const db = createDb(context.env.DB);

    const taskRows = await db
      .select({ dueDate: tasks.dueDate, status: tasks.status })
      .from(tasks)
      .where(
        and(
          eq(tasks.userId, userId),
          gte(tasks.dueDate, monthStart),
          lte(tasks.dueDate, monthEnd),
          isNull(tasks.deletedAt)
        )
      )
      .orderBy(asc(tasks.dueDate));

    for (const task of taskRows) {
      if (!task.dueDate) {
        continue;
      }
      const day = summaries.get(task.dueDate);
      if (!day) {
        continue;
      }

      day.taskCount += 1;
      if (task.status === "completed") {
        day.completedTaskCount += 1;
      } else if (task.status === "open") {
        day.openTaskCount += 1;
      }
    }

    const cadenceRows = await db
      .select({ date: dailyCadences.date })
      .from(dailyCadences)
      .where(and(eq(dailyCadences.userId, userId), gte(dailyCadences.date, monthStart), lte(dailyCadences.date, monthEnd)))
      .orderBy(asc(dailyCadences.date));

    for (const cadence of cadenceRows) {
      const day = summaries.get(cadence.date);
      if (day) {
        day.hasCadence = true;
      }
    }

    return context.json({ month, days: [...summaries.values()] });
  });

  return app;
}

function getMonthEnd(month: string): string {
  const year = Number(month.slice(0, 4));
  const oneBasedMonth = Number(month.slice(5, 7));
  return formatDateOnly(new Date(Date.UTC(year, oneBasedMonth, 0)));
}

function buildMonthDays(start: string, end: string): string[] {
  const days: string[] = [];
  let cursor = parseDateOnly(start);
  const endDate = parseDateOnly(end);

  while (cursor <= endDate) {
    days.push(formatDateOnly(cursor));
    cursor = addDays(cursor, 1);
  }

  return days;
}

function createEmptyDaySummary(date: string): CalendarDaySummary {
  return {
    date,
    taskCount: 0,
    completedTaskCount: 0,
    openTaskCount: 0,
    hasCadence: false
  };
}

function isValidMonth(month: string | undefined): month is string {
  if (!month) {
    return false;
  }

  const match = /^(\d{4})-(\d{2})$/.exec(month);
  if (!match) {
    return false;
  }

  const monthNumber = Number(match[2]);
  return monthNumber >= 1 && monthNumber <= 12 && isValidDateOnly(`${month}-01`);
}
