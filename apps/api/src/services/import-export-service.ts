import { and, eq, inArray } from "drizzle-orm";
import { createDb } from "../db/client";
import {
  checklistItems,
  customFieldDefinitions,
  customFieldValues,
  dailyCadences,
  lists,
  reminderDeliveries,
  repeatRules,
  sections,
  tags,
  taskTags,
  tasks
} from "../db/schema";
import type { Env } from "../env";

const exportDataKeys = [
  "lists",
  "sections",
  "repeatRules",
  "tasks",
  "checklistItems",
  "tags",
  "taskTags",
  "customFieldDefinitions",
  "customFieldValues",
  "reminderDeliveries",
  "dailyCadences"
] as const;

type ExportDataKey = (typeof exportDataKeys)[number];
type ExportData = Record<ExportDataKey, JsonRecord[]>;
type JsonRecord = Record<string, unknown>;

export interface ExportPayload {
  version: 1;
  exportedAt: string;
  userId: string;
  data: ExportData;
}

export type ImportSummary = Record<ExportDataKey, number>;

export async function exportUserData(env: Env, userId: string): Promise<ExportPayload> {
  const db = createDb(env.DB);
  const listRows = await db.select().from(lists).where(eq(lists.userId, userId));
  const sectionRows = await db.select().from(sections).where(eq(sections.userId, userId));
  const repeatRuleRows = await db.select().from(repeatRules).where(eq(repeatRules.userId, userId));
  const taskRows = await db.select().from(tasks).where(eq(tasks.userId, userId));
  const checklistItemRows = await db.select().from(checklistItems).where(eq(checklistItems.userId, userId));
  const tagRows = await db.select().from(tags).where(eq(tags.userId, userId));
  const taskTagRows = await db
    .select({ taskId: taskTags.taskId, tagId: taskTags.tagId })
    .from(taskTags)
    .innerJoin(tasks, eq(tasks.id, taskTags.taskId))
    .innerJoin(tags, eq(tags.id, taskTags.tagId))
    .where(and(eq(tasks.userId, userId), eq(tags.userId, userId)));
  const customFieldDefinitionRows = await db
    .select()
    .from(customFieldDefinitions)
    .where(eq(customFieldDefinitions.userId, userId));
  const customFieldValueRows = await db.select().from(customFieldValues).where(eq(customFieldValues.userId, userId));
  const reminderDeliveryRows = await db.select().from(reminderDeliveries).where(eq(reminderDeliveries.userId, userId));
  const dailyCadenceRows = await db.select().from(dailyCadences).where(eq(dailyCadences.userId, userId));

  const taskIds = new Set(taskRows.map((task) => task.id));
  const tagIds = new Set(tagRows.map((tag) => tag.id));

  return {
    version: 1,
    exportedAt: new Date().toISOString(),
    userId,
    data: {
      lists: listRows,
      sections: sectionRows,
      repeatRules: repeatRuleRows,
      tasks: taskRows,
      checklistItems: checklistItemRows,
      tags: tagRows,
      taskTags: taskTagRows.filter((row) => taskIds.has(row.taskId) && tagIds.has(row.tagId)),
      customFieldDefinitions: customFieldDefinitionRows,
      customFieldValues: customFieldValueRows,
      reminderDeliveries: reminderDeliveryRows,
      dailyCadences: dailyCadenceRows
    }
  };
}

export async function importUserData(env: Env, userId: string, payload: ExportPayload): Promise<{ summary: ImportSummary }> {
  const db = createDb(env.DB);
  const importedLists = rewriteUserIdRows(payload, "lists", listColumns, userId);
  const importedSections = rewriteUserIdRows(payload, "sections", sectionColumns, userId);
  const importedRepeatRules = rewriteUserIdRows(payload, "repeatRules", repeatRuleColumns, userId);
  const importedCustomFieldDefinitions = rewriteUserIdRows(
    payload,
    "customFieldDefinitions",
    customFieldDefinitionColumns,
    userId
  );
  const importedTasks = rewriteUserIdRows(payload, "tasks", taskColumns, userId);
  const importedChecklistItems = rewriteUserIdRows(payload, "checklistItems", checklistItemColumns, userId);
  const importedTags = rewriteUserIdRows(payload, "tags", tagColumns, userId);
  const importedTaskTags = getTaskTagRows(payload, importedTasks, importedTags);
  const importedCustomFieldValues = rewriteUserIdRows(payload, "customFieldValues", customFieldValueColumns, userId);
  const importedReminderDeliveries = rewriteUserIdRows(payload, "reminderDeliveries", reminderDeliveryColumns, userId);
  const importedDailyCadences = rewriteUserIdRows(payload, "dailyCadences", dailyCadenceColumns, userId);

  await db.delete(taskTags).where(inArray(taskTags.taskId, db.select({ id: tasks.id }).from(tasks).where(eq(tasks.userId, userId))));
  await db.delete(taskTags).where(inArray(taskTags.tagId, db.select({ id: tags.id }).from(tags).where(eq(tags.userId, userId))));
  await db.delete(customFieldValues).where(eq(customFieldValues.userId, userId));
  await db.delete(reminderDeliveries).where(eq(reminderDeliveries.userId, userId));
  await db.delete(checklistItems).where(eq(checklistItems.userId, userId));
  await db.delete(tasks).where(eq(tasks.userId, userId));
  await db.delete(customFieldDefinitions).where(eq(customFieldDefinitions.userId, userId));
  await db.delete(sections).where(eq(sections.userId, userId));
  await db.delete(repeatRules).where(eq(repeatRules.userId, userId));
  await db.delete(tags).where(eq(tags.userId, userId));
  await db.delete(dailyCadences).where(eq(dailyCadences.userId, userId));
  await db.delete(lists).where(eq(lists.userId, userId));

  if (importedLists.length > 0) {
    await db.insert(lists).values(importedLists as (typeof lists.$inferInsert)[]);
  }
  if (importedSections.length > 0) {
    await db.insert(sections).values(importedSections as (typeof sections.$inferInsert)[]);
  }
  if (importedRepeatRules.length > 0) {
    await db.insert(repeatRules).values(importedRepeatRules as (typeof repeatRules.$inferInsert)[]);
  }
  if (importedCustomFieldDefinitions.length > 0) {
    await db.insert(customFieldDefinitions).values(importedCustomFieldDefinitions as (typeof customFieldDefinitions.$inferInsert)[]);
  }
  if (importedTasks.length > 0) {
    await db.insert(tasks).values(importedTasks as (typeof tasks.$inferInsert)[]);
  }
  if (importedChecklistItems.length > 0) {
    await db.insert(checklistItems).values(importedChecklistItems as (typeof checklistItems.$inferInsert)[]);
  }
  if (importedTags.length > 0) {
    await db.insert(tags).values(importedTags as (typeof tags.$inferInsert)[]);
  }
  if (importedTaskTags.length > 0) {
    await db.insert(taskTags).values(importedTaskTags as (typeof taskTags.$inferInsert)[]);
  }
  if (importedCustomFieldValues.length > 0) {
    await db.insert(customFieldValues).values(importedCustomFieldValues as (typeof customFieldValues.$inferInsert)[]);
  }
  if (importedReminderDeliveries.length > 0) {
    await db.insert(reminderDeliveries).values(importedReminderDeliveries as (typeof reminderDeliveries.$inferInsert)[]);
  }
  if (importedDailyCadences.length > 0) {
    await db.insert(dailyCadences).values(importedDailyCadences as (typeof dailyCadences.$inferInsert)[]);
  }

  return {
    summary: {
      lists: importedLists.length,
      sections: importedSections.length,
      repeatRules: importedRepeatRules.length,
      tasks: importedTasks.length,
      checklistItems: importedChecklistItems.length,
      tags: importedTags.length,
      taskTags: importedTaskTags.length,
      customFieldDefinitions: importedCustomFieldDefinitions.length,
      customFieldValues: importedCustomFieldValues.length,
      reminderDeliveries: importedReminderDeliveries.length,
      dailyCadences: importedDailyCadences.length
    }
  };
}

export function validateImportPayload(value: unknown): value is ExportPayload {
  if (value === null || typeof value !== "object" || Array.isArray(value)) {
    return false;
  }

  const payload = value as Record<string, unknown>;
  if (payload.version !== 1 || typeof payload.exportedAt !== "string" || !isNonEmptyString(payload.userId)) {
    return false;
  }
  if (!isPlainRecord(payload.data)) {
    return false;
  }

  return exportDataKeys.every((key) => {
    const rows = (payload.data as Record<string, unknown>)[key];
    return rows === undefined || (Array.isArray(rows) && rows.every(isPlainRecord));
  });
}

function isNonEmptyString(value: unknown): value is string {
  return typeof value === "string" && value.length > 0;
}

function getRows(payload: ExportPayload, key: ExportDataKey): JsonRecord[] {
  return payload.data[key] ?? [];
}

function rewriteUserIdRows(payload: ExportPayload, key: ExportDataKey, columns: readonly string[], userId: string): JsonRecord[] {
  return getRows(payload, key).map((row) => ({
    ...pickColumns(row, columns),
    userId
  }));
}

function getTaskTagRows(payload: ExportPayload, importedTasks: JsonRecord[], importedTags: JsonRecord[]): JsonRecord[] {
  const taskIds = new Set(importedTasks.map((task) => task.id).filter(isNonEmptyString));
  const tagIds = new Set(importedTags.map((tag) => tag.id).filter(isNonEmptyString));

  return getRows(payload, "taskTags")
    .map((row) => pickColumns(row, taskTagColumns))
    .filter((row) => isNonEmptyString(row.taskId) && isNonEmptyString(row.tagId) && taskIds.has(row.taskId) && tagIds.has(row.tagId));
}

function pickColumns(row: JsonRecord, columns: readonly string[]): JsonRecord {
  return Object.fromEntries(columns.filter((column) => Object.prototype.hasOwnProperty.call(row, column)).map((column) => [column, row[column]]));
}

function isPlainRecord(value: unknown): value is JsonRecord {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}

const listColumns = ["id", "userId", "name", "color", "sortOrder", "archivedAt", "createdAt", "updatedAt"] as const;
const sectionColumns = ["id", "userId", "listId", "name", "sortOrder", "createdAt", "updatedAt"] as const;
const repeatRuleColumns = [
  "id",
  "userId",
  "mode",
  "frequency",
  "interval",
  "daysOfWeekJson",
  "dayOfMonth",
  "isMonthEnd",
  "createdAt",
  "updatedAt"
] as const;
const taskColumns = [
  "id",
  "userId",
  "listId",
  "sectionId",
  "title",
  "notes",
  "status",
  "priority",
  "dueDate",
  "startAt",
  "reminderAt",
  "completedAt",
  "sortOrder",
  "repeatRuleId",
  "createdAt",
  "updatedAt",
  "deletedAt"
] as const;
const checklistItemColumns = ["id", "userId", "taskId", "title", "checked", "sortOrder", "createdAt", "updatedAt"] as const;
const tagColumns = ["id", "userId", "name", "color"] as const;
const taskTagColumns = ["taskId", "tagId"] as const;
const customFieldDefinitionColumns = [
  "id",
  "userId",
  "listId",
  "name",
  "type",
  "optionsJson",
  "sortOrder",
  "createdAt",
  "updatedAt"
] as const;
const customFieldValueColumns = ["id", "userId", "taskId", "fieldId", "valueJson", "updatedAt"] as const;
const reminderDeliveryColumns = [
  "id",
  "userId",
  "taskId",
  "reminderAt",
  "channel",
  "status",
  "attemptCount",
  "lastError",
  "sentAt",
  "createdAt"
] as const;
const dailyCadenceColumns = ["id", "userId", "date", "focusText", "energyLevel", "mood", "reviewText", "createdAt", "updatedAt"] as const;
