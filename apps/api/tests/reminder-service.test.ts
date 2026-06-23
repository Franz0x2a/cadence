import { describe, expect, it, vi } from "vitest";
import type { Notifier } from "../src/services/notifier";
import { scanDueReminders, shouldSendReminder } from "../src/services/reminder-service";

const now = "2026-06-23T10:00:00.000Z";

interface ReminderTestRow {
  id: string;
  userId: string;
  title: string;
  notes: string | null;
  status: string;
  reminderAt: string | null;
  deletedAt: string | null;
  deliveryId: string | null;
  deliveryStatus: string | null;
  attemptCount: number | null;
  createdAt: string | null;
}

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

function reminderRow(overrides: Partial<ReminderTestRow> = {}): ReminderTestRow {
  return {
    id: "task_1",
    userId: "usr_1",
    title: "Water plants",
    notes: "Kitchen first",
    status: "open",
    reminderAt: "2026-06-23T09:59:00.000Z",
    deletedAt: null,
    deliveryId: null,
    deliveryStatus: null,
    attemptCount: 0,
    createdAt: null,
    ...overrides
  };
}

function normalizeSql(sql: string): string {
  return sql.replace(/\s+/g, " ").trim().toLowerCase();
}

function taskIdFromBinds(binds: unknown[]) {
  return String(binds.find((bind) => typeof bind === "string" && bind.startsWith("task_")) ?? "unknown_task");
}

function deliveryIdFromBinds(binds: unknown[]) {
  return String(binds.find((bind) => typeof bind === "string" && bind.startsWith("delivery_")) ?? "unknown_delivery");
}

function reminderAtFromBinds(binds: unknown[]) {
  return String(binds.find((bind) => bind === "2026-06-23T09:59:00.000Z") ?? "unknown_reminder_at");
}

function findExistingDelivery(rows: ReminderTestRow[], binds: unknown[]) {
  const taskId = taskIdFromBinds(binds);
  const reminderAt = reminderAtFromBinds(binds);
  return rows.find((row) => row.id === taskId && row.reminderAt === reminderAt && row.deliveryId !== null);
}

function claimAllowedBySql(sql: string, binds: unknown[], existing: ReminderTestRow | undefined) {
  if (!existing) {
    return true;
  }
  if (existing.deliveryStatus === "sent" || (existing.attemptCount ?? 0) >= 3) {
    return false;
  }
  if (existing.deliveryStatus !== "pending") {
    return true;
  }
  const normalized = normalizeSql(sql);
  const createdAtIndex = normalized.indexOf("reminder_deliveries.created_at");
  if (createdAtIndex === -1) {
    return false;
  }
  const isoBinds = binds.filter(
    (bind) => typeof bind === "string" && /^\d{4}-\d{2}-\d{2}t\d{2}:\d{2}:\d{2}\.\d{3}z$/i.test(bind)
  );
  const leaseCutoff = isoBinds[isoBinds.length - 1];
  return typeof leaseCutoff === "string" && existing.createdAt !== null && existing.createdAt < leaseCutoff;
}

function statusFromBinds(binds: unknown[]) {
  const status = binds.find((bind) => bind === "sent" || bind === "failed");
  if (status !== "sent" && status !== "failed") {
    throw new Error(`Expected final status bind, got ${JSON.stringify(binds)}`);
  }
  return status;
}

function createD1Mock(input: {
  rows: ReminderTestRow[];
  events?: string[];
  claims?: Array<{ results: Array<{ id: string }>; error?: Error }>;
  finals?: Array<{ expectedStatus: "sent" | "failed"; error?: Error }>;
}) {
  const calls: Array<{
    kind: "initial" | "claim" | "final";
    sql: string;
    binds: unknown[];
    method: "all" | "run";
    status?: "sent" | "failed";
  }> = [];
  const events = input.events ?? [];
  let claimIndex = 0;
  let finalIndex = 0;

  const db = {
    prepare(sql: string) {
      return {
        bind(...binds: unknown[]) {
          return {
            async all() {
              const normalized = normalizeSql(sql);
              if (normalized.includes(" from tasks ")) {
                calls.push({ kind: "initial", sql, binds, method: "all" });
                events.push("query");
                return { results: input.rows };
              }
              if (
                normalized.includes("insert into reminder_deliveries") &&
                normalized.includes("returning id")
              ) {
                const taskId = taskIdFromBinds(binds);
                calls.push({ kind: "claim", sql, binds, method: "all" });
                events.push(`claim:${taskId}`);
                const existing = findExistingDelivery(input.rows, binds);
                if (!claimAllowedBySql(sql, binds, existing)) {
                  return { results: [] };
                }
                const claim = input.claims?.[claimIndex++] ?? { results: [{ id: `delivery_${claimIndex}` }] };
                if (claim.error) {
                  throw claim.error;
                }
                return { results: claim.results };
              }
              throw new Error(`Unexpected all SQL: ${sql}`);
            },
            async run() {
              const normalized = normalizeSql(sql);
              if (!normalized.includes("reminder_deliveries")) {
                throw new Error(`Unexpected run SQL: ${sql}`);
              }
              const status = statusFromBinds(binds);
              calls.push({ kind: "final", sql, binds, method: "run", status });
              events.push(`final:${status}:${deliveryIdFromBinds(binds)}`);
              const final = input.finals?.[finalIndex++] ?? { expectedStatus: status };
              if (final.expectedStatus !== status) {
                throw new Error(`Expected ${final.expectedStatus} final status, got ${status}`);
              }
              if (final.error) {
                throw final.error;
              }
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
  it("skips send and final status when delivery claim returns no row", async () => {
    const events: string[] = [];
    const { db, calls } = createD1Mock({
      rows: [reminderRow()],
      events,
      claims: [{ results: [] }]
    });
    const notifier: Notifier = { send: vi.fn(async () => undefined) };

    await scanDueReminders({ DB: db } as never, notifier, now);

    expect(notifier.send).not.toHaveBeenCalled();
    expect(calls.filter((call) => call.kind === "final")).toHaveLength(0);
    expect(events).toEqual(["query", "claim:task_1"]);
  });

  it("claims delivery before sending and records sent only after send succeeds", async () => {
    const events: string[] = [];
    const { db, calls } = createD1Mock({
      rows: [reminderRow()],
      events,
      claims: [{ results: [{ id: "delivery_1" }] }],
      finals: [{ expectedStatus: "sent" }]
    });
    const notifier: Notifier = {
      send: vi.fn(async () => {
        events.push("send:task_1");
      })
    };

    await scanDueReminders({ DB: db } as never, notifier, now);

    expect(notifier.send).toHaveBeenCalledWith({
      title: "Water plants",
      body: "Kitchen first"
    });
    expect(events).toEqual(["query", "claim:task_1", "send:task_1", "final:sent:delivery_1"]);
    const claim = calls.find((call) => call.kind === "claim");
    expect(normalizeSql(claim?.sql ?? "")).toContain(
      "where reminder_deliveries.status != ? and (reminder_deliveries.status != ? or reminder_deliveries.created_at < ?) and reminder_deliveries.attempt_count < ? returning id"
    );
    expect(claim?.binds).toEqual(expect.arrayContaining(["sent", "pending", "2026-06-23T09:50:00.000Z", 3]));
    const final = calls.find((call) => call.kind === "final");
    expect(normalizeSql(final?.sql ?? "")).toContain("update reminder_deliveries");
    expect(final?.binds).toEqual(expect.arrayContaining(["sent", "delivery_1", now]));
  });

  it("does not send when an existing pending claim is still within the lease", async () => {
    const events: string[] = [];
    const { db, calls } = createD1Mock({
      rows: [
        reminderRow({
          deliveryId: "delivery_1",
          deliveryStatus: "pending",
          attemptCount: 1,
          createdAt: "2026-06-23T09:55:00.000Z"
        })
      ],
      events
    });
    const notifier: Notifier = { send: vi.fn(async () => undefined) };

    await scanDueReminders({ DB: db } as never, notifier, now);

    expect(events).toEqual(["query", "claim:task_1"]);
    expect(notifier.send).not.toHaveBeenCalled();
    expect(calls.filter((call) => call.kind === "final")).toHaveLength(0);
  });

  it("reclaims stale pending deliveries, sends the reminder, and records sent", async () => {
    const events: string[] = [];
    const { db, calls } = createD1Mock({
      rows: [
        reminderRow({
          deliveryId: "delivery_1",
          deliveryStatus: "pending",
          attemptCount: 1,
          createdAt: "2026-06-23T09:49:59.000Z"
        })
      ],
      events,
      claims: [{ results: [{ id: "delivery_1" }] }],
      finals: [{ expectedStatus: "sent" }]
    });
    const notifier: Notifier = {
      send: vi.fn(async () => {
        events.push("send:task_1");
      })
    };

    await scanDueReminders({ DB: db } as never, notifier, now);

    expect(events).toEqual(["query", "claim:task_1", "send:task_1", "final:sent:delivery_1"]);
    expect(notifier.send).toHaveBeenCalledWith({
      title: "Water plants",
      body: "Kitchen first"
    });
    const claim = calls.find((call) => call.kind === "claim");
    expect(normalizeSql(claim?.sql ?? "")).toContain("reminder_deliveries.created_at");
    expect(claim?.binds).toEqual(expect.arrayContaining(["2026-06-23T09:50:00.000Z"]));
  });

  it("does not mark failed when sent status write fails and continues scanning later rows", async () => {
    const events: string[] = [];
    const { db, calls } = createD1Mock({
      rows: [reminderRow(), reminderRow({ id: "task_2", title: "Stretch", notes: null })],
      events,
      claims: [{ results: [{ id: "delivery_1" }] }, { results: [{ id: "delivery_2" }] }],
      finals: [
        { expectedStatus: "sent", error: new Error("D1 sent write failed") },
        { expectedStatus: "sent" }
      ]
    });
    const notifier: Notifier = {
      send: vi.fn(async (message) => {
        events.push(message.title === "Water plants" ? "send:task_1" : "send:task_2");
      })
    };

    await expect(scanDueReminders({ DB: db } as never, notifier, now)).resolves.toBeUndefined();

    expect(events).toEqual([
      "query",
      "claim:task_1",
      "send:task_1",
      "final:sent:delivery_1",
      "claim:task_2",
      "send:task_2",
      "final:sent:delivery_2"
    ]);
    expect(calls.filter((call) => call.kind === "final" && call.status === "failed")).toHaveLength(0);
  });

  it("continues scanning later rows when notifier fails and failed status write also fails", async () => {
    const events: string[] = [];
    const { db } = createD1Mock({
      rows: [reminderRow(), reminderRow({ id: "task_2", title: "Stretch", notes: null })],
      events,
      claims: [{ results: [{ id: "delivery_1" }] }, { results: [{ id: "delivery_2" }] }],
      finals: [
        { expectedStatus: "failed", error: new Error("D1 failed write failed") },
        { expectedStatus: "sent" }
      ]
    });
    const notifier: Notifier = {
      send: vi.fn(async (message) => {
        if (message.title === "Water plants") {
          events.push("send:task_1");
          throw new Error("Telegram failed");
        }
        events.push("send:task_2");
      })
    };

    await expect(scanDueReminders({ DB: db } as never, notifier, now)).resolves.toBeUndefined();

    expect(events).toEqual([
      "query",
      "claim:task_1",
      "send:task_1",
      "final:failed:delivery_1",
      "claim:task_2",
      "send:task_2",
      "final:sent:delivery_2"
    ]);
  });

  it("does not claim or send rows already sent or at max attempts", async () => {
    const events: string[] = [];
    const { db, calls } = createD1Mock({
      rows: [
        reminderRow({ deliveryId: "delivery_sent", deliveryStatus: "sent" }),
        reminderRow({ id: "task_2", deliveryId: "delivery_failed", deliveryStatus: "failed", attemptCount: 3 })
      ],
      events
    });
    const notifier: Notifier = {
      send: vi.fn(async () => {
        events.push("send");
      })
    };

    await scanDueReminders({ DB: db } as never, notifier, now);

    expect(events).toEqual(["query"]);
    expect(notifier.send).not.toHaveBeenCalled();
    expect(calls.filter((call) => call.kind === "claim")).toHaveLength(0);
    expect(calls.filter((call) => call.kind === "final")).toHaveLength(0);
  });

  it("records failed delivery attempts when notifier throws", async () => {
    const events: string[] = [];
    const { db, calls } = createD1Mock({
      rows: [reminderRow({ notes: null, attemptCount: 1 })],
      events,
      claims: [{ results: [{ id: "delivery_1" }] }],
      finals: [{ expectedStatus: "failed" }]
    });
    const notifier: Notifier = {
      send: vi.fn(async () => {
        events.push("send:task_1");
        throw new Error("Telegram failed");
      })
    };

    await scanDueReminders({ DB: db } as never, notifier, now);

    expect(events).toEqual(["query", "claim:task_1", "send:task_1", "final:failed:delivery_1"]);
    const write = calls.find((call) => call.kind === "final");
    expect(write?.binds).toEqual(expect.arrayContaining(["failed", "Telegram failed", "delivery_1"]));
    expect(normalizeSql(write?.sql ?? "")).toContain("set status = ?, last_error = ?");
  });
});
