import { computeNextDueDate, type RepeatMode, type RepeatRuleInput } from "@cadence/shared";

export type RepeatBaseDateInput = {
  mode: RepeatMode;
  dueDate?: string | null;
  completedAt: string;
};

export type ComputeNextTaskDueDateInput = RepeatBaseDateInput & {
  rule: RepeatRuleInput;
};

export function getRepeatBaseDate(input: RepeatBaseDateInput): string {
  if (input.mode === "by_schedule" && input.dueDate) {
    return input.dueDate;
  }

  return input.completedAt.slice(0, 10);
}

export function computeNextTaskDueDate(input: ComputeNextTaskDueDateInput): string {
  return computeNextDueDate({
    baseDate: getRepeatBaseDate(input),
    rule: input.rule
  });
}
