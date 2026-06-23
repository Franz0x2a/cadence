import { beforeEach, describe, expect, it, vi } from "vitest";
import { createApp } from "../src/app";
import { validateImportPayload } from "../src/services/import-export-service";

type QueryResult = unknown[] | ((query: QueryCall) => unknown[]);

type QueryCall = {
  selected?: Record<string, unknown>;
  table?: unknown;
  joins: unknown[];
  where?: unknown;
  orderBy?: unknown[];
};

const dbState = vi.hoisted(() => ({
  queryResults: [] as QueryResult[],
  queryCalls: [] as QueryCall[],
  inserts: [] as Array<{ table: unknown; values: unknown }>,
  deletes: [] as Array<{ table: unknown; where?: unknown }>,
  setQueryResults(results: QueryResult[]) {
    this.queryResults = [...results];
  },
  reset() {
    this.queryResults = [];
    this.queryCalls = [];
    this.inserts = [];
    this.deletes = [];
  }
}));

function createSelectBuilder(selected?: Record<string, unknown>) {
  const call: QueryCall = { joins: [] };
  if (selected !== undefined) {
    call.selected = selected;
  }

  const builder = {
    from(table: unknown) {
      call.table = table;
      return builder;
    },
    innerJoin(table: unknown, condition: unknown) {
      call.joins.push({ table, condition });
      return builder;
    },
    where(condition: unknown) {
      call.where = condition;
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
    delete: (table: unknown) => {
      const call: { table: unknown; where?: unknown } = { table };
      return {
        where(condition: unknown) {
          call.where = condition;
          dbState.deletes.push(call);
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
  vi.clearAllMocks();
  dbState.reset();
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

describe("validateImportPayload", () => {
  it("accepts a version 1 export payload", () => {
    expect(
      validateImportPayload({
        version: 1,
        exportedAt: "2026-06-23T10:00:00.000Z",
        userId: "usr_1",
        data: {}
      })
    ).toBe(true);
  });

  it("rejects invalid payloads", () => {
    expect(validateImportPayload(null)).toBe(false);
    expect(validateImportPayload({ version: 2, exportedAt: "2026-06-23T10:00:00.000Z", userId: "usr_1" })).toBe(false);
    expect(validateImportPayload({ version: 1, exportedAt: 123, userId: "usr_1" })).toBe(false);
    expect(validateImportPayload({ version: 1, exportedAt: "2026-06-23T10:00:00.000Z", userId: "" })).toBe(false);
    expect(validateImportPayload({ version: 1, exportedAt: "2026-06-23T10:00:00.000Z", userId: "usr_1" })).toBe(false);
    expect(validateImportPayload({ version: 1, exportedAt: "2026-06-23T10:00:00.000Z", userId: "usr_1", data: null })).toBe(
      false
    );
    expect(
      validateImportPayload({
        version: 1,
        exportedAt: "2026-06-23T10:00:00.000Z",
        userId: "usr_1",
        data: { lists: {} }
      })
    ).toBe(false);
  });
});

describe("import/export routes", () => {
  it("returns current-user application data without auth secrets", async () => {
    dbState.setQueryResults([
      [
        {
          id: "list_1",
          userId: "usr_1",
          name: "Work",
          color: "#0f766e",
          sortOrder: 1000,
          archivedAt: null,
          createdAt: "2026-06-01T00:00:00.000Z",
          updatedAt: "2026-06-01T00:00:00.000Z"
        }
      ],
      [],
      [],
      [
        {
          id: "task_1",
          userId: "usr_1",
          listId: "list_1",
          sectionId: null,
          title: "Plan",
          notes: null,
          status: "open",
          priority: "none",
          dueDate: null,
          startAt: null,
          reminderAt: null,
          completedAt: null,
          sortOrder: 1000,
          repeatRuleId: null,
          createdAt: "2026-06-01T00:00:00.000Z",
          updatedAt: "2026-06-01T00:00:00.000Z",
          deletedAt: null
        }
      ],
      [],
      [
        {
          id: "tag_1",
          userId: "usr_1",
          name: "Focus",
          color: null
        }
      ],
      [{ taskId: "task_1", tagId: "tag_1" }],
      [],
      [],
      [],
      []
    ]);

    const response = await apiRequest("/api/export");
    const body = await response.json();

    expect(response.status).toBe(200);
    expect(body).toMatchObject({
      version: 1,
      exportedAt: expect.any(String),
      userId: "usr_1",
      data: {
        lists: [expect.objectContaining({ id: "list_1", userId: "usr_1", name: "Work" })],
        sections: [],
        repeatRules: [],
        tasks: [expect.objectContaining({ id: "task_1", userId: "usr_1", title: "Plan" })],
        checklistItems: [],
        tags: [expect.objectContaining({ id: "tag_1", userId: "usr_1", name: "Focus" })],
        taskTags: [{ taskId: "task_1", tagId: "tag_1" }],
        customFieldDefinitions: [],
        customFieldValues: [],
        reminderDeliveries: [],
        dailyCadences: []
      }
    });
    expect(JSON.stringify(body)).not.toContain("passwordHash");
    expect(JSON.stringify(body)).not.toContain("tokenHash");
    expect(JSON.stringify(body)).not.toContain("sessions");
    expect(JSON.stringify(body)).not.toContain("users");
    expect(dbState.queryCalls).toHaveLength(11);
  });

  it("does not export task tag joins outside current-user tasks and tags", async () => {
    dbState.setQueryResults([
      [],
      [],
      [],
      [{ id: "task_1", userId: "usr_1", title: "Owned task" }],
      [],
      [{ id: "tag_1", userId: "usr_1", name: "Owned tag" }],
      [
        { taskId: "task_1", tagId: "tag_1" },
        { taskId: "task_other", tagId: "tag_1" },
        { taskId: "task_1", tagId: "tag_other" }
      ],
      [],
      [],
      [],
      []
    ]);

    const response = await apiRequest("/api/export");
    const body = (await response.json()) as { data: { taskTags: unknown[] } };

    expect(response.status).toBe(200);
    expect(body.data.taskTags).toEqual([{ taskId: "task_1", tagId: "tag_1" }]);
  });

  it("returns 400 for invalid import payloads", async () => {
    const response = await apiRequest("/api/import", {
      method: "POST",
      body: JSON.stringify({ overwrite: true, payload: { version: 2 } })
    });

    await expect(response.json()).resolves.toEqual({ error: "Invalid import payload" });
    expect(response.status).toBe(400);
  });

  it("returns 400 for invalid JSON import bodies", async () => {
    const response = await apiRequest("/api/import", {
      method: "POST",
      body: "{"
    });

    await expect(response.json()).resolves.toEqual({ error: "Invalid import payload" });
    expect(response.status).toBe(400);
  });

  it("requires overwrite confirmation for imports", async () => {
    const response = await apiRequest("/api/import", {
      method: "POST",
      body: JSON.stringify({
        overwrite: false,
        payload: createExportPayload()
      })
    });

    await expect(response.json()).resolves.toEqual({ error: "Import overwrite confirmation is required" });
    expect(response.status).toBe(400);
    expect(dbState.deletes).toHaveLength(0);
    expect(dbState.inserts).toHaveLength(0);
  });

  it("overwrites current-user data, rewrites direct userId fields, and returns a summary", async () => {
    const { lists, taskTags, tasks } = await import("../src/db/schema");
    const payload = createExportPayload({
      lists: [
        {
          id: "list_imported",
          userId: "usr_other",
          name: "Imported",
          color: null,
          sortOrder: 1000,
          archivedAt: null,
          createdAt: "2026-06-01T00:00:00.000Z",
          updatedAt: "2026-06-01T00:00:00.000Z"
        }
      ],
      tasks: [
        {
          id: "task_imported",
          userId: "usr_other",
          listId: "list_imported",
          sectionId: null,
          title: "Imported task",
          notes: null,
          status: "open",
          priority: "none",
          dueDate: null,
          startAt: null,
          reminderAt: null,
          completedAt: null,
          sortOrder: 1000,
          repeatRuleId: null,
          createdAt: "2026-06-01T00:00:00.000Z",
          updatedAt: "2026-06-01T00:00:00.000Z",
          deletedAt: null
        }
      ],
      tags: [{ id: "tag_imported", userId: "usr_other", name: "Imported tag", color: null }],
      taskTags: [
        { taskId: "task_imported", tagId: "tag_imported" },
        { taskId: "task_other", tagId: "tag_imported" },
        { taskId: "task_imported", tagId: "tag_other" }
      ]
    });

    const response = await apiRequest("/api/import", {
      method: "POST",
      body: JSON.stringify({ overwrite: true, payload })
    });
    const body = await response.json();

    expect(response.status).toBe(200);
    expect(body).toEqual({
      ok: true,
      summary: {
        lists: 1,
        sections: 0,
        repeatRules: 0,
        tasks: 1,
        checklistItems: 0,
        tags: 1,
        taskTags: 1,
        customFieldDefinitions: 0,
        customFieldValues: 0,
        reminderDeliveries: 0,
        dailyCadences: 0
      }
    });
    expect(dbState.deletes.length).toBeGreaterThan(0);
    expect(dbState.deletes.some((operation) => operation.table === taskTags)).toBe(true);
    expect(dbState.deletes.some((operation) => operation.table === tasks)).toBe(true);
    expect(dbState.inserts).toEqual(
      expect.arrayContaining([
        expect.objectContaining({
          table: lists,
          values: [expect.objectContaining({ id: "list_imported", userId: "usr_1", name: "Imported" })]
        }),
        expect.objectContaining({
          table: tasks,
          values: [expect.objectContaining({ id: "task_imported", userId: "usr_1", title: "Imported task" })]
        }),
        expect.objectContaining({
          table: taskTags,
          values: [{ taskId: "task_imported", tagId: "tag_imported" }]
        })
      ])
    );
    const insertedValues = dbState.inserts.flatMap((operation) => (Array.isArray(operation.values) ? operation.values : [operation.values]));
    expect(insertedValues.some((value) => value !== null && typeof value === "object" && (value as { userId?: unknown }).userId === "usr_other")).toBe(
      false
    );
  });
});

function createExportPayload(data: Partial<Record<string, unknown[]>> = {}) {
  return {
    version: 1,
    exportedAt: "2026-06-23T10:00:00.000Z",
    userId: "usr_export",
    data: {
      lists: [],
      sections: [],
      repeatRules: [],
      tasks: [],
      checklistItems: [],
      tags: [],
      taskTags: [],
      customFieldDefinitions: [],
      customFieldValues: [],
      reminderDeliveries: [],
      dailyCadences: [],
      ...data
    }
  };
}
