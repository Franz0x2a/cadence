import { describe, expect, it, vi } from "vitest";
import type { Notifier } from "../src/services/notifier";
import { scanDueReminders, shouldSendReminder } from "../src/services/reminder-service";

const now = "2026-06-23T10:00:00.000Z";

function decisionInput(overrides: Partial<Parameters<typeof shouldSendReminder>[0]> = {}) {
  return {
    status: "open",
    reminderAt: "2026-06-23T09:59:00.000Z",
    deletedAt: null,
    successfulDeliveryId: null,
    attemptCount: 0,
    now,
    maxAttempts: 3,
    ...overrides
  };
}

function createD1Mock(rows: unknown[] = []) {
  const calls: Array<{ sql: string; binds: unknown[]; method: "all" | "run" }> = [];

  const db = {
    prepare(sql: string) {
      return {
        bind(...binds: unknown[]) {
          return {
            async all() {
              calls.push({ sql, binds, method: "all" });
              return { results: rows };
            },
            async run() {
              calls.push({ sql, binds, method: "run" });
              return { success: true };
            }
          };
        }
      };
    }
  };

  return { db: db as unknown as D1Database, calls };
}

describe("shouldSendReminder", () => {
  it("returns true for due open reminders without successful delivery and attempts below max", () => {
    expect(shouldSendReminder(decisionInput())).toBe(true);
  });

  it("returns false for completed tasks", () => {
    expect(shouldSendReminder(decisionInput({ status: "completed" }))).toBe(false);
  });

  it("returns false when the reminder is not due yet", () => {
    expect(shouldSendReminder(decisionInput({ reminderAt: "2026-06-23T10:01:00.000Z" }))).toBe(false);
  });

  it("returns false when the reminder already has a successful delivery", () => {
    expect(shouldSendReminder(decisionInput({ successfulDeliveryId: "delivery_1" }))).toBe(false);
  });

  it("returns false when attempts reached the maximum", () => {
    expect(shouldSendReminder(decisionInput({ attemptCount: 3 }))).toBe(false);
  });

  it("returns false when the task is deleted", () => {
    expect(shouldSendReminder(decisionInput({ deletedAt: "2026-06-23T09:00:00.000Z" }))).toBe(false);
  });
});

describe("scanDueReminders", () => {
  it("sends due reminders and records successful deliveries", async () => {
    const { db, calls } = createD1Mock([
      {
        id: "task_1",
        userId: "usr_1",
        title: "Water plants",
        notes: "Kitchen first",
        status: "open",
        reminderAt: "2026-06-23T09:59:00.000Z",
        deletedAt: null,
        deliveryId: null,
        deliveryStatus: null,
        attemptCount: 0
      }
    ]);
    const notifier: Notifier = { send: vi.fn(async () => undefined) };

    await scanDueReminders({ DB: db } as never, notifier, now);

    expect(notifier.send).toHaveBeenCalledWith({
      title: "Water plants",
      body: "Kitchen first"
    });
    const write = calls.find((call) => call.method === "run");
    expect(write?.sql).toContain("reminder_deliveries");
    expect(write?.binds).toEqual(
      expect.arrayContaining(["usr_1", "task_1", "2026-06-23T09:59:00.000Z", "telegram", "sent", 1, null, now])
    );
  });

  it("records failed delivery attempts when notifier throws", async () => {
    const { db, calls } = createD1Mock([
      {
        id: "task_1",
        userId: "usr_1",
        title: "Water plants",
        notes: null,
        status: "open",
        reminderAt: "2026-06-23T09:59:00.000Z",
        deletedAt: null,
        deliveryId: null,
        deliveryStatus: null,
        attemptCount: 1
      }
    ]);
    const notifier: Notifier = {
      send: vi.fn(async () => {
        throw new Error("Telegram failed");
      })
    };

    await scanDueReminders({ DB: db } as never, notifier, now);

    const write = calls.find((call) => call.method === "run");
    expect(write?.sql).toContain("attempt_count = reminder_deliveries.attempt_count + 1");
    expect(write?.binds).toEqual(
      expect.arrayContaining(["usr_1", "task_1", "2026-06-23T09:59:00.000Z", "telegram", "failed", "Telegram failed"])
    );
  });
});
