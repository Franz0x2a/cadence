import { describe, expect, it } from "vitest";
import { createTaskSchema, repeatRuleSchema } from "../src/schemas";

describe("schemas", () => {
  it("validates task titles", () => {
    expect(createTaskSchema.safeParse({ title: "Pay bill" }).success).toBe(true);
    expect(createTaskSchema.safeParse({ title: "" }).success).toBe(false);
  });

  it("rejects invalid date-only due dates", () => {
    expect(createTaskSchema.safeParse({ title: "Bad", dueDate: "2026-02-31" }).success).toBe(false);
  });

  it("validates repeat interval", () => {
    expect(repeatRuleSchema.safeParse({ mode: "by_schedule", frequency: "daily", interval: 1 }).success).toBe(true);
    expect(repeatRuleSchema.safeParse({ mode: "by_schedule", frequency: "daily", interval: 0 }).success).toBe(false);
  });
});
