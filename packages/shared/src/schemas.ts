import { z } from "zod";
import { isValidDateOnly } from "./dates";

export const prioritySchema = z.enum(["none", "low", "medium", "high"]);
export const taskStatusSchema = z.enum(["open", "completed"]);
export const customFieldTypeSchema = z.enum(["text", "date", "single_select", "number", "boolean"]);
export const repeatModeSchema = z.enum(["after_completion", "by_schedule"]);
export const repeatFrequencySchema = z.enum(["daily", "weekly", "monthly", "yearly"]);
export const dateOnlySchema = z.string().refine(isValidDateOnly, "Invalid date-only value");

export const repeatRuleSchema = z.object({
  mode: repeatModeSchema,
  frequency: repeatFrequencySchema,
  interval: z.number().int().min(1).max(365),
  daysOfWeek: z.array(z.number().int().min(0).max(6)).optional(),
  dayOfMonth: z.number().int().min(1).max(31).optional(),
  isMonthEnd: z.boolean().optional()
});

export const createTaskSchema = z.object({
  listId: z.string().nullable().optional(),
  sectionId: z.string().nullable().optional(),
  title: z.string().trim().min(1).max(300),
  notes: z.string().max(20000).optional(),
  dueDate: dateOnlySchema.nullable().optional(),
  reminderAt: z.string().datetime().nullable().optional(),
  priority: prioritySchema.default("none")
});

export type CreateTaskInput = z.infer<typeof createTaskSchema>;
export type RepeatRule = z.infer<typeof repeatRuleSchema>;
