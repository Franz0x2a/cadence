import {
  addDays,
  createId,
  formatDateOnly,
  parseDateOnly,
  repeatRuleSchema,
  type CreateTaskInput,
  type RepeatRuleInput
} from "@cadence/shared";
import { and, asc, eq, gte, inArray, isNull, lte, sql } from "drizzle-orm";
import { createDb } from "../db/client";
import { lists, repeatRules, sections, tasks } from "../db/schema";
import type { Env } from "../env";
import { computeNextTaskDueDate } from "./repeat-service";

export class TaskServiceError extends Error {
  constructor(
    message: string,
    public readonly status: 400 | 404
  ) {
    super(message);
  }
}

export type ReorderTasksInput = {
  listId: string | null;
  sectionId: string | null;
  orderedTaskIds: string[];
};

export type TaskView = "inbox" | "today" | "upcoming";

export type ListTasksInput = {
  view?: TaskView | undefined;
  listId?: string | undefined;
  date?: string | undefined;
};

type TaskRow = typeof tasks.$inferSelect;
type TaskReadRow = Pick<
  TaskRow,
  "id" | "title" | "status" | "priority" | "dueDate" | "listId" | "sectionId" | "notes" | "reminderAt" | "completedAt" | "sortOrder"
>;
type RepeatRuleRow = typeof repeatRules.$inferSelect;
type SectionLookupRow = Pick<typeof sections.$inferSelect, "id" | "listId">;

export function buildSortUpdates(orderedTaskIds: string[]) {
  return orderedTaskIds.map((id, index) => ({ id, sortOrder: (index + 1) * 1000 }));
}

export async function listTasks(env: Env, userId: string, input: ListTasksInput = {}): Promise<TaskReadRow[]> {
  const db = createDb(env.DB);
  const filters = [eq(tasks.userId, userId), isNull(tasks.deletedAt)];
  const view = input.view;

  if (input.listId) {
    const list = await findUserList(db, userId, input.listId);
    if (!list) {
      throw new TaskServiceError("List not found", 404);
    }
    filters.push(eq(tasks.listId, input.listId));
  } else if (view === "inbox") {
    filters.push(isNull(tasks.listId));
  }

  if (view === "today") {
    filters.push(eq(tasks.dueDate, input.date ?? getCurrentDateOnly(env.APP_TIMEZONE)));
  } else if (view === "upcoming") {
    const startDate = input.date ?? getCurrentDateOnly(env.APP_TIMEZONE);
    const endDate = formatDateOnly(addDays(parseDateOnly(startDate), 6));
    filters.push(gte(tasks.dueDate, startDate), lte(tasks.dueDate, endDate));
  } else if (input.date) {
    filters.push(eq(tasks.dueDate, input.date));
  }

  return db
    .select(taskReadColumns)
    .from(tasks)
    .where(and(...filters))
    .orderBy(
      sql`case when ${tasks.status} = 'open' then 0 else 1 end`,
      sql`case when ${tasks.dueDate} is null then 1 else 0 end`,
      asc(tasks.dueDate),
      asc(tasks.sortOrder),
      asc(tasks.title)
    );
}

export async function getTask(env: Env, userId: string, taskId: string): Promise<TaskReadRow | null> {
  const db = createDb(env.DB);
  const rows = await db
    .select(taskReadColumns)
    .from(tasks)
    .where(and(eq(tasks.id, taskId), eq(tasks.userId, userId), isNull(tasks.deletedAt)))
    .limit(1);

  return rows[0] ?? null;
}

export async function createTask(env: Env, userId: string, input: CreateTaskInput) {
  const now = new Date().toISOString();
  const id = createId("task");
  const db = createDb(env.DB);
  const listId = input.listId ?? null;
  const sectionId = input.sectionId ?? null;

  if (sectionId && !listId) {
    throw new TaskServiceError("Section must belong to the selected list", 400);
  }

  if (listId) {
    const list = await findUserList(db, userId, listId);
    if (!list) {
      throw new TaskServiceError("List not found", 404);
    }
  }

  if (sectionId && listId) {
    const section = await findUserSection(db, userId, sectionId);
    if (!section || section.listId !== listId) {
      throw new TaskServiceError("Section must belong to the selected list", 400);
    }
  }

  await db.insert(tasks).values({
    id,
    userId,
    listId,
    sectionId,
    title: input.title,
    notes: input.notes ?? null,
    status: "open",
    priority: input.priority,
    dueDate: input.dueDate ?? null,
    startAt: null,
    reminderAt: input.reminderAt ?? null,
    completedAt: null,
    sortOrder: Date.now(),
    repeatRuleId: null,
    createdAt: now,
    updatedAt: now,
    deletedAt: null
  });

  return { id };
}

export async function completeTask(env: Env, userId: string, taskId: string) {
  const db = createDb(env.DB);
  const task = await findCurrentUserTask(db, userId, taskId);
  if (!task) {
    throw new TaskServiceError("Task not found", 404);
  }
  if (task.status !== "open") {
    throw new TaskServiceError("Task is already completed", 400);
  }

  const completedAt = new Date().toISOString();
  const nextTaskValues = await buildNextTaskValues(db, env, userId, task, completedAt);

  const updatedTasks = await db
    .update(tasks)
    .set({ status: "completed", completedAt, updatedAt: completedAt })
    .where(and(eq(tasks.id, taskId), eq(tasks.userId, userId), eq(tasks.status, "open"), isNull(tasks.deletedAt)))
    .returning({ id: tasks.id });

  if (updatedTasks.length === 0) {
    throw new TaskServiceError("Task is already completed", 400);
  }

  if (nextTaskValues) {
    await db.insert(tasks).values(nextTaskValues);
  }

  return { id: taskId, nextTaskId: nextTaskValues?.id ?? null };
}

export async function reopenTask(env: Env, userId: string, taskId: string) {
  const db = createDb(env.DB);
  const task = await findCurrentUserTask(db, userId, taskId);
  if (!task) {
    throw new TaskServiceError("Task not found", 404);
  }
  if (task.repeatRuleId && task.status === "completed") {
    throw new TaskServiceError("Repeating tasks cannot be reopened after completion", 400);
  }

  await db
    .update(tasks)
    .set({ status: "open", completedAt: null, updatedAt: new Date().toISOString() })
    .where(and(eq(tasks.id, taskId), eq(tasks.userId, userId), isNull(tasks.deletedAt)));
}

export async function softDeleteTask(env: Env, userId: string, taskId: string) {
  const db = createDb(env.DB);
  const task = await findCurrentUserTask(db, userId, taskId);
  if (!task) {
    throw new TaskServiceError("Task not found", 404);
  }

  const now = new Date().toISOString();
  await db
    .update(tasks)
    .set({ deletedAt: now, updatedAt: now })
    .where(and(eq(tasks.id, taskId), eq(tasks.userId, userId), isNull(tasks.deletedAt)));
}

export async function reorderTasks(env: Env, userId: string, input: ReorderTasksInput) {
  if (input.orderedTaskIds.length !== new Set(input.orderedTaskIds).size) {
    throw new TaskServiceError("Duplicate task ids are not allowed", 400);
  }

  const db = createDb(env.DB);
  const rows = await db
    .select({ id: tasks.id, listId: tasks.listId, sectionId: tasks.sectionId })
    .from(tasks)
    .where(and(eq(tasks.userId, userId), isNull(tasks.deletedAt), inArray(tasks.id, input.orderedTaskIds)));

  if (rows.length !== input.orderedTaskIds.length) {
    throw new TaskServiceError("One or more tasks do not belong to the current user", 400);
  }

  if (rows.some((task) => task.listId !== input.listId || task.sectionId !== input.sectionId)) {
    throw new TaskServiceError("Tasks must belong to the same list and section", 400);
  }

  const containerTasks = await findTasksInContainer(db, userId, input.listId, input.sectionId);
  const orderedSet = new Set(input.orderedTaskIds);
  if (containerTasks.length !== input.orderedTaskIds.length || containerTasks.some((task) => !orderedSet.has(task.id))) {
    throw new TaskServiceError("Reorder must include every task in the section", 400);
  }

  const now = new Date().toISOString();
  for (const item of buildSortUpdates(input.orderedTaskIds)) {
    await db
      .update(tasks)
      .set({ sortOrder: item.sortOrder, updatedAt: now })
      .where(and(eq(tasks.id, item.id), eq(tasks.userId, userId), isNull(tasks.deletedAt)));
  }
}

async function buildNextTaskValues(
  db: ReturnType<typeof createDb>,
  env: Env,
  userId: string,
  task: TaskRow,
  completedAt: string
): Promise<(typeof tasks.$inferInsert) | null> {
  if (!task.repeatRuleId) {
    return null;
  }

  const repeatRule = await findRepeatRule(db, userId, task.repeatRuleId);
  if (!repeatRule) {
    return null;
  }

  const ruleInput = toRepeatRuleInput(repeatRule);
  const nextTaskId = createId("task");
  const nextDueDate = computeNextTaskDueDate({
    mode: ruleInput.mode,
    dueDate: task.dueDate,
    completedAt,
    rule: ruleInput,
    timeZone: env.APP_TIMEZONE
  });

  return {
    id: nextTaskId,
    userId,
    listId: task.listId,
    sectionId: task.sectionId,
    title: task.title,
    notes: task.notes,
    status: "open",
    priority: task.priority,
    dueDate: nextDueDate,
    startAt: null,
    reminderAt: null,
    completedAt: null,
    sortOrder: Date.now(),
    repeatRuleId: task.repeatRuleId,
    createdAt: completedAt,
    updatedAt: completedAt,
    deletedAt: null
  };
}

async function findUserList(db: ReturnType<typeof createDb>, userId: string, listId: string) {
  const rows = await db
    .select({ id: lists.id })
    .from(lists)
    .where(and(eq(lists.id, listId), eq(lists.userId, userId), isNull(lists.archivedAt)))
    .limit(1);

  return rows[0] ?? null;
}

async function findUserSection(
  db: ReturnType<typeof createDb>,
  userId: string,
  sectionId: string
): Promise<SectionLookupRow | null> {
  const rows = await db
    .select({ id: sections.id, listId: sections.listId })
    .from(sections)
    .where(and(eq(sections.id, sectionId), eq(sections.userId, userId)))
    .limit(1);

  return rows[0] ?? null;
}

async function findTasksInContainer(
  db: ReturnType<typeof createDb>,
  userId: string,
  listId: string | null,
  sectionId: string | null
): Promise<Array<{ id: string }>> {
  return db
    .select({ id: tasks.id })
    .from(tasks)
    .where(and(eq(tasks.userId, userId), compareTaskListId(listId), compareTaskSectionId(sectionId), isNull(tasks.deletedAt)));
}

async function findCurrentUserTask(db: ReturnType<typeof createDb>, userId: string, taskId: string): Promise<TaskRow | null> {
  const rows = await db
    .select()
    .from(tasks)
    .where(and(eq(tasks.id, taskId), eq(tasks.userId, userId), isNull(tasks.deletedAt)))
    .limit(1);

  return rows[0] ?? null;
}

async function findRepeatRule(
  db: ReturnType<typeof createDb>,
  userId: string,
  repeatRuleId: string
): Promise<RepeatRuleRow | null> {
  const rows = await db
    .select()
    .from(repeatRules)
    .where(and(eq(repeatRules.id, repeatRuleId), eq(repeatRules.userId, userId)))
    .limit(1);

  return rows[0] ?? null;
}

function toRepeatRuleInput(rule: RepeatRuleRow): RepeatRuleInput {
  const input: RepeatRuleInput = {
    mode: rule.mode as RepeatRuleInput["mode"],
    frequency: rule.frequency as RepeatRuleInput["frequency"],
    interval: rule.interval,
    isMonthEnd: rule.isMonthEnd
  };
  const daysOfWeek = parseDaysOfWeek(rule.daysOfWeekJson);
  if (daysOfWeek !== undefined) {
    input.daysOfWeek = daysOfWeek;
  }
  if (rule.dayOfMonth !== null) {
    input.dayOfMonth = rule.dayOfMonth;
  }

  const parsed = repeatRuleSchema.safeParse(input);
  if (!parsed.success) {
    throw new TaskServiceError("Invalid repeat rule", 400);
  }

  return input;
}

function parseDaysOfWeek(value: string | null): number[] | undefined {
  if (!value) {
    return undefined;
  }

  try {
    const parsed = JSON.parse(value) as unknown;
    if (!Array.isArray(parsed)) {
      throw new TaskServiceError("Invalid repeat rule", 400);
    }
    if (parsed.some((day) => !Number.isInteger(day) || day < 0 || day > 6)) {
      throw new TaskServiceError("Invalid repeat rule", 400);
    }
    return parsed;
  } catch {
    throw new TaskServiceError("Invalid repeat rule", 400);
  }
}

function compareTaskListId(value: string | null) {
  return value === null ? isNull(tasks.listId) : eq(tasks.listId, value);
}

function compareTaskSectionId(value: string | null) {
  return value === null ? isNull(tasks.sectionId) : eq(tasks.sectionId, value);
}

const taskReadColumns = {
  id: tasks.id,
  title: tasks.title,
  status: tasks.status,
  priority: tasks.priority,
  dueDate: tasks.dueDate,
  listId: tasks.listId,
  sectionId: tasks.sectionId,
  notes: tasks.notes,
  reminderAt: tasks.reminderAt,
  completedAt: tasks.completedAt,
  sortOrder: tasks.sortOrder
};

function getCurrentDateOnly(timeZone: string): string {
  try {
    const parts = new Intl.DateTimeFormat("en-CA", {
      timeZone,
      year: "numeric",
      month: "2-digit",
      day: "2-digit"
    }).formatToParts(new Date());
    const year = parts.find((part) => part.type === "year")?.value;
    const month = parts.find((part) => part.type === "month")?.value;
    const day = parts.find((part) => part.type === "day")?.value;
    if (year && month && day) {
      return `${year}-${month}-${day}`;
    }
  } catch {
    // Fall back to UTC if the configured timezone is unavailable in the runtime.
  }

  return formatDateOnly(new Date());
}
