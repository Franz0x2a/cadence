import { integer, primaryKey, sqliteTable, text, uniqueIndex } from "drizzle-orm/sqlite-core";

export const users = sqliteTable("users", {
  id: text("id").primaryKey(),
  email: text("email").notNull().unique(),
  passwordHash: text("password_hash").notNull(),
  displayName: text("display_name").notNull(),
  role: text("role").notNull(),
  createdAt: text("created_at").notNull(),
  updatedAt: text("updated_at").notNull()
});

export const sessions = sqliteTable("sessions", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  tokenHash: text("token_hash").notNull().unique(),
  expiresAt: text("expires_at").notNull(),
  createdAt: text("created_at").notNull()
});

export const lists = sqliteTable("lists", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  name: text("name").notNull(),
  color: text("color"),
  sortOrder: integer("sort_order").notNull(),
  archivedAt: text("archived_at"),
  createdAt: text("created_at").notNull(),
  updatedAt: text("updated_at").notNull()
});

export const sections = sqliteTable("sections", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  listId: text("list_id").notNull().references(() => lists.id),
  name: text("name").notNull(),
  sortOrder: integer("sort_order").notNull(),
  createdAt: text("created_at").notNull(),
  updatedAt: text("updated_at").notNull()
});

export const repeatRules = sqliteTable("repeat_rules", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  mode: text("mode").notNull(),
  frequency: text("frequency").notNull(),
  interval: integer("interval").notNull(),
  daysOfWeekJson: text("days_of_week_json"),
  dayOfMonth: integer("day_of_month"),
  isMonthEnd: integer("is_month_end", { mode: "boolean" }).notNull().default(false),
  createdAt: text("created_at").notNull(),
  updatedAt: text("updated_at").notNull()
});

export const tasks = sqliteTable("tasks", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  listId: text("list_id").references(() => lists.id),
  sectionId: text("section_id").references(() => sections.id),
  title: text("title").notNull(),
  notes: text("notes"),
  status: text("status").notNull().default("open"),
  priority: text("priority").notNull().default("none"),
  dueDate: text("due_date"),
  startAt: text("start_at"),
  reminderAt: text("reminder_at"),
  completedAt: text("completed_at"),
  sortOrder: integer("sort_order").notNull(),
  repeatRuleId: text("repeat_rule_id").references(() => repeatRules.id),
  createdAt: text("created_at").notNull(),
  updatedAt: text("updated_at").notNull(),
  deletedAt: text("deleted_at")
});

export const checklistItems = sqliteTable("checklist_items", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  taskId: text("task_id").notNull().references(() => tasks.id),
  title: text("title").notNull(),
  checked: integer("checked", { mode: "boolean" }).notNull().default(false),
  sortOrder: integer("sort_order").notNull(),
  createdAt: text("created_at").notNull(),
  updatedAt: text("updated_at").notNull()
});

export const tags = sqliteTable("tags", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  name: text("name").notNull(),
  color: text("color"),
  createdAt: text("created_at").notNull(),
  updatedAt: text("updated_at").notNull()
});

export const taskTags = sqliteTable(
  "task_tags",
  {
    taskId: text("task_id").notNull().references(() => tasks.id),
    tagId: text("tag_id").notNull().references(() => tags.id)
  },
  (table) => [primaryKey({ columns: [table.taskId, table.tagId] })]
);

export const customFieldDefinitions = sqliteTable("custom_field_definitions", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  listId: text("list_id").notNull().references(() => lists.id),
  name: text("name").notNull(),
  type: text("type").notNull(),
  optionsJson: text("options_json"),
  sortOrder: integer("sort_order").notNull(),
  createdAt: text("created_at").notNull(),
  updatedAt: text("updated_at").notNull()
});

export const customFieldValues = sqliteTable(
  "custom_field_values",
  {
    id: text("id").primaryKey(),
    userId: text("user_id").notNull().references(() => users.id),
    taskId: text("task_id").notNull().references(() => tasks.id),
    fieldId: text("field_id").notNull().references(() => customFieldDefinitions.id),
    valueJson: text("value_json").notNull(),
    updatedAt: text("updated_at").notNull()
  },
  (table) => [uniqueIndex("custom_field_value_task_field_unique").on(table.taskId, table.fieldId)]
);

export const reminderDeliveries = sqliteTable(
  "reminder_deliveries",
  {
    id: text("id").primaryKey(),
    userId: text("user_id").notNull().references(() => users.id),
    taskId: text("task_id").notNull().references(() => tasks.id),
    reminderAt: text("reminder_at").notNull(),
    channel: text("channel").notNull(),
    status: text("status").notNull(),
    attemptCount: integer("attempt_count").notNull().default(0),
    lastError: text("last_error"),
    sentAt: text("sent_at"),
    createdAt: text("created_at").notNull()
  },
  (table) => [uniqueIndex("reminder_delivery_unique").on(table.taskId, table.reminderAt, table.channel)]
);

export const dailyCadences = sqliteTable(
  "daily_cadences",
  {
    id: text("id").primaryKey(),
    userId: text("user_id").notNull().references(() => users.id),
    date: text("date").notNull(),
    focusText: text("focus_text"),
    energyLevel: integer("energy_level"),
    mood: text("mood"),
    reviewText: text("review_text"),
    createdAt: text("created_at").notNull(),
    updatedAt: text("updated_at").notNull()
  },
  (table) => [uniqueIndex("daily_cadence_user_date_unique").on(table.userId, table.date)]
);

export const importExportJobs = sqliteTable("import_export_jobs", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  type: text("type").notNull(),
  status: text("status").notNull(),
  summaryJson: text("summary_json"),
  createdAt: text("created_at").notNull(),
  finishedAt: text("finished_at")
});
