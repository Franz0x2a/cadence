import { addDays, addMonths, formatDateOnly, lastDayOfMonth, parseDateOnly, toMonthEnd } from "./dates";

export type RepeatMode = "after_completion" | "by_schedule";
export type RepeatFrequency = "daily" | "weekly" | "monthly" | "yearly";

export interface RepeatRuleInput {
  mode: RepeatMode;
  frequency: RepeatFrequency;
  interval: number;
  daysOfWeek?: number[];
  dayOfMonth?: number;
  isMonthEnd?: boolean;
}

export interface ComputeNextDueDateInput {
  baseDate: string;
  rule: RepeatRuleInput;
}

export function computeNextDueDate(input: ComputeNextDueDateInput): string {
  const interval = Math.max(1, input.rule.interval || 1);
  const base = parseDateOnly(input.baseDate);

  if (input.rule.frequency === "daily") {
    return formatDateOnly(addDays(base, interval));
  }

  if (input.rule.frequency === "weekly") {
    return formatDateOnly(nextWeeklyDate(base, input.rule.daysOfWeek, interval));
  }

  if (input.rule.frequency === "monthly") {
    const next = addMonths(base, interval);
    if (input.rule.isMonthEnd) {
      return formatDateOnly(toMonthEnd(next));
    }
    if (input.rule.dayOfMonth) {
      next.setUTCDate(
        Math.min(input.rule.dayOfMonth, lastDayOfMonth(next.getUTCFullYear(), next.getUTCMonth()))
      );
    }
    return formatDateOnly(next);
  }

  return formatDateOnly(addMonths(base, interval * 12));
}

function nextWeeklyDate(base: Date, daysOfWeek: number[] | undefined, interval: number): Date {
  const allowed = [...new Set(daysOfWeek ?? [base.getUTCDay()])].sort((a, b) => a - b);
  const current = base.getUTCDay();

  for (const day of allowed) {
    if (day > current) {
      return addDays(base, day - current);
    }
  }

  const firstDay = allowed[0] ?? current;
  return addDays(base, interval * 7 - current + firstDay);
}
