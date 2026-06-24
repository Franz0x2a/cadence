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
type ImportRows = Record<ExportDataKey, JsonRecord[]>;
type ImportDb = ReturnType<typeof createDb>;
type ImportMutationDb = Pick<ImportDb, "delete" | "insert">;
type ImportSelectDb = Pick<ImportDb, "select">;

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
  const importedRows = normalizeImportPayload(payload, userId);

  await db.transaction(async (tx) => {
    await deleteCurrentUserRows(tx, db, userId);
    await insertImportedRows(tx, importedRows);
  });

  return {
    summary: {
      lists: importedRows.lists.length,
      sections: importedRows.sections.length,
      repeatRules: importedRows.repeatRules.length,
      tasks: importedRows.tasks.length,
      checklistItems: importedRows.checklistItems.length,
      tags: importedRows.tags.length,
      taskTags: importedRows.taskTags.length,
      customFieldDefinitions: importedRows.customFieldDefinitions.length,
      customFieldValues: importedRows.customFieldValues.length,
      reminderDeliveries: importedRows.reminderDeliveries.length,
      dailyCadences: importedRows.dailyCadences.length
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

  if (!exportDataKeys.every((key) => {
    const rows = (payload.data as Record<string, unknown>)[key];
    return rows === undefined || (Array.isArray(rows) && rows.every(isPlainRecord));
  })) {
    return false;
  }

  try {
    normalizeImportPayload(value as ExportPayload, (value as ExportPayload).userId);
    return true;
  } catch {
    return false;
  }
}

function isNonEmptyString(value: unknown): value is string {
  return typeof value === "string" && value.length > 0;
}

function getRows(payload: ExportPayload, key: ExportDataKey): JsonRecord[] {
  return payload.data[key] ?? [];
}

function normalizeImportPayload(payload: ExportPayload, userId: string): ImportRows {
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
  const importedDailyCadences = rewriteUserIdRows(payload, "dailyCadences", dailyCadenceColumns, userId);

  validateRows("lists", importedLists);
  validateRows("sections", importedSections);
  validateRows("repeatRules", importedRepeatRules);
  validateRows("tasks", importedTasks);
  validateRows("checklistItems", importedChecklistItems);
  validateRows("tags", importedTags);
  validateRows("taskTags", getRows(payload, "taskTags"));
  validateRows("customFieldDefinitions", importedCustomFieldDefinitions);
  validateRows("customFieldValues", getRows(payload, "customFieldValues"));
  validateRows("reminderDeliveries", getRows(payload, "reminderDeliveries"));
  validateRows("dailyCadences", importedDailyCadences);

  const listIds = idSet(importedLists);
  const repeatRuleIds = idSet(importedRepeatRules);
  const sectionIds = idSet(importedSections);
  const taskIds = idSet(importedTasks);
  const tagIds = idSet(importedTags);
  const fieldIds = idSet(importedCustomFieldDefinitions);
  const importedTaskTags = getTaskTagRows(payload);
  const importedCustomFieldValues = rewriteUserIdRows(payload, "customFieldValues", customFieldValueColumns, userId);
  const importedReminderDeliveries = rewriteUserIdRows(payload, "reminderDeliveries", reminderDeliveryColumns, userId);

  assertImportRelationships({
    listIds,
    sectionIds,
    repeatRuleIds,
    taskIds,
    tagIds,
    fieldIds,
    sections: importedSections,
    customFieldDefinitions: importedCustomFieldDefinitions,
    tasks: importedTasks,
    checklistItems: importedChecklistItems,
    taskTags: importedTaskTags,
    customFieldValues: importedCustomFieldValues,
    reminderDeliveries: importedReminderDeliveries
  });

  return {
    lists: importedLists,
    sections: importedSections,
    repeatRules: importedRepeatRules,
    tasks: importedTasks,
    checklistItems: importedChecklistItems,
    tags: importedTags,
    taskTags: importedTaskTags,
    customFieldDefinitions: importedCustomFieldDefinitions,
    customFieldValues: importedCustomFieldValues,
    reminderDeliveries: importedReminderDeliveries,
    dailyCadences: importedDailyCadences
  };
}

function rewriteUserIdRows(payload: ExportPayload, key: ExportDataKey, columns: readonly string[], userId: string): JsonRecord[] {
  return getRows(payload, key).map((row) => ({
    ...pickColumns(row, columns),
    userId
  }));
}

async function deleteCurrentUserRows(tx: ImportMutationDb, db: ImportSelectDb, userId: string) {
  await tx.delete(taskTags).where(inArray(taskTags.taskId, db.select({ id: tasks.id }).from(tasks).where(eq(tasks.userId, userId))));
  await tx.delete(taskTags).where(inArray(taskTags.tagId, db.select({ id: tags.id }).from(tags).where(eq(tags.userId, userId))));
  await tx.delete(customFieldValues).where(eq(customFieldValues.userId, userId));
  await tx.delete(reminderDeliveries).where(eq(reminderDeliveries.userId, userId));
  await tx.delete(checklistItems).where(eq(checklistItems.userId, userId));
  await tx.delete(tasks).where(eq(tasks.userId, userId));
  await tx.delete(customFieldDefinitions).where(eq(customFieldDefinitions.userId, userId));
  await tx.delete(sections).where(eq(sections.userId, userId));
  await tx.delete(repeatRules).where(eq(repeatRules.userId, userId));
  await tx.delete(tags).where(eq(tags.userId, userId));
  await tx.delete(dailyCadences).where(eq(dailyCadences.userId, userId));
  await tx.delete(lists).where(eq(lists.userId, userId));
}

async function insertImportedRows(tx: ImportMutationDb, importedRows: ImportRows) {
  if (importedRows.lists.length > 0) {
    await tx.insert(lists).values(importedRows.lists as (typeof lists.$inferInsert)[]);
  }
  if (importedRows.sections.length > 0) {
    await tx.insert(sections).values(importedRows.sections as (typeof sections.$inferInsert)[]);
  }
  if (importedRows.repeatRules.length > 0) {
    await tx.insert(repeatRules).values(importedRows.repeatRules as (typeof repeatRules.$inferInsert)[]);
  }
  if (importedRows.customFieldDefinitions.length > 0) {
    await tx.insert(customFieldDefinitions).values(importedRows.customFieldDefinitions as (typeof customFieldDefinitions.$inferInsert)[]);
  }
  if (importedRows.tasks.length > 0) {
    await tx.insert(tasks).values(importedRows.tasks as (typeof tasks.$inferInsert)[]);
  }
  if (importedRows.checklistItems.length > 0) {
    await tx.insert(checklistItems).values(importedRows.checklistItems as (typeof checklistItems.$inferInsert)[]);
  }
  if (importedRows.tags.length > 0) {
    await tx.insert(tags).values(importedRows.tags as (typeof tags.$inferInsert)[]);
  }
  if (importedRows.taskTags.length > 0) {
    await tx.insert(taskTags).values(importedRows.taskTags as (typeof taskTags.$inferInsert)[]);
  }
  if (importedRows.customFieldValues.length > 0) {
    await tx.insert(customFieldValues).values(importedRows.customFieldValues as (typeof customFieldValues.$inferInsert)[]);
  }
  if (importedRows.reminderDeliveries.length > 0) {
    await tx.insert(reminderDeliveries).values(importedRows.reminderDeliveries as (typeof reminderDeliveries.$inferInsert)[]);
  }
  if (importedRows.dailyCadences.length > 0) {
    await tx.insert(dailyCadences).values(importedRows.dailyCadences as (typeof dailyCadences.$inferInsert)[]);
  }
}

function getTaskTagRows(payload: ExportPayload): JsonRecord[] {
  return getRows(payload, "taskTags").map((row) => pickColumns(row, taskTagColumns));
}

function assertImportRelationships(params: {
  listIds: Set<string>;
  sectionIds: Set<string>;
  repeatRuleIds: Set<string>;
  taskIds: Set<string>;
  tagIds: Set<string>;
  fieldIds: Set<string>;
  sections: JsonRecord[];
  customFieldDefinitions: JsonRecord[];
  tasks: JsonRecord[];
  checklistItems: JsonRecord[];
  taskTags: JsonRecord[];
  customFieldValues: JsonRecord[];
  reminderDeliveries: JsonRecord[];
}) {
  const sectionsById = rowMap(params.sections);
  const tasksById = rowMap(params.tasks);
  const fieldsById = rowMap(params.customFieldDefinitions);

  for (const section of params.sections) {
    assertStringInSet(section.listId, params.listIds);
  }

  for (const field of params.customFieldDefinitions) {
    assertStringInSet(field.listId, params.listIds);
  }

  for (const task of params.tasks) {
    assertOptionalStringInSet(task.listId, params.listIds);
    assertOptionalStringInSet(task.sectionId, params.sectionIds);
    assertOptionalStringInSet(task.repeatRuleId, params.repeatRuleIds);
    if (isNonEmptyString(task.sectionId)) {
      if (!isNonEmptyString(task.listId)) {
        throw new Error("Invalid import relationship: tasks.sectionId requires listId");
      }
      const section = sectionsById.get(task.sectionId);
      if (section?.listId !== task.listId) {
        throw new Error("Invalid import relationship: tasks.sectionId");
      }
    }
  }

  for (const item of params.checklistItems) {
    assertStringInSet(item.taskId, params.taskIds);
  }

  for (const taskTag of params.taskTags) {
    assertStringInSet(taskTag.taskId, params.taskIds);
    assertStringInSet(taskTag.tagId, params.tagIds);
  }

  for (const value of params.customFieldValues) {
    assertStringInSet(value.taskId, params.taskIds);
    assertStringInSet(value.fieldId, params.fieldIds);
    if (!isNonEmptyString(value.taskId) || !isNonEmptyString(value.fieldId)) {
      throw new Error("Invalid import relationship: customFieldValues.fieldId");
    }

    const task = tasksById.get(value.taskId);
    const field = fieldsById.get(value.fieldId);
    if (!isNonEmptyString(task?.listId) || field?.listId !== task.listId) {
      throw new Error("Invalid import relationship: customFieldValues.fieldId");
    }
  }

  for (const delivery of params.reminderDeliveries) {
    assertStringInSet(delivery.taskId, params.taskIds);
  }
}

function rowMap(rows: JsonRecord[]): Map<string, JsonRecord> {
  return new Map(rows.filter((row): row is JsonRecord & { id: string } => isNonEmptyString(row.id)).map((row) => [row.id, row]));
}

function assertStringInSet(value: unknown, values: Set<string>) {
  if (!isStringInSet(value, values)) {
    throw new Error("Invalid import relationship");
  }
}

function assertOptionalStringInSet(value: unknown, values: Set<string>) {
  if (!isOptionalStringInSet(value, values)) {
    throw new Error("Invalid import relationship");
  }
}

function pickColumns(row: JsonRecord, columns: readonly string[]): JsonRecord {
  return Object.fromEntries(columns.filter((column) => Object.prototype.hasOwnProperty.call(row, column)).map((column) => [column, row[column]]));
}

function isPlainRecord(value: unknown): value is JsonRecord {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}

function validateRows(key: ExportDataKey, rows: JsonRecord[]) {
  const schema = importRowSchemas[key];
  for (const row of rows) {
    for (const [column, rule] of Object.entries(schema)) {
      if (!rule(row[column])) {
        throw new Error(`Invalid import row: ${key}.${column}`);
      }
    }
  }
}

function idSet(rows: JsonRecord[]): Set<string> {
  return new Set(rows.map((row) => row.id).filter(isNonEmptyString));
}

function isStringInSet(value: unknown, values: Set<string>): value is string {
  return isNonEmptyString(value) && values.has(value);
}

function isOptionalStringInSet(value: unknown, values: Set<string>): value is string | null | undefined {
  return value === null || value === undefined || isStringInSet(value, values);
}

function requiredString(value: unknown): value is string {
  return typeof value === "string";
}

function requiredNonEmptyString(value: unknown): value is string {
  return isNonEmptyString(value);
}

function optionalString(value: unknown): value is string | null | undefined {
  return value === null || value === undefined || typeof value === "string";
}

function requiredNumber(value: unknown): value is number {
  return typeof value === "number" && Number.isFinite(value);
}

function optionalNumber(value: unknown): value is number | null | undefined {
  return value === null || value === undefined || requiredNumber(value);
}

function requiredBoolean(value: unknown): value is boolean {
  return typeof value === "boolean";
}

type RowRule = (value: unknown) => boolean;

const importRowSchemas: Record<ExportDataKey, Record<string, RowRule>> = {
  lists: {
    id: requiredNonEmptyString,
    userId: requiredNonEmptyString,
    name: requiredString,
    color: optionalString,
    sortOrder: requiredNumber,
    archivedAt: optionalString,
    createdAt: requiredString,
    updatedAt: requiredString
  },
  sections: {
    id: requiredNonEmptyString,
    userId: requiredNonEmptyString,
    listId: requiredNonEmptyString,
    name: requiredString,
    sortOrder: requiredNumber,
    createdAt: requiredString,
    updatedAt: requiredString
  },
  repeatRules: {
    id: requiredNonEmptyString,
    userId: requiredNonEmptyString,
    mode: requiredString,
    frequency: requiredString,
    interval: requiredNumber,
    daysOfWeekJson: optionalString,
    dayOfMonth: optionalNumber,
    isMonthEnd: requiredBoolean,
    createdAt: requiredString,
    updatedAt: requiredString
  },
  tasks: {
    id: requiredNonEmptyString,
    userId: requiredNonEmptyString,
    listId: optionalString,
    sectionId: optionalString,
    title: requiredString,
    notes: optionalString,
    status: requiredString,
    priority: requiredString,
    dueDate: optionalString,
    startAt: optionalString,
    reminderAt: optionalString,
    completedAt: optionalString,
    sortOrder: requiredNumber,
    repeatRuleId: optionalString,
    createdAt: requiredString,
    updatedAt: requiredString,
    deletedAt: optionalString
  },
  checklistItems: {
    id: requiredNonEmptyString,
    userId: requiredNonEmptyString,
    taskId: requiredNonEmptyString,
    title: requiredString,
    checked: requiredBoolean,
    sortOrder: requiredNumber,
    createdAt: requiredString,
    updatedAt: requiredString
  },
  tags: {
    id: requiredNonEmptyString,
    userId: requiredNonEmptyString,
    name: requiredString,
    color: optionalString
  },
  taskTags: {
    taskId: requiredNonEmptyString,
    tagId: requiredNonEmptyString
  },
  customFieldDefinitions: {
    id: requiredNonEmptyString,
    userId: requiredNonEmptyString,
    listId: requiredNonEmptyString,
    name: requiredString,
    type: requiredString,
    optionsJson: optionalString,
    sortOrder: requiredNumber,
    createdAt: requiredString,
    updatedAt: requiredString
  },
  customFieldValues: {
    id: requiredNonEmptyString,
    userId: requiredNonEmptyString,
    taskId: requiredNonEmptyString,
    fieldId: requiredNonEmptyString,
    valueJson: requiredString,
    updatedAt: requiredString
  },
  reminderDeliveries: {
    id: requiredNonEmptyString,
    userId: requiredNonEmptyString,
    taskId: requiredNonEmptyString,
    reminderAt: requiredString,
    channel: requiredString,
    status: requiredString,
    attemptCount: requiredNumber,
    lastError: optionalString,
    sentAt: optionalString,
    createdAt: requiredString
  },
  dailyCadences: {
    id: requiredNonEmptyString,
    userId: requiredNonEmptyString,
    date: requiredString,
    focusText: optionalString,
    energyLevel: optionalNumber,
    mood: optionalString,
    reviewText: optionalString,
    createdAt: requiredString,
    updatedAt: requiredString
  }
};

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
