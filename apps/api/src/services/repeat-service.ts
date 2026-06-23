import { computeNextDueDate, type RepeatMode, type RepeatRuleInput } from "@cadence/shared";

export type RepeatBaseDateInput = {
  mode: RepeatMode;
  dueDate?: string | null;
  completedAt: string;
};

export type ComputeNextTaskDueDateInput = RepeatBaseDateInput & {
  rule: RepeatRuleInput;
  timeZone?: string;
};

export function getRepeatBaseDate(input: RepeatBaseDateInput, timeZone = "UTC"): string {
  if (input.mode === "by_schedule" && input.dueDate) {
    return input.dueDate;
  }

  if (timeZone !== "UTC") {
    return new Intl.DateTimeFormat("en-CA", {
      timeZone,
      year: "numeric",
      month: "2-digit",
      day: "2-digit"
    }).format(new Date(input.completedAt));
  }

  return input.completedAt.slice(0, 10);
}

export function computeNextTaskDueDate(input: ComputeNextTaskDueDateInput): string {
  return computeNextDueDate({
    baseDate: getRepeatBaseDate(input, input.timeZone),
    rule: input.rule
  });
}
