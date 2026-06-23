import { describe, expect, it } from "vitest";
import { parseDateOnly } from "../src/dates";
import { computeNextDueDate } from "../src/repeat";

describe("computeNextDueDate", () => {
  it("computes every N days after completion", () => {
    const next = computeNextDueDate({
      baseDate: "2026-06-23",
      rule: {
        mode: "after_completion",
        frequency: "daily",
        interval: 3
      }
    });

    expect(next).toBe("2026-06-26");
  });

  it("computes weekly rules on selected weekdays", () => {
    const next = computeNextDueDate({
      baseDate: "2026-06-23",
      rule: {
        mode: "by_schedule",
        frequency: "weekly",
        interval: 1,
        daysOfWeek: [1, 5]
      }
    });

    expect(next).toBe("2026-06-26");
  });

  it("computes month-end rules", () => {
    const next = computeNextDueDate({
      baseDate: "2026-01-31",
      rule: {
        mode: "by_schedule",
        frequency: "monthly",
        interval: 1,
        isMonthEnd: true
      }
    });

    expect(next).toBe("2026-02-28");
  });
});

describe("parseDateOnly", () => {
  it("rejects impossible calendar dates", () => {
    expect(() => parseDateOnly("2026-02-31")).toThrow("Invalid date-only value");
  });
});
