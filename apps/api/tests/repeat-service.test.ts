import { describe, expect, it } from "vitest";
import { getRepeatBaseDate } from "../src/services/repeat-service";

describe("getRepeatBaseDate", () => {
  it("uses completion date for after_completion", () => {
    expect(
      getRepeatBaseDate({
        mode: "after_completion",
        dueDate: "2026-06-20",
        completedAt: "2026-06-23T10:00:00.000Z"
      })
    ).toBe("2026-06-23");
  });

  it("uses application timezone for after_completion base date", () => {
    const getBaseDate = getRepeatBaseDate as typeof getRepeatBaseDate & {
      (input: Parameters<typeof getRepeatBaseDate>[0], timeZone: string): string;
    };

    expect(
      getBaseDate(
        {
          mode: "after_completion",
          dueDate: "2026-06-20",
          completedAt: "2026-06-22T16:30:00.000Z"
        },
        "Asia/Shanghai"
      )
    ).toBe("2026-06-23");
  });

  it("uses due date for by_schedule", () => {
    expect(
      getRepeatBaseDate({
        mode: "by_schedule",
        dueDate: "2026-06-20",
        completedAt: "2026-06-23T10:00:00.000Z"
      })
    ).toBe("2026-06-20");
  });
});
