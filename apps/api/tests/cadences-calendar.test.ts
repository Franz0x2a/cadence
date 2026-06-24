import { beforeEach, describe, expect, it, vi } from "vitest";
import { createApp } from "../src/app";

type QueryResult = unknown[] | ((query: QueryCall) => unknown[]);

type QueryCall = {
  selected?: Record<string, unknown>;
  table?: unknown;
  where?: unknown;
  limit?: number;
  orderBy?: unknown[];
};

type CadenceResponse = {
  cadence: {
    id: string;
    userId: string;
    date: string;
    focusText: string | null;
    energyLevel: number | null;
    mood: string | null;
    reviewText: string | null;
    createdAt: string;
    updatedAt: string;
  };
};

type CalendarMonthResponse = {
  month: string;
  days: Array<{
    date: string;
    taskCount: number;
    completedTaskCount: number;
    openTaskCount: number;
    hasCadence: boolean;
  }>;
};

function createCadenceRow(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    id: "cad_1",
    userId: "usr_1",
    date: "2026-06-23",
    focusText: "Ship the MVP",
    energyLevel: 4,
    mood: "focused",
    reviewText: "Good progress",
    createdAt: "2026-06-23T00:00:00.000Z",
    updatedAt: "2026-06-23T00:00:00.000Z",
    ...overrides
  };
}

function createTaskRow(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    id: "task_1",
    userId: "usr_1",
    title: "Write plan",
    status: "open",
    dueDate: "2026-06-10",
    deletedAt: null,
    ...overrides
  };
}

function conditionHasColumn(condition: unknown, column: unknown): boolean {
  const seen = new WeakSet<object>();

  function visit(node: unknown): boolean {
    if (node === column) {
      return true;
    }
    if (node === null || typeof node !== "object" || seen.has(node)) {
      return false;
    }
    if (isDrizzleColumn(node)) {
      return false;
    }
    seen.add(node);

    return Object.values(node as Record<string, unknown>).some(visit);
  }

  return visit(condition);
}

function conditionHasValue(condition: unknown, value: unknown): boolean {
  const seen = new WeakSet<object>();

  function visit(node: unknown): boolean {
    if (node === null || typeof node !== "object" || seen.has(node)) {
      return false;
    }
    seen.add(node);

    const record = node as Record<string, unknown>;
    if (record.value === value) {
      return true;
    }

    return Object.values(record).some(visit);
  }

  return visit(condition);
}

function isDrizzleColumn(node: object): boolean {
  const record = node as Record<string, unknown>;
  return typeof record.name === "string" && typeof record.columnType === "string" && typeof record.dataType === "string";
}

const dbState = vi.hoisted(() => ({
  queryResults: [] as QueryResult[],
  queryCalls: [] as QueryCall[],
  inserts: [] as Array<{ table: unknown; values: unknown }>,
  updates: [] as Array<{ table: unknown; values?: unknown; where?: unknown }>,
  setQueryResults(results: QueryResult[]) {
    this.queryResults = [...results];
  },
  reset() {
    this.queryResults = [];
    this.queryCalls = [];
    this.inserts = [];
    this.updates = [];
  }
}));

function createSelectBuilder(selected?: Record<string, unknown>) {
  const call: QueryCall = {};
  const builder = {
    from(table: unknown) {
      call.table = table;
      return builder;
    },
    where(condition: unknown) {
      call.where = condition;
      return builder;
    },
    limit(limit: number) {
      call.limit = limit;
      return builder;
    },
    orderBy(...orderBy: unknown[]) {
      call.orderBy = orderBy;
      return builder;
    },
    then(resolve: (value: unknown[]) => unknown, reject?: (reason: unknown) => unknown) {
      try {
        dbState.queryCalls.push(call);
        const result = dbState.queryResults.shift() ?? [];
        const rows = typeof result === "function" ? result(call) : result;
        return Promise.resolve(rows).then(resolve, reject);
      } catch (error) {
        return Promise.reject(error).then(resolve, reject);
      }
    }
  };

  if (selected !== undefined) {
    call.selected = selected;
  }

  return builder;
}

function createDbMock() {
  return {
    select: (selected?: Record<string, unknown>) => createSelectBuilder(selected),
    insert: (table: unknown) => ({
      values(values: unknown) {
        dbState.inserts.push({ table, values });
        return Promise.resolve();
      }
    }),
    update: (table: unknown) => {
      const call: { table: unknown; values?: unknown; where?: unknown } = { table };
      return {
        set(values: unknown) {
          call.values = values;
          return this;
        },
        where(condition: unknown) {
          call.where = condition;
          dbState.updates.push(call);
          return Promise.resolve();
        }
      };
    }
  };
}

vi.mock("../src/db/client", () => ({
  createDb: () => createDbMock()
}));

vi.mock("../src/services/sessions", () => ({
  findSessionUserId: vi.fn(async () => "usr_1")
}));

const env = {
  DB: {} as D1Database,
  APP_TIMEZONE: "Asia/Shanghai",
  COOKIE_NAME: "sid",
  SESSION_SECRET: "secret"
};

beforeEach(() => {
  dbState.reset();
  vi.clearAllMocks();
});

async function apiRequest(path: string, init: RequestInit = {}) {
  return createApp().request(
    path,
    {
      ...init,
      headers: {
        cookie: "sid=session-token",
        ...(init.headers ?? {}),
        ...(init.body === undefined ? {} : { "content-type": "application/json" })
      }
    },
    env
  );
}

async function readJson<T>(response: Response): Promise<T> {
  return (await response.json()) as T;
}

describe("cadence routes", () => {
  it("returns the current user's cadence for a date", async () => {
    const { dailyCadences } = await import("../src/db/schema");
    const cadence = createCadenceRow();
    dbState.setQueryResults([[cadence]]);

    const response = await apiRequest("/api/cadences/2026-06-23");

    await expect(response.json()).resolves.toEqual({
      cadence,
      date: "2026-06-23"
    });
    expect(response.status).toBe(200);
    expect(dbState.queryCalls).toHaveLength(1);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, dailyCadences.userId)).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[0]?.where, "usr_1")).toBe(true);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, dailyCadences.date)).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[0]?.where, "2026-06-23")).toBe(true);
    expect(dbState.queryCalls[0]?.limit).toBe(1);
  });

  it("returns null when the cadence is missing or outside the current user scope", async () => {
    const { dailyCadences } = await import("../src/db/schema");
    dbState.setQueryResults([[]]);

    const response = await apiRequest("/api/cadences/2026-06-23");

    await expect(response.json()).resolves.toEqual({
      cadence: null,
      date: "2026-06-23"
    });
    expect(response.status).toBe(200);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, dailyCadences.userId)).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[0]?.where, "usr_1")).toBe(true);
  });

  it.each(["not-a-date", "2026-02-31"])("returns 400 for invalid cadence date %s", async (date) => {
    const response = await apiRequest(`/api/cadences/${date}`);

    await expect(response.json()).resolves.toEqual({ error: "Invalid cadence date" });
    expect(response.status).toBe(400);
    expect(dbState.queryCalls).toHaveLength(0);
  });

  it("inserts a cadence for the current user and preserves text whitespace", async () => {
    const { dailyCadences } = await import("../src/db/schema");
    dbState.setQueryResults([[]]);

    const response = await apiRequest("/api/cadences/2026-06-23", {
      method: "PUT",
      body: JSON.stringify({
        focusText: "  Finish MVP shell  ",
        energyLevel: 4,
        mood: "focused",
        reviewText: null
      })
    });
    const body = await readJson<CadenceResponse>(response);

    expect(response.status).toBe(200);
    expect(body).toEqual({
      cadence: {
        id: expect.stringMatching(/^cad_/),
        userId: "usr_1",
        date: "2026-06-23",
        focusText: "  Finish MVP shell  ",
        energyLevel: 4,
        mood: "focused",
        reviewText: null,
        createdAt: expect.any(String),
        updatedAt: expect.any(String)
      }
    });
    expect(dbState.inserts).toHaveLength(1);
    expect(dbState.inserts[0]?.table).toBe(dailyCadences);
    expect(dbState.inserts[0]?.values).toEqual(body.cadence);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, dailyCadences.userId)).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[0]?.where, "usr_1")).toBe(true);
  });

  it("updates an existing cadence without clearing omitted fields", async () => {
    const { dailyCadences } = await import("../src/db/schema");
    const existing = createCadenceRow({ energyLevel: 2, reviewText: "Before" });
    dbState.setQueryResults([[existing]]);

    const response = await apiRequest("/api/cadences/2026-06-23", {
      method: "PUT",
      body: JSON.stringify({
        energyLevel: 5,
        reviewText: "After"
      })
    });

    await expect(response.json()).resolves.toEqual({
      cadence: {
        ...existing,
        energyLevel: 5,
        reviewText: "After",
        updatedAt: expect.any(String)
      }
    });
    expect(response.status).toBe(200);
    expect(dbState.inserts).toHaveLength(0);
    expect(dbState.updates).toHaveLength(1);
    expect(dbState.updates[0]?.table).toBe(dailyCadences);
    expect(dbState.updates[0]?.values).toEqual({
      energyLevel: 5,
      reviewText: "After",
      updatedAt: expect.any(String)
    });
    expect(conditionHasColumn(dbState.updates[0]?.where, dailyCadences.userId)).toBe(true);
    expect(conditionHasValue(dbState.updates[0]?.where, "usr_1")).toBe(true);
    expect(conditionHasColumn(dbState.updates[0]?.where, dailyCadences.date)).toBe(true);
    expect(conditionHasValue(dbState.updates[0]?.where, "2026-06-23")).toBe(true);
  });

  it.each([
    ["unknown field", { focusText: "Focus", unexpected: true }],
    ["payload date", { date: "2099-01-01", focusText: "Focus" }],
    ["invalid energy", { energyLevel: 6 }]
  ])("returns 400 for invalid cadence payload: %s", async (_label, payload) => {
    const response = await apiRequest("/api/cadences/2026-06-23", {
      method: "PUT",
      body: JSON.stringify(payload)
    });

    await expect(response.json()).resolves.toEqual({ error: "Invalid cadence payload" });
    expect(response.status).toBe(400);
    expect(dbState.queryCalls).toHaveLength(0);
    expect(dbState.inserts).toHaveLength(0);
    expect(dbState.updates).toHaveLength(0);
  });

  it.each([
    ["invalid JSON", "{"],
    ["array", JSON.stringify([])],
    ["string", JSON.stringify("not-an-object")]
  ])("returns 400 for %s cadence payloads", async (_label, body) => {
    const response = await apiRequest("/api/cadences/2026-06-23", {
      method: "PUT",
      body
    });

    await expect(response.json()).resolves.toEqual({ error: "Invalid cadence payload" });
    expect(response.status).toBe(400);
    expect(dbState.queryCalls).toHaveLength(0);
  });

  it("returns 400 for invalid PUT cadence dates", async () => {
    const response = await apiRequest("/api/cadences/2026-02-31", {
      method: "PUT",
      body: JSON.stringify({ focusText: "Finish MVP shell" })
    });

    await expect(response.json()).resolves.toEqual({ error: "Invalid cadence date" });
    expect(response.status).toBe(400);
    expect(dbState.queryCalls).toHaveLength(0);
  });
});

describe("calendar routes", () => {
  it("returns every day in the month with task and cadence summaries scoped to the current user", async () => {
    const { dailyCadences, tasks } = await import("../src/db/schema");
    dbState.setQueryResults([
      [
        createTaskRow({ id: "task_open_1", dueDate: "2026-06-10", status: "open" }),
        createTaskRow({ id: "task_done", dueDate: "2026-06-10", status: "completed" }),
        createTaskRow({ id: "task_open_2", dueDate: "2026-06-30", status: "open" })
      ],
      [createCadenceRow({ id: "cad_10", date: "2026-06-10" })]
    ]);

    const response = await apiRequest("/api/calendar/month?month=2026-06");
    const body = await readJson<CalendarMonthResponse>(response);

    expect(response.status).toBe(200);
    expect(body.month).toBe("2026-06");
    expect(body.days).toHaveLength(30);
    expect(body.days[0]).toEqual({
      date: "2026-06-01",
      taskCount: 0,
      completedTaskCount: 0,
      openTaskCount: 0,
      hasCadence: false
    });
    expect(body.days[9]).toEqual({
      date: "2026-06-10",
      taskCount: 2,
      completedTaskCount: 1,
      openTaskCount: 1,
      hasCadence: true
    });
    expect(body.days[29]).toEqual({
      date: "2026-06-30",
      taskCount: 1,
      completedTaskCount: 0,
      openTaskCount: 1,
      hasCadence: false
    });
    expect(dbState.queryCalls).toHaveLength(2);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.userId)).toBe(true);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.dueDate)).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[0]?.where, "usr_1")).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[0]?.where, "2026-06-01")).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[0]?.where, "2026-06-30")).toBe(true);
    expect(conditionHasColumn(dbState.queryCalls[0]?.where, tasks.deletedAt)).toBe(true);
    expect(conditionHasColumn(dbState.queryCalls[1]?.where, dailyCadences.userId)).toBe(true);
    expect(conditionHasColumn(dbState.queryCalls[1]?.where, dailyCadences.date)).toBe(true);
    expect(conditionHasValue(dbState.queryCalls[1]?.where, "usr_1")).toBe(true);
  });

  it("returns 29 days for leap-year February", async () => {
    dbState.setQueryResults([[], []]);

    const response = await apiRequest("/api/calendar/month?month=2028-02");
    const body = await readJson<CalendarMonthResponse>(response);

    expect(response.status).toBe(200);
    expect(body.days).toHaveLength(29);
    expect(body.days[0]?.date).toBe("2028-02-01");
    expect(body.days[28]?.date).toBe("2028-02-29");
  });

  it.each(["", "?month=0000-01", "?month=0099-12", "?month=2026-6", "?month=2026-13", "?month=bad"])(
    "returns 400 for invalid month query %s",
    async (query) => {
      const response = await apiRequest(`/api/calendar/month${query}`);

      await expect(response.json()).resolves.toEqual({ error: "Invalid month" });
      expect(response.status).toBe(400);
      expect(dbState.queryCalls).toHaveLength(0);
    }
  );
});
