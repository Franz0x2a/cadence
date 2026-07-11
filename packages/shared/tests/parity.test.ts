import { describe, expect, it } from "vitest";
import fixtureJson from "../../../parity/shared-logic-cases.json";
import {
  addDays,
  addMonths,
  createId,
  createTaskSchema,
  customFieldTypeSchema,
  formatDateOnly,
  isValidDateOnly,
  parseDateOnly,
  repeatRuleSchema,
  toMonthEnd,
  computeNextDueDate,
  type RepeatRuleInput
} from "../src";

interface DateOnlyCase {
  value: string;
  valid: boolean;
}

interface DateArithmeticCase {
  operation: "addDays" | "addMonths" | "toMonthEnd";
  baseDate: string;
  amount?: number;
  expected: string;
}

interface RepeatCase {
  name: string;
  baseDate: string;
  rule: RepeatRuleInput;
  expected: string;
}

interface ValidationCase {
  name: string;
  rule: Record<string, unknown>;
  valid: boolean;
}

interface TaskValidationCase {
  name: string;
  input: Record<string, unknown>;
  valid: boolean;
  expected?: Record<string, unknown>;
  unknownField?: string;
}

interface SharedLogicFixture {
  id: {
    prefix: string;
    pattern: string;
  };
  dateOnly: DateOnlyCase[];
  dateArithmetic: DateArithmeticCase[];
  repeat: RepeatCase[];
  repeatValidation: ValidationCase[];
  taskValidation: TaskValidationCase[];
  taskLimits: {
    titleMax: number;
    notesMax: number;
  };
  customFieldTypes: {
    valid: string[];
    invalid: string[];
  };
}

const fixture = fixtureJson as SharedLogicFixture;

describe("shared logic parity fixture", () => {
  it("creates prefixed lowercase UUID identifiers", () => {
    expect(createId(fixture.id.prefix)).toMatch(new RegExp(fixture.id.pattern));
  });

  it.each(fixture.dateOnly)("validates date-only value $value", ({ value, valid }) => {
    expect(isValidDateOnly(value)).toBe(valid);
    if (valid) {
      expect(formatDateOnly(parseDateOnly(value))).toBe(value);
    }
  });

  it.each(fixture.dateArithmetic)(
    "$operation maps $baseDate to $expected",
    ({ operation, baseDate, amount, expected }) => {
      const base = parseDateOnly(baseDate);
      const result = operation === "addDays"
        ? addDays(base, amount ?? 0)
        : operation === "addMonths"
          ? addMonths(base, amount ?? 0)
          : toMonthEnd(base);

      expect(formatDateOnly(result)).toBe(expected);
    }
  );

  it.each(fixture.repeat)("computes $name", ({ baseDate, rule, expected }) => {
    expect(computeNextDueDate({ baseDate, rule })).toBe(expected);
  });

  it.each(fixture.repeatValidation)("validates repeat rule: $name", ({ rule, valid }) => {
    expect(repeatRuleSchema.safeParse(rule).success).toBe(valid);
  });

  it.each(fixture.taskValidation)("validates task input: $name", (testCase) => {
    const result = createTaskSchema.safeParse(testCase.input);
    expect(result.success).toBe(testCase.valid);

    if (result.success && testCase.expected) {
      for (const [field, expected] of Object.entries(testCase.expected)) {
        expect(result.data).toHaveProperty(field, expected);
      }
      if (testCase.unknownField) {
        expect(result.data).not.toHaveProperty(testCase.unknownField);
      }
    }
  });

  it("preserves task title and notes length limits", () => {
    const titleAtLimit = "t".repeat(fixture.taskLimits.titleMax);
    const notesAtLimit = "n".repeat(fixture.taskLimits.notesMax);

    expect(createTaskSchema.safeParse({ title: titleAtLimit, notes: notesAtLimit }).success).toBe(true);
    expect(createTaskSchema.safeParse({ title: `${titleAtLimit}t` }).success).toBe(false);
    expect(createTaskSchema.safeParse({ title: "Notes", notes: `${notesAtLimit}n` }).success).toBe(false);
  });

  it("accepts exactly the shared custom field types", () => {
    for (const type of fixture.customFieldTypes.valid) {
      expect(customFieldTypeSchema.safeParse(type).success).toBe(true);
    }
    for (const type of fixture.customFieldTypes.invalid) {
      expect(customFieldTypeSchema.safeParse(type).success).toBe(false);
    }
  });
});
